"""The cases of the viaduct gate against the real runtime, on the ground of their proof cases.

Each is the design of the gate case of the same name. It is solved, which runs the check, accepted,
planned, held to what the gate refuses in a plan, solved a second time in a site of its own and
built into the simulated world. That a rollback gives back every cell is for the live gate to show.
What a bridge has to show is measured in the blocks of the built world and not read from the solver's
words. A stop and a deletion are held to the place and the figures they name.
"""

from contextlib import contextmanager
from itertools import groupby
import json
from types import SimpleNamespace

from fixture_ae import run, solve_stale
import fixture_apply
from fixture_bridge import CHECKED
from fixture_capture import AIR, canonical, planned_cells, save_capture
from fixture_kits import with_hand_built
from fixture_publication import private_site
from fixture_world import assembly, add_design, full, state
from gate_capture import Capture
from gate_cases import CASES
from gate_engine import (
    SOLUTIONS,
    Plan,
    accept_offer,
    deleted_design,
    planned_elements,
    told_findings,
)
from gate_run import check_plan
from proof.catalog import CASES as PROOF_CASES
from proof.terrain import TERRAINS, registry
import shipped_kits

BRIDGE = "viaduct"
# The deck is 7 wide about the line at z 24, so it reaches the higher side of the road at z 27.
DECK_Z = range(21, 28)
# How deep the crosshead of std_bents is.
CAP_DEEP = 2
# What bears a support: rock with two more under it.
BEARING = 3
# The columns of the road that a design builds along the floor, from curb to curb: 9 wide over the
# valley, a column more on each side than the terrain's road, and 15 over the wide one.
VALLEY_ROAD = range(47, 56)
WIDE_ROAD = range(51, 66)
# The deck and the curbs of kits/proof_road.aekit.
ROAD_BLOCKS = ("minecraft:gray_concrete", "minecraft:smooth_stone")


def prepare(site, case, without=()):
    """The site with the designs of a gate case and no other, as the gate makes it."""
    for design in assembly(site).glob("*.ae"):
        if design.is_file():
            design.unlink()
    for design in case.designs:
        if design.name not in without:
            add_design(site, design)


def selectors(site, proof):
    """Save the ground of a proof case, with a registry that lists it and the kits' blocks."""
    world = proof.world()
    listed = registry(world, TERRAINS[proof.terrain].extra_blocks)
    for name, block in shipped_kits.registry().items():
        listed["blocks"].setdefault(name, block)
    return (
        "--registry",
        save_capture(state(site) / "registry", listed),
        "--snapshot",
        save_capture(state(site) / "snapshots", world),
    )


def solve(ae, site, inputs):
    """Solve what is pending and accept each answer. Give each element's summary."""
    results = solve_stale(ae, site, inputs)
    for result in results.values():
        accept_offer(site, result)
    return {name: result["report"]["summary"] for name, result in results.items()}


def saved(site):
    """The bytes of every solved file and solver store of a site."""
    return {
        file.relative_to(assembly(site)).as_posix(): file.read_bytes()
        for folder in SOLUTIONS
        for file in (assembly(site) / folder).rglob("*")
        if file.is_file()
    }


def plan(ae, site, inputs):
    """Plan with no finding. Give the plan's ID, its files and its cells."""
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event
    directory = site / event["path"]
    files = {
        file.relative_to(directory).as_posix(): file.read_bytes()
        for file in directory.rglob("*")
        if file.is_file()
    }
    return event["plan_id"], files, planned_cells(directory)


class Finished:
    """A proof world with the cells of a plan built into it."""

    def __init__(self, world, cells):
        self.start = Capture(world)
        self.cells = {tuple(cell["at"]): cell for cell in cells if cell["kind"] != "confirm"}

    def block(self, at):
        cell = self.cells.get(at)
        return (cell.get("to", AIR) if cell else self.start.state(at))["block"]

    def of(self, element):
        """The cells that the plan writes for an element."""
        return {
            at
            for at, cell in self.cells.items()
            if cell["kind"] == "write" and cell["owner"]["element"] == element
        }


def build(site, inputs, proof, cells):
    """Write a plan into the capture, each cell of which has to hold what the plan says is there.
    Give the built world's inputs."""
    start = Capture(proof.world())
    changed = [cell for cell in cells if cell["kind"] != "confirm"]
    for cell in changed:
        assert canonical(cell["from"]) == start.content(tuple(cell["at"])), cell
    built = with_hand_built(
        site, inputs, {tuple(cell["at"]): cell.get("to", AIR) for cell in changed}
    )
    assert built != inputs
    return built


@contextmanager
def solved_case(runtime, target, name, proof_name=None):
    """A gate case solved on its proof ground twice, to the same bytes, planned to the same files
    that the gate would apply, and built. Gives the site, the built world's inputs, the summaries
    and the built world."""
    ae = runtime / "ae"
    case, proof = CASES[name], PROOF_CASES[proof_name or name]
    with private_site(target) as site, private_site(target) as again:
        answers = []
        for one in (site, again):
            prepare(one, case)
            inputs = selectors(one, proof)
            summaries = solve(ae, one, inputs)
            planned = plan(ae, one, inputs)
            answers.append((inputs, summaries, saved(one), planned))
        assert answers[0] == answers[1], name
        inputs, summaries, files, (plan_id, planned_files, cells) = answers[0]
        assert f"data/solved/{BRIDGE}.solved" in files, sorted(files)
        assert summaries[BRIDGE].endswith(CHECKED), summaries
        elements = planned_elements(site, json.loads(planned_files["manifest.json"]))
        check_plan(case, Plan(plan_id, cells, planned_files, elements))

        built = build(site, inputs, proof, cells)
        assert plan(ae, site, inputs)[0] == plan_id
        yield site, built, summaries, Finished(proof.world(), cells)


def runs(values):
    """The unbroken runs of some whole numbers, each as its first and last."""
    ordered = sorted(set(values))
    groups = groupby(enumerate(ordered), lambda one: one[1] - one[0])
    found = [[value for _, value in group] for _, group in groups]
    return [(group[0], group[-1]) for group in found]


def assert_deck(finished, line):
    """A deck 7 wide from one end of the line to the other, at the height of the line."""
    (first, height, _), (last, _, _) = line
    cells = finished.of(BRIDGE)
    deck = {(x, height, z) for x in range(first, last + 1) for z in DECK_Z}
    assert deck <= cells, sorted(deck - cells)[:8]


def bents(finished, line):
    """The portal bents between the abutments, by where each stands along x: the legs' z spans,
    which are what reaches from below up to the block under the crosshead."""
    (first, height, _), (last, _, _) = line
    under = height - CAP_DEEP - 1
    legs = [(x, z) for x, y, z in finished.of(BRIDGE) if y == under and first < x < last]
    found = {}
    for xs in runs(x for x, _ in legs):
        found[xs] = runs(z for x, z in legs if xs[0] <= x <= xs[1])
    return found


def assert_founded(finished, line):
    """Every column of a leg or a footing is unbroken from its foot, and its foot is on rock that
    the plan did not set, with two more under it."""
    (first, height, _), (last, _, _) = line
    cells = finished.of(BRIDGE)
    columns = {}
    for x, y, z in cells:
        if first < x < last and y < height - CAP_DEEP:
            columns.setdefault((x, z), set()).add(y)
    assert columns
    for (x, z), heights in columns.items():
        assert heights == set(range(min(heights), max(heights) + 1)), (x, z, sorted(heights))
        for down in range(1, BEARING + 1):
            under = (x, min(heights) - down, z)
            assert under not in finished.cells, under
            assert finished.block(under) == "minecraft:stone", (under, finished.block(under))


def road_height(points, z):
    """The height of the road's surface, which is a block higher from one z on."""
    return points["road_high_y" if z >= points["road_high_z"][0] else "road_y"]


def assert_built_road(finished, points, road, columns):
    """The road stands under the deck in every one of its `columns`, with its curbs on the outer
    two."""
    curbs = finished.of(road)
    assert {x for x, _, _ in curbs} == {columns[0], columns[-1]}, sorted(curbs)[:8]
    for z in DECK_Z:
        y = road_height(points, z)
        for x in columns:
            assert finished.block((x, y, z)) in ROAD_BLOCKS, (x, y, z, finished.block((x, y, z)))


def assert_clear_of_road(finished, line, points, columns):
    """No block of the bridge in a column of the road from the road's surface up to the deck. A
    footing may reach under the road."""
    height = line[0][1]
    inside = sorted(
        (x, y, z)
        for x, y, z in finished.of(BRIDGE)
        if x in columns and road_height(points, z) <= y < height
    )
    assert not inside, inside[:8]


def assert_crosshead(finished, line, found):
    """Over each bent a beam across the whole deck, directly under its soffit."""
    height = line[0][1]
    cells = finished.of(BRIDGE)
    for first, last in found:
        for x in range(first, last + 1):
            for z in DECK_Z:
                wanted = {(x, height - down, z) for down in range(CAP_DEEP + 1)}
                assert wanted <= cells, sorted(wanted - cells)


def clearances(finished, line, points, columns):
    """The clear blocks over the road in every column of it under the deck, by z."""
    found = {}
    for z in DECK_Z:
        road = road_height(points, z)
        for x in columns:
            y = road + 1
            while finished.block((x, y, z)) == "minecraft:air":
                y += 1
                assert y <= line[0][1], (x, y, z)
            found.setdefault(z, set()).add(y - road - 1)
    return found


def assert_clearances(finished, line, points, columns, center, side):
    """`center` clear blocks at the center line and everywhere else on the lower side of the road,
    and `side` on the higher one."""
    found = clearances(finished, line, points, columns)
    wanted = {z: {side if z >= points["road_high_z"][0] else center} for z in DECK_Z}
    assert found == wanted, found


def centers(found):
    return [(first + last) / 2 for first, last in found]


def portal_bents(runtime, target):
    """Bents at 12-block centers, founded legs and the crosshead on the soffit."""
    proof = PROOF_CASES["portal-bents"]
    line, points = proof.points["line"], proof.points
    with solved_case(runtime, target, "portal-bents") as (_, _, summaries, finished):
        assert summaries[BRIDGE] == "9 spans, the longest 10 stations." + CHECKED, summaries
        assert_deck(finished, line)
        found = bents(finished, line)
        # Eight bents 2 long, each with a leg 2 wide at either edge of the deck.
        assert list(found) == [(x, x + 1) for x in range(21, 106, points["spacing"])], found
        assert all(legs == [(21, 22), (26, 27)] for legs in found.values()), found
        middles = centers(found)
        assert {after - before for before, after in zip(middles, middles[1:])} == {
            points["spacing"]
        }, middles
        assert_founded(finished, line)
        assert_built_road(finished, points, "street", VALLEY_ROAD)
        assert_clear_of_road(finished, line, points, VALLEY_ROAD)
        assert_crosshead(finished, line, found)


def road_below(runtime, target):
    """The bent that would stand in the road is left out, the span doubles and 4 blocks stay clear
    at the road's higher side and 5 at the center line."""
    proof = PROOF_CASES["road-below"]
    line, points = proof.points["line"], proof.points
    with solved_case(runtime, target, "road-below") as (_, _, summaries, finished):
        left_out = (
            " The support wanted at station 48 is left out: street is in the way, with the clear"
            " height over it."
        )
        assert summaries[BRIDGE] == "8 spans, the longest 22 stations." + left_out + CHECKED
        assert_deck(finished, line)
        found = bents(finished, line)
        kept = [x for x in range(21, 106, points["spacing"]) if x != points["bent_in_road_x"]]
        assert list(found) == [(x, x + 1) for x in kept], found
        middles = centers(found)
        gaps = [after - before for before, after in zip(middles, middles[1:])]
        spacing = points["spacing"]
        assert gaps == [spacing, spacing, 2 * spacing, spacing, spacing, spacing], gaps
        assert_founded(finished, line)
        assert_built_road(finished, points, "street", WIDE_ROAD)
        assert_clear_of_road(finished, line, points, WIDE_ROAD)
        assert_crosshead(finished, line, found)
        assert_clearances(finished, line, points, WIDE_ROAD, center=5, side=4)


def low_soffit_stops(runtime, target):
    """The deck of the proof case's own line, with 4 clear blocks over the road at the center line
    and 3 at its higher side, stops the solve at the higher side alone. A second solve says the
    same, and nothing is written."""
    ae = runtime / "ae"
    proof = PROOF_CASES["low-soffit"]
    reports = []
    for _ in range(2):
        with private_site(target) as site:
            prepare(site, CASES["low-soffit-setting"], without=("settings.ae",))
            inputs = selectors(site, proof)
            events = run(ae, site, "solve", "--stale", *inputs, expect=1)
            result = events[-1]["result"]
            assert result["outcome"] == "stopped" and result["files"] == [], events[-1]
            reports.append(result["report"])
    assert canonical(reports[0]) == canonical(reports[1]), reports

    reason = (
        "The bridge viaduct has no layout: at station 14, the bridge leaves 3 blocks clear over"
        " street, which needs 4."
    )
    assert reports[0]["summary"] == reason, reports[0]
    (stop,) = reports[0]["stops"]
    assert stop["subject"] == {"element": full(BRIDGE), "member": "path"}, stop
    # The place: the road's blocks on its higher side under the deck. Station 14 is the first of
    # them along the line.
    higher, height = proof.points["road_high_z"][0], proof.points["road_high_y"]
    first, last = VALLEY_ROAD[0], VALLEY_ROAD[-1]
    assert stop["box"] == {"min": [first, height, higher], "max": [last, height, higher]}, stop
    assert proof.points["line"][0][0] + 14 == stop["box"]["min"][0]


def low_soffit_raised(runtime, target):
    """One block higher, the line clears the road at its higher side."""
    proof = PROOF_CASES["low-soffit"]
    line = tuple((x, y + 1, z) for x, y, z in proof.points["line"])
    with solved_case(runtime, target, "low-soffit") as (_, _, summaries, finished):
        assert summaries[BRIDGE] == "5 spans, the longest 11 stations." + CHECKED, summaries
        assert_deck(finished, line)
        assert_founded(finished, line)
        assert_built_road(finished, proof.points, "street", VALLEY_ROAD)
        assert_clear_of_road(finished, line, proof.points, VALLEY_ROAD)
        assert_clearances(finished, line, proof.points, VALLEY_ROAD, center=5, side=4)


def low_soffit_setting(runtime, target):
    """A site that asks for 3 clear blocks over its roads gets the low deck of the proof case,
    which has exactly 4 at the center line and 3 at the higher side."""
    proof = PROOF_CASES["low-soffit"]
    line = proof.points["line"]
    solved = solved_case(runtime, target, "low-soffit-setting", "low-soffit")
    with solved as (_, _, summaries, finished):
        assert summaries[BRIDGE] == "5 spans, the longest 11 stations." + CHECKED, summaries
        assert_deck(finished, line)
        assert_founded(finished, line)
        assert_built_road(finished, proof.points, "street", VALLEY_ROAD)
        assert_clear_of_road(finished, line, proof.points, VALLEY_ROAD)
        assert_clearances(finished, line, proof.points, VALLEY_ROAD, center=4, side=3)


def deleted_bridge(runtime, target):
    """With the bridge deleted from the design, the plan of the road it carried is blocked with one
    error that names the stations, and the Engine refuses to apply it. That is so before anything is
    built, when the block is what keeps the plan's cells out of the world, and after the build, which
    is applied so that the plan also names the bridge whose blocks still stand."""
    ae = runtime / "ae"
    case, proof = CASES["deleted-bridge"], PROOF_CASES["deleted-bridge"]
    with solved_case(runtime, target, "deleted-bridge") as (site, built, summaries, finished):
        assert summaries[BRIDGE] == "9 spans, the longest 10 stations." + CHECKED, summaries
        line = proof.points["line"]
        assert_founded(finished, line)
        assert_built_road(finished, proof.points, "lower", VALLEY_ROAD)
        assert_clear_of_road(finished, line, proof.points, VALLEY_ROAD)
        solutions = saved(site)
        with deleted_design(site, case.deletes.design):
            start = selectors(site, proof)
            # The error refuses no solve, and before the build nothing is pending.
            assert solve(ae, site, start) == {}
            # Nothing is applied yet, so no block of the bridge is on record.
            unbuilt = [one for one in case.deletes.findings if one[0] != "AE5009"]
            written, cells = refused_plan(ae, site, start, unbuilt, finished, line)
            assert written == [("AE4173", "upper")], written
            owners = {cell["owner"]["element"] for cell in cells if cell["kind"] != "confirm"}
            assert owners == {"lower", "upper"}, owners

        build = run(ae, site, "plan", *start)[-1]
        assert build["event"] == "finished", build
        fixture_apply.apply(SimpleNamespace(ae=ae, site=site, inputs=start), build["plan_id"])
        with deleted_design(site, case.deletes.design):
            solve(ae, site, built)
            findings = case.deletes.findings
            written, cells = refused_plan(ae, site, built, findings, finished, line)
            # Beside them the two roads, which stand, say that they have nothing to write.
            wanted = [
                ("AE5009", "viaduct"),
                ("AE5007", "lower"),
                ("AE4173", "upper"),
                ("AE5007", "upper"),
            ]
            assert written == wanted, written
            assert not cells, cells[:8]
        assert saved(site) == solutions


def refused_plan(ae, site, inputs, findings, finished, line):
    """Plan without the bridge: blocked with `findings`, and refused by `ae apply`. Give the code
    and element of each finding, and the plan's cells."""
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished", event
    directory = site / event["path"]
    assert json.loads((directory / "manifest.json").read_bytes())["blocking"], event
    assert told_findings(event["findings"]) == list(findings), event
    (error,) = [one for one in event["findings"] if one["code"] == "AE4173"]
    assert_uncarried(error, finished, line)
    servers = ("--servers", str(site / "servers.json"), "--server", "none")
    refusal = run(ae, site, "apply", event["plan_id"], *servers, expect=1)[-1]
    causes = [one["cause"] for one in refusal["findings"]]
    assert refusal["event"] == "refused" and causes == ["blocking"], refusal
    written = [(one["code"], one["name"]) for one in event["findings"]]
    return written, planned_cells(directory)


def assert_uncarried(finding, finished, line):
    """The finding lists cells of the road's deck where the ground is too far down to hold it, and
    counts the others: all 5 wide of every such station."""
    (first, height, z), (last, _, _) = line
    hanging = set()
    for x in range(first, last + 1):
        ground = height - 1
        while finished.start.state((x, ground, z))["block"] == "minecraft:air":
            ground -= 1
        # A road stands on ground with at most 2 empty cells under its deck.
        if height - ground - 1 > 2:
            hanging |= {(x, height, z + across) for across in range(-2, 3)}
    listed = {tuple(cell) for cell in finding["cells"]}
    assert listed <= hanging, sorted(listed - hanging)
    assert len(listed) + finding["cells_omitted"] == len(hanging), (len(hanging), finding)


# Each has sites of its own, so they can run side by side.
VIADUCT_CHECKS = (
    portal_bents,
    road_below,
    low_soffit_stops,
    low_soffit_raised,
    low_soffit_setting,
    deleted_bridge,
)
