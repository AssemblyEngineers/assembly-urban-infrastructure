"""The Studio run's own judgements, without Docker, Gradle or Studio."""

from pathlib import Path
import tempfile
import unittest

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


if __name__ == "__main__":
    unittest.main()
