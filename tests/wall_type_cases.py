"""The five built-in wall types, each as a straight and a slanted or bent wall, to walk.

The gate case `wall-types` (`gate_cases`) takes its ground and cameras from here, and
`tests/gate-cases/wall-types` holds the designs and the `walk.txt` as written, which
`python3 -B tests/wall_type_cases.py` writes again.

The straight walls stand in the north row and the others in the south row, one type behind the
other. Each has a bay of its own. All run east, so their fronts face south and the ground they hold
is north of them. The straight walls are of the plain stone kit and the others of modern concrete.

* `std_retaining` holds the terrace that an earthwork fills behind it on flat ground.
* `std_headwall` holds the foot of a mound, and turns back at both ends, where the mound falls away.
* `std_quay` edges a lake, with ground behind it.
* `std_dam` takes the place of an earth bank across a valley, with a reservoir behind the bank. The
  bed is a shelf along the dam, above its footing, so no water changes.
* `std_barrier` stands free beside a road: one climbs a hill and one turns the corner of a yard.
"""

from dataclasses import dataclass
import math

from fixture_runtime import ROOT
from proof.terrain import ROAD, SOIL_DEPTH, Land

DESIGNS = ROOT / "tests/gate-cases/wall-types"
TYPES = ("std_retaining", "std_headwall", "std_quay", "std_dam", "std_barrier")
# The width of each type's bay along x, and the depth of each of the two rows along z.
# A terrace needs room past its ends to come down, and a valley room for its sides.
WIDE = ("std_retaining", "std_dam")
WIDTHS = {type_name: 48 if type_name in WIDE else 32 for type_name in TYPES}
ROW = 48
# The z of a straight line in its row.
FRONT = 28
# The size of the ground in chunks of x and z.
CHUNKS = (12, 6)
SHAPES = ("straight", "shaped")
KITS = {"straight": "plain_stone", "shaped": "modern_concrete"}
# The points of each line, x in its bay and z from the straight line of its row.
LINES = {
    ("std_retaining", "straight"): ((14, 0), (33, 0)),
    ("std_retaining", "shaped"): ((13, 3), (22, -3), (34, -3)),
    ("std_headwall", "straight"): ((6, 0), (25, 0)),
    ("std_headwall", "shaped"): ((6, 3), (25, -2)),
    ("std_quay", "straight"): ((6, 0), (25, 0)),
    ("std_quay", "shaped"): ((6, 3), (25, -2)),
    ("std_dam", "straight"): ((10, 0), (38, 0)),
    ("std_dam", "shaped"): ((10, 3), (24, -4), (38, 3)),
    ("std_barrier", "straight"): ((6, 0), (25, 0)),
    ("std_barrier", "shaped"): ((9, -14), (9, 2), (26, 2)),
}
# The height of the line where the wall's top is that of its line.
LINE_Y = {"std_retaining": 4, "std_headwall": 5, "std_dam": 8}
# What a wall says for itself besides its path, type and kit.
MEMBERS = {
    ("std_retaining", "straight"): ("top = line",),
    ("std_retaining", "shaped"): ("top = line",),
    ("std_headwall", "straight"): ("top = line",),
    ("std_headwall", "shaped"): ("top = line",),
    ("std_barrier", "shaped"): ("radius = [6]",),
}
# The mound behind the headwalls: its height at the wall and at its crown, the run of each block it
# climbs, and how far each side of the middle of the bay it keeps its height.
MOUND_FOOT = 4
MOUND_TOP = 10
MOUND_RUN = 2
MOUND_HALF = 7
# The quay's land and the lake in front of it.
SHORE_Y = 2
LAKE_XS = (4, 27)
LAKE_REACH = 14
LAKE_LEVEL = 0
LAKE_BED = -3
# The dam's valley, its bank, which is as thick as the top of a std_dam, and its reservoir.
FLOOR_HALF = 6
VALLEY_TOP = 10
DAM_TOP = 8
BANK_THICK = 4
BANK_HALF = 18
# The reservoir's bed along the dam: how far back from it the shelf reaches and how high it is.
SHELF_REACH = 3
SHELF_Y = 2
RESERVOIR_HALF = 12
RESERVOIR_LEVEL = 5
RESERVOIR_NORTH = 3
# The hill of the straight barrier: where it starts in its bay, the run of each block it climbs and
# its height. The road lies this far in front of both barriers.
HILL_FROM = 7
HILL_RUN = 2
HILL_TOP = 6
ROAD_REACH = (3, 5)

WHAT = {
    "retaining_straight": "The face from the field, then the terrace behind it and the two returns.",
    "retaining_shaped": "The bend in the face and along the top, seen from the field.",
    "headwall_straight": "The face, and at both ends the returns that go back into the mound.",
    "headwall_shaped": "The same on a slant: the face steps back block by block.",
    "quay_straight": "Walk the top. Look down the face into the lake and at the coping.",
    "quay_shaped": "The same on a slant. It has no footing, so it keeps notches (ASS-552).",
    "dam_straight": "The dry face from the valley floor, then the water from the top.",
    "dam_shaped": "The bend of the face and the top, and the water against its back.",
    "barrier_straight": "The top steps up the hill. Walk beside it on the road.",
    "barrier_shaped": "The corner of the yard, from inside it and from the road.",
}


@dataclass(frozen=True)
class Bay:
    """One wall: its type, its shape and the ground it has to itself."""

    type: str
    shape: str
    x: int
    z: int

    @property
    def name(self):
        return f"{self.type.removeprefix('std_')}_{self.shape}"

    @property
    def kit(self):
        return KITS[self.shape]

    @property
    def width(self):
        return WIDTHS[self.type]

    @property
    def points(self):
        """The points of the wall's line, the front of its top, in the world."""
        return tuple((self.x + x, self.z + FRONT + z) for x, z in LINES[self.type, self.shape])

    @property
    def path(self):
        # Only a top that is the line's takes its height from here.
        return tuple((x, LINE_Y.get(self.type, 0), z) for x, z in self.points)

    @property
    def center(self):
        return self.x + self.width // 2

    def front(self, x):
        """The z of the line at `x`, held level past its ends. A line that turns back on itself
        in x, as the yard's does, gives that of its last leg."""
        points = self.points
        (x0, z0), (x1, z1) = points[-2], points[-1]
        for (ax, az), (bx, bz) in zip(points, points[1:]):
            if ax < bx and x <= bx:
                (x0, z0), (x1, z1) = (ax, az), (bx, bz)
                break
        along = min(max((x - x0) / (x1 - x0), 0.0), 1.0)
        return math.floor(z0 + along * (z1 - z0) + 0.5)

    def fronts(self, x):
        """The z of the line at `x` and at the columns beside it. A wall on a slant reaches as far
        as these do."""
        return tuple(self.front(at) for at in (x - 1, x, x + 1))

    def bank_back(self, x):
        """The last z of the ground behind the bank at `x`, which the back of the dam leaves alone.
        On a slant the dam reaches a block further."""
        fronts = self.fronts(x)
        return min(fronts) - BANK_THICK - (1 if min(fronts) < max(fronts) else 0)


def bays():
    """Every wall in the order of the types, the straight one of each before the other."""
    every = []
    x = 0
    for type_name in TYPES:
        every += [Bay(type_name, shape, x, ROW * row) for row, shape in enumerate(SHAPES)]
        x += WIDTHS[type_name]
    return every


def bay_at(x, z):
    """The bay whose ground a column is, or that nearest to it."""
    every = bays()
    row = SHAPES[min(max(z, 0) // ROW, len(SHAPES) - 1)]
    of_row = [bay for bay in every if bay.shape == row]
    return next((bay for bay in of_row if x < bay.x + bay.width), of_row[-1])


def surface(x, z):
    """The top of the ground of a column, its water aside. Every bay comes down to 0 at its edges,
    so that no step parts one from the next."""
    bay = bay_at(x, z)
    along = x - bay.x
    south = z - bay.z
    edge = min(south, ROW - 1 - south)
    front = bay.front(x)
    if bay.type == "std_retaining":
        return 0
    if bay.type == "std_headwall":
        if z >= front - 1:
            return 0
        rise = MOUND_FOOT + max(0, front - 2 - z) // MOUND_RUN
        aside = max(0, abs(2 * along - (bay.width - 1)) // 2 - MOUND_HALF)
        return max(0, min(MOUND_TOP, rise, edge) - aside)
    if bay.type == "std_quay":
        return max(0, min(SHORE_Y, edge, along, bay.width - 1 - along))
    if bay.type == "std_dam":
        side = valley_side(along)
        from_middle = abs(along - bay.width // 2)
        rim = south < RESERVOIR_NORTH + 3 or bay.bank_back(x) < z <= front
        high = max(side, DAM_TOP) if rim and from_middle <= BANK_HALF else side
        if bay.bank_back(x) - SHELF_REACH < z <= bay.bank_back(x):
            high = max(side, SHELF_Y)
        return max(0, min(high, 2 * south, ROW - 1 - south))
    if bay.shape == "straight":
        climb = (along - HILL_FROM) // HILL_RUN
        return max(0, min(HILL_TOP, climb, bay.width - 1 - along, edge))
    return 0


def valley_side(along):
    """The surface of a dam's valley, by the place along its bay: the floor, the two sides and the
    fall from each side to the edge of the bay."""
    from_middle = abs(along - WIDTHS["std_dam"] // 2)
    outer = 2 * (WIDTHS["std_dam"] // 2 - from_middle)
    return max(0, min(VALLEY_TOP, from_middle - FLOOR_HALF, outer))


def rock(x, z):
    """Stone lies three blocks down, and under a dam's bank and the shelf behind it as far down as
    under its valley."""
    bay = bay_at(x, z)
    if bay.type == "std_dam" and bay.bank_back(x) - SHELF_REACH < z <= bay.front(x):
        return min(surface(x, z), valley_side(x - bay.x)) - SOIL_DEPTH
    return surface(x, z) - SOIL_DEPTH


def world():
    """The capture the case starts from, its lakes and reservoirs held by the ground around them."""
    land = Land(*CHUNKS)
    land.ground(surface, rock)
    for bay in bays():
        if bay.type == "std_quay":
            lay_lake(land, bay)
        if bay.type == "std_dam":
            lay_reservoir(land, bay)
        if bay.type == "std_barrier":
            lay_road(land, bay)
    return land.snapshot()


def lay_lake(land, bay):
    """The lake lies in front of the line and along it, clear of the quay."""
    xs = (bay.x + LAKE_XS[0], bay.x + LAKE_XS[1])
    zs = tuple(z for _, z in bay.points)
    reach = (min(zs) + 1, max(zs) + LAKE_REACH)

    def bed(x, z):
        return LAKE_BED if z > max(bay.fronts(x)) else surface(x, z)

    land.water(xs, reach, LAKE_LEVEL, bed)


def lay_reservoir(land, bay):
    """The reservoir lies behind the bank, between the sides of the valley."""
    middle = bay.x + bay.width // 2
    xs = (middle - RESERVOIR_HALF, middle + RESERVOIR_HALF)
    zs = (bay.z + RESERVOIR_NORTH, max(z for _, z in bay.points))

    def bed(x, z):
        return surface(x, z) if z <= bay.bank_back(x) else RESERVOIR_LEVEL + 1

    land.water(xs, zs, RESERVOIR_LEVEL, bed)


def lay_road(land, bay):
    """A road of gray concrete in front of the barrier, and beside the yard's other side."""
    near, far = ROAD_REACH
    if bay.shape == "straight":
        columns = [
            (x, z)
            for x in range(bay.x + 2, bay.x + bay.width - 2)
            for z in range(bay.front(x) + near, bay.front(x) + far + 1)
        ]
    else:
        (west, north), (_, south), (east, _) = bay.points
        columns = [
            (x, z)
            for x in range(west - far, east + 1)
            for z in range(north, south + far + 1)
            if x <= west - near or z >= south + near
        ]
    for x, z in columns:
        top = surface(x, z)
        land.column(x, z, top, top, ROAD)


def box():
    """The box of cells the plan stays inside: the ground without its margin of one chunk."""
    return (0, -64, 0), (16 * CHUNKS[0] - 1, 31, 16 * CHUNKS[1] - 1)


def camera_position(bay):
    """South of the wall and above it, to be looked from toward the north."""
    return bay.center, 18 if bay.type == "std_dam" else 14, bay.z + FRONT + 18


def design(bay):
    path = ", ".join(f"[{x}, {y}, {z}]" for x, y, z in bay.path)
    lines = [
        f"wall {bay.name} {{",
        f"  path = [{path}]",
        f"  type = {bay.type}",
        f'  kit = "urban_infrastructure:kits/{bay.kit}.aekit"',
        *(f"  {member}" for member in MEMBERS.get((bay.type, bay.shape), ())),
        "}",
    ]
    return "\n".join(lines) + "\n"


def fills():
    """The walls that an earthwork fills behind, each by the name of its earthwork."""
    return {f"fill_{bay.shape}": bay for bay in bays() if bay.type == "std_retaining"}


def fill(name, bay):
    """The earthwork that makes the terrace behind a retaining wall and lets it down to the field,
    1 block for 2."""
    low = f"[{bay.x + 2}, -8, {bay.z + 1}]"
    high = f"[{bay.x + bay.width - 3}, 31, {bay.z + ROW - 4}]"
    lines = [
        f"earthwork {name} {{",
        f"  areas = [{{ box = {{ min = {low} max = {high} }} }}]",
        "  cut_slope = 1",
        "  fill_slope = 1/2",
        "  replant = none",
        f"  fits = [{bay.name}]",
        "}",
    ]
    return "\n".join(lines) + "\n"


def files():
    """The design files of the gate case, by name."""
    header = "# Written by `python3 -B tests/wall_type_cases.py`.\n"
    low, high = (", ".join(map(str, corner)) for corner in box())
    site = (
        "site urban_infrastructure_wall_types {\n"
        "  language = 1\n"
        '  uses = ["earthworks", "urban_infrastructure"]\n'
        '  dimension = "minecraft:overworld"\n'
        f"  bounds = {{ min = [{low}] max = [{high}] }}\n"
        "}\n"
    )
    return {
        "site.ae": header + site,
        "walls.ae": header + "\n".join(design(bay) for bay in bays()),
        "grade.ae": header + "\n".join(fill(name, bay) for name, bay in fills().items()),
    }


def walk():
    """Where each wall stands, a place to look at it from and what to look at, for the owner's
    walk."""
    lines = [
        "# Written by `python3 -B tests/wall_type_cases.py`. Each wall, the x and z of the ground",
        "# it has to itself, a command that puts a spectator south of it, looking north, and what",
        "# to look at there.",
    ]
    for bay in bays():
        position = " ".join(map(str, camera_position(bay)))
        lines.append(
            f"\n{bay.name} ({bay.type}, {bay.kit}): x {bay.x} to {bay.x + bay.width - 1},"
            f" z {bay.z} to {bay.z + ROW - 1}\n"
            f"  tp @s {position} 180.0 30.0\n"
            f"  {WHAT[bay.name]}"
        )
    return "\n".join(lines) + "\n"


def write():
    DESIGNS.mkdir(parents=True, exist_ok=True)
    for name, text in files().items():
        (DESIGNS / name).write_text(text)
    (DESIGNS / "walk.txt").write_text(walk())


if __name__ == "__main__":
    write()
