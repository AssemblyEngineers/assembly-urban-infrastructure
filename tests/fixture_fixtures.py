"""The kind `fixtures` against the real runtime, over the bridge check's world: pylons with a wire
between them, bollards beside a road and lamps in a bridge's parapet slot, which move with it."""

import json
import re
import shutil
from types import SimpleNamespace

import fixture_apply
import fixture_bridge
import fixture_viaduct
from fixture_acceptance import STRUCTURE_FILES, accept_solution, solved_payload
from fixture_ae import run
from fixture_capture import AIR, family, planned_cells, save_capture
from fixture_kits import with_hand_built
from fixture_publication import private_site
from fixture_road import ROAD_FILES
from fixture_runtime import ROOT
from fixture_wall import Walled, cells_of_capture, differences, wall
from fixture_world import assembly, assembly_file, state
from proof.catalog import CASES as PROOF_CASES
import shipped_kits
import type_goldens

# How the review of solved fixtures ends: the rows of the check that ran.
CHECKED = (
    " Checked: clearance_below, cells_allowed, inside_declared_box, removals_allowed,"
    " water_unchanged, parts_stand, links_meet_parts."
)
# The highest ground of the western terrace, which the pylons and the road lie on.
TOP = fixture_bridge.TOP
DECK = fixture_bridge.DECK
BOLLARD = "minecraft:dark_oak_fence"
WATER = {"block": "minecraft:water", "properties": {"level": "0"}}


def fixtures(name, *members):
    return f"fixtures {name} {{\n" + "".join(f"  {line}\n" for line in members) + "}\n"


def planned(ae, site, inputs):
    """Plan with no finding. Give each element's written blocks by position, and the report of the
    fixtures."""
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event
    plan = site / event["path"]
    written = {}
    for cell in planned_cells(plan):
        owner = (cell["owner"] or {}).get("element")
        written.setdefault(owner, {})[tuple(cell["at"])] = cell.get("to", AIR)["block"]
    for found in written.values():
        for at in [at for at, to in found.items() if to == AIR["block"]]:
            del found[at]
    report = plan / "reports/urban_infrastructure.fixtures.json"
    return written, json.loads(report.read_bytes())


def columns(cells):
    return sorted({(x, z) for x, _, z in cells})


def pylons_along_a_path(runtime, target):
    """Two pylons on the terrace and a wire between their arms that sags and clears the ground."""
    ae = runtime / "ae"
    design = fixtures(
        "pylons",
        f"path = [[1, {TOP}, 2], [1, {TOP}, 30]]",
        'kit = "kits/fixtures.aekit"',
        "part = pylon",
        "every = 24",
        "link = cable",
    )
    with private_site(target) as site:
        fixture_bridge.prepare(site, design)
        inputs = fixture_bridge.selectors(site)
        designs = {"pylons": ("bridge.ae", STRUCTURE_FILES)}
        summary = fixture_bridge.solve_and_accept(ae, site, inputs, designs)["pylons"]
        assert summary == "2 of 2 places take a part." + CHECKED, summary

        cells, report = planned(ae, site, inputs)
        assert report["pylons"] == {"parts_placed": 2, "parts_skipped": 0, "runs_left_out": 0}, report
        found = cells["pylons"]
        wire = {at for at, to in found.items() if to == "minecraft:iron_bars"}
        masts = {at for at, to in found.items() if to == "minecraft:dark_oak_fence"}
        # Each pylon stands on the terrace, its arm across the line.
        assert columns(masts) == [(x, z) for x in (0, 1, 2) for z in (2, 26)], sorted(masts)
        assert min(y for _, y, _ in masts) == TOP + 1
        # The wire runs from arm to arm, a block lower in the middle, well over the ground.
        top = TOP + 5
        assert sorted({z for _, _, z in wire}) == list(range(3, 26)), sorted(wire)
        assert {(1, top, 3), (1, top, 25)} <= wire, sorted(wire)
        assert min(y for _, y, _ in wire) == top - 1, sorted(wire)
        assert len(found) == len(wire) + len(masts)


def bollards_beside_a_road(runtime, target):
    """Bollards along the edge of a road. A keep box takes one of them and moves no other."""
    ae = runtime / "ae"
    road = (
        f"road road {{\n  line = [[1, {TOP}, 2], [1, {TOP}, 20]]\n"
        '  radius = []\n  width = 3\n  kit = "kits/road.aekit"\n}\n'
    )
    members = ("carries = road", "part = bollard", "every = 6", "side = left", "offset = 2")
    with private_site(target) as site:
        fixture_bridge.prepare(site, fixtures("bollards", *members))
        (assembly(site) / "road.ae").write_text(road)
        inputs = fixture_bridge.selectors(site)
        designs = {"road": ("road.ae", ROAD_FILES), "bollards": ("bridge.ae", STRUCTURE_FILES)}
        summary = fixture_bridge.solve_and_accept(ae, site, inputs, designs)["bollards"]
        assert summary == "4 of 4 places take a part." + CHECKED, summary

        cells, _ = planned(ae, site, inputs)
        beside = [(3, TOP + 1, z) for z in (2, 8, 14, 20)]
        assert sorted(cells["bollards"]) == beside, sorted(cells["bollards"])

        box = f"keep = [{{ box = {{ min = [3, {TOP + 1}, 7] max = [3, {TOP + 1}, 9] }} }}]"
        (assembly(site) / "bridge.ae").write_text(fixtures("bollards", *members, box))
        designs = {"bollards": ("bridge.ae", STRUCTURE_FILES)}
        summary = fixture_bridge.solve_and_accept(ae, site, inputs, designs)["bollards"]
        assert summary == "3 of 4 places take a part. Skipped: keep_box 1." + CHECKED, summary
        assert b"keep_box" in solved_payload(site, "bollards", "solved")

        cells, report = planned(ae, site, inputs)
        assert report["bollards"] == {"parts_placed": 3, "parts_skipped": 1, "runs_left_out": 0}, report
        assert sorted(cells["bollards"]) == [beside[0], *beside[2:]], sorted(cells["bollards"])


def bollards_at_the_edge_of_the_site(runtime, target):
    """Bollards on both sides of a slanted line beside the edge of the site. The place outside is
    skipped, and the others stand where they do on the same line 4 blocks farther in."""
    ae = runtime / "ae"
    members = ("part = bollard", "every = 4", "side = both", "offset = 2")
    found = []
    for east in (0, 4):
        path = f"path = [[{1 + east}, {TOP}, 23], [{3 + east}, {TOP}, 29]]"
        with private_site(target) as site:
            fixture_bridge.prepare(site, fixtures("edge", path, *members))
            inputs = fixture_bridge.selectors(site)
            designs = {"edge": ("bridge.ae", STRUCTURE_FILES)}
            summary = fixture_bridge.solve_and_accept(ae, site, inputs, designs)["edge"]
            cells, _ = planned(ae, site, inputs)
            found.append((summary, sorted((x - east, y, z) for x, y, z in cells["edge"])))

    (at_the_edge, near), (farther_in, far) = found
    assert at_the_edge == "5 of 6 places take a part. Skipped: outside_site 1." + CHECKED, found
    assert farther_in == "6 of 6 places take a part." + CHECKED, found
    assert near == [at for at in far if at[0] >= 0] and len(far) == len(near) + 1, found


def bollards_leave_ground_that_holds_a_block(runtime, target):
    """A torch and a rail stand on blocks of soil in the line, the rail with a bank beside it. A
    bollard there would take the soil from under them, so those places are skipped and the soil
    stays."""
    ae = runtime / "ae"
    design = fixtures(
        "bollards", f"path = [[3, {TOP}, 24], [3, {TOP}, 28]]", "part = bollard", "every = 2"
    )
    standing = {
        (3, TOP + 1, 24): "dirt",
        (3, TOP + 2, 24): "torch",
        (3, TOP + 1, 28): "dirt",
        (3, TOP + 2, 28): "rail",
        (4, TOP + 1, 28): "dirt",
        (4, TOP + 2, 28): "dirt",
    }
    with private_site(target) as site:
        fixture_bridge.prepare(site, design)
        inputs = fixture_bridge.selectors(site, standing)
        designs = {"bollards": ("bridge.ae", STRUCTURE_FILES)}
        summary = fixture_bridge.solve_and_accept(ae, site, inputs, designs)["bollards"]
        assert summary == "1 of 3 places take a part. Skipped: holds_block 2." + CHECKED, summary
        cells, _ = planned(ae, site, inputs)
        assert sorted(cells["bollards"]) == [(3, TOP + 1, 26)], cells


def a_built_line_lowered_by_one_keeps_its_parts(runtime, target):
    """The posts that a line built stand on the ground that the lowered line takes. They go with
    the move, so they hold nothing."""
    ae = runtime / "ae"

    def row(height):
        path = f"path = [[3, {height}, 24], [3, {height}, 28]]"
        return fixtures("bollards", path, "part = bollard", "every = 2")

    with private_site(target) as site:
        fixture_bridge.prepare(site, row(TOP))
        inputs = fixture_bridge.selectors(site)
        designs = {"bollards": ("bridge.ae", STRUCTURE_FILES)}
        fixture_bridge.solve_and_accept(ae, site, inputs, designs)
        built = build(ae, site, inputs)

        (assembly(site) / "bridge.ae").write_text(row(TOP - 1))
        summary = fixture_bridge.solve_and_accept(ae, site, built, designs)["bollards"]
        assert summary == "3 of 3 places take a part." + CHECKED, summary
        cells, _ = planned(ae, site, built)
        assert sorted(cells["bollards"]) == [(3, TOP, z) for z in (24, 26, 28)], cells


def bollards_along_a_tight_bend(runtime, target):
    """A line turns back 4 blocks on, too soon for a row 5 blocks inside it. The places along its
    two legs still stand."""
    ae = runtime / "ae"
    design = fixtures(
        "bollards",
        f"path = [[1, {TOP}, 23], [9, {TOP}, 23], [9, {TOP}, 27], [1, {TOP}, 27]]",
        "radius = [2, 2]",
        "part = bollard",
        "every = 4",
        "side = right",
        "offset = 5",
    )
    with private_site(target) as site:
        fixture_bridge.prepare(site, design)
        inputs = fixture_bridge.selectors(site)
        designs = {"bollards": ("bridge.ae", STRUCTURE_FILES)}
        summary = fixture_bridge.solve_and_accept(ae, site, inputs, designs)["bollards"]
        assert summary == "4 of 6 places take a part. Skipped: tight_bend 2." + CHECKED, summary
        cells, _ = planned(ae, site, inputs)
        found = columns(cells["bollards"])
        assert found == [(1, 22), (1, 28), (5, 22), (5, 28)], found


def lamps_in_a_parapet(runtime, target):
    """Lamps at the places of a bridge's parapet slot stand on the parapet, and a stale solve takes
    them along when the bridge moves."""
    ae = runtime / "ae"
    lamps = fixtures("lamps", "carries = arch", "slot = parapet", "part = lamp_single", "every = 8")

    def lamp_columns(z):
        return sorted((x, z + side) for x in (2, 10, 18, 26) for side in (-2, 2))

    def with_arms(z):
        # The arms reach inward from both parapets.
        return sorted((x, z + side) for x in (2, 10, 18, 26) for side in (-2, -1, 1, 2))

    with private_site(target) as site:
        fixture_bridge.prepare(site, fixture_bridge.own("arch", 16))
        (assembly(site) / "lamps.ae").write_text(lamps)
        inputs = fixture_bridge.selectors(site)
        designs = {
            "arch": ("bridge.ae", fixture_bridge.BRIDGE_FILES),
            "lamps": ("lamps.ae", STRUCTURE_FILES),
        }
        summaries = fixture_bridge.solve_and_accept(ae, site, inputs, designs)
        assert summaries["lamps"] == "8 of 8 places take a part." + CHECKED, summaries

        cells, report = planned(ae, site, inputs)
        assert report["lamps"] == {"parts_placed": 8, "parts_skipped": 0, "runs_left_out": 0}, report
        found = cells["lamps"]
        assert columns(found) == with_arms(16), columns(found)
        # Each lamp starts on the block over its parapet.
        for x, z in lamp_columns(16):
            lowest = min(y for one, y, other in found if (one, other) == (x, z))
            assert cells["arch"][x, lowest - 1, z] == "minecraft:stone_brick_wall", (x, lowest, z)

        (assembly(site) / "bridge.ae").write_text(fixture_bridge.own("arch", 14))
        summaries = fixture_bridge.solve_and_accept(ae, site, inputs, designs)
        assert summaries["lamps"] == "8 of 8 places take a part." + CHECKED, summaries
        cells, _ = planned(ae, site, inputs)
        assert columns(cells["lamps"]) == with_arms(14), columns(cells["lamps"])


def lamps_between_two_bridges(runtime, target):
    """Each bridge's lamps face its deck even where the other deck is in reach."""
    ae = runtime / "ae"
    with private_site(target) as site:
        fixture_bridge.prepare(site, fixture_bridge.own("arch", 12) + fixture_bridge.own("other", 20))
        second = fixtures("second", "carries = other", *LAMPS[1:])
        (assembly(site) / "lamps.ae").write_text(fixtures("lamps", *LAMPS) + second)
        inputs = fixture_bridge.selectors(site)
        designs = LAMPS_ON_ARCH | {
            "other": ("bridge.ae", fixture_bridge.BRIDGE_FILES),
            "second": ("lamps.ae", STRUCTURE_FILES),
        }
        fixture_bridge.solve_and_accept(ae, site, inputs, designs)
        cells, report = planned(ae, site, inputs)
        for name, z in (("lamps", 12), ("second", 20)):
            assert report[name]["parts_placed"] == 8, report
            assert {at[2] - z for at in cells[name]} == {-2, -1, 1, 2}, cells[name]


def lamps_under_a_crown(runtime, target):
    """A bridge cuts back the crown of a tree beside its deck, so the lamp in one of those cells is
    skipped and the others stand. Once the bridge is built and solved again, it stands too."""
    ae = runtime / "ae"
    lamps = fixtures("lamps", "carries = arch", "slot = parapet", "part = lamp_single", "every = 8")
    with private_site(target) as site:
        fixture_bridge.prepare(site, fixture_bridge.own("arch", 16))
        (assembly(site) / "lamps.ae").write_text(lamps)
        crown = fixture_bridge.tree(10, 12, fixture_bridge.FLOOR, 14)
        inputs = fixture_bridge.selectors(site, crown)
        designs = {
            "arch": ("bridge.ae", fixture_bridge.BRIDGE_FILES),
            "lamps": ("lamps.ae", STRUCTURE_FILES),
        }
        summaries = fixture_bridge.solve_and_accept(ae, site, inputs, designs)
        skipped = "7 of 8 places take a part. Skipped: overlaps_built 1."
        assert summaries["lamps"] == skipped + CHECKED, summaries

        built = build(ae, site, inputs)
        summaries = fixture_bridge.solve_and_accept(ae, site, built, designs)
        assert summaries["lamps"] == "8 of 8 places take a part." + CHECKED, summaries


def two_sets_on_one_parapet(runtime, target):
    """Lamps and posts of two kits at the same places of a parapet. Neither names the other, so the
    plan warns both of the cells that the later takes."""
    ae = runtime / "ae"
    members = ("carries = arch", "slot = parapet", "every = 8")
    lamps = fixtures("lamps", "part = lamp_single", *members)
    kit = 'kit = "urban_infrastructure:kits/modern_concrete.aekit"'
    posts = fixtures("posts", "part = bollard", kit, *members)
    with private_site(target) as site:
        fixture_bridge.prepare(site, fixture_bridge.own("arch", 16))
        (assembly(site) / "lamps.ae").write_text(lamps + posts)
        inputs = fixture_bridge.selectors(site)
        designs = {
            "arch": ("bridge.ae", fixture_bridge.BRIDGE_FILES),
            "lamps": ("lamps.ae", STRUCTURE_FILES),
            "posts": ("lamps.ae", STRUCTURE_FILES),
        }
        fixture_bridge.solve_and_accept(ae, site, inputs, designs)

        event = run(ae, site, "plan", *inputs)[-1]
        assert event["event"] == "finished", event
        found = [(one["code"], one["name"]) for one in event["findings"]]
        assert found == [("AE3006", "lamps"), ("AE3006", "posts")], event
        first, second = event["findings"]
        assert first["cells"] == second["cells"], event


def build(ae, site, inputs, allowed=()):
    """Plan with no finding but those of a cause in `allowed`, and give the inputs with the planned
    cells written into the capture."""
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished", event
    assert {found["cause"] for found in event["findings"]} <= set(allowed), event
    placed = {
        tuple(cell["at"]): cell.get("to", AIR) for cell in planned_cells(site / event["path"])
    }
    return with_hand_built(site, inputs, placed)


LAMPS = ("carries = arch", "slot = parapet", "part = lamp_single", "every = 8")
LAMPS_ON_ARCH = {
    "arch": ("bridge.ae", fixture_bridge.BRIDGE_FILES),
    "lamps": ("lamps.ae", STRUCTURE_FILES),
}


def lamps_built_on_a_bridge(ae, site, inputs=None, members=LAMPS):
    """Solve and build a bridge along z 16 with a lamp at each place of its parapet slot. Give the
    lamps' cells and the inputs with both built."""
    fixture_bridge.prepare(site, fixture_bridge.own("arch", 16))
    (assembly(site) / "lamps.ae").write_text(fixtures("lamps", *members))
    inputs = inputs or fixture_bridge.selectors(site)
    fixture_bridge.solve_and_accept(ae, site, inputs, LAMPS_ON_ARCH)
    cells, _ = planned(ae, site, inputs)
    return cells["lamps"], build(ae, site, inputs)


# What a solve says of more than one block that would lose what holds it.
LEFT = " blocks that are not its own would lose what holds them here"


def left_on_nothing(count, block, at):
    """What a solve says of the blocks that are not its own and that would lose what holds them."""
    where = f"the minecraft:{block} at {list(at)}. The plan judges "
    if count == 1:
        return f" 1 block that is not its own would lose what holds it here, {where}it."
    return f" {count}{LEFT}, the first {where}them."


SNOW = {"block": "minecraft:snow", "properties": {"layers": "1"}}


def plain(block):
    return {"block": f"minecraft:{block}", "properties": {}}


def with_snow(site, inputs):
    """The inputs with a registry that lists snow, in its layers, and a poppy, each of which needs
    the block under it, as in the game."""
    registry, snapshot = inputs[1], inputs[3]
    registries = state(site) / "registry"
    listed = json.loads((registries / (registry + ".json")).read_bytes())
    layers = {"default": {"layers": "1"}, "properties": {"layers": [str(n) for n in range(1, 9)]}}
    listed["blocks"]["minecraft:snow"] = family(False) | {"states": layers}
    listed["blocks"].setdefault("minecraft:poppy", family(False))
    for plant in ("minecraft:snow", "minecraft:poppy"):
        listed["blocks"][plant]["traits"]["support"] = [{"direction": "down", "when": {}}]
    return ("--registry", save_capture(registries, listed), "--snapshot", snapshot)


def in_the_air(world, snow):
    """The cells of some snow where it is still there with air under it."""
    return sorted(
        (x, y, z)
        for x, y, z in snow
        if world[x, y, z]["block"] == SNOW["block"] and world[x, y - 1, z] == AIR
    )


def snow_on(cells):
    """Snow on the highest of some cells in each column."""
    tops = {}
    for x, y, z in cells:
        tops[x, z] = max(y, tops.get((x, z), y))
    return {(x, y + 1, z): SNOW for (x, z), y in tops.items()}


def blocked(ae, site, inputs):
    """A plan that cannot be applied. Give the cells that its findings list, by code and
    element."""
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished", event
    assert json.loads((site / event["path"] / "manifest.json").read_bytes())["blocking"], event
    servers = ("--servers", str(site / "servers.json"), "--server", "none")
    refusal = run(ae, site, "apply", event["plan_id"], *servers, expect=1)[-1]
    assert [found["cause"] for found in refusal["findings"]] == ["blocking"], refusal
    cells = {}
    for found in event["findings"]:
        cells.setdefault((found["code"], found["name"]), []).extend(map(tuple, found["cells"]))
    return {finding: sorted(listed) for finding, listed in cells.items()}


def moving_a_built_bridge(runtime, target):
    """A bridge with snow on the lamps built on it moves with one edit, one stale solve and one
    plan. Its solve leaves the lamps to their own solve, which takes them from the old places with
    the snow. What stands then is what a bridge built at the new place alone would have, and the
    move back gives what stood first."""
    ae = runtime / "ae"
    # Keep the original facing so a move of two blocks never puts one arm over another.
    members = (*LAMPS, "faces = line")
    with private_site(target) as site:
        lamps, first = lamps_built_on_a_bridge(ae, site, members=members)
        stood = cells_of_capture(site, first[3])
        snow = snow_on(lamps)
        snowed = with_hand_built(site, with_snow(site, first), snow)

        (assembly(site) / "bridge.ae").write_text(fixture_bridge.own("arch", 14))
        summaries = fixture_bridge.solve_and_accept(ae, site, snowed, LAMPS_ON_ARCH)
        # The snow over the lamps on one side is over the new deck, where the bridge clears it anyway.
        # The snow over those on the other hangs on them alone, and is counted with them.
        said = left_on_nothing(len(lamps) + len(snow) // 2, "dark_oak_fence", (2, DECK + 2, 14))
        assert summaries["arch"].endswith(said), summaries
        assert summaries["lamps"] == "8 of 8 places take a part." + CHECKED, summaries
        moved = build(ae, site, snowed)
        now = cells_of_capture(site, moved[3])

        with private_site(target) as alone:
            fixture_bridge.prepare(alone, fixture_bridge.own("arch", 14))
            (assembly(alone) / "lamps.ae").write_text(fixtures("lamps", *members))
            fresh = fixture_bridge.selectors(alone)
            fixture_bridge.solve_and_accept(ae, alone, fresh, LAMPS_ON_ARCH)
            there = cells_of_capture(alone, build(ae, alone, fresh)[3])
        assert now == there, differences(now, there)

        (assembly(site) / "bridge.ae").write_text(fixture_bridge.own("arch", 16))
        fixture_bridge.solve_and_accept(ae, site, moved, LAMPS_ON_ARCH)
        back = cells_of_capture(site, build(ae, site, moved)[3])
        assert back == stood, differences(back, stood)


def turning_built_lamps_inward(runtime, target):
    """The old facing at a slot gives way to the new default in one plan, with both posts kept."""
    ae = runtime / "ae"
    with private_site(target) as site:
        lamps, built = lamps_built_on_a_bridge(ae, site, members=(*LAMPS, "faces = line"))
        assert {z for _, _, z in lamps} == {14, 15, 18, 19}
        (assembly(site) / "lamps.ae").write_text(fixtures("lamps", *LAMPS))
        summaries = fixture_bridge.solve_and_accept(ae, site, built, LAMPS_ON_ARCH)
        assert summaries["lamps"] == "8 of 8 places take a part." + CHECKED, summaries
        heads = {(x, y, z) for (x, y, z), block in lamps.items() if block == "minecraft:lantern"}
        expected = {(x, y, 17) for x, y, z in heads if z == 19}
        assert len(expected) == 4
        now = cells_of_capture(site, build(ae, site, built, allowed=("nothing_written",))[3])
        assert all(now[at] == AIR for at in lamps if at[2] == 19)
        assert all(now[at]["block"] == "minecraft:lantern" for at in expected)
        assert all(now[at]["block"] == block for at, block in lamps.items() if at[2] != 19)


def raising_a_built_bridge(runtime, target):
    """A deck raised by one would take the cells where its lamps stand, which stops the bridge's
    solve. A keep box takes the lamps away first. The bridge then rises and they are placed on it
    again, and what stands is what a bridge built that high alone would have."""
    ae = runtime / "ae"
    keep = "keep = [{ box = { min = [0, -64, 0] max = [31, 8, 31] } }]"
    raised = fixture_bridge.own("arch", 16, height=DECK + 1)
    with private_site(target) as site:
        _, built = lamps_built_on_a_bridge(ae, site)

        (assembly(site) / "bridge.ae").write_text(raised)
        event = run(ae, site, "solve", "--stale", *built, expect=1)[-1]
        summary = event["result"]["report"]["summary"]
        assert "cells_allowed" in summary, summary

        (assembly(site) / "bridge.ae").write_text(fixture_bridge.own("arch", 16))
        (assembly(site) / "lamps.ae").write_text(fixtures("lamps", *LAMPS, keep))
        summaries = fixture_bridge.solve_and_accept(ae, site, built, LAMPS_ON_ARCH)
        assert summaries["lamps"].startswith("0 of 8 places take a part."), summaries
        cleared = build(ae, site, built)

        (assembly(site) / "bridge.ae").write_text(raised)
        (assembly(site) / "lamps.ae").write_text(fixtures("lamps", *LAMPS))
        summaries = fixture_bridge.solve_and_accept(ae, site, cleared, LAMPS_ON_ARCH)
        assert summaries["lamps"] == "8 of 8 places take a part." + CHECKED, summaries
        now = cells_of_capture(site, build(ae, site, cleared)[3])

        with private_site(target) as alone:
            fixture_bridge.prepare(alone, raised)
            (assembly(alone) / "lamps.ae").write_text(fixtures("lamps", *LAMPS))
            fresh = fixture_bridge.selectors(alone)
            fixture_bridge.solve_and_accept(ae, alone, fresh, LAMPS_ON_ARCH)
            there = cells_of_capture(alone, build(ae, alone, fresh)[3])
        assert now == there, differences(now, there)


def lamps_solved_after_their_raised_bridge(runtime, target):
    """A built bridge that climbs is raised, solved and accepted by itself. Its lamps then still
    stand in cells that the bridge takes, which the plan stops at and a solve of the lamps does
    not."""
    ae = runtime / "ae"

    def climbing(up):
        deck = DECK + up
        path = f"path = [[2, {deck}, 16], [20, {deck + 3}, 16], [29, {deck + 3}, 16]]"
        return fixture_bridge.bridge("arch", (path, "width = 5"))

    def accept(name, result):
        assert result["outcome"] == "done", (name, result)
        design, members = LAMPS_ON_ARCH[name]
        accept_solution(site, result, name, members, design)

    def settle(inputs):
        """Accepts what is still to be solved, which is nothing where both were just accepted."""
        for name, result in fixture_bridge.solve_stale(ae, site, inputs).items():
            accept(name, result)
        event = run(ae, site, "plan", *inputs)[-1]
        assert event["event"] == "finished", event
        return event, planned_cells(site / event["path"])

    def built(inputs):
        event, cells = settle(inputs)
        assert cells
        fixture_apply.apply(SimpleNamespace(ae=ae, site=site, inputs=inputs), event["plan_id"])
        inputs = with_hand_built(
            site, inputs, {tuple(cell["at"]): cell.get("to", AIR) for cell in cells})
        assert settle(inputs)[1] == [], "a built bridge and its lamps settle"
        return inputs

    def one(name, solver):
        result = run(ae, site, "solve", name, "--component", "urban_infrastructure",
                     "--solver", solver, *inputs)[-1]["result"]
        accept(name, result)

    with private_site(target) as site:
        fixture_bridge.prepare(site, climbing(0))
        (assembly(site) / "lamps.ae").write_text(fixtures("lamps", *LAMPS, "faces = road"))
        inputs = built(fixture_bridge.selectors(site))
        (assembly(site) / "bridge.ae").write_text(climbing(1))
        one("arch", "bridge")
        one("lamps", "fixtures")
        built(inputs)
    print("solved the lamps of a raised bridge after the bridge alone")


def a_shelf_between_lamps_that_move(runtime, target):
    """Planks that somebody put between two lamps carry dirt and a flower. The bridge moves so that
    new lamps come to hold them. Nothing of the shelf goes, the natural blocks neither, since they
    hang together with the planks."""
    ae = runtime / "ae"
    shelf = {
        (10, DECK + 2, 17): plain("oak_planks"),
        (10, DECK + 2, 16): plain("oak_planks"),
        (10, DECK + 3, 16): plain("dirt"),
        (10, DECK + 4, 16): plain("poppy"),
    }
    with private_site(target) as site:
        _, built = lamps_built_on_a_bridge(ae, site)
        stocked = with_hand_built(site, with_snow(site, built), shelf)

        (assembly(site) / "bridge.ae").write_text(fixture_bridge.own("arch", 13))
        fixture_bridge.solve_and_accept(ae, site, stocked, LAMPS_ON_ARCH)
        now = cells_of_capture(site, build(ae, site, stocked)[3])
        assert {at: now[at] for at in shelf} == shelf, {at: now[at] for at in shelf}


def a_plank_that_the_raised_deck_will_hold(runtime, target):
    """A plank against a lamp stands where the deck comes to be a block higher and a block over.
    The lamps say nothing of it: the host's new block holds it in the plan."""
    ae = runtime / "ae"
    plank = {(10, DECK + 2, 17): plain("oak_planks")}
    with private_site(target) as site:
        _, built = lamps_built_on_a_bridge(ae, site)
        stocked = with_hand_built(site, built, plank)

        (assembly(site) / "bridge.ae").write_text(fixture_bridge.own("arch", 17, height=DECK + 1))
        summaries = fixture_bridge.solve_and_accept(ae, site, stocked, LAMPS_ON_ARCH)
        assert "what holds" not in summaries["lamps"], summaries
        now = cells_of_capture(site, build(ae, site, stocked)[3])
        assert now[10, DECK + 2, 17] == plain("oak_planks"), now[10, DECK + 2, 17]


def a_shed_at_the_end_of_a_bridge_that_moves(runtime, target):
    """A shed of planks, dirt and grass stands on the end of a deck. When the bridge moves, the plan
    names all of it, the natural blocks too. With a floor under it that another element keeps, the
    same solve leaves it standing: the count was no claim that it would float."""
    ae = runtime / "ae"
    shed = {
        (2, DECK + 1, 16): plain("oak_planks"),
        (3, DECK + 1, 16): plain("oak_planks"),
        (2, DECK + 2, 16): plain("dirt"),
        (2, DECK + 3, 16): plain("poppy"),
        (3, DECK + 2, 16): plain("grass_block"),
    }
    floor = (
        "cells floor {\n"
        f"  box = {{ min = [2, {DECK}, 16] max = [3, {DECK}, 16] }}\n"
        '  block = "minecraft:stone_bricks"\n'
        "}\n"
    )
    bridge = {"arch": LAMPS_ON_ARCH["arch"]}
    with private_site(target) as site:
        fixture_bridge.prepare(site, fixture_bridge.own("arch", 16))
        inputs = with_snow(site, fixture_bridge.selectors(site))
        fixture_bridge.solve_and_accept(ae, site, inputs, bridge)
        stocked = with_hand_built(site, build(ae, site, inputs), shed)

        (assembly(site) / "bridge.ae").write_text(fixture_bridge.own("arch", 26))
        summary = fixture_bridge.solve_and_accept(ae, site, stocked, bridge)["arch"]
        assert summary.endswith(left_on_nothing(5, "oak_planks", (2, DECK + 1, 16))), summary
        found = blocked(ae, site, stocked)
        assert found == {("AE4090", "arch"): sorted(shed)}, found

        (assembly(site) / "floor.ae").write_text(floor)
        now = cells_of_capture(
            site, build(ae, site, stocked, allowed=("nothing_written",))[3]
        )
        assert {at: now[at] for at in shed} == shed, {at: now[at] for at in shed}


def a_bridge_moved_in_water_that_has_risen(runtime, target):
    """Water has risen to a deck with a player's blocks on it. The bridge moves, and the plan writes
    water where the deck was, which holds them: the solve says nothing of them."""
    ae = runtime / "ae"
    mine = {
        (12, DECK + 1, 16): plain("oak_planks"),
        (12, DECK + 2, 16): plain("dirt"),
        (15, DECK + 1, 16): plain("torch"),
    }
    bridge = {"arch": LAMPS_ON_ARCH["arch"]}
    with private_site(target) as site:
        fixture_bridge.prepare(site, fixture_bridge.own("arch", 16, "in_water = yes"))
        (assembly(site) / "settings.ae").write_text(
            "settings urban_infrastructure {\n  clear_over_road = 4\n  clear_over_water = 0\n}\n"
        )
        inputs = fixture_bridge.selectors(site)
        fixture_bridge.solve_and_accept(ae, site, inputs, bridge)
        built = build(ae, site, inputs)
        risen = {
            at: WATER
            for at, content in cells_of_capture(site, built[3]).items()
            if content == AIR and at[1] <= DECK
        }
        stocked = with_hand_built(site, built, risen | mine)

        moved = fixture_bridge.own("arch", 26, "in_water = yes", height=DECK + 2)
        (assembly(site) / "bridge.ae").write_text(moved)
        summary = fixture_bridge.solve_and_accept(ae, site, stocked, bridge)["arch"]
        assert "what holds" not in summary, summary
        now = cells_of_capture(site, build(ae, site, stocked)[3])
        assert {at: now[at] for at in mine} == mine, {at: now[at] for at in mine}
        assert now[12, DECK, 16] == WATER, now[12, DECK, 16]


def snow_on_bollards_that_move(runtime, target):
    """Snow that rests on posts along a path goes with them when the line moves."""
    ae = runtime / "ae"
    with private_site(target) as site:
        fixture_bridge.prepare(site, bollard_row(TOP, 3))
        world = Built(ae, site, BOLLARDS)
        world.build()
        world.inputs = with_snow(site, world.inputs)
        snow = snow_on((3, TOP + 1, z) for z in ROW)
        world.put(snow)

        (assembly(site) / "bridge.ae").write_text(bollard_row(TOP, 8))
        placed = world.build()
        assert {at: placed.get(at) for at in snow} == dict.fromkeys(snow, AIR), placed


def snow_that_falls_after_a_solve(runtime, target):
    """Posts along a bank move by a block, and after their solve snow falls on the old ones and the
    bank. The snow on the bank holds the snow beside it, so the solve does not get stale, but the
    plan stops. Another solve by name takes the snow on the posts with them."""
    ae = runtime / "ae"

    def row(x):
        path = f"path = [[{x}, {TOP}, 10], [{x}, {TOP}, 26]]"
        return fixtures("bollards", path, "part = bollard", "every = 4")

    bank = {(2, TOP + 1, z): "dirt" for z in range(10, 27)}
    with private_site(target) as site:
        fixture_bridge.prepare(site, row(3))
        world = Built(ae, site, BOLLARDS, bank)
        posts = [at for at, now in world.build().items() if now["block"] == BOLLARD]

        (assembly(site) / "bridge.ae").write_text(row(4))
        fixture_bridge.solve_and_accept(ae, site, world.inputs, BOLLARDS)
        world.inputs = with_snow(site, world.inputs)
        snow = snow_on(posts)
        world.put(snow | snow_on(bank))
        found = blocked(ae, site, world.inputs)
        assert found == {("AE5004", "bollards"): sorted(snow)}, found

        placed = world.build()
        assert {at: placed.get(at) for at in snow} == dict.fromkeys(snow, AIR), placed


def a_bridge_moved_from_under_a_players_blocks(runtime, target):
    """A torch, a fence and a plant of two blocks that stand on a built deck stop no solve when the
    bridge moves. The plan cannot be applied, and names them. A plant of the game is ground cover,
    which the bridge takes with the deck. An anvil on the deck refuses the plan outright."""
    ae = runtime / "ae"
    on = DECK + 1
    halves = {"default": {"half": "lower"}, "properties": {"half": ["lower", "upper"]}}
    bloom = family(False) | {"mod": "garden", "states": halves}
    plant = {
        (x, on + up, 16): {"block": block, "properties": {"half": half}}
        for x, block in ((15, "minecraft:tall_grass"), (20, "garden:tall_bloom"))
        for up, half in ((0, "lower"), (1, "upper"))
    }
    standing = plant | {
        (5, on, 16): {"block": "minecraft:torch", "properties": {}},
        (10, on, 16): {"block": BOLLARD, "properties": {}},
    }
    anvil = {(25, on, 16): {"block": "minecraft:anvil", "properties": {}}}
    bridge = {"arch": LAMPS_ON_ARCH["arch"]}
    with private_site(target) as site:
        fixture_bridge.prepare(site, fixture_bridge.own("arch", 16))
        _, registry, _, snapshot = fixture_bridge.selectors(site)
        registries = state(site) / "registry"
        listed = json.loads((registries / (registry + ".json")).read_bytes())
        listed["mods"]["garden"] = "1.0.0"
        listed["blocks"] |= {"garden:tall_bloom": bloom, "minecraft:anvil": family(False)}
        inputs = ("--registry", save_capture(registries, listed), "--snapshot", snapshot)
        fixture_bridge.solve_and_accept(ae, site, inputs, bridge)
        built = with_hand_built(site, build(ae, site, inputs), standing)

        (assembly(site) / "bridge.ae").write_text(fixture_bridge.own("arch", 26))
        summary = fixture_bridge.solve_and_accept(ae, site, built, bridge)["arch"]
        assert summary.endswith(left_on_nothing(4, "torch", (5, on, 16))), summary
        found = blocked(ae, site, built)
        floating = [(5, on, 16), (10, on, 16), (20, on, 16), (20, on + 1, 16)]
        assert found == {("AE4090", "arch"): floating}, found

        heavy = with_hand_built(site, built, anvil)
        summary = fixture_bridge.solve_and_accept(ae, site, heavy, bridge)["arch"]
        assert summary.endswith(left_on_nothing(5, "torch", (5, on, 16))), summary
        event = run(ae, site, "plan", *heavy, expect=1)[-1]
        assert event["event"] == "refused", event
        assert [found["code"] for found in event["findings"]] == ["AE4162"], event


def blocks_on_built_lamps(runtime, target):
    """A torch on a lamp stops no solve of the lamps. Where the lamp goes, the plan cannot be
    applied and names the torch, while snow on the lamp beside it goes with that lamp. Without the
    torch, the lamps thin out and their element can be deleted as ever, and a bridge that then moves
    from under what is left of them is stopped by the plan."""
    ae = runtime / "ae"
    with private_site(target) as site:
        lamps, built = lamps_built_on_a_bridge(ae, site)
        top = max(y for x, y, z in lamps if (x, z) == (10, 14))
        torch = {(10, top + 1, 14): plain("torch")}
        snow = (10, top + 1, 18)
        lit = with_hand_built(site, with_snow(site, built), torch | {snow: SNOW})

        (assembly(site) / "lamps.ae").write_text(fixtures("lamps", *LAMPS[:-1], "every = 16"))
        summary = fixture_bridge.solve_and_accept(ae, site, lit, LAMPS_ON_ARCH)["lamps"]
        assert summary.endswith(left_on_nothing(1, "torch", (10, top + 1, 14))), summary
        found = blocked(ae, site, lit)
        assert found == {("AE4090", "lamps"): list(torch)}, found

        unlit = with_hand_built(site, lit, {at: AIR for at in torch})
        fixture_bridge.solve_and_accept(ae, site, unlit, LAMPS_ON_ARCH)
        thinned = build(ae, site, unlit)
        assert cells_of_capture(site, thinned[3])[snow] == AIR

        (assembly(site) / "lamps.ae").unlink()
        (assembly(site) / "data/solved/lamps.solved").unlink()
        (assembly(site) / "data/solved/lamps.formation").unlink()
        shutil.rmtree(assembly(site) / "data/stores/urban_infrastructure/lamps")
        bridge = {"arch": LAMPS_ON_ARCH["arch"]}
        fixture_bridge.solve_and_accept(ae, site, thinned, bridge)
        build(ae, site, thinned, allowed=("nothing_written",))

        (assembly(site) / "bridge.ae").write_text(fixture_bridge.own("arch", 14))
        summary = fixture_bridge.solve_and_accept(ae, site, thinned, bridge)["arch"]
        left = len(lamps) // 2
        assert summary.endswith(left_on_nothing(left, "dark_oak_fence", (2, DECK + 2, 14))), summary
        found = blocked(ae, site, thinned)
        assert list(found) == [("AE4090", "arch")], found
        assert len(found["AE4090", "arch"]) == left, found


def a_carried_road_and_lamps_on_a_widened_bridge(runtime, target):
    """A truss that carries a road has lamps built on its chords. Widened by a block on each side,
    it moves from under them in one stale solve and one plan, the road stays, and narrowed again
    everything stands as it first did."""
    ae = runtime / "ae"
    library = (ROOT / "library/bridges.ae").read_text()
    truss = re.search(r"(?ms)^bridge_type std_truss \{$.*?^\}\n", library)[0]
    wide = truss.replace("std_truss", "wide_truss").replace("across = 2", "across = 3")
    members = ("carries = road", "in_water = yes")
    narrow = fixture_bridge.bridge("arch", (*members, "type = std_truss"))
    widened = wide + fixture_bridge.bridge("arch", (*members, "type = wide_truss"))
    designs = LAMPS_ON_ARCH | {"road": ("road.ae", ROAD_FILES)}
    on_the_chords = fixtures("lamps", *(member.replace("parapet", "chord") for member in LAMPS))
    with private_site(target) as site:
        fixture_bridge.prepare(site, narrow)
        (assembly(site) / "road.ae").write_text(fixture_bridge.ROAD)
        (assembly(site) / "lamps.ae").write_text(on_the_chords)
        inputs = fixture_bridge.selectors(site)
        fixture_bridge.solve_and_accept(ae, site, inputs, designs)
        first = build(ae, site, inputs)
        stood = cells_of_capture(site, first[3])

        (assembly(site) / "bridge.ae").write_text(widened)
        summaries = fixture_bridge.solve_and_accept(ae, site, first, designs)
        assert LEFT in summaries["arch"], summaries
        assert summaries["lamps"] == "8 of 8 places take a part." + CHECKED, summaries
        moved = build(ae, site, first, allowed=("nothing_written",))
        now = cells_of_capture(site, moved[3])
        road = {at: content for at, content in stood.items() if at[1] == DECK and 14 <= at[2] <= 18}
        assert all(now[at] == content for at, content in road.items()), differences(now, stood)
        posts = [at for at, content in now.items() if content["block"] == BOLLARD]
        assert {z for _, _, z in posts} == {11, 12, 20, 21}, sorted(posts)

        (assembly(site) / "bridge.ae").write_text(narrow)
        fixture_bridge.solve_and_accept(ae, site, moved, LAMPS_ON_ARCH)
        back = cells_of_capture(site, build(ae, site, moved, allowed=("nothing_written",))[3])
        assert back == stood, differences(back, stood)


def lamps_on_a_moved_wall(runtime, target):
    """Lamps built on the coping of a wall move with it in one stale solve and one plan, and what
    stands then is what a wall built at the new place alone would have."""
    ae = runtime / "ae"
    designs = {"dyke": ("dyke.ae", STRUCTURE_FILES), "lamps": ("lamps.ae", STRUCTURE_FILES)}
    lamps = fixtures("lamps", "carries = dyke", "slot = coping", "part = lamp_single", "every = 8")

    def built(site, z):
        world = Walled(ae, site)
        (assembly(site) / "dyke.ae").write_text(wall(z))
        (assembly(site) / "lamps.ae").write_text(lamps)
        fixture_bridge.solve_and_accept(ae, site, world.inputs, designs)
        return build(ae, site, world.inputs)

    with private_site(target) as site:
        first = built(site, 12)
        (assembly(site) / "dyke.ae").write_text(wall(13))
        summaries = fixture_bridge.solve_and_accept(ae, site, first, designs)
        assert LEFT in summaries["dyke"], summaries
        assert summaries["lamps"] == "2 of 2 places take a part." + CHECKED, summaries
        now = cells_of_capture(site, build(ae, site, first)[3])

        with private_site(target) as alone:
            there = cells_of_capture(alone, built(alone, 13)[3])
        assert now == there, differences(now, there)


def snow_between_two_sets_on_a_moved_bridge(runtime, target):
    """Snow on a truss's chords, between the lamps of one set and the posts of another, goes with
    the chords in one stale solve and one plan, though each set takes the other's parts for blocks
    that somebody built."""
    ae = runtime / "ae"
    on_chords = ("carries = arch", "slot = chord", "every = 6")
    sets = fixtures("lamps", *on_chords, "part = lamp_single", "to = 13")
    sets += fixtures("posts", *on_chords, "part = bollard", "from = 14")
    designs = LAMPS_ON_ARCH | {"posts": ("lamps.ae", STRUCTURE_FILES)}
    truss = "type = std_truss"
    with private_site(target) as site:
        fixture_bridge.prepare(site, fixture_bridge.own("arch", 16, truss))
        (assembly(site) / "lamps.ae").write_text(sets)
        inputs = fixture_bridge.selectors(site)
        fixture_bridge.solve_and_accept(ae, site, inputs, designs)
        cells, _ = planned(ae, site, inputs)
        first = build(ae, site, inputs)
        parts = set(cells["lamps"]) | set(cells["posts"])
        chords = max(y for _, y, _ in cells["arch"])
        snow = {at: SNOW for at in snow_on(cells["arch"]) if at[1] == chords + 1 and at not in parts}
        snowed = with_hand_built(site, with_snow(site, first), snow)

        (assembly(site) / "bridge.ae").write_text(fixture_bridge.own("arch", 24, truss))
        fixture_bridge.solve_and_accept(ae, site, snowed, designs)
        now = cells_of_capture(site, build(ae, site, snowed)[3])
        assert not in_the_air(now, snow), in_the_air(now, snow)


def snow_on_a_moved_wall_under_two_sets(runtime, target):
    """Snow that lay on a wall's coping before two sets of fixtures were built on it goes when the
    wall moves, between the sets and under their parts, in one stale solve and one plan."""
    ae = runtime / "ae"
    designs = {name: (f"{name}.ae", STRUCTURE_FILES) for name in ("dyke", "lamps")}
    designs["posts"] = ("lamps.ae", STRUCTURE_FILES)
    on_coping = ("carries = dyke", "slot = coping", "every = 6")
    sets = fixtures("lamps", *on_coping, "part = lamp_single", "to = 5")
    sets += fixtures("posts", *on_coping, "part = bollard", "from = 6")
    with private_site(target) as site:
        world = Walled(ae, site)
        world.inputs = with_snow(site, world.inputs)
        (assembly(site) / "dyke.ae").write_text(wall(12))
        fixture_bridge.solve_and_accept(ae, site, world.inputs, {"dyke": designs["dyke"]})
        walled = build(ae, site, world.inputs)
        stood = cells_of_capture(site, walled[3])
        # On the coping alone: the test wall gives ground back beside itself whatever lies on it.
        snow = snow_on(
            at for at, content in stood.items() if at[2] == 12 and content != world.start[at]
        )
        snowed = with_hand_built(site, walled, snow)
        (assembly(site) / "lamps.ae").write_text(sets)
        fixture_bridge.solve_and_accept(ae, site, snowed, designs)
        built = build(ae, site, snowed, allowed=("nothing_written",))

        (assembly(site) / "dyke.ae").write_text(wall(14))
        fixture_bridge.solve_and_accept(ae, site, built, designs)
        now = cells_of_capture(site, build(ae, site, built)[3])
        assert not in_the_air(now, snow), in_the_air(now, snow)


def waterlogged(content, wet=True):
    properties = content["properties"] | {"waterlogged": "true" if wet else "false"}
    return {"block": content["block"], "properties": properties}


class Built:
    """A site whose plans are built as they are accepted. `now` holds the content of each cell that
    a plan or a case has put there. `designs` gives the design file and the solved members of each
    element by name, a host before what it carries."""

    def __init__(self, ae, site, designs, standing=None):
        self.ae, self.site, self.designs = ae, site, designs
        self.inputs = fixture_bridge.selectors(site, standing)
        self.now = {}

    def put(self, cells):
        self.inputs = with_hand_built(self.site, self.inputs, cells)
        self.now |= cells

    def solve(self, name, expect=0):
        """Solve an element by name, as after a change to the world, which leaves no element
        pending."""
        kind = "bridge" if name == "arch" else "fixtures"
        one = (name, "--component", "urban_infrastructure", "--solver", kind)
        return run(self.ae, self.site, "solve", *one, *self.inputs, expect=expect)[-1]["result"]

    def accept(self):
        """Solve each element and save its solution, with no plan applied."""
        for name, (design, members) in self.designs.items():
            result = self.solve(name)
            assert result["outcome"] == "done", (name, result)
            accept_solution(self.site, result, name, members, design)

    def build(self, *expected):
        """Solve, plan and write the plan into the capture. Give what it writes. The one finding a
        plan may have, beside those of the causes expected, is that an element had nothing left to
        write."""
        self.accept()
        event = run(self.ae, self.site, "plan", *self.inputs)[-1]
        assert event["event"] == "finished", event
        causes = {found["cause"] for found in event["findings"]}
        assert causes <= {"nothing_written", "sets_no_cells", *expected}, event
        placed = {
            tuple(cell["at"]): cell.get("to", AIR)
            for cell in planned_cells(self.site / event["path"])
        }
        self.put(placed)
        return placed


def bollard_row(height, x, *members):
    path = f"path = [[{x}, {height}, 24], [{x}, {height}, 28]]"
    return fixtures("bollards", path, "part = bollard", "every = 2", *members)


def keep_the_row(x, height):
    return f"keep = [{{ box = {{ min = [{x}, {height}, 23] max = [{x}, {height}, 29] }} }}]"


# The design of the bollards is `bridge.ae`, which `prepare` writes.
BOLLARDS = {"bollards": ("bridge.ae", STRUCTURE_FILES)}
ROW = (24, 26, 28)


def a_wet_bollard(runtime, target):
    """A bollard that somebody has waterlogged stops no solve and stays wet. A line that moves away
    leaves the water where it was."""
    ae = runtime / "ae"
    with private_site(target) as site:
        fixture_bridge.prepare(site, bollard_row(TOP, 3))
        world = Built(ae, site, BOLLARDS)
        world.build()
        post = (3, TOP + 1, 26)
        wet = waterlogged(world.now[post])
        world.put({post: wet})
        assert post not in world.build() and world.now[post] == wet, world.now[post]

        (assembly(site) / "bridge.ae").write_text(bollard_row(TOP, 6))
        placed = world.build()
        assert [placed[3, TOP + 1, z] for z in ROW] == [AIR, WATER, AIR], placed
        assert [placed[6, TOP + 1, z]["block"] for z in ROW] == [BOLLARD] * 3, placed
        world.build()


def a_wet_lamp_on_a_parapet(runtime, target):
    """A waterlogged lamp on a bridge stops no solve and stays wet. Taken away, it leaves its
    water."""
    ae = runtime / "ae"
    lamps = fixtures("lamps", "carries = arch", "slot = parapet", "part = lamp_single", "every = 8")
    designs = {
        "arch": ("bridge.ae", fixture_bridge.BRIDGE_FILES),
        "lamps": ("lamps.ae", STRUCTURE_FILES),
    }
    with private_site(target) as site:
        fixture_bridge.prepare(site, fixture_bridge.own("arch", 16))
        (assembly(site) / "lamps.ae").write_text(lamps)
        world = Built(ae, site, designs)
        built = world.build()
        foot = min(
            (at for at, to in built.items() if to["block"] == BOLLARD and at[2] in (14, 18)),
            key=lambda at: (at[0], at[2], at[1]),
        )
        wet = waterlogged(world.now[foot])
        world.put({foot: wet})
        assert foot not in world.build() and world.now[foot] == wet, world.now[foot]

        keep = "keep = [{ box = { min = [0, -64, 0] max = [31, 8, 31] } }]"
        (assembly(site) / "lamps.ae").write_text(
            fixtures("lamps", "carries = arch", "slot = parapet", "part = lamp_single", "every = 8", keep)
        )
        placed = world.build()
        assert placed[foot] == WATER, (foot, placed.get(foot))
        world.build()


def water_round_a_line(posts, wet):
    """Water over the terrace round the row at x 3, all but the posts, which are dry or wet."""
    cells = {
        (x, TOP + 1, z): WATER if wet else AIR
        for x in range(2, 5)
        for z in range(23, 30)
        if x != 3 or z not in ROW
    }
    return cells | {at: waterlogged(content, wet) for at, content in posts.items()}


def water_that_rises_and_falls(runtime, target):
    """Water rises round a line and falls again. The posts hold water while they stand in it, and
    give it back where they stood once the line has moved."""
    ae = runtime / "ae"
    with private_site(target) as site:
        fixture_bridge.prepare(site, bollard_row(TOP, 3))
        world = Built(ae, site, BOLLARDS)
        world.build()
        posts = {(3, TOP + 1, z): world.now[3, TOP + 1, z] for z in ROW}
        for wet in (True, False, True):
            world.put(water_round_a_line(posts, wet))
            world.build()
            found = [world.now[at]["properties"]["waterlogged"] for at in sorted(posts)]
            assert found == ["true" if wet else "false"] * 3, (wet, found)

        (assembly(site) / "bridge.ae").write_text(bollard_row(TOP, 8))
        placed = world.build()
        assert [placed[at] for at in sorted(posts)] == [WATER] * 3, placed
        world.build()


def moving_and_emptying_a_dry_line_in_new_water(runtime, target):
    """Water rises beside dry posts. Taking them away, by moving the line or by a keep box, leaves
    water where the game would fill their cells."""
    ae = runtime / "ae"
    for design in (bollard_row(TOP, 8), bollard_row(TOP, 3, keep_the_row(3, TOP + 1))):
        with private_site(target) as site:
            fixture_bridge.prepare(site, bollard_row(TOP, 3))
            world = Built(ae, site, BOLLARDS)
            world.build()
            beside = water_round_a_line({}, True)
            world.put(beside)
            world.build()

            (assembly(site) / "bridge.ae").write_text(design)
            placed = world.build()
            assert [placed[3, TOP + 1, z] for z in ROW] == [WATER] * 3, placed
            world.build()


def posts_sunk_in_a_causeway(runtime, target):
    """Posts sunk one deep in a causeway one block wide, with water on both sides, hold water. One
    that is broken, so that its cell fills, is put back. Another block there stops the solve, and a
    line that moves away gives the causeway its ground back."""
    ae = runtime / "ae"
    trench = {(x, TOP, z): "water" for x in (2, 4) for z in range(22, 31)}
    with private_site(target) as site:
        fixture_bridge.prepare(site, bollard_row(TOP - 1, 3))
        world = Built(ae, site, BOLLARDS, trench)
        placed = world.build()
        posts = [(3, TOP, z) for z in ROW]
        wet = [placed[at] for at in posts]
        assert [to["block"] for to in wet] == [BOLLARD] * 3, placed
        assert [to["properties"]["waterlogged"] for to in wet] == ["true"] * 3, wet

        broken = posts[1]
        world.put({broken: WATER})
        placed = world.build()
        assert placed == {broken: wet[1]}, placed

        world.put({broken: {"block": "minecraft:stone", "properties": {}}})
        result = world.solve("bollards", expect=1)
        assert result["outcome"] == "stopped", result
        assert "changed since" in result["report"]["summary"], result

        world.put({broken: WATER})
        (assembly(site) / "bridge.ae").write_text(bollard_row(TOP - 1, 8))
        placed = world.build()
        assert [placed[at]["block"] for at in posts] == ["minecraft:dirt"] * 3, placed
        world.build()


def a_channel_dug_where_ground_was_given_back(runtime, target):
    """A post sunk in a causeway is broken, its cell fills, and a line that moves away gives the
    ground back. A channel that somebody digs there afterwards stays, with a keep box over the old
    row and without one."""
    ae = runtime / "ae"
    trench = {(x, TOP, z): "water" for x in (2, 4) for z in range(22, 31)}
    posts = [(3, TOP, z) for z in ROW]
    broken = posts[1]
    # The last case breaks no old post, so that the history counts no ground of the old row. Its
    # line moves to stand on the ground, and one of the new posts is broken as the channel is dug.
    # That is no sign that the plan was not built.
    for keep, mend in (((), False), ((keep_the_row(3, TOP),), False), ((), True)):
        with private_site(target) as site:
            fixture_bridge.prepare(site, bollard_row(TOP - 1, 3))
            world = Built(ae, site, BOLLARDS, trench)
            world.build()
            if not mend:
                world.put({broken: WATER})
            (assembly(site) / "bridge.ae").write_text(bollard_row(TOP if mend else TOP - 1, 8, *keep))
            placed = world.build()
            assert [placed[at]["block"] for at in posts] == ["minecraft:dirt"] * 3, placed

            new = (8, TOP + 1 if mend else TOP, ROW[1])
            dug = {at: WATER for at in posts} if mend else {broken: WATER}
            world.put({**dug, new: AIR} if mend else dug)
            for _ in range(2):
                placed = world.build()
                assert not set(dug) & set(placed), (keep, mend, placed)
                assert all(world.now[at] == WATER for at in dug), (keep, mend, world.now)
            assert world.now[new]["block"] != AIR["block"], (keep, mend, world.now[new])


def ground_that_no_plan_gave_back(runtime, target):
    """A line of sunk posts moves away and is solved but not built. A post that is broken then, so
    that its cell fills, leaves ground that is still owed, and the next plan gives it back."""
    ae = runtime / "ae"
    trench = {(x, TOP, z): "water" for x in (2, 4) for z in range(22, 31)}
    posts = [(3, TOP, z) for z in ROW]
    broken = posts[1]
    with private_site(target) as site:
        fixture_bridge.prepare(site, bollard_row(TOP - 1, 3))
        world = Built(ae, site, BOLLARDS, trench)
        world.build()
        (assembly(site) / "bridge.ae").write_text(bollard_row(TOP - 1, 8))
        world.accept()

        world.put({broken: WATER})
        world.accept()
        placed = world.build()
        assert [placed.get(at, AIR)["block"] for at in posts] == ["minecraft:dirt"] * 3, placed
        assert world.build() == {}

        # The line moves back before the plan of another move is built, over its broken posts.
        (assembly(site) / "bridge.ae").write_text(bollard_row(TOP - 1, 3))
        world.accept()
        row = [(8, TOP, z) for z in ROW]
        world.put({at: WATER for at in row})
        (assembly(site) / "bridge.ae").write_text(bollard_row(TOP - 1, 8))
        placed = world.build()
        assert all(placed[at]["block"].endswith("_fence") for at in row), placed


def lamps_give_way_to_bollards_in_tall_grass(runtime, target):
    """Bollards take the places of lamps that stand in tall grass. Nothing of a lamp is left over
    them, and a line that moves away gives the grass back."""
    ae = runtime / "ae"
    grass = {
        (3, TOP + up, z): {"block": "minecraft:tall_grass", "properties": {"half": half}}
        for z in ROW
        for up, half in ((1, "lower"), (2, "upper"))
    }
    lamps = bollard_row(TOP, 3).replace("part = bollard", "part = lamp_single")
    with private_site(target) as site:
        fixture_bridge.prepare(site, lamps)
        world = Built(ae, site, BOLLARDS)
        world.put(grass)
        high = [at for at in world.build() if at[1] > TOP + 2]
        assert high, world.now

        (assembly(site) / "bridge.ae").write_text(bollard_row(TOP, 3))
        world.build()
        assert [world.now[3, TOP + 1, z]["block"] for z in ROW] == [BOLLARD] * 3, world.now
        over = [at for at, to in world.now.items() if at[1] > TOP + 1 and to != AIR]
        assert over == [], over
        assert world.build() == {}

        (assembly(site) / "bridge.ae").write_text(bollard_row(TOP, 8))
        world.build()
        assert all(world.now[at] == to for at, to in grass.items()), world.now


# What stands in the cell under each place of a row of bollards, along z. A barrel, a crafting
# table, a chest and a mod's crate carry a part, though no list names them. The mod's reeds give way
# by what the registry says of them. A top slab carries with water in it, and concrete powder where
# something is under it, which the last one lacks.
UNDER = {
    2: plain("barrel"),
    4: plain("crafting_table"),
    6: {"block": "garden:crate", "properties": {}},
    8: {"block": "garden:reeds", "properties": {}},
    10: WATER,
    12: plain("white_carpet"),
    14: plain("poppy"),
    16: AIR,
    18: {"block": "minecraft:farmland", "properties": {"moisture": "0"}},
    20: plain("chest"),
    22: {"block": "minecraft:piston", "properties": {"extended": "false", "facing": "up"}},
    24: {"block": "minecraft:stone_slab", "properties": {"type": "top", "waterlogged": "true"}},
    26: {"block": "minecraft:shulker_box", "properties": {"facing": "up"}},
    28: plain("gray_concrete_powder"),
    30: plain("gray_concrete_powder"),
}
CARRYING = (2, 4, 6, 20, 24, 28)


def with_blocks_of_every_kind(site, inputs):
    """The inputs with a registry that lists the blocks under the row, and sand, which a solve
    asks after."""
    registry, snapshot = inputs[1], inputs[3]
    registries = state(site) / "registry"
    listed = json.loads((registries / (registry + ".json")).read_bytes())
    listed["mods"]["garden"] = "1.0.0"
    moisture = {"default": {"moisture": "0"}, "properties": {"moisture": [str(n) for n in range(8)]}}
    faces = ["down", "east", "north", "south", "up", "west"]
    piston = {
        "default": {"extended": "false", "facing": "north"},
        "properties": {"extended": ["false", "true"], "facing": faces},
    }
    reeds = family(False) | {"mod": "garden"}
    reeds["traits"]["replaceable"] = True
    slab = {
        "default": {"type": "bottom", "waterlogged": "false"},
        "properties": {"type": ["bottom", "double", "top"], "waterlogged": ["false", "true"]},
    }
    box = {"default": {"facing": "up"}, "properties": {"facing": faces}}
    for name in ("sand", "barrel", "crafting_table", "chest", "gray_concrete_powder"):
        listed["blocks"].setdefault("minecraft:" + name, family(True))
    listed["blocks"] |= {
        "garden:crate": family(True) | {"mod": "garden"},
        "garden:reeds": reeds,
        "minecraft:farmland": family(False) | {"states": moisture},
        "minecraft:piston": family(False) | {"states": piston},
        "minecraft:shulker_box": family(False) | {"states": box},
        "minecraft:stone_slab": family(False) | {"states": slab},
        "minecraft:poppy": family(False),
        "minecraft:white_carpet": family(False),
    }
    return ("--registry", save_capture(registries, listed), "--snapshot", snapshot)


def bollards_on_blocks_of_every_kind(runtime, target):
    """A bollard stands on a block of any kind that can carry it, a mod's too, and on none that
    cannot. Once they are built, the same solve gives the same answer and plans nothing."""
    ae = runtime / "ae"
    path = f"path = [[3, {TOP + 1}, 2], [3, {TOP + 1}, 30]]"
    with private_site(target) as site:
        fixture_bridge.prepare(site, fixtures("bollards", path, "part = bollard", "every = 2"))
        world = Built(ae, site, BOLLARDS)
        world.inputs = with_blocks_of_every_kind(site, world.inputs)
        world.put({(3, TOP + 1, z): block for z, block in UNDER.items()} | {(3, TOP, 30): AIR})

        summary = world.solve("bollards")["report"]["summary"]
        said = "6 of 15 places take a part. Skipped: in_water 1, no_bearing 8."
        assert summary == said + CHECKED, summary
        placed = world.build()
        stood = {(3, TOP + 2, z): BOLLARD for z in CARRYING}
        assert {at: to["block"] for at, to in placed.items()} == stood, placed

        again = world.solve("bollards")["report"]["summary"]
        assert again == summary, again
        assert world.build() == {}


def bollards_stay_on_blocks_that_nothing_holds_up(runtime, target):
    """Where the blocks under a row hang in the air, the Engine does not say which of them give way,
    so the mod's reeds carry too, and still do once the bollards stand on them."""
    ae = runtime / "ae"
    height = TOP + 6
    path = f"path = [[3, {height}, 2], [3, {height}, 6]]"
    under = {2: "garden:reeds", 6: "minecraft:barrel"}
    with private_site(target) as site:
        fixture_bridge.prepare(site, fixtures("bollards", path, "part = bollard", "every = 4"))
        world = Built(ae, site, BOLLARDS)
        world.inputs = with_blocks_of_every_kind(site, world.inputs)
        world.put({(3, height, z): {"block": b, "properties": {}} for z, b in under.items()})

        summary = world.solve("bollards")["report"]["summary"]
        assert summary == "2 of 2 places take a part." + CHECKED, summary
        placed = world.build("built_in_air")
        assert set(placed) == {(3, height + 1, z) for z in under}, placed

        again = world.solve("bollards")["report"]["summary"]
        assert again == summary, again
        assert world.build("built_in_air") == {}


# The stand-in road of the proof terrain `street`, 7 wide: out along one carriageway and back along
# the other, so that one element of fixtures has roadway on both sides of the median.
STREET = PROOF_CASES["lamps"]
STREET_ROAD_KIT = """kit street_road {
  version = 1
  roles = {
    deck = "minecraft:gray_concrete"
    curb = "minecraft:smooth_stone"
  }
  legend = { d = deck c = curb }
}

section deck_7 {
  bay = 1
  at = [3, 0]
  rows = ["cdddddc"]
}
"""
# A sign, whose board is to one side, and a part with a board to each side and no `else`.
SIGN_KIT = """kit signs {
  version = 1
  roles = {
    post = "minecraft:dark_oak_fence"
    board = "minecraft:stone_bricks"
  }
  legend = { p = post b = board }
}

part sign {
  cells = [
    { at = [0, 0, 0] role = post },
    { at = [0, 1, 0] role = post },
    { at = [0, 1, 1] role = board }
  ]
}

part arms {
  cells = [
    { at = [0, 0, 0] role = post },
    { at = [0, 1, -1] role = board },
    { at = [0, 1, 0] role = post },
    { at = [0, 1, 1] role = board }
  ]
}
"""
# The stations of the lamps along the first leg of that road, which are their x.
ALONG = range(0, 49, 8)


def on_the_street(site, design):
    """The site over the ground of the proof case `lamps`, with the road and a design of fixtures
    beside it. Give the inputs."""
    fixture_bridge.prepare(site, design)
    declared = assembly_file(site)
    narrow = fixture_bridge.CLIMB_BOUNDS[0]
    assert narrow in declared.read_text()
    (x, y, z) = STREET.box[1]
    declared.write_text(declared.read_text().replace(narrow, f"max = [{x}, {y}, {z}]"))

    (start, y, _), (end, _, _) = STREET.points["median"]
    near, far = (sum(STREET.points[name]) // 2 for name in ("near_roadway_z", "far_roadway_z"))
    corners = ((start, near), (end - 3, near), (end - 3, far), (start, far))
    line = ", ".join(f"[{x}, {y}, {z}]" for x, z in corners)
    (assembly(site) / "data/kits/street_road.aekit").write_text(STREET_ROAD_KIT)
    (assembly(site) / "road.ae").write_text(
        f"road road {{\n  line = [{line}]\n  radius = [0, 0]\n  width = 7\n"
        '  kit = "kits/street_road.aekit"\n}\n'
    )
    return fixture_viaduct.selectors(site, STREET)


def solved_again_over_what_stands(ae, site, inputs, designs, summaries):
    """Build the plan and solve again: the same answer, so that the next plan has no cell. Give the
    built inputs."""
    built = build(ae, site, inputs)
    assert fixture_bridge.solve_and_accept(ae, site, built, designs) == summaries
    event = run(ae, site, "plan", *built)[-1]
    assert event["event"] == "finished", event
    assert {found["cause"] for found in event["findings"]} <= {"nothing_written", "sets_no_cells"}
    left = planned_cells(site / event["path"])
    assert left == [], (len(left), left[:4])
    return built


def lamps_on_a_street(runtime, target):
    """The proof case `lamps`. The median gets lamps with two heads and each outer edge lamps with
    one, whose arm reaches to the road. Built and solved again, they are the same."""
    ae = runtime / "ae"
    (_, ground, median) = STREET.points["median"][0]
    edge = STREET.points["near_outer_edge"][0][2]
    other = STREET.points["far_outer_edge"][0][2]
    road = sum(STREET.points["near_roadway_z"]) // 2
    members = ("carries = road", "part = lamp_double", "faces = road", "every = 8", "to = 48")
    design = fixtures("lamps", *members, "side = both", f"offset = {median - road}")
    design += fixtures("far", *members, "side = right", f"offset = {other - road}")
    kit = shipped_kits.read("plain_stone")
    head = shipped_kits.block_of(kit.roles["lamp_head"])[0]

    with private_site(target) as site:
        inputs = on_the_street(site, design)
        designs = {
            "road": ("road.ae", ROAD_FILES),
            "lamps": ("bridge.ae", STRUCTURE_FILES),
            "far": ("bridge.ae", STRUCTURE_FILES),
        }
        summaries = fixture_bridge.solve_and_accept(ae, site, inputs, designs)
        assert summaries["lamps"] == "14 of 14 places take a part." + CHECKED, summaries
        assert summaries["far"] == "7 of 7 places take a part." + CHECKED, summaries

        cells, _ = planned(ae, site, inputs)
        for name, posts, heads in (
            ("lamps", (edge, median), (edge + 1, median - 1, median + 1)),
            ("far", (other,), (other - 1,)),
        ):
            found = cells[name]
            feet = {(x, z) for x, y, z in found if y == ground + 1}
            assert feet == {(x, z) for x in ALONG for z in posts}, (name, sorted(feet))
            tops = {at for at, block in found.items() if block == head}
            assert tops == {(x, ground + 5, z) for x in ALONG for z in heads}, (name, sorted(tops))

        solved_again_over_what_stands(ae, site, inputs, designs, summaries)


def parts_of_another_kit_on_a_street(runtime, target):
    """The rules are of a part's blocks. A sign at the far edge is turned to the road, and a part
    with a board to each side and no `else` stands in the median only."""
    ae = runtime / "ae"
    (_, ground, median) = STREET.points["median"][0]
    edge = STREET.points["near_outer_edge"][0][2]
    other = STREET.points["far_outer_edge"][0][2]
    road = sum(STREET.points["near_roadway_z"]) // 2
    members = ("carries = road", 'kit = "kits/signs.aekit"', "faces = road", "every = 8", "to = 48")
    design = fixtures("signs", *members, "part = sign", "side = right", f"offset = {other - road}")
    design += fixtures("arms", *members, "part = arms", "side = both", f"offset = {median - road}")

    with private_site(target) as site:
        inputs = on_the_street(site, design)
        (assembly(site) / "data/kits/signs.aekit").write_text(SIGN_KIT)
        designs = {
            "road": ("road.ae", ROAD_FILES),
            "signs": ("bridge.ae", STRUCTURE_FILES),
            "arms": ("bridge.ae", STRUCTURE_FILES),
        }
        summaries = fixture_bridge.solve_and_accept(ae, site, inputs, designs)
        assert summaries["signs"] == "7 of 7 places take a part." + CHECKED, summaries
        half = "7 of 14 places take a part. Skipped: no_roadway_there 7."
        assert summaries["arms"] == half + CHECKED, summaries

        cells, _ = planned(ae, site, inputs)
        boards = {at for at, to in cells["signs"].items() if to == "minecraft:stone_bricks"}
        assert boards == {(x, ground + 2, other - 1) for x in ALONG}, sorted(boards)
        assert columns(cells["arms"]) == sorted(
            (x, median + side) for x in ALONG for side in (-1, 0, 1)
        ), columns(cells["arms"])
        assert edge not in {z for _, _, z in cells["arms"]}


def parts_without_blocks_on_a_street(runtime, target):
    """A part with no cells leaves its place out, whether it is the element's own part or the one
    that another gives way to."""
    ae = runtime / "ae"
    (_, _, median) = STREET.points["median"][0]
    road = sum(STREET.points["near_roadway_z"]) // 2
    members = ("carries = road", 'kit = "kits/signs.aekit"', "faces = road", "every = 8", "to = 48")
    sides = ("side = both", f"offset = {median - road}")
    design = fixtures("named", *members, *sides, "part = nothing")
    design += fixtures("arms", *members, *sides, "part = arms")
    kit = SIGN_KIT.replace("part arms {\n", "part arms {\n  else = nothing\n")

    with private_site(target) as site:
        inputs = on_the_street(site, design)
        (assembly(site) / "data/kits/signs.aekit").write_text(kit + "\npart nothing {\n  cells = []\n}\n")
        designs = {
            "road": ("road.ae", ROAD_FILES),
            "named": ("bridge.ae", STRUCTURE_FILES),
            "arms": ("bridge.ae", STRUCTURE_FILES),
        }
        summaries = fixture_bridge.solve_and_accept(ae, site, inputs, designs)
        none = "0 of 14 places take a part. Skipped: no_blocks 14."
        assert summaries["named"] == none + CHECKED, summaries
        half = "7 of 14 places take a part. Skipped: no_blocks 7."
        assert summaries["arms"] == half + CHECKED, summaries


def lamps_on_a_bent_road(runtime, target):
    """A road with one right-angle bend, drawn from either end. Every lamp's arm reaches to the road
    beside it, though on the inside of the bend the other leg lies across the line too."""
    ae = runtime / "ae"
    ground = STREET.points["median"][0][1]
    head = shipped_kits.block_of(shipped_kits.read("plain_stone").roles["lamp_head"])[0]
    members = ("carries = road", "part = lamp_single", "faces = road", "every = 8")
    design = fixtures("lamps", *members, "side = both", "offset = 5")
    designs = {"road": ("road.ae", ROAD_FILES), "lamps": ("bridge.ae", STRUCTURE_FILES)}
    corners = [(6, 6), (24, 24), (6, 42)]

    for drawn in (corners, corners[::-1]):
        with private_site(target) as site:
            inputs = on_the_street(site, design)
            line = ", ".join(f"[{x}, {ground}, {z}]" for x, z in drawn)
            (assembly(site) / "road.ae").write_text(
                f"road road {{\n  line = [{line}]\n  radius = [6]\n  width = 7\n"
                '  kit = "kits/street_road.aekit"\n}\n'
            )
            summaries = fixture_bridge.solve_and_accept(ae, site, inputs, designs)
            skipped = "17 of 18 places take a part. Skipped: in_roadway 1."
            assert summaries["lamps"] == skipped + CHECKED, (drawn, summaries)
            cells, _ = planned(ae, site, inputs)

        paved = columns(cells["road"])
        posts = {(x, z) for x, y, z in cells["lamps"] if y == ground + 1}
        heads = [(x, z) for (x, y, z), block in cells["lamps"].items() if block == head]
        assert len(heads) == len(posts) == 17, (drawn, sorted(posts), sorted(heads))

        def off(x, z):
            return min((x - a) ** 2 + (z - b) ** 2 for a, b in paved)

        for x, z in heads:
            beside = ((x - 1, z), (x + 1, z), (x, z - 1), (x, z + 1))
            [post] = [at for at in beside if at in posts]
            assert off(x, z) <= off(*post), (drawn, (x, z), post)


def lamps_on_decks_with_no_wall_at_the_edge(runtime, target):
    """A kit can draw a deck with nothing over it, or a walkway outside its walls. At the parapet
    slot of either, a lamp's arm reaches in from the edge. On the flat deck the shipped lamp's arm
    hangs in the clear height, so it takes a lamp one block taller."""
    ae = runtime / "ae"
    kit = (ROOT / "library/data/kits/plain_stone.aekit").read_text()
    kit = kit.replace("kit plain_stone {", "kit bare {")
    start = kit.index("section deck_7 {")
    end = kit.index("\n}\n", start) + 3
    posts = "".join(f"    {{ at = [0, {up}, 0] role = lamp_post }},\n" for up in range(5))
    tall = (
        f"\npart tall_lamp {{\n  cells = [\n{posts}"
        "    { at = [0, 4, 1] role = lamp_post },\n"
        "    { at = [0, 5, 1] role = lamp_head }\n  ]\n}\n"
    )
    head = shipped_kits.block_of(shipped_kits.read("plain_stone").roles["lamp_head"])[0]
    z = 41
    bridge = fixture_bridge.bridge(
        "arch",
        (f"path = [[4, 8, {z}], [44, 8, {z}]]", "width = 7", 'kit = "kits/bare.aekit"'),
    )
    flat = 'at = [3, 0]\n  rows = ["ddddddd"]'
    walkway = 'at = [3, 1]\n  rows = [".p...p.", "ddddddd"]'
    members = ("carries = arch", "slot = parapet", "faces = road", "every = 8")
    members += ('kit = "kits/bare.aekit"',)

    for rows, part, said, heads_at in (
        (flat, "lamp_single", "0 of 12 places take a part. Skipped: in_roadway 12.", []),
        (flat, "tall_lamp", "12 of 12 places take a part.", [-2, 2] * 6),
        (walkway, "lamp_single", "12 of 12 places take a part.", [-2, 2] * 6),
    ):
        with private_site(target) as site:
            inputs = on_the_street(site, bridge)
            (assembly(site) / "road.ae").unlink()
            drawn = f"section deck_7 {{\n  bay = 1\n  {rows}\n}}\n"
            (assembly(site) / "data/kits/bare.aekit").write_text(kit[:start] + drawn + kit[end:] + tall)
            (assembly(site) / "lamps.ae").write_text(fixtures("lamps", *members, f"part = {part}"))
            summaries = fixture_bridge.solve_and_accept(ae, site, inputs, LAMPS_ON_ARCH)
            assert summaries["lamps"] == said + CHECKED, (part, rows, summaries)
            if not heads_at:
                continue
            cells, _ = planned(ae, site, inputs)

        heads = sorted(at[2] - z for at, block in cells["lamps"].items() if block == head)
        assert heads == sorted(heads_at), (part, rows, heads)


def lamps_on_a_climbing_curve(runtime, target):
    """The bridge of the proof case `climbing-curve` with two-armed lamps at its parapet slots. With
    a road on one side of each, every one gives way to the lamp with one head, which stands on the
    parapet over the deck and reaches over it."""
    ae = runtime / "ae"
    width = fixture_bridge.CLIMB.points["width"]
    bridge = fixture_bridge.bridge(
        "arch", (*fixture_bridge.climbing_line("path"), f"width = {width}")
    )
    lamps = fixtures(
        "lamps", "carries = arch", "slot = parapet", "part = lamp_double", "every = 8"
    )
    kit = shipped_kits.read("plain_stone")
    head, wall_block = (
        shipped_kits.block_of(kit.roles[role])[0] for role in ("lamp_head", "parapet")
    )

    with private_site(target) as site:
        fixture_bridge.climbing_site(site, bridge)
        (assembly(site) / "lamps.ae").write_text(lamps)
        inputs = fixture_bridge.pool_selectors(site, fixture_bridge.CLIMB.world())
        summaries = fixture_bridge.solve_and_accept(ae, site, inputs, LAMPS_ON_ARCH)
        assert summaries["lamps"] == "30 of 30 places take a part." + CHECKED, summaries
        cells, _ = planned(ae, site, inputs)

        solved_again_over_what_stands(ae, site, inputs, LAMPS_ON_ARCH, summaries)

    top = {}
    for (x, y, z), block in cells["arch"].items():
        if y > top.get((x, z), (y - 1, None))[0]:
            top[x, z] = (y, block)
    found = cells["lamps"]
    heads = [at for at, block in found.items() if block == head]
    assert len(heads) == 30, heads
    for x, y, z in heads:
        sides = [
            (x - dx, z - dz, dx, dz)
            for dx, dz in fixture_bridge.SIDES
            if (x - dx, y - 1, z - dz) in found and (x - dx, y - 4, z - dz) in found
        ]
        assert len(sides) == 1, ((x, y, z), sides)
        post_x, post_z, dx, dz = sides[0]
        assert cells["arch"][post_x, y - 5, post_z] == wall_block, (x, y, z)

        def deck_toward(sign):
            """Whether there is deck with no wall on it within 4 blocks of the post that way."""
            for far in range(1, 5):
                column = (post_x + sign * far * dx, post_z + sign * far * dz)
                if column in top and top[column][1] != wall_block:
                    return True
            return False

        assert deck_toward(1) and not deck_toward(-1), ((x, y, z), (dx, dz))


# The stand-in road as a street: the kit draws its lanes as the surface and its walks and median as
# the edge. Each deck of a width has its own section.
STREET_KIT = """kit street {
  version = 1
  roles = {
    deck = "minecraft:gray_concrete"
    curb = "minecraft:smooth_stone"
  }
  legend = { d = deck c = curb }
}

section deck_7 {
  bay = 1
  at = [3, 0]
  rows = ["ccdddcc"]
}

section deck_13 {
  bay = 1
  at = [6, 0]
  rows = ["cccdddddddccc"]
}

section deck_21 {
  bay = 1
  at = [10, 0]
  rows = ["ccdddddddcccdddddddcc"]
}
"""
# The highest ground of the flat site of the street checks. A level road lays its deck in it, so that
# a part on a walk stands on something before the road is built.
STREET_Y = -51


def flat(x, y, z):
    """Ground whose highest block lies at `STREET_Y`."""
    if y <= STREET_Y - 3:
        return "stone"
    return "dirt" if y <= STREET_Y else "air"


def street_site(site, corners, width, design, radius=(), street="yes", more=""):
    """A flat site of 32 by 32 with a street of the stand-in road, and a design of fixtures beside
    it or none. Give the inputs."""
    fixture_bridge.prepare(site, design)
    if not design:
        (assembly(site) / "bridge.ae").unlink()
    (assembly(site) / "data/kits/street.aekit").write_text(STREET_KIT)
    line = ", ".join(f"[{x}, {y}, {z}]" for x, y, z in corners)
    (assembly(site) / "road.ae").write_text(
        f"road road {{\n  line = [{line}]\n  radius = {list(radius)}\n  width = {width}\n"
        f'  kit = "kits/street.aekit"\n  street = {street}\n{more}}}\n'
    )
    return fixture_bridge.selectors(site, block_at=flat)


def lanes_of(site):
    """The columns of the lanes that the road saved."""
    return type_goldens.lanes(solved_payload(site, "road", "solved"))


def surface(cells):
    """The cells that a plan of the road writes the surface of its deck in."""
    return sorted(at for at, block in cells["road"].items() if block == "minecraft:gray_concrete")


STREET_AND_LAMPS = {"road": ("road.ae", ROAD_FILES), "lamps": ("bridge.ae", STRUCTURE_FILES)}


def lamps_on_the_sidewalks_of_a_street(runtime, target):
    """A road 13 wide with sidewalks 3 wide: the lamps stand on both and face the lanes, clear of
    them. Without the lanes the whole width would be roadway, and no lamp would stand."""
    ae = runtime / "ae"
    members = ("carries = road", "part = lamp_single", "faces = road", "every = 8")
    design = fixtures("lamps", *members, "side = both", "offset = 5")
    corners = ((2, STREET_Y, 16), (30, STREET_Y, 16))
    head = shipped_kits.block_of(shipped_kits.read("plain_stone").roles["lamp_head"])[0]

    with private_site(target) as site:
        inputs = street_site(site, corners, 13, design)
        summaries = fixture_bridge.solve_and_accept(ae, site, inputs, STREET_AND_LAMPS)
        assert summaries["lamps"] == "8 of 8 places take a part." + CHECKED, summaries
        cells, _ = planned(ae, site, inputs)
        assert surface(cells) == sorted(lanes_of(site))
        assert {z for _, _, z in surface(cells)} == set(range(13, 20)), surface(cells)
        found = cells["lamps"]
        posts = {(x, z) for x, y, z in found if y == STREET_Y + 1}
        assert posts == {(x, z) for x in (2, 10, 18, 26) for z in (11, 21)}, sorted(posts)
        heads = {(x, y, z) for (x, y, z), block in found.items() if block == head}
        assert heads == {(x, STREET_Y + 5, z) for x in (2, 10, 18, 26) for z in (12, 20)}, heads

        solved_again_over_what_stands(ae, site, inputs, STREET_AND_LAMPS, summaries)


def two_armed_lamps_on_the_median_of_an_avenue(runtime, target):
    """An avenue 21 wide with lanes at -8 to -2 and at 2 to 8 from its line: a lamp with two heads
    stands on the median and reaches over both sides."""
    ae = runtime / "ae"
    members = ("carries = road", "part = lamp_double", "faces = road", "every = 8")
    design = fixtures("lamps", *members)
    corners = ((2, STREET_Y, 16), (30, STREET_Y, 16))
    head = shipped_kits.block_of(shipped_kits.read("plain_stone").roles["lamp_head"])[0]

    with private_site(target) as site:
        inputs = street_site(site, corners, 21, design)
        summaries = fixture_bridge.solve_and_accept(ae, site, inputs, STREET_AND_LAMPS)
        assert summaries["lamps"] == "4 of 4 places take a part." + CHECKED, summaries
        cells, _ = planned(ae, site, inputs)
        across = {z - 16 for _, _, z in surface(cells)}
        assert across == set(range(-8, -1)) | set(range(2, 9)), sorted(across)
        assert surface(cells) == sorted(lanes_of(site))
        heads = {(x, z) for (x, _, z), block in cells["lamps"].items() if block == head}
        assert heads == {(x, z) for x in (2, 10, 18, 26) for z in (15, 17)}, sorted(heads)


def the_lanes_of_a_street_are_the_columns_it_laid(runtime, target):
    """A street that climbs on a slant and one with a bend: the lanes are the columns of the surface
    that the plan writes, each at its height."""
    ae = runtime / "ae"
    slant = ((2, STREET_Y, 6), (28, STREET_Y + 4, 20))
    bend = ((3, STREET_Y, 6), (24, STREET_Y, 6), (24, STREET_Y, 28))

    climbing = set(range(STREET_Y, STREET_Y + 5))
    for corners, radius, heights in ((slant, (), climbing), (bend, (8,), {STREET_Y})):
        with private_site(target) as site:
            inputs = street_site(site, corners, 7, "", radius)
            fixture_bridge.solve_and_accept(ae, site, inputs, {"road": ("road.ae", ROAD_FILES)})
            event = run(ae, site, "plan", *inputs)[-1]
            # The climb stands on nothing, which the stand-in road gives no span for.
            assert event["event"] == "finished", event
            assert {found["cause"] for found in event["findings"]} <= {"built_in_air"}, event
            laid = surface(
                {
                    "road": {
                        tuple(cell["at"]): cell.get("to", AIR)["block"]
                        for cell in planned_cells(site / event["path"])
                    }
                }
            )
            assert laid and laid == sorted(lanes_of(site)), (corners, laid, lanes_of(site))
            assert len({(x, z) for x, _, z in laid}) == len(laid), (corners, "one height a column")
            assert {y for _, y, _ in laid} == heights, (corners, laid)


def a_road_that_a_crossing_took_keeps_its_names(runtime, target):
    """A road that lost every column: its slot is found and has no places, its plan writes no block
    and can be applied, and the lanes it saved are none."""
    ae = runtime / "ae"
    members = ("carries = road", "slot = lamps", "part = lamp_single", "faces = road")
    design = fixtures("lamps", *members)
    corners = ((2, STREET_Y, 16), (30, STREET_Y, 16))

    with private_site(target) as site:
        inputs = street_site(site, corners, 13, "", street="taken")
        fixture_bridge.solve_and_accept(ae, site, inputs, {"road": ("road.ae", ROAD_FILES)})
        assert lanes_of(site) == []
        assert type_goldens.slots(solved_payload(site, "road", "solved")) == [
            ("lamps", 0, 1, 8, [])
        ]
        (assembly(site) / "bridge.ae").write_text(design)
        by_name = ("lamps", "--component", "urban_infrastructure", "--solver", "fixtures")
        lamps = run(ae, site, "solve", *by_name, *inputs, expect=1)[-1]["result"]
        said = "The element lamps has no place for a part: slot lamps of road has no places."
        assert lamps["outcome"] == "stopped" and lamps["report"]["summary"] == said, lamps

        # A plan with no cell cannot be applied, so a bollard of its own stands beside the road.
        # Its lanes are none, so a row beside its line lowers a host that lays nothing.
        row = fixtures("post", "carries = road", "part = bollard", "every = 8")
        (assembly(site) / "bridge.ae").write_text(row)
        posts = {"post": ("bridge.ae", STRUCTURE_FILES)}
        fixture_bridge.solve_and_accept(ae, site, inputs, posts)
        event = run(ae, site, "plan", *inputs)[-1]
        assert event["event"] == "finished", event
        # The road sets no cell, and nothing else is found about it.
        found = [(found["cause"], found["name"]) for found in event["findings"]]
        assert found == [("sets_no_cells", "road")], event
        owners = {cell["owner"]["element"] for cell in planned_cells(site / event["path"])}
        assert owners == {"post"}, owners
        fixture_apply.apply(SimpleNamespace(ae=ae, site=site, inputs=inputs), event["plan_id"])


# Each has a site of its own, so they can run side by side.
def unsupported_cover(world):
    """The snow and poppies of a capture that have air under them."""
    cover = (SNOW["block"], "minecraft:poppy")
    return sorted(
        (x, y, z)
        for (x, y, z), content in world.items()
        if content["block"] in cover and world.get((x, y - 1, z)) == AIR
    )


def a_truss_under_snow_moves_and_moves_back(runtime, target):
    """Snow lies on the top of everything, the truss and its lamps among it, and poppies grow on the
    ground about them. The truss moves with one plan that can be applied, and moves back with
    another. What still has its block stays."""
    ae = runtime / "ae"
    on_chords = ("carries = arch", "slot = chord", "every = 6", "part = lamp_single")
    truss = "type = std_truss"
    with private_site(target) as site:
        fixture_bridge.prepare(site, fixture_bridge.own("arch", 16, truss))
        (assembly(site) / "lamps.ae").write_text(fixtures("lamps", *on_chords))
        inputs = fixture_bridge.selectors(site)
        fixture_bridge.solve_and_accept(ae, site, inputs, LAMPS_ON_ARCH)
        first = build(ae, site, inputs)

        stood = cells_of_capture(site, first[3])
        tops = {}
        for (x, y, z), content in stood.items():
            if content != AIR and 8 <= z <= 32:
                tops[x, z] = max(y, tops.get((x, z), y))
        cover = {}
        for (x, z), y in tops.items():
            if stood[x, y, z]["block"] != "minecraft:water":
                on_ground = stood[x, y, z]["block"] == "minecraft:dirt"
                cover[x, y + 1, z] = plain("poppy") if on_ground and (x + z) % 2 else SNOW
        snowed = with_hand_built(site, with_snow(site, first), cover)
        clear = {at: cover[at] for at in cover if at[2] == 8}
        assert clear

        (assembly(site) / "bridge.ae").write_text(fixture_bridge.own("arch", 24, truss))
        fixture_bridge.solve_and_accept(ae, site, snowed, LAMPS_ON_ARCH)
        moved = build(ae, site, snowed)
        now = cells_of_capture(site, moved[3])
        assert not unsupported_cover(now), unsupported_cover(now)
        assert {at: now[at] for at in clear} == clear

        (assembly(site) / "bridge.ae").write_text(fixture_bridge.own("arch", 16, truss))
        fixture_bridge.solve_and_accept(ae, site, moved, LAMPS_ON_ARCH)
        now = cells_of_capture(site, build(ae, site, moved)[3])
        assert not unsupported_cover(now), unsupported_cover(now)
        assert {at: now[at] for at in clear} == clear


def snowed_lamps_are_thinned_and_deleted(runtime, target):
    """Snow lies on every lamp of a bridge. The snow of the lamps that go when they thin out goes
    with them. Snow falls again, and a keep box over every place takes the lamps that are left with
    their snow, after which the element can be deleted."""
    ae = runtime / "ae"
    with private_site(target) as site:
        lamps, built = lamps_built_on_a_bridge(ae, site)
        snow = snow_on(lamps)
        snowed = with_hand_built(site, with_snow(site, built), snow)

        (assembly(site) / "lamps.ae").write_text(fixtures("lamps", *LAMPS[:-1], "every = 16"))
        fixture_bridge.solve_and_accept(ae, site, snowed, LAMPS_ON_ARCH)
        thinned = build(ae, site, snowed)
        now = cells_of_capture(site, thinned[3])
        assert not unsupported_cover(now), unsupported_cover(now)
        assert [at for at in snow if now[at] == AIR], "no lamp with snow on it went"

        left = [(x, y, z) for x, y, z in snow if now[x, y - 1, z] != AIR]
        assert left, "no lamp is left"
        thinned = with_hand_built(site, thinned, {at: SNOW for at in left})
        high = max(y for _, y, _ in snow)
        box = f"keep = [{{ box = {{ min = [0, {DECK}, 0] max = [40, {high}, 40] }} }}]"
        (assembly(site) / "lamps.ae").write_text(fixtures("lamps", *LAMPS[:-1], "every = 16", box))
        fixture_bridge.solve_and_accept(ae, site, thinned, LAMPS_ON_ARCH)
        thinned = build(ae, site, thinned)
        now = cells_of_capture(site, thinned[3])
        assert [now[at] for at in left] == [AIR] * len(left), [(at, now[at]) for at in left]

        (assembly(site) / "lamps.ae").unlink()
        (assembly(site) / "data/solved/lamps.solved").unlink()
        (assembly(site) / "data/solved/lamps.formation").unlink()
        shutil.rmtree(assembly(site) / "data/stores/urban_infrastructure/lamps")
        bridge = {"arch": LAMPS_ON_ARCH["arch"]}
        fixture_bridge.solve_and_accept(ae, site, thinned, bridge)
        now = cells_of_capture(site, build(ae, site, thinned, allowed=("nothing_written",))[3])
        assert not unsupported_cover(now), unsupported_cover(now)


def with_vine(site, inputs):
    """The inputs with a registry that lists a vine by its faces."""
    registry, snapshot = inputs[1], inputs[3]
    registries = state(site) / "registry"
    listed = json.loads((registries / (registry + ".json")).read_bytes())
    faces = ("east", "north", "south", "up", "west")
    states = {
        "default": {face: "false" for face in faces},
        "properties": {face: ["false", "true"] for face in faces},
    }
    listed["blocks"]["minecraft:vine"] = family(False) | {"states": states}
    listed["blocks"].setdefault("minecraft:bricks", family(False))
    return ("--registry", save_capture(registries, listed), "--snapshot", snapshot)


def a_vine_on_a_lamps_head_goes_with_it(runtime, target):
    """A vine hangs on the head of a lamp on a bridge's parapet and touches a brick wall. When the
    bridge moves, the vine goes with the lamp and the wall stays."""
    ae = runtime / "ae"
    kit = 'kit = "urban_infrastructure:kits/modern_concrete.aekit"'
    with private_site(target) as site:
        fixture_bridge.prepare(site, fixture_bridge.own("arch", 14))
        (assembly(site) / "lamps.ae").write_text(fixtures("lamps", *LAMPS, kit))
        inputs = fixture_bridge.selectors(site)
        fixture_bridge.solve_and_accept(ae, site, inputs, LAMPS_ON_ARCH)
        cells, _ = planned(ae, site, inputs)
        built = build(ae, site, inputs)

        x, y, z = min(cells["lamps"], key=lambda at: (-at[1], at[2], at[0]))
        vine = (x, y, z - 1)
        faces = {face: "false" for face in ("east", "north", "up", "west")} | {"south": "true"}
        wall_beside = {
            (x, up, z - 2): plain("bricks")
            for up in range(fixture_bridge.ground(x, z - 2) + 1, y + 1)
        }
        hand = wall_beside | {vine: {"block": "minecraft:vine", "properties": faces}}
        hung = with_hand_built(site, with_vine(site, built), hand)

        (assembly(site) / "bridge.ae").write_text(fixture_bridge.own("arch", 24))
        fixture_bridge.solve_and_accept(ae, site, hung, LAMPS_ON_ARCH)
        now = cells_of_capture(site, build(ae, site, hung)[3])
        assert now[vine] == AIR, now[vine]
        assert {at: now[at] for at in wall_beside} == wall_beside


def a_keep_box_takes_bollards_with_the_snow_on_them(runtime, target):
    """Bollards stand beside a bank one block high, and snow lies on both. A keep box over the
    bollards takes them with their snow in one plan that can be applied, and the bank keeps its
    own."""
    ae = runtime / "ae"
    row = (f"path = [[3, {TOP}, 10], [3, {TOP}, 26]]", "part = bollard", "every = 4")
    places = range(10, 27, 4)
    bank = {(4, TOP + 1, z): "dirt" for z in range(10, 27)}
    with private_site(target) as site:
        fixture_bridge.prepare(site, fixtures("bollards", *row))
        inputs = fixture_bridge.selectors(site, bank)
        designs = {"bollards": ("bridge.ae", STRUCTURE_FILES)}
        fixture_bridge.solve_and_accept(ae, site, inputs, designs)
        built = build(ae, site, inputs)
        snow = {(x, TOP + 2, z): SNOW for x in (3, 4) for z in places}
        snowed = with_hand_built(site, with_snow(site, built), snow)

        box = f"keep = [{{ box = {{ min = [3, {TOP + 1}, 0] max = [3, {TOP + 2}, 40] }} }}]"
        (assembly(site) / "bridge.ae").write_text(fixtures("bollards", *row, box))
        fixture_bridge.solve_and_accept(ae, site, snowed, designs)
        now = cells_of_capture(site, build(ae, site, snowed)[3])
        for z in places:
            assert [now[3, up, z] for up in (TOP + 1, TOP + 2)] == [AIR, AIR], z
            assert now[4, TOP + 2, z] == SNOW, z


# Towers that stand on both sides of a carried road with a slot on their tops.
LAMP_TOWERS = """bridge_type lamp_towers {
  clear_over_deck = 0
  guides = [{ name = edge side = both }]
  supports = [
    { name = tower part = tower every = 9 wide = 2 long = 2 side = both across = 3 rise = 3 }
  ]
  slots = [{ name = lamp follows = tower up = 1 }]
}
"""


def bollards_on_turned_towers(runtime, target):
    """The towers of a bridge that carries a road on a slant stand square to x and z, turned from
    the line, and nothing else of the bridge runs along them. Their slot keeps its places, and each
    part set there stands on the top of a tower."""
    ae = runtime / "ae"
    designs = {
        "road": ("road.ae", ROAD_FILES),
        "arch": ("bridge.ae", fixture_bridge.BRIDGE_FILES),
        "lamps": ("lamps.ae", STRUCTURE_FILES),
    }

    def flat(x, y, z):
        return "stone" if y <= -fixture_bridge.SOIL_DEPTH else "dirt" if y <= 0 else "air"

    with private_site(target) as site:
        arch = fixture_bridge.bridge("arch", ("carries = road", "type = lamp_towers"))
        fixture_bridge.prepare(site, LAMP_TOWERS + arch)
        declared = assembly_file(site)
        low = "max = [31, 8, 31]"
        assert low in declared.read_text()
        declared.write_text(declared.read_text().replace(low, "max = [31, 31, 31]"))
        (assembly(site) / "road.ae").write_text(
            "road road {\n  line = [[5, 14, 5], [26, 14, 26]]\n  radius = []\n  width = 5\n"
            '  kit = "kits/road.aekit"\n}\n'
        )
        (assembly(site) / "lamps.ae").write_text(
            fixtures("lamps", "carries = arch", "slot = lamp", "part = bollard", "every = 1")
        )
        inputs = fixture_bridge.selectors(site, block_at=flat)
        summaries = fixture_bridge.solve_and_accept(ae, site, inputs, designs)
        cells, _ = planned(ae, site, inputs)

    taken = r"(\d+) of \1 places take a part\." + re.escape(CHECKED)
    assert re.fullmatch(taken, summaries["lamps"]), summaries["lamps"]
    # Nothing but a tower stands over the road's deck.
    towers = {at for at in cells["arch"] if at[1] > 14}
    posts = [at for at, to in cells["lamps"].items() if to == BOLLARD]
    assert len(posts) >= 8, sorted(posts)
    assert all((x, y - 1, z) in towers for x, y, z in posts), (sorted(posts), sorted(towers))


# Lamps along the walks of a street 13 wide, whose posts stand in columns 11 and 21.
ON_BOTH_WALKS = ("carries = road", "faces = road", "every = 8", "side = both", "offset = 5")


def heads_over(cells, columns):
    """Whether the lamps' heads are five over the lanes of a street along x, in the columns given,
    every 8 blocks from x 2."""
    head = shipped_kits.block_of(shipped_kits.read("plain_stone").roles["lamp_head"])[0]
    heads = {(x, y, z) for (x, y, z), block in cells.items() if block == head}
    expected = {(x, STREET_Y + 6, z) for x in (2, 10, 18, 26) for z in columns}
    assert heads == expected, sorted(heads)


def lamps_on_raised_walks_and_a_raised_median(runtime, target):
    """Walks and a median one block over the lanes: a lamp beside the line, or on it, stands on top
    of them, in the plan of a road that is not built and again over the built one."""
    ae = runtime / "ae"
    corners = ((2, STREET_Y, 16), (30, STREET_Y, 16))
    single = fixtures("lamps", *ON_BOTH_WALKS, "part = lamp_single")
    on_median = ("carries = road", "faces = road", "every = 8", "part = lamp_double")

    for width, design, posts, heads, places in (
        (13, single, (11, 21), (12, 20), 8),
        (21, fixtures("lamps", *on_median), (16,), (15, 17), 4),
    ):
        with private_site(target) as site:
            inputs = street_site(site, corners, width, design, street="raised")
            summaries = fixture_bridge.solve_and_accept(ae, site, inputs, STREET_AND_LAMPS)
            said = f"{places} of {places} places take a part." + CHECKED
            assert summaries["lamps"] == said, summaries
            cells, _ = planned(ae, site, inputs)
            raised = {z for _, y, z in cells["road"] if y == STREET_Y + 1}
            assert set(posts) <= raised, (posts, sorted(raised))
            assert min(y for _, y, _ in cells["lamps"]) == STREET_Y + 2
            heads_over(cells["lamps"], heads)
            solved_again_over_what_stands(ae, site, inputs, STREET_AND_LAMPS, summaries)


def lamps_at_slots_that_follow_no_section(runtime, target):
    """A street that lays its deck cell by cell has slots that follow no section, with places
    inside its raised walks: the lamps stand on the walks and face the lanes. A keep box over the
    row takes it out, after which the element can be deleted."""
    ae = runtime / "ae"
    members = ("carries = road", "slot = lamps", "part = lamp_single")
    design = fixtures("lamps", *members)
    corners = ((2, STREET_Y, 16), (30, STREET_Y, 16))

    with private_site(target) as site:
        inputs = street_site(site, corners, 13, design, street="raised")
        summaries = fixture_bridge.solve_and_accept(ae, site, inputs, STREET_AND_LAMPS)
        slots = type_goldens.slots(solved_payload(site, "road", "solved"))
        assert [(name, across, len(places)) for name, across, _, _, places in slots] == [
            ("lamps_left", -5, 4),
            ("lamps_right", 5, 4),
        ], slots
        assert summaries["lamps"] == "8 of 8 places take a part." + CHECKED, summaries
        cells, _ = planned(ae, site, inputs)
        assert min(y for _, y, _ in cells["lamps"]) == STREET_Y + 2
        heads_over(cells["lamps"], (12, 20))
        built = solved_again_over_what_stands(ae, site, inputs, STREET_AND_LAMPS, summaries)

        box = f"{{ min = [0, {STREET_Y}, 0] max = [31, {STREET_Y + 10}, 31] }}"
        (assembly(site) / "bridge.ae").write_text(fixtures("lamps", *members, f"keep = [{{ box = {box} }}]"))
        row = {"lamps": ("bridge.ae", STRUCTURE_FILES)}
        fixture_bridge.solve_and_accept(ae, site, built, row)
        emptied = build(ae, site, built, allowed=("nothing_written",))
        now = cells_of_capture(site, emptied[3])
        assert [now[at] for at in cells["lamps"]] == [AIR] * len(cells["lamps"])

        (assembly(site) / "bridge.ae").unlink()
        (assembly(site) / "data/solved/lamps.solved").unlink()
        (assembly(site) / "data/solved/lamps.formation").unlink()
        shutil.rmtree(assembly(site) / "data/stores/urban_infrastructure/lamps")
        event = run(ae, site, "plan", *emptied)[-1]
        assert event["event"] == "finished", event
        assert planned_cells(site / event["path"]) == [], event


def a_crossing_breaks_a_raised_walk(runtime, target):
    """Another road wins eight stations of a street with raised walks. The first place past the
    break stands on the walk and faces the lanes, and a sign with its board low over them is still
    kept out of the clear height."""
    ae = runtime / "ae"
    low = ("carries = road", 'kit = "kits/signs.aekit"', "part = sign", "faces = road", "every = 8")
    design = fixtures("lamps", *ON_BOTH_WALKS, "part = lamp_single")
    design += fixtures("signs", *low, "side = both", "offset = 4")
    designs = STREET_AND_LAMPS | {"signs": ("bridge.ae", STRUCTURE_FILES)}
    corners = ((2, STREET_Y, 16), (30, STREET_Y, 16))

    with private_site(target) as site:
        crossed = "  crossed = [12, 19]\n"
        inputs = street_site(site, corners, 13, design, street="raised", more=crossed)
        (assembly(site) / "data/kits/signs.aekit").write_text(SIGN_KIT)
        summaries = fixture_bridge.solve_and_accept(ae, site, inputs, designs)
        assert not [at for at in lanes_of(site) if 14 <= at[0] <= 21]
        lamps = "6 of 8 places take a part. Skipped: no_roadway_there 2."
        assert summaries["lamps"].startswith(lamps), summaries
        signs = "0 of 8 places take a part. Skipped: in_roadway 6, no_roadway_there 2."
        assert summaries["signs"].startswith(signs), summaries

        event = run(ae, site, "plan", *inputs)[-1]
        assert event["event"] == "finished", event
        found = [(found["cause"], found["name"]) for found in event["findings"]]
        assert found == [("sets_no_cells", "signs")], event
        cells = {
            tuple(cell["at"]): cell.get("to", AIR)["block"]
            for cell in planned_cells(site / event["path"])
            if cell["owner"]["element"] == "lamps"
        }
        head = shipped_kits.block_of(shipped_kits.read("plain_stone").roles["lamp_head"])[0]
        past = {at for at, block in cells.items() if block == head and at[0] == 26}
        assert past == {(26, STREET_Y + 6, 12), (26, STREET_Y + 6, 20)}, sorted(cells)


def a_run_keeps_out_of_a_raised_walk_at_a_bend(runtime, target):
    """Beside a bend no place of a row lies in the raised walk, and a straight run from one post to
    the next would cut its corner. The run is left out before the street is built as after, with the
    row in the road's own design file."""
    ae = runtime / "ae"
    members = ("carries = road", "part = bollard", "every = 8", "side = left", "offset = 8")
    corners = ((2, STREET_Y, 10), (20, STREET_Y, 10), (20, STREET_Y, 30))
    designs = {"road": ("road.ae", ROAD_FILES), "lamps": ("road.ae", STRUCTURE_FILES)}

    with private_site(target) as site:
        inputs = street_site(site, corners, 13, "", (8,), street="raised")
        road = assembly(site) / "road.ae"
        road.write_text(road.read_text() + fixtures("lamps", *members, "link = cable"))
        summaries = fixture_bridge.solve_and_accept(ae, site, inputs, designs)
        said = "5 of 5 places take a part. Runs left out: meets_block 2." + CHECKED
        assert summaries["lamps"] == said, summaries
        cells, _ = planned(ae, site, inputs)
        walk = {at for at in cells["road"] if at[1] == STREET_Y + 1}
        assert walk and not walk & set(cells["lamps"]), sorted(walk & set(cells["lamps"]))
        solved_again_over_what_stands(ae, site, inputs, designs, summaries)


FIXTURE_CHECKS = (
    pylons_along_a_path,
    bollards_beside_a_road,
    bollards_at_the_edge_of_the_site,
    bollards_on_blocks_of_every_kind,
    bollards_stay_on_blocks_that_nothing_holds_up,
    bollards_leave_ground_that_holds_a_block,
    a_built_line_lowered_by_one_keeps_its_parts,
    bollards_along_a_tight_bend,
    lamps_in_a_parapet,
    lamps_between_two_bridges,
    lamps_under_a_crown,
    two_sets_on_one_parapet,
    moving_a_built_bridge,
    turning_built_lamps_inward,
    raising_a_built_bridge,
    lamps_solved_after_their_raised_bridge,
    a_bridge_moved_from_under_a_players_blocks,
    a_shelf_between_lamps_that_move,
    a_plank_that_the_raised_deck_will_hold,
    a_shed_at_the_end_of_a_bridge_that_moves,
    a_bridge_moved_in_water_that_has_risen,
    snow_on_bollards_that_move,
    snow_that_falls_after_a_solve,
    blocks_on_built_lamps,
    a_carried_road_and_lamps_on_a_widened_bridge,
    lamps_on_a_moved_wall,
    snow_between_two_sets_on_a_moved_bridge,
    snow_on_a_moved_wall_under_two_sets,
    a_truss_under_snow_moves_and_moves_back,
    snowed_lamps_are_thinned_and_deleted,
    a_vine_on_a_lamps_head_goes_with_it,
    a_keep_box_takes_bollards_with_the_snow_on_them,
    a_wet_bollard,
    a_wet_lamp_on_a_parapet,
    water_that_rises_and_falls,
    moving_and_emptying_a_dry_line_in_new_water,
    posts_sunk_in_a_causeway,
    a_channel_dug_where_ground_was_given_back,
    ground_that_no_plan_gave_back,
    lamps_give_way_to_bollards_in_tall_grass,
    lamps_on_a_street,
    parts_of_another_kit_on_a_street,
    parts_without_blocks_on_a_street,
    lamps_on_a_bent_road,
    lamps_on_decks_with_no_wall_at_the_edge,
    lamps_on_a_climbing_curve,
    bollards_on_turned_towers,
    lamps_on_the_sidewalks_of_a_street,
    two_armed_lamps_on_the_median_of_an_avenue,
    the_lanes_of_a_street_are_the_columns_it_laid,
    a_road_that_a_crossing_took_keeps_its_names,
    lamps_on_raised_walks_and_a_raised_median,
    lamps_at_slots_that_follow_no_section,
    a_crossing_breaks_a_raised_walk,
    a_run_keeps_out_of_a_raised_walk_at_a_bend,
)
