"""The steps every case goes through, and what goes into its result file.

A run that fails, is interrupted or times out still rolls back what it applied, writes the failure
into its result and stops its containers, unless it was asked to leave them up. Each step records
what it finds, and the case's expectation decides at the end which findings fail the run.
"""

from contextlib import closing, contextmanager
import json
import os
import shutil
import signal
import traceback

from fixture_capture import AIR, canonical
from fixture_runtime import PIN, ROOT, sha
from gate_capture import DIRT, GRASS, Capture, box_positions
from gate_cases import FLOWS, PASS, require_margin
from gate_diff import (
    connection_updates,
    differences,
    holds_fluid,
    other_changes,
    planned_contents,
    unmoved_fluid,
    water_diff,
    water_moves,
)
from gate_engine import (
    GateFailure,
    Session,
    build_fixture,
    deleted_design,
    prepare_site,
    told_findings,
)
from gate_evidence import new_run_directory, timestamp, write_result
from gate_growth import grows
from gate_mod import git, sync_mod
from gate_player import Player
from gate_rules import LOOPBACK
from gate_save import world_archive
from gate_sandbox import IMAGE, Sandbox, remove_owned

WORK = ROOT / "build/gate"
RUNS = WORK / "runs"
# Long enough for flowing water that has lost its source to drain away.
SETTLE_TICKS = 400
LISTED_CELLS = 1000
# What a leak case has to find, and what follows from it.
LEAK_FINDINGS = frozenset({"unplanned_water", "rollback_refused"})
LEAK_CONSEQUENCES = frozenset({"check", "restore"})


class Interrupted(BaseException):
    """A signal or the run's time limit. It passes every `except Exception` on the way out."""


class Interruptions:
    """Raise once, on the first signal, and only inside `interruptible`.

    Everywhere else a signal is only recorded, so cleanup has no point at which one can cut it.
    """

    SIGNALS = (signal.SIGINT, signal.SIGTERM, signal.SIGHUP, signal.SIGALRM)

    def __init__(self):
        self.received = None
        self.raised = False
        self.open = False
        self.held = 0

    def install(self):
        for number in self.SIGNALS:
            signal.signal(number, self.handle)

    def handle(self, number, _frame):
        self.received = self.received or signal.Signals(number).name
        if not self.open or self.held or self.raised:
            # `print` cannot be entered again, and the signal may have arrived inside one.
            os.write(2, f"{self.received} received\n".encode())
            return
        self.raised = True
        raise Interrupted(self.received)

    def _raise_received(self):
        if self.received and self.open and not self.held and not self.raised:
            self.raised = True
            raise Interrupted(self.received)

    @contextmanager
    def interruptible(self):
        """Work that a signal may stop. One that arrived earlier stops it before it starts."""
        self.open = True
        try:
            self._raise_received()
            yield
        finally:
            self.open = False

    @contextmanager
    def held_off(self):
        """Let a step that must not be cut in half finish, and raise what arrived during it."""
        self.held += 1
        try:
            yield
        finally:
            self.held -= 1
        self._raise_received()


def find(result, kind, message):
    """Record something a passing run would not have."""
    result["findings"].append({"kind": kind, "message": message})


def verdict(expect, findings):
    """Why the run failed, one line each. None means it did what its case expects."""
    messages = [one["message"] for one in findings]
    if expect == PASS:
        return messages
    kinds = {one["kind"] for one in findings}
    if expect == FLOWS:
        if kinds == {"unplanned_water"}:
            return []
        dry = [] if "unplanned_water" in kinds else ["The case expects running water and had none"]
        return messages + dry
    if LEAK_FINDINGS <= kinds <= LEAK_FINDINGS | LEAK_CONSEQUENCES:
        return []
    needed = {"unplanned_water": "unplanned water", "rollback_refused": "refused rollback"}
    missing = [
        f"The case expects a leak, and the run had no {name}"
        for kind, name in needed.items()
        if kind not in kinds
    ]
    return messages + missing


def listed(changes):
    """The count of changed cells and the first of them."""
    return {
        "count": len(changes),
        "first": [
            {"at": list(at), "before": before, "after": after}
            for at, before, after in changes[:LISTED_CELLS]
        ],
    }


def judge(case, water, changes, check):
    """What the applied world shows against the case, as `(kind, message)` pairs."""
    found = []
    if water["unplanned"]:
        count = len(water["unplanned"])
        found.append(("unplanned_water", f"{count} water or lava cells changed without the plan"))
    if water["unmoved"]:
        found.append((
            "unmoved_fluid",
            f"{len(water['unmoved'])} waterlogged or water plant cells the plan wrote have a side "
            "open and have not moved yet",
        ))
    if case.water_within is not None:
        low, high = case.water_within
        outside = [
            one
            for one in water["unplanned"]
            if not all(low[axis] <= one["at"][axis] <= high[axis] for axis in range(3))
        ]
        if outside:
            message = f"{len(outside)} water cells outside the box changed without the plan"
            found.append(("water_outside", message))
    if case.water_diff_must_be_empty and water["planned"]:
        count = len(water["planned"])
        found.append((
            "planned_water",
            f"The plan writes {count} water or lava cells, and the case allows none",
        ))
    if case.water_displaced is not None:
        found.extend(judge_displaced(case.water_displaced, case.water_filled, water))
    refused = [one for one in changes if "allowed" not in one]
    if refused:
        found.append(("other_change", f"{len(refused)} blocks changed without the plan"))
    answered = check.get("verdict")
    if answered != "landed":
        # Only a difference can follow from a leak. A check that could not judge is its own kind.
        kind = "check" if answered == "differs" else "check_incomplete"
        found.append((kind, f"ae check answered {answered or check['event']}"))
    return found


def judge_displaced(expected, filled, water):
    """How the cells that lost their water and those that came to hold it differ from those a case
    says, as `(kind, message)` pairs. `water` is given both lists."""
    water["displaced"], water["gained"] = water_moves(water)
    lost = {tuple(at) for at in water["displaced"]}
    gained = {tuple(at) for at in water["gained"]}
    if lost == set(expected) and gained == set(filled):
        return []
    return [(
        "displaced_water",
        f"{len(set(expected) - lost)} cells of water the case replaces still hold it, "
        f"{len(lost - set(expected))} other cells lost theirs, "
        f"{len(set(filled) - gained)} cells the case fills are dry and "
        f"{len(gained - set(filled))} other cells came to hold water",
    )]


def require_inside(case, plan):
    """Refuse a plan with a cell that the run doesn't compare."""
    low, high = case.box
    outside = [
        cell["at"]
        for cell in plan.cells
        if not all(low[axis] <= cell["at"][axis] <= high[axis] for axis in range(3))
    ]
    if outside:
        raise GateFailure(
            f"{len(outside)} planned cells lie outside the compared box, such as {outside[0]}"
        )


def check_plan(case, plan):
    """Refuse a plan the run could not judge, or one that leaves an element of the case out."""
    require_inside(case, plan)
    owners = {cell["owner"]["element"] for cell in plan.cells if cell.get("owner")}
    empty = sorted(set(plan.elements) - owners - set(case.writes_nothing))
    if empty:
        raise GateFailure(
            f"No planned cell belongs to {', '.join(empty)}. An element that needs a solve may "
            "not have been solved."
        )


def attempt(result, kind, step, action, *arguments):
    """Run a cleanup step, and record its failure without losing the steps after it."""
    try:
        action(*arguments)
    except Exception as error:
        find(result, kind, f"The {step} failed: {type(error).__name__}: {error}")


def apply(session, sandbox, plan, result, name, interruptions):
    """Apply the plan and record the answer under `name`.

    A signal waits for the answer, so no receipt is left half known.
    """
    sandbox.require_own()
    with interruptions.held_off():
        result[name] = session.apply(plan.id)
    return result[name]


def apply_and_compare(
    session, sandbox, case, before, plan, planned, grown, result, interruptions
):
    """Apply the plan, wait in game time and compare the world with what the plan says."""
    answer = apply(session, sandbox, plan, result, "apply", interruptions)
    if answer["event"] != "finished":
        raise GateFailure("ae apply did not finish, see `apply`")

    print(f"waiting {result['wait_ticks']} ticks of game time", flush=True)
    result["waited"] = sandbox.wait_ticks(result["wait_ticks"])
    after = session.capture("after")
    connected = connection_updates(before, after, planned)
    result["connection_updates"] = list(connected.values())
    result["water"] = {
        **water_diff(before, after, planned, connected),
        "unmoved": unmoved_fluid(after, planned, session.blocks()),
    }
    changes = other_changes(before, after, planned, connected)
    allowed = dict(case.allowed_changes)
    for change in changes:
        if tuple(change["at"]) in allowed:
            change["allowed"] = allowed[tuple(change["at"])]
    result["other_changes"] = changes
    result["check"] = session.check(answer["receipt_id"], "after")
    for kind, message in judge(case, result["water"], changes, result["check"]):
        find(result, kind, message)
    if case.deletes:
        delete_and_plan(session, sandbox, case.deletes, after, result, interruptions)
    if case.takes_out:
        take_out(session, sandbox, case, before, result, interruptions)
    if case.moves_to:
        move(session, sandbox, case, before, result, interruptions)
    if case.ages:
        age(session, sandbox, case, before, plan, grown, result, interruptions)


def age(session, sandbox, case, before, built, grown, result, interruptions):
    """Leave the finished site to the game, and then change it as a person would.

    `grown` takes what each cell holds that the game changed, by position. What was built has to
    outlast that. In the end the world has to be as if the changed designs had been built on the
    ground of `before` with what grew on it."""
    ages, planned = case.ages, planned_contents(built.cells)
    young = session.capture("young")
    with closing(Player(sandbox.game_port)) as player:
        with sandbox.grown_by(player, ages.speed, ages.position):
            result["aged_for"] = sandbox.wait_ticks(ages.ticks)
    aged = session.capture("aged")
    changes = differences(young, aged)
    grown.update((at, new) for at, old, new in changes if at not in planned and grows(old, new))
    result["grown"] = listed(changes)
    odd = [change for change in changes if not grows(*change[1:])]
    result["not_grown"] = listed(odd)
    if odd:
        find(result, "ageing", f"{len(odd)} cells changed in a way that nothing grows")
    lost = [change for change in changes if change[0] in planned]
    result["worn"] = listed(lost)
    if lost:
        find(result, "ageing", f"The game changed {len(lost)} cells that were built")
    if not any(covered(change, planned) for change in changes):
        find(result, "ageing", "The game turned no covered grass to dirt, so the run shows nothing")
    result["aged_check"] = session.check(result["apply"]["receipt_id"], "aged")
    if result["aged_check"].get("verdict") != "landed":
        find(result, "ageing", "ae check does not find the build as it was applied")
    for turn in ("first", "second"):
        still = session.plan("aged")
        if still.cells:
            find(result, "ageing", f"The {turn} plan after it writes {len(still.cells)} cells")

    result["changes"] = []
    world, name = aged, "aged"
    for design in ages.designs:
        world, name = change(session, sandbox, case, design, world, name, result, interruptions)

    ground = session.placed("overgrown", "before", grown)
    later = {design.name: design for design in ages.designs}
    designs = [later.get(design.name, design) for design in case.designs]
    reference = session.fresh_plan("overgrown", designs, interruptions.held_off)
    require_inside(case, reference)
    owners = {owner(cell) for cell in reference.cells} - {None}
    if owners != set(reference.elements) - set(ages.taken_out) - set(case.writes_nothing):
        raise GateFailure(f"The changed designs give cells to {', '.join(sorted(owners))}")
    # No plan says where water runs, so where it ran after the first apply it may still stand.
    ran = {tuple(one["at"]) for one in result["water"]["unplanned"]}
    later_planned, dry = planned_contents(reference.cells), canonical(AIR)
    left, wrong = (
        [
            one for one in cells
            if not (one[0] in ran and one[2]["block"] == "minecraft:water"
                    and later_planned.get(one[0], dry) == dry)
        ]
        for cells in strays(ground, world, later_planned)
    )
    result["left_behind"], result["changed_unlike"] = listed(left), listed(wrong)
    if left:
        find(result, "ageing", f"{len(left)} cells are neither built, as before nor grown")
    if wrong:
        find(result, "ageing", f"{len(wrong)} cells are not as the changed designs make them")


def change(session, sandbox, case, design, world, name, result, interruptions):
    """Put a changed design in place of the case's and build it over the capture `world`, called
    `name`. Nothing but the plan may change, and one more plan writes nothing. Returns the capture
    from after it and its name."""
    shutil.copyfile(design, session.site / design.name)
    plan = session.plan(name)
    require_inside(case, plan)
    answer = apply(session, sandbox, plan, result, f"{design.stem}_apply", interruptions)
    if answer["event"] != "finished":
        raise GateFailure(f"ae apply did not finish {design.name}, see `{design.stem}_apply`")
    sandbox.wait_ticks(result["wait_ticks"])
    name = f"changed_{design.stem}"
    now = session.capture(name)
    left, wrong = strays(world, now, planned_contents(plan.cells))
    again = session.plan(name)
    result["changes"].append({
        "design": design.name,
        "id": plan.id,
        "cells": plan.cells,
        "other_changes": listed(left + wrong),
        "again": again.cells,
    })
    if left or wrong:
        find(result, "ageing", f"{design.name} left {len(left + wrong)} cells not as planned")
    if not plan.cells or again.cells:
        counts = f"{len(plan.cells)} cells and then {len(again.cells)}"
        find(result, "ageing", f"{design.name} planned {counts}")
    return now, name


def covered(change, planned):
    """Whether the game turned grass to dirt under a block that was built."""
    (x, y, z), old, new = change
    above = planned.get((x, y + 1, z), canonical(AIR))
    return (old, new) == (GRASS, DIRT) and above != canonical(AIR)


def owner(cell):
    return (cell.get("owner") or {}).get("element")


def strays(start, now, planned):
    """The cells that aren't as the plan makes them from `start`: those that it doesn't name, and
    those that hold something else than it says, as `(position, wanted, held)`."""
    changes = differences(start, now)
    joined = connection_updates(start, now, planned)
    left = [one for one in changes if one[0] not in planned and one[0] not in joined]
    return left, unlike(start, changes, planned)


def move(session, sandbox, case, before, result, interruptions):
    """Put the design in which the structure stands elsewhere in place of the first, and build it.
    The old answer may not plan. Afterwards the world has to be as if the moved design had been
    built on the ground of `before`, so nothing of the old place is left.

    What a fresh build comes to is the planner's answer, as the move is. So that plan has to hold
    every element, and `case.stands_after_move` says of some cells what no planner is asked for."""
    shutil.copyfile(case.moves_to, session.site / case.moves_to.name)
    require_stale(session.unsolved_plan("after"), result)
    plan = session.plan("after")
    result["move"] = {"id": plan.id, "cells": plan.cells}
    require_inside(case, plan)
    answer = apply(session, sandbox, plan, result, "move_apply", interruptions)
    if answer["event"] != "finished":
        raise GateFailure("ae apply did not finish the move, see `move_apply`")

    sandbox.wait_ticks(result["wait_ticks"])
    moved = session.capture("moved")
    designs = [case.moves_to if one.name == case.moves_to.name else one for one in case.designs]
    reference = session.fresh_plan("before", designs, interruptions.held_off)
    check_plan(case, reference)
    left, wrong = strays(before, moved, planned_contents(reference.cells))
    result["move_changes"] = listed(left)
    if left:
        find(result, "move", f"{len(left)} cells of the old place are not as they were")
    # Listed with what the build would give as `before` and what the world holds as `after`.
    result["move_unlike"] = listed(wrong)
    if wrong:
        find(result, "move", f"{len(wrong)} cells are not as a build at the new place makes them")
    named = [
        (at, state, moved.state(at))
        for at, state in case.stands_after_move
        if moved.state(at) != state
    ]
    result["move_named"] = listed(named)
    if named:
        find(result, "move", f"{len(named)} cells are not as the case says the move leaves them")
    again = session.plan("moved")
    if again.cells:
        find(result, "move", f"The plan after the move writes {len(again.cells)} cells")


def unlike(before, changes, fresh):
    """The cells that hold something else than a build from the start would give them, as
    `(position, wanted, held)`. That includes how fences and walls connect."""
    now = {position: held for position, _, held in changes}
    found = []
    for position, content in fresh.items():
        wanted = json.loads(content)
        held = now[position] if position in now else before.state(position)
        if held != wanted:
            found.append((position, wanted, held))
    return found


def require_stale(stopped, result):
    """Record a plan from an answer that is out of date, which has to be blocked for that."""
    result["stale"] = {"blocking": stopped.blocking, "findings": stopped.findings}
    if not stopped.blocking or "AE3005" not in {one["code"] for one in stopped.findings}:
        find(result, "stale", "The plan from the old answer was not blocked as stale")


def refuse_over_house(session, sandbox, case, before, result, interruptions):
    """Solve with a capture that lacks the house, and try to build. The plan from the capture with
    the house has to be stale, and the world has to refuse the plan made without it."""
    session.placed("before_the_house", "before", dict.fromkeys(box_positions(case.house), AIR))
    plan = session.plan("before_the_house")
    result["plan"] = {"id": plan.id, "elements": plan.elements, "cells": plan.cells}
    inside = {tuple(cell["at"]) for cell in plan.cells} & set(box_positions(case.house))
    if not inside:
        raise GateFailure("The plan sets no cell of the house, so the run shows nothing")
    require_stale(session.unsolved_plan("before"), result)

    answer = apply(session, sandbox, plan, result, "apply", interruptions)
    causes = [one.get("cause") for one in answer.get("findings", ())]
    if answer["event"] != "refused" or "expectation_failed" not in causes:
        find(result, "house", f"ae apply did not refuse: {answer['event']} with {causes}")
    changed = differences(before, session.capture("after"))
    result["house_changes"] = listed(changed)
    if changed:
        find(result, "house", f"{len(changed)} cells changed though the house was in the way")
    return plan


def take_out(session, sandbox, case, before, result, interruptions):
    """Put the design that takes the structures out in place of theirs, and solve, plan and apply
    with what the first plan built still standing. The world has to be as `before` saw it, and one
    more solve and plan may write nothing."""
    shutil.copyfile(case.takes_out, session.site / case.takes_out.name)
    plan = session.plan("after")
    result["take_out"] = {"id": plan.id, "cells": plan.cells}
    answer = apply(session, sandbox, plan, result, "take_out_apply", interruptions)
    if answer["event"] != "finished":
        raise GateFailure("ae apply did not finish the take-out, see `take_out_apply`")

    sandbox.wait_ticks(result["wait_ticks"])
    left = differences(before, session.capture("taken_out"))
    result["take_out_changes"] = listed(left)
    if left:
        find(result, "take_out", f"{len(left)} cells differ from the start after the take-out")
    again = session.plan("taken_out")
    result["take_out_again"] = again.cells
    if again.cells:
        find(result, "take_out", f"The plan after the take-out writes {len(again.cells)} cells")


def delete_and_plan(session, sandbox, deletion, after, result, interruptions):
    """Take a design out of the site with its plan still built, plan what is left and try to apply
    it. The plan has to be blocked with the findings the case names, the apply has to be refused and
    the world has to be as `after` saw it.

    What the first plan built stands, so the blocked plan has little or nothing to write. The
    comparison shows that planning and the refused apply leave the world alone, and not that the
    block protects a cell the plan would change. `planTest` holds that before anything is built."""
    with deleted_design(session.site, deletion.design):
        stopped = session.stopped_plan("after")
    found = told_findings(stopped.findings)
    result["stopped"] = {
        "blocking": stopped.blocking,
        "findings": stopped.findings,
        "cells": stopped.cells,
    }
    if not stopped.blocking or found != list(deletion.findings):
        find(
            result,
            "stop",
            f"Without {deletion.design} the plan was {'' if stopped.blocking else 'not '}blocked "
            f"and found {found}",
        )

    answer = apply(session, sandbox, stopped, result, "stopped_apply", interruptions)
    causes = [one.get("cause") for one in answer.get("findings", ())]
    if answer["event"] != "refused" or "blocking" not in causes:
        find(
            result,
            "stop",
            f"ae apply did not refuse the blocked plan: {answer['event']} with {causes}",
        )
    changed = differences(after, session.capture("stopped"))
    result["stopped_changes"] = listed(changed)
    if changed:
        find(result, "stop", f"{len(changed)} cells changed while the plan was stopped")


def restore(session, sandbox, case, before, planned, grown, result):
    """Roll back every apply that may still stand, then hold the world to what it was before, with
    what `grown` says the game made of it since."""
    result["rollbacks"] = []
    for receipt in session.outstanding():
        sandbox.require_own()
        answer = session.rollback(receipt)
        result["rollbacks"].append(answer)
        if answer["event"] != "finished":
            findings = answer.get("findings", ())
            # The Engine refuses a cell that no longer holds what the apply wrote.
            changed_cell = answer["event"] == "refused" and any(
                one.get("cause") == "expectation_failed" for one in findings
            )
            messages = "; ".join(one["message"] for one in findings)
            find(
                result,
                "rollback_refused" if changed_cell else "rollback",
                f"Rolling back {receipt} did not finish: {messages}",
            )

    sandbox.wait_ticks(SETTLE_TICKS)
    restored = session.capture("restored")
    ground = session.placed("ground", "before", grown) if grown else before
    changed = differences(ground, restored)
    result["restored"] = {"cells_compared": before.cell_count(), **listed(changed)}
    judge_restored(case, ground, restored, planned, changed, result)


def judge_restored(case, ground, restored, planned, changed, result):
    """Record the cells that are not as in `ground`, which is what the rollback has to give back.

    A case's allowance covers only a cell the plan does not write and that held no water or lava
    before and holds none now.
    """
    allowed = dict(case.allowed_changes)
    wet = {
        position
        for position, _, _ in changed
        if holds_fluid(ground.content(position)) or holds_fluid(restored.content(position))
    }
    left = [
        position
        for position, _, _ in changed
        if position not in allowed or position in planned or position in wet
    ]
    if left:
        # A leak leaves behind cells the plan wrote and cells of its water, and nothing else.
        explained = all(position in planned or position in wet for position in left)
        kind = "restore" if explained else "restore_unexplained"
        find(result, kind, f"{len(left)} cells differ from the start after rollback")


def exercise(session, sandbox, case, world, result, interruptions):
    """Capture, plan, apply, compare and roll back. The rollback is attempted whatever happens."""
    applying = False
    # What the game changed by itself in a case that ages, by position.
    grown = {}
    try:
        with interruptions.interruptible():
            session.fetch_registry()
            before = session.capture("before")
            loaded = differences(Capture(world), before)
            result["world"]["differences_from_capture"] = listed(loaded)
            if loaded:
                raise GateFailure(f"The server loaded {len(loaded)} cells other than the capture's")

            if case.house:
                return refuse_over_house(session, sandbox, case, before, result, interruptions)
            plan = session.plan("before")
            result["plan"] = {
                "id": plan.id,
                "elements": plan.elements,
                "cells": plan.cells,
                "files_sha256": plan.files,
            }
            check_plan(case, plan)
            planned = planned_contents(plan.cells)
            applying = True
            apply_and_compare(
                session, sandbox, case, before, plan, planned, grown, result, interruptions
            )
    finally:
        if applying:
            attempt(
                result,
                "rollback",
                "rollback",
                restore,
                session,
                sandbox,
                case,
                before,
                planned,
                grown,
                result,
            )
    return plan


def reapply(session, sandbox, plan, result, interruptions):
    """Put the plan back for a person to walk. Only a world that matches its start takes it."""
    if result.get("restored", {}).get("count") != 0:
        return "the world as the failed rollback left it"
    if apply(session, sandbox, plan, result, "walk_apply", interruptions)["event"] != "finished":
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


def finish(directory, sandbox, case, result, interruptions, leave_up):
    """Save the server's log, stop the sandbox unless it stays up, and write the result.

    A signal counts against the run until `interrupted_by` is read. By then everything is done and
    cleaned up, and a later one changes neither the result nor the exit code."""
    holds = result.pop("holds", "the world as the run left it")
    if sandbox.claimed:
        log = directory / "server.log"
        attempt(
            result, "error", "server log",
            lambda: log.write_text(sandbox.log(), encoding="utf-8"),
        )
    if sandbox.claimed and not leave_up:
        attempt(result, "error", "removal of the sandbox", remove_owned)

    result["walk"] = walk(case, sandbox, sandbox.claimed and leave_up, holds)
    received = result["interrupted_by"] = interruptions.received
    # One that arrived during cleanup stopped nothing, and still counts against the run.
    if received and not interruptions.raised:
        find(result, "error", f"Interrupted by {received}")
    result["failures"] = verdict(case.expect, result["findings"])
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
        "expects": case.expect,
        "started": timestamp(),
        "findings": [],
        "wait_ticks": case.wait_ticks if options.wait_ticks is None else options.wait_ticks,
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
            result["components"] = prepare_site(directory / "site", case.designs)

            world = start_sandbox(sandbox, case, runtime, mod, result)
            servers = sandbox.write_servers((directory / "site").resolve())
            session = Session(runtime, directory, servers, world["box"])
        plan = exercise(session, sandbox, case, world, result, interruptions)
        if options.leave_up:
            with interruptions.interruptible():
                result["holds"] = reapply(session, sandbox, plan, result, interruptions)
    except (Exception, Interrupted) as failure:
        find(result, "error", f"{type(failure).__name__}: {failure}")
        result["traceback"] = traceback.format_exc()
    finally:
        signal.alarm(0)
        path = finish(directory, sandbox, case, result, interruptions, options.leave_up)
    return path, result
