"""Types whose guides go through points, against the real runtime.

A bridge with an S-curved guide, a wall with a stepped one, a bridge with a pointed arch and a
bridge with a guide that swings outward, each on a straight and on a curved line over flat ground,
and the S-curved one once more on a line that climbs around a curve. `tests/guide-goldens` holds
the blocks of the level ones as `type_goldens` writes those of the types.
`./gradlew writeTypeGoldens` writes them again.
"""

from fixture_acceptance import STRUCTURE_FILES, accept_solution, solved_payload
from fixture_ae import solve_stale
from fixture_bridge import (
    BRIDGE_FILES,
    CHECKED,
    CLIMB,
    DECK_BLOCKS,
    bridge,
    climbing_line,
    climbing_site,
    plan_climbing,
    pool_selectors,
    solve_and_accept,
)
from fixture_capture import planned_cells, save_capture
from fixture_parallel import on_private_site
from fixture_publication import private_site
from fixture_road import ROAD_FILES
from fixture_runtime import ROOT
from fixture_world import assembly, create, state
from gate_capture import STONE, flat_capture
import type_cases
import type_goldens

GOLDENS = ROOT / "tests/guide-goldens"
KIT = "plain_stone"
# The arch and the wall's steps stand well over the line.
TOP = type_cases.BED + 30

TYPES = """
bridge_type guide_s {
  guides = [
    { name = edge side = both },
    { name = bow side = both across = 1 join = smooth part = chord }
  ]
  points = [
    { guide = bow at = 0 },
    { guide = bow at = 1/4 },
    { guide = bow at = 3/4 up = 6 across = 3 },
    { guide = bow at = 1 up = 6 across = 3 }
  ]
  supports = [ { part = pier every = 8 footing = footing } ]
  slots = [
    { name = parapet follows = edge up = 1 },
    { name = post follows = bow up = 1 every = 4 }
  ]
}

wall_type guide_steps {
  part = wall
  coping = coping
  footing = footing
  guides = [ { name = gable side = right base = top up = 1 join = steps part = band } ]
  points = [
    { guide = gable at = 0 },
    { guide = gable at = 1/5 up = 2 },
    { guide = gable at = 2/5 up = 4 across = 1 },
    { guide = gable at = 3/5 up = 2 },
    { guide = gable at = 4/5 }
  ]
  slots = [ { name = cap follows = gable up = 1 } ]
}

bridge_type guide_pointed {
  max_span = 96
  guides = [
    { name = edge side = both },
    { name = arch side = both across = 1 part = rib }
  ]
  points = [
    { guide = arch at = 0 },
    { guide = arch at = 1/8 up = 6 },
    { guide = arch at = 1/4 up = 10 },
    { guide = arch at = 3/8 up = 13 },
    { guide = arch at = 1/2 up = 15 },
    { guide = arch at = 5/8 up = 13 },
    { guide = arch at = 3/4 up = 10 },
    { guide = arch at = 7/8 up = 6 },
    { guide = arch at = 1 }
  ]
  supports = [
    { part = bearing at = 0 to = arch side = both footing = footing },
    { part = bearing at = 1 to = arch side = both footing = footing }
  ]
  braces = [ { brace = hanger from = arch to = edge where = above every = 4 } ]
  slots = [ { name = parapet follows = edge up = 1 } ]
}

bridge_type guide_flare {
  guides = [
    { name = edge side = both },
    { name = flare side = both across = 1 join = smooth part = chord }
  ]
  points = [
    { guide = flare at = 0 },
    { guide = flare at = 1/4 },
    { guide = flare at = 1/2 across = 4 },
    { guide = flare at = 3/4 },
    { guide = flare at = 1 }
  ]
  supports = [ { part = pier at = 1/2 to = flare side = both across = 1 footing = footing } ]
  braces = [ { brace = crossbeam from = edge to = flare every = 4 } ]
  slots = [
    { name = parapet follows = edge up = 1 },
    { name = rail follows = flare up = 1 }
  ]
}
"""

# As `type_cases.TYPES` gives them: how long each line is, how high and how much room it has.
SHAPES = {
    "guide_s": type_cases.Shape("bridge", 32, 20, 8, 6, 9),
    "guide_steps": type_cases.Shape("wall", 20, 14, 8, 6, 6, ("top = line",)),
    "guide_pointed": type_cases.Shape("bridge", 32, 20, 8, 6, 8),
    "guide_flare": type_cases.Shape("bridge", 32, 20, 8, 6, 10),
}


def cases():
    return [case for case in type_cases.cases(SHAPES) if case.kit == KIT]


def prepare(site, found):
    """Put the types and their cases in an installed site and give the plan's inputs."""
    for design in assembly(site).glob("*.ae"):
        if design.is_file():
            design.unlink()
    last_x, last_z = type_cases.extent(found)
    bounds = type_cases.bounds(found).replace(
        f"max = [{last_x}, {type_cases.TOP}, {last_z}]", f"max = [{last_x}, {TOP}, {last_z}]"
    )
    create(site, type_cases.WORLD, list(type_cases.COMPONENTS), bounds)
    (assembly(site) / "types.ae").write_text(TYPES + "\n".join(map(type_cases.design, found)))

    wide, deep = last_x // 16 + 3, last_z // 16 + 3
    bed = type_cases.BED
    rock = ((-16, bed - 2, -16), ((wide - 1) * 16 - 1, bed, (deep - 1) * 16 - 1))
    registry = save_capture(state(site) / "registry", type_cases.registry())
    ground = flat_capture(-1, -1, wide, deep, [(rock, STONE)])
    snapshot = save_capture(state(site) / "snapshots", ground)
    return ("--registry", registry, "--snapshot", snapshot)


def results(ae, site):
    """Solve every case, plan with no finding and give the golden text of each."""
    found = cases()
    inputs = prepare(site, found)
    # Bridges and walls are solved the shared way, which writes a formation too.
    shared = ("bridge", "wall")
    members = {case.name: STRUCTURE_FILES for case in found if case.shape.kind in shared}
    said = {}
    for name, result in solve_stale(ae, site, inputs, timeout=type_goldens.TIMEOUT).items():
        assert result["outcome"] == "done" and result["refused"] is None, (name, result)
        files = ROAD_FILES if name.endswith("_road") else members.get(name, "solved")
        accept_solution(site, result, name, files, "types.ae")
        said[name] = result["report"]["summary"]

    cells = {}
    for cell in planned_cells(type_goldens.plan(ae, site, inputs)):
        assert cell["kind"] == "write", cell
        cells.setdefault(cell["owner"]["element"], []).append(cell)
    assert sorted(cells) == sorted(case.name for case in found), sorted(cells)
    return {
        case.name: type_goldens.golden(
            case,
            cells[case.name],
            type_goldens.slots(solved_payload(site, case.name, "solved")),
            said[case.name],
        )
        for case in found
    }


def a_guide_through_points_on_a_climbing_curve(runtime, target):
    """A guide that goes through points follows the deck up the line of the proof case
    `climbing-curve`. Every check passes, among them that the deck is continuous, and the plan has no
    finding."""
    ae = runtime / "ae"
    members = (*climbing_line("path"), "width = 9", "type = guide_s")
    designs = {"arch": ("bridge.ae", BRIDGE_FILES)}
    with private_site(target) as site:
        climbing_site(site, TYPES + bridge("arch", members))
        inputs = pool_selectors(site, CLIMB.world())
        summaries = solve_and_accept(ae, site, inputs, designs)
        assert summaries["arch"].endswith(CHECKED), summaries
        _, blocks = plan_climbing(ae, site, inputs)

    for x, y, z in (CLIMB.points["corners"][0], CLIMB.points["corners"][-1]):
        height = max(
            at[1]
            for at, block in blocks.items()
            if (at[0], at[2]) == (x, z) and block in DECK_BLOCKS
        )
        assert height == y, (x, z, height, y)


def assert_goldens(produced):
    stored = {path.stem: path.read_text() for path in GOLDENS.glob("*.txt")}
    assert stored.keys() == produced.keys(), (sorted(stored), sorted(produced))
    changed = [
        f"{name}, {type_goldens.first_difference(stored[name], text)}"
        for name, text in sorted(produced.items())
        if stored[name] != text
    ]
    assert not changed, "\n".join(
        ["Golden results changed. Run ./gradlew writeTypeGoldens and read the diff.", *changed]
    )


def solve_guides_through_points(ae, site):
    assert_goldens(results(ae, site))
    print(f"solved and planned the guides through points: {len(cases())} golden results")


def write_goldens(runtime, target):
    with private_site(target) as site:
        produced = results(runtime / "ae", site)
    GOLDENS.mkdir(exist_ok=True)
    for path in GOLDENS.glob("*.txt"):
        path.unlink()
    for name, text in produced.items():
        (GOLDENS / (name + ".txt")).write_text(text)
    print(f"wrote {len(produced)} golden results to {GOLDENS}")


GUIDE_CHECKS = (
    on_private_site(solve_guides_through_points),
    a_guide_through_points_on_a_climbing_curve,
)
