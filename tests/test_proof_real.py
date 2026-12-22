from pathlib import Path
import tempfile
import unittest
from unittest import mock

from fixture_runtime import sha
from proof import real
from proof.catalog import RealCut

CAPTURE = b'{"box":{"count_x":4,"count_z":3,"cx":-1,"cz":2}}'
CUT = RealCut(sha(CAPTURE), len(CAPTURE))


class RealCutTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)
        self.environment = {real.FOLDER: folder.name}

    def test_reads_the_recorded_cut_from_the_named_folder(self):
        (self.folder / "example.json").write_bytes(CAPTURE)

        capture, skipped = real.find("example", CUT, self.environment)

        self.assertIsNone(skipped)
        self.assertEqual({"count_x": 4, "count_z": 3, "cx": -1, "cz": 2}, capture["box"])

    def test_skips_a_cut_that_is_not_there_and_names_the_file(self):
        capture, skipped = real.find("example", CUT, self.environment)

        self.assertIsNone(capture)
        self.assertIn(str(self.folder / "example.json"), skipped)

    def test_skips_when_the_default_folder_is_not_there(self):
        with mock.patch.object(real, "DEFAULT_FOLDER", self.folder / "missing"):
            capture, skipped = real.find("example", CUT, {})

        self.assertIsNone(capture)
        self.assertIn("no file at", skipped)

    def test_refuses_a_named_folder_that_is_not_there(self):
        missing = {real.FOLDER: str(self.folder / "missing")}

        with self.assertRaisesRegex(ValueError, "not a folder"):
            real.find("example", CUT, missing)

    def test_skips_every_cut_when_told_they_are_absent(self):
        (self.folder / "example.json").write_bytes(CAPTURE)

        capture, skipped = real.find("example", CUT, self.environment | {real.ABSENT: "absent"})

        self.assertIsNone(capture)
        self.assertIn("absent", skipped)

    def test_refuses_a_file_whose_digest_is_wrong(self):
        (self.folder / "example.json").write_bytes(CAPTURE.replace(b"4", b"5"))

        with self.assertRaisesRegex(ValueError, "not the recorded one"):
            real.find("example", CUT, self.environment)

    def test_refuses_a_setting_it_does_not_know(self):
        with self.assertRaisesRegex(ValueError, "AE_REAL_TERRAIN"):
            real.find("example", CUT, self.environment | {real.ABSENT: "present"})

    def test_takes_one_chunk_of_margin_off_every_side_of_a_cut(self):
        chunks = {"count_x": 4, "count_z": 3, "cx": -1, "cz": 2}

        box = real.inner_box({"box": chunks, "height": 384})

        self.assertEqual(((0, -64, 48), (31, 319, 63)), box)


if __name__ == "__main__":
    unittest.main()
