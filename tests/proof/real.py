"""Find the cuts of real worlds that some proof cases also run on.

The cuts are kept outside this repository. A cut that is not there is skipped. A folder that was
named and does not exist is an error, and so is a cut whose bytes are not the recorded ones.
"""

import json
from pathlib import Path

from fixture_capture import MIN_Y
from fixture_runtime import sha

FOLDER = "AE_REAL_TERRAIN_CACHE"
ABSENT = "AE_REAL_TERRAIN"
DEFAULT_FOLDER = Path.home() / "Library/Caches/AssemblyUrbanInfrastructure/real-terrain-v1"


def find(name, cut, environment):
    """The capture of a real cut and None, or None and why it is skipped."""
    setting = environment.get(ABSENT, "").strip()
    if setting not in ("", "absent"):
        raise ValueError(f'{ABSENT} is "absent" or not set, and it is "{setting}"')
    if setting == "absent":
        return None, "the run was told that the real cuts are absent"

    named = environment.get(FOLDER)
    if named and not Path(named).is_dir():
        raise ValueError(f"{FOLDER} names {named}, which is not a folder")
    path = Path(named or DEFAULT_FOLDER) / (name + ".json")
    if not path.exists():
        return None, f"no file at {path}"
    data = path.read_bytes()
    if (len(data), sha(data)) != (cut.size, cut.sha256):
        raise ValueError(
            f"The real cut {path} is not the recorded one: it has {len(data)} bytes with SHA-256 "
            f"{sha(data)}, and the record is {cut.size} bytes with {cut.sha256}"
        )
    return json.loads(data), None


def inner_box(capture):
    """The full-height box of a cut's chunks, less the one chunk of margin on every side."""
    chunks = capture["box"]
    low = [16 * (chunks[first] + 1) for first in ("cx", "cz")]
    high = [
        16 * (chunks[first] + chunks[count] - 1) - 1
        for first, count in (("cx", "count_x"), ("cz", "count_z"))
    ]
    return (low[0], MIN_Y, low[1]), (high[0], MIN_Y + capture["height"] - 1, high[1])
