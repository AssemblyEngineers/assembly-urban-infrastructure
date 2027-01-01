"""Checks of a structure over or under a road with blocks beside its surface. The structure reads
the road's blocks from its solved file, so that it solves before the road is built as it does
afterwards."""

import functools

import fixture_apply
from fixture_ae import run, solve_stale
from fixture_beside import Built
from fixture_bridge import own
from fixture_capture import AIR, planned_cells
from fixture_fixtures import STREET_KIT, STREET_Y, flat
from fixture_publication import private_site
from fixture_world import assembly

# The road runs across the bridge far enough from its ends for a pier on each side of the road.
COLUMN = 19
WALLS = (16, 17, 21, 22)


def road(street="raised", y=STREET_Y):
    """A road with walks on both sides. Raised walks are walls one block over the surface."""
    return (
        f"road road {{\n  line = [[{COLUMN}, {y}, 3], [{COLUMN}, {y}, 28]]\n"
        f'  radius = []\n  width = 7\n  kit = "kits/street.aekit"\n  street = {street}\n}}\n'
    )


def over(name, z, *members, first=7):
    return own(name, z, "span = 8", *members, first=first, last=first + 24, height=STREET_Y + 9)


OVER = over("arch", 16, "crosses = [road]")
ALONE = over("arch", 16)
# One on each side, whose decks share an edge with the arch's.
SIDES = "".join(over(name, z, "crosses = [road]", "beside = [arch]") for name, z in
                (("north", 11), ("south", 21)))


def site_of(runtime, site, ground=flat):
    built = Built(runtime, site, chunks=(3, 2), ground=ground)
    (assembly(site) / "data/kits/street.aekit").write_text(STREET_KIT)
    return built


def walls(built):
    """The blocks of the road's walls that stand in the world."""
    return sorted(
        at
        for at, block in built.standing().items()
        if at[0] in WALLS and at[1] == STREET_Y + 1 and block != AIR
    )


def again(built):
    """Solving all again and building the plan writes nothing. A road is solved again here once a
    bridge has a footing under it, and with it the bridges that read its files."""
    before = summaries_of(built)
    assert summaries_of(built) == before, before
    built.settle()


def summaries_of(built):
    """Solve what is pending and then every bridge by name, accept both and give the summaries of
    the bridges."""
    world = built.world()
    for name, result in solve_stale(built.ae, built.site, world).items():
        built.accept(name, result)
    return {
        name: built.accept(name, built.solve(name, world))
        for name, (kind, _) in built.files.items()
        if kind == "bridge"
    }


def under_the_walls(built):
    """The columns of walls under which a support has blocks."""
    columns = {(x, z) for x, _, z in walls(built)}
    return sorted({x for x, y, z in built.standing() if y < STREET_Y and (x, z) in columns})


def a_pier_beside_a_wall_on_a_road(runtime, target):
    with private_site(target) as site:
        together = site_of(runtime, site)
        together.write("road.ae", road())
        together.write("bridge.ae", OVER)
        summaries = together.build()
        # A support on each side stands partly under a wall, where it would be rejected if the
        # bridge learned of the wall only once it stood.
        under = under_the_walls(together)
        assert {16, 17} & set(under) and {21, 22} & set(under), under
        assert "road is in the way" in summaries["arch"], summaries
        assert "named in crosses" not in summaries["arch"], summaries
        assert summaries_of(together)["arch"] == summaries["arch"]
        again(together)
        stands = together.standing()

    for road_first in (True, False):
        with private_site(target) as site:
            built = site_of(runtime, site)
            if road_first:
                built.write("road.ae", road())
            else:
                built.write("bridge.ae", ALONE)
            built.build()
            if not road_first:
                built.write("road.ae", road())
            built.write("bridge.ae", OVER)
            assert built.build()["arch"] == summaries["arch"], road_first
            assert built.standing() == stands, road_first
            again(built)


def a_pier_beside_a_wall_off_a_roads_width(block, runtime, target):
    """A wall beside the roadway, not on it, where a pier is wanted. A wall of a block that the
    ground has too is the road's as much as any other."""
    with private_site(target) as site:
        built = site_of(runtime, site)
        (assembly(site) / "data/kits/street.aekit").write_text(
            STREET_KIT.replace("minecraft:smooth_stone", block)
        )
        built.write("road.ae", road("walled"))
        built.write("bridge.ae", over("arch", 16, "crosses = [road]", first=6))
        summaries = built.build()
        assert "road is in the way" in summaries["arch"], summaries
        assert "named in crosses" not in summaries["arch"], summaries
        assert any(at[0] == 15 and at[1] == STREET_Y + 1 for at in built.standing())
        assert summaries_of(built)["arch"] == summaries["arch"]
        again(built)


def a_pier_does_not_stand_on_a_stone_wall_over_rock(runtime, target):
    """Over rock, a stone wall is as deep as a footing asks of ground. It is the road's all the
    same, so the pier wanted over it takes another place."""

    def rock(x, y, z):
        return "stone" if y <= STREET_Y else "air"

    with private_site(target) as site:
        built = site_of(runtime, site, rock)
        (assembly(site) / "data/kits/street.aekit").write_text(
            STREET_KIT.replace("minecraft:smooth_stone", "minecraft:stone")
        )
        built.write("road.ae", road("walled"))
        built.write("bridge.ae", over("arch", 16, "crosses = [road]", first=6))
        summaries = built.build()
        assert "road is in the way" in summaries["arch"], summaries
        stands = built.standing()
        for x in (15, 23):
            assert stands[x, STREET_Y + 1, 16]["block"] == "minecraft:stone", x
            over_it = stands.get((x, STREET_Y + 2, 16))
            assert over_it is None or over_it["block"] == AIR, (x, over_it)
        assert summaries_of(built)["arch"] == summaries["arch"]
        again(built)


def a_block_over_a_wall_is_not_the_roads(runtime, target):
    """A road's blocks off its width name their own cells, not the columns they stand in."""
    # Over the wall and under the deck.
    other = (15, STREET_Y + 4, 16)

    def ground(x, y, z):
        return "bricks" if (x, y, z) == other else flat(x, y, z)

    with private_site(target) as site:
        built = site_of(runtime, site, ground)
        built.write("road.ae", road("walled"))
        built.accept("road", solve_stale(built.ae, built.site, built.world())["road"])
        built.write("bridge.ae", OVER)
        found = built.solve("arch", built.world(), expect=1)["report"]["summary"]
        assert "crosses" in found, found


def a_pier_beside_water_that_a_road_holds(runtime, target):
    """The road's water is in the way of a pier before the road is built as it is afterwards."""
    with private_site(target) as site:
        built = site_of(runtime, site)
        built.write("road.ae", road("moated"))
        built.write("bridge.ae", over("arch", 16, "crosses = [road]", first=6))
        summaries = built.build()
        assert "stands at station" in summaries["arch"], summaries
        water = built.standing()[15, STREET_Y, 16]["block"]
        assert water == "minecraft:water", water
        assert summaries_of(built)["arch"] == summaries["arch"]
        again(built)


def a_bridge_through_a_screen_on_a_road(runtime, target):
    """The screens of a road stand higher than the roadway's clear height, in the bridge's deck."""
    with private_site(target) as site:
        built = site_of(runtime, site)
        built.write("road.ae", road("screened"))
        built.accept("road", solve_stale(built.ae, built.site, built.world())["road"])
        built.write("bridge.ae", OVER)
        found = built.solve("arch", built.world(), expect=1)["report"]["summary"]
        assert "stand in the way of road" in found, found
        assert "named in crosses" not in found, found


def bridges_beside_one_that_crosses_a_walled_road(runtime, target):
    with private_site(target) as site:
        built = site_of(runtime, site)
        built.write("road.ae", road())
        built.write("bridge.ae", OVER, SIDES)
        summaries = built.build()
        standing = built.standing()
        assert summaries_of(built) == {name: summaries[name] for name in ("arch", "north", "south")}
        again(built)
        assert built.standing() == standing


def a_crossed_road_that_changes(runtime, target):
    with private_site(target) as site:
        built = site_of(runtime, site)
        built.write("road.ae", road())
        built.write("bridge.ae", OVER)
        world = built.world()
        for name, result in solve_stale(built.ae, built.site, world).items():
            built.accept(name, result)

        # Changed before it is built, the road solves the bridge again with the blocks it has now.
        built.write("road.ae", road("yes"))
        world = built.world()
        results = solve_stale(built.ae, built.site, world)
        assert "arch" in results, sorted(results)
        for name, result in results.items():
            built.accept(name, result)
        built.build()
        assert not walls(built), walls(built)
        again(built)


def a_crossed_road_that_is_taken_out(runtime, target):
    """The road leaves the world and the design while the bridge stands, and the bridge stops
    naming it. The bridge that kept clear of its walls is solved again."""
    with private_site(target) as site:
        built = site_of(runtime, site)
        built.write("road.ae", road())
        built.build()
        built.write("bridge.ae", OVER)
        built.build()

        cells = fixture_apply.rollback(built.case(built.world()), built.receipts[0])
        built.placed |= {tuple(cell["at"]): cell["write"] for cell in cells}
        for file in (assembly(site) / "road.ae", *(assembly(site) / "data/solved").glob("road.*")):
            file.unlink()
        del built.files["road"]
        assert not walls(built), walls(built)
        built.write("bridge.ae", ALONE)
        summary = built.build()["arch"]
        assert "stands at station" not in summary, summary
        again(built)


def crossing(kind, y, *members, a=2, b=40):
    """A structure called low that runs under the road."""
    lines = "".join(f"  {one}\n" for one in members)
    return (
        f"{kind} low {{\n  path = [[{a}, {y}, 16], [{b}, {y}, 16]]\n  crosses = [road]\n{lines}}}\n"
    )


def drain(station):
    return crossing("conduit", STREET_Y - 10, f"shafts = [{station}]")


TUNNEL = crossing(
    "tunnel",
    STREET_Y - 12,
    "clear_width = 5",
    "type = std_covered",
    "min_cover = 2",
    a=6,
    b=36,
)
CULVERT = crossing("culvert", STREET_Y - 5, a=10, b=28)
# So near the deck that the water beside it is within reach of the channel.
SHALLOW = crossing("culvert", STREET_Y - 4, a=10, b=28)


def banks_at(level, x, y, z):
    """Flat ground with water up to a level on each side of the road for a culvert to join."""
    if 15 <= z <= 17 and y > level - 3 and not 13 <= x <= 25:
        return "water" if y <= level else "air"
    return flat(x, y, z)


banks = functools.partial(banks_at, STREET_Y - 6)


def declare(built, text):
    (assembly(built.site) / "low.ae").write_text(text)
    # A structure's solved files are taken as a bridge's are.
    built.files["low"] = ("bridge", "low.ae")


def solve_low(built, kind, expect=0):
    args = ("solve", "low", "--component", "urban_infrastructure", "--solver", kind)
    return run(built.ae, built.site, *args, *built.world(), expect=expect)[-1]["result"]


def a_structure_under_a_road(kind, text, street, ground, runtime, target):
    """Solved before the road is built, the structure stands as it does when the road came first."""
    found = None
    for road_first in (False, True):
        with private_site(target) as site:
            built = site_of(runtime, site, ground)
            built.write("road.ae", road(street))
            if road_first:
                built.build()
            declare(built, text)
            summary = built.build()["low"]
            assert found is None or (summary, built.standing()) == found, (road_first, summary)
            found = summary, built.standing()

            world = built.world()
            for name, result in solve_stale(built.ae, built.site, world).items():
                built.accept(name, result)
            assert built.accept("low", solve_low(built, kind)) == summary, road_first
            event = run(built.ae, site, "plan", *built.world())[-1]
            assert planned_cells(site / event["path"]) == [], event


def slot(x, y, z):
    """Flat ground with a slot one block wide where a road's wall stands."""
    if x == 15 and 15 <= z <= 17 and y > STREET_Y - 12:
        return "air"
    return flat(x, y, z)


def stops_alike(kind, text, street, ground, expected, runtime, target, wall=None):
    """A structure that the road's blocks leave no room for stops alike before and after they
    stand."""
    with private_site(target) as site:
        built = site_of(runtime, site, ground)
        if wall:
            (assembly(site) / "data/kits/street.aekit").write_text(
                STREET_KIT.replace("minecraft:smooth_stone", wall)
            )
        built.write("road.ae", road(street))

        def stops():
            declare(built, text)
            args = ("solve", "--stale", *built.world())
            return run(built.ae, site, *args, expect=1)[-1]["result"]["report"]["summary"]

        found = stops()
        assert expected in found, found
        (assembly(site) / "low.ae").unlink()
        del built.files["low"]
        built.build()
        assert stops() == found


def a_shaft_under_a_road_that_hangs_over_it(runtime, target):
    """A road's blocks above the headroom of a cover are neither in its way nor its ground."""
    with private_site(target) as site:
        built = site_of(runtime, site)
        (assembly(site) / "data/kits/street.aekit").write_text(
            STREET_KIT.replace("minecraft:smooth_stone", "minecraft:stone")
        )
        built.write("road.ae", road("walled", y=STREET_Y + 3))
        declare(built, drain(13))
        results = solve_stale(built.ae, built.site, built.world())
        assert results["low"]["outcome"] == "done", results["low"]["report"]["summary"]
        assert "Shafts: 1" in results["low"]["report"]["summary"], results["low"]


CROSSED_CHECKS = (
    a_pier_beside_a_wall_on_a_road,
    a_pier_does_not_stand_on_a_stone_wall_over_rock,
    *(functools.partial(a_pier_beside_a_wall_off_a_roads_width, block)
      for block in ("minecraft:smooth_stone", "minecraft:stone")),
    a_block_over_a_wall_is_not_the_roads,
    a_pier_beside_water_that_a_road_holds,
    a_bridge_through_a_screen_on_a_road,
    bridges_beside_one_that_crosses_a_walled_road,
    a_crossed_road_that_changes,
    a_crossed_road_that_is_taken_out,
    *(functools.partial(
          stops_alike, "conduit", drain(13), street, flat,
          f"would come up in the {block} of road at [15, ")
      for street, block in (("walled", "minecraft:smooth_stone"), ("moated", "minecraft:water"))),
    functools.partial(
        stops_alike, "conduit", drain(17), "walled", flat, "of road at [19, "),
    functools.partial(
        stops_alike, "culvert", SHALLOW, "moated",
        functools.partial(banks_at, STREET_Y - 4),
        "The bed under low changes by 2 blocks in one step"),
    # An end that comes out under a road's wall is under ground before the wall stands.
    functools.partial(
        stops_alike, "conduit", crossing("conduit", STREET_Y - 10, b=14), "walled", slot,
        "1 block of ground over its lining at station 12", wall="minecraft:stone"),
    a_shaft_under_a_road_that_hangs_over_it,
    functools.partial(a_structure_under_a_road, "conduit", drain(12), "moated", flat),
    *(functools.partial(a_structure_under_a_road, "tunnel", TUNNEL, street, flat)
      for street in ("walled", "moated")),
    *(functools.partial(a_structure_under_a_road, "culvert", CULVERT, street, banks)
      for street in ("walled", "screened", "moated")),
)
