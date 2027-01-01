"""The Studio run's own judgements, without Docker, Gradle or Studio."""

from pathlib import Path
import tempfile
import unittest
from unittest import mock

from fixture_world import state
from gate_capture import Capture, flat_capture, with_blocks
from gate_engine import GateFailure
import gate_studio


class GateStudio(unittest.TestCase):
    def test_a_test_that_left_a_step_out_fails_although_gradle_passed(self):
        with tempfile.TemporaryDirectory() as folder:
            folder = Path(folder)
            with self.assertRaisesRegex(GateFailure, "without applied and rolled-back"):
                gate_studio.require_done(folder, 0, "log")

            (folder / "applied").touch()
            with self.assertRaisesRegex(GateFailure, "without rolled-back"):
                gate_studio.require_done(folder, 0, "log")

            (folder / "rolled-back").touch()
            gate_studio.require_done(folder, 0, "log")
            with self.assertRaisesRegex(GateFailure, "exited with 1"):
                gate_studio.require_done(folder, 1, "log")

    def test_a_cell_left_changed_after_the_rollback_is_found(self):
        ground = flat_capture(0, 0, 1, 1)
        before = Capture(ground)
        result = {"findings": []}

        gate_studio.judge_restored(before, before, result)
        self.assertEqual([], result["findings"])

        stone = {"block": "minecraft:stone", "properties": {}}
        changed = Capture(with_blocks(ground, {(1, 100, 1): stone}))
        gate_studio.judge_restored(before, changed, result)

        self.assertEqual(["restore"], [one["kind"] for one in result["findings"]])

    def test_a_block_that_only_changed_how_it_connects_is_listed_and_passes(self):
        def fence(west):
            return {"block": "minecraft:oak_fence", "properties": {"west": west}}

        ground = flat_capture(0, 0, 2, 2)
        stone = {"block": "minecraft:stone", "properties": {}}
        before = with_blocks(ground, {(1, 100, 1): fence("false")})
        applied = with_blocks(ground, {(1, 100, 1): fence("true"), (0, 100, 1): stone})
        result = {"findings": []}

        with tempfile.TemporaryDirectory() as folder:
            (state(Path(folder)) / "plans/one").mkdir(parents=True)
            written = [{"kind": "write", "at": [0, 100, 1], "to": stone}]
            with mock.patch.object(gate_studio, "planned_cells", return_value=written):
                gate_studio.judge_applied(
                    Path(folder), Capture(before), Capture(applied), result
                )

        self.assertEqual([], result["findings"])
        self.assertEqual([[1, 100, 1]], [one["at"] for one in result["connection_updates"]])

    def test_only_water_that_runs_into_the_air_below_the_weir_is_accounted_for(self):
        def block(name, **properties):
            return {"block": f"minecraft:{name}", "properties": properties}

        air, stone, flowing = block("air"), block("stone"), block("water", level="3")
        source = block("water", level="0")
        # In the box are two cells the plan clears, two it doesn't name, a block it writes and a
        # source it writes. The others lie just beyond it, one on each side.
        cleared, fallen = (57, 0, 48), (60, -1, 48)
        lost, built, crest, channel = (57, 1, 48), (58, 0, 48), (56, 0, 48), (60, -2, 48)
        outside = ((55, 0, 48), (67, 0, 48), (60, -3, 48), (60, 2, 48), (60, 0, 46), (60, 0, 50))
        ground = flat_capture(3, 2, 3, 3)
        before = with_blocks(
            ground,
            {cleared: stone, lost: stone, crest: stone, channel: stone}
            | dict.fromkeys((fallen, built, *outside), air),
        )
        written = [
            {"kind": "clear", "at": list(cleared)},
            {"kind": "clear", "at": list(lost)},
            {"kind": "write", "at": list(crest), "to": stone},
            {"kind": "write", "at": list(channel), "to": source},
        ]

        def judged(placed):
            result = {"findings": []}
            with tempfile.TemporaryDirectory() as folder:
                (state(Path(folder)) / "plans/one").mkdir(parents=True)
                with mock.patch.object(gate_studio, "planned_cells", return_value=written):
                    gate_studio.judge_applied(
                        Path(folder),
                        Capture(before),
                        Capture(with_blocks(before, placed)),
                        result,
                    )
            gate_studio.require_water(result)
            return [one["kind"] for one in result["findings"]]

        ran = {cleared: flowing, lost: air, fallen: flowing, channel: source}
        self.assertEqual([], judged(ran))
        for position in outside:
            with self.subTest(position=position):
                self.assertEqual(["other_change"], judged({**ran, position: flowing}))
        for held in (stone, source, block("lava", level="3")):
            with self.subTest(held=held):
                self.assertEqual(["other_change"], judged({**ran, built: held}))
        self.assertEqual(["unapplied"], judged({**ran, lost: stone}))
        for held in (air, flowing):
            with self.subTest(held=held):
                self.assertEqual(["unapplied"], judged({**ran, crest: held}))
                self.assertEqual(["unapplied"], judged({**ran, channel: held}))
        dry = {cleared: air, lost: air, channel: source}
        self.assertEqual(["dry"], judged(dry))
        # Water that is missing is no sign that water ran.
        self.assertEqual(["unapplied", "dry"], judged({**dry, channel: air}))


if __name__ == "__main__":
    unittest.main()
