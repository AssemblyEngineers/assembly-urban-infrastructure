"""Run the runtime's `ae` in a fixture site."""

import json
import subprocess

from fixture_capture import world
from fixture_world import command, full, local


# Ends a command that hangs. The checks run side by side, on GitHub with four cores between them, so
# this is far more than one takes when nothing else runs.
TIMEOUT = 600


def run(ae, site, *args, expect=0, timeout=TIMEOUT):
    result = subprocess.run(
        [str(ae), "--json", *command(args)],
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
    return [named(json.loads(line)) for line in result.stdout.splitlines()]


def named(event):
    """An event with its elements named as the designs name them, without the assembly."""
    if "element" in event:
        event["element"] = local(event["element"])
    for finding in event.get("findings", []):
        # A finding about a kit file names the file, which belongs to no assembly.
        if "name" in finding:
            finding["name"] = finding["name"].removeprefix(full(""))
    return event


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


def refused_over_a_conflict(ae, site, inputs, *names):
    """Solving every pending element together is refused, and the message names each of these
    elements as one that sets a cell another sets too."""
    event = run(ae, site, "solve", "--stale", *inputs, expect=1)[-1]
    assert event["event"] == "refused", event
    found = [(one["code"], one["cause"]) for one in event["findings"]]
    assert found == [("AE8026", "solver_failed")], event
    told = json.dumps(event)
    for name in names:
        said = f"The element {full(name)} and another element set one cell, and they conflict"
        assert said in told, (name, event)
