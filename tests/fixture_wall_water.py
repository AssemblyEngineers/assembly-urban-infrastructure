"""Walls that hold water against the real runtime, with a lake that Earthworks digs beside them.

That no water can leave the built world is judged here from its blocks alone: every source has a
source or a full block on each side and under it, but where a river is drawn to the edge of the
capture.
"""

import json
import shutil

import shipped_kits
from fixture_acceptance import STRUCTURE_FILES
from fixture_ae import run
from fixture_apply import apply
from fixture_capture import AIR, HEIGHT, planned_cells, save_capture
from fixture_kits import with_hand_built
from fixture_publication import private_site
from fixture_walls import SHAPES, Cased, assert_stands, built_cells, differences, shaped, wall
from gate_cases import CASES
from gate_engine import Plan, planned_elements
from gate_run import check_plan

WATER = "minecraft:water"
# What the grounds and the walls of these cases hold that does not stop water.
PASSED = {"minecraft:air", "minecraft:oak_leaves", "minecraft:iron_bars"}
# A lake's bed that a wall stands in is lined, and the earthwork's cut at a cell that the wall holds
# does not replace water.
CUTS = "AE5008"


PLAINS = {"water_color": 4159204, "grass_modifier": "none", "colormap": {"x": 128, "y": 128}}


class Wet(Cased):
    """A site whose capture says that it lies in plains, where water stays liquid, as Earthworks
    asks before it digs a water body."""

    def __init__(self, ae, site, capture, box):
        chunks = [
            chunk | {"biomes": {"palette": ["minecraft:plains"], "runs": [0, HEIGHT * 4]}}
            for chunk in capture["chunks"]
        ]
        super().__init__(ae, site, capture | {"chunks": chunks}, box)
        folder = site / ".ae/registry"
        listed = json.loads((folder / (self.inputs[1] + ".json")).read_bytes())
        listed["biomes"] = {"minecraft:plains": PLAINS}
        # The clay that a water body lines its bed and banks with, which no capture here holds.
        listed["blocks"].setdefault("minecraft:clay", listed["blocks"]["minecraft:stone"])
        self.inputs = (self.inputs[0], save_capture(folder, listed), *self.inputs[2:])


def water_body(name, points, level, depth):
    corners = ", ".join(f"[{x}, 0, {z}]" for x, z in points)
    return (
        f"water_body {name} {{\n  shape = lake\n  points = [{corners}]\n"
        f"  level = {level}\n  depth = {depth}\n}}\n"
    )


def grade(box, fits):
    low, high = (", ".join(map(str, corner)) for corner in box)
    return (
        "earthwork grade {\n"
        f"  areas = [{{ box = {{ min = [{low}] max = [{high}] }} }}]\n"
        "  cut_slope = 1\n  fill_slope = 1\n  replant = none\n"
        f"  fits = [{', '.join(fits)}]\n}}\n"
    )


def solid(block):
    return block not in PASSED | {WATER}


def assert_holds(now, open_edge=()):
    """No source has an open side or nothing under it. `open_edge` gives the columns in which a
    river leaves the capture."""
    leaks = []
    for (x, y, z), content in now.items():
        if content["block"] != WATER or (x, z) in open_edge:
            continue
        for at in ((x - 1, y, z), (x + 1, y, z), (x, y, z - 1), (x, y, z + 1), (x, y - 1, z)):
            held = now.get(at, {"block": "minecraft:air"})["block"]
            if held != WATER and not solid(held):
                leaks.append(((x, y, z), at, held))
    assert not leaks, sorted(leaks)[:8]


def founded(cells):
    """The lowest run of cells of each column that reaches into the ground, which leaves out the
    coping that reaches past the wall in the air."""
    columns = {}
    for x, y, z in cells:
        columns.setdefault((x, z), set()).add(y)
    kept = {}
    for (x, z), heights in columns.items():
        y = min(heights)
        while y in heights and min(heights) <= 0:
            kept[x, y, z] = cells[x, y, z]
            y += 1
    return kept


def water_of(now):
    return {at for at, content in now.items() if content["block"] == WATER}


def touching(lake, placed):
    """The columns of the wall that a source of the lake shares a side with."""
    wall_cells = set(built_cells(placed))
    columns = set()
    for x, y, z in lake:
        for side_x, side_z in ((x - 1, z), (x + 1, z), (x, z - 1), (x, z + 1)):
            if (side_x, y, side_z) in wall_cells:
                columns.add((side_x, side_z))
    return columns


CONCRETE = 'kit = "kits/modern_concrete.aekit"'
# A quay as a site may write one for itself, with a footing past its face.
FOOTED_QUAY = """wall_type footed_quay {
  part = wall
  thick = 3
  coping = coping
  coping_out = 1
  footing = footing
  footing_deep = 2
  faces = back
  holds = water
}
"""


def quay_and_lake(runtime, target, outline, type_name="std_quay"):
    """A quay along z 16 from x 8 to 28 and a lake in front of it, solved in one stale run, built
    and solved again to the same answer. Gives the summaries, the built world and the plan."""
    capture, box = shaped((3, 3), lambda _x, _z: 0)
    with private_site(target) as site:
        (site / "data/kits").mkdir(parents=True, exist_ok=True)
        shutil.copyfile(
            shipped_kits.KITS / "modern_concrete.aekit", site / "data/kits/modern_concrete.aekit"
        )
        case = Wet(runtime / "ae", site, capture, box)
        case.write("types.ae", FOOTED_QUAY, ())
        quay = wall("quay", [(8, 0, 16), (28, 0, 16)], f"type = {type_name}", CONCRETE)
        case.write("walls.ae", quay, ("quay",))
        case.write(
            "grade.ae",
            grade(((2, -8, 8), (40, 8, 36)), ("quay", "pond")) + water_body("pond", outline, 0, 3),
            ("grade",),
            "solved",
        )
        summaries = case.solve()
        assert list(summaries) == ["quay", "grade"], summaries
        assert " It holds water up to Y 0." in summaries["quay"], summaries
        assert "sealed_face, ends_tied" in summaries["quay"], summaries
        placed = case.plan(CUTS)
        case.solve()
        assert case.plan(CUTS) == {}
        now = case.now()
        assert_holds(now)
        return summaries, now, placed


def a_lake_edged_by_a_quay(runtime, target):
    """A quay of the shipped kit of concrete and a lake that runs past both of its ends. The quay is
    the lake's bank along its length."""
    _, now, placed = quay_and_lake(runtime, target, [(5, 17), (31, 17), (31, 28), (5, 28)])
    lake = water_of(now)
    # Water stands against the face along the lake, at the level and as deep as it is dug.
    assert {(x, 16) for x in range(8, 29)} <= touching(lake, placed), sorted(touching(lake, placed))
    assert {y for x, y, z in lake if (x, z) == (18, 20)} == {-2, -1, 0}, sorted(lake)[:8]


def a_lake_that_ends_inside_the_quays_length(runtime, target):
    """A lake shorter than the quay, which stops well inside both of its ends. The shipped quay has
    nothing past its face, so the ground beside the lake is its bank there."""
    _, now, placed = quay_and_lake(runtime, target, [(13, 17), (23, 17), (23, 28), (13, 28)])
    lake = water_of(now)
    columns = {x for x, _, _ in lake}
    assert min(columns) > 8 and max(columns) < 28, sorted(columns)
    assert {(x, 16) for x in range(14, 23)} <= touching(lake, placed), sorted(touching(lake, placed))


def a_quay_with_a_front_footing_and_its_lake(runtime, target):
    """A quay of a type that the site writes, with a footing past its face. The formation holds that
    ground at the top of the footing, so a lake that runs past both ends reaches the face over it."""
    outline = [(5, 17), (31, 17), (31, 28), (5, 28)]
    _, now, placed = quay_and_lake(runtime, target, outline, "footed_quay")
    lake = water_of(now)
    assert {(x, 16) for x in range(8, 29)} <= touching(lake, placed), sorted(touching(lake, placed))
    # Water lies over the toe, in the column in front of the face.
    assert {(x, 0, 17) for x in range(8, 29)} <= lake, sorted(lake)[:8]


def valley(x, z):
    """A valley 13 wide that runs along x between sides that rise one for one, closed at x 41."""
    return min(8, max(abs(z - 24) - 6, x - 41, 0))


DAM = [(30, 5, 14), (30, 5, 34)]
# The reservoir, from the columns behind the dam's footing to where the valley ends.
RESERVOIR = [(34, 14), (45, 14), (45, 34), (34, 34)]


def reservoir(case, path, *members):
    case.write("walls.ae", wall("dam", path, "type = std_dam", *members), ("dam",))
    case.write(
        "grade.ae",
        grade(((24, -10, 6), (54, 14, 42)), ("dam", "pond"))
        + water_body("pond", RESERVOIR, 5, 6),
        ("grade",),
        "solved",
    )


def a_dam_across_a_valley(runtime, target):
    """A dam with a reservoir behind it, to the block under its coping. Both solve in one stale run,
    are built and solve again to the same answer, and the reservoir stays in."""
    capture, box = shaped((4, 3), valley)
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, box)
        reservoir(case, DAM)
        summaries = case.solve()
        assert " It holds water up to Y 5." in summaries["dam"], summaries
        placed = case.plan(CUTS)
        case.solve()
        assert case.plan(CUTS) == {}
        now = case.now()
        assert_holds(now)
        lake = water_of(now)
        assert {(33, z) for z in range(17, 32)} <= touching(lake, placed), sorted(
            touching(lake, placed)
        )
        assert max(y for _, y, _ in lake) == 5 and min(y for _, y, _ in lake) == 0, sorted(lake)[:8]
        # Nothing but the dam and the lake's lining is written downstream of the dam.
        assert not [at for at in lake if at[0] < 30]


def a_dam_one_block_short_of_the_side(runtime, target):
    """A dam that ends a block before the valley side reaches its level stops and names the end,
    the first open cell, how many are open and the level that would tie it."""
    capture, box = shaped((4, 3), valley)
    for end, path, first in (
        ("end", [(30, 5, 14), (30, 5, 33)], "[30, 5, 34]"),
        ("start", [(30, 5, 15), (30, 5, 34)], "[30, 5, 14]"),
    ):
        with private_site(target) as site:
            case = Wet(runtime / "ae", site, capture, box)
            case.write("walls.ae", wall("dam", path, "type = std_dam"), ("dam",))
            reason = case.stopped()
            wanted = (
                f"The {end} of the wall dam is open: {first} past it holds minecraft:air, the first"
                " of 4 open cells up to Y 5. Take the line on, or write water_level = 4."
            )
            assert reason == wanted, reason


SLANT_AND_CURVE = {
    "slant": (
        [(8, 0, 14), (28, 0, 24)],
        (),
        [(4, 15), (7, 15), (8, 14), (28, 24), (29, 26), (32, 27), (32, 40), (4, 40)],
    ),
    "curve": (
        [(8, 0, 12), (24, 0, 12), (24, 0, 30)],
        ("radius = [6]",),
        [(5, 13), (8, 12), (18, 12), (22, 14), (24, 18), (24, 30), (23, 33), (5, 33)],
    ),
}


def applied(case, *allowed):
    """Plans with no finding but those of `allowed` and that an element writes nothing, applies the
    plan against the scripted mod, so that the site has the receipt that says who wrote each block,
    and takes what was planned into the capture."""
    event = run(case.ae, case.site, "plan", *case.inputs)[-1]
    assert event["event"] == "finished", event
    assert {found["code"] for found in event["findings"]} <= {"AE5007", *allowed}, event
    cells = planned_cells(case.site / event["path"])
    placed = {tuple(cell["at"]): cell.get("to", AIR) for cell in cells}
    if placed:
        apply(case, event["plan_id"])
        case.inputs = taken_after(case.site, with_hand_built(case.site, case.inputs, placed))
    return placed


def taken_after(site, inputs):
    """The inputs with a capture taken after the applies, as a real one is. The Engine tells what a
    cell first held only from such a capture."""
    folder = site / ".ae/snapshots"
    capture = json.loads((folder / (inputs[3] + ".json")).read_bytes())
    # The scripted mod ends every apply at tick 1728003.
    return (*inputs[:3], save_capture(folder, capture | {"tick": 1728004}))


def a_lake_drawn_over_a_quay_and_past_its_ends(runtime, target):
    """A lake whose outline runs over all three rows of a quay and past both ends, so that the water
    the earthwork brings could get behind the quay. When the site is solved again after the apply,
    neither end counts as open, since an element that follows the quay wrote what is there."""
    capture, box = shaped((3, 3), lambda _x, _z: 0)
    with private_site(target) as site:
        (site / "data/kits").mkdir(parents=True, exist_ok=True)
        shutil.copyfile(
            shipped_kits.KITS / "modern_concrete.aekit", site / "data/kits/modern_concrete.aekit"
        )
        case = Wet(runtime / "ae", site, capture, box)
        quay = wall("quay", [(8, 0, 16), (28, 0, 16)], "type = std_quay", CONCRETE)
        case.write("walls.ae", quay, ("quay",))
        outline = [(7, 14), (29, 14), (29, 28), (7, 28)]
        case.write(
            "grade.ae",
            grade(((2, -8, 8), (40, 8, 36)), ("quay", "pond")) + water_body("pond", outline, 0, 3),
            ("grade",),
            "solved",
        )
        case.solve()
        applied(case, CUTS)
        case.solve()
        assert applied(case, CUTS) == {}
        now = case.now()
        assert_holds(now)
        lake = water_of(now)
        assert {(x, 0, z) for x in (7, 29) for z in (14, 15, 16)} <= lake, sorted(lake)[:8]


def quays_on_a_slant_and_a_curve(runtime, target):
    """A quay on a slant and one round a bend each have a lake that stays in. Each lake's edge is
    drawn along the quay's line: the columns under the quay's top stand to the water level, so the
    lake leaves them out and reaches the face."""
    capture, box = shaped((3, 3), lambda _x, _z: 0)
    for shape, (path, members, outline) in SLANT_AND_CURVE.items():
        with private_site(target) as site:
            case = Wet(runtime / "ae", site, capture, box)
            case.write("walls.ae", wall("quay", path, "type = std_quay", *members), ("quay",))
            case.write(
                "grade.ae",
                grade(((2, -8, 4), (45, 8, 45)), ("quay", "pond"))
                + water_body("pond", outline, 0, 2),
                ("grade",),
                "solved",
            )
            case.solve()
            placed = case.plan(CUTS)
            case.solve()
            assert case.plan(CUTS) == {}, shape
            now = case.now()
            assert_holds(now)
            assert len(touching(water_of(now), placed)) >= 12, (
                shape,
                sorted(touching(water_of(now), placed)),
            )


def quays_that_move_and_go(runtime, target):
    """A quay with no lake on a straight line, a slant, a curve, a climb and a climb around a curve
    is built, moved, moved back and then taken out of the design. A move leaves nothing of the old
    one, moving back gives the first world again, and a design without the quay plans nothing and
    leaves it standing."""
    capture, box = shaped((3, 3), lambda _x, _z: 0)
    climbing = ([(6, 0, 10), (22, 2, 10), (22, 4, 28)], ("radius = [6]", "top = line"))
    for shape, (path, members) in (SHAPES | {"climbing curve": climbing}).items():
        moved = [(x, y, z + 6) for x, y, z in path]
        with private_site(target) as site:
            case = Cased(runtime / "ae", site, capture, box)
            quay = wall("quay", path, "type = std_quay", *members)
            case.write("walls.ae", quay, ("quay",))
            _, placed = case.build()
            assert_stands(case.now(), founded(built_cells(placed)))
            first = case.now()

            case.write("walls.ae", wall("quay", moved, "type = std_quay", *members), ("quay",))
            case.build()
            there = case.now()
            stands = {at: c["block"] for at, c in there.items() if c != case.start[at]}
            assert_stands(there, founded(built_cells(stands)))
            assert {z for _, _, z in stands} != {z for _, _, z in built_cells(placed)}, shape

            case.write("walls.ae", quay, ("quay",))
            case.build()
            assert case.now() == first, (shape, differences(case.now(), first))

            (site / "walls.ae").unlink()
            for file in (site / "data").glob("*/quay.*"):
                file.unlink()
            for folder in (site / "data/stores").glob("*/quay"):
                shutil.rmtree(folder)
            assert case.plan() == {}, shape
            assert case.now() == first, shape


def a_kit_that_leaks(runtime, target):
    """A kit whose wall part is a wall block stops the solve, which names the part and the
    block."""
    capture, box = shaped((3, 3), lambda _x, _z: 0)
    with private_site(target) as site:
        (site / "data/kits").mkdir(parents=True, exist_ok=True)
        kit = (shipped_kits.KITS / "plain_stone.aekit").read_text()
        full = 'wall = "minecraft:stone_bricks"'
        assert full in kit
        (site / "data/kits/plain_stone.aekit").write_text(
            kit.replace(full, 'wall = "minecraft:stone_brick_wall"')
        )
        case = Wet(runtime / "ae", site, capture, box)
        case.write(
            "walls.ae",
            wall(
                "quay",
                [(8, 0, 16), (28, 0, 16)],
                "type = std_quay",
                'kit = "kits/plain_stone.aekit"',
            ),
            ("quay",),
        )
        reason = case.stopped()
        assert reason.startswith("The wall quay cannot hold water: ["), reason
        assert "has minecraft:stone_brick_wall, part wall of kit plain_stone" in reason, reason


def a_rollback_gives_the_water_back(runtime, target):
    """A dam parts a river. Its plan takes the water of its own cells and no other, the report
    counts it, and writing back what each cell held before, as a rollback does, gives the river
    back."""

    def river(land):
        land.water((2, 61), (22, 26), 0, lambda _x, _z: -2)

    capture, box = shaped((4, 3), valley, river)
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, box)
        case.write("walls.ae", wall("dam", DAM, "type = std_dam"), ("dam",))
        case.solve()
        event = run(case.ae, site, "plan", *case.inputs)[-1]
        assert event["event"] == "finished", event
        plan = site / event["path"]
        cells = planned_cells(plan)
        placed = {tuple(cell["at"]): cell.get("to", AIR) for cell in cells}
        replaced = {tuple(cell["at"]): cell["from"] for cell in cells}
        wet = {at for at, content in replaced.items() if content["block"] == WATER}
        assert wet and all(solid(placed[at]["block"]) for at in wet), sorted(wet)[:8]
        report = json.loads((plan / "reports/urban_infrastructure.wall.json").read_bytes())
        assert report["dam"]["water_replaced"] == len(wet), (report, len(wet))

        case.inputs = with_hand_built(site, case.inputs, placed)
        built = case.now()
        # No water changes but where the dam stands.
        assert water_of(built) == water_of(case.start) - wet
        case.inputs = with_hand_built(site, case.inputs, replaced)
        assert case.now() == case.start, differences(case.now(), case.start)


def the_gate_case_of_a_dammed_valley(runtime, target):
    """The gate case `dammed-valley`, planned: it stays in its box, and the cells that lose their
    water and those that come to hold it are the ones it names."""
    gate = CASES["dammed-valley"]
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, gate.world(), ((0, -64, 0), (63, 31, 47)))
        for design in gate.designs:
            shutil.copyfile(design, site / design.name)
        case.designs = {"dam": ("dam.ae", STRUCTURE_FILES), "grade": ("pond.ae", "solved")}
        case.solve()
        before = water_of(case.now())
        event = run(case.ae, site, "plan", *case.inputs)[-1]
        assert event["event"] == "finished", event
        plan = site / event["path"]
        manifest = json.loads((plan / "manifest.json").read_bytes())
        elements = planned_elements(site, manifest)
        # What the gate run refuses before it applies: a cell outside the box, or an element with
        # no cell of its own.
        check_plan(gate, Plan(event["plan_id"], planned_cells(plan), {}, elements))
        case.plan(CUTS)
        after = water_of(case.now())
        for found, named in (
            (before - after, gate.water_displaced),
            (after - before, gate.water_filled),
        ):
            assert found == set(named), (sorted(found - set(named)), sorted(set(named) - found))
        assert_holds(case.now())


def a_barrier_over_tall_grass_can_extend_into_flowing_water(runtime, target):
    """The upper half of the grass was cleared, but the wall has no spillway to close."""

    def plants(land):
        for y, half in ((1, "lower"), (2, "upper")):
            plant = {"block": "minecraft:tall_grass", "properties": {"half": half}}
            land.fill((16, 16), (y, y), (16, 16), plant)
        land.fill((16, 16), (1, 1), (24, 24), {"block": WATER, "properties": {"level": "3"}})

    capture, box = shaped((3, 3), lambda x, z: 0, plants)
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, box)
        for end in (20, 27):
            path = [(16, 0, 10), (16, 0, end)]
            fence = wall("fence", path, "type = std_barrier", "top = line")
            case.write("walls.ae", fence, ("fence",))
            case.solve()
            applied(case, CUTS)
            assert case.now()[16, 2, 16] == AIR
        assert case.now()[16, 1, 24]["block"] != WATER


WALL_WATER_CHECKS = (
    a_barrier_over_tall_grass_can_extend_into_flowing_water,
    a_lake_edged_by_a_quay,
    a_lake_that_ends_inside_the_quays_length,
    a_lake_drawn_over_a_quay_and_past_its_ends,
    a_quay_with_a_front_footing_and_its_lake,
    a_dam_across_a_valley,
    a_dam_one_block_short_of_the_side,
    quays_on_a_slant_and_a_curve,
    quays_that_move_and_go,
    a_kit_that_leaks,
    a_rollback_gives_the_water_back,
    the_gate_case_of_a_dammed_valley,
)
