"""The manual live gate: `python3 -E -B tests/gate.py run <case>`, or `studio` to have Studio drive
it. docs/reference.md explains both.

It is not part of `check` or `build`, and CI does not run it.
"""

import argparse
from contextlib import contextmanager
import fcntl
import os
from pathlib import Path
import sys

from fixture_runtime import PIN, RuntimeRefused, validate_runtime
from gate_cases import CASES, MIN_WAIT_TICKS
from gate_rules import PREFIX, Refused, require_no_credentials
from gate_run import run_case
from gate_sandbox import remove_owned
from gate_studio import run_studio

GAME_PORT = 25590
SYNC_PORT = 28790
REFUSED_EXIT = 2
# A fixed path: the temporary directory differs between shells, and each would get its own lock.
LOCK = Path(f"/tmp/{PREFIX}-{os.getuid()}.lock")


@contextmanager
def machine_lock():
    """One gate command at a time, from whichever checkout: they all use the same names."""
    flags = os.O_WRONLY | os.O_APPEND | os.O_CREAT | os.O_NOFOLLOW
    with os.fdopen(os.open(LOCK, flags, 0o600), "a") as held:
        try:
            fcntl.flock(held, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            raise Refused("Another gate command is running") from None
        yield


def pinned_runtime():
    """The runtime `fixtureSite` uses: `AE_RUNTIME`, or the pin's path below the home directory."""
    runtime = Path(os.environ.get("AE_RUNTIME") or Path.home() / PIN["path"])
    validate_runtime(runtime)
    return runtime


def wait_ticks(text):
    number = int(text)
    if number < MIN_WAIT_TICKS:
        raise argparse.ArgumentTypeError(
            f"must be at least {MIN_WAIT_TICKS}, because lava takes 30 ticks for a step"
        )
    return number


def arguments(argv):
    # A line that cannot be read may hold an Engine source with a password or token in it.
    private = any("@" in one or "?" in one for one in argv)

    class Parser(argparse.ArgumentParser):
        def error(self, message):
            if private:
                message = "the command line holds @ or ? and could not be read, so none is repeated"
            super().error(message)

    parser = Parser(prog="gate.py", description=__doc__.splitlines()[0])
    commands = parser.add_subparsers(dest="command", required=True)

    run = commands.add_parser("run", help="run one case on a new sandbox")
    run.add_argument("case", choices=sorted(CASES))
    run.add_argument("--leave-up", action="store_true", help="keep the server up to walk it")
    run.add_argument(
        "--wait-ticks", type=wait_ticks, help="game ticks to wait, instead of the case's"
    )

    studio = commands.add_parser(
        "studio", help="have Studio build the whole site by mouse, apply it and roll it back"
    )
    studio.add_argument(
        "--studio-checkout",
        help="the built Studio checkout at the pin, as `-PstudioCheckout` takes",
    )

    for one in (run, studio):
        one.add_argument(
            "--engine-source",
            help="Engine repository to clone the pinned revision from, a path or a URL; "
            "by default assembly-engine beside this repository",
        )
        one.add_argument("--game-port", type=int, default=GAME_PORT)
        one.add_argument("--sync-port", type=int, default=SYNC_PORT)
        one.add_argument(
            "--timeout", type=int, default=7200, help="seconds before the run stops and rolls back"
        )

    commands.add_parser("down", help="remove the sandbox a run left up")
    return parser.parse_args(argv)


def main(argv):
    options = arguments(argv)
    if options.command != "down" and options.engine_source:
        require_no_credentials(options.engine_source)
    with machine_lock():
        if options.command == "down":
            print("removed", ", ".join(remove_owned()) or "nothing")
            return 0

        if options.command == "studio":
            path, result = run_studio(pinned_runtime(), options)
        else:
            path, result = run_case(CASES[options.case], pinned_runtime(), options)
        for failure in result["failures"]:
            print("failed:", failure)
        if result["passed"]:
            for finding in result["findings"]:
                print("expected:", finding["message"])
        print("passed" if result["passed"] else "failed", path)
        if result["walk"]["left_up"]:
            print("the server is up at", result["walk"]["address"], "until `gate.py down`")
        return 0 if result["passed"] else 1


if __name__ == "__main__":
    try:
        sys.exit(main(sys.argv[1:]))
    except (Refused, RuntimeRefused) as refusal:
        print(refusal, file=sys.stderr)
        sys.exit(REFUSED_EXIT)
