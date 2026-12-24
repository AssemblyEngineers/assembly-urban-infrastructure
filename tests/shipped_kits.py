"""Read the kits the extension ships, for the checks that need their names, blocks and grids.

`planTest` holds the kits to the canonical form that `ae fmt` writes, in which each entry starts and
ends at the left margin, so this is no reader of the language.
"""

from dataclasses import dataclass
import json
import re

from fixture_runtime import ROOT

KITS = ROOT / "library/data/kits"
NAMES = ("modern_concrete", "plain_stone")
# The entries of a 1.20.1 registry dump for the blocks the kits use.
REGISTRY = ROOT / "tests/shipped_kits_registry.json"


@dataclass(frozen=True)
class Section:
    """`cells` gives the role of each cell by its columns to the right of the path and its rows
    above it."""

    cells: dict


@dataclass(frozen=True)
class Kit:
    """`roles` gives a block string by name, `braces` one by name and slope band, and `parts` the
    role of each cell by how far forward, up and to the right it lies."""

    roles: dict
    braces: dict
    sections: dict
    parts: dict


def uncommented(text):
    return re.sub(r"#.*", "", text)


def built_in_types():
    """The name and the text of each type the library ships."""
    text = "".join(file.read_text() for file in sorted((ROOT / "library").glob("*.ae")))
    return re.findall(r"^\w+_type (\w+) \{$(.*?)^\}", uncommented(text), re.M | re.S)


def block_of(string):
    """A block string as the block's id and the properties it names."""
    block, _, properties = string.partition("[")
    return block, dict(one.split("=") for one in properties.rstrip("]").split(",") if one)


def registry():
    return json.loads(REGISTRY.read_text())


def read_section(body, legend):
    column, row = map(int, re.search(r"at = \[(\d+), (\d+)\]", body).groups())
    rows = re.findall(r'"([a-z.]+)"', body)
    return Section({
        (across - column, row - down): legend[letter]
        for down, line in enumerate(rows)
        for across, letter in enumerate(line)
        if letter != "."
    })


def read_part(body):
    cells = re.findall(r"at = \[(-?\d+), (-?\d+), (-?\d+)\] role = (\w+)", body)
    assert len(cells) == body.count("role ="), "a cell is not written as `at`, then `role`"
    return {(int(forward), int(up), int(right)): role for forward, up, right, role in cells}


def read(name):
    text = uncommented((KITS / (name + ".aekit")).read_text())
    entries = {}
    for kind, entry, body in re.findall(r"^(\w+) (\w+) \{$(.*?)^\}", text, re.M | re.S):
        entries.setdefault(kind, {})[entry] = body

    (kit,) = entries["kit"].values()
    roles = re.search(r"roles = \{(.*?)\}", kit, re.S).group(1)
    legend = dict(re.findall(r"(\w+) = (\w+)", re.search(r"legend = \{(.*?)\}", kit, re.S).group(1)))
    return Kit(
        roles=dict(re.findall(r'(\w+) = "([^"]+)"', roles)),
        braces={
            brace: dict(re.findall(r'(\w+) = "([^"]+)"', body))
            for brace, body in entries["brace"].items()
        },
        sections={
            section: read_section(body, legend) for section, body in entries["section"].items()
        },
        parts={part: read_part(body) for part, body in entries["part"].items()},
    )


def state_of(string, registry):
    """A block's id and the whole state it is placed in: the registry's default and what the string
    names."""
    block, properties = block_of(string)
    return block, registry[block]["states"]["default"] | properties


def block_strings(kit):
    """Every block string of a kit."""
    return [*kit.roles.values(), *(one for brace in kit.braces.values() for one in brace.values())]
