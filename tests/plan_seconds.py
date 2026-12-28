"""Write how long the longest plan checks took, from the logs of the plan parts of one run.

python3 tests/plan_seconds.py LOG... reads what `planTest` printed, once for each part. The logs may
be those of the jobs or what `gh run view --log` prints, which starts each line with job and step.
"""

import json
from pathlib import Path
import re
import sys

# Below this a check moves too little to be worth a line.
LISTED_FROM = 100


def seconds_in(text):
    """The seconds of every check that passed, by its name."""
    before = r"(?:.*?\d{4}-\d\d-\d\dT\S+Z )?"
    lines = re.finditer(rf"^{before}(\S.*): passed in (\d+) s$", text, re.MULTILINE)
    return {line[1]: int(line[2]) for line in lines}


def table(logs):
    """The checks from LISTED_FROM seconds on, and the mean of all others."""
    measured = {}
    for log in logs:
        measured |= seconds_in(log)
    listed = {name: took for name, took in sorted(measured.items()) if took >= LISTED_FROM}
    others = [took for took in measured.values() if took < LISTED_FROM]
    return {"others": round(sum(others) / max(1, len(others))), "checks": listed}


if __name__ == "__main__":
    if len(sys.argv) < 2:
        raise SystemExit(__doc__)
    written = table(Path(log).read_text(encoding="utf-8") for log in sys.argv[1:])
    if not written["checks"]:
        raise SystemExit("the logs name no long check")
    target = Path(__file__).with_name("plan_seconds.json")
    target.write_text(json.dumps(written, indent=2) + "\n", encoding="utf-8")
