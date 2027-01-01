"""The kind `lock` against the real runtime, between channels that Earthworks digs.

A canal runs along x or z down a hill. What the world holds once a plan is written is judged here
from its blocks alone: every source has a source or a full block on each side and under it, but at
an opening that the design leaves without a gate.
"""

import json
import shutil

import shipped_kits
from fixture_acceptance import STRUCTURE_FILES, accept_solution
from fixture_ae import refused_over_a_conflict, run
from fixture_bridge import TREE_STATES, tree
from fixture_capture import planned_cells
from fixture_kits import with_hand_built
from fixture_publication import private_site
from fixture_wall_water import CUTS, WATER, Wet, applied, assert_holds, solid, water_of
from fixture_walls import built_cells, shaped
from fixture_world import assembly, add_design, world_file
from gate_capture import SOURCE, block_state
from gate_cases import CASES
from gate_engine import Plan, planned_elements
from gate_run import check_plan

# The name of each role's block in the plain stone kit.
STONE_LOCK = {
    "wall": "minecraft:stone_bricks",
    "floor": "minecraft:cobblestone",
    "sill": "minecraft:polished_andesite",
    "gate": "minecraft:dark_oak_planks",
}
CONCRETE = 'kit = "kits/modern_concrete.aekit"'
IRON = "minecraft:iron_block"


# Parts of another component for the two gate slots of the lock `step`.
TOP_LEAF, LOW_LEAF = (
    f"shutter {name} {{\n  on = step\n  slot = {slot}\n  high = {high}\n}}\n"
    for name, slot, high in (("top_leaf", "upper_gate", 1), ("low_leaf", "lower_gate", 8))
)


def channel(name, points, level, depth, width=3):
    corners = ", ".join(f"[{x}, 0, {z}]" for x, z in points)
    return (
        f"water_body {name} {{\n  shape = channel\n  width = {width}\n  points = [{corners}]\n"
        f"  level = {level}\n  depth = {depth}\n}}\n"
    )


def lock(name, path, *members):
    points = ", ".join("[" + ", ".join(map(str, point)) + "]" for point in path)
    lines = (f"path = [{points}]", *members)
    return f"lock {name} {{\n" + "".join(f"  {line}\n" for line in lines) + "}\n"


class Canal:
    """A canal from high ground at the low end of its axis down `drop` blocks, with its two
    channels, an earthwork and whatever locks a case writes. `u` runs along the canal and `w`
    across it."""

    def __init__(
        self,
        runtime,
        site,
        drop=6,
        along="x",
        widths=(3, 3),
        depths=(2, 2),
        end=34,
        surface=None,
        shape=None,
        length=64,
    ):
        self.along, self.drop, self.end = along, drop, end
        self.widths, self.depths, self.length = widths, depths, length
        chunks = (length // 16, 2) if along == "x" else (2, length // 16)

        def ground(x, z):
            u, w = (x, z) if along == "x" else (z, x)
            if surface is not None:
                return surface(u, w)
            return max(-drop, min(0, 24 - u))

        capture, box = shaped(chunks, ground, shape)
        self.case = Wet(runtime / "ae", site, capture, box)
        self.site = site
        (assembly(site) / "data/kits").mkdir(parents=True, exist_ok=True)
        shutil.copyfile(
            shipped_kits.KITS / "modern_concrete.aekit", assembly(site) / "data/kits/modern_concrete.aekit"
        )

    def at(self, u, w):
        return (u, w) if self.along == "x" else (w, u)

    def cell(self, u, y, w):
        x, z = self.at(u, w)
        return (x, y, z)

    def point(self, u, w=16):
        x, z = self.at(u, w)
        return (x, 0, z)

    def path(self, start=24, end=None, w=16, to=None):
        return [self.point(start, w), self.point(self.end if end is None else end, to or w)]

    def waters(self, level=None, names=("head_water", "tail_water"), upper_end=23):
        low = -self.drop if level is None else level
        return channel(
            names[0],
            [self.at(2, 16), self.at(upper_end, 16)],
            0,
            self.depths[0],
            self.widths[0],
        ) + channel(
            names[1],
            [self.at(self.end + 1, 16), self.at(self.length - 4, 16)],
            low,
            self.depths[1],
            self.widths[1],
        )

    def write(self, text, locks=("step",), fits=None, grade=True):
        """Write the design: `text`, and an earthwork over the whole box that fits `fits`."""
        self.case.write("lock.ae", text, locks)
        if not grade:
            return
        fits = fits if fits is not None else [*locks, "head_water", "tail_water"]
        high = self.cell(self.length - 1, 12, 31)
        (assembly(self.site) / "ground.ae").write_text(
            "earthwork grade {\n"
            f"  areas = [{{ box = {{ min = [0, {-self.drop - 14}, 0] max = {list(high)} }} }}]\n"
            "  cut_slope = 1\n  fill_slope = 1\n  replant = none\n"
            f"  fits = [{', '.join(fits)}]\n}}\n"
        )
        self.case.designs["grade"] = ("ground.ae", "solved")

    def build(self):
        """Solve, plan and solve again, which has to change nothing. Gives the summaries of the
        first solve and what the first plan placed."""
        summaries = self.case.solve()
        placed = self.case.plan(CUTS)
        self.case.solve()
        again = self.case.plan(CUTS)
        assert not again, sorted(again.items())[:8]
        return summaries, placed

    def now(self):
        return self.case.now()

    def put(self, blocks):
        """Stand blocks in the world by hand, each with its content."""
        self.case.inputs = with_hand_built(self.site, self.case.inputs, blocks)


def block(now, at):
    return now.get(at, {"block": "minecraft:air"})["block"]


def assert_holds_sources(now):
    """An open lock still has water where the lower level stands over its lower sill."""
    assert block(now, (34, -6, 16)) == WATER, block(now, (34, -6, 16))


def assert_leaks_only(now, openings):
    """Every source that has an open side or nothing under it stands at one of `openings`."""
    leaks = []
    for (x, y, z), content in now.items():
        if content["block"] != WATER:
            continue
        for at in ((x - 1, y, z), (x + 1, y, z), (x, y, z - 1), (x, y, z + 1), (x, y - 1, z)):
            held = block(now, at)
            if held != WATER and not solid(held):
                leaks.append((x, y, z))
    assert leaks, "an open lock holds no water back"
    assert set(leaks) <= openings, sorted(set(leaks) - openings)[:8]


def assert_gates_and_chamber(canal, now, level, blocks=STONE_LOCK, width=5):
    """The gates of a solid lock from 24 to `canal.end` along w 16 fill their openings, and the
    chamber between them holds water up to `level` over its floor."""
    low, bed = -canal.drop, -canal.drop - canal.depths[1]
    half = width // 2
    for w in range(16 - half, 16 - half + width):
        for y in range(-canal.depths[0] + 1, 2):
            assert block(now, canal.cell(24, y, w)) == blocks["gate"], (y, w)
        for y in range(bed + 1, 2):
            assert block(now, canal.cell(canal.end, y, w)) == blocks["gate"], (y, w)
        assert block(now, canal.cell(24, -canal.depths[0], w)) == blocks["sill"], w
        assert block(now, canal.cell(canal.end, bed, w)) == blocks["sill"], w
        for u in range(25, canal.end):
            assert block(now, canal.cell(u, bed, w)) == blocks["floor"], (u, w)
            column = [block(now, canal.cell(u, y, w)) for y in range(bed + 1, level + 1)]
            assert column == [WATER] * (level - bed), (u, w, column)
            assert block(now, canal.cell(u, level + 1, w)) != WATER, (u, w)
    assert level >= low, level


def built_in_one_run(runtime, target, members=(), blocks=STONE_LOCK, **shape):
    """A lock between two channels that are only planned, solved with its earthwork in one stale
    run, built and solved again to the same answer."""
    with private_site(target) as site:
        canal = Canal(runtime, site, **shape)
        lines = ("upper = head_water", "lower = tail_water", *members)
        canal.write(canal.waters() + lock("step", canal.path(), *lines))
        summaries, _ = canal.build()
        assert list(summaries) == ["step", "grade"], summaries
        now = canal.now()
        assert_holds(now)
        level = 0 if "chamber = upper" in members else -canal.drop
        assert_gates_and_chamber(canal, now, level, blocks)
        assert (
            f"it steps water from Y 0 (water_body head_water) down to Y {-canal.drop}"
            " (water_body tail_water)"
        ) in summaries["step"], summaries["step"]
        assert "waters_apart, water_as_stated, water_unchanged." in summaries["step"], summaries["step"]


def a_lock_one_block_down(runtime, target):
    built_in_one_run(runtime, target, drop=1)


def a_lock_twelve_blocks_down(runtime, target):
    built_in_one_run(runtime, target, drop=12, end=36, depths=(3, 1))


def a_lock_on_a_canal_that_runs_along_z(runtime, target):
    built_in_one_run(runtime, target, along="z", depths=(1, 3))


def a_lock_narrower_than_its_canal(runtime, target):
    built_in_one_run(runtime, target, widths=(9, 11))


def a_lock_wider_than_its_canal(runtime, target):
    built_in_one_run(runtime, target, widths=(1, 1))


def a_concrete_lock_that_holds_the_upper_level(runtime, target):
    blocks = {
        "wall": "minecraft:smooth_stone",
        "floor": "minecraft:gray_concrete",
        "sill": "minecraft:smooth_stone",
        "gate": "minecraft:dark_oak_planks",
    }
    with private_site(target) as site:
        canal = Canal(runtime, site)
        lines = ("upper = head_water", "lower = tail_water", "chamber = upper", CONCRETE)
        canal.write(canal.waters() + lock("step", canal.path(), *lines))
        _, placed = canal.build()
        now = canal.now()
        assert_holds(now)
        for y in range(-7, 1):
            assert block(now, (29, y, 16)) == WATER, y
        assert block(now, (29, -8, 16)) == "minecraft:gray_concrete"
        walls = {name for at, name in built_cells(placed).items() if at[2] in (12, 19)}
        assert blocks["gate"] not in walls and "minecraft:stone_bricks" not in walls, walls


def a_lock_on_a_slant(runtime, target):
    """A lock whose path runs on a slant, from a canal to one that lies 4 blocks to its side."""
    with private_site(target) as site:
        canal = Canal(runtime, site)
        waters = channel("head_water", [(2, 14), (23, 14)], 0, 2) + channel(
            "tail_water", [(35, 18), (60, 18)], -6, 2
        )
        path = [(24, 0, 14), (34, 0, 18)]
        canal.write(waters + lock("step", path, "upper = head_water", "lower = tail_water"))
        canal.build()
        now = canal.now()
        assert_holds(now)
        for x in range(25, 34):
            assert sum(block(now, (x, -6, z)) == WATER for z in range(32)) == 5, x


def both_gates_left_out(runtime, target):
    """The lock and the earthwork around it solve with both gates open, and the warning names the
    empty slots. Water stands open only at the upper gate's opening."""
    for chamber, level in (("lower", -6), ("upper", 0)):
        with private_site(target) as site:
            canal = Canal(runtime, site)
            lines = ("upper = head_water", "lower = tail_water", "gates = none")
            canal.write(canal.waters() + lock("step", canal.path(), *lines, f"chamber = {chamber}"))
            summaries, _ = canal.build()
            summary = summaries["step"]
            assert "Empty slots: upper_gate, lower_gate." in summary, summary
            assert "Skipped, the gates being open: upper_gate_seals" in summary, summary
            assert "Water leaves head_water at a spill of step" in summaries["grade"], summaries
            now = canal.now()
            # The lower opening is under the lower water, so it is written as water.
            for y in (-7, -6):
                assert block(now, (34, y, 16)) == WATER, y
            assert block(now, (34, -5, 16)) == "minecraft:air"
            # The upper water stands open at the upper opening alone.
            openings = {(u, y, w) for u in (23,) for y in (-1, 0) for w in range(14, 19)}
            if level == 0:
                openings |= {(x, y, z) for x in (24, 34) for y in range(-6, 1) for z in range(14, 19)}
                openings |= {(x, y, z) for x in range(25, 34) for y in (0,) for z in range(14, 19)}
                # The chamber's water stands open to the lower gate, over the lower water.
                openings |= {(33, y, z) for y in range(-5, 1) for z in range(14, 19)}
            assert_leaks_only(now, openings)


def water_that_only_the_world_holds(runtime, target):
    """The channels are dug and filled first, and a lock is then put between them with no water
    named."""
    with private_site(target) as site:
        canal = Canal(runtime, site)
        waters = canal.waters()
        canal.write(waters, locks=())
        canal.build()
        canal.write(waters + lock("step", canal.path()), fits=["step", "head_water", "tail_water"])
        summaries, _ = canal.build()
        assert "it steps water from Y 0 down to Y -6." in summaries["step"], summaries["step"]
        now = canal.now()
        assert_holds(now)
        assert_gates_and_chamber(canal, now, -6)


def a_lock_moved_changed_opened_closed_and_deleted(runtime, target):
    with private_site(target) as site:
        canal = Canal(runtime, site)
        lines = ("upper = head_water", "lower = tail_water")

        def design(start=24, level=None, members=()):
            waters = canal.waters(level, upper_end=start - 1)
            return waters + lock("step", canal.path(start), *lines, *members)

        canal.write(design())
        canal.build()
        first = canal.now()

        # One block longer toward the upper water, and back.
        canal.write(design(23))
        canal.build()
        now = canal.now()
        assert block(now, (23, 0, 16)) == STONE_LOCK["gate"]
        assert_holds(now)
        canal.write(design())
        canal.build()
        assert_holds(canal.now())

        # The lower water two blocks lower.
        canal.write(design(level=-8))
        canal.build()
        now = canal.now()
        assert block(now, (29, -8, 16)) == WATER and block(now, (29, -10, 16)) == STONE_LOCK["floor"]
        assert_holds(now)
        canal.write(design())
        canal.build()

        canal.write(design(members=("gates = none",)))
        canal.build()
        assert block(canal.now(), (24, 0, 16)) == "minecraft:air"
        canal.write(design())
        canal.build()
        now = canal.now()
        assert_holds(now)
        assert_gates_and_chamber(canal, now, -6)
        differs = [at for at in set(first) | set(now) if block(first, at) != block(now, at)]
        assert not differs, sorted(differs)[:8]

        # A deleted design takes nothing back: rolling a plan back does that.
        for name in ("lock.ae", "ground.ae"):
            (assembly(site) / name).unlink()
        for file in [*(assembly(site) / "data").glob("*/step.*"), *(assembly(site) / "data").glob("*/grade.*")]:
            file.unlink()
        for folder in (assembly(site) / "data/stores").glob("*/*"):
            shutil.rmtree(folder)
        canal.case.designs = {}
        assert canal.case.plan() == {}
        assert canal.now() == now


def two_locks_with_a_pound_between(runtime, target):
    with private_site(target) as site:

        def surface(u, _w):
            return max(-5, min(0, 14 - u)) - max(0, min(5, u - 34))

        canal = Canal(runtime, site, drop=10, surface=surface, length=80)
        waters = (
            channel("head_water", [(2, 16), (13, 16)], 0, 2)
            + channel("pound", [(25, 16), (33, 16)], -5, 2)
            + channel("tail_water", [(45, 16), (76, 16)], -10, 2)
        )
        locks = lock("top", canal.path(14, 24), "upper = head_water", "lower = pound") + lock(
            "bottom", canal.path(34, 44), "upper = pound", "lower = tail_water"
        )
        canal.write(
            waters + locks,
            locks=("top", "bottom"),
            fits=["top", "bottom", "head_water", "pound", "tail_water"],
        )
        summaries, _ = canal.build()
        assert list(summaries)[-1] == "grade", summaries
        now = canal.now()
        assert_holds(now)
        assert block(now, (19, -5, 16)) == WATER and block(now, (19, -4, 16)) != WATER
        assert block(now, (39, -10, 16)) == WATER and block(now, (39, -9, 16)) != WATER


def water_flowing_in_an_open_lock(runtime, target):
    """What flows in the cells of an open lock once it is built stops no later solve."""
    with private_site(target) as site:
        canal = Canal(runtime, site)
        lines = ("upper = head_water", "lower = tail_water", "gates = none")
        canal.write(canal.waters() + lock("step", canal.path(), *lines))
        canal.build()
        flows = {
            (u, y, 16): block_state(WATER, level=str(level))
            for u, y, level in ((24, 0, 1), (25, -1, 8), (25, -5, 8), (26, -5, 3))
        }
        canal.case.inputs = with_hand_built(site, canal.case.inputs, flows)
        canal.case.solve()
        canal.case.plan(CUTS)
        assert_holds_sources(canal.now())


def use_pennants(site):
    """Let the design name the parts of the pennant fixture."""
    settings = world_file(site)
    uses = settings.read_text()
    settings.write_text(
        uses.replace('"urban_infrastructure"', '"urban_infrastructure", "pennantfixture"')
    )
    assert "pennantfixture" in settings.read_text(), uses


def parts_in_the_gate_slots(runtime, target):
    """A part of another component takes the cells of each gate, whether it is bound before the
    lock is built or after. Its plan is applied, so the Engine says who built each block: the lock
    solves again over them and stays settled. A block of the same kind that somebody places beside
    them stops it, and so do the blocks of a part that is taken out of the design, until the lock's
    own stand there again."""
    top, low = TOP_LEAF, LOW_LEAF
    # The upper part leaves the upper row of its gate to the lock.
    beside = (24, 0, 16)
    lower = [(34, y, w) for y in range(-7, 1) for w in range(14, 19)]
    filled = {(24, -1, w) for w in range(14, 19)} | set(lower)
    for gates in ("solid", "none"):
        for before in (True, False):
            with private_site(target) as site:
                canal = Canal(runtime, site)
                lines = ("upper = head_water", "lower = tail_water", f"gates = {gates}")
                design = canal.waters() + lock("step", canal.path(), *lines)
                canal.write(design + (top + low if before else ""))
                use_pennants(site)
                print("parts, gates", gates, "bound before", before, flush=True)
                if not before:
                    canal.build()
                    canal.write(design + top + low)
                summaries = canal.case.solve()
                applied(canal.case, CUTS)
                if gates == "none" and "step" in summaries:
                    assert "Bound to it: low_leaf, top_leaf." in summaries["step"], summaries
                assert_settled(canal)
                now = canal.now()
                missing = [at for at in filled if block(now, at) != IRON]
                assert not missing, (gates, before, sorted(missing)[:8])

                lock_there = now[beside]
                canal.put({beside: block_state(IRON)})
                reason = canal.case.stopped()
                told = f"The lock step has {IRON} at [24, 0, 16] in a gate column."
                assert reason.startswith(told), reason
                canal.put({beside: lock_there})
                assert_settled(canal)

                canal.write(design + top)
                reason = canal.case.stopped()
                told = f"The lock step has {IRON} at [34, -7, 14], the first of 40 such blocks"
                assert reason.startswith(told), reason
                # Water under the lower level, and the lock's gate or nothing over it.
                above = STONE_LOCK["gate"] if gates == "solid" else "minecraft:air"
                for at in lower:
                    water = gates == "none" and at[1] <= -canal.drop
                    canal.put({at: SOURCE if water else block_state(above)})
                assert_settled(canal)


def take_out_the_earthwork(site):
    """Delete the earthwork with what was solved for it, as somebody would by hand."""
    (assembly(site) / "ground.ae").unlink()
    (assembly(site) / "data/solved/grade.solved").unlink()
    shutil.rmtree(assembly(site) / "data/stores/earthworks/grade")


def parts_in_a_file_of_their_own(runtime, target):
    """A part that is bound to a gate slot from another file than the lock's takes no cell of the
    lock, and the plan stops at it: in both gates of a solid lock, and in an open one in the gate
    where the lock writes water. The summary of the open lock says where such a part has to be.

    A world refuses to solve the lock and the earthwork together while such a part is there, so the
    part comes after the solve."""
    needed = "A part that fills one has to be in the lock's file, below the lock."
    for gates, stopped in (("solid", {"top_leaf", "low_leaf"}), ("none", {"low_leaf"})):
        with private_site(target) as site:
            canal = Canal(runtime, site)
            lines = ("upper = head_water", "lower = tail_water", f"gates = {gates}")
            canal.write(canal.waters() + lock("step", canal.path(), *lines))
            parts = assembly(site) / "parts.ae"
            parts.write_text(TOP_LEAF + LOW_LEAF)
            use_pennants(site)
            print("parts in a file of their own, gates", gates, flush=True)

            refused_over_a_conflict(
                canal.case.ae, site, canal.case.inputs, "step", *sorted(stopped))
            parts.unlink()
            summaries = canal.case.solve()
            parts.write_text(TOP_LEAF + LOW_LEAF)
            if gates == "none":
                # An open lock reads what is bound to it, so the parts make its solution stale.
                by_name = ("step", "--component", "urban_infrastructure", "--solver", "lock")
                solved = run(canal.case.ae, site, "solve", *by_name, *canal.case.inputs)[-1]["result"]
                assert solved["outcome"] == "done", solved
                file, members = canal.case.designs["step"]
                accept_solution(site, solved, "step", members, file)
                summaries = {"step": solved["report"]["summary"]}
                # The earthwork follows the lock, so it is stale now, and a world solves it only once
                # the conflict is gone. The refusal names the two that conflict.
                refused = run(canal.case.ae, site, "plan", *canal.case.inputs, expect=1)[-1]
                told = {(one["code"], one["name"]) for one in refused["findings"]}
                conflicts = {("AE3004", name) for name in ("step", *stopped)}
                assert told == {("AE3005", "grade"), *conflicts}, refused["findings"]
                take_out_the_earthwork(site)
            event = run(canal.case.ae, site, "plan", *canal.case.inputs)[-1]

            # A solid lock does not ask what is bound to it, so its summary says nothing of parts.
            if gates == "none":
                assert needed in summaries["step"], summaries["step"]
            found = {one["name"] for one in event["findings"] if one["code"] == "AE3004"}
            assert found == {"step", *stopped}, event["findings"]
            cells = planned_cells(site / event["path"])
            owners = {cell["owner"]["element"] for cell in cells if cell.get("owner")}
            assert not owners & found, (owners, found)


def assert_settled(canal):
    """One stale run takes the world as it stands, and then nothing is left to plan or to solve."""
    canal.case.solve()
    again = canal.case.planned(CUTS)
    assert not again, sorted(again.items())[:8]
    assert canal.case.solve() == {}


def a_cave_sand_and_a_tree_in_the_way(runtime, target):
    """The walls go down through a cave and sand to rock, and a tree in the way is felled."""

    def shape(land):
        sand = {"block": "minecraft:sand", "properties": {}}
        air = {"block": "minecraft:air", "properties": {}}
        land.fill((27, 31), (-9, -6), (12, 12), sand)
        land.fill((28, 30), (-14, -11), (10, 13), air)
        for (x, y, z), name in tree(29, 20, -5, 6).items():
            properties = TREE_STATES[name]["default"] | (
                {"distance": "1"} if name == "oak_leaves" else {}
            )
            land.column(x, z, y, y, block_state("minecraft:" + name, **properties))

    with private_site(target) as site:
        canal = Canal(runtime, site, shape=shape)
        lines = ("upper = head_water", "lower = tail_water")
        canal.write(canal.waters() + lock("step", canal.path(), *lines))
        summaries, _ = canal.build()
        assert " It fells 1 tree." in summaries["step"], summaries["step"]
        now = canal.now()
        assert_holds(now)
        assert_gates_and_chamber(canal, now, -6)
        left = [at for at, content in now.items() if content["block"] == "minecraft:oak_log"]
        assert not left, sorted(left)[:8]
        # The wall goes through the cave to the rock under it.
        assert block(now, (29, -14, 12)) == STONE_LOCK["wall"], block(now, (29, -14, 12))


def somebodys_block_in_the_way(runtime, target):
    def shape(land):
        land.fill((29, 29), (-4, -4), (13, 13), {"block": "minecraft:oak_planks", "properties": {}})

    with private_site(target) as site:
        canal = Canal(runtime, site, shape=shape)
        lines = ("upper = head_water", "lower = tail_water")
        canal.write(canal.waters() + lock("step", canal.path(), *lines))
        reason = canal.case.stopped()
        assert "[29, -4, 13]" in reason, reason


def a_lock_through_plants(runtime, target):
    """Grass, a flower and snow lie over the chamber and the walls. The lock takes them, and those
    it stood on come back when its upper gate moves away from them."""
    plants = {
        "grass": block_state("minecraft:grass"),
        "poppy": block_state("minecraft:poppy"),
        "snow": block_state("minecraft:snow", layers="1"),
    }
    # Over the chamber, and where only the longer lock reaches, each on the ground there.
    over = {
        (27, -2, 16): "grass",
        (28, -3, 15): "poppy",
        (29, -4, 17): "snow",
        (30, -5, 12): "grass",
    }
    left = {(23, 1, 13): "grass", (23, 1, 19): "poppy", (23, 1, 12): "snow"}

    def shape(land):
        for (u, y, w), name in (over | left).items():
            land.fill((u, u), (y, y), (w, w), plants[name])

    with private_site(target) as site:
        canal = Canal(runtime, site, shape=shape)
        lines = ("upper = head_water", "lower = tail_water")

        def design(start):
            return canal.waters(upper_end=start - 1) + lock("step", canal.path(start), *lines)

        canal.write(design(23))
        canal.build()
        now = canal.now()
        planted = over | left
        still = [at for at, name in planted.items() if block(now, at) == f"minecraft:{name}"]
        assert not still, still
        assert_holds(now)
        canal.write(design(24))
        canal.build()
        now = canal.now()
        back = {at: block(now, at) for at in left}
        assert back == {at: f"minecraft:{name}" for at, name in left.items()}, back
        assert_holds(now)


def a_lock_between_banks_of_sand(runtime, target):
    """A river in the world, its bed and banks of sand, with a lock between its two reaches."""

    def shape(land):
        sand = {"block": "minecraft:sand", "properties": {}}
        for u in range(64):
            top = max(-6, min(0, 24 - u))
            land.fill((u, u), (top - 3, top), (0, 31), sand)
        land.fill((2, 23), (-1, 0), (15, 17), SOURCE)
        land.fill((35, 60), (-7, -6), (15, 17), SOURCE)

    with private_site(target) as site:
        canal = Canal(runtime, site, shape=shape)
        canal.write(lock("step", canal.path()), grade=False)
        summaries, _ = canal.build()
        assert "it steps water from Y 0 down to Y -6." in summaries["step"], summaries["step"]
        now = canal.now()
        assert_holds(now)
        assert_gates_and_chamber(canal, now, -6)


def the_gate_cases_of_a_lock(runtime, target):
    """The gate cases `lock` and `open-lock`, planned: each stays in its box, the cells that come to
    hold water under the solid lock are the ones it names, and the open lock writes water inside its
    own box and the two channels alone."""
    for name in ("lock", "open-lock"):
        gate = CASES[name]
        with private_site(target) as site:
            case = Wet(runtime / "ae", site, gate.world(), ((0, -64, 0), (95, 31, 63)))
            for design in gate.designs:
                add_design(site, design)
            case.designs = {"step": ("lock.ae", STRUCTURE_FILES), "grade": ("ground.ae", "solved")}
            case.solve()
            before = water_of(case.now())
            event = run(case.ae, site, "plan", *case.inputs)[-1]
            assert event["event"] == "finished", event
            plan = site / event["path"]
            manifest = json.loads((plan / "manifest.json").read_bytes())
            elements = planned_elements(site, manifest)
            check_plan(gate, Plan(event["plan_id"], planned_cells(plan), {}, elements))
            case.plan(CUTS)
            after = water_of(case.now())
            if gate.water_displaced is None:
                low, high = gate.water_within
                loose = [
                    at
                    for at in after - before
                    if not all(low[axis] <= at[axis] <= high[axis] for axis in range(3))
                    and not (at[1] in (-7, -6, -1, 0) and at[2] in (31, 32, 33))
                ]
                assert not loose, sorted(loose)[:8]
            else:
                for found, named in (
                    (before - after, gate.water_displaced),
                    (after - before, gate.water_filled),
                ):
                    assert found == set(named), (
                        sorted(found - set(named))[:8],
                        sorted(set(named) - found)[:8],
                    )
                assert_holds(case.now())


LOCK_CHECKS = (
    a_lock_one_block_down,
    a_lock_twelve_blocks_down,
    a_lock_on_a_canal_that_runs_along_z,
    a_lock_narrower_than_its_canal,
    a_lock_wider_than_its_canal,
    a_concrete_lock_that_holds_the_upper_level,
    a_lock_on_a_slant,
    both_gates_left_out,
    water_that_only_the_world_holds,
    water_flowing_in_an_open_lock,
    parts_in_the_gate_slots,
    parts_in_a_file_of_their_own,
    a_lock_moved_changed_opened_closed_and_deleted,
    two_locks_with_a_pound_between,
    a_cave_sand_and_a_tree_in_the_way,
    somebodys_block_in_the_way,
    a_lock_through_plants,
    a_lock_between_banks_of_sand,
    the_gate_cases_of_a_lock,
)
