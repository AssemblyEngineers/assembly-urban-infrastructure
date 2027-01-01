"""The gate's Studio run: Studio builds the whole site with the pointer, applies it to a sandbox
and rolls it back, and the world is compared from outside.

The sandbox test of the Studio module drives the window. It stops after the apply, until this has
captured the world, and it leaves a marker for each thing it did.
"""

import json
import shutil
import signal
import subprocess
import time
import traceback
from types import SimpleNamespace

from fixture_capture import planned_cells
from fixture_publication import private_site
from fixture_runtime import PIN, ROOT
from fixture_world import receipts, state
from gate_capture import Capture
from gate_cases import PASS
from gate_diff import connection_updates, differences, planned_contents
from gate_engine import BUILD_TIMEOUT_SECONDS, GateFailure, Session, build_fixture
from gate_evidence import new_run_directory, scrub, timestamp
from gate_mod import sync_mod
from gate_rules import servers_file
from gate_run import (
    RUNS,
    SETTLE_TICKS,
    WORK,
    Interrupted,
    Interruptions,
    find,
    finish,
    harness_revision,
    listed,
    start_world,
    strays,
)
from gate_sandbox import IMAGE, Sandbox, write_private
import studio_host_site

# It expects what the passing cases do, and there is nowhere to walk afterwards.
CASE = SimpleNamespace(name="studio", expect=PASS, cameras=())
# What the test leaves when the apply is done and when the rollback is, and what it waits for.
APPLIED, CAPTURED, ROLLED_BACK = "applied", "captured", "rolled-back"
# The box over the crest of the site's weir and along its lower channel. The upper water runs over
# the crest once the blocks stand, so cells in it that are to be air can hold running water.
WATER_WITHIN = ((56, -2, 47), (66, 1, 49))


def city_site(site):
    """The city's ground with its road and nothing built, and the capture it was solved against."""
    with private_site(ROOT / "build/fixture") as fixture:
        studio_host_site.city(fixture, site)
    (snapshot,) = (state(site) / "snapshots").glob("*.json")
    world = json.loads(snapshot.read_bytes())
    # Studio picks its world and registry itself, so it may find only the sandbox's own.
    for folder in ("registry", "snapshots"):
        shutil.rmtree(state(site) / folder)
    return world


def studio_folder(sandbox, ground):
    """What the test opens: a copy of the site, and a `servers.json` that names the sandbox.

    It holds the sandbox's key, so it is kept with the other secrets and removed with them.
    """
    folder = sandbox.directory / "studio"
    shutil.copytree(ground, folder / "ground")
    (folder / "state").mkdir(mode=0o700)
    # The test copies the ground to `site` and opens that.
    named = servers_file((folder / "site").resolve(), sandbox.sync_port, sandbox.key)
    write_private(folder / "state/servers.json", json.dumps(named).encode())
    return folder


def drive(folder, checkout, while_applied):
    """Run the sandbox test, calling `while_applied` while it waits with the site applied.

    Returns Gradle's exit status. Its output stays in `folder` until the secrets are taken out.
    """
    command = [str(ROOT / "gradlew"), "--console=plain", "studioSandboxTest"]
    command.append(f"-PstudioSandbox={folder}")
    if checkout:
        command.append(f"-PstudioCheckout={checkout}")
    captured = False
    with (folder / "gradle.log").open("wb") as output:
        process = subprocess.Popen(command, cwd=ROOT, stdout=output, stderr=subprocess.STDOUT)
        try:
            deadline = time.monotonic() + BUILD_TIMEOUT_SECONDS
            while process.poll() is None:
                if not captured and (folder / APPLIED).exists():
                    while_applied()
                    (folder / CAPTURED).touch()
                    captured = True
                if time.monotonic() > deadline:
                    raise TimeoutError("The sandbox test did not end")
                time.sleep(1)
        finally:
            stop(process)
    return process.returncode


def stop(process):
    """End Gradle's client, which cancels its build. The daemon stays."""
    if process.poll() is not None:
        return
    process.terminate()
    try:
        process.wait(timeout=60)
    except subprocess.TimeoutExpired:
        process.kill()
        process.wait()


def require_done(folder, status, log):
    """A test that was skipped or ended early exits as a passing one does, so ask for both."""
    missing = [name for name in (APPLIED, ROLLED_BACK) if not (folder / name).exists()]
    if status or missing:
        unmade = f", without {' and '.join(missing)}" if missing else ""
        raise GateFailure(f"The sandbox test exited with {status}{unmade}, see {log}")


def ran_water(change):
    """Whether water running on from the weir accounts for a cell that isn't as it should be. Water
    that is planned and missing isn't accounted for, nor is a source that isn't planned."""
    position, wanted, held = change
    low, high = WATER_WITHIN
    inside = all(low[axis] <= position[axis] <= high[axis] for axis in range(3))
    runs = held["block"] == "minecraft:water" and held["properties"].get("level", "0") != "0"
    return inside and wanted["block"] == "minecraft:air" and runs


def judge_applied(site, before, applied, result):
    """The world has to hold each cell the saved plan writes, and no other change but the water
    that runs on from the weir. A block beside the plan that only changed how it connects is listed
    and isn't counted."""
    (plan,) = (state(site) / "plans").iterdir()
    planned = planned_contents(planned_cells(plan))
    if not planned:
        raise GateFailure("The plan writes nothing")
    left, wrong = strays(before, applied, planned)
    running = [one for one in left + wrong if ran_water(one)]
    left = [one for one in left if not ran_water(one)]
    wrong = [one for one in wrong if not ran_water(one)]
    result["plan"] = {"id": plan.name, "cells": len(planned)}
    result["applied_changes"] = listed(differences(before, applied))
    result["connection_updates"] = list(connection_updates(before, applied, planned).values())
    result["running_water"] = listed(running)
    if left:
        result["unplanned"] = listed(left)
        find(result, "other_change", f"{len(left)} blocks changed without the plan")
    if wrong:
        result["unlike_plan"] = listed(wrong)
        find(result, "unapplied", f"{len(wrong)} cells are not as the plan writes them")


def require_water(result):
    """A weir with no water over it would pass the comparison without having been run."""
    if not result["running_water"]["count"]:
        find(result, "dry", "No water ran on from the weir")


def judge_restored(before, restored, result):
    changed = differences(before, restored)
    result["restored"] = listed(changed)
    if changed:
        find(result, "restore", f"{len(changed)} cells differ from the start after the rollback")


def keep_evidence(site, directory):
    """The plan and the receipts Studio saved, which go when the sandbox is removed."""
    for saved, name in ((state(site) / "plans", "plans"), (receipts(site), "receipts")):
        if saved.is_dir():
            shutil.copytree(saved, directory / "studio-site" / name)


def first_capture(session, world, result):
    """What the server loaded, which the test plans against and the end is compared with."""
    before = session.capture("before")
    loaded = differences(Capture(world), before)
    result["world"]["differences_from_capture"] = listed(loaded)
    if loaded:
        raise GateFailure(f"The server loaded {len(loaded)} cells other than the capture's")
    return before


def build_and_compare(session, sandbox, before, folder, checkout, result):
    directory = session.site.parent

    def capture_applied():
        sandbox.wait_ticks(SETTLE_TICKS)
        applied = session.capture("applied")
        judge_applied(folder / "site", before, applied, result)
        require_water(result)

    log = directory / "studio.log"
    print("driving Studio, log in", log, "when it ends", flush=True)
    try:
        status = drive(folder, checkout, capture_applied)
    finally:
        output = folder / "gradle.log"
        if output.is_file():
            text = output.read_text(encoding="utf-8", errors="replace")
            log.write_text(scrub(text, sandbox.secrets), encoding="utf-8")
        keep_evidence(folder / "site", directory)
    require_done(folder, status, log)
    sandbox.wait_ticks(SETTLE_TICKS)
    judge_restored(before, session.capture("restored"), result)


def run_studio(runtime, options):
    """Run it and return its result file and whether it passed."""
    directory = new_run_directory(RUNS, CASE.name)
    result = {
        "case": CASE.name,
        "expects": CASE.expect,
        "started": timestamp(),
        "findings": [],
        "wait_ticks": SETTLE_TICKS,
        "engine_revision": PIN["revision"],
        "image": IMAGE,
    }
    sandbox = Sandbox(options.game_port, options.sync_port)
    interruptions = Interruptions()
    interruptions.install()
    signal.alarm(options.timeout)

    try:
        with interruptions.interruptible():
            result["harness"] = harness_revision()
            sandbox.require_free()
            build_fixture(directory / "fixtureSite.log")
            mod, digest = sync_mod(WORK, options.engine_source)
            result["sync_mod_sha256"] = digest
            world = city_site(directory / "site")

            start_world(sandbox, world, runtime, mod, result)
            servers = sandbox.write_servers((directory / "site").resolve())
            session = Session(runtime, directory, servers, world["box"])
            session.fetch_registry()
            before = first_capture(session, world, result)
            folder = studio_folder(sandbox, session.site)
            build_and_compare(session, sandbox, before, folder, options.studio_checkout, result)
    except (Exception, Interrupted) as failure:
        find(result, "error", f"{type(failure).__name__}: {failure}")
        result["traceback"] = traceback.format_exc()
    finally:
        signal.alarm(0)
        path = finish(directory, sandbox, CASE, result, interruptions, False)
    return path, result
