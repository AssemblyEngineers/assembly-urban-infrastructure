"""Print the ID of an earlier run in which every plan part passed for this commit, or nothing.

A merge to main moves it to a commit that was checked on its branch. When that can't be shown, for
whatever reason, nothing is printed and the plan checks run.
"""

import json
import os
import re
import subprocess
import sys

WORKFLOW = ".github/workflows/verify.yml"
PART = re.compile(r"plan-(\d+)-of-(\d+)$")


def all_parts_passed(jobs):
    """Whether the jobs hold each part of one division, and each passed."""
    parts = [(PART.search(job["name"]), job["conclusion"]) for job in jobs]
    parts = [(int(found[1]), int(found[2]), said) for found, said in parts if found]
    counts = {count for _, count, _ in parts}
    return (
        len(counts) == 1
        and sorted(number for number, _, _ in parts) == list(range(1, counts.pop() + 1))
        and all(said == "success" for _, _, said in parts)
    )


def earlier_run(get, repository, commit, this_run):
    """The newest other run of this workflow and commit in which every plan part passed."""
    found = get(f"repos/{repository}/actions/runs?head_sha={commit}&status=success&per_page=100")
    for run in found["workflow_runs"]:
        if run["id"] == this_run or run["head_sha"] != commit or run["path"] != WORKFLOW:
            continue
        jobs = get(f"repos/{repository}/actions/runs/{run['id']}/jobs?per_page=100")["jobs"]
        if all_parts_passed(jobs):
            return run["id"]
    return None


def from_github(path):
    said = subprocess.run(["gh", "api", path], check=True, capture_output=True, text=True, timeout=60)
    return json.loads(said.stdout)


def said_about(get, environment):
    """The run's ID as text, or nothing when no run is found or the question fails."""
    try:
        run = earlier_run(
            get,
            environment["GITHUB_REPOSITORY"],
            environment["GITHUB_SHA"],
            int(environment["GITHUB_RUN_ID"]),
        )
    except Exception as failure:  # Without an answer the plan checks have to run.
        print(f"No earlier run could be read: {failure}", file=sys.stderr)
        return ""
    return str(run) if run else ""


if __name__ == "__main__":
    print(said_about(from_github, os.environ))
