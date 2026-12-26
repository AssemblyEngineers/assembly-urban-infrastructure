"""The arch, truss and suspension types against the real runtime, over wide water.

The ground is a bank at each end of a site 144 blocks long, and between them water 11 blocks deep
whose surface is 14 blocks under the decks. A copy of `std_arch` that the site writes itself stands
beside the three, and a truss too long for its type.

`tests/long-span-goldens` holds the blocks of the four bridges as `type_goldens` writes those of the
types. `./gradlew writeTypeGoldens` writes them again.

The arch and suspension types are large, so they are also solved and planned on flat ground, much
longer than the above, round a sweep, an S-curve and a turn back, on a diagonal and up a climb.
These have no golden results. A suspension bridge that carries the stand-in road on a slant is built
into the capture and solved again.
"""

from dataclasses import dataclass
import json
import re

from fixture_acceptance import accept_solution
from fixture_ae import run, solve_stale
from fixture_bridge import BRIDGE_FILES, CHECKED, bridge, chunk, solve_and_accept
from fixture_capture import AIR, GROUND_Y, family, planned_cells, save_capture, world
from fixture_kits import with_hand_built
from fixture_parallel import on_private_site
from fixture_publication import private_site
from fixture_road import ROAD_FILES
from fixture_runtime import ROOT
from gate_capture import STONE, flat_capture
import shipped_kits
import type_cases
import type_goldens

GOLDENS = ROOT / "tests/long-span-goldens"
DECK = -30
# The highest rock of a bank and of the water's bed. Dirt lies on each, and water on the bed.
BANK_ROCK = -48
BED_ROCK = -56
BANK_TOP = -38
WATER_TOP = -44
# The banks are the blocks below the first and from the second on.
WATER = range(16, 49)
CHUNKS = (9, 6)
WIDTH = 5
BOUNDS = "min = [0, -64, 0] max = [143, 20, 95]"
SITE = f"""site urban_infrastructure_long_spans {{
  language = 1
  uses = ["earthworks", "urban_infrastructure"]
  dimension = "minecraft:overworld"
  bounds = {{ {BOUNDS} }}
}}
"""


@dataclass(frozen=True)
class Stand:
    """One bridge: its type, the ends of its line and where the ground it has to itself starts."""

    name: str
    type: str
    z: int
    last: int = 56
    first: int = 8
    reach: int = 8

    @property
    def origin(self):
        return (0, self.z - self.reach)

    @property
    def size(self):
        return (self.last + 8, 2 * self.reach)


# The copy of `std_arch`, with the deck near the foot of a higher rib. The guide `crown`, on which
# the beams between the ribs hang, has the rib's height at the quarters, so it moves with the rib.
COPY = "low_arch"
COPY_CHANGES = (
    ("up = -9 up_middle = 3", "up = -5 up_middle = 9"),
    ("up = 0 share = 3/20 up_middle = 3", "up = 5 share = 3/20 up_middle = 9"),
)
STANDS = (
    Stand("arch", "std_arch", 8),
    Stand("truss", "std_truss", 24),
    # The footings of its towers reach 8 blocks to each side of the line.
    Stand("hung", "std_suspension", 40, reach=9),
    Stand("copy", COPY, 56),
)


@dataclass(frozen=True)
class Course:
    """A large bridge on flat ground, 9 wide. Each corner of its line is x, z and the height of the
    deck over the ground, and `radii` rounds the corners between the two ends."""

    name: str
    type: str
    kit: str
    corners: tuple
    radii: tuple = ()


def level(height, *corners):
    return tuple((x, z, height) for x, z in corners)


COURSES = (
    Course("hung_sweep", "std_suspension", "modern_concrete",
           level(18, (0, 0), (90, 0), (155, 50)), (130,)),
    Course("hung_s", "std_suspension", "plain_stone",
           level(18, (0, 0), (55, 0), (105, 42), (160, 42)), (65, 65)),
    Course("hung_diagonal", "std_suspension", "modern_concrete", level(18, (0, 0), (120, 78))),
    Course("hung_back", "std_suspension", "plain_stone",
           level(18, (0, 0), (90, 0), (90, 80), (0, 80)), (40, 40)),
    Course("hung_climb", "std_suspension", "plain_stone", ((0, 0, 18), (150, 0, 28))),
    Course("arch_sweep", "std_arch", "modern_concrete",
           level(24, (0, 0), (65, 0), (120, 36)), (110,)),
    Course("arch_s", "std_arch", "plain_stone",
           level(24, (0, 0), (45, 0), (85, 32), (130, 32)), (55, 55)),
    Course("arch_diagonal", "std_arch", "plain_stone", level(24, (0, 0), (90, 60))),
    Course("arch_back", "std_arch", "modern_concrete",
           level(24, (0, 0), (80, 0), (80, 70), (0, 70)), (35, 35)),
    Course("arch_climb", "std_arch", "modern_concrete", ((0, 0, 24), (120, 0, 32))),
)
# The room around each line of a course, and the width that ends a row of them.
ROOM = 14
ROW_WIDTH = 500
# A large solve takes some seconds, and they run one after another.
LARGE_TIMEOUT = 600


def placed_courses():
    """The design text of every course, each on ground of its own, and the last x and z used."""
    designs = []
    x = z = depth = width = 0
    for course in COURSES:
        west = min(corner[0] for corner in course.corners)
        north = min(corner[1] for corner in course.corners)
        wide = max(corner[0] for corner in course.corners) - west + 2 * ROOM
        deep = max(corner[1] for corner in course.corners) - north + 2 * ROOM
        if x and x + wide > ROW_WIDTH:
            x, z, depth = 0, z + depth, 0

        path = type_cases.positions(
            (x + ROOM + cx - west, GROUND_Y + up, z + ROOM + cz - north)
            for cx, cz, up in course.corners
        )
        members = [f"path = {path}", "width = 9", f"type = {course.type}",
                   f'kit = "urban_infrastructure:kits/{course.kit}.aekit"']
        if course.radii:
            members.append(f"radius = {list(course.radii)}")
        designs.append(bridge(course.name, members))

        x += wide
        width = max(width, x)
        depth = max(depth, deep)
    return "".join(designs), (width - 1, z + depth - 1)


def flat_ground(site, last_x, last_z):
    """Save flat ground that bears, under the whole site and a chunk round it: one chunk, repeated."""
    one = flat_capture(0, 0, 1, 1, [(((0, GROUND_Y - 2, 0), (15, GROUND_Y, 15)), STONE)])
    (flat,) = one["chunks"]
    wide, deep = last_x // 16 + 3, last_z // 16 + 3
    one["chunks"] = [
        flat | {"chunk": [x - 1, z - 1]} for z in range(deep) for x in range(wide)
    ]
    one["box"] = {"cx": -1, "cz": -1, "count_x": wide, "count_z": deep}
    return (
        "--registry",
        save_capture(site / ".ae/registry", type_cases.registry()),
        "--snapshot",
        save_capture(site / ".ae/snapshots", one),
    )


def large_spans(ae, site):
    """Every course solves with all its supports, passes the check and plans with no finding."""
    designs, (last_x, last_z) = placed_courses()
    bounds = f"min = [0, -64, 0] max = [{last_x}, 40, {last_z}]"
    prepare(site, {"bridge.ae": designs}, SITE.replace(BOUNDS, bounds))
    inputs = flat_ground(site, last_x, last_z)

    results = solve_stale(ae, site, inputs, timeout=LARGE_TIMEOUT)
    assert sorted(results) == sorted(course.name for course in COURSES), sorted(results)
    types = {course.name: course.type for course in COURSES}
    # In the order the jobs ran, which is the order the bridges' store takes their files.
    for name, result in results.items():
        assert result["outcome"] == "done", (name, result)
        # A support that was left out would follow the spans in the summary.
        spans = {"std_arch": "1 span of", "std_suspension": "3 spans, the longest"}[types[name]]
        said = result["report"]["summary"]
        assert re.fullmatch(rf"{spans} \d+ stations\.{re.escape(CHECKED)}", said), (name, said)
        accept_solution(site, result, name, BRIDGE_FILES, "bridge.ae")

    event = run(ae, site, "plan", *inputs, timeout=LARGE_TIMEOUT)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event


def copied_type():
    """The text of `std_arch` under the site's own name, its rib at another height."""
    (text,) = [body for name, body in shipped_kits.built_in_types() if name == "std_arch"]
    for old, new in COPY_CHANGES:
        assert text.count(old) == 1, text
        text = text.replace(old, new)
    return f"bridge_type {COPY} {{{text}}}\n"


def design(stand, *members):
    path = f"path = [[{stand.first}, {DECK}, {stand.z}], [{stand.last}, {DECK}, {stand.z}]]"
    return bridge(
        stand.name, (path, f"width = {WIDTH}", f"type = {stand.type}", "in_water = yes", *members)
    )


def block_at(x, y, z):
    water = x in WATER
    rock = BED_ROCK if water else BANK_ROCK
    if y <= rock:
        return "stone"
    if water:
        return "water" if y <= WATER_TOP else "air"
    return "dirt" if y <= BANK_TOP else "air"


def selectors(site, terrain=block_at, chunks=CHUNKS):
    registry, snapshot = world(site)
    registries = site / ".ae/registry"
    listed = json.loads((registries / (registry + ".json")).read_bytes())
    listed["blocks"] |= shipped_kits.registry()
    listed["blocks"].setdefault("minecraft:water", family(False))
    captured = json.loads((site / ".ae/snapshots" / (snapshot + ".json")).read_bytes())
    wide, deep = chunks
    captured["box"] |= {"count_x": wide, "count_z": deep}
    captured["chunks"] = [chunk(x, z, {}, terrain) for z in range(deep) for x in range(wide)]
    return (
        "--registry",
        save_capture(registries, listed),
        "--snapshot",
        save_capture(site / ".ae/snapshots", captured),
    )


def prepare(site, designs, site_text=SITE):
    for found in site.glob("*.ae"):
        if found.is_file():
            found.unlink()
    (site / "site.ae").write_text(site_text)
    for name, text in designs.items():
        (site / name).write_text(text)


def results(ae, site):
    """Solve and plan the four bridges, and give each summary, each bridge's cells and the golden
    text of each."""
    prepare(site, {"types.ae": copied_type(), "bridge.ae": "".join(map(design, STANDS))})
    inputs = selectors(site)
    designs = {stand.name: ("bridge.ae", BRIDGE_FILES) for stand in STANDS}
    said = solve_and_accept(ae, site, inputs, designs)
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event

    cells = {}
    for cell in planned_cells(site / event["path"]):
        assert cell["kind"] == "write", cell
        cells.setdefault(cell["owner"]["element"], []).append(cell)
    assert sorted(cells) == sorted(designs), sorted(cells)
    goldens = {
        stand.type: type_goldens.golden(
            stand,
            cells[stand.name],
            type_goldens.slots(type_goldens.solved_payload(site, stand.name, "solved")),
            said[stand.name],
        )
        for stand in STANDS
    }
    return said, cells, goldens


def built(cells):
    """The blocks that a plan writes that are no air and no water, by position."""
    return {
        tuple(cell["at"])
        for cell in cells
        if cell["to"]["block"] not in ("minecraft:air", "minecraft:water")
    }


def heights(cells, stand, across):
    """The heights of the blocks over and under each station of the line some blocks beside it."""
    found = {}
    for x, y, z in built(cells):
        if z == stand.z + across and stand.first <= x <= stand.last:
            found.setdefault(x, set()).add(y)
    return found


def assert_shapes(cells):
    """Each of the four stands as what its type says: ribs or cables beside the deck, and nothing
    of the other side. A deck 5 wide reaches 2 to each side."""
    arch, truss, hung, copy = STANDS
    middle = (arch.first + arch.last) // 2
    for stand, above, below in ((arch, 3, 0), (copy, 9, 0), (truss, 7, 0), (hung, 1, 0)):
        for side in (-6, -5, -4, -3, 3, 4, 5, 6):
            found = heights(cells[stand.name], stand, side)
            other = heights(cells[stand.name], stand, -side)
            assert found == other, (stand.name, side, {x: (sorted(found.get(x, set()) ^ other.get(x, set()))) for x in set(found) | set(other) if found.get(x) != other.get(x)})
    # The rib of the arch rises past the deck, the copy's farther.
    assert max(heights(cells["arch"], arch, 4)[middle]) == DECK + 13
    assert max(heights(cells["copy"], copy, 4)[middle]) == DECK + 19
    # The top chord of the truss is 7 over its deck.
    assert max(heights(cells["truss"], truss, 4)[middle]) == DECK + 7
    # The towers of the suspension bridge stand over everything else of it.
    towers = max(y for _, y, _ in built(cells["hung"]))
    assert towers == DECK + 17, towers
    assert {x for x, y, _ in built(cells["hung"]) if y == towers} <= {*range(18, 23), *range(42, 47)}


def too_long(ae, site):
    """A truss longer than its type allows stops with both numbers, at the member to change."""
    long = Stand("span", "std_truss", 80, last=128)
    prepare(site, {"bridge.ae": design(long)})
    inputs = selectors(site)
    result = run(ae, site, "solve", "--stale", *inputs, expect=1)[-1]["result"]
    assert result["outcome"] == "stopped", result
    reason = (
        "The bridge span has no layout: at station 6, no layout keeps every span within max_span,"
        " 96, of the type std_truss: one span would be 109 stations."
    )
    assert result["report"]["summary"] == reason, result["report"]
    (stop,) = result["report"]["stops"]
    assert stop["subject"] == {"element": "std_truss", "member": "max_span"}, stop


def rim_block_at(x, y, z):
    """Bare rock up to the block under a deck on each side, and the water's bed between."""
    return "stone" if y <= (DECK - 1 if x < 40 or x > 76 else BED_ROCK) else "air"


def beside_a_bearing_in_rock(ae, target):
    """The rock takes each bearing of a truss whole. The bridge still asks an earthwork to leave that
    rock, so a steep one that would dig beside a bearing stops."""
    path = f"path = [[30, {DECK}, 20], [86, {DECK}, 20]]"
    design = bridge("rim", (path, f"width = {WIDTH}", "type = std_truss"))
    with private_site(target) as site:
        prepare(site, {"bridge.ae": design})
        inputs = selectors(site, rim_block_at)
        said = solve_and_accept(ae, site, inputs, {"rim": ("bridge.ae", BRIDGE_FILES)})["rim"]
        assert said.count("is left out: the ground takes every leg.") == 2, said

    pad = DECK - 6
    cut = f"""earthwork cut {{
  areas = [{{ box = {{ min = [4, -64, 2] max = [39, 20, 60] }} }}]
  pads = [{{ box = {{ min = [8, {pad}, 25] max = [36, {pad}, 40] }} level = {pad} }}]
  cut_slope = 4
  fill_slope = 4
  replant = none
  fits = [rim]
}}
"""
    # An earthwork is solved after the bridge that it fits, in one command.
    with private_site(target) as site:
        prepare(site, {"bridge.ae": design, "cut.ae": cut})
        inputs = selectors(site, rim_block_at)
        result = run(ae, site, "solve", "--stale", *inputs, expect=1)[-1]["result"]
        assert result["outcome"] == "stopped", result
        (stop,) = result["report"]["stops"]
        held = f"The fitted height Y {DECK - 1} conflicts with ground already fixed at Y {pad}."
        assert stop["reason"].startswith(held), stop
        assert stop["box"]["min"][2] == 25, stop


def solve_each_long_span(ae, site):
    said, cells, goldens = results(ae, site)
    assert said == {
        "arch": "1 span of 37 stations." + CHECKED,
        "truss": "1 span of 45 stations." + CHECKED,
        # On a line this short each anchorage, 10 long, reaches its tower, so only the middle is
        # a span.
        "hung": "1 span of 19 stations." + CHECKED,
        "copy": "1 span of 37 stations." + CHECKED,
    }, said
    assert_shapes(cells)
    assert_goldens(goldens)


def beside_a_bearing_in_rock_on_sites(runtime, target):
    beside_a_bearing_in_rock(runtime / "ae", target)


def slant_block_at(x, y, z):
    """Rock a block under the road from [14, 16] to [81, 49] for 30 of its stations at each end, and
    at -50 between."""
    along = ((x - 14) * 67 + (z - 16) * 33) / (67 * 67 + 33 * 33) * 67
    return "stone" if y <= (-21 if along < 30 or along > 37 else -50) else "air"


def plan_into_the_world(ae, site, inputs):
    """Plan, and write the plan into the capture. Give how many cells it had and the inputs of the
    world with them."""
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished", event
    # A plan with nothing to do says of each element that it wrote nothing.
    assert {one["code"] for one in event["findings"]} <= {"AE5007"}, event
    placed = {
        tuple(cell["at"]): cell.get("to", AIR) for cell in planned_cells(site / event["path"])
    }
    return len(placed), with_hand_built(site, inputs, placed)


def over_a_slanted_road(ae, site):
    """A suspension bridge's footings reach under the outer columns of the road's deck, and with
    rock a block under it, up to the deck. Once both are built, the bridge solves again to what
    stands, also after it moves along the road. Taken away, it leaves the road uncarried and nothing
    to plan."""
    road = (
        "road road {\n  line = [[14, -20, 16], [81, -20, 49]]\n"
        '  radius = []\n  width = 5\n  kit = "kits/road.aekit"\n}\n'
    )
    members = ("carries = road", "type = std_suspension")
    designs = {"road": ("road.ae", ROAD_FILES), "arch": ("bridge.ae", BRIDGE_FILES)}
    site_text = SITE.replace(BOUNDS, "min = [0, -64, 0] max = [95, 20, 63]").replace(
        '"urban_infrastructure"]', '"urban_infrastructure", "roadfixture"]'
    )
    prepare(site, {"road.ae": road, "bridge.ae": bridge("arch", members)}, site_text)
    inputs = selectors(site, slant_block_at)

    def solve_again():
        said = solve_stale(ae, site, inputs)
        assert "arch" in said, said
        for name, result in said.items():
            assert result["outcome"] == "done", (name, result)
            design_file, files = designs[name]
            accept_solution(site, result, name, files, design_file)

    solve_and_accept(ae, site, inputs, designs)
    count, inputs = plan_into_the_world(ae, site, inputs)
    assert count, "nothing was built"
    solve_again()
    count, inputs = plan_into_the_world(ae, site, inputs)
    assert count == 0, count

    (site / "bridge.ae").write_text(bridge("arch", (*members, "from = 6", "to = 61")))
    solve_again()
    count, inputs = plan_into_the_world(ae, site, inputs)
    assert count, "the bridge did not move"
    solve_again()
    count, inputs = plan_into_the_world(ae, site, inputs)
    assert count == 0, count

    for file in [site / "bridge.ae", *(site / "data/solved").glob("arch.*")]:
        file.unlink()
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished", event
    found = {(one["code"], one["name"]) for one in event["findings"]}
    assert found - {("AE5007", "road")} == {("AE4173", "road")}, event
    assert planned_cells(site / event["path"]) == [], event


def assert_goldens(produced):
    stored = {path.stem: path.read_text() for path in GOLDENS.glob("*.txt")}
    assert stored.keys() == produced.keys(), (sorted(stored), sorted(produced))
    changed = [
        f"{name}, {type_goldens.first_difference(stored[name], text)}"
        for name, text in sorted(produced.items())
        if stored[name] != text
    ]
    assert not changed, "\n".join(
        ["Golden results changed. Run ./gradlew writeTypeGoldens and read the diff.", *changed]
    )


def write_goldens(runtime, target):
    with private_site(target) as site:
        _, _, produced = results(runtime / "ae", site)
    GOLDENS.mkdir(exist_ok=True)
    for path in GOLDENS.glob("*.txt"):
        path.unlink()
    for name, text in produced.items():
        (GOLDENS / (name + ".txt")).write_text(text)
    print(f"wrote {len(produced)} golden results to {GOLDENS}")


LONG_SPAN_CHECKS = (
    on_private_site(solve_each_long_span),
    on_private_site(too_long),
    on_private_site(large_spans),
    on_private_site(over_a_slanted_road),
    beside_a_bearing_in_rock_on_sites,
)
