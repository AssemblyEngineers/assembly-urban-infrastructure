"""The run on main leaves the plan checks out only when they passed for the same commit."""

import contextlib
import io
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / ".github/scripts"))

from plans_passed import WORKFLOW, all_parts_passed, earlier_run, said_about


def jobs(*numbers, count=3, said="success"):
    return [{"name": "java / checks", "conclusion": "success"}] + [
        {"name": f"java / plan-{number}-of-{count}", "conclusion": said} for number in numbers
    ]


def github(runs, jobs_of):
    """A stand-in for GitHub that knows these runs and their jobs."""

    def get(path):
        if "/jobs" in path:
            return {"jobs": jobs_of[int(path.split("/runs/")[1].split("/")[0])]}
        return {"workflow_runs": runs}

    return get


def run(number, commit="abc", path=WORKFLOW):
    return {"id": number, "head_sha": commit, "path": path}


class PlansPassedTest(unittest.TestCase):
    def test_every_part_has_to_be_there_and_pass(self):
        self.assertTrue(all_parts_passed(jobs(1, 2, 3)))
        self.assertFalse(all_parts_passed(jobs(1, 3)))
        self.assertFalse(all_parts_passed(jobs(1, 2) + jobs(3, said="failure")))
        self.assertFalse(all_parts_passed(jobs(1, 2) + jobs(3, count=5)))
        self.assertFalse(all_parts_passed(jobs(1, 2, 2, 3)))

    def test_a_run_that_left_the_plans_out_proves_nothing(self):
        self.assertFalse(all_parts_passed(jobs()))
        found = github([run(8), run(7)], {8: jobs(), 7: jobs(1, 2, 3)})
        self.assertEqual(7, earlier_run(found, "owner/name", "abc", 9))

    def test_only_another_run_of_the_same_commit_and_workflow_counts(self):
        full = jobs(1, 2, 3)
        others = [run(9), run(8, commit="def"), run(7, path=".github/workflows/release.yml")]
        found = github(others, {9: full, 8: full, 7: full})
        self.assertIsNone(earlier_run(found, "owner/name", "abc", 9))

    def test_no_answer_is_empty_text(self):
        # Any other text would leave the plan checks out.
        here = {"GITHUB_REPOSITORY": "owner/name", "GITHUB_SHA": "abc", "GITHUB_RUN_ID": "9"}
        self.assertEqual("7", said_about(github([run(7)], {7: jobs(1, 2, 3)}), here))
        self.assertEqual("", said_about(github([], {}), here))
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual("", said_about(github([run(7)], {}), here))
            self.assertEqual("", said_about(github([], {}), {}))


if __name__ == "__main__":
    unittest.main()
