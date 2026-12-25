"""Run the runtime's `ae` in a fixture site."""

import json
import subprocess

from fixture_capture import world


# Ends a command that hangs. The checks run side by side, on GitHub with four cores between them, so
# this is far more than one takes when nothing else runs.
TIMEOUT = 600


def run(ae, site, *args, expect=0, timeout=TIMEOUT):
    result = subprocess.run(
        [str(ae), "--json", *args],
        cwd=site,
        capture_output=True,
        text=True,
        timeout=timeout,
        check=False,
    )
    # A launcher that never starts also exits 1, and says why on stderr alone.
    if result.returncode != expect or not result.stdout.strip():
        raise AssertionError(
            f"{args}: wanted {expect} and events, got {result.returncode}\n"
            f"{result.stdout}\n{result.stderr}"
        )
    return [json.loads(line) for line in result.stdout.splitlines()]


def selectors(site):
    registry, snapshot = world(site)
    return ("--registry", registry, "--snapshot", snapshot)


def solve_stale(ae, site, inputs, timeout=TIMEOUT):
    """Solve every pending element, and give each result by element name in the order they ran."""
    events = run(ae, site, "solve", "--stale", *inputs, timeout=timeout)
    assert events[-1]["event"] == "finished", events[-1]
    names = [event["element"] for event in events if event["event"] == "job"]
    # The dict below would hide an element that was solved twice.
    assert len(set(names)) == len(names), names
    return dict(zip(names, events[-1]["review"], strict=True))
