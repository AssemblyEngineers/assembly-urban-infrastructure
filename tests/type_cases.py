"""The built-in types on a straight and a curved line with each shipped kit, on one flat site.

The golden results (`type_goldens`) and the gate case `types` (`gate_cases`) both build the design
here, so what a golden file holds is what stands on the sandbox. `tests/gate-cases/types` holds the
design as written, and `walk.txt` beside it says where each structure stands.

A bridge is a `test_structure`, a wall a `test_wall` and a tunnel a `test_tunnel` that carries a
stand-in road of its own.
"""

from dataclasses import dataclass, replace

from fixture_capture import GROUND_Y
from fixture_runtime import ROOT
from gate_capture import BEDROCK, STONE, block_state, flat_capture
import shipped_kits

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


@dataclass(frozen=True)
class Shape:
    """How one type is built here.

    `length` is the run of the straight line in blocks, `leg` each of the two legs of the curved one
    and `radius` its corner. `up` is the height of the path above the bed. `reach` is the most that
    anything stands to a side of the line. `members` are written to the structure as they are, and
    `ground` is the height above the bed of the surface a wall's crest follows.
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
}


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


def design(case, type_name=None):
    """The elements of a case as a design writes them: the structure, and the road a tunnel
    carries. `type_name` names another type than the case's, such as a changed copy of it."""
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


def site(found):
    x, z = extent(found)
    components = ", ".join(f'"{name}"' for name in COMPONENTS)
    return (
        "site urban_infrastructure_types {\n"
        "  language = 1\n"
        f"  uses = [{components}]\n"
        '  dimension = "minecraft:overworld"\n'
        f"  bounds = {{ min = [0, {BED}, 0] max = [{x}, {TOP}, {z}] }}\n"
        "}\n"
    )


def box():
    """The box of cells the plan stays inside: the site's bounds."""
    x, z = extent(cases())
    return ((0, BED, 0), (x, TOP, z))


def world():
    """Flat stone with a chunk of it on every side of the site. The structure check wants rock that
    bears under every support, with two more blocks of it below."""
    x, z = extent(cases())
    wide, deep = x // 16 + 3, z // 16 + 3
    rock = ((-16, BED - 2, -16), ((wide - 1) * 16 - 1, BED, (deep - 1) * 16 - 1))
    return flat_capture(-1, -1, wide, deep, [(rock, STONE)])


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
        "site.ae": header + site(found),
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
