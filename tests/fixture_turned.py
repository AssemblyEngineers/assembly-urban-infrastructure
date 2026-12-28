"""Raise a structure, lower it and take it out after the game turns covered soil to dirt."""

import json

from fixture_capture import AIR, save_capture
from fixture_fixtures import STREET_KIT, fixtures
from fixture_locks import Canal, channel, lock
from fixture_publication import private_site
from fixture_road import ROAD_FILES
from fixture_take_out import NOTICES, Standing, assert_world, bridge, dyke, kind, removed, tube
from fixture_walls import Cased, shaped
from proof.terrain import DIRT, GRASS, STURDY, block_state

MYCELIUM = block_state("minecraft:mycelium", snowy="false")
SOIL = {GRASS["block"], MYCELIUM["block"]}


def mixed_surface(height):
    """Give a third of the columns mycelium at the same height as the grass."""
    def shape(land):
        for x, z in land.columns():
            if (x + z) % 3 == 0:
                top = height(x, z)
                land.column(x, z, top, top, MYCELIUM)

    return shape


def ground(runtime, site, name, height):
    spec = kind(name)
    capture, box = shaped(spec.chunks, height, mixed_surface(height))
    case = Cased(runtime / "ae", site, capture, box)
    return Standing(case, spec.grade, spec.area, (spec.element,))


def covered(world):
    """Both kinds of soil turn only under full blocks. A new kind of cover needs checking."""
    found = {}
    for (x, y, z), content in world.items():
        if content["block"] not in SOIL:
            continue
        above = world[x, y + 1, z]
        if above == AIR:
            continue
        if above["block"] == "minecraft:polished_andesite_slab":
            if above["properties"]["type"] != "double":
                continue
        else:
            assert above["block"] in STURDY | SOIL, (x, y, z, above)
        found[x, y, z] = content["block"]
    return found


def plan(built):
    summaries = built.case.solve()
    event, codes, changes = built.compile()
    assert codes <= NOTICES, event["findings"]
    return summaries, changes


def build(built):
    """Write the plan to the capture without a server, checking every block it replaces."""
    summaries, changes = plan(built)
    assert changes, summaries
    now = built.now()
    for at, (before, _) in changes.items():
        assert now[at] == before, (at, now[at], before)
    built.put({at: after for at, (_, after) in changes.items()})
    return summaries, set(changes)


def round_trip(built, declare, turns=False):
    """Leave a mixture of unchanged and turned cells, then check the same ground both ways."""
    # The synthetic registry knows grass. Mycelium has the same properties and sturdy faces.
    case = built.case
    folder = case.site / ".ae/registry"
    registry = json.loads((folder / (case.inputs[1] + ".json")).read_bytes())
    blocks = registry["blocks"]
    blocks[MYCELIUM["block"]] = blocks[GRASS["block"]]
    case.inputs = (case.inputs[0], save_capture(folder, registry), *case.inputs[2:])

    start = built.now()
    written, turned = set(), set()
    for step, height in (("first", 0), ("up", 1), ("back", 0), ("out", 0)):
        declare(height, step == "out")
        summaries, changes = build(built)
        written.update(changes)
        if "lamps" in summaries and step != "out":
            assert summaries["lamps"].startswith("4 of 4 places take a part."), summaries

        now = built.now()
        soil = covered(now)
        if turns:
            if step == "first":
                assert set(soil.values()) == SOIL, soil
            places = sorted(soil)[::2]
            if places:
                built.put({at: DIRT for at in places})
                turned.update(places)
        else:
            assert not soil, (step, list(soil.items())[:8])

        _, again = plan(built)
        assert not again, (step, sorted(again.items())[:8])
        if step == "first":
            first = now
        if step in ("back", "out"):
            expected = (first if step == "back" else start).copy()
            for at in turned - written:
                expected[at] = DIRT
            assert_world(built.now(), expected)


def a_bridge_over_turned_soil(runtime, target):
    """The deck covers both soils beside the abutments, then leaves them open."""
    with private_site(target) as site:
        built = ground(runtime, site, "bridge", kind("bridge").surface)

        def declare(height, out):
            design = bridge(()).replace(", 1,", f", {1 + height},")
            built.declare(removed(design) if out else design, ("span",))

        round_trip(built, declare, turns=True)


def a_retaining_wall_over_mixed_soil(runtime, target):
    """The retaining face holds a step and the fitted earthwork fills behind it."""
    with private_site(target) as site:
        built = ground(runtime, site, "wall", lambda x, z: 6 if x >= 15 else 2 if x >= 12 else 0)

        def declare(height, out):
            design = dyke(("top = line",)).replace(", 4,", f", {4 + height},")
            built.declare(removed(design) if out else design, ("dyke",))

        round_trip(built, declare)


def a_tunnel_over_mixed_soil(runtime, target):
    """The bore has a portal at either end and enough rock above it at both heights."""
    with private_site(target) as site:
        built = ground(runtime, site, "tunnel", lambda x, z: 22 if 10 <= x <= 37 else 0)

        def declare(height, out):
            design = tube(()).replace(", 1,", f", {1 + height},")
            built.declare(removed(design) if out else design, ("tube",))

        round_trip(built, declare)


def lamps_over_turned_soil(runtime, target):
    """Move the lamps up the walk of a fixed street, then back to their first stations."""
    with private_site(target) as site:
        built = ground(runtime, site, "posts", lambda x, z: min(3, max(0, (x - 4) // 6)))
        built.fits = ("road", "lamps")
        # Four-block walks leave the arms of the lamps clear of the lanes.
        kit = STREET_KIT.replace("cccdddddddccc", "ccccdddddcccc")
        (site / "data/kits/street.aekit").write_text(kit)
        road = """road road {
  line = [[4, 1, 16], [22, 4, 16], [28, 4, 16]]
  width = 13
  kit = "kits/street.aekit"
  street = yes
}
"""
        built.declare(road, ("road",))
        built.case.designs["road"] = ("design.ae", ROAD_FILES)
        build(built)

        def declare(height, out):
            station = 6 * height
            lamps = fixtures(
                "lamps", "carries = road", "faces = road", "side = both", "offset = 6",
                f"from = {station}", f"to = {station + 1}", "every = 1", "part = lamp_single",
            )
            built.declare(road + (removed(lamps) if out else lamps), built.fits)
            built.case.designs["road"] = ("design.ae", ROAD_FILES)

        round_trip(built, declare, turns=True)


def a_lock_over_mixed_soil(runtime, target):
    """Dig the canal first. Raise both waters together, keeping the same drop at the lock."""
    with private_site(target) as site:
        height = lambda x, z: max(-6, min(0, 24 - x))
        canal = Canal(runtime, site, shape=mixed_surface(height))
        built = Standing(canal.case, "grade", ((0, -20, 0), (63, 12, 31)), ("step",))

        def waters(rise):
            return channel("head_water", [(8, 16), (23, 16)], rise - 3, 2) + channel(
                "tail_water", [(35, 16), (55, 16)], rise - 9, 2
            )

        canal.write(waters(0), locks=())
        build(built)

        def declare(rise, out):
            chamber = lock("step", canal.path(), "upper = head_water", "lower = tail_water")
            canal.write(waters(rise) + (removed(chamber) if out else chamber))

        round_trip(built, declare)


TURNED_CHECKS = (
    a_bridge_over_turned_soil,
    a_retaining_wall_over_mixed_soil,
    a_tunnel_over_mixed_soil,
    lamps_over_turned_soil,
    a_lock_over_mixed_soil,
)
