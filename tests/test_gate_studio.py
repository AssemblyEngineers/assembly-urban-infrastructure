"""The Studio run's own judgements, without Docker, Gradle or Studio."""

from pathlib import Path
import tempfile
import unittest
from unittest import mock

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
            (Path(folder) / ".ae/plans/one").mkdir(parents=True)
            written = [{"kind": "write", "at": [0, 100, 1], "to": stone}]
            with mock.patch.object(gate_studio, "planned_cells", return_value=written):
                gate_studio.judge_applied(
                    Path(folder), Capture(before), Capture(applied), result
                )

        self.assertEqual([], result["findings"])
        self.assertEqual([[1, 100, 1]], [one["at"] for one in result["connection_updates"]])

    def test_only_the_level_of_the_water_below_the_weir_may_differ(self):
        def block(name, **properties):
            return {"block": f"minecraft:{name}", "properties": properties}

        air, stone, flowing = block("air"), block("stone"), block("water", level="3")
        # Two cells the plan clears and two it doesn't name, in the box, and one beyond it.
        cleared, fallen = (57, 0, 48), (60, -1, 48)
        lost, built, beyond = (57, 1, 48), (58, 0, 48), (55, 0, 48)
        ground = flat_capture(3, 2, 2, 2)
        before = with_blocks(
            ground, {cleared: stone, lost: stone, fallen: air, built: air, beyond: air}
        )
        written = [
            {"kind": "clear", "at": list(cleared)},
            {"kind": "clear", "at": list(lost)},
        ]

        def judged(placed):
            result = {"findings": []}
            with tempfile.TemporaryDirectory() as folder:
                (Path(folder) / ".ae/plans/one").mkdir(parents=True)
                with mock.patch.object(gate_studio, "planned_cells", return_value=written):
                    gate_studio.judge_applied(
                        Path(folder),
                        Capture(before),
                        Capture(with_blocks(before, placed)),
                        result,
                    )
            gate_studio.require_water(result)
            return [one["kind"] for one in result["findings"]]

        ran = {cleared: flowing, lost: air, fallen: flowing}
        self.assertEqual([], judged(ran))
        self.assertEqual(["other_change"], judged({**ran, beyond: flowing}))
        self.assertEqual(["other_change"], judged({**ran, built: stone}))
        self.assertEqual(["unapplied"], judged({**ran, lost: stone}))
        self.assertEqual(["dry"], judged({cleared: air, lost: air}))


if __name__ == "__main__":
    unittest.main()
