"""The kind `culvert` against the real runtime: a channel under a road, on ground shaped for each
case.

What a plan leaves in the world is judged here without the extension's own check. Water runs
through from one end of the channel to the other, every cell beside it or under it is water, a
block that was there before or a block of a kit, and no water lies where none lay before.
"""

from fixture_publication import private_site
from fixture_road import ROAD_FILES
from fixture_wall_water import CUTS, WATER, Wet, assert_holds, grade, water_of
from fixture_walls import design, shaped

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


def banked(box, fits):
    """An earthwork that may bring its bank to the water, which a road above the channel needs.
    The channel's sides stand straight, so the slopes allow a drop of three blocks in a column."""
    text = grade(box, fits).replace("replant = none", "replant = none\n  shoreline = change")
    return text.replace("_slope = 1", "_slope = 3")


def lay(case, members=("crosses = [street]",), path=ACROSS, deck=5, fits=("street", "pipe")):
    """Write the road, the culvert and the earthwork that carries the road over it."""
    case.write("road.ae", road(deck), ("street",), ROAD_FILES)
    case.write("pipe.ae", culvert(path, *members), ("pipe",))
    case.write("grade.ae", banked(GRADED, fits), ("grade",), "solved")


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


def a_road_a_culvert_and_an_earthwork_solve_in_one_run(runtime, target):
    """Water that is only in the world runs through, and a second solve gives the same answer."""
    with private_site(target) as site:
        case = site_of(runtime, site, channel())
        before = water_of(case.now())
        lay(case)
        summaries, placed = case.build(CUTS)
        print("    ", summaries["pipe"])
        water = through(case, before)
        assert water == before, sorted(before - water)[:8]
        assert not filled_beside(case, water), filled_beside(case, water)[:8]
        assert_dry_above(case, water)
        assert (31, 5, 24) in case.now() and (31, 1, 24) in case.now()


CULVERT_CHECKS = (a_road_a_culvert_and_an_earthwork_solve_in_one_run,)
