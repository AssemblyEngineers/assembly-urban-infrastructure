"""Change each number, word and list entry of `library/*.ae` once and list the changes that no
golden result notices.

    ./gradlew fixtureSite && python3 -E -B tests/type_mutations.py

It is a tool to run when a type or a case changes, not part of `check`. Each change is made in a
copy of the type that the site declares, and the four cases of the type are solved and planned with
it. A change is noticed when a solve stops, a plan has a finding or a golden result differs.

The changes: a whole number goes up by one and a longest span down by one, since a limit that is
raised cannot show. A fraction gets the next denominator, a share of 0 becomes 1/8 and a place at
the start or end of a line moves an eighth inward. A word becomes another word that its field
takes, a role `gate`, which no type uses, a name a type refers to the next one it defines and a
name a type defines a name of its own. A list loses one entry.
"""

import argparse
from concurrent.futures import ThreadPoolExecutor
import os
from pathlib import Path
import re
import sys
import traceback

from fixture_publication import private_site
from fixture_runtime import PIN, ROOT, validate_runtime
import type_cases
import type_goldens
from fixture_world import assembly

TOKEN = re.compile(r"#[^\n]*|-?\d+(?:/\d+)?|[a-z_][a-z0-9_]*|[=\[\]{},]")
TYPE = re.compile(r"^(bridge|wall|tunnel)_type (\w+) \{$.*?^\}$", re.M | re.S)
WORDS = {
    "side": {"both": "left", "left": "right", "right": "left", "center": "left"},
    "from": {"foot": "top", "top": "foot"},
    "base": {
        "soffit": "deck", "deck": "soffit", "top": "foot", "foot": "top",
        "crown": "floor", "floor": "crown",
    },
    "to_side": {"opposite": "same", "same": "opposite"},
    "where": {"above": "below", "below": "above", "roof": "walls", "floor": "walls", "walls": "roof"},
    "method": {"bored": "covered", "covered": "bored"},
    "faces": {"back": "none", "none": "back"},
    "holds": {"water": "nothing", "nothing": "water"},
    "top": {"line": "crest", "crest": "line"},
    "brace": {"hanger": "post", "post": "hanger", "web": "crossbeam", "crossbeam": "web"},
    "joint": {"crossbeam_joint": "web_joint", "web_joint": "crossbeam_joint"},
    "section": {"conduit": "culvert"},
    "ladder": {"rungs": "bollard"},
}
ROLES = ("part", "footing", "cap", "coping", "abutment", "rib", "portal", "underside")
SPARE_ROLE = "gate"
REFERENCES = ("to", "from", "follows", "support")


def types():
    """The source of each built-in type, by name."""
    found = {}
    for design in sorted((ROOT / "library").glob("*.ae")):
        for match in TYPE.finditer(design.read_text()):
            found[match[2]] = match[0]
    return found


def tokens(source):
    return [match for match in TOKEN.finditer(source) if not match[0].startswith("#")]


def number(key, text):
    """Another value for a number of a field."""
    if "/" in text:
        numerator, denominator = text.split("/")
        return f"{numerator}/{int(denominator) + 1}"
    if key in ("at", "from", "to"):
        return {"0": "1/8", "1": "7/8"}[text]
    if key.startswith("share") and text == "0":
        return "1/8"
    return str(int(text) + (-1 if key == "max_span" else 1))


def value(key, text, names):
    """Another value for a field, or `None` when the field is not one this knows."""
    if re.fullmatch(r"-?\d+(/\d+)?", text):
        return number(key, text)
    if key in ROLES:
        return SPARE_ROLE
    if key == "name":
        return text + "_other"
    if key in REFERENCES and text in names:
        # The next name the type defines, or one it does not where it defines no other.
        return names[(names.index(text) + 1) % len(names)] if len(set(names)) > 1 else "undefined"
    return WORDS[key][text]


def lists(found):
    """Each list of the source as `(key, entries)`, where an entry is the pair of its first and
    last token. A record that stands alone in braces is one entry."""
    for at, match in enumerate(found):
        if match[0] != "[":
            continue
        key, depth, entries, first = found[at - 2][0], 0, [], None
        for index in range(at + 1, len(found)):
            text = found[index][0]
            if text in "{[":
                first = index if depth == 0 else first
                depth += 1
            elif text in "}]":
                if depth == 0:
                    break
                depth -= 1
                if depth == 0:
                    entries.append((first, index))
        yield key, entries


def changes(source):
    """Each change of one type as `(what, changed source)`."""
    found = tokens(source)
    # What a `to`, `from` or `follows` can refer to: the names of the guides and supports.
    names = [
        found[at + 2][0]
        for key, entries in lists(found)
        if key in ("guides", "supports")
        for first, last in entries
        for at in range(first, last)
        if found[at][0] == "name"
    ]
    for at, match in enumerate(found):
        if match[0] != "=" or found[at + 1][0] in "[{":
            continue
        key, old = found[at - 1][0], found[at + 1]
        new = value(key, old[0], names)
        line = source.count("\n", 0, old.start()) + 1
        yield f"line {line}: {key} = {old[0]} to {new}", (
            source[: old.start()] + new + source[old.end() :]
        )
    for key, entries in lists(found):
        for place, (first, last) in enumerate(entries):
            start, end = found[first].start(), found[last].end()
            if place + 1 < len(entries):
                end = found[entries[place + 1][0]].start()
            elif place:
                start = found[entries[place - 1][1]].end()
            yield f"{key}: without entry {place + 1}", source[:start] + source[end:]


def renamed(source):
    return re.sub(r"^(\w+_type) (\w+)", r"\1 \2_changed", source)


def noticed(ae, target, name, source):
    """Why the golden results of a type notice a changed source of it, or an empty string."""
    found = [case for case in type_cases.cases() if case.type == name]
    with private_site(target) as site:
        inputs = type_goldens.prepare(site, found, "\n" + renamed(source) + "\n")
        design = assembly(site) / "types.ae"
        written = design.read_text()
        assert written.count(f"  type = {name}\n") == len(found), name
        design.write_text(written.replace(f"  type = {name}\n", f"  type = {name}_changed\n"))
        try:
            produced = type_goldens.results(ae, site, found, inputs)
        except AssertionError as failed:
            return "stopped, refused or found: " + str(failed)[:300]
    for case in found:
        stored = (type_goldens.GOLDENS / f"{case.name}.txt").read_text()
        if produced[case.name] != stored:
            return "differs: " + case.name
    return ""


def main(argv):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    runtime = os.environ.get("AE_RUNTIME") or Path.home() / PIN["path"]
    parser.add_argument("--runtime", type=Path, default=Path(runtime))
    parser.add_argument("--fixture", type=Path, default=ROOT / "build/fixture")
    parser.add_argument("--workers", type=int, default=4)
    parser.add_argument("--only", help="the one type to change")
    parser.add_argument("--verbose", action="store_true", help="say how each change is noticed")
    options = parser.parse_args(argv)
    validate_runtime(options.runtime)
    ae = options.runtime / "ae"

    sources = types()
    if options.only:
        sources = {options.only: sources[options.only]}
    tried = [(name, what, changed) for name, source in sources.items()
             for what, changed in changes(source)]

    with ThreadPoolExecutor(options.workers) as pool:
        # Unchanged, a copy has to give the golden results, or no answer below means anything.
        same = pool.map(lambda name: noticed(ae, options.fixture, name, sources[name]), sources)
        for name, why in zip(sources, same, strict=True):
            assert not why, (name, "an unchanged copy", why)
        answers = list(pool.map(lambda one: noticed(ae, options.fixture, one[0], one[2]), tried))

    for (name, what, _), why in zip(tried, answers, strict=True):
        if options.verbose and why:
            print(f"noticed {name}, {what}: {why}")
    unseen = [(name, what) for (name, what, _), why in zip(tried, answers, strict=True) if not why]
    for name, what in unseen:
        print(f"unnoticed {name}, {what}")
    print(f"{len(tried)} changes, {len(tried) - len(unseen)} noticed, {len(unseen)} unnoticed")


if __name__ == "__main__":
    try:
        main(sys.argv[1:])
    except Exception:
        traceback.print_exc()
        sys.exit(1)
