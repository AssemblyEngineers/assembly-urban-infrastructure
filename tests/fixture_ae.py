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


def approved(ae, site, inputs, results):
    """Give the results of one solve as an editor would take them.

    A solve that asked what stood somewhere before guards its offers, and the last guard names the
    whole review. The Engine has to approve that review against the site before a file is written,
    and the guards write nothing themselves.
    """
    offers = [result.get("edit") for result in results.values()]
    if not any(edit and edit["documentChanges"][-1]["kind"] == "solveGuard" for edit in offers):
        return results
    review = {"offers": list(results.values()), "open": {}}
    checked = subprocess.run(
        [str(ae), "--json", "check-solve", *inputs], input=json.dumps(review), cwd=site,
        capture_output=True, text=True, timeout=TIMEOUT, check=False)
    assert checked.returncode == 0, checked.stdout + checked.stderr
    assert json.loads(checked.stdout)["event"] == "approved", checked.stdout
    return {
        name: {**result, "edit": {"documentChanges": [
            change for change in result["edit"]["documentChanges"]
            if change["kind"] != "solveGuard"]}} if result.get("edit") else result
        for name, result in results.items()
    }
