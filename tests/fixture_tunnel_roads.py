"""Tunnels close under a road, where the road's ground has to stay out of the clear space."""

import functools

from fixture_publication import private_site
from fixture_tunnels import EITHER_WAY, FILLED, ROADS, Ground, earthwork, tunnel

# The tunnel runs along x under a road that runs along z, and its clear space is seven high over the
# line and five wide.
ENDS = (14, 49)
TUNNEL_Z = 24
ROAD_X = 30
DECK = -29
EARTH = {"minecraft:" + name for name in ("dirt", "grass_block", "stone")}


def road(*members):
    lines = (
        f"line = [[{ROAD_X}, {DECK}, 2], [{ROAD_X}, {DECK}, 45]]", "width = 5",
        'kit = "kits/road.aekit"', *members)
    return "road road {\n" + "".join(f"  {line}\n" for line in lines) + "}\n"


def design(line, kind):
    path = ((ENDS[0], line, TUNNEL_Z), (ENDS[1], line, TUNNEL_Z))
    types = EITHER_WAY if kind == "either_way" else ""
    return types + tunnel(path, "crosses = [road]", "min_cover = 2", f"type = {kind}")


def in_the_clear_space(ground, line):
    now = ground.now()
    return sorted(
        (x, y, z) for x in range(ENDS[0], ENDS[1] + 1) for z in range(TUNNEL_Z - 2, TUNNEL_Z + 3)
        for y in range(line + 1, line + 8) if (x, y, z) in now)


def settle(ground, label, line=None):
    """Build once. The clear space is then empty, and two more solves go through and plan
    nothing."""
    ground.accept()
    ground.build(notices=FILLED)
    if line is not None:
        inside = in_the_clear_space(ground, line)
        assert inside == [], (label, len(inside), inside[:8])
    for turn in ("second", "third"):
        ground.accept()
        again = ground.plan(notices=FILLED)
        assert again == {}, (label, turn, len(again), sorted(
            (at, ground.owners.get(at), before["block"], to["block"])
            for at, (before, to) in again.items())[:8])


def under_a_road(kind, runtime, target):
    """A road on two blocks of its own fill is built, and then the tunnel under it. Under an
    `either_way` tunnel the fill counts as cover, so the stations under the road are bored."""
    with private_site(target) as site:
        ground = Ground(
            runtime, site, lambda land: land.ground(lambda x, z: -32, lambda x, z: -36),
            uses=ROADS)
        ground.write(road(), "road.ae")
        ground.write(earthwork(fits=("road",)), "grade.ae")
        settle(ground, "the road alone")
        ground.write(design(-40, kind))
        ground.write(earthwork(fits=("tube", "road")), "grade.ae")
        settle(ground, f"{kind} under a road built first", -40)
    print("kept the ground of a road out of a tunnel:", kind)


# A bridge reads its columns to the bottom of the world, so over the middle of its span it reads the
# built tunnel, which is ground to it only where the site says so.
LINED = "settings earthworks {{ extra_natural = [{}] }}\n".format(", ".join(
    f'{{ block = "minecraft:{name}" }}'
    for name in ("cobblestone", "glowstone", "polished_andesite", "stone_bricks")))


def valley(x, z):
    """Ground directly under a road on the deck's height up to z = 10 and from z = 38, which the
    road floats over between them where it writes `fill = 0`. It falls no steeper than the
    earthwork's fill slope."""
    return DECK - 1 - max(0, min(8, z - 10, 38 - z))


def under_a_bridge(runtime, target):
    """A bridge carries the road over a valley with a covered tunnel in the middle of the span, deep
    enough that its cover has to be made up. Where the road floats, the tunnel asks for no ground up
    to the deck, built or not."""
    line = -46
    with private_site(target) as site:
        ground = Ground(
            runtime, site, lambda land: land.ground(valley, lambda x, at: valley(x, at) - 4),
            uses=ROADS)
        # Flush where it stands. A road on its own fill beside a column that asks for its ground as
        # it is stops the earthwork.
        ground.write(road("fill = 0"), "road.ae")
        # No support may stand on the tunnel.
        keep = (f"{{ box = {{ min = [26, -64, {TUNNEL_Z - 5}] "
                f"max = [34, {DECK - 3}, {TUNNEL_Z + 5}] }} }}")
        ground.write(
            f"bridge arch {{\n  carries = road\n  type = std_bents\n  keep = [{keep}]\n}}\n",
            "arch.ae")
        ground.write(design(line, "std_covered"))
        ground.write(earthwork(fits=("tube", "road", "arch")), "grade.ae")
        ground.write(LINED, "ground.ae")
        settle(ground, "under a bridge", line)
        now = ground.now()
        raised = sorted(
            (x, y, z) for x in range(ENDS[0], ENDS[1] + 1) for z in range(14, 35)
            for y in range(DECK - 3, DECK)
            if now.get((x, y, z), {}).get("block") in EARTH)
        assert raised == [], ("ground up to the deck in the span", raised[:8])
    print("covered a tunnel under a bridge")


def embankment(case, order, runtime, target):
    """Check both orders of construction and one solve of the whole site. At the base, the raised
    roads put 20 and 10 stones into the bore. The fill over the gully put 220 there."""
    rise, soil, line, slope = {
        "one": (1, 5, -42, "1/3"),
        "two": (2, 6, -43, 1),
        "gully": (1, 5, -47, "1/3"),
    }[case]

    def surface(x, z):
        dip = 0
        if case == "gully":
            dip = min(5, max(0, (27 - abs(x - ROAD_X)) // 3), min(z, 47 - z) // 3)
        return DECK - 1 - rise - dip

    def rock(x, z):
        distance = abs(x - ROAD_X)
        extra = 0
        if case == "one" and distance > 2:
            extra = 1
        if case == "gully" and 3 <= distance <= 8:
            extra = 2
        return surface(x, z) - soil - extra

    with private_site(target) as site:
        ground = Ground(runtime, site, lambda land: land.ground(surface, rock), uses=ROADS)
        bore = design(line, "std_bored")
        if order == "tunnel first":
            ground.write(bore.replace("  crosses = [road]\n", ""))
            ground.accept()
            ground.build()
        ground.write(road("fill = 10"), "road.ae")
        if order == "road first":
            ground.write(earthwork(fits=("road",), fill=slope), "grade.ae")
            ground.accept()
            ground.build(notices=FILLED)
        ground.write(bore)
        ground.write(earthwork(fits=("tube", "road"), fill=slope), "grade.ae")
        settle(ground, (case, order), line)
    print("kept the bore clear under an embankment", case, order)


ROAD_TUNNEL_CHECKS = (
    *(functools.partial(embankment, case, order)
      for case in ("one", "two", "gully")
      for order in ("tunnel first", "road first", "together")),
    functools.partial(under_a_road, "std_covered"),
    functools.partial(under_a_road, "either_way"),
    under_a_bridge,
)
