"""Structures nobody planned for, each with a type of its own, against the real runtime.

Each file of `fixture/unplanned` holds a type and one bridge that uses it, written in the contract of
`docs/types.md` alone. They stand on the ground of the proof case `unplanned-structures`. Each has to
solve, pass the check and plan with no finding that blocks, and each is measured for what makes it
what it is.
"""

import json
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


def assert_buttressed(blocks):
    """A walk at y 22 along x, on a wall 3 wide about z 44 from the ground up. Eight piers stand
    clear of it at z 50 and 51, and from each a buttress leans up to the wall 7 blocks higher, with
    nothing under it."""
    stations, walk, z, ground = range(16, 97), 22, 44, 6
    for x in stations:
        wall = [(x, y, z + across) for y in range(ground + 1, walk) for across in (-1, 0, 1)]
        assert not [at for at in wall if at not in blocks], (x, "the wall has a hole")

    piers = [x for x in stations if (x, ground + 1, z + 7) in blocks]
    assert len(piers) == 16, piers
    for x in piers:
        column = range(ground + 1, walk)
        top = max(y for y in column if blocks.get((x, y, z + 6)) == "stone_bricks")
        assert top == 13, (x, top)
        gap = [(x, y, z + across) for y in range(ground + 1, top + 1) for across in (2, 3, 4)]
        assert not [at for at in gap if at in blocks], (x, "the pier does not stand clear")
        # The leaning member climbs at each column between the pier and the wall.
        steps = [
            max(y for y in column if blocks.get((x, y, z + across), "").endswith("_stairs"))
            for across in (6, 5, 4, 3, 2)
        ]
        assert steps == [15, 16, 17, 19, 20], (x, steps)
        assert (x, 20, z + 1) in blocks, (x, "short of the wall")


def neighbors(at):
    """The six blocks that share a face with one."""
    x, y, z = at
    return ((x - 1, y, z), (x + 1, y, z), (x, y - 1, z), (x, y + 1, z), (x, y, z - 1), (x, y, z + 1))


def runs(numbers):
    """The unbroken runs of some numbers, in order."""
    found = []
    for number in sorted(numbers):
        if found and number <= found[-1][-1] + 1:
            found[-1].append(number)
        else:
            found.append([number])
    return found


def assert_fan(blocks):
    """A deck 7 wide at y 7 about z 80, and a pylon leg beside each edge a third of the way along.
    Seven cables run on each side, unbroken from the top of a leg to the girder at the deck."""
    deck, z = 7, 80
    cables = {at for at, block in blocks.items() if block == "chain"}
    top = max(y for _, y, _ in blocks)
    legs = {x for x, y, _ in blocks if y == top}
    assert top == 32 and len(legs) == 3 and legs == set(range(39, 42)), (top, legs)
    assert not [at for at in cables if at[1] <= deck], "a cable is under the deck"

    for side in (-1, 1):
        mine = {at for at in cables if (at[2] - z) * side > 0}
        # A leg is the two columns outside the girder's, so only its blocks are that far out.
        reached = [
            at for at in mine
            if any(
                (near[2] - z) * side >= 5 and near[1] > deck and blocks.get(near) == "white_concrete"
                for near in neighbors(at)
            )
        ]
        assert reached and max(y for _, y, _ in reached) >= top - 1, (side, "no cable at the top")
        connected = set(reached)
        while reached:
            for near in neighbors(reached.pop()):
                if near in mine and near not in connected:
                    connected.add(near)
                    reached.append(near)
        assert connected == mine, (side, "a cable does not reach the pylon", mine - connected)

        girder = z + side * 4
        assert all(blocks.get((x, deck, girder)) == "white_concrete" for x in range(8, 104)), side
        ends = runs({x for x, y, at_z in connected if y == deck + 1 and at_z == girder})
        assert len(ends) == 7, (side, ends)
        # Three hold the short span behind the pylon and four the long one before it.
        assert sum(end[-1] < 39 for end in ends) == 3 and ends[-1][-1] > 80, (side, ends)


def assert_floating(blocks):
    """A deck 7 wide at y 20 from x 24 to 71 about z 60, 14 blocks over the ground, with nothing
    under any of it, its ends included, and a tied arch over each side."""
    stations, deck, z = range(24, 72), 20, 60
    assert min(y for _, y, _ in blocks) == deck, "something is under the deck"
    for x in stations:
        assert all((x, deck, z + across) in blocks for across in range(-4, 5)), (x, "a hole")
    assert {x for x, _, _ in blocks} == set(stations)

    for side in (-1, 1):
        column = z + side * 4
        crest = {
            x: max(y for bx, y, bz in blocks if bx == x and bz == column) - deck for x in stations
        }
        assert crest[24] == 1 and crest[71] == 1 and max(crest.values()) == 10, (side, crest)
        hung = [x for x in stations if blocks.get((x, deck + 1, column)) == "chain"]
        assert len(hung) >= 9, (side, hung)
        for x in hung:
            y = deck + 1
            while blocks.get((x, y, column)) == "chain":
                y += 1
            assert blocks.get((x, y, column)) == "white_concrete", (side, x, "a hanger ends short")
    # Beams run from arch to arch over the middle, high enough to walk under.
    beams = [
        (x, y)
        for x, y, at_z in blocks
        if at_z == z and y > deck and all((x, y, z + across) in blocks for across in range(-4, 5))
    ]
    assert len(beams) >= 3 and min(y for _, y in beams) > deck + 4, sorted(beams)

    over_the_road = [
        at for at in blocks if abs(at[2] - z) <= 2 and deck < at[1] <= deck + 4
    ]
    assert not over_the_road, over_the_road


def assert_broken(blocks):
    """A deck 5 wide at y 7 from x 16 to 95 about z 91, gone from x 44 to 66. Under the gap a stump
    stands on the floor at y -10 and ends in the air, and the pier beyond the gap ends above it."""
    z, floor = 91, -10
    for x in range(16, 96):
        deck = [(x, 7, z + across) in blocks for across in range(-2, 3)]
        assert all(deck) != (44 <= x <= 66) and any(deck) == all(deck), (x, deck)
    assert not [at for at in blocks if 44 <= at[0] <= 66 and at[1] >= 7], "the gap is not open"

    def heights(x):
        return {y for bx, y, at_z in blocks if bx == x and at_z == z}

    # The stump rises from the floor to 6 blocks under the soffit, and air is left over it.
    stump = [x for x in range(44, 67) if any(y > floor for y in heights(x))]
    assert stump == [54, 55, 56], stump
    assert all(heights(x) >= set(range(floor, 1)) and max(heights(x)) == 0 for x in stump)

    # The near pier stands on rock. The far one hangs, with nothing between it and the floor.
    near, far = range(35, 38), range(74, 77)
    assert all(heights(x) >= set(range(floor, 7)) for x in near), [sorted(heights(x)) for x in near]
    below = [(x, y, z + across) for x in far for y in range(floor + 1, -4) for across in range(-3, 4)]
    assert not [at for at in below if at in blocks], "the far pier reaches down"
    assert all(heights(x) >= set(range(-4, 7)) for x in far), [sorted(heights(x)) for x in far]

    # A stub of an arch reaches out past each pier, past the end of the deck.
    for side in (-1, 1):
        for tip in (46, 65):
            assert (tip, 6, z + side) in blocks and (tip, 7, z + side) not in blocks, (tip, side)


# Each structure: its design file, its element and what has to be true of its blocks.
STRUCTURES = (
    ("covered.ae", "mill_crossing", assert_covered),
    ("buttress.ae", "rampart", assert_buttressed),
    ("fan.ae", "gorge_crossing", assert_fan),
    ("floating.ae", "sky_walk", assert_floating),
    ("broken.ae", "old_crossing", assert_broken),
)


def unplanned_structures(ae, site):
    """Every one solves and passes the check, and all of them plan together."""
    prepare(site)
    inputs = selectors(site)
    results = solve_stale(ae, site, inputs)
    designs = {name: design for design, name, _ in STRUCTURES}
    assert sorted(results) == sorted(designs), results
    # In the order the jobs ran, which is the order the bridges' store takes their files.
    for name, result in results.items():
        assert result["outcome"] == "done", (name, result)
        accept_solution(site, result, name, BRIDGE_FILES, designs[name])

    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished", event
    # The Engine warns of blocks of the design's own that hang free, which the floating bridge's
    # are meant to. The warning blocks no plan.
    found = [(one["code"], one["name"]) for one in event["findings"]]
    assert found == [("AE4091", "sky_walk")], event["findings"]
    assert json.loads((site / event["path"] / "manifest.json").read_bytes())["blocking"] is False
    cells = {}
    for cell in planned_cells(site / event["path"]):
        cells.setdefault((cell["owner"] or {}).get("element"), []).append(cell)
    for _, name, measure in STRUCTURES:
        measure(built(cells[name]))
    print(f"solved and planned {len(STRUCTURES)} structures nobody planned for")


UNPLANNED_CHECKS = (on_private_site(unplanned_structures),)
