"""A whole run against a stubbed sandbox and Engine: what it does, in what order, and its verdict.

The stub holds one small world that apply and rollback change, so a run that mixed up its captures
or skipped a step would see the wrong cells.
"""

import contextlib
from functools import lru_cache
import io
import json
from pathlib import Path
import signal
import sys
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import call, patch

from fixture_capture import AIR
import gate
from gate_capture import DIRT, GRASS, SAND, SOURCE, STONE, Capture, block_state, flat_capture
from gate_cases import (
    CASES,
    CHANNEL,
    FLOWS,
    LEAK,
    Ageing,
    Camera,
    Case,
    Deletion,
    captured,
    require_margin,
)
from gate_engine import GateFailure, Plan, Session, Stopped
from gate_evidence import REDACTED, RESULT, new_run_directory, write_result
from gate_rules import Refused
import gate_run
from gate_sandbox import Sandbox, write_private
from gate_save import world_archive
from proof.catalog import CASES as PROOF_CASES
import wall_type_cases

AT = (7, -60, 7)
BESIDE = (8, -60, 7)
FAR = (1, -60, 1)
FLOWING = block_state("minecraft:water", level="1")
LAVA = block_state("minecraft:lava", level="0")
SLAB = block_state("minecraft:stone_slab", type="bottom", waterlogged="true")
DRY = (2, -61, 2)
TURF = (3, -61, 3)
UNDER = (7, -61, 7)
LEAF = block_state("minecraft:oak_leaves", distance="1")


@lru_cache(maxsize=None)
def world_with(fills):
    cells = [((at, at), json.loads(state)) for at, state in fills]
    return flat_capture(0, 0, 1, 1, cells)


@lru_cache(maxsize=None)
def capture_with(fills):
    return Capture(world_with(fills))


UNCARRIED = ("AE4173", "upper", "No element carries this span of upper: stations 1 to 3")


def finding(one):
    return dict(zip(("code", "name", "message"), one))


def written(at=AT, state=STONE, element="post"):
    return {"at": list(at), "kind": "write", "from": AIR, "to": state,
            "owner": {"element": element, "role": "x:y"}}


OUT = written(state=AIR)


class FakeRun:
    """The sandbox and the session of one run, as one world that apply and rollback change."""

    claimed = False
    game_port = 25590
    secrets = ("sandbox-key", "rcon-password")

    def __init__(self):
        self.calls = []
        self.cells = [written()]
        self.elements = ["post"]
        # What the server loaded beyond the case's world.
        self.loaded = {}
        self.applied = {}
        # What the game itself does while the gate waits after an apply.
        self.physics = {}
        self.waiting = {}
        self.answers = {}
        self.fails = {}
        # The site of a case that deletes a design, and what its files were at the second plan.
        self.site = None
        self.planned_over = None
        self.stopped = Stopped("p-2", True, [finding(UNCARRIED)], [])
        # What changes once the second plan is made, and once somebody tries to apply it.
        self.after_stop = {}
        # What an apply changes that its plan doesn't say: any apply, and one after the first.
        self.after_apply = {}
        self.after_move = {}
        # What a rollback does beyond giving back what the applies wrote.
        self.after_rollback = {}
        # What the game changes while it ticks blocks at random.
        self.growing = {}
        # What `ae check` says once the game has had its time.
        self.aged_verdict = None
        # The cells of the plans after the first, in order, for a case that takes its design out.
        self.later = []
        # What a build of the moved design comes to on the ground from before the first.
        self.fresh = [written(FAR)]

    def call(self, *name):
        self.calls.append(" ".join(map(str, name)))
        failure = self.fails.pop(self.calls[-1], None)
        if failure:
            raise failure

    # The sandbox.
    def require_free(self):
        self.call("require_free")

    def create(self, _mod, _runtime):
        self.call("create")
        self.claimed = True

    def write_world(self, _archive):
        self.call("write_world")

    def start(self):
        self.call("start")

    def configure(self, _box):
        self.call("configure")
        return {}

    def require_settings(self, _box):
        self.call("require_settings")
        return {}

    def write_servers(self, site):
        return site / "servers.json"

    def require_own(self):
        self.call("require_own")

    def wait_ticks(self, count):
        self.call("wait", count)
        self.physics.update(self.waiting)
        return {"asked": count}

    @contextlib.contextmanager
    def grown_by(self, _player, speed, position):
        self.call("grown_by", speed, position)
        self.physics.update(self.growing)
        if self.aged_verdict:
            self.answers["check"] = {"event": "finished", "verdict": self.aged_verdict}
        yield
        self.call("still")

    def log(self):
        self.call("log")
        return "the server's log"

    # The session.
    def fetch_registry(self):
        self.call("fetch_registry")

    def blocks(self):
        full = {"faces": ["down", "up", "north", "south", "west", "east"], "when": {}}
        names = ("stone", "dirt", "bedrock")
        return {f"minecraft:{name}": {"traits": {"sturdy": [full]}} for name in names}

    def capture(self, name):
        self.call("capture", name)
        fills = {**self.loaded, **self.applied, **self.physics}
        return capture_with(tuple(sorted((at, json.dumps(state)) for at, state in fills.items())))

    def plan(self, snapshot):
        self.call("plan", snapshot)
        if snapshot not in ("before", "before_the_house"):
            self.cells = self.later.pop(0)
        return Plan("p-1", self.cells, {}, self.elements)

    def fresh_plan(self, snapshot, designs, _undisturbed):
        self.call("fresh_plan", snapshot, *(design.name for design in designs))
        self.fresh_designs = [design.read_text() for design in designs]
        return Plan("p-3", self.fresh, {}, self.elements)

    def placed(self, name, _snapshot, contents):
        self.call("placed", name)
        fills = {**self.loaded, **contents}
        return capture_with(tuple(sorted((at, json.dumps(state)) for at, state in fills.items())))

    def unsolved_plan(self, snapshot):
        self.call("unsolved_plan", snapshot)
        return self.stopped

    def stopped_plan(self, snapshot):
        self.call("stopped_plan", snapshot)
        self.planned_over = sorted(
            path.relative_to(self.site).as_posix()
            for path in self.site.rglob("*")
            if path.is_file()
        )
        return self.stopped

    def apply(self, plan_id):
        self.call("apply", plan_id)
        if plan_id == "p-2":
            self.physics.update(self.after_stop)
            refused = {"event": "refused", "findings": [{"cause": "blocking"}]}
            return self.answers.get("stopped_apply", refused)
        answer = self.answers.get("apply", {"event": "finished", "receipt_id": "r-1"})
        if answer["event"] == "finished":
            self.applied |= {
                tuple(cell["at"]): cell.get("to") or AIR
                for cell in self.cells
                if cell["kind"] != "confirm"
            }
            if len([one for one in self.calls if one.startswith("apply")]) > 1:
                self.physics.update(self.after_move)
        self.physics.update(self.after_apply)
        return answer

    def check(self, _receipt, snapshot):
        self.call("check", snapshot)
        return self.answers.get("check", {"event": "finished", "verdict": "landed"})

    def outstanding(self):
        return ["r-1"] if self.applied else []

    def rollback(self, receipt):
        self.call("rollback", receipt)
        answer = self.answers.get("rollback", {"event": "finished"})
        if answer["event"] == "finished":
            self.applied = {}
            self.physics.update(self.after_rollback)
        return answer


REFUSED_ROLLBACK = {
    "event": "refused",
    "findings": [{"cause": "expectation_failed", "message": "expectation_failed."}],
}


class RunTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        handlers = {number: signal.getsignal(number) for number in gate_run.Interruptions.SIGNALS}
        self.addCleanup(lambda: [signal.signal(*one) for one in handlers.items()])

        self.run_ = run = FakeRun()
        self.world = world_with(())
        for name, replacement in {
            "RUNS": self.root,
            "Sandbox": lambda *_: run,
            "Session": lambda *_: run,
            "harness_revision": lambda: {},
            "build_fixture": lambda _log: run.call("build_fixture"),
            "sync_mod": lambda *_: (run.call("sync_mod") or Path("mod.jar"), "digest"),
            "prepare_site": lambda *_: run.call("prepare_site") or {},
            "remove_owned": lambda: run.call("remove_owned"),
            "world_archive": lambda _world: b"",
            "require_margin": lambda *_: None,
            "print": lambda *_, **__: None,
        }.items():
            patcher = patch.object(gate_run, name, replacement, create=True)
            patcher.start()
            self.addCleanup(patcher.stop)
        quiet = patch.object(gate_run.os, "write")
        quiet.start()
        self.addCleanup(quiet.stop)

    def case(self, **changes):
        values = {
            "name": "stub",
            "designs": (),
            "world": lambda: self.world,
            "box": ((0, -64, 0), (15, 8, 15)),
            "water_diff_must_be_empty": False,
            "wait_ticks": 200,
            "cameras": (Camera("here", (0, 0, 0), 0.0, 0.0),),
        }
        return Case(**{**values, **changes})

    def go(self, leave_up=False, **changes):
        options = SimpleNamespace(
            game_port=1, sync_port=2, wait_ticks=None, timeout=0, leave_up=leave_up,
            engine_source=None,
        )
        path, result = gate_run.run_case(self.case(**changes), Path("runtime"), options)
        self.assertEqual(json.loads(path.read_text())["failures"], result["failures"])
        self.path = path
        return result

    def assert_failed(self, result, *messages):
        self.assertFalse(result["passed"])
        for message in messages:
            self.assertTrue(
                any(message in failure for failure in result["failures"]),
                f"{message!r} is not in {result['failures']}",
            )

    def test_a_run_that_sees_nothing_wrong_passes_after_every_step_in_order(self):
        result = self.go()

        self.assertEqual([], result["failures"])
        self.assertTrue(result["passed"])
        self.assertEqual(
            [
                "require_free", "build_fixture", "sync_mod", "prepare_site",
                "create", "write_world", "start", "configure", "require_settings",
                "fetch_registry", "capture before", "plan before",
                "require_own", "apply p-1", "wait 200", "capture after", "check after",
                "require_own", "rollback r-1", "wait 400", "capture restored",
                "log", "remove_owned",
            ],
            self.run_.calls,
        )
        self.assertEqual("the server's log", (self.path.parent / "server.log").read_text())

    def delete(self, **changes):
        """A run of a case that deletes its bridge's design after the apply."""
        site = self.root / "deletion-site"
        solved = site / "data/solved"
        solved.mkdir(parents=True, exist_ok=True)
        (site / "road.ae").write_text("road upper {\n}\n")
        (site / "bridge.ae").write_text("bridge arch {\n}\n")
        for name in ("upper.solved", "arch.solved"):
            (solved / name).write_text(name)
        self.run_.site = site
        deletion = Deletion("bridge.ae", (UNCARRIED,))
        designs = (site / "road.ae", site / "bridge.ae")
        return self.go(designs=designs, deletes=deletion, **changes)

    def test_a_deletion_is_planned_and_refused_between_the_check_and_the_rollback(self):
        result = self.delete()

        self.assertEqual([], result["failures"])
        calls = self.run_.calls
        self.assertEqual(
            [
                "capture after", "check after", "stopped_plan after", "require_own", "apply p-2",
                "capture stopped", "require_own", "rollback r-1",
            ],
            calls[calls.index("capture after") : calls.index("rollback r-1") + 1],
        )
        self.assertEqual(["data/solved/upper.solved", "road.ae"], self.run_.planned_over)
        self.assertTrue((self.run_.site / "data/solved/arch.solved").is_file())
        self.assertTrue((self.run_.site / "bridge.ae").is_file())
        self.assertEqual([finding(UNCARRIED)], result["stopped"]["findings"])
        self.assertEqual(0, result["stopped_changes"]["count"])

    def test_a_deletion_fails_unless_the_plan_is_blocked_with_the_named_findings(self):
        other = ("AE4173", "upper", "No element carries this span of upper: stations 1 to 4")
        for stopped, message in (
            (Stopped("p-2", False, [finding(UNCARRIED)], []), "was not blocked"),
            (Stopped("p-2", True, [finding(other)], []), "stations 1 to 4"),
            (Stopped("p-2", True, [finding(UNCARRIED), finding(other)], []), "stations 1 to 4"),
        ):
            with self.subTest(message=message):
                self.setUp()
                self.run_.stopped = stopped

                self.assert_failed(self.delete(), message)

    def test_a_deletion_passes_over_a_finding_of_an_element_with_nothing_to_write(self):
        nothing = ("AE5007", "upper", "upper wrote nothing: nothing_written.")
        self.run_.stopped = Stopped("p-2", True, [finding(nothing), finding(UNCARRIED)], [])

        self.assertEqual([], self.delete()["failures"])

    def test_a_deletion_fails_over_a_fill_that_left_cells_out(self):
        skipped = ("AE5008", "upper", "upper left cells out: fill_skipped.")
        self.run_.stopped = Stopped("p-2", True, [finding(skipped), finding(UNCARRIED)], [])

        self.assert_failed(self.delete(), "fill_skipped")

    def test_a_deletion_fails_when_the_engine_does_not_refuse_the_blocked_plan(self):
        for answer in (
            {"event": "finished", "receipt_id": "r-2"},
            {"event": "refused", "findings": [{"cause": "expectation_failed"}]},
        ):
            with self.subTest(answer=answer["event"]):
                self.setUp()
                self.run_.answers["stopped_apply"] = answer

                self.assert_failed(self.delete(), "ae apply did not refuse the blocked plan")

    def test_a_deletion_fails_when_a_cell_changes_while_the_plan_is_stopped(self):
        self.run_.after_stop = {FAR: STONE}

        self.assert_failed(self.delete(), "1 cells changed while the plan was stopped")

    def take_out(self, *later):
        """A run of a case that takes its design out, whose later plans hold these cells."""
        self.run_.site = self.root / "take-out-site"
        self.run_.site.mkdir(exist_ok=True)
        design = self.root / "bridge.ae"
        design.write_text("bridge arch {\n  remove = yes\n}\n")
        self.run_.later = list(later)
        return self.go(designs=(self.run_.site / "bridge.ae",), takes_out=design)

    def test_a_take_out_is_planned_and_applied_between_the_check_and_the_rollback(self):
        result = self.take_out([written(state=AIR)], [])

        self.assertEqual([], result["failures"])
        calls = self.run_.calls
        self.assertEqual(
            [
                "capture after", "check after", "plan after", "require_own", "apply p-1",
                "wait 200", "capture taken_out", "plan taken_out",
            ],
            calls[calls.index("capture after") : calls.index("plan taken_out") + 1],
        )
        self.assertIn("remove = yes", (self.run_.site / "bridge.ae").read_text())
        self.assertEqual(0, result["take_out_changes"]["count"])

    def test_only_a_case_that_moves_says_what_stands_after_a_move(self):
        with self.assertRaisesRegex(ValueError, "has none"):
            self.case(stands_after_move=((AT, STONE),))

    def test_a_take_out_fails_when_a_block_is_left_or_the_next_plan_still_writes(self):
        self.assert_failed(self.take_out([written()], []), "1 cells differ")
        self.setUp()
        self.assert_failed(
            self.take_out([written(state=AIR)], [written(state=AIR)]),
            "The plan after the take-out writes 1",
        )

    def move(self, *later, stands=(),
             stale=("AE3005", "arch", "The solved data for arch is stale.")):
        """A run of a case that moves its structure, whose later plans hold these cells."""
        self.run_.site = self.root / "move-site"
        self.run_.site.mkdir(exist_ok=True)
        first = self.root / "first"
        first.mkdir(exist_ok=True)
        (first / "bridge.ae").write_text("bridge arch {\n}\n")
        (first / "road.ae").write_text("road lower {\n}\n")
        design = self.root / "bridge.ae"
        design.write_text("bridge arch {\n  moved = yes\n}\n")
        self.run_.later = list(later)
        self.run_.stopped = Stopped(None, True, [finding(stale)], [])
        designs = (first / "bridge.ae", first / "road.ae")
        return self.go(designs=designs, moves_to=design, stands_after_move=stands)

    def test_a_move_is_stale_first_and_then_leaves_nothing_of_the_old_place(self):
        cells = [written(state=AIR), written(FAR)]
        result = self.move(cells, [])

        self.assertEqual([], result["failures"])
        calls = self.run_.calls
        self.assertEqual(
            ["unsolved_plan after", "plan after", "require_own", "apply p-1", "wait 200",
             "capture moved", "fresh_plan before bridge.ae road.ae", "plan moved"],
            calls[calls.index("unsolved_plan after") : calls.index("plan moved") + 1],
        )
        self.assertEqual(
            ["bridge arch {\n  moved = yes\n}\n", "road lower {\n}\n"], self.run_.fresh_designs
        )
        self.assertIn("moved = yes", (self.run_.site / "bridge.ae").read_text())

    def test_a_move_needs_every_element_in_the_plan_it_is_compared_with(self):
        self.run_.fresh = []
        self.assert_failed(self.move([written(state=AIR)], []), "No planned cell belongs to post")
        self.assertEqual({}, self.run_.applied)

    def test_a_move_out_of_the_compared_box_is_not_applied(self):
        outside = written((500, -60, 7))
        self.assert_failed(self.move([written(state=AIR), outside], []), "outside the compared box")
        self.assertNotIn("capture moved", self.run_.calls)

    def test_a_move_fails_over_a_named_cell_that_both_plans_get_wrong(self):
        moved = [written(state=AIR), written(FAR)]
        result = self.move(moved, [], stands=((FAR, SAND),))
        self.assert_failed(result, "1 cells are not as the case says the move leaves them")
        self.assertEqual(
            [{"at": list(FAR), "before": SAND, "after": STONE}], result["move_named"]["first"]
        )
        self.setUp()
        self.assertEqual([], self.move(moved, [], stands=((FAR, STONE),))["failures"])

    def test_a_move_keeps_cells_that_the_moved_design_shares_with_the_first(self):
        self.run_.cells = [written(), written(FAR)]
        self.assertEqual([], self.move([written(state=AIR)], [])["failures"])

        self.setUp()
        self.run_.cells = [written(), written(FAR)]
        self.assert_failed(self.move([], []), "1 cells of the old place")

    def test_a_move_fails_over_a_cell_that_is_not_as_a_fresh_build_makes_it(self):
        fence = {"block": "minecraft:oak_fence", "properties": {"north": "true"}}
        turned = {"block": "minecraft:oak_fence", "properties": {"north": "false"}}
        self.run_.fresh = [written(FAR, turned)]
        result = self.move([written(state=AIR), written(FAR, fence)], [])
        self.assert_failed(result, "1 cells are not as a build at the new place")
        self.assertEqual(
            [{"at": list(FAR), "before": turned, "after": fence}], result["move_unlike"]["first"]
        )

        self.setUp()
        result = self.move([written(state=AIR)], [])
        self.assert_failed(result, "1 cells are not as a build at the new place")

    def test_a_move_fails_over_a_block_left_a_plan_not_stale_or_a_second_plan(self):
        self.run_.after_move = {AT: STONE}
        self.assert_failed(self.move([written(FAR)], []), "1 cells of the old place")
        self.setUp()
        self.assert_failed(self.move([written(FAR)], [], stale=UNCARRIED), "not blocked as stale")
        self.setUp()
        self.assert_failed(
            self.move([written(state=AIR)], [written(FAR)]), "after the move writes 1"
        )

    def over_a_house(self, answer="expectation_failed", stale="AE3005", **changes):
        self.run_.stopped = Stopped(None, True, [finding((stale, "arch", "Stale."))], [])
        self.run_.answers["apply"] = {"event": "refused", "findings": [{"cause": answer}]}
        return self.go(house=(AT, AT), **changes)

    def age(self, *later, growing=None, fresh=(), again=((), ()), taken_out=("post",), **changes):
        """A run of a case that is left to the game and then has its post taken out. `again` holds
        the cells of the two plans before that."""
        self.run_.site = self.root / "aged-site"
        self.run_.site.mkdir(exist_ok=True)
        design = self.root / "post.ae"
        design.write_text("post post {\n  remove = yes\n}\n")
        cells = {TURF: GRASS, UNDER: GRASS}
        self.world = world_with(tuple((at, json.dumps(state)) for at, state in cells.items()))
        self.run_.loaded = cells
        self.run_.growing = {UNDER: DIRT} if growing is None else growing
        self.run_.later = [list(one) for one in (*again, *(later or ([OUT], [])))]
        self.run_.fresh = list(fresh)
        ages = Ageing(400, 3600, (8, 8, 8), (design,), taken_out)
        with patch.object(gate_run, "Player") as player:
            result = self.go(designs=(self.run_.site / "post.ae",), ages=ages, **changes)
        player.return_value.close.assert_called_once_with()
        return result

    def test_a_site_ages_settles_and_is_changed_before_the_rollback(self):
        result = self.age(growing={UNDER: DIRT, FAR: LEAF})

        self.assertEqual([], result["failures"])
        calls = self.run_.calls
        self.assertEqual(
            [
                "capture young", "grown_by 400 (8, 8, 8)", "wait 3600", "still", "capture aged",
                "check aged", "plan aged", "plan aged", "plan aged", "require_own", "apply p-1",
                "wait 200", "capture changed_post", "plan changed_post", "placed overgrown",
                "fresh_plan overgrown post.ae",
            ],
            calls[calls.index("capture young") : calls.index("placed overgrown") + 2],
        )
        self.assertEqual(["post post {\n  remove = yes\n}\n"], self.run_.fresh_designs)
        self.assertEqual(2, result["grown"]["count"])
        for key in ("worn", "left_behind", "changed_unlike", "restored"):
            self.assertEqual(0, result[key]["count"], key)

    def age_over_water(self, fresh, placed_later=()):
        """A run in which water runs into two cells after the first apply, and drains with the
        rollback. `placed_later` stands in the world once the game has had its time."""
        self.run_.waiting = {BESIDE: FLOWING, FAR: FLOWING}
        rollback, wait = self.run_.rollback, self.run_.wait_ticks

        def later(count):
            answer = wait(count)
            if "still" in self.run_.calls:
                self.run_.physics.update(placed_later)
            return answer

        def drained(receipt):
            self.run_.waiting = {}
            for at in (BESIDE, FAR):
                self.run_.physics.pop(at, None)
            return rollback(receipt)

        self.run_.rollback, self.run_.wait_ticks = drained, later
        return self.age(fresh=fresh, taken_out=(), expect=FLOWS)

    def test_a_site_with_running_water_ages_and_the_water_may_stay_where_it_ran(self):
        result = self.age_over_water([written(BESIDE, AIR)])

        self.assertEqual([], result["failures"])
        self.assertEqual({"unplanned_water"}, self.kinds(result))

    def test_a_site_that_ages_fails_when_water_stands_where_a_block_belongs(self):
        self.assert_failed(
            self.age_over_water([written(BESIDE, SAND)]), "1 cells are not as the changed designs"
        )

    def test_a_site_that_ages_fails_over_a_block_where_water_ran(self):
        result = self.age_over_water([written(BESIDE, AIR)], {FAR: STONE})

        self.assert_failed(result, "1 cells are neither")

    def test_a_site_that_ages_fails_over_water_that_comes_after_a_later_change(self):
        self.run_.after_move = {FAR: FLOWING}

        result = self.age([OUT], [])

        self.assert_failed(result, "left 1 cells not as planned", "1 cells are neither")

    def test_an_element_that_writes_nothing_needs_no_cell_in_the_changed_designs(self):
        self.run_.elements = ["post", "pond"]

        self.assertEqual([], self.age(writes_nothing=("pond",))["failures"])

    def test_a_site_that_ages_fails_when_the_game_covers_no_grass(self):
        for growing in ({FAR: LEAF}, {TURF: DIRT}):
            with self.subTest(growing=growing):
                self.setUp()
                self.assert_failed(self.age(growing=growing), "covered grass")

    def test_a_site_that_ages_fails_when_the_game_changes_what_was_built(self):
        result = self.age(growing={UNDER: DIRT, AT: AIR})
        self.assert_failed(result, "changed 1 cells that were built")
        self.assertEqual(1, result["worn"]["count"])
        self.setUp()
        self.run_.aged_verdict = "differs"
        self.assert_failed(self.age(), "ae check does not find")

    def test_a_site_that_ages_fails_over_a_change_that_nothing_grows(self):
        """None of these becomes ground that the rest of the run is held to."""
        wet = block_state("minecraft:oak_leaves", distance="1", waterlogged="true")
        for stray in ({FAR: SOURCE}, {FAR: FLOWING}, {FAR: STONE}, {FAR: wet}, {TURF: AIR}):
            with self.subTest(stray=stray):
                self.setUp()
                result = self.age(growing={UNDER: DIRT, **stray})
                self.assert_failed(result, "1 cells changed in a way", "1 cells are neither")
                self.assertEqual(1, result["restored"]["count"])

    def test_a_site_that_ages_fails_when_a_plan_writes_what_it_should_not_or_nothing(self):
        cases = (
            ({"again": ((written(),), ())}, "The first plan after it writes 1"),
            ({"again": ((), (written(),))}, "The second plan after it writes 1"),
        )
        for changes, message in cases:
            with self.subTest(message=message):
                self.setUp()
                self.assert_failed(self.age(**changes), message)
        self.setUp()
        self.assert_failed(self.age([OUT], [OUT]), "1 cells and then 1")
        self.setUp()
        self.assert_failed(self.age([], []), "0 cells and then 0")

    def test_a_site_that_ages_fails_when_a_later_plan_leaves_the_box(self):
        result = self.age([OUT, written(FAR)], [], box=((7, -61, 7), (8, -60, 8)))

        self.assert_failed(result, "outside")

    def test_a_site_that_ages_fails_when_a_change_leaves_something_else(self):
        """A later design that keeps the post, moves it or loses a block beside it."""
        moved = written(BESIDE)
        out = [OUT, moved]
        self.assertEqual([], self.age(out, [], fresh=[moved], taken_out=())["failures"])
        cases = (
            # The old post still stands, and is the post's.
            ([moved], {}, "1 cells are neither"),
            # The new one is of something else than a build would give.
            ([OUT, written(BESIDE, SAND)], {}, "1 cells are not as the changed designs"),
            # The apply did what its plan doesn't say.
            (out, {TURF: SAND}, "left 1 cells not as planned"),
            (out, {BESIDE: SAND}, "left 1 cells not as planned"),
        )
        for cells, stray, message in cases:
            with self.subTest(message=message, stray=stray):
                self.setUp()
                self.run_.after_move = stray
                self.assert_failed(self.age(cells, [], fresh=[moved], taken_out=()), message)

    def test_a_site_that_ages_fails_when_its_designs_hold_no_cell_or_one_taken_out_does(self):
        self.assert_failed(self.age(taken_out=()), "The changed designs give cells to")
        self.setUp()
        self.assert_failed(self.age(fresh=[written()]), "give cells to post")

    def test_a_site_that_ages_fails_when_the_rollback_loses_what_grew_or_leaves_more(self):
        for stray in ({FAR: AIR}, {FAR: SAND}, {TURF: SAND}, {UNDER: GRASS}):
            with self.subTest(stray=stray):
                self.setUp()
                self.run_.after_rollback = stray
                result = self.age(growing={UNDER: DIRT, FAR: LEAF})
                self.assert_failed(result, "1 cells differ from the start")

    def test_a_house_in_the_way_refuses_the_plan_and_nothing_is_rolled_back(self):
        result = self.over_a_house()

        self.assertEqual([], result["failures"])
        calls = self.run_.calls
        self.assertEqual(
            ["placed before_the_house", "plan before_the_house", "unsolved_plan before",
             "require_own", "apply p-1", "capture after"],
            calls[calls.index("placed before_the_house") : calls.index("capture after") + 1],
        )
        self.assertFalse([call for call in calls if call.startswith("rollback")])

    def test_a_house_fails_the_run_that_changes_a_cell_applies_or_misses_it(self):
        self.run_.after_apply = {FAR: STONE}
        self.assert_failed(self.over_a_house(), "1 cells changed though")
        self.setUp()
        self.assert_failed(self.over_a_house(answer="blocking"), "did not refuse")
        self.setUp()
        self.assert_failed(self.over_a_house(stale="AE4173"), "not blocked as stale")
        self.setUp()
        self.run_.cells = [written(FAR)]
        self.assert_failed(self.over_a_house(), "sets no cell of the house")

    def test_a_case_cannot_take_out_a_design_it_has_not(self):
        with self.assertRaisesRegex(ValueError, "does not have"):
            self.case(takes_out=Path("bridge.ae"))

    def test_a_case_cannot_delete_a_design_it_has_not_or_expect_nothing_of_it(self):
        with self.assertRaisesRegex(ValueError, "does not have"):
            self.case(deletes=Deletion("bridge.ae", (UNCARRIED,)))
        with self.assertRaisesRegex(ValueError, "expects nothing"):
            self.case(designs=(Path("bridge.ae"),), deletes=Deletion("bridge.ae", ()))

    def test_water_that_moves_during_the_wait_fails(self):
        self.run_.waiting = {BESIDE: FLOWING}

        result = self.go()

        self.assert_failed(result, "1 water or lava cells changed without the plan")
        self.assert_failed(result, "1 cells differ from the start")

    def test_water_the_plan_wrote_that_has_an_open_side_fails(self):
        self.run_.cells = [written(state=SLAB)]

        result = self.go()

        self.assert_failed(result, "have not moved yet")
        self.assertEqual([list(AT)], [one["at"] for one in result["water"]["unmoved"]])

    def test_planned_water_fails_only_a_case_that_allows_none(self):
        self.run_.loaded = {(AT[0] + dx, AT[1] + dy, AT[2] + dz): DIRT for dx, dy, dz in (
            (1, 0, 0), (-1, 0, 0), (0, 0, 1), (0, 0, -1))}
        self.world = world_with(tuple((at, json.dumps(DIRT)) for at in sorted(self.run_.loaded)))
        self.run_.cells = [written(state=SOURCE)]

        self.assertEqual([], self.go()["failures"])
        self.assert_failed(self.go(water_diff_must_be_empty=True), "the case allows none")

    def pool(self, after):
        """A world with water at two cells, and a plan that writes `after` into the first."""
        self.run_.loaded = {AT: SOURCE, BESIDE: SOURCE}
        self.world = world_with(tuple((at, json.dumps(SOURCE)) for at in sorted(self.run_.loaded)))
        self.run_.cells = [written(state=after)]

    def test_a_case_that_names_the_replaced_water_passes_when_those_cells_alone_lose_it(self):
        self.pool(STONE)

        result = self.go(water_displaced=(AT,))

        self.assertEqual([], result["failures"])
        self.assertEqual([list(AT)], result["water"]["displaced"])
        self.assertEqual([], result["water"]["gained"])

    def test_a_case_that_names_the_replaced_water_fails_on_other_cells(self):
        self.pool(STONE)

        result = self.go(water_displaced=(BESIDE,))

        self.assert_failed(
            result,
            "1 cells of water the case replaces still hold it, 1 other cells lost theirs, 0 cells "
            "the case fills are dry and 0 other cells came to hold water",
        )

    def test_a_case_that_names_the_replaced_water_fails_on_water_that_appears(self):
        self.run_.cells = [written(state=SOURCE)]

        result = self.go(water_displaced=())

        self.assert_failed(result, "0 cells the case fills are dry and 1 other cells came to hold")

    def test_a_case_that_names_the_filled_cells_passes_when_those_alone_gain_water(self):
        self.run_.cells = [written(state=SOURCE)]

        result = self.go(water_displaced=(), water_filled=(AT,))

        self.assertEqual([], result["failures"])
        self.assertEqual([list(AT)], result["water"]["gained"])

    def test_a_case_that_names_the_filled_cells_fails_when_one_stays_dry(self):
        self.pool(STONE)

        result = self.go(water_displaced=(AT,), water_filled=(FAR,))

        self.assert_failed(result, "1 cells the case fills are dry and 0 other cells came to hold")

    def test_any_other_unplanned_change_fails_unless_the_case_allows_its_cell(self):
        self.run_.waiting = {FAR: STONE}
        self.assert_failed(self.go(), "1 blocks changed without the plan")

        self.run_.physics = {}
        result = self.go(allowed_changes=((FAR, "it settles there"),))

        self.assertEqual([], result["failures"])
        self.assertEqual("it settles there", result["other_changes"][0]["allowed"])

    def test_a_case_cannot_allow_a_change_without_a_reason(self):
        with self.assertRaisesRegex(ValueError, "reason"):
            self.case(allowed_changes=((FAR, " "),))

    def test_a_case_cannot_wait_too_short_a_time_to_see_lava_move(self):
        with self.assertRaisesRegex(ValueError, "fewer than 60"):
            self.case(wait_ticks=59)
        self.case(wait_ticks=60)

    def after_rollback(self, changes):
        """Let the rollback leave these cells in the world, beside what it undoes."""
        rollback = self.run_.rollback

        def left_behind(receipt):
            answer = rollback(receipt)
            self.run_.physics.update(changes)
            return answer

        self.run_.rollback = left_behind

    def kinds(self, result):
        return {finding["kind"] for finding in result["findings"]}

    def test_one_allowed_cell_does_not_excuse_the_others_after_the_rollback(self):
        self.after_rollback({FAR: STONE, DRY: AIR})

        result = self.go(allowed_changes=((FAR, "it settles there"),))

        self.assert_failed(result, "1 cells differ from the start")

    def test_an_allowed_cell_that_holds_fluid_after_the_rollback_is_not_excused(self):
        for state in (FLOWING, LAVA):
            with self.subTest(state=state):
                self.setUp()
                self.after_rollback({FAR: state})

                result = self.go(allowed_changes=((FAR, "it settles there"),))

                self.assert_failed(result, "1 cells differ from the start")

    def test_an_allowed_cell_that_held_water_before_is_not_excused(self):
        self.run_.loaded = {FAR: SOURCE}
        self.world = world_with(((FAR, json.dumps(SOURCE)),))
        self.after_rollback({FAR: AIR})

        result = self.go(allowed_changes=((FAR, "it settles there"),))

        self.assert_failed(result, "1 cells differ from the start")

    def test_an_allowed_cell_the_plan_writes_is_not_excused_after_the_rollback(self):
        self.after_rollback({AT: STONE})

        result = self.go(allowed_changes=((AT, "it settles there"),))

        self.assert_failed(result, "1 cells differ from the start")

    def test_the_verdict_of_ae_check_counts(self):
        self.run_.answers["check"] = {"event": "finished", "verdict": "differs"}

        self.assert_failed(self.go(), "ae check answered differs")

    def test_a_check_that_could_not_judge_does_not_count_as_landed(self):
        self.run_.answers["check"] = {"event": "finished", "verdict": "not_checked"}

        self.assert_failed(self.go(), "ae check answered not_checked")

    def test_a_refused_apply_fails_and_is_not_waited_on(self):
        self.run_.answers["apply"] = {"event": "refused"}

        result = self.go()

        self.assert_failed(result, "ae apply did not finish")
        self.assertNotIn("wait 200", self.run_.calls)
        self.assertIn("capture restored", self.run_.calls)

    def test_a_server_that_loaded_other_cells_is_refused_before_planning(self):
        self.run_.loaded = {FAR: STONE}

        result = self.go()

        self.assert_failed(result, "The server loaded 1 cells other than the capture's")
        self.assertNotIn("plan before", self.run_.calls)
        self.assertIn("remove_owned", self.run_.calls)

    def test_a_planned_cell_outside_the_box_is_refused_before_the_apply(self):
        self.run_.cells = [written(), written((16, -60, 7))]

        self.assert_failed(self.go(), "1 planned cells lie outside the compared box")
        self.assertNotIn("apply p-1", self.run_.calls)

    def test_an_element_that_holds_no_planned_cell_is_refused_unless_the_case_says_so(self):
        self.run_.elements = ["grade", "post"]

        self.assert_failed(self.go(), "No planned cell belongs to grade")
        self.assertNotIn("apply p-1", self.run_.calls)
        self.assertEqual([], self.go(writes_nothing=("grade",))["failures"])

    def test_an_exception_is_recorded_and_the_apply_is_still_rolled_back(self):
        for step in ("apply p-1", "wait 200", "capture after", "check after"):
            with self.subTest(step=step):
                self.run_.calls.clear()
                self.run_.fails[step] = RuntimeError("the stub broke")

                result = self.go()

                self.assert_failed(result, "RuntimeError: the stub broke")
                self.assertIn("capture restored", self.run_.calls)
                self.assertEqual({}, self.run_.applied)
                self.assertIn("remove_owned", self.run_.calls)

    def test_a_cleanup_step_that_fails_is_recorded(self):
        for step, message in (
            ("rollback r-1", "The rollback failed"),
            ("log", "The server log failed"),
            ("remove_owned", "The removal of the sandbox failed"),
        ):
            with self.subTest(step=step):
                self.run_.applied = {}
                self.run_.fails[step] = RuntimeError("the stub broke")

                self.assert_failed(self.go(), message)

    def test_a_refusal_before_the_sandbox_is_claimed_removes_nothing(self):
        self.run_.fails["create"] = Refused("another sandbox appeared")

        self.assert_failed(self.go(), "another sandbox appeared")
        self.assertNotIn("remove_owned", self.run_.calls)
        self.assertNotIn("log", self.run_.calls)

    def leak(self):
        self.run_.cells = [written(state=STONE)]
        self.run_.waiting = {BESIDE: FLOWING}
        self.run_.answers["rollback"] = REFUSED_ROLLBACK
        self.run_.answers["check"] = {"event": "finished", "verdict": "differs"}

    def test_a_flow_case_passes_on_water_that_the_rollback_takes_away(self):
        self.run_.cells = [written(state=STONE)]
        self.run_.waiting = {BESIDE: FLOWING}
        rollback = self.run_.rollback

        def drained(receipt):
            """Water that has lost its source runs dry."""
            self.run_.physics = self.run_.waiting = {}
            return rollback(receipt)

        self.run_.rollback = drained

        result = self.go(expect=FLOWS)

        self.assertEqual([], result["failures"])
        self.assertEqual({"unplanned_water"}, self.kinds(result))

    def test_a_flow_case_fails_without_water_or_with_a_refused_rollback(self):
        self.run_.cells = [written(state=STONE)]
        self.assert_failed(self.go(expect=FLOWS), "had none")

        self.setUp()
        self.leak()
        self.assert_failed(self.go(expect=FLOWS), "Rolling back")

    def test_a_leak_case_passes_on_unplanned_water_and_a_refused_rollback(self):
        self.leak()

        result = self.go(expect=LEAK)

        self.assertEqual([], result["failures"])
        self.assertTrue(result["passed"])
        self.assertEqual(
            {"unplanned_water", "check", "rollback_refused", "restore"},
            {finding["kind"] for finding in result["findings"]},
        )

    def test_a_leak_case_fails_when_the_water_diff_sees_nothing(self):
        self.leak()
        self.run_.waiting = {}

        self.assert_failed(self.go(expect=LEAK), "the run had no unplanned water")

    def test_a_leak_case_fails_when_the_rollback_is_accepted_or_fails_another_way(self):
        for answer in ({"event": "finished"}, {"event": "failed", "findings": []}):
            with self.subTest(answer=answer["event"]):
                self.run_.physics = {}
                self.run_.applied = {}
                self.leak()
                self.run_.answers["rollback"] = answer

                self.assert_failed(self.go(expect=LEAK), "the run had no refused rollback")

    def test_a_leak_case_fails_when_the_rollback_is_refused_for_another_cause(self):
        self.leak()
        self.run_.answers["rollback"] = {
            "event": "refused",
            "findings": [{"cause": "receipt_unknown", "message": "receipt_unknown."}],
        }

        self.assert_failed(self.go(expect=LEAK), "the run had no refused rollback")

    def test_a_leak_case_fails_when_ae_check_could_not_judge(self):
        for answer in (
            {"event": "finished", "verdict": "not_checked"},
            {"event": "failed"},
        ):
            with self.subTest(answer=answer):
                self.setUp()
                self.leak()
                self.run_.answers["check"] = answer

                result = self.go(expect=LEAK)

                self.assert_failed(result, "ae check answered")
                self.assertIn("check_incomplete", self.kinds(result))

    def test_a_leak_case_fails_when_dry_cells_it_did_not_plan_stay_changed(self):
        self.leak()
        self.after_rollback({DRY: AIR})

        result = self.go(expect=LEAK)

        self.assert_failed(result, "cells differ from the start")
        self.assertIn("restore_unexplained", self.kinds(result))

    def test_a_leak_case_fails_when_an_error_comes_with_the_leak(self):
        self.leak()
        self.run_.fails["capture restored"] = RuntimeError("the stub broke")

        self.assert_failed(self.go(expect=LEAK), "the stub broke")

    def test_left_up_the_plan_is_applied_again_only_on_a_restored_world(self):
        result = self.go(leave_up=True)

        self.assertEqual("the applied plan", result["walk"]["holds"])
        self.assertEqual(2, self.run_.calls.count("apply p-1"))
        self.assertNotIn("remove_owned", self.run_.calls)

        self.run_.calls.clear()
        self.run_.applied = {}
        self.run_.waiting = {BESIDE: FLOWING}
        result = self.go(leave_up=True)

        self.assertEqual("the world as the failed rollback left it", result["walk"]["holds"])
        self.assertEqual(1, self.run_.calls.count("apply p-1"))

    def test_the_runs_time_limit_is_set_and_cleared(self):
        options = SimpleNamespace(
            game_port=1, sync_port=2, wait_ticks=None, timeout=1234, leave_up=False,
            engine_source=None,
        )

        with patch.object(gate_run.signal, "alarm") as alarm:
            gate_run.run_case(self.case(), Path("runtime"), options)

        self.assertEqual([call(1234), call(0)], alarm.call_args_list)

    def test_the_wait_the_command_line_asks_for_is_the_one_waited(self):
        options = SimpleNamespace(
            game_port=1, sync_port=2, wait_ticks=1, timeout=0, leave_up=False, engine_source=None
        )

        gate_run.run_case(self.case(), Path("runtime"), options)

        self.assertIn("wait 1", self.run_.calls)

    def test_a_signal_during_the_apply_waits_for_its_answer_and_rolls_back(self):
        apply = self.run_.apply

        def interrupted(plan_id):
            signal.raise_signal(signal.SIGTERM)
            return apply(plan_id)

        with patch.object(self.run_, "apply", interrupted):
            result = self.go()

        self.assert_failed(result, "Interrupted: SIGTERM")
        self.assertEqual("r-1", result["apply"]["receipt_id"])
        self.assertNotIn("wait 200", self.run_.calls)
        self.assertEqual({}, self.run_.applied)

    def test_a_signal_during_the_rollback_lets_it_finish_and_fails_the_run(self):
        rollback = self.run_.rollback

        def interrupted(receipt):
            signal.raise_signal(signal.SIGINT)
            return rollback(receipt)

        with patch.object(self.run_, "rollback", interrupted):
            result = self.go()

        self.assert_failed(result, "Interrupted by SIGINT")
        self.assertIn("capture restored", self.run_.calls)
        self.assertEqual(0, result["restored"]["count"])

    def test_a_signal_at_any_line_of_a_run_leaves_a_result_and_no_standing_apply(self):
        source = gate_run.__file__
        lines = [0]

        def deliver(at):
            count = [0]

            def trace(frame, event, _argument):
                if frame.f_code.co_filename != source or frame.f_code.co_name in (
                    "handle", "listed", "judge", "walk", "<genexpr>", "<listcomp>",
                ):
                    return None
                if event == "line":
                    count[0] += 1
                    # Before the handlers are installed a signal ends an untouched process.
                    installed = getattr(signal.getsignal(signal.SIGINT), "__name__", "")
                    if count[0] == at and installed == "handle":
                        signal.raise_signal(signal.SIGINT)
                lines[0] = count[0]
                return trace

            self.run_.calls.clear()
            self.run_.applied, self.run_.claimed = {}, False
            previous = sys.gettrace()
            signal.signal(signal.SIGINT, signal.default_int_handler)
            sys.settrace(trace)
            try:
                return self.go()
            finally:
                sys.settrace(previous)

        deliver(0)
        total = lines[0]
        self.assertGreater(total, 100)
        interrupted = 0
        for at in range(1, total + 1):
            with self.subTest(line=at):
                result = deliver(at)

                self.assertTrue(self.path.is_file())
                self.assertEqual({}, self.run_.applied)
                if self.run_.claimed:
                    self.assertIn("remove_owned", self.run_.calls)
                if result["interrupted_by"]:
                    interrupted += 1
                    self.assertTrue(result["failures"])
        self.assertGreater(interrupted, 100)


class StartTest(unittest.TestCase):
    def test_a_world_without_a_chunk_around_the_box_is_refused_before_anything_is_made(self):
        case = SimpleNamespace(
            world=lambda: flat_capture(0, 0, 3, 3), box=((15, 0, 16), (16, 0, 16))
        )

        with self.assertRaisesRegex(ValueError, "edge"):
            gate_run.start_sandbox(None, case, None, None, {})


class EvidenceTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)

    def test_no_run_reuses_or_replaces_earlier_evidence(self):
        first = new_run_directory(self.root, "post")
        second = new_run_directory(self.root, "post")
        self.assertNotEqual(first, second)

        write_result(first, {"passed": True}, ())
        with self.assertRaises(FileExistsError):
            write_result(first, {"passed": False}, ())
        self.assertTrue(json.loads((first / RESULT).read_text())["passed"])

    def test_the_result_of_a_run_holds_neither_key_nor_password(self):
        sandbox = Sandbox(25590, 28790)
        findings = [{"kind": "error", "message": f"401 for {sandbox.key}"}]
        result = {"findings": findings, "log": sandbox.rcon_password}

        path = gate_run.finish(
            self.root, sandbox, CASES["post"], result, gate_run.Interruptions(), False
        )

        text = path.read_text()
        for secret in sandbox.secrets:
            self.assertNotIn(secret, text)
        self.assertIn(REDACTED, text)
        self.assertEqual("127.0.0.1:25590", json.loads(text)["walk"]["address"])
        self.assertFalse(json.loads(text)["passed"])

    def test_each_sandbox_has_its_own_secrets_in_owner_only_files(self):
        first = Sandbox(25590, 28790)
        self.assertNotEqual(first.secrets, Sandbox(25590, 28790).secrets)

        path = self.root / "secrets.env"
        write_private(path, b"value")
        self.assertEqual(0o600, path.stat().st_mode & 0o777)


class OutstandingTest(unittest.TestCase):
    def test_rolls_back_applies_that_may_stand_newest_first(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            for number, kind, state in (
                (1, "apply", "done"),
                (2, "apply", "failed"),
                (3, "apply", "prepared"),
                (4, "rollback", "done"),
                (5, "apply", "rolled_back"),
            ):
                receipt = root / "site/receipts" / f"r-{number:012}"
                receipt.mkdir(parents=True)
                record = {"receipt_id": receipt.name, "kind": kind, "state": state}
                (receipt / "receipt.json").write_text(json.dumps(record))

            session = Session(root, root, root / "servers.json", {})

            self.assertEqual(["r-000000000003", "r-000000000001"], session.outstanding())


class InterruptionTest(unittest.TestCase):
    def setUp(self):
        quiet = patch.object(gate_run.os, "write")
        quiet.start()
        self.addCleanup(quiet.stop)

    def test_a_signal_during_a_held_step_is_raised_after_it_and_only_once(self):
        interruptions = gate_run.Interruptions()
        finished = []

        with self.assertRaises(gate_run.Interrupted), interruptions.interruptible():
            with interruptions.held_off():
                interruptions.handle(signal.SIGINT, None)
                finished.append("apply")
        interruptions.handle(signal.SIGTERM, None)
        with interruptions.held_off():
            finished.append("rollback")
        with interruptions.interruptible():
            finished.append("after")

        self.assertEqual(["apply", "rollback", "after"], finished)
        self.assertEqual("SIGINT", interruptions.received)

    def test_a_signal_outside_interruptible_work_stops_the_next_of_it(self):
        interruptions = gate_run.Interruptions()
        interruptions.handle(signal.SIGALRM, None)

        with self.assertRaises(gate_run.Interrupted), interruptions.interruptible():
            self.fail("The work must not start")

    def test_the_first_signal_passes_an_exception_handler(self):
        interruptions = gate_run.Interruptions()

        with self.assertRaises(gate_run.Interrupted), interruptions.interruptible():
            try:
                interruptions.handle(signal.SIGALRM, None)
            except Exception:
                self.fail("An interruption must not be caught as an exception")


class CommandTest(unittest.TestCase):
    def stubbed(self, passed=True):
        """The command with no run, no sandbox and a lock of its own."""
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        result = {
            "passed": passed,
            "failures": [] if passed else ["the stub failed"],
            "findings": [],
            "walk": {"left_up": False},
        }
        for name, replacement in {
            "LOCK": Path(folder.name) / "lock",
            "pinned_runtime": lambda: Path("runtime"),
            "run_case": lambda *_: (Path("result.json"), result),
            "remove_owned": list,
            "print": lambda *_, **__: None,
        }.items():
            patcher = patch.object(gate, name, replacement, create=True)
            patcher.start()
            self.addCleanup(patcher.stop)

    def test_a_failed_gate_exits_nonzero_and_a_passed_one_does_not(self):
        for passed, code in ((False, 1), (True, 0)):
            with self.subTest(passed=passed):
                self.stubbed(passed)

                self.assertEqual(code, gate.main(["run", "post"]))

    def test_neither_run_nor_down_goes_on_while_another_command_holds_the_lock(self):
        self.stubbed()
        with gate.machine_lock():
            for command in (["run", "post"], ["down"]):
                with self.subTest(command=command), self.assertRaisesRegex(Refused, "Another"):
                    gate.main(command)

    def test_refuses_an_engine_source_with_a_user_or_password_without_repeating_it(self):
        self.stubbed()
        for source in (
            "https://user:EXAMPLE-SECRET@host.example/engine.git",
            "https://EXAMPLE-SECRET@host.example/engine.git",
            "https://host.example/engine.git?private_token=EXAMPLE-SECRET",
            "EXAMPLE-SECRET@host.example:engine.git",
            "user:EXAMPLE-SECRET@host.example/engine.git",
            "ssh:user:EXAMPLE-SECRET@host.example:engine.git",
        ):
            with self.subTest(source=source.replace("EXAMPLE-SECRET", "...")):
                with self.assertRaises(Refused) as refused:
                    gate.main(["run", "post", "--engine-source", source])
                self.assertNotIn("EXAMPLE-SECRET", str(refused.exception))

    def test_refuses_the_ssh_forms_with_a_user_and_accepts_a_path_that_exists(self):
        self.stubbed()
        for source in ("git@host.example:engine.git", "ssh://git@host.example/engine.git"):
            with self.subTest(source=source), self.assertRaises(Refused):
                gate.main(["run", "post", "--engine-source", source])

        with tempfile.TemporaryDirectory() as folder:
            local = Path(folder) / "a@b?"
            local.mkdir()

            self.assertEqual(0, gate.main(["run", "post", "--engine-source", str(local)]))

    def test_a_command_line_it_cannot_read_does_not_repeat_an_engine_source(self):
        source = "https://user:EXAMPLE-SECRET@host.example/engine.git"
        for command in (
            ["down", "--engine-source", source],
            ["run", "post", "--engine-sources=" + source],
            ["run", "post", "--wait-ticks", source],
            ["run", "post", "--timeout", source],
            ["run", source],
            [source],
        ):
            written = io.StringIO()
            with self.subTest(command=command[:-1]), self.assertRaises(SystemExit):
                with contextlib.redirect_stderr(written):
                    gate.arguments(command)
            self.assertNotIn("EXAMPLE-SECRET", written.getvalue())
            self.assertIn("none is repeated", written.getvalue())

    def test_a_command_line_without_a_credential_mark_keeps_its_own_message(self):
        written = io.StringIO()
        with self.assertRaises(SystemExit), contextlib.redirect_stderr(written):
            gate.arguments(["run", "pots"])

        self.assertIn("pots", written.getvalue())

    def test_refuses_a_wait_too_short_for_lava_to_move(self):
        for count in ("-5", "1", "59"):
            written = io.StringIO()
            with self.subTest(count=count), self.assertRaises(SystemExit):
                with contextlib.redirect_stderr(written):
                    gate.arguments(["run", "post", "--wait-ticks", count])
            self.assertIn("lava takes 30 ticks", written.getvalue())
        self.assertEqual(60, gate.arguments(["run", "post", "--wait-ticks", "60"]).wait_ticks)

    def test_one_lock_whatever_the_temporary_directory_is(self):
        with tempfile.TemporaryDirectory() as folder:
            with patch.object(gate, "LOCK", Path(folder) / "lock"), gate.machine_lock():
                with patch.dict("os.environ", {"TMPDIR": folder}), self.assertRaises(Refused):
                    with gate.machine_lock():
                        self.fail("A second command must not get the lock")
        self.assertEqual(Path("/tmp"), gate.LOCK.parent)


class CaseTest(unittest.TestCase):
    def test_every_case_compares_cells_a_chunk_inside_its_world_and_has_its_designs(self):
        for case in CASES.values():
            with self.subTest(case=case.name):
                require_margin(case.world(), case.box)
                self.assertTrue(all(design.is_file() for design in case.designs))
                self.assertTrue(case.cameras and case.wait_ticks > 0)
        self.assertEqual(LEAK, CASES["bank-leak"].expect)

    def test_each_case_of_a_proof_stands_on_the_ground_and_in_the_box_of_its_proof_case(self):
        for name, proof in (
            ("portal-bents", "portal-bents"),
            ("road-below", "road-below"),
            ("low-soffit", "low-soffit"),
            ("low-soffit-setting", "low-soffit"),
            ("deleted-bridge", "deleted-bridge"),
            ("moved-bridge", "moved-bridge"),
            ("through-arch", "through-arch"),
            ("suspension", "through-arch"),
            ("climbing-curve", "climbing-curve"),
            ("lamps-taken-out", "climbing-curve"),
            ("hollow-wall", "hollow-wall"),
            ("wall-and-earthwork", "wall-and-earthwork"),
            ("quay-and-dam", "quay-and-dam"),
        ):
            with self.subTest(case=name):
                case, ground = CASES[name], PROOF_CASES[proof]
                low, high = (", ".join(map(str, corner)) for corner in ground.box)
                (site,) = [design for design in case.designs if design.name == "site.ae"]

                self.assertEqual(ground.box, case.box)
                self.assertEqual(ground.world(), case.world())
                self.assertEqual(
                    name not in ("suspension", "quay-and-dam"), case.water_diff_must_be_empty
                )
                self.assertIn(f"bounds = {{ min = [{low}] max = [{high}] }}", site.read_text())
                self.assertTrue(world_archive(case.world()))

    def test_the_pool_of_the_piers_holds_water_where_their_footings_go(self):
        case = CASES["piers-in-water"]
        pool = Capture(case.world())

        self.assertEqual(64, len(set(case.water_displaced)))
        for at in case.water_displaced:
            self.assertEqual(SOURCE, pool.state(at))
            self.assertEqual(STONE, pool.state((at[0], at[1] - 1, at[2])))

    def test_the_towers_of_the_suspension_bridge_stand_in_water_on_the_bed(self):
        case = CASES["suspension"]
        strait = Capture(case.world())

        self.assertEqual(1152, len(set(case.water_displaced)))
        for x, y, z in case.water_displaced:
            self.assertEqual(SOURCE, strait.state((x, y, z)))
            if y == -16:
                self.assertNotEqual(SOURCE, strait.state((x, y - 1, z)))

    def test_the_dam_of_the_walls_stands_where_its_reservoir_holds_water(self):
        case = CASES["quay-and-dam"]
        ground = Capture(case.world())

        self.assertEqual(130, len(set(case.water_displaced)))
        for at in case.water_displaced:
            self.assertEqual(SOURCE, ground.state(at))

    def test_the_written_wall_types_are_those_of_their_ground(self):
        written = wall_type_cases.files() | {"walk.txt": wall_type_cases.walk()}

        for name, text in written.items():
            with self.subTest(file=name):
                self.assertEqual(text, (wall_type_cases.DESIGNS / name).read_text())

    def test_the_truss_crosses_a_channel_full_of_water(self):
        case = CASES["truss"]
        channel = Capture(case.world())

        for x in range(CHANNEL[0], CHANNEL[1] + 1):
            for y in (-12, -1):
                for z in (case.box[0][2], case.box[1][2]):
                    self.assertEqual(SOURCE, channel.state((x, y, z)))

    def test_no_sand_of_the_soft_pool_has_room_to_fall_and_no_cell_it_fills_holds_water(self):
        case = CASES["piers-in-water"]
        pool = Capture(case.world())
        sand = [
            (x, y, z)
            for x in range(4, 28)
            for y in range(-59, -53)
            for z in range(18, 31)
            if pool.state((x, y, z)) == SAND
        ]

        self.assertTrue(sand)
        for x, y, z in sand:
            self.assertIn(pool.state((x, y - 1, z)), (SAND, STONE))
        for at in case.water_filled:
            self.assertNotEqual(SOURCE, pool.state(at))

    def test_a_case_can_start_from_a_stored_snapshot(self):
        with tempfile.TemporaryDirectory() as folder:
            stored = Path(folder) / "snapshot.json"
            stored.write_text(json.dumps(flat_capture(0, 0, 1, 1)))

            self.assertEqual(flat_capture(0, 0, 1, 1), captured(stored)())

    def test_refuses_a_box_that_reaches_the_edge_of_its_capture(self):
        with self.assertRaisesRegex(ValueError, "edge"):
            require_margin(flat_capture(0, 0, 3, 3), ((15, 0, 16), (16, 0, 16)))


if __name__ == "__main__":
    unittest.main()
