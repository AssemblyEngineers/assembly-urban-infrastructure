"""Exercise failed and interrupted fixture publication with disposable sites."""

from pathlib import Path
import shutil
import tempfile
import unittest
from unittest.mock import patch

from fixture_publication import OWNERSHIP_MARKER, private_site, staging_site


class FixturePublicationTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name).resolve()
        self.target = self.root / "build/fixture"
        self.previous = self.root / "build/.fixture.previous"

    def publish(self, content):
        with staging_site(self.target) as site:
            (site / "site.ae").write_text(content)

    def published(self):
        return (self.target / "site.ae").read_text()

    def test_publishes_and_then_replaces_its_own_site(self):
        self.publish("first")
        self.publish("second")
        self.assertEqual("second", self.published())
        self.assertTrue((self.target / OWNERSHIP_MARKER).is_file())
        self.assertFalse(self.previous.exists())

    def test_a_failed_installation_keeps_the_previous_site(self):
        self.publish("first")
        with self.assertRaisesRegex(RuntimeError, "refused"):
            with staging_site(self.target) as site:
                (site / "site.ae").write_text("half built")
                raise RuntimeError("refused")
        self.assertEqual("first", self.published())
        self.assertEqual(
            ["build/.fixture.lock", "build/fixture"],
            sorted(path.relative_to(self.root).as_posix() for path in self.root.glob("*/*")),
        )

    def test_refuses_to_replace_a_directory_it_did_not_write(self):
        self.target.mkdir(parents=True)
        (self.target / "notes.txt").write_text("unrelated")
        with self.assertRaisesRegex(ValueError, "not a fixture site"):
            self.publish("first")
        self.assertEqual("unrelated", (self.target / "notes.txt").read_text())

    def test_refuses_a_symbolic_link_in_place_of_the_site(self):
        self.publish("first")
        elsewhere = self.root / "elsewhere"
        self.target.rename(elsewhere)
        self.target.symlink_to(elsewhere, target_is_directory=True)
        with self.assertRaisesRegex(ValueError, "not a fixture site"):
            self.publish("second")
        self.assertEqual("first", (elsewhere / "site.ae").read_text())

    def test_recovers_the_site_a_stopped_process_moved_aside(self):
        self.publish("first")
        self.target.rename(self.previous)
        with self.assertRaisesRegex(RuntimeError, "refused"):
            with staging_site(self.target):
                raise RuntimeError("refused")
        self.assertEqual("first", self.published())
        self.assertFalse(self.previous.exists())

    def test_a_run_stopped_while_deleting_the_old_site_does_not_block_the_next(self):
        self.publish("first")

        def stop_once_the_marker_is_gone(path, *args, **options):
            for marker in Path(path).rglob(OWNERSHIP_MARKER):
                marker.unlink()
            raise KeyboardInterrupt

        with patch.object(shutil, "rmtree", stop_once_the_marker_is_gone):
            with self.assertRaises(KeyboardInterrupt):
                self.publish("second")
        self.assertEqual("second", self.published())
        self.publish("third")
        self.assertEqual("third", self.published())

    def test_refuses_a_directory_put_in_place_of_the_site_during_installation(self):
        self.publish("first")
        with self.assertRaisesRegex(ValueError, "not a fixture site"):
            with staging_site(self.target):
                self.target.rename(self.root / "moved")
                self.target.mkdir()
                (self.target / "notes.txt").write_text("unrelated")
        self.assertEqual("unrelated", (self.target / "notes.txt").read_text())

    def test_a_failed_rename_restores_the_previous_site(self):
        self.publish("first")
        rename = Path.rename

        def refuse_the_new_site(source, destination):
            if source.name == "site":
                raise OSError("Cannot rename")
            return rename(source, destination)

        with patch.object(Path, "rename", refuse_the_new_site):
            with self.assertRaisesRegex(OSError, "Cannot rename"):
                self.publish("second")
        self.assertEqual("first", self.published())

    def test_edits_to_a_private_copy_leave_the_published_site_alone(self):
        self.publish("first")
        with private_site(self.target) as site:
            (site / "site.ae").write_text("edited")
        self.assertEqual("first", self.published())

    def test_there_is_no_private_copy_before_a_site_is_published(self):
        self.target.parent.mkdir(parents=True)
        with self.assertRaisesRegex(ValueError, "No fixture site"):
            with private_site(self.target):
                pass


if __name__ == "__main__":
    unittest.main()
