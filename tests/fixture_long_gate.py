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
# The arch of plain stone: the columns of a rib's two blocks and of what hangs on it, and its ends.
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


def spacing(places):
    """The one distance between neighbors."""
    ordered = sorted(places)
    found = {after - before for before, after in zip(ordered, ordered[1:])}
    assert len(found) == 1, ordered
    return found.pop()


def leaves_the_water(cells, start):
    wet = [at for at in cells if start.state(at) == SOURCE]
    assert not wet, wet[:4]


def through_arch(runtime, target):
    """Ribs 3 deep, hangers every 4 stations over the deck, and beams under it every 8, with no
    block in the water."""
    cells, start, summary = solved(runtime, target, "through-arch")
    assert summary.startswith("1 span of "), summary
    leaves_the_water(cells, start)
    held = blocks(cells)
    first, last = LINE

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
    assert spacing(hangers) == 4, sorted(hangers)
    beams = {x for x, y, z in held if (y, z) == (DECK - 1, CENTER)}
    assert spacing(beams) == 8 and (min(beams), max(beams)) == LINE, sorted(beams)


def truss(runtime, target):
    """Two trusses with a beam under the deck every 6 stations, over the channel in one span."""
    cells, start, summary = solved(runtime, target, "truss")
    assert summary.startswith("1 span of 60 stations."), summary
    leaves_the_water(cells, start)
    held = blocks(cells)
    beams = {x for x, y, z in held if (y, z) == (DECK - 1, CENTER)}
    assert spacing(beams) == 6, sorted(beams)
    webs = {z for (_, _, z), block in held.items() if block == WOOD}
    assert webs == {19, 29}, webs


def suspension(runtime, target):
    """Two towers in the water. Their footings and legs take the place of water, and no other cell
    of the plan does."""
    cells, start, summary = solved(runtime, target, "suspension")
    assert summary.startswith("3 spans, the longest "), summary
    wet = {at for at in cells if start.state(at) == SOURCE}
    named = set(CASES["suspension"].water_displaced)
    assert wet == named, (sorted(wet - named)[:4], sorted(named - wet)[:4])


# Each has sites of its own, so they can run side by side.
LONG_GATE_CHECKS = (through_arch, truss, suspension)
