"""Checks of a bridge over a road with a wall on its edge. The bridge reads the road's blocks from
its solved file, so a support is placed as it would be once the road stands."""

import fixture_apply
from fixture_ae import solve_stale
from fixture_beside import Built
from fixture_bridge import own
from fixture_capture import AIR
from fixture_fixtures import STREET_KIT, STREET_Y, flat
from fixture_publication import private_site

# The road runs across the bridge far enough from its ends for a pier on each side of the road.
COLUMN = 19
WALLS = (16, 17, 21, 22)


def road(street="raised"):
    """A road with walks on both sides. Raised walks are walls one block over the surface."""
    return (
        f"road road {{\n  line = [[{COLUMN}, {STREET_Y}, 3], [{COLUMN}, {STREET_Y}, 28]]\n"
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
    (site / "data/kits/street.aekit").write_text(STREET_KIT)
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


def a_pier_beside_a_wall_off_a_roads_width(runtime, target):
    """A wall beside the roadway, not on it, where a pier is wanted."""
    with private_site(target) as site:
        built = site_of(runtime, site)
        built.write("road.ae", road("walled"))
        built.write("bridge.ae", over("arch", 16, "crosses = [road]", first=6))
        summaries = built.build()
        assert "road is in the way" in summaries["arch"], summaries
        assert "named in crosses" not in summaries["arch"], summaries
        assert any(at[0] == 15 and at[1] == STREET_Y + 1 for at in built.standing())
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
        for file in (site / "road.ae", *(site / "data/solved").glob("road.*")):
            file.unlink()
        del built.files["road"]
        assert not walls(built), walls(built)
        built.write("bridge.ae", ALONE)
        summary = built.build()["arch"]
        assert "stands at station" not in summary, summary
        again(built)


CROSSED_CHECKS = (
    a_pier_beside_a_wall_on_a_road,
    a_pier_beside_a_wall_off_a_roads_width,
    a_block_over_a_wall_is_not_the_roads,
    a_pier_beside_water_that_a_road_holds,
    a_bridge_through_a_screen_on_a_road,
    bridges_beside_one_that_crosses_a_walled_road,
    a_crossed_road_that_changes,
    a_crossed_road_that_is_taken_out,
)
