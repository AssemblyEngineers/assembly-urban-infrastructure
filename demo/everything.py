"""The proof's site with every kind of structure, moved onto plots of the demo world.

Its designs are read from `tests/proof/everything` and its ground from the proof case when the world
is built, so the demo follows a change to either.
"""

from pathlib import Path
import re
import sys

DEMO = Path(__file__).resolve().parent

sys.path.insert(0, str(DEMO.parent / "tests"))

from fixture_world import ASSEMBLY_FILE, WORLD_FILE
from proof.catalog import CASES  # noqa: E402
from proof.terrain import HEIGHT, MIN_Y, PLANE, RUN, TERRAINS  # noqa: E402

CASE = "everything-together"
DESIGNS = DEMO.parent / "tests/proof/everything"
# What is added to every x, y and z of the site. It clears the last row of the other stops and puts
# its road at the height of the demo's ground.
MOVE = (32, 3, 480)

TOKEN = re.compile(
    r'(?P<skip>\s+|#[^\n]*)|(?P<string>"(?:[^"\\\n]|\\.)*")|(?P<number>-?\d+(?:\.\d+)?)'
    r"|(?P<name>[A-Za-z_]\w*)|(?P<mark>[{}\[\]=,])"
)
# The keys whose values hold coordinates, and every other key that the designs may write with the
# form of its value. A key in none of these stops the build, since it may hold a coordinate.
POINTS = ("from_at", "to_at", "min", "max")
LINES = ("path", "line", "points")
HEIGHTS = ("level",)
BLOCKS = ("box",)
BLOCK_LISTS = ("areas", "pads")
PLAIN = {
    **dict.fromkeys(("width", "depth", "top_height", "fill", "every", "offset"), "number"),
    **dict.fromkeys(("cut_slope", "fill_slope"), "number"),
    **dict.fromkeys(("carries", "type", "upper", "lower", "shape", "slot", "part"), "name"),
    **dict.fromkeys(("faces", "side", "top", "shoreline"), "name"),
    "kit": "string",
}
PLAIN_LISTS = {"shafts": "number", "crosses": "name", "beside": "name", "fits": "name"}
SITE_KEYS = {"format", "language", "uses", "dimension", "bounds"}
DEFINITIONS = (WORLD_FILE, ASSEMBLY_FILE)
# A declaration starts its line. The demo's types hold expressions, which `declarations` cannot read.
DECLARED = re.compile(r"^[A-Za-z_]\w*[ \t]+([A-Za-z_]\w*)[ \t]*\{", re.MULTILINE)


def declarations(text, source):
    """The declarations of a design as (kind, name, block). A block is a dict of values by key, and
    a value is a block, a list of values, or the match of one word, number or string."""
    left, at = [], 0
    while at < len(text):
        token = TOKEN.match(text, at)
        if not token:
            raise ValueError(f"{source}: cannot read {text[at : at + 20]!r}")
        if token.lastgroup != "skip":
            left.append(token)
        at = token.end()
    left.reverse()

    def next_is(mark):
        return bool(left) and left[-1][0] == mark

    def take(group=None, mark=None):
        if not left:
            raise ValueError(f"{source}: ends too early")
        token = left.pop()
        if (group and token.lastgroup != group) or (mark and token[0] != mark):
            raise ValueError(f"{source}: did not expect {token[0]!r}")
        return token

    def value():
        if next_is("["):
            take()
            items = []
            while not next_is("]"):
                items.append(value())
                if next_is(","):
                    take()
            take()
            return items
        if next_is("{"):
            return block()
        token = take()
        if token.lastgroup == "mark":
            raise ValueError(f"{source}: did not expect {token[0]!r}")
        return token

    def block():
        take(mark="{")
        entries = {}
        while not next_is("}"):
            key = take("name")[0]
            take(mark="=")
            if key in entries:
                raise ValueError(f"{source}: `{key}` is written twice")
            entries[key] = value()
            if next_is(","):
                take()
        take()
        return entries

    found = []
    while left:
        found.append((take("name")[0], take("name")[0], block()))
    return found


def written_as(value, group):
    return isinstance(value, re.Match) and value.lastgroup == group


def moved(text, source="a design"):
    """The design with MOVE added to every coordinate, and all else as it was written."""
    edits = {}

    def check(holds, key):
        if not holds:
            raise ValueError(f"{source}: demo/everything.py cannot move `{key}` as written here")

    def shift(value, by, key):
        check(written_as(value, "number") and "." not in value[0], key)
        edits[value.span()] = str(int(value[0]) + by)

    def point(value, key):
        check(isinstance(value, list) and len(value) == 3, key)
        for axis, by in zip(value, MOVE, strict=True):
            shift(axis, by, key)

    def entries(block, key):
        check(isinstance(block, dict), key)
        for key, value in block.items():
            if key in POINTS:
                point(value, key)
            elif key in LINES:
                check(isinstance(value, list), key)
                for each in value:
                    point(each, key)
            elif key in HEIGHTS:
                shift(value, MOVE[1], key)
            elif key in BLOCKS:
                entries(value, key)
            elif key in BLOCK_LISTS:
                check(isinstance(value, list), key)
                for each in value:
                    entries(each, key)
            elif key in PLAIN:
                check(written_as(value, PLAIN[key]), key)
            elif key in PLAIN_LISTS:
                check(isinstance(value, list), key)
                check(all(written_as(each, PLAIN_LISTS[key]) for each in value), key)
            else:
                check(False, key)

    for kind, _name, block in declarations(text, source):
        entries(block, kind)
    for (start, end), new in sorted(edits.items(), reverse=True):
        text = text[:start] + new + text[end:]
    return text


def names(designs):
    """The names that the designs declare, without what defines the world and its assembly."""
    return {
        name
        for design in designs
        if design.name not in DEFINITIONS
        for name in DECLARED.findall(design.read_text(encoding="utf-8"))
    }


def site_definition(directory):
    """What the world and its assembly say together."""
    said = {}
    for name in DEFINITIONS:
        path = directory / name
        ((_kind, _name, block),) = declarations(path.read_text(encoding="utf-8"), str(path))
        said.update(block)
    return said


def check_site():
    """Refuse a proof site whose definition the demo's world does not cover once it is moved."""
    proof, demo = site_definition(DESIGNS), site_definition(DEMO / "designs")
    if set(proof) != SITE_KEYS:
        raise ValueError(f"the proof's world writes {sorted(proof)}, not {sorted(SITE_KEYS)}")
    for key, name in (("language", WORLD_FILE), ("dimension", ASSEMBLY_FILE)):
        if proof[key][0] != demo[key][0]:
            raise ValueError(f"demo/designs/{name} needs `{key} = {proof[key][0]}`")
    missing = {each[0] for each in proof["uses"]} - {each[0] for each in demo["uses"]}
    if missing:
        raise ValueError(f"demo/designs/{WORLD_FILE} does not use {sorted(missing)}")
    for axis, by in enumerate(MOVE):
        low, high = (int(proof["bounds"][end][axis][0]) + by for end in ("min", "max"))
        if low < int(demo["bounds"]["min"][axis][0]) or high > int(demo["bounds"]["max"][axis][0]):
            raise ValueError(f"the moved site does not fit the bounds of demo/designs/{ASSEMBLY_FILE}")


def write(directory):
    """Write the moved designs into `directory`, and give their paths. Their file names start with
    `every_`, since the demo has a `tunnel.ae` of its own."""
    check_site()
    taken = names(sorted((DEMO / "designs").glob("*.ae")))
    directory.mkdir(parents=True, exist_ok=True)
    written = []
    for design in sorted(DESIGNS.glob("*.ae")):
        if design.name in DEFINITIONS:
            continue
        path = directory / f"every_{design.name}"
        path.write_text(moved(design.read_text(encoding="utf-8"), design.name), encoding="utf-8")
        clash = names([path]) & taken
        if clash:
            raise ValueError(f"{design.name} and demo/designs both declare {sorted(clash)}")
        written.append(path)
    return written


def ground(land):
    """Lay the ground and water of the proof case over the demo's ground, moved."""
    dx, dy, dz = MOVE
    terrain = TERRAINS[CASES[CASE].terrain]
    for chunk in terrain.snapshot()["chunks"]:
        cx, cz = chunk["chunk"]
        # The margin around the proof's box would reach into the other plots.
        if not (0 <= cx < terrain.chunks[0] and 0 <= cz < terrain.chunks[1]):
            continue
        runs = zip(chunk["runs"][::2], chunk["runs"][1::2], strict=True)
        cells = b"".join(bytes([number]) * count for number, count in runs)
        for place in range(PLANE):
            x, z = cx * 16 + place % 16 + dx, cz * 16 + place // 16 + dz
            for run in RUN.finditer(cells[place::PLANE]):
                low, high = MIN_Y + run.start() + dy, MIN_Y + run.end() - 1 + dy
                content = chunk["palette"][run[1][0]]
                land.column(x, z, low, min(high, MIN_Y + HEIGHT - 1), content)
