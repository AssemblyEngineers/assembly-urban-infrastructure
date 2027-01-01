"""What `ae solve --stale` solves, and in what order, for the stand-in road, a test structure that
carries it and an earthwork that lists the structure in `fits`, all against the real runtime, and
for the road and a bridge that carries it once they are built. The reference's "How staleness flows"
states what this checks.

The road draws its deck from `data/kits/road.aekit`, and the structure is built of
`data/kits/brick.aekit`. The order of a run is read from its `job` events.
"""

import fixture_bridge
from fixture_acceptance import STRUCTURE_FILES, accept_solution, solved_payload
from fixture_ae import run, selectors, solve_stale
from fixture_capture import AIR, planned_cells
from fixture_kits import with_hand_built
from fixture_parallel import on_private_site
from fixture_road import ROAD_FILES, formation_rows
from fixture_runtime import ROOT
from fixture_structure import MOVED_ROAD_LINE, ROAD_LINE, edit
from fixture_world import assembly, assembly_file, full

# The design file and the solved members of each element of the assembly.
ELEMENTS = {
    "road": ("road.ae", ROAD_FILES),
    "span": ("span.ae", STRUCTURE_FILES),
    "grade": ("grade.ae", "solved"),
}
# The order in which the three have to be solved. It is neither that of their names nor that of
# their files, so a run that kept either would not pass.
ALL = ["road", "span", "grade"]
# The component and the solver that answer for an element solved by name.
SOLVERS = {"road": ("roadfixture", "formation"), "span": ("structurefixture", "deck")}
# A protection far from everything.
PROTECTION = "protection far {\n  box = { min = [28, -64, 28] max = [31, -60, 30] }\n}\n"
# The structure and its type are in files of their own, so that each can be edited alone.
SPAN = """test_structure span {
  type = local_beam
  carries = road
  from = 18
  to = 34
  width = 3
  kit = "kits/brick.aekit"
}
"""
BEAM = """bridge_type local_beam {
  guides = [
    { name = beam wide = 3 base = soffit up = -1 part = beam }
  ]
  abutment = abutment
}
"""


def declare(site):
    """Make the road, the structure that carries it and the earthwork that fits the structure the
    whole design."""
    for name in ("post.ae", "structure.ae", "types.ae"):
        (assembly(site) / name).unlink()
    (assembly(site) / "span.ae").write_text(SPAN)
    (assembly(site) / "beam.ae").write_text(BEAM)
    grade = (assembly(ROOT / "fixture") / "grade.ae").read_text()
    (assembly(site) / "grade.ae").write_text(grade)
    edit(assembly(site) / "grade.ae", "fits = [road]", "fits = [span]")


def solve(ae, site, inputs, expected):
    """One run solves exactly these, in this order, and proposes them as one review set. Accept
    the set, offer by offer. A second run then solves nothing."""
    results = solve_stale(ae, site, inputs)
    assert list(results) == expected, list(results)
    for name, result in results.items():
        design, members = ELEMENTS[name]
        accept_solution(site, result, name, members, design)
    again = solve_stale(ae, site, inputs)
    assert again == {}, list(again)


def plan(ae, site, inputs):
    """Plan with no finding, and give the planned cells."""
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event
    return planned_cells(site / event["path"])


def settle(ae, site, inputs, expected):
    solve(ae, site, inputs, expected)
    return plan(ae, site, inputs)


def saved(site, name):
    """The bytes of each solved file of an element."""
    members = ELEMENTS[name][1]
    names = (members,) if isinstance(members, str) else members
    return [(assembly(site) / "data/solved" / f"{name}.{member}").read_bytes() for member in names]


def check_formation(site):
    """The structure's formation pins the block under the deck at its first and last station,
    stations 18 and 34, at x 11 on the road's climb and x 27 past the valley it carries the road
    over."""
    rows = formation_rows(solved_payload(site, "span", "formation"))
    assert rows == [(11, 3, -60, 0, 0), (27, 3, -58, 0, 0)], rows


def follow_the_structure(ae, site, inputs):
    """An edit of what only the structure is made from solves it and the earthwork again, and
    leaves the road alone."""
    road = saved(site, "road")
    changes = (
        ("beam.ae", "wide = 3", "wide = 1"),
        ("data/kits/brick.aekit", '["dd"]', '["d."]'),
        ("span.ae", "from = 18", "from = 19"),
    )
    for file, old, new in changes:
        edit(assembly(site) / file, old, new)
        settle(ae, site, inputs, ["span", "grade"])
    assert saved(site, "road") == road


def follow_the_earthwork(ae, site, inputs):
    edit(assembly(site) / "grade.ae", "cut_slope = 1", "cut_slope = 2")
    settle(ae, site, inputs, ["grade"])


def solve_by_name(ae, site, inputs, name):
    """Solve one element by name and accept its answer."""
    component, solver = SOLVERS[name]
    by_name = (name, "--component", component, "--solver", solver)
    result = run(ae, site, "solve", *by_name, *inputs)[-1]["result"]
    design, members = ELEMENTS[name]
    accept_solution(site, result, name, members, design)


def follow_a_road_solved_alone(ae, site, inputs):
    """The structure notices by itself that the road changed: with the road solved and accepted
    by name, the plan still asks for the structure."""
    edit(assembly(site) / "road.ae", ROAD_LINE, MOVED_ROAD_LINE)
    solve_by_name(ae, site, inputs, "road")
    stale = refused(ae, site, inputs)
    assert stale == [("AE3003", "grade"), ("AE3005", "span")], stale
    settle(ae, site, inputs, ["span", "grade"])
    edit(assembly(site) / "road.ae", MOVED_ROAD_LINE, ROAD_LINE)
    settle(ae, site, inputs, ALL)


def follow_the_road(ae, site, inputs):
    """An edit of the road, of its own kit or of a kit that it shares with the structure solves all
    three again."""
    edit(assembly(site) / "road.ae", ROAD_LINE, MOVED_ROAD_LINE)
    settle(ae, site, inputs, ALL)

    edit(assembly(site) / "data/kits/road.aekit", '["cc"]', '["c."]')
    settle(ae, site, inputs, ALL)

    edit(assembly(site) / "road.ae", '"kits/road.aekit"', '"kits/brick.aekit"')
    cells = settle(ae, site, inputs, ALL)
    deck = {cell["to"]["block"] for cell in cells if cell["owner"]["element"] == "road"}
    assert deck == {"minecraft:bricks"}, deck
    edit(assembly(site) / "data/kits/brick.aekit", '["d."]', '["dd"]')
    settle(ae, site, inputs, ALL)


def follow_the_site(ae, site, inputs):
    """The Engine records the settings and the bounds of the site in every solved file, and the
    protections in those of the solvers that read them. The road's reads them for the record of the
    ground under its deck."""
    edit(assembly(site) / "settings.ae", "clear_over_road = 4", "clear_over_road = 5")
    settle(ae, site, inputs, ALL)
    edit(assembly_file(site), "max = [31, 8, 31]", "max = [31, 8, 30]")
    settle(ae, site, inputs, ALL)

    # Earthworks 0.1.8 keeps the height of the site with its saved ground, so a change of it stops
    # the earthwork. Putting it back leaves nothing to solve.
    edit(assembly_file(site), "max = [31, 8, 30]", "max = [31, 9, 30]")
    stopped = run(ae, site, "solve", "--stale", *inputs, expect=1)[-1]["result"]
    assert "height interval changed" in stopped["report"]["summary"], stopped["report"]
    edit(assembly_file(site), "max = [31, 9, 30]", "max = [31, 8, 30]")
    assert solve_stale(ae, site, inputs) == {}

    (assembly(site) / "far.ae").write_text(PROTECTION)
    settle(ae, site, inputs, ALL)


def refused(ae, site, inputs):
    """The errors of a plan that the Engine refuses, as code and element."""
    event = run(ae, site, "plan", *inputs, expect=1)[-1]
    return sorted(
        (one["code"], one["name"]) for one in event["findings"] if one["code"] != "AE5007"
    )


def follow_a_build(ae, site, inputs):
    """Building what was planned makes all three stale, since the solvers of the road and the
    earthwork and the structure's check read cells that are now different. The road and the
    structure can be solved again over what stands.
    The earthwork cannot, since nothing here applied the plan. Without a receipt the Engine has no
    answer for a block that the earthwork did not write, so `ae solve --stale` stops there and
    proposes nothing. A rollback makes the answers from before
    the build current again. Once others were accepted over the built site, all three solve."""
    cells = settle(ae, site, inputs, ALL)
    placed = {tuple(cell["at"]): cell["to"] for cell in cells}
    built = with_hand_built(site, inputs, placed)
    stale = refused(ae, site, built)
    assert stale == [
        ("AE3003", "grade"),
        ("AE3003", "span"),
        ("AE3005", "grade"),
        ("AE3005", "road"),
        ("AE3005", "span"),
    ], stale
    # Rolled back at once, the saved files are current again.
    assert solve_stale(ae, site, inputs) == {}
    plan(ae, site, inputs)

    events = run(ae, site, "solve", "--stale", *built, expect=1)
    order = [event["element"] for event in events if event["event"] == "job"]
    assert order == ALL, order
    stopped = events[-1]["result"]
    assert events[-1]["event"] == "refused" and stopped["edit"] is None, events[-1]
    reason = "The survey found a built or unknown block in Area 1"
    assert stopped["report"]["summary"].startswith(reason), stopped["report"]

    for name in ("road", "span"):
        solve_by_name(ae, site, built, name)
    stale = refused(ae, site, built)
    assert stale == [("AE3005", "grade")], stale

    # What was accepted over the built site does not fit what a rollback gives back.
    settle(ae, site, inputs, ALL)


def prepare_a_built_bridge(ae, site, members, grade):
    """A road on a bridge and an earthwork that fits both, with the bridge's `members` and the
    earthwork's `areas`. Gives the inputs and a run that solves all that is stale, accepts it and
    plans it, and gives the plan's cells and the elements that were solved."""
    road = fixture_bridge.ROAD.replace(", 16]", ", 26]") if grade else fixture_bridge.ROAD
    fixture_bridge.prepare(site, fixture_bridge.bridge("arch", members))
    (assembly(site) / "road.ae").write_text(road)
    boxes = grade or [(0, 9, 31, 23)]
    areas = ", ".join(
        f"{{ box = {{ min = [{west}, -64, {north}] max = [{east}, 8, {south}] }} }}"
        for west, north, east, south in boxes
    )
    (assembly(site) / "grade.ae").write_text(
        f"earthwork grade {{\n  areas = [{areas}]\n  cut_slope = 1\n  fill_slope = 1\n"
        "  replant = none\n  fits = [arch, road]\n}\n"
    )
    designs = {
        "road": ("road.ae", ROAD_FILES),
        "arch": ("bridge.ae", fixture_bridge.BRIDGE_FILES),
        "grade": ("grade.ae", "solved"),
    }

    def settle_all(inputs):
        results = solve_stale(ae, site, inputs)
        order = [name for name in ("road", "arch", "grade") if name in results]
        assert list(results) == order, list(results)
        for name, result in results.items():
            assert result["outcome"] == "done", (name, result)
            design, files = designs[name]
            accept_solution(site, result, name, files, design)
        if not results:
            return [], []
        event = run(ae, site, "plan", *inputs)[-1]
        # The ground fits both, so the earthwork has nothing to change, and a road that is built
        # has nothing to write.
        found = {one["code"] for one in event["findings"]}
        assert event["event"] == "finished" and found <= {"AE5007", "AE5008"}, event
        return planned_cells(site / event["path"]), order

    return fixture_bridge.selectors(site), settle_all


def build(site, inputs, cells):
    placed = {tuple(cell["at"]): cell.get("to", AIR) for cell in cells}
    return with_hand_built(site, inputs, placed)


# The boxes of ground on both sides of the valley, south of the road on the terraces.
BANKS = [(0, 22, 9, 30), (21, 22, 31, 30)]


def follow_a_built_bridge(ae, site):
    """A road on a bridge, and an earthwork that fits both, can be solved again once they are built
    with no rollback: the bridge and the road each claim the cells they filled. A bridge that
    then ends a station later gives back the ground of its old abutment."""
    height = fixture_bridge.DECK
    members = ("carries = road", "type = std_bents", "from = 4", "to = 24")
    inputs, settle_all = prepare_a_built_bridge(ae, site, members, BANKS)

    cells, order = settle_all(inputs)
    assert order == ["road", "arch", "grade"], order
    assert {"road", "arch"} <= {(cell["owner"] or {}).get("element") for cell in cells}
    built = build(site, inputs, cells)

    edit(assembly(site) / "bridge.ae", "to = 24", "to = 25")
    again, _ = settle_all(built)
    # Station 24 is at x 26, where the old abutment stood in the terrace.
    given_back = [
        cell
        for cell in again
        if cell["at"][0] == 26
        and cell["at"][1] < height - 1
        and cell["to"]["block"] in ("minecraft:dirt", "minecraft:stone")
    ]
    assert given_back, sorted(tuple(cell["at"]) for cell in again)[:8]


def shorten_a_built_bridge(ae, site):
    """A carried bridge that ends one station further than the stations that hang, at both ends,
    can be ended there again once it is built. The road keeps the ground it found under those
    stations, so it still counts them as standing while the old abutments are in their place."""
    members = ("carries = road", "type = std_bents", "from = 3", "to = 25")
    inputs, settle_all = prepare_a_built_bridge(ae, site, members, BANKS)
    built = build(site, inputs, settle_all(inputs)[0])
    again, _ = settle_all(built)
    assert not again, again[:4]

    edit(assembly(site) / "bridge.ae", "from = 3", "from = 4")
    edit(assembly(site) / "bridge.ae", "to = 25", "to = 24")
    moved, _ = settle_all(built)
    assert moved, "nothing changed"


def follow_a_road_over_gentle_banks(ae, site):
    """Over banks that fall 1 in 2, an earthwork fills under the ends of a road's deck, where the
    road found no ground to stand on. Once that is built the road still counts those stations as
    hanging, so nothing is left to change and the fill does not creep on."""
    members = ("carries = road", "type = std_bents", "from = 3", "to = 26")
    inputs, settle_all = prepare_a_built_bridge(ae, site, members, None)
    banks = {}
    for x in range(32):
        top = max(-56, -47 - max(0, min(x - 4, 27 - x)) // 2)
        for z in range(32):
            for y in range(-64, -30):
                block = "stone" if y <= top - 3 else "dirt" if y <= top else None
                banks[x, y, z] = {"block": f"minecraft:{block}", "properties": {}} if block else AIR
    shaped = with_hand_built(site, inputs, banks)

    built = build(site, shaped, settle_all(shaped)[0])
    for _ in range(2):
        again, _ = settle_all(built)
        assert not again, again[:4]


def follow_a_moved_host(ae, site):
    """Lamps at the places of a bridge's slot wait for a bridge that moved, stay stale once it is
    solved alone, and are solved after it."""
    fixture_bridge.prepare(site, fixture_bridge.own("arch", 16))
    (assembly(site) / "lamps.ae").write_text(
        "fixtures lamps {\n  carries = arch\n  slot = parapet\n  part = lamp_single\n"
        "  every = 8\n}\n"
    )
    inputs = fixture_bridge.selectors(site)
    designs = {
        "arch": ("bridge.ae", fixture_bridge.BRIDGE_FILES),
        "lamps": ("lamps.ae", STRUCTURE_FILES),
    }

    def settle_both():
        results = solve_stale(ae, site, inputs)
        assert list(results) == ["arch", "lamps"], list(results)
        for name, result in results.items():
            assert result["outcome"] == "done", (name, result)
            design, members = designs[name]
            accept_solution(site, result, name, members, design)
        assert solve_stale(ae, site, inputs) == {}

    settle_both()
    edit(assembly(site) / "bridge.ae", "[2, -46, 16], [29, -46, 16]", "[2, -46, 14], [29, -46, 14]")
    assert refused(ae, site, inputs) == [("AE3003", "lamps"), ("AE3005", "arch")]
    one = ("arch", "--component", "urban_infrastructure", "--solver", "bridge")
    result = run(ae, site, "solve", *one, *inputs)[-1]["result"]
    accept_solution(site, result, "arch", fixture_bridge.BRIDGE_FILES, "bridge.ae")
    assert refused(ae, site, inputs) == [("AE3005", "lamps")]
    assert list(solve_stale(ae, site, inputs)) == ["lamps"]
    edit(assembly(site) / "bridge.ae", "[2, -46, 14], [29, -46, 14]", "[2, -46, 16], [29, -46, 16]")
    settle_both()


def refuse_a_cycle(ae, site, inputs):
    """A structure that names an earthwork that fits it has no order with it. The run stops before
    any job, the stale road's too, names both, and leaves the solved files as they are."""
    before = [saved(site, name) for name in ALL]
    edit(assembly(site) / "road.ae", MOVED_ROAD_LINE, ROAD_LINE)
    edit(assembly(site) / "span.ae", "carries = road", "carries = grade")
    events = run(ae, site, "solve", "--stale", *inputs, expect=1)
    assert [event["event"] for event in events] == ["started", "refused"], events
    found = [(one["code"], one["cause"], one["name"]) for one in events[-1]["findings"]]
    assert found == [
        ("AE3003", "cycle", "grade"),
        ("AE3005", "stale", "road"),
        ("AE3003", "cycle", "span"),
        ("AE3005", "stale", "span"),
        # The Engine takes the assembly off the front of the whole list, not of each name.
        ("AE8029", "cycle", f"grade, {full('span')}"),
    ], found
    assert [saved(site, name) for name in ALL] == before


def follow_a_build_of_the_site(ae, site):
    declare(site)
    follow_a_build(ae, site, selectors(site))


def follow_edits_in_order(ae, site):
    declare(site)
    inputs = selectors(site)
    settle(ae, site, inputs, ALL)
    check_formation(site)
    follow_the_structure(ae, site, inputs)
    follow_the_earthwork(ae, site, inputs)
    follow_a_road_solved_alone(ae, site, inputs)
    follow_the_road(ae, site, inputs)
    follow_the_site(ae, site, inputs)
    refuse_a_cycle(ae, site, inputs)


STALENESS_CHECKS = tuple(
    map(
        on_private_site,
        (
            follow_a_build_of_the_site,
            follow_edits_in_order,
            follow_a_built_bridge,
            shorten_a_built_bridge,
            follow_a_road_over_gentle_banks,
            follow_a_moved_host,
        ),
    )
)
