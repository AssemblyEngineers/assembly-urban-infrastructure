"""The kind `bridge` against the real runtime, over a world of its own.

The ground is two terraces with a gorge between them, 11 blocks down. The gorge is wide along the
low z and narrow along the high z, and a river with seagrass in its bed runs along the lowest z.
A case may stand trees, banks or blocks of its own in it. The cases in wide water plan over the
worlds of the gate case and of the proof case `piers-in-water`.
"""

import json
from types import SimpleNamespace

import fixture_apply
from fixture_acceptance import STRUCTURE_FILES, accept_solution, solved_payload
from fixture_ae import run, solve_stale
from fixture_capture import (
    AIR,
    CHUNKS_X,
    CHUNKS_Z,
    HEIGHT,
    MIN_Y,
    PLANE,
    SOIL_DEPTH,
    canonical,
    family,
    named,
    planned_cells,
    save_capture,
    world,
)
from fixture_kits import with_hand_built
from fixture_publication import private_site
from fixture_road import ROAD_FILES
from fixture_world import assembly, assembly_file, bindings, full, state
from gate_cases import CASES
from gate_diff import holds_fluid
from proof.catalog import CASES as PROOF_CASES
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
    " Checked: supports_reach_bearing, fixed_supports_on_bearing, supports_keep_their_size,"
    " nothing_floats,"
    " guides_are_continuous, braces_reach_both_ends, roadway_is_clear,"
    " fixed_supports_are_apart, deck_is_continuous, clearance_below, cells_allowed,"
    " inside_declared_box, removals_allowed, water_unchanged."
)
ROAD = f"""road road {{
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


# The states of the blocks of a tree, which a history needs to give one back.
TREE_STATES = {
    "oak_log": {"default": {"axis": "y"}, "properties": {"axis": ["x", "y", "z"]}},
    "oak_leaves": {
        "default": {"distance": "7", "persistent": "false", "waterlogged": "false"},
        "properties": {
            "distance": [str(step) for step in range(1, 8)],
            "persistent": ["false", "true"],
            "waterlogged": ["false", "true"],
        },
    },
}
# The captured state of each, as it grew.
GROWN = {
    "oak_log": {"axis": "y"},
    "oak_leaves": {"distance": "1", "persistent": "false", "waterlogged": "false"},
    "water": {"level": "0"},
}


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


def chunk(chunk_x, chunk_z, standing, block_at=block_at):
    """One chunk as the capture keeps it: its blocks in the order they first come, and their runs
    layer by layer from the lowest, each layer in z then x."""
    blocks, runs = [], []
    for y in range(MIN_Y, MIN_Y + HEIGHT):
        for index in range(PLANE):
            at = (chunk_x * 16 + index % 16, y, chunk_z * 16 + index // 16)
            block = standing.get(at) or block_at(*at)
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
        "palette": [
            {"block": "minecraft:" + name, "properties": GROWN.get(name, {})}
            for name in blocks
        ],
        "runs": runs,
    }


def selectors(site, standing=None, block_at=block_at, chunks_x=CHUNKS_X, chunks_z=CHUNKS_Z):
    """Save the gorge in place of the flat ground, with a registry that lists the kits' blocks.
    `standing` gives the blocks of a case's own by position, `block_at` another ground than the
    gorge and `chunks_x` and `chunks_z` how many chunks of it the site is long and wide."""
    registry, snapshot = world(site)
    registries = state(site) / "registry"
    listed = json.loads((registries / (registry + ".json")).read_bytes())
    listed["blocks"] |= shipped_kits.registry()
    for name in ("seagrass", "oak_log", "oak_leaves", "torch", "rail"):
        listed["blocks"].setdefault("minecraft:" + name, family(False))
    for name, states in TREE_STATES.items():
        listed["blocks"]["minecraft:" + name] = family(False) | {"states": states}
    # A plan can write water, so its level has to be a property of it.
    level = {"default": {"level": "0"}, "properties": {"level": list(map(str, range(16)))}}
    listed["blocks"]["minecraft:water"] = family(False) | {"states": level}
    halves = {"default": {"half": "lower"}, "properties": {"half": ["lower", "upper"]}}
    listed["blocks"]["minecraft:tall_grass"] = family(False) | {"states": halves}
    listed["blocks"].setdefault("minecraft:grass_block", family(True))
    captured = json.loads((state(site) / "snapshots" / (snapshot + ".json")).read_bytes())
    captured["box"]["count_x"] = chunks_x
    captured["box"]["count_z"] = chunks_z
    captured["chunks"] = [
        chunk(x, z, standing or {}, block_at) for z in range(chunks_z) for x in range(chunks_x)
    ]
    return (
        "--registry",
        save_capture(registries, listed),
        "--snapshot",
        save_capture(state(site) / "snapshots", captured),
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


def plan(ae, site, inputs):
    """Plan with no finding and give the plan's directory."""
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event
    return site / event["path"]


def planned(ae, site, inputs):
    return read_plan(plan(ae, site, inputs))


def read_plan(plan):
    """Give each element's cells, the block a plan takes and the block it
    writes by position, and each bridge's report. A cell that a plan only clears has no owner, so
    it is given under None."""
    cells = {}
    for page in sorted((plan / "cells").glob("*.json")):
        for cell in json.loads(page.read_bytes()):
            owner = (named(cell)["owner"] or {}).get("element")
            change = (cell["from"]["block"], cell.get("to", AIR)["block"])
            cells.setdefault(owner, {})[tuple(cell["at"])] = change
    report = plan / "reports/urban_infrastructure.bridge.json"
    return cells, json.loads(report.read_bytes())


def assert_report(found, cells, placed, moved=0, skipped=0):
    removed = sum(1 for was, _ in cells.values() if was != "minecraft:air")
    # Every block of these bridges is a full one in the river's cells, or one the registry gives no
    # state to waterlog, so each water cell they write loses its water.
    wet = {"minecraft:water", "minecraft:seagrass"}
    water = sum(1 for was, to in cells.values() if was in wet and to not in wet)
    expected = {
        "blocks_removed": removed,
        "supports_moved": moved,
        "supports_placed": placed,
        "supports_skipped": skipped,
        "water_replaced": water,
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
        (assembly(site) / name).unlink()
    (assembly(site) / "bridge.ae").write_text(design)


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
        # The piers and the bents start and end a station onto the terraces, which bear them there.
        assert summaries == {
            "piers": "3 spans, the longest 7 stations." + CHECKED,
            "bents": "2 spans, the longest 11 stations." + CHECKED,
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


def legs_in_an_s_curve(runtime, target):
    """Each leg of the bents keeps the 2 by 2 of its type in both bends of an S curve, in every
    layer under its cap."""
    ae = runtime / "ae"

    def flat(x, y, z):
        return "stone" if y <= -SOIL_DEPTH else "dirt" if y <= 0 else "air"

    design = bridge(
        "arch",
        (
            "path = [[8, 8, 16], [70, 18, 16], [70, 24, 56], [162, 39, 56]]",
            "radius = [16, 16]",
            "width = 9",
            "type = std_bents",
            'kit = "urban_infrastructure:kits/modern_concrete.aekit"',
        ),
    )
    with private_site(target) as site:
        prepare(site, design)
        declared = assembly_file(site)
        narrow = "max = [31, 8, 31]"
        assert narrow in declared.read_text()
        declared.write_text(declared.read_text().replace(narrow, "max = [175, 63, 79]"))
        inputs = selectors(site, block_at=flat, chunks_x=11, chunks_z=5)
        solve_and_accept(ae, site, inputs, {"arch": ("bridge.ae", BRIDGE_FILES)})
        directory = plan(ae, site, inputs)
        cells, reports = read_plan(directory)
        report = reports["arch"]

        written = {at: to for at, (_, to) in cells["arch"].items()}
        pier, footing = "minecraft:light_gray_concrete", "minecraft:gray_concrete"
        head = "minecraft:white_concrete"
        # A leg and the deck are of one block, and only a column of a leg stands on a footing.
        layers, tops = {}, {}
        for (x, y, z), to in written.items():
            if to != pier or written.get((x, y - 1, z)) != footing:
                continue
            while written.get((x, y, z)) == pier:
                layers.setdefault(y, set()).add((x, z))
                tops[x, z] = y
                y += 1
        # Two legs of 2 by 2 at each place, in every layer a square and no more.
        assert report["supports_skipped"] == 0, report
        assert len(tops) == 8 * report["supports_placed"], (len(tops), report)
        squares = set()
        for y, left in layers.items():
            while left:
                leg, edge = set(), [min(left)]
                while edge:
                    x, z = at = edge.pop()
                    if at in left:
                        left.remove(at)
                        leg.add(at)
                        edge += [(x - 1, z), (x + 1, z), (x, z - 1), (x, z + 1)]
                x, z = min(leg)
                square = {(x, z), (x + 1, z), (x, z + 1), (x + 1, z + 1)}
                assert leg == square, (y, sorted(leg))
                squares.add(frozenset(leg))
        # Each leg reaches its crosshead, which follows the deck and may miss a corner in a bend.
        assert len(squares) == 2 * report["supports_placed"], (len(squares), report)
        for leg in squares:
            assert len({tops[at] for at in leg}) == 1, sorted(leg)
            assert any(written.get((x, tops[x, z] + 1, z)) == head for x, z in leg), sorted(leg)

        blocks = {tuple(cell["at"]): cell["to"] for cell in planned_cells(directory)}
        contacts = [
            blocks[x, y + 1, z]
            for (x, y, z), block in written.items()
            if block == head and written.get((x, y + 1, z)) == "minecraft:smooth_stone_slab"
        ]
        assert len(contacts) == 76, len(contacts)
        assert all(
            state["properties"] == {"type": "double", "waterlogged": "false"}
            for state in contacts
        ), contacts


def close_built_gaps(runtime, target):
    """Build a bridge with the old single slabs, then solve again where they can double."""
    ae = runtime / "ae"
    design = own("arch", 16, "type = std_bents", height=DECK + 4)
    designs = {"arch": ("bridge.ae", BRIDGE_FILES)}
    with private_site(target) as site:
        prepare(site, design)
        inputs = selectors(site)
        # The first solve needs a matching history. Give its slabs only their two single forms.
        directory = state(site) / "registry"
        registry = json.loads((directory / (inputs[1] + ".json")).read_bytes())
        slab = registry["blocks"]["minecraft:polished_andesite_slab"]
        slab["states"]["properties"]["type"].remove("double")
        slab["traits"]["sturdy"] = [
            rule for rule in slab["traits"]["sturdy"] if rule["when"]["type"] != "double"
        ]
        single = ("--registry", save_capture(directory, registry), *inputs[2:])
        summary = solve_and_accept(ae, site, single, designs)
        built = {tuple(cell["at"]): cell["to"] for cell in planned_cells(plan(ae, site, single))}
        gaps = {
            (x, y, z): held
            for (x, y, z), held in built.items()
            if held["block"] == "minecraft:polished_andesite_slab" and (x, y - 1, z) in built
        }
        assert gaps
        for at, held in gaps.items():
            x, y, z = at
            below = "minecraft:stone_bricks" if x in (2, 29) else "minecraft:polished_andesite"
            assert built[x, y - 1, z]["block"] == below, at
            assert held["properties"] == {"type": "top", "waterlogged": "false"}, at
        inputs = with_hand_built(site, inputs, built)

        assert solve_and_accept(ae, site, inputs, designs) == summary
        changes = {tuple(cell["at"]): cell["to"] for cell in planned_cells(plan(ae, site, inputs))}
        assert changes.keys() == gaps.keys(), (changes, gaps)
        for at, held in changes.items():
            assert held["block"] == gaps[at]["block"], at
            assert held["properties"] == {"type": "double", "waterlogged": "false"}, at


def carrying_a_road(runtime, target):
    """A bridge that carries the stand-in road builds under it and no cell of its deck. It claims
    the road's deck, so the span over the gorge blocks the plan only without the bridge. A tall
    grass that the deck covers one half of loses the other half too."""
    ae = runtime / "ae"
    low, high = (2, DECK, 14), (2, DECK + 1, 14)
    grass = {
        at: {"block": "minecraft:tall_grass", "properties": {"half": half}}
        for at, half in ((low, "lower"), (high, "upper"))
    }
    with private_site(target) as site:
        prepare(site, bridge("arch", ("carries = road", "type = std_bents")))
        (assembly(site) / "road.ae").write_text(ROAD)
        inputs = with_hand_built(site, selectors(site), grass)
        designs = {"road": ("road.ae", ROAD_FILES), "arch": ("bridge.ae", BRIDGE_FILES)}
        solve_and_accept(ae, site, inputs, designs)

        cells, reports = planned(ae, site, inputs)
        deck = {(x, z) for x in range(2, 30) for z in range(14, 19)}
        assert deck <= columns(cells["road"], DECK)
        assert cells[None][high] == ("minecraft:tall_grass", "minecraft:air"), cells[None]
        assert all(y < DECK for _, y, _ in cells["arch"]), sorted(cells["arch"])[-8:]
        assert min(y for _, y, _ in cells["arch"]) == FOOTED
        assert_report(reports["arch"], cells["arch"], placed=1)

        # The solved files leave with the design, since the Engine refuses those of no element.
        for file in [assembly(site) / "bridge.ae", *(assembly(site) / "data/solved").glob("arch.*")]:
            file.unlink()
        event = run(ae, site, "plan", *inputs)[-1]
        assert event["event"] == "finished", event
        found = [(one["code"], one["name"], one["message"]) for one in event["findings"]]
        span = f"No element carries this span of {full('road')}: stations 2 to 25"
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
        f"road road {{\n  line = [[15, {FLOOR + 1}, 12], [15, {FLOOR + 1}, 20]]\n"
        '  radius = []\n  width = 3\n  kit = "kits/road.aekit"\n}\n'
    )
    members = ("type = std_bents", "crosses = [road]")
    with private_site(target) as site:
        prepare(site, own("arch", 16, *members))
        (assembly(site) / "road.ae").write_text(low)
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

        (assembly(site) / "road.ae").write_text(low.replace("width = 3", "width = 5"))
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
            (assembly(site) / (name + ".ae")).write_text(EARTHWORK.format(name=name, west=west, east=east))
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
        # Past each abutment the space under the deck stays as it was, terrace included.
        under = sorted(
            at
            for name in ("west", "east")
            for at in cells[name]
            if 5 < at[0] < 26 and 24 <= at[2] <= 28
        )
        assert not under, under[:8]


def a_changed_span(runtime, target):
    """A new span makes the bridge stale, and its review says which support moved and why."""
    ae = runtime / "ae"
    keep = f"keep = [{{ box = {{ min = [15, {FLOOR + 3}, 16] max = [16, {FLOOR + 4}, 16] }} }}]"
    with private_site(target) as site:
        prepare(site, own("arch", 16, keep))
        inputs = selectors(site)
        designs = {"arch": ("bridge.ae", BRIDGE_FILES)}
        before = solve_and_accept(ae, site, inputs, designs)["arch"]
        assert before == "3 spans, the longest 7 stations." + CHECKED, before
        first, _ = planned(ae, site, inputs)

        (assembly(site) / "bridge.ae").write_text(own("arch", 16, keep, "span = 13"))
        event = run(ae, site, "plan", *inputs, expect=1)[-1]
        found = [(one["code"], one["cause"], one["name"]) for one in event["findings"]]
        assert found == [("AE3005", "stale", "arch")], event["findings"]
        after = solve_and_accept(ae, site, inputs, designs)["arch"]
        moved = " The support wanted at station 13 stands at station 11: a keep box is in the way."
        assert after == "2 spans, the longest 13 stations." + moved + CHECKED, after

        second, reports = planned(ae, site, inputs)
        assert first["arch"] != second["arch"]
        assert_report(reports["arch"], second["arch"], placed=0, moved=1)


class Built:
    """A site whose plans are built as they are accepted: each plan is written into the capture,
    and `now` holds every cell that differs from the start, by position."""

    def __init__(self, ae, site, standing):
        self.ae, self.site, self.standing = ae, site, standing
        self.inputs = selectors(site, standing)
        self.now = {}

    def start(self, at):
        return "minecraft:" + (self.standing.get(at) or block_at(*at))

    def block(self, at):
        return self.now.get(at, self.start(at))

    def build(self, design):
        """Solve `design`, accept it, plan it and write the plan into the capture. Give the plan's
        cells, the block each takes and the block it writes by position."""
        (assembly(self.site) / "bridge.ae").write_text(design)
        designs = {"arch": ("bridge.ae", BRIDGE_FILES)}
        solve_and_accept(self.ae, self.site, self.inputs, designs)
        event = run(self.ae, self.site, "plan", *self.inputs)[-1]
        assert event["event"] == "finished" and event["findings"] == [], event
        placed, cells = {}, {}
        for cell in planned_cells(self.site / event["path"]):
            at, was = tuple(cell["at"]), cell["from"]["block"]
            to = cell.get("to", AIR)["block"]
            assert was == self.block(at), (at, was, self.block(at))
            cells[at] = (was, to)
            placed[at] = cell.get("to", AIR)
            self.now[at] = to
            if to == self.start(at):
                del self.now[at]
        self.inputs = with_hand_built(self.site, self.inputs, placed)
        return cells


def tree(x, z, base, height):
    """A trunk on the ground at `base` with a layer of leaves around its top and one over it."""
    top = base + height
    reach = (-2, -1, 0, 1, 2)
    leaves = {(x + dx, top, z + dz): "oak_leaves" for dx in reach for dz in reach}
    leaves[x, top + 1, z] = "oak_leaves"
    return leaves | {(x, base + up, z): "oak_log" for up in range(1, height + 1)}


def a_moved_pier(runtime, target):
    """A pier that stands elsewhere after a new solve gives back its ground in the same plan, and
    a bridge that leaves a place altogether leaves it as it was, but for a tree that it felled.
    The river's water comes back with the rest."""
    ae = runtime / "ae"
    # In the river two trees grow up through the deck at z 8, one where a pier stands and one
    # between two piers, and a third beside the deck reaches over its edge.
    felled = tree(11, 8, FLOOR, 16)
    between = tree(17, 8, FLOOR, 16)
    beside = tree(7, 13, FLOOR, 12)

    def standing(cells):
        return sorted(at for at in cells if world.block(at).startswith("minecraft:oak_"))

    def emptied(at):
        """What a felled cell holds: water where it stood in the river, and air over that."""
        return "minecraft:water" if at[1] <= FLOOR + 2 else "minecraft:air"

    with private_site(target) as site:
        prepare(site, "")
        world = Built(ae, site, felled | between | beside)
        first = world.build(own("arch", 8, "in_water = yes"))
        assert {"minecraft:water", "minecraft:seagrass"} <= {was for was, _ in first.values()}
        cut = {at for at, (was, _) in first.items() if was.startswith("minecraft:oak_")}
        trunk = {at for at, block in felled.items() if block == "oak_log"}
        passing = {at for at, block in between.items() if block == "oak_log"}
        assert trunk | passing <= cut, sorted((trunk | passing) - cut)
        # A pier stands where the first trunk did, far under the deck, and none at the second,
        # which the deck takes a block of.
        assert any(first[at][1] != "minecraft:air" for at in trunk if at[1] < DECK - 3), first
        below = {at: first[at][1] for at in passing if at[1] < DECK - 3}
        assert below == {at: emptied(at) for at in below}, below
        assert any(first[at][1] != "minecraft:air" for at in passing if at[1] >= DECK - 1), first
        kept = {at for at, block in beside.items() if block == "oak_log"}
        assert not kept & first.keys(), sorted(kept & first.keys())
        assert any(world.block(at) == "minecraft:oak_leaves" for at in beside)

        second = world.build(own("arch", 8, "in_water = yes", "span = 13"))
        back = {at for at, (_, to) in second.items() if to == world.start(at)}
        assert back, sorted(second)[:8]
        assert not standing(felled | between), standing(felled | between)
        # What the second bridge emptied and did not give back held part of a tree.
        for at, block in world.now.items():
            assert block != "minecraft:air" or at in cut, (at, world.start(at))

        world.build(own("arch", 26, "type = std_bents", first=8, last=22))
        assert not standing(felled | between), standing(felled | between)
        left = {at: block for at, block in world.now.items() if at[2] < 18}
        assert set(left) <= cut and left == {at: emptied(at) for at in left}, left


def a_moved_arch_and_a_moved_suspension_bridge(runtime, target):
    """A tree beside the deck, in the way of a rib or of a tower, is felled. When the bridge then
    moves, what stands is the bridge as it is built there alone, and only what was felled stays
    away. On this site the two places can overlap."""
    ae = runtime / "ae"
    for kind, z, to, x in (("std_arch", 16, 24, 9), ("std_suspension", 8, 23, 9)):
        standing = tree(x, z - 4 if z > 8 else z + 4, FLOOR, 17)
        trunk = {at for at, block in standing.items() if block == "oak_log"}
        with private_site(target) as site:
            prepare(site, "")
            world = Built(ae, site, standing)
            first = world.build(own("arch", z, f"type = {kind}", "in_water = yes"))
            cut = {at for at, (was, _) in first.items() if was.startswith("minecraft:oak_")}
            assert trunk <= cut, (kind, sorted(trunk - cut))
            empty = ("minecraft:air", "minecraft:water")
            assert any(first[at][1] not in empty for at in trunk), (kind, first)

            moved = own("arch", to, f"type = {kind}", "in_water = yes")
            world.build(moved)
        with private_site(target) as site:
            prepare(site, "")
            alone = Built(ae, site, standing)
            alone.build(moved)
        missing = dict(alone.now.items() - world.now.items())
        assert not missing, (kind, missing)
        left = dict(world.now.items() - alone.now.items())
        assert set(left) <= cut and set(left.values()) <= {"minecraft:air"}, (kind, left)


def over_a_hill(x, y, z):
    """Rims at both ends of the gorge and a hill between them, with no river."""
    top = TOP if x <= 3 or x >= 28 else TOP - 7 if 13 <= x <= 18 else FLOOR
    if y <= top - SOIL_DEPTH:
        return "stone"
    return "dirt" if y <= top else "air"


def arches_solved_again_save_the_same_bytes(runtime, target):
    """The JDK orders its immutable sets and maps anew at every start. A solve that reads the world
    in such an order saves other reads, and so other files, from one start to the next. Every solve
    here is a start of its own, and these two arches differed at nearly every one."""
    ae = runtime / "ae"
    design = own("arch", 9, "type = std_arch") + own("far", 16, "type = std_arch")
    designs = {name: ("bridge.ae", BRIDGE_FILES) for name in ("arch", "far")}
    saved = []
    for _ in range(3):
        with private_site(target) as site:
            prepare(site, design)
            solve_and_accept(ae, site, selectors(site, None, over_a_hill), designs)
            files = sorted(path for path in (assembly(site) / "data").rglob("*") if path.is_file())
            saved.append({path.relative_to(assembly(site)).as_posix(): path.read_bytes() for path in files})
    assert "data/solved/far.solved" in saved[0], sorted(saved[0])
    for other in saved[1:]:
        names = saved[0].keys() | other.keys()
        differing = sorted(name for name in names if saved[0].get(name) != other.get(name))
        assert not differing, differing


# std_bents with its one pier held at station 13 of the 27 between the ends.
HELD_BENTS = """bridge_type held_bents {
  guides = [{ name = edge side = both }]
  supports = [
    { part = leg at = 13/27 within = 0 side = both cap = cap cap_deep = 2 footing = footing }
  ]
  slots = [{ name = parapet follows = edge up = 1 }]
}
"""


def a_built_block_in_the_way(runtime, target):
    """A pier moves off a block that somebody built in a footing's cell, and where it has no other
    place the solve stops and names the cell. A block that changes a cell of a solved bridge stops
    the plan."""
    ae = runtime / "ae"
    design = own("arch", 16, "type = std_bents")
    # The tree stands where the deck goes, so a plan clears it.
    standing = tree(7, 16, TOP, 4)
    planks = {"block": "minecraft:oak_planks", "properties": {}}
    designs = {"arch": ("bridge.ae", BRIDGE_FILES)}
    with private_site(target) as site:
        prepare(site, design)
        inputs = selectors(site, standing)
        solve_and_accept(ae, site, inputs, designs)
        cells, _ = planned(ae, site, inputs)
        found = sorted((cells["arch"] | cells[None]).items())
        footing = min(
            (at for at, (_, to) in found if to == "minecraft:cobblestone" and 15 <= at[2] <= 17),
            key=lambda at: (at[1], at),
        )
        written = next(at for at, (was, _) in found if was == "minecraft:air")
        cleared = next(
            at for at, change in found if change == ("minecraft:oak_log", "minecraft:air")
        )

        # Solved and not yet built: a change by hand in a cell that the plan writes or clears
        # leaves nothing to apply.
        for at in (written, cleared):
            changed = with_hand_built(site, inputs, {at: planks})
            event = run(ae, site, "plan", *changed, expect=1)[-1]
            stale = [(one["code"], one["cause"], one["name"]) for one in event["findings"]]
            assert ("AE3005", "stale", "arch") in stale, (at, event["findings"])

        # Built, the bridge's own cell that somebody else filled stops the next solve.
        event = run(ae, site, "plan", *inputs)[-1]
        records = planned_cells(site / event["path"])
        placed = {tuple(one["at"]): one.get("to", AIR) for one in records}
        built = with_hand_built(site, inputs, placed | {footing: planks})
        stopped = run(ae, site, "solve", "--stale", *built, expect=1)[-1]["result"]
        summary = stopped["report"]["summary"]
        assert "changed since" in summary or "cannot replace" in summary, summary

    # Never built, the block in the footing's cell is one that nobody named. The pier stands a
    # station on, the plan leaves the planks, and the built bridge solves again with nothing to
    # plan.
    with private_site(target) as site:
        prepare(site, design)
        planked = with_hand_built(site, selectors(site, standing), {footing: planks})
        summary = solve_and_accept(ae, site, planked, designs)["arch"]
        moved = (
            "The support wanted at station 13 stands at station 14: a block there is neither known"
            " natural ground nor named in crosses.")
        assert moved in summary, summary
        cells, _ = planned(ae, site, planked)
        assert footing not in cells["arch"] | cells[None]
        built = settle_and_build(ae, site, planked, designs)
        by_name = ("arch", "--component", "urban_infrastructure", "--solver", "bridge")
        again = run(ae, site, "solve", *by_name, *built)[-1]["result"]
        assert again["outcome"] == "done", again
        accept_solution(site, again, "arch", BRIDGE_FILES, "bridge.ae")
        event = run(ae, site, "plan", *built)[-1]
        assert planned_cells(site / event["path"]) == [], event

    # A pier that may not move has no other place.
    with private_site(target) as site:
        prepare(site, HELD_BENTS + own("arch", 16, "type = held_bents"))
        planked = with_hand_built(site, selectors(site, standing), {footing: planks})
        stopped = run(ae, site, "solve", "--stale", *planked, expect=1)[-1]["result"]
        summary = stopped["report"]["summary"]
        cell = "[{}, {}, {}]".format(*footing)
        named = f"the minecraft:oak_planks at {cell} is neither known natural ground"
        assert named in summary, summary


def settle_and_build(ae, site, inputs, designs):
    """Solve what is pending, accept it and plan it with nothing found but what wrote nothing, then
    write the plan into the capture. Give the inputs of the built world."""
    for name, result in solve_stale(ae, site, inputs).items():
        assert result["outcome"] == "done", (name, result)
        design, members = designs[name]
        accept_solution(site, result, name, members, design)
    event = run(ae, site, "plan", *inputs)[-1]
    found = [one for one in event["findings"] if one["code"] not in ("AE5007", "AE5008")]
    assert event["event"] == "finished" and not found, event
    placed = {tuple(one["at"]): one.get("to", AIR) for one in planned_cells(site / event["path"])}
    return with_hand_built(site, inputs, placed)


def changes_under_a_climbing_road(runtime, target):
    """A built bridge under a road that climbs changes its supports, which the road's deck stands
    on before and after."""
    ae = runtime / "ae"
    climbing = ROAD.replace(f"[29, {DECK}, 16]", f"[29, {DECK + 2}, 16]")
    designs = {"road": ("road.ae", ROAD_FILES), "arch": ("bridge.ae", BRIDGE_FILES)}
    with private_site(target) as site:
        prepare(site, "")
        (assembly(site) / "road.ae").write_text(climbing)
        inputs = selectors(site)
        for members in (("type = std_piers",), ("type = std_bents",), ("span = 6",)):
            design = bridge("arch", ("carries = road", *members))
            (assembly(site) / "bridge.ae").write_text(design)
            inputs = settle_and_build(ae, site, inputs, designs)


def changes_under_torches(runtime, target):
    """A bridge that changes its supports and its ends leaves the torches on its deck, which the
    new ones hold again. One that moves away from them counts them, and its plan cannot be applied
    and names them."""
    ae = runtime / "ae"
    height = DECK + 2
    torch = {"block": "minecraft:torch", "properties": {}}
    torches = {(x, height + 1, 16): torch for x in (12, 16, 20)}
    designs = {"arch": ("bridge.ae", BRIDGE_FILES)}
    with private_site(target) as site:
        prepare(site, own("arch", 16, height=height))
        inputs = settle_and_build(ae, site, selectors(site), designs)
        inputs = with_hand_built(site, inputs, torches)

        changed = own("arch", 16, "type = std_bents", first=3, last=28, height=height)
        (assembly(site) / "bridge.ae").write_text(changed)
        inputs = settle_and_build(ae, site, inputs, designs)

        (assembly(site) / "bridge.ae").write_text(own("arch", 26, "type = std_bents", height=height))
        summary = solve_and_accept(ae, site, inputs, designs)["arch"]
        said = (
            " 3 blocks that are not its own would lose what holds them here, the first the"
            f" minecraft:torch at [12, {height + 1}, 16]. The plan judges them."
        )
        assert summary.endswith(said), summary
        event = run(ae, site, "plan", *inputs)[-1]
        assert event["event"] == "finished", event
        assert json.loads((site / event["path"] / "manifest.json").read_bytes())["blocking"], event
        found = event["findings"]
        assert {(one["code"], one["name"]) for one in found} == {("AE4090", "arch")}, found
        assert sorted(tuple(at) for one in found for at in one["cells"]) == sorted(torches), found


def a_tree_an_earthwork_felled_too(runtime, target):
    """A tree on a bank that the bridge builds over and that an earthwork fells as well. When the
    bridge moves away the earthwork puts all of the trunk back, the cells that the bridge built in
    with the rest, so nothing hangs and the plan has nothing to report."""
    ae = runtime / "ae"
    designs = {"arch": ("bridge.ae", BRIDGE_FILES), "west": ("west.ae", "solved")}
    standing = tree(5, 26, TOP, 6)
    height = DECK + 2
    with private_site(target) as site:
        prepare(site, own("arch", 26, "type = std_bents", first=5, last=26, height=height))
        (assembly(site) / "west.ae").write_text(EARTHWORK.format(name="west", west=0, east=9))
        inputs = settle_and_build(ae, site, selectors(site, standing), designs)
        (assembly(site) / "bridge.ae").write_text(own("arch", 16, "type = std_bents", height=height))
        inputs = settle_and_build(ae, site, inputs, designs)

        directory = state(site) / "snapshots"
        captured = json.loads((directory / (inputs[3] + ".json")).read_bytes())
        trunk = [at for at, block in standing.items() if block == "oak_log"]
        assert {block_in(captured, at) for at in trunk} == {"minecraft:oak_log"}


def bowl_top(x):
    """The highest ground of a valley whose banks fall 1 in 2 from the terraces."""
    return max(TOP - 10, TOP - max(0, min(x - 6, 41 - x)) // 2)


def bowl(x, y, z):
    top = bowl_top(x)
    if y <= top - SOIL_DEPTH:
        return "stone"
    return "dirt" if y <= top else "air"


def a_tree_only_the_bridge_felled(runtime, target):
    """An earthwork that is added after a bridge felled a tree did not fell it, so it does not put
    the trunk back when the bridge moves away, and the bridge can move back. The trees stand where
    piers go and under the deck between them."""
    ae = runtime / "ae"
    designs = {"arch": ("bridge.ae", BRIDGE_FILES), "land": ("land.ae", "solved")}
    there = own("arch", 10, first=3, last=44)
    for trees in (((3, 6), (12, 14), (20, 14)), ((19, 14),)):
        standing = {}
        for x, height in trees:
            standing |= tree(x, 10, bowl_top(x), height)
        trunks = [at for at, block in standing.items() if block == "oak_log"]
        with private_site(target) as site:
            prepare(site, there)
            declared = assembly_file(site)
            narrow = "max = [31, 8, 31]"
            assert narrow in declared.read_text()
            declared.write_text(declared.read_text().replace(narrow, "max = [47, 8, 31]"))
            inputs = selectors(site, standing, bowl, chunks_x=3)
            inputs = settle_and_build(ae, site, inputs, designs)
            (assembly(site) / "land.ae").write_text(
                "earthwork land {\n  areas = [{ box = { min = [0, -64, 0] max = [47, 8, 31] } }]\n"
                "  cut_slope = 1\n  fill_slope = 1\n  replant = none\n  fits = [arch]\n}\n"
            )
            inputs = settle_and_build(ae, site, inputs, designs)

            (assembly(site) / "bridge.ae").write_text(own("arch", 24, first=3, last=44))
            inputs = settle_and_build(ae, site, inputs, designs)
            captured = json.loads((state(site) / "snapshots" / (inputs[3] + ".json")).read_bytes())
            left = sorted(at for at in trunks if block_in(captured, at) != "minecraft:air")
            assert not left, left

            (assembly(site) / "bridge.ae").write_text(there)
            settle_and_build(ae, site, inputs, designs)


def its_own_logs_in_a_felled_trunk(runtime, target):
    """Piers of logs stand in the trunks of trees of the kind that they felled. Where a trunk block
    was there already, no plan wrote it, so it reads as the tree's. The bridge knows it for its own
    by the blocks that a plan of its wrote beside it, which only the receipts of an apply tell. So
    it takes the logs along after a move that was solved and never built, and it sets a log again
    that somebody took out."""
    ae = runtime / "ae"
    designs = {"arch": ("bridge.ae", BRIDGE_FILES)}

    def piers(z):
        return own("arch", z, "type = std_piers", 'kit = "kits/logs.aekit"', first=3, last=44)

    def solve(site, inputs, design):
        (assembly(site) / "bridge.ae").write_text(design)
        solve_and_accept(ae, site, inputs, designs)

    def build(site, inputs, design):
        solve(site, inputs, design)
        event = run(ae, site, "plan", *inputs)[-1]
        assert event["event"] == "finished" and event["findings"] == [], event
        placed = {tuple(c["at"]): c.get("to", AIR) for c in planned_cells(site / event["path"])}
        fixture_apply.apply(SimpleNamespace(ae=ae, site=site, inputs=inputs), event["plan_id"])
        return with_hand_built(site, inputs, placed)

    standing = tree(12, 10, bowl_top(12), 14) | tree(20, 10, bowl_top(20), 14)
    trunks = sorted(at for at, block in standing.items() if block == "oak_log")

    def logs(site, inputs):
        captured = json.loads((state(site) / "snapshots" / (inputs[3] + ".json")).read_bytes())
        return [at for at in trunks if block_in(captured, at) == "minecraft:oak_log"]

    with private_site(target) as site:
        prepare(site, piers(10))
        declared = assembly_file(site)
        narrow = "max = [31, 8, 31]"
        assert narrow in declared.read_text()
        declared.write_text(declared.read_text().replace(narrow, "max = [47, 8, 31]"))
        kit = (shipped_kits.KITS / "plain_stone.aekit").read_text()
        for role, block in (("pier", "stone_bricks"), ("footing", "cobblestone")):
            line = f'{role} = "minecraft:{block}"'
            assert line in kit, line
            kit = kit.replace(line, f'{role} = "minecraft:oak_log"')
        (assembly(site) / "data/kits").mkdir(parents=True, exist_ok=True)
        (assembly(site) / "data/kits/logs.aekit").write_text(kit.replace("kit plain_stone ", "kit logs "))
        inputs = selectors(site, standing, bowl, chunks_x=3)

        inputs = build(site, inputs, piers(10))
        of_piers = logs(site, inputs)
        assert of_piers, "no pier stands in a trunk"

        taken = of_piers[len(of_piers) // 2]
        inputs = with_hand_built(site, inputs, {taken: AIR})
        inputs = build(site, inputs, piers(10))
        assert logs(site, inputs) == of_piers, (taken, logs(site, inputs))

        solve(site, inputs, piers(17))
        inputs = build(site, inputs, piers(26))
        assert not logs(site, inputs), logs(site, inputs)


def parts_move_with_their_bridge(runtime, target):
    """A bridge with lamps built on it is raised, lowered and raised again, each time with one
    stale solve and one plan. The bridge takes the cells that the lamps stand in, and the lamps those
    of the deck that the bridge takes down, since the receipts of the apply before tell who built
    what. No block of a lamp is left at an old place."""
    ae = runtime / "ae"
    lamps = "fixtures lamps {\n  carries = arch\n  slot = parapet\n  part = lamp_single\n  every = 8\n}\n"
    designs = {"arch": ("bridge.ae", BRIDGE_FILES), "lamps": ("bridge.ae", STRUCTURE_FILES)}
    lamp_blocks = ("minecraft:dark_oak_fence", "minecraft:lantern")

    def design(height):
        return own("arch", 16, "type = std_piers", height=height) + lamps

    with private_site(target) as site:
        prepare(site, design(DECK))
        inputs = selectors(site)
        written = set()

        def build(height):
            """Solve, plan and apply, and give where the blocks of lamps then are."""
            nonlocal inputs
            (assembly(site) / "bridge.ae").write_text(design(height))
            solve_and_accept(ae, site, inputs, designs)
            event = run(ae, site, "plan", *inputs)[-1]
            assert event["event"] == "finished" and event["findings"] == [], event
            placed = {tuple(c["at"]): c.get("to", AIR) for c in planned_cells(site / event["path"])}
            fixture_apply.apply(SimpleNamespace(ae=ae, site=site, inputs=inputs), event["plan_id"])
            inputs = with_hand_built(site, inputs, placed)
            written.update(placed)
            captured = json.loads((state(site) / "snapshots" / (inputs[3] + ".json")).read_bytes())
            return {at for at in written if block_in(captured, at) in lamp_blocks}

        first = build(DECK)
        assert first
        for up in (1, -1, 0):
            found = build(DECK + up)
            moved = {(x, y + up, z) for x, y, z in first}
            assert found == moved, (up, sorted(found - moved), sorted(moved - found))


def block_in(snapshot, at):
    """The block that a capture holds at a position."""
    x, y, z = at
    chunk = next(one for one in snapshot["chunks"] if one["chunk"] == [x // 16, z // 16])
    index = (y - MIN_Y) * PLANE + z % 16 * 16 + x % 16
    for value, length in zip(chunk["runs"][::2], chunk["runs"][1::2]):
        if index < length:
            return chunk["palette"][value]["block"]
        index -= length
    raise ValueError(at)


def beside_a_hill(x, z):
    """The top of a valley 8 blocks deep with the spur of a hill, which stands 3 blocks over a deck
    beside its edge at z 14, rises 1 in 2 toward the low z and falls under the deck."""
    base = TOP - max(0, min(x - 3, 28 - x, 8))
    spur = DECK + 3 + (13 - z) // 2 if z <= 13 else DECK + 16 - z
    return max(base, spur - max(0, abs(x - 15) - 4) // 2)


def earthworks_beside_a_hill(runtime, target):
    """A bridge built into a hillside: the earthwork that fits it digs nothing of the hill beside
    the deck."""
    ae = runtime / "ae"
    hill = {
        (x, y, z): "dirt"
        for x in range(32)
        for z in range(32)
        for y in range(FLOOR + 1, beside_a_hill(x, z) + 1)
    }
    with private_site(target) as site:
        prepare(site, own("arch", 16, "type = std_bents"))
        (assembly(site) / "land.ae").write_text(
            EARTHWORK.format(name="land", west=0, east=31).replace(
                "22] max = [31, 8, 30]", "4] max = [31, 8, 15]"
            )
        )
        inputs = selectors(site, hill)
        results = solve_stale(ae, site, inputs)
        assert list(results) == ["arch", "land"], results
        assert all(result["outcome"] == "done" for result in results.values()), results
        accept_solution(site, results["arch"], "arch", BRIDGE_FILES, "bridge.ae")
        accept_solution(site, results["land"], "land", "solved", "land.ae")
        event = run(ae, site, "plan", *inputs)[-1]
        assert event["event"] == "finished", event
        dug = sorted(
            tuple(cell["at"])
            for cell in planned_cells(site / event["path"])
            if cell["kind"] == "clear" and not 14 <= cell["at"][2] <= 18
        )
        assert not dug, (len(dug), dug[:8])


def pool_selectors(site, captured):
    """Save a gate case's world as the capture to plan against."""
    registry, _ = world(site)
    registries = state(site) / "registry"
    listed = json.loads((registries / (registry + ".json")).read_bytes())
    listed["blocks"] |= shipped_kits.registry()
    for name in ("bedrock", "grass_block", "sand"):
        listed["blocks"].setdefault("minecraft:" + name, family(name == "sand"))
    # The plan writes water, so its level has to be a property of it.
    water = family(False)
    water["states"] = {"default": {"level": "0"}, "properties": {"level": list(map(str, range(16)))}}
    listed["blocks"]["minecraft:water"] = water
    leaves = family(False)
    leaves["states"] = {
        "default": {"distance": "7", "persistent": "false", "waterlogged": "false"},
        "properties": {
            "distance": list(map(str, range(1, 8))),
            "persistent": ["true", "false"],
            "waterlogged": ["true", "false"],
        },
    }
    log = family(True)
    log["states"] = {"default": {"axis": "y"}, "properties": {"axis": ["x", "y", "z"]}}
    listed["blocks"].setdefault("minecraft:oak_leaves", leaves)
    listed["blocks"].setdefault("minecraft:oak_log", log)
    return (
        "--registry",
        save_capture(registries, listed),
        "--snapshot",
        save_capture(state(site) / "snapshots", captured),
    )


def displaced_by_plan(ae, site, captured, bridges=("arch",)):
    """Plan the bridges of the site over a world, and hold their plan to what piers may do to water.
    The footings take the place of theirs and the walls keep theirs, waterlogged. Water comes only
    into a wall or a cleared cell that the game would fill, none is cleared, the reports count the
    cells that lose it, and the plan writes what holds water after everything else, so that no water
    flows while it is applied. Give the cells that lose their water and those that come to hold
    it."""
    inputs = pool_selectors(site, captured)
    solve_and_accept(ae, site, inputs, {name: ("bridge.ae", BRIDGE_FILES) for name in bridges})
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event
    plan = site / event["path"]
    written = {tuple(one["at"]): (one["from"], one.get("to", AIR)) for one in planned_cells(plan)}
    fluid = {
        at: (holds_fluid(canonical(was)), holds_fluid(canonical(to)))
        for at, (was, to) in written.items()
    }
    lost = {at for at, held in fluid.items() if held == (True, False)}
    into = {written[at][1]["block"] for at in lost}
    assert into <= {"minecraft:cobblestone"}, into
    gained = {at for at, held in fluid.items() if held == (False, True)}
    filled = {written[at][1]["block"] for at in gained}
    assert filled <= {"minecraft:water", "minecraft:stone_brick_wall"}, filled
    kept = {written[at][1]["block"] for at, held in fluid.items() if held == (True, True)}
    assert kept == {"minecraft:stone_brick_wall"}, kept
    report = json.loads((plan / "reports/urban_infrastructure.bridge.json").read_bytes())
    counted = sum(report[name]["water_replaced"] for name in bridges)
    assert counted == len(lost), (report, len(lost))

    units = json.loads((plan / "order.json").read_bytes())["units"]
    wet = [any(fluid.get(tuple(at), (False, False))[1] for at in unit) for unit in units]
    assert any(wet) and wet == sorted(wet), [index for index, one in enumerate(wet) if one][:8]
    return lost, gained


def piers_in_wide_water(runtime, target):
    """The gate case `piers-in-water`, planned, which names the cells that lose their water. Then a
    long bridge over the strait of the proof case of that name, whose bed slopes to 16 under the
    water."""
    ae = runtime / "ae"
    case = CASES["piers-in-water"]
    (design,) = [one for one in case.designs if one.name == "bridge.ae"]
    with private_site(target) as site:
        prepare(site, design.read_text())
        lost, gained = displaced_by_plan(ae, site, case.world(), ("arch", "soft"))
        for found, named in ((lost, case.water_displaced), (gained, case.water_filled)):
            assert found == set(named), (sorted(found - set(named)), sorted(set(named) - found))

    strait = PROOF_CASES["piers-in-water"]
    path = ", ".join(f"[{x}, {y}, {z}]" for x, y, z in strait.points["line"])
    members = (f"path = [{path}]", "width = 5", "in_water = yes", 'kit = "kits/wall_piers.aekit"')
    with private_site(target) as site:
        prepare(site, bridge("arch", members))
        declared = assembly_file(site)
        narrow = "max = [31, 8, 31]"
        assert narrow in declared.read_text()
        declared.write_text(declared.read_text().replace(narrow, "max = [159, 63, 47]"))
        lost, gained = displaced_by_plan(ae, site, strait.world())
        assert lost, "No pier of the strait takes the place of water"
        assert not gained, sorted(gained)[:8]


# Types that a proper bridge would not be drawn from: one with open ends, one whose legs end in the
# air and one with a beam that leaves two blocks clear over the road.
OWN_TYPES = """bridge_type open_ends {
  abutments = none
  guides = [{ name = edge side = both }]
  supports = [{ part = pier every = 8 }]
}
bridge_type stilted {
  guides = [{ name = edge side = both }]
  supports = [{ part = pier every = 8 bearing = none down = 4 }]
}
bridge_type low_beam {
  clear_over_deck = 2
  guides = [{ name = edge side = both }]
  supports = [{ name = post part = pier every = 9 side = both across = 3 long = 1 wide = 1 rise = 3 }]
  braces = [{ brace = crossbeam from = post to = post to_side = opposite }]
}
bridge_type headed {
  abutments = none
  guides = [{ name = edge side = both }, { name = middle }]
  sections = [
    { section = head follows = middle up = -2 every = 9 spacing = fixed start = 4 into_deck = yes }
  ]
  slots = [{ name = posts follows = edge up = 1 every = 9 spacing = fixed start = 4 }]
}
"""
# A deck with a row under its surface, and a crosshead whose upper course lies in that row.
HEADED_DECK = """section deck_5 {
  bay = 1
  at = [2, 1]
  rows = [
    "p...p",
    "cdddc",
    "ddddd"
  ]
}
section head {
  bay = 1
  at = [2, 1]
  rows = [
    "ggggg",
    "ggggg"
  ]
}
"""


def headed_kit():
    """The plain stone kit with `HEADED_DECK` in place of its deck 5 wide."""
    kit = (shipped_kits.KITS / "plain_stone.aekit").read_text()
    kit = kit.replace("kit plain_stone {", "kit headed {")
    start = kit.index("section deck_5 {")
    end = kit.index("\n}\n", start) + 3
    return kit[:start] + HEADED_DECK + kit[end:]


def open_ends_and_legs_in_the_air(runtime, target):
    """A bridge without abutments hangs over its ends from its piers, and a leg with no bearing
    ends in the air. Both plan with no finding, since the deck holds what hangs."""
    ae = runtime / "ae"
    with private_site(target) as site:
        prepare(
            site,
            OWN_TYPES
            + own("open", 13, "type = open_ends", first=5, last=26)
            + own("stilts", 19, "type = stilted"),
        )
        inputs = selectors(site)
        designs = {name: ("bridge.ae", BRIDGE_FILES) for name in ("open", "stilts")}
        summaries = solve_and_accept(ae, site, inputs, designs)
        assert "over the open start." in summaries["open"], summaries
        assert "over the open end." in summaries["open"], summaries

        cells, _ = planned(ae, site, inputs)
        assert_deck(cells["open"], 13, first=5, last=26)
        assert_deck(cells["stilts"], 19)
        # No wall stands under the ends of the open deck.
        assert not [at for at in cells["open"] if at[0] in (5, 26) and at[1] < DECK]
        # A leg of the stilts reaches 4 blocks down from under the deck and no further.
        legs = [at for at in cells["stilts"] if 4 < at[0] < 27 and at[1] < DECK]
        assert legs and min(y for _, y, _ in legs) == DECK - 4, sorted(legs)[:8]


def a_low_beam_and_a_gap(runtime, target):
    """A beam two blocks over the road where the type asks for no more, and a deck with a gap where
    the bridge asks for one. On a slanted line, a crosshead with `into_deck` takes every block that
    it shares with the deck, and fixtures take every place of a slot with `spacing`."""
    ae = runtime / "ae"
    with private_site(target) as site:
        prepare(
            site,
            OWN_TYPES
            + own("gantry", 16, "type = low_beam")
            + own("gap", 26, "gaps = [{ from = 4 to = 5 }]", first=5, last=25)
            + bridge(
                "skew",
                (
                    f"path = [[2, {DECK}, 4], [29, {DECK}, 10]]",
                    "width = 5",
                    "type = headed",
                    'kit = "kits/headed.aekit"',
                ),
            )
            + "fixtures lamps {\n  carries = skew\n  slot = posts\n  part = lamp_single\n}\n",
        )
        (assembly(site) / "data/kits/headed.aekit").write_text(headed_kit())
        inputs = selectors(site)
        designs = {name: ("bridge.ae", BRIDGE_FILES) for name in ("gantry", "gap", "skew", "lamps")}
        summaries = solve_and_accept(ae, site, inputs, designs)
        # The slot has a place on each side at stations 4, 13, 22 and 31.
        assert summaries["lamps"].startswith("8 of 8 places take a part."), summaries

        cells, _ = planned(ae, site, inputs)
        over = {z for x, y, z in cells["gantry"] if y == DECK + 3}
        assert set(range(14, 19)) <= over, sorted(over)
        deck = columns(cells["gap"], DECK)
        assert not deck & {(x, z) for x in (9, 10) for z in range(24, 29)}, sorted(deck)
        assert {(8, 26), (11, 26)} <= deck, sorted(deck)

        head = "minecraft:dark_oak_planks"
        courses = [
            {(x, z) for (x, y, z), (_, to) in cells["skew"].items() if y == level and to == head}
            for level in (DECK - 2, DECK - 1)
        ]
        # The lower course is under the deck, so it shows what the upper one has to take.
        assert courses[0] and courses[1] == courses[0], sorted(courses[0] ^ courses[1])


def nothing_to_bridge(runtime, target):
    """A carried road that lies on the ground everywhere solves, says that there is nothing to
    bridge, and plans with no finding, also where the type leaves no block at all."""
    ae = runtime / "ae"
    filled = {
        (x, y, z): "dirt" if y > TOP - SOIL_DEPTH else "stone"
        for x in range(2, 30)
        for y in range(FLOOR + 1, TOP + 1)
        for z in range(11, 22)
    }
    for kind in ("std_piers", "std_truss"):
        with private_site(target) as site:
            prepare(site, bridge("arch", ("carries = road", f"type = {kind}")))
            (assembly(site) / "road.ae").write_text(ROAD)
            inputs = selectors(site, filled)
            designs = {"road": ("road.ae", ROAD_FILES), "arch": ("bridge.ae", BRIDGE_FILES)}
            summary = solve_and_accept(ae, site, inputs, designs)["arch"]
            assert summary.startswith("Nothing to bridge"), (kind, summary)
            planned(ae, site, inputs)


# Piers 2 long, exactly 7 stations apart from station 3 of a line that starts at x 2.
FROM_A_START = """bridge_type from_a_start {
  abutments = none
  supports = [{ part = pier every = 7 spacing = fixed start = 3 }]
}
"""
# Over stations 3 and 4, 10 and 11, 17 and 18, 24 and 25.
FROM_A_START_AT = (5, 6, 12, 13, 19, 20, 26, 27)


def stepped_top(x):
    """The height of the highest block of ground that goes up and down every few blocks."""
    return FLOOR + (0, 4, 1, 6, 2, 5)[x // 6 % 6]


def stepped(x, y, z):
    top = stepped_top(x)
    if y <= top - SOIL_DEPTH:
        return "stone"
    return "dirt" if y <= top else "air"


def supports_from_a_start(runtime, target):
    """A viaduct with `spacing = fixed` over uneven ground is solved, planned and built in the
    simulated world. Its piers stand where their start and spacing have them, and neither a second
    solve nor its plan has anything more to write."""
    ae = runtime / "ae"
    designs = {"arch": ("bridge.ae", BRIDGE_FILES)}
    with private_site(target) as site:
        prepare(site, FROM_A_START + own("arch", 16, "type = from_a_start"))
        inputs = selectors(site, block_at=stepped)
        summaries = solve_and_accept(ae, site, inputs, designs)
        assert summaries["arch"].endswith(CHECKED), summaries

        event = run(ae, site, "plan", *inputs)[-1]
        assert event["event"] == "finished" and event["findings"] == [], event
        records = planned_cells(site / event["path"])
        placed = {tuple(one["at"]): one.get("to", AIR) for one in records}
        piers = {}
        for x, y, _ in (at for at, to in placed.items() if to != AIR):
            if y < DECK:
                piers.setdefault(x, set()).add(y)
        assert tuple(sorted(piers)) == FROM_A_START_AT, sorted(piers)
        # A pier 2 long stands on the higher of the two columns of ground under it.
        for first, second in zip(FROM_A_START_AT[::2], FROM_A_START_AT[1::2]):
            foot = max(stepped_top(first), stepped_top(second)) + 1
            assert min(piers[first]) <= foot and max(piers[first]) == DECK - 1, (first, piers)
            assert min(piers[second]) <= foot and max(piers[second]) == DECK - 1, (second, piers)

        built = with_hand_built(site, inputs, placed)
        assert solve_and_accept(ae, site, built, designs) == summaries
        event = run(ae, site, "plan", *built)[-1]
        assert event["event"] == "finished", event
        # The plan says that the bridge writes nothing.
        assert [one["code"] for one in event["findings"]] == ["AE5007"], event["findings"]
        more = [one for one in planned_cells(site / event["path"]) if one["kind"] != "confirm"]
        assert more == [], more[:8]


# The deck blocks of the default kit at the height of the deck: its curbs and what lies between.
DECK_BLOCKS = (
    "minecraft:polished_andesite_slab",
    "minecraft:polished_andesite",
    "minecraft:stone_bricks",
)
CLIMB = PROOF_CASES["climbing-curve"]
# The box of the proof case, in place of that of the fixture site.
CLIMB_BOUNDS = ("max = [31, 8, 31]", "max = [95, 47, 63]")
SIDES = ((1, 0), (-1, 0), (0, 1), (0, -1))


def climbing_line(member, corner_up=0, end_up=0):
    """The line of the proof case `climbing-curve`, its corner and its end raised."""
    (start, (x, y, z), (east, top, north)) = CLIMB.points["corners"]
    corners = (start, (x, y + corner_up, z), (east, top + end_up, north))
    points = ", ".join(f"[{a}, {b}, {c}]" for a, b, c in corners)
    return (f"{member} = [{points}]", f"radius = [{CLIMB.points['radius']}]")


def climbing_site(site, design):
    prepare(site, design)
    declared = assembly_file(site)
    narrow, wide = CLIMB_BOUNDS
    assert narrow in declared.read_text()
    declared.write_text(declared.read_text().replace(narrow, wide))


def plan_climbing(ae, site, inputs):
    """Plan with no finding, and give what each planned cell is to hold by position."""
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event
    records = planned_cells(site / event["path"])
    return records, {tuple(one["at"]): one.get("to", AIR)["block"] for one in records}


def assert_stepped_deck(blocks, width, far=60):
    """A deck with no hole in it and no step of two blocks between columns that share a side, on
    either edge and between them, and a parapet that stands on the deck wherever one does. At a
    step of an inner or outer turn, where two stations share a column, it is 2 blocks tall. Gives
    the height of the deck by column."""
    held = {}
    for (x, y, z), block in blocks.items():
        if block in DECK_BLOCKS:
            held.setdefault((x, z), []).append(y)
    walls = {at for at, block in blocks.items() if block == "minecraft:stone_brick_wall"}

    # Under the deck a column holds the blocks of a support, so the deck is the highest.
    deck = {column: max(heights) for column, heights in held.items()}
    steps = [
        (column, deck[column], deck[x + dx, z + dz])
        for column in deck
        for x, z in [column]
        for dx, dz in SIDES
        if (x + dx, z + dz) in deck and abs(deck[column] - deck[x + dx, z + dz]) > 1
    ]
    assert not steps, sorted(steps)[:8]

    holes = [
        (x, z)
        for x in range(96)
        for z in range(64)
        if (x, z) not in deck
        and (((x - 1, z) in deck and (x + 1, z) in deck)
             or ((x, z - 1) in deck and (x, z + 1) in deck))
    ]
    assert not holes, holes[:8]

    reached, left = set(), [min(deck)]
    while left:
        x, z = column = left.pop()
        if column in deck and column not in reached:
            reached.add(column)
            left += [(x + dx, z + dz) for dx, dz in SIDES]
    assert reached == set(deck), sorted(set(deck) - reached)[:8]

    # Far from the corner the deck is as wide as it says.
    across = [z for x, z in deck if x == far]
    assert len(across) == width, sorted(across)
    assert walls, "no parapet"
    lifted = [
        (x, y, z)
        for x, y, z in walls
        if deck.get((x, z)) != y - 1 and not (deck.get((x, z)) == y - 2 and (x, y - 1, z) in walls)
    ]
    assert not lifted, sorted(lifted)[:8]
    return deck


def a_bridge_that_climbs_around_a_curve(runtime, target):
    """The proof case `climbing-curve`: 9 wide, climbing 1 in 6 around a corner of radius 24. It is
    solved, planned and built in the simulated world, and solved again over what stands, which
    gives the same bytes of the solver's answer. The world saved before them in each file is not
    the same. Rolled back, the files saved first are current and plan as they did. At 1 in 5 the
    line stops."""
    ae = runtime / "ae"
    width = CLIMB.points["width"]
    members = (*climbing_line("path"), f"width = {width}")
    captured = CLIMB.world()
    designs = {"arch": ("bridge.ae", BRIDGE_FILES)}
    with private_site(target) as site:

        solved = [assembly(site) / "data/solved" / f"arch.{member}" for member in BRIDGE_FILES]

        def answers():
            return [solved_payload(site, "arch", member) for member in BRIDGE_FILES]

        climbing_site(site, bridge("arch", members))
        inputs = pool_selectors(site, captured)
        summaries = solve_and_accept(ae, site, inputs, designs)
        assert summaries["arch"].endswith(CHECKED), summaries
        first, held = answers(), [file.read_bytes() for file in solved]
        table = bindings(site).read_bytes()
        records, blocks = plan_climbing(ae, site, inputs)

        deck = assert_stepped_deck(blocks, width)
        start, _, end = CLIMB.points["corners"]
        assert deck[start[0], start[2]] == start[1], deck[start[0], start[2]]
        assert deck[end[0], end[2]] == end[1], deck[end[0], end[2]]
        assert_supports_reach(blocks, deck)

        placed = {tuple(one["at"]): one.get("to", AIR) for one in records}
        built = with_hand_built(site, inputs, placed)
        assert solve_and_accept(ae, site, built, designs) == summaries
        assert answers() == first, "A second solve gave other bytes"

        # Rolled back, the world and the files saved over it are as they were, and are current.
        for file, data in zip(solved, held, strict=True):
            file.write_bytes(data)
        bindings(site).write_bytes(table)
        assert solve_stale(ae, site, inputs) == {}
        assert plan_climbing(ae, site, inputs)[0] == records

    # The same line at 1 in 5: its legs climb 9 and 13 in 48 and 66 stations.
    steep = (*climbing_line("path", 1, 3), f"width = {width}")
    with private_site(target) as site:
        climbing_site(site, bridge("arch", steep))
        inputs = pool_selectors(site, captured)
        stopped = run(ae, site, "solve", "--stale", *inputs, expect=1)[-1]["result"]
        summary = stopped["report"]["summary"]
        assert "steeper than the limit of 1 in 6." in summary, summary


def flat_rock():
    """The capture of the proof case with rock to y 0 and air above, for a line at other heights."""
    captured = CLIMB.world()
    stone, air = ({"block": "minecraft:" + name, "properties": {}} for name in ("stone", "air"))
    for one in captured["chunks"]:
        cells = sum(one["runs"][1::2])
        rock = (1 - MIN_Y) * PLANE
        one["palette"], one["runs"] = [stone, air], [0, rock, 1, cells - rock]
    return captured


def a_bridge_that_falls_round_a_small_turn(runtime, target):
    """9 wide with the walls of its kit, falling round a corner of radius 3. The wall over a lower
    station takes the block where a higher deck would lie, so the steps have to be placed for the
    deck as it is laid."""
    ae = runtime / "ae"
    members = ("path = [[10, 24, 8], [58, 17, 8], [58, 9, 56]]", "radius = [3]", "width = 9")
    designs = {"arch": ("bridge.ae", BRIDGE_FILES)}
    with private_site(target) as site:
        climbing_site(site, bridge("arch", members))
        inputs = pool_selectors(site, flat_rock())
        summaries = solve_and_accept(ae, site, inputs, designs)
        assert summaries["arch"].endswith(CHECKED), summaries
        _, blocks = plan_climbing(ae, site, inputs)

    deck = assert_stepped_deck(blocks, 9, far=30)
    assert (deck[10, 8], deck[58, 56]) == (24, 9), (deck[10, 8], deck[58, 56])
    assert_supports_reach(blocks, deck)


def assert_supports_reach(blocks, deck):
    """Some pier stands under the deck where the deck is high over the ground, and each column of a
    pier rises without a gap to the deck over it, whatever the height of that."""
    piers = {}
    for (x, y, z), block in blocks.items():
        if block == "minecraft:stone_bricks" and (x, z) in deck and y < deck[x, z]:
            piers.setdefault((x, z), set()).add(y)
    assert len({deck[column] for column in piers}) > 3, sorted(piers)[:8]
    for column, heights in piers.items():
        top = set(range(min(heights), deck[column]))
        assert heights == top, (column, sorted(heights), deck[column])


def a_road_that_climbs_around_a_curve(runtime, target):
    """The stand-in road on the line of the proof case `climbing-curve`, 5 wide, and a bridge that
    carries it: both are solved, the check passes and the plan has no finding, with the road's deck
    stepped as the rule of the bridges steps one. The road's deck is one block thick, so a level
    stretch of it shares only an edge with the next, and the bridge has to hold each. Its supports
    stand close enough for that."""
    ae = runtime / "ae"
    road = "road road {\n" + "".join(
        f"  {line}\n" for line in (*climbing_line("line"), "width = 5", 'kit = "kits/road.aekit"')
    ) + "}\n"
    with private_site(target) as site:
        climbing_site(site, bridge("arch", ("carries = road", "span = 4")))
        (assembly(site) / "road.ae").write_text(road)
        inputs = pool_selectors(site, CLIMB.world())
        designs = {"road": ("road.ae", ROAD_FILES), "arch": ("bridge.ae", BRIDGE_FILES)}
        summaries = solve_and_accept(ae, site, inputs, designs)
        assert summaries["arch"].endswith(CHECKED), summaries
        _, blocks = plan_climbing(ae, site, inputs)

    surface = {}
    for (x, y, z), block in blocks.items():
        if block in ("minecraft:gray_concrete", "minecraft:smooth_stone"):
            assert (x, z) not in surface, ((x, z), surface[x, z], y)
            surface[x, z] = y
    steps = [
        (x, z)
        for (x, z), y in surface.items()
        for dx, dz in SIDES
        if abs(surface.get((x + dx, z + dz), y) - y) > 1
    ]
    assert not steps, sorted(steps)[:8]
    (start, _, end) = CLIMB.points["corners"]
    assert (surface[start[0], start[2]], surface[end[0], end[2]]) == (start[1], end[1])


def on_deck(block):
    """A block on every column of the deck of the road that climbs 3, by position."""
    return {
        (x, DECK + 1 + sum(x >= step for step in (7, 16, 25)), z): block
        for x in range(2, 30)
        for z in range(14, 19)
    }


def with_covers(site, inputs):
    """The inputs with a registry that lists snow, in its layers, and a fence."""
    registries = state(site) / "registry"
    listed = json.loads((registries / (inputs[1] + ".json")).read_bytes())
    layers = {"default": {"layers": "1"}, "properties": {"layers": [str(n) for n in range(1, 9)]}}
    listed["blocks"]["minecraft:snow"] = family(False) | {"states": layers}
    listed["blocks"].setdefault("minecraft:dark_oak_fence", family(False))
    return ("--registry", save_capture(registries, listed), "--snapshot", inputs[3])


def a_built_bridge_keeps_its_steps(ae, site, inputs, designs):
    """A built bridge under a climbing road, solved again as it is and with its deck covered, plans
    nothing."""
    inputs = with_covers(site, inputs)
    event = run(ae, site, "plan", *inputs)[-1]
    built = {tuple(one["at"]): one.get("to", AIR) for one in planned_cells(site / event["path"])}
    inputs = with_hand_built(site, inputs, built)

    by_name = ("arch", "--component", "urban_infrastructure", "--solver", "bridge")
    again = run(ae, site, "solve", *by_name, *inputs)[-1]["result"]
    assert again["outcome"] == "done", again
    accept_solution(site, again, "arch", BRIDGE_FILES, "bridge.ae")

    torch = {"block": "minecraft:torch", "properties": {}}
    fence = {"block": "minecraft:dark_oak_fence", "properties": {}}
    snow = {"block": "minecraft:snow", "properties": {"layers": "1"}}
    row = {at: fence for at in on_deck(fence) if at[2] == 16}
    for covered in ({}, {at: torch for at in row}, row, on_deck(snow)):
        standing = with_hand_built(site, inputs, covered)
        for name, result in solve_stale(ae, site, standing).items():
            assert result["outcome"] == "done", (name, result)
            design, members = designs[name]
            accept_solution(site, result, name, members, design)
        event = run(ae, site, "plan", *standing)[-1]
        # Nothing found but that each element wrote nothing.
        found = [one for one in event["findings"] if one["code"] != "AE5007"]
        assert event["event"] == "finished" and not found, event
        changes = planned_cells(site / event["path"]) if event.get("path") else []
        assert changes == [], (sorted(covered)[:3], changes[:8])


def long_gorge(x, y, z):
    """A terrace at each end of a gorge twice as long as the fixture's."""
    top = TOP if x <= 6 or x >= 56 else FLOOR
    if y <= top - SOIL_DEPTH:
        return "stone"
    return "dirt" if y <= top else "air"


def a_cliff_holds_some_stretches(ae, target, designs):
    """A cliff touches the side of every level stretch of a climbing road but the fourth. The
    blocks under the steps hang the fourth from its neighbors, and they are held with it."""

    def climbed(x):
        return round((x - 2) / 6 + 0.0001)

    rock = {
        (x, y, 13): "stone"
        for level in (1, 2, 3, 5, 6, 7, 8)
        for x in [x for x in range(2, 60) if climbed(x) == level][1:4]
        for y in range(FLOOR, DECK + level + 1)
    }
    with private_site(target) as site:
        prepare(site, bridge("arch", ("carries = road", "type = std_bents", "span = 48")))
        declared = assembly_file(site)
        narrow = "max = [31, 8, 31]"
        assert narrow in declared.read_text()
        declared.write_text(declared.read_text().replace(narrow, "max = [63, 8, 31]"))
        road = ROAD.replace(f"[29, {DECK}, 16]", f"[56, {DECK + 9}, 16]")
        (assembly(site) / "road.ae").write_text(road)
        inputs = selectors(site, rock, long_gorge, chunks_x=4)
        solve_and_accept(ae, site, inputs, designs)
        planned(ae, site, inputs)


def a_road_that_climbs_between_supports(runtime, target):
    """A carried road that climbs 3 or 4 blocks has a level stretch under which no bent of
    std_bents stands. Its deck is one block thick, so it shares only an edge with the deck beside it.
    The bridge closes those steps under the road, and the plan has no finding, for the other types
    too. A block of somebody's beside a stretch changes none of that, before the bridge is built or
    after, and neither does what is put on its deck. Where something is in the way under both steps,
    the solve stops and names the stretch."""
    ae = runtime / "ae"
    designs = {"road": ("road.ae", ROAD_FILES), "arch": ("bridge.ae", BRIDGE_FILES)}
    built = {}
    for climb, kind in ((3, "std_bents"), (3, "std_piers"), (3, "std_beam"), (4, "std_bents")):
        with private_site(target) as site:
            prepare(site, bridge("arch", ("carries = road", f"type = {kind}")))
            road = ROAD.replace(f"[29, {DECK}, 16]", f"[29, {DECK + climb}, 16]")
            (assembly(site) / "road.ae").write_text(road)
            inputs = selectors(site)
            solve_and_accept(ae, site, inputs, designs)
            cells, _ = planned(ae, site, inputs)
            built[climb, kind] = set(cells["arch"])
            if (climb, kind) == (3, "std_bents"):
                a_built_bridge_keeps_its_steps(ae, site, inputs, designs)

    # A block in the air beside each level stretch.
    beside = {
        (x, DECK + level, 13): "stone_bricks" for level, x in enumerate((4, 11, 20, 27))
    }
    with private_site(target) as site:
        prepare(site, bridge("arch", ("carries = road", "type = std_bents")))
        (assembly(site) / "road.ae").write_text(ROAD.replace(f"[29, {DECK}, 16]", f"[29, {DECK + 3}, 16]"))
        inputs = selectors(site, beside)
        solve_and_accept(ae, site, inputs, designs)
        cells, _ = planned(ae, site, inputs)
        assert set(cells["arch"]) == built[3, "std_bents"], set(cells["arch"]) ^ built[3, "std_bents"]

    a_cliff_holds_some_stretches(ae, target, designs)

    # The road climbs 3 at stations 5, 14 and 23, from x 2. The stretch from x 16 to x 24 has no
    # bent, so the cell under the higher side of each of its steps is closed.
    under = {(x, y, z) for x, y in ((16, DECK + 1), (25, DECK + 2)) for z in range(14, 19)}
    assert under <= built[3, "std_bents"], sorted(under - built[3, "std_bents"])
    assert not {(7, DECK, z) for z in range(14, 19)} & built[3, "std_bents"]

    keep = ", ".join(
        f"{{ box = {{ min = [{x}, {y}, 14] max = [{x}, {y}, 18] }} }}"
        for x, y in ((16, DECK + 1), (25, DECK + 2))
    )
    with private_site(target) as site:
        prepare(site, bridge("arch", ("carries = road", "type = std_bents", f"keep = [{keep}]")))
        road = ROAD.replace(f"[29, {DECK}, 16]", f"[29, {DECK + 3}, 16]")
        (assembly(site) / "road.ae").write_text(road)
        inputs = selectors(site)
        stopped = run(ae, site, "solve", "--stale", *inputs, expect=1)[-1]["result"]
        summary = stopped["report"]["summary"]
        assert summary.startswith("The deck of road from station 14 to station 22 would hang"), summary


# Each has sites of its own, so they can run side by side.
BRIDGE_CHECKS = (
    own_paths,
    legs_in_an_s_curve,
    close_built_gaps,
    piers_in_wide_water,
    carrying_a_road,
    crossing_a_road,
    earthworks_at_the_abutments,
    a_changed_span,
    supports_from_a_start,
    a_moved_pier,
    a_moved_arch_and_a_moved_suspension_bridge,
    a_built_block_in_the_way,
    earthworks_beside_a_hill,
    changes_under_a_climbing_road,
    changes_under_torches,
    a_tree_an_earthwork_felled_too,
    a_tree_only_the_bridge_felled,
    its_own_logs_in_a_felled_trunk,
    parts_move_with_their_bridge,
    arches_solved_again_save_the_same_bytes,
    open_ends_and_legs_in_the_air,
    a_low_beam_and_a_gap,
    nothing_to_bridge,
    a_bridge_that_climbs_around_a_curve,
    a_road_that_climbs_around_a_curve,
    a_bridge_that_falls_round_a_small_turn,
    a_road_that_climbs_between_supports,
)
