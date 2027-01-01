"""What the test structures in fixture/bay/structure.ae plan, when they have to be solved again and what
stops their solve, all against the real runtime.

Two have a path of their own and two carry the stand-in road. `arc` and `over` name no kit and get
the one in the test component's library. `ramp` and `span` name `data/kits/brick.aekit`. `span`
names a type that the site declares and the other three get the one in the library. Both types are
one beam, three wide, under the deck, and an abutment at each end down to the level bed that the
test kind takes for the ground: the lowest block of the site.
"""

import json
import shutil
import zipfile
from pathlib import Path

from fixture_acceptance import STRUCTURE_FILES, accept_solution, solved_payload
from fixture_ae import run, selectors, solve_stale
from fixture_capture import MIN_Y, planned_cells, save_capture
from fixture_kits import inputs_with_the_kit_blocks, with_hand_built
from fixture_parallel import on_private_site
from fixture_publication import private_site
from fixture_road import EAST_LEG, ROAD_FILES
from fixture_world import LOCK, assembly, full, state

COMPONENT = "structurefixture"
STRUCTURES = ("arc", "ramp", "over", "span")
# The design file and the solved members of each element of the assembly.
ELEMENTS = {
    "post": ("post.ae", "column"),
    "road": ("road.ae", ROAD_FILES),
    **{name: ("structure.ae", STRUCTURE_FILES) for name in STRUCTURES},
}
DEFAULT_KIT = "META-INF/assembly/library/data/kits/plain.aekit"
DEFAULT_TYPE = "META-INF/assembly/library/types.ae"
# How the review of a solved structure ends: the rows of the check that ran.
CHECKED = (
    " Checked: supports_reach_bearing, fixed_supports_on_bearing, supports_keep_their_size,"
    " nothing_floats,"
    " guides_are_continuous, braces_reach_both_ends, roadway_is_clear,"
    " fixed_supports_are_apart, deck_is_continuous, clearance_below, cells_allowed,"
    " inside_declared_box, removals_allowed, water_unchanged."
)

ROAD_LINE = "[[3, -60, 13], [3, -60, 3], [8, -60, 3], [26, -57, 3], [30, -57, 3]]"
MOVED_ROAD_LINE = "[[3, -60, 13], [3, -60, 4], [8, -60, 4], [26, -57, 4], [30, -57, 4]]"
ARC_PATH = "path = [[3, -60, 29], [3, -60, 19], [10, -60, 19]]"
RAMP_PATH = "path = [[8, -60, 24], [26, -57, 24], [30, -57, 24]]"
# The columns of the arc between its legs, which end 4 cells from its corner: the rounding of
# radius 4, three wide.
CURVE = {
    (2, 21), (2, 22),
    (3, 19), (3, 20), (3, 21), (3, 22),
    (4, 19), (4, 20), (4, 21), (4, 22),
    (5, 18), (5, 19), (5, 20), (5, 21),
    (6, 18), (6, 19), (6, 20),
}


def block(name):
    return {"block": "minecraft:" + name, "properties": {}}


OAK = block("oak_planks")
BRICKS = block("bricks")
# The beam and the abutment in each of the two kits.
PLAIN = (block("smooth_stone"), block("gray_concrete"))
BRICK = (block("gray_concrete"), block("smooth_stone"))

# `over` and `span` set different blocks in the cells both set, in one file, and neither names the
# other.
TAKEN = [("AE3006", "over"), ("AE3006", "span")]
# Once the road has moved, the stretch of `span` holds a part of the road that hangs, so the two
# also carry one stretch.
SHARED = [*TAKEN, ("AE4175", "over"), ("AE4175", "span")]

ARC_COLUMNS = (
    {(x, z) for x in range(2, 5) for z in range(23, 30)}
    | {(x, z) for x in range(7, 11) for z in range(18, 21)}
    | CURVE
)


def edit(file, old, new):
    text = file.read_text()
    assert old in text, (file.name, old)
    file.write_text(text.replace(old, new))


def assert_waits(ae, site, inputs, expected, warned=()):
    """Planning refuses for exactly these elements, each with its code and cause, beside exactly
    these warnings on others."""
    event = run(ae, site, "plan", *inputs, expect=1)[-1]
    assert event["event"] == "refused", event
    waiting = [finding for finding in event["findings"] if finding["name"] in expected]
    found = {finding["name"]: (finding["code"], finding["cause"]) for finding in waiting}
    others = sorted(
        (finding["code"], finding["name"])
        for finding in event["findings"]
        if finding["name"] not in expected
    )
    assert found == expected and len(waiting) == len(expected), event["findings"]
    assert others == sorted(warned), event["findings"]


def assert_stale(ae, site, inputs, *names, warned=()):
    stale = {name: ("AE3005", "stale") for name in names}
    assert_waits(ae, site, inputs, stale, warned)


def assert_plan(ae, site, inputs, warned=()):
    """Plan with exactly these warnings, each a code and an element, and give the road's cells by
    column and each structure's blocks by position."""
    event = run(ae, site, "plan", *inputs)[-1]
    found = sorted((finding["code"], finding["name"]) for finding in event["findings"])
    assert event["event"] == "finished" and found == sorted(warned), event
    elements = {}
    for cell in planned_cells(site / event["path"]):
        x, y, z = cell["at"]
        element = cell["owner"]["element"]
        if element == "post":
            continue
        cells = elements.setdefault(element, {})
        if element == "road":
            assert (x, z) not in cells, (x, z)
            cells[x, z] = (y, cell["to"])
        else:
            cells[x, y, z] = cell["to"]
    return elements


def solve(ae, site, inputs, *names):
    """Solve whatever is stale, which has to be exactly these, and accept each result."""
    results = solve_stale(ae, site, inputs)
    assert sorted(results) == sorted(names), results
    for name, result in results.items():
        design, member = ELEMENTS[name]
        if name in STRUCTURES:
            assert result["report"]["summary"].endswith(CHECKED), result["report"]
        accept_solution(site, result, name, member, design)
    return list(results)


def offered(site):
    """The solutions that solves have staged for the editor to apply."""
    return list(state(site).glob("jobs/*/solution"))


def input_members(site, name):
    """The members that the header of an AEUI file lists as inputs, as `docs/formats.md` lays it
    out."""
    data = solved_payload(site, name, "solved")
    assert data[:5] in (b"AEUI\5", b"AEUI\6"), data[:5]
    # The solver revision, then the kind and the structure's own digest.
    at = 9
    at += 1 + data[at] + 32
    count = int.from_bytes(data[at : at + 4], "big")
    at += 4
    members = []
    for _ in range(count):
        length = data[at]
        members.append(data[at + 1 : at + 1 + length].decode())
        at += 1 + length + 4 + 32
    return members


def climbing(surface, depth):
    """The positions `depth` blocks under a surface, which gives a height by column. A column that
    is higher than its neighbor toward -x also reaches down to it, as every climb here runs toward
    +x."""
    return {
        (x, height - depth, z)
        for (x, z), top in surface.items()
        for height in range(min(surface.get((x - 1, z), top), top), top + 1)
    }


def beamed(surface, ends, depth, kit):
    """The beam of a type `depth` blocks under a surface, and the abutment in each column of `ends`
    from the deck down to the bed. Where both would be, the beam is."""
    beam, abutment = kit
    cells = {
        (x, height, z): abutment for (x, z) in ends for height in range(MIN_Y + 1, surface[x, z])
    }
    cells.update(dict.fromkeys(climbing(surface, depth), beam))
    return cells


def decked(surface, ends, depth, kit, deck):
    """A structure with a deck of its own, one block thick at the surface."""
    cells = beamed(surface, ends, depth, kit)
    cells.update(dict.fromkeys(climbing(surface, 0), deck))
    return cells


def differences(found, expected):
    return sorted((at, found.get(at), expected.get(at)) for at in found.keys() | expected.keys()
                  if found.get(at) != expected.get(at))


def check_arc(cells, depth=1):
    """Level at -60, three wide, rounded at the corner."""
    ends = [(x, 29) for x in range(2, 5)] + [(10, z) for z in range(18, 21)]
    expected = decked(dict.fromkeys(ARC_COLUMNS, -60), ends, depth, PLAIN, OAK)
    assert cells == expected, differences(cells, expected)


def check_ramp(cells, material, depth=1):
    """The road's climb, 24 cells to its south, stepping where the line does."""
    surface = {(x, z): EAST_LEG[x] for x in range(8, 31) for z in range(23, 26)}
    ends = [(x, z) for x in (8, 30) for z in range(23, 26)]
    expected = decked(surface, ends, depth, BRICK, material)
    assert cells == expected, differences(cells, expected)


def check_under_road(cells, stretch, over_depth=1, span_depth=1):
    """`over` has a beam and abutments under the whole of the road and `span` under its stretch,
    which takes the cells both set."""
    surface = {column: height for column, (height, _) in cells["road"].items()}
    # The road starts at z 13 and ends at x 30.
    ends = [column for column in surface if column[1] == 13 or column[0] == 30]
    over = beamed(surface, ends, over_depth, PLAIN)
    first = min(x for x, _ in stretch)
    last = max(x for x, _ in stretch)
    span = beamed(
        {column: surface[column] for column in stretch},
        [column for column in stretch if column[0] in (first, last)],
        span_depth,
        BRICK,
    )
    over = {at: cell for at, cell in over.items() if at not in span}
    assert cells["span"] == span, differences(cells["span"], span)
    assert cells["over"] == over, differences(cells["over"], over)


def stretch_columns(first_x, z):
    """The columns under stations 18 to 30 of the road, on its straight eastern leg."""
    return {(x, z + across) for x in range(first_x, first_x + 13) for across in (-1, 0, 1)}


def solve_the_site(ae, site, inputs):
    """Nothing is solved at first. One `ae solve --stale` solves the road before what carries it."""
    absent = ("AE3005", "absent")
    dependency = ("AE3003", "dependency")
    waiting = {name: absent for name in ("post", "road", "arc", "ramp")}
    assert_waits(ae, site, inputs, {**waiting, "over": dependency, "span": dependency})

    order = solve(ae, site, inputs, *ELEMENTS)
    assert order.index("road") < min(order.index("over"), order.index("span")), order

    cells = assert_plan(ae, site, inputs, TAKEN)
    check_arc(cells["arc"])
    check_ramp(cells["ramp"], BRICKS)
    check_under_road(cells, stretch_columns(11, 3))
    assert input_members(site, "arc") == ["type", "kit"]
    assert input_members(site, "over") == ["type", "carries", "kit"]


def follow_the_road(ae, site, inputs):
    """Moving the road's line makes the road stale, and with it what carries it, and one solve
    answers for all three."""
    edit(assembly(site) / "road.ae", ROAD_LINE, MOVED_ROAD_LINE)
    stale, dependency = ("AE3005", "stale"), ("AE3003", "dependency")
    assert_waits(ae, site, inputs, {"road": stale, "over": dependency, "span": dependency})
    order = solve(ae, site, inputs, "road", "over", "span")
    assert order[0] == "road", order
    cells = assert_plan(ae, site, inputs, SHARED)
    check_under_road(cells, stretch_columns(12, 4))


def follow_the_named_kit(ae, site, inputs):
    """A cell of a kit makes stale what uses that kit. A file nobody names makes nothing stale."""
    kit = assembly(site) / "data/kits/brick.aekit"
    spare = assembly(site) / "data/kits/spare.aekit"
    shutil.copyfile(kit, spare)
    for change in (("kit brick", "kit spare"), ('["dd"]', '["d."]')):
        edit(spare, *change)
        assert_plan(ae, site, inputs, SHARED)
        solve(ae, site, inputs)

    edit(kit, '["dd"]', '["d."]')
    assert_stale(ae, site, inputs, "ramp", "span")
    solve(ae, site, inputs, "ramp", "span")
    assert_plan(ae, site, inputs, SHARED)

    edit(kit, "minecraft:bricks", "minecraft:stone_bricks")
    assert_stale(ae, site, inputs, "ramp", "span")
    solve(ae, site, inputs, "ramp", "span")
    cells = assert_plan(ae, site, inputs, SHARED)
    # The type edits before this one left these depths.
    check_ramp(cells["ramp"], block("stone_bricks"), depth=3)
    check_under_road(cells, stretch_columns(12, 4), over_depth=3, span_depth=2)


def locked(site):
    return json.loads((site / LOCK).read_text())


def follow_the_named_type(ae, site, inputs):
    """An edit of a type that the site declares makes stale what names it and nothing else."""
    edit(assembly(site) / "structure.ae", "up = -1 part = beam", "up = -2 part = beam")
    assert_stale(ae, site, inputs, "span")
    solve(ae, site, inputs, "span")
    cells = assert_plan(ae, site, inputs, SHARED)
    check_under_road(cells, stretch_columns(12, 4), span_depth=2)


def change_the_library(ae, site, entry_name, old, new):
    """Add a build of the test component whose library differs in one place. A locked library
    cannot be edited in place, so the component is added again, as a new version would be."""
    lock = locked(site)
    installed = lock["components"].pop(COMPONENT).removeprefix("sha256:")
    del lock["libraries"][COMPONENT]
    changed = site.parent / "changed.jar"
    with zipfile.ZipFile(state(site) / "components" / (installed + ".jar")) as jar:
        with zipfile.ZipFile(changed, "w") as copy:
            for entry in jar.infolist():
                data = jar.read(entry)
                if entry.filename == entry_name:
                    assert old in data, data
                    data = data.replace(old, new)
                copy.writestr(entry, data)
    (site / LOCK).write_text(json.dumps(lock))
    run(ae, site, "component", "add", "--file", str(changed))


def follow_the_default_type(ae, site, inputs):
    """An edit of the default type makes stale what names no type."""
    change_the_library(ae, site, DEFAULT_TYPE, b"up = -1 part = beam", b"up = -3 part = beam")
    assert_stale(ae, site, inputs, "arc", "ramp", "over")
    solve(ae, site, inputs, "arc", "ramp", "over")
    cells = assert_plan(ae, site, inputs, SHARED)
    check_arc(cells["arc"], depth=3)
    check_ramp(cells["ramp"], BRICKS, depth=3)
    check_under_road(cells, stretch_columns(12, 4), over_depth=3, span_depth=2)


def follow_the_default_kit(ae, site, inputs):
    """A build of the test component whose library differs in one cell of the default kit makes
    stale what names no kit."""
    change_the_library(ae, site, DEFAULT_KIT, b'["dd"]', b'["d."]')

    assert_stale(ae, site, inputs, "arc", "over")
    solve(ae, site, inputs, "arc", "over")
    check_arc(assert_plan(ae, site, inputs, SHARED)["arc"], depth=3)


def miss_the_default_library(ae, site, inputs):
    """A default type or kit that the site does not have is the Engine's AE2344, at the name of
    each element that relies on it."""
    original = (site / LOCK).read_text()
    lock = locked(site)
    del lock["libraries"][COMPONENT]
    (site / LOCK).write_text(json.dumps(lock))

    event = run(ae, site, "plan", *inputs, expect=1)[-1]
    assert event["event"] == "refused", event
    declared = (assembly(site) / "structure.ae").read_text().splitlines()
    found = [
        (finding["code"], finding["cause"], finding["name"], declared[finding["line"] - 1])
        for finding in event["findings"]
    ]
    no_type = ("AE2344", "unknown_element", "test_beam")
    no_kit = ("AE2344", "unlocked_library", "structurefixture:kits/plain.aekit")
    assert found == [
        (*no_type, "test_structure arc {"),
        (*no_kit, "test_structure arc {"),
        (*no_type, "test_structure ramp {"),
        (*no_type, "test_structure over {"),
        (*no_kit, "test_structure over {"),
    ], found
    (site / LOCK).write_text(original)


def keep(box):
    return f"  keep = [{{ box = {{ min = {box} max = {box} }} }}]\n"


# Each stop: the element to solve, an edit of structure.ae, the reason and the member at fault.
STOPS = (
    (
        "arc",
        (ARC_PATH, ""),
        "The element arc has no line. Give it a path, or name in carries the element it follows.",
        "path",
    ),
    (
        "arc",
        (ARC_PATH, ARC_PATH + "\n  carries = road"),
        "The element arc has both a path and carries. Keep the path for a line of its own, or"
        " carries to follow another element.",
        "carries",
    ),
    (
        "span",
        ("from = 18\n  to = 30", "from = 30\n  to = 18"),
        "The from of span, 30, is past its to, 18. Write from = 18 and to = 30.",
        "from",
    ),
    (
        "arc",
        (ARC_PATH + "\n", ARC_PATH + "\n" + keep("[3, -60, 25]")),
        "The structure arc would touch keep box 1, from [3, -60, 25] to [3, -60, 25].",
        "keep",
    ),
    (
        "ramp",
        (RAMP_PATH, "path = [[8, -60, 24], [20, -57, 24], [30, -57, 24]]"),
        "The path of ramp climbs 1 in 4 from station 0, steeper than the limit of 1 in 6.",
        "path",
    ),
    (
        "ramp",
        (RAMP_PATH, "path = [[8, -60, 24], [10, -56, 24]]\n  max_grade = 2"),
        "The deck of ramp steps 2 blocks at station 0, to the column beside it at station 1. Climb"
        " over a longer run, turn less sharply or narrow the deck.",
        "path",
    ),
    (
        "ramp",
        (
            RAMP_PATH + '\n  width = 3\n  kit = "kits/brick.aekit"',
            RAMP_PATH + '\n  width = 3\n  kit = "kits/bare.aekit"',
        ),
        "The kit bare (the file that kit of ramp names) has no role deck, which ramp is built"
        " of.",
        "kit",
    ),
    (
        "arc",
        (ARC_PATH, ARC_PATH + "\n  section = roadway"),
        "The kit plain (structurefixture:kits/plain.aekit) has no section roadway, which the deck"
        " is drawn from.",
        None,
    ),
    (
        "arc",
        (ARC_PATH + "\n  radius = [4]\n  width = 3", ARC_PATH + "\n  radius = [4]\n  width = 4"),
        "The width of arc is 4. Use an odd width from 1 to 9.",
        "width",
    ),
    (
        "arc",
        (ARC_PATH + "\n  radius = [4]\n  width = 3", ARC_PATH + "\n  radius = [4]\n  width = 11"),
        "The width of arc is 11. Use an odd width from 1 to 9.",
        "width",
    ),
    (
        "arc",
        (ARC_PATH, "path = [[0, -60, 29], [0, -60, 19], [10, -60, 19]]"),
        "The structure reaches 1 to the left of its line, which leaves the assembly.",
        None,
    ),
    # A step that the line does not show, beside the sharp corner of two climbing slants.
    (
        "arc",
        (
            ARC_PATH + "\n  radius = [4]\n  width = 3",
            "path = [[5, -50, 9], [6, -51, 20], [12, -52, 17]]\n  width = 9",
        ),
        "The deck of arc steps 2 blocks at station 7, from [9, -50, 13] to [10, -52, 13] beside"
        " it. Climb over a longer run, turn less sharply or narrow the deck.",
        "path",
    ),
)


def solve_and_stop(ae, site, inputs, name, reason, member):
    """Solving one structure stops with the reason, located at the member at fault."""
    one = (name, "--component", COMPONENT, "--solver", "deck")
    result = run(ae, site, "solve", *one, *inputs, expect=1)[-1]["result"]
    assert result["outcome"] == "stopped", result
    assert result["report"]["summary"] == reason, result["report"]
    (stop,) = result["report"]["stops"]
    subject = stop.get("subject")
    found = None if subject is None else (subject["element"], subject["member"])
    assert found == (None if member is None else (full(name), member)), stop


def stop_for_what_the_check_finds(ae, site):
    """A built block where the deck goes is none the structure may take, so the check refuses what
    the solver laid and no solved file is written."""
    inputs = with_hand_built(site, selectors(site), {(3, -60, 25): block("bricks")})
    solve_and_stop(
        ae,
        site,
        inputs,
        "arc",
        "The finished cells of arc fail the check cells_allowed. No cell is in a keep box, a"
        " protection, a roadway or the carried deck, takes a block the structure may not replace"
        " or is one the snapshot lacks. Cells [3, -60, 25].",
        None,
    )
    assert not offered(site)


# A road with one corner, and a suspension bridge on a stretch of it that starts and ends beside the
# corner. The type is the test's own, narrow enough to stay inside the small site, which the towers
# of std_suspension reach out of.
SLIM_SUSPENSION = """
bridge_type slim_suspension {
  max_span = 256
  abutment = anchorage
  guides = [
    { name = cable side = both across = 1 from = 1/4 to = 3/4 up = 3 share = 1/8 up_middle = 3 part = cable },
    { name = stay_start side = both across = 1 to = 1/4 up_end = 3 share_end = 1/8 part = cable },
    { name = stay_end side = both across = 1 from = 3/4 up = 3 share = 1/8 up_end = 0 share_end = 0 part = cable },
    { name = edge side = both across = 1 },
    { name = rail side = both }
  ]
  supports = [
    { part = tower at = 1/4 to = cable side = both across = 2 rise = 3 long = 3 footing = footing },
    { part = tower at = 3/4 to = cable side = both across = 2 rise = 3 long = 3 footing = footing },
    { part = anchorage at = 0 to = stay_start side = both across = 2 long = 4 footing = footing },
    { part = anchorage at = 1 to = stay_end side = both across = 2 long = 4 footing = footing }
  ]
  braces = [
    { brace = hanger from = cable to = edge every = 6 start = 1 }
  ]
  slots = [
    { name = parapet follows = rail up = 1 }
  ]
}
"""
BENT_ROAD = """
road road {
  line = [[4, -60, 10], [25, -60, 4], [21, -60, 28]]
  radius = [6]
  width = 5
  kit = "kits/road.aekit"
}
"""
BENT_STRETCH = """
test_structure one {
  type = slim_suspension
  carries = road
  from = 25
  to = 45
  width = 5
  kit = "urban_infrastructure:kits/plain_stone.aekit"
}
"""


def carry_a_stretch_of_a_bent_road(ae, site):
    """A tower at the end of a stretch of a road passes blocks of the road's deck beyond the
    stretch. The layout leaves them to the road, and the check lets the tower stand on through
    them."""
    (assembly(site) / "post.ae").unlink()
    (assembly(site) / "road.ae").write_text(BENT_ROAD)
    (assembly(site) / "structure.ae").write_text(SLIM_SUSPENSION + BENT_STRETCH)
    inputs = inputs_with_the_kit_blocks(site)
    results = solve_stale(ae, site, inputs)
    assert list(results) == ["road", "one"], results
    assert results["one"]["report"]["summary"].endswith(CHECKED), results["one"]["report"]
    assert len(offered(site)) == 2, offered(site)
    accept_solution(site, results["road"], "road", ROAD_FILES, "road.ae")
    accept_solution(site, results["one"], "one", STRUCTURE_FILES, "structure.ae")

    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event


def stop_each_design(ae, site, inputs):
    """Planning asks for a solve of an edited structure, and the solve says what is wrong."""
    design = assembly(site) / "structure.ae"
    accepted = design.read_text()
    (assembly(site) / "data/kits/bare.aekit").write_text(
        'kit bare {\n  version = 1\n  roles = { rail = "minecraft:bricks" }\n  legend = {}\n}\n'
    )
    for name, change, reason, member in STOPS:
        edit(design, *change)
        # The two that overlap are warned of while neither of them waits.
        assert_stale(ae, site, inputs, name, warned=() if name == "span" else SHARED)
        solve_and_stop(ae, site, inputs, name, reason, member)
        design.write_text(accepted)


def declare_alone(site, structure):
    """Leave one structure as the whole site, so that a solve of what is stale and a plan are of it
    alone. A plan would stop at the fixture's road, which nothing else here carries."""
    for name in ("post.ae", "road.ae"):
        (assembly(site) / name).unlink()
    (assembly(site) / "structure.ae").write_text(structure)


ARC_ALONE = "test_structure arc {\n  " + ARC_PATH + "\n  radius = [4]\n  width = 3\n}\n"
RAMP_ALONE = (
    "test_structure ramp {\n  "
    + RAMP_PATH
    + '\n  width = 3\n  kit = "kits/brick.aekit"\n}\n'
)


def stop_without_the_beam(ae, site, inputs, name, kit):
    """The solve stops at the record of the type that asks for the beam."""
    one = (name, "--component", COMPONENT, "--solver", "deck")
    result = run(ae, site, "solve", *one, *inputs, expect=1)[-1]["result"]
    assert result["outcome"] == "stopped", result
    assert result["report"]["summary"] == (
        "The type test_beam cannot be laid out: record 1 of guides: the kit "
        + kit
        + " has no role beam."
    ), result["report"]
    (stop,) = result["report"]["stops"]
    subject = stop["subject"]
    assert (subject["element"], subject["member"]) == (full("test_beam"), "guides"), stop


def lose_a_role_of_the_named_kit(ae, site):
    """Taking a role that the type needs out of a kit stops the next solve."""
    declare_alone(site, RAMP_ALONE)
    inputs = selectors(site)
    solve(ae, site, inputs, "ramp")

    edit(assembly(site) / "data/kits/brick.aekit", '    beam = "minecraft:gray_concrete"\n', "")

    assert_stale(ae, site, inputs, "ramp")
    stop_without_the_beam(
        ae, site, inputs, "ramp", "brick (the file that kit of ramp names)"
    )


def lose_a_role_of_the_default_kit(ae, site):
    """The stop names the path of a default kit."""
    declare_alone(site, ARC_ALONE)
    inputs = selectors(site)
    solve(ae, site, inputs, "arc")

    change_the_library(ae, site, DEFAULT_KIT, b'    beam = "minecraft:smooth_stone"\n', b"")

    assert_stale(ae, site, inputs, "arc")
    stop_without_the_beam(ae, site, inputs, "arc", "plain (structurefixture:kits/plain.aekit)")


def refuse_a_block_the_registry_lacks(ae, site):
    """The Engine refuses a kit with such a block before the solver starts, and names the block, so
    the solved file stays as it was."""
    declare_alone(site, RAMP_ALONE)
    inputs = selectors(site)
    solve(ae, site, inputs, "ramp")
    kit = assembly(site) / "data/kits/brick.aekit"
    accepted = kit.read_text()
    solved = solved_payload(site, "ramp", "solved")

    for written, block_named in (
        ("minecraft:no_such_block", "minecraft:no_such_block"),
        ("minecraft:oak_slab[type=middle]", "minecraft:oak_slab"),
    ):
        edit(kit, "minecraft:bricks", written)
        one = ("ramp", "--component", COMPONENT, "--solver", "deck")
        event = run(ae, site, "solve", *one, *inputs, expect=1)[-1]
        assert event["event"] == "refused", event
        # The finding at the block, and the one at the member that names the kit's file.
        block_finding, kit_finding = event["findings"]
        assert (block_finding["code"], kit_finding["code"]) == ("AE2601", "AE2340"), event
        assert block_named in block_finding["message"], event
        assert kit_finding["name"] == "kits/brick.aekit", event
        assert solved_payload(site, "ramp", "solved") == solved
        kit.write_text(accepted)


# A modded railing with sides that no block pack of the site describes.
RAILING = "fixturemod:lattice_railing"
SIDES = ("east", "north", "south", "west")


def with_a_railing(site, inputs):
    """The inputs with a registry that also lists the railing."""
    directory = state(site) / "registry"
    listed = json.loads((directory / (inputs[1] + ".json")).read_bytes())
    listed["mods"]["fixturemod"] = "1.0.0"
    listed["blocks"][RAILING] = {
        "mod": "fixturemod",
        "states": {
            "default": dict.fromkeys(SIDES, "false"),
            "properties": {side: ["true", "false"] for side in SIDES},
        },
        "traits": {"block_entity": False},
    }
    return (inputs[0], save_capture(directory, listed), *inputs[2:])


def refuse_a_block_whose_sides_no_pack_describes(ae, site):
    """A kit that leaves such sides to the game is the Engine's AE2601 before the solver starts. A
    kit that writes them out is taken at its word."""
    declare_alone(site, RAMP_ALONE)
    inputs = with_a_railing(site, selectors(site))
    kit = assembly(site) / "data/kits/brick.aekit"
    edit(kit, "minecraft:bricks", RAILING)

    one = ("ramp", "--component", COMPONENT, "--solver", "deck")
    event = run(ae, site, "solve", *one, *inputs, expect=1)[-1]

    assert event["event"] == "refused", event
    block_finding, kit_finding = event["findings"]
    assert (block_finding["code"], block_finding["cause"]) == ("AE2601", "undescribed_state"), event
    assert RAILING in block_finding["message"], event
    assert (kit_finding["code"], kit_finding["name"]) == ("AE2340", "kits/brick.aekit"), event
    assert not (assembly(site) / "data/solved/ramp.solved").exists()

    written = ",".join(side + "=false" for side in SIDES)
    edit(kit, RAILING, RAILING + "[" + written + "]")
    solve(ae, site, inputs, "ramp")


def draw_another_section(ae, site):
    """A structure with `section` takes that section of the kit for its deck, here a wider one."""
    declare_alone(site, ARC_ALONE.replace("width = 3\n", "width = 3\n  section = deck_5\n"))
    inputs = selectors(site)
    solve(ae, site, inputs, "arc")

    cells = assert_plan(ae, site, inputs)["arc"]

    # The deck at a station of the straight first leg.
    across = sorted(x for (x, _, z), cell in cells.items() if z == 26 and cell == OAK)
    assert across == [1, 2, 3, 4, 5], across


def plan_a_climb_on_a_slant(ae, site, inputs):
    """A climbing deck on a slant has its columns reach down where it steps, on every line beside
    the path. That is no step, so it plans."""
    declare_alone(
        site, "test_structure skew {\n  path = [[8, -60, 20], [24, -57, 28]]\n  width = 3\n}\n"
    )
    results = solve_stale(ae, site, inputs)
    assert list(results) == ["skew"], results
    accept_solution(site, results["skew"], "skew", STRUCTURE_FILES, "structure.ae")

    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event
    columns = {}
    for cell in planned_cells(site / event["path"]):
        x, y, z = cell["at"]
        if cell["to"] == OAK:
            columns.setdefault((x, z), []).append(y)
    deep = {column: sorted(heights) for column, heights in columns.items() if len(heights) > 1}
    lower = {(11, 21), (11, 22)}
    middle = {(16, 23), (17, 23), (15, 24), (16, 24), (15, 25), (16, 25)}
    upper = {(21, 26), (21, 27)}
    expected = dict.fromkeys(lower, [-60, -59])
    expected.update(dict.fromkeys(middle, [-59, -58]))
    expected.update(dict.fromkeys(upper, [-58, -57]))
    assert deep == expected, deep


def stop_for_a_protection(ae, site, inputs):
    """A protected box stops the solve of the structure that would touch it."""
    (assembly(site) / "protection.ae").write_text(
        "protection yard {\n  box = { min = [20, -58, 24] max = [20, -58, 24] }\n}\n"
    )

    absent, dependency = ("AE3005", "absent"), ("AE3003", "dependency")
    waiting = {name: absent for name in ("post", "road", "arc", "ramp")}
    assert_waits(ae, site, inputs, {**waiting, "over": dependency, "span": dependency})
    solve_and_stop(
        ae,
        site,
        inputs,
        "ramp",
        "The assembly protects the box from [20, -58, 24] to [20, -58, 24], which the "
        "structure ramp"
        " would touch. If ramp belongs there, it can be listed in the allows of that protection.",
        None,
    )


# The Engine's `arch` type as a bridge type. `level` is not built: it gives the braces and the slot
# a place at the height of the deck.
ARCH_DESIGN = """
test_structure span_of_arch {
  type = arch
  path = [[8, -40, 4], [24, -40, 4]]
  width = 1
}

bridge_type arch {
  abutment = abutment
  guides = [
    { name = level },
    { name = rib up = -9 up_middle = -2 part = rib }
  ]
  braces = [ { brace = spandrel from = rib to = level every = 3 spacing = fixed } ]
  slots = [ { name = parapet follows = level across = 1 up = 1 every = 8 } ]
}
"""
# Three guides, braces and two slots.
BUSY_TYPE = """
bridge_type busy {
  guides = [
    { name = rail side = both up = 3 part = rail },
    { name = rib side = both across = 1 base = soffit up = -5 up_middle = -2 part = rib },
    { name = beam base = soffit up = -1 wide = 3 part = beam }
  ]
  supports = [ { part = pier at = 1/2 long = 3 footing = pier } ]
  braces = [ { brace = post from = rib to = rail every = 4 } ]
  slots = [
    { name = top follows = rail up = 1 every = 4 },
    { name = under follows = beam every = 4 }
  ]
}
"""
# A level straight line, a level curve and a line on slants that climbs around a sharp corner.
BUSY_LINES = {
    "straight": "path = [[6, -40, 8], [24, -40, 8]]",
    "curved": "path = [[6, -40, 8], [20, -40, 8], [20, -40, 24]]\n  radius = [6]",
    "climbing": "path = [[5, -49, 24], [6, -50, 8], [22, -52, 13]]",
}


def plan_alone(ae, site, design, name):
    """Solve and plan a site that holds one structure, and give its blocks by position."""
    declare_alone(site, design)
    inputs = selectors(site)
    results = solve_stale(ae, site, inputs)
    assert list(results) == [name], results
    accept_solution(site, results[name], name, STRUCTURE_FILES, "structure.ae")
    return assert_plan(ae, site, inputs)[name]


def arch_cells():
    """The fixture's cells where the site has the arch, by position."""
    blocks = {"deck": OAK, "rib": block("stone_bricks"), "spandrel_steep": BRICKS}
    cells = {}
    for line in (Path(__file__).parent / "structure/arch_cells.txt").read_text().splitlines():
        if line.startswith("set "):
            _, x, y, z, part, *_ = line.split()
            cells[int(x) + 8, int(y) - 60, int(z) + 4] = blocks[part]
    return cells


def check_arch(ae, site):
    """The Engine's `arch` as a bridge type lowers to the fixture's cells, but for what the contract
    does on purpose. Any other difference fails."""
    cells = plan_alone(ae, site, ARCH_DESIGN, "span_of_arch")
    expected = arch_cells()
    rib, spandrel = block("stone_bricks"), BRICKS

    def at(x, height):
        """A cell at a station of the arch, which starts at x 8 with its deck at -40."""
        return (x + 8, height - 60, 4)

    # The fixture gives the rib's height at too few stations and so slopes the level run at its
    # crown, where the contract keeps it level: stations 8 to 10.
    crown = {
        at(8, 17): (None, rib),
        at(9, 17): (None, spandrel),
        at(10, 18): (rib, None),
    }
    # A brace wins over the rib and the deck in the fixture. The contract ranks a guide and a deck
    # above a brace. These are the twelve such cells.
    braced = {
        at(x, height): (held, spandrel)
        for x, height, held in (
            (0, 11, rib),
            (0, 20, OAK),
            (3, 15, rib),
            (3, 20, OAK),
            (6, 18, rib),
            (6, 20, OAK),
            (9, 18, rib),
            (9, 20, OAK),
            (12, 16, rib),
            (12, 20, OAK),
            (15, 13, rib),
            (15, 20, OAK),
        )
    }
    # The fixture's arch stands on nothing. A bridge without supports ends on an abutment, from
    # under its deck to the bed, but for the cell the rib has at the start. It wins over a brace.
    abutment = block("gray_concrete")
    ends = {
        at(x, height)
        for x in (0, 16)
        for height in range(MIN_Y + 1 + 60, 20)
        if cells.get(at(x, height)) != rib
    }
    abutments = {position: (abutment, expected.get(position)) for position in ends}
    listed = {**crown, **braced, **abutments}
    found = {
        position: (cells.get(position), expected.get(position))
        for position in cells.keys() | expected.keys()
        if cells.get(position) != expected.get(position)
    }
    assert found == listed, differences(found, listed)


def parts_of(cells):
    """The cells of each face-connected part of a set of positions."""
    left = set(cells)
    parts = 0
    while left:
        parts += 1
        reached = [left.pop()]
        while reached:
            x, y, z = reached.pop()
            for near in (
                (x + 1, y, z), (x - 1, y, z), (x, y + 1, z),
                (x, y - 1, z), (x, y, z + 1), (x, y, z - 1),
            ):
                if near in left:
                    left.remove(near)
                    reached.append(near)
    return parts


def check_busy(ae, target):
    """A type with three guides, braces and two slots lowers on a straight line, a curve and a
    climb on slants. A guide has no break, and on the straight line the structure is mirrored."""
    blocks = {name: block(name) for name in ("bricks", "stone_bricks", "smooth_stone", "dirt")}
    for name, line in BUSY_LINES.items():
        with private_site(target) as site:
            design = f"test_structure {name} {{\n  type = busy\n  {line}\n  width = 5\n}}\n"
            cells = plan_alone(ae, site, design + BUSY_TYPE, name)
        for kind, cell in blocks.items():
            assert cell in cells.values(), (name, kind)
        # The rail on each side of the deck. Nothing else is of its block.
        rails = [position for position, cell in cells.items() if cell == blocks["bricks"]]
        assert parts_of(rails) == 2, (name, parts_of(rails))
        if name == "straight":
            # A brace's line is left out: the Engine takes the block toward +x where it passes
            # halfway between two.
            kept = {at: cell for at, cell in cells.items() if cell != blocks["dirt"]}
            turned = {(30 - x, y, z): cell for (x, y, z), cell in kept.items()}
            assert kept == turned, differences(kept, turned)


def follow_edits_of_the_site(ae, site):
    inputs = selectors(site)
    solve_the_site(ae, site, inputs)
    follow_the_road(ae, site, inputs)
    follow_the_named_type(ae, site, inputs)
    follow_the_default_type(ae, site, inputs)
    follow_the_named_kit(ae, site, inputs)
    follow_the_default_kit(ae, site, inputs)
    miss_the_default_library(ae, site, inputs)
    stop_each_design(ae, site, inputs)


def stop_for_a_protection_on_the_site(ae, site):
    stop_for_a_protection(ae, site, selectors(site))


def plan_a_climb_on_a_slant_on_the_site(ae, site):
    plan_a_climb_on_a_slant(ae, site, selectors(site))


def check_busy_sites(runtime, target):
    check_busy(runtime / "ae", target)


STRUCTURE_CHECKS = (
    *map(
        on_private_site,
        (
            follow_edits_of_the_site,
            stop_for_a_protection_on_the_site,
            plan_a_climb_on_a_slant_on_the_site,
            lose_a_role_of_the_named_kit,
            lose_a_role_of_the_default_kit,
            refuse_a_block_the_registry_lacks,
            refuse_a_block_whose_sides_no_pack_describes,
            draw_another_section,
            check_arch,
            stop_for_what_the_check_finds,
            carry_a_stretch_of_a_bent_road,
        ),
    ),
    check_busy_sites,
)
