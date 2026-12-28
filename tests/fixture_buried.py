"""Bridges and a wall over what lies under the ground, against the real runtime.

A std_beam bridge crosses a narrow valley, with a tunnel or a cellar under the valley floor. What
lies under natural ground is not in the bridge's way unless one of its supports or abutments stands
over it, so the bridge solves again with no cell to plan. What shows in the open still stops it.
"""

import functools

from fixture_acceptance import STRUCTURE_FILES, accept_solution
from fixture_ae import run
from fixture_publication import private_site
from fixture_tunnels import Ground, block, earthwork, with_hand_built

# The two plateaus and the floor of the valley between them, which is stone under three blocks of
# soil like the ground around it.
PLATEAU, FLOOR = -30, -36
FLOOR_X = (23, 33)
# The bridge runs toward +x along this z, and the tunnel toward +z under it.
Z = 21
TUNNEL_X = 28
# The floor row of a tunnel is this far under the top of its lining.
ROOF = 9


def land(shaped):
    shaped.ground(lambda x, _z: FLOOR if FLOOR_X[0] <= x <= FLOOR_X[1] else PLATEAU)


def bridge(kind="std_beam"):
    path = f"[[19, {PLATEAU + 1}, {Z}], [37, {PLATEAU + 1}, {Z}]]"
    return f"bridge over {{\n  type = {kind}\n  path = {path}\n  width = 5\n}}\n"


def tunnel(cover, method="bored", x=TUNNEL_X, surface=FLOOR):
    """A tunnel with `cover` blocks of ground over its lining under `surface`."""
    line = surface - cover - ROOF
    kind = "" if method == "bored" else "  type = std_covered\n"
    return (
        f"tunnel tube {{\n{kind}  path = [[{x}, {line}, 4], [{x}, {line}, 44]]\n"
        "  clear_width = 5\n}\n")


WALL = (
    f"wall holds {{\n  path = [[24, {FLOOR + 4}, {Z}], [32, {FLOOR + 4}, {Z}]]\n"
    "  type = std_retaining\n}\n")


def solve_again(ground, name, solver):
    """Solve a structure that was built once more, though nothing may be stale, and plan nothing."""
    by_name = (name, "--component", "urban_infrastructure", "--solver", solver)
    result = run(ground.ae, ground.site, "solve", *by_name, *ground.inputs)[-1]["result"]
    accept_solution(ground.site, result, name, STRUCTURE_FILES, name + ".ae")
    ground.accept()
    assert ground.plan() == {}


def twice(ground, steps, name, solver):
    """Solve and build each design in order, then solve the structure again with nothing to plan."""
    for file, design in steps:
        ground.write(design, file)
        ground.accept()
        ground.build()
    solve_again(ground, name, solver)


def a_beam_over_a_tunnel(method, first, runtime, target):
    """A std_beam over a tunnel with two blocks of soil over its lining and no rock, the least that
    the tunnel kind allows, built in either order."""
    with private_site(target) as site:
        ground = Ground(runtime, site, land)
        steps = [("tunnel.ae", tunnel(2, method)), ("over.ae", bridge())]
        if first == "bridge":
            steps.reverse()
        twice(ground, steps, "over", "bridge")
    print(f"solved a bridge over a {method} tunnel twice, the {first} first")


def a_beam_over_a_cellar(runtime, target):
    """A cellar that somebody built under the valley floor is left alone."""
    walls = {
        (x, y, z)
        for x in range(26, 31) for y in range(FLOOR - 5, FLOOR) for z in range(Z - 2, Z + 3)}
    room = {
        (x, y, z)
        for x in range(27, 30) for y in range(FLOOR - 4, FLOOR - 1) for z in range(Z - 1, Z + 2)}
    with private_site(target) as site:
        ground = Ground(runtime, site, land)
        ground.place({at: block("air" if at in room else "cobblestone") for at in walls})
        twice(ground, [("over.ae", bridge())], "over", "bridge")
        assert all(ground.now()[at]["block"] == "minecraft:cobblestone" for at in walls - room)
    print("solved a bridge over a cellar twice")


def a_beam_over_a_paved_cellar(runtime, target):
    """A block that the site lists in `extra_natural` is ground over a cellar: paving stops the
    bridge until the site lists it, and then the cellar under it is left alone."""
    across = range(Z - 2, Z + 3)
    paving = {(x, FLOOR, z): block("smooth_stone") for x in range(26, 31) for z in across}
    walls = {
        (x, y, z): block("cobblestone")
        for x in range(26, 31) for y in range(FLOOR - 5, FLOOR) for z in across}
    room = {
        (x, y, z): block("air")
        for x in range(27, 30) for y in range(FLOOR - 4, FLOOR - 1) for z in range(Z - 1, Z + 2)}
    with private_site(target) as site:
        ground = Ground(runtime, site, land)
        ground.place(paving | walls | room)
        ground.stops(
            bridge(), "is neither known natural ground nor named in crosses", name="over.ae")
        ground.write(
            'settings earthworks {\n  extra_natural = [{ block = "minecraft:smooth_stone" }]\n}\n',
            "settings.ae")
        twice(ground, [("over.ae", bridge())], "over", "bridge")
    print("solved a bridge over a cellar under listed paving twice")


def a_beam_over_a_street(runtime, target):
    """A street on the valley floor, in the open, stops the bridge."""
    with private_site(target) as site:
        ground = Ground(runtime, site, land)
        ground.place({(x, FLOOR, z): block("cobblestone") for x in (28, 29) for z in range(8, 36)})
        ground.stops(
            bridge(), f"minecraft:cobblestone at [28, {FLOOR}, ",
            "is neither known natural ground nor named in crosses", name="over.ae")
    print("stopped a bridge over a street that it does not name")


def a_street_over_a_tunnel(named, runtime, target):
    """A tunnel names its own blocks, leaving the street above it in the bridge's way."""
    with private_site(target) as site:
        ground = Ground(runtime, site, land)
        ground.place({(TUNNEL_X, FLOOR, z): block("cobblestone") for z in range(10, 35)})
        ground.write(tunnel(8))
        design = bridge()
        if named:
            design = design.replace("  width", "  crosses = [tube]\n  width")
        ground.stops(
            design, "minecraft:cobblestone at [28, -36, 19]",
            "is neither known natural ground nor named in crosses", name="over.ae")
    print("stopped a bridge over a street above a tunnel", "named" if named else "unnamed")


def a_pier_over_a_tunnel(runtime, target):
    """A pier and an abutment that would go down into a tunnel stop, and name its lining: a std_beam
    with the tunnel under its first end, and a pier in the middle that may not move."""
    one_pier = (
        "bridge_type one_pier {\n"
        "  supports = [{ part = pier at = 1/2 within = 0 footing = footing }]\n}\n")
    cases = (
        (tunnel(2, x=19, surface=PLATEAU), bridge()),
        (tunnel(2), one_pier + bridge("one_pier")),
    )
    for below, design in cases:
        with private_site(target) as site:
            ground = Ground(runtime, site, land)
            ground.write(below)
            ground.accept()
            ground.build()
            ground.stops(
                design, "minecraft:cobblestone at [",
                "is neither known natural ground nor named in crosses", name="over.ae")
    print("stopped a pier and an abutment that would go down into a tunnel")


def a_wall_over_a_tunnel(first, runtime, target):
    """A wall across a tunnel with three blocks of rock over its lining stands on them."""
    with private_site(target) as site:
        ground = Ground(runtime, site, land)
        steps = [("tunnel.ae", tunnel(6)), ("holds.ae", WALL)]
        if first == "wall":
            steps.reverse()
        twice(ground, steps, "holds", "wall")
    print(f"solved a wall over a tunnel twice, the {first} first")


def wide_valley(shaped):
    shaped.ground(lambda x, _z: FLOOR if 11 <= x <= 49 else PLATEAU)


def piers(named=True):
    """Two of the footings would reach into the columns of the tunnel at x 30."""
    design = bridge("std_piers").replace("[19,", "[10,").replace("[37,", "[50,")
    return design.replace("  width", "  crosses = [tube]\n  width") if named else design


def piers_across_a_tunnel(method, order, runtime, target):
    """The first answer moves both piers, whether or not the tunnel already stands."""
    with private_site(target) as site:
        ground = Ground(runtime, site, wide_valley)
        below = tunnel(4, method, x=30)
        if order == "guard":
            ground.write("settings urban_infrastructure {\n  clear_over_road = 16\n}\n", "settings.ae")
            below = below.replace("  clear_width", "  guard = bore\n  clear_width")
        ground.write(below)
        if order == "tunnel":
            ground.accept()
            ground.build(receipts=True)
        if order == "fits":
            grade = earthwork(low=(18, -62, 0), high=(42, -12, 47), fits=("tube", "over"))
            ground.write(grade, "grade.ae")
        ground.write(piers(), "over.ae")
        first = ground.accept()
        if order != "tunnel":
            assert list(first).index("tube") < list(first).index("over"), first
        assert "station 17 stands at station 15: tube is in the way" in first["over"], first
        assert "station 23 stands at station 25: tube is in the way" in first["over"], first
        if order == "bridge":
            # The design orders the solves, but the bridge can be built first. Put the two
            # elements' cells of the one plan into the capture in that order.
            cells = ground.plan()
            for name in ("over", "tube"):
                # The tunnel's clears have no owner.
                changes = {
                    at: to for at, (_, to) in cells.items()
                    if ground.owners.get(at, "tube") == name}

                assert changes
                ground.inputs = with_hand_built(site, ground.inputs, changes)
        else:
            ground.build(receipts=True)
        ground.accept()
        assert ground.plan() == {}
    print(f"kept the piers clear of a {method} tunnel, {order}")


def no_place_for_a_pier(runtime, target):
    """The tunnel is still only a design when the fixed pier runs out of places."""
    with private_site(target) as site:
        ground = Ground(runtime, site, land)
        ground.write(tunnel(4))
        fixed = (
            "bridge_type fixed {\n"
            "  supports = [{ part = pier at = 1/2 within = 0 footing = footing }]\n}\n")
        design = bridge("fixed").replace("  width", "  crosses = [tube]\n  width")
        ground.stops(fixed + design, "tube is in the way", name="over.ae")
    print("named the unbuilt tunnel that bars a fixed pier")


def no_place_for_a_repeated_pier(runtime, target):
    """Even a repeated pier has to move or stop when the tunnel lies under its footing."""
    with private_site(target) as site:
        ground = Ground(runtime, site, wide_valley)
        # The lining is deeper than the rock needed for bearing.
        ground.write(tunnel(8, x=30))
        fixed = (
            "bridge_type close {\n"
            "  supports = [{ part = pier every = 8 least = 8 footing = footing }]\n}\n")
        design = piers().replace("std_piers", "close")
        ground.write(fixed + design, "over.ae")
        event = run(ground.ae, site, "solve", "--stale", *ground.inputs, expect=1)[-1]
        assert event["event"] == "refused", event
        stops = event["result"]["report"]["stops"]
        assert len(stops) == 2, stops
        assert all("tube is in the way" in stop["reason"] for stop in stops), stops
    print("named the tunnel that bars two repeated piers")


def advice_for_an_unnamed_tunnel(runtime, target):
    """With a receipt the second solve can tell which element built the blocks in the way."""
    with private_site(target) as site:
        ground = Ground(runtime, site, wide_valley)
        ground.write(tunnel(4, x=30))
        ground.write(piers(named=False), "over.ae")
        ground.accept()
        ground.build(receipts=True)
        second = ground.accept()["over"]
        assert "Name tube in crosses" in second, second
        assert ground.plan()
    print("named the tunnel that moved the piers")


BURIED_CHECKS = (
    *(
        functools.partial(piers_across_a_tunnel, method, order)
        for method in ("bored", "covered")
        for order in ("both", "bridge", "tunnel", "fits")),
    functools.partial(piers_across_a_tunnel, "bored", "guard"),
    no_place_for_a_pier,
    no_place_for_a_repeated_pier,
    advice_for_an_unnamed_tunnel,
    *(
        functools.partial(a_beam_over_a_tunnel, method, first)
        for method in ("bored", "covered")
        for first in ("tunnel", "bridge")),
    a_beam_over_a_cellar,
    a_beam_over_a_paved_cellar,
    a_beam_over_a_street,
    functools.partial(a_street_over_a_tunnel, False),
    functools.partial(a_street_over_a_tunnel, True),
    a_pier_over_a_tunnel,
    functools.partial(a_wall_over_a_tunnel, "tunnel"),
    functools.partial(a_wall_over_a_tunnel, "wall"),
)
