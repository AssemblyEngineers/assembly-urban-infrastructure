"""The test wall, a kind of another component, against the real runtime over real ground.

The ground is grass on two layers of dirt over rock. It climbs from the low z toward the high z's
opposite side, and a little along x. A tree and a pond stand on the low ground beside the wall.
"""

import json

from fixture_acceptance import STRUCTURE_FILES, accept_solution
from fixture_ae import run, solve_stale
from fixture_bridge import prepare, selectors, tree
from fixture_capture import AIR, MIN_Y, PLANE, planned_cells
from fixture_kits import with_hand_built
from fixture_publication import private_site
from fixture_structure import edit
from fixture_world import assembly, state, world_file

# The layers of soil: two of dirt and one of grass.
SOIL = 3
POND = {(x, z) for x in range(14, 21) for z in range(15, 19)}


def height(x, z):
    """The height of the grass: the ground falls a block for each z over four of them, and rises
    one at x 12 and another at x 24."""
    return -59 + max(0, min(4, 14 - z)) + x // 12


def block_at(x, y, z):
    top = height(x, z)
    if y <= top - SOIL:
        return "stone"
    if (x, z) in POND and top - 2 < y <= top:
        return "water"
    if y <= top:
        return "grass_block" if y == top else "dirt"
    return "air"


# A road on the slope, and a wall that carries it.
ROAD = """road road {
  line = [[6, -56, 12], [20, -56, 12]]
  width = 3
  kit = "kits/road.aekit"
}
"""
CARRYING = """test_wall dyke {
  carries = road
  terrain = real
}
"""
# The cells of the road's deck.
ROAD_DECK = {(x, -56, z) for x in range(6, 21) for z in range(11, 14)}
# On the low ground, clear of where the wall goes.
TREE = tree(8, 20, height(8, 20), 6)


def wall(z, *members, level=-56, first=6, last=20):
    lines = (f"path = [[{first}, {level}, {z}], [{last}, {level}, {z}]]", "terrain = real", *members)
    return "test_wall dyke {\n" + "".join(f"  {line}\n" for line in lines) + "}\n"


def cells_of_capture(site, snapshot):
    """Every block of a capture with its states, by position."""
    captured = json.loads((state(site) / "snapshots" / (snapshot + ".json")).read_bytes())
    found = {}
    for chunk in captured["chunks"]:
        runs, held = chunk["runs"], chunk["palette"]
        at = 0
        for value, length in zip(runs[::2], runs[1::2]):
            for index in range(at, at + length):
                layer, rest = divmod(index, PLANE)
                x = chunk["chunk"][0] * 16 + rest % 16
                z = chunk["chunk"][1] * 16 + rest // 16
                found[x, MIN_Y + layer, z] = held[value]
            at += length
    return found


class Walled:
    """A site whose plans are built as they are accepted: each plan is written into the capture."""

    def __init__(self, ae, site):
        self.ae, self.site = ae, site
        prepare(site, "")
        (assembly(site) / "bridge.ae").unlink()
        # The fixture site names no component with a wall.
        edit(world_file(site), '"structurefixture"]', '"structurefixture", "walltunnelfixture"]')
        self.inputs = selectors(site, TREE, block_at)
        self.start = cells_of_capture(site, self.inputs[3])

    def now(self):
        return cells_of_capture(self.site, self.inputs[3])

    def build(self, design):
        """Solve `design`, accept it, plan it and write the plan into the capture. Give the block
        that the plan takes and the block that it writes by position."""
        (assembly(self.site) / "dyke.ae").write_text(design)
        results = solve_stale(self.ae, self.site, self.inputs)
        assert list(results) == ["dyke"], results
        assert results["dyke"]["outcome"] == "done", results
        accept_solution(self.site, results["dyke"], "dyke", STRUCTURE_FILES)
        placed, cells, stands = self.planned()
        for at, content in placed.items():
            assert cells[at][0] == stands[at]["block"], (at, cells[at], stands[at])
        self.inputs = with_hand_built(self.site, self.inputs, placed)
        return cells

    def planned(self):
        event = run(self.ae, self.site, "plan", *self.inputs)[-1]
        assert event["event"] == "finished" and event["findings"] == [], event
        placed, cells = {}, {}
        for cell in planned_cells(self.site / event["path"]):
            at = tuple(cell["at"])
            placed[at] = cell.get("to", AIR)
            cells[at] = (cell["from"]["block"], placed[at]["block"])
        return placed, cells, self.now()


def differences(one, other):
    """The first cells that two captures hold different blocks at."""
    assert one.keys() == other.keys()
    return [(at, one[at], other[at]) for at in sorted(one) if one[at] != other[at]][:8]


def a_wall_on_real_ground(runtime, target):
    """A wall on real ground replaces the soil down to the rock under it. When it moves, what stands
    is the wall as it is built there alone. When its design claims none of those cells any more,
    every cell there is as it was before the wall."""
    ae = runtime / "ae"
    with private_site(target) as site:
        world = Walled(ae, site)
        first = world.build(wall(12))
        taken = {was for was, _ in first.values()}
        assert {"minecraft:grass_block", "minecraft:dirt", "minecraft:air"} <= taken, taken
        assert "minecraft:water" not in taken, taken
        # A footing is level with the foot of the wall that it widens, so uphill of it the footing
        # is cut a block into the rock. Nothing else takes rock.
        rock = {to for was, to in first.values() if was == "minecraft:stone"}
        assert rock == {"minecraft:cobblestone"}, rock
        assert not first.keys() & TREE.keys(), sorted(first.keys() & TREE.keys())
        lowest = {}
        for x, y, z in first:
            lowest[x, z] = min(y, lowest.get((x, z), y))
        # Its columns end at the rock under each, not at the floor of the site as on the stand-in.
        assert all(y >= height(x, z) - SOIL for (x, z), y in lowest.items()), lowest
        assert any(y == height(x, z) - SOIL + 1 for (x, z), y in lowest.items()), lowest
        assert any(y > height(x, z) for x, y, z in first), sorted(first)[:8]

        moved = wall(13, first=9, last=23)
        second = world.build(moved)
        given = {at for at, (_, to) in second.items() if world.now()[at] == world.start[at]}
        assert given & first.keys(), sorted(second)[:8]
        with_wall = world.now()

        # A wall cannot be written to set no block, so it is taken away from the slope altogether, to
        # stand on the low ground behind the tree and the pond.
        away = wall(27, "top = line", level=-55)
        third = world.build(away)
        stands = {at for at, block in world.now().items() if block != world.start[at]}
        assert stands and not stands & (first.keys() | second.keys()), sorted(stands)[:8]
        # Every other cell is as it was before the wall, the ones it held among them.
        assert stands <= third.keys(), sorted(stands - third.keys())[:8]
        assert all(z > 22 for _, _, z in stands), sorted(stands)[:8]
        # As after every build, the wall solves again. That solve changes nothing.
        again = solve_stale(ae, site, world.inputs)
        assert list(again) == ["dyke"], again
        accept_solution(site, again["dyke"], "dyke", STRUCTURE_FILES)
        event = run(ae, site, "plan", *world.inputs)[-1]
        assert event["event"] == "finished", event
        assert {one["code"] for one in event["findings"]} == {"AE5007"}, event
        assert planned_cells(site / event["path"]) == [], event

    # What stood after the move is what the moved design builds on the ground as it was.
    with private_site(target) as site:
        alone = Walled(ae, site)
        alone.build(moved)
        assert alone.now() == with_wall, differences(alone.now(), with_wall)


def a_wall_leaves_the_deck_it_carries(runtime, target):
    """The cells of a carried deck are the host's. The test wall lays into them and says nothing of
    them, so the solve stops at the check's row on the cells a structure may take."""
    ae = runtime / "ae"
    with private_site(target) as site:
        world = Walled(ae, site)
        (assembly(site) / "road.ae").write_text(ROAD)
        (assembly(site) / "bridge.ae").write_text(CARRYING)
        event = run(ae, site, "solve", "--stale", *world.inputs, expect=1)[-1]
        dyke = event["result"]
        assert dyke["outcome"] == "stopped" and dyke["files"] == [], event
        reason = dyke["report"]["summary"]
        assert reason.startswith("The finished cells of dyke fail the check cells_allowed. "), reason
        (stop,) = dyke["report"]["stops"]
        box = stop["box"]
        assert tuple(box["min"]) in ROAD_DECK and tuple(box["max"]) in ROAD_DECK, stop


WALL_CHECKS = (a_wall_on_real_ground, a_wall_leaves_the_deck_it_carries)
