"""The cases the gate can run. A case is a declaration; `gate_run` does the same steps for each."""

from dataclasses import dataclass
import json
from pathlib import Path
from typing import Callable

from fixture_capture import AIR, GROUND_Y, SOIL_DEPTH
from fixture_runtime import ROOT
from gate_capture import DIRT, SOURCE, STONE, block_state, flat_capture
import type_cases

DESIGNS = ROOT / "tests/gate-cases"
# What a case expects of its run: to pass every check, or to leak and be refused its rollback.
PASS = "pass"
LEAK = "leak"
# Lava takes 30 ticks for a step. A shorter wait could end before a leak of it shows.
MIN_WAIT_TICKS = 60


@dataclass(frozen=True)
class Camera:
    """A place worth standing, and where to look from it, in the game's yaw and pitch."""

    name: str
    position: tuple
    yaw: float
    pitch: float

    def teleport(self):
        return " ".join(map(str, ("tp @s", *self.position, self.yaw, self.pitch)))


@dataclass(frozen=True)
class Case:
    """One gate.

    `world` gives the capture the sandbox starts from. `box` is the inclusive box of cells the plan
    must stay inside, and must lie at least one chunk inside the capture, so that no planned cell
    borders terrain the server generated.

    A water or lava cell that changed without the plan always fails a case, and so does any other
    block that changed without it, anywhere in the capture. `allowed_changes` lists as
    `((x, y, z), reason)` the cells whose block may. `water_diff_must_be_empty` also fails the case
    when the plan itself writes into or out of water or lava. Every element of the designs must
    hold a planned cell, except those `writes_nothing` names.

    With `expect = LEAK` the run succeeds only when unplanned water is found and the rollback is
    refused for it, and nothing else went wrong.

    `water_displaced` lists the cells that held water before the apply and hold none after it. A
    case that gives it fails when other cells do so, or when a cell comes to hold water.
    """

    name: str
    designs: tuple
    world: Callable[[], dict]
    box: tuple
    water_diff_must_be_empty: bool
    wait_ticks: int
    cameras: tuple
    expect: str = PASS
    writes_nothing: tuple = ()
    allowed_changes: tuple = ()
    water_displaced: tuple = None

    def __post_init__(self):
        if self.expect not in (PASS, LEAK):
            raise ValueError(f"Case {self.name} expects {self.expect}, neither a pass nor a leak")
        if self.wait_ticks < MIN_WAIT_TICKS:
            raise ValueError(f"Case {self.name} waits fewer than {MIN_WAIT_TICKS} ticks")
        if not all(reason.strip() for _, reason in self.allowed_changes):
            raise ValueError(f"Case {self.name} allows a change without a reason")


def captured(path):
    """A case's world kept as a snapshot file, such as one `ae fetch snapshot` stored."""
    return lambda: json.loads(Path(path).read_bytes())


def require_margin(world, box):
    """The compared box must have a chunk of the capture on every side of it."""
    chunks = world["box"]
    for axis, first, count in ((0, "cx", "count_x"), (2, "cz", "count_z")):
        low, high = box[0][axis] // 16, box[1][axis] // 16
        if low <= chunks[first] or high >= chunks[first] + chunks[count] - 1:
            raise ValueError(f"The compared box {box} reaches the edge of the capture {chunks}")


def bank_world():
    """Flat ground far from spawn, with a pool of water held by a bank one block high.

    Spawn chunks stay loaded on their own, so only the gate's forceload keeps these ticking.
    """
    bank = (((1029, -60, 1029), (1033, -60, 1033)), DIRT)
    pool = (((1030, -60, 1030), (1032, -60, 1032)), SOURCE)
    return flat_capture(63, 63, 3, 3, (bank, pool))


def rock_world():
    """Flat ground with stone under its soil, which an earthwork needs to back its new ground."""
    rock = (((-16, -64, -16), (31, GROUND_Y - SOIL_DEPTH, 31)), STONE)
    return flat_capture(-1, -1, 3, 3, (rock,))


def pool_world():
    """Stone up to y -47, under a deck at y -46, and in it a pool 4 deep and 13 across, over a
    stone bed. Below the stone is the bedrock of the flat ground."""
    stone = (((-16, -63, -16), (47, -47, 31)), STONE)
    pool = (((4, -57, 2), (27, -54, 14)), SOURCE)
    air = (((4, -53, 2), (27, -47, 14)), AIR)
    return flat_capture(-1, -1, 4, 3, (stone, pool, air))


def footings(xs):
    """The cells of footings 4 across, the lowest x of each given, on the bed of the pool under a
    line at z 8."""
    return tuple((x + dx, -57, z) for x in xs for dx in range(4) for z in range(7, 11))


def capped_world():
    """Flat ground with blocks that no element sets, which the post of a wall beside or under them
    is read from: a bottom slab, a stone block, two stairs that form a corner and a fence."""

    def stair(facing, shape):
        return block_state(
            "minecraft:oak_stairs", facing=facing, half="bottom", shape=shape, waterlogged="false"
        )

    def one(x, y, z, content):
        return (((x, y, z), (x, y, z)), content)

    slab = block_state("minecraft:stone_slab", type="bottom", waterlogged="false")
    fence = block_state(
        "minecraft:oak_fence",
        north="false",
        south="false",
        east="false",
        west="false",
        waterlogged="false",
    )
    fills = (
        one(7, -60, 14, slab),
        one(10, -60, 14, STONE),
        one(12, -60, 14, stair("north", "inner_left")),
        one(12, -60, 15, stair("west", "straight")),
        one(2, -59, 14, fence),
    )
    return flat_capture(-1, -1, 3, 3, fills)


POST = Case(
    name="post",
    designs=(ROOT / "fixture/site.ae", ROOT / "fixture/post.ae"),
    world=lambda: flat_capture(-1, -1, 3, 3),
    box=((0, -64, 0), (15, 8, 15)),
    water_diff_must_be_empty=True,
    wait_ticks=200,
    cameras=(Camera("both posts", (4, -58, 3), -45.0, 15.0),),
)

# Two elements share cells: the earthwork fills the pad around the posts standing in it. It also
# shows that an earthwork is solved by name and its ground store accepted.
PAD_POST = Case(
    name="pad-post",
    designs=tuple(DESIGNS / "pad-post" / name for name in ("site.ae", "grade.ae", "post.ae")),
    world=rock_world,
    box=((0, -64, 0), (15, 8, 15)),
    water_diff_must_be_empty=True,
    wait_ticks=200,
    cameras=(Camera("the pad and its posts", (4, -54, 1), -30.0, 30.0),),
)

# The harness's own control. It must find the leak and be refused the rollback, which also shows
# that fluid ticks run in the forceloaded chunks with no player online.
BANK_LEAK = Case(
    name="bank-leak",
    designs=(DESIGNS / "bank-leak/site.ae", DESIGNS / "bank-leak/breach.ae"),
    world=bank_world,
    box=((1024, -64, 1024), (1039, 8, 1039)),
    water_diff_must_be_empty=True,
    wait_ticks=400,
    cameras=(Camera("the breach from the south east", (1038, -55, 1037), 130.0, 30.0),),
    expect=LEAK,
)

# Fences, panes and iron bars set on cobblestone walls, over ends, corners, straight runs and
# crossings, so the game has to agree with the post the plan gives each wall under them. Some walls
# also stand beside or below blocks that only the world holds. The game does not work out the sides
# toward those again, so `planTest` holds the shape of a wall beside a slab or a stair.
CAPPED_WALLS = Case(
    name="capped-walls",
    designs=(ROOT / "fixture/site.ae", DESIGNS / "capped-walls/walls.ae"),
    world=capped_world,
    box=((0, -64, 0), (15, 8, 15)),
    water_diff_must_be_empty=True,
    wait_ticks=200,
    cameras=(Camera("the walls", (8, -56, -3), 0.0, 30.0),),
)

# Every built-in type on a straight and a curved line with each shipped kit, side by side, to walk.
# The design and its golden results are those of `type_cases`, and `walk.txt` beside the design says
# where each structure stands. Each camera is named for its structure.
TYPES = Case(
    name="types",
    designs=tuple(type_cases.DESIGNS / name for name in ("site.ae", "types.ae")),
    world=type_cases.world,
    box=type_cases.box(),
    water_diff_must_be_empty=True,
    wait_ticks=200,
    cameras=tuple(
        Camera(case.name, type_cases.camera_position(case), 180.0, 30.0)
        for case in type_cases.cases()
    ),
)

# Piers of walls on full footings in water wider than a span. The footings take the place of their
# water, the walls keep theirs and are written waterlogged, and nothing else of the pool changes.
# `planTest` holds the plan of the same world and design to the same cells.
PIERS_IN_WATER = Case(
    name="piers-in-water",
    designs=tuple(DESIGNS / "piers-in-water" / name for name in ("site.ae", "bridge.ae")),
    world=pool_world,
    box=((0, -64, 0), (31, -40, 15)),
    water_diff_must_be_empty=False,
    wait_ticks=200,
    cameras=(
        Camera("the piers under the deck", (16, -50, 3), 0.0, 20.0),
        Camera("the pool from above", (16, -38, -6), 0.0, 40.0),
    ),
    water_displaced=footings((7, 14, 21)),
)

CASES = {
    case.name: case
    for case in (POST, PAD_POST, BANK_LEAK, CAPPED_WALLS, TYPES, PIERS_IN_WATER)
}
