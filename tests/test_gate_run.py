"""Evidence, verdicts, interruption and the case declarations, with no server."""

import json
from pathlib import Path
import signal
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import patch

from gate_capture import STONE, Capture, flat_capture
from gate_cases import CASES, captured, require_margin
from gate_engine import Session
from gate_evidence import REDACTED, RESULT, new_run_directory, write_result
from gate_run import Interrupted, Interruptions, finish, judge, restore
from gate_sandbox import Sandbox, write_private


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
        result = {"failures": [f"401 for {sandbox.key}"], "log": sandbox.rcon_password}

        path = finish(self.root, sandbox, CASES["post"], result, created=False, leave_up=False)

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


class VerdictTest(unittest.TestCase):
    def test_unplanned_water_always_fails_and_planned_water_only_where_none_is_allowed(self):
        landed = {"event": "finished", "verdict": "landed"}
        dry = SimpleNamespace(water_diff_must_be_empty=True)
        wet = SimpleNamespace(water_diff_must_be_empty=False)

        self.assertEqual([], judge(dry, {"planned": [], "unplanned": []}, landed))
        self.assertEqual([], judge(wet, {"planned": [{}], "unplanned": []}, landed))
        self.assertEqual(1, len(judge(dry, {"planned": [{}], "unplanned": []}, landed)))
        self.assertEqual(1, len(judge(wet, {"planned": [], "unplanned": [{}]}, landed)))
        differs = {"event": "finished", "verdict": "differs"}
        self.assertEqual(1, len(judge(wet, {"planned": [], "unplanned": []}, differs)))

    def test_a_refused_rollback_and_a_world_left_changed_are_both_failures(self):
        before = Capture(flat_capture(0, 0, 1, 1))
        cell = ((1, -60, 1), (1, -60, 1))
        left = Capture(flat_capture(0, 0, 1, 1, [(cell, STONE)]))
        sent = []
        refused = {"event": "refused", "findings": [{"message": "expectation_failed"}]}
        session = SimpleNamespace(
            outstanding=lambda: ["r-000000000001"],
            rollback=lambda receipt: sent.append(receipt) or refused,
            capture=lambda name: left,
        )
        sandbox = SimpleNamespace(require_own=lambda: None, wait_ticks=lambda ticks: None)
        result = {"failures": []}

        restore(session, sandbox, before, result)

        self.assertEqual(["r-000000000001"], sent)
        self.assertEqual(1, result["restored"]["count"])
        self.assertEqual(2, len(result["failures"]))
        self.assertIn("expectation_failed", result["failures"][0])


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
    def test_a_signal_during_a_held_step_is_raised_after_it_and_only_once(self):
        interruptions = Interruptions()
        finished = []

        with self.assertRaises(Interrupted), patch("gate_run.os.write"):
            with interruptions.held_off():
                interruptions.handle(signal.SIGINT, None)
                finished.append("apply")
        with patch("gate_run.os.write"):
            interruptions.handle(signal.SIGTERM, None)
            with interruptions.held_off():
                finished.append("rollback")

        self.assertEqual(["apply", "rollback"], finished)
        self.assertEqual("SIGINT", interruptions.received)

    def test_the_first_signal_passes_an_exception_handler(self):
        interruptions = Interruptions()

        with self.assertRaises(Interrupted):
            try:
                interruptions.handle(signal.SIGALRM, None)
            except Exception:
                self.fail("An interruption must not be caught as an exception")


class CaseTest(unittest.TestCase):
    def test_every_case_compares_cells_a_chunk_inside_its_world_and_has_its_designs(self):
        for case in CASES.values():
            with self.subTest(case=case.name):
                require_margin(case.world(), case.box)
                self.assertTrue(all(design.is_file() for design in case.designs))
                self.assertTrue(case.cameras and case.wait_ticks > 0)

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
