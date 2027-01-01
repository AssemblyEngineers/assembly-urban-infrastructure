"""Two components that depend on this one, against the real runtime, over the gorge of the bridge
checks.

`lanefixture` is built against the published jars. Its lane finds where it stands on nothing,
tries a bridge there with the libraries and proposes one, and proposes a tunnel where the ground
stands high over it. `pennantfixture` has a part kind, which a design binds to a bridge's slot.
"""

import json
import re
from pathlib import Path
from urllib.parse import unquote, urlsplit

from fixture_acceptance import STRUCTURE_FILES, accept_solution, digest
from fixture_ae import run, solve_stale
from fixture_bridge import BRIDGE_FILES, DECK, ground, own, planned, selectors, solve_and_accept
from fixture_capture import AIR, MIN_Y, family, planned_cells, save_capture
from fixture_kits import with_hand_built
from fixture_host_roles import bridge_with_caller_roles, waterway_without_envelope
from fixture_publication import private_site
from fixture_tunnels import USES, Ground
from fixture_world import assembly, full, state, world_file

# A lane 5 wide from one terrace to the other. Its stations 2 to 25 are over the gorge.
LANE = f"""lane causeway {{
  line = [[2, {DECK}, 16], [29, {DECK}, 16]]
  width = 5
  over = std_bents
}}
"""
# What the lane's solve proposes, as the Engine prints it at the end of the lane's file.
PROPOSED = f"""bridge causeway_bridge {{
  carries = causeway
  from_at = [3, {DECK}, 16]
  to_at = [28, {DECK}, 16]
  type = std_bents
}}
"""
SOLVE_LANE = ("causeway", "--component", "lanefixture", "--solver", "crossing")
SOLVE_BRIDGE = ("causeway_bridge", "--component", "urban_infrastructure", "--solver", "bridge")


def use(site, component, design):
    """A site of one design file, which may also use the kinds of one more component."""
    for name in ("post.ae", "road.ae", "structure.ae", "types.ae"):
        (assembly(site) / name).unlink()
    settings = world_file(site)
    text = settings.read_text()
    edited = text.replace('"structurefixture"]', f'"structurefixture", "{component}"]')
    assert edited != text, text
    settings.write_text(edited)
    (assembly(site) / "design.ae").write_text(design)


def design_changes(result):
    return [one for one in result["edit"]["documentChanges"] if one["kind"] == "designFile"]


def offset(text, position):
    """The index in an ASCII text of a line and character, both counted from 0."""
    lines = text.splitlines(keepends=True)
    return sum(map(len, lines[: position["line"]])) + position["character"]


def accept_with_edits(site, result, element):
    """Accept a solve that proposes design edits beside its solved file: what `accept_solution`
    takes, and then each edited design file, while it still holds what the solver read."""
    changes = design_changes(result)
    others = [one for one in result["edit"]["documentChanges"] if one["kind"] != "designFile"]
    edit = {**result["edit"], "documentChanges": others}
    accept_solution(site, {**result, "edit": edit}, element, "solved", "design.ae")
    for change in changes:
        path = Path(unquote(urlsplit(change["uri"]).path))
        assert digest(path.read_bytes()) == change["fingerprint"], change
        text = path.read_text()
        assert text.isascii(), text
        spans = [
            (offset(text, one["range"]["start"]), offset(text, one["range"]["end"]), one["newText"])
            for one in change["edits"]
        ]
        for start, end, new in sorted(spans, reverse=True):
            text = text[:start] + new + text[end:]
        path.write_text(text)


def solved_lane(ae, site, inputs, stations):
    """Solve the lane by name, which proposes nothing that the design lacks, and accept it."""
    result = run(ae, site, "solve", *SOLVE_LANE, *inputs)[-1]["result"]
    assert result["outcome"] == "done" and design_changes(result) == [], result
    assert result["report"]["summary"] == stations, result["report"]["summary"]
    accept_solution(site, result, "causeway", "solved", "design.ae")


def a_lane_that_proposes_its_bridge(runtime, target):
    """The lane's solve proposes a bridge in its own review. Once that is accepted the bridge is
    pending, a second solve of the lane proposes nothing, and the solved bridge carries the lane.
    Both solve again over their own blocks, and the bridge stays where it was when the start of the
    lane moves."""
    ae = runtime / "ae"
    with private_site(target) as site:
        use(site, "lanefixture", LANE)
        inputs = selectors(site)
        finished = run(ae, site, "solve", "--stale", *inputs)[-1]
        (result,) = finished["review"]
        assert result["outcome"] == "done", result
        assert finished["pending"] == [full("causeway_bridge")], finished
        assert len(design_changes(result)) == 1, result
        summary = result["report"]["summary"]
        over_the_gorge = "Stations 2 to 25 need the bridge causeway_bridge."
        assert summary == over_the_gorge, summary
        accept_with_edits(site, result, "causeway")

        written = (assembly(site) / "design.ae").read_text()
        assert written.startswith(LANE), written
        assert written[len(LANE) :].strip() == PROPOSED.strip(), written

        solved_lane(ae, site, inputs, over_the_gorge)
        summaries = solve_and_accept(
            ae, site, inputs, {"causeway_bridge": ("design.ae", BRIDGE_FILES)}
        )
        assert summaries["causeway_bridge"].startswith("2 spans"), summaries
        event = run(ae, site, "plan", *inputs)[-1]
        assert event["event"] == "finished" and event["findings"] == [], event
        cells = planned_cells(site / event["path"])
        heights = {}
        for cell in cells:
            owner = (cell["owner"] or {}).get("element")
            heights.setdefault(owner, set()).add(cell["at"][1])
        # The lane lays its own deck, and the bridge builds under it alone.
        assert heights["causeway"] == {DECK}, heights
        assert max(heights["causeway_bridge"]) == DECK - 1, heights

        # Both are built. The abutments stand where the lane's ground was, and the legs where the
        # trial would put them.
        placed = {tuple(cell["at"]): cell.get("to", AIR) for cell in cells}
        built = with_hand_built(site, inputs, placed)
        solved_lane(ae, site, built, over_the_gorge)
        again = run(ae, site, "solve", *SOLVE_BRIDGE, *built)[-1]["result"]
        assert again["outcome"] == "done", again
        accept_solution(site, again, "causeway_bridge", BRIDGE_FILES, "design.ae")

        # The start of the lane moves two blocks back onto the terrace. The stations are counted
        # from there, and the bridge stays over the gorge.
        moved = written.replace("[[2, ", "[[0, ")
        assert moved != written, written
        (assembly(site) / "design.ae").write_text(moved)
        results = solve_stale(ae, site, built)
        assert sorted(results) == ["causeway", "causeway_bridge"], results
        result, bridged = results["causeway"], results["causeway_bridge"]
        assert result["outcome"] == "done" and design_changes(result) == [], result
        summary = result["report"]["summary"]
        assert summary == "Stations 4 to 27 need the bridge causeway_bridge.", summary
        accept_solution(site, result, "causeway", "solved", "design.ae")
        assert bridged["outcome"] == "done", bridged
        assert bridged["report"]["summary"].startswith("2 spans"), bridged
        accept_solution(site, bridged, "causeway_bridge", BRIDGE_FILES, "design.ae")
        # Every block of the bridge stands where it did, so a plan writes only the lane's two new
        # stations.
        event = run(ae, site, "plan", *built)[-1]
        found = [(finding["code"], finding["name"]) for finding in event["findings"]]
        assert found == [("AE5007", "causeway_bridge")], event
        cells = planned_cells(site / event["path"])
        changed = {(cell["at"][0], cell["at"][1]) for cell in cells}
        assert changed == {(0, DECK), (1, DECK)}, sorted(changed)

        # Without its bridge the lane's span is carried by nothing.
        (assembly(site) / "design.ae").write_text(moved[: moved.index("bridge causeway_bridge")])
        for saved in (assembly(site) / "data/solved").glob("causeway_bridge.*"):
            saved.unlink()
        event = run(ae, site, "plan", *built)[-1]
        assert [finding["code"] for finding in event["findings"]] == ["AE4173"], event
        assert json.loads((site / event["path"] / "manifest.json").read_bytes())["blocking"], event
    print("proposed, solved, built and moved the bridge of a lane")


def on_one_layer_of_bedrock(x, y, z):
    """The ground of the gorge as a flat world holds it: soil down to one layer of bedrock."""
    if y == MIN_Y:
        return "bedrock"
    return "dirt" if y <= ground(x, z) else "air"


def with_bedrock(site, inputs):
    """The inputs with a registry that lists bedrock too."""
    registries = state(site) / "registry"
    listed = json.loads((registries / (inputs[1] + ".json")).read_bytes())
    listed["blocks"]["minecraft:bedrock"] = family(True)
    return (inputs[0], save_capture(registries, listed), *inputs[2:])


def a_lane_over_soil_on_bedrock(runtime, target):
    """Its trial looks for rock under a support, down past the lowest block of the world, where the
    capture holds no cell to read."""
    ae = runtime / "ae"
    with private_site(target) as site:
        use(site, "lanefixture", LANE)
        inputs = with_bedrock(site, selectors(site, block_at=on_one_layer_of_bedrock))
        result = run(ae, site, "solve", *SOLVE_LANE, *inputs)[-1]["result"]
        assert result["outcome"] == "done" and len(design_changes(result)) == 1, result
        accept_with_edits(site, result, "causeway")
        solve_and_accept(ae, site, inputs, {"causeway_bridge": ("design.ae", BRIDGE_FILES)})
        planned(ae, site, inputs)
    print("bridged a lane over soil on one layer of bedrock")


def a_lane_that_stops_at_its_type(runtime, target):
    """A type of another kind stops the lane with a sentence at the member that names the type."""
    ae = runtime / "ae"
    with private_site(target) as site:
        use(site, "lanefixture", LANE.replace("over = std_bents", "over = std_quay"))
        inputs = selectors(site)
        result = run(ae, site, "solve", *SOLVE_LANE, *inputs, expect=1)[-1]["result"]
        assert result["outcome"] == "stopped", result
        reason = "The element std_quay, named as a type, is not a bridge_type."
        assert result["report"]["summary"] == reason, result["report"]
        (stop,) = result["report"]["stops"]
        assert stop["subject"] == {"element": full("causeway"), "member": "over"}, stop
    print("stopped a lane at its type")


# A lane that turns back over its own first leg, 4 blocks higher.
OVER_ITSELF = f"""lane causeway {{
  line = [[2, {DECK}, 8], [28, {DECK}, 8], [28, {DECK}, 24], [14, {DECK}, 24], [14, {DECK + 6}, 2]]
  width = 5
  over = std_bents
}}
"""


def a_lane_that_comes_back_over_itself_stops(runtime, target):
    """A structure claims one block of a column, so a lane refuses a deck that has two."""
    ae = runtime / "ae"
    with private_site(target) as site:
        use(site, "lanefixture", OVER_ITSELF)
        result = run(ae, site, "solve", *SOLVE_LANE, *selectors(site), expect=1)[-1]["result"]
        assert result["outcome"] == "stopped", result
        reason = "A lane does not come back within its width at another height."
        assert result["report"]["summary"] == reason, result["report"]
    print("stopped a lane over itself")


# A lane that climbs 4 blocks along its first leg and into its curve, then runs level to the north.
CURVE = """lane causeway {{
  line = [[4, -36, 40], [40, -32, 40], [40, -32, 4]]
  radius = [14]
  width = 5
  over = {over}
  under = std_bored
}}
"""
# A bridge type that only this design has, with two rows of supports.
LANE_PAIR = """
bridge_type lane_pair {
  supports = [
    { part = pier at = 1/2 long = 3 footing = footing },
    { part = pier every = 9 footing = footing }
  ]
}
"""
CURVE_SOLVES = (
    ("causeway", "lanefixture", "crossing", "solved"),
    ("causeway_bridge", "urban_infrastructure", "bridge", BRIDGE_FILES),
    ("causeway_tunnel", "urban_infrastructure", "tunnel", STRUCTURE_FILES),
)


def valley_and_hill(x, z):
    """The height of the ground: a shelf under the start of the lane, a valley under its curve,
    and past a shelf a hill that stands 14 blocks over the deck."""
    if z >= 24:
        return -36 if x < 12 else -52
    return -18 if 8 <= z <= 18 else -33


def solve_each(ae, site, inputs):
    """Solve the lane and what it asked for again, none of which changes the design."""
    for name, component, solver, members in CURVE_SOLVES:
        solve = ("solve", name, "--component", component, "--solver", solver)
        result = run(ae, site, *solve, *inputs)[-1]["result"]
        assert result["outcome"] == "done" and design_changes(result) == [], (name, result)
        accept_solution(site, result, name, members, "design.ae")


def a_lane_on_a_curve_asks_for_a_bridge_and_a_tunnel(runtime, target):
    """A lane that climbs around a curve proposes a bridge of a type that it does not know by name
    and a tunnel, both in one review. Each is solved and planned, solved again with no change to
    the plan, built, and solved again over its own blocks, after which a plan writes nothing."""
    ae = runtime / "ae"
    asked = re.compile(
        r"Stations \d+ to \d+ need the bridge causeway_bridge\. "
        r"Stations \d+ to \d+ need the tunnel causeway_tunnel\.")
    for over in ("std_piers", "std_arch", "lane_pair"):
        with private_site(target) as site:
            land = Ground(
                runtime, site, lambda shaped: shaped.ground(valley_and_hill), chunks=(3, 3),
                top=-8, uses=(*USES, "lanefixture"))
            types = LANE_PAIR if over == "lane_pair" else ""
            design = CURVE.format(over=over) + types
            land.write(design, "design.ae")

            finished = run(ae, site, "solve", "--stale", *land.inputs)[-1]
            (result,) = finished["review"]
            assert result["outcome"] == "done", (over, result)
            asks = [full("causeway_bridge"), full("causeway_tunnel")]
            assert sorted(finished["pending"]) == asks, finished
            summary = result["report"]["summary"]
            assert asked.fullmatch(summary), (over, summary)
            accept_with_edits(site, result, "causeway")
            written = (assembly(site) / "design.ae").read_text()
            for kind, type_ in (("bridge", over), ("tunnel", "std_bored")):
                block = written.split(f"{kind} causeway_{kind} {{")[1].split("}")[0]
                assert "carries = causeway" in block and f"type = {type_}" in block, written

            results = solve_stale(ae, site, land.inputs)
            assert sorted(results) == ["causeway_bridge", "causeway_tunnel"], results
            for name, _, _, members in CURVE_SOLVES[1:]:
                assert results[name]["outcome"] == "done", (over, name, results[name])
                accept_solution(site, results[name], name, members, "design.ae")
            planned_first = land.plan()
            assert set(land.owners.values()) == {"causeway", "causeway_bridge", "causeway_tunnel"}
            decks = {at[1] for at, owner in land.owners.items() if owner == "causeway"}
            assert decks == set(range(-36, -31)), decks

            solve_each(ae, site, land.inputs)
            assert land.plan() == planned_first, over
            land.build()
            solve_each(ae, site, land.inputs)
            assert land.plan() == {}, over
        print("asked for, built and solved again a bridge of", over, "and a tunnel:", summary)


# A lane 9 wide with a corner that it does not round and a climb after it. Beside the corner its
# roadway has the heights of both legs, and its deck one.
CORNER = """lane causeway {
  line = [[4, -36, 40], [40, -36, 40], [40, -30, 4]]
  radius = [0]
  width = 9
  over = std_piers
}
"""


def valley_around_a_corner(x, z):
    """The height of the ground: a shelf under the start of the lane and one under its end, and a
    valley between them that holds its corner."""
    if x < 12:
        return -37
    return -31 if z < 12 else -52


def a_lane_with_a_sharp_corner_and_a_climb(runtime, target):
    """Its lane lays the deck that a structure carries, one block in each column, so its bridge
    claims every block that hangs and the plan has no finding."""
    ae = runtime / "ae"
    with private_site(target) as site:
        land = Ground(
            runtime, site, lambda shaped: shaped.ground(valley_around_a_corner), chunks=(3, 3),
            top=-8, uses=(*USES, "lanefixture"))
        land.write(CORNER, "design.ae")
        finished = run(ae, site, "solve", "--stale", *land.inputs)[-1]
        (result,) = finished["review"]
        assert result["outcome"] == "done", result
        accept_with_edits(site, result, "causeway")
        results = solve_stale(ae, site, land.inputs)
        assert list(results) == ["causeway_bridge"], results
        assert results["causeway_bridge"]["outcome"] == "done", results
        accept_solution(
            site, results["causeway_bridge"], "causeway_bridge", BRIDGE_FILES, "design.ae")
        land.plan()
        columns = [(x, z) for (x, _, z), owner in land.owners.items() if owner == "causeway"]
        assert columns and len(columns) == len(set(columns)), len(columns) - len(set(columns))
    print("planned a lane around a sharp corner and up after it")


def pennants_on_a_bridge(runtime, target):
    """A part kind of another component stands its part at each place of a bridge's slot."""
    ae = runtime / "ae"
    with private_site(target) as site:
        use(
            site,
            "pennantfixture",
            own("deck", 16, "type = std_bents")
            + "pennant flags {\n  on = deck\n  slot = parapet_left\n}\n",
        )
        inputs = selectors(site)
        solve_and_accept(ae, site, inputs, {"deck": ("design.ae", BRIDGE_FILES)})
        cells, _ = planned(ae, site, inputs)
        flags = cells["flags"]
        # The line runs east, so its left is toward the lower z. The parapet fills the slot's own
        # places, at DECK + 1.
        assert {to for _, to in flags.values()} == {"minecraft:polished_andesite"}, flags
        assert {(x, z) for x, _, z in flags} == {(x, 14) for x in range(2, 30)}, sorted(flags)
        assert {y for _, y, _ in flags} == {DECK + 2}, sorted(flags)
    print("stood pennants on a bridge's slot")


DEPENDENT_CHECKS = (
    a_lane_that_proposes_its_bridge,
    a_lane_over_soil_on_bedrock,
    a_lane_that_stops_at_its_type,
    a_lane_that_comes_back_over_itself_stops,
    a_lane_on_a_curve_asks_for_a_bridge_and_a_tunnel,
    a_lane_with_a_sharp_corner_and_a_climb,
    pennants_on_a_bridge,
    bridge_with_caller_roles,
    waterway_without_envelope,
)
