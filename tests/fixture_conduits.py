"""The conduit kind against the real runtime: the sewer network of the proof terrain, what a moved
conduit leaves closed, the stops, and junctions of other shapes.

Each case solves on ground of its own and looks at the finished world with a flood of its own,
apart from the solver's: what can be walked from where, and whether any block of bare ground is
left on the passage.
"""

import functools
import json
import re
import shutil

from fixture_ae import run
from fixture_apply import apply
from fixture_bridge import tree
from fixture_capture import AIR, planned_cells
from fixture_kits import with_hand_built
from fixture_publication import private_site
from fixture_tunnels import ROADS, Ground, block, differences, earthwork, flat
from fixture_world import assembly, add_design
from gate_cases import CASES, sewer_ground
from gate_engine import Plan, planned_elements
from gate_run import check_plan
from proof import terrain

USES = ("earthworks", "urban_infrastructure")
# The floors of the sewer case: two conduits at FLOOR join, and the third passes under them.
FLOOR, UNDER = -13, -21
FIRST = ((8, FLOOR, 16), (56, FLOOR, 16))
SECOND = ((32, FLOOR, 16), (32, FLOOR, 56))
THIRD = ((48, UNDER, 4), (48, UNDER, 60))
# What the ground of these cases is made of.
BARE = {"minecraft:stone", "minecraft:dirt", "minecraft:grass_block"}
PASSABLE = {"minecraft:air", "minecraft:ladder"}


def conduit(name, path, *members):
    points = ", ".join(f"[{x}, {y}, {z}]" for x, y, z in path)
    body = "".join(f"  {member}\n" for member in (f"path = [{points}]", *members))
    return f"conduit {name} {{\n{body}}}\n"


def site(runtime, directory, shape=terrain.sewers):
    return Ground(runtime, directory, shape, chunks=(4, 4), top=15, uses=USES)


def drop(ground, name):
    """Takes a conduit out of the design, with what was saved for it."""
    (assembly(ground.site) / (name + ".ae")).unlink()
    for saved in (assembly(ground.site) / "data/solved").glob(name + ".*"):
        saved.unlink()
    shutil.rmtree(assembly(ground.site) / "data/stores/urban_infrastructure" / name)


def write(ground, **designs):
    for name, design in designs.items():
        ground.write(design, name + ".ae")


def finished(ground, cells):
    """The block at each position once the plan's cells are built."""
    world = ground.now()
    world.update({at: to for at, (_, to) in cells.items()})
    return lambda at: world.get(at, AIR)["block"]


def sides(at):
    x, y, z = at
    return ((x - 1, y, z), (x + 1, y, z), (x, y - 1, z), (x, y + 1, z), (x, y, z - 1),
            (x, y, z + 1))


def walk(blocks, start):
    """Every passable block under the ground that can be reached from `start` through faces."""
    assert blocks(start) in PASSABLE, (start, blocks(start))
    found, waiting = {start}, [start]
    while waiting:
        for at in sides(waiting.pop()):
            if at not in found and at[1] < 0 and blocks(at) in PASSABLE:
                found.add(at)
                waiting.append(at)
    return found


def bare(cells, blocks, passage):
    """The blocks of bare ground that a passage has on its faces and the plan did not lay."""
    return sorted(
        at
        for inside in passage
        for at in sides(inside)
        if at not in cells and blocks(at) in BARE)


def over(at, up=1):
    return (at[0], at[1] + up, at[2])


COMPASS = {"north": (0, -1), "east": (1, 0), "south": (0, 1), "west": (-1, 0)}


def ladders(ground, cells):
    """Each hatch of a plan that has a ladder under it, with the way its ladder faces and the
    quarter turns from that to the way the hatch faces. Every rung hangs on a block, and the lowest
    is within a step of the floor."""
    world = ground.now()
    world.update({at: to for at, (_, to) in cells.items()})

    def state(at):
        return world.get(at, AIR)

    found = {}
    for hatch in sorted(at for at in cells if state(at)["block"] == "minecraft:spruce_trapdoor"):
        rung = over(hatch, -1)
        if state(rung)["block"] != "minecraft:ladder":
            continue
        facing = state(rung)["properties"]["facing"]
        while state(rung)["block"] == "minecraft:ladder":
            assert state(rung)["properties"]["facing"] == facing, (hatch, rung)
            dx, dz = COMPASS[facing]
            behind = (rung[0] - dx, rung[1], rung[2] - dz)
            assert state(behind)["block"] not in PASSABLE, ("hangs on nothing", hatch, rung, behind)
            rung = over(rung, -1)
        assert state(rung)["block"] not in PASSABLE, ("no floor under the ladder", hatch, rung)
        turn = list(COMPASS).index(state(hatch)["properties"]["facing"])
        found[hatch] = (facing, (turn - list(COMPASS).index(facing)) % 4)
    return found


def sewer_network(ae_runtime, target):
    """The proof case: two conduits join, a third clears them, and the shafts reach the ground."""
    with private_site(target) as directory:
        ground = site(ae_runtime, directory)
        write(
            ground,
            first=conduit("first", FIRST, "shafts = [0, 48]"),
            second=conduit("second", SECOND, "shafts = [40]"),
            third=conduit("third", THIRD, "shafts = [0, 56]"))
        summaries = ground.accept()
        assert sorted(summaries) == ["first", "second", "third"], summaries
        assert "meets second" in summaries["first"], summaries
        assert "meets" not in summaries["third"], summaries
        cells = ground.plan()
        blocks = finished(ground, cells)

        start = over(FIRST[0])
        passage = walk(blocks, start)
        assert over(FIRST[1]) in passage and over(SECOND[1]) in passage, len(passage)
        other = walk(blocks, over(THIRD[0]))
        assert over(THIRD[1]) in other and not passage & other, len(passage & other)
        assert bare(cells, blocks, passage | other) == []

        # Each shaft ends under a hatch level with the ground, with a ladder up its whole height.
        hatches = sorted(at for at in cells if blocks(at) == "minecraft:spruce_trapdoor")
        assert len(hatches) == 5 and {at[1] for at in hatches} == {0}, hatches
        climbed = ladders(ground, cells)
        assert sorted(climbed) == hatches, (climbed, hatches)
        # The lines run east and south, and the ladders and hatches are turned with them.
        assert len({facing for facing, _ in climbed.values()}) == 2, climbed
        assert len({turn for _, turn in climbed.values()}) == 1, climbed

        # Built, one more stale run has nothing to change.
        ground.build()
        ground.accept()
        assert ground.build(notices=("AE5007",)) == {}
        assert ground.accept() == {}
    print("solved and planned the sewer network")


def a_conduit_moved_away(ae_runtime, target):
    """Both ends close once the branch no longer meets the main."""
    with private_site(target) as directory:
        ground = site(ae_runtime, directory)
        write(ground, first=conduit("first", FIRST), second=conduit("second", SECOND))
        ground.accept()
        blocks = finished(ground, ground.plan())
        assert over(SECOND[1]) in walk(blocks, over(FIRST[0]))

        apart = ((32, FLOOR, 24), SECOND[1])
        write(ground, second=conduit("second", apart))
        summaries = ground.accept()
        assert sorted(summaries) == ["first", "second"], summaries
        cells = ground.plan()
        blocks = finished(ground, cells)
        main, branch = walk(blocks, over(FIRST[0])), walk(blocks, over(apart[1]))
        assert not main & branch, sorted(main & branch)[:8]
        assert bare(cells, blocks, main | branch) == []
    print("closed both ends of a junction whose branch moved away")


def stops_of_a_design(ae_runtime, target):
    """A drain that rises, two that run into each other on a climb, a shaft with no wall for its
    ladder, a crossing without a layer and a drain under its host stop with the place."""
    with private_site(target) as directory:
        ground = site(ae_runtime, directory)
        rising = ((8, FLOOR, 16), (20, FLOOR, 16), (26, FLOOR + 1, 16), (40, FLOOR + 1, 16))
        ground.stops(
            conduit("first", rising, "drain = yes"),
            "The drain first rises at station", name="first.ae")

        write(ground, first=conduit("first", FIRST))
        climbing = ((20, FLOOR, 16), (50, FLOOR - 5, 16))
        ground.stops(
            conduit("second", climbing), "The conduits first and second run into each other on",
            "give one the other's grade", name="second.ae")
        ground.stops(
            conduit("second", SECOND, "shafts = [0]"), "a ladder there would not reach",
            "is station 2", name="second.ae")
        (assembly(ground.site) / "second.ae").unlink()

        low = tuple((x, FLOOR - 3, z) for x, _, z in THIRD)
        write(ground, first=conduit("first", FIRST))
        stop = ground.stops(
            conduit("third", low), "crosses the conduit", "with no layer", "to join it",
            name="third.ae")
        # Both pieces of advice hold: by the first the two pass, and by the second they join.
        ways = re.search(
            r"(Raise|Lower) (first|third) by (\d+) .* or (raise|lower) it by (\d+) ", stop["reason"])
        assert ways, stop["reason"]
        name = ways.group(2)
        path = {"first": FIRST, "third": low}[name]
        for way, count, meets in (ways.group(1, 3) + (False,), ways.group(4, 5) + (True,)):
            step = int(count) * (1 if way.lower() == "raise" else -1)
            moved = tuple((x, y + step, z) for x, y, z in path)
            write(ground, **{"first": conduit("first", FIRST), "third": conduit("third", low),
                             name: conduit(name, moved)})
            summaries = ground.accept()
            assert ("meets" in summaries["first"]) == meets, (name, way, count, summaries)
        write(ground, first=conduit("first", FIRST))
        drop(ground, "third")

        below = tuple((x, FLOOR - 1, z) for x, _, z in SECOND)
        ground.stops(
            conduit("second", below, "drain = yes"), "The drain second meets the conduit first",
            "water does not run up", name="second.ae")
    print("stopped for a rising drain, a climb, a ladder, a crossing and a drain under its main")


def a_crossing_with_ground_between(ae_runtime, target):
    """One block of ground between two linings is a layer."""
    with private_site(target) as directory:
        ground = site(ae_runtime, directory)
        low = tuple((x, FLOOR - 6, z) for x, _, z in THIRD)
        write(ground, first=conduit("first", FIRST), third=conduit("third", low))
        ground.accept()
        cells = ground.plan()
        blocks = finished(ground, cells)
        assert blocks((48, FLOOR - 1, 16)) == "minecraft:stone", blocks((48, FLOOR - 1, 16))
        assert not walk(blocks, over(FIRST[0])) & walk(blocks, over(low[0]))
    print("crossed with a block of ground between")


MODERN = 'kit = "urban_infrastructure:kits/modern_concrete.aekit"'

# Networks with junctions of other shapes. The ends of each conduit of one have to be one passage.
SHAPES = {
    "slant": {
        "first": (((8, FLOOR, 8), (48, FLOOR, 48)), ()),
        "second": (((28, FLOOR, 28), (52, FLOOR, 8)), ()),
    },
    "bend": {
        "first": (
            ((8, FLOOR, 16), (32, FLOOR, 16), (32, FLOOR, 48)), ("radius = [6]", MODERN)),
        "second": (((30, FLOOR, 18), (56, FLOOR, 18)), (MODERN,)),
    },
    "climb around a bend": {
        "first": (
            ((8, FLOOR, 16), (32, FLOOR + 3, 16), (32, FLOOR + 6, 48)), ("radius = [8]",)),
        "second": (((32, FLOOR + 6, 48), (56, FLOOR + 6, 48)), ()),
    },
    "shaft and cap": {
        "first": (((8, FLOOR, 16), (40, FLOOR, 16)), ("shafts = [16]",)),
        "second": (((24, FLOOR, 16), (24, FLOOR, 48)), ()),
        "third": (((42, FLOOR, 16), (56, FLOOR, 16)), ()),
    },
    "step": {
        "first": (((8, FLOOR, 16), (56, FLOOR, 16)), ()),
        "second": (((32, FLOOR + 1, 18), (32, FLOOR + 1, 30), (32, FLOOR + 4, 48)), ()),
    },
    "drains": {
        "first": (((8, FLOOR, 16), (24, FLOOR, 16), (48, FLOOR - 4, 16)), ("type = std_drain",)),
        "second": (((12, FLOOR, 40), (12, FLOOR, 16)), ("type = std_drain", "drain = yes")),
    },
}


def a_junction_of_another_shape(shape, ae_runtime, target):
    """Every conduit of the shape is one passage with the others, lined all round."""
    designs = SHAPES[shape]
    with private_site(target) as directory:
        ground = site(ae_runtime, directory)
        write(
            ground,
            **{name: conduit(name, path, *members) for name, (path, members) in designs.items()})
        assert sorted(ground.accept()) == sorted(designs)
        cells = ground.plan()
        blocks = finished(ground, cells)
        passage = walk(blocks, over(designs["first"][0][0]))
        for name, (path, _) in designs.items():
            for point in (path[0], path[-1]):
                assert over(point) in passage, (shape, name, point)
        assert bare(cells, blocks, passage) == [], shape
        ladders(ground, cells)
        ground.build()
        ground.accept()
        assert ground.build() == {}
    print("joined conduits on", shape)


# What stands over the first shaft of a line, the members that the conduit then has and what the
# stop says. A shaft one block wide stands against the right wall, which for a line to the east is
# the side of the higher z.
OVER_A_SHAFT = {
    "a house": (
        {(8, y, 17): block("oak_planks") for y in (1, 2)}, (), ("would come up in", "oak_planks")),
    "a road": (
        {(x, 0, z): block("gray_concrete") for x in range(6, 11) for z in range(14, 20)},
        (), ("would come up in", "gray_concrete")),
    "water": ({(8, 1, 17): block("water", level="0")}, (), ("water",)),
    "a keep box": ({}, ("keep = [{ box = { min = [8, -4, 17] max = [8, -4, 17] } }]",), ("keep",)),
}


def a_shaft_that_cannot_come_up(what, ae_runtime, target):
    """Something built, water or a keep box over a shaft stops the solve and says what."""
    blocks, members, words = OVER_A_SHAFT[what]
    with private_site(target) as directory:
        ground = site(ae_runtime, directory)
        if blocks:
            ground.place(blocks)
        ground.stops(
            conduit("first", FIRST, "shafts = [0]", *members), *words, name="first.ae")
    print("stopped for", what, "over a shaft")


def a_shaft_under_a_tree(ae_runtime, target):
    """A tree on a shaft is felled whole, and its cover lies on the ground that was there."""
    with private_site(target) as directory:
        ground = site(ae_runtime, directory)
        trees = tree(8, 17, 0, 6)
        ground.place({at: block(name) for at, name in trees.items()})
        write(ground, first=conduit("first", FIRST, "shafts = [0]"))
        ground.accept()
        cells = ground.plan()
        blocks = finished(ground, cells)
        left = sorted(at for at in trees if blocks(at) != "minecraft:air")
        assert left == [], ("the tree is felled", len(left), left[:6])
        assert blocks((8, 0, 17)) == "minecraft:spruce_trapdoor", blocks((8, 0, 17))
    print("felled a tree over a shaft")


def kind(name, *members):
    body = "".join(f"  {member}\n" for member in members)
    return f"tunnel_type {name} {{\n{body}}}\n"


LAYERS = ("lining = [{ part = invert where = floor }, { part = lining where = walls },"
          " { part = lining where = roof }]")
THICK = LAYERS.replace(" }]", " }, { part = lining where = walls }]")
# Types and members that a conduit cannot be built from, each with words of its stop.
BAD_MEMBERS = (
    ((kind("odd", LAYERS),), ("type = odd",), "has no clear_width"),
    ((), ("clear_width = 70",), "takes 1 to 65"),
    ((kind("odd", "clear_width = 3", "lining = [{ part = lining where = walls }]"),),
     ("type = odd",), "do not cover all four sides"),
    ((), ("shafts = [99]",), "names station 99"),
    ((), ("min_cover = 1",), "takes 2 to 384"),
    ((kind("odd", "clear_width = 3", LAYERS, "guides = [{ name = g }]"),), ("type = odd",),
     "guides"),
    ((kind("odd", "clear_width = 5", "clear_height = 3", LAYERS, "section = conduit"),),
     ("type = odd",), "does not fit the conduit"),
    # A second layer on the walls, which the section does not draw.
    ((kind("odd", "clear_width = 3", "clear_height = 3", THICK, "section = conduit"),),
     ("type = odd",), "does not fit the conduit"),
    ((kind("odd", "clear_width = 3", "clear_height = 3", LAYERS, "ladder = no_such_part"),),
     ("type = odd", "shafts = [0]"), "has no part no_such_part"),
    ((kind("odd", "clear_width = 3", "clear_height = 3", "method = covered", LAYERS),),
     ("type = odd", "shafts = [8]"), "covered stretch"),
    ((), ("min_cover = 12",), "of ground over its lining"),
)


def stops_of_members(ae_runtime, target):
    """Each member or type that cannot be built from stops the solve with its own sentence."""
    with private_site(target) as directory:
        ground = site(ae_runtime, directory)
        for types, members, words in BAD_MEMBERS:
            ground.stops(
                "".join(types) + conduit("first", FIRST, *members), words, name="first.ae")

        write(ground, second=conduit("second", SECOND, "clear_width = 70"))
        ground.stops(
            conduit("first", FIRST), "has to know where the conduit second runs",
            "takes 1 to 65", name="first.ae")

        (assembly(ground.site) / "second.ae").unlink()
        # One that leaves the assembly stops itself alone.
        edge = ((8, FLOOR, 0), (56, FLOOR, 0))
        ground.stops(conduit("second", edge), "which leaves the assembly", name="second.ae")
        ran = run(ground.ae, ground.site, "solve", "--stale", *ground.inputs, expect=1)
        assert [event["element"] for event in ran if event["event"] == "job"][-1] == "second", ran

        (assembly(ground.site) / "second.ae").unlink()
        low = tuple((x, UNDER, z) for x, _, z in THIRD)
        write(ground, first=conduit("first", FIRST))
        ground.stops(
            conduit("third", low, "shafts = [12]"),
            "A shaft of the conduit third runs into the conduit first", name="third.ae")
    print("stopped for", len(BAD_MEMBERS) + 3, "things a conduit cannot be built from")


def hollowed(xs, ys, zs, content=AIR):
    """The ground of the sewer case with a box of something else in it."""
    def shape(land):
        terrain.sewers(land)
        land.fill(xs, ys, zs, content)

    return shape


# What lies on the line or beside it, and is no reason to stop.
IN_THE_WAY = {
    "a cave": hollowed((28, 34), (-15, -7), (12, 21)),
    "water beside the line": hollowed((28, 34), (-12, -11), (11, 13), block("water", level="0")),
    "sand above": hollowed((28, 34), (-8, -5), (14, 18), block("sand")),
}


def something_in_the_way(what, ae_runtime, target):
    """The conduit goes through, and its passage stays closed to what was there."""
    with private_site(target) as directory:
        ground = site(ae_runtime, directory, IN_THE_WAY[what])
        write(ground, first=conduit("first", FIRST))
        ground.accept()
        cells = ground.plan()
        blocks = finished(ground, cells)
        passage = walk(blocks, over(FIRST[0]))
        assert over(FIRST[1]) in passage, what
        assert {z for _, _, z in passage} == {15, 16, 17}, (what, {z for _, _, z in passage})
        assert bare(cells, blocks, passage) == [], what
    print("went through", what)


def a_long_cave_stops(ae_runtime, target):
    with private_site(target) as directory:
        ground = site(ae_runtime, directory, hollowed((10, 52), (-15, -7), (12, 21)))
        ground.stops(conduit("first", FIRST), "runs through a void", name="first.ae")
    print("stopped for a void longer than max_void")


def cliff(land):
    land.ground(lambda x, z: 0 if x < 40 else -20)


def hillside(land):
    land.ground(lambda x, z: min(0, 24 - x))


# Ground that a line along x comes out of, with the end of the line there.
OUT_OF = {"a cut": (cliff, 39), "a hillside": (hillside, 40)}


def an_end_in_the_open(what, ae_runtime, target):
    """An end that comes out into the air stays open, and the one in the ground is capped."""
    shape, last = OUT_OF[what]
    path = ((8, FLOOR, 16), (last, FLOOR, 16))
    with private_site(target) as directory:
        ground = site(ae_runtime, directory, shape)
        write(ground, first=conduit("first", path))
        summary = ground.accept()["first"]
        assert "Ends open into the air: 1." in summary, summary
        cells = ground.plan()
        blocks = finished(ground, cells)
        outside = [(last + 1, FLOOR + up, z) for up in (1, 2, 3) for z in (15, 16, 17)]
        assert all(blocks(at) == "minecraft:air" for at in outside), what
        capped = [(path[0][0] - 1, FLOOR + up, z) for up in (1, 2, 3) for z in (15, 16, 17)]
        assert all(at in cells and blocks(at) not in PASSABLE for at in capped), what
    print("left the end open where it comes out of", what)


# Networks in which a shaft of one conduit stands over or beside another.
BESIDE_A_SHAFT = {
    "a drain that leaves a main at its shaft": {
        "first": (FIRST, ("shafts = [24]",)),
        "second": (SECOND, ("type = std_drain", "shafts = [0]")),
    },
    "a main that a drain of the earlier name leaves": {
        "second": (FIRST, ("shafts = [24]",)),
        "first": (SECOND, ("type = std_drain", "shafts = [1]")),
    },
    "a shaft over a crossing": {
        "first": (FIRST, ("shafts = [40]",)),
        "third": (tuple((x, FLOOR - 6, z) for x, _, z in THIRD), ()),
    },
    "two drains side by side": {
        "first": (((8, FLOOR, 16), (40, FLOOR, 16)), ("type = std_drain", "shafts = [8]")),
        "second": (((8, FLOOR, 18), (40, FLOOR, 18)), ("type = std_drain", "shafts = [8]")),
    },
    "a drain beside the shaft of a deeper main": {
        "first": (tuple((x, UNDER, z) for x, _, z in FIRST), ("shafts = [24]",)),
        "second": (((8, FLOOR, 19), (56, FLOOR, 19)), ("type = std_drain",)),
    },
}


def a_network_with_a_shaft(beside, ae_runtime, target):
    """It solves and plans, and once built one more stale run has nothing to change."""
    designs = BESIDE_A_SHAFT[beside]
    with private_site(target) as directory:
        ground = site(ae_runtime, directory)
        write(
            ground,
            **{name: conduit(name, path, *members) for name, (path, members) in designs.items()})
        assert sorted(ground.accept()) == sorted(designs)
        cells = ground.plan()
        ladders(ground, cells)
        ground.build()
        ground.accept()
        assert ground.build(notices=("AE5007",)) == {}
        assert ground.accept() == {}
    print("solved, built and solved again", beside)


def open_field(land):
    land.ground(lambda x, z: 0)


def shallow_field(land):
    """A field with a low stretch that leaves one block over a conduit, and then a drop."""
    land.ground(lambda x, z: 0 if x < 30 else -8 if x < 50 else -20)


def cover_of_an_open_end(ae_runtime, target):
    """A conduit on open ground is not under it, and an open end frees at most 16 stations."""
    with private_site(target) as directory:
        ground = site(ae_runtime, directory, open_field)
        ground.stops(
            conduit("first", ((8, 0, 16), (28, 0, 16))), "isn't under the ground",
            "The ends at stations 0 and 20 open into the air", "the most is 0 blocks", name="first.ae")
    with private_site(target) as directory:
        ground = site(ae_runtime, directory, shallow_field)
        ground.stops(
            conduit("first", ((8, FLOOR, 16), (49, FLOOR, 16))),
            "1 block of ground over its lining at station 22",
            "The end at station 41 opens into the air, which frees at most 16 stations", name="first.ae")
    print("stopped a conduit on the ground and one that stays shallow past its open end")


def under_a_covered_tunnel(ae_runtime, target):
    """A network passes under a box that is built already, and what would take a block of the box
    stops, though the Engine knows which element built it."""
    tunnel = ("tunnel tube {\n  path = [[8, -10, 32], [56, -10, 32]]\n  clear_width = 5\n"
              "  type = std_covered\n}\n")
    low = {name: tuple((x, -24, z) for x, _, z in path)
           for name, path in (("first", FIRST), ("second", SECOND))}
    with private_site(target) as directory:
        ground = Applied(
            ae_runtime, directory, terrain.sewers, chunks=(4, 4), top=15, uses=USES)
        ground.write(tunnel)
        ground.accept()
        ground.build_applied()

        ground.stops(
            conduit("second", ((40, -10, 20), (40, -10, 44))), "which somebody built",
            name="second.ae")
        # The fourth station of the branch is past the junction, and station 16 is under the box.
        ground.stops(
            conduit("second", low["second"], "shafts = [16]"), "which somebody built",
            name="second.ae")
        write(ground, first=conduit("first", low["first"]),
              second=conduit("second", low["second"], "shafts = [40]"))
        ground.accept()
        cells = ground.plan(notices=("AE5007",))
        blocks = finished(ground, cells)
        passage = walk(blocks, over(low["first"][0]))
        assert over(low["second"][1]) in passage
        assert bare(cells, blocks, passage) == []
    print("passed a network under a covered tunnel that was built")


class Applied(Ground):
    """A site whose plans are applied, so that the Engine knows which element built each block."""

    def build_applied(self):
        event = run(self.ae, self.site, "plan", *self.inputs)[-1]
        findings = [one for one in event["findings"] if one["code"] != "AE5007"]
        assert event["event"] == "finished" and findings == [], event
        cells = {
            tuple(cell["at"]): cell.get("to", AIR)
            for cell in planned_cells(self.site / event["path"])
            if cell["kind"] in ("write", "clear")}
        if cells:
            apply(self, event["plan_id"])
            self.inputs = with_hand_built(self.site, self.inputs, cells)
        return cells

    def settle(self, further=False):
        """Solve and build what is stale, after which one more run has nothing to change. What the
        first solves said is kept in `said`, and what the solves after the build said in
        `said_next`. With `further` there is one run more between the two, and each block that it
        writes is the one that stood there at the start."""
        self.said = self.accept()
        built = self.build_applied()
        if further:
            self.accept()
            given = self.build_applied()
            assert given and all(
                to == self.start.get(at, AIR) for at, to in given.items()), ("further", given)
        self.said_next = self.accept()
        again = self.build_applied()
        assert again == {}, ("still changing", len(again), sorted(again)[:8])
        assert self.accept() == {}
        return built


def a_pair_parted_under_an_earthwork(main, branch, ae_runtime, target):
    """An earthwork fits both of a joined pair. One moves away and back, and each claim on a cell
    that the other had cut names the ground that was there, so the earthwork goes on. A third then
    joins one of them that is built."""
    ways = (((32, FLOOR, 26), SECOND[1]), SECOND, ((40, FLOOR, 16), (40, FLOOR, 56)), SECOND)

    def designs(path):
        return {main: conduit(main, FIRST), branch: conduit(branch, path)}

    def graded(*fits):
        return earthwork(low=(0, -40, 0), high=(63, 30, 63), fits=fits)

    with private_site(target) as directory:
        ground = Applied(
            ae_runtime, directory, open_field, chunks=(4, 4), top=40, uses=USES)
        write(ground, **designs(SECOND), grade=graded(main, branch))
        ground.settle()
        for path in ways:
            write(ground, **{branch: conduit(branch, path)})
            ground.settle()
            blocks = finished(ground, {})
            joined = over(path[1]) in walk(blocks, over(FIRST[0]))
            assert joined == (path[0][2] <= FIRST[0][2]), (path, joined)

        # A conduit that joins one that is built has no record of its own to go by yet.
        late = ((16, FLOOR, 4), (16, FLOOR, 16))
        write(ground, late=conduit("late", late), grade=graded(main, branch, "late"))
        ground.settle()
        assert over(late[0]) in walk(finished(ground, {}), over(FIRST[0]))
    print("parted and joined again under an earthwork, with", main, "as the main")


def one_laid_where_another_moved_away(gone, new, ae_runtime, target):
    """A conduit that was never solved crosses air that another left in the same change. It cannot
    read what stood there, and an earthwork that fits both still gets its claims to agree. In the
    other's own place it runs through a void until the move is built."""
    old = ((8, FLOOR, 16), (56, FLOOR, 16))
    away = ((8, FLOOR, 40), (56, FLOOR, 40))
    across = ((32, FLOOR, 4), (32, FLOOR, 28))

    def change(ground, **paths):
        write(ground, **{name: conduit(name, path) for name, path in paths.items()},
              grade=earthwork(low=(0, -40, 0), high=(63, 30, 63), fits=tuple(paths)))

    def walked(ground, path):
        return over(path[1]) in walk(finished(ground, {}), over(path[0]))

    for path in (across, old):
        with private_site(target) as directory:
            ground = Applied(
                ae_runtime, directory, open_field, chunks=(4, 4), top=40, uses=USES)
            change(ground, **{gone: old})
            ground.settle()
            if path == old:
                change(ground, **{gone: away, new: old})
                ground.stops(conduit(new, old), "runs through a void", name=new + ".ae")
                (assembly(ground.site) / (new + ".ae")).unlink()
                change(ground, **{gone: away})
                ground.settle()
            change(ground, **{gone: away, new: path})
            ground.settle()
            assert walked(ground, path) and walked(ground, away), path
    print("laid", new, "where", gone, "had moved away, under an earthwork")


def a_network_built_and_moved(main, branch, ae_runtime, target):
    """The sewers are built, one conduit moves away and back, and then one is deleted. The names
    say which of the two owns the blocks that both would take."""
    apart = ((32, FLOOR, 24), SECOND[1])

    def designs(start):
        return {
            main: conduit(main, FIRST, "shafts = [0]"),
            branch: conduit(branch, (start, SECOND[1])),
            "third": conduit("third", THIRD, "shafts = [0]"),
        }

    with private_site(target) as directory:
        ground = Applied(
            ae_runtime, directory, terrain.sewers, chunks=(4, 4), top=15, uses=USES)
        write(ground, **designs(SECOND[0]))
        ground.settle()
        joined = ground.now()
        assert over(SECOND[1]) in walk(finished(ground, {}), over(FIRST[0]))

        write(ground, **designs(apart[0]))
        ground.settle()
        blocks = finished(ground, {})
        assert not walk(blocks, over(FIRST[0])) & walk(blocks, over(apart[1]))
        with private_site(target) as other:
            alone = site(ae_runtime, other)
            write(alone, **designs(apart[0]))
            alone.accept()
            alone.build()
            left = differences(alone.now(), ground.now())
            assert left == [], ("as if built apart", len(left), left[:12])

        write(ground, **designs(SECOND[0]))
        ground.settle()
        left = differences(joined, ground.now())
        assert left == [], ("moved back", len(left), left[:12])

        # The one whose name comes first built the blocks of the junction.
        gone, stays = sorted((main, branch))
        drop(ground, gone)
        ground.stops(
            designs(SECOND[0])[stays], "which somebody built", "take the blocks away",
            name=stays + ".ae")
    print("built, moved, moved back and deleted a network with", main, "over", branch)


def a_wide_shaft(width, size, ae_runtime, target):
    """A shaft against one wall reaches past the other, and is closed underneath there."""
    wide = kind(
        "wide", f"clear_width = {width}", "clear_height = 3", f"shaft_size = {size}",
        "ladder = rungs", LAYERS)
    with private_site(target) as directory:
        ground = site(ae_runtime, directory)
        write(ground, first=wide + conduit("first", FIRST, "type = wide", "shafts = [24]"))
        ground.accept()
        cells = ground.plan()
        blocks = finished(ground, cells)
        passage = walk(blocks, over(FIRST[0]))
        assert over(FIRST[1]) in passage, len(passage)
        assert bare(cells, blocks, passage) == []
        assert len(ladders(ground, cells)) == 1
        ground.build()
        ground.accept()
        assert ground.build(notices=("AE5007",)) == {}
    print("closed a shaft", size, "wide over a passage", width, "wide")


def a_shaft_beside_a_built_junction(main, branch, ae_runtime, target):
    """A branch with a shaft two stations from a main that is built solves again, although a rung
    stands where the main's lining was."""
    line = ((8, FLOOR, 16), (50, FLOOR, 16))
    off = ((30, FLOOR, 16), (30, FLOOR, 48))
    with private_site(target) as directory:
        ground = Applied(
            ae_runtime, directory, terrain.sewers, chunks=(4, 4), top=15, uses=USES)
        write(ground, **{main: conduit(main, line)})
        ground.settle()
        write(ground, **{branch: conduit(branch, off, "shafts = [2]")})
        ground.settle()
        blocks = finished(ground, {})
        assert over(off[1]) in walk(blocks, over(line[0]))
        assert blocks((29, FLOOR + 1, 18)) == "minecraft:ladder", blocks((29, FLOOR + 1, 18))
    print("solved a shaft of", branch, "beside its junction with", main)


def a_joined_conduit_taken_out(main, branch, ae_runtime, target):
    """A joined conduit with a shaft is taken out. What stays closes where the two met and every
    cell gets back what stood there, though not the cells of the junction once that goes too."""
    def one(*more):
        return conduit(main, FIRST, "shafts = [0]", *more)

    def two(*more):
        return conduit(branch, SECOND, "shafts = [24]", *more)

    with private_site(target) as directory:
        ground = Applied(
            ae_runtime, directory, terrain.sewers, chunks=(4, 4), top=15, uses=USES)
        write(ground, **{main: one()})
        ground.settle()
        alone = ground.now()
        write(ground, **{branch: two()})
        ground.settle()
        assert over(SECOND[1]) in walk(finished(ground, {}), over(FIRST[0]))
        junction = changed(ground.start, alone) & changed(alone, ground.now())

        write(ground, **{branch: two("remove = yes")})
        ground.settle()
        assert "9 blocks near" in ground.said[main], ground.said
        given_back(ground.start, alone, ground.now())

        # Not strict: what closed the junction has no record of what stood there first, and took
        # the air that it found for it, as the solve said above (see given_back).
        write(ground, **{main: one("remove = yes")})
        ground.settle()
        given_back(ground.start, ground.start, ground.now(), junction, 9)
    print("took out", branch, "from its junction with", main, "and then", main)


def changed(one, other):
    """The positions at which two worlds differ."""
    return {at for at, _, _ in differences(one, other)}


def given_back(start, meant, found, junction=frozenset(), most=0):
    """The world `found` is `meant`, with all the ground given back.

    A junction that was built and then changed does not give back all of it yet. A conduit that
    closes a cell there, or lets one go, has no record of what stood in it before the design built,
    and the Engine has no query yet that tells it. A case where that happens passes the cells that
    the conduits took there as `junction`, and as `most` the count that it leaves. Those cells may
    differ, and only where natural ground stood at the start, so that nothing anybody placed is
    changed. Without the two the comparison is strict.
    """
    left = differences(meant, found)
    cells = {at for at, _, _ in left}
    assert len(left) <= most, ("ground that did not come back", len(left), most, left[:12])
    assert cells <= junction, ("changed away from the junction", sorted(cells - junction)[:12])
    placed = sorted(at for at in cells if start.get(at, AIR)["block"] not in BARE)
    assert not placed, ("changed where no natural ground stood", len(placed), placed[:12])


def straight(start, end):
    """A line at FLOOR between two places in the plan."""
    return ((start[0], FLOOR, start[1]), (end[0], FLOOR, end[1]))


# Where the cases on an open field lay a conduit, and where they send one to be out of the way.
MAIN = straight((8, 16), (50, 16))
JOINING = straight((30, 16), (30, 50))
PARTED = straight((30, 26), (30, 50))
STRETCH = straight((30, 16), (30, 40))
FAR = straight((44, 20), (44, 50))
SOUTH = straight((8, 48), (24, 48))
SOUTHMOST = straight((8, 58), (24, 58))
ASIDE = straight((8, 6), (24, 6))


def on_a_field(runtime, directory):
    return Applied(runtime, directory, open_field, chunks=(4, 4), top=40, uses=USES)


def lay(ground, fits, **paths):
    """Writes the conduits, and where `fits` an earthwork that fits every one laid so far."""
    write(ground, **{name: conduit(name, path) for name, path in paths.items()})
    if fits:
        names = sorted(
            file.stem for file in assembly(ground.site).glob("*.ae")
            if file.is_file() and file.stem not in ("assembly", "grade", "tunnel"))
        write(ground, grade=earthwork(low=(0, -40, 0), high=(63, 30, 63), fits=tuple(names)))


def as_if_new(runtime, target, fits, **paths):
    """The world of a field where the conduits were only ever where `paths` has them."""
    with private_site(target) as directory:
        ground = on_a_field(runtime, directory)
        lay(ground, fits, **paths)
        ground.settle()
        return ground.now()


def a_conduit_going_on(start, one, two, ae_runtime, target):
    """A sewer under an earthwork is built, and later another goes on from its end. Nothing was
    taken from anybody, so no solve says that ground stays."""
    old = straight((8, 16), (28, 16))
    with private_site(target) as directory:
        ground = on_a_field(ae_runtime, directory)
        lay(ground, True, **{one: old})
        ground.settle()
        lay(ground, True, **{one: old, two: straight((start, 16), (50, 16))})
        ground.settle()
        assert not any("another conduit was" in said for said in ground.said.values()), ground.said
    print("built", two, "on from the end of", one, "at", start)


def laid_where_one_left(where, path, fits, most, ae_runtime, target):
    """A new conduit takes part of the place of one that moves away in the same change, and later
    both move off."""
    with private_site(target) as directory:
        ground = on_a_field(ae_runtime, directory)
        lay(ground, fits, b=STRETCH)
        ground.settle()
        first = changed(ground.start, ground.now())
        lay(ground, fits, b=FAR, c=path)
        ground.settle()
        # On part of the old place the solve can't tell of any cell, and says nothing. Elsewhere
        # the solve after the build tells of the cells that the new conduit took over.
        if where != "on part":
            assert "where another conduit was" in ground.said_next["c"], ground.said_next
        place = first & changed(ground.start, ground.now())
        lay(ground, fits, b=SOUTH, c=SOUTHMOST)
        # Two runs: where the new conduit closed the old place, the first lets its claim go and
        # leaves the air that it found, and the second puts the ground of the older claim back.
        ground.settle(further=True)
        # Not strict: the new conduit closes and clears cells of the old place whose first block
        # only the one that left recorded, and not for all of them (see given_back).
        alone = as_if_new(ae_runtime, target, fits, b=SOUTH, c=SOUTHMOST)
        given_back(ground.start, alone, ground.now(), place, most)
    print("laid a conduit", where, "of one that left, earthwork" if fits else "of one that left")


def joined_and_left(main, branch, fits, ae_runtime, target):
    """A main is built, a branch joins it, moves away, and then the main moves too."""
    with private_site(target) as directory:
        ground = on_a_field(ae_runtime, directory)
        lay(ground, fits, **{main: MAIN})
        ground.settle()
        alone = ground.now()
        lay(ground, fits, **{main: MAIN, branch: JOINING})
        ground.settle()
        junction = changed(ground.start, alone) & changed(alone, ground.now())
        lay(ground, fits, **{main: MAIN, branch: PARTED})
        ground.settle()
        assert "9 blocks near 30, -11, 18" in ground.said[main], ground.said
        lay(ground, fits, **{main: ASIDE, branch: PARTED})
        ground.settle()
        # Not strict: the main closed the junction without a record of what stood there first, and
        # gives back the air that it found (see given_back).
        meant = as_if_new(ae_runtime, target, fits, **{main: ASIDE, branch: PARTED})
        given_back(ground.start, meant, ground.now(), junction, 9)
    print("joined", branch, "to", main, "and parted them, earthwork" if fits else "and parted them")


def a_shaft_taken_away(main, branch, ae_runtime, target):
    """A branch has a shaft two stations from a built main, and then does without it. With the
    main's name first it is solved first, while the ladder still stands over it."""
    with private_site(target) as directory:
        ground = on_a_field(ae_runtime, directory)
        lay(ground, False, **{main: MAIN})
        ground.settle()
        write(ground, **{branch: conduit(branch, JOINING, "shafts = [2]")})
        ground.settle()
        write(ground, **{branch: conduit(branch, JOINING)})
        ground.settle()
        meant = as_if_new(ae_runtime, target, False, **{main: MAIN, branch: JOINING})
        given_back(ground.start, meant, ground.now())
    print("took the shaft of", branch, "away beside", main)


def one_that_carries_a_road(method, ae_runtime, target):
    """A conduit along a road under the ground holds the road's deck up, so the plan does not say
    that nothing carries it. The deck is the floor of a passage that is lined all round."""
    road = ('road road {\n  line = [[4, -42, 24], [59, -42, 24]]\n  width = 5\n'
            '  kit = "kits/road.aekit"\n}\n')
    wide = kind("wide", "clear_width = 5", "clear_height = 5", f"method = {method}",
                "min_cover = 2", LAYERS)
    with private_site(target) as directory:
        ground = Applied(ae_runtime, directory, flat, uses=ROADS)
        ground.write(road, "road.ae")
        ground.write(wide, "types.ae")
        ground.write("conduit first {\n  carries = road\n  type = wide\n}\n", "first.ae")
        ground.write(earthwork(fits=("first", "road")), "grade.ae")
        ground.settle()
        now = ground.now()
        for x in range(4, 60):
            for z in range(22, 27):
                assert now[x, -42, z]["block"] not in BARE, ("no deck", x, z)
                column = {now.get((x, y, z), AIR)["block"] for y in range(-41, -36)}
                assert column == {"minecraft:air"}, ("not clear", x, z, column)
        passage = {(x, y, z) for x in range(4, 60) for y in range(-41, -36) for z in range(22, 27)}
        around = {at for inside in passage for at in sides(inside)} - passage
        open_at = {at for at in around if now.get(at, AIR)["block"] in BARE | PASSABLE}
        assert open_at == set(), sorted(open_at)[:8]
    print(f"carried a road through a {method} conduit")


def the_gate_case_of_a_sewer_network(ae_runtime, target):
    """The gate case `sewer-network`, planned and settled: it stays in its box, every element has
    a cell, the branch is joined to the main and the others are not, and once built nothing
    changes."""
    gate = CASES["sewer-network"]
    with private_site(target) as directory:
        ground = Applied(
            ae_runtime, directory, sewer_ground, chunks=(6, 6), top=31, uses=USES)
        for design in gate.designs:
            add_design(ground.site, design)
        assert sorted(ground.accept()) == ["branch", "drain", "main", "under"]
        event = run(ground.ae, ground.site, "plan", *ground.inputs)[-1]
        assert event["event"] == "finished", event
        plan = ground.site / event["path"]
        manifest = json.loads((plan / "manifest.json").read_bytes())
        cells = ground.plan()
        check_plan(gate, Plan(
            event["plan_id"], planned_cells(plan), {}, planned_elements(ground.site, manifest)))

        blocks = finished(ground, cells)
        paths = {
            "main": ((20, -13, 28), (68, -13, 28)),
            "branch": ((44, -13, 28), (44, -13, 52)),
            "under": ((56, -21, 18), (56, -21, 52)),
            "drain": ((20, -8, 68), (64, -13, 68)),
        }
        sewers = walk(blocks, over(paths["main"][0]))
        assert over(paths["main"][1]) in sewers and over(paths["branch"][1]) in sewers
        for name in ("under", "drain"):
            apart = walk(blocks, over(paths[name][0]))
            assert over(paths[name][1]) in apart and not apart & sewers, name
        hatches = [at for at in cells if blocks(at) == "minecraft:spruce_trapdoor"]
        assert len(hatches) == 7, sorted(hatches)
        ground.settle()
    print("planned and settled the gate case of the sewer network")


def a_drain_taken_out_beside_a_shaft(position, ae_runtime, target):
    """The earlier name owns blocks in the shaft of a deeper main, well above its passage."""
    designs = BESIDE_A_SHAFT["a drain beside the shaft of a deeper main"]
    drain, members = designs["second"]
    main, shafts = designs["first"]
    with private_site(target) as directory:
        ground = Applied(
            ae_runtime, directory, terrain.sewers, chunks=(4, 4), top=15, uses=USES)
        if position == "redirected":
            # The branch takes the first wall, so the shaft stands on the other side.
            drain = ((8, FLOOR, 13), (56, FLOOR, 13))
            write(ground, c=conduit("c", ((32, UNDER, 16), (32, UNDER, 56))))
        write(ground, a=conduit("a", drain, *members), b=conduit("b", main, *shafts))
        ground.settle()
        write(ground, a=conduit("a", drain, *members, "remove = yes"))
        ground.settle()
        for told in (ground.said["a"], ground.said_next["a"]):
            assert "Keep a with remove = yes" in told and "while b stands" in told, told
            assert "can be deleted" not in told, told


def a_conduit_taken_out_near_others(kind, ae_runtime, target):
    """The branch owns part of the main when both are built together, even after parting. Its
    take-out must name just that dependency, on the first solve and after the plan is applied.
    """
    with private_site(target) as directory:
        ground = on_a_field(ae_runtime, directory)
        path = PARTED if kind == "unrelated" else JOINING
        lay(ground, False, main=MAIN, distant=SOUTH, branch=path)
        ground.settle()
        if kind == "parted":
            path = PARTED
            lay(ground, False, branch=path)
            ground.settle()

        write(ground, branch=conduit("branch", path, "remove = yes"))
        ground.settle()
        for told in (ground.said["branch"], ground.said_next["branch"]):
            if kind == "unrelated":
                assert "the element can be deleted" in told, told
            else:
                assert "Keep branch with remove = yes" in told and "while main stands" in told, told
                assert "can be deleted" not in told and "distant" not in told, told
        if kind == "unrelated":
            drop(ground, "branch")
            ground.settle()
            return

        # The take-out can still run alone, even where the other conduit cannot be laid.
        write(ground, main=conduit("main", MAIN, "shafts = [200]"))
        result = run(ground.ae, directory, "solve", "branch", "--component",
                     "urban_infrastructure", "--solver", "conduit", *ground.inputs)[-1]["result"]
        assert result["outcome"] == "done", result
        assert "while main stands" in result["report"]["summary"], result
        write(ground, main=conduit("main", MAIN, "remove = yes"))
        # A further plan puts the ground back where the old junction was.
        ground.settle(further=True)
        for name in ("branch", "main"):
            assert "the element can be deleted" in ground.said[name], ground.said
            assert "the element can be deleted" in ground.said_next[name], ground.said_next
        drop(ground, "branch")
        drop(ground, "main")
        ground.settle()


CONDUIT_CHECKS = (
    *(functools.partial(a_drain_taken_out_beside_a_shaft, position)
      for position in ("first", "redirected")),
    *(functools.partial(a_conduit_taken_out_near_others, kind)
      for kind in ("joined", "parted", "unrelated")),
    the_gate_case_of_a_sewer_network,
    functools.partial(a_conduit_going_on, 29, "a", "b"),
    functools.partial(a_conduit_going_on, 29, "b", "a"),
    functools.partial(a_conduit_going_on, 28, "a", "b"),
    functools.partial(laid_where_one_left, "on part", straight((30, 28), (30, 40)), True, 5),
    functools.partial(laid_where_one_left, "beside", straight((31, 24), (31, 40)), True, 55),
    functools.partial(laid_where_one_left, "beside", straight((31, 24), (31, 40)), False, 55),
    functools.partial(laid_where_one_left, "across", straight((20, 36), (44, 36)), True, 18),
    functools.partial(laid_where_one_left, "across", straight((20, 36), (44, 36)), False, 18),
    functools.partial(joined_and_left, "a", "b", True),
    functools.partial(joined_and_left, "b", "a", True),
    functools.partial(joined_and_left, "a", "b", False),
    functools.partial(a_shaft_taken_away, "a", "b"),
    functools.partial(a_joined_conduit_taken_out, "first", "second"),
    functools.partial(a_joined_conduit_taken_out, "second", "first"),
    sewer_network,
    a_conduit_moved_away,
    functools.partial(a_network_built_and_moved, "first", "second"),
    functools.partial(a_network_built_and_moved, "second", "first"),
    functools.partial(a_pair_parted_under_an_earthwork, "first", "second"),
    functools.partial(a_pair_parted_under_an_earthwork, "second", "first"),
    functools.partial(one_laid_where_another_moved_away, "a", "m"),
    functools.partial(one_laid_where_another_moved_away, "b", "a"),
    functools.partial(a_shaft_beside_a_built_junction, "first", "second"),
    functools.partial(a_shaft_beside_a_built_junction, "second", "first"),
    functools.partial(a_wide_shaft, "3", "5"),
    functools.partial(a_wide_shaft, "1", "3"),
    stops_of_a_design,
    stops_of_members,
    a_long_cave_stops,
    a_shaft_under_a_tree,
    *(functools.partial(an_end_in_the_open, what) for what in OUT_OF),
    under_a_covered_tunnel,
    *(functools.partial(one_that_carries_a_road, method) for method in ("bored", "covered")),
    a_crossing_with_ground_between,
    cover_of_an_open_end,
    *(functools.partial(a_network_with_a_shaft, beside) for beside in BESIDE_A_SHAFT),
    *(functools.partial(something_in_the_way, what) for what in IN_THE_WAY),
    *(functools.partial(a_junction_of_another_shape, shape) for shape in SHAPES),
    *(functools.partial(a_shaft_that_cannot_come_up, what) for what in OVER_A_SHAFT),
)
