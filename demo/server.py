"""The demo world: `python3 -B demo/server.py up` builds it, `down` removes it.

It is a server of its own beside the live gate's, with the gate's code under other names, so
neither can touch the other. `down` keeps what players said, and `notes` prints it. `where` finds
the place and stop of a screenshot by its file name.
"""

import argparse
from datetime import datetime
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys

DEMO = Path(__file__).resolve().parent
sys.path.insert(0, str(DEMO.parent / "tests"))

import gate_rules  # noqa: E402

# These names decide what a sandbox owns and removes, so they are set before anything reads them.
gate_rules.PREFIX = "urban-infrastructure-demo"
gate_rules.LABEL = "org.assemblyengine.urban-infrastructure-demo"
gate_rules.CHECKOUT_LABEL = gate_rules.LABEL + ".checkout"
gate_rules.SERVER = gate_rules.PREFIX
gate_rules.FORWARDER = gate_rules.PREFIX + "-sync"
gate_rules.VOLUME = gate_rules.PREFIX + "-data"
gate_rules.NETWORK = gate_rules.PREFIX
gate_rules.DOWN = "python3 -B demo/server.py down"

from fixture_runtime import RuntimeRefused  # noqa: E402
from fixture_world import assembly
import gate_sandbox  # noqa: E402
from gate import pinned_runtime  # noqa: E402
from gate_engine import Session, build_fixture, prepare_site  # noqa: E402
from gate_mod import sync_mod  # noqa: E402
from gate_save import world_archive  # noqa: E402
import everything  # noqa: E402
import land  # noqa: E402
import tour  # noqa: E402

GAME_PORT, SYNC_PORT = 25600, 28800
# Outside the checkout, which may be removed while the server runs.
HOME = Path.home() / ".local/state/urban-infrastructure-demo"
RECORD = HOME / "record"
WALK = RECORD / "walk.jsonl"
RECORDER_IMAGE = (
    "python@sha256:2dafa4c95926379dcc636436837cce19e084c7c42cf65f141e011529febca06e"
)
# A screenshot further than this from a recorded place was not taken on the server.
NEAR_SECONDS = 5

gate_sandbox.DIRECTORY = HOME / "sandbox"
gate_compose_file = gate_sandbox.compose_file


def compose_file(directory, game_port, sync_port, version, online):
    """The gate's project with the recorder beside it, which comes back after a restart."""
    compose = gate_compose_file(directory, game_port, sync_port)
    services = compose["services"]
    services["minecraft"]["environment"] = {
        **gate_sandbox.SERVER_SETTINGS,
        "MOTD": "Urban Infrastructure demo",
        "VIEW_DISTANCE": "18",
        "ONLINE_MODE": "true" if online else "false",
    }
    services["recorder"] = {
        "image": RECORDER_IMAGE,
        "container_name": gate_rules.PREFIX + "-recorder",
        "labels": services["minecraft"]["labels"],
        "depends_on": ["minecraft"],
        "env_file": services["minecraft"]["env_file"],
        "environment": {"VERSION": version, "PYTHONUNBUFFERED": "1"},
        "command": ["python3", "-B", "/recorder/recorder.py"],
        "volumes": ["data:/data:ro", f"{directory / 'recorder'}:/recorder:ro", f"{RECORD}:/record"],
    }
    for service in services.values():
        service["restart"] = "unless-stopped"
    return compose


def version_shown():
    """The commit the world is built from, with a plus where the checkout has changes on it."""

    def git(*arguments):
        command = ["git", "-C", str(DEMO), *arguments]
        return subprocess.run(command, capture_output=True, text=True, check=True).stdout

    return git("rev-parse", "HEAD")[:7] + ("+" if git("status", "--porcelain") else "")


def up(online, engine_source=None):
    """Build the world and open the server. One that fails on the way is taken down again."""
    if engine_source:
        gate_rules.require_no_credentials(engine_source)
    sandbox = gate_sandbox.Sandbox(GAME_PORT, SYNC_PORT)
    # Before anything is written, since the files of a world that stands are in the same place.
    sandbox.require_free()
    try:
        build(sandbox, online, engine_source)
    except BaseException:
        if sandbox.claimed:
            (HOME / "server.log").write_text(sandbox.log(), encoding="utf-8")
            gate_sandbox.remove_owned()
            print("The server was removed again. Its log is", HOME / "server.log", file=sys.stderr)
        raise


def build(sandbox, online, engine_source):
    runtime, version = pinned_runtime(), version_shown()
    HOME.mkdir(parents=True, exist_ok=True, mode=0o700)
    RECORD.mkdir(exist_ok=True)
    build_fixture(HOME / "build.log")
    mod, _ = sync_mod(DEMO.parent / "build/gate", engine_source)
    work = HOME / "work"
    shutil.rmtree(work, ignore_errors=True)
    work.mkdir()
    designs = sorted((DEMO / "designs").glob("*.ae"))
    prepare_site(work / "site", [*designs, *everything.write(work / "moved")])
    kits = assembly(work / "site") / "data/kits"
    shutil.copyfile(DEMO / "designs/timber.aekit", kits / "timber.aekit")

    gate_sandbox.compose_file = lambda directory, game, sync: compose_file(
        directory, game, sync, version, online
    )
    world = land.world()
    recorder = gate_sandbox.DIRECTORY / "recorder"
    make = sandbox._compose

    def with_recorder(*arguments):
        # The bind mount has to exist before Docker makes one of its own.
        recorder.mkdir(exist_ok=True)
        shutil.copyfile(DEMO / "recorder.py", recorder / "recorder.py")
        make(*arguments)

    sandbox._compose = with_recorder
    sandbox.create(mod, runtime)
    sandbox.write_world(world_archive(world))
    sandbox.write_world(tour.datapack(version, answered()))
    sandbox.start()
    sandbox.configure(world["box"])

    session = Session(runtime, work, sandbox.write_servers((work / "site").resolve()), world["box"])
    session.fetch_registry()
    session.capture("before")
    plan = session.plan("before")
    answer = session.apply(plan.id)
    if answer["event"] != "finished":
        raise SystemExit(f"ae apply did not finish: {json.dumps(answer)}")
    print(f"{len(plan.cells)} cells built from {version}, open at 127.0.0.1:{GAME_PORT}")


def entries():
    if not WALK.is_file():
        return []
    return [json.loads(line) for line in WALK.read_text(encoding="utf-8").splitlines()]


def answered():
    """The titles of the stops that somebody has answered for."""
    numbers = {entry["stop"] for entry in entries() if entry["kind"] == "answer"}
    return {title(number) for number in numbers}


def title(number):
    """The title of a stop of the record, which this checkout may not have."""
    if not number:
        return "start"
    return tour.STOPS[number - 1].title if number <= len(tour.STOPS) else "unknown"


def described(entry):
    stop = entry.get("stop")
    name = f"{stop} {title(stop)}" if stop else title(stop)
    at = " ".join(map(str, entry.get("at", ())))
    look = " ".join(map(str, entry.get("look", ())))
    return f"{name} | at {at} | yaw and pitch {look} | {entry['version']}"


def notes():
    for entry in entries():
        if entry["kind"] != "place":
            when = datetime.fromtimestamp(entry["time"]).strftime("%Y-%m-%d %H:%M:%S")
            print(f"{when} | {entry['words']} | {described(entry)}")


def where(screenshot):
    """The place recorded nearest to the local time in a screenshot's name, for each player."""
    taken = datetime.strptime(Path(screenshot).name[:19], "%Y-%m-%d_%H.%M.%S").timestamp()
    nearest = {}
    for entry in entries():
        away = abs(entry["time"] - taken)
        if entry["kind"] == "place" and away <= NEAR_SECONDS:
            player = entry["player"]
            nearest[player] = min(nearest.get(player, (away, entry)), (away, entry), key=nearer)
    if not nearest:
        raise SystemExit("Nobody was on the demo server when that was taken")
    for player, (_, entry) in sorted(nearest.items()):
        print(f"{player} | {described(entry)}")


def nearer(found):
    return found[0]


def main(argv):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    commands = parser.add_subparsers(dest="command", required=True)
    start = commands.add_parser("up", help="build the world and start the server")
    start.add_argument("--offline", action="store_true", help="take players without an account")
    start.add_argument(
        "--engine-source",
        help="Engine repository to clone the pinned revision from, a path or a URL; "
        "by default assembly-engine beside this repository",
    )
    commands.add_parser("down", help="remove the server, and keep what players said")
    commands.add_parser("notes", help="print what players said, with where they stood")
    commands.add_parser("where", help="find a screenshot's place").add_argument("screenshot")
    options = parser.parse_args(argv)
    if options.command == "up":
        try:
            up(not options.offline, options.engine_source)
        except (gate_rules.Refused, RuntimeRefused) as refusal:
            raise SystemExit(str(refusal)) from None
    elif options.command == "down":
        print("removed", ", ".join(gate_sandbox.remove_owned()) or "nothing")
    elif options.command == "notes":
        notes()
    else:
        where(options.screenshot)


if __name__ == "__main__":
    os.umask(0o077)
    main(sys.argv[1:])
