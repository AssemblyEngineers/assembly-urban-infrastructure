"""A dependent built from the public jars tries a new bridge on the same ground as a full solve."""

import json
import subprocess
from types import SimpleNamespace

import fixture_apply
from fixture_acceptance import accept_solution
from fixture_ae import run, solve_stale
from fixture_bridge import BRIDGE_FILES, columns, headed_kit, planned, selectors
from fixture_capture import AIR, canonical, planned_cells
from fixture_dependents import use
from fixture_kits import with_hand_built
from fixture_publication import private_site
from fixture_road import ROAD_FILES
from fixture_world import assembly, assembly_file
from shipped_kits import KITS


SOLVE = ("causeway", "--component", "lanefixture", "--solver", "trial")
BRIDGE = ("arch", "--component", "urban_infrastructure", "--solver", "bridge")
DESIGN = """support_trial causeway {
  line = [[4, -40, 24], [84, -40, 24]]
  width = 3
  over = swung
}
"""
TYPE = """bridge_type swung {
  abutment = pier
  guides = [
    { name = g side = both across = 2 base = soffit up = -4 from = 1/4 to = 3/4 join = steps
      part = rib }
  ]
  points = [{ guide = g at = 0 }, { guide = g at = 1/2 across = 6 }]
  supports = [
    { part = pier at = 1/4 within = 0 to = g side = both across = 2 long = 1 wide = 1 },
    { part = pier at = 1/2 within = 0 to = g side = both across = 2 long = 1 wide = 1 },
    { part = pier at = 3/4 within = 6 to = g side = both across = 2 long = 1 wide = 1 }
  ]
}
"""
CARRIED = """bridge arch {
  carries = causeway
  type = swung
}
"""
END = """protection end {
  box = { min = [61, -64, 0] max = [65, -52, 47] }
  allows = [causeway]
}
"""


def floor(x, y, z):
    return "stone" if y <= -58 else "air"


def prepare(site, design, boxes="", standing=None):
    """Six chunks along the lane. The ground is rock, with room for the deck above it."""
    use(site, "lanefixture", design)
    settings = assembly_file(site)
    settings.write_text(settings.read_text().replace("[31, 8, 31]", "[95, 8, 47]"))
    (assembly(site) / "boxes.ae").write_text(boxes)
    return selectors(site, standing, floor, chunks_x=6, chunks_z=3)


def trial(ae, site, inputs):
    """The solver saves its own deck, including on refusal. A trial must propose no design edit."""
    result = run(ae, site, "solve", *SOLVE, *inputs)[-1]["result"]
    assert result["outcome"] == "done", result
    changes = result["edit"]["documentChanges"]
    kinds = [change["kind"] for change in changes]
    assert kinds == ["solvedFile", "solutionBindings", "solveGuard"], kinds
    return result


def check(ae, site, inputs, result, approved):
    """Ask the Engine to replay the exact review against the current site, as an editor does."""
    checked = subprocess.run(
        [str(ae), "--json", "check-solve", *inputs],
        input=canonical({"offers": [result], "open": {}}),
        cwd=site,
        capture_output=True,
        timeout=60,
        check=False,
    )
    assert checked.returncode == (0 if approved else 1), checked
    event = json.loads(checked.stdout)
    assert event["event"] == ("approved" if approved else "refused"), event
    if approved:
        assert event["fingerprint"] == result["edit"]["documentChanges"][-1]["fingerprint"]
    return event


def accept_trial(ae, site, inputs, result):
    check(ae, site, inputs, result, True)
    edit = {"documentChanges": result["edit"]["documentChanges"][:-1]}
    accept_solution(site, {**result, "edit": edit}, "causeway", "solved", "design.ae")


def solve_bridge(ae, site, inputs, design=CARRIED, expect=0, name="arch"):
    """A full bridge solve, over the same lane that just made the trial."""
    (assembly(site) / "bridge.ae").write_text(design)
    result = run(ae, site, "solve", name, *BRIDGE[1:], *inputs, expect=expect)[-1]["result"]
    if result["outcome"] == "done":
        accept_solution(site, result, name, BRIDGE_FILES, "bridge.ae")
    return result


def swung_guides(runtime, target):
    """The same boxes as SwungGuideTest, translated to the fixture's origin and ground."""
    for own in (False, True):
        for across in (9, 3):
            with private_site(target) as site:
                swing(runtime / "ae", site, across, own)


def swing(ae, site, across, own):
    """Try the same boxes as protections and as the proposed bridge's own keeps."""
    boxes = ["{ min = [61, -64, 0] max = [65, -52, 47] }"]
    boxes.extend(
        f"{{ min = [44, -64, {z}] max = [44, -55, {z}] }}"
        for z in (24 - across, 24 + across)
    )
    design = DESIGN
    bridge = CARRIED
    protections = ""
    if own:
        keep = "[" + ", ".join("{ box = " + box + " }" for box in boxes) + "]"
        design = design.replace("over = swung", f"over = swung\n  bridge_keep = {keep}")
        bridge = bridge.replace("type = swung", f"type = swung\n  keep = {keep}")
    else:
        protections = END + "".join(
            f"protection {name} {{ box = {box} }}\n"
            for name, box in zip(("north", "south"), boxes[1:])
        )
    inputs = prepare(site, design + TYPE, protections)
    result = trial(ae, site, inputs)
    accept_trial(ae, site, inputs, result)
    full = solve_bridge(ae, site, inputs, bridge, expect=int(across == 3))
    summary = result["report"]["summary"]
    if across == 9:
        assert summary == "Placed 0@20 (0), 1@40 (0), 2@62 (2). Longest span 21.", summary
        assert "the longest 21 stations" in full["report"]["summary"]
        assert "at station 60 stands at station 62" in full["report"]["summary"]
        assert full["outcome"] == "done", full
        cells, _ = planned(ae, site, inputs)
        assert {z for x, z in columns(cells["arch"], -57) if x == 44} == {21, 27}
    else:
        assert full["outcome"] == "stopped", full
        (stop,) = full["report"]["stops"]
        cause = "a keep box" if own else "a box the assembly protects"
        assert f"at station 40, {cause} is in the way" in stop["reason"]
        box = stop["box"]
        reason = "keep" if own else "protected"
        assert summary == f"Refused {reason} at 40 from {box['min']} to {box['max']}.", summary


# The right guide ends where the left pier stands, and the left guide starts at the right
# pier. The two steps make the right pier move if the left one stays and the left one move
# if the right one moves. The boxes are below the guide and only at the wanted stations.
MOVING = """bridge_type swung {
  abutment = pier
  guides = [
    { name = east side = right across = 2 base = soffit up = -4 to = 3/4 join = steps part = rib },
    { name = west side = left across = 2 base = soffit up = -4 from = 1/4 join = steps part = rib }
  ]
  points = [
    { guide = east at = 0 }, { guide = east at = 1/3 across = 3 },
    { guide = west at = 0 across = 3 }, { guide = west at = 2/3 }
  ]
  supports = [
    { part = pier at = 1/4 within = 1 to = east side = right across = 2 long = 1 wide = 1 },
    { part = pier at = 3/4 within = 1 to = west side = left across = 2 long = 1 wide = 1 }
  ]
}
"""
MOVING_BOXES = """protection first {
  box = { min = [24, -64, 30] max = [24, -55, 30] }
}
protection last {
  box = { min = [63, -64, 18] max = [64, -55, 18] }
}
"""


def unsettled_guides(runtime, target):
    """The last placement is possible by itself but its guides are still moving."""
    ae = runtime / "ae"
    with private_site(target) as site:
        inputs = prepare(site, DESIGN + MOVING, MOVING_BOXES)
        result = trial(ae, site, inputs)
        accept_trial(ae, site, inputs, result)
        summary = result["report"]["summary"]
        assert summary.startswith("Refused unsettled at "), summary
        full = solve_bridge(ae, site, inputs, expect=1)
        (stop,) = full["report"]["stops"]
        assert "no place that lasts" in stop["reason"], stop
        box = stop["box"]
        station = stop["reason"].split("at station ")[1].split(",")[0]
        assert summary == f"Refused unsettled at {station} from {box['min']} to {box['max']}.", summary


# The occupied first candidate is the lower road. It and the host may go through the box,
# whereas the free second candidate must keep off it.
CROSSING = """road arch {
  line = [[36, -57, 14], [36, -57, 34]]
  radius = []
  width = 3
  street = yes
  kit = "kits/road.aekit"
}
"""
CANDIDATE = DESIGN.replace("over = swung", 'over = swung\n  under = arch\n  bridge_kit = "kits/trial.aekit"')
BLOCKED = """protection pier {
  box = { min = [44, -64, 21] max = [44, -55, 21] }
  allows = [causeway, arch]
}
"""


def lower_road(ae, site, inputs, design):
    """Solve the road before trying its bridge, so the road's saved files cannot stale the trial."""
    (assembly(site) / "road.ae").write_text(design)
    lower = run(ae, site, "solve", "arch", "--component", "roadfixture",
                "--solver", "formation", *inputs)[-1]["result"]
    accept_solution(site, lower, "arch", ROAD_FILES, "road.ae")


def stale(ae, site, inputs, changed):
    """Check the saved answer by asking which solves the Engine would run again."""
    results = solve_stale(ae, site, inputs)
    assert "causeway" in results, (changed, list(results))


def changed_inputs(runtime, target):
    """An accepted placed or refused trial goes stale when any of its actual inputs changes.
    Each edit is restored before the next one, so the earlier edit cannot account for staleness.
    """
    ae = runtime / "ae"
    for blocked in (False, True):
        with private_site(target) as site:
            boxes = END + (BLOCKED if blocked else "")
            inputs = prepare(site, CANDIDATE, boxes)
            (assembly(site) / "types.ae").write_text(TYPE)
            kit = assembly(site) / "data/kits/trial.aekit"
            kit.write_text((KITS / "plain_stone.aekit").read_text().replace("kit plain_stone", "kit trial"))
            lower_road(ae, site, inputs, CROSSING)
            result = trial(ae, site, inputs)
            summary = result["report"]["summary"]
            assert summary.startswith("Refused protected at 40" if blocked else "Placed "), summary
            accept_trial(ae, site, inputs, result)
            assert solve_stale(ae, site, inputs) == {}
            pending = trial(ae, site, inputs)
            check(ae, site, inputs, pending, True)

            for path, before, after in (
                ("settings.ae", "clear_over_road = 4", "clear_over_road = 5"),
                ("boxes.ae", "[61, -64, 0]", "[60, -64, 0]"),
                ("types.ae", "within = 6", "within = 5"),
                ("data/kits/trial.aekit", 'pier = "minecraft:stone_bricks"', 'pier = "minecraft:cobblestone"'),
                ("design.ae", "width = 3", "width = 5"),
                ("road.ae", "width = 3", "width = 5"),
            ):
                file = assembly(site) / path
                original = file.read_text()
                assert before in original, path
                file.write_text(original.replace(before, after))
                if path == "boxes.ae":
                    event = check(ae, site, inputs, pending, False)
                    assert "changed protections for a new element" in event["reason"], event
                stale(ae, site, inputs, path)
                file.write_text(original)

            # The first pier was read even in the trial that stops at the middle pier.
            changed = selectors(site, {(24, -57, 27): "stone"}, floor, chunks_x=6, chunks_z=3)
            stale(ae, site, changed, "cell at the first pier")
            check(ae, site, inputs, pending, True)
            if blocked:
                bridge = CARRIED.replace("bridge arch", "bridge arch_free").replace(
                    "type = swung", 'type = swung\n  crosses = [arch]\n  kit = "kits/trial.aekit"')
                full = solve_bridge(ae, site, inputs, bridge, expect=1, name="arch_free")
                (stop,) = full["report"]["stops"]
                assert "at station 40, a box the assembly protects is in the way" in stop["reason"], stop


SLANT = """support_trial causeway {
  line = [[4, -40, 12], [84, -40, 36]]
  width = 5
  over = custom
  under = arch
  bridge_kit = "kits/headed.aekit"
}
"""
CUSTOM = """bridge_type custom {
  abutment = pier
  guides = [{ name = middle }, { name = edge side = both }]
  sections = [
    { section = head follows = middle up = -2 every = 14 spacing = fixed start = 8 into_deck = yes }
  ]
  slots = [{ name = posts follows = edge up = 1 every = 14 spacing = fixed start = 8 }]
  supports = [{ part = pier every = 14 spacing = fixed start = 4 long = 1 wide = 1 }]
}
"""
SLANTED_BRIDGE = """bridge crossing {
  carries = causeway
  type = custom
  crosses = [arch]
  kit = "kits/headed.aekit"
}
"""


def slant_over_a_lower_road(runtime, target):
    """The fixed start puts a pier in the road. Its move and the crossheads must agree with
    the actual bridge. A road too high instead gives a refusal that names it.
    """
    ae = runtime / "ae"
    for high in (False, True):
        with private_site(target) as site:
            inputs = prepare(site, SLANT + CUSTOM)
            (assembly(site) / "data/kits/headed.aekit").write_text(headed_kit())
            road = CROSSING.replace("[36,", "[29,")
            lower_road(ae, site, inputs, road.replace("-57", "-42") if high else road)
            result = trial(ae, site, inputs)
            accept_trial(ae, site, inputs, result)
            summary = result["report"]["summary"]
            full = solve_bridge(ae, site, inputs, SLANTED_BRIDGE, expect=int(high), name="crossing")
            if high:
                (stop,) = full["report"]["stops"]
                assert "clear over arch" in stop["reason"], stop
                box = stop["box"]
                station = stop["reason"].split("at station ")[1].split(",")[0]
                assert summary == (
                    f"Refused clearance at {station} over arch from {box['min']} to {box['max']}."
                ), summary
            else:
                assert summary == (
                    "Placed 0@4 (0), 0@18 (0), 0@30 (-2), 0@46 (0), 0@60 (0), "
                    "0@74 (0), 0@88 (0), 0@102 (0). Longest span 15."
                ), summary
                assert "the longest 15 stations" in full["report"]["summary"], full
                assert "at station 32 stands at station 30: arch is in the way" in full["report"]["summary"]
                cells, _ = planned(ae, site, inputs)
                piers = {x for x, z in columns(cells["crossing"], -57)}
                assert {7, 18, 27, 39, 50, 61, 72, 82} <= piers and not piers & {28, 29, 30}, piers
                heads = {x for (x, y, z), (_, block) in cells["crossing"].items()
                         if block == "minecraft:dark_oak_planks" and y == -41}
                assert {10, 22, 32, 43, 53, 65, 76} <= heads, heads


def build(ae, site, inputs):
    """Apply the real plan so the Engine has the builders' receipts, then advance the capture."""
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished", event
    assert all(finding["code"] == "AE5007" for finding in event["findings"]), event["findings"]
    cells = planned_cells(site / event["path"])
    assert cells, event
    fixture_apply.apply(SimpleNamespace(ae=ae, site=site, inputs=inputs), event["plan_id"])
    placed = {tuple(cell["at"]): cell.get("to", AIR) for cell in cells}
    return with_hand_built(site, inputs, placed), cells


def ask(ae, site, inputs):
    result = trial(ae, site, inputs)
    accept_trial(ae, site, inputs, result)
    return result["report"]["summary"]


LOW = """bridge low {
  path = [[44, -51, 21], [60, -51, 21]]
  width = 5
  type = std_beam
}
"""


HELD = """bridge_type swung {
  abutment = pier
  supports = [
    { part = pier at = 1/2 within = 0 side = both across = 2 long = 1 wide = 1 }
  ]
}
"""


def built_obstructions(runtime, target):
    """The same pier faces a known bridge, a bridge omitted by the caller and a different
    component's post. The unknown answer has to point to an actual write of that builder.
    """
    ae = runtime / "ae"
    for builder, known in (("low", True), ("low", False), ("post", False)):
        with private_site(target) as site:
            inputs = prepare(site, "")
            if builder == "low":
                (assembly(site) / "low.ae").write_text(LOW)
                result = run(ae, site, "solve", "low", *BRIDGE[1:], *inputs)[-1]["result"]
                accept_solution(site, result, "low", BRIDGE_FILES, "low.ae")
            else:
                (assembly(site) / "post.ae").write_text(
                    "fixture_post post { feet = [[44, -57, 21]] height = 1 }\n")
                result = solve_stale(ae, site, inputs)["post"]
                accept_solution(site, result, "post", "column", "post.ae")
            inputs, cells = build(ae, site, inputs)

            design = DESIGN
            if known:
                design = design.replace("over = swung", "over = swung\n  bridges = [low]")
            (assembly(site) / "design.ae").write_text(design + HELD)
            summary = ask(ae, site, inputs)
            if known:
                assert summary.startswith("Refused "), summary
                full = solve_bridge(ae, site, inputs, expect=1)
                (stop,) = full["report"]["stops"]
                assert "low" in stop["reason"] and "station 40" in stop["reason"], stop
                box = stop["box"]
                assert summary == f"Refused unnamed at 40 from {box['min']} to {box['max']}.", summary
            else:
                writes = [cell["at"] for cell in cells if cell["owner"] and cell["owner"]["element"] == builder]
                assert summary in {f"Unknown {builder} at {at}." for at in writes}, summary
                assert summary.startswith(f"Unknown {builder} at [44, "), summary
                if builder == "post":
                    assert summary == "Unknown post at [44, -57, 21].", summary


NEIGHBOR = """bridge neighbor {
  path = [[36, -40, 38], [52, -40, 38]]
  width = 5
  type = std_beam
}
"""


def solve_neighbor(ae, site, inputs):
    result = run(ae, site, "solve", "neighbor", *BRIDGE[1:], *inputs)[-1]["result"]
    accept_solution(site, result, "neighbor", BRIDGE_FILES, "neighbor.ae")
    return result["report"]["summary"]


def repeat_built(runtime, target):
    """Name the candidate separately. Its own piers and the caller's deck stand on the second pass.
    With a neighbor, first try that same solved file without including its name among the bridges.
    """
    ae = runtime / "ae"
    for beside in (False, True):
        with private_site(target) as site:
            design = DESIGN.replace("over = swung", "over = swung\n  candidate = arch")
            inputs = prepare(site, design + TYPE)
            bridge = CARRIED
            (assembly(site) / "bridge.ae").write_text(bridge)
            if beside:
                (assembly(site) / "neighbor.ae").write_text(NEIGHBOR)
                neighbor = solve_neighbor(ae, site, inputs)
                design = design.replace("candidate = arch", "candidate = arch\n  beside = neighbor")
                (assembly(site) / "design.ae").write_text(design + TYPE)
                refused = trial(ae, site, inputs)["report"]["summary"]
                assert refused.startswith("Refused The caller did not include neighbor "), refused
                assert " over neighbor " in refused, refused
                design = design.replace("beside = neighbor", "beside = neighbor\n  bridges = [neighbor]")
                (assembly(site) / "design.ae").write_text(design + TYPE)
                bridge = CARRIED.replace("type = swung", "type = swung\n  beside = [neighbor]")

            (assembly(site) / "bridge.ae").write_text(bridge)
            first = ask(ae, site, inputs)
            assert first.splitlines()[0] == "Placed 0@20 (0), 1@40 (0), 2@60 (0). Longest span 19.", first
            full = solve_bridge(ae, site, inputs, bridge)
            assert "the longest 19 stations" in full["report"]["summary"], full
            inputs, cells = build(ae, site, inputs)
            owners = {cell["owner"]["element"] for cell in cells if cell["owner"]}
            expected = {"causeway", "arch", "neighbor"} if beside else {"causeway", "arch"}
            assert owners == expected, owners
            if beside:
                writes = {tuple(cell["at"]) for cell in cells
                          if cell["owner"] and cell["owner"]["element"] == "neighbor"}
                assert (44, -40, 38) in writes and any(y == -57 for x, y, z in writes), writes
                footprint = json.loads("[" + first.splitlines()[1].removeprefix("neighbor: ") + "]")
                assert len(footprint) == len(writes)
                assert {tuple(at) for at in footprint} == writes
                assert solve_neighbor(ae, site, inputs) == neighbor
            assert ask(ae, site, inputs) == first
            again = solve_bridge(ae, site, inputs, bridge)
            assert again["report"]["summary"] == full["report"]["summary"], again
            event = run(ae, site, "plan", *inputs)[-1]
            assert event["event"] == "finished", event
            assert planned_cells(site / event["path"]) == [], event


def peer_crossings(runtime, target):
    """The caller sees the lower lane only as a peer, even after its solve is accepted.
    Name the same lower lane on the actual bridge and compare its answer and the plan.
    """
    ae = runtime / "ae"
    lower = """lane lower {
  line = [[44, -57, 4], [44, -57, 44]]
  width = 5
  over = std_bents
}
"""
    for slant in (False, True):
        upper = (SLANT.replace("  under = arch\n", "") + CUSTOM if slant
                 else DESIGN + TYPE.replace("at = 1/2 within = 0", "at = 1/2 within = 4"))
        with private_site(target) as site:
            inputs = prepare(site, upper + (lower.replace("[44,", "[29,") if slant else lower))
            (assembly(site) / "data/kits/headed.aekit").write_text(headed_kit())
            solved = run(ae, site, "solve", "lower", "--component", "lanefixture",
                         "--solver", "crossing", *inputs)[-1]["result"]
            assert solved["outcome"] == "done", solved
            accept_solution(site, solved, "lower", "solved", "design.ae")

            summary = ask(ae, site, inputs)
            assert summary.startswith("Placed ") and summary.endswith(" Design only: lower."), summary
            bridge = (SLANTED_BRIDGE.replace("crossing", "arch").replace("crosses = [arch]", "crosses = [lower]")
                      if slant else CARRIED.replace("type = swung", "type = swung\n  crosses = [lower]"))
            full = solve_bridge(ae, site, inputs, bridge)
            longest = summary.split("Longest span ")[1].split(".")[0]
            assert f"the longest {longest} stations" in full["report"]["summary"], (summary, full)
            cells, _ = planned(ae, site, inputs)
            assert cells["lower"] and cells["arch"]
            assert not cells["lower"].keys() & cells["arch"].keys()
            move = "at station 32 stands at station 29" if slant else "at station 40 stands at station 37"
            assert move in full["report"]["summary"], full["report"]["summary"]
            assert ("0@29 (-3)" if slant else "1@37 (-3)") in summary, summary
            print("Slant" if slant else "Right angle", summary, full["report"]["summary"])


TRIAL_CHECKS = (
    peer_crossings, swung_guides, unsettled_guides, changed_inputs, slant_over_a_lower_road,
    built_obstructions, repeat_built,
)
