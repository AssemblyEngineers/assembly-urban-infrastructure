"""The kind `bridge` against the real runtime, over a world of its own.

The ground is two terraces with a gorge between them, 11 blocks down. The gorge is wide along the
low z and narrow along the high z, and a river with seagrass in its bed runs along the lowest z.
"""

import json

from fixture_acceptance import accept_solution
from fixture_ae import run, solve_stale
from fixture_capture import (
    CHUNKS_X,
    CHUNKS_Z,
    HEIGHT,
    MIN_Y,
    PLANE,
    SOIL_DEPTH,
    family,
    save_capture,
    world,
)
from fixture_publication import private_site
from fixture_road import ROAD_FILES
import shipped_kits

BRIDGE_FILES = ("solved", "formation")
TOP = -47
# High enough that three layers of rock lie under the soil of the bed.
FLOOR = -58
# The height of every deck: one block over the terraces.
DECK = -46
NARROW_FROM_Z = 22
RIVER_TO_Z = 10
# The rock of the bed ends 3 blocks under its highest soil, so the lowest block of a footing is this.
FOOTED = FLOOR - SOIL_DEPTH + 1
# How the review of a solved bridge ends: the rows of the check that ran.
CHECKED = (
    " Checked: supports_reach_bearing, nothing_floats, deck_is_continuous, clearance_below,"
    " cells_allowed, inside_declared_box, removals_allowed, water_unchanged."
)
ROAD = f"""test_road road {{
  line = [[2, {DECK}, 16], [29, {DECK}, 16]]
  radius = []
  width = 5
  kit = "kits/road.aekit"
}}
"""
EARTHWORK = """earthwork {name} {{
  areas = [{{ box = {{ min = [{west}, -64, 22] max = [{east}, 8, 30] }} }}]
  cut_slope = 1
  fill_slope = 1
  replant = none
  fits = [arch]
}}
"""


def ground(x, z):
    """The height of the highest block of the ground, the river's bed included."""
    first, last = (3, 28) if z < NARROW_FROM_Z else (9, 21)
    return TOP if x <= first or x >= last else FLOOR


def block_at(x, y, z):
    top = ground(x, z)
    if y <= top - SOIL_DEPTH:
        return "stone"
    if y <= top:
        return "dirt"
    if z <= RIVER_TO_Z and top == FLOOR:
        return {FLOOR + 1: "seagrass", FLOOR + 2: "water"}.get(y, "air")
    return "air"


def chunk(chunk_x, chunk_z):
    """One chunk as the capture keeps it: its blocks in the order they first come, and their runs
    layer by layer from the lowest, each layer in z then x."""
    blocks, runs = [], []
    for y in range(MIN_Y, MIN_Y + HEIGHT):
        for index in range(PLANE):
            block = block_at(chunk_x * 16 + index % 16, y, chunk_z * 16 + index // 16)
            if block not in blocks:
                blocks.append(block)
            entry = blocks.index(block)
            if runs and runs[-2] == entry:
                runs[-1] += 1
            else:
                runs += [entry, 1]
    return {
        "chunk": [chunk_x, chunk_z],
        "status": "ok",
        "palette": [{"block": "minecraft:" + name, "properties": {}} for name in blocks],
        "runs": runs,
    }


def selectors(site):
    """Save the gorge in place of the flat ground, with a registry that lists the kits' blocks."""
    registry, snapshot = world(site)
    registries = site / ".ae/registry"
    listed = json.loads((registries / (registry + ".json")).read_bytes())
    listed["blocks"] |= shipped_kits.registry()
    for name in ("water", "seagrass"):
        listed["blocks"].setdefault("minecraft:" + name, family(False))
    captured = json.loads((site / ".ae/snapshots" / (snapshot + ".json")).read_bytes())
    captured["chunks"] = [chunk(x, z) for z in range(CHUNKS_Z) for x in range(CHUNKS_X)]
    return (
        "--registry",
        save_capture(registries, listed),
        "--snapshot",
        save_capture(site / ".ae/snapshots", captured),
    )


def bridge(name, members):
    return f"bridge {name} {{\n" + "".join(f"  {line}\n" for line in members) + "}\n"


def own(name, z, *members, first=2, last=29, height=DECK):
    path = f"path = [[{first}, {height}, {z}], [{last}, {height}, {z}]]"
    return bridge(name, (path, "width = 5", *members))


def solve_and_accept(ae, site, inputs, designs):
    """Solve what is pending, which has to be exactly these, accept each answer and give each
    summary by element."""
    results = solve_stale(ae, site, inputs)
    assert sorted(results) == sorted(designs), results
    for name, result in results.items():
        assert result["outcome"] == "done", (name, result)
        design, members = designs[name]
        accept_solution(site, result, name, members, design)
    return {name: result["report"]["summary"] for name, result in results.items()}


def planned(ae, site, inputs):
    """Plan with no finding. Give each element's cells, the block a plan takes and the block it
    writes by position, and each bridge's report."""
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event
    plan = site / event["path"]
    cells = {}
    for page in sorted((plan / "cells").glob("*.json")):
        for cell in json.loads(page.read_bytes()):
            owner = cell["owner"]["element"]
            change = (cell["from"]["block"], cell["to"]["block"])
            cells.setdefault(owner, {})[tuple(cell["at"])] = change
    report = plan / "reports/urban_infrastructure.bridge.json"
    return cells, json.loads(report.read_bytes())


def assert_report(found, cells, placed, moved=0, skipped=0):
    removed = sum(1 for was, _ in cells.values() if was != "minecraft:air")
    expected = {
        "blocks_removed": removed,
        "supports_moved": moved,
        "supports_placed": placed,
        "supports_skipped": skipped,
    }
    assert found == expected, (found, expected)


def columns(cells, y):
    return {(x, z) for x, height, z in cells if height == y}


def assert_deck(cells, z, first=2, last=29):
    """A deck 5 wide along x, and nothing higher than its parapets."""
    deck = {(x, z + across) for x in range(first, last + 1) for across in range(-2, 3)}
    assert deck <= columns(cells, DECK), sorted(deck - columns(cells, DECK))
    assert max(height for _, height, _ in cells) == DECK + 1
    assert columns(cells, DECK + 1) <= {
        (x, z + across) for x in range(first, last + 1) for across in (-2, 2)
    }


def prepare(site, design):
    for name in ("post.ae", "road.ae", "structure.ae", "types.ae"):
        (site / name).unlink()
    (site / "bridge.ae").write_text(design)


def own_paths(runtime, target):
    """A bridge of each of the three types over the gorge, the piers in the river."""
    ae = runtime / "ae"
    with private_site(target) as site:
        prepare(
            site,
            own("piers", 5, "in_water = yes")
            + own("bents", 16, "type = std_bents")
            + own("beam", 26, "type = std_beam", first=8, last=22),
        )
        inputs = selectors(site)
        designs = {name: ("bridge.ae", BRIDGE_FILES) for name in ("piers", "bents", "beam")}
        summaries = solve_and_accept(ae, site, inputs, designs)
        assert summaries == {
            "piers": "3 spans, the longest 8 stations." + CHECKED,
            "bents": "2 spans, the longest 12 stations." + CHECKED,
            "beam": "1 span of 11 stations." + CHECKED,
        }, summaries

        cells, reports = planned(ae, site, inputs)
        assert_deck(cells["piers"], 5)
        assert_deck(cells["bents"], 16)
        assert_deck(cells["beam"], 26, first=8, last=22)
        for name, placed in (("piers", 2), ("bents", 1), ("beam", 2)):
            assert_report(reports[name], cells[name], placed)
        for name in ("piers", "bents"):
            footing = {at for at, (_, to) in cells[name].items() if to == "minecraft:cobblestone"}
            assert footing and min(y for _, y, _ in footing) == FOOTED, (name, sorted(footing))
        # The piers in the river take the place of its water and of the seagrass in its bed.
        taken = {was for was, _ in cells["piers"].values()}
        assert {"minecraft:water", "minecraft:seagrass"} <= taken, taken


def carrying_a_road(runtime, target):
    """A bridge that carries the stand-in road builds under it and no cell of its deck. It claims
    the road's deck, so the span over the gorge blocks the plan only without the bridge."""
    ae = runtime / "ae"
    with private_site(target) as site:
        prepare(site, bridge("arch", ("carries = road", "type = std_bents")))
        (site / "road.ae").write_text(ROAD)
        inputs = selectors(site)
        designs = {"road": ("road.ae", ROAD_FILES), "arch": ("bridge.ae", BRIDGE_FILES)}
        solve_and_accept(ae, site, inputs, designs)

        cells, reports = planned(ae, site, inputs)
        deck = {(x, z) for x in range(2, 30) for z in range(14, 19)}
        assert deck <= columns(cells["road"], DECK)
        assert all(y < DECK for _, y, _ in cells["arch"]), sorted(cells["arch"])[-8:]
        assert min(y for _, y, _ in cells["arch"]) == FOOTED
        assert_report(reports["arch"], cells["arch"], placed=1)

        # The solved files leave with the design, since the Engine refuses those of no element.
        for file in [site / "bridge.ae", *(site / "data/solved").glob("arch.*")]:
            file.unlink()
        event = run(ae, site, "plan", *inputs)[-1]
        assert event["event"] == "finished", event
        found = [(one["code"], one["name"], one["message"]) for one in event["findings"]]
        span = "No element carries this span of road: stations 2 to 25"
        assert found == [("AE4173", "road", span)], event["findings"]
        # The event lists the first cells of a finding and counts the rest.
        hanging = {(x, DECK, z) for x in range(4, 28) for z in range(14, 19)}
        listed = {tuple(cell) for cell in event["findings"][0]["cells"]}
        omitted = event["findings"][0]["cells_omitted"]
        assert listed <= hanging and len(listed) + omitted == len(hanging), event


def crossing_a_road(runtime, target):
    """A bridge keeps its supports off the roadway that `crosses` names, and an edit of that road
    reaches the bridge."""
    ae = runtime / "ae"
    low = (
        f"test_road road {{\n  line = [[15, {FLOOR + 1}, 12], [15, {FLOOR + 1}, 20]]\n"
        '  radius = []\n  width = 3\n  kit = "kits/road.aekit"\n}\n'
    )
    members = ("type = std_bents", "crosses = [road]")
    with private_site(target) as site:
        prepare(site, own("arch", 16, *members))
        (site / "road.ae").write_text(low)
        inputs = selectors(site)
        designs = {"road": ("road.ae", ROAD_FILES), "arch": ("bridge.ae", BRIDGE_FILES)}
        summary = solve_and_accept(ae, site, inputs, designs)["arch"]
        assert "road is in the way, with the clear height over it" in summary, summary

        cells, _ = planned(ae, site, inputs)
        roadway = {(x, z) for x in range(14, 17) for z in range(14, 19)}
        # The roadway and the clear height over it. A footing may lie in the ground under them.
        clear = range(FLOOR + 1, FLOOR + 6)
        found = sorted(at for at in cells["arch"] if (at[0], at[2]) in roadway and at[1] in clear)
        assert not found, found

        (site / "road.ae").write_text(low.replace("width = 3", "width = 5"))
        event = run(ae, site, "plan", *inputs, expect=1)[-1]
        waiting = {one["name"] for one in event["findings"]}
        assert waiting == {"road", "arch"}, event["findings"]


def earthworks_at_the_abutments(runtime, target):
    """An earthwork at each end brings the ground up to a deck that stands above the terraces, and
    the span between them stays open."""
    ae = runtime / "ae"
    height = DECK + 2
    # Over the narrow cut, where the terraces are wide enough for each earthwork to slope down.
    with private_site(target) as site:
        prepare(site, own("arch", 26, "type = std_bents", first=5, last=26, height=height))
        for name, west, east in (("west", 0, 9), ("east", 21, 31)):
            (site / (name + ".ae")).write_text(EARTHWORK.format(name=name, west=west, east=east))
        inputs = selectors(site)
        results = solve_stale(ae, site, inputs)
        # The bridge goes first, since each earthwork fits its formation.
        assert list(results)[0] == "arch" and sorted(results) == ["arch", "east", "west"], results
        assert all(result["outcome"] == "done" for result in results.values()), results
        accept_solution(site, results["arch"], "arch", BRIDGE_FILES, "bridge.ae")
        for name in ("east", "west"):
            accept_solution(site, results[name], name, "solved", name + ".ae")

        cells, _ = planned(ae, site, inputs)
        for name, inside, end in (("west", range(0, 10), 5), ("east", range(21, 32), 26)):
            assert {x for x, _, _ in cells[name]} <= set(inside), sorted(cells[name])
            # The ground beside the end comes up to the block under the deck.
            beside = max(y for x, y, z in cells[name] if abs(x - end) == 1 and z == 26)
            assert beside >= height - 2, (name, beside)
            # Where both would set a block, the abutment does.
            assert (end, height - 1, 26) in cells["arch"], sorted(cells["arch"])[:8]
        assert not any(10 <= x <= 20 for name in ("west", "east") for x, _, _ in cells[name])
        assert not any((12, height - 3, 26) in found for found in cells.values())


def a_changed_span(runtime, target):
    """A new span makes the bridge stale, and its review says which support moved and why."""
    ae = runtime / "ae"
    keep = f"keep = [{{ box = {{ min = [15, {FLOOR + 3}, 16] max = [16, {FLOOR + 4}, 16] }} }}]"
    with private_site(target) as site:
        prepare(site, own("arch", 16, keep))
        inputs = selectors(site)
        designs = {"arch": ("bridge.ae", BRIDGE_FILES)}
        before = solve_and_accept(ae, site, inputs, designs)["arch"]
        assert before == "3 spans, the longest 8 stations." + CHECKED, before
        first, _ = planned(ae, site, inputs)

        (site / "bridge.ae").write_text(own("arch", 16, keep, "span = 13"))
        event = run(ae, site, "plan", *inputs, expect=1)[-1]
        found = [(one["code"], one["cause"], one["name"]) for one in event["findings"]]
        assert found == [("AE3005", "stale", "arch")], event["findings"]
        after = solve_and_accept(ae, site, inputs, designs)["arch"]
        moved = " The support wanted at station 13 stands at station 11: a keep box is in the way."
        assert after == "2 spans, the longest 14 stations." + moved + CHECKED, after

        second, reports = planned(ae, site, inputs)
        assert first["arch"] != second["arch"]
        assert_report(reports["arch"], second["arch"], placed=0, moved=1)


def verify_bridges(runtime, target):
    own_paths(runtime, target)
    carrying_a_road(runtime, target)
    crossing_a_road(runtime, target)
    earthworks_at_the_abutments(runtime, target)
    a_changed_span(runtime, target)
    print("solved and planned bridges of the three types, over a road and between earthworks")
