"""Every kind on one site, on the ground of the proof case `everything-together`.

The designs are the files of `tests/proof/everything`, one for each kind. One `ae solve --stale`
solves them, and their plan is built into the capture and solved and planned once more. What the
kinds have to leave each other is read from the built blocks, not from the solvers' words.
"""

import json
import re

from fixture_acceptance import solved_payload
from fixture_ae import run, solve_stale
from fixture_capture import planned_cells, save_capture
from fixture_publication import private_site
from fixture_road import formation_rows
from fixture_runtime import ROOT
from fixture_viaduct import ROAD_BLOCKS, Finished, build, plan, saved, selectors, solve
from fixture_wall_water import PLAINS
from fixture_world import assembly, add_design, state
from gate_engine import declared_elements
from proof.catalog import CASES

PROOF = CASES["everything-together"]
DESIGNS = ROOT / "tests/proof/everything"
ROADS, EARTHWORK = ("approach", "street"), "grade"
# A block of a design file, and the names that its `carries`, `crosses` and `fits` read.
ELEMENT = re.compile(r"^(\w+) (\w+) \{\n(.*?)^\}", re.MULTILINE | re.DOTALL)
READS = re.compile(r"^  (?:carries|crosses|fits) = (\[[^\]]*\]|\w+)", re.MULTILINE)

# The road, 9 wide, from the first x of the lines in road.ae to the last, and the blocks over it
# that stay free in the open and in the tunnel.
LINE_Y, LINE_Z = PROOF.points["road"][0][1:]
ROAD_LINE = re.compile(r"^  line = \[\[(\d+), .*\[(\d+), \d+, \d+\]\]$", re.MULTILINE)
ENDS = [int(x) for line in ROAD_LINE.findall((DESIGNS / "road.ae").read_text()) for x in line]
ROAD_X = range(min(ENDS), max(ENDS) + 1)
ROAD_Z = range(LINE_Z - 4, LINE_Z + 5)
TUNNEL_X = range(PROOF.points["tunnel"][0][0], PROOF.points["tunnel"][1][0] + 1)
CLEAR_OVER_ROAD, CLEAR_IN_TUNNEL = 4, 7
# How many lamps each element stands, and what under them: a structure, or else the ground.
LAMPS = {"deck_lamps": (8, "crossing"), "street_lamps": (4, None)}
# The sewer under the road, as conduit.ae gives its path, and the hatches over its two shafts.
SEWER_X, SEWER_FLOOR, SEWER_Z = 110, -8, (14, 50)
HATCH = "minecraft:spruce_trapdoor"
# The bank that the earthwork raises between the wall's returns, up to the wall's top.
BANK = {(x, 16, z) for x in range(38, 63) for z in range(21, 24)}
# From the bank to the front of the wall no trench is left at that height.
BEHIND_THE_WALL = [(x, 16, z) for x in range(38, 63) for z in range(21, 27)]
AIR, WATER = "minecraft:air", "minecraft:water"
# The stream in its culvert under the road, as the terrain and culvert.ae give it.
STREAM_X, STREAM_Z, STREAM_FLOOR = range(22, 25), range(26, 39), -4
# The top water of each reach of the canal and of the lock's chamber, and where the gates and the
# weir's sill stand between them, as water.ae, lock.ae and weir.ae give them.
HEAD, MIDDLE, TAIL = 4, 1, -2
REACHES = ((HEAD, range(31, 38)), (MIDDLE, range(39, 47)), (MIDDLE, range(48, 56)),
           (TAIL, range(57, 67)))
CANAL_Z, GATES_X, SILL_X = range(47, 50), (38, 47), 56


def prepare(site):
    """Put the designs of the site in place of those of the fixture, and give the plan's inputs."""
    for design in assembly(site).glob("*.ae"):
        if design.is_file():
            design.unlink()
    for design in DESIGNS.glob("*.ae"):
        add_design(site, design)
    return in_plains(site, selectors(site, PROOF))


def in_plains(site, inputs):
    """The inputs with a capture that says it lies in plains, where water stays liquid, as
    Earthworks asks before it digs a water body."""
    registries, snapshots = state(site) / "registry", state(site) / "snapshots"
    listed = json.loads((registries / (inputs[1] + ".json")).read_bytes())
    capture = json.loads((snapshots / (inputs[3] + ".json")).read_bytes())
    listed["biomes"] = {"minecraft:plains": PLAINS}
    # The clay that a water body lines its bed and banks with, which this capture does not hold.
    listed["blocks"].setdefault("minecraft:clay", listed["blocks"]["minecraft:stone"])
    for chunk in capture["chunks"]:
        chunk["biomes"] = {"palette": ["minecraft:plains"], "runs": [0, capture["height"] * 4]}
    return (
        "--registry",
        save_capture(registries, listed),
        "--snapshot",
        save_capture(snapshots, capture),
    )


def read_by_each(site):
    """The elements that each element of the site reads, by its name. A water body is left out: it
    is declared and never solved, and owns no cell."""
    declared = {name for _, name in declared_elements(site)}
    text = "".join(design.read_text() for design in sorted(DESIGNS.glob("*.ae")))
    bodies = {
        name: body
        for kind, name, body in ELEMENT.findall(text)
        if name in declared and kind != "water_body"
    }
    return {
        name: {read for found in READS.findall(body) for read in re.findall(r"\w+", found)}
        & set(bodies)
        for name, body in bodies.items()
    }


def assert_built_after_what_it_reads(order, reads):
    assert sorted(order) == sorted(reads), (order, sorted(reads))
    early = [
        (name, read)
        for name, read_names in reads.items()
        for read in read_names
        if order.index(read) > order.index(name)
    ]
    assert not early, (early, order)
    # An element left out of `fits` would be a built block that the earthwork does not know.
    assert reads[EARTHWORK] == set(reads) - {EARTHWORK}, reads[EARTHWORK]


def solve_again_what_the_build_changed(ae, site, inputs):
    """The build leaves elements stale and nothing else pending, on this site every one that is
    solved. Solve them."""
    event = run(ae, site, "plan", *inputs, expect=1)[-1]
    assert event["event"] == "refused" and event["reason"] == "needs_solve", event
    causes = {(finding["code"], finding["cause"]) for finding in event["findings"]}
    assert causes <= {("AE3005", "stale"), ("AE3003", "dependency")}, event["findings"]
    pending = {finding["name"] for finding in event["findings"]}
    assert set(solve(ae, site, inputs)) == pending, pending


def assert_plan_writes_nothing(ae, site, inputs):
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished", event
    for finding in event["findings"]:
        # The earthwork leaves the bridge's abutments, which stand now, where its own blocks would
        # go. The finding names no cell, so this takes any AE5008 of the earthwork.
        left = (finding["code"], finding.get("name")) == ("AE5008", EARTHWORK)
        assert finding["code"] == "AE5007" or left, event["findings"]
    cells = planned_cells(site / event["path"])
    assert not cells, cells[:8]


def assert_free(finished, columns, high):
    """The road is unbroken and nothing stands in the `high` cells over it."""
    for x in columns:
        for z in ROAD_Z:
            assert finished.block((x, LINE_Y, z)) in ROAD_BLOCKS, ("no road", x, z)
            for y in range(LINE_Y + 1, LINE_Y + high + 1):
                assert finished.block((x, y, z)) == AIR, ((x, y, z), finished.block((x, y, z)))


def assert_formations_clear(finished, site, elements):
    """What a formation asks to have cleared holds no block, but for the element's own and the
    road's deck."""
    for name in elements:
        own = finished.of(name).union(*(finished.of(road) for road in ROADS))
        for x, z, top, clear, _ in formation_rows(solved_payload(site, name, "formation")):
            for at in ((x, y, z) for y in range(top + 1, top + clear + 1)):
                assert at in own or finished.block(at) == AIR, (name, at, finished.block(at))


def joined(cells):
    """The cells in groups that hold together by their faces."""
    left, groups = set(cells), []
    while left:
        todo = [left.pop()]
        group = set(todo)
        while todo:
            x, y, z = todo.pop()
            for at in ((x + 1, y, z), (x - 1, y, z), (x, y + 1, z),
                       (x, y - 1, z), (x, y, z + 1), (x, y, z - 1)):
                if at in left:
                    left.remove(at)
                    group.add(at)
                    todo.append(at)
        groups.append(group)
    return groups


def assert_lamps_stand(finished):
    for name, (count, under) in LAMPS.items():
        lamps = joined(finished.of(name))
        assert len(lamps) == count, (name, len(lamps))
        for lamp in lamps:
            foot = min(lamp, key=lambda at: at[1])
            below = (foot[0], foot[1] - 1, foot[2])
            assert finished.block(below) != AIR, (name, foot)
            assert under is None or below in finished.of(under), (name, foot)


def assert_way_under_the_road(finished):
    """A person climbs down a shaft of the sewer, walks under the road and climbs up the other. Only
    air and the ladders are on the way, and only the sewer's own blocks lie against it."""
    ends = [(SEWER_X, SEWER_FLOOR + 1, z) for z in SEWER_Z]
    found, waiting = {ends[0]}, [ends[0]]
    while waiting:
        x, y, z = waiting.pop()
        for at in ((x + 1, y, z), (x - 1, y, z), (x, y + 1, z), (x, y - 1, z), (x, y, z + 1),
                   (x, y, z - 1)):
            if at not in found and finished.block(at) in (AIR, "minecraft:ladder"):
                assert at[1] < LINE_Y, ("open to the sky", at)
                found.add(at)
                waiting.append(at)
    assert ends[1] in found, ("no way through", len(found))
    faces = {(x + dx, y + dy, z + dz) for x, y, z in found
             for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1))}
    bare = sorted(faces - found - finished.of("sewer"))
    assert not bare, ("not the sewer's", bare[:8])
    for z in SEWER_Z:
        hatches = [at for at in finished.of("sewer") if at[2] == z and finished.block(at) == HATCH]
        assert len(hatches) == 1, (z, hatches)
        x, top, _ = hatches[0]
        rungs = [(x, y, z) for y in range(SEWER_FLOOR + 1, top)]
        assert all(finished.block(at) == "minecraft:ladder" for at in rungs), (z, rungs)
    # The road's own blocks lie over the passage where the two cross.
    assert all(finished.block((SEWER_X, LINE_Y, z)) in ROAD_BLOCKS for z in ROAD_Z)


def assert_stream_passes(finished):
    """The stream runs between the culvert's floor and roof with air over it, and the earthwork
    carries the road over the roof."""
    culvert, fill = finished.of("brook"), finished.of(EARTHWORK)
    for x in STREAM_X:
        # Nothing dams it on either side of the culvert.
        for z in range(64):
            assert finished.block((x, STREAM_FLOOR + 2, z)) == WATER, (x, z)
        for z in STREAM_Z:
            column = [finished.block((x, y, z)) for y in range(STREAM_FLOOR + 1, 0)]
            assert column == [WATER, WATER, AIR], ((x, z), column)
            assert {(x, STREAM_FLOOR, z), (x, 0, z)} <= culvert, (x, z)
        for z in ROAD_Z:
            assert all((x, y, z) in fill for y in range(1, LINE_Y)), ("no ground", x, z)


def assert_canal_holds(finished):
    """Each reach and the closed lock hold water at their levels, the gates are shut and the weir
    stands at the fall, with no water of its own."""
    for level, columns in REACHES:
        for x in columns:
            for z in CANAL_Z:
                column = [finished.block((x, y, z)) for y in (level - 1, level, level + 1)]
                assert column == [WATER, WATER, AIR], ((x, z), column)
    lock, weir = finished.of("step"), finished.of("spill")
    for z in CANAL_Z:
        for x in GATES_X:
            for at in ((x, y, z) for y in range(MIDDLE, HEAD + 1)):
                assert at in lock and finished.block(at) not in (AIR, WATER), ("open", at)
        # The sill is one block under the middle reach's top water, which runs over it.
        sill, over = (SILL_X, MIDDLE - 1, z), (SILL_X, MIDDLE, z)
        assert sill in weir and finished.block(sill) not in (AIR, WATER), sill
        assert finished.block(over) == AIR, (over, finished.block(over))
    assert not [at for at in weir if finished.block(at) == WATER], "the weir writes water"


def everything_on_one_site(runtime, target):
    ae = runtime / "ae"
    with private_site(target) as site, private_site(target) as again:
        inputs = prepare(site)
        reads = read_by_each(site)
        summaries = solve(ae, site, inputs)
        assert_built_after_what_it_reads(list(summaries), reads)

        # The same start gives the same solved files and stores.
        solve(ae, again, prepare(again))
        first, second = saved(site), saved(again)
        assert sorted(first) == sorted(second), sorted(set(first) ^ set(second))
        differing = [file for file in first if first[file] != second[file]]
        assert not differing, differing
        assert not solve_stale(ae, site, inputs), "accepted answers are stale before the build"

        # `plan` holds the plan to no finding at all.
        _, _, cells = plan(ae, site, inputs)
        owners = {cell["owner"]["element"] for cell in cells if cell["owner"]}
        assert owners == set(reads), sorted(set(reads) ^ owners)

        built = build(site, inputs, PROOF, cells)
        solve_again_what_the_build_changed(ae, site, built)
        assert_plan_writes_nothing(ae, site, built)

        finished = Finished(PROOF.world(), cells)
        assert_free(finished, ROAD_X, CLEAR_OVER_ROAD)
        assert_free(finished, TUNNEL_X, CLEAR_IN_TUNNEL)
        assert_formations_clear(finished, site, sorted(set(reads) - {EARTHWORK}))
        assert_lamps_stand(finished)
        assert_way_under_the_road(finished)
        assert_stream_passes(finished)
        assert_canal_holds(finished)
        assert BANK <= finished.of(EARTHWORK), sorted(BANK - finished.of(EARTHWORK))[:8]
        trench = [at for at in BEHIND_THE_WALL if finished.block(at) == AIR]
        assert not trench, trench[:8]
    print("solved, planned and built every kind on one site")


EVERYTHING_CHECKS = (everything_on_one_site,)
