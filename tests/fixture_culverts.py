"""The kind `culvert` against the real runtime: a channel under a road, on ground shaped for each
case.

What a plan leaves in the world is judged here without the extension's own check. Water runs
through from one end of the channel to the other, every cell beside it or under it is water, a
block that was there before or a block of a kit, and no water lies where none lay before.
"""

import functools
import json
import shutil

import shipped_kits
from fixture_acceptance import STRUCTURE_FILES
from fixture_ae import run
from fixture_capture import planned_cells
from fixture_publication import private_site
from fixture_road import ROAD_FILES
from fixture_wall_gate import answers, solve_by_name
from fixture_wall_water import CUTS, WATER, Wet, applied, assert_holds, grade, water_of
from fixture_walls import shaped
from fixture_world import assembly, add_design
from gate_capture import DIRT
from gate_cases import CASES
from gate_engine import Plan, planned_elements
from gate_run import check_plan
from proof.catalog import CASES as PROOF_CASES
from proof.terrain import block_state

# What an earthwork fills and lines with.
FILL = {"minecraft:dirt", "minecraft:grass_block", "minecraft:stone"}
SIDES = ((-1, 0, 0), (1, 0, 0), (0, 0, -1), (0, 0, 1), (0, -1, 0))
STEPS = (*SIDES, (0, 1, 0))
BOX = ((0, -64, 0), (63, 31, 47))
# The earthwork stays above the bedrock that the ground lies on.
GRADED = ((0, -16, 0), (63, 31, 47))


def channel(xs=(30, 32), level=-1, bed=-3, surface=0, chunks=(4, 3)):
    """Flat ground at `surface` with a channel of still water along z, and its box. `bed` is the
    bed's y, or gives it by x and z."""
    floor = bed if callable(bed) else lambda x, z: bed

    def shape(land):
        land.water(xs, (0, 16 * chunks[1] - 1), level, floor)

    return shaped(chunks, lambda x, z: surface, shape)


def culvert(path, *members, name="pipe"):
    points = ", ".join("[" + ", ".join(map(str, point)) + "]" for point in path)
    lines = (f"path = [{points}]", *members)
    return f"culvert {name} {{\n" + "".join(f"  {line}\n" for line in lines) + "}\n"


def road(y=5, z=24, ends=(4, 59), name="street"):
    return (
        f"road {name} {{\n  line = [[{ends[0]}, {y}, {z}], [{ends[1]}, {y}, {z}]]\n"
        '  width = 9\n  fill = 12\n  kit = "kits/proof_road.aekit"\n}\n'
    )


ACROSS = ((31, 0, 14), (31, 0, 34))


def site_of(runtime, site, ground):
    capture, box = ground
    return Wet(runtime / "ae", site, capture, box)


def banked(box, fits, slope=3):
    """An earthwork that may bring its bank to the water, which a road above the channel needs.
    The channel's sides stand straight, so the slopes allow a drop of `slope` blocks in a column."""
    text = grade(box, fits).replace("replant = none", "replant = none\n  shoreline = change")
    return text.replace("_slope = 1", f"_slope = {slope}")


def lay(case, members=("crosses = [street]",), deck=5, fits=("street", "pipe"), slope=3):
    """Write the road, the culvert and the earthwork that carries the road over it."""
    case.write("road.ae", road(deck), ("street",), ROAD_FILES)
    case.write("pipe.ae", culvert(ACROSS, *members), ("pipe",))
    case.write("grade.ae", banked(GRADED, fits, slope), ("grade",), "solved")


def built(case):
    """Solve and plan, then solve and plan again over what stands, which changes nothing. The
    earthwork may pass over a cell of what is built already."""
    case.solve()
    case.plan(CUTS)
    case.solve()
    again = case.plan(CUTS)
    assert not again, sorted(again)[:8]


def through(case, before, ends=(0, 47)):
    """The water of the finished world runs from one edge of the capture to the other through
    ground that holds it, and lies nowhere that was dry. Gives the water."""
    now = case.now()
    water = water_of(now)
    assert water <= before, sorted(water - before)[:8]
    seen = {at for at in water if at[2] == ends[0]}
    todo = list(seen)
    while todo:
        x, y, z = todo.pop()
        for step in STEPS:
            near = (x + step[0], y + step[1], z + step[2])
            if near in water and near not in seen:
                seen.add(near)
                todo.append(near)
    assert any(at[2] == ends[1] for at in seen), sorted({at[2] for at in seen})
    assert seen == water, sorted(water - seen)[:8]
    edge = {(at[0], at[2]) for at in water if at[2] in ends}
    assert_holds(now, edge)
    return water


def filled_beside(case, water):
    """The cells beside or under the water that hold ground which a plan put there."""
    now = case.now()
    found = set()
    for x, y, z in water:
        for step in SIDES:
            near = (x + step[0], y + step[1], z + step[2])
            content = now.get(near)
            if content and content["block"] in FILL and content != case.start.get(near):
                found.add((near, content["block"]))
    return sorted(found)


def assert_dry_above(case, water, xs=(30, 32), zs=(15, 33), top=0):
    """The barrel's air over the water is air."""
    now = case.now()
    held = sorted(
        ((x, y, z), now[x, y, z]["block"])
        for x in range(xs[0], xs[1] + 1)
        for z in range(zs[0], zs[1] + 1)
        for y in range(top, top + 1)
        if (x, y, z) in now and (x, y, z) not in water and now[x, y, z]["block"] != "minecraft:air"
    )
    assert not held, held[:8]


PIPE = {"pipe": ("urban_infrastructure", "culvert")}
EARTHWORK = {"grade": ("earthworks", "earthwork")}


def settled(case):
    """Solve the culvert and then the earthwork again over what is built, which plans nothing, and
    give the culvert the same answer a third time, byte for byte."""
    solve_by_name(case.ae, case.site, case.inputs, PIPE)
    second = answers(case.site)
    solve_by_name(case.ae, case.site, case.inputs, EARTHWORK)
    assert not case.plan(CUTS), "a second solve plans something"
    solve_by_name(case.ae, case.site, case.inputs, PIPE)
    third = answers(case.site)
    for file, data in third.items():
        if file.startswith("pipe."):
            assert data == second[file], f"{file}: a third solve gave another answer"


def assert_barrel(case, xs=(30, 32), ys=(-2, 0), zs=(15, 33)):
    """Nothing but water and air is in the barrel, so no earthwork laid anything into it."""
    now = case.now()
    held = sorted(
        ((x, y, z), now[x, y, z]["block"])
        for x in range(xs[0], xs[1] + 1)
        for y in range(ys[0], ys[1] + 1)
        for z in range(zs[0], zs[1] + 1)
        if (x, y, z) in now and now[x, y, z]["block"] not in (WATER, "minecraft:air")
    )
    assert not held, (len(held), held[:8])


def a_road_a_culvert_and_an_earthwork_solve_in_one_run(runtime, target):
    """The ground of the proof case `culvert`: a road on its own fill over water that is only in
    the world. The water runs through, the solve before the build gives the same answer twice, and
    so does the solve after it."""
    with private_site(target) as site:
        case = site_of(runtime, site, (PROOF_CASES["culvert"].world(), BOX))
        before = water_of(case.now())
        lay(case)
        summaries = case.solve()
        print("    ", summaries["pipe"])
        first = answers(case.site)
        solve_by_name(case.ae, case.site, case.inputs, PIPE)
        assert answers(case.site) == first, "a second solve gave another answer"
        # The earthwork holds a digest of the culvert's files, which that solve wrote anew.
        case.solve()
        built(case)
        water = through(case, before)
        assert water == before, sorted(before - water)[:8]
        assert not filled_beside(case, water), filled_beside(case, water)[:8]
        assert_dry_above(case, water)
        assert_barrel(case)
        assert (31, 5, 24) in case.now() and (31, 1, 24) in case.now()
        settled(case)


def a_road_level_with_the_ground_over_a_deep_channel(runtime, target):
    """The road lies level with the banks, and the earthwork fills the channel over the barrel up
    to the deck."""
    with private_site(target) as site:
        case = site_of(runtime, site, channel(level=-6, bed=-8))
        before = water_of(case.now())
        lay(case, deck=0, slope=8)
        built(case)
        water = through(case, before)
        assert not filled_beside(case, water), filled_beside(case, water)[:8]
        assert_barrel(case, ys=(-7, -5))
        assert all((31, y, 24) in case.now() for y in range(-4, 0))
        settled(case)



def a_road_built_first_and_its_culvert_after_it(runtime, target):
    """An embankment stands across the channel, wide enough that the road needs no slopes of its
    own. The road is built on it, and then the culvert. The water runs through, and the earthwork
    lays nothing back into the barrel."""

    with private_site(target) as site:
        case = site_of(runtime, site, channel_with(wide_embankment))
        case.write("road.ae", road(5), ("street",), ROAD_FILES)
        # The embankment's own faces stand straight, which the slopes have to allow.
        case.write("grade.ae", banked(GRADED, ("street",), 8), ("grade",), "solved")
        built(case)
        case.write("pipe.ae", culvert(ACROSS, "crosses = [street]"), ("pipe",))
        case.write("grade.ae", banked(GRADED, ("street", "pipe"), 8), ("grade",), "solved")
        built(case)
        assert_runs_through(case, straight())
        assert_barrel(case)
        settled(case)


def a_culvert_built_first_and_its_road_after_it(runtime, target):
    """The culvert is built in the open channel, and the road's embankment comes over it."""
    with private_site(target) as site:
        case = site_of(runtime, site, channel())
        before = water_of(case.now())
        case.write("pipe.ae", culvert(ACROSS), ("pipe",))
        case.build(CUTS)
        lay(case)
        built(case)
        through(case, before)
        assert_barrel(case)
        assert (31, 4, 24) in case.now()
        settled(case)


def a_road_moved_and_a_culvert_made_longer_and_moved_back(runtime, target):
    """The road moves along the channel before it is built, since the stand-in road cannot move
    afterwards, and back where it was the plan is the same. The built culvert is made longer and
    then as short as it was, and the world is as it was."""
    longer = ((31, 0, 11), (31, 0, 38))
    with private_site(target) as site:
        case = site_of(runtime, site, channel())
        before = water_of(case.now())
        lay(case)
        case.solve()
        planned = case.planned(CUTS)
        case.write("road.ae", road(5, 27), ("street",), ROAD_FILES)
        case.solve()
        assert case.planned(CUTS) != planned, "the road did not move"
        case.write("road.ae", road(5), ("street",), ROAD_FILES)
        case.solve()
        assert case.planned(CUTS) == planned, "the plan did not come back"
        built(case)
        first = case.now()
        for path in (longer, ACROSS):
            case.write("pipe.ae", culvert(path, "crosses = [street]"), ("pipe",))
            built(case)
            through(case, before)
        now = case.now()
        differs = sorted(at for at in first.keys() | now.keys() if first.get(at) != now.get(at))
        assert not differs, (len(differs), [(at, first.get(at), now.get(at)) for at in differs[:6]])


def a_second_culvert_beside_the_first(runtime, target):
    """Two channels side by side, far enough apart that the headwalls do not meet. One culvert is
    built, then the other beside it, and then one road over both."""

    def shape(land):
        land.water((18, 20), (0, 47), -1, lambda _x, _z: -3)
        land.water((30, 32), (0, 47), -1, lambda _x, _z: -3)

    beside = ((19, 0, 14), (19, 0, 34))
    with private_site(target) as site:
        case = site_of(runtime, site, shaped((4, 3), lambda x, z: 0, shape))
        before = water_of(case.now())
        case.write("pipe.ae", culvert(ACROSS), ("pipe",))
        case.build(CUTS)
        case.write("other.ae", culvert(beside, name="other"), ("other",))
        built(case)
        lay(case, fits=("street", "pipe", "other"))
        case.write(
            "other.ae", culvert(beside, "crosses = [street]", name="other"), ("other",)
        )
        built(case)
        water = water_of(case.now())
        assert water == before, (sorted(before - water)[:8], sorted(water - before)[:8])
        assert_holds(case.now(), {(x, z) for x, _, z in water if z in (0, 47)})
        assert_barrel(case)
        assert_barrel(case, xs=(18, 20))


def channel_with(extra, water=None, surface=0, chunks=(4, 3)):
    """Flat ground with water in the columns of `water`, which maps x and z to the bed, and what
    `extra` shapes."""
    cells = water or {(x, z): -3 for x in (30, 31, 32) for z in range(16 * chunks[1])}

    def shape(land):
        for (x, z), bed in cells.items():
            land.water((x, x), (z, z), -1, lambda _x, _z, bed=bed: bed)
        if extra:
            extra(land)

    return shaped(chunks, lambda x, z: surface, shape)


def flowed(now):
    """The cells that hold water once it has run sideways and down from where it stands. A plan
    writes no water, so a barrel through ground is dry until the game has run."""
    seen = water_of(now)
    todo = list(seen)
    while todo:
        x, y, z = todo.pop()
        for step in (*SIDES, (0, -1, 0)):
            near = (x + step[0], y + step[1], z + step[2])
            content = now.get(near)
            if content and content["block"] == "minecraft:air" and near not in seen:
                seen.add(near)
                todo.append(near)
    return seen


def assert_runs_through(case, channel, start=lambda at: at[2] == 0, end=lambda at: at[2] == 47):
    """Water can run from the one end to the other, and on its way it stays under its level and
    within two blocks of the channel that it came from, no deeper than that channel."""
    wet = flowed(case.now())
    seen = {at for at in wet if start(at)}
    todo = list(seen)
    while todo:
        x, y, z = todo.pop()
        for step in STEPS:
            near = (x + step[0], y + step[1], z + step[2])
            if near in wet and near not in seen:
                seen.add(near)
                todo.append(near)
    assert any(end(at) for at in seen), ("water stops", sorted({at[2] for at in seen}))

    def kept(at):
        x, y, z = at
        around = ((x + i, z + k) for i in range(-2, 3) for k in range(-2, 3))
        return y <= -1 and any(column in channel and channel[column] < y for column in around)

    spilled = sorted(at for at in wet if not kept(at))
    assert not spilled, (len(spilled), spilled[:8])


def straight(width=3, bed=-3, x=30):
    return {(x + i, z): bed for i in range(width) for z in range(48)}


def stepped(*beds):
    """A channel 3 wide whose bed is `beds` in runs of equal length."""
    return {
        (x, z): beds[z * len(beds) // 48] for x in (30, 31, 32) for z in range(48)
    }


BENT = {(x, z): -3 for x in (30, 31, 32) for z in range(27)} | {
    (x, z): -3 for x in range(30, 64) for z in (24, 25, 26)
}


def wide_embankment(land):
    """An embankment that a road at Y 5 lies on without a slope of its own."""
    land.fill((0, 63), (-2, 4), (16, 32), DIRT)


def embanked(land):
    land.fill((0, 63), (-2, 3), (20, 28), DIRT)


def cave(land):
    embanked(land)
    land.fill((28, 34), (-12, -5), (18, 30), block_state("minecraft:air"))


def shipped(case, kit):
    folder = assembly(case.site) / "data/kits"
    folder.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(shipped_kits.KITS / f"{kit}.aekit", folder / f"{kit}.aekit")
    return f'kit = "kits/{kit}.aekit"'


def slanted():
    return {(20 + z // 3 + i, z): -3 for i in range(3) for z in range(48)}


# The channel of each shape.
CHANNELS = {
    "one_wide": straight(1, x=31),
    "nine_wide": straight(9, x=27),
    "five_deep": straight(bed=-6),
    "slanted": slanted(),
    "bent": BENT,
    "two_steps": stepped(-3, -4, -5),
    "over_a_cave": straight(),
    "with_a_lake_at_its_end": straight() | {(x, z): -3 for x in range(18, 45) for z in range(36, 48)},
    "with_retaining_headwalls": straight(),
}

def through_the_embankment(name, path, kit, members=(), ground=embanked):
    return channel_with(ground, CHANNELS[name]), path, kit, members


def bent_embankment(land):
    land.fill((20, 45), (-2, 3), (14, 20), DIRT)


# The ground of each shape, the culvert's path, its kit and its other members.
SHAPES = {
    "one_wide": through_the_embankment("one_wide", ACROSS, "plain_stone"),
    "nine_wide": through_the_embankment("nine_wide", ACROSS, "modern_concrete"),
    "five_deep": through_the_embankment("five_deep", ACROSS, "plain_stone"),
    "slanted": through_the_embankment("slanted", ((25, 0, 12), (33, 0, 36)), "modern_concrete"),
    "bent": through_the_embankment(
        "bent", ((31, 0, 10), (31, 0, 25), (46, 0, 25)), "plain_stone", ground=bent_embankment
    ),
    "two_steps": through_the_embankment("two_steps", ACROSS, "modern_concrete"),
    "over_a_cave": through_the_embankment("over_a_cave", ACROSS, "plain_stone", ground=cave),
    "with_a_lake_at_its_end": through_the_embankment(
        "with_a_lake_at_its_end", ACROSS, "modern_concrete"
    ),
    "with_retaining_headwalls": through_the_embankment(
        "with_retaining_headwalls", ACROSS, "plain_stone", ("headwall = std_retaining",)
    ),
}


def a_culvert_through_an_embankment(name, runtime, target):
    """The culvert alone opens the embankment to the water, and solving it again plans nothing."""
    ground, path, kit, members = SHAPES[name]
    with private_site(target) as site:
        case = site_of(runtime, site, ground)
        case.write("pipe.ae", culvert(path, shipped(case, kit), *members), ("pipe",))
        summaries, placed = case.build(CUTS)
        print("    ", name, summaries["pipe"])
        assert placed
        if name == "bent":
            assert_runs_through(case, CHANNELS[name], end=lambda at: at[0] == 63)
        else:
            assert_runs_through(case, CHANNELS[name])


STREAM = (
    "water_body stream {\n  shape = channel\n  width = 3\n"
    "  points = [[31, 0, 4], [31, 0, 43]]\n  level = -1\n  depth = 2\n}\n"
)


def on_a_water_body(dug_first, runtime, target):
    """The culvert serves a water body, which an earlier plan has dug or the same plan digs. Its
    water fills the barrel."""
    flat = shaped((4, 3), lambda x, z: 0)
    with private_site(target) as site:
        case = site_of(runtime, site, flat)
        if dug_first:
            case.write("grade.ae", banked(GRADED, ("stream",)) + STREAM, ("grade",), "solved")
            case.build(CUTS)
        case.write("road.ae", road(5), ("street",), ROAD_FILES)
        case.write(
            "pipe.ae", culvert(ACROSS, "channel = stream", "crosses = [street]"), ("pipe",)
        )
        fits = ("street", "pipe", "stream")
        case.write("grade.ae", banked(GRADED, fits) + STREAM, ("grade",), "solved")
        summaries = case.solve()
        print("    ", summaries["pipe"])
        built(case)
        channel = {(x, z): -3 for x in (30, 31, 32) for z in range(4, 44)}
        assert_runs_through(case, channel, lambda at: at[2] == 4, lambda at: at[2] == 43)
        water = water_of(case.now())
        barrel = {(x, y, z) for x in (30, 31, 32) for y in (-2, -1) for z in range(15, 34)}
        assert barrel <= water, sorted(barrel - water)[:8]
        assert_barrel(case)
        assert_holds(case.now())
        settled(case)
        away = STREAM.replace("[31,", "[50,")
        case.write("grade.ae", banked(GRADED, fits) + away, ("grade",), "solved")
        by_name = ("pipe", "--component", "urban_infrastructure", "--solver", "culvert")
        result = run(case.ae, case.site, "solve", *by_name, *case.inputs, expect=1)[-1]["result"]
        assert result["outcome"] == "stopped", result
        print("     the channel moved away:", result["report"]["summary"])


def a_culvert_on_a_slanted_water_body(runtime, target):
    """The channel runs at a slant across the blocks. The barrel follows its line, and the headwalls
    leave its water open, so the earthwork solves over them."""
    flat = shaped((4, 3), lambda x, z: 0)
    stream = STREAM.replace("[31, 0, 43]", "[29, 0, 43]").replace("width = 3", "width = 4")
    path = ((31, 0, 13), (30, 0, 33))
    with private_site(target) as site:
        case = site_of(runtime, site, flat)
        case.write("road.ae", road(5), ("street",), ROAD_FILES)
        members = ("channel = stream", "crosses = [street]")
        case.write("pipe.ae", culvert(path, *members), ("pipe",))
        fits = ("street", "pipe", "stream")
        case.write("grade.ae", banked(GRADED, fits) + stream, ("grade",), "solved")
        case.build(CUTS)
        assert_holds(case.now())


def a_culvert_made_shorter_on_a_slanted_water_body(runtime, target):
    """The new headwalls stand where the earthwork had filled against the first ones. The culvert
    reads that ground as it was before both, also once the cells are its own, so it settles, and it
    stands as one that was built short."""
    flat = shaped((4, 3), lambda x, z: 0)
    stream = STREAM.replace("[31, 0, 43]", "[27, 0, 43]").replace("width = 3", "width = 4")
    short = ((30, 0, 16), (28, 0, 30))
    ends = []
    for paths in ((((30, 0, 13), (28, 0, 33)), short), (short,)):
        with private_site(target) as site:
            case = site_of(runtime, site, flat)
            case.write("grade.ae", banked(GRADED, ("stream",)) + stream, ("grade",), "solved")
            case.solve()
            applied(case, CUTS)
            case.write("grade.ae", banked(GRADED, ("pipe", "stream")) + stream, ("grade",), "solved")
            for path in paths:
                case.write("pipe.ae", culvert(path, "channel = stream"), ("pipe",))
                case.solve()
                # With receipts, which tell the culvert what stood there first.
                applied(case, CUTS)
                case.solve()
                again = case.plan(CUTS)
                assert not again, sorted(again.items())[:8]
            ends.append(case.now())
    moved, fresh = ends
    lining = {at for at, content in fresh.items() if "andesite" in content["block"]}
    assert lining, "no lining"
    wrong = sorted(at for at in lining if moved[at] != fresh[at])
    assert not wrong, [(at, moved[at], fresh[at]) for at in wrong[:8]]


def a_culvert_that_cannot_be_built_stops(runtime, target):
    """No water on the path, a barrel narrower than the channel, and a road too low for it."""
    for words, members, path, deck in (
        ("water", (), ((45, 0, 14), (45, 0, 34)), 5),
        ("clear_width", ("clear_width = 1",), ACROSS, 5),
        ("deck", ("crosses = [street]",), ACROSS, 1),
    ):
        with private_site(target) as site:
            case = site_of(runtime, site, channel())
            case.write("road.ae", road(deck), ("street",), ROAD_FILES)
            case.write("pipe.ae", culvert(path, *members), ("pipe",))
            reason = case.stopped()
            print("    ", reason)
            assert words in reason, reason


def the_gate_case_of_a_culvert(runtime, target):
    """The gate case `culvert-through`, planned: it stays in its box, every element has a cell, and
    the stream runs from one end to the other through the embankment with no water cell changed."""
    gate = CASES["culvert-through"]
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, gate.world(), ((0, -64, 0), (95, 31, 79)))
        for design in gate.designs:
            add_design(site, design)
        case.designs = {
            "street": ("road.ae", ROAD_FILES),
            "pipe": ("pipe.ae", STRUCTURE_FILES),
            "grade": ("ground.ae", "solved"),
        }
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
        assert water_of(case.now()) == before
        through(case, before, ends=(0, 79))


def plant(name, **properties):
    return block_state("minecraft:" + name, **properties)


# Water plants by cell, under the barrel's walls and roof or beside them: both halves of a tall
# seagrass, kelp that rises over the roof from the barrel and from a wall, sea pickles and a
# waterlogged coral, and one outside the barrel, whose bed stays.
PLANTS = {
    (31, -2, 17): plant("seagrass"),
    (30, -2, 16): plant("tall_seagrass", half="lower"),
    (30, -1, 16): plant("tall_seagrass", half="upper"),
    (32, -2, 18): plant("kelp_plant"),
    (32, -1, 18): plant("kelp", age="1"),
    **{(33, y, 30): plant("kelp_plant") for y in range(-2, 1)},
    (33, 1, 30): plant("kelp", age="1"),
    (30, -2, 31): plant("small_dripleaf", half="lower", waterlogged="true", facing="north"),
    (30, -1, 31): plant("small_dripleaf", half="upper", waterlogged="true", facing="north"),
    (32, -1, 16): plant("seagrass"),
    (31, -2, 10): plant("seagrass"),
}
# A step of the bed inside the barrel, under one of the seagrasses.
STEP = (32, -2, 16)
LONGER = ((31, 0, 12), (31, 0, 36))


def over_water_plants(land):
    embanked(land)
    land.column(STEP[0], STEP[2], STEP[1], STEP[1], DIRT)
    for (x, y, z), content in PLANTS.items():
        land.column(x, z, y, y, content)


def a_culvert_over_water_plants(runtime, target):
    """The plants that lose their bed are water in the barrel, and a take-out gives them back. A
    solve of what is built changes nothing."""
    with private_site(target) as site:
        case = site_of(runtime, site, channel_with(over_water_plants))
        case.write("pipe.ae", culvert(ACROSS), ("pipe",))
        start = case.now()
        case.solve()
        case.plan()
        first = case.now()
        dry = {
            at: first[at]["block"]
            for at in PLANTS
            if at[1] <= -1 and at[0] != 33 and first[at] != start[at] and first[at]["block"] != WATER
        }
        assert not dry, sorted(dry.items())[:8]
        assert first[31, -2, 10] == start[31, -2, 10]
        assert first[STEP]["block"] == WATER, first[STEP]
        solve_by_name(case.ae, case.site, case.inputs, PIPE)
        second = answers(case.site)
        assert not case.plan(), "a second solve plans something"
        solve_by_name(case.ae, case.site, case.inputs, PIPE)
        third = answers(case.site)
        assert third == second, sorted(name for name in third if third[name] != second.get(name))
        for members in ((LONGER,), (ACROSS, "remove = yes")):
            case.write("pipe.ae", culvert(*members), ("pipe",))
            case.build()
        now = case.now()
        changed = {at: (start[at], now[at]) for at in start if start[at] != now[at]}
        assert not changed, (len(changed), sorted(changed.items())[:8])


def a_culvert_gives_back_the_dripleaf_at_its_mouths(runtime, target):
    """A dripleaf grows on the bed that a headwall's footing takes, outside the barrel."""
    leaves = {
        (x, y, z): plant("small_dripleaf", half=half, waterlogged="true", facing="north")
        for x in (30, 32)
        for z in (13, 14, 34, 35)
        for y, half in ((-2, "lower"), (-1, "upper"))
    }

    def grown(land):
        for (x, y, z), content in leaves.items():
            land.column(x, z, y, y, content)

    with private_site(target) as site:
        case = site_of(runtime, site, channel_with(grown))
        start = case.now()
        path = ((31, 0, 14), (31, 0, 34))
        for members in ((path,), (path, "remove = yes")):
            case.write("pipe.ae", culvert(*members), ("pipe",))
            case.build()
        now = case.now()
        changed = {at: (start[at], now[at]) for at in start if start[at] != now[at]}
        assert not changed, (len(changed), sorted(changed.items())[:8])


CULVERT_CHECKS = (
    a_road_a_culvert_and_an_earthwork_solve_in_one_run,
    a_road_level_with_the_ground_over_a_deep_channel,
    a_road_built_first_and_its_culvert_after_it,
    a_culvert_built_first_and_its_road_after_it,
    a_road_moved_and_a_culvert_made_longer_and_moved_back,
    a_second_culvert_beside_the_first,
    *(functools.partial(a_culvert_through_an_embankment, name) for name in SHAPES),
    functools.partial(on_a_water_body, False),
    functools.partial(on_a_water_body, True),
    a_culvert_on_a_slanted_water_body,
    a_culvert_made_shorter_on_a_slanted_water_body,
    a_culvert_that_cannot_be_built_stops,
    a_culvert_over_water_plants,
    a_culvert_gives_back_the_dripleaf_at_its_mouths,
    the_gate_case_of_a_culvert,
)
