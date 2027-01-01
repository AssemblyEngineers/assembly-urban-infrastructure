"""Check the offline editor's guards on the files an accepted solve replaces."""

import json
from pathlib import Path
import struct
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from fixture_acceptance import accept_solution, digest, solved_payload
from fixture_world import assembly, bindings, state


class FixtureAcceptanceTest(unittest.TestCase):
    def setUp(self):
        workspace = TemporaryDirectory()
        self.addCleanup(workspace.cleanup)
        self.site = Path(workspace.name).resolve()
        self.data = assembly(self.site) / "data"
        self.target = self.data / "solved/post.column"
        job = "a" * 64
        self.staged = state(self.site) / "jobs" / job / "solution"
        self.staged.parent.mkdir(parents=True)
        self.staged.write_bytes(b"solution")
        self.design = assembly(self.site) / "post.ae"
        self.design.parent.mkdir()
        self.design.write_bytes(b"design")
        table = self.staged.with_name("bindings.json")
        table.write_bytes(b"table")
        self.table = {
            "kind": "solutionBindings",
            "oldUri": table.as_uri(),
            "newUri": bindings(self.site).as_uri(),
            "previousFingerprint": None,
            "fingerprint": digest(b"table"),
        }
        self.solved = {
            "kind": "solvedFile",
            "version": None,
            "designUri": self.design.as_uri(),
            "oldUri": self.staged.as_uri(),
            "newUri": self.target.as_uri(),
            "designFingerprint": digest(b"design"),
            "solutionFingerprint": digest(b"solution"),
            "previousFingerprint": None,
        }
        self.result = {
            "outcome": "done",
            "refused": None,
            "job": job,
            "edit": {"documentChanges": [self.solved, self.table]},
        }

    def accept(self):
        accept_solution(self.site, self.result, "post", "column")

    def seed_previous(self):
        self.target.parent.mkdir(parents=True)
        self.target.write_bytes(b"old solution")
        self.solved["previousFingerprint"] = digest(b"old solution")

    def test_creates_the_first_solution_and_replaces_a_matching_one(self):
        self.accept()
        self.assertEqual(b"solution", self.target.read_bytes())
        self.assertEqual(b"table", bindings(self.site).read_bytes())
        self.target.write_bytes(b"old solution")
        self.solved["previousFingerprint"] = digest(b"old solution")
        self.table["previousFingerprint"] = digest(b"table")
        self.accept()
        self.assertEqual(b"solution", self.target.read_bytes())

    def test_takes_the_table_that_another_offer_of_the_solve_has_written(self):
        bindings(self.site).parent.mkdir(parents=True)
        bindings(self.site).write_bytes(b"table")
        self.accept()
        self.assertEqual(b"solution", self.target.read_bytes())
        self.assertEqual(b"table", bindings(self.site).read_bytes())

    def test_moves_nothing_when_the_bindings_offer_is_wrong(self):
        for field, value in (
            ("previousFingerprint", digest(b"a table that is not there")),
            ("fingerprint", digest(b"another table")),
            ("newUri", self.design.as_uri()),
        ):
            with self.subTest(field=field), patch.dict(self.table, {field: value}):
                with self.assertRaises(ValueError):
                    self.accept()
                self.assertFalse(self.data.exists())
                self.assertFalse(bindings(self.site).exists())

    def test_a_solution_changed_since_the_solve_is_kept(self):
        self.seed_previous()
        self.target.write_bytes(b"newer solution")
        with self.assertRaisesRegex(ValueError, "solution changed"):
            self.accept()
        self.assertEqual(b"newer solution", self.target.read_bytes())

    def test_guards_the_offer_before_creating_any_output(self):
        for field, value in (
            ("designFingerprint", digest(b"older design")),
            ("solutionFingerprint", digest(b"another solve")),
            ("version", 1),
            ("kind", "solverStore"),
            ("designUri", self.staged.as_uri()),
            ("oldUri", "file://other/solution"),
            ("newUri", self.design.as_uri()),
        ):
            with self.subTest(field=field), patch.dict(self.solved, {field: value}):
                with self.assertRaises(ValueError):
                    self.accept()
                self.assertFalse(self.data.exists())
                self.assertEqual(b"design", self.design.read_bytes())

    def offer_store(self):
        ground = self.staged.parent / "store/post/ground.aeground"
        ground.parent.mkdir(parents=True)
        ground.write_bytes(b"ground")
        target = self.data / "stores/earthworks/post/ground.aeground"
        record = {
            "path": "post/ground.aeground",
            "oldUri": ground.as_uri(),
            "newUri": target.as_uri(),
            "fingerprint": digest(b"ground"),
        }
        store = {
            "kind": "solverStore",
            "directory": "bay/data/stores/earthworks",
            "fingerprint": digest(b"[]"),
            "designFingerprint": self.solved["designFingerprint"],
            "solutionFingerprint": self.solved["solutionFingerprint"],
            "files": [record],
        }
        self.result["edit"]["documentChanges"].append(store)
        return store, record, target

    def test_accepts_a_store_file_beside_the_solution_and_over_an_earlier_one(self):
        store, _, ground = self.offer_store()
        self.accept()
        self.assertEqual(b"solution", self.target.read_bytes())
        self.assertEqual(b"ground", ground.read_bytes())

        # The Engine's digest of a store that holds this one owner and file.
        entries = [["post/", None], ["post/ground.aeground", digest(b"ground")]]
        store["fingerprint"] = digest(json.dumps(entries, separators=(",", ":")).encode())
        self.solved["previousFingerprint"] = digest(b"solution")
        self.table["previousFingerprint"] = digest(b"table")
        self.accept()
        ground.write_bytes(b"newer")
        with self.assertRaisesRegex(ValueError, "store changed"):
            self.accept()

    def test_moves_nothing_when_a_store_offer_is_wrong(self):
        store, record, ground = self.offer_store()
        for offered, field, value in (
            (store, "directory", "bay/data/solved"),
            (store, "directory", "bay/data/stores/.."),
            (store, "directory", "data/stores/earthworks"),
            (store, "designFingerprint", digest(b"older design")),
            (store, "fingerprint", digest(b"another store")),
            (record, "path", "other/ground.aeground"),
            (record, "path", "post/../../ground.aeground"),
            (record, "fingerprint", digest(b"another solve")),
            (record, "newUri", self.design.as_uri()),
        ):
            with self.subTest(field=field, value=value), patch.dict(offered, {field: value}):
                with self.assertRaises(ValueError):
                    self.accept()
                self.assertFalse(self.data.exists())

    def test_refuses_a_stopped_solve_and_an_incomplete_store_offer(self):
        for field, value in (
            ("outcome", "stopped"),
            ("job", "../outside"),
            ("edit", {"documentChanges": [self.solved, {"kind": "solverStore"}, self.table]}),
        ):
            with self.subTest(field=field), patch.dict(self.result, {field: value}):
                with self.assertRaises(ValueError):
                    self.accept()
                self.assertFalse(self.data.exists())

    def test_refuses_a_redirected_destination(self):
        self.data.symlink_to(self.staged.parent, target_is_directory=True)
        with self.assertRaisesRegex(ValueError, "direct path"):
            self.accept()
        self.assertFalse((self.staged.parent / "solved").exists())

    def offer_second(self):
        """A second solved file of the same solve, as the Engine offers it after the first."""
        staged = self.staged.with_name("solution.formation")
        staged.write_bytes(b"formation")
        target = self.target.with_name("post.formation")
        second = dict(
            self.solved,
            oldUri=staged.as_uri(),
            newUri=target.as_uri(),
            solutionFingerprint=digest(b"formation"),
        )
        self.result["edit"]["documentChanges"].append(second)
        return second, target

    def accept_both(self):
        accept_solution(self.site, self.result, "post", ("column", "formation"))

    def test_accepts_every_solved_file_of_an_offer(self):
        _, formation = self.offer_second()
        self.accept_both()
        self.assertEqual(b"solution", self.target.read_bytes())
        self.assertEqual(b"formation", formation.read_bytes())

    def test_moves_nothing_when_one_solved_file_of_an_offer_is_wrong(self):
        second, formation = self.offer_second()
        for field, value in (
            ("designFingerprint", digest(b"older design")),
            ("solutionFingerprint", digest(b"another solve")),
            ("previousFingerprint", digest(b"a file that is not there")),
            ("oldUri", self.staged.as_uri()),
            ("newUri", self.target.as_uri()),
            ("kind", "solverStore"),
        ):
            with self.subTest(field=field), patch.dict(second, {field: value}):
                with self.assertRaises(ValueError):
                    self.accept_both()
                self.assertFalse(self.data.exists())
                self.assertFalse(formation.exists())

    def test_refuses_an_offer_with_more_or_fewer_solved_files_than_named(self):
        with self.assertRaisesRegex(ValueError, "solved file for each"):
            self.accept_both()
        self.offer_second()
        with self.assertRaisesRegex(ValueError, "solver store"):
            self.accept()
        self.assertFalse(self.data.exists())

    def offer_edit(self):
        """A design edit of the same solve, which appends to the file that declares the element."""
        end = {"line": 0, "character": len("design")}
        edit = {
            "kind": "designFile",
            "uri": self.design.as_uri(),
            "version": None,
            "fingerprint": digest(b"design"),
            "edits": [{"range": {"start": end, "end": end}, "newText": " and more"}],
        }
        self.result["edit"]["documentChanges"].append(edit)
        return edit

    def test_writes_a_design_edit_with_the_solution(self):
        self.offer_edit()
        self.accept()
        self.assertEqual(b"solution", self.target.read_bytes())
        self.assertEqual(b"design and more", self.design.read_bytes())

    def test_moves_nothing_when_a_design_edit_is_wrong(self):
        edit = self.offer_edit()
        for field, value in (
            ("fingerprint", digest(b"older design")),
            ("uri", self.staged.as_uri()),
            ("uri", (self.site.parent / "other.ae").as_uri()),
        ):
            with self.subTest(field=field, value=value), patch.dict(edit, {field: value}):
                with self.assertRaises(ValueError):
                    self.accept()
                self.assertFalse(self.data.exists())
                self.assertEqual(b"design", self.design.read_bytes())

    def test_reads_the_payload_after_the_job_data_header(self):
        self.target.parent.mkdir(parents=True)
        self.target.write_bytes(b"AEJOBDAT\1" + struct.pack(">I", 2) + b"{}" + b"payload")
        self.assertEqual(b"payload", solved_payload(self.site, "post", "column"))
        self.target.write_bytes(b"payload")
        with self.assertRaisesRegex(ValueError, "header"):
            solved_payload(self.site, "post", "column")


if __name__ == "__main__":
    unittest.main()
