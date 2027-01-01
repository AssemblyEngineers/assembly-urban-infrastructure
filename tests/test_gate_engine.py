"""The site a run works in and what it asks of `ae`, with the commands stubbed."""

import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from fixture_runtime import sha
from fixture_world import LOCK, assembly, assembly_text, bindings, receipts, state
from gate_capture import flat_capture
import gate_engine
from gate_engine import (
    GateFailure,
    Session,
    Stopped,
    build_fixture,
    declared_elements,
    deleted_design,
    prepare_site,
)
from fixture_publication import OWNERSHIP_MARKER

GRADE = """# A comment about a block { that is not one.
earthwork grade {
  areas = [{ box = { min = [3, -64, 3] max = [13, -50, 11] } }]
  note = "not a block {"
}
"""


def files_of(site):
    return {
        path.relative_to(site).as_posix(): path.read_text()
        for path in site.rglob("*")
        if path.is_file()
    }


def designs_of(site):
    folder = assembly(site)
    folder.mkdir(parents=True, exist_ok=True)
    return folder


class SiteTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name).resolve()

    def test_lists_the_elements_of_the_designs_and_nothing_nested_in_them(self):
        designs = designs_of(self.root)
        header = assembly_text(((0, 0, 0), (1, 1, 1)))
        (designs / "assembly.ae").write_text(header)
        (designs / "settings.ae").write_text("settings fixture {\n  depth = 3\n}\n")
        (designs / "grade.ae").write_text(GRADE)
        (designs / "post.ae").write_text("fixture_post post {\n  height = 2\n}\n")

        self.assertEqual(
            [("earthwork", "grade"), ("fixture_post", "post")], declared_elements(self.root)
        )

    def test_deletes_a_design_with_the_solved_files_of_its_elements_alone_and_puts_them_back(self):
        designs = designs_of(self.root)
        (designs / "road.ae").write_text("road lower {\n}\nroad upper {\n}\n")
        (designs / "bridge.ae").write_text("bridge arch {\n}\n")
        table = bindings(self.root)
        table.parent.mkdir(parents=True)
        table.write_text("table")
        solved = designs / "data/solved"
        solved.mkdir(parents=True)
        for name in ("lower.solved", "upper.solved", "arch.solved", "arch.formation"):
            (solved / name).write_text(name)
        ground = designs / "data/stores/upper/ground.aeground"
        ground.parent.mkdir(parents=True)
        ground.write_text("ground")

        def files():
            return {
                path.relative_to(self.root).as_posix(): path.read_text()
                for path in self.root.rglob("*")
                if path.is_file()
            }

        before = files()

        with self.assertRaises(KeyError), deleted_design(self.root, "bridge.ae"):
            self.assertEqual(
                ["road"], [design.stem for design in designs.glob("*.ae") if design.is_file()]
            )
            self.assertEqual(
                ["lower.solved", "upper.solved"], sorted(path.name for path in solved.iterdir())
            )
            # What solving again over a built world does.
            (solved / "upper.solved").write_text("solved again")
            (solved / "upper.formation").write_text("new")
            ground.write_text("built")
            table.write_text("without the arch")
            raise KeyError("a step failed")

        self.assertEqual(before, files())

    def test_refuses_a_fixture_site_installed_from_another_jar(self):
        fixture = self.root / "fixture"
        fixture.mkdir()
        (fixture / OWNERSHIP_MARKER).touch()
        jar = self.root / "component.jar"
        jar.write_bytes(b"built now")
        lock = {"components": {"urban_infrastructure": "sha256:" + sha(b"built earlier")}}
        (fixture / LOCK).write_text(json.dumps(lock))

        with self.assertRaisesRegex(GateFailure, "stale"):
            prepare_site(self.root / "stale", (), fixture, jar)

        lock["components"]["urban_infrastructure"] = "sha256:" + sha(b"built now")
        (fixture / LOCK).write_text(json.dumps(lock))
        self.assertEqual(lock["components"], prepare_site(self.root / "site", (), fixture, jar))

    def test_a_fresh_plan_sees_the_named_designs_over_the_first_ground_and_nothing_built(self):
        fixture = self.root / "fixture"
        fixture.mkdir()
        (fixture / OWNERSHIP_MARKER).touch()
        jar = self.root / "component.jar"
        jar.write_bytes(b"built now")
        lock = {"components": {"urban_infrastructure": "sha256:" + sha(b"built now")}}
        (fixture / LOCK).write_text(json.dumps(lock))
        live, later = self.root / "run/site", self.root / "later"
        registry, snapshots = state(live) / "registry", state(live) / "snapshots"
        designs = assembly(live)
        for folder in (registry, snapshots, designs / "data/solved", receipts(live), later):
            folder.mkdir(parents=True)
        (designs / "bridge.ae").write_text("at the old place")
        (designs / "road.ae").write_text("a road")
        (later / "bridge.ae").write_text("at the new place")
        (registry / "blocks.json").write_text("the registry")
        (snapshots / "first.json").write_text("the first ground")
        (snapshots / "built.json").write_text("the built world")
        (designs / "data/solved/arch.solved").write_text("solved")
        (receipts(live) / "r-1.json").write_text("built")
        before = files_of(live)
        session = Session(self.root, live.parent, self.root / "servers.json", {})
        session.registry = "blocks"
        session.snapshots = {"before": "first", "after": "built"}
        seen = []

        def plan(asked, snapshot):
            seen.append((asked.site, snapshot, files_of(asked.site)))
            return "the plan"

        def prepare(directory, designs):
            return prepare_site(directory, designs, fixture, jar)

        with patch.object(gate_engine, "prepare_site", prepare), patch.object(Session, "plan", plan):
            answer = session.fresh_plan("before", (later / "bridge.ae", designs / "road.ae"))

        self.assertEqual("the plan", answer)
        ((site, snapshot, files),) = seen
        self.assertEqual("before", snapshot)
        self.assertNotEqual(live, site)
        self.assertEqual(
            {
                "bay/bridge.ae": "at the new place",
                "bay/road.ae": "a road",
                ".ae-world/registry/blocks.json": "the registry",
                ".ae-world/snapshots/first.json": "the first ground",
            },
            {name: text for name, text in files.items() if name not in (OWNERSHIP_MARKER, LOCK)},
        )
        self.assertFalse(site.exists())
        self.assertEqual(live, session.site)
        self.assertEqual(before, files_of(live))

    def test_a_run_builds_the_fixture_site_itself_and_stops_if_that_fails(self):
        wrapper = self.root / "gradlew"
        wrapper.write_text('#!/bin/sh\necho "$@"\ntest ! -e broken\n')
        wrapper.chmod(0o700)
        log = self.root / "fixtureSite.log"

        with patch("builtins.print"):
            build_fixture(log, self.root)
            self.assertIn("fixtureSite", log.read_text())
            (self.root / "broken").touch()
            with self.assertRaisesRegex(GateFailure, "failed"):
                build_fixture(log, self.root)


class PlanTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        root = Path(folder.name).resolve()
        self.site = root / "site"
        self.site.mkdir()
        self.session = Session(root, root, root / "servers.json", {})
        self.session.registry = "registry"
        self.session.snapshots = {"before": "snapshot"}
        self.commands = []
        self.blocking = False

        self.designs = designs_of(self.site)
        (self.designs / "grade.ae").write_text(GRADE)
        plan = self.site / "plan"
        (plan / "cells").mkdir(parents=True)
        (plan / "cells/c.0.0.json").write_text("[]")

    def finished(self, *arguments):
        self.commands.append(" ".join(arguments[:-4]))
        return {"review": [{"offered": True}]}

    def run_ae(self, *arguments):
        self.commands.append(arguments[0])
        manifest = {"blocking": self.blocking, "elements": ["bay.other"]}
        (self.site / "plan/manifest.json").write_text(json.dumps(manifest))
        return {"event": "finished", "path": "plan", "plan_id": "p-1", "findings": []}

    def plan(self, method="plan"):
        with patch.object(self.session, "finished", self.finished):
            with patch.object(self.session, "run", self.run_ae):
                with patch.object(self.session, "accept") as accept:
                    return getattr(self.session, method)("before"), accept

    def test_accepts_what_one_stale_solve_offers_and_plans(self):
        plan, accept = self.plan()

        self.assertEqual(["solve --stale", "plan"], self.commands)
        accept.assert_called_once_with({"offered": True})
        self.assertEqual(["grade", "other"], plan.elements)

    def test_leaves_the_elements_of_a_locked_library_out_of_the_plan(self):
        library = state(self.site) / "libraries/0a1b"
        library.mkdir(parents=True)
        (library / "types.ae").write_text("post_type other {\n  height = 2\n}\n")

        plan, _ = self.plan()

        self.assertEqual(["grade"], plan.elements)

    def test_leaves_an_element_that_has_a_solution(self):
        (self.designs / "data/solved").mkdir(parents=True)
        (self.designs / "data/solved/grade.solved").write_bytes(b"solved")

        self.plan()

        self.assertEqual(["solve --stale", "plan"], self.commands)

    def test_accepts_what_a_finished_solve_offers(self):
        changes = [
            {
                "kind": "solvedFile",
                "newUri": (self.designs / "data/solved" / name).as_uri(),
                "designUri": (self.designs / "shared.ae").as_uri(),
            }
            for name in ("grade.solved", "grade.formation")
        ]
        changes.append({"kind": "solverStore"})
        result = {"outcome": "done", "edit": {"documentChanges": changes}}

        with patch.object(gate_engine, "accept_solution") as accept:
            self.session.accept(result)

        accept.assert_called_once_with(
            self.site, result, "grade", ("solved", "formation"), "shared.ae"
        )

    def test_checks_a_receipt_against_the_snapshot_of_that_name(self):
        def fetched(*_arguments):
            path = f"{next(digests)}.json"
            (self.site / path).write_text(json.dumps(flat_capture(0, 0, 1, 1)))
            return {"path": path}

        digests = iter(("first", "second"))
        self.session.chunk_box = {"cx": 0, "cz": 0, "count_x": 1, "count_z": 1}
        self.session.captures = self.site / "captures"
        with patch.object(self.session, "finished", fetched):
            self.session.capture("before")
            self.session.capture("after")

        with patch.object(self.session, "run", lambda *arguments: arguments):
            self.assertEqual(
                ("check", "r-1", "--snapshot", "second"), self.session.check("r-1", "after")
            )

    def test_refuses_a_blocked_plan(self):
        self.blocking = True

        with self.assertRaisesRegex(GateFailure, "blocked"):
            self.plan()

    def test_a_stopped_plan_solves_again_and_says_whether_it_is_blocked(self):
        for blocking in (True, False):
            with self.subTest(blocking=blocking):
                self.blocking = blocking
                self.commands = []

                stopped, _ = self.plan("stopped_plan")

                self.assertEqual(["solve --stale", "plan"], self.commands)
                self.assertEqual(Stopped("p-1", blocking, [], []), stopped)

    def test_a_solve_that_stopped_is_not_accepted(self):
        with self.assertRaisesRegex(GateFailure, "did not finish"):
            self.session.accept({"outcome": "stopped", "report": {"summary": "no rock"}})


if __name__ == "__main__":
    unittest.main()
