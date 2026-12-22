"""Accept a closed-document solve in an exclusively owned test site.

The Engine offers an accepted solution as an edit and leaves applying it to the editor, so the
harness applies it here with the editor's checks: nothing moved since the solver looked.
"""

import os
from pathlib import Path
import re
import struct
from urllib.parse import unquote, urlsplit

from fixture_runtime import sha


def digest(data):
    return "sha256:" + sha(data)


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def offer_path(uri, expected):
    """The offered URI must name exactly the expected file, reached through no link."""
    parsed = urlsplit(uri)
    require(
        parsed.scheme == "file" and not (parsed.netloc or parsed.query or parsed.fragment),
        f"Expected a local file URI for {expected}",
    )
    require(Path(unquote(parsed.path, errors="strict")) == expected, f"Expected {expected}")
    require(expected == expected.resolve(), f"Expected a direct path to {expected}")
    return expected


def accept_solution(site, result, element, member):
    """Move the solver's staged file to the element's solved member.

    A solve that also offers solver store files is refused: no component here keeps a store.
    """
    site = site.resolve(strict=True)
    require(result["outcome"] == "done" and result["refused"] is None, "Expected a completed solve")
    require(re.fullmatch("[a-f0-9]{64}", result["job"]), "Invalid job id")
    (solved,) = result["edit"]["documentChanges"]
    require(solved["kind"] == "solvedFile" and solved["version"] is None, "Expected a closed file")

    design = offer_path(solved["designUri"], site / (element + ".ae"))
    require(digest(design.read_bytes()) == solved["designFingerprint"], "The design changed")
    staged = offer_path(solved["oldUri"], site / ".ae/jobs" / result["job"] / "solution")
    payload = staged.read_bytes()
    require(digest(payload) == solved["solutionFingerprint"], "The staged file changed")
    target = offer_path(solved["newUri"], site / "data/solved" / (element + "." + member))
    current = digest(target.read_bytes()) if target.exists() else None
    require(current == solved["previousFingerprint"], "The accepted solution changed")

    target.parent.mkdir(parents=True, exist_ok=True)
    pending = site / ".ae/accept.pending"
    pending.write_bytes(payload)
    os.replace(pending, target)


def solved_payload(site, element, member):
    """The bytes the solver returned, after the job data header the Engine puts before them."""
    saved = (site / "data/solved" / (element + "." + member)).read_bytes()
    require(saved.startswith(b"AEJOBDAT\1"), f"Unknown solved file header: {saved[:9]!r}")
    return saved[13 + struct.unpack_from(">I", saved, 9)[0] :]
