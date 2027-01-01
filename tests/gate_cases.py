"""The cases the gate can run. A case is a declaration; `gate_run` does the same steps for each."""

from dataclasses import dataclass, replace
import json
from pathlib import Path
from typing import Callable

from fixture_capture import AIR, GROUND_Y, SOIL_DEPTH
from fixture_runtime import ROOT
from fixture_world import full
from gate_capture import (
    DIRT,
    SAND,
    SOURCE,
    STONE,
    block_state,
    box_positions,
    flat_capture,
    with_blocks,
)
from gate_growth import overgrown_city
from proof.catalog import CASES as PROOF_CASES
from proof.terrain import Land
import type_cases
import wall_type_cases

DESIGNS = ROOT / "tests/gate-cases"
# What a case expects of its run: to pass every check, to leak and be refused its rollback, or to
# run water that leaves the rollback free to take the build away.
PASS = "pass"
LEAK = "leak"
FLOWS = "flows"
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
class Deletion:
    """A design file that a run takes out of the site once the plan is applied, without rolling it
    back. The next plan has to be blocked with exactly `findings`, each a `(code, element,
    message)`, beside those that only say that an element has nothing to write. `ae apply` has to
    refuse it and no cell may change.
    """

    design: str
    findings: tuple


@dataclass(frozen=True)
class Ageing:
    """What the game does to a finished site in time, and what a person changes afterwards.

    The run has the game tick `speed` blocks at random in each chunk section for `ticks` ticks,
    around a player at `position`, where a normal game ticks 3. Covered grass has to turn to dirt
    under something built in that time, or the run shows nothing. Nothing built may change, and
    nothing else but plants, snow and turf may. No water may come or go. The next two rounds of
    solving and planning may write nothing.

    Then each of `designs`, a design file with the name of one of the case's, takes that one's
    place in turn, and is solved, planned and applied. After each, one more plan writes nothing. At
    the end the world has to be as a plan of the changed designs makes it from the first ground
    with what grew on it. `taken_out` names the elements that `designs` take out, which have no
    cell in that plan.
    """

    speed: int
    ticks: int
    position: tuple
    designs: tuple
    taken_out: tuple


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

    With `expect = LEAK` the run succeeds only when unplanned water is found, `ae check` says that
    the world differs, and nothing else went wrong: the rollback takes the water away again.

    With `expect = FLOWS` the run succeeds only when unplanned water is found and nothing else went
    wrong: the water ran through cells that the plan does not write, or through cells that the
    component lets running water be in, so the rollback is accepted.

    `water_displaced` lists the cells that held water before the apply and hold none after it. A
    case that gives it fails when other cells do so, or when the cells that come to hold water are
    not those `water_filled` lists.

    `deletes` is a `Deletion` that the run makes between the apply and the rollback.

    `takes_out` is a design file with the name of one of `designs`, in which the elements say
    `remove = yes`. The run puts it in place of that one between the apply and the rollback, and
    solves, plans and applies again. Every cell has to be as it was before the first apply.

    `moves_to` is a design file with the name of one of `designs`, in which a structure stands
    elsewhere. The run puts it in place of that one between the apply and the rollback. The plan has
    to be stale until it is solved again. Afterwards every cell has to be as a build of the moved
    design on the ground from before the first would leave it. `stands_after_move` adds what cells
    have to hold then, as `(position, state)`, for what that build and the move could both get wrong.

    `house` is the inclusive box of a building in the world that the solve doesn't see, as if it was
    built since. The run applies nothing: the plan has to be stale, a plan made without the house
    has to be refused by the world, and no cell may change.

    `ages` is an `Ageing` that the run goes through between the apply and the rollback.

    `water_within`, with `expect = LEAK` or `FLOWS`, is the inclusive box that the water may run
    in: a water cell that changed outside it without the plan fails the case.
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
    water_filled: tuple = ()
    deletes: Deletion = None
    takes_out: Path = None
    moves_to: Path = None
    stands_after_move: tuple = ()
    house: tuple = None
    ages: Ageing = None
    water_within: tuple = None

    def __post_init__(self):
        if self.expect not in (PASS, LEAK, FLOWS):
            raise ValueError(f"Case {self.name} expects {self.expect}, not a pass, a leak or a flow")
        if self.wait_ticks < MIN_WAIT_TICKS:
            raise ValueError(f"Case {self.name} waits fewer than {MIN_WAIT_TICKS} ticks")
        if not all(reason.strip() for _, reason in self.allowed_changes):
            raise ValueError(f"Case {self.name} allows a change without a reason")
        if self.deletes:
            if not self.deletes.findings:
                raise ValueError(f"Case {self.name} deletes a design and expects nothing of it")
            if self.deletes.design not in {design.name for design in self.designs}:
                raise ValueError(f"Case {self.name} deletes a design it does not have")
        if self.stands_after_move and not self.moves_to:
            raise ValueError(f"Case {self.name} says what stands after a move and has none")
        aged = self.ages.designs if self.ages else ()
        for later in filter(None, (self.takes_out, self.moves_to, *aged)):
            if later.name not in {design.name for design in self.designs}:
                raise ValueError(f"Case {self.name} changes a design it does not have")


def proof_world(name):
    """The ground of the proof case of that name, which a case of the gate then stands on."""
    return lambda: PROOF_CASES[name].world()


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


# The column of the oak in the soft pool, beside the footing of a pier.
TRUNK = (11, 24)


def pool_world():
    """Stone up to y -47, under decks at y -46, and in it two pools 4 deep and 13 across over stone
    beds. From x 13 on, the bed of the second is 2 deeper and has 1 to 4 sand on it, so that no two
    cells side by side hold sand to the same height and none has air or water under it. A grown oak
    stands on the bare part of that bed, up through the deck."""
    stone = (((-16, -63, -16), (47, -47, 47)), STONE)
    pool = (((4, -57, 2), (27, -54, 14)), SOURCE)
    air = (((4, -53, 2), (27, -47, 14)), AIR)
    soft = (((4, -57, 18), (27, -54, 30)), SOURCE)
    over = (((4, -53, 18), (27, -47, 30)), AIR)
    deeper = (((13, -59, 18), (27, -58, 30)), SOURCE)
    sand = tuple(
        (((x, -59, z), (x, -60 + sand_depth(x, z), z)), SAND)
        for x in range(13, 28)
        for z in range(18, 31)
    )
    x, z = TRUNK
    trunk = (((x, -57, z), (x, -44, z)), block_state("minecraft:oak_log", axis="y"))
    crown = block_state(
        "minecraft:oak_leaves", distance="1", persistent="false", waterlogged="false"
    )
    leaf = (((x, -43, z), (x, -43, z)), crown)
    fills = (stone, pool, air, soft, over, deeper, *sand, trunk, leaf)
    return flat_capture(-1, -1, 4, 4, fills)


# The channel under the truss, along x, and the height of its banks.
CHANNEL = (18, 77)
BANK = 7


def channel_world():
    """Banks of stone up to y 7 with a channel between them, 60 wide and 12 deep, whose water lies
    8 blocks below the banks."""
    stone = (((-16, -63, -16), (111, BANK, 63)), STONE)
    air = (((CHANNEL[0], 0, -16), (CHANNEL[1], BANK, 63)), AIR)
    water = (((CHANNEL[0], -12, -16), (CHANNEL[1], -1, 63)), SOURCE)
    return flat_capture(-1, -1, 8, 5, (stone, air, water))


def sand_depth(x, z):
    """How much sand lies on the bed of the soft pool at a column."""
    return (x + z) % 4 + 1


def footings(xs, y=-57, zs=range(7, 11)):
    """The cells of footings 4 across, the lowest x of each given, on a pool's bed under a line."""
    return tuple((x + dx, y, z) for x in xs for dx in range(4) for z in zs)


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
    designs=tuple(
        ROOT / "fixture" / name
        for name in ("world.ae", "bay/assembly.ae", "bay/post.ae")
    ),
    world=lambda: flat_capture(-1, -1, 3, 3),
    box=((0, -64, 0), (15, 8, 15)),
    water_diff_must_be_empty=True,
    wait_ticks=200,
    cameras=(Camera("both posts", (4, -58, 3), -45.0, 15.0),),
)

# Two elements share cells: the earthwork fills the pad around the posts standing in it. It also
# shows that a new earthwork is solved and its ground store accepted.
PAD_POST = Case(
    name="pad-post",
    designs=tuple(
        DESIGNS / "pad-post" / name
        for name in ("world.ae", "assembly.ae", "grade.ae", "post.ae")
    ),
    world=rock_world,
    box=((0, -64, 0), (15, 8, 15)),
    water_diff_must_be_empty=True,
    wait_ticks=200,
    cameras=(Camera("the pad and its posts", (4, -54, 1), -30.0, 30.0),),
)

# The harness's own control. It must find the leak, which also shows that fluid ticks run in the
# forceloaded chunks with no player online. The Engine takes back a cell that it cleared while
# water runs in it, so the rollback has to close the bank again.
BANK_LEAK = Case(
    name="bank-leak",
    designs=tuple(
        DESIGNS / "bank-leak" / name for name in ("world.ae", "assembly.ae", "breach.ae")
    ),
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
    designs=(
        ROOT / "fixture/world.ae",
        ROOT / "fixture/bay/assembly.ae",
        DESIGNS / "capped-walls/walls.ae",
    ),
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
    designs=tuple(type_cases.DESIGNS / name for name in ("world.ae", "assembly.ae", "types.ae")),
    world=type_cases.world,
    box=type_cases.box(),
    water_diff_must_be_empty=True,
    wait_ticks=200,
    # A weir's water bodies say where its water is, and the ground of this case holds none.
    writes_nothing=type_cases.waters(),
    cameras=tuple(
        Camera(case.name, type_cases.camera_position(case), 180.0, 30.0)
        for case in type_cases.cases()
    ),
)

# Piers of walls on full footings in water wider than a span, in two pools. The footings take the
# place of their water, the walls keep theirs and are written waterlogged, and nothing else of the
# water changes. In the second pool the walls that go down through sand, and the cells of the trunk
# that the bridge fells, have water beside them and are written to hold it, since the game would
# fill them. `planTest` holds the plan of the same world and design to the same cells.
PIERS_IN_WATER = Case(
    name="piers-in-water",
    designs=tuple(
        DESIGNS / "piers-in-water" / name
        for name in ("world.ae", "assembly.ae", "bridge.ae")
    ),
    world=pool_world,
    box=((0, -64, 0), (31, -40, 31)),
    water_diff_must_be_empty=False,
    wait_ticks=200,
    cameras=(
        Camera("the piers under the deck", (16, -50, 3), 0.0, 20.0),
        Camera("the pool from above", (16, -38, -6), 0.0, 40.0),
        Camera("the piers in the soft bed", (16, -50, 19), 0.0, 20.0),
    ),
    # The footings in the sand of the second pool stand where no water was.
    water_displaced=footings((7, 14, 21)) + footings((7,), zs=range(23, 27)),
    water_filled=(
        # The trunk that is felled, from the bed to the surface.
        *((11, y, 24) for y in range(-57, -53)),
        # The walls that go down through sand.
        *((15, y, 24) for y in range(-58, -55)),
        (16, -58, 25),
        (22, -58, 24),
        (22, -57, 24),
        *((22, y, 25) for y in range(-58, -55)),
        *((23, y, 24) for y in range(-58, -55)),
    ),
)


def valley(x, z):
    """A valley 13 wide that runs along x between sides that rise one for one, closed at x 41."""
    return min(8, max(abs(z - 24) - 6, x - 41, 0))


def dammed_valley_world():
    """The valley over rock, with a pool in its floor across the line of the dam, which has
    nowhere to go but where it is."""
    land = Land(4, 3)
    land.ground(valley)
    land.water((30, 31), (22, 26), 0, lambda _x, _z: -1)
    return land.snapshot()


# A dam across a valley and the lake behind it, in one plan. The dam stands where a shallow pool
# lay in the valley floor and takes all of it, the lake fills to the block under the dam's coping,
# and no other water may change however long it stands. `planTest` holds the plan of the same world
# and design to the same cells.
DAMMED_VALLEY = Case(
    name="dammed-valley",
    designs=tuple(
        DESIGNS / "dammed-valley" / name
        for name in ("world.ae", "assembly.ae", "dam.ae", "pond.ae")
    ),
    world=dammed_valley_world,
    box=((24, -10, 6), (54, 14, 42)),
    water_diff_must_be_empty=False,
    wait_ticks=1200,
    # The plan gives the lake's water and lining to the earthwork that digs it, so the water body
    # has no cell of its own.
    writes_nothing=("pond",),
    cameras=(
        Camera("the lake from the closed end", (50, 12, 24), 90.0, 30.0),
        Camera("the dry face of the dam", (20, 6, 24), -90.0, 10.0),
        Camera("the valley from above", (34, 30, 0), 0.0, 55.0),
    ),
    water_displaced=tuple((x, 0, z) for x in (30, 31) for z in range(22, 27)),
    # The lake, up to Y 5. In the two columns over the dam's footing it rests on the ground, and
    # further back its bed is dug to Y -1, into the sides of the valley and its closed end.
    water_filled=tuple(
        (x, y, z)
        for x in range(34, 46)
        for z in range(14, 35)
        for y in range(valley(x, z) + 1 if x < 36 else 0, 6)
    ),
)


def culvert_world():
    """Flat ground over rock with a stream 3 wide and 2 deep in it, which runs along z."""
    land = Land(6, 5)
    land.ground(lambda _x, _z: 0)
    land.water((46, 48), (0, 79), -1, lambda _x, _z: -3)
    return land.snapshot()


# A road on an embankment across a stream, with the culvert that lets the stream through, in one
# plan. The stream's water is in the world before, and the plan writes none of it: no water may
# change, neither by the plan nor however long it stands, so the embankment dams nothing.
# `planTest` holds the plan of the same world and designs to that, and to water that runs from one
# end of the stream to the other.
CULVERT_THROUGH = Case(
    name="culvert-through",
    designs=tuple(
        DESIGNS / "culvert-through" / name
        for name in ("world.ae", "assembly.ae", "road.ae", "pipe.ae", "ground.ae")
    ),
    world=culvert_world,
    box=((16, -16, 16), (79, 16, 63)),
    water_diff_must_be_empty=True,
    wait_ticks=1200,
    cameras=(
        Camera("the upstream mouth", (47.5, 1, 22.5), 0.0, 20.0),
        Camera("the downstream mouth", (47.5, 1, 58.5), 180.0, 20.0),
        Camera("along the barrel", (47.5, -1.5, 33.5), 0.0, 0.0),
        Camera("the embankment from above", (28, 26, 20), -45.0, 40.0),
    ),
)


def lock_world():
    """Flat ground that steps down six blocks to the east of x 48, over rock."""
    land = Land(6, 4)
    land.ground(lambda x, _z: max(-6, min(0, 48 - x)))
    return land.snapshot()


def lock_case(name, cameras, **changes):
    """A case of the lock gate: two channels six blocks apart in level with a lock between them,
    and the earthwork that digs them, in one plan."""
    return Case(
        name=name,
        designs=tuple(
            DESIGNS / name / design
            for design in ("world.ae", "assembly.ae", "lock.ae", "ground.ae")
        ),
        world=lock_world,
        box=((16, -24, 16), (79, 16, 47)),
        water_diff_must_be_empty=False,
        wait_ticks=12000,
        # The earthwork digs and fills the two channels, so they have no cell of their own.
        writes_nothing=("head_water", "tail_water"),
        cameras=cameras,
        **changes,
    )


LOCK_CAMERAS = (
    Camera("the upper gate from the upper channel", (38, 6, 32), -90.0, 30.0),
    Camera("the lower gate from the lower channel", (68, 0, 32), 90.0, 10.0),
    Camera("the chamber from above", (53, 16, 24), 0.0, 60.0),
)
# No water may move in ten minutes of game time, and only the channels and the chamber come to hold
# water. The chamber holds the lower level.
LOCK = lock_case(
    "lock",
    LOCK_CAMERAS,
    water_displaced=(),
    water_filled=(
        *((x, y, z) for x in range(32, 48) for y in (-1, 0) for z in range(31, 34)),
        *((x, y, z) for x in range(49, 58) for y in (-7, -6) for z in range(30, 35)),
        *((x, y, z) for x in range(59, 73) for y in (-7, -6) for z in range(31, 34)),
    ),
)
# The same lock without gates. The upper water runs through the upper opening into the chamber, so
# the run has water that the plan does not write. It runs in the open waterway, whose cells stay the
# lock's own with it, and the rollback gives back every planned cell. None of it may leave the lock
# between its walls.
OPEN_LOCK = lock_case(
    "open-lock", LOCK_CAMERAS, expect=FLOWS, water_within=((48, -8, 30), (58, 0, 34))
)


# A weir between two channels six blocks apart in level, and the earthwork that digs them, in one
# plan. The plan writes no water for the weir, so the upper water runs over its crest and falls once
# the blocks stand. The run then holds water that the plan does not write, in the open waterway, and
# the rollback still gives back every planned cell. None of it may be outside the walled drop. The
# fixture check holds the plan of the same world and design to these cells.
WEIR = Case(
    name="weir",
    designs=tuple(
        DESIGNS / "weir" / name
        for name in ("world.ae", "assembly.ae", "weir.ae", "ground.ae")
    ),
    world=lock_world,
    box=((16, -24, 16), (79, 16, 47)),
    water_diff_must_be_empty=False,
    wait_ticks=12000,
    writes_nothing=("head_water", "tail_water"),
    cameras=(
        Camera("the crest from the upper channel", (40, 6, 32), -90.0, 35.0),
        Camera("the fall from the side", (52, 3, 24), 0.0, 25.0),
        Camera("the fall from the lower channel", (60, -2, 32), 90.0, 0.0),
    ),
    expect=FLOWS,
    water_within=((48, -5, 31), (49, 0, 33)),
)


def canal_world():
    """A hill that steps down six blocks to the east of x 48 and six more to the east of x 80, over
    rock."""
    land = Land(8, 4)
    land.ground(lambda x, _z: max(-6, min(0, 48 - x)) + max(-6, min(0, 80 - x)))
    return land.snapshot()


# A canal down a hill through a lock and then a weir, and the earthwork that digs its three
# channels, in one plan. The lock holds its water. The middle channel runs over the weir into the
# last one, and none of that water may be outside the walled drop.
CANAL = Case(
    name="canal",
    designs=tuple(
        DESIGNS / "canal" / name
        for name in ("world.ae", "assembly.ae", "canal.ae", "ground.ae")
    ),
    world=canal_world,
    box=((16, -30, 16), (111, 16, 47)),
    water_diff_must_be_empty=False,
    wait_ticks=12000,
    writes_nothing=("head_water", "middle_water", "tail_water"),
    cameras=(
        Camera("the canal from above the lock", (40, 14, 32), -90.0, 30.0),
        Camera("the lock's lower gate", (70, 0, 32), 90.0, 10.0),
        Camera("the weir from the side", (84, -2, 24), 0.0, 30.0),
        Camera("the canal from its lower end", (106, 2, 32), 90.0, 15.0),
    ),
    expect=FLOWS,
    water_within=((80, -11, 31), (81, -6, 33)),
)


def spillway_world():
    """The valley over rock, with a pool in its floor below the line of the dam, as far as the
    lowest step of its face."""
    land = Land(4, 3)
    land.ground(valley)
    land.water((16, 27), (20, 28), 0, lambda _x, _z: -3)
    return land.snapshot()


# A dam with a spillway and the lake behind it, in one plan. The water that leaves the lake runs
# over the dam's sill and down the steps of its face into the pool, and none of it may be anywhere
# else: beside the opening the dam still holds the lake.
SPILLWAY = Case(
    name="spillway",
    designs=tuple(
        DESIGNS / "spillway" / name
        for name in ("world.ae", "assembly.ae", "dam.ae", "pond.ae")
    ),
    world=spillway_world,
    box=((16, -10, 6), (54, 14, 42)),
    water_diff_must_be_empty=False,
    wait_ticks=12000,
    writes_nothing=("pond",),
    cameras=(
        Camera("the lake and the opening", (48, 14, 24), 90.0, 35.0),
        Camera("the fall on the face of the dam", (14, 8, 24), -90.0, 15.0),
        Camera("the spillway from the side", (28, 8, 8), 0.0, 25.0),
    ),
    expect=FLOWS,
    water_within=((27, 1, 23), (33, 5, 25)),
)


VIADUCT = ("world.ae", "assembly.ae", "road.ae", "bridge.ae")


def viaduct(name, cameras, designs=VIADUCT, ground=None, **changes):
    """A case of the viaduct gate: a bridge over the roads of a proof case's ground, whose box is
    that of the proof case. `ground` names the proof case where the gate case has another name."""
    proof = PROOF_CASES[ground or name]
    return Case(
        name=name,
        designs=tuple(DESIGNS / name / design for design in designs),
        world=proof_world(proof.name),
        box=proof.box,
        water_diff_must_be_empty=True,
        wait_ticks=200,
        cameras=cameras,
        **changes,
    )


# The bridge of each of these stands on the bents of std_bents over the roads that `planTest` holds
# it clear of, measured in the planned cells of the same ground and designs.
PORTAL_BENTS = viaduct(
    "portal-bents",
    (
        Camera("the bents beside the road", (51, 5, 4), 0.0, -15.0),
        Camera("the viaduct from above", (64, 34, -4), 0.0, 35.0),
    ),
)

# The bent that would stand in the road is left out, so the span over it is twice the others.
ROAD_BELOW = viaduct(
    "road-below",
    (
        Camera("the long span over the road", (58, 12, 2), 0.0, -5.0),
        Camera("the road under the deck", (58, 10, 8), 0.0, -15.0),
    ),
)

# The two things that put right the low soffit of the proof case, whose stop `planTest` holds: the
# line one block higher, and a site that asks for a block less over its roads.
LOW_SOFFIT = viaduct(
    "low-soffit",
    (Camera("the raised deck over the road", (51, 3, 12), 0.0, -10.0),),
)
LOW_SOFFIT_SETTING = viaduct(
    "low-soffit-setting",
    (Camera("the low deck over the road", (51, 3, 12), 0.0, -5.0),),
    designs=("world.ae", "assembly.ae", "settings.ae", "road.ae", "bridge.ae"),
    ground="low-soffit",
)

# A road carried over the valley on a bridge. The run takes the bridge out of the design once it is
# built, and the plan then stops for the road, and for the bridge whose blocks still stand, and
# leaves the world alone.
DELETED_BRIDGE = viaduct(
    "deleted-bridge",
    (Camera("the upper road on its bents", (64, 10, -6), 0.0, 0.0),),
    deletes=Deletion(
        "bridge.ae",
        (
            (
                "AE5009",
                "viaduct",
                f"{full('viaduct')} is gone from the design, but blocks it built still stand: to "
                "take it out, put it back, set remove = yes, solve, apply the plan, then "
                "delete it.",
            ),
            (
                "AE4173",
                "upper",
                f"No element carries this span of {full('upper')}: stations 10 to 97",
            ),
        ),
    ),
)

def tower_water():
    """The water that the two towers of the suspension bridge take the place of: under each of the
    four legs a footing on the bed, and the leg from it to the surface."""
    footings = (((x, -16, z), (x + 8, -16, z + 6)) for x in (41, 109) for z in (15, 27))
    legs = (((x, -15, z), (x + 4, -1, z + 2)) for x in (43, 111) for z in (17, 29))
    return tuple(at for box in (*footings, *legs) for at in box_positions(box))


# The long spans of the shipped types over water. Neither the arch nor the truss puts anything into
# the water. The towers of the suspension bridge stand in it, on footings in the bed.
THROUGH_ARCH = Case(
    name="through-arch",
    designs=tuple(
        DESIGNS / "through-arch" / name
        for name in ("world.ae", "assembly.ae", "bridge.ae")
    ),
    world=proof_world("through-arch"),
    box=PROOF_CASES["through-arch"].box,
    water_diff_must_be_empty=True,
    wait_ticks=200,
    cameras=(
        Camera("the arch from the bank", (16, 6, 4), -60.0, 0.0),
        Camera("on the deck under the ribs", (30, 9, 24), -90.0, -10.0),
        Camera("the arch from over the water", (79, 14, -8), 0.0, 5.0),
    ),
)
TRUSS = Case(
    name="truss",
    designs=tuple(
        DESIGNS / "truss" / name for name in ("world.ae", "assembly.ae", "bridge.ae")
    ),
    world=channel_world,
    box=((0, -64, 0), (95, 31, 47)),
    water_diff_must_be_empty=True,
    wait_ticks=200,
    cameras=(
        Camera("the truss from the bank", (12, 8, 6), -60.0, 0.0),
        Camera("on the deck between the trusses", (14, 9, 24), -90.0, 0.0),
    ),
)
SUSPENSION = Case(
    name="suspension",
    designs=tuple(
        DESIGNS / "suspension" / name
        for name in ("world.ae", "assembly.ae", "bridge.ae")
    ),
    world=proof_world("through-arch"),
    box=PROOF_CASES["through-arch"].box,
    water_diff_must_be_empty=False,
    wait_ticks=200,
    cameras=(
        Camera("the towers from the bank", (16, 6, 4), -60.0, -10.0),
        Camera("on the deck between the cables", (30, 9, 24), -90.0, -10.0),
        Camera("the bridge from over the water", (79, 20, -8), 0.0, 5.0),
    ),
    water_displaced=tower_water(),
)

# A deck that steps up around a curve, with a lamp on its parapet every 8 stations. The kit's lamp with
# two arms gives way to the one with a single arm, since each stands with the road on one side.
CLIMBING_CURVE = Case(
    name="climbing-curve",
    designs=tuple(
        DESIGNS / "climbing-curve" / name
        for name in ("world.ae", "assembly.ae", "bridge.ae")
    ),
    world=proof_world("climbing-curve"),
    box=PROOF_CASES["climbing-curve"].box,
    water_diff_must_be_empty=True,
    wait_ticks=200,
    cameras=(
        Camera("on the deck before the curve", (8, 8, 40), 180.0, 5.0),
        Camera("the curve from inside it", (44, 6, 44), 135.0, -10.0),
    ),
)

# Every part of both shipped kits: lamps on the median and the edges of a street, a plaza's lamps,
# bollards, fence posts with a rail, and the fixture kit's pylons with a wire.
STREET_LAMPS = Case(
    name="street-lamps",
    designs=tuple(
        DESIGNS / "street-lamps" / name
        for name in ("world.ae", "assembly.ae", "street.ae", "parts.ae")
    ),
    world=proof_world("lamps"),
    box=PROOF_CASES["lamps"].box,
    water_diff_must_be_empty=True,
    wait_ticks=200,
    cameras=(
        Camera("along the median", (2, 6, 23), -90.0, 10.0),
        Camera("the fence and the pylons", (2, 4, 6), -100.0, 10.0),
    ),
)

# The viaduct moved sideways once it is built, and one with a house where a bent goes, which was
# built after the solve.
MOVED_BRIDGE = viaduct(
    "moved-bridge",
    (Camera("the moved bents and the ground of the old ones", (64, 10, 12), 0.0, 10.0),),
    moves_to=DESIGNS / "moved-bridge/moved/bridge.ae",
)
# A lit bridge moved by two blocks. The arms of the old lamps stood beside those of the new ones, so
# the game has to turn the fences between them, which no plan writes: from their old post in the
# south to the new one in the north.
SHARED_FENCES = tuple(
    ((x, 17, 41), block_state("minecraft:dark_oak_fence", east="false", north="true", south="false",
                              waterlogged="false", west="false"))
    for x in range(8, 56, 8)
)
MOVED_LAMPS = Case(
    name="moved-lamps",
    designs=tuple(
        DESIGNS / "moved-lamps" / name
        for name in ("world.ae", "assembly.ae", "bridge.ae")
    ),
    world=proof_world("lamps"),
    box=PROOF_CASES["lamps"].box,
    water_diff_must_be_empty=True,
    wait_ticks=200,
    cameras=(Camera("the lamps on the moved deck", (4, 16, 42), -90.0, 5.0),),
    moves_to=DESIGNS / "moved-lamps/moved/bridge.ae",
    stands_after_move=SHARED_FENCES,
)

# Both ways to build a tunnel: one bored through the ridge past its cave, with a portal and an
# earthwork at each face and a protection around it, and one covered over beyond the ridge.
RIDGE_TUNNEL = Case(
    name="ridge-tunnel",
    designs=tuple(
        DESIGNS / "ridge-tunnel" / name
        for name in ("world.ae", "assembly.ae", "tunnel.ae", "grade.ae")
    ),
    world=proof_world("ridge-tunnel"),
    box=PROOF_CASES["ridge-tunnel"].box,
    water_diff_must_be_empty=True,
    wait_ticks=1200,
    cameras=(
        Camera("the near portal", (10, 4, 16), -90.0, 0.0),
        Camera("inside the bore", (40, 2, 16), -90.0, 0.0),
        Camera("where the cave was crossed", (60, 2, 16), -90.0, 0.0),
        Camera("inside the covered tunnel", (208, -12, 32), 0.0, 0.0),
    ),
    # The protection that the solve adds to the design.
    writes_nothing=("bore_guard",),
)

HOUSE = PROOF_CASES["built-since-solving"].points["house_box"]
PLANKS = block_state("minecraft:oak_planks")
BUILT_SINCE_SOLVING = replace(
    viaduct("built-since-solving", (Camera("the house", (90, 4, 14), 45.0, 0.0),), house=HOUSE),
    world=lambda: with_blocks(
        PROOF_CASES["built-since-solving"].world(), dict.fromkeys(box_positions(HOUSE), PLANKS)
    ),
)

# Both of these are built, taken out with `remove = yes` and rolled back. The first has lamps, which
# go with their bridge, and the second gives a pool its water back.
LAMPS_TAKEN_OUT = replace(
    CLIMBING_CURVE,
    name="lamps-taken-out",
    takes_out=DESIGNS / "lamps-taken-out/bridge.ae",
)
PIERS_TAKEN_OUT = replace(
    PIERS_IN_WATER,
    name="piers-taken-out",
    designs=(
        DESIGNS / "piers-in-water/world.ae",
        DESIGNS / "piers-in-water/assembly.ae",
        DESIGNS / "piers-taken-out/built/bridge.ae",
    ),
    water_displaced=footings((7, 14, 21)),
    water_filled=(),
    takes_out=DESIGNS / "piers-taken-out/bridge.ae",
)


def wall_case(name, designs, cameras, **changes):
    """A case of the wall gate, on the ground of the proof case of that name. Each waits a
    minute of game time, long enough for water that the plan let loose to run."""
    proof = PROOF_CASES[name]
    return Case(
        name=name,
        designs=tuple(DESIGNS / name / design for design in designs),
        world=proof_world(name),
        box=proof.box,
        wait_ticks=1200,
        cameras=cameras,
        **changes,
    )


# A wall along the front of a cut, over a pocket of soil that does not bear it, with a hollow behind
# it that its returns close. `planTest` follows it down to the rock and floods the hollow.
HOLLOW_WALL = wall_case(
    "hollow-wall",
    ("world.ae", "assembly.ae", "wall.ae"),
    (
        Camera("the face of the wall", (12, 10, 23), -90.0, 5.0),
        Camera("the closed hollow behind it", (34, 20, 23), 90.0, 45.0),
        Camera("the south end and the open hollow past it", (34, 18, 38), 135.0, 40.0),
    ),
    water_diff_must_be_empty=True,
)

# A wall in front of a steep cut and an earthwork behind it that lists it in `fits`, which brings
# the ground up to the wall's top.
WALL_AND_EARTHWORK = wall_case(
    "wall-and-earthwork",
    ("world.ae", "assembly.ae", "wall.ae", "grade.ae"),
    (
        Camera("the face of the wall", (12, 10, 60), -90.0, 5.0),
        Camera("the ground behind the wall", (40, 26, 60), 90.0, 45.0),
        Camera("the ground from the south", (34, 24, 84), 165.0, 40.0),
    ),
    water_diff_must_be_empty=True,
)


def meadow_world():
    """Flat grass over its soil and rock."""
    land = Land(3, 3)
    land.ground(lambda _x, _z: 0)
    return land.snapshot()


# A wall on flat ground and an earthwork behind it that lists it in `fits`, which makes the ground
# that the wall holds up. `planTest` reads the slope of that ground in the built blocks.
WALL_AND_FILL = Case(
    name="wall-and-fill",
    designs=tuple(
        DESIGNS / "wall-and-fill" / name
        for name in ("world.ae", "assembly.ae", "wall.ae", "grade.ae")
    ),
    world=meadow_world,
    box=((16, -8, 0), (47, 31, 47)),
    water_diff_must_be_empty=True,
    wait_ticks=1200,
    cameras=(
        Camera("the face of the wall", (8, 4, 23), -90.0, 5.0),
        Camera("the ground behind the wall", (40, 14, 23), 90.0, 35.0),
        Camera("the slope from the south", (26, 12, 46), 170.0, 25.0),
    ),
)


# A quay with a lake before it and a dam in place of the earth bank of a reservoir. The back of the
# dam's footing and batter stands in the water, and no other water changes. `planTest` holds the
# plan of the same world and designs to the same cells.
QUAY_AND_DAM = wall_case(
    "quay-and-dam",
    ("world.ae", "assembly.ae", "quay.ae", "dam.ae"),
    (
        Camera("the quay from the lake", (26, 8, 24), -90.0, 20.0),
        Camera("the quay from the land", (56, 14, 24), 90.0, 30.0),
        Camera("the dry face of the dam", (84, 14, 80), 90.0, 15.0),
        Camera("the reservoir against the dam", (40, 20, 80), -90.0, 30.0),
    ),
    water_diff_must_be_empty=False,
    # The back of the footing of the dam that goes from z 96 to 64 stands in the water of x 57 to
    # 59, and a block further at its upper course.
    water_displaced=tuple(
        (x, y, z) for x in (57, 58, 59) for y in (1, 2) for z in range(70, 91)
    )
    + tuple((x, 2, z) for x in (58, 59) for z in (69, 91)),
)


# The five built-in wall types, each as a straight and a slanted or bent wall, to walk. Each holds
# what its type is for, an earthwork fills behind each retaining wall, and no water changes.
# `tests/gate-cases/wall-types/walk.txt` says where each stands.
WALL_TYPES = Case(
    name="wall-types",
    designs=tuple(
        wall_type_cases.DESIGNS / name
        for name in ("world.ae", "assembly.ae", "walls.ae", "grade.ae")
    ),
    world=wall_type_cases.world,
    box=wall_type_cases.box(),
    water_diff_must_be_empty=True,
    wait_ticks=1200,
    cameras=tuple(
        Camera(bay.name, wall_type_cases.camera_position(bay), 180.0, 30.0)
        for bay in wall_type_cases.bays()
    ),
)

def sewer_ground(land):
    """Flat ground over the sewers, and from z 55 on a fall of 5 blocks to the east that the drain
    follows."""
    land.ground(lambda x, z: -min(max(0, min(5, (x - 32) // 6)), max(0, z - 54)))


def sewer_world():
    land = Land(6, 6)
    sewer_ground(land)
    return land.snapshot()


# A main and a branch that joins it, a third sewer that passes under the main, shafts up to the
# ground, and a drain of its own that falls with the slope.
SEWER_NETWORK = Case(
    name="sewer-network",
    designs=tuple(
        DESIGNS / "sewer-network" / name
        for name in ("world.ae", "assembly.ae", "main.ae", "branch.ae", "under.ae", "drain.ae")
    ),
    world=sewer_world,
    box=((16, -32, 16), (79, 8, 79)),
    water_diff_must_be_empty=True,
    wait_ticks=200,
    cameras=(
        Camera("the junction from the main", (37.5, -12, 28.5), -90.0, 5.0),
        Camera("the hatch of a shaft from the ground", (26.5, 2, 24.5), 40.0, 35.0),
        Camera("down the drain", (36.5, -8, 68.5), -90.0, 10.0),
        Camera("the slope over the drain", (48, 6, 82), 180.0, 30.0),
    ),
)


# The site with every kind, without its weir, left to the game for the random ticks of six hours and
# forty minutes. Then lamps are moved, and the bridge, the tunnel, the culvert and the conduit are
# taken out. The weir stays out until the Engine can roll back a plan of this size while water runs in
# it (ASS-699).
AGED_CITY = Case(
    name="aged-city",
    designs=(
        *sorted(
            design
            for design in (ROOT / "tests/proof/everything").glob("*.ae")
            if design.name not in ("grade.ae", "water.ae", "weir.ae")
        ),
        DESIGNS / "aged-city/built/grade.ae",
        DESIGNS / "aged-city/built/water.ae",
    ),
    world=lambda: overgrown_city(PROOF_CASES["everything-together"].world()),
    box=PROOF_CASES["everything-together"].box,
    water_diff_must_be_empty=False,
    wait_ticks=200,
    writes_nothing=("head_water", "middle_water"),
    cameras=(
        Camera("the road from the west", (30, 20, 50), -120.0, 25.0),
        Camera("the ridge over the tunnel", (112, 30, 32), -90.0, 25.0),
        Camera("the culvert from the south", (23, 1, 46), 180.0, 15.0),
        Camera("the lock from beside it", (47, 9, 60), 180.0, 35.0),
        Camera("the canal from its lower end", (62, 4, 48), 90.0, 15.0),
    ),
    ages=Ageing(
        speed=400,
        ticks=3600,
        position=(112, 60, 32),
        designs=tuple(
            DESIGNS / "aged-city" / name
            for name in (
                # The road gives up its fill before the culvert under it goes.
                "lamps.ae", "bridge.ae", "tunnel.ae", "road.ae", "culvert.ae", "conduit.ae"
            )
        ),
        taken_out=("crossing", "deck_lamps", "passage", "brook", "sewer"),
    ),
)

CASES = {
    case.name: case
    for case in (
        POST,
        PAD_POST,
        BANK_LEAK,
        CAPPED_WALLS,
        TYPES,
        PIERS_IN_WATER,
        DAMMED_VALLEY,
        CULVERT_THROUGH,
        SEWER_NETWORK,
        LOCK,
        OPEN_LOCK,
        WEIR,
        CANAL,
        SPILLWAY,
        PORTAL_BENTS,
        ROAD_BELOW,
        LOW_SOFFIT,
        LOW_SOFFIT_SETTING,
        DELETED_BRIDGE,
        THROUGH_ARCH,
        TRUSS,
        SUSPENSION,
        CLIMBING_CURVE,
        STREET_LAMPS,
        MOVED_BRIDGE,
        MOVED_LAMPS,
        RIDGE_TUNNEL,
        BUILT_SINCE_SOLVING,
        LAMPS_TAKEN_OUT,
        PIERS_TAKEN_OUT,
        AGED_CITY,
        HOLLOW_WALL,
        WALL_AND_EARTHWORK,
        WALL_AND_FILL,
        QUAY_AND_DAM,
        WALL_TYPES,
    )
}
