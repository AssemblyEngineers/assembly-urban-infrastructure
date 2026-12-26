"""What the gate owns, and what it refuses to touch. Nothing here runs Docker or opens a socket."""

from dataclasses import dataclass
import os

PREFIX = "urban-infrastructure-gate"
LABEL = "org.assemblyengine.urban-infrastructure-gate"
CHECKOUT_LABEL = LABEL + ".checkout"
PROJECT_LABEL = "com.docker.compose.project"
LOOPBACK = "127.0.0.1"
# The command that removes what these names own.
DOWN = "python3 -E -B tests/gate.py down"

SERVER = PREFIX
FORWARDER = PREFIX + "-sync"
VOLUME = PREFIX + "-data"
NETWORK = PREFIX

GAME_PORT = "25565/tcp"
FORWARD_PORT = "28742/tcp"


class Refused(RuntimeError):
    """The gate will not go on. The message says what it found and leaves it as it is."""


@dataclass(frozen=True)
class Resource:
    """A container, volume or network that bears one of the gate's names or its compose project."""

    kind: str
    name: str
    labels: dict
    running: bool = False

    def owned(self):
        return self.labels.get(LABEL) == "true"


def require_unclaimed(resources):
    """A new sandbox may replace only stopped leftovers that carry the harness's own label."""
    foreign = [f"{one.kind} {one.name}" for one in resources if not one.owned()]
    if foreign:
        raise Refused(
            f"Refusing to start: {', '.join(foreign)} exists without the label {LABEL}, so the "
            "gate did not make it and will not touch it."
        )
    running = [one.name for one in resources if one.running]
    if running:
        raise Refused(
            f"A sandbox is already running ({', '.join(running)}). Remove it with `{DOWN}`."
        )


def require_no_credentials(source):
    """An Engine source with a user, password or token in it would reach logs and evidence.

    A path that exists here holds none. In anything else `@` can follow a user or password and `?`
    can start a query that carries a token, so both are refused.
    """
    text = str(source)
    if not os.path.exists(text) and ("@" in text or "?" in text):
        # The message must not repeat the source.
        raise Refused(
            "Refusing an --engine-source that holds @ or ? and is not a local path, since it may "
            "hold a user, password or token. Use a Git credential helper, or a host alias in the "
            "SSH configuration."
        )


def require_local_docker(endpoint):
    """A remote daemon would publish the sandbox's loopback ports on another machine."""
    if not endpoint.startswith("unix://"):
        raise Refused(f"Refusing a Docker endpoint that is not a local socket: {endpoint}")


def require_own_server(inspect, game_port, sync_port):
    """The server must be the gate's own running container, published on 127.0.0.1 alone."""
    labels = inspect["Config"]["Labels"] or {}
    if inspect["Name"].lstrip("/") != SERVER or labels.get(LABEL) != "true":
        raise Refused(f"Refusing a server that is not the gate's own: {inspect['Name']}")
    if labels.get(PROJECT_LABEL) != PREFIX or not inspect["State"]["Running"]:
        raise Refused("The gate's server is not running in its compose project")

    published = {
        port: [(one["HostIp"], one["HostPort"]) for one in bindings]
        for port, bindings in (inspect["NetworkSettings"]["Ports"] or {}).items()
        if bindings
    }
    expected = {
        GAME_PORT: [(LOOPBACK, str(game_port))],
        FORWARD_PORT: [(LOOPBACK, str(sync_port))],
    }
    if published != expected:
        raise Refused(f"The gate's server must publish only {expected}, not {published}")


def require_fresh_world(inspect, volume_is_new):
    """The save may be written only into a volume no server has ever been started on."""
    state = inspect["State"]
    if not volume_is_new or state["Status"] != "created" or state["Running"]:
        raise Refused("The world save can only be written before the server's first start")


def servers_file(site, port, key):
    """The `servers.json` of a run: this one sandbox, for this one site. It names no host."""
    return {"gate": {"key": key, "port": port, "sandbox": True, "sites": [str(site)]}}
