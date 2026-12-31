"""The gate cases of the walls against the real runtime, on their own ground.

Each is solved in two sites to the same bytes, planned, held to what the gate refuses in a plan and
to the water its case names, built into the simulated world and solved twice more with the wall
standing. What a wall has to show is then measured in the blocks of the built world and not read
from the solver's words. That a rollback gives back every cell is for the live gate to show.
"""

from contextlib import contextmanager
from dataclasses import dataclass
from itertools import product
import json
import shutil

from fixture_acceptance import solved_payload
from fixture_ae import approved, run
from fixture_capture import AIR, planned_cells
from fixture_publication import private_site
from fixture_road import formation_rows
from fixture_viaduct import plan, saved, solve
from fixture_walls import (
    OPEN, Cased, assert_no_ground_pockets, assert_stands, built_cells, columns_of,
)
from fixture_wall_water import WATER, assert_holds, touching, water_of
from gate_cases import CASES
from gate_engine import Plan, accept_offer, planned_elements
from gate_run import check_plan
from proof import terrain as t
from proof.catalog import CASES as PROOF_CASES
import shipped_kits
import wall_type_cases

WALL = ("urban_infrastructure", "wall")
EARTHWORK = ("earthworks", "earthwork")
# Where the answer of an earthwork that fits one element holds the digest of that element and its
# solved files. A checksum of 4 bytes ends the answer.
FITTED_DIGEST = range(41, 73)
CHECKSUM = 4
# What an earthwork lays on flat ground that it fills.
EARTH = {"minecraft:grass_block", "minecraft:dirt", "minecraft:stone"}
FACES = ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1))


@dataclass(frozen=True)
class Built:
    """A gate case planned and built: the summaries of its solve, what stood before it, what stands
    now and the block that the plan writes at each cell it changes."""

    summaries: dict
    before: dict
    now: dict
    placed: dict
    formations: dict

    def walled(self):
        """The cells that the plan writes a block in."""
        return built_cells(self.placed)


def answers(site):
    """The bytes each solver answered with, without the record of the world that the Engine saves
    before them."""
    return {
        file.name: solved_payload(site, *file.name.split("."))
        for file in sorted((site / "data/solved").iterdir())
    }


def solve_by_name(ae, site, inputs, elements):
    """Solve each element again, current as it may be, and accept the answer."""
    for element, (component, solver) in elements.items():
        by_name = (element, "--component", component, "--solver", solver)
        result = run(ae, site, "solve", *by_name, *inputs)[-1]["result"]
        assert result["outcome"] == "done", (element, result["report"]["summary"])
        accept_offer(site, approved(ae, site, inputs, {element: result})[element])


def solve_again_over_the_walls(ae, site, inputs, elements):
    """Solve every element again with the walls standing, each to the answer of the first solve.

    An earthwork solved first, while the files of the walls that it fits are still those of the
    first solve, answers byte for byte as it did. Solving a wall again writes the record of the
    built world into its files, so an earthwork that is solved after it holds another digest of
    them, and everything else of its answer is as before."""
    first = answers(site)
    earthworks = {name: kind for name, kind in elements.items() if kind == EARTHWORK}
    walls = {name: kind for name, kind in elements.items() if kind == WALL}
    solve_by_name(ae, site, inputs, earthworks)
    assert answers(site) == first, "An earthwork solved with the walls built gave another answer"

    solve_by_name(ae, site, inputs, walls)
    solve_by_name(ae, site, inputs, earthworks)
    now = answers(site)
    assert now.keys() == first.keys(), sorted(now)
    for file, data in now.items():
        if file.split(".")[0] in earthworks:
            was = first[file]
            assert len(data) == len(was), (file, len(was), len(data))
            elsewhere = [
                at
                for at in range(len(data) - CHECKSUM)
                if data[at] != was[at] and at not in FITTED_DIGEST
            ]
            assert not elsewhere, (file, elsewhere[:8])
        else:
            assert data == first[file], f"{file}: a solve with the wall built gave another answer"


@contextmanager
def built_gate(runtime, target, name, elements, warns=()):
    """The gate case `name`, solved in two sites to the same bytes and built. `elements` gives the
    component and the solver of each element, by its name.

    With the walls standing, the elements are solved again by name, as
    [solve_again_over_the_walls] does it, and then once more, which gives the same files byte for
    byte. Neither leaves anything to plan. A plan over the built walls may have the findings of the
    codes `warns`."""
    ae = runtime / "ae"
    case = CASES[name]
    world = case.world()
    with private_site(target) as site, private_site(target) as again:
        found = []
        for one in (site, again):
            ground = Cased(ae, one, world, case.box)
            for design in case.designs:
                shutil.copyfile(design, one / design.name)
            summaries = solve(ae, one, ground.inputs)
            planned = plan(ae, one, ground.inputs)
            found.append((ground, summaries, saved(one), planned))
        ground, summaries, _, (plan_id, plan_files, cells) = found[0]
        assert found[0][1:] == found[1][1:], f"Two sites of {name} gave other bytes"
        assert set(summaries) == set(elements), summaries

        manifest = json.loads(plan_files["manifest.json"])
        listed = planned_elements(site, manifest)
        check_plan(case, Plan(plan_id, cells, plan_files, listed))

        before = ground.now()
        placed = {
            tuple(cell["at"]): cell.get("to", AIR) for cell in cells if cell["kind"] != "confirm"
        }
        ground.plan()
        now = ground.now()
        assert_water(case, before, now)

        solve_again_over_the_walls(ae, site, ground.inputs, elements)
        assert ground.plan(*warns) == {}
        over_the_wall = saved(site)
        solve_by_name(ae, site, ground.inputs, elements)
        assert saved(site) == over_the_wall, "A second solve gave other bytes"
        assert ground.plan(*warns) == {}

        built = {at: content["block"] for at, content in placed.items()}
        formations = {
            name: formation_rows(solved_payload(site, name, "formation"))
            for name, kind in elements.items() if kind == WALL
        }
        yield Built(summaries, before, now, built, formations)


def assert_water(case, before, now):
    """The cells of the whole capture that lose water and that come to hold it are those the case
    names, and water that stays is as it was."""
    held, holds = water_of(before), water_of(now)
    for found, named in (
        (held - holds, case.water_displaced or ()),
        (holds - held, case.water_filled),
    ):
        assert found == set(named), (sorted(found - set(named))[:8], sorted(set(named) - found)[:8])
    moved = [at for at in held & holds if before[at] != now[at]]
    assert not moved, sorted(moved)[:8]


def ground_height(cells, x, z):
    """The highest block of a column that is neither air nor water nor part of a tree."""
    return max(y for y in range(-8, 32) if cells[x, y, z]["block"] not in OPEN)


def flood(cells, start, top):
    """The cells with air or water that can be reached from `start` without crossing a block or
    rising above `top`."""
    open_cells = ("minecraft:air", WATER)
    reached = {start}
    waiting = [start]
    while waiting:
        x, y, z = waiting.pop()
        for dx, dy, dz in FACES:
            at = (x + dx, y + dy, z + dz)
            if at not in reached and at[1] <= top and at in cells:
                if cells[at]["block"] in open_cells:
                    reached.add(at)
                    waiting.append(at)
    return reached


def under_top(cells, columns):
    """The cells of `columns`, each as its `(x, z)`."""
    return {at: block for at, block in cells.items() if (at[0], at[2]) in columns}


def assert_built(now, walled, columns):
    """The wall was built in every one of `columns`, and each stands on bearing."""
    built = under_top(walled, columns)
    missing = columns - columns_of(built).keys()
    assert not missing, sorted(missing)[:8]
    assert_stands(now, built)


def the_gate_case_of_a_hollow_wall(runtime, target):
    """The wall is unbroken from its top to the rock, every column of it has at least three solid
    courses on three courses of rock, and its returns close the hollow behind it."""
    points = PROOF_CASES["hollow-wall"].points
    (front, crest, first), (_, _, last) = points["line"]
    with built_gate(runtime, target, "hollow-wall", {"hollow": WALL}) as built:
        summary = built.summaries["hollow"]
        assert "hollow stays open" not in summary, summary
        walled = built.walled()

        # Every column that the wall sets is whole down to its lowest block, which stands on three
        # courses of rock.
        assert_stands(built.now, walled)
        courses = columns_of(walled)
        # The two columns under the top along the line, and the returns behind each end of it.
        wall = set(product((front, front + 1), range(first, last + 1)))
        hollow_far = points["hollow_x"][1]
        returns = set(
            product(range(front + 2, hollow_far + 1), (first, first + 1, last - 1, last))
        )
        for column in sorted(wall | returns):
            heights = courses.get(column, [])
            assert len(heights) >= 3, (column, heights)
            assert heights == list(range(heights[0], heights[0] + len(heights))), (column, heights)
            # It rises to the top of the line, with the coping over it.
            assert heights[-1] >= crest, (column, heights)
        # The wall passes through the crust of stone and the soil under it, which do not bear.
        x0, x1 = points["pocket_x"]
        z0, z1 = points["pocket_z"]
        for column in sorted(wall & set(product(range(x0, x1 + 1), range(z0, z1 + 1)))):
            assert courses[column][0] <= points["pocket_rock_y"] + 1, (column, courses[column])
        assert courses[front, points["pocket_z"][0]][0] < points["pocket_crust_y"] - 1

        # The water test: whatever is in the hollow behind the wall stays between the returns.
        start = (front + 2, points["hollow_y"] + 1, (first + last) // 2)
        open_hollow = flood(built.before, start, crest)
        # Before the wall it is open to the low ground in front and along the whole hollow.
        assert any(x < front for x, _, _ in open_hollow), len(open_hollow)
        z0, z1 = points["hollow_z"]
        assert {z0, z1} <= {z for _, _, z in open_hollow}, len(open_hollow)
        inside = set(
            product(
                range(front + 2, hollow_far + 1),
                range(points["hollow_y"] + 1, crest + 1),
                range(first + 2, last - 1),
            )
        )
        closed = flood(built.now, start, crest)
        assert closed == inside, (sorted(closed - inside)[:8], sorted(inside - closed)[:8])


def the_gate_case_of_a_wall_and_its_earthwork(runtime, target):
    """The earthwork brings the ground behind the wall up to its top, and from there the ground
    only rises, away from the face. In front the ground is as it was."""
    elements = {"terrace": WALL, "grade": EARTHWORK}
    (front, crest, first), (_, _, last) = PROOF_CASES["wall-and-earthwork"].points["line"]
    with built_gate(runtime, target, "wall-and-earthwork", elements) as built:
        line = set(product((front, front + 1), range(first, last + 1)))
        assert_built(built.now, built.walled(), line)
        behind = front + 2
        for z in range(first + 2, last - 1):
            was = [ground_height(built.before, x, z) for x in range(behind, behind + 15)]
            surface = [ground_height(built.now, x, z) for x in range(behind, behind + 15)]
            # Before the plan the column against the wall lies below its top.
            assert was[0] == crest - 2, (z, was)
            assert surface[0] == crest, (z, surface)
            steps = [higher - lower for lower, higher in zip(surface, surface[1:])]
            assert all(step in (0, 1) for step in steps), (z, surface)
            # What rose is the ground against the wall, and the hill behind it is as it was.
            assert surface[1:] == was[1:], (z, was, surface)
            # The wall and its coping stand over the ground that was brought up.
            assert ground_height(built.now, front + 1, z) == crest + 1, z
            assert ground_height(built.now, front - 2, z) == 0, z


def the_gate_case_of_a_wall_and_its_fill(runtime, target):
    """On flat ground the earthwork makes the ground behind the wall. It reaches the wall's top,
    from there only falls away from the face, at most a block for every two, and ends on the field.
    In front the ground is as it was."""
    elements = {"terrace": WALL, "grade": EARTHWORK}
    front, crest, first, last = 20, 4, 12, 35
    # The new ground lies over the back footing, where the earthwork would put rock under it. The
    # footing is the wall's, so a plan over the built wall warns that the earthwork skips it.
    skipped = ("AE5008",)
    with built_gate(runtime, target, "wall-and-fill", elements, skipped) as built:
        line = set(product((front, front + 1), range(first, last + 1)))
        assert_built(built.now, built.walled(), line)
        behind = front + 2
        away = range(behind, behind + 14)
        rows = range(first + 4, last - 3)
        ground = {(x, z): ground_height(built.now, x, z) for x in away for z in rows}
        for z in rows:
            assert all(ground_height(built.before, x, z) == 0 for x in away), z
            surface = [ground[x, z] for x in away]
            assert surface[0] == crest and surface[-1] == 0, (z, surface)
            steps = [higher - lower for lower, higher in zip(surface[1:], surface)]
            assert all(step in (0, 1) for step in steps), (z, surface)
            assert all(one + two <= 1 for one, two in zip(steps, steps[1:])), (z, surface)
            # No step along the wall either.
            if z + 1 in rows:
                assert all(abs(ground[x, z] - ground[x, z + 1]) <= 1 for x in away), z
            # The wall and its coping stand over the ground that was made.
            assert ground_height(built.now, front + 1, z) == crest + 1, z
            assert all(ground_height(built.now, x, z) == 0 for x in range(front - 6, front - 1)), z


def the_gate_case_of_a_quay_and_a_dam(runtime, target):
    """The quay's lake and the dam's reservoir stay where they are. The water that changes over the
    whole capture is what the dam takes the place of, and neither lets water round or under it."""
    points = PROOF_CASES["quay-and-dam"].points
    with built_gate(runtime, target, "quay-and-dam", {"quay": WALL, "dam": WALL}) as built:
        for name in ("quay", "dam"):
            assert "It holds water up to Y " in built.summaries[name], built.summaries
            assert "sealed_face, ends_tied" in built.summaries[name], built.summaries
        assert_holds(built.now)
        walled = built.walled()
        columns = columns_of(walled)
        (quay_x, quay_top, quay_first), (_, _, quay_last) = points["quay"]
        quay = set(product(range(quay_x, quay_x + 3), range(quay_first, quay_last + 1)))
        assert_stands(built.now, under_top(walled, quay))
        assert all(columns[column][-1] == quay_top + 1 for column in quay), columns
        (dam_x, dam_crest, dam_last), (_, _, dam_first) = points["dam"]
        dam = set(product(range(dam_x - 3, dam_x + 1), range(dam_first, dam_last + 1)))
        assert_stands(built.now, under_top(walled, {c for c in columns if c[1] >= t.QUAY_Z[1] + 2}))
        assert all(columns[column][-1] == dam_crest + 1 for column in dam), columns

        # Water from the lake, held at its level or below it, never comes behind the quay, and from
        # the reservoir never past the dam.
        lake = points["lake_level"]
        front = flood(built.now, (quay_x - 1, lake, quay_first), lake)
        assert front and max(x for x, _, _ in front) < quay_x, sorted(front)[-8:]
        reservoir = points["reservoir_level"]
        behind = flood(built.now, (dam_x - 4, reservoir, (dam_first + dam_last) // 2), reservoir)
        assert behind and max(x for x, _, _ in behind) < dam_x - 3, sorted(behind)[-8:]
        # Each wall is the bank along its own water.
        lake_cells = {at for at in water_of(built.now) if at[2] < 48}
        assert set(product((quay_x,), range(quay_first, quay_last + 1))) <= touching(
            lake_cells, walled
        )
        assert set(product((dam_x - 3,), range(t.DAM_Z[0] + 8, t.DAM_Z[1] - 7))) <= touching(
            water_of(built.now) - lake_cells, walled
        )


def of_bay(cells, bay):
    return {
        at: block
        for at, block in cells.items()
        if bay.x <= at[0] < bay.x + bay.width and bay.z <= at[2] < bay.z + wall_type_cases.ROW
    }


def the_gate_case_of_the_wall_types(runtime, target):
    """Each of the five built-in types, as a straight and as a slanted or bent wall, holds what its
    type is for. Every one stands on bearing, is built of its kit and passes the check."""
    every = wall_type_cases.bays()
    assert [(bay.type, bay.shape) for bay in every] == list(
        product(wall_type_cases.TYPES, wall_type_cases.SHAPES)
    )
    walls = {bay.name: WALL for bay in every}
    fills = {name: EARTHWORK for name in wall_type_cases.fills()}
    # As in `wall-and-fill`, the new ground lies over a back footing.
    skipped = ("AE5008",)
    with built_gate(runtime, target, "wall-types", walls | fills, skipped) as built:
        assert_holds(built.now)
        walled = built.walled()
        water = water_of(built.now)
        for bay in every:
            summary = built.summaries[bay.name]
            assert " Checked: wall_unbroken, wall_courses, wall_returns, " in summary, summary
            strings = shipped_kits.block_strings(shipped_kits.read(bay.kit))
            blocks = {shipped_kits.block_of(string)[0] for string in strings}
            changed = of_bay(walled, bay)
            own = {at: block for at, block in changed.items() if block in blocks}
            # Only the terraces change anything but their walls.
            earth = set(changed.values()) - blocks
            assert earth <= (EARTH if bay.type == "std_retaining" else set()), (bay.name, earth)
            stands = set(columns_of(own))
            if bay.type == "std_quay":
                # The coping past its face hangs over the water and stands on nothing.
                stands = {
                    column
                    for column, heights in columns_of(own).items()
                    if heights[0] <= wall_type_cases.surface(*column)
                }
            assert_stands(built.now, under_top(own, stands))
            JOBS[bay.type](bay, built, own, water)


def stations(bay):
    """The x of each station of a wall whose line runs east."""
    return range(bay.points[0][0], bay.points[-1][0] + 1)


def top_at(bay, own, x):
    """The top of the wall at a column of its line, which a slant may leave a block to one side."""
    aside = 0 if bay.shape == "straight" else 1
    heights = [at[1] for at in own if at[0] == x and abs(at[2] - bay.front(x)) <= aside]
    assert heights, (bay.name, x)
    return max(heights)


def turns_back(bay, own):
    """Whether the wall has blocks well behind its line at both of its ends. On a slant a return
    leaves square to the line, a block or two along from its end."""
    ends = (bay.points[0][0], bay.points[-1][0])
    return all(any(abs(at[0] - x) <= 2 and at[2] <= bay.front(x) - 3 for at in own) for x in ends)


def holds_a_terrace(bay, built, own, water):
    """The earthwork brings the ground behind the wall up to its top and down again to the field,
    and the returns close the ends."""
    crest = wall_type_cases.LINE_Y[bay.type]
    assert turns_back(bay, own), bay.name
    for x in stations(bay):
        front = bay.front(x)
        assert top_at(bay, own, x) == crest + 1, (bay.name, x)
        assert ground_height(built.now, x, bay.z + 2) == 0, (bay.name, x)
        assert ground_height(built.now, x, front + 4) == 0, (bay.name, x)
    # Between the returns, behind the wall.
    for x in stations(bay)[3:-3]:
        behind = bay.front(x) - 3
        assert ground_height(built.before, x, behind) == 0, (bay.name, x)
        assert ground_height(built.now, x, behind) == crest, (bay.name, x)


def holds_a_mound(bay, built, own, water):
    """The wall stands over the foot of the mound and turns back at both ends."""
    top = wall_type_cases.LINE_Y[bay.type] + 1
    assert turns_back(bay, own), bay.name
    for x in stations(bay):
        front = bay.front(x)
        assert top_at(bay, own, x) == top, (bay.name, x)
        assert ground_height(built.now, x, front + 4) == 0, (bay.name, x)
    crown = ground_height(built.now, bay.center, bay.z + 14)
    assert crown > top, (bay.name, crown)


def edges_a_lake(bay, built, own, water):
    """The lake lies against the face along the whole wall. On a slant a block of its bed may show
    between them."""
    level = wall_type_cases.LAKE_LEVEL
    for x in stations(bay)[1:-1]:
        front = bay.front(x)
        assert any(
            (x, level, z) in water and {(x, level, z - 1), (x, level, z - 2)} & own.keys()
            for z in range(front, front + 3)
        ), (bay.name, x)
        assert top_at(bay, own, x) == wall_type_cases.SHORE_Y + 1, (bay.name, x)


def holds_a_reservoir(bay, built, own, water):
    """The reservoir stands against the back of the wall, at its full level along the middle of the
    valley, and the front is dry. On a slant a block of its bed may show between them."""
    level = wall_type_cases.RESERVOIR_LEVEL
    assert_no_ground_pockets(own, wall_type_cases.surface)
    if bay.shape == "shaped":
        held = set(built.formations[bay.name])
        for x in (127, 129, 143, 145):
            for z in (80, 81):
                y = wall_type_cases.surface(x, z)
                assert (x, y, z) in own, (x, y, z)
                assert (x, z, y, 0, 15) in held, (x, z, y)
        # The footing comes up through the slits, including at its outermost edge.
        for x in (125, 147):
            for z in (80, 81, 82):
                at = (x, wall_type_cases.surface(x, z), z)
                assert at in own, (at, built.now[at])
                assert (x, z, at[1], 0, 15) in held, at
        for x in range(134, 139):
            at = (x, wall_type_cases.surface(x, 82), 82)
            assert built.now[at] == built.before[at], (at, built.now[at])
    for x in range(bay.center - 6, bay.center + 7):
        front = bay.front(x)
        behind = max(z for z in range(bay.z, front) if (x, level, z) in water)
        assert {(x, level, behind + 1), (x, level, behind + 2)} & own.keys(), (bay.name, x, behind)
    for x in stations(bay):
        assert top_at(bay, own, x) == wall_type_cases.DAM_TOP + 1, (bay.name, x)
    past = [
        at
        for at in water
        if bay.x <= at[0] < bay.x + bay.width
        and bay.z <= at[2] < bay.z + wall_type_cases.ROW
        and at[2] > bay.front(at[0])
    ]
    assert not past, (bay.name, sorted(past)[:8])


def stands_free(bay, built, own, water):
    """The wall stands three blocks and its coping over the ground, which is the same on both sides.
    The straight one steps up its hill and the other turns the corner of its yard."""
    if bay.shape == "straight":
        tops = []
        for x in stations(bay):
            front = bay.front(x)
            sides = {ground_height(built.now, x, z) for z in (front - 1, front + 1)}
            assert len(sides) == 1, (bay.name, x, sides)
            tops.append(top_at(bay, own, x))
            assert tops[-1] == sides.pop() + 4, (bay.name, x, tops)
        assert tops == sorted(tops) and tops[0] < tops[-1], (bay.name, tops)
        assert all(higher - lower <= 1 for lower, higher in zip(tops, tops[1:])), (bay.name, tops)
        return
    (west, north), (_, south), (east, _) = bay.points
    heights = columns_of(own)
    legs = [(west, z) for z in range(north, south - 6)]
    legs += [(x, south) for x in range(west + 7, east + 1)]
    assert all(heights[column][-1] == 4 for column in legs), (bay.name, heights)


JOBS = {
    "std_retaining": holds_a_terrace,
    "std_headwall": holds_a_mound,
    "std_quay": edges_a_lake,
    "std_dam": holds_a_reservoir,
    "std_barrier": stands_free,
}


WALL_GATE_CHECKS = (
    the_gate_case_of_a_hollow_wall,
    the_gate_case_of_a_wall_and_its_earthwork,
    the_gate_case_of_a_wall_and_its_fill,
    the_gate_case_of_a_quay_and_a_dam,
    the_gate_case_of_the_wall_types,
)
