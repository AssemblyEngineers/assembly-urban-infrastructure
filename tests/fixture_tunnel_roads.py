"""Covered tunnels close under a road, where the road's ground has to stay out of the clear space."""

import functools

from fixture_publication import private_site
from fixture_tunnels import EITHER_WAY, FILLED, ROADS, Ground, earthwork, tunnel

# The tunnel runs along x under a road that runs along z, and its clear space is seven high over the
# line and five wide.
ENDS = (14, 49)
TUNNEL_Z = 24
ROAD_X = 30
EARTH = {"minecraft:" + name for name in ("dirt", "grass_block", "stone")}


def road(deck, *members, ends=(2, 45)):
    lines = (
        f"line = [[{ROAD_X}, {deck}, {ends[0]}], [{ROAD_X}, {deck}, {ends[1]}]]", "width = 5",
        'kit = "kits/road.aekit"', *members)
    return "road road {\n" + "".join(f"  {line}\n" for line in lines) + "}\n"


def design(line, kind, least, z=TUNNEL_Z):
    path = ((ENDS[0], line, z), (ENDS[1], line, z))
    types = EITHER_WAY if kind == "either_way" else ""
    return types + tunnel(path, "crosses = [road]", f"min_cover = {least}", f"type = {kind}")


def flat(surface):
    def shape(land):
        land.ground(lambda x, z: surface, lambda x, z: surface - 4)

    return shape


def in_the_clear_space(ground, line, z=TUNNEL_Z):
    now = ground.now()
    return sorted(
        (x, y, at) for x in range(ENDS[0], ENDS[1] + 1) for at in range(z - 2, z + 3)
        for y in range(line + 1, line + 8) if (x, y, at) in now)


def settle(ground, label, line=None, z=TUNNEL_Z):
    """Build once. The clear space is then empty, and two more solves go through and plan
    nothing."""
    ground.accept()
    ground.build(notices=FILLED)
    if line is not None:
        inside = in_the_clear_space(ground, line, z)
        assert inside == [], (label, len(inside), inside[:8])
    for turn in ("second", "third"):
        ground.accept()
        again = ground.plan(notices=FILLED)
        assert again == {}, (label, turn, len(again), sorted(
            (at, ground.owners.get(at), before["block"], to["block"])
            for at, (before, to) in again.items())[:8])


# Each road over a covered tunnel: the surface of the ground, the road's deck, what else the road
# writes, the tunnel's line and the least ground over it.
UNDER = {
    # The road lies in the ground, with one block of it between road and roof.
    "level": (-30, -30, (), -41, 2),
    "level, three over": (-30, -30, (), -42, 3),
    # On two blocks of its own fill.
    "fill": (-32, -29, (), -40, 2),
    "fill, three over": (-31, -28, (), -40, 3),
    # On an embankment of six blocks.
    "embankment": (-32, -25, ("fill = 6",), -40, 2),
    "embankment, three over": (-32, -25, ("fill = 6",), -40, 3),
}


def under_a_road(name, kind, road_first, runtime, target):
    surface, deck, members, line, least = UNDER[name]
    order = "built first" if road_first else "solved together"
    label = f"{name}, {kind}, road {order}"
    with private_site(target) as site:
        ground = Ground(runtime, site, flat(surface), uses=ROADS)
        # An embankment this high needs as much room again before the edge of the earthwork.
        ends = (10, 37) if "fill = 6" in members else (2, 45)
        ground.write(road(deck, *members, ends=ends), "road.ae")
        if road_first:
            ground.write(earthwork(fits=("road",)), "grade.ae")
            settle(ground, label + ", the road alone")
        ground.write(design(line, kind, least))
        ground.write(earthwork(fits=("tube", "road")), "grade.ae")
        settle(ground, label, line)
    print("covered a tunnel under a road:", label)


# A bridge reads its columns to the bottom of the world, so over the middle of its span it reads the
# built tunnel, which is ground to it only where the site says so.
LINED = "settings earthworks {{ extra_natural = [{}] }}\n".format(", ".join(
    f'{{ block = "minecraft:{name}" }}'
    for name in ("cobblestone", "glowstone", "polished_andesite", "stone_bricks")))


def valley(x, z):
    """Ground directly under a road on Y -29 up to z = 10 and from z = 38, which the road floats
    over between them where it writes `fill = 0`. It falls no steeper than the earthwork's fill
    slope."""
    return -30 - max(0, min(8, z - 10, 38 - z))


def under_a_bridge(z, line, runtime, target):
    """A bridge carries the road over a valley with a covered tunnel in it. Where the road floats,
    the tunnel asks for no ground up to the deck, built or not."""
    deck = -29
    label = f"under a bridge at z = {z}, line {line}"
    with private_site(target) as site:
        ground = Ground(
            runtime, site, lambda land: land.ground(valley, lambda x, at: valley(x, at) - 4),
            uses=ROADS)
        # Flush where it stands. A road on its own fill beside a column that asks for its ground as
        # it is stops the earthwork.
        ground.write(road(deck, "fill = 0"), "road.ae")
        # No support may stand on the tunnel.
        keep = f"{{ box = {{ min = [26, -64, {z - 5}] max = [34, {deck - 3}, {z + 5}] }} }}"
        ground.write(
            f"bridge arch {{\n  carries = road\n  type = std_bents\n  keep = [{keep}]\n}}\n",
            "arch.ae")
        ground.write(design(line, "std_covered", 2, z))
        ground.write(earthwork(fits=("tube", "road", "arch")), "grade.ae")
        if z == 24:
            ground.write(LINED, "ground.ae")
        settle(ground, label, line, z)
        now = ground.now()
        raised = sorted(
            (x, y, at) for x in range(ENDS[0], ENDS[1] + 1) for at in range(14, 35)
            for y in range(deck - 3, deck)
            if now.get((x, y, at), {}).get("block") in EARTH)
        assert raised == [], (label, "ground up to the deck in the span", raised[:8])
    print("covered a tunnel", label)


# Two cases are not in the list, and README.md says what each does. An embankment solved together
# with its tunnel stops, since a covered column beside the road states a height before the road's
# slope is there. Under an `either_way` tunnel a road built first counts as cover, so the stations
# under it are bored and state no opening.
ROAD_TUNNEL_CHECKS = (
    *(functools.partial(under_a_road, name, "std_covered", first)
      for name in UNDER for first in (False, True)
      if first or not name.startswith("embankment")),
    functools.partial(under_a_road, "fill", "either_way", False),
    # Near an abutment, where one side of the tunnel is under the road on the ground, and in the
    # middle of the span, with cover there already and with cover to make up.
    functools.partial(under_a_bridge, 12, -52),
    functools.partial(under_a_bridge, 24, -52),
    functools.partial(under_a_bridge, 24, -46),
)
