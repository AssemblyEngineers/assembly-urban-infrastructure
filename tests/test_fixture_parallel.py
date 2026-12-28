"""The runner of the plan checks: what it prints, and that no failure is lost."""

import contextlib
import functools
import io
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import types
import unittest

from fixture_parallel import name_of, on_private_site, part_of, run_checks
from plan_seconds import table


def says(text):
    print("said", text)


def fails(text):
    raise AssertionError(f"wrong {text}")


def leaves():
    sys.exit(0)


def dies():
    os._exit(0)


def writes(path):
    Path(path).write_text("ran")


def of_a_site(ae, site):
    raise NotImplementedError


def of_a_case(case, ae, site):
    raise NotImplementedError


def named(name):
    """A check that the runner calls by this name."""
    function, _, case = name.partition(" [")
    check = types.FunctionType(says.__code__, {}, function)
    return functools.partial(check, case.rstrip("]")) if case else check


def mixed_checks():
    """Checks from the table, others that it lacks, and one twice. The rest of the table is of
    checks that are gone."""
    known = json.loads(Path(__file__).with_name("plan_seconds.json").read_text())["checks"]
    listed = [named(name) for name in list(known)[::2]]
    return [*listed, *(named(f"new_{n}") for n in range(40)), listed[0]]


PRINT_PART = """
import sys
from fixture_parallel import name_of, part_of
from test_fixture_parallel import mixed_checks
print(*map(name_of, part_of(mixed_checks(), sys.argv[1])), sep="\\n")
"""


class RunChecksTest(unittest.TestCase):
    def run_all(self, *checks):
        out, err, stopped = io.StringIO(), io.StringIO(), None
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            try:
                run_checks(checks, workers=2)
            except SystemExit as stop:
                stopped = stop.code
        return out.getvalue(), err.getvalue(), stopped

    def test_output_comes_in_the_order_given(self):
        out, _, stopped = self.run_all(*(functools.partial(says, str(n)) for n in range(4)))

        said = [line for line in out.splitlines() if line.startswith("said")]
        self.assertEqual(["said 0", "said 1", "said 2", "said 3"], said)
        self.assertIn("4 checks passed", out)
        self.assertIsNone(stopped)

    def test_a_failure_is_named_and_the_rest_still_runs(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "ran"
            out, err, stopped = self.run_all(
                functools.partial(fails, "first"), functools.partial(writes, str(path))
            )
            self.assertEqual("ran", path.read_text())

        self.assertIn("AssertionError: wrong first", err)
        self.assertEqual("1 of 2 checks failed: fails [first]", stopped)
        self.assertNotIn("checks passed", out)

    def test_a_check_that_exits_cleanly_has_not_passed(self):
        _, _, stopped = self.run_all(leaves)

        self.assertEqual("1 of 1 checks failed: leaves", stopped)

    def test_a_process_that_dies_fails_the_run(self):
        with self.assertRaises(Exception):
            self.run_all(dies)

    def test_names_tell_cases_apart(self):
        self.assertEqual("of_a_site", name_of(functools.partial(on_private_site(of_a_site), 1, 2)))
        case = on_private_site(functools.partial(of_a_case, "steep"))
        self.assertEqual("of_a_case [steep]", name_of(functools.partial(case, 1, 2)))


class PartOfTest(unittest.TestCase):
    def test_the_parts_hold_every_check_once(self):
        checks = [functools.partial(says, str(n)) for n in range(11)]
        for count in (1, 2, 3, 12):
            parts = [part_of(checks, f"{number}/{count}") for number in range(1, count + 1)]
            held = [name_of(check) for part in parts for check in part]
            self.assertEqual(sorted(map(name_of, checks)), sorted(held))

    def test_checks_with_the_same_name_all_run(self):
        checks = [functools.partial(says, n) for n in range(5)]
        parts = [part_of(checks, f"{number}/2") for number in (1, 2)]
        self.assertEqual(list(range(5)), sorted(check.args[0] for part in parts for check in part))

    def test_machines_of_their_own_divide_alike(self):
        # Every part comes from a process with other hashes, as on another machine.
        held = []
        for number in range(1, 5):
            held += subprocess.run(
                [sys.executable, "-B", "-c", PRINT_PART, f"{number}/4"],
                cwd=Path(__file__).parent,
                env=os.environ | {"PYTHONHASHSEED": str(number)},
                check=True,
                capture_output=True,
                text=True,
            ).stdout.splitlines()
        self.assertEqual(sorted(map(name_of, mixed_checks())), sorted(held))

    def test_long_checks_go_to_different_parts(self):
        known = json.loads(Path(__file__).with_name("plan_seconds.json").read_text())["checks"]
        longest = sorted(known, key=known.get)[-3:]
        checks = [named(name) for name in longest]
        self.assertEqual(longest, [name_of(check) for check in checks])
        parts = [part_of(checks, f"{number}/3") for number in (1, 2, 3)]
        self.assertEqual([1, 1, 1], [len(part) for part in parts])

    def test_without_a_part_every_check_runs(self):
        self.assertEqual([0, 1, 2], part_of(range(3), None))

    def test_a_part_out_of_range_stops(self):
        for part in ("0/2", "3/2"):
            with self.assertRaises(ValueError):
                part_of(range(3), part)


class PlanSecondsTest(unittest.TestCase):
    def test_the_table_holds_long_checks_and_the_mean_of_the_others(self):
        log = "2026-12-28T16:34:54.8Z a [b]: passed in 300 s\nc: passed in 20 s\n"
        log += "d: passed in 41 s\n"
        self.assertEqual({"others": 30, "checks": {"a [b]": 300}}, table([log]))

    def test_job_and_step_before_the_time_are_no_part_of_the_name(self):
        log = "plan-1-of-4\tRun a check\t2026-12-28T16:34:54.8Z a [b]: passed in 300 s\n"
        self.assertEqual({"a [b]": 300}, table([log])["checks"])


if __name__ == "__main__":
    unittest.main()
