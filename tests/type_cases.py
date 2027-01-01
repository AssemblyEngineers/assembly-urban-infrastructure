"""The built-in types on a straight and a curved line with each shipped kit, on one flat site.

The golden results (`type_goldens`) and the gate case `types` (`gate_cases`) both build the design
here, so what a golden file holds is what stands on the sandbox. `tests/gate-cases/types` holds the
design as written, and `walk.txt` beside it says where each structure stands.

A bridge is a `test_structure`, a wall a `test_wall` and a tunnel a `test_tunnel` that carries a
stand-in road of its own. A weir is a `weir` between two water bodies of its own, over a step in the
ground. Nothing here digs the water bodies, so no water runs on the sandbox.
"""

from dataclasses import dataclass, replace

from fixture_capture import AIR, GROUND_Y
from fixture_runtime import ROOT
from gate_capture import BEDROCK, STONE, block_state, flat_capture
import shipped_kits
from fixture_world import assembly_text, world_text

DESIGNS = ROOT / "tests/gate-cases/types"
LINES = ("straight", "curved")
# The site's floor is the top of the flat ground. It is the bed every support and wall stands on,
# so their lowest block is the first one above the ground.
BED = GROUND_Y
TOP = 15
# The widest the site may be before the next type starts a new row, and the room between two cases.
ROW_WIDTH = 300
GAP = 2
COMPONENTS = ("earthworks", "urban_infrastructure", "roadfixture", "structurefixture",
              "walltunnelfixture")
WORLD = "urban_infrastructure_types"


@dataclass(frozen=True)
class Shape:
    """How one type is built here.

    `length` is the run of the straight line in blocks, `leg` each of the two legs of the curved one
    and `radius` its corner. `up` is the height of the path above the bed. `reach` is the most that
    anything stands to a side of the line. `members` are written to the structure as they are, and
    `ground` is the height above the bed of the surface a wall's crest follows.

    A weir's path is two points, so its curved case is a slant, the one other line it can take: it
    steps `radius` blocks aside over `leg`. Its `up` is the upper water's level above the bed, and
    `ground` the lower one's.
    """

    kind: str
    length: int
    leg: int
    radius: int
    up: int
    reach: int
    members: tuple = ()
    ground: int | None = None


# A lock stands on a straight path between two waters and a culvert stands in the water that it lets
# through, so neither has a case on the flat site. The gate cases build them.
NO_CASE = {"std_culvert", "std_lock"}
# The straight length and the curved leg are in blocks, `up` is the height of the line above the
# bed and `reach` the room to each side of it. A number here is picked so that a field of the type
# shows.
TYPES = {
    # 21 stations of length take two piers 8 apart and one 9 apart.
    "std_piers": Shape("bridge", 21, 15, 7, 7, 5),
    # 31 take two bents 12 apart and one 13 apart.
    "std_bents": Shape("bridge", 31, 20, 8, 8, 6),
    # 38 take two flared piers 15 apart and one 16 apart.
    "std_flared": Shape("bridge", 38, 20, 8, 8, 5),
    # A span of exactly 16 stations on the straight line, the most `max_span` allows.
    "std_beam": Shape("bridge", 19, 9, 5, 5, 5),
    # High enough that the springings stand clear of the ground.
    "std_arch": Shape("bridge", 48, 28, 12, 16, 8),
    "std_truss": Shape("bridge", 24, 15, 7, 4, 6),
    # Its towers stand four blocks out, and their footings two further.
    "std_suspension": Shape("bridge", 48, 28, 12, 6, 9),
    # Deep enough that the batter steps out more than once.
    "std_retaining": Shape("wall", 17, 14, 9, 9, 7, ("top = line",)),
    "std_headwall": Shape("wall", 12, 10, 6, 6, 6, ground=6),
    "std_quay": Shape("wall", 16, 13, 8, 8, 8, ("top = line",)),
    "std_dam": Shape("wall", 16, 17, 11, 9, 10),
    "std_barrier": Shape("wall", 12, 10, 6, 0, 6),
    # 30 stations of length take five bays of lamps 8 apart and three 9 apart.
    "std_bored": Shape("tunnel", 30, 17, 8, 3, 8),
    "std_covered": Shape("tunnel", 30, 17, 8, 3, 8),
    # A drop of 3 whose lower water starts 10 blocks past the crest: a floor in two steps.
    "std_weir": Shape("weir", 14, 14, 4, 6, 8, ground=3),
}
# How far past the first point of a weir its lower water starts.
WEIR_POOL = 10

# The types that only a conduit builds. A tunnel that carries a road is wider than they are, so no
# case here holds them, and `fixture_conduits` solves and plans them.
CONDUIT_TYPES = ("std_sewer", "std_drain")


@dataclass(frozen=True)
class Case:
    """One structure of one type, one line and one kit. `origin` is the lowest x and z of the
    ground it has to itself, and `size` its extent along x and z."""

    type: str
    line: str
    kit: str
    shape: Shape
    origin: tuple
    size: tuple

    @property
    def name(self):
        return f"{self.type}_{self.line}_{self.kit}"

    def corners(self):
        """The corners of the line. A curved one turns to the right, from +x to +z."""
        x, z = self.origin[0] + self.shape.reach, self.origin[1] + self.shape.reach
        y = BED + self.shape.up
        if self.line == "straight":
            return [(x, y, z), (x + self.shape.length, y, z)]
        leg = self.shape.leg
        if self.shape.kind == "weir":
            return [(x, y, z), (x + leg, y, z + self.shape.radius)]
        return [(x, y, z), (x + leg, y, z), (x + leg, y, z + leg)]


def size(shape, line):
    side = 2 * shape.reach
    if line == "straight":
        return (shape.length + side, side)
    return (shape.leg + side, shape.leg + side)


def block(name, shape):
    """The four cases of one type from a corner at 0, 0, and the room they take: the two straight
    lines one behind the other, and the two curved ones beside them."""
    found = []
    x = z = 0
    straight, curved = (size(shape, line) for line in LINES)
    for kit in shipped_kits.NAMES:
        found.append(Case(name, "straight", kit, shape, (0, z), straight))
        z += straight[1] + GAP
    x = straight[0] + GAP
    for kit in shipped_kits.NAMES:
        found.append(Case(name, "curved", kit, shape, (x, 0), curved))
        x += curved[0] + GAP
    return found, (x - GAP, max(z - GAP, curved[1]))


def cases(types=TYPES):
    """Every case in the order of `types`, each type's four together. A row of types ends where the
    next one would pass `ROW_WIDTH`."""
    found = []
    x = z = depth = 0
    for name, shape in types.items():
        own, (wide, deep) = block(name, shape)
        if x and x + wide > ROW_WIDTH:
            x, z, depth = 0, z + depth + GAP, 0
        for case in own:
            origin = (x + case.origin[0], z + case.origin[1])
            found.append(replace(case, origin=origin))
        x += wide + GAP
        depth = max(depth, deep)
    return found


def positions(corners):
    return "[" + ", ".join(f"[{x}, {y}, {z}]" for x, y, z in corners) + "]"


def weir_design(case, type_name):
    """A weir and the two water bodies it lets water fall between: the upper one behind its first
    point, and the lower one from `WEIR_POOL` blocks past it, wide enough for the second point."""
    corners = case.corners()
    (x, _, z), (end_x, _, end_z) = corners
    aside = end_z - z
    waters = (
        ("upper", [(x - case.shape.reach + 1, 0, z), (x - 1, 0, z)], 3, case.shape.up),
        ("lower", [(x + WEIR_POOL, 0, z + aside), (end_x + 2, 0, z + aside)], 3 + 2 * aside,
         case.shape.ground),
    )
    lines = []
    for word, points, width, level in waters:
        lines += [
            f"water_body {case.name}_{word} {{",
            "  shape = channel",
            f"  width = {width}",
            f"  points = {positions(points)}",
            f"  level = {BED + level}",
            "  depth = 2",
            "}",
        ]
    lines += [
        f"weir {case.name} {{",
        f"  type = {type_name or case.type}",
        f"  path = {positions(corners)}",
        f"  upper = {case.name}_upper",
        f"  lower = {case.name}_lower",
        f'  kit = "urban_infrastructure:kits/{case.kit}.aekit"',
        "}",
    ]
    return "\n".join(lines) + "\n"


def waters():
    """The names of the water bodies beside the weirs."""
    return tuple(
        f"{case.name}_{word}"
        for case in cases()
        if case.shape.kind == "weir"
        for word in ("upper", "lower")
    )


def design(case, type_name=None):
    """The elements of a case as a design writes them: the structure, and the road a tunnel
    carries. `type_name` names another type than the case's, such as a changed copy of it."""
    if case.shape.kind == "weir":
        return weir_design(case, type_name)
    corners = case.corners()
    radius = [f"  radius = [{case.shape.radius}]"] if len(corners) > 2 else []
    kit = f'  kit = "urban_infrastructure:kits/{case.kit}.aekit"'
    kind = {"bridge": "test_structure", "wall": "test_wall", "tunnel": "test_tunnel"}
    lines = [f"{kind[case.shape.kind]} {case.name} {{", f"  type = {type_name or case.type}"]
    road = []
    if case.shape.kind == "tunnel":
        lines.append(f"  carries = {case.name}_road")
        road = [
            f"road {case.name}_road {{",
            f"  line = {positions(corners)}",
            f"  radius = [{case.shape.radius if len(corners) > 2 else ''}]",
            "  width = 5",
            '  kit = "kits/road.aekit"',
            "}",
        ]
    else:
        lines += [f"  path = {positions(corners)}", *radius]
    if case.shape.kind == "bridge":
        lines.append("  width = 5")
    if case.shape.ground is not None:
        lines.append(f"  ground = {BED + case.shape.ground}")
    lines += [f"  {member}" for member in case.shape.members]
    return "\n".join([*road, *lines, kit, "}"]) + "\n"


def extent(found):
    """The last x and z the cases use."""
    return tuple(max(one.origin[axis] + one.size[axis] for one in found) - 1 for axis in (0, 1))


def bounds(found):
    """The assembly's bounds, as `ae` writes them."""
    x, z = extent(found)
    return f"{{ min = [0, {BED}, 0] max = [{x}, {TOP}, {z}] }}"


def box():
    """The box of cells the plan stays inside: the site's bounds."""
    x, z = extent(cases())
    return ((0, BED, 0), (x, TOP, z))


def steps(case):
    """The ground that a weir stands over: stone to the upper water's level up to its first point,
    where the head walls tie in, and one block under the lower water's past it. The crest's own
    three columns are as low as the ground past it, so that the plan has nothing to take away."""
    (first_x, _, first_z), _ = case.corners()
    (x, z), (width, depth) = case.origin, case.size
    top, low = BED + case.shape.up, BED + case.shape.ground - 1
    return [
        (((x, BED + 1, z), (first_x, top, z + depth - 1)), STONE),
        (((first_x + 1, BED + 1, z), (x + width - 1, low, z + depth - 1)), STONE),
        (((first_x, low + 1, first_z - 1), (first_x, top, first_z + 1)), AIR),
    ]


def world():
    """Flat stone with a chunk of it on every side of the site. The structure check wants rock that
    bears under every support, with two more blocks of it below."""
    x, z = extent(cases())
    wide, deep = x // 16 + 3, z // 16 + 3
    rock = ((-16, BED - 2, -16), ((wide - 1) * 16 - 1, BED, (deep - 1) * 16 - 1))
    banks = [fill for case in cases() if case.shape.kind == "weir" for fill in steps(case)]
    return flat_capture(-1, -1, wide, deep, [(rock, STONE), *banks])


def registry():
    """What an offline plan needs to know of the blocks of the flat ground and of the kits."""
    full = {"faces": ["down", "up", "north", "south", "west", "east"], "when": {}}
    plain = {
        "mod": "minecraft",
        "states": {"default": {}, "properties": {}},
        "traits": {"block_entity": False, "sturdy": [full]},
    }
    air = plain | {"traits": {"block_entity": False}}
    blocks = {name: plain for name in (BEDROCK["block"], "minecraft:dirt", "minecraft:stone")}
    blocks[block_state("minecraft:air")["block"]] = air
    return {"game": "1.20.1", "mods": {"minecraft": "1.20.1"},
            "blocks": blocks | shipped_kits.registry()}


def files(found=None):
    """The design files of the gate case, by name."""
    found = found or cases()
    header = "# Written by `./gradlew writeTypeGoldens` from tests/type_cases.py.\n"
    return {
        "world.ae": header + world_text(WORLD, list(COMPONENTS)),
        "assembly.ae": header + assembly_text(bounds(found)),
        "types.ae": header + "\n".join(design(one) for one in found),
    }


def walk(found=None):
    """Where each structure stands and a place to look at it from, for the owner's walk."""
    lines = [
        "# Written by `./gradlew writeTypeGoldens`. Names, the ground each one has to itself as",
        "# x and z, and a command that puts a spectator south of it, looking north.",
    ]
    for case in found or cases():
        (x, z), (width, depth) = case.origin, case.size
        lines.append(
            f"{case.name}: x {x} to {x + width - 1}, z {z} to {z + depth - 1},"
            f" {camera(case)}"
        )
    return "\n".join(lines) + "\n"


def camera_position(case):
    (x, z), (width, depth) = case.origin, case.size
    height = BED + max(case.shape.up, 4) + 12
    return (x + width // 2, height, z + depth + 8)


def camera(case):
    return "tp @s " + " ".join(map(str, camera_position(case))) + " 180.0 30.0"


def write():
    DESIGNS.mkdir(parents=True, exist_ok=True)
    for name, text in files().items():
        (DESIGNS / name).write_text(text)
    (DESIGNS / "walk.txt").write_text(walk())
