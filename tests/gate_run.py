"""The steps every case goes through, and what goes into its result file.

A run that fails, is interrupted or times out still rolls back what it applied, writes the failure
into its result and stops its containers, unless it was asked to leave them up.
"""

from contextlib import contextmanager
import os
import signal
import traceback

from fixture_capture import canonical
from fixture_runtime import PIN, ROOT, sha
from gate_capture import Capture
from gate_cases import require_margin
from gate_diff import differences, other_changes, planned_contents, water_diff
from gate_engine import GateFailure, Session, prepare_site
from gate_evidence import new_run_directory, timestamp, write_result
from gate_mod import git, sync_mod
from gate_rules import LOOPBACK
from gate_save import world_archive
from gate_sandbox import IMAGE, Sandbox, remove_owned

WORK = ROOT / "build/gate"
RUNS = WORK / "runs"
# Long enough for flowing water that has lost its source to drain away.
SETTLE_TICKS = 400
LISTED_CELLS = 1000


class Interrupted(BaseException):
    """A signal or the run's time limit. It passes every `except Exception` on the way out."""


class Interruptions:
    """Raise once on the first signal, and let cleanup finish whatever arrives after it."""

    SIGNALS = (signal.SIGINT, signal.SIGTERM, signal.SIGHUP, signal.SIGALRM)

    def __init__(self):
        self.received = None
        self.raised = False
        self.held = 0

    def install(self):
        for number in self.SIGNALS:
            signal.signal(number, self.handle)

    def handle(self, number, _frame):
        self.received = self.received or signal.Signals(number).name
        if self.held or self.raised:
            # `print` cannot be entered again, and the signal may have arrived inside one.
            os.write(2, f"{self.received} received, finishing cleanup first\n".encode())
            return
        self.raised = True
        raise Interrupted(self.received)

    @contextmanager
    def held_off(self):
        """Let a step that must not be cut in half finish, and raise what arrived during it."""
        self.held += 1
        try:
            yield
        finally:
            self.held -= 1
        if self.received and not self.held and not self.raised:
            self.raised = True
            raise Interrupted(self.received)


def listed(changes):
    """The count of changed cells and the first of them."""
    return {
        "count": len(changes),
        "first": [
            {"at": list(at), "before": before, "after": after}
            for at, before, after in changes[:LISTED_CELLS]
        ],
    }


def judge(case, water, check):
    """Why the applied world does not satisfy the case, one line for each reason."""
    failures = []
    if water["unplanned"]:
        failures.append(
            f"{len(water['unplanned'])} water or lava cells changed without the plan"
        )
    if case.water_diff_must_be_empty and water["planned"]:
        failures.append(
            f"The plan writes {len(water['planned'])} water or lava cells, and the case allows none"
        )
    if check.get("verdict") != "landed":
        failures.append(f"ae check answered {check.get('verdict', check['event'])}")
    return failures


def attempt(result, step, action, *arguments):
    """Run a cleanup step, and record its failure without losing the steps after it."""
    try:
        action(*arguments)
    except Exception as error:
        result["failures"].append(f"The {step} failed: {type(error).__name__}: {error}")


def apply(session, sandbox, plan, interruptions):
    """Apply the plan. A signal waits for the answer, so no receipt is left half known."""
    sandbox.require_own()
    with interruptions.held_off():
        return session.apply(plan.id)


def apply_and_compare(session, sandbox, case, before, plan, result, interruptions):
    """Apply the plan, wait in game time and compare the world with what the plan says."""
    planned = planned_contents(plan.cells)
    result["apply"] = apply(session, sandbox, plan, interruptions)
    if result["apply"]["event"] != "finished":
        raise GateFailure("ae apply did not finish, see `apply`")

    print(f"waiting {result['wait_ticks']} ticks of game time", flush=True)
    result["waited"] = sandbox.wait_ticks(result["wait_ticks"])
    after = session.capture("after")
    result["water"] = {"box": case.box, **water_diff(before, after, case.box, planned)}
    result["other_changes"] = other_changes(before, after, case.box, planned)
    result["check"] = session.check(result["apply"]["receipt_id"], "after")
    result["failures"] += judge(case, result["water"], result["check"])


def restore(session, sandbox, before, result):
    """Roll back every apply that may still stand, then hold the world to what it was before."""
    result["rollbacks"] = []
    for receipt in session.outstanding():
        sandbox.require_own()
        answer = session.rollback(receipt)
        result["rollbacks"].append(answer)
        if answer["event"] != "finished":
            findings = "; ".join(one["message"] for one in answer.get("findings", ()))
            result["failures"].append(f"Rolling back {receipt} did not finish: {findings}")

    sandbox.wait_ticks(SETTLE_TICKS)
    changed = differences(before, session.capture("restored"))
    result["restored"] = {"cells_compared": before.cell_count(), **listed(changed)}
    if changed:
        result["failures"].append(f"{len(changed)} cells differ from the start after rollback")


def exercise(session, sandbox, case, world, result, interruptions):
    """Capture, plan, apply, compare and roll back. The rollback is attempted whatever happens."""
    session.fetch_registry()
    before = session.capture("before")
    loaded = differences(Capture(world), before)
    result["world"]["differences_from_capture"] = listed(loaded)
    if loaded:
        raise GateFailure(f"The server loaded {len(loaded)} cells other than the capture's")

    plan = session.plan("before")
    result["plan"] = {"id": plan.id, "cells": plan.cells, "files_sha256": plan.files}
    try:
        apply_and_compare(session, sandbox, case, before, plan, result, interruptions)
    finally:
        with interruptions.held_off():
            attempt(result, "rollback", restore, session, sandbox, before, result)
    return plan


def reapply(session, sandbox, plan, result, interruptions):
    """Put the plan back for a person to walk. Only a world that matches its start takes it."""
    if result.get("restored", {}).get("count") != 0:
        return "the world as the failed rollback left it"
    result["walk_apply"] = apply(session, sandbox, plan, interruptions)
    if result["walk_apply"]["event"] != "finished":
        raise GateFailure("The plan could not be applied again for the walk")
    return "the applied plan"


def start_sandbox(sandbox, case, runtime, mod, result):
    """Create the sandbox with the case's world in it, start it and set its rules."""
    world = case.world()
    require_margin(world, case.box)
    sandbox.create(mod, runtime)
    sandbox.write_world(world_archive(world))
    sandbox.start()
    commands = sandbox.configure(world["box"])
    result["settings"] = {"commands": commands, "info": sandbox.require_settings(world["box"])}
    result["world"] = {"chunks": world["box"], "capture_sha256": sha(canonical(world))}
    return world


def walk(case, sandbox, left_up, holds):
    return {
        "address": f"{LOOPBACK}:{sandbox.game_port}",
        "left_up": left_up,
        "holds": holds if left_up else "nothing, the sandbox is removed",
        "cameras": [
            {"name": camera.name, "teleport": camera.teleport()} for camera in case.cameras
        ],
    }


def finish(directory, sandbox, case, result, created, leave_up):
    """Save the server's log, stop the sandbox unless it stays up, and write the result."""
    holds = result.pop("holds", "the world as the run left it")
    if created:
        log = directory / "server.log"
        attempt(result, "server log", lambda: log.write_text(sandbox.log(), encoding="utf-8"))
    if created and not leave_up:
        attempt(result, "removal of the sandbox", remove_owned)

    result["walk"] = walk(case, sandbox, created and leave_up, holds)
    result["finished"] = timestamp()
    result["passed"] = not result["failures"]
    return write_result(directory, result, sandbox.secrets)


def harness_revision():
    """The commit the gate ran from, and whether the checkout differed from it."""
    modified = bool(git(ROOT, "status", "--porcelain"))
    return {"commit": git(ROOT, "rev-parse", "HEAD"), "modified": modified}


def run_case(case, runtime, options):
    """Run one case and return its result file and whether it passed."""
    directory = new_run_directory(RUNS, case.name)
    result = {
        "case": case.name,
        "started": timestamp(),
        "failures": [],
        "wait_ticks": options.wait_ticks or case.wait_ticks,
        "engine_revision": PIN["revision"],
        "image": IMAGE,
    }
    sandbox = Sandbox(options.game_port, options.sync_port)
    interruptions = Interruptions()
    interruptions.install()
    signal.alarm(options.timeout)

    created = False
    try:
        result["harness"] = harness_revision()
        sandbox.require_free()
        mod, digest = sync_mod(WORK, options.engine_source)
        result["sync_mod_sha256"] = digest
        result["components"] = prepare_site(directory / "site", case.designs)

        created = True
        world = start_sandbox(sandbox, case, runtime, mod, result)
        servers = sandbox.write_servers((directory / "site").resolve())
        session = Session(runtime, directory, servers, world["box"])
        plan = exercise(session, sandbox, case, world, result, interruptions)
        if options.leave_up:
            result["holds"] = reapply(session, sandbox, plan, result, interruptions)
    except (Exception, Interrupted) as failure:
        result["failures"].append(f"{type(failure).__name__}: {failure}")
        result["traceback"] = traceback.format_exc()
    finally:
        signal.alarm(0)
        interruptions.raised = True
        result["interrupted_by"] = interruptions.received
        path = finish(directory, sandbox, case, result, created, options.leave_up)
    return path, result
