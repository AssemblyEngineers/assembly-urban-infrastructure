"""Accept a closed-document solve in an exclusively owned test site.

The Engine offers an accepted solution as an edit and leaves applying it to the editor, so the
harness applies it here with the editor's checks: nothing moved since the solver looked.
"""

import json
import os
from pathlib import Path, PurePosixPath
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


def store_fingerprint(root):
    """The Engine's digest of a solver store: every owner and file by name, each file's content."""
    entries = []
    for child in root.iterdir() if root.exists() else ():
        if child.is_dir():
            entries.append([child.name + "/", None])
        for file in child.iterdir() if child.is_dir() else (child,):
            entries.append([file.relative_to(root).as_posix(), digest(file.read_bytes())])
    encoded = json.dumps(sorted(entries), separators=(",", ":"), ensure_ascii=False)
    return digest(encoded.encode())


def staged_payload(change, staged, fingerprint):
    """The bytes of one offered file, if it still holds what the solver wrote."""
    payload = offer_path(change["oldUri"], staged).read_bytes()
    require(digest(payload) == fingerprint, f"The staged file changed: {staged}")
    return payload


def store_moves(site, stage, solved, store, element):
    """What one solver store offer writes, as `(payload, target)` pairs."""
    directory = store.get("directory", "")
    require(
        store["kind"] == "solverStore" and re.fullmatch("data/stores/[a-z][a-z0-9_]*", directory),
        "Expected a solver store",
    )
    for key in ("solutionFingerprint", "designFingerprint"):
        require(store[key] == solved[key], f"The store and the solution disagree on {key}")
    root = site / directory
    require(root == root.resolve(), f"Expected a direct path to {root}")
    require(store_fingerprint(root) == store["fingerprint"], "The accepted store changed")

    moves = []
    for one in store["files"]:
        name = PurePosixPath(one["path"])
        require(name.parts[:1] == (element,) and ".." not in name.parts, f"Unexpected {name}")
        payload = staged_payload(one, stage / "store" / name, one["fingerprint"])
        moves.append((payload, offer_path(one["newUri"], root / name)))
    return moves


def accept_solution(site, result, element, member, design=None):
    """Move the solver's staged files to the element's solved member and its solver's store.

    A solve offers its solved file and, from a solver that keeps a store, that store's files too.
    Every offer is checked before any file is moved. `design` is the file that declares the element,
    when it is not named after it.
    """
    site = site.resolve(strict=True)
    require(result["outcome"] == "done" and result["refused"] is None, "Expected a completed solve")
    require(re.fullmatch("[a-f0-9]{64}", result["job"]), "Invalid job id")
    solved, *stores = result["edit"]["documentChanges"]
    require(solved["kind"] == "solvedFile" and solved["version"] is None, "Expected a closed file")

    design = offer_path(solved["designUri"], site / (design or element + ".ae"))
    require(digest(design.read_bytes()) == solved["designFingerprint"], "The design changed")
    stage = site / ".ae/jobs" / result["job"]
    payload = staged_payload(solved, stage / "solution", solved["solutionFingerprint"])
    target = offer_path(solved["newUri"], site / "data/solved" / (element + "." + member))
    current = digest(target.read_bytes()) if target.exists() else None
    require(current == solved["previousFingerprint"], "The accepted solution changed")

    moves = [(payload, target)]
    for store in stores:
        moves += store_moves(site, stage, solved, store, element)
    pending = site / ".ae/accept.pending"
    for payload, target in moves:
        target.parent.mkdir(parents=True, exist_ok=True)
        pending.write_bytes(payload)
        os.replace(pending, target)


def solved_payload(site, element, member):
    """The bytes the solver returned, after the job data header the Engine puts before them."""
    saved = (site / "data/solved" / (element + "." + member)).read_bytes()
    require(saved.startswith(b"AEJOBDAT\1"), f"Unknown solved file header: {saved[:9]!r}")
    return saved[13 + struct.unpack_from(">I", saved, 9)[0] :]
