"""The cases of the long span gate against the real runtime: the arch, the truss and the suspension
bridge of the shipped types over water.

Each is the design of the gate case of the same name, solved in two sites to the same bytes, planned
and held to what the gate refuses in a plan. It is then built into the simulated world and solved
once more. What an arch or a truss has to show is measured in the planned blocks. That the game's
water stays where it is, and that a rollback gives back every cell, is for the live gate to show.
"""

import json

from fixture_acceptance import solved_payload
from fixture_ae import run
from fixture_bridge import CHECKED
from fixture_capture import AIR, planned_cells, save_capture
from fixture_kits import with_hand_built
from fixture_publication import private_site
from fixture_viaduct import plan, prepare, runs, saved, solve
from gate_capture import SOURCE, Capture
from gate_cases import CASES
from gate_engine import Plan, planned_elements
from gate_run import check_plan
from proof.terrain import registry
import shipped_kits

BRIDGE = "span"
DECK = 8
CENTER = 24
IRON = "minecraft:iron_bars"
WOOD = "minecraft:stripped_spruce_log"
WALL = "minecraft:stone_brick_wall"
# The outer column of each rib of the arch, the column that the hangers of the arch and of the
# suspension bridge stand in on one side, and the ends of both lines.
RIB_Z = (19, 29)
HANGER_Z = 20
LINE = (11, 147)


def solved(runtime, target, name):
    """A case solved in two sites and planned to the same files, then built and solved again. Gives
    the plan's cells by position, the start of the world and the bridge's summary."""
    ae = runtime / "ae"
    case = CASES[name]
    world = case.world()
    listed = registry(world, ())
    for block, states in shipped_kits.registry().items():
        listed["blocks"].setdefault(block, states)
    with private_site(target) as site, private_site(target) as again:
        answers = []
        for one in (site, again):
            prepare(one, case)
            inputs = (
                "--registry",
                save_capture(one / ".ae/registry", listed),
                "--snapshot",
                save_capture(one / ".ae/snapshots", world),
            )
            summaries = solve(ae, one, inputs)
            answers.append((inputs, summaries, saved(one), plan(ae, one, inputs)))
        assert answers[0] == answers[1], name
        inputs, summaries, _, (plan_id, files, cells) = answers[0]
        assert summaries[BRIDGE].endswith(CHECKED), summaries
        elements = planned_elements(site, json.loads(files["manifest.json"]))
        check_plan(case, Plan(plan_id, cells, files, elements))
        settles(ae, site, inputs, cells)
    start = Capture(world)
    return {tuple(cell["at"]): cell for cell in cells}, start, summaries[BRIDGE]


def settles(ae, site, inputs, cells):
    """Once the plan stands in the world, another solve saves the same bridge and has nothing to
    plan. The solved file also lists the cells the solve read, which hold other blocks now, so the
    solver's own part of it is compared."""

    def own():
        return [solved_payload(site, BRIDGE, member) for member in ("solved", "formation")]

    before = own()
    built = with_hand_built(site, inputs, {tuple(cell["at"]): cell.get("to", AIR) for cell in cells})
    solve(ae, site, built)
    assert own() == before, site
    event = run(ae, site, "plan", *built)[-1]
    # A plan with nothing to do says of each element that it wrote nothing.
    assert {one["code"] for one in event["findings"]} == {"AE5007"}, event
    assert planned_cells(site / event["path"]) == [], event


def blocks(cells):
    return {at: cell["to"]["block"] for at, cell in cells.items() if "to" in cell}


def every(places, first, last, step):
    """The places stand at one spacing from the first to the last, with none missing or added."""
    assert sorted(places) == list(range(first, last + 1, step)), sorted(places)


def mirrored(held, axis, twice):
    """Each block has the same block across from it. `twice` is the two places' sum. The measures
    of one side then hold for the other."""
    for at, block in held.items():
        across = list(at)
        across[axis] = twice - at[axis]
        assert held.get(tuple(across)) == block, (at, block, held.get(tuple(across)))


def leaves_the_water(cells, start):
    wet = [at for at in cells if start.state(at) == SOURCE]
    assert not wet, wet[:4]


def through_arch(runtime, target):
    """Ribs 3 deep, hangers every 4 stations where the ribs are over the deck, beams under it every
    8, posts at its ends, and beams between the ribs over the road, with no block in the water."""
    cells, start, summary = solved(runtime, target, "through-arch")
    assert summary.startswith("1 span of "), summary
    leaves_the_water(cells, start)
    held = blocks(cells)
    first, last = LINE
    mirrored(held, 2, 2 * CENTER)
    mirrored(held, 0, first + last)

    # Straight down at a station a rib is 3 deep, and more where it is steep. Its middle is flat.
    crown = max(y for _, y, z in held if z in RIB_Z)
    for z in RIB_Z:
        middle = (first + last) // 2
        assert runs(y for x, y, across in held if (x, across) == (middle, z))[-1] == (
            crown - 2,
            crown,
        ), z
        for x in range(first, last + 1):
            deep = [low_high for low_high in runs(y for a, y, c in held if (a, c) == (x, z))]
            assert max(high - low + 1 for low, high in deep) >= 3, (x, z, deep)

    hangers = {x for (x, y, z), block in held.items() if (y, z, block) == (DECK + 2, HANGER_Z, IRON)}
    every(hangers, 27, 131, 4)
    every({x for x, y, z in held if (y, z) == (DECK - 1, CENTER)}, first, last, 8)
    # A post stands where the rib is a clear way under the deck, which here is at the ends only.
    posts = {x for (x, y, z), block in held.items() if (y, z, block) == (3, HANGER_Z, WALL)}
    assert posts == set(LINE), posts
    over = {x for x, y, z in held if z == CENTER and y > DECK + 1}
    assert over == {45, 56, 68, 79, 90, 102, 113}, sorted(over)


def truss(runtime, target):
    """Two trusses with a beam under the deck every 6 stations, over the channel in one span."""
    cells, start, summary = solved(runtime, target, "truss")
    assert summary.startswith("1 span of 60 stations."), summary
    leaves_the_water(cells, start)
    held = blocks(cells)
    mirrored(held, 2, 2 * CENTER)
    every({x for x, y, z in held if (y, z) == (DECK - 1, CENTER)}, 12, 84, 6)
    assert {z for (_, _, z), block in held.items() if block == WOOD} == {19, 29}
    # Two steep members rise in each panel of 6 stations and meet in its middle.
    web = {(x, y) for (x, y, z), block in held.items() if (z, block) == (19, WOOD)}
    every({x for x, y in web if y == DECK + 6}, 15, 81, 6)
    feet = {x for x, y in web if y == DECK + 2}
    assert feet == {x for low in range(12, 84, 6) for x in (low + 1, low + 5)}, sorted(feet)


def suspension(runtime, target):
    """Two towers in the water, hangers from the cables on both sides and beams under the deck every
    8 stations. The towers' footings and legs take the place of water, and no other cell does."""
    cells, start, summary = solved(runtime, target, "suspension")
    assert summary.startswith("3 spans, the longest "), summary
    wet = {at for at in cells if start.state(at) == SOURCE}
    named = set(CASES["suspension"].water_displaced)
    assert wet == named, (sorted(wet - named)[:4], sorted(named - wet)[:4])
    held = blocks(cells)
    first, last = LINE
    mirrored(held, 2, 2 * CENTER)
    every({x for x, y, z in held if (y, z) == (DECK - 1, CENTER)}, first, last, 8)
    # Near the ends of the line the cables themselves come down to this height.
    low = {
        x
        for (x, y, z), block in held.items()
        if (y, z, block) == (DECK + 1, HANGER_Z, IRON) and 20 < x < 138
    }
    side = {*range(24, 37, 4), 41}
    assert low == {*side, *range(49, 110, 4), *(first + last - x for x in side)}, sorted(low)


# Each has sites of its own, so they can run side by side.
LONG_GATE_CHECKS = (through_arch, truss, suspension)
