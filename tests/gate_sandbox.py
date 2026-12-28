"""The gate's own Minecraft server: one compose project, one volume, two loopback ports.

It is created for a run and removed after it. Every command that changes Docker names one of the
gate's own resources, and only after the rules in `gate_rules` have accepted what is there.
"""

from contextlib import contextmanager
import http.client
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import socket
import subprocess
import sys
import time
import urllib.error
import urllib.request

from fixture_runtime import ROOT
from gate_evidence import scrub
from gate_rules import (
    CHECKOUT_LABEL,
    FORWARD_PORT,
    FORWARDER,
    GAME_PORT,
    LABEL,
    LOOPBACK,
    NETWORK,
    PREFIX,
    PROJECT_LABEL,
    SERVER,
    VOLUME,
    Refused,
    Resource,
    require_fresh_world,
    require_local_docker,
    require_own_server,
    require_unclaimed,
    servers_file,
)

IMAGE = (
    "itzg/minecraft-server@sha256:619faaeff9b7b4b185926847525ef642bc5b0b37ba59917a1fe2c94fe5be00dd"
)
SYNC_LISTEN_PORT = 28741
FORWARD_LISTEN_PORT = int(FORWARD_PORT.split("/")[0])
SANDBOX = "build/gate/sandbox"
DIRECTORY = ROOT / SANDBOX
START_TIMEOUT_SECONDS = 1800
STALL_TIMEOUT_SECONDS = 600

SERVER_SETTINGS = {
    "EULA": "TRUE",
    "TYPE": "FABRIC",
    "VERSION": "1.20.1",
    "FABRIC_LOADER_VERSION": "0.20.0",
    "LEVEL_TYPE": "minecraft:flat",
    "SEED": "0",
    "MEMORY": "2G",
    "DIFFICULTY": "peaceful",
    # A walker flies through the build and can change nothing.
    "MODE": "spectator",
    "FORCE_GAMEMODE": "true",
    "GENERATE_STRUCTURES": "false",
    "SPAWN_ANIMALS": "false",
    "SPAWN_MONSTERS": "false",
    "SPAWN_NPCS": "false",
    "SPAWN_PROTECTION": "0",
    "ALLOW_NETHER": "false",
    # A paused server stops the clock a gate waits on, and a loaded machine can stall a tick.
    "ENABLE_AUTOPAUSE": "FALSE",
    "MAX_TICK_TIME": "-1",
    "ENABLE_RCON": "true",
    # The ports are open on this machine alone, and a stand-in player has no account.
    "ONLINE_MODE": "FALSE",
}
# Nothing but the plan may change a block. Fluid ticks are not a game rule and stay on.
GAME_RULES = {
    "randomTickSpeed": "0",
    "mobGriefing": "false",
    "doFireTick": "false",
    "doWeatherCycle": "false",
    "doDaylightCycle": "false",
    "doMobSpawning": "false",
    "doTraderSpawning": "false",
    "doPatrolSpawning": "false",
    "doWardenSpawning": "false",
    "doInsomnia": "false",
    "snowAccumulationHeight": "0",
}


def docker(*arguments, stdin=None, timeout=900):
    result = subprocess.run(
        ["docker", *arguments],
        input=stdin,
        capture_output=True,
        timeout=timeout,
        check=False,
        # Ctrl-C reaches the harness alone, so it can finish its cleanup.
        start_new_session=True,
    )
    if result.returncode:
        raise RuntimeError(
            f"docker {' '.join(arguments[:3])} failed: {result.stderr.decode(errors='replace')}"
        )
    return result.stdout.decode(errors="replace")


def inspect(kind, name):
    (found,) = json.loads(docker(kind, "inspect", name))
    return found


def check_docker():
    endpoint = os.environ.get("DOCKER_HOST") or inspect_context()
    require_local_docker(endpoint)


def inspect_context():
    (context,) = json.loads(docker("context", "inspect"))
    return context["Endpoints"]["docker"]["Host"]


def inventory():
    """Everything that bears one of the gate's names or belongs to its compose project."""
    found = []
    in_project = docker(
        "ps", "-a", "--filter", f"label={PROJECT_LABEL}={PREFIX}", "--format", "{{.Names}}"
    ).split()
    containers = docker("ps", "-a", "--format", "{{.Names}}").split()
    for name in sorted({*in_project, *({SERVER, FORWARDER} & set(containers))}):
        detail = inspect("container", name)
        labels = detail["Config"]["Labels"] or {}
        found.append(Resource("container", name, labels, detail["State"]["Running"]))

    for kind, name in (("volume", VOLUME), ("network", NETWORK)):
        if name in docker(kind, "ls", "--format", "{{.Name}}").split():
            found.append(Resource(kind, name, inspect(kind, name)["Labels"] or {}))
    return found


def holds_sandbox(directory):
    """Whether the directory is one the gate wrote a sandbox's files in."""
    try:
        compose = json.loads((directory / "compose.yaml").read_bytes())
        return compose["name"] == PREFIX
    except (OSError, ValueError, KeyError, TypeError):
        return False


def remove_owned():
    """Stop and remove what carries the harness's label, and its secrets. Leaves all else alone.

    The key files are in the checkout that made the sandbox, which its label names.
    """
    check_docker()
    order = {"container": 0, "volume": 1, "network": 2}
    # The forwarder shares the server's network namespace, so it goes first.
    resources = sorted(inventory(), key=lambda one: (order[one.kind], one.name != FORWARDER))
    for one in resources:
        if not one.owned():
            continue
        if one.kind == "container":
            if one.running:
                docker("stop", "--timeout", "120", one.name)
            docker("rm", "--volumes", one.name)
        else:
            docker(one.kind, "rm", one.name)
    shutil.rmtree(DIRECTORY, ignore_errors=True)
    removed = [f"{one.kind} {one.name}" for one in resources if one.owned()]

    checkouts = {one.labels.get(CHECKOUT_LABEL) for one in resources if one.owned()}
    for checkout in sorted(checkouts - {None, str(ROOT)}):
        directory = Path(checkout) / SANDBOX
        if holds_sandbox(directory):
            shutil.rmtree(directory)
            removed.append(f"key files {directory}")
        elif directory.exists():
            print(directory, "is not a gate sandbox, so it stays", file=sys.stderr)
    return removed


def write_private(path, data):
    """Create a file only the owner can read, before it holds anything."""
    descriptor = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(descriptor, "wb") as output:
        output.write(data)


def port_in_use(port):
    """Whether something answers on the port. A connection an earlier run left closing does not."""
    with socket.socket() as probe:
        probe.settimeout(2)
        return probe.connect_ex((LOOPBACK, port)) == 0


def compose_file(directory, game_port, sync_port):
    """The compose project, written as JSON, which Compose reads as YAML."""
    owned = {LABEL: "true", CHECKOUT_LABEL: str(ROOT)}
    seed = directory / "seed"
    return {
        "name": PREFIX,
        "services": {
            "minecraft": {
                "image": IMAGE,
                "container_name": SERVER,
                "labels": owned,
                "stop_grace_period": "120s",
                "ports": [
                    f"{LOOPBACK}:{game_port}:{GAME_PORT.split('/')[0]}",
                    f"{LOOPBACK}:{sync_port}:{FORWARD_LISTEN_PORT}",
                ],
                "env_file": [str(directory / "secrets.env")],
                "environment": SERVER_SETTINGS,
                "volumes": [
                    "data:/data",
                    f"{seed / 'config'}:/config:ro",
                    f"{seed / 'mods'}:/mods:ro",
                ],
            },
            "sync-forward": {
                "image": IMAGE,
                "container_name": FORWARDER,
                "labels": owned,
                "network_mode": "service:minecraft",
                "depends_on": ["minecraft"],
                "entrypoint": [
                    "java",
                    "-cp",
                    "/forwarder",
                    "GateForwarder",
                    str(FORWARD_LISTEN_PORT),
                    str(SYNC_LISTEN_PORT),
                ],
                "volumes": [f"{directory / 'forwarder'}:/forwarder:ro"],
                # The image declares /data as a volume, which would leave an unnamed one behind.
                "tmpfs": ["/data"],
            },
        },
        "volumes": {"data": {"name": VOLUME, "labels": owned}},
        "networks": {"default": {"name": NETWORK, "labels": owned}},
    }


class Sandbox:
    def __init__(self, game_port, sync_port):
        self.game_port = game_port
        self.sync_port = sync_port
        self.directory = DIRECTORY
        self.key = secrets.token_urlsafe(32)
        self.rcon_password = secrets.token_urlsafe(32)
        self.volume_is_new = False
        # Set once the sandbox on this machine is this run's to remove.
        self.claimed = False

    @property
    def secrets(self):
        return (self.key, self.rcon_password)

    def require_free(self):
        check_docker()
        require_unclaimed(inventory())
        busy = [port for port in (self.game_port, self.sync_port) if port_in_use(port)]
        if busy:
            raise Refused(f"Loopback ports already in use: {busy}. Choose others.")

    def create(self, mod_jar, runtime):
        """Write the seed files and create the containers, without starting them."""
        # Another sandbox may have started while this run was building.
        self.require_free()
        self.claimed = True
        remove_owned()
        self.directory.parent.mkdir(parents=True, exist_ok=True)
        self.directory.mkdir(mode=0o700)
        for name in ("seed", "seed/config", "seed/mods", "forwarder"):
            (self.directory / name).mkdir(mode=0o700)

        properties = f"key={self.key}\nport={SYNC_LISTEN_PORT}\nbackup_schedule=none\n"
        write_private(self.directory / "seed/config/assembly-sync.properties", properties.encode())
        write_private(self.directory / "seed/mods/assembly-sync.jar", mod_jar.read_bytes())
        environment = f"RCON_PASSWORD={self.rcon_password}\n"
        write_private(self.directory / "secrets.env", environment.encode())
        compose = compose_file(self.directory, self.game_port, self.sync_port)
        write_private(self.directory / "compose.yaml", json.dumps(compose, indent=2).encode())

        subprocess.run(
            [
                str(runtime / "jdk/bin/javac"),
                "--release",
                "17",
                "-d",
                str(self.directory / "forwarder"),
                str(ROOT / "tests/GateForwarder.java"),
            ],
            timeout=600,
            check=True,
        )
        self._compose("create")
        self.volume_is_new = True

    def write_servers(self, site):
        """The run's `servers.json`, kept with the other secrets and outside its evidence."""
        path = self.directory / "servers.json"
        path.unlink(missing_ok=True)
        write_private(path, json.dumps(servers_file(site, self.sync_port, self.key)).encode())
        return path

    def write_world(self, archive):
        require_fresh_world(inspect("container", SERVER), self.volume_is_new)
        docker("cp", "-", f"{SERVER}:/data", stdin=archive)

    def start(self):
        self.volume_is_new = False
        self._compose("up", "-d", "--no-recreate")
        self._wait_for_sync()

    def require_own(self):
        require_own_server(inspect("container", SERVER), self.game_port, self.sync_port)

    def info(self):
        """The sync mod's info, asked of 127.0.0.1 and no proxy."""
        request = urllib.request.Request(
            f"http://{LOOPBACK}:{self.sync_port}/v1/info",
            headers={"Authorization": f"Bearer {self.key}"},
        )
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
        with opener.open(request, timeout=60) as answer:
            return json.load(answer)

    def console(self, *command):
        """One server command, over RCON from inside the gate's own container."""
        self.require_own()
        # Without `--`, rcon-cli reads a negative coordinate as one of its own flags.
        output = docker("exec", SERVER, "rcon-cli", "--", *command)
        return re.sub(r"\x1b\[[0-9;]*m|§.", "", output).strip()

    def configure(self, box):
        """Set the rules that stop the game changing blocks, and keep the capture's chunks loaded.

        `box` is the capture's chunk box. Returns what the server answers for each setting.
        """
        answers = {}
        for rule, value in GAME_RULES.items():
            self.console("gamerule", rule, value)
            answers[rule] = self.console("gamerule", rule)
            if not answers[rule].endswith(f": {value}"):
                raise RuntimeError(f"The server did not take {rule}: {answers[rule]}")
        self.console("weather", "clear")
        self.console("time", "set", "noon")
        answers["difficulty"] = self.console("difficulty")
        if not answers["difficulty"].endswith("Peaceful"):
            raise RuntimeError(f"The server is not peaceful: {answers['difficulty']}")

        for cz in range(box["cz"], box["cz"] + box["count_z"]):
            for cx in range(box["cx"], box["cx"] + box["count_x"], 256):
                last = min(cx + 255, box["cx"] + box["count_x"] - 1)
                corners = (cx * 16, cz * 16, last * 16, cz * 16)
                self.console("forceload", "add", *map(str, corners))
        return answers

    def require_settings(self, box):
        """The mod's own report must show random ticks off and every capture chunk forceloaded."""
        settings = self.info()["settings"]
        chunks = [
            [cx, cz]
            for cz in range(box["cz"], box["cz"] + box["count_z"])
            for cx in range(box["cx"], box["cx"] + box["count_x"])
        ]
        forced = settings["forceloaded"].get("minecraft:overworld", [])
        missing = [chunk for chunk in chunks if chunk not in forced]
        if settings["random_tick_speed"] != 0 or missing:
            raise RuntimeError(f"Unexpected server settings, chunks not forced {missing}")
        return settings

    @contextmanager
    def grown_by(self, player, speed, position):
        """Have the game tick blocks at random while the block runs, `speed` in each chunk section
        and tick, around a player at `position`. The game does so only near a player who isn't a
        spectator."""
        x, y, z = position
        player.require_present()
        self._told(("gamemode", "creative", player.name), "Creative Mode")
        self._told(("tp", player.name, str(x), str(y), str(z)), "Teleported")
        try:
            self._told(("gamerule", "randomTickSpeed", str(speed)), f": {speed}")
            yield
            player.require_present()
        finally:
            self._told(("gamerule", "randomTickSpeed", "0"), ": 0")

    def _told(self, command, expected):
        answer = self.console(*command)
        if expected not in answer:
            raise RuntimeError(f"The server did not take {' '.join(command)}: {answer}")

    def wait_ticks(self, count):
        """Wait until the server's game time has advanced by `count` ticks."""
        first = self.info()["tick"]
        latest, moved = first, time.monotonic()
        while latest - first < count:
            time.sleep(min(10, max(1, (count - (latest - first)) / 20)))
            now = self.info()["tick"]
            if now > latest:
                latest, moved = now, time.monotonic()
            elif time.monotonic() - moved > STALL_TIMEOUT_SECONDS:
                raise TimeoutError(f"The server's tick has stayed at {now}")
        return {"asked": count, "from_tick": first, "to_tick": latest}

    def log(self):
        if not (self.directory / "compose.yaml").is_file():
            return ""
        result = subprocess.run(
            ["docker", "logs", SERVER],
            capture_output=True,
            timeout=600,
            check=False,
            start_new_session=True,
        )
        text = (result.stdout + result.stderr).decode(errors="replace")
        return scrub(text, self.secrets)

    def _compose(self, *arguments):
        docker(
            "compose",
            "--project-name",
            PREFIX,
            "--file",
            str(self.directory / "compose.yaml"),
            *arguments,
        )

    def _wait_for_sync(self):
        deadline = time.monotonic() + START_TIMEOUT_SECONDS
        print("waiting for the sandbox server", flush=True)
        while time.monotonic() < deadline:
            detail = inspect("container", SERVER)
            if not detail["State"]["Running"]:
                raise RuntimeError("The sandbox server stopped while starting, see server.log")
            self.require_own()
            try:
                return self.info()
            except (urllib.error.URLError, http.client.HTTPException, OSError, ValueError):
                time.sleep(5)
        raise TimeoutError("The sandbox server did not answer in time, see server.log")
