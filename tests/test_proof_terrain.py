"""What makes each proof terrain fit its cases, read back from the snapshot the Engine loads.

Where a case depends on where a structure type puts things, the type is read from the library's
design files or from `fixture/bay/types.ae`, and its places are worked out as `docs/types.md` gives
them.
"""

from fractions import Fraction
from functools import cache
import math
from pathlib import Path
import re
import unittest

from fixture_capture import MIN_Y, canonical
from gate_capture import Capture, compress
from gate_cases import require_margin
from gate_save import region_files
from proof import terrain as t
from proof.catalog import CASES

PROOF = Path(__file__).resolve().parent / "proof"
# The built-in types, from the library, and the types that only the fixture has.
TYPES = "".join(
    file.read_text(encoding="utf-8")
    for file in (
        *sorted((PROOF.parents[1] / "library").glob("*.ae")),
        PROOF.parents[1] / "fixture/bay/types.ae",
    )
)
NATURAL = frozenset({"bedrock", "stone", "dirt", "grass_block", "gravel"})
# The deck the bents and piers below are tried with.
DECK_WIDTH = 9
# What the design asks to be free over a road and over water, and the height up to which it fills
# instead of standing a pier.
CLEAR_OVER_ROAD = 4
CLEAR_OVER_WATER = 6
FILLED_HEIGHT = 2
# How many blocks out the side of a fill takes for each block down, as `fixture/bay/grade.ae` has it.
FILL_SLOPE = 1
# What the contract gives a wall whose type says nothing.
WALL_THICK = 2
WALL_RETURNS = 3
TOWARD = {"north": (0, -1), "south": (0, 1), "east": (1, 0), "west": (-1, 0)}


class Ground:
    """The blocks of a snapshot by column, each named without its namespace."""

    def __init__(self, snapshot):
        self.names, self.contents, self.columns = [], [], {}
        for chunk in snapshot["chunks"]:
            numbers = [self.number(content) for content in chunk["palette"]]
            cells = b"".join(
                bytes([numbers[place]]) * count
                for place, count in zip(chunk["runs"][::2], chunk["runs"][1::2], strict=True)
            )
            cx, cz = chunk["chunk"]
            for index in range(256):
                self.columns[16 * cx + index % 16, 16 * cz + index // 16] = cells[index::256]

    def number(self, content):
        if content not in self.contents:
            self.contents.append(content)
            self.names.append(content["block"].partition(":")[2])
        return self.contents.index(content)

    def block(self, x, y, z):
        return self.names[self.columns[x, z][y - MIN_Y]]

    def state(self, x, y, z):
        return self.contents[self.columns[x, z][y - MIN_Y]]

    def marked(self, x, z, blocks):
        """A column with 1 where the block is one of `blocks` and 0 elsewhere."""
        table = bytes(name in blocks for name in self.names).ljust(256, b"\0")
        return self.columns[x, z].translate(table)

    def highest(self, x, z, blocks):
        place = self.marked(x, z, blocks).rfind(1)
        if place < 0:
            raise AssertionError(f"Column {x}, {z} has none of {sorted(blocks)}")
        return MIN_Y + place

    def surface(self, x, z):
        """The highest natural block of a column."""
        return self.highest(x, z, NATURAL)

    def rock(self, x, z):
        return self.highest(x, z, {"stone"})

    def highest_courses(self, x, z, courses):
        """The top of the highest run of `courses` rock blocks."""
        place = self.marked(x, z, {"stone", "bedrock"}).rfind(b"\1" * courses)
        if place < 0:
            raise AssertionError(f"Column {x}, {z} has no {courses} courses of rock")
        return MIN_Y + place + courses - 1

    def bearing(self, x, z):
        """The contract's bearing: the highest rock with two more rock blocks under it."""
        return self.highest_courses(x, z, 3)

    def water_heights(self, x, z):
        return [MIN_Y + found.start() for found in re.finditer(b"\1", self.marked(x, z, {"water"}))]


@cache
def snapshot(name):
    """One generation of each terrain, shared by the tests that only read it."""
    return t.TERRAINS[name].snapshot()


@cache
def ground(name):
    return Ground(snapshot(name))


def span(ends):
    return range(ends[0], ends[1] + 1)


def points(value):
    """Every `(x, y, z)` inside a named point, line, box or list of them."""
    if not isinstance(value, tuple):
        return
    if len(value) == 3 and all(isinstance(one, int) for one in value):
        yield value
        return
    for one in value:
        yield from points(one)


def structure_type(name):
    """The text of one type."""
    return re.search(rf"^\w+_type {name} \{{\n(.*?)^\}}", TYPES, re.MULTILINE | re.DOTALL)[1]


def record(text, start):
    """The one record of a type's text that begins with `start`, over one line or several."""
    words = r"\s+".join(map(re.escape, start.split()))
    return re.search(rf"\{{\s+{words}\s[^}}]*\}}", text)[0]


def number(text, field, default=None):
    """The first number `text` gives `field`, or `default` where it gives none."""
    found = re.search(rf"\b{field} = (-?[\d/]+)", text)
    value = default if found is None else Fraction(found[1])
    return int(value) if value is not None and value.denominator == 1 else value


def bays(length, every, long):
    """The number of equal bays that even spacing fits into a length."""
    share = Fraction(length, every)
    count = max(1, math.ceil(share - Fraction(1, 2)))
    # An even number needs one place in the exact middle, which the two parities have to allow.
    if count % 2 == 0 and length % 2 == long % 2:
        count = min((count - 1, count + 1), key=lambda other: (abs(other - share), other))
    return count


def station(length, place, long):
    """The first station of something `long` stations thick that stands at `place`."""

    def distance(first):
        middle = first + Fraction(long - 1, 2)
        return abs(middle - place), abs(middle - Fraction(length, 2)), first

    return min(range(length - long + 2), key=distance)


def places(length, every, long):
    """The first station at each place of even spacing, both ends included."""
    count = bays(length, every, long)
    return [station(length, Fraction(index * length, count), long) for index in range(count + 1)]


def gaps(stations):
    return {after - before for before, after in zip(stations, stations[1:])}


def bents(line):
    """The first x of each bent of `std_bents` on a line that runs east, abutments left out."""
    (start, _, _), (end, _, _) = line
    bent = structure_type("std_bents")
    stations = places(end - start, number(bent, "every"), number(bent, "long", 2))
    return [start + first for first in stations[1:-1]]


def legs(z):
    """The columns across of the two legs of a bent under a deck centered on `z`."""
    half = DECK_WIDTH // 2
    return range(z - half, z - half + 2), range(z + half - 1, z + half + 1)


def walk(line):
    """Each column of a line along x or z, with the step to the column on its right."""
    (x, _, z), (end_x, _, end_z) = line
    dx, dz = (end_x > x) - (end_x < x), (end_z > z) - (end_z < z)
    for step in range(abs(end_x - x) + abs(end_z - z) + 1):
        yield (x + step * dx, z + step * dz), (-dz, dx)


def footings(line):
    """Each footing under the bents of a line of `std_bents`: the bent's first x and the columns of
    the footing along and across. The type gives no `footing_out`, so it is 1."""
    (start, _, z), (end, _, _) = line
    long, out = number(structure_type("std_bents"), "long", 2), 1
    for first in bents(line):
        xs = range(max(start, first - out), min(end, first + long - 1 + out) + 1)
        for side in legs(z):
            yield first, xs, range(side[0] - out, side[-1] + out + 1)


def guide_height(guide, length, place, deck):
    """The height of a built guide at a station, as the contract works it out."""
    up, share = number(guide, "up", 0), number(guide, "share", 0)
    start = up + share * length
    end = number(guide, "up_end", up) + number(guide, "share_end", share) * length
    middle = number(guide, "up_middle", 0) + number(guide, "share_middle", 0) * length
    along = Fraction(place, length)
    height = (
        start
        + (4 * middle - 3 * start - end) * along
        + 2 * (start + end - 2 * middle) * along**2
    )
    return math.floor(deck + height + Fraction(1, 2))


def wall_cells(land, line, kind, returns=0):
    """The cells that a wall of a type puts up to the top of a straight line: its body, any footing
    and `returns` blocks turned back from the back of the wall at each end."""
    wall = structure_type(kind)
    thick = number(wall, "thick", WALL_THICK)
    batter, batter_back = number(wall, "batter", 0), number(wall, "batter_back", 0)
    out, deep = number(wall, "footing_out", 1), number(wall, "footing_deep", 1)
    top = line[0][1]
    stations = list(walk(line))
    cells = set()

    for index, ((x, z), (dx, dz)) in enumerate(stations):
        # An offset counts from the line toward the front.
        def column(offset, low, high):
            cx, cz = x + offset * dx, z + offset * dz
            return {(cx, y, cz) for y in range(low, high + 1)}

        def bearing(offset):
            return land.bearing(x + offset * dx, z + offset * dz)

        taken = []
        for offset in range(-24, 25):
            for y in range(bearing(offset) + 1, top + 1):
                behind = thick - 1 + math.floor((top - y) * batter_back)
                if -behind <= offset <= math.floor((top - y) * batter):
                    cells |= column(offset, y, y)
                    taken.append(offset)
        past = []
        if "footing =" in wall:
            past += [*range(min(taken) - out, min(taken))]
            past += range(max(taken) + 1, max(taken) + out + 1)
        for offset in past:
            cells |= column(offset, bearing(offset) + 1, bearing(offset) + deep)
        if index < thick or index >= len(stations) - thick:
            for offset in range(1 - thick - returns, 1 - thick):
                cells |= column(offset, bearing(offset) + 1, top)
    return cells


def beside(x, y, z):
    """The four cells that share a side face with a cell."""
    return (x - 1, y, z), (x + 1, y, z), (x, y, z - 1), (x, y, z + 1)


def water_runs(land, opened, xs, zs, built=frozenset()):
    """The cells inside `xs` and `zs` that water runs into once `opened` are air and `built`
    are full blocks. A cell in both is built.

    This is the game's flow in outline. Water over an open cell pours into it, and spreads sideways
    too only if it is a source or stands between three. Flowing water that lies on water does not
    spread sideways. Water that lands on a block spreads up to 7 cells, one level less with each,
    and has its full reach again after a fall. Flowing water that lies on a block or a source,
    between two sources, becomes a source. When the game's water spreads sideways it heads for the
    nearest drop. That search is left out, so the game's water spreads less than this says.
    """

    def content(cell):
        if cell in built:
            return "built"
        return "air" if cell in opened else land.block(*cell)

    still = frozenset(
        (x, y, z)
        for x in xs
        for z in zs
        for y in land.water_heights(x, z)
        if content((x, y, z)) == "water"
    )
    sources = set(still)
    # A source and falling water have level 8.
    levels = dict.fromkeys(sources, 8)
    waiting = list(sources)

    def flows_into(cell, level):
        inside = cell[0] in xs and cell[2] in zs
        if inside and content(cell) == "air" and levels.get(cell, 0) < level:
            levels[cell] = level
            waiting.append(cell)

    def lies_on_a_block(x, y, z):
        return content((x, y - 1, z)) not in ("air", "water")

    while waiting:
        while waiting:
            x, y, z = cell = waiting.pop()
            flows_into((x, y - 1, z), 8)
            among_sources = sum(side in sources for side in beside(x, y, z))
            if cell in sources or lies_on_a_block(x, y, z) or among_sources >= 3:
                for side in beside(x, y, z):
                    flows_into(side, levels[cell] - 1)

        for cell in levels.keys() - sources:
            x, y, z = cell
            held = lies_on_a_block(x, y, z) or (x, y - 1, z) in sources
            if held and sum(side in sources for side in beside(x, y, z)) >= 2:
                sources.add(cell)
                levels[cell] = 8
                waiting.extend(one for one in (cell, *beside(x, y, z)) if one in levels)
    return levels.keys() - still


class TerrainTest(unittest.TestCase):
    def assertBears(self, name, xs, zs):
        """The footprint of one footing bears. The rule is the contract's bearing, which is the
        highest rock with two more rock blocks under it, plus at most 1 block of fall across the
        footprint, which the design asks for and the contract does not. No column of it has water
        or a road on it."""
        land = ground(name)
        tops = [land.bearing(x, z) for x in xs for z in zs]
        self.assertLessEqual(max(tops) - min(tops), 1, (name, xs, zs, tops))
        for x in xs:
            for z in zs:
                above = land.block(x, land.surface(x, z) + 1, z)
                self.assertNotIn(above, {"water", "gray_concrete"}, (name, x, z))

    def assertWaterFills(self, name, xs, zs, level):
        land = ground(name)
        for x in xs:
            for z in zs:
                self.assertEqual("water", land.block(x, level, z), (name, x, level, z))

    def assertSolid(self, name, positions):
        land = ground(name)
        for x, y, z in positions:
            self.assertIn(land.block(x, y, z), NATURAL, (name, x, y, z))


class SnapshotTest(TerrainTest):
    def test_generating_twice_gives_the_same_bytes(self):
        for name, terrain in t.TERRAINS.items():
            with self.subTest(name):
                self.assertEqual(canonical(snapshot(name)), canonical(terrain.snapshot()))

    def test_keeps_the_form_the_live_gate_reads_and_writes(self):
        gap = snapshot("gap")

        capture = Capture(gap)
        for chunk in gap["chunks"]:
            palette, runs = compress(capture.chunks[tuple(chunk["chunk"])])
            self.assertEqual(palette, [canonical(content) for content in chunk["palette"]])
            self.assertEqual(runs, chunk["runs"])
        self.assertTrue(region_files(gap))

    def test_each_box_is_whole_chunks_with_a_chunk_of_capture_around_it(self):
        for name, terrain in t.TERRAINS.items():
            with self.subTest(name):
                low, high = terrain.box
                self.assertEqual((0, 0, 15, 15), (low[0], low[2], high[0] % 16, high[2] % 16))
                require_margin(snapshot(name), terrain.box)

    def test_no_natural_block_floats(self):
        for name in t.TERRAINS:
            with self.subTest(name):
                self.assertEqual([], floating(ground(name)))

    def test_no_water_touches_air_below_or_beside_it(self):
        for name in t.TERRAINS:
            with self.subTest(name):
                land = ground(name)
                for x, z in land.columns:
                    for y in land.water_heights(x, z):
                        around = ((x - 1, y, z), (x + 1, y, z), (x, y, z - 1), (x, y, z + 1))
                        for beside in (*around, (x, y - 1, z)):
                            self.assertNotEqual("air", land.block(*beside), (name, x, y, z))

    def test_all_water_lies_inside_the_box(self):
        for name, terrain in t.TERRAINS.items():
            with self.subTest(name):
                low, high = terrain.box
                for (x, z), column in ground(name).columns.items():
                    if not (low[0] <= x <= high[0] and low[2] <= z <= high[2]):
                        self.assertEqual([], ground(name).water_heights(x, z), (name, x, z))

    def test_the_registry_lists_every_block_with_its_states(self):
        for name, terrain in t.TERRAINS.items():
            with self.subTest(name):
                capture = snapshot(name)
                blocks = t.registry(capture, terrain.extra_blocks)["blocks"]
                for chunk in capture["chunks"]:
                    for content in chunk["palette"]:
                        states = blocks[content["block"]]["states"]
                        self.assertEqual(content["properties"].keys(), states["properties"].keys())
                        for key, value in content["properties"].items():
                            self.assertIn(value, states["properties"][key])

    def test_a_property_seen_with_one_value_still_gets_two(self):
        content = t.block_state("minecraft:lamp", lit="true", facing="north")
        capture = {"chunks": [{"palette": [content]}]}

        states = t.registry(capture)["blocks"]["minecraft:lamp"]["states"]

        self.assertEqual({"facing": "north", "lit": "true"}, states["default"])
        self.assertEqual(["north", "unseen"], states["properties"]["facing"])
        self.assertEqual(["true", "false"], states["properties"]["lit"])


def floating(land):
    """The runs of natural blocks that no chain of natural blocks joins to the bottom layer."""
    runs, parents = {}, []

    def root(index):
        while parents[index] != index:
            parents[index] = parents[parents[index]]
            index = parents[index]
        return index

    for position in land.columns:
        runs[position] = []
        for match in re.finditer(b"\1+", land.marked(*position, NATURAL)):
            index = len(parents)
            parents.append(index)
            runs[position].append((match.start(), match.end(), index))

    for (x, z), own in runs.items():
        for beside in ((x + 1, z), (x, z + 1)):
            for start, end, index in own:
                for other_start, other_end, other in runs.get(beside, ()):
                    if start < other_end and other_start < end:
                        parents[root(index)] = root(other)

    grounded = {root(i) for own in runs.values() for start, _, i in own if start == 0}
    return [
        (position, MIN_Y + start)
        for position, own in runs.items()
        for start, _, index in own
        if root(index) not in grounded
    ]


class CatalogTest(unittest.TestCase):
    def test_names_the_22_proof_cases(self):
        self.assertEqual(22, len(CASES))
        self.assertEqual(set(t.TERRAINS), {case.terrain for case in CASES.values()})

    def test_each_case_with_a_real_cut_names_the_cut_of_its_own_build(self):
        named = {case.name: case.real for case in CASES.values() if case.real}

        self.assertEqual(
            {
                "ridge-tunnel": "ridge-tunnel",
                "portal-bents": "portal-bents",
                "through-arch": "through-arch",
                "hollow-wall": "hollow-wall",
                "copy-style": "portal-bents",
            },
            named,
        )

    def test_every_named_point_lies_in_its_box(self):
        for case in CASES.values():
            low, high = case.box
            for name, value in case.points.items():
                for point in points(value):
                    with self.subTest(case=case.name, point=name):
                        for axis in range(3):
                            self.assertTrue(low[axis] <= point[axis] <= high[axis], point)

    def test_the_readme_table_says_what_the_catalog_says(self):
        rows = re.findall(
            r"^\| `([a-z-]+)` \| `([a-z_]+)` \| (.+) \|$",
            (PROOF / "README.md").read_text(encoding="utf-8"),
            re.MULTILINE,
        )

        expected = [(case.name, case.terrain, case.shows) for case in CASES.values()]
        self.assertEqual(expected, rows)


class SpacingTest(unittest.TestCase):
    def test_places_supports_as_the_two_examples_of_the_contract_do(self):
        self.assertEqual(list(range(0, 109, 6)), places(108, 6, 1))

        short = places(47, 6, 1)

        self.assertEqual(7, len(short) - 1)
        self.assertEqual({6, 7}, gaps(short))
        self.assertEqual(short, [47 - place for place in reversed(short)])


class ValleyTest(TerrainTest):
    def valley_lines(self):
        """Each line a bridge takes across a valley, with its terrain."""
        for name, point in (
            ("portal-bents", "line"),
            ("road-below", "line"),
            ("low-soffit", "line"),
            ("moved-bridge", "moved_line"),
            ("deleted-bridge", "line"),
            ("built-since-solving", "line"),
        ):
            yield name, CASES[name].terrain, CASES[name].points[point]

    def valley_cases(self):
        return [case for case in CASES.values() if case.terrain in ("valley", "wide_road")]

    def test_even_spacing_puts_a_bent_every_12_stations_on_each_line(self):
        every = number(structure_type("std_bents"), "every")

        self.assertEqual(every, CASES["portal-bents"].points["spacing"])
        self.assertEqual(every, CASES["road-below"].points["spacing"])
        for name, _, line in self.valley_lines():
            with self.subTest(name):
                self.assertEqual({every}, gaps(bents(line)))

    def test_the_cases_about_a_solved_bridge_start_from_one_bridge(self):
        solved = CASES["portal-bents"].points["line"]

        for name in ("deleted-bridge", "moved-bridge", "built-since-solving"):
            with self.subTest(name):
                self.assertEqual(solved, CASES[name].points["line"])

    def test_the_valleys_road_and_river_each_lie_between_two_footings(self):
        for name in ("portal-bents", "low-soffit", "moved-bridge", "built-since-solving"):
            case = CASES[name]
            line = case.points.get("moved_line", case.points["line"])
            taken = {x for _, xs, _ in footings(line) for x in xs}
            with self.subTest(name):
                self.assertEqual(8, len(span(case.points["road_x"])))
                for crossed in ("road_x", "river_x"):
                    self.assertFalse(taken & set(span(case.points[crossed])), crossed)

    def test_the_wide_road_leaves_one_bent_nowhere_to_move(self):
        case = CASES["road-below"]
        road = set(span(case.points["road_x"]))
        bent = structure_type("std_bents")
        every, long = number(bent, "every"), number(bent, "long", 2)
        least = number(bent, "least", math.ceil(every / 2))

        stations = bents(case.points["line"])
        in_road = [x for x in stations if set(range(x, x + long)) & road]

        self.assertEqual([case.points["bent_in_road_x"]], in_road)
        place = stations.index(in_road[0])
        before, after = stations[place - 1], stations[place + 1]
        self.assertEqual(2 * every, after - before)
        reach = set(range(before + least, after - least + long))
        self.assertLessEqual(reach, road)

    def free_over_road(self, name):
        """The clear blocks between the road and the deck, by how far a column is from the line."""
        case = CASES[name]
        (_, deck, z), _ = case.points["line"]
        land = ground(case.terrain)
        free = {}
        for across in range(-(DECK_WIDTH // 2), DECK_WIDTH // 2 + 1):
            heights = []
            for x in span(case.points["road_x"]):
                road = land.highest(x, z + across, {"gray_concrete"})
                between = {land.block(x, y, z + across) for y in range(road + 1, deck)}
                self.assertEqual({"air"}, between)
                heights.append(deck - road - 1)
            free[across] = min(heights)
        return free

    def test_the_clearance_is_exact_at_the_worst_place_over_the_wide_road(self):
        free = self.free_over_road("road-below")

        self.assertEqual(CLEAR_OVER_ROAD, min(free.values()))
        self.assertGreater(free[0], CLEAR_OVER_ROAD)

    def test_the_low_line_is_too_low_at_one_side_and_not_at_its_center(self):
        free = self.free_over_road("low-soffit")

        self.assertEqual(CLEAR_OVER_ROAD, free[0])
        self.assertEqual(CLEAR_OVER_ROAD - 1, min(free.values()))

    def test_no_water_under_a_line_is_nearer_the_deck_than_a_deck_may_be(self):
        for name, terrain, ((start, deck, z), (end, _, _)) in self.valley_lines():
            land = ground(terrain)
            over_water = [
                deck - max(heights) - 1
                for x in range(start, end + 1)
                for column in range(z - DECK_WIDTH // 2, z + DECK_WIDTH // 2 + 1)
                if (heights := land.water_heights(x, column))
            ]
            with self.subTest(name):
                self.assertTrue(over_water)
                self.assertGreaterEqual(min(over_water), CLEAR_OVER_WATER)

    def test_each_road_runs_across_the_whole_box(self):
        for case in self.valley_cases():
            land = ground(case.terrain)
            for x in span(case.points["road_x"]):
                for z in range(48):
                    high = z >= case.points["road_high_z"][0]
                    top = case.points["road_high_y" if high else "road_y"]
                    self.assertEqual("gray_concrete", land.block(x, top, z), (case.name, x, z))
                    self.assertEqual("air", land.block(x, top + 1, z), (case.name, x, z))

    def test_every_footing_that_stands_bears_clear_of_the_road_and_river(self):
        skipped = CASES["road-below"].points["bent_in_road_x"]
        for name, terrain, line in self.valley_lines():
            road = set(span(CASES[name].points["road_x"]))
            river = set(span(CASES[name].points["river_x"]))
            for first, xs, zs in footings(line):
                if name == "road-below" and first == skipped:
                    continue
                with self.subTest(case=name, x=first, z=zs):
                    self.assertFalse(set(xs) & (road | river))
                    self.assertBears(terrain, xs, zs)

    def test_the_moved_line_shares_no_footing_with_the_old_one(self):
        case = CASES["moved-bridge"]

        old, new = (
            {(x, z) for _, xs, zs in footings(case.points[line]) for x in xs for z in zs}
            for line in ("line", "moved_line")
        )

        self.assertFalse(old & new)

    def test_each_river_is_water_for_its_full_width_and_closed_on_its_banks(self):
        for case in self.valley_cases():
            first, last = case.points["river_x"]
            level = case.points["river_level"]
            river = span(case.points["river_x"])
            land = ground(case.terrain)

            self.assertWaterFills(case.terrain, river, range(48), level)
            for x in river:
                for z in range(48):
                    self.assertEqual(level, max(land.water_heights(x, z)), (case.name, x, z))
            banks = [(x, level, z) for x in (first - 1, last + 1) for z in range(48)]
            self.assertSolid(case.terrain, banks)
            self.assertSolid(case.terrain, [(x, level, z) for z in (-1, 48) for x in river])

    def test_each_line_lands_on_the_ground_at_both_ends_and_passes_over_the_rest(self):
        for name, terrain, ((start, deck, z), (end, _, _)) in self.valley_lines():
            land = ground(terrain)
            with self.subTest(name):
                self.assertEqual([deck - 1] * 2, [land.surface(x, z) for x in (start, end)])
                self.assertTrue(all(land.surface(x, z) < deck for x in range(start, end + 1)))

    def test_the_house_stands_where_a_leg_goes(self):
        case = CASES["built-since-solving"]
        (low_x, low_y, low_z), (high_x, high_y, high_z) = case.points["house_box"]
        land = ground("valley")

        for x in range(low_x, high_x + 1):
            for z in range(low_z, high_z + 1):
                self.assertEqual(low_y - 1, land.surface(x, z))
                self.assertEqual({"air"}, {land.block(x, y, z) for y in range(low_y, high_y + 1)})
        line = case.points["line"]
        covered = [x for x in bents(line) if low_x <= x and x + 1 <= high_x]
        self.assertTrue(covered)
        self.assertTrue(any(low_z <= side[0] and side[-1] <= high_z for side in legs(line[0][2])))


class StraitTest(TerrainTest):
    def test_the_water_is_108_across_and_closed_on_both_shores(self):
        first, last = CASES["through-arch"].points["water_x"]
        level = CASES["through-arch"].points["water_level"]
        water = span((first, last))

        self.assertEqual(108, len(water))
        self.assertWaterFills("strait", water, range(48), level)
        banks = [(x, level, z) for x in (first - 1, last + 1) for z in range(48)]
        self.assertSolid("strait", banks)
        self.assertSolid("strait", [(x, level, z) for z in (-1, 48) for x in water])

    def test_each_deck_over_the_strait_clears_the_water_and_lands_on_both_banks(self):
        for name in ("through-arch", "piers-in-water"):
            case = CASES[name]
            (start, deck, z), (end, _, _) = case.points["line"]
            land = ground(case.terrain)
            over_water = [
                deck - max(heights) - 1
                for x in range(start, end + 1)
                for column in range(z - DECK_WIDTH // 2, z + DECK_WIDTH // 2 + 1)
                if (heights := land.water_heights(x, column))
            ]
            with self.subTest(name):
                self.assertTrue(over_water)
                self.assertGreaterEqual(min(over_water), CLEAR_OVER_WATER)
                self.assertEqual([deck - 1] * 2, [land.surface(x, z) for x in (start, end)])
                self.assertTrue(all(land.surface(x, z) < deck for x in range(start, end + 1)))

    def test_hangers_posts_and_crossbeams_stand_in_even_bays(self):
        arch = structure_type("std_arch")
        (start, _, _), (end, _, _) = CASES["through-arch"].points["line"]
        water = CASES["through-arch"].points["water_x"]

        self.assertTrue(start < water[0] and water[1] < end)
        # The line is 138 stations, which neither 4 nor 8 divides.
        for brace, spacing, bays_of in (("hanger", 4, {4, 5}), ("post", 8, {8, 9}),
                                        ("crossbeam", 8, {8, 9})):
            every = number(record(arch, f"brace = {brace}"), "every")
            with self.subTest(brace):
                self.assertEqual(spacing, every)
                self.assertEqual(bays_of, gaps(places(end - start, every, 1)))

    def test_the_water_is_deep_over_a_bed_that_bears_piers(self):
        land = ground("strait")
        case = CASES["piers-in-water"]
        (first, last), bed = case.points["water_x"], case.points["bed_y"]
        z = case.points["line"][0][2]

        self.assertGreaterEqual(len(land.water_heights((first + last) // 2, z)), 12)
        for x in range(first + 16, last - 16, 6):
            tops = [land.rock(x + dx, z + dz) for dx in (0, 1) for dz in (0, 1)]
            self.assertEqual({bed - 1}, set(tops))

    def test_both_banks_hold_the_feet_of_the_arch_and_the_line_clears_the_water(self):
        (start, deck, z), (end, _, _) = CASES["through-arch"].points["line"]
        land = ground("strait")
        foot = record(structure_type("std_arch"), "part = springing at = 0")
        long, across = number(foot, "long"), number(foot, "across")
        wide = number(foot, "wide", 2)
        rib = record(structure_type("std_arch"), "name = rib")
        outer = DECK_WIDTH // 2 + across
        out, footing = number(foot, "footing_out", 1), number(foot, "footing_deep", 1)

        water = CASES["through-arch"].points["water_level"]
        self.assertGreaterEqual(deck - water - 1, CLEAR_OVER_WATER)
        self.assertEqual([deck - 1] * 2, [land.surface(x, z) for x in (start, end)])
        for place in (0, end - start):
            first = station(end - start, place, long)
            # A support stops directly under the guide it holds, as the guide is at its middle.
            top = guide_height(rib, end - start, first + long // 2, deck) - number(rib, "deep")
            low_x = max(start, start + first - out)
            xs = range(low_x, min(end, start + first + long - 1 + out) + 1)
            for low in (z - outer, z + outer - wide + 1):
                zs = range(low - out, low + wide + out)
                with self.subTest(x=xs, z=zs):
                    self.assertBears("strait", xs, zs)
                    rock = max(land.bearing(x, column) for x in xs for column in zs)
                    self.assertGreater(top, rock + footing, "The springing sets no column")


class RidgeTest(TerrainTest):
    def roof_top(self, name):
        points = CASES[name].points
        return points["line"][0][1] + points["clear"] + points["roof"]

    def bore(self, name):
        """Every column of a case's bore between the portals."""
        points = CASES[name].points
        (_, _, z), _ = points["line"]
        half = points["width"] // 2
        for x in span(points["portals_x"]):
            for column in range(z - half, z + half + 1):
                yield x, column

    def cover(self, name, x, z):
        """The unbroken solid ground on top of the bore's roof."""
        land = ground("ridge")
        height = 0
        while land.block(x, self.roof_top(name) + 1 + height, z) in NATURAL:
            height += 1
        return height

    def test_the_ridge_is_173_blocks_through_between_steep_faces(self):
        land = ground("ridge")

        for name in ("ridge-tunnel", "thin-roof"):
            points = CASES[name].points
            (start, floor, z), (end, _, _) = points["line"]
            first, last = points["portals_x"]
            with self.subTest(name):
                self.assertEqual(173, last - first + 1)
                self.assertTrue(start < first and last < end)
                outside = [land.surface(x, z) for x in (first - 1, last + 1)]
                self.assertEqual([floor] * 2, outside)
                roof = self.roof_top(name)
                self.assertTrue(all(land.surface(x, z) > roof for x in (first, last)))

    def test_the_first_bore_has_two_layers_of_cover_everywhere(self):
        least = CASES["ridge-tunnel"].points["min_cover"]

        for x, z in self.bore("ridge-tunnel"):
            self.assertGreaterEqual(self.cover("ridge-tunnel", x, z), least, (x, z))

    def test_the_second_bore_is_thin_under_the_pond_alone(self):
        points = CASES["thin-roof"].points
        bore = set(self.bore("thin-roof"))

        thin = {(x, z) for x, z in bore if self.cover("thin-roof", x, z) < points["min_cover"]}

        under = {
            (x, z)
            for x, z in bore
            if x in span(points["pond_x"]) and z in span(points["pond_z"])
        }
        self.assertTrue(under)
        self.assertEqual(under, thin)
        for x, z in under:
            self.assertEqual("water", ground("ridge").block(x, points["pond_bed_y"] + 1, z))
            self.assertEqual("water", ground("ridge").block(x, points["pond_level"], z))

    def test_the_pond_stands_clear_of_the_first_bore(self):
        points = CASES["thin-roof"].points

        nearest = max(z for _, z in self.bore("ridge-tunnel"))

        self.assertGreater(points["pond_z"][0] - nearest, points["min_cover"])

    def test_the_cave_opens_into_the_first_bore_and_nowhere_else(self):
        land = ground("ridge")
        points = CASES["ridge-tunnel"].points
        floor = points["line"][0][1]
        waiting, seen = [points["cave_center"]], {points["cave_center"]}
        while waiting:
            x, y, z = waiting.pop()
            self.assertLess(y, land.surface(x, z), "The cave reaches the open air")
            for step in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                beside = (x + step[0], y + step[1], z + step[2])
                if beside not in seen and land.block(*beside) == "air":
                    seen.add(beside)
                    waiting.append(beside)

        inside = set(self.bore("ridge-tunnel"))
        self.assertTrue(any((x, z) in inside and y > floor for x, y, z in seen))
        self.assertTrue(any((x, z) not in inside for x, _, z in seen))
        self.assertTrue(any(y < floor for _, y, _ in seen))


class WallTest(TerrainTest):
    def test_the_cut_is_steep_in_front_of_both_walls(self):
        land = ground("cut")

        for (x, z), (dx, dz) in walk(CASES["wall-and-earthwork"].points["line"]):
            self.assertEqual(0, land.surface(x, z))
            self.assertGreaterEqual(land.surface(x - 2 * dx, z - 2 * dz), 8)
        for (x, z), _ in walk(CASES["hollow-wall"].points["line"]):
            self.assertEqual(0, land.surface(x, z))

    def test_the_hollow_behind_the_headwall_runs_past_both_its_ends(self):
        land = ground("cut")
        points = CASES["hollow-wall"].points
        xs, zs = points["hollow_x"], points["hollow_z"]
        (_, top, start), (_, _, end) = points["line"]

        self.assertLess(zs[0], start)
        self.assertGreater(zs[1], end)
        for x in span(xs):
            for z in span(zs):
                self.assertEqual(points["hollow_y"], land.surface(x, z))
        for z in span(zs):
            self.assertEqual(top, land.surface(xs[1] + 1, z))
        for z in (zs[0] - 1, zs[1] + 1):
            self.assertEqual(top, land.surface(xs[0], z))

    def test_the_default_returns_close_the_hollow_behind_the_headwall(self):
        land = ground("cut")
        line = CASES["hollow-wall"].points["line"]
        top = line[0][1]
        stations = list(walk(line))
        (x, z), (dx, dz) = stations[len(stations) // 2]
        behind = (x - WALL_THICK * dx, z - WALL_THICK * dz)
        floor = land.surface(*behind)

        # The type gives no `returns`, so the contract's own number holds.
        self.assertNotIn("returns =", structure_type("std_retaining"))
        # The ground behind falls away to about the level in front, not by a step or two.
        self.assertLessEqual(floor, land.surface(x + dx, z + dz) + 1)

        def reaches_the_front(wall):
            start = (behind[0], floor + 1, behind[1])
            waiting, seen = [start], {start}
            while waiting:
                cx, cy, cz = waiting.pop()
                if (cx - x) * dx + (cz - z) * dz > 0:
                    return True
                for step in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                    cell = (cx + step[0], cy + step[1], cz + step[2])
                    inside = 0 <= cell[0] <= 47 and -16 <= cell[1] <= top and 0 <= cell[2] <= 79
                    free = inside and cell not in seen and cell not in wall
                    if free and land.block(*cell) == "air":
                        seen.add(cell)
                        waiting.append(cell)
            return False

        for returns, open_to_front in ((WALL_RETURNS, False), (WALL_RETURNS - 1, True), (0, True)):
            with self.subTest(returns=returns):
                wall = wall_cells(land, line, "std_retaining", returns)
                self.assertNotIn((behind[0], floor + 1, behind[1]), wall)
                self.assertEqual(open_to_front, reaches_the_front(wall))

    def test_bearing_under_the_headwall_drops_below_a_crust_of_stone(self):
        land = ground("cut")
        points = CASES["hollow-wall"].points
        xs, zs = points["pocket_x"], points["pocket_z"]
        deep, crust = points["pocket_rock_y"], points["pocket_crust_y"]
        line = points["line"]
        x = line[0][0]
        usual = -3

        self.assertIn(x, span(xs))
        self.assertTrue(any(z in span(zs) for (_, z), _ in walk(line)))
        for (_, z), _ in walk(line):
            with self.subTest(z=z):
                if z not in span(zs):
                    self.assertEqual((usual, usual), (land.rock(x, z), land.bearing(x, z)))
                    continue
                # A rule that asks for one course of rock, or for two, founds on the crust. The
                # contract asks for three and goes down to the rock.
                founded = [land.highest_courses(x, z, courses) for courses in (1, 2)]
                self.assertEqual([crust, crust], founded)
                self.assertEqual(deep, land.bearing(x, z))
                under_crust = range(deep + 1, crust - 1)
                self.assertGreaterEqual(len(under_crust), 2)
                self.assertEqual({"dirt"}, {land.block(x, y, z) for y in under_crust})
                self.assertEqual({"dirt"}, {land.block(x, y, z) for y in range(crust + 1, 0)})

    def test_each_retaining_wall_has_its_top_at_the_ground_it_holds(self):
        for name, point in (
            ("hollow-wall", "line"),
            ("wall-and-earthwork", "line"),
            ("quay-and-dam", "quay"),
            ("everything-together", "wall"),
        ):
            case = CASES[name]
            land = ground(case.terrain)
            line = case.points[point]
            top = line[0][1]
            for (x, z), (dx, dz) in walk(line):
                behind = {land.surface(x - away * dx, z - away * dz) for away in range(1, 11)}
                with self.subTest(case=name, x=x, z=z):
                    self.assertIn(top, behind)
                    self.assertLessEqual(land.surface(x + dx, z + dz), top - 2)

    def test_the_wall_of_the_city_cut_batters_without_entering_the_road(self):
        case = CASES["everything-together"]
        (_, top, wall_z), _ = case.points["wall"]
        (_, road_y, road_z), _ = case.points["road"]
        batter = number(structure_type("std_retaining"), "batter")

        front = wall_z + math.floor((top - road_y - 1) * batter)

        self.assertLess(front, road_z - DECK_WIDTH // 2)

    def test_the_wall_of_the_city_cut_holds_rock_above_the_road(self):
        case = CASES["everything-together"]
        land = ground("city")
        (_, road_y, _), _ = case.points["road"]

        for (x, z), (dx, dz) in walk(case.points["wall"]):
            behind = [land.bearing(x - away * dx, z - away * dz) for away in range(1, 11)]
            with self.subTest(x=x, z=z):
                self.assertGreater(max(behind), road_y)

    def test_the_buttressed_wall_is_high_enough_for_piers_above_the_ground(self):
        case = CASES["unplanned-structures"]
        land = ground("workshop")
        buttress = structure_type("flying_buttress")
        pier = record(buttress, "name = pier")
        every, across, rise = (number(pier, field) for field in ("every", "across", "rise"))
        long, wide = number(pier, "long", 2), number(pier, "wide", 2)
        (start, top, z), (end, _, _) = case.points["buttressed_wall"]
        # A side counts from the top of the wall outward, and the line is its front edge.
        feet = (z + across - wide + 1, z + across)

        self.assertEqual(feet, case.points["buttress_feet_z"])
        for first in places(end - start, every, long):
            xs = range(start + first, start + first + long)
            self.assertBears("workshop", xs, span(feet))
            for x in xs:
                for foot in span(feet):
                    self.assertGreaterEqual(top + rise - land.surface(x, foot), 6, (x, foot))
        thick = number(buttress, "thick", 2)
        self.assertBears("workshop", range(start, end + 1), range(z - thick + 1, z + 1))


class WaterTest(TerrainTest):
    def test_the_quay_line_has_a_deep_lake_in_front_and_ground_behind(self):
        case = CASES["quay-and-dam"]
        land = ground("shore")
        level = case.points["lake_level"]

        for (x, z), (dx, dz) in walk(case.points["quay"]):
            self.assertWaterFills("shore", (x + dx,), (z + dz,), level)
            ahead = [land.water_heights(x + away * dx, z + away * dz) for away in range(1, 9)]
            self.assertGreaterEqual(max(map(len, ahead)), 4, (x, z))
            top = case.points["quay"][0][1]
            self.assertSolid("shore", [(x, y, z) for y in range(top + 1)])

    def test_the_dam_takes_the_place_of_the_bank_that_holds_its_water(self):
        land = ground("shore")
        case = CASES["quay-and-dam"]
        line = case.points["dam"]
        top, level = line[0][1], case.points["reservoir_level"]
        thick = number(structure_type("std_dam"), "thick")
        # Far down the valley, where nothing stands on its floor and sides.
        downstream = 100

        for (x, z), (dx, dz) in walk(line):
            self.assertEqual((1, 0), (dx, dz), "The front faces down the valley")
            rock = land.bearing(downstream, z)
            for column in range(x - thick + 1, x + 1):
                with self.subTest(x=column, z=z):
                    self.assertEqual(top, land.surface(column, z))
                    self.assertEqual(rock, land.bearing(column, z))
            if land.surface(downstream, z) < level:
                behind = land.water_heights(x - thick, z)
                self.assertEqual(level, max(behind, default=None), (x, z))

    def test_a_dam_of_air_fills_its_own_pit_which_a_diff_of_the_area_shows(self):
        land = ground("shore")
        (low_x, _, low_z), (high_x, _, high_z) = CASES["quay-and-dam"].box
        line = CASES["quay-and-dam"].points["dam"]
        dam = wall_cells(land, line, "std_dam")

        reached = water_runs(land, dam, range(low_x, high_x + 1), range(low_z, high_z + 1))

        # The dam stands in the water, so it has water to displace.
        self.assertTrue([cell for cell in dam if land.block(*cell) == "water"])
        # Cells of the bank and under the valley's floor turn to water.
        self.assertTrue([cell for cell in reached if land.block(*cell) != "water"])
        self.assertLessEqual(reached, dam)

    def test_the_dam_holds_the_reservoir_above_a_dry_valley(self):
        case = CASES["quay-and-dam"]
        land = ground("shore")
        (x, top, far), (_, _, near) = case.points["dam"]
        level = case.points["reservoir_level"]
        middle = (near + far) // 2
        floor = land.surface(100, middle)

        self.assertLess(level, top)
        self.assertGreaterEqual(level - floor, 4)
        self.assertEqual(floor, land.surface(x + 24, middle))
        self.assertTrue(any(level in land.water_heights(column, middle) for column in range(x)))
        for column in range(x, 112):
            for z in range(48, 112):
                self.assertEqual([], land.water_heights(column, z), (column, z))
        for end in (near - 1, far + 1):
            self.assertGreater(land.surface(x, end), level)
        # The line crosses all of the valley that lies below the water, seen past the bank.
        for z in range(48, 112):
            if land.surface(100, z) < level:
                self.assertTrue(near <= z <= far, z)

    def test_the_lock_and_the_weir_each_join_deep_water_at_two_levels(self):
        case = CASES["lock-and-weir"]
        land = ground("steps")
        upper, lower = case.points["upper_level"], case.points["lower_level"]

        self.assertGreater(upper, lower)
        for name in ("lock", "weir"):
            (first, high, z), (last, low, _) = case.points[name]
            self.assertEqual((upper, lower), (high, low))
            for across in range(-3, 4):
                for x, level in ((first - 1, upper), (last + 1, lower)):
                    with self.subTest(name, x=x, z=z + across):
                        heights = land.water_heights(x, z + across)
                        self.assertEqual(level, max(heights, default=None))
                        self.assertGreaterEqual(len(heights), 3)
                self.assertSolid("steps", [(first, upper, z + across)])
        (_, _, lock_z), _ = case.points["lock"]
        (_, _, weir_z), _ = case.points["weir"]
        self.assertGreater(abs(lock_z - weir_z), DECK_WIDTH, "Their walls stand apart")

    def test_only_walls_hold_the_water_beside_the_lock_and_the_weir(self):
        case = CASES["lock-and-weir"]
        land = ground("steps")
        upper, lower = case.points["upper_level"], case.points["lower_level"]

        for name in ("lock", "weir"):
            (first, _, z), (last, _, _) = case.points[name]
            run = range(first, last + 1)
            for across in (-3, -2, 2, 3):
                below = [x for x in run if land.surface(x, z + across) < lower]
                with self.subTest(name, across=across):
                    self.assertGreaterEqual(len(below), len(run) // 2)

            # A quay on each side of a passage 3 wide, its front toward the passage.
            top = upper + 1
            north = ((first, top, z - 2), (last, top, z - 2))
            south = ((last, top, z + 2), (first, top, z + 2))
            walls = wall_cells(land, north, "std_quay") | wall_cells(land, south, "std_quay")
            ground_top = max(land.surface(x, z) for x in run)
            deepest = min(land.water_heights(first - 1, z))

            # Every level at which the passage meets the upper water.
            for level in range(deepest, upper + 1):
                passage = {
                    (x, y, z + across)
                    for x in run
                    for y in range(level, ground_top + 1)
                    for across in (-1, 0, 1)
                }
                gates = [("open", frozenset())]
                if level <= lower:
                    # A chamber that stands at the lower level, with the upper end shut.
                    gates.append(("shut", {cell for cell in passage if cell[0] == first}))
                for gate, shut in gates:
                    with self.subTest(name, level=level, upper_end=gate):
                        bare = water_runs(land, passage, range(96), range(48), shut)
                        self.assertTrue([cell for cell in bare if abs(cell[2] - z) > 1])

                        walled = water_runs(land, passage, range(96), range(48), walls | shut)
                        self.assertTrue(walled)
                        self.assertEqual([], [cell for cell in walled if abs(cell[2] - z) > 1])

    def test_the_channel_crosses_the_road_line_deep_enough_for_a_culvert(self):
        case = CASES["culvert"]
        (start, road, z), (end, _, _) = case.points["road"]
        channel, level = case.points["channel_x"], case.points["channel_level"]
        land = ground("culvert")

        self.assertTrue(start < channel[0] and channel[1] < end)
        self.assertWaterFills("culvert", span(channel), range(48), level)
        for x in span(channel):
            self.assertGreaterEqual(len(land.water_heights(x, z)), 2, x)
        self.assertSolid("culvert", [(x, level, z) for x in (channel[0] - 1, channel[1] + 1)])
        self.assertGreaterEqual(road - 1 - level, 2)
        # The road stands on fill, and the fill's sides come down inside the box.
        (_, _, low_z), (_, _, high_z) = case.box
        for x in range(start, end + 1):
            height = road - land.surface(x, z)
            reach = DECK_WIDTH // 2 + FILL_SLOPE * height
            self.assertTrue(low_z <= z - reach and z + reach <= high_z, (x, height))


class GroundTest(TerrainTest):
    def test_the_conduits_lie_in_rock_below_ground_their_shafts_reach(self):
        land = ground("sewers")
        points = CASES["sewer-network"].points
        first, second, third = (points[name] for name in ("first", "second", "third"))
        size = points["size"]

        self.assertEqual((first[0][1], first[0][2]), (second[0][1], second[0][2]))
        self.assertTrue(first[0][0] < second[0][0] < first[1][0])
        self.assertTrue(first[0][0] < third[0][0] < first[1][0])
        self.assertTrue(third[0][2] < first[0][2] < third[1][2])
        # The third has its own roof, the first its own floor, and rock is left between them.
        roof, floor = third[0][1] + size + 1, first[0][1]
        self.assertGreaterEqual(floor - roof - 1, 1)
        for start, end in (first, second, third):
            for x in range(start[0], end[0] + 1):
                for z in range(start[2], end[2] + 1):
                    self.assertGreaterEqual(land.rock(x, z), start[1] + size + 3)
        for x, y, z in points["shafts"]:
            self.assertEqual(y, land.surface(x, z))

    def test_a_shaft_stands_over_every_end_of_a_conduit_that_joins_no_other(self):
        points = CASES["sewer-network"].points
        conduits = [points[name] for name in ("first", "second", "third")]

        def lies_on(place, conduit):
            return all(low <= one <= high for low, one, high in zip(conduit[0], place, conduit[1]))

        open_ends = {
            (x, z)
            for conduit in conduits
            for x, y, z in conduit
            if sum(lies_on((x, y, z), other) for other in conduits) == 1
        }
        self.assertEqual(open_ends, {(x, z) for x, _, z in points["shafts"]})

    def test_the_median_has_roadway_on_both_sides_and_each_outer_edge_on_one(self):
        case = CASES["lamps"]
        land = ground("street")

        def roadway(name):
            """The sides of a lamp line that have roadway, looking along the line."""
            found = set()
            for (x, z), (dx, dz) in walk(case.points[name]):
                y = case.points[name][0][1]
                stands_on = (land.block(x, y, z), land.block(x, y + 1, z))
                self.assertEqual(("grass_block", "air"), stands_on)
                found.add(
                    frozenset(
                        side
                        for side, turn in (("right", 1), ("left", -1))
                        for away in range(1, 13)
                        if land.block(x + turn * away * dx, y, z + turn * away * dz)
                        == "gray_concrete"
                    )
                )
            self.assertEqual(1, len(found), name)
            return found.pop()

        near, far = roadway("near_outer_edge"), roadway("far_outer_edge")

        self.assertEqual({"right", "left"}, roadway("median"))
        # The road is on a different side of each edge, so one turn for all lamps fails one.
        self.assertEqual([1, 1], [len(near), len(far)])
        self.assertNotEqual(near, far)
        # Each roadway named lies between the median and the outer edge on its side.
        median = case.points["median"][0][2]
        for side, roadway_z in (("near", "near_roadway_z"), ("far", "far_roadway_z")):
            edge = case.points[side + "_outer_edge"][0][2]
            first, last = case.points[roadway_z]
            self.assertTrue(min(edge, median) < first <= last < max(edge, median), side)
        for name in ("near_roadway_z", "far_roadway_z"):
            for x in range(64):
                for z in span(case.points[name]):
                    self.assertEqual("gray_concrete", land.block(x, 0, z), (x, z))

    def test_each_leg_of_the_climb_rises_exactly_1_in_6_by_station(self):
        case = CASES["climbing-curve"]
        (ax, ay, az), (bx, by, bz), (cx, cy, cz) = case.points["corners"]
        first, second = case.points["stations"]

        # A walked line takes one step along x or z at a station, and this one never turns back.
        # Its arc is alike on both sides of the corner, so the station nearest the corner is as far
        # along as the corner itself.
        self.assertEqual((abs(bz - az), abs(cx - bx)), (first, second))
        self.assertEqual(6, case.points["grade"])
        self.assertEqual(9, case.points["width"])
        self.assertGreater(case.points["radius"], case.points["width"] // 2, "No sharp turn")
        for rise, stations in ((by - ay, first), (cy - by, second)):
            self.assertEqual(stations, 6 * rise, "Neither steeper nor flatter")

    def test_the_climb_lands_on_the_ground_and_stays_above_it(self):
        case = CASES["climbing-curve"]
        (ax, ay, az), (bx, by, _), (cx, cy, cz) = case.points["corners"]
        first, second = case.points["stations"]
        radius, half = case.points["radius"], case.points["width"] // 2
        land = ground("climb")

        self.assertEqual([ay - 1, cy - 1], [land.surface(ax, az), land.surface(cx, cz)])
        for x in range(ax - half, bx + radius + 1):
            for z in range(cz - half, az + 1):
                self.assertLess(land.surface(x, z), ay, (x, z))
        for along in range(radius, second + 1):
            x = bx + along
            deck = math.floor(by + Fraction((cy - by) * along, second) + Fraction(1, 2))
            for z in range(cz - half, cz + half + 1):
                self.assertLess(land.surface(x, z), deck, (x, z))

    def test_the_built_bridge_stands_on_founded_bents(self):
        land = ground("built_bridge")
        gaps = {b - a for a, b in zip(t.BUILT_BENTS, t.BUILT_BENTS[1:])}

        self.assertEqual({12}, gaps)
        for x in t.BUILT_BENTS:
            self.assertEqual("stone_bricks", land.block(x, t.BUILT_DECK - 1, t.BUILT_Z))
            self.assertEqual("stone_bricks", land.block(x, t.BUILT_DECK - 2, t.BUILT_Z))
            for legs in t.BUILT_LEGS_Z:
                for z in legs:
                    rock = land.rock(x, z)
                    column = {land.block(x, y, z) for y in range(rock + 1, t.BUILT_DECK - 2)}
                    self.assertEqual({"polished_deepslate"}, column)

    def test_the_reference_box_holds_the_whole_built_bridge(self):
        land = ground("built_bridge")
        (low_x, low_y, low_z), (high_x, high_y, high_z) = CASES["copy-style"].points[
            "reference_box"
        ]
        made = set(land.names) - NATURAL - {"air", "water"}

        built = [
            (x, MIN_Y + found.start(), z)
            for x, z in land.columns
            for found in re.finditer(b"\1", land.marked(x, z, made))
        ]

        self.assertTrue(built)
        outside = [
            (x, y, z)
            for x, y, z in built
            if not (low_x <= x <= high_x and low_y <= y <= high_y and low_z <= z <= high_z)
        ]
        self.assertEqual([], outside)

    def test_the_haunches_of_the_built_bridge_lean_on_its_legs(self):
        land = ground("built_bridge")
        (low_x, low_y, low_z), (high_x, high_y, high_z) = CASES["copy-style"].points[
            "reference_box"
        ]
        haunches = 0

        for x in range(low_x, high_x + 1):
            for y in range(low_y, high_y + 1):
                for z in range(low_z, high_z + 1):
                    state = land.state(x, y, z)
                    if state["block"] != "minecraft:stone_brick_stairs":
                        continue
                    haunches += 1
                    dx, dz = TOWARD[state["properties"]["facing"]]
                    self.assertEqual("top", state["properties"]["half"])
                    self.assertEqual("polished_deepslate", land.block(x + dx, y, z + dz), (x, z))
        self.assertGreater(haunches, 0)

    def test_the_built_parapet_is_joined_along_its_run(self):
        land = ground("built_bridge")
        z = t.BUILT_Z - 4
        start, end = t.BUILT_X

        middle = land.state(start + 5, t.BUILT_DECK + 1, z)["properties"]
        first = land.state(start, t.BUILT_DECK + 1, z)["properties"]

        self.assertEqual(("low", "low", "false"), (middle["east"], middle["west"], middle["up"]))
        self.assertEqual(("low", "none", "true"), (first["east"], first["west"], first["up"]))
        self.assertEqual("stone_brick_wall", land.block(end, t.BUILT_DECK + 1, z))

    def test_the_copy_differs_from_its_reference_in_length_deck_and_ground(self):
        case = CASES["copy-style"]
        (low_x, _, low_z), (high_x, high_y, high_z) = case.points["reference_box"]
        (start, deck, z), (end, _, _) = case.points["copy_line"]
        across = range(z - DECK_WIDTH // 2, z + DECK_WIDTH // 2 + 1)
        land = ground("built_bridge")

        self.assertFalse(set(across) & set(range(low_z, high_z + 1)))
        self.assertNotEqual(high_x - low_x, end - start)
        # The reference box ends at the top of its parapet, one above its deck.
        self.assertNotEqual(high_y - 1, deck)
        heights = [land.surface(x, z) for x in range(start, end + 1)]
        self.assertGreaterEqual(max(heights) - min(heights), 4)
        self.assertEqual([deck - 1] * 2, [heights[0], heights[-1]])
        self.assertLess(max(heights), deck)
        for x, height in zip(range(start, end + 1), heights):
            for column in across:
                self.assertEqual(height, land.surface(x, column), (x, column))
                above = {land.block(x, y, column) for y in range(height + 1, 32)}
                self.assertEqual({"air"}, above, (x, column))
        for first in bents(case.points["copy_line"]):
            for side in legs(z):
                with self.subTest(x=first, z=side):
                    zs = range(side[0] - 1, side[-1] + 2)
                    self.assertBears("built_bridge", range(first - 1, first + 3), zs)

    def test_the_kit_has_every_role_of_its_type_and_one_block_that_nothing_describes(self):
        case = CASES["modded-block"]
        kit = (PROOF / case.points["kit"]).read_text(encoding="utf-8")
        roles = dict(re.findall(r'(\w+) = "([a-z_]+:[a-z_]+)"', kit))
        wanted = re.findall(
            r"\b(?:part|cap|footing|abutment) = (\w+)", structure_type(case.points["type"])
        )
        blocks = t.registry(snapshot("gap"), t.TERRAINS["gap"].extra_blocks)["blocks"]

        self.assertTrue(wanted)
        self.assertLessEqual({*wanted, "deck", "parapet"}, roles.keys())
        self.assertLessEqual(set(roles.values()), blocks.keys())
        self.assertEqual(case.points["block"], roles["parapet"])
        sides = blocks[roles["parapet"]]["states"]["properties"].keys()
        self.assertLessEqual({"north", "east", "south", "west"}, sides)
        self.assertEqual("fixturemod", blocks[roles["parapet"]]["mod"])

    def test_the_gap_is_wide_and_deep_enough_to_stand_piers_in(self):
        case = CASES["modded-block"]
        (start, deck, z), (end, _, _) = case.points["line"]
        pier = structure_type(case.points["type"])
        long = number(pier, "long", 2)
        land = ground("gap")

        stations = places(end - start, number(pier, "every"), long)[1:-1]

        self.assertGreaterEqual(len(stations), 2)
        self.assertEqual([deck - 1] * 2, [land.surface(x, z) for x in (start, end)])
        for first in stations:
            for x in range(start + first, start + first + long):
                for column in (z - DECK_WIDTH // 2, z + DECK_WIDTH // 2):
                    self.assertGreater(deck - land.surface(x, column) - 1, FILLED_HEIGHT, x)

    def test_the_road_through_everything_meets_each_obstacle(self):
        case = CASES["everything-together"]
        land = ground("city")
        (_, road, z), _ = case.points["road"]
        channel = span(case.points["channel_x"])
        (valley_start, _, _), (valley_end, _, _) = case.points["bridge"]
        (tunnel_start, _, _), (tunnel_end, _, _) = case.points["tunnel"]
        (road_start, _, _), (road_end, _, _) = case.points["road"]

        for name in ("bridge", "tunnel"):
            (first, *at_first), (last, *at_last) = case.points[name]
            self.assertEqual(([road, z], [road, z]), (at_first, at_last), name)
            self.assertTrue(road_start <= first < last < road_end, name)
        self.assertWaterFills("city", channel, range(64), t.CITY_CHANNEL_LEVEL)
        for x in channel:
            self.assertGreaterEqual(len(land.water_heights(x, z)), 2, x)
        self.assertGreaterEqual(road - 1 - t.CITY_CHANNEL_LEVEL, 2)
        # Piers at least as tall as they stand apart.
        deepest = land.surface((valley_start + valley_end) // 2, z)
        self.assertGreaterEqual(road - deepest, number(structure_type("std_bents"), "every"))
        for x in range(tunnel_start, tunnel_end + 1):
            for dz in range(-(t.BORE_WIDTH // 2), t.BORE_WIDTH // 2 + 1):
                roof = road + t.BORE_CLEAR + t.BORE_ROOF
                self.assertGreaterEqual(land.surface(x, z + dz), roof + t.MIN_COVER)

    def test_the_covered_bridge_crosses_a_stream_and_the_fan_a_deep_gap(self):
        case = CASES["unplanned-structures"]
        land = ground("workshop")
        covered, fan = case.points["covered_bridge"], case.points["cable_stayed"]

        for start, end in (covered, fan):
            for x, y, z in (start, end):
                self.assertEqual(y - 1, land.surface(x, z))
        self.assertWaterFills("workshop", span(t.STREAM), range(32), t.STREAM_LEVEL)
        self.assertTrue(covered[0][0] < t.STREAM[0] and t.STREAM[1] < covered[1][0])
        (start, deck, z), (end, _, _) = fan
        quarter = (end - start) // 4
        for x in range(start + quarter, end - quarter + 1):
            self.assertLessEqual(land.surface(x, z), deck - 12, x)
        middle = (start + end) // 2
        self.assertBears("workshop", (middle, middle + 1), (z, z + 1))


if __name__ == "__main__":
    unittest.main()
