"""The proof cases: the ground of each, the box it takes, what it must show and the named points.

A point is `(x, y, z)`. A line is its two ends, where y is that of the surface block of the deck,
road or bore floor. A wall's line is the front of its top, as `docs/types.md` has it: y is that of
the wall's highest block without its coping, which the wall gets with `top = line`, and the ends are
in the order that puts the front on the right. The `lock` and `weir` lines run from one water to the
other, with y the level at each end. A span such as `road_x` is its first and last block along that
axis, a `box` is its two corners, and a `level` is the y of the highest water block. `road_high_y`
is the height of a road where `road_high_z` says it is a block higher.
"""

from dataclasses import dataclass
from types import MappingProxyType

from fixture_capture import SOIL_DEPTH
from proof import terrain as t


@dataclass(frozen=True)
class RealCut:
    """What this repository holds of a cut of a real world: its digest and its size in bytes."""

    sha256: str
    size: int


@dataclass(frozen=True)
class ProofCase:
    """One proof case. `real` names the real cut it also runs on, if it has one."""

    name: str
    terrain: str
    shows: str
    points: MappingProxyType
    real: str | None = None

    @property
    def box(self):
        return t.TERRAINS[self.terrain].box

    def world(self):
        """The capture the case starts from, which a live gate case takes as its world."""
        return t.TERRAINS[self.terrain].snapshot()


def line(ends, y, z):
    return (ends[0], y, z), (ends[1], y, z)


def case(name, terrain, shows, real=None, **points):
    return ProofCase(name, terrain, shows, MappingProxyType(points), real)


# The cuts themselves are private, since they come from a world people play on.
REAL_CUTS = MappingProxyType({
    "ridge-tunnel": RealCut(
        "922e6a0e9691b4f26575bad4446bbe19625efeade0bc5dad3991cd4adcc582e8",
        3_647_695,
    ),
    "portal-bents": RealCut(
        "e8c13b84d6d044d7a1e008c89db988d4ae47e6587ae37116f75f8654160809d3",
        739_314,
    ),
    "hollow-wall": RealCut(
        "e9e6c600e53b3a27ce077faad927ad2b94d110700f77c34b031e713708587f2d",
        532_347,
    ),
    "through-arch": RealCut(
        "405e5956d3826d2a35afefddc042817df88088dea741b14f2de60200d8eb0b0e",
        1_353_510,
    ),
})


def crossing(floor, road):
    """The points of a valley whose floor is at `floor`, with its road at `road`."""
    return {
        "line": line(t.VALLEY_LINE, t.VALLEY_DECK, t.VALLEY_Z),
        "road_x": road,
        "road_y": floor,
        "road_high_y": floor + 1,
        "road_high_z": (t.ROAD_STEP_Z, 47),
        "river_x": t.VALLEY_RIVER,
        "river_level": floor - t.VALLEY_RIVER_DROP,
    }


VALLEY = crossing(t.VALLEY_FLOOR, t.VALLEY_ROAD)
STRAIT = {
    "line": line(t.STRAIT_LINE, t.STRAIT_DECK, t.STRAIT_Z),
    "water_x": t.STRAIT_WATER,
    "water_level": t.STRAIT_LEVEL,
    "bed_y": t.STRAIT_BED,
}
BORE = {
    "portals_x": t.RIDGE_FACES,
    "width": t.BORE_WIDTH,
    "clear": t.BORE_CLEAR,
    "roof": t.BORE_ROOF,
    "min_cover": t.MIN_COVER,
}

CASES = MappingProxyType({
    one.name: one
    for one in (
        case(
            "ridge-tunnel",
            "ridge",
            "7 clear blocks throughout, a two-layer roof, ribs and lamps at spacing, 2 layers of "
            "cover, and the ridge restored, with the cave lined through",
            real="ridge-tunnel",
            line=line(t.RIDGE_LINE, t.RIDGE_FLOOR, t.RIDGE_Z),
            cave_center=t.CAVE_CENTER,
            cave_radii=t.CAVE_RADII,
            **BORE,
        ),
        case(
            "portal-bents",
            "valley",
            "Bents at 12-block centers, founded legs and the crosshead on the soffit",
            real="portal-bents",
            spacing=12,
            **VALLEY,
        ),
        case(
            "through-arch",
            "strait",
            "Ribs 3 deep, hangers every 4, posts and beams every 8, and a look accepted in game",
            real="through-arch",
            **STRAIT,
        ),
        case(
            "road-below",
            "wide_road",
            "The bent that would stand in the road is skipped, the span doubles and clearance "
            "holds across the full width, with exactly 4 clear at the road's higher side and 5 at "
            "the center line",
            spacing=12,
            bent_in_road_x=57,
            **crossing(t.WIDE_ROAD_FLOOR, t.WIDE_ROAD),
        ),
        case(
            "low-soffit",
            "valley",
            "The check fails a deck with 4 clear blocks over the road at the center line and 3 at "
            "its higher side, so only a check of the full width fails it",
            **VALLEY
            | {"line": line(t.VALLEY_LOW_LINE, t.VALLEY_LOW_DECK, t.VALLEY_Z)},
        ),
        case(
            "hollow-wall",
            "cut",
            "A wall unbroken to bearing on three solid courses, with returns that close the hollow",
            real="hollow-wall",
            line=((t.CUT_WALL_X, t.CUT_CREST, t.HEADWALL_Z[0]),
                  (t.CUT_WALL_X, t.CUT_CREST, t.HEADWALL_Z[1])),
            hollow_x=t.HOLLOW[0],
            hollow_z=t.HOLLOW[1],
            hollow_y=t.HOLLOW_Y,
            pocket_x=t.POCKET[0],
            pocket_z=t.POCKET[1],
            pocket_rock_y=t.POCKET_ROCK,
            pocket_crust_y=t.POCKET_CRUST,
        ),
        case(
            "wall-and-earthwork",
            "cut",
            "The earthwork slopes away from the wall's face, and a second solve gives the same "
            "answer",
            line=((t.CUT_WALL_X, t.CUT_CREST, t.EARTHWORK_WALL_Z[0]),
                  (t.CUT_WALL_X, t.CUT_CREST, t.EARTHWORK_WALL_Z[1])),
        ),
        case(
            "quay-and-dam",
            "shore",
            "A whole-area water diff shows only the stated changes",
            quay=((t.QUAY_X, t.SHORE_Y, t.QUAY_Z[0]), (t.QUAY_X, t.SHORE_Y, t.QUAY_Z[1])),
            lake_level=t.SHORE_LEVEL,
            dam=((t.DAM_LINE_X, t.DAM_CREST, t.DAM_Z[1]),
                 (t.DAM_LINE_X, t.DAM_CREST, t.DAM_Z[0])),
            reservoir_level=t.RESERVOIR_LEVEL,
        ),
        case(
            "piers-in-water",
            "strait",
            "Only the cells the piers displace change, by a whole-area diff",
            **STRAIT,
        ),
        case(
            "culvert",
            "culvert",
            "A channel crosses the road and nothing dams",
            road=line(t.CULVERT_LINE, t.CULVERT_ROAD_Y, t.CULVERT_Z),
            channel_x=t.CHANNEL,
            channel_level=t.CHANNEL_LEVEL,
        ),
        case(
            "sewer-network",
            "sewers",
            "Two conduits connect, a third clears them and shafts reach the surface",
            size=t.CONDUIT_SIZE,
            surface_y=0,
            shafts=((8, 0, 16), (56, 0, 16), (32, 0, 56), (48, 0, 4), (48, 0, 60)),
            **t.CONDUITS,
        ),
        case(
            "thin-roof",
            "ridge",
            "Water above the bore stops the job and names the spot",
            line=line(t.RIDGE_LINE, t.RIDGE_FLOOR, t.THIN_Z),
            pond_x=t.POND[0],
            pond_z=t.POND[1],
            pond_bed_y=t.POND_BED,
            pond_level=t.POND_LEVEL,
            **BORE,
        ),
        case(
            "lock-and-weir",
            "steps",
            "No water spreads past the walls, checked after 10 minutes of game time",
            lock=((t.UPPER_LAKE[0][1] + 1, t.UPPER_LEVEL, t.LOCK_Z),
                  (t.LOWER_LAKE[0][0] - 1, t.LOWER_LEVEL, t.LOCK_Z)),
            weir=((t.UPPER_LAKE[0][1] + 1, t.UPPER_LEVEL, t.WEIR_Z),
                  (t.LOWER_LAKE[0][0] - 1, t.LOWER_LEVEL, t.WEIR_Z)),
            upper_level=t.UPPER_LEVEL,
            lower_level=t.LOWER_LEVEL,
        ),
        case(
            "lamps",
            "street",
            "The median gets double heads, an outer edge gets single ones and light faces the road",
            median=line(t.STREET_LINE, t.STREET_Y, t.MEDIAN_Z),
            near_outer_edge=line(t.STREET_LINE, t.STREET_Y, t.OUTER_EDGES_Z[0]),
            far_outer_edge=line(t.STREET_LINE, t.STREET_Y, t.OUTER_EDGES_Z[1]),
            near_roadway_z=t.CARRIAGEWAYS[0],
            far_roadway_z=t.CARRIAGEWAYS[1],
        ),
        case(
            "deleted-bridge",
            "valley",
            "With the bridge deleted, the carried deck's plan stops with a plain finding",
            **VALLEY,
        ),
        case(
            "moved-bridge",
            "valley",
            "The moved bridge does not plan until solved again, then old piers return to intact "
            "ground",
            moved_line=line(t.VALLEY_LINE, t.VALLEY_DECK, t.VALLEY_MOVED_Z),
            **VALLEY,
        ),
        case(
            "built-since-solving",
            "valley",
            "A house built where a leg goes stops the plan and survives",
            house_box=t.VALLEY_HOUSE,
            **VALLEY,
        ),
        case(
            "copy-style",
            "built_bridge",
            "A new bridge looks like the reference, by judgment and not by matching blocks",
            real="portal-bents",
            reference_box=(
                (t.BUILT_X[0], 1 - SOIL_DEPTH, t.BUILT_Z - 4),
                (t.BUILT_X[1], t.BUILT_DECK + 1, t.BUILT_Z + 4),
            ),
            copy_line=line(t.COPY_LINE, t.COPY_DECK, t.COPY_Z),
        ),
        case(
            "modded-block",
            "gap",
            "A kit with a block whose connections nothing describes stops the job, which names it",
            line=line(t.GAP_LINE, t.GAP_DECK, t.GAP_Z),
            kit="kits/modded_block.aekit",
            type="std_piers",
            block=t.MODDED,
        ),
        case(
            "everything-together",
            "city",
            "`ae solve --stale` solves all in order, the checks pass and a second run is byte for "
            "byte the same",
            road=line(t.CITY_LINE, t.CITY_ROAD_Y, t.CITY_Z),
            channel_x=t.CITY_CHANNEL,
            wall=line(t.CITY_CUT, t.CITY_CUT_CREST, t.CITY_WALL_Z),
            bridge=line(
                (t.CITY_VALLEY[0] - 1, t.CITY_VALLEY[1] + 1), t.CITY_ROAD_Y, t.CITY_Z
            ),
            tunnel=line(t.CITY_FACES, t.CITY_ROAD_Y, t.CITY_Z),
        ),
        case(
            "unplanned-structures",
            "workshop",
            "A covered bridge with rafters, a flying buttress and a cable-stayed fan, each written "
            "as a type, solve and pass the check with no code change",
            covered_bridge=t.COVERED_LINE,
            buttressed_wall=t.BUTTRESS_LINE,
            buttress_feet_z=t.BUTTRESS_FEET_Z,
            cable_stayed=t.FAN_LINE,
        ),
        case(
            "climbing-curve",
            "climb",
            "A 9-wide bridge climbs 1 in 6 around a curve with no gap or two-block step, and every "
            "lamp stands on the deck",
            corners=t.CLIMB_CORNERS,
            radius=t.CLIMB_RADIUS,
            width=t.CLIMB_WIDTH,
            stations=t.CLIMB_STATIONS,
            grade=t.CLIMB_GRADE,
        ),
    )
})
