"""Checks of a bridge whose footings lie in a shallow pool that water falls into.

A footing under a fall would let the water spread. The support moves off where that would wet dry
ground, the solve stops where no place is left, and nothing happens where the water has nowhere
new to go."""

from fixture_beside import Built, removed
from fixture_bridge import FLOOR, TOP, own
from fixture_publication import private_site

# The pool is one block deep, and a footing takes the place of its water.
POOL = FLOOR + 1
DESIGN = own("arch", 8, "type = std_piers", "in_water = yes")
# A corner of the footing that the first support has over an undisturbed pool.
CORNER = (10, 7)


def pool_at(x, y, z):
    top = TOP if x <= 3 or x >= 28 else FLOOR
    if y <= top:
        return "stone"
    return "water" if y == POOL else "air"


def falls(columns):
    """Water that falls into the pool from three blocks over it, in each of the columns."""
    return {
        (x, y, z): {"block": "minecraft:water", "properties": {"level": "0" if up == 3 else "8"}}
        for x, z in columns
        for up, y in enumerate(range(POOL + 1, POOL + 4), 1)
    }


def site_of(runtime, site, water):
    built = Built(runtime, site, chunks=(2, 2), ground=pool_at)
    built.write("bridge.ae", DESIGN)
    built.placed |= water
    return built


def footing(built):
    """The columns that the blocks of the built bridge take from the pool."""
    return {
        (x, z)
        for (x, y, z), block in built.placed.items()
        if y == POOL and block["block"] != "minecraft:water"
    }


def a_support_moves_off_a_fall(runtime, target):
    with private_site(target) as site:
        built = site_of(runtime, site, {})
        built.build()
        usual = footing(built)
        assert CORNER in usual, sorted(usual)
    with private_site(target) as site:
        built = site_of(runtime, site, falls((CORNER,)))
        built.build()
        moved = footing(built)
        assert moved and CORNER not in moved and moved != usual, sorted(moved)


def a_support_with_only_falls_to_stand_in_stops_the_solve(runtime, target):
    with private_site(target) as site:
        built = site_of(runtime, site, falls((x, CORNER[1]) for x in range(4, 28, 2)))
        result = built.solve("arch", built.world(), expect=1)
        assert result["outcome"] == "stopped", result
        summary = result["report"]["summary"]
        assert "a support would turn the water that falls at [" in summary, summary
        assert "Move the support or give the water a way." in summary, summary


def a_footing_under_a_wide_fall_builds_and_comes_out(runtime, target):
    """Water falls on the footings and on every cell around them, so it has no dry way to take."""
    water = falls((x, z) for x in range(4, 28) for z in range(6, 12))
    with private_site(target) as site:
        built = site_of(runtime, site, water)
        built.build()
        assert CORNER in footing(built), sorted(footing(built))
        built.write("bridge.ae", removed(DESIGN))
        built.build()
        left = {
            at: block
            for at, block in built.placed.items()
            if block["block"] != "minecraft:" + pool_at(*at)
        }
        assert left == water, sorted(left.keys() ^ water.keys())[:8]


FALL_CHECKS = (
    a_support_moves_off_a_fall,
    a_support_with_only_falls_to_stand_in_stops_the_solve,
    a_footing_under_a_wide_fall_builds_and_comes_out,
)
