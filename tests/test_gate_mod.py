"""The sync mod comes from the pinned revision: its clone and the jar kept from an earlier run."""

from pathlib import Path
import subprocess
import tempfile
import traceback
import unittest
from unittest.mock import patch

from fixture_runtime import sha
import gate_mod
from gate_rules import PREFIX


def commit(repository, content):
    """One commit of a synthetic author, and its id."""
    (repository / "file").write_text(content)
    gate_mod.git(repository, "add", "file")
    author = ("-c", "user.name=Gate Test", "-c", "user.email=gate@example.invalid")
    gate_mod.git(repository, *author, "-c", "commit.gpgsign=false", "commit", "-q", "-m", content)
    return gate_mod.git(repository, "rev-parse", "HEAD")


class CloneTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name).resolve()
        self.source = self.root / "source"
        subprocess.run(["git", "init", "-q", str(self.source)], check=True)
        self.revision = commit(self.source, "pinned")
        self.later = commit(self.source, "later")
        self.checkout = self.root / "engine" / self.revision
        self.partial = self.checkout.with_name(f"{self.revision}.{PREFIX}-partial")

    def clone(self):
        return gate_mod.clone(self.checkout, self.source, self.revision)

    def test_takes_the_revision_and_refuses_a_checkout_of_another_one(self):
        self.assertEqual(self.checkout, self.clone())
        self.assertEqual("pinned", (self.checkout / "file").read_text())

        gate_mod.git(self.checkout, "checkout", "-q", "--detach", self.later)
        with self.assertRaisesRegex(ValueError, "not a clean checkout"):
            self.clone()

    def test_refuses_a_checkout_with_a_changed_file(self):
        self.clone()
        (self.checkout / "file").write_text("edited")

        with self.assertRaisesRegex(ValueError, "not a clean checkout"):
            self.clone()

    def test_an_interrupted_clone_does_not_block_the_next_run(self):
        with patch.object(gate_mod, "git", side_effect=KeyboardInterrupt):
            with self.assertRaises(KeyboardInterrupt):
                self.clone()
        self.assertFalse(self.checkout.exists())
        self.assertTrue(self.partial.is_dir())

        self.clone()

        self.assertFalse(self.partial.exists())
        self.assertEqual("pinned", (self.checkout / "file").read_text())

    def test_removes_no_leftover_but_its_own(self):
        other = self.checkout.with_name(self.revision + ".partial")
        other.mkdir(parents=True)

        self.clone()

        self.assertTrue(other.is_dir())

    def test_a_clone_that_fails_does_not_repeat_its_source(self):
        source = self.root / "EXAMPLE-SECRET"
        for failure in (
            subprocess.CalledProcessError(128, ["git", "clone", str(source)]),
            subprocess.TimeoutExpired(["git", "clone", str(source)], 1),
        ):
            with self.subTest(failure=type(failure).__name__):
                with patch.object(gate_mod.subprocess, "run", side_effect=failure):
                    with self.assertRaises(ValueError) as raised:
                        gate_mod.clone(self.checkout, source, self.revision)
                shown = "".join(traceback.format_exception(raised.exception))
                self.assertNotIn("EXAMPLE-SECRET", str(raised.exception))
                self.assertNotIn("returned non-zero", shown)
                self.assertNotIn("timed out", shown)


class KeptJarTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.work = Path(folder.name)
        self.jar = self.work / "mod/revision/assembly-sync.jar"
        self.jar.parent.mkdir(parents=True)
        self.built = self.work / "built.jar"
        self.built.write_bytes(b"built now")

    def sync_mod(self):
        with patch.object(gate_mod, "clone", return_value=self.work):
            with patch.object(gate_mod, "build", return_value=self.built) as build:
                with patch.object(gate_mod, "default_engine_source"):
                    jar, digest = gate_mod.sync_mod(self.work, revision="revision")
        return jar.read_bytes(), digest, build.called

    def keep(self, content, digest_of):
        self.jar.write_bytes(content)
        self.jar.with_suffix(".sha256").write_text(sha(digest_of))

    def test_uses_an_earlier_build_that_matches_its_digest(self):
        self.keep(b"built earlier", b"built earlier")

        self.assertEqual((b"built earlier", sha(b"built earlier"), False), self.sync_mod())

    def test_builds_again_when_the_kept_jar_does_not_match_its_digest(self):
        self.keep(b"something else", b"built earlier")

        self.assertEqual((b"built now", sha(b"built now"), True), self.sync_mod())


if __name__ == "__main__":
    unittest.main()
