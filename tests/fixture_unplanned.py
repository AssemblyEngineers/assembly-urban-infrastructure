"""Structures nobody planned for, each with a type of its own, against the real runtime.

Each file of `fixture/unplanned` holds a type and one bridge that uses it, written in the contract of
`docs/types.md` alone. They stand on the ground of the proof case `unplanned-structures`. Each has to
solve, pass the check and plan with no finding, and each is measured for what makes it what it is.
"""

import shutil

from fixture_acceptance import accept_solution
from fixture_ae import run, solve_stale
from fixture_bridge import BRIDGE_FILES
from fixture_capture import planned_cells, save_capture
from fixture_parallel import on_private_site
from fixture_runtime import ROOT
from proof.catalog import CASES
from proof.terrain import registry
import shipped_kits

UNPLANNED = ROOT / "fixture/unplanned"
SITE = """site urban_infrastructure_unplanned {
  language = 1
  uses = ["earthworks", "urban_infrastructure"]
  dimension = "minecraft:overworld"
  bounds = { min = [0, -64, 0] max = [111, 47, 95] }
}
"""


def prepare(site):
    """The five designs and their kits, alone in the site."""
    for design in site.glob("*.ae"):
        if design.is_file():
            design.unlink()
    (site / "site.ae").write_text(SITE)
    for design in UNPLANNED.glob("*.ae"):
        shutil.copyfile(design, site / design.name)
    shutil.copytree(UNPLANNED / "data", site / "data", dirs_exist_ok=True)


def selectors(site):
    """Save the workshop ground, with a registry that lists it and the kits' blocks."""
    world = CASES["unplanned-structures"].world()
    listed = registry(world)
    for name, block in shipped_kits.registry().items():
        listed["blocks"].setdefault(name, block)
    return (
        "--registry",
        save_capture(site / ".ae/registry", listed),
        "--snapshot",
        save_capture(site / ".ae/snapshots", world),
    )


def built(cells):
    """The blocks a plan writes that are not air, by position."""
    return {
        tuple(cell["at"]): cell["to"]["block"].removeprefix("minecraft:")
        for cell in cells
        if cell["to"]["block"] != "minecraft:air"
    }


def assert_covered(blocks):
    """A deck 7 wide along x at y 7, from x 34 to 61 about z 16. Boarded walls stand one column
    outside it, a roof of shingles covers every station, the road under it is clear, and at each
    frame a pair of rafters climbs from the plates to the ridge."""
    stations, deck, z = range(34, 62), 7, 16
    for x in stations:
        for side in (-1, 1):
            walls = {blocks.get((x, deck + up, z + side * 4)) for up in range(3)}
            assert walls == {"dark_oak_planks"}, (x, side, walls)
            shingles = [(across, 10 - across) for across in range(1, 6)]
            for across, up in shingles:
                found = blocks.get((x, deck + up, z + side * across))
                assert found == "stone_brick_stairs", (x, side, across, found)
        assert blocks.get((x, deck + 9, z)) == "stripped_spruce_log", x
        assert blocks.get((x, deck + 10, z)) == "stone_brick_slab", x
        road = [(x, deck + up, z + across) for up in range(1, 5) for across in range(-3, 4)]
        assert not [at for at in road if at in blocks], (x, "the road is not clear")

    # A rafter runs one block under the shingles, and a joint fills under each of its steps. The
    # lowest joint is where the tie beam runs. The top step shares a face with the king post, which
    # stands under the ridge.
    frames = [x for x in stations if (x, deck + 7, z + 2) in blocks]
    assert len(frames) == 8 and frames[0] == 34 and frames[-1] == 61, frames
    for x in frames:
        assert all((x, deck + 5, z + across) in blocks for across in range(-4, 5)), (x, "no tie")
        wood = "dark_oak_" if x in (stations[0], stations[-1]) else "spruce_"
        for side in (-1, 1):
            for across, up in ((3, 6), (2, 6), (2, 7), (1, 7), (1, 8)):
                # A gable's boards take the two inner steps of its own rafters.
                wanted = wood if (across, up) in ((2, 6), (1, 7)) else "spruce_"
                at = (x, deck + up, z + side * across)
                assert blocks.get(at, "").startswith(wanted), (at, blocks.get(at))
        inner = "dark_oak_planks" if x in (stations[0], stations[-1]) else "stripped_spruce_log"
        assert blocks[(x, deck + 8, z)] == inner, (x, "nothing under the ridge")


# Each structure: its design file, its element and what has to be true of its blocks.
STRUCTURES = (
    ("covered.ae", "mill_crossing", assert_covered),
)


def unplanned_structures(ae, site):
    """Every one solves and passes the check, and all of them plan together with no finding."""
    prepare(site)
    inputs = selectors(site)
    results = solve_stale(ae, site, inputs)
    assert sorted(results) == sorted(name for _, name, _ in STRUCTURES), results
    for design, name, _ in STRUCTURES:
        result = results[name]
        assert result["outcome"] == "done", (name, result)
        accept_solution(site, result, name, BRIDGE_FILES, design)

    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event
    cells = {}
    for cell in planned_cells(site / event["path"]):
        cells.setdefault((cell["owner"] or {}).get("element"), []).append(cell)
    for _, name, measure in STRUCTURES:
        measure(built(cells[name]))
    print(f"solved and planned {len(STRUCTURES)} structures nobody planned for")


UNPLANNED_CHECKS = (on_private_site(unplanned_structures),)
