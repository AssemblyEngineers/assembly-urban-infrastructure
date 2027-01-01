"""A dam's spillway over a pool that Earthworks digs, against the real runtime.

The dam reads its weir's pool as it is written and puts its footing under the planned bed, so the
dam, the weir and the pool can be planned together. Its masonry still stands where its batter takes
it, as it does over a pool that is dug.
"""

import json
import re
import shutil

from fixture_ae import run
from fixture_apply import apply, rollback
from fixture_capture import AIR, planned_cells
from fixture_kits import with_hand_built
from fixture_publication import private_site
from fixture_tunnels import block
from fixture_wall_gate import solve_by_name
from fixture_wall_water import CUTS, Wet, applied, grade, taken_after, water_body
from fixture_walls import differences, shaped
from fixture_weirs import flooded, outside

AREA = ((9, -19, 3), (55, 26, 43))
LAKE = water_body("lake", [(20, 7), (44, 7), (44, 28), (20, 28)], 4, 4)
POINTS = ((26, 35), (38, 35), (38, 40), (26, 40))
SMALL = ((28, 35), (36, 35), (36, 38), (28, 38))
FITS = ("dam", "spill", "lake", "pool")
FOOTING = block("cobblestone")
# Cells of the weir's side walls on the dam's lower face. Over a pool 1 deep the dam has its footing
# under the bed while the spillway stands, so it sets them only once the spillway is gone.
WALL_CELLS = ((29, -1, 36), (35, -1, 36), (29, -1, 37), (35, -1, 37))
# The same pool as a stretch of river that leaves the dam and bends, so the dam reads a width and a
# radius.
CHANNEL = (
    "water_body pool {\n  shape = channel\n  width = 7\n"
    "  points = [[32, 0, 35], [32, 0, 38], [44, 0, 38]]\n  radius = [2]\n"
    "  level = 0\n  depth = 3\n}\n"
)

DESIGN = """wall dam {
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
DAM = DESIGN.split("weir spill")[0]

# A footing that ends beyond the pool, and raises the last step of the batter into it.
RAISED = (
    DESIGN.replace(", 6, 32]", ", 8, 32]")
    .replace("water_level = 4", "water_level = 5")
    .replace("[32, 4, 26], [32, -4, 38]", "[32, 5, 26], [32, -4, 37]")
)

WIDE_FOOT = """wall_type wide_foot {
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


def ground(x, z):
    return min(6, max(0, abs(x - 32) - 5, 13 - z))


def pool(level, depth=3, points=POINTS, name="pool"):
    return water_body(name, list(points), level, depth)


def earth(pools, fits=FITS):
    return grade(AREA, fits) + LAKE + pools


def declare(case, design, earthwork):
    named = tuple(name for name in ("dam", "spill") if f" {name} {{" in design)
    case.write("dam.ae", design, named)
    works = tuple(re.findall(r"^earthwork (\w+) \{", earthwork, re.M))
    case.write("grade.ae", earthwork, works, "solved")


def removed(design, *names):
    """The design with these elements to be taken out. A weir that goes names no water, since the
    lake and the pool may go in the same plan."""
    for name in names:
        kind = {"dam": "wall", "spill": "weir"}[name]
        design = design.replace(f"{kind} {name} {{\n", f"{kind} {name} {{\n  remove = yes\n")
    return design


def bare(design):
    gone = ("  upper = lake\n", "  lower = pool\n", "  lower = other\n")
    for line in gone:
        design = design.replace(line, "")
    return design


def settle(case):
    """Solves and applies, after which a second solve has to write nothing. Gives who was solved
    and how many cells the one plan wrote."""
    solved = sorted(case.solve())
    wrote = len(applied(case, CUTS))
    case.solve()
    again = case.planned(CUTS)
    assert not again, (solved, wrote, sorted(again.items())[:6])
    return solved, wrote


def reasons(case):
    """Solves, which has to stop, and gives every reason that the solve states."""
    events = run(case.ae, case.site, "solve", "--stale", *case.inputs, expect=1)
    found = re.findall(r'"(?:summary|message)": "([^"]*)"', json.dumps(events))
    return " | ".join(dict.fromkeys(found))


def footing(cells, points, level, depth):
    """The footing blocks in the pool's columns: those under its bed, and those in its way."""
    (low_x, low_z), (high_x, high_z) = points[0], points[2]
    found = [
        at
        for at, content in cells.items()
        if content == FOOTING and low_x <= at[0] <= high_x and low_z <= at[2] <= high_z
    ]
    bed = level - depth
    return sorted(at for at in found if at[1] < bed), sorted(at for at in found if at[1] >= bed)


def under_the_bed(label, cells, level, depth=3, points=POINTS):
    under, over = footing(cells, points, level, depth)
    print(f"{label}: bed Y {level - depth}, {len(under)} footing blocks under it in the pool's")
    print(f"  columns, the highest at Y {max((at[1] for at in under), default=None)},")
    print(f"  {len(over)} at or above it {over[:4]}")
    assert under and not over, (label, len(under), over[:8])


def held(label, cells, level):
    ran = flooded(cells, AREA)
    leaks = outside(ran, ((30, level + 1, 29), (34, 4, 38)))
    print(f"{label}: {len(ran)} cells come to hold water, {len(leaks)} of them outside the walls")
    assert ran and not leaks, (label, leaks[:5])


def one_plan(runtime, site, capture, box, design=DESIGN, earthwork=None):
    case = Wet(runtime / "ae", site, capture, box)
    declare(case, design, earthwork or earth(pool(0)))
    return case, settle(case)


def pool_first(runtime, site, capture, box, level=0):
    case = Wet(runtime / "ae", site, capture, box)
    declare(case, "", grade(AREA, ("pool",)) + pool(level))
    settle(case)
    declare(case, DESIGN, earth(pool(level)))
    return case, settle(case)


def compare_with_two_steps(level, together, apart):
    """The builds differ only just outside the pool: Earthworks lines a dug pool's sides with
    clay, which does not bear, and a pool that is only planned still has its own ground there."""
    differing = sorted(at for at in together.keys() | apart.keys() if together.get(at) != apart.get(at))
    columns = sorted({(x, z) for x, _, z in differing})
    kinds = {}
    for at in differing:
        pair = tuple(cells.get(at, AIR)["block"].split(":")[1] for cells in (together, apart))
        kinds[pair] = kinds.get(pair, 0) + 1
    print(f"level {level}: one plan and two steps differ in {len(differing)} cells of")
    print(f"  {len(together)}, in columns {columns}")
    print(f"  (one plan, two steps): {kinds}")
    beside = [(x, z) for x, z in columns if x in (25, 39) or z in (34, 41)]
    assert differing and columns == beside, (level, columns)


def a_spillway_over_a_dug_pool(runtime, target):
    """The dam, the weir and the pool solve in one plan, as in two steps with the pool first. In
    both the footing ends under the bed, the water stays in the walled drop, and a second solve
    writes nothing.
    """
    capture, box = shaped((4, 4), ground)
    for level in (0, -2, -1):
        built = []
        for build in (one_plan, pool_first):
            with private_site(target) as site:
                if build is one_plan:
                    case, _ = one_plan(runtime, site, capture, box, earthwork=earth(pool(level)))
                else:
                    case, _ = pool_first(runtime, site, capture, box, level)
                built.append(case.now())
                if build is pool_first and level == 0:
                    # A dug pool lowered under its standing spillway still stops.
                    declare(case, DESIGN, earth(pool(-2)))
                    reason = reasons(case)
                    print(f"the dug pool lowered under the standing spillway: {reason}")
                    assert "spill" in reason and "water_as_stated" in reason, reason
            label = f"level {level}, {build.__name__.replace('_', ' ')}"
            under_the_bed(label, built[-1], level)
            held(label, built[-1], level)
        compare_with_two_steps(level, *built)

    with private_site(target) as site:
        case, _ = one_plan(runtime, site, capture, box, earthwork=earth(CHANNEL))
        straight = ((29, 35), (35, 35), (35, 37), (29, 37))
        under_the_bed("a channel for a pool", case.now(), 0, points=straight)
        held("a channel for a pool", case.now(), 0)

    def deep(x, z):
        return -3 if abs(x - 32) <= 6 and 35 <= z <= 40 else ground(x, z)

    deeper, box = shaped((4, 4), deep)
    with private_site(target) as site:
        case, _ = one_plan(runtime, site, deeper, box)
        held("a deep valley", case.now(), 0)


def a_dam_that_stands_before_its_pool_is_planned(runtime, target):
    """The dam's next solve reads the new pool and takes its footing under the bed. It comes to the
    blocks that the three give when they are planned together on bare ground.
    """
    capture, box = shaped((4, 4), ground)
    with private_site(target) as site:
        together = one_plan(runtime, site, capture, box)[0].now()
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, box)
        declare(case, DAM, grade(AREA, ("dam", "lake")) + LAKE)
        settle(case)
        standing = case.now()
        assert standing[30, 0, 37] == FOOTING, standing[30, 0, 37]
        declare(case, DESIGN, earth(pool(0)))
        print("a dam built first:", settle(case))
        under_the_bed("a dam built first", case.now(), 0)
        held("a dam built first", case.now(), 0)
        differing = differences(case.now(), together)
        print("a dam built first: differs from one plan in", len(differing), "cells", differing[:6])
        assert not differing, differing[:8]


def a_raised_join_over_a_planned_pool(runtime, target):
    """A footing whose last step rises into the pool, also where it bears deeper and the join
    rises all the way back.
    """

    def deep_soil(land):
        land.fill((26, 38), (-4, -3), (35, 40), block("dirt"))

    points = ((26, 35), (38, 35), (38, 37), (26, 37))
    # The lake is a block deeper, so that its bed stays under the ground at its higher level.
    earthwork = earth(pool(0, points=points)).replace("level = 4\n  depth = 4", "level = 5\n  depth = 5")
    with private_site(target) as site:
        case, _ = one_plan(runtime, site, *shaped((4, 4), ground), RAISED, earthwork)
        under_the_bed("a raised join", case.now(), 0, points=points)
    # Deeper bearing puts the last step past the pool, on ground that bears higher than the bed.
    # The join rises from there back into the pool, dug or not, until the pool reaches past it.
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, *shaped((4, 4), ground, deep_soil))
        wide = WIDE_FOOT + RAISED.replace("std_dam", "wide_foot")
        declare(case, wide, earthwork)
        reason = case.stopped()
        print("a raised join on a wide foot:", reason)
        for part in ("footing of dam", "[30, 0, 37]", "Draw the water body pool out past"):
            assert part in reason, reason
        longer = earthwork.replace("37]", "40]")
        assert longer != earthwork
        declare(case, wide, longer)
        print("a raised join on a wide foot, the pool drawn out:", settle(case))
        under_the_bed("a raised join on a wide foot, drawn out", case.now(), 0)
    # On a front toe with faces = back the ground is held at the footing, not the surface.
    low_toe = WIDE_FOOT.replace("wide_foot", "low_toe").replace("deep = 5", "deep = 1")
    wall = DESIGN.replace("type = std_dam", "type = low_toe\n  faces = back")
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, *shaped((4, 4), ground))
        declare(case, low_toe + wall, earth(pool(0)))
        # The upstream retaining face has its own ground requirements. Check the spillway alone.
        solve_by_name(case.ae, site, case.inputs, {"spill": ("urban_infrastructure", "weir")})


def a_pool_with_no_bearing_under_it_is_dug_first(runtime, target):
    """Where the dam has nothing to bear on low enough it stands as it did, and the spillway says
    what to do. A weir whose pool the dam cannot know says why it stops as before.
    """

    # The bottom of the world bears, so only a type that asks no bearing, on a site that ends just
    # under the pool's bed, has nothing to stand on low enough.
    capture, (low, high) = shaped((4, 4), ground)
    shallow = earth(pool(0)).replace("[9, -19, 3]", "[9, -6, 3]")
    assert shallow != earth(pool(0))
    loose = WIDE_FOOT.replace("wide_foot", "loose").replace("water\n", "water\n  bearing = none\n")
    loose = loose.replace("out = 1", "out = 2").replace("deep = 5", "deep = 3")
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, ((low[0], -6, low[2]), high))
        declare(case, loose + DESIGN.replace("std_dam", "loose"), shallow)
        reason = case.stopped()
        print("no bearing under the bed:", reason)
        for part in ("footing of dam", "keep water out of pool", "Dig the pool first"):
            assert part in reason, reason
    for label, design, expected in (
        (
            "a weir without lower",
            DESIGN.replace("  lower = pool\n", ""),
            "Draw a water_body up to the dam's face and name it in lower.",
        ),
        (
            "a lower that is no water body",
            DESIGN.replace("lower = pool", "lower = dam"),
            "The element dam, named in lower, is not a water_body.",
        ),
    ):
        with private_site(target) as site:
            case = Wet(runtime / "ae", site, *shaped((4, 4), ground))
            declare(case, design, earth(pool(0)))
            reason = reasons(case)
            print(f"{label}: {reason}")
            assert "for spill cannot finish" in reason and expected in reason, (label, reason)


def freshly(runtime, target, capture, box, design, earthwork):
    """What a design builds on ground where nothing stood before."""
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, box)
        declare(case, design, earthwork)
        settle(case)
        return case.now()


def a_change_to_a_planned_pool_under_a_spillway(runtime, target):
    """A pool that is deepened, shrunk, moved, raised or replaced, and a pool or a weir that goes,
    each settle in one plan. Where the dam gets back ground that a pool held, it builds what it
    builds on bare ground. Taking out what is left then gives the ground back.
    """
    capture, box = shaped((4, 4), ground)
    moved = ((26, 36), (38, 36), (38, 41), (26, 41))
    other = earth(pool(0, 6, name="other"), ("dam", "spill", "lake", "other"))
    no_pool = earth("", ("dam", "spill", "lake"))
    gone = removed(DESIGN, "spill").replace("  lower = pool\n", "")
    small, shallow = earth(pool(0, points=SMALL)), earth(pool(0, 2))
    alone = earth("", ("dam", "lake"))
    beside = earth(pool(0), ("dam", "lake", "pool"))
    # The design and earthwork changed to, the first earthwork, the pool afterwards, and the design
    # and earthwork that give the same world on bare ground, where the change has to.
    changes = (
        ("deepened", DESIGN, earth(pool(0, 6)), pool(0), (0, 6, POINTS), None),
        ("shallower", DESIGN, shallow, pool(0, 6), (0, 2, POINTS), (DESIGN, shallow)),
        ("smaller", DESIGN, small, pool(0), (0, 3, SMALL), (DESIGN, small)),
        ("moved", DESIGN, earth(pool(0, points=moved)), pool(0), (0, 3, moved), None),
        ("raised", DESIGN, earth(pool(0)), pool(-2), (0, 3, POINTS), None),
        ("repointed", DESIGN.replace("= pool", "= other"), other, pool(0), (0, 6, POINTS), None),
        ("pool and weir out", gone, no_pool, pool(0), None, (DAM, alone)),
        ("weir out", removed(DESIGN, "spill"), earth(pool(0)), pool(0), None, (DAM, beside)),
    )
    for label, design, earthwork, first, after, same in changes:
        with private_site(target) as site:
            case = Wet(runtime / "ae", site, capture, box)
            bare_ground = case.now()
            declare(case, DESIGN, earth(first))
            settle(case)
            built = case.now()
            declare(case, design, earthwork)
            solved, wrote = settle(case)
            print(f"{label}: solved {solved} and wrote {wrote} cells in one plan")
            assert "dam" in solved and wrote and differences(case.now(), built), (label, solved)
            if after:
                under_the_bed(label, case.now(), *after)
            if same:
                differing = differences(case.now(), freshly(runtime, target, capture, box, *same))
                assert not differing, (label, differing[:8])
            take_out_the_rest(label, case, design, bare_ground)

    with private_site(target) as site:
        case, _ = one_plan(runtime, site, capture, box)
        declare(case, removed(DESIGN, "spill"), earth(pool(0)))
        settle(case)
        declare(case, DESIGN.split("weir spill")[0], earth(pool(0), ("dam", "lake", "pool")))
        for saved in (site / "data/solved").glob("spill.*"):
            saved.unlink()
        shutil.rmtree(site / "data/stores/urban_infrastructure/spill")
        _, wrote = settle(case)
        print(f"the weir's declaration deleted once it is gone: {wrote} cells written")
        assert not wrote, wrote

    with private_site(target) as site:
        case, _ = one_plan(runtime, site, capture, box)
        declare(case, DESIGN, no_pool)
        reason = reasons(case)
        print("the pool gone and still named:", reason)
        assert "solved data for dam is stale" in reason and "named pool" in reason, reason


def drained(cells, bare_ground):
    """The cells as the game leaves them once the running water has gone from the air: a capture
    keeps the water that was built into it by hand."""
    return {
        at: AIR
        if content["block"] == "minecraft:water"
        and content["properties"]["level"] != "0"
        and bare_ground.get(at, AIR) == AIR
        else content
        for at, content in cells.items()
    }


def take_out_the_rest(label, case, design, bare_ground, water_ran=False):
    left = bare(removed(design.replace("  remove = yes\n", ""), "dam", "spill"))
    declare(case, left, grade(AREA, ("dam", "spill")))
    wrote = 0
    if water_ran:
        # Where water runs, some of the ground comes back in a second plan, dropped solve or not.
        case.solve()
        wrote = len(applied(case, CUTS))
    solved, again = settle(case)
    wrote += again
    left_behind = drained(case.now(), bare_ground) if water_ran else case.now()
    differing = differences(left_behind, bare_ground)
    print(f"{label}, all taken out: wrote {wrote} cells, {len(differing)} differ from the ground")
    assert wrote and not differing, (label, differing[:8])


def a_spillway_and_its_pool_taken_out_in_any_order(runtime, target):
    capture, box = shaped((4, 4), ground)
    without_weir = removed(DESIGN, "spill")
    for build in (one_plan, pool_first):
        for order in ((), ("spill",), ("spill", "pool")):
            with private_site(target) as site:
                bare_ground = Wet(runtime / "ae", site, capture, box).now()
            with private_site(target) as site:
                case, _ = build(runtime, site, capture, box)
                if order:
                    declare(case, without_weir, earth(pool(0)))
                    settle(case)
                if "pool" in order:
                    unnamed = without_weir.replace("  lower = pool\n", "")
                    declare(case, unnamed, earth("", ("dam", "spill", "lake")))
                    settle(case)
                label = f"{build.__name__}, {' then '.join(order) or 'all at once'}"
                take_out_the_rest(label, case, DESIGN, bare_ground)

    with private_site(target) as site:
        case, _ = one_plan(runtime, site, capture, box)
        declare(case, removed(DESIGN, "dam"), earth(pool(0)))
        reason = reasons(case)
        print("the dam taken out before its weir:", reason)
        assert "Take spill out too" in reason, reason


def let_water_run(case, label):
    """Stands the water that the game then lets run from the sources in the capture."""
    levels = flooded(case.now(), AREA)
    running = {at: block("water", level=str(n)) for at, n in levels.items() if n}
    assert running, label
    case.inputs = with_hand_built(case.site, case.inputs, running)


def a_weir_over_a_shallow_pool_is_taken_out(runtime, target):
    """The dam closes over the walls that the spillway leaves while the pool stays, while it goes in
    the same plan, and before it goes in a later one. With water running through the spillway the
    ground that was left to it is built over, and the next solve has to accept that.
    """
    capture, box = shaped((4, 4), ground)
    shallow = earth(pool(-2, 1))
    stays = (removed(DESIGN, "spill"), shallow)
    goes = (stays[0].replace("  lower = pool\n", ""), earth("", ("dam", "spill", "lake")))
    for label, wet, changes in (
        ("the pool stays", False, (stays,)),
        ("the pool goes too", False, (goes,)),
        ("the pool goes later", False, (stays, goes)),
        ("the pool stays under running water", True, (stays,)),
    ):
        with private_site(target) as site:
            case = Wet(runtime / "ae", site, capture, box)
            bare_ground = case.now()
            declare(case, DESIGN, shallow)
            settle(case)
            built = case.now()
            under_the_bed(label, built, -2, 1)
            walls = [built[at] for at in WALL_CELLS]
            assert walls == [block("stone_bricks")] * len(WALL_CELLS), (label, walls)
            if wet:
                let_water_run(case, label)
            for design, earthwork in changes:
                declare(case, design, earthwork)
                solved, wrote = settle(case)
                print(f"{label}: solved {solved} and wrote {wrote} cells in one plan")
                closed = [case.now()[at] for at in WALL_CELLS]
                assert "dam" in solved and closed == [FOOTING] * len(WALL_CELLS), (label, closed)
            # Water that was built by hand stays in this capture, so only the dry ground compares.
            if not wet:
                take_out_the_rest(label, case, design, bare_ground)


def a_weir_added_to_a_dam_over_a_shallow_pool(runtime, target):
    """A dam that stands without its weir has its footing where the side walls belong. The weir
    builds there in one plan, whether it is added or put back, also after a plan that was dropped or
    rolled back, or with water running from the weir that left. It can be taken out again, and
    taking all out gives the first ground back.
    """
    capture, box = shaped((4, 4), ground)
    shallow = earth(pool(-2, 1))
    gone = removed(DESIGN, "spill")
    dam_and_pool = grade(AREA, ("dam", "lake", "pool")) + LAKE + pool(-2, 1)
    for label, put_back, wet, roll_back in (
        ("added", False, False, None),
        ("put back", True, False, None),
        ("added after a dropped plan", False, False, False),
        ("put back after a rolled back plan", True, False, True),
        ("put back under running water", True, True, None),
    ):
        with private_site(target) as site:
            case = Wet(runtime / "ae", site, capture, box)
            bare_ground = case.now()
            declare(case, *((DESIGN, shallow) if put_back else (DAM, dam_and_pool)))
            settle(case)
            if wet:
                let_water_run(case, label)
            if put_back:
                declare(case, gone, shallow)
                settle(case)
            declare(case, DESIGN, shallow)
            if roll_back is not None:
                dropped(case, roll_back)
            solved, wrote = settle(case)
            print(f"{label}: solved {solved} and wrote {wrote} cells in one plan")
            walls = [case.now()[at] for at in WALL_CELLS]
            assert walls == [block("stone_bricks")] * len(WALL_CELLS), (label, walls)
            # A dropped plan leaves solves that are still current, which are not solved again.
            assert roll_back is not None or "spill" in solved, (label, solved)
            under_the_bed(label, case.now(), -2, 1)
            declare(case, gone, shallow)
            settle(case)
            closed = [case.now()[at] for at in WALL_CELLS]
            assert closed == [FOOTING] * len(WALL_CELLS), (label, closed)
            declare(case, DESIGN, shallow)
            settle(case)
            take_out_the_rest(label, case, DESIGN, bare_ground, wet)

    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, box)
        declare(case, DAM, dam_and_pool)
        settle(case)
        case.inputs = with_hand_built(case.site, case.inputs, {WALL_CELLS[0]: block("oak_planks")})
        declare(case, DESIGN, shallow)
        reason = reasons(case)
        print("a block that the dam did not build:", reason)
        assert "captured minecraft:oak_planks" in reason, reason


def dropped(case, roll_back):
    """Solves the take-out and drops it: the plan is never applied, or is applied and rolled back,
    which gives back exactly what stood."""
    case.solve()
    if not roll_back:
        return
    event = run(case.ae, case.site, "plan", *case.inputs)[-1]
    assert event["event"] == "finished", event
    cells = planned_cells(case.site / event["path"])
    placed = {tuple(cell["at"]): cell.get("to", AIR) for cell in cells}
    before = case.now()
    receipt = apply(case, event["plan_id"])
    case.inputs = with_hand_built(case.site, case.inputs, placed)
    restored = {tuple(cell["at"]): cell["write"] for cell in rollback(case, receipt)}
    assert restored == {at: before[at] for at in placed}, sorted(restored.items())[:6]
    case.inputs = taken_after(case.site, with_hand_built(case.site, case.inputs, restored))


def a_dam_solves_again_over_a_take_out_that_was_dropped(runtime, target):
    """The take-out's solve puts the spillway's walls into the dam's record, though the world holds
    them until its plan is applied. The dam takes them back, also where water runs through the
    spillway into cells that the record gives to the dam: it builds what it builds where no solve
    was dropped, and taking both out still ends at the ground from before them. A spillway put back
    under running water keeps that ground, so it can be taken out on its own and with its dam.
    """
    capture, box = shaped((4, 4), ground)
    shallow = earth(pool(-2, 1))
    gone = removed(DESIGN, "spill")

    # The world that the take-out gives where it was never dropped.
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, box)
        declare(case, DESIGN, shallow)
        settle(case)
        declare(case, gone, shallow)
        settle(case)
        direct = case.now()

    # The same under running water.
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, box)
        declare(case, DESIGN, shallow)
        settle(case)
        let_water_run(case, "direct under running water")
        declare(case, gone, shallow)
        settle(case)
        direct_wet = case.now()

    for label, roll_back, wet, design, weir_first in (
        ("rolled back, then nothing changed", True, False, gone, False),
        ("not applied, then the weir put back", False, False, DESIGN, False),
        ("not applied, then both taken out", False, False, None, False),
        ("rolled back, then the weir put back under running water", True, True, DESIGN, True),
        ("rolled back, then put back under water and both taken out", True, True, DESIGN, False),
        ("not applied, then put back under water and the weir taken out", False, True, DESIGN, True),
    ):
        with private_site(target) as site:
            case = Wet(runtime / "ae", site, capture, box)
            bare_ground = case.now()
            declare(case, DESIGN, shallow)
            settle(case)
            if wet:
                let_water_run(case, label)
            built = case.now()
            declare(case, gone, shallow)
            dropped(case, roll_back)
            if design is not None:
                declare(case, design, shallow)
                if design == gone:
                    dam = {"dam": ("urban_infrastructure", "wall")}
                    solve_by_name(case.ae, case.site, case.inputs, dam)
                _, wrote = settle(case)
                differing = differences(case.now(), direct if design == gone else built)
                print(f"{label}: wrote {wrote} cells, {len(differing)} differ")
                assert not differing, (label, differing[:8])
                if design == DESIGN:
                    assert not wrote, (label, wrote)
                    if not wet:
                        continue
            if weir_first:
                declare(case, gone, shallow)
                settle(case)
                left = drained(case.now(), bare_ground)
                differing = differences(left, drained(direct_wet, bare_ground))
                print(f"{label}, the weir taken out: {len(differing)} differ")
                assert not differing, (label, differing[:8])
            take_out_the_rest(label, case, DESIGN, bare_ground, wet)


def a_pool_that_leaves_from_under_a_spillway(runtime, target):
    """The dam gets the ground of a dug pool back and builds what it builds on bare ground, also
    where the take-out was first dropped or rolled back, or water runs through the spillway. Both
    can be put back and taken out again.
    """
    capture, box = shaped((4, 4), ground)
    dug = earth(pool(0, 6))
    gone = removed(DESIGN, "spill").replace("  lower = pool\n", "")
    no_pool = earth("", ("dam", "spill", "lake"))
    fresh = freshly(runtime, target, capture, box, DAM, earth("", ("dam", "lake")))
    for label, roll_back, wet in (
        ("a dropped take-out", False, False),
        ("a rolled back take-out", True, False),
        ("a take-out under running water", None, True),
    ):
        with private_site(target) as site:
            case = Wet(runtime / "ae", site, capture, box)
            bare_ground = case.now()
            declare(case, DESIGN, dug)
            settle(case)
            if wet:
                let_water_run(case, label)
            declare(case, gone, no_pool)
            if not wet:
                dropped(case, roll_back)
            for again in (False, True):
                if again:
                    declare(case, DESIGN, dug)
                    settle(case)
                    declare(case, gone, no_pool)
                settle(case)
                left = drained(case.now(), fresh) if wet else case.now()
                differing = differences(left, fresh)
                print(f"{label}: {len(differing)} cells differ from the dam on bare ground")
                assert not differing, (label, again, differing[:8])
            take_out_the_rest(label, case, gone, bare_ground, wet)


def work(name, box, fits):
    return grade(box, fits).replace("earthwork grade", f"earthwork {name}")


def a_pool_that_stays_under_a_spillway(runtime, target):
    """A spillway that names no pool takes the water of the world, and an earthwork that doesn't fit
    the dam doesn't dig its pool again around it. The dam leaves such water where it is, and each
    case settles in one plan. Only the dam and the spillway may build into it.
    """
    capture, box = shaped((4, 4), ground)
    unnamed = DESIGN.replace("  lower = pool\n", "")
    dug = grade(AREA, ("pool",)) + pool(0)
    lake = work("grade", ((9, -19, 3), (55, 26, 33)), ("dam", "spill", "lake")) + LAKE
    apart = work("works", ((9, -19, 34), (55, 26, 43)), ("pool",)) + pool(0)
    # A narrow pool under a narrow spillway, and beside it another that a second earthwork dug.
    narrow = pool(0, points=((27, 35), (34, 35), (34, 38), (27, 38)))
    foot = work("foot", ((9, -19, 34), (35, 26, 43)), ("dam", "spill", "pool")) + narrow
    other = water_body("other", [(37, 35), (40, 35), (40, 40), (37, 40)], 0, 3)
    right = work("works", ((36, -19, 34), (55, 26, 43)), ("other",)) + other
    for label, first, then in (
        ("no lower, the pool dug first", ("", dug), (unnamed, earth(pool(0)))),
        ("lower removed later", (DESIGN, earth(pool(0))), (unnamed, earth(pool(0)))),
        ("no lower, the pool of a second earthwork", ("", apart), (unnamed, lake + apart)),
        (
            "a second pool beside the first",
            ("", right),
            (DESIGN.replace("clear_width = 5", "clear_width = 3"), lake + foot + right),
        ),
    ):
        with private_site(target) as site:
            case = Wet(runtime / "ae", site, capture, box)
            declare(case, *first)
            settle(case)
            water = [at for at, cell in case.now().items() if cell == block("water", level="0")]
            declare(case, *then)
            solved, wrote = settle(case)
            lost = sorted(at for at in water if case.now()[at] != block("water", level="0"))
            print(f"{label}: solved {solved}, wrote {wrote} cells, {len(lost)} of the water lost")
            masonry = (FOOTING, block("stone_bricks"))
            assert water and all(case.now()[at] in masonry for at in lost), (label, lost[:8])


POOL_CHECKS = (
    a_spillway_over_a_dug_pool,
    a_dam_that_stands_before_its_pool_is_planned,
    a_raised_join_over_a_planned_pool,
    a_pool_with_no_bearing_under_it_is_dug_first,
    a_change_to_a_planned_pool_under_a_spillway,
    a_spillway_and_its_pool_taken_out_in_any_order,
    a_weir_over_a_shallow_pool_is_taken_out,
    a_weir_added_to_a_dam_over_a_shallow_pool,
    a_dam_solves_again_over_a_take_out_that_was_dropped,
    a_pool_that_leaves_from_under_a_spillway,
    a_pool_that_stays_under_a_spillway,
)
