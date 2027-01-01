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
from fixture_world import ASSEMBLY, assembly, bindings, state

# The solved members of the test structure, in the order a solve offers them.
STRUCTURE_FILES = ("solved", "formation")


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
        store["kind"] == "solverStore"
        and re.fullmatch(ASSEMBLY + "/data/stores/[a-z][a-z0-9_]*", directory),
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


def bindings_move(site, stage, change):
    """The table that says whose each solved file is moves with the files it describes."""
    require(change["kind"] == "solutionBindings", "Expected the solution bindings")
    target = bindings(site)
    payload = staged_payload(change, stage / "bindings.json", change["fingerprint"])
    offer_path(change["newUri"], target)
    current = digest(target.read_bytes()) if target.exists() else None
    # One solve of several elements ends each offer with the same table, and an editor writes it once.
    held = (change["previousFingerprint"], change["fingerprint"])
    require(current in held, "The solution bindings changed")
    return payload, target


def solved_move(site, stage, change, design, target, staged):
    """What one solved file offer writes, as `(payload, target)`."""
    require(change["kind"] == "solvedFile" and change["version"] is None, "Expected a closed file")

    offer_path(change["designUri"], design)
    require(digest(design.read_bytes()) == change["designFingerprint"], "The design changed")
    payload = staged_payload(change, stage / staged, change["solutionFingerprint"])
    offer_path(change["newUri"], target)
    current = digest(target.read_bytes()) if target.exists() else None
    require(current == change["previousFingerprint"], "The accepted solution changed")
    return payload, target


def design_move(site, change):
    """What one design edit writes, as `(text, design file)`, while the file holds what the solver
    read. A position counts characters, so the file has to be ASCII."""
    path = Path(unquote(urlsplit(change["uri"]).path, errors="strict"))
    require(path.suffix == ".ae" and path.is_relative_to(site), f"Expected a design file: {path}")
    offer_path(change["uri"], path)
    held = path.read_bytes()
    require(digest(held) == change["fingerprint"], "The design changed")
    text = held.decode("ascii")
    lines = text.splitlines(keepends=True)

    def offset(position):
        return sum(map(len, lines[: position["line"]])) + position["character"]

    spans = [
        (offset(one["range"]["start"]), offset(one["range"]["end"]), one["newText"])
        for one in change["edits"]
    ]
    for start, end, text_of_span in sorted(spans, reverse=True):
        text = text[:start] + text_of_span + text[end:]
    return text.encode(), path


def accept_solution(site, result, element, member, design=None):
    """Move the solver's staged files to the element's solved members and its solver's store.

    A solve offers a solved file for each member it answers for and, from a solver that keeps a
    store, that store's files too. It may also propose design edits, such as the protection around a
    tunnel, which are written with them. Every offer is checked before any file is moved, so an
    element's offer is taken whole or not at all. `member` is the member the offer holds, or all of
    them in the Engine's order: the one the solution names first, then the others by name. `design`
    is the file that declares the element, when it is not named after it.
    """
    site = site.resolve(strict=True)
    require(result["outcome"] == "done" and result["refused"] is None, "Expected a completed solve")
    require(re.fullmatch("[a-f0-9]{64}", result["job"]), "Invalid job id")
    members = (member,) if isinstance(member, str) else tuple(member)
    offered = result["edit"]["documentChanges"]
    designs = [one for one in offered if one["kind"] == "designFile"]
    (table,) = [one for one in offered if one["kind"] == "solutionBindings"]
    # The guard writes nothing, and the Engine judges it before an editor writes the rest.
    apart = ("designFile", "solutionBindings", "solveGuard")
    changes = [one for one in offered if one["kind"] not in apart]
    files, stores = changes[: len(members)], changes[len(members) :]
    require(len(files) == len(members), f"Expected a solved file for each of {members}")

    design = assembly(site) / (design or element + ".ae")
    stage = state(site) / "jobs" / result["job"]
    moves = [
        solved_move(
            site,
            stage,
            change,
            design,
            assembly(site) / "data/solved" / (element + "." + name),
            "solution" if at == 0 else "solution." + name,
        )
        for at, (change, name) in enumerate(zip(files, members))
    ]
    for store in stores:
        moves += store_moves(site, stage, files[0], store, element)
    moves += [design_move(site, one) for one in designs]
    moves.append(bindings_move(site, stage, table))
    pending = state(site) / "accept.pending"
    for payload, target in moves:
        target.parent.mkdir(parents=True, exist_ok=True)
        pending.write_bytes(payload)
        os.replace(pending, target)


def solved_payload(site, element, member):
    """The bytes the solver returned, after the job data header the Engine puts before them."""
    saved = (assembly(site) / "data/solved" / (element + "." + member)).read_bytes()
    require(saved.startswith(b"AEJOBDAT\1"), f"Unknown solved file header: {saved[:9]!r}")
    return saved[13 + struct.unpack_from(">I", saved, 9)[0] :]
