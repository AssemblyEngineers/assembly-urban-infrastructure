"""Stretches whose ends are given as positions, against the real runtime. The reference's "A
structure's line and stretch" states the rules.

A bridge is built under a road, the road before it grows, shrinks or gains a bend, and the bridge
has to plan the same cells over the same ground. The stations its ends resolve to change with the
road, which the reviews say. The site is twice as long as the fixture site, so that 20 blocks can be
added before the bridge, and a gorge crosses it where the road does.
"""

import functools
import json

from fixture_acceptance import STRUCTURE_FILES, accept_solution
from fixture_ae import run, solve_stale
from fixture_bridge import BRIDGE_FILES, DECK, FLOOR, TOP, chunk, settle_and_build
from fixture_capture import SOIL_DEPTH, planned_cells, save_capture, world
from fixture_carried import (
    STRAIGHT_ROAD,
    declare,
    plan,
    settle,
    straighten_the_road,
    structure,
)
from fixture_kits import inputs_with_the_kit_blocks
from fixture_parallel import on_private_site
from fixture_road import ROAD_FILES
from fixture_structure import edit
from fixture_world import assembly, assembly_file, state, world_file
import shipped_kits

# The first column of the gorge along x and the first one past it.
GORGE = range(38, 49)
CHUNKS = (4, 2)


def road(*corners, radius=()):
    """A road 5 wide at the height of the decks, along the corners given as x and z."""
    line = ", ".join(f"[{x}, {DECK}, {z}]" for x, z in corners)
    return (
        f"road road {{\n  line = [{line}]\n  radius = {list(radius)}\n  width = 5\n"
        '  kit = "kits/road.aekit"\n}\n'
    )


# Station 0 is at x 26, so that the road can start 20 blocks earlier.
ROAD = road((26, 6), (60, 6))
# Each new road, with the station that the bridge's first position, at x 36, resolves to on it.
LONGER = road((6, 6), (60, 6))
SHORTER = road((32, 6), (60, 6))
BENT = road((22, 26), (22, 6), (60, 6), radius=(4,))
# The bridge's positions lie 20 blocks from this one, off any line of it.
AWAY = road((26, 26), (60, 26))
ENDS = (f"from_at = [36, {DECK}, 6]", f"to_at = [50, {DECK}, 6]")
# A truss keeps its chords on a carried road, and they have a slot.
BRIDGE = f"""bridge arch {{
  carries = road
  type = std_truss
  {ENDS[0]}
  {ENDS[1]}
}}
"""
# A lamp at every place of the bridge's chords between two of its columns.
LAMPS = f"""fixtures lamps {{
  carries = arch
  slot = chord
  part = lamp_single
  from_at = [39, {DECK}, 4]
  to_at = [47, {DECK}, 8]
}}
"""
# A new bridge and new fixtures on a picked road, with the members that the Bridge and Fixtures
# tools write for stations pointed at on it. Each position is the cell of its station: 10 and 24 for
# the bridge, and 24 and 34 for the lamps, past the gorge.
TOOL_BRIDGE = f"""bridge arch {{
  carries = road
  {ENDS[0]}
  {ENDS[1]}
}}
"""
TOOL_LAMPS = f"""fixtures lamps {{
  carries = road
  side = both
  offset = 5
  every = 8
  part = lamp_single
  faces = road
  from_at = [50, {DECK}, 6]
  to_at = [60, {DECK}, 6]
}}
"""
DESIGNS = {
    "road": ("road.ae", ROAD_FILES),
    "arch": ("bridge.ae", BRIDGE_FILES),
    "lamps": ("lamps.ae", ("solved", "formation")),
    "viaduct": ("carrier.ae", STRUCTURE_FILES),
}


def gorge(x, y, z, ground=TOP):
    top = FLOOR if x in GORGE else ground
    if y <= top - SOIL_DEPTH:
        return "stone"
    return "dirt" if y <= top else "air"


def long_site(site, ground=TOP):
    """Widen the site to the gorge's length and give the inputs of its world."""
    edit(assembly_file(site), "max = [31, 8, 31]", "max = [63, 8, 31]")
    registry, snapshot = world(site)
    registries = state(site) / "registry"
    listed = json.loads((registries / (registry + ".json")).read_bytes())
    listed["blocks"] |= shipped_kits.registry()
    captured = json.loads((state(site) / "snapshots" / (snapshot + ".json")).read_bytes())
    captured["box"] = {"cx": 0, "cz": 0, "count_x": CHUNKS[0], "count_z": CHUNKS[1]}
    captured["chunks"] = [
        chunk(x, z, {}, block_at=functools.partial(gorge, ground=ground))
        for z in range(CHUNKS[1]) for x in range(CHUNKS[0])
    ]
    return (
        "--registry",
        save_capture(registries, listed),
        "--snapshot",
        save_capture(state(site) / "snapshots", captured),
    )


def solve_all(ae, site, inputs):
    """Solve and accept whatever is stale, and give each summary by element."""
    results = solve_stale(ae, site, inputs)
    for name, result in results.items():
        assert result["outcome"] == "done", (name, result)
        design, members = DESIGNS[name]
        accept_solution(site, result, name, members, design)
    return {name: result["report"]["summary"] for name, result in results.items()}


def planned_of(ae, site, inputs, element):
    """The blocks a plan with no finding writes for an element, by position."""
    event, directory = plan(ae, site, inputs)
    assert event["findings"] == [], event
    return {
        tuple(cell["at"]): cell.get("to")
        for cell in planned_cells(directory)
        if (cell["owner"] or {}).get("element") == element
    }


def told(summary, first, last):
    sentence = f" Stations from positions: from_at {first}, to_at {last}."
    assert sentence in summary, (sentence, summary)


def a_road_that_changes_before_a_bridge(ae, site):
    """A bridge given by positions plans the same cells, and fixtures at its slot the same parts,
    when the road before it is longer, shorter or bent. Moved too far, the road stops the solve."""
    declare(site, road=ROAD, bridge=BRIDGE, lamps=LAMPS)
    inputs = long_site(site)
    summaries = solve_all(ae, site, inputs)
    told(summaries["arch"], 10, 24)
    bridge = planned_of(ae, site, inputs, "arch")
    lamps = planned_of(ae, site, inputs, "lamps")
    assert {x for x, _, _ in bridge} == set(range(36, 51)), sorted({x for x, _, _ in bridge})
    assert lamps, "no lamp was planned"

    # On the bent road the straight part starts at x 26, past the arc and the leg up to it.
    for changed, first in ((LONGER, 30), (SHORTER, 4), (BENT, None)):
        (assembly(site) / "road.ae").write_text(changed)
        summaries = solve_all(ae, site, inputs)
        found = summaries["arch"]
        if first is None:
            assert " Stations from positions: from_at " in found, found
            assert "from_at 10," not in found, found
        else:
            told(found, first, first + 14)
        assert planned_of(ae, site, inputs, "arch") == bridge, changed
        assert planned_of(ae, site, inputs, "lamps") == lamps, changed

    (assembly(site) / "road.ae").write_text(AWAY)
    result = run(ae, site, "solve", "--stale", *inputs, expect=1)[-1]["result"]
    assert result["outcome"] == "stopped", result
    reason = (
        f"The from_at of arch, [36, {DECK}, 6], is 20 blocks from road along the ground, at its"
        " nearest station, 10."
    )
    assert result["report"]["summary"].startswith(reason), result["report"]["summary"]


def what_the_tools_write_over_a_road_that_changes(ae, site):
    """A bridge as the Bridge tool writes it plans the same cells over a road that changes before
    it, and lamps as the Fixtures tool writes them stay between their ends. The lamps may move
    within their stretch, since `every` counts from the start of the line."""
    declare(site, road=ROAD, bridge=TOOL_BRIDGE, lamps=TOOL_LAMPS)
    # Lamps beside a road stand on the ground, which here is level with the road.
    inputs = long_site(site, ground=DECK)

    def planned(first, lamps_first):
        summaries = solve_all(ae, site, inputs)
        if first is not None:
            told(summaries["arch"], first, first + 14)
            told(summaries["lamps"], lamps_first, lamps_first + 10)
        lamps = planned_of(ae, site, inputs, "lamps")
        columns = {(x, z) for x, _, z in lamps}
        assert columns, "no lamp was planned"
        # Each post is 5 blocks from the line, its arm reaching a block toward the road.
        assert all(x in range(50, 61) and z in (1, 2, 10, 11) for x, z in columns), sorted(columns)
        assert {z for _, z in columns} == {1, 2, 10, 11}, sorted(columns)
        return planned_of(ae, site, inputs, "arch")

    bridge = planned(10, 24)
    columns = {x for x, _, _ in bridge}
    assert (min(columns), max(columns)) == (36, 50), sorted(columns)
    for changed, first, lamps_first in ((LONGER, 30, 44), (SHORTER, 4, 18), (BENT, None, None)):
        (assembly(site) / "road.ae").write_text(changed)
        assert planned(first, lamps_first) == bridge, changed


def a_road_that_grows_before_a_built_bridge(ae, site):
    """Over a built bridge, 20 blocks more of road before it leave nothing of the bridge to
    change."""
    declare(site, road=ROAD, bridge=BRIDGE)
    built = settle_and_build(ae, site, long_site(site), DESIGNS)

    (assembly(site) / "road.ae").write_text(LONGER)
    summaries = solve_all(ae, site, built)
    told(summaries["arch"], 30, 44)
    event = run(ae, site, "plan", *built)[-1]
    found = [(one["code"], one["name"]) for one in event["findings"]]
    assert event["event"] == "finished" and found == [("AE5007", "arch")], event
    owners = {
        (cell["owner"] or {}).get("element") for cell in planned_cells(site / event["path"])
    }
    assert "arch" not in owners, owners


def a_tunnel_over_a_shorter_road(ae, site):
    """Positions hold the stretch of another kind of structure as they hold a bridge's."""
    ends = ("from_at = [22, -57, 16]", "to_at = [28, -57, 16]")
    declare(site, carrier=structure("viaduct", "type = std_bored", *ends, kind="test_tunnel"))
    (assembly(site) / "road.ae").write_text(STRAIGHT_ROAD)
    edit(world_file(site), '"structurefixture"]', '"structurefixture", "walltunnelfixture"]')
    inputs = inputs_with_the_kit_blocks(site)

    def tunnel():
        event, directory = settle(ae, site, inputs)
        assert event["findings"] == [], event
        return {
            tuple(cell["at"]): cell["to"]
            for cell in planned_cells(directory)
            if cell["owner"]["element"] == "viaduct"
        }

    before = tunnel()
    assert {x for x, _, _ in before} == set(range(22, 29)), sorted({x for x, _, _ in before})
    edit(assembly(site) / "road.ae", "[[11, -57, 16]", "[[17, -57, 16]")
    assert tunnel() == before


def a_wall_over_a_shorter_road(ae, site):
    """A wall takes its ends as positions through the shared solve, which says the station that each
    resolved to. Over a shorter road it plans the same cells."""
    # The crest follows the ground beside the wall, which is kept well under the deck here.
    wall = (
        "type = std_headwall",
        "ground = -60",
        "from_at = [22, -57, 16]",
        "to_at = [28, -57, 16]",
    )
    declare(site, carrier=structure("viaduct", *wall, kind="test_wall"))
    inputs = straighten_the_road(site)

    def walled(first):
        summary = solve_all(ae, site, inputs)["viaduct"]
        assert summary.startswith("7 stations, "), summary
        told(summary, first, first + 6)
        return planned_of(ae, site, inputs, "viaduct")

    before = walled(11)
    assert {x for x, _, _ in before} == set(range(22, 29)), sorted({x for x, _, _ in before})
    edit(assembly(site) / "road.ae", "[[11, -57, 16]", "[[17, -57, 16]")
    assert walled(5) == before


ENDS_CHECKS = tuple(
    map(
        on_private_site,
        (
            a_road_that_changes_before_a_bridge,
            what_the_tools_write_over_a_road_that_changes,
            a_road_that_grows_before_a_built_bridge,
            a_tunnel_over_a_shorter_road,
            a_wall_over_a_shorter_road,
        ),
    )
)
