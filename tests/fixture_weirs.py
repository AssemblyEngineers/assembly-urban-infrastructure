"""Weirs and a dam's spillway against the real runtime, with water that the game's rules then run.

Where water can get is judged here from the built blocks alone, not by the extension's own check:
the water of the world is flooded a little more freely than the game floods it, and every cell that
comes to hold water has to lie in the walled drop.
"""

from collections import deque
import json
import shutil

from fixture_acceptance import STRUCTURE_FILES
from fixture_ae import run
from fixture_apply import apply, rollback
from fixture_capture import AIR, planned_cells
from fixture_kits import with_hand_built
from fixture_publication import private_site
from fixture_tunnels import block
from fixture_wall_gate import answers, solve_by_name
from fixture_wall_water import CUTS, WATER, Wet, applied, grade, water_body, water_of
from fixture_walls import differences, shaped
from gate_cases import CASES
from gate_engine import Plan, planned_elements
from gate_run import check_plan

SOURCE = {"block": WATER, "properties": {"level": "0"}}


def sides(at):
    x, y, z = at
    return (x - 1, y, z), (x + 1, y, z), (x, y, z - 1), (x, y, z + 1)


def flooded(now, box):
    """The cells that come to hold water in the box once the water of `now` has run, each with its
    water level."""
    (low_x, low_y, low_z), (high_x, high_y, high_z) = box

    def inside(at):
        x, y, z = at
        return low_x <= x <= high_x and low_y <= y <= high_y and low_z <= z <= high_z

    def solid(at):
        return now.get(at, AIR)["block"] not in ("minecraft:air", WATER)

    levels = {at: 0 for at, content in now.items() if content == SOURCE and inside(at)}
    queue = deque(levels)
    while queue:
        at = queue.popleft()
        level = levels[at]
        below = (at[0], at[1] - 1, at[2])
        if inside(below) and not solid(below) and below not in levels:
            levels[below] = 8
            queue.append(below)
            if level:
                continue
        if level and not solid(below):
            continue
        onward = 1 if level in (0, 8) else level + 1
        if onward > 7:
            continue
        for side in sides(at):
            if not inside(side) or solid(side) or levels.get(side) == 0:
                continue
            under = (side[0], side[1] - 1, side[2])
            sources = sum(levels.get(other) == 0 for other in sides(side))
            if sources >= 2 and (solid(under) or levels.get(under) == 0):
                levels[side] = 0
                queue.append(side)
            elif levels.get(side) is None or levels[side] != 8 and levels[side] > onward:
                levels[side] = onward
                queue.append(side)
    return {at: level for at, level in levels.items() if now.get(at, AIR)["block"] != WATER}


def outside(cells, box):
    low, high = box
    return sorted(at for at in cells if not all(low[a] <= at[a] <= high[a] for a in range(3)))


def planned_gate(runtime, site, name, designs):
    """The gate case of that name, solved over its own world and planned: it stays in its box and
    every element it names writes. Gives the site and what each element's solve says."""
    gate = CASES[name]
    for design in gate.designs:
        shutil.copyfile(design, site / design.name)
    case = Wet(runtime / "ae", site, gate.world(), ((0, -64, 0), gate.box[1]))
    for design in gate.designs:
        shutil.copyfile(design, site / design.name)
    case.designs = designs
    summaries = case.solve()
    event = run(case.ae, site, "plan", *case.inputs)[-1]
    assert event["event"] == "finished", event
    plan = site / event["path"]
    manifest = json.loads((plan / "manifest.json").read_bytes())
    elements = planned_elements(site, manifest)
    check_plan(gate, Plan(event["plan_id"], planned_cells(plan), {}, elements))
    return case, summaries


def runs_where_the_case_says(case, name):
    """Plans the case into its world, solves it again to no change, and floods it: the water runs,
    and only inside the case's box."""
    gate = CASES[name]
    before = water_of(case.now())
    placed = case.plan(CUTS)
    case.solve()
    assert case.plan(CUTS) == {}, name
    now = case.now()
    box = (gate.box[0], gate.box[1])
    ran = flooded(now, box)
    assert ran, "no water fell"
    assert not outside(ran, gate.water_within), (name, outside(ran, gate.water_within)[:8])
    return before, placed, now, ran


def the_gate_case_of_a_weir(runtime, target):
    """The gate case `weir`, planned: two channels and a weir between them, whose water falls
    between its walls and nowhere else."""
    with private_site(target) as site:
        case, summaries = planned_gate(
            runtime,
            site,
            "weir",
            {"spill": ("weir.ae", STRUCTURE_FILES), "grade": ("ground.ae", "solved")},
        )
        assert "down to Y -6 (water_body tail_water)" in summaries["spill"], summaries
        _, _, _, ran = runs_where_the_case_says(case, "weir")
        # The fall reaches the lower water.
        assert (49, -5, 32) in ran, sorted(ran)[:8]


def the_gate_case_of_a_canal(runtime, target):
    """The gate case `canal`, planned: a lock and a weir on one canal, solved with its earthwork in
    one run. The weir's water falls between its walls. Solved again by name, all three answer byte
    for byte as before.

    The earthwork goes first in that second solve. The Engine's record in the file of a structure
    is longer after the structure's first solve than after any later one, and the earthwork answers
    with a digest of those files. Once more, and every file is the same."""
    with private_site(target) as site:
        case, summaries = planned_gate(
            runtime,
            site,
            "canal",
            {
                "step": ("canal.ae", STRUCTURE_FILES),
                "spill": ("canal.ae", STRUCTURE_FILES),
                "grade": ("ground.ae", "solved"),
            },
        )
        assert set(summaries) == {"step", "spill", "grade"}, summaries
        solvers = {
            "grade": ("earthworks", "earthwork"),
            "step": ("urban_infrastructure", "lock"),
            "spill": ("urban_infrastructure", "weir"),
        }

        def again():
            solve_by_name(case.ae, site, case.inputs, solvers)
            files = sorted((site / "data/solved").iterdir())
            return answers(site), {file.name: file.read_bytes() for file in files}

        first = answers(site)
        assert again()[0] == first, "the second solve gave another answer"
        settled = again()
        assert again() == settled, "the solves do not settle"
        _, _, _, ran = runs_where_the_case_says(case, "canal")
        # The fall reaches the last water.
        assert (81, -11, 32) in ran, sorted(ran)[:8]


def the_gate_case_of_a_spillway(runtime, target):
    """The gate case `spillway`, planned: a dam, its lake and a weir in it. The water leaves over
    the dam's sill, down its face into the pool."""
    with private_site(target) as site:
        case, summaries = planned_gate(
            runtime,
            site,
            "spillway",
            {
                "dam": ("dam.ae", STRUCTURE_FILES),
                "spill": ("dam.ae", STRUCTURE_FILES),
                "grade": ("pond.ae", "solved"),
            },
        )
        assert "It leaves an opening 3 wide" in summaries["dam"], summaries
        assert "It is the spillway of dam" in summaries["spill"], summaries
        _, _, _, ran = runs_where_the_case_says(case, "spillway")
        assert (27, 1, 24) in ran, sorted(ran)[:8]


def stepped(land):
    """A river bed at Y -1 up to x 31 and one at Y -7 from x 33, with water up to their banks."""
    land.water((8, 31), (30, 34), 0, lambda _x, _z: -3)
    land.water((33, 56), (30, 34), -6, lambda _x, _z: -9)


def terraces(x, _z):
    return 0 if x <= 32 else -6


def weir_design(z, path=None, kit="plain_stone"):
    points = path or [(32, 0, z), (38, 0, z)]
    listed = ", ".join("[" + ", ".join(map(str, point)) + "]" for point in points)
    return (
        f"weir spill {{\n  path = [{listed}]\n"
        f'  kit = "urban_infrastructure:kits/{kit}.aekit"\n}}\n'
    )


def a_weir_that_moves_and_goes(runtime, target):
    """A weir between two rivers of the world is built, moved, moved back and taken out. Moving it
    back gives the first world again, taking it out gives the rivers back, and a design without it
    then plans nothing."""

    def rivers(land):
        for z in (32, 40):
            land.water((8, 31), (z - 1, z + 1), 0, lambda _x, _z: -3)
            land.water((33, 56), (z - 1, z + 1), -6, lambda _x, _z: -9)

    capture, box = shaped((4, 4), terraces, rivers)
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, box)
        before = case.now()
        case.write("weirs.ae", weir_design(32), ("spill",))
        case.solve()
        first = applied(case)
        assert first, "the weir planned nothing"
        case.solve()
        assert applied(case) == {}
        built = case.now()

        case.write("weirs.ae", weir_design(40), ("spill",))
        case.solve()
        applied(case)
        moved = case.now()
        assert moved != built

        case.write("weirs.ae", weir_design(32), ("spill",))
        case.solve()
        applied(case)
        assert case.now() == built, differences(case.now(), built)

        removed = weir_design(32).replace("{\n", "{\n  remove = yes\n", 1)
        case.write("weirs.ae", removed, ("spill",))
        case.solve()
        applied(case)
        assert case.now() == before, differences(case.now(), before)

        (site / "weirs.ae").unlink()
        for file in (site / "data").glob("*/spill.*"):
            file.unlink()
        for folder in (site / "data/stores").glob("*/spill"):
            shutil.rmtree(folder)
        assert case.plan() == {}
        assert case.now() == before


def a_river_beside_the_fall(runtime, target):
    """Water with its own feed beside the weir and at the foot of the fall stays in the world."""

    def rivers(land):
        land.water((8, 31), (31, 33), 0, lambda _x, _z: -3)
        land.water((33, 56), (31, 33), -6, lambda _x, _z: -9)

    capture, box = shaped((4, 4), terraces, rivers)
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, box)
        design = weir_design(32)
        case.write("weirs.ae", design, ("spill",))
        case.solve()
        applied(case)
        case.solve()
        before = case.now()
        ran = flooded(before, box)
        assert ran[33, 0, 31] == 2 and ran[33, -5, 31] == 8
        river = {(33 + level, -5, 31): block("water", level=str(level)) for level in range(1, 8)}
        assert all(before[at] == AIR and at not in ran for at in river)
        assert before[34, -6, 31] == SOURCE
        running = {at: block("water", level=str(level)) for at, level in ran.items()}
        case.inputs = with_hand_built(site, case.inputs, {**running, **river})
        case.write("weirs.ae", design.replace("{\n", "{\n  remove = yes\n", 1), ("spill",))
        case.solve()
        applied(case)
        case.solve()
        assert not case.planned()
        now = case.now()
        assert all(now[at] == state for at, state in river.items()), {
            at: now[at] for at, state in river.items() if now[at] != state
        }
        assert now[34, -6, 31] == SOURCE


def a_block_put_in_the_waterway_stops_the_next_solve(runtime, target):
    """A weir is built, and blocks are put into its waterway by hand: one of the weir's own kind
    and natural ground, in a cell of the old bank and in one that was empty. Each stops the next
    solve at its cell. Water that flows there stops nothing."""

    def rivers(land):
        land.water((8, 31), (30, 34), 0, lambda _x, _z: -3)
        land.water((33, 56), (30, 34), -6, lambda _x, _z: -9)

    capture, box = shaped((4, 4), terraces, rivers)
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, box)
        case.write("weirs.ae", weir_design(32), ("spill",))
        case.solve()
        applied(case)
        built = case.inputs
        flowing = {"block": WATER, "properties": {"level": "8"}}
        for at in ((32, 0, 32), (33, -3, 32)):
            for block in ("minecraft:polished_andesite", "minecraft:dirt"):
                put = {"block": block, "properties": {}}
                case.inputs = with_hand_built(site, built, {at: put})
                event = run(case.ae, site, "solve", "--stale", *case.inputs, expect=1)[-1]
                stop = event["result"]["report"]["stops"][0]
                assert stop["box"] == {"min": list(at), "max": list(at)}, stop
                assert f"captured {block}" in stop["reason"], stop
            case.inputs = with_hand_built(site, built, {at: flowing})
            case.solve()


def plants_in_a_weirs_way_are_cleared_and_come_back(runtime, target):
    """Grass, snow and a plant of two blocks on the bank of the channel and a flower where a coping
    goes are taken with the weir. Moving it away gives each of them back."""
    plants = {
        (32, 1, 32): block("short_grass"),
        (32, 1, 30): block("poppy"),
        (32, 1, 33): block("snow", layers="1"),
        (32, 1, 31): block("tall_grass", half="lower"),
        (32, 2, 31): block("tall_grass", half="upper"),
    }

    def rivers(land):
        for z in (32, 40):
            land.water((8, 31), (z - 1, z + 1), 0, lambda _x, _z: -3)
            land.water((33, 56), (z - 1, z + 1), -6, lambda _x, _z: -9)
        for (x, y, z), content in plants.items():
            land.fill((x, x), (y, y), (z, z), content)

    capture, box = shaped((4, 4), terraces, rivers)
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, box)
        case.write("weirs.ae", weir_design(32), ("spill",))
        case.solve()
        applied(case)
        kept = {at: case.now().get(at, AIR) for at in plants}
        assert not [at for at in plants if kept[at] == plants[at]], kept

        case.write("weirs.ae", weir_design(40), ("spill",))
        case.solve()
        applied(case)
        back = {at: case.now().get(at, AIR) for at in plants}
        assert back == plants, back


def valley(x, z):
    """The surface of the gate case `spillway`: a valley along x, closed at its far end."""
    return min(8, max(abs(z - 24) - 6, x - 41, 0))


def snow_on_a_dams_face_is_cleared_for_its_spillway(runtime, target):
    """A dam is built, and snow falls on two steps of its face: one in the way of the water and one
    where a wall of the spillway goes. The weir takes both, and they come back once it has moved
    along the dam."""
    gate = CASES["spillway"]
    dam_alone = "wall dam {\n  path = [[30, 5, 14], [30, 5, 34]]\n  type = std_dam\n}\n"
    snow = block("snow", layers="1")

    def pooled(land):
        land.water((16, 27), (20, 28), 0, lambda _x, _z: -3)
        # Far from the dam, so that the registry of the site holds snow.
        land.fill((0, 0), (9, 9), (0, 0), snow)

    capture, _ = shaped((4, 3), valley, pooled)
    with private_site(target) as site:
        for design in gate.designs:
            shutil.copyfile(design, site / design.name)
        case = Wet(runtime / "ae", site, capture, ((0, -64, 0), gate.box[1]))
        case.write("dam.ae", dam_alone, ("dam",))
        case.solve()
        applied(case, CUTS)
        closed = case.now()
        fallen = {(29, 4, z): snow for z in (22, 24)}
        for x, y, z in fallen:
            assert closed.get((x, y, z), AIR) == AIR, closed[x, y, z]
            assert closed.get((x, y - 1, z), AIR) != AIR, (x, y, z)
        case.inputs = with_hand_built(site, case.inputs, fallen)

        def with_weir(z):
            return dam_alone + (
                f"weir spill {{\n  path = [[24, 0, {z}], [40, 5, {z}]]\n  dam = dam\n"
                "  upper = pond\n}\n"
            )

        case.write("dam.ae", with_weir(24), ("dam", "spill"))
        (pond,) = [design for design in gate.designs if design.name == "pond.ae"]
        shutil.copyfile(pond, site / "pond.ae")
        case.designs["grade"] = ("pond.ae", "solved")
        case.solve()
        applied(case, CUTS)
        opened = {at: case.now().get(at, AIR) for at in fallen}
        assert not [at for at in fallen if opened[at] == snow], opened

        case.write("dam.ae", with_weir(27), ("dam", "spill"))
        case.solve()
        applied(case, CUTS)
        back = {at: case.now().get(at, AIR) for at in fallen}
        assert back == fallen, back


def a_weir_between_sandy_banks_passes_its_check(runtime, target):
    """Banks of sand that rest on rock hold the upper water, as the head walls take them to."""

    def rivers(land):
        for z in ((27, 29), (35, 37)):
            land.fill((8, 32), (-2, 0), z, block("sand"))
        land.water((8, 31), (30, 34), 0, lambda _x, _z: -3)
        land.water((33, 56), (30, 34), -6, lambda _x, _z: -9)

    capture, box = shaped((4, 4), terraces, rivers)
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, box)
        case.write("weirs.ae", weir_design(32), ("spill",))
        case.solve()
        applied(case)
        ran = flooded(case.now(), ((0, -12, 0), (63, 2, 63)))
        assert ran, "no water fell"
        astray = sorted(at for at in ran if not (32 <= at[0] <= 33 and 31 <= at[2] <= 33))
        assert not astray, astray[:8]


def a_spillway_beside_sandy_banks_passes_its_check(runtime, target):
    """A dam holds its water 1 block under its top, so that the crest starts on its upper face, and
    the lake between two banks of sand is no wider than the opening."""
    gate = CASES["spillway"]

    def lake(land):
        land.water((16, 27), (20, 28), 0, lambda _x, _z: -3)
        land.fill((31, 46), (-1, 4), (14, 34), block("sand"))
        land.water((30, 45), (23, 25), 4, lambda _x, _z: 0)

    capture, _ = shaped((4, 3), valley, lake)
    design = (
        "wall dam {\n  path = [[30, 5, 34], [30, 5, 14]]\n  type = std_dam\n  water_level = 4\n}\n"
        "weir spill {\n  path = [[40, 4, 24], [24, 0, 24]]\n  dam = dam\n}\n"
    )
    with private_site(target) as site:
        for each in gate.designs:
            shutil.copyfile(each, site / each.name)
        case = Wet(runtime / "ae", site, capture, ((0, -64, 0), gate.box[1]))
        case.write("dam.ae", design, ("dam", "spill"))
        case.solve()
        applied(case, CUTS)
        ran = flooded(case.now(), gate.box)
        assert ran, "no water fell"
        astray = sorted(at for at in ran if not (23 <= at[2] <= 25))
        assert not astray, astray[:8]


def a_weir_on_a_slant(runtime, target):
    """A weir whose path steps aside as it goes keeps its water within 2 blocks of its line, with
    the lower water under the fall and with a floor on the way to it, in both kits."""

    def rivers(start):
        def shape(land):
            land.water((8, 31), (30, 34), 0, lambda _x, _z: -3)
            land.water((start, 56), (31, 39), -6, lambda _x, _z: -9)

        return shape

    for end, start, kit in (
        ((40, 35), 33, "plain_stone"),
        ((36, 34), 33, "modern_concrete"),
        ((40, 35), 37, "modern_concrete"),
    ):
        capture, box = shaped((4, 4), terraces, rivers(start))
        with private_site(target) as site:
            case = Wet(runtime / "ae", site, capture, box)
            points = [(32, 0, 32), (end[0], 0, end[1])]
            case.write("weirs.ae", weir_design(32, points, kit), ("spill",))
            case.solve()
            applied(case)
            case.solve()
            assert applied(case) == {}
            ran = flooded(case.now(), ((0, -12, 0), (63, 2, 63)))
            assert ran, "no water fell"
            slope = (end[1] - 32) / (end[0] - 32)
            astray = sorted(
                at
                for at in ran
                if not (32 <= at[0] <= start and abs(at[2] - 32 - (at[0] - 32) * slope) <= 2)
            )
            assert not astray, (end, start, astray[:8])


def a_dam_solved_before_and_after_its_weir(runtime, target):
    """A dam is built first. The weir then solves and takes nothing of it, and the dam's next solve
    leaves the opening. Once the weir is taken out the dam closes again."""
    gate = CASES["spillway"]
    dam_alone = "wall dam {\n  path = [[30, 5, 14], [30, 5, 34]]\n  type = std_dam\n}\n"
    with private_site(target) as site:
        for design in gate.designs:
            shutil.copyfile(design, site / design.name)
        case = Wet(runtime / "ae", site, gate.world(), ((0, -64, 0), gate.box[1]))
        case.write("dam.ae", dam_alone, ("dam",))
        case.solve()
        applied(case, CUTS)
        closed = case.now()
        assert closed[31, 5, 24]["block"] != "minecraft:air", closed[31, 5, 24]

        both = dam_alone + (
            "weir spill {\n  path = [[24, 0, 24], [40, 5, 24]]\n  dam = dam\n  upper = pond\n}\n"
        )
        case.write("dam.ae", both, ("dam", "spill"))
        (pond,) = [design for design in gate.designs if design.name == "pond.ae"]
        shutil.copyfile(pond, site / "pond.ae")
        case.designs["grade"] = ("pond.ae", "solved")
        summaries = case.solve()
        assert "Blocks of dam still stand in the opening" in summaries["spill"], summaries
        applied(case, CUTS)

        # Before any repeat solve the spillway has no write here. The dam still knows its opening.
        at = (31, 5, 24)
        ran = flooded(case.now(), gate.box)
        assert at in ran and ran[at] > 0
        running = {p: block("water", level=str(level)) for p, level in ran.items()}
        wet = with_hand_built(site, case.inputs, running)
        removed = both.replace("upper = pond\n", "upper = pond\n  remove = yes\n")
        case.write("dam.ae", removed, ("dam", "spill"))
        for put in (block("bricks"), SOURCE):
            inputs = with_hand_built(site, wet, {at: put})
            result = run(case.ae, site, "solve", "--stale", *inputs, expect=1)[-1]["result"]
            assert result["outcome"] == "stopped" and not result["files"], result
            stops = result["report"]["stops"]
            assert len(stops) == 1, (put, stops)
            assert stops[0]["box"] == {"min": list(at), "max": list(at)}
        case.write("dam.ae", both, ("dam", "spill"))
        case.solve()
        applied(case, CUTS)
        opened = case.now()
        assert opened[31, 5, 24]["block"] == "minecraft:air", opened[31, 5, 24]

        case.write("dam.ae", removed, ("dam", "spill"))
        case.solve()
        applied(case, CUTS)
        assert case.now()[31, 5, 24] == closed[31, 5, 24]


def a_spillway_taken_out_closes_its_dam(runtime, target):
    """A dam that holds a lake of the world and its spillway are built, and the water runs. Taking
    the weir out leaves what the dam built without it leaves, but for the water that ran into
    air. Where the spillway was added to a standing dam, a water source that somebody set in the
    former opening stops that take-out, as a brick there does."""
    gate = CASES["spillway"]

    def lake(land):
        land.water((16, 27), (20, 28), 0, lambda _x, _z: -3)
        land.fill((31, 46), (-1, 4), (14, 34), block("sand"))
        land.water((30, 45), (23, 25), 4, lambda _x, _z: 0)

    capture, _ = shaped((4, 3), valley, lake)
    dam = (
        "wall dam {\n  path = [[30, 5, 34], [30, 5, 14]]\n"
        "  type = std_dam\n  water_level = 4\n}\n"
    )
    weir = "weir spill {\n  path = [[40, 4, 24], [24, 0, 24]]\n  dam = dam\n}\n"
    gone = weir.replace("\n}\n", "\n  remove = yes\n}\n")

    def build(case, text, names):
        case.write("dam.ae", text, names)
        case.solve()
        applied(case, CUTS)
        case.solve()
        return applied(case, CUTS)

    def start(site):
        for each in gate.designs:
            shutil.copyfile(each, site / each.name)
        return Wet(runtime / "ae", site, capture, ((0, -64, 0), gate.box[1]))

    with private_site(target) as site:
        case = start(site)
        build(case, dam, ("dam",))
        closed = case.now()

    with private_site(target) as site:
        case = start(site)
        build(case, dam + weir, ("dam", "spill"))
        ran = flooded(case.now(), gate.box)
        assert ran, "no water fell"
        running = {
            at: {"block": WATER, "properties": {"level": str(level)}} for at, level in ran.items()
        }
        case.inputs = with_hand_built(site, case.inputs, running)

        assert build(case, dam + gone, ("dam", "spill")) == {}
        now = case.now()
        wrong = sorted(
            at
            for at in set(now) | set(closed)
            if now.get(at, AIR) != closed.get(at, AIR)
            and not (at in ran and closed.get(at, AIR) == AIR)
        )
        assert not wrong, (len(wrong), [(at, closed.get(at), now.get(at)) for at in wrong[:8]])

    with private_site(target) as site:
        case = start(site)
        build(case, dam, ("dam",))
        build(case, dam + weir, ("dam", "spill"))
        ran = {
            at: {"block": WATER, "properties": {"level": str(level)}}
            for at, level in flooded(case.now(), gate.box).items()
        }
        case.write("dam.ae", dam + gone, ("dam", "spill"))
        inputs = case.inputs
        # Above the crest, in a cell that the dam's body filled before the opening.
        cell = [31, 5, 24]
        for put in (SOURCE, block("bricks")):
            case.inputs = with_hand_built(site, inputs, ran | {tuple(cell): put})
            event = run(case.ae, site, "solve", "--stale", *case.inputs, expect=1)[-1]
            stops = event["result"]["report"]["stops"]
            assert [stop["box"]["min"] for stop in stops] == [cell], (put, stops)


    with private_site(target) as site:
        case = start(site)
        original = case.now()
        assert build(case, dam + weir, ("dam", "spill")) == {}
        ran = flooded(case.now(), gate.box)
        assert ran and 0 not in ran.values(), ran
        case.inputs = with_hand_built(
            site, case.inputs, {at: block("water", level=str(level)) for at, level in ran.items()}
        )
        both = dam.replace("wall dam {", "wall dam {\n  remove = yes") + gone
        assert build(case, both, ("dam", "spill")) == {}
        assert case.now() == original, differences(case.now(), original)


BATTERED_DAM = (
    "wall_type lipped {\n  part = wall\n  thick = 3\n  batter = 1/2\n  batter_back = 0\n"
    "  top = line\n  coping = coping\n  coping_out = 1\n  footing = footing\n"
    "  footing_out = 1\n  footing_deep = 2\n  returns = 0\n  holds = water\n}\n"
)


def a_spillway_in_a_standing_lake(runtime, target):
    """A dam and its spillway are built at once, partly in a lake of the world. The first plan leaves
    no source on the crest that the dam cuts off, so once the water has run the next plan writes
    nothing. Taking both out gives the lake back."""
    gate = CASES["spillway"]

    def lake(land):
        land.water((16, 27), (20, 28), 0, lambda _x, _z: -3)
        land.fill((31, 46), (-1, 4), (14, 34), block("sand"))
        land.water((31, 45), (19, 29), 4, lambda _x, _z: 0)

    capture, _ = shaped((4, 3), valley, lake)
    for before, kit in (("", "std_dam"), (BATTERED_DAM, "lipped")):
        both = before + (
            "wall dam {\n  path = [[30, 5, 14], [30, 5, 34]]\n"
            f"  type = {kit}\n  water_level = 4\n}}\n"
            "weir spill {\n  path = [[40, 4, 24], [24, 0, 24]]\n  dam = dam\n}\n"
        )
        with private_site(target) as site:
            for each in gate.designs:
                shutil.copyfile(each, site / each.name)
            case = Wet(runtime / "ae", site, capture, ((0, -64, 0), gate.box[1]))
            start = case.now()
            case.write("dam.ae", both, ("dam", "spill"))
            case.solve()
            applied(case, CUTS)
            ran = flooded(case.now(), gate.box)
            assert ran and 0 not in ran.values(), (kit, sorted(ran.items())[:8])
            running = {
                at: {"block": WATER, "properties": {"level": str(level)}}
                for at, level in ran.items()
            }
            case.inputs = with_hand_built(site, case.inputs, running)
            case.solve()
            assert case.plan(CUTS) == {}, kit

            gone = both
            for element in ("wall dam {\n", "weir spill {\n"):
                gone = gone.replace(element, element + "  remove = yes\n")
            case.write("dam.ae", gone, ("dam", "spill"))
            case.solve()
            applied(case, CUTS)
            now = case.now()
            wrong = sorted(
                at
                for at in set(now) | set(start)
                if now.get(at, AIR) != start.get(at, AIR)
                and not (at in ran and start.get(at, AIR) == AIR)
            )
            assert not wrong, (kit, [(at, start.get(at), now.get(at)) for at in wrong[:8]])


def a_spillway_whose_lake_ends_short_says_it_stays_dry(runtime, target):
    """A lake of the world that ends before the dam solves as done, since it may only stand low. The
    summary says which cell no water reaches, and not that the water is as stated. Over a shelf before
    the dam the lake runs to the opening, and the summary does not call that dry."""
    gate = CASES["spillway"]
    design = BATTERED_DAM + (
        "wall dam {\n  path = [[30, 5, 14], [30, 5, 34]]\n  type = lipped\n  water_level = 4\n}\n"
        "weir spill {\n  path = [[40, 4, 24], [24, 0, 24]]\n  dam = dam\n}\n"
    )
    for shore, shelf, dry in ((34, False, True), (31, False, False), (34, True, False)):

        def lake(land):
            land.water((16, 27), (20, 28), 0, lambda _x, _z: -3)
            land.fill((31 if shelf else shore, 46), (-1, 4), (14, 34), block("sand"))
            if shelf:
                land.fill((31, shore - 1), (4, 4), (19, 29), AIR)
            land.water((shore, 45), (19, 29), 4, lambda _x, _z: 0)

        capture, _ = shaped((4, 3), valley, lake)
        with private_site(target) as site:
            for each in gate.designs:
                shutil.copyfile(each, site / each.name)
            case = Wet(runtime / "ae", site, capture, ((0, -64, 0), gate.box[1]))
            # A lake that ends short runs down the gap before the dam, or over the shelf to it.
            running = {
                at: {"block": WATER, "properties": {"level": str(level)}}
                for at, level in flooded(case.now(), gate.box).items()
            }
            case.inputs = with_hand_built(site, case.inputs, running)
            case.write("dam.ae", design, ("dam", "spill"))
            summary = case.solve()["spill"]
            told = "No water reaches the opening now, at [" in summary
            assert told == dry and ("water_as_stated" in summary) != dry, (shore, shelf, summary)


def water_that_has_run_stops_nothing(runtime, target):
    """A weir, a dam's spillway and an open lock are built, and the water of their worlds runs into
    them. The next solve stops nothing and its plan writes nothing. A source or a block put where
    water runs is still a change, and stops the next solve at its cell."""
    dug = {"grade": ("ground.ae", "solved")}
    for name, designs in (
        ("weir", {"spill": ("weir.ae", STRUCTURE_FILES), **dug}),
        ("spillway", {
            "dam": ("dam.ae", STRUCTURE_FILES),
            "spill": ("dam.ae", STRUCTURE_FILES),
            "grade": ("pond.ae", "solved"),
        }),
        ("open-lock", {"step": ("lock.ae", STRUCTURE_FILES), **dug}),
    ):
        gate = CASES[name]
        with private_site(target) as site:
            case, _ = planned_gate(runtime, site, name, designs)
            case.plan(CUTS)
            case.solve()
            ran = flooded(case.now(), (gate.box[0], gate.box[1]))
            # A new source would be a change in the cell that it forms in.
            assert ran and 0 not in ran.values(), (name, sorted(ran.items())[:8])
            running = {
                at: {"block": WATER, "properties": {"level": str(level)}}
                for at, level in ran.items()
            }
            # The cells of the walled drop, which the plan emptied or found empty.
            low, high = gate.water_within
            held = sorted(at for at in ran if all(a <= b <= c for a, b, c in zip(low, at, high)))
            assert held, (name, "no water ran in the walled drop")
            case.inputs = with_hand_built(site, case.inputs, running)
            case.solve()
            assert case.plan(CUTS) == {}, name

            built, at = case.inputs, held[0]
            # Bricks, since the ground that was taken from the cell would stand there again unasked.
            for put in (SOURCE, {"block": "minecraft:bricks", "properties": {}}):
                case.inputs = with_hand_built(site, built, {at: put})
                event = run(case.ae, site, "solve", "--stale", *case.inputs, expect=1)[-1]
                stop = event["result"]["report"]["stops"][0]
                assert stop["box"] == {"min": list(at), "max": list(at)}, (name, put, stop)


def a_source_beside_the_falling_water_stays_when_the_weir_goes(runtime, target):
    """A weir between two rivers is built and its water runs. Somebody sets a water source in the
    air above the lower river, and water runs from it to the fall. Taking the weir out leaves the
    source and what runs from it, as it leaves a brick there."""

    def rivers(land):
        land.water((8, 31), (31, 33), 0, lambda _x, _z: -3)
        land.water((33, 56), (31, 33), -6, lambda _x, _z: -9)

    capture, box = shaped((4, 4), terraces, rivers)
    for put in (SOURCE, {"block": "minecraft:bricks", "properties": {}}):
        with private_site(target) as site:
            case = Wet(runtime / "ae", site, capture, box)
            case.write("weirs.ae", weir_design(32), ("spill",))
            case.solve()
            applied(case)
            case.solve()
            ran = flooded(case.now(), box)
            # The last cell of the fall at the height of the crest.
            x = max(at[0] for at in ran if at[1:] == (0, 31))
            now = {
                at: {"block": WATER, "properties": {"level": str(level)}}
                for at, level in ran.items()
            }
            for n in (1, 2, 3):
                now[x + n, 0, 31] = {"block": WATER, "properties": {"level": str(4 - n)}}
            now[x + 4, 0, 31] = put
            design = site / "weirs.ae"
            design.write_text(design.read_text().replace("{\n", "{\n  remove = yes\n", 1))
            case.inputs = with_hand_built(site, case.inputs, now)
            case.solve()
            # The Engine warns of what it leaves in the air, the source as the brick.
            plan = case.plan(CUTS, "AE4090")
            left = [(x + n, 0, 31) for n in (1, 2, 3, 4)]
            assert plan and not set(left) & set(plan), (put, {a: plan[a] for a in left if a in plan})


def check_waterway_change(runtime, target, kind, change, wet, ground=False):
    """Change a settled structure in one solve, with the same design over dry and wet captures."""
    lake = kind == "spillway"
    design = "dam.ae" if lake else "weir.ae"
    grade = "pond.ae" if lake else "ground.ae"
    gate = CASES[kind]
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, gate.world(), ((0, -64, 0), gate.box[1]))
        for file in gate.designs:
            shutil.copyfile(file, site / file.name)
        case.designs = {"spill": (design, STRUCTURE_FILES), "grade": (grade, "solved")}
        if lake:
            case.designs["dam"] = (design, STRUCTURE_FILES)

        def settle():
            case.solve()
            placed = applied(case, CUTS)
            case.solve()
            again = case.planned(CUTS)
            assert not again, sorted(again.items())[:5]
            return placed

        if ground:
            case.inputs = with_hand_built(site, case.inputs, {(31, 5, 24): block("dirt")})
        assert settle(), "the first build planned nothing"
        before = case.now()
        ran = flooded(before, gate.box)
        assert len(ran) == (33 if lake else 21) and 0 not in ran.values(), ran
        assert not outside(ran, gate.water_within)
        if lake:
            assert all(before[x, 5, z] == SOURCE for x in range(34, 41) for z in (23, 24, 25))
        if wet:
            case.inputs = with_hand_built(site, case.inputs, {
                at: block("water", level=str(level)) for at, level in ran.items()
            })
            if lake and change == "close" and not ground:
                normal = case.inputs
                broken = (30, 5, 20)
                assert before[broken]["block"] != "minecraft:air"
                case.inputs = with_hand_built(site, normal, {broken: block("water", level="4")})
                reason = case.stopped()
                assert "changed" in reason, reason
                case.inputs = normal
                case.inputs = with_hand_built(site, normal, {(26, 2, 24): block("water", level="2")})
                case.solve()
                # The earthwork still clears this cell on an unchanged solve.
                assert case.planned(CUTS) == {(26, 2, 24): AIR}
                case.inputs = normal
        text = (site / design).read_text()
        earth = (site / grade).read_text()
        if change == "move":
            text = text.replace(", 24]", ", 25]") if lake else text.replace(", 32]", ", 33]")
            if not lake:
                earth = earth.replace(", 32]", ", 33]")
        else:
            text = text.replace("weir spill {", "weir spill {\n  remove = yes")
            if change == "larger":
                text = text.replace("[30, 5,", "[29, 5,")
            if not lake:
                earth = earth.replace("[49, 0, 32]", "[50, 0, 32]")
                earth = earth.replace("  replant = none", "  replant = none\n  shoreline = change")
        (site / design).write_text(text)
        (site / grade).write_text(earth)
        if wet and not ground and change in ("close", "move", "remove"):
            if lake:
                spread = {(26, 2, 23): 2, (26, 2, 24): 2}
            else:
                spread = {(50, 0, 31): 3}
            assert all(before[at] == AIR and at not in ran for at in spread)
            # With a gap beside the path, a change must stop even if the new wall takes that edge.
            case.inputs = with_hand_built(site, case.inputs, {
                at: block("water", level=str(level)) for at, level in spread.items()
            })
            reason = case.stopped()
            assert "beside the waterway of spill" in reason, reason
            assert f"in {len(spread)} cell" in reason, reason
            assert str(list(min(spread))) in reason, reason
            assert "Close the gap in the world, wait until the water has drained" in reason, reason
            # In the repaired capture the water outside the path has drained.
            case.inputs = with_hand_built(site, case.inputs, {at: AIR for at in spread})
        if change == "larger" and wet:
            reason = case.stopped()
            assert "Close the opening first" in reason, reason
            (site / design).write_text(text.replace("[29, 5,", "[30, 5,"))
            settle()
            (site / design).write_text(text)
            (site / grade).write_text(earth.replace("[34, 0,", "[33, 0,"))
        case.solve()
        placed = applied(case, CUTS)
        if wet and not lake and change == "remove":
            now = case.now()
            drained = {at: AIR for at in ran if now[at]["block"] == WATER and now[at] != SOURCE}
            case.inputs = with_hand_built(site, case.inputs, drained)
            case.solve()
            lining = applied(case, CUTS)
            assert 3 <= len(lining) <= 12, lining
            assert all(state == block("clay") for state in lining.values()), lining
        case.solve()
        again = case.planned(CUTS)
        assert not again, sorted(again.items())[:5]
        assert placed, (kind, change, "the change planned nothing")
        return case.now()


def a_waterway_given_back(runtime, target):
    check_waterway_change(runtime, target, "spillway", "larger", True)
    for change in ("close", "move"):
        dry = check_waterway_change(runtime, target, "spillway", change, False, ground=True)
        wet = check_waterway_change(runtime, target, "spillway", change, True, ground=True)
        assert same_waterway(dry, wet, "spillway"), differences(wet, dry)
    for kind, changes in (("spillway", ("close", "move")), ("weir", ("remove", "move"))):
        for change in changes:
            dry = check_waterway_change(runtime, target, kind, change, False)
            wet = check_waterway_change(runtime, target, kind, change, True)
            assert same_waterway(dry, wet, kind), differences(wet, dry)


def same_waterway(dry, wet, kind):
    """A moved path may still hold the water in the part it shares with its previous path."""
    expected = flooded(dry, CASES[kind].box)
    return all(
        state == dry[at]
        or at in expected and dry[at] == AIR and state == block("water", level=str(expected[at]))
        for at, state in wet.items()
    )


def a_spillway_over_a_dug_pool(runtime, target):
    """A footing at or above the lower water would take the place of the pool at the landing.
    Digging the pool first leaves the footing below its water. A deep valley needs no such step.
    """
    def ground(x, z):
        return min(6, max(0, abs(x - 32) - 5, 13 - z))

    design = """wall dam {
  path = [[11, 6, 32], [53, 6, 32]]
  type = std_dam
  water_level = 4
}
weir spill {
  path = [[32, 4, 26], [32, -4, 38]]
  dam = dam
  upper = lake
  lower = pool
  clear_width = 5
}
"""
    area = ((9, -19, 3), (55, 26, 43))
    lake = water_body("lake", [(20, 7), (44, 7), (44, 28), (20, 28)], 4, 4)
    fits = grade(area, ("dam", "spill", "lake", "pool")) + lake

    def pool(level):
        return water_body("pool", [(26, 35), (38, 35), (38, 40), (26, 40)], level, 3)

    def settle(case, level):
        case.solve()
        applied(case, CUTS)
        ran = flooded(case.now(), area)
        leaks = outside(ran, ((30, level + 1, 29), (34, 4, 38)))
        assert ran and not leaks, (level, leaks[:5])
        case.solve()
        assert not case.planned(CUTS)

    capture, box = shaped((4, 4), ground)
    for level in (0, -2, -1):
        with private_site(target) as site:
            case = Wet(runtime / "ae", site, capture, box)
            case.write("dam.ae", design, ("dam", "spill"))
            case.write("grade.ae", fits + pool(level), ("grade",), "solved")
            reason = case.stopped()
            assert "footing of dam" in reason and "Dig the pool first" in reason, (level, reason)

            (site / "dam.ae").unlink()
            first = grade(area, ("pool",)) + pool(level)
            case.write("grade.ae", first, ("grade",), "solved")
            case.solve()
            applied(case, CUTS)
            case.write("dam.ae", design, ("dam", "spill"))
            case.write("grade.ae", fits + pool(level), ("grade",), "solved")
            settle(case, level)
            if level == 0:
                case.write("grade.ae", fits + pool(-2), ("grade",), "solved")
                reason = case.stopped()
                assert "footing of dam" in reason and "Dig the pool first" in reason, reason

    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, box)
        case.write("dam.ae", design.split("weir spill")[0], ("dam",))
        case.solve()
        applied(case, CUTS)
        assert case.now()[30, 0, 37] == block("cobblestone")
        case.write("dam.ae", design, ("dam", "spill"))
        case.write("grade.ae", fits + pool(0), ("grade",), "solved")
        reason = case.stopped()
        assert "footing of dam" in reason and "Dig the pool first" in reason, reason

    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, box)
        # The footing ends beyond the pool, but raises the last step of the batter into it.
        higher = design.replace(", 6, 32]", ", 8, 32]").replace("water_level = 4", "water_level = 5")
        higher = higher.replace("[32, 4, 26], [32, -4, 38]", "[32, 5, 26], [32, -4, 37]")
        case.write("dam.ae", higher, ("dam", "spill"))
        earth = fits.replace("level = 4", "level = 5") + pool(0).replace(", 40]", ", 37]")
        case.write("grade.ae", earth, ("grade",), "solved")
        reason = case.stopped()
        assert "footing of dam" in reason and "Dig the pool first" in reason, reason

    # Deeper bearing puts the last step past the pool. The join raises all the way back to it.
    def deep_soil(land):
        land.fill((26, 38), (-4, -3), (35, 40), block("dirt"))

    deeper, _ = shaped((4, 4), ground, deep_soil)
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, deeper, box)
        thick = """wall_type wide_foot {
  part = wall
  thick = 4
  batter = 1/2
  batter_back = 1/8
  top = line
  coping = coping
  footing = footing
  footing_out = 1
  footing_deep = 5
  holds = water
}
"""
        case.write("dam.ae", thick + higher.replace("std_dam", "wide_foot"), ("dam", "spill"))
        case.write("grade.ae", earth, ("grade",), "solved")
        reason = case.stopped()
        assert "footing of dam" in reason and "[30, 0, 37]" in reason, reason

    # On a front toe with faces = back the ground is held at the footing, not the surface.
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, box)
        thin = """wall_type low_toe {
  part = wall
  thick = 4
  batter = 1/2
  batter_back = 1/8
  top = line
  coping = coping
  footing = footing
  footing_out = 1
  footing_deep = 1
  holds = water
}
"""
        wall = design.replace("type = std_dam", "type = low_toe\n  faces = back")
        case.write("dam.ae", thin + wall, ("dam", "spill"))
        case.write("grade.ae", fits + pool(0), ("grade",), "solved")
        # The upstream retaining face has its own ground requirements. Check the spillway alone.
        solve_by_name(case.ae, site, case.inputs, {"spill": ("urban_infrastructure", "weir")})

    def deep(x, z):
        return -3 if abs(x - 32) <= 6 and 35 <= z <= 40 else ground(x, z)

    capture, box = shaped((4, 4), deep)
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, box)
        case.write("dam.ae", design, ("dam", "spill"))
        case.write("grade.ae", fits + pool(0), ("grade",), "solved")
        settle(case, 0)


def a_weir_with_a_floor(runtime, target):
    """Water runs over the floor and onto the first row of the dug lower channel, across its full
    width. A change or a take-out must settle with that water present just as it does without it.
    """
    def ground(x, z):
        return -4 if (x, z) == (29, 33) else 0

    capture, box = shaped((4, 4), ground)
    area = ((19, -23, 2), (47, 17, 48))
    design = """weir spill {
  path = [[32, 1, 26], [32, -3, 36]]
  upper = head
  lower = tail
  clear_width = 5
}
"""
    earth = """water_body head {
  shape = channel
  points = [[32, 0, 7], [32, 0, 25]]
  width = 7
  level = 0
  depth = 3
}
water_body tail {
  shape = channel
  points = [[32, 0, 33], [32, 0, 45]]
  width = 7
  level = -4
  depth = 3
}
earthwork grade {
  areas = [{ box = { min = [19, -23, 2] max = [47, 17, 48] } }]
  cut_slope = 6
  fill_slope = 6
  fits = [spill, head, tail]
}
"""
    landing = {(x, -3, 33) for x in range(30, 35)}
    banks = {(x, y, z) for x in range(30, 35) for y, z in ((0, 26), (-3, 32))}

    def deliver(case, receipts):
        """Keep the original contents for the rollback of each applied plan."""
        event = run(case.ae, case.site, "plan", *case.inputs)[-1]
        assert event["event"] == "finished", event
        assert {found["code"] for found in event["findings"]} <= {"AE5007", CUTS}, event
        cells = planned_cells(case.site / event["path"])
        placed = {tuple(cell["at"]): cell.get("to", AIR) for cell in cells}
        before = case.now()
        receipts.append((apply(case, event["plan_id"]), {at: before[at] for at in placed}))
        case.inputs = with_hand_built(case.site, case.inputs, placed)
        return placed

    def change(take_out, wet):
        with private_site(target) as site:
            case = Wet(runtime / "ae", site, capture, box)
            case.write("weir.ae", design, ("spill",))
            keep = "keep = [{ box = { min = [29, -3, 33] max = [29, -3, 33] } }]"
            first_grade = earth.replace("  fits =", f"  {keep}\n  fits =") if take_out else earth
            case.write("grade.ae", first_grade, ("grade",), "solved")
            case.solve()
            applied(case, CUTS)
            ran = flooded(case.now(), area)
            assert {at for at in ran if at[2] >= 33} == landing, ran
            assert all(ran[at] == 6 for at in landing), ran
            if wet:
                case.inputs = with_hand_built(site, case.inputs, {
                    at: block("water", level=str(level)) for at, level in ran.items()
                })
            case.solve()
            assert not case.planned(CUTS)
            if wet and take_out:
                built = case.inputs
                at = min(landing)
                for put in (SOURCE, block("bricks")):
                    case.inputs = with_hand_built(site, built, {at: put})
                    event = run(case.ae, site, "solve", "--stale", *case.inputs, expect=1)[-1]
                    stop = event["result"]["report"]["stops"][0]
                    assert stop["box"] == {"min": list(at), "max": list(at)}, (put, stop)
                case.inputs = built
            if not wet and take_out:
                # A real block beyond the passage is someone else's. Leave it as it stands.
                neighbor = (29, -3, 33)
                assert case.now()[neighbor] == AIR
                case.inputs = with_hand_built(site, case.inputs, {neighbor: block("bricks")})
            if take_out:
                removed = design.replace("{\n", "{\n  remove = yes\n")
                case.write("weir.ae", removed, ("spill",))
            else:
                moved = earth.replace("[32, 0, 33]", "[32, 0, 34]")
                case.write("grade.ae", moved, ("grade",), "solved")
            case.solve()
            receipts = []
            deliver(case, receipts)
            if take_out:
                first = case.now()
                assert all(first[at] == (case.start[at] if wet else block("clay")) for at in banks)
                assert all(first[at] == AIR for at in landing)
            if wet and take_out:
                # As for the gate weir, the last water drains before the earthwork lines the banks.
                now = case.now()
                drained = {at: AIR for at in ran if now[at]["block"] == WATER and now[at] != SOURCE}
                case.inputs = with_hand_built(site, case.inputs, drained)
                case.solve()
                lining = deliver(case, receipts)
                assert lining == {at: block("clay") for at in banks}, lining
            case.solve()
            again = case.planned(CUTS)
            assert not again, (take_out, wet, sorted(again.items())[:8])
            final = case.now()
            if not wet and take_out:
                assert final[neighbor] == block("bricks")
            for receipt, before in reversed(receipts):
                cells = rollback(case, receipt)
                restored = {tuple(cell["at"]): cell["write"] for cell in cells}
                wrong = [at for at in sorted(before) if before[at] != restored.get(at)]
                assert restored == before, wrong[:5]
                case.inputs = with_hand_built(site, case.inputs, restored)
            return final

    for take_out in (True, False):
        dry = change(take_out, False)
        wet = change(take_out, True)
        if take_out:
            assert dry.pop((29, -3, 33)) == block("bricks")
            dry[29, -3, 33] = AIR
        expected = flooded(dry, area)
        wrong = [
            at for at in wet if wet[at] != dry[at] and not (
                at in expected and dry[at] == AIR
                and wet[at] == block("water", level=str(expected[at]))
            )
        ]
        assert not wrong, (take_out, [(at, dry[at], wet[at]) for at in wrong[:8]])


def dug_channels(runtime, site, level, tail):
    """A step on mixed soil, with the lower canal dug before the weir stands."""
    from fixture_capture import save_capture
    from fixture_locks import Canal, channel
    from fixture_take_out import Standing
    from fixture_turned import MYCELIUM, mixed_surface
    from proof.terrain import GRASS

    def height(x, z):
        return max(-6, min(0, 24 - x))

    canal = Canal(runtime, site, shape=mixed_surface(height))
    case = canal.case
    folder = site / ".ae/registry"
    registry = json.loads((folder / (case.inputs[1] + ".json")).read_bytes())
    registry["blocks"][MYCELIUM["block"]] = registry["blocks"][GRASS["block"]]
    case.inputs = (case.inputs[0], save_capture(folder, registry), *case.inputs[2:])
    built = Standing(case, "grade", ((0, -20, 0), (63, 12, 31)), ("step",))
    weir = """weir step {
  path = [[24, 0, 16], [30, 0, 16]]
  kit = "urban_infrastructure:kits/plain_stone.aekit"
  upper = head_water
  lower = tail_water
}
"""

    def waters(rise, start):
        return channel("head_water", [(8, 16), (23, 16)], level + rise, 2) + channel(
            "tail_water", [(start, 16), (55, 16)], level + rise - 6, 2
        )

    canal.write(waters(0, tail), locks=())
    case.solve()
    assert built.deliver()
    return built, canal, waters, weir


def build_and_run(built):
    """Apply with receipts, let the water run and check the next plan is empty."""
    built.case.solve()
    assert built.deliver()
    flow = flooded(built.now(), built.area)
    built.put({at: block("water", level=str(level)) for at, level in flow.items()})
    built.case.solve()
    event, codes, again = built.compile()
    assert event["event"] == "finished" and not again, (codes, sorted(again.items())[:8])


def raise_and_return(built, canal, waters, weir):
    """The new lower channel puts a source in the old fall. It must be free to do so."""
    from fixture_take_out import assert_world

    first = built.now()
    at = (25, -6, 15)
    assert first[at] == block("water", level="8"), first[at]
    canal.write(waters(1, 25) + weir)
    build_and_run(built)
    assert built.now()[at] == SOURCE
    canal.write(waters(0, 25) + weir)
    build_and_run(built)
    assert_world(built.now(), first)


def a_weir_raised_and_lowered_between_dug_channels(runtime, target):
    with private_site(target) as site:
        built, canal, waters, weir = dug_channels(runtime, site, -1, 26)
        canal.write(waters(0, 25) + weir)
        build_and_run(built)
        raise_and_return(built, canal, waters, weir)


def a_weir_taken_out_after_raising_and_returning(runtime, target):
    """The same fall gives the same plans whether the channel has been raised or not."""
    from fixture_take_out import assert_world, removed

    def take_out(moved):
        with private_site(target) as site:
            built, canal, waters, weir = dug_channels(runtime, site, -1, 26)
            start = built.now()
            canal.write(waters(0, 25) + weir)
            build_and_run(built)
            if moved:
                raise_and_return(built, canal, waters, weir)

            canal.write(waters(0, 26) + removed(weir))
            ground = site / "ground.ae"
            ground.write_text(
                ground.read_text().replace("replant = none", "replant = none\n  shoreline = change")
            )
            at = (25, -6, 15)
            before = built.case.inputs
            built.put({at: SOURCE})
            event = run(built.ae, site, "solve", "--stale", *built.case.inputs, expect=1)[-1]
            stop = event["result"]["report"]["stops"][0]
            assert stop["box"] == {"min": list(at), "max": list(at)}, stop
            built.case.inputs = before

            built.case.solve()
            cleared = built.deliver()
            assert cleared[at] == (block("water", level="8"), AIR), cleared[at]
            built.case.solve()
            lining = built.deliver()
            assert lining == {(25, -6, z): (AIR, block("clay")) for z in range(15, 18)}, lining
            built.case.solve()
            assert not built.deliver()
            assert_world(built.now(), start)
            return cleared, lining

    assert take_out(False) == take_out(True)


def a_weir_taken_out_over_a_dug_channel(runtime, target):
    """The floor reaches the lower channel. Water runs one block past the floor onto its sources."""
    from fixture_take_out import assert_world, removed

    for change_shore in (False, True):
        with private_site(target) as site:
            built, canal, waters, weir = dug_channels(runtime, site, -3, 31)
            start = built.now()
            canal.write(waters(0, 31) + weir)
            build_and_run(built)
            landing = {(31, -8, z) for z in range(15, 18)}
            now = built.now()
            flow = block("water", level="6")
            assert all(now[at] == flow for at in landing)
            canal.write(waters(0, 31) + removed(weir))
            if change_shore:
                ground = site / "ground.ae"
                ground.write_text(
                    ground.read_text().replace("replant = none", "replant = none\n  shoreline = change")
                )
            built.case.solve()
            cleared = built.deliver()
            assert all(cleared[at] == (flow, AIR) for at in landing)
            built.case.solve()
            assert not built.deliver()
            assert_world(built.now(), start)


def a_weir_over_a_lowered_channel(runtime, target):
    """A former channel source must come out before the earthwork can line its bank."""
    from fixture_locks import channel
    from fixture_take_out import Standing, assert_world, removed

    def ground(x, z):
        return 4 if x >= 20 and 62 <= z <= 85 else 0

    capture, box = shaped((3, 7), ground)
    area = ((14, -20, 58), (42, 20, 107))
    weir = """weir spill {
  path = [[27, 4, 85], [27, -2, 88]]
  upper = head
  lower = tail
  clear_width = 5
}
"""
    earthwork = """earthwork grade {
  areas = [{ box = { min = [14, -20, 58] max = [42, 20, 107] } }]
  cut_slope = 6
  fill_slope = 6
  fits = [spill, head, tail]
}
"""
    head = channel("head", [(27, 66), (27, 84)], 3, 3, 7)

    def take_out(levels, expected):
        with private_site(target) as site:
            case = Wet(runtime / "ae", site, capture, box)
            built = Standing(case, "grade", area, ("spill",))
            case.write("weir.ae", weir, ("spill",))
            for level in levels:
                tail = channel("tail", [(27, 86), (27, 104)], level, 3, 7)
                case.write("grade.ae", head + tail + earthwork, ("grade",), "solved")
                build_and_run(built)

            tail = channel("tail", [(27, 90), (27, 104)], level, 3, 7)
            shore = earthwork.replace("  fits =", "  shoreline = change\n  fits =")
            case.write("grade.ae", head + tail + shore, ("grade",), "solved")
            case.write("weir.ae", removed(weir), ("spill",))
            if levels == (-3, -2, -3):
                # Both the old source and the column above must still reject foreign blocks.
                before = case.inputs
                for y in range(-2, 4):
                    at = (25, y, 86)
                    for put in (SOURCE, block("bricks")):
                        case.inputs = with_hand_built(site, before, {at: put})
                        event = run(case.ae, site, "solve", "--stale", *case.inputs, expect=1)[-1]
                        stop = event["result"]["report"]["stops"][0]
                        assert stop["box"] == {"min": list(at), "max": list(at)}, (at, put, stop)
                case.inputs = before

            counts = []
            for _ in range(3):
                case.solve()
                counts.append(len(built.deliver()))
            assert counts == expected, (levels, counts)
            return built.now()

    fresh = take_out((-3,), [335, 10, 0])
    assert_world(take_out((-3, -2, -3), [335, 20, 0]), fresh)
    lower = take_out((-3, -4), [370, 25, 0])
    assert_world(take_out((-3, -5, -4), [370, 25, 0]), lower)


def a_weir_with_a_floor_over_a_lowered_channel(runtime, target):
    """Lower the first row of a dug channel under the outlet, with and without running water."""
    from fixture_locks import channel
    from fixture_take_out import Standing, assert_world

    def ground(x, z):
        return 4 if x >= 20 and 62 <= z <= 85 else 0

    capture, box = shaped((3, 7), ground)
    area = ((14, -20, 58), (42, 20, 107))
    weir = """weir spill {
  path = [[27, 4, 85], [27, 0, 91]]
  upper = head
  lower = tail
  clear_width = 5
}
"""
    earthwork = """earthwork grade {
  areas = [{ box = { min = [14, -20, 58] max = [42, 20, 107] } }]
  cut_slope = 6
  fill_slope = 6
  fits = [spill, head, tail]
}
"""
    head = channel("head", [(27, 66), (27, 84)], 3, 3, 7)

    def switch_body():
        """The earthwork can still fit the first canal even when the weir names a second one."""
        with private_site(target) as site:
            case = Wet(runtime / "ae", site, capture, box)
            built = Standing(case, "grade", area, ("spill",))
            points = [(27, 90), (27, 104)]
            tail = channel("tail", points, -1, 3, 7)
            other = channel("other", points, -2, 3, 7)
            case.write("weir.ae", weir, ("spill",))
            case.write("grade.ae", head + tail + earthwork, ("grade",), "solved")
            built.settle()

            case.write("weir.ae", weir.replace("lower = tail", "lower = other"), ("spill",))
            case.write("grade.ae", head + tail + other + earthwork, ("grade",), "solved")
            event = run(case.ae, site, "solve", "--stale", *case.inputs, expect=1)[-1]
            stop = event["result"]["report"]["stops"][0]
            assert stop["box"] == {"min": [25, -1, 90], "max": [25, -1, 90]}, stop
            assert stop["subject"] == {"element": "tail", "member": "points"}, stop

            changed = earthwork.replace("head, tail", "head, other")
            case.write("grade.ae", head + tail + other + changed, ("grade",), "solved")
            built.settle()
            now = built.now()
            assert all(now[x, -1, 90] == AIR and now[x, -2, 90] == SOURCE for x in range(25, 30))
            return now

    def build(levels, wet, receipts=True):
        with private_site(target) as site:
            case = Wet(runtime / "ae", site, capture, box)
            built = Standing(case, "grade", area, ("spill",))
            case.write("weir.ae", weir, ("spill",))
            for level in levels:
                tail = channel("tail", [(27, 90), (27, 104)], level, 3, 7)
                case.write("grade.ae", head + tail + earthwork, ("grade",), "solved")
                outlet = [(x, level + 1, 90) for x in range(25, 30)]
                if not receipts:
                    # The same capture, with the canal built by hand, proves no ownership.
                    if level == levels[0]:
                        case.solve()
                        _, _, changes = built.compile()
                        built.put({at: after for at, (_, after) in changes.items()})
                        continue
                    assert "water_as_stated" in case.stopped()
                    return
                if wet:
                    build_and_run(built)
                else:
                    built.settle()
                now = built.now()
                assert all(now[x, level, 90] == SOURCE for x, _, _ in outlet)
                expected = block("water", level="4") if wet else AIR
                assert all(now[at] == expected for at in outlet), [now[at] for at in outlet]

            at = outlet[0]
            before = case.inputs
            for put in (SOURCE, block("bricks")):
                case.inputs = with_hand_built(site, before, {at: put})
                event = run(case.ae, site, "solve", "--stale", *case.inputs, expect=1)[-1]
                stop = event["result"]["report"]["stops"][0]
                assert stop["box"] == {"min": list(at), "max": list(at)}, (put, stop)
            return now

    build((-1, -2), False, receipts=False)
    assert_world(switch_body(), build((-2,), False))
    for wet in (False, True):
        for lower in (-2, -3):
            fresh = build((lower,), wet)
            assert_world(build((-1, lower), wet), fresh)
            assert_world(build((-1, 0, -1, lower), wet), fresh)


WEIR_CHECKS = (
    a_weir_with_a_floor_over_a_lowered_channel,
    a_weir_over_a_lowered_channel,
    a_weir_with_a_floor,
    a_weir_raised_and_lowered_between_dug_channels,
    a_weir_taken_out_after_raising_and_returning,
    a_weir_taken_out_over_a_dug_channel,
    a_spillway_over_a_dug_pool,
    a_waterway_given_back,
    the_gate_case_of_a_weir,
    the_gate_case_of_a_canal,
    the_gate_case_of_a_spillway,
    a_weir_that_moves_and_goes,
    a_river_beside_the_fall,
    a_block_put_in_the_waterway_stops_the_next_solve,
    plants_in_a_weirs_way_are_cleared_and_come_back,
    snow_on_a_dams_face_is_cleared_for_its_spillway,
    a_weir_between_sandy_banks_passes_its_check,
    a_spillway_beside_sandy_banks_passes_its_check,
    a_weir_on_a_slant,
    a_dam_solved_before_and_after_its_weir,
    a_spillway_taken_out_closes_its_dam,
    a_spillway_in_a_standing_lake,
    a_spillway_whose_lake_ends_short_says_it_stays_dry,
    water_that_has_run_stops_nothing,
    a_source_beside_the_falling_water_stays_when_the_weir_goes,
)
