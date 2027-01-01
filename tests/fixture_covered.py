"""A bridge over another bridge. The two pass each other, so each keeps a support in its place
unless the support would fill one of the other's blocks."""

import functools
from contextlib import contextmanager

from fixture_beside import Built, removed
from fixture_publication import private_site
from fixture_world import assembly, assembly_file

KIT = """kit wide {
  version = 1
  roles = {
    deck = "minecraft:gray_concrete"
    curb = "minecraft:smooth_stone"
  }
  legend = { d = deck c = curb }
}

section deck_13 {
  bay = 1
  at = [6, 0]
  rows = ["cdddddddddddc"]
}

section deck_3 {
  bay = 1
  at = [1, 0]
  rows = ["cdc"]
}
"""

PIERS = "  supports = [{ part = pier every = 8 footing = footing }]\n"
# A deck with a parapet and a beam under it, so that the bridge has blocks above and below
# its road.
COVERED = (
    "  guides = [{ name = edge side = both }]\n"
    + PIERS
    + "  slots = [{ name = parapet follows = edge up = 1 }]\n"
    + "  underside = beam\n  underside_deep = 1\n"
)
# Caps that reach three blocks past the road on each side.
CAPPED = PIERS.replace("footing = footing", "footing = footing cap = beam cap_out = 3 cap_deep = 2")

ACROSS = "[[28, 74, 42], [52, 74, 42]]"
SLANTED = "[[28, 74, 38], [52, 74, 46]]"
BENT = "[[28, 74, 36], [40, 74, 42], [52, 74, 42]]"


def ground(x, y, z):
    return "stone" if y <= 61 else "dirt" if y <= 64 else "air"


def rock(x, y, z):
    return "stone" if y <= 61 else "air"


def road(name, line, width=13):
    return (
        f"road {name} {{\n  line = {line}\n  width = {width}\n"
        '  kit = "kits/wide.aekit"\n}\n'
    )


def span(name, carries, kind, *members):
    body = "".join(f"  {one}\n" for one in (f"carries = {carries}", f"type = {kind}", *members))
    return f"bridge {name} {{\n{body}}}\n"


def lower_texts(line, *members):
    return road("lower", line), span("lower_span", "lower", "lower_t", *members)


def upper_texts(*members, crosses="lower", line="[[40, 84, 28], [40, 84, 52]]"):
    """A bridge that passes 10 blocks above the lower road, along z."""
    named = (f"crosses = [{crosses}]",) if crosses else ()
    return (
        road("upper", line),
        span("upper_span", "upper", "upper_t", *named, *members),
    )


@contextmanager
def crossing(runtime, target, lower=COVERED, upper=COVERED, floor=ground):
    with private_site(target) as site:
        built = Built(runtime, site, chunks=(4, 4), ground=floor)
        text = assembly_file(site).read_text()
        assembly_file(site).write_text(text.replace("max = [63, 8, 63]", "max = [63, 120, 63]"))
        (assembly(site) / "data/kits/wide.aekit").write_text(KIT)
        (assembly(site) / "types.ae").write_text(
            f"bridge_type lower_t {{\n{lower}}}\nbridge_type upper_t {{\n{upper}}}\n"
        )
        yield built


def differing(standing, expected):
    cells = standing.keys() | expected.keys()
    return sorted(at for at in cells if standing.get(at) != expected.get(at))


def settled(built):
    """Solve what the last apply made stale, roads and bridges, then each bridge by name. Nothing
    is left to write."""
    applied = len(built.receipts)
    built.build()
    assert len(built.receipts) == applied, "a repeat wrote blocks"
    built.settle()


def stays_as_built(line, street, runtime, target, over="[[40, 84, 28], [40, 84, 52]]", **scene):
    """Built in one run or one after the other, the two bridges stand alike, and solving either
    again writes nothing. The upper one may also cross a road on the ground, which no bridge
    carries."""
    upper = upper_texts(crosses="lower, street" if street else "lower", line=over)
    with crossing(runtime, target, **scene) as built:
        if street:
            built.write("street.ae", road("street", street, width=3))
        built.write("lower.ae", *lower_texts(line))
        built.write("upper.ae", *upper)
        built.build()
        settled(built)
        at_once = built.standing()
    with crossing(runtime, target, **scene) as built:
        if street:
            built.write("street.ae", road("street", street, width=3))
        built.write("lower.ae", *lower_texts(line))
        built.build()
        built.write("upper.ae", *upper)
        built.build()
        settled(built)
        assert built.standing() == at_once, differing(built.standing(), at_once)


def a_bridge_beside_below_leaves_a_support_out(runtime, target):
    """Named in `beside`, the lower bridge bars the whole of a support's place. The road under it
    still decides what happens, so the support is left out as it is without the name."""
    with crossing(runtime, target) as built:
        built.write("lower.ae", *lower_texts(ACROSS))
        built.write("upper.ae", *upper_texts("beside = [lower_span]"))
        named = built.build()["upper_span"]
        assert "left out" in named, named
        settled(built)
        stood = built.standing()
        built.write("upper.ae", *upper_texts())
        plain = built.build()["upper_span"]
        assert plain == named, (named, plain)
        settled(built)
        assert built.standing() == stood, differing(built.standing(), stood)


def a_cap_wider_than_its_road_is_cleared(runtime, target):
    """The caps of the lower bridge reach past its road, to where the supports of the upper one
    would stand. The two are built one after the other: unbuilt, neither sees the other."""
    with crossing(runtime, target, CAPPED) as built:
        built.write("lower.ae", *lower_texts("[[32, 74, 39], [56, 74, 39]]"))
        built.build()
        built.write("upper.ae", *upper_texts(line="[[39, 84, 14], [39, 84, 62]]"))
        built.build()
        settled(built)


def the_lower_bridge_is_taken_out_again(runtime, target):
    """Its road stays in the design, waived to stand on nothing. The upper bridge then stands as
    if the lower one had never been there."""
    road_text, bridge = lower_texts(ACROSS)
    waived = road_text + (
        'downgrade lower {\n  code = "AE4173"\n  reason = "Its bridge is out."\n}\n'
    )
    with crossing(runtime, target) as built:
        built.write("lower.ae", waived)
        built.write("upper.ae", *upper_texts())
        built.build("AE4173")
        alone = built.standing()
    with crossing(runtime, target) as built:
        built.write("lower.ae", road_text, bridge)
        built.build()
        built.write("upper.ae", *upper_texts())
        built.build()
        settled(built)
        assert built.standing() != alone, "the two bridges stand like the upper one alone"
        built.write("lower.ae", waived, removed(bridge))
        built.build("AE4173")
        assert built.standing() == alone, differing(built.standing(), alone)
        applied = len(built.receipts)
        built.build("AE4173")
        assert len(built.receipts) == applied, "a repeat wrote blocks"
        del built.files["lower_span"]
        built.settle()


COVERED_CHECKS = (
    functools.partial(stays_as_built, ACROSS, None),
    functools.partial(stays_as_built, "[[28, 74, 40], [52, 74, 40]]", None),
    functools.partial(stays_as_built, SLANTED, None),
    functools.partial(stays_as_built, BENT, None),
    functools.partial(stays_as_built, ACROSS, "[[28, 64, 32], [52, 64, 32]]"),
    # On rock a footing of the upper bridge ends under a cap of the lower one.
    functools.partial(
        stays_as_built,
        "[[30, 74, 40], [54, 74, 40]]",
        None,
        over="[[40, 84, 10], [40, 84, 62]]",
        lower=PIERS.replace("footing = footing", "footing = footing cap = beam"),
        upper=PIERS,
        floor=rock,
    ),
    a_bridge_beside_below_leaves_a_support_out,
    a_cap_wider_than_its_road_is_cleared,
    the_lower_bridge_is_taken_out_again,
)
