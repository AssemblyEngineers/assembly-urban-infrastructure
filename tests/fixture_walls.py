"""The kind `wall` against the real runtime, on ground shaped for each case.

Each plan is written into the capture, so that the next solve sees what the last one built. What a
plan leaves in the world is judged here without the extension's own check: every column that holds
wall blocks is whole down to the ground under it, and that ground is rock three blocks deep.
"""

import os
import shutil

import shipped_kits
from fixture_acceptance import STRUCTURE_FILES, accept_solution
from fixture_ae import approved, run, solve_stale
from fixture_bridge import TREE_STATES, tree
from fixture_capture import AIR, MIN_Y, planned_cells, save_capture
from fixture_kits import with_hand_built
from fixture_publication import private_site
from fixture_road import ROAD_FILES
from fixture_tunnels import FILLED, ROADS, Ground, differences, earthwork
from fixture_wall import cells_of_capture
from proof import real
from proof import terrain as t
from proof.catalog import REAL_CUTS
from proof.terrain import SOIL_DEPTH, TERRAINS, Land, block_state, registry

# The highest cell of a shaped ground.
TOP = 31
ROCK = {"minecraft:stone", "minecraft:bedrock"}
# What is no ground for a wall to stand on, and leaves a column with a gap where it lies in one.
OPEN = {"minecraft:air", "minecraft:water", "minecraft:oak_leaves", "minecraft:oak_log"}
# What a ground of a case may lack: the road kit's blocks and the water that an earthwork's guard
# names.
UNSEEN = ("minecraft:gray_concrete", "minecraft:smooth_stone", "minecraft:water")
# The rock and soil of a real cut, its ores aside, and what grows or flows on them. A cut also
# holds what was built in the world, which is no ground for a case to judge a wall on.
NATURAL = frozenset(
    "minecraft:" + name
    for name in (
        "amethyst_block andesite bedrock budding_amethyst calcite clay deepslate diorite dirt"
        " granite grass_block gravel magma_block moss_block obsidian sand smooth_basalt stone tuff"
    ).split()
)
GROWING = frozenset(
    "minecraft:" + name
    for name in (
        "air amethyst_cluster azalea big_dripleaf big_dripleaf_stem bubble_column cave_air"
        " cave_vines cave_vines_plant fern flowering_azalea glow_lichen grass lava moss_carpet"
        " red_tulip seagrass small_dripleaf spore_blossom tall_grass tall_seagrass vine water"
    ).split()
)


def design(box):
    low, high = (", ".join(map(str, corner)) for corner in box)
    return (
        "site wall_cases {\n"
        "  language = 1\n"
        '  uses = ["earthworks", "urban_infrastructure", "roadfixture"]\n'
        '  dimension = "minecraft:overworld"\n'
        f"  bounds = {{ min = [{low}] max = [{high}] }}\n"
        "}\n"
    )


def wall(name, path, *members):
    points = ", ".join("[" + ", ".join(map(str, point)) + "]" for point in path)
    lines = (f"path = [{points}]", *members)
    return f"wall {name} {{\n" + "".join(f"  {line}\n" for line in lines) + "}\n"


def shaped(chunks, surface, shape=None):
    """A capture of flat or sloped ground of `chunks` in x and z, stone under three blocks of
    soil, and its box."""
    land = Land(*chunks)
    land.ground(surface)
    if shape:
        shape(land)
    box = ((0, MIN_Y, 0), (16 * chunks[0] - 1, TOP, 16 * chunks[1] - 1))
    return land.snapshot(), box


class Cased:
    """A site of walls over one capture."""

    def __init__(self, ae, site, capture, box):
        self.ae, self.site = ae, site
        for file in site.glob("*.ae"):
            if file.is_file():
                file.unlink()
        (site / "site.ae").write_text(design(box))
        listed = registry(capture, UNSEEN)
        listed["blocks"] |= shipped_kits.registry()
        for name, states in TREE_STATES.items():
            entry = listed["blocks"].get("minecraft:" + name)
            if entry:
                entry["states"] = states
        self.inputs = (
            "--registry",
            save_capture(site / ".ae/registry", listed),
            "--snapshot",
            save_capture(site / ".ae/snapshots", capture),
        )
        self.start = cells_of_capture(site, self.inputs[3])
        self.designs = {}

    def write(self, file, text, elements, members=STRUCTURE_FILES):
        """Write a design file that declares `elements`."""
        (self.site / file).write_text(text)
        for name in elements:
            self.designs[name] = (file, members)

    def now(self):
        return cells_of_capture(self.site, self.inputs[3])

    def solve(self):
        """Solve and accept what is pending, and give each summary by element."""
        results = approved(self.ae, self.site, self.inputs, solve_stale(self.ae, self.site, self.inputs))
        for name, result in results.items():
            assert result["outcome"] == "done", (name, result["report"]["summary"])
            file, members = self.designs[name]
            accept_solution(self.site, result, name, members, file)
        return {name: result["report"]["summary"] for name, result in results.items()}

    def stopped(self):
        """Solve what is pending, which has to stop, and give the reason."""
        event = run(self.ae, self.site, "solve", "--stale", *self.inputs, expect=1)[-1]
        result = event["result"]
        assert result["outcome"] == "stopped" and result["files"] == [], event
        return result["report"]["summary"]

    def planned(self, *allowed):
        """Plan with no finding but that an element writes nothing and those of `allowed`, and give
        the content that each planned cell gets."""
        event = run(self.ae, self.site, "plan", *self.inputs)[-1]
        assert event["event"] == "finished", event
        codes = {found["code"] for found in event["findings"]}
        assert codes <= {"AE5007", *allowed}, event["findings"]
        placed = {}
        before = self.now()
        for cell in planned_cells(self.site / event["path"]):
            at = tuple(cell["at"])
            assert cell["from"]["block"] == before[at]["block"], (at, cell, before[at])
            placed[at] = cell.get("to", AIR)
        return placed

    def plan(self, *allowed):
        """Plan as `planned` does, write it into the capture and give the block of each cell."""
        placed = self.planned(*allowed)
        if placed:
            self.inputs = with_hand_built(self.site, self.inputs, placed)
        return {at: content["block"] for at, content in placed.items()}

    def build(self, *allowed):
        """Solve, plan, and solve and plan again, which has to change nothing and may have the
        findings of `allowed`. Give the summaries of the first solve and what the first plan
        placed."""
        summaries = self.solve()
        placed = self.plan()
        self.solve()
        again = self.plan(*allowed)
        assert not again, sorted(again)[:8]
        return summaries, placed


def columns_of(cells):
    """The heights at which `cells` holds a block of a wall, by column."""
    columns = {}
    for (x, y, z), block in cells.items():
        if block not in OPEN:
            columns.setdefault((x, z), []).append(y)
    return {column: sorted(heights) for column, heights in columns.items()}


def assert_stands(now, placed, bears=ROCK.__contains__):
    """Every column that the wall was placed in is whole from its lowest block to its highest, and
    what is under it is rock three blocks deep, or what else `bears` takes."""
    for (x, z), heights in columns_of(placed).items():
        low, high = heights[0], heights[-1]
        hollow = [y for y in range(low, high + 1) if now[x, y, z]["block"] in OPEN]
        # A column of a kit's parts, such as a parapet on the coping, stands on the wall under it.
        assert not hollow, ((x, z), hollow, heights)
        under = [now[x, y, z]["block"] for y in range(low - 3, low)]
        assert all(bears(block) for block in under), ((x, low, z), under)


def built_cells(placed):
    return {at: block for at, block in placed.items() if block not in OPEN}


def the_three_types_on_the_steep_cut(runtime, target):
    """Each of the three types solves on the steep cut and passes the check. The retaining wall
    closes the hollow behind it with its returns and goes down through the pocket of soil."""
    terrain = TERRAINS["cut"]
    with private_site(target) as site:
        case = Cased(runtime / "ae", site, terrain.snapshot(), terrain.box)
        case.write(
            "walls.ae",
            wall("hollow", [(23, 10, 16), (23, 10, 31)], "top = line")
            + wall("head", [(23, 10, 44), (23, 10, 54)], "type = std_headwall", "top = line")
            + wall("fence", [(23, 10, 60), (23, 10, 72)], "type = std_barrier", "top = line"),
            ("hollow", "head", "fence"),
        )
        summaries, placed = case.build()
        for name, summary in summaries.items():
            assert " Checked: wall_unbroken, wall_courses, wall_returns, " in summary, summary
        assert "hollow stays open" not in summaries["hollow"], summaries
        now = case.now()
        built = built_cells(placed)
        assert_stands(now, built)
        heights = columns_of(built)
        # The returns close the hollow behind both ends.
        for z in (16, 31):
            assert all((x, z) in heights for x in (25, 26, 27)), sorted(heights)
        # Where the pocket of soil lies under its crust, the wall goes through it to the rock.
        assert heights[23, 23][0] < -6, heights[23, 23]
        # The barrier stands free: nothing of it lies behind it.
        assert not [at for at in built if at[2] >= 60 and at[0] > 25], sorted(built)[:8]


def a_wall_across_a_dip(runtime, target):
    """A wall across a dip goes down to bearing in the dip."""

    def surface(x, _z):
        return -6 if 12 <= x <= 18 else 0

    capture, box = shaped((3, 2), surface)
    with private_site(target) as site:
        case = Cased(runtime / "ae", site, capture, box)
        case.write("walls.ae", wall("dyke", [(4, 0, 16), (28, 0, 16)], "top = line"), ("dyke",))
        _, placed = case.build()
        built = built_cells(placed)
        assert_stands(case.now(), built)
        heights = columns_of(built)
        assert heights[15, 16][0] == -6 - SOIL_DEPTH + 1, heights[15, 16]
        assert heights[6, 16][0] > -6, heights[6, 16]
        assert set(range(4, 29)) <= {x for x, z in heights if z == 16}, sorted(heights)


def a_top_that_follows_the_ground_and_one_of_a_height(runtime, target):
    """`top = crest` and `top_height = 4` give different tops on one line."""

    def surface(x, _z):
        return min(3, max(0, (x - 6) // 6))

    capture, box = shaped((3, 2), surface)
    line = [(4, 0, 16), (28, 0, 16)]
    tops = {}
    for name, member in (("crest", "top = crest"), ("height", "top_height = 4")):
        with private_site(target) as site:
            case = Cased(runtime / "ae", site, capture, box)
            case.write("walls.ae", wall("dyke", line, member), ("dyke",))
            _, placed = case.build()
            assert_stands(case.now(), built_cells(placed))
            heights = columns_of(built_cells(placed))
            tops[name] = [heights[x, 16][-1] for x in range(4, 29)]
    # The coping is one block over the wall's top.
    assert tops["crest"] == [surface(x, 16) + 1 for x in range(4, 29)], tops
    assert tops["height"] == [5] * 25, tops


def an_earthwork_slopes_away_from_the_face(runtime, target):
    """An earthwork that lists the wall in `fits` brings the ground up to the wall's top behind it
    and slopes it away from the face, and solving again with the wall built changes nothing."""
    capture, box = shaped((3, 5), lambda _x, _z: 0)
    with private_site(target) as site:
        case = Cased(runtime / "ae", site, capture, box)
        case.write(
            "walls.ae", wall("dyke", [(23, 0, 32), (23, 0, 48)], "top_height = 4"), ("dyke",)
        )
        case.write(
            "grade.ae",
            "earthwork grade {\n"
            "  areas = [{ box = { min = [16, -8, 24] max = [42, 24, 56] } }]\n"
            "  cut_slope = 1\n  fill_slope = 1\n  replant = none\n"
            "  fits = [dyke]\n}\n",
            ("grade",),
            "solved",
        )
        # Solved over the built wall, the earthwork would lay rock into the soil under its fill,
        # leaves the footing that stands there and says so.
        case.build("AE5008")
        now = case.now()

        def surface(x, z):
            return max(y for y in range(-8, TOP + 1) if now[x, y, z]["block"] not in OPEN)

        for z in range(36, 45):
            behind = [surface(x, z) for x in range(25, 31)]
            assert behind == [4, 3, 2, 1, 0, 0], (z, behind)
        # The returns stay, with their coping, inside the ground that was brought up.
        assert surface(27, 32) == 5 and surface(27, 48) == 5, (surface(27, 32), surface(27, 48))
        # The front stays as it was, and the wall has its coping at the top.
        assert surface(21, 40) == 0, surface(21, 40)
        assert surface(23, 40) == 5 and surface(24, 40) == 5, (surface(23, 40), surface(24, 40))


def an_earthwork_keeps_the_ground_under_a_wall(runtime, target):
    """An earthwork that cuts a basin beside a wall of each type, with the wall in its `fits`, leaves
    every column of the wall on its ground, and solving both again changes nothing."""
    capture, box = shaped((4, 5), lambda _x, _z: 0)
    basin = (
        "landform basin { shape = bowl\n"
        "  points = [[20, 0, 30], [34, 0, 30], [34, 0, 50], [20, 0, 50]] height = 7 }\n"
        "earthwork grade {\n"
        "  areas = [{ box = { min = [8, -20, 16] max = [58, 24, 66] } }]\n"
        "  cut_slope = 1\n  fill_slope = 1\n  replant = none\n"
        "  fits = [basin, fence]\n}\n"
    )
    for kind in ("std_retaining", "std_barrier"):
        with private_site(target) as site:
            case = Cased(runtime / "ae", site, capture, box)
            path = [(30, 0, 34), (30, 0, 46)]
            case.write("walls.ae", wall("fence", path, f"type = {kind}"), ("fence",))
            case.write("grade.ae", basin, ("grade",), "solved")
            _, placed = case.build()
            now = case.now()
            # A block that the plan writes and that is no ground is the wall's.
            columns = columns_of(
                {
                    at: block
                    for at, block in built_cells(placed).items()
                    if block not in ROCK | {"minecraft:dirt", "minecraft:grass_block"}
                }
            )
            assert len(columns) >= 13, (kind, sorted(columns))
            for (x, z), heights in columns.items():
                under = now[x, heights[0] - 1, z]["block"]
                assert under not in OPEN, (kind, (x, heights[0], z), under)


def an_earthwork_leaves_an_even_hillside_beside_a_barrier(runtime, target):
    """A barrier has the same ground on both sides, so an earthwork that fits it on an even
    hillside changes nothing, straight down it or across. That is so at 1 in 2 with slopes of 1/2,
    and at 1 in 3, 4 and 8 with the default slopes."""
    ground = ROCK | {"minecraft:dirt", "minecraft:grass_block", "minecraft:air"}
    down, across = [(14, 0, 32), (48, 0, 32)], [(32, 0, 14), (32, 0, 48)]
    for run, slope in ((2, "1/2"), (3, ""), (4, ""), (8, "")):
        capture, box = shaped((4, 4), lambda x, _z, run=run: (30 - x) // run)
        slopes = f"  cut_slope = {slope}\n  fill_slope = {slope}\n" if slope else ""
        for path in (down, across):
            with private_site(target) as site:
                case = Cased(runtime / "ae", site, capture, box)
                case.write("walls.ae", wall("dyke", path, "type = std_barrier"), ("dyke",))
                case.write(
                    "grade.ae",
                    "earthwork grade {\n"
                    "  areas = [{ box = { min = [4, -20, 4] max = [59, 24, 59] } }]\n"
                    f"{slopes}  replant = none\n  fits = [dyke]\n}}\n",
                    ("grade",),
                    "solved",
                )
                _, placed = case.build()
                moved = {at: block for at, block in placed.items() if block in ground}
                assert placed and not moved, (run, path, len(moved), sorted(moved)[:8])


def a_coped_wall_climbs_a_slant_and_a_bend(runtime, target):
    """A wall whose coping stands out past it solves where its top steps on a slant, and where it
    steps round a bend, where the coping of a station lies in columns that are next to none under
    its own top."""
    capture, box = shaped((3, 3), lambda x, _z: max(0, (x - 6) // 5))
    with private_site(target) as site:
        case = Cased(runtime / "ae", site, capture, box)
        capped = "wall_type capped { part = wall coping = coping coping_out = 1 }\n"
        case.write(
            "walls.ae",
            capped + wall("dyke", [(6, 0, 12), (30, 0, 22)], "type = capped"),
            ("dyke",),
        )
        _, placed = case.build()
        assert placed

    capture, box = shaped((3, 3), lambda _x, _z: 0)
    with private_site(target) as site:
        case = Cased(runtime / "ae", site, capture, box)
        capped = (
            "wall_type capped { part = wall thick = 2 coping = coping coping_out = 1 returns = 0 }\n"
        )
        path = [(10, 4, 12), (22, 6, 12), (22, 8, 24)]
        members = ("radius = [4]", "type = capped", "top = line")
        case.write("walls.ae", capped + wall("dyke", path, *members), ("dyke",))
        _, placed = case.build()
        assert_stands(case.now(), columns_of_the_ground(placed))


def columns_of_the_ground(placed):
    """The blocks of `placed` in the columns that reach the ground, which leaves out a coping that
    overhangs."""
    built = built_cells(placed)
    footed = {(x, z) for x, y, z in built if y <= 0}
    return {at: block for at, block in built.items() if (at[0], at[2]) in footed}


def top_steps(placed, coping="minecraft:smooth_stone"):
    """The heights of the top, by column, of a wall whose coping reaches no farther than it does,
    and the steps between columns that share a side."""
    tops = {}
    for (x, y, z), block in placed.items():
        if block == coping:
            tops[x, z] = max(y, tops.get((x, z), y))
    steps = [
        abs(height - tops[beside])
        for (x, z), height in tops.items()
        for beside in ((x + 1, z), (x, z + 1))
        if beside in tops
    ]
    return tops, steps


SHAPES = {
    "straight": ([(6, 0, 16), (30, 0, 16)], ()),
    "slant": ([(6, 0, 10), (28, 0, 24)], ()),
    "curve": ([(6, 0, 10), (22, 0, 10), (22, 0, 28)], ("radius = [6]",)),
    "climb": ([(6, 0, 16), (30, 4, 16)], ("top = line",)),
}


def walls_that_move_and_go(runtime, target):
    """A wall on a straight line, a slant, a curve and a climb is built, moved, moved back and then
    taken out of the design. What stands after a move is the wall and nothing of the old one, and a
    design without the wall plans nothing and leaves it standing."""
    capture, box = shaped((3, 3), lambda _x, _z: 0)
    for shape, (path, members) in SHAPES.items():
        moved = [(x, y, z + 6) for x, y, z in path]
        with private_site(target) as site:
            case = Cased(runtime / "ae", site, capture, box)
            case.write("walls.ae", wall("dyke", path, *members), ("dyke",))
            _, placed = case.build()
            assert_stands(case.now(), built_cells(placed))
            first = case.now()

            case.write("walls.ae", wall("dyke", moved, *members), ("dyke",))
            case.build()
            there = case.now()
            stands = {at: there[at]["block"] for at in there if there[at] != case.start[at]}
            assert_stands(there, built_cells(stands))
            assert {z for _, _, z in stands} != {z for _, _, z in built_cells(placed)}, shape

            case.write("walls.ae", wall("dyke", path, *members), ("dyke",))
            case.build()
            assert case.now() == first, (shape, differences(case.now(), first))

            # Taken out of the design with what its solve saved, it plans nothing and stays.
            (site / "walls.ae").unlink()
            for file in (site / "data").glob("*/dyke.*"):
                file.unlink()
            for folder in (site / "data/stores").glob("*/dyke"):
                shutil.rmtree(folder)
            assert case.plan() == {}, shape
            assert case.now() == first, shape

    # A line that climbs round a sharp bend, where stations some way apart have columns side by
    # side. The top takes the steps of a climbing deck.
    with private_site(target) as site:
        case = Cased(runtime / "ae", site, capture, box)
        thick = "wall_type thick { part = wall thick = 4 coping = coping returns = 0 }\n"
        path = [(10, 4, 30), (22, 6, 30), (22, 8, 18)]
        members = ("radius = [1]", "type = thick", "top = line")
        case.write("walls.ae", thick + wall("dyke", path, *members), ("dyke",))
        _, placed = case.build()
        assert_stands(case.now(), built_cells(placed))
        tops, steps = top_steps(built_cells(placed))
        # From the line's height to the line's height, and the coping over it.
        assert min(tops.values()) == 5 and max(tops.values()) == 9, sorted(set(tops.values()))
        assert max(steps) == 1, sorted(steps)[-8:]


def differences(one, other):
    return [(at, one[at], other[at]) for at in sorted(one) if one[at] != other[at]][:8]


def each_type_with_each_shipped_kit(runtime, target):
    """The three types build with both kits that ship, of the blocks of the kit."""
    capture, box = shaped((3, 4), lambda _x, _z: 0)
    types = ("std_retaining", "std_headwall", "std_barrier")
    for kit in shipped_kits.NAMES:
        with private_site(target) as site:
            (site / "data/kits").mkdir(parents=True, exist_ok=True)
            shutil.copyfile(shipped_kits.KITS / (kit + ".aekit"), site / f"data/kits/{kit}.aekit")
            case = Cased(runtime / "ae", site, capture, box)
            text, names = "", []
            for at, type_name in enumerate(types):
                z = 10 + 20 * at
                members = (f"type = {type_name}", f'kit = "kits/{kit}.aekit"')
                name = type_name.removeprefix("std_")
                text += wall(name, [(6, 0, z), (30, 0, z)], *members)
                names.append(name)
            case.write("walls.ae", text, names)
            _, placed = case.build()
            assert_stands(case.now(), built_cells(placed))
            strings = shipped_kits.block_strings(shipped_kits.read(kit))
            blocks = {shipped_kits.block_of(string)[0] for string in strings}
            assert set(built_cells(placed).values()) <= blocks, set(built_cells(placed).values())


# A std_dam, but with a footing that reaches 1 past its foot and stands higher than the soil is deep.
WIDE_DAM = """wall_type deep_dam {
  part = wall
  thick = 4
  batter = 1/2
  batter_back = 1/8
  top = line
  coping = coping
  footing = footing
  footing_out = 1
  footing_deep = 4
  returns = 0
}
"""


def assert_no_ground_pockets(placed, surface):
    """Read the wall from above. A patch of ground over the footing must lead out, and even
    where it leads out there must be no short slit along the wall."""
    tops = {column: heights[-1] for column, heights in columns_of(placed).items()}
    for x, z in sorted(tops):
        if tops[x, z] < surface(x, z):
            continue
        gap = []
        for along in (x + 1, x + 2, x + 3):
            if (along, z) not in tops:
                break
            if tops[along, z] >= surface(along, z):
                assert not gap, ("short slit in the footing", gap)
                break
            gap.append((along, z))

    xs, zs = zip(*tops)
    ground = {
        (x, z)
        for x in range(min(xs) - 1, max(xs) + 2)
        for z in range(min(zs) - 1, max(zs) + 2)
        if tops.get((x, z), MIN_Y) < surface(x, z)
    }
    waiting = [(min(xs) - 1, min(zs) - 1)]
    while waiting:
        x, z = waiting.pop()
        if (x, z) in ground:
            ground.remove((x, z))
            waiting.extend(((x - 1, z), (x + 1, z), (x, z - 1), (x, z + 1)))
    assert not ground, ("ground inside the footing", sorted(ground)[:12])


def a_footing_is_one_body_with_the_foot_of_its_wall(runtime, target):
    """Across a dam on level ground, in both kits, no column of blocks is lower than both columns
    beside it, so no slot of ground is left between the foot of the wall and its footing."""
    capture, box = shaped((3, 4), lambda _x, _z: 0)
    for kit in shipped_kits.NAMES:
        with private_site(target) as site:
            (site / "data/kits").mkdir(parents=True, exist_ok=True)
            shutil.copyfile(shipped_kits.KITS / (kit + ".aekit"), site / f"data/kits/{kit}.aekit")
            case = Cased(runtime / "ae", site, capture, box)
            text = WIDE_DAM
            for name, type_name, z in (("dam", "std_dam", 16), ("deep", "deep_dam", 44)):
                members = (f"type = {type_name}", f'kit = "kits/{kit}.aekit"', "holds = nothing")
                text += wall(name, [(6, 8, z), (30, 8, z)], *members)
            case.write("walls.ae", text, ("dam", "deep"))
            _, placed = case.build()
            built = built_cells(placed)
            assert_stands(case.now(), built)
            assert_no_ground_pockets(built, lambda _x, _z: 0)
            tops = {column: heights[-1] for column, heights in columns_of(built).items()}
            for x in range(6, 31):
                across = sorted(z for column_x, z in tops if column_x == x)
                for z in range(across[0] + 1, across[-1]):
                    beside = [tops.get((x, at), MIN_Y) for at in (z - 1, z + 1)]
                    # The two walls have open ground between them.
                    if 24 <= z <= 36:
                        continue
                    assert tops.get((x, z), MIN_Y) >= min(beside), (kit, x, z, beside)


def dams_across_stepped_valleys(runtime, target):
    """A slant, a bend and two bends. Read the whole outline in both kits, on sides that climb
    one, two and three blocks at a time. The dam on the slant also stands in water."""
    paths = (
        ("slant", ((10, 3), (38, -3))),
        ("bend", ((10, 3), (24, -4), (38, 3))),
        ("twice", ((10, 3), (20, -2), (28, -2), (38, 3))),
    )
    for step in (1, 2, 3):

        def surface(x, _z):
            return min(10, step * max(0, (abs(x - 24) - 6 + step - 1) // step))

        def river(land):
            land.water((18, 30), (7, 17), 1, lambda _x, _z: -2)

        capture, box = shaped((3, 5), surface, river)
        with private_site(target) as site:
            case = Cased(runtime / "ae", site, capture, box)
            text = ""
            for index, (name, points) in enumerate(paths):
                kit = shipped_kits.NAMES[(step + index) % 2]
                path = [(x, 8, 12 + 24 * index + z) for x, z in points]
                text += wall(
                    name, path, "type = std_dam", f'kit = "urban_infrastructure:kits/{kit}.aekit"'
                )
            case.write("walls.ae", text, [name for name, _ in paths])
            _, placed = case.build()
            built = built_cells(placed)
            now = case.now()
            assert_stands(now, built)
            for index, _ in enumerate(paths):
                own = {at: block for at, block in built.items() if at[2] // 24 == index}
                assert_no_ground_pockets(own, surface)
            wet = {
                at for at, content in case.start.items() if content["block"] == "minecraft:water"
            }
            assert any(at[1] == 0 and at[2] >= 13 for at in wet & built.keys()), step
            assert all(now[at] == case.start[at] for at in wet - built.keys()), step


def a_bent_dam_over_humps(runtime, target):
    """The outer row of a dam's footing crosses humps of three, six and twelve columns and
    runs under the ground again at the end. Only the short stretch inside the row comes up."""
    humps = (range(17, 20), range(24, 30), range(35, 47), range(52, 54))
    short = range(14, 16)

    def shape(land):
        for run in (*humps, short):
            land.fill((run.start, run.stop - 1), (0, 0), (20, 21), t.DIRT)
            land.fill((run.start, run.stop - 1), (1, 1), (20, 21), t.GRASS)

    capture, box = shaped((4, 2), lambda _x, _z: 0, shape)
    with private_site(target) as site:
        case = Cased(runtime / "ae", site, capture, box)
        path = [(4, 8, 20), (12, 8, 14), (53, 8, 14)]
        case.write("walls.ae", wall("dam", path, "type = std_dam", "holds = nothing"), ("dam",))
        _, placed = case.build()
        built = built_cells(placed)
        now = case.now()
        assert_stands(now, built)
        for run in humps:
            for x in run:
                assert (x, 0, 21) in built, x
                assert now[x, 1, 21] == case.start[x, 1, 21], x
        for x in short:
            assert (x, 1, 21) in built, x


def a_wall_through_a_pond_and_a_tree(runtime, target):
    """A wall fells the tree in its way and stands in a pond that lies on both sides of it."""

    def shape(land):
        land.water((14, 22), (12, 20), 0, lambda _x, _z: -3)
        for at, block in (tree(8, 16, 0, 6) | tree(8, 26, 0, 6)).items():
            x, y, z = at
            properties = TREE_STATES[block]["default"] | (
                {"distance": "1"} if block == "oak_leaves" else {}
            )
            land.column(x, z, y, y, block_state("minecraft:" + block, **properties))

    capture, box = shaped((3, 3), lambda _x, _z: 0, shape)
    with private_site(target) as site:
        case = Cased(runtime / "ae", site, capture, box)
        case.write("walls.ae", wall("dyke", [(6, 0, 16), (30, 0, 16)], "top_height = 2"), ("dyke",))
        summaries, placed = case.build()
        assert " It fells 1 tree." in summaries["dyke"], summaries
        now = case.now()
        built = built_cells(placed)
        assert_stands(now, built)
        # In the pond it goes down through the bed of gravel to the rock.
        assert columns_of(built)[18, 16][0] == -3, columns_of(built)[18, 16]
        # No water changes but where a block of the wall stands.
        for at, content in case.start.items():
            if content["block"] == "minecraft:water" and at not in built:
                assert now[at] == content, (at, now[at])
        assert now[8, 8, 16]["block"] == "minecraft:air", now[8, 8, 16]
        assert now[8, 6, 26]["block"] == "minecraft:oak_log", now[8, 6, 26]


def a_wall_that_would_be_all_that_holds_water_stops(runtime, target):
    """A wall whose own blocks would take the place of the whole bank between water and an open cell
    beyond stops. One that leaves some of the bank solves."""
    barrier = ("type = std_barrier", "top_height = 2")

    # A pond with a pit behind its bank: the wall's line is all the bank there is, or the pond
    # reaches the line and the pit starts behind it.
    for last in (20, 21):

        def pit(land, last=last):
            land.water((8, 28), (12, last), 0, lambda _x, _z: -3)
            land.fill((8, 28), (-2, 0), (22, 28), AIR)

        capture, box = shaped((3, 3), lambda _x, _z: 0, pit)
        with private_site(target) as site:
            case = Cased(runtime / "ae", site, capture, box)
            case.write("walls.ae", wall("dyke", [(6, 0, 21), (30, 0, 21)], *barrier), ("dyke",))
            reason = case.stopped()
            assert reason.startswith("The wall dyke would hold the water at "), (last, reason)
            assert "takes a type with holds = water" in reason, reason

    def one_block_left(land):
        land.water((8, 28), (12, 19), 0, lambda _x, _z: -3)
        land.fill((8, 28), (-2, 0), (22, 28), AIR)

    def two_ponds(land):
        land.water((8, 28), (12, 18), 0, lambda _x, _z: -3)
        land.fill((8, 28), (-1, 0), (22, 28), AIR)
        land.water((8, 28), (22, 28), -2, lambda _x, _z: -5)

    def falls(_x, z):
        return 0 if z <= 22 else max(22 - z, -8)

    def on_a_slope(land):
        land.water((8, 28), (12, 19), 0, lambda _x, _z: -3)

    for surface, shape, line in (
        (lambda _x, _z: 0, one_block_left, 21),
        (lambda _x, _z: 0, two_ponds, 20),
        (falls, on_a_slope, 22),
    ):
        capture, box = shaped((3, 3), surface, shape)
        with private_site(target) as site:
            case = Cased(runtime / "ae", site, capture, box)
            path = [(10, 0, line), (26, 0, line)]
            case.write("walls.ae", wall("dyke", path, *barrier), ("dyke",))
            _, placed = case.build()
            assert placed, line

    # A wall along the edge of a terrace, whose returns run back through the bank toward the pond.
    # The bank stays on both sides of each. Behind a single block of it the footing takes that
    # block, and the wall is all the bank there is.
    for left in (1, 2, 3, 4):

        def behind(land, last=22 - left):
            land.water((8, 28), (12, last), 0, lambda _x, _z: -3)

        capture, box = shaped((3, 3), lambda _x, z: 0 if z <= 24 else -4, behind)
        with private_site(target) as site:
            case = Cased(runtime / "ae", site, capture, box)
            members = ("type = std_retaining", "top_height = 2")
            case.write("walls.ae", wall("dyke", [(12, 0, 24), (28, 0, 24)], *members), ("dyke",))
            if left > 1:
                case.solve()
            else:
                reason = case.stopped()
                assert reason.startswith("The wall dyke would hold the water at "), reason

    # A wall that runs from a pond to a ditch holds nothing back along itself.
    def between(land):
        land.water((8, 28), (12, 19), 0, lambda _x, _z: -3)
        land.fill((8, 28), (-2, 0), (28, 34), AIR)

    capture, box = shaped((3, 3), lambda _x, _z: 0, between)
    for kind in ("std_retaining", "std_headwall"):
        with private_site(target) as site:
            case = Cased(runtime / "ae", site, capture, box)
            members = (f"type = {kind}", "top_height = 2")
            case.write("walls.ae", wall("dyke", [(18, 0, 20), (18, 0, 27)], *members), ("dyke",))
            case.solve()


def a_wall_under_a_road_leaves_the_road(runtime, target):
    """A wall that carries a road ends directly under its deck and changes no block of it."""
    capture, box = shaped((3, 2), lambda _x, _z: 0)
    deck = 6
    with private_site(target) as site:
        case = Cased(runtime / "ae", site, capture, box)
        road = (
            f"road road {{\n  line = [[6, {deck}, 16], [28, {deck}, 16]]\n  width = 3\n"
            '  kit = "kits/road.aekit"\n}\n'
        )
        case.write("road.ae", road, ("road",), ROAD_FILES)
        case.solve()
        # On its own the road hangs in the air, and no element carries it.
        deck_cells = case.planned("AE4091", "AE4173")
        case.write("walls.ae", "wall dyke {\n  carries = road\n}\n", ("dyke",))
        _, placed = case.build()
        now = case.now()
        # Every block of the road is as the road alone would have it.
        for at, content in deck_cells.items():
            assert now[at] == content, (at, now[at], content)
        walled = {at: block for at, block in built_cells(placed).items() if at not in deck_cells}
        assert_stands(now, walled)
        heights = columns_of(walled)
        assert heights[16, 16][-1] == deck - 1, heights[16, 16]


def a_wall_follows_a_road_that_curves_and_climbs(runtime, target):
    """A wall under a road that climbs round a curve has each column directly under the deck of the
    road, and changes no block of it."""
    capture, box = shaped((3, 3), lambda _x, _z: 0)
    with private_site(target) as site:
        case = Cased(runtime / "ae", site, capture, box)
        road = (
            "road road {\n  line = [[10, 6, 30], [22, 8, 30], [22, 10, 18]]\n  radius = [4]\n"
            '  width = 3\n  kit = "kits/road.aekit"\n}\n'
        )
        case.write("road.ae", road, ("road",), ROAD_FILES)
        case.solve()
        deck = case.planned("AE4091", "AE4173")
        heights = {(x, z): y for (x, y, z), block in deck.items() if block["block"] not in OPEN}
        thick = "wall_type thick { part = wall thick = 3 coping = coping returns = 0 }\n"
        case.write("walls.ae", thick + "wall dyke {\n  carries = road\n  type = thick\n}\n", ("dyke",))
        _, placed = case.build()
        now = case.now()
        for at, content in deck.items():
            assert now[at] == content, (at, now[at], content)
        walled = {at: block for at, block in built_cells(placed).items() if at not in deck}
        assert_stands(now, walled)
        tops = {column: ys[-1] for column, ys in columns_of(walled).items()}
        under = {column: top for column, top in tops.items() if column in heights}
        assert len(under) > 40, len(under)
        # The coping is directly under the deck in every column of the road that the wall has.
        wrong = {column: (top, heights[column]) for column, top in under.items()
                 if top != heights[column] - 1}
        assert not wrong, sorted(wrong.items())[:8]


def a_wall_right_beside_a_road(runtime, target):
    """A wall on each side of a road, one column off it, so that each footing ends under the edge of
    the deck. The road, the walls and one earthwork that fits them solve in three orders of building,
    ask for nothing once built, and leave the same world."""
    road = (
        "road road {\n  line = [[4, 0, 32], [28, 0, 32]]\n  width = 9\n"
        '  kit = "kits/proof_road.aekit"\n}\n'
    )
    designs = {
        "road": road,
        "south": wall("south", [(8, 8, 26), (24, 8, 26)], "top = line"),
        "north": wall("north", [(24, 8, 38), (8, 8, 38)], "top = line"),
    }
    built = []
    for first in ((), ("road",), ("south", "north")):
        with private_site(target) as site:
            ground = Ground(runtime, site, lambda land: land.ground(lambda _x, _z: 0),
                            chunks=(4, 4), top=40, uses=ROADS)
            standing = ()
            for names in filter(None, (first, tuple(designs))):
                for name in names:
                    if name not in standing:
                        ground.write(designs[name], name + ".ae")
                standing = names
                # The bank behind each wall ends beside the road, which takes slopes of 2.
                fitted = earthwork(low=(0, -40, 0), high=(63, 30, 63), fits=names, cut=2, fill=2)
                ground.write(fitted, "grade.ae")
                ground.accept()
                ground.build(notices=FILLED, receipts=True)
                ground.accept()
                assert ground.plan(notices=FILLED) == {}, (first, names, "over what stands")
            now = ground.now()
            for z in (28, 36):
                assert now[16, -2, z]["block"] == "minecraft:cobblestone", ("footing", first, z)
                assert now[16, 0, z]["block"] == "minecraft:smooth_stone", ("deck", first, z)
            built.append(now)
    for other in built[1:]:
        assert differences(built[0], other) == [], differences(built[0], other)[:8]


def kind_of(block):
    """What a block of a real cut is: `ground`, `growing` or `built`."""
    if block in NATURAL or block.endswith("_ore"):
        return "ground"
    return "growing" if block in GROWING or block.endswith(("_leaves", "_log")) else "built"


def wall_the_steepest_step(ae, target, capture, box):
    """A retaining wall 8 stations long where the natural ground of `capture` steps up the most,
    facing down the step, with nothing built under it or beside it."""
    with private_site(target) as site:
        case = Cased(ae, site, capture, box)
        low, high = box

        def surface(x, z):
            """The highest natural ground of a column, or `None` where something was built."""
            found = None
            for y in range(high[1], low[1] - 1, -1):
                kind = kind_of(case.start[x, y, z]["block"])
                if kind == "built":
                    return None
                if kind == "ground" and found is None:
                    found = y
            return low[1] if found is None else found

        heights = {
            (x, z): surface(x, z)
            for x in range(low[0], high[0] + 1)
            for z in range(low[2], high[2] + 1)
        }
        tops = {column: top for column, top in heights.items() if top is not None}

        def step(start):
            x, z = start
            return sum(tops[x + 3, z + k] - tops[x - 2, z + k] for k in range(8))

        # The wall, its footing and its returns stay within these columns, and the solve asks for
        # room beside its line.
        starts = [
            (x, z)
            for x, z in tops
            if low[0] + 5 <= x <= high[0] - 5
            and all((x + i, z + k) in tops for i in range(-2, 5) for k in range(-1, 9))
        ]
        x, z = max(sorted(starts), key=step)
        foot = tops[x, z]
        case.write(
            "walls.ae",
            wall("dyke", [(x, foot, z), (x, foot, z + 7)], "max_step = 384"),
            ("dyke",),
        )
        _, placed = case.build()
        # The rock of a real cut is of more kinds than stone, under soil.
        assert_stands(case.now(), built_cells(placed), lambda block: kind_of(block) == "ground")


def a_wall_on_a_real_cut(runtime, target):
    """A wall on the real cut of the proof case `hollow-wall`, where its capture is present."""
    capture, skipped = real.find("hollow-wall", REAL_CUTS["hollow-wall"], os.environ)
    if capture is None:
        print(f"a wall on a real cut: skipped, {skipped}")
        return
    wall_the_steepest_step(runtime / "ae", target, capture, real.inner_box(capture))


WALL_KIND_CHECKS = (
    the_three_types_on_the_steep_cut,
    a_wall_across_a_dip,
    a_top_that_follows_the_ground_and_one_of_a_height,
    an_earthwork_slopes_away_from_the_face,
    an_earthwork_keeps_the_ground_under_a_wall,
    an_earthwork_leaves_an_even_hillside_beside_a_barrier,
    a_coped_wall_climbs_a_slant_and_a_bend,
    walls_that_move_and_go,
    each_type_with_each_shipped_kit,
    a_footing_is_one_body_with_the_foot_of_its_wall,
    dams_across_stepped_valleys,
    a_bent_dam_over_humps,
    a_wall_through_a_pond_and_a_tree,
    a_wall_that_would_be_all_that_holds_water_stops,
    a_wall_under_a_road_leaves_the_road,
    a_wall_follows_a_road_that_curves_and_climbs,
    a_wall_right_beside_a_road,
    a_wall_on_a_real_cut,
)
