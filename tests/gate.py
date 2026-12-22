"""The manual live gate: `python3 -E -B tests/gate.py run <case>`. README.md explains it.

It is not part of `check` or `build`, and CI does not run it.
"""

import argparse
from contextlib import contextmanager
import fcntl
import os
from pathlib import Path
import sys
import tempfile

from fixture_runtime import PIN, RuntimeRefused, validate_runtime
from gate_cases import CASES
from gate_rules import PREFIX, Refused
from gate_run import run_case
from gate_sandbox import remove_owned

GAME_PORT = 25590
SYNC_PORT = 28790
REFUSED_EXIT = 2


@contextmanager
def machine_lock():
    """One gate command at a time, from whichever checkout: they all use the same names."""
    path = Path(tempfile.gettempdir()) / f"{PREFIX}.lock"
    with path.open("a") as held:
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


def arguments(argv):
    parser = argparse.ArgumentParser(prog="gate.py", description=__doc__.splitlines()[0])
    commands = parser.add_subparsers(dest="command", required=True)

    run = commands.add_parser("run", help="run one case on a new sandbox")
    run.add_argument("case", choices=sorted(CASES))
    run.add_argument("--leave-up", action="store_true", help="keep the server up to walk it")
    run.add_argument("--wait-ticks", type=int, help="game ticks to wait, instead of the case's")
    run.add_argument(
        "--engine-source",
        help="Engine repository to clone the pinned revision from, a path or a URL; "
        "by default assembly-engine beside this repository",
    )
    run.add_argument("--game-port", type=int, default=GAME_PORT)
    run.add_argument("--sync-port", type=int, default=SYNC_PORT)
    run.add_argument(
        "--timeout", type=int, default=7200, help="seconds before the run stops and rolls back"
    )

    commands.add_parser("down", help="remove the sandbox a run left up")
    return parser.parse_args(argv)


def main(argv):
    options = arguments(argv)
    with machine_lock():
        if options.command == "down":
            print("removed", ", ".join(remove_owned()) or "nothing")
            return 0

        path, result = run_case(CASES[options.case], pinned_runtime(), options)
        for failure in result["failures"]:
            print("failed:", failure)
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
