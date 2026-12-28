"""The synthetic ground the proof cases stand on, as snapshots the Engine and the live gate load.

Each terrain is a function of the column, so one checkout always gives the same bytes. A case's box
holds whole chunks from the origin, and the capture has one more chunk on every side, because the
live gate compares no box that reaches the edge of its capture.

A column is bedrock, stone, two blocks of dirt and a block of grass, with deeper soil where a case
needs it. Footings bear on stone that has two more blocks of stone under it. Every water body lies
inside the case's box, so the ground around it holds it.

The constants below are the features the catalog names and the tests check.
"""

from dataclasses import dataclass
import json
import re
from typing import Callable

from fixture_capture import AIR, HEIGHT, MIN_Y, PLANE, SOIL_DEPTH, canonical, family
from gate_capture import BEDROCK, DIMENSION, DIRT, SOURCE, STONE, block_state


def plain(block):
    return block_state("minecraft:" + block)


GRASS = block_state("minecraft:grass_block", snowy="false")
GRAVEL = plain("gravel")
ROAD = plain("gray_concrete")
KERB = plain("smooth_stone")
BRICKS = plain("stone_bricks")
DARK = plain("polished_deepslate")
# The block of a mod no block pack describes, so nothing says how its sides connect.
MODDED = "fixturemod:lattice_railing"

WALL_SIDES = ("none", "low", "tall")
BOTH = ("true", "false")
# The default state and the values of each property, for the blocks that have any.
STATES = {
    "minecraft:grass_block": ({"snowy": "false"}, {"snowy": BOTH}),
    "minecraft:water": ({"level": "0"}, {"level": tuple(map(str, range(16)))}),
    "minecraft:stone_brick_wall": (
        {
            "east": "none",
            "north": "none",
            "south": "none",
            "up": "true",
            "waterlogged": "false",
            "west": "none",
        },
        {
            "east": WALL_SIDES,
            "north": WALL_SIDES,
            "south": WALL_SIDES,
            "up": BOTH,
            "waterlogged": BOTH,
            "west": WALL_SIDES,
        },
    ),
    "minecraft:stone_brick_stairs": (
        {"facing": "north", "half": "bottom", "shape": "straight", "waterlogged": "false"},
        {
            "facing": ("north", "south", "west", "east"),
            "half": ("top", "bottom"),
            "shape": ("straight", "inner_left", "inner_right", "outer_left", "outer_right"),
            "waterlogged": BOTH,
        },
    ),
    MODDED: (
        {side: "false" for side in ("east", "north", "south", "waterlogged", "west")},
        {side: BOTH for side in ("east", "north", "south", "waterlogged", "west")},
    ),
}
# Full cubes, which hold up what stands on them.
STURDY = frozenset(
    content["block"]
    for content in (BEDROCK, STONE, DIRT, GRASS, GRAVEL, ROAD, KERB, BRICKS, DARK)
)

RUN = re.compile(rb"(.)\1*", re.DOTALL)


class Land:
    """The cells of one capture while it is shaped. A cell holds the number of its content."""

    def __init__(self, chunks_x, chunks_z):
        self.box = {"cx": -1, "cz": -1, "count_x": chunks_x + 2, "count_z": chunks_z + 2}
        self.contents = [AIR]
        self.numbers = {canonical(AIR): 0}
        self.chunks = {
            (cx, cz): bytearray(PLANE * HEIGHT)
            for cz in range(-1, chunks_z + 1)
            for cx in range(-1, chunks_x + 1)
        }

    def columns(self):
        """Every column of the capture, margin included."""
        for cx, cz in self.chunks:
            for z in range(cz * 16, cz * 16 + 16):
                for x in range(cx * 16, cx * 16 + 16):
                    yield x, z

    def column(self, x, z, low, high, content):
        """Set the cells of one column from `low` to `high`, both included."""
        if high < low:
            return
        key = canonical(content)
        if key not in self.numbers:
            self.numbers[key] = len(self.contents)
            self.contents.append(content)

        first = (low - MIN_Y) * PLANE + (z % 16) * 16 + x % 16
        count = high - low + 1
        cells = self.chunks[x // 16, z // 16]
        cells[first : first + count * PLANE : PLANE] = bytes([self.numbers[key]]) * count

    def fill(self, xs, ys, zs, content):
        """Set a box of cells, each axis as its first and last value."""
        for z in range(zs[0], zs[1] + 1):
            for x in range(xs[0], xs[1] + 1):
                self.column(x, z, ys[0], ys[1], content)

    def ground(self, surface, rock=None):
        """Lay every column: grass at `surface(x, z)` over dirt, and stone from `rock(x, z)` down.

        Without `rock` the soil is three blocks deep everywhere.
        """
        for x, z in self.columns():
            top = surface(x, z)
            stone_top = top - SOIL_DEPTH if rock is None else rock(x, z)
            self.column(x, z, MIN_Y, MIN_Y, BEDROCK)
            self.column(x, z, MIN_Y + 1, stone_top, STONE)
            self.column(x, z, stone_top + 1, top - 1, DIRT)
            self.column(x, z, top, top, GRASS)

    def water(self, xs, zs, level, bed):
        """Dig to `bed(x, z)` inside the rectangle and fill with water up to `level`.

        The bed is a layer of gravel on stone. A column whose bed is not below the level is left
        as the ground laid it.
        """
        for z in range(zs[0], zs[1] + 1):
            for x in range(xs[0], xs[1] + 1):
                floor = bed(x, z)
                if floor >= level:
                    continue
                self.column(x, z, MIN_Y + 1, floor - 1, STONE)
                self.column(x, z, floor, floor, GRAVEL)
                self.column(x, z, floor + 1, level, SOURCE)
                self.column(x, z, level + 1, MIN_Y + HEIGHT - 1, AIR)

    def snapshot(self):
        """The capture, in the form `gate_capture.flat_capture` gives."""
        chunks = []
        for (cx, cz), cells in self.chunks.items():
            places, runs = {}, []
            for run in RUN.finditer(cells):
                number = cells[run.start()]
                runs += (places.setdefault(number, len(places)), run.end() - run.start())
            chunks.append({
                "chunk": [cx, cz],
                "status": "ok",
                "palette": [self.contents[number] for number in places],
                "runs": runs,
            })
        return {
            "dimension": DIMENSION,
            "tick": 0,
            "min_y": MIN_Y,
            "height": HEIGHT,
            "box": self.box,
            "chunks": chunks,
        }


def observed_states(values):
    """The default and the values of each property a capture shows for a block.

    The Engine refuses a property with fewer than two values, so one seen with a single value gets
    the other boolean, or a stand-in where it is no boolean.
    """
    properties = {}
    for name, held in sorted(values.items()):
        listed = sorted(held)
        if len(listed) < 2:
            listed = list(BOTH) if listed[0] in BOTH else [*listed, "unseen"]
        properties[name] = listed
    return {name: min(values[name]) for name in properties}, properties


def registry(snapshot, extra=()):
    """A registry that lists every block of the snapshot and of `extra`.

    A block without an entry in `STATES` gets its properties from what the snapshot shows, which is
    all that a capture of a real world can tell.
    """
    seen = {block: {} for block in extra}
    for chunk in snapshot["chunks"]:
        for content in chunk["palette"]:
            values = seen.setdefault(content["block"], {})
            for name, value in content["properties"].items():
                values.setdefault(name, set()).add(value)

    blocks = {}
    for block, values in sorted(seen.items()):
        default, properties = STATES.get(block) or observed_states(values)
        entry = family(block in STURDY)
        entry["mod"] = block.partition(":")[0]
        entry["states"] = {
            "default": default,
            "properties": {name: list(held) for name, held in properties.items()},
        }
        blocks[block] = entry

    mods = {entry["mod"]: "1.0" for entry in blocks.values()}
    mods["minecraft"] = "1.20.1"
    # Through JSON once, so that no entry shares a list with another or with `STATES`.
    return json.loads(canonical({"game": "1.20.1", "mods": mods, "blocks": blocks}))


@dataclass(frozen=True)
class Terrain:
    """A piece of ground.

    `chunks` is the size of the box in chunks of x and z, and `top` its highest cell. `shape` lays
    the ground, and `extra_blocks` are blocks a case needs in the registry that the ground lacks.
    """

    name: str
    chunks: tuple
    top: int
    shape: Callable[[Land], None]
    extra_blocks: tuple = ()

    @property
    def box(self):
        return (0, MIN_Y, 0), (16 * self.chunks[0] - 1, self.top, 16 * self.chunks[1] - 1)

    def snapshot(self):
        land = Land(*self.chunks)
        self.shape(land)
        return land.snapshot()


# The valley: two plateaus, slopes of 1 in 2 and a flat floor with a road and a river. The lines
# have lengths at which even spacing puts a bent every 12 stations exactly. A bent 2 stations long
# has a footing 4 long, so the road and the river each take the 8 columns that two footings leave
# free, and the slopes start where each footing on them spans one step of the ground and not two.
# In `wide_road` the floor is higher and the road so wide around one bent that the solver has
# nowhere to move it. Both roads are a block higher from `ROAD_STEP_Z` on, so clearance differs
# across a deck. The river lies low enough that the low deck has the 6 clear blocks a deck needs
# over water, so only the road fails it.
VALLEY_DECK = 14
VALLEY_LINE = (10, 117)
VALLEY_Z = 24
VALLEY_MOVED_Z = 36
VALLEY_SLOPES = (14, 113)
VALLEY_FLOOR = 0
VALLEY_ROAD = (48, 55)
WIDE_ROAD_FLOOR = 8
WIDE_ROAD = (51, 65)
ROAD_STEP_Z = 27
VALLEY_RIVER = (72, 79)
# How far the river's water lies under the floor.
VALLEY_RIVER_DROP = 2
VALLEY_LOW_DECK = 5
VALLEY_LOW_LINE = (33, 94)
VALLEY_HOUSE = ((80, 1, 19), (86, 5, 23))


def valley(floor, road):
    """The valley with its floor at `floor` and a road from `road[0]` to `road[1]`."""

    def surface(x, _z):
        west, east = VALLEY_SLOPES
        return max(floor, 13 - max(0, x - west) // 2, 13 - max(0, east - x) // 2)

    def shape(land):
        land.ground(surface)
        for x, z in land.columns():
            if road[0] <= x <= road[1]:
                top = floor + (z >= ROAD_STEP_Z)
                land.column(x, z, floor, top - 1, DIRT)
                land.column(x, z, top, top, ROAD)
        level = floor - VALLEY_RIVER_DROP
        land.water(VALLEY_RIVER, (0, 47), level, lambda x, z: level - 3)

    return shape


# Wide deep water between two banks. The line is 138 stations long, which even spacing divides into
# bays of 6 exactly. The ribs of an arch start 9 blocks under the deck, so the rock lies deep at
# both ends of the line for the springings to stand on it.
STRAIT_WATER = (26, 133)
STRAIT_LEVEL = -1
STRAIT_BED = -17
STRAIT_DECK = 8
STRAIT_LINE = (10, 148)
STRAIT_Z = 24
# How deep the rock lies, and how far in from each end of the line.
STRAIT_BANK_ROCK = -7
STRAIT_BANK_REACH = 7


def strait_surface(x, _z):
    from_shore = max(0, STRAIT_WATER[0] - 2 - x, x - STRAIT_WATER[1] - 2)
    return min(STRAIT_DECK - 1, 1 + from_shore // 2)


def strait_floor(x, _z):
    """The bed, which drops one block a column from each shore to a flat floor."""
    from_shore = min(x - STRAIT_WATER[0], STRAIT_WATER[1] - x)
    return max(STRAIT_BED, STRAIT_LEVEL - 1 - from_shore)


def strait_rock(x, z):
    if min(x - STRAIT_LINE[0], STRAIT_LINE[1] - x) <= STRAIT_BANK_REACH:
        return STRAIT_BANK_ROCK
    return strait_surface(x, z) - SOIL_DEPTH


def strait(land):
    land.ground(strait_surface, strait_rock)
    land.water(STRAIT_WATER, (0, 47), STRAIT_LEVEL, strait_floor)


# A ridge across two lines at road level. The first passes through a cave, and the second under a
# pond deep enough that one block of ground is left over its roof.
RIDGE_FACES = (24, 196)
RIDGE_LINE = (8, 215)
RIDGE_FLOOR = 0
RIDGE_Z = 16
THIN_Z = 46
BORE_WIDTH = 11
BORE_CLEAR = 7
BORE_ROOF = 2
MIN_COVER = 2
CAVE_CENTER = (66, 0, 16)
CAVE_RADII = (7, 5, 11)
POND = ((118, 133), (38, 54))
POND_LEVEL = 23
POND_BED = RIDGE_FLOOR + BORE_CLEAR + BORE_ROOF + 1


def ridge_surface(x, _z):
    first, last = RIDGE_FACES
    if not first <= x <= last:
        return RIDGE_FLOOR
    return min(24, 12 + (x - first) // 2, 12 + (last - x) // 2)


def ridge(land):
    land.ground(ridge_surface)

    (cx, cy, cz), (rx, ry, rz) = CAVE_CENTER, CAVE_RADII
    for z in range(cz - rz, cz + rz + 1):
        for x in range(cx - rx, cx + rx + 1):
            for y in range(cy - ry, cy + ry + 1):
                if ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2 + ((z - cz) / rz) ** 2 <= 1:
                    land.column(x, z, y, y, AIR)

    land.water(*POND, POND_LEVEL, lambda x, z: POND_BED)


# A cut face along z. Behind the first stretch lies a hollow longer than the wall that goes in front
# of it, and reaching as far behind that wall as its default returns do. Under the wall is a pocket
# of soil below a crust of stone two blocks thick, which does not bear, since bearing takes a third.
# The second stretch is a plain steep cut.
CUT_WALL_X = 23
CUT_CREST = 10
HEADWALL_Z = (16, 31)
HOLLOW = ((24, 27), (12, 35))
HOLLOW_Y = 1
POCKET = ((22, 25), (22, 25))
POCKET_ROCK = -8
POCKET_CRUST = -3
EARTHWORK_WALL_Z = (48, 72)
CUT_SECOND_Z = 40


def cut_surface(x, z):
    if x <= CUT_WALL_X:
        return 0
    if z < CUT_SECOND_Z:
        inside = HOLLOW[0][0] <= x <= HOLLOW[0][1] and HOLLOW[1][0] <= z <= HOLLOW[1][1]
        return HOLLOW_Y if inside else CUT_CREST
    step = x - CUT_WALL_X
    if step < 3:
        return 4 * step
    return min(16, CUT_CREST + (step - 3) // 3)


def cut(land):
    def rock(x, z):
        pocket = POCKET[0][0] <= x <= POCKET[0][1] and POCKET[1][0] <= z <= POCKET[1][1]
        return POCKET_ROCK if pocket else cut_surface(x, z) - SOIL_DEPTH

    land.ground(cut_surface, rock)
    land.fill(POCKET[0], (POCKET_CRUST - 1, POCKET_CRUST), POCKET[1], STONE)


# A lake with a shore for a quay, and a valley with a reservoir behind an earth bank, where a dam
# goes. The bank is soil down to the valley's rock and no thicker than the top of a `std_dam`, so
# the dam takes its place with the back of its footing in the water. Where the bank is taken away
# and no dam stands, the water comes into the pit the dam would fill and runs no further, and a
# diff of the whole area shows the cells it takes.
SHORE_LAKE = ((8, 39), (4, 43))
SHORE_LEVEL = 0
SHORE_Y = 2
QUAY_X = 40
QUAY_Z = (8, 39)
DAM_VALLEY_Z = 80
DAM_BANK = (60, 63)
DAM_LINE_X = 63
DAM_CREST = 8
DAM_Z = (64, 96)
RESERVOIR = (16, 59)
RESERVOIR_LEVEL = 6


def valley_side(z):
    """The surface of the dammed valley, which the bank stands on."""
    return min(14, max(0, abs(z - DAM_VALLEY_Z) - 10))


def shore_surface(x, z):
    if z < 48:
        return SHORE_Y
    if x < RESERVOIR[0] or DAM_BANK[0] <= x <= DAM_BANK[1]:
        return max(valley_side(z), DAM_CREST)
    return valley_side(z)


def shore(land):
    def rock(x, z):
        banked = z >= 48 and DAM_BANK[0] <= x <= DAM_BANK[1]
        return (valley_side(z) if banked else shore_surface(x, z)) - SOIL_DEPTH

    land.ground(shore_surface, rock)
    land.water(*SHORE_LAKE, SHORE_LEVEL, lambda x, z: max(-6, -1 - (SHORE_LAKE[0][1] - x) // 2))
    land.water(RESERVOIR, (48, 111), RESERVOIR_LEVEL, shore_surface)


# A channel across the line a road will take on fill.
CHANNEL = (30, 32)
CHANNEL_LEVEL = -1
CULVERT_ROAD_Y = 5
CULVERT_LINE = (4, 59)
CULVERT_Z = 24


def culvert(land):
    land.ground(lambda x, z: 0)
    land.water(CHANNEL, (0, 47), CHANNEL_LEVEL, lambda x, z: -3)


# Flat ground, deep in rock, for three conduits, each path the floor that is walked on. The second
# joins the first, and the third passes under it.
CONDUITS = {
    "first": ((8, -13, 16), (56, -13, 16)),
    "second": ((32, -13, 16), (32, -13, 56)),
    "third": ((48, -21, 4), (48, -21, 60)),
}
CONDUIT_SIZE = 3


def sewers(land):
    land.ground(lambda x, z: 0)


# Two lakes at different levels, each held by a rim. The ground between the rims lies under the
# lower lake's water, so a passage from the upper water to the lower one stands free of the ground
# on both sides, and only the walls of a lock or a weir hold its water there.
UPPER_LAKE = ((8, 43), (4, 43))
LOWER_LAKE = ((52, 87), (4, 43))
UPPER_LEVEL = 4
LOWER_LEVEL = 0
STEP_SHORE_Y = 6
STEP_RIM = (44, 45)
STEP_LOW_Y = -4
STEP_LOWER_RIM = (50, 51)
STEP_LOWER_RIM_Y = 1
LOCK_Z = 14
WEIR_Z = 34


def step_surface(x, _z):
    if STEP_RIM[1] < x < STEP_LOWER_RIM[0]:
        return STEP_LOW_Y
    if STEP_LOWER_RIM[0] <= x <= STEP_LOWER_RIM[1]:
        return STEP_LOWER_RIM_Y
    return STEP_SHORE_Y


def steps(land):
    land.ground(step_surface)
    land.water(*UPPER_LAKE, UPPER_LEVEL, lambda x, z: -2)
    land.water(*LOWER_LAKE, LOWER_LEVEL, lambda x, z: -6)


# A road of two carriageways and a median.
STREET_Y = 0
CARRIAGEWAYS = ((14, 20), (26, 32))
MEDIAN_Z = 23
OUTER_EDGES_Z = (11, 35)
KERBS_Z = (13, 33)
STREET_LINE = (0, 63)


def street(land):
    land.ground(lambda x, z: STREET_Y)
    for x, z in land.columns():
        if any(first <= z <= last for first, last in CARRIAGEWAYS):
            land.column(x, z, STREET_Y, STREET_Y, ROAD)
        elif z in KERBS_Z:
            land.column(x, z, STREET_Y, STREET_Y, KERB)


# Flat ground under a line that rises around a curve, and a bank where it lands. The stations are
# those of the Engine's `Path`: up to the one nearest the rounded corner, and from there to the end.
# Each leg has 6 of them for each block it climbs.
CLIMB_CORNERS = ((8, 1, 56), (8, 9, 8), (74, 20, 8))
CLIMB_STATIONS = (48, 66)
CLIMB_RADIUS = 24
CLIMB_WIDTH = 9
CLIMB_GRADE = 6


def climb_surface(x, _z):
    return min(CLIMB_CORNERS[-1][1] - 1, max(0, x - 55))


def climb(land):
    land.ground(climb_surface)


# A bridge on bents, already built, and beside it uneven ground for a copy with another length and
# another deck height. The ground is level where bents 12 apart stand on the copy's line.
BUILT_DECK = 12
BUILT_Z = 16
BUILT_X = (4, 72)
BUILT_BENTS = (14, 26, 38, 50, 62)
BUILT_LEGS_Z = ((13, 14), (18, 19))
COPY_Z = 44
COPY_DECK = 9
COPY_LINE = (4, 64)
COPY_GROUND_Z = 32
# The first x of each level stretch of the copy's ground, and its height.
COPY_GROUND = ((-16, 8), (9, 5), (13, 2), (23, -2), (35, 1), (47, 4), (59, 8))


def parapet(x):
    east = "none" if x == BUILT_X[1] else "low"
    west = "none" if x == BUILT_X[0] else "low"
    end = "true" if x in BUILT_X else "false"
    return block_state(
        "minecraft:stone_brick_wall",
        east=east,
        north="none",
        south="none",
        up=end,
        waterlogged="false",
        west=west,
    )


def haunch(facing):
    return block_state(
        "minecraft:stone_brick_stairs",
        facing=facing,
        half="top",
        shape="straight",
        waterlogged="false",
    )


def built_surface(x, z):
    if z < COPY_GROUND_Z:
        return 0
    return [height for first, height in COPY_GROUND if first <= x][-1]


def built_bridge(land):
    land.ground(built_surface)

    width = (BUILT_Z - 4, BUILT_Z + 4)
    land.fill(BUILT_X, (BUILT_DECK, BUILT_DECK), width, KERB)
    for x in range(BUILT_X[0], BUILT_X[1] + 1):
        for z in width:
            land.column(x, z, BUILT_DECK + 1, BUILT_DECK + 1, parapet(x))

    # The abutments and legs go through the soil and stand on the stone.
    for first in (BUILT_X[0], BUILT_X[1] - 1):
        land.fill((first, first + 1), (-SOIL_DEPTH + 1, BUILT_DECK - 1), width, BRICKS)
    for first in BUILT_BENTS:
        along = (first, first + 1)
        land.fill(along, (BUILT_DECK - 2, BUILT_DECK - 1), width, BRICKS)
        for legs in BUILT_LEGS_Z:
            land.fill(along, (-SOIL_DEPTH + 1, BUILT_DECK - 3), legs, DARK)
        for z, facing in ((BUILT_LEGS_Z[0][1] + 1, "north"), (BUILT_LEGS_Z[1][0] - 1, "south")):
            land.fill(along, (BUILT_DECK - 3, BUILT_DECK - 3), (z, z), haunch(facing))


# A short dry gap for a deck whose kit names a block nothing describes.
GAP = (14, 33)
GAP_DECK = 5
GAP_LINE = (6, 41)
GAP_Z = 16


def gap(land):
    land.ground(lambda x, z: 0 if GAP[0] <= x <= GAP[1] else GAP_DECK - 1)


# One road through everything: over a channel, past a cut, across a valley and through a ridge. The
# wall of the cut stands far enough back that its batter stays out of a 9-wide road.
CITY_ROAD_Y = 4
CITY_Z = 32
CITY_LINE = (4, 200)
CITY_CHANNEL = (22, 24)
# Low enough for a culvert under the road: its roof and 2 blocks of ground fit under the deck.
CITY_CHANNEL_LEVEL = -2
# South of this z the ground steps down along x, for a canal from x 31 to 66: 4 west of the lock,
# 1 between the lock and the weir, -2 below the weir.
CITY_BASIN_Z = 39
CITY_CUT = (36, 64)
CITY_WALL_Z = 26
CITY_CUT_CREST = 14
CITY_VALLEY = (72, 103)
CITY_VALLEY_FLOOR = -8
CITY_FACES = (120, 184)


def city_surface(x, z):
    out = max(CITY_CHANNEL[0] - x, x - CITY_CHANNEL[1], 0)
    if 0 < out < CITY_ROAD_Y - CITY_CHANNEL_LEVEL:
        return CITY_CHANNEL_LEVEL + out
    if z > CITY_BASIN_Z and CITY_CUT[0] < x < CITY_VALLEY[0]:
        step = max(1, 42 - x) if x <= 56 else max(-2, 57 - x)
        # A bank from the road's side, and the way up to the valley's edge.
        return min(CITY_ROAD_Y, max(step, x - 68, CITY_ROAD_Y - (z - CITY_BASIN_Z)))
    if CITY_CUT[0] <= x <= CITY_CUT[1] and z < CITY_WALL_Z:
        return min(CITY_CUT_CREST, CITY_ROAD_Y + 4 * (CITY_WALL_Z - z))
    if CITY_VALLEY[0] <= x <= CITY_VALLEY[1]:
        depth = min(x - CITY_VALLEY[0], CITY_VALLEY[1] - x) + 1
        return max(CITY_VALLEY_FLOOR, CITY_ROAD_Y - depth)
    first, last = CITY_FACES
    if first <= x <= last:
        return min(28, 16 + (x - first) // 2, 16 + (last - x) // 2)
    return CITY_ROAD_Y


def city(land):
    land.ground(city_surface)
    land.water(CITY_CHANNEL, (0, 63), CITY_CHANNEL_LEVEL, lambda x, z: CITY_CHANNEL_LEVEL - 2)


# Three strips: a stream in a gully, flat ground, and a wide dry valley.
WORKSHOP_GROUND = 6
GULLY = (40, 55)
STREAM = (46, 49)
STREAM_LEVEL = -1
COVERED_LINE = ((34, 7, 16), (61, 7, 16))
# The top of the buttressed wall, high enough that its piers stand clear of the ground.
BUTTRESS_LINE = ((16, 22, 44), (96, 22, 44))
BUTTRESS_FEET_Z = (50, 51)
WIDE_GAP = (16, 95)
WIDE_FLOOR = -10
FAN_LINE = ((8, 7, 80), (103, 7, 80))


def workshop_surface(x, z):
    if z < 32 and GULLY[0] <= x <= GULLY[1]:
        return max(0, WORKSHOP_GROUND - min(x - GULLY[0], GULLY[1] - x) - 1)
    if z >= 64 and WIDE_GAP[0] <= x <= WIDE_GAP[1]:
        return max(WIDE_FLOOR, WORKSHOP_GROUND - min(x - WIDE_GAP[0], WIDE_GAP[1] - x) - 1)
    return WORKSHOP_GROUND


def workshop(land):
    land.ground(workshop_surface)
    land.water(STREAM, (0, 31), STREAM_LEVEL, lambda x, z: -3)


TERRAINS = {
    terrain.name: terrain
    for terrain in (
        Terrain("valley", (8, 3), 47, valley(VALLEY_FLOOR, VALLEY_ROAD)),
        Terrain("wide_road", (8, 3), 47, valley(WIDE_ROAD_FLOOR, WIDE_ROAD)),
        Terrain("strait", (10, 3), 63, strait),
        Terrain("ridge", (14, 4), 47, ridge),
        Terrain("cut", (3, 5), 31, cut),
        Terrain("shore", (7, 7), 31, shore),
        Terrain("culvert", (4, 3), 31, culvert),
        Terrain("sewers", (4, 4), 15, sewers),
        Terrain("steps", (6, 3), 31, steps),
        Terrain("street", (4, 3), 31, street),
        Terrain("climb", (6, 4), 47, climb),
        Terrain("built_bridge", (5, 4), 31, built_bridge),
        Terrain(
            "gap",
            (3, 2),
            31,
            gap,
            # The blocks of the case's kit.
            (MODDED, "minecraft:smooth_stone", "minecraft:stone_bricks",
             "minecraft:polished_deepslate"),
        ),
        Terrain("city", (13, 4), 47, city),
        Terrain("workshop", (7, 6), 47, workshop),
    )
}
