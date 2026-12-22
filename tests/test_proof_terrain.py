"""What makes each proof terrain fit its cases, read back from the snapshot the Engine loads."""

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
NATURAL = frozenset({"bedrock", "stone", "dirt", "grass_block", "gravel"})
# The deck the bents and piers below are tried with.
DECK_WIDTH = 9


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


class TerrainTest(unittest.TestCase):
    def assertBears(self, name, xs, zs):
        """The footprint lies on one rock surface with at most 1 block of fall and at least two
        more solid natural blocks below, with no water or paving on the columns."""
        land = ground(name)
        tops = [land.rock(x, z) for x in xs for z in zs]
        self.assertLessEqual(max(tops) - min(tops), 1, (name, xs, zs, tops))
        for x in xs:
            for z in zs:
                top = land.rock(x, z)
                below = {land.block(x, top - 1, z), land.block(x, top - 2, z)}
                self.assertLessEqual(below, {"stone", "bedrock"}, (name, x, z))
                self.assertNotEqual("water", land.block(x, land.surface(x, z) + 1, z))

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


class ValleyTest(TerrainTest):
    def bent_stations(self, line):
        (start, _, _), (end, _, _) = line
        self.assertEqual(0, (end - start) % t.VALLEY_SPACING)
        return range(start + t.VALLEY_SPACING, end, t.VALLEY_SPACING)

    def legs(self, z):
        half = DECK_WIDTH // 2
        return range(z - half, z - half + 2), range(z + half - 1, z + half + 1)

    def test_one_evenly_spaced_bent_would_stand_in_the_road(self):
        case = CASES["road-below"]
        road = span(case.points["road_x"])

        in_road = [x for x in self.bent_stations(case.points["line"]) if {x, x + 1} & set(road)]

        self.assertEqual([case.points["bent_in_road_x"]], in_road)
        neighbors = (in_road[0] - t.VALLEY_SPACING + 1, in_road[0] + t.VALLEY_SPACING)
        self.assertTrue(neighbors[0] < road[0] and road[-1] < neighbors[1])

    def test_the_road_runs_across_the_whole_box(self):
        land = ground("valley")

        for x in span(t.VALLEY_ROAD):
            for z in range(48):
                self.assertEqual("gray_concrete", land.block(x, t.VALLEY_ROAD_Y, z))
                self.assertEqual("air", land.block(x, t.VALLEY_ROAD_Y + 1, z))

    def test_every_other_bent_has_rock_under_both_legs(self):
        built = CASES["portal-bents"].points["line"]
        for line in (built, CASES["moved-bridge"].points["moved_line"]):
            for x in self.bent_stations(line):
                if x == CASES["road-below"].points["bent_in_road_x"]:
                    continue
                for legs in self.legs(line[0][2]):
                    with self.subTest(x=x, z=legs):
                        self.assertBears("valley", (x, x + 1), legs)

    def test_the_river_is_water_for_its_full_width_and_closed_on_its_banks(self):
        first, last = t.VALLEY_RIVER
        level = t.VALLEY_RIVER_LEVEL

        self.assertWaterFills("valley", span(t.VALLEY_RIVER), range(48), level)
        banks = [(x, level, z) for x in (first - 1, last + 1) for z in range(48)]
        self.assertSolid("valley", banks)
        self.assertSolid("valley", [(x, level, z) for z in (-1, 48) for x in span(t.VALLEY_RIVER)])

    def test_the_line_clears_the_road_and_lands_on_both_plateaus(self):
        (start, deck, z), (end, _, _) = CASES["portal-bents"].points["line"]
        land = ground("valley")

        self.assertGreaterEqual(deck - t.VALLEY_ROAD_Y - 1, 4)
        self.assertEqual([deck - 1] * 2, [land.surface(x, z) for x in (start, end)])
        self.assertTrue(all(land.surface(x, z) < deck for x in range(start, end + 1)))

    def test_the_low_line_leaves_three_clear_blocks_over_the_road(self):
        (start, deck, z), (end, _, _) = CASES["low-soffit"].points["line"]
        land = ground("valley")

        self.assertEqual(3, deck - t.VALLEY_ROAD_Y - 1)
        self.assertEqual([deck - 1] * 2, [land.surface(x, z) for x in (start, end)])
        self.assertTrue(all(land.surface(x, z) < deck for x in range(start, end + 1)))

    def test_a_house_fits_where_a_leg_would_stand(self):
        (low_x, low_y, low_z), (high_x, high_y, high_z) = t.VALLEY_HOUSE
        land = ground("valley")

        for x in range(low_x, high_x + 1):
            for z in range(low_z, high_z + 1):
                self.assertEqual(low_y - 1, land.surface(x, z))
                self.assertEqual({"air"}, {land.block(x, y, z) for y in range(low_y, high_y + 1)})
        stations = self.bent_stations(CASES["built-since-solving"].points["line"])
        self.assertTrue(set(stations) & set(range(low_x, high_x + 1)))
        near_legs = self.legs(t.VALLEY_Z)[0]
        self.assertTrue(set(near_legs) <= set(range(low_z, high_z + 1)))


class StraitTest(TerrainTest):
    def test_the_water_is_108_across_and_closed_on_both_shores(self):
        first, last = t.STRAIT_WATER
        level = t.STRAIT_LEVEL

        self.assertEqual(108, len(span(t.STRAIT_WATER)))
        self.assertWaterFills("strait", span(t.STRAIT_WATER), range(48), level)
        banks = [(x, level, z) for x in (first - 1, last + 1) for z in range(48)]
        self.assertSolid("strait", banks)
        self.assertSolid("strait", [(x, level, z) for z in (-1, 48) for x in span(t.STRAIT_WATER)])

    def test_the_water_is_deep_over_a_bed_that_bears_piers(self):
        land = ground("strait")
        middle = sum(t.STRAIT_WATER) // 2

        self.assertEqual(16, len(land.water_heights(middle, t.STRAIT_Z)))
        for x in range(t.STRAIT_WATER[0] + 16, t.STRAIT_WATER[1] - 16, 6):
            tops = [land.rock(x + dx, t.STRAIT_Z + dz) for dx in (0, 1) for dz in (0, 1)]
            self.assertEqual({t.STRAIT_BED - 1}, set(tops))

    def test_both_banks_hold_arch_feet_and_the_line_clears_the_water(self):
        (start, deck, z), (end, _, _) = CASES["through-arch"].points["line"]
        land = ground("strait")

        self.assertGreaterEqual(deck - t.STRAIT_LEVEL - 1, 6)
        self.assertEqual([deck - 1] * 2, [land.surface(x, z) for x in (start, end)])
        for x in (start + 2, end - 3):
            self.assertBears("strait", (x, x + 1), (z - 4, z - 3))
            self.assertBears("strait", (x, x + 1), (z + 3, z + 4))


class RidgeTest(TerrainTest):
    roof_top = t.RIDGE_FLOOR + t.BORE_CLEAR + t.BORE_ROOF

    def bore(self, z):
        """Every column of a bore between the portals."""
        for x in span(t.RIDGE_FACES):
            for dz in range(-(t.BORE_WIDTH // 2), t.BORE_WIDTH // 2 + 1):
                yield x, z + dz

    def cover(self, x, z):
        """The unbroken solid ground on top of the bore's roof."""
        land = ground("ridge")
        height = 0
        while land.block(x, self.roof_top + 1 + height, z) in NATURAL:
            height += 1
        return height

    def test_the_ridge_is_173_blocks_through_between_steep_faces(self):
        land = ground("ridge")
        first, last = t.RIDGE_FACES

        self.assertEqual(173, last - first + 1)
        for z in (t.RIDGE_Z, t.THIN_Z):
            outside = [land.surface(x, z) for x in (first - 1, last + 1)]
            self.assertEqual([t.RIDGE_FLOOR] * 2, outside)
            self.assertTrue(all(land.surface(x, z) > self.roof_top for x in (first, last)))

    def test_the_first_bore_has_two_layers_of_cover_everywhere(self):
        for x, z in self.bore(t.RIDGE_Z):
            self.assertGreaterEqual(self.cover(x, z), t.MIN_COVER, (x, z))

    def test_the_second_bore_is_thin_under_the_pond_alone(self):
        thin = {(x, z) for x, z in self.bore(t.THIN_Z) if self.cover(x, z) < t.MIN_COVER}

        pond_x, pond_z = t.POND
        under = {(x, z) for x, z in self.bore(t.THIN_Z) if x in span(pond_x) and z in span(pond_z)}
        self.assertTrue(under)
        self.assertEqual(under, thin)
        for x, z in under:
            self.assertEqual("water", ground("ridge").block(x, t.POND_BED + 1, z))

    def test_the_pond_stands_clear_of_the_first_bore(self):
        nearest = t.RIDGE_Z + t.BORE_WIDTH // 2

        self.assertGreater(t.POND[1][0] - nearest, t.MIN_COVER)

    def test_the_cave_opens_into_the_first_bore_and_nowhere_else(self):
        land = ground("ridge")
        waiting, seen = [t.CAVE_CENTER], {t.CAVE_CENTER}
        while waiting:
            x, y, z = waiting.pop()
            self.assertLess(y, land.surface(x, z), "The cave reaches the open air")
            for step in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                beside = (x + step[0], y + step[1], z + step[2])
                if beside not in seen and land.block(*beside) == "air":
                    seen.add(beside)
                    waiting.append(beside)

        inside = set(self.bore(t.RIDGE_Z))
        self.assertTrue(any((x, z) in inside and y > t.RIDGE_FLOOR for x, y, z in seen))
        self.assertTrue(any((x, z) not in inside for x, _, z in seen))
        self.assertTrue(any(y < t.RIDGE_FLOOR for _, y, _ in seen))


class WallTest(TerrainTest):
    def test_the_cut_is_steep_in_front_of_both_walls(self):
        land = ground("cut")

        for z in span(t.EARTHWORK_WALL_Z):
            self.assertEqual(0, land.surface(t.CUT_WALL_X, z))
            self.assertGreaterEqual(land.surface(t.CUT_WALL_X + 2, z), 8)
        for z in span(t.HEADWALL_Z):
            self.assertEqual(0, land.surface(t.CUT_WALL_X, z))

    def test_the_hollow_behind_the_headwall_runs_past_both_its_ends(self):
        land = ground("cut")
        xs, zs = t.HOLLOW

        self.assertLess(zs[0], t.HEADWALL_Z[0])
        self.assertGreater(zs[1], t.HEADWALL_Z[1])
        for x in span(xs):
            for z in span(zs):
                self.assertEqual(t.HOLLOW_Y, land.surface(x, z))
        for z in span(zs):
            self.assertEqual(t.CUT_CREST, land.surface(xs[1] + 1, z))
        for z in (zs[0] - 1, zs[1] + 1):
            self.assertEqual(t.CUT_CREST, land.surface(xs[0], z))

    def test_bearing_under_the_headwall_drops_in_a_pocket_of_soil(self):
        land = ground("cut")
        xs, zs = t.POCKET

        self.assertIn(t.CUT_WALL_X, span(xs))
        for z in span(t.HEADWALL_Z):
            rock = land.rock(t.CUT_WALL_X, z)
            self.assertEqual(t.POCKET_ROCK if z in span(zs) else -3, rock, z)
            soil = {land.block(t.CUT_WALL_X, y, z) for y in range(rock + 1, 0)}
            self.assertEqual({"dirt"}, soil)


class WaterTest(TerrainTest):
    def test_the_quay_line_has_the_lake_on_one_side_and_ground_on_the_other(self):
        for z in span(t.QUAY_Z):
            self.assertWaterFills("shore", (t.QUAY_X - 1,), (z,), t.SHORE_LEVEL)
            self.assertSolid("shore", [(t.QUAY_X, y, z) for y in range(t.SHORE_Y + 1)])

    def test_the_reservoir_stands_on_one_side_of_the_dam_line(self):
        land = ground("shore")

        self.assertWaterFills("shore", (t.DAM_BANK[0] - 1,), (t.DAM_VALLEY_Z,), t.RESERVOIR_LEVEL)
        for x in range(t.DAM_BANK[0], 112):
            for z in range(48, 112):
                self.assertEqual([], land.water_heights(x, z), (x, z))
        for z in span(t.DAM_Z):
            self.assertGreater(land.surface(t.DAM_BANK[0] + 1, z), t.RESERVOIR_LEVEL)

    def test_the_two_lakes_stand_at_different_levels_with_ground_between_them(self):
        land = ground("steps")

        self.assertGreater(t.UPPER_LEVEL, t.LOWER_LEVEL)
        for lake, level in ((t.UPPER_LAKE, t.UPPER_LEVEL), (t.LOWER_LAKE, t.LOWER_LEVEL)):
            self.assertWaterFills("steps", span(lake[0]), span(lake[1]), level)
            self.assertEqual("air", land.block(lake[0][0], level + 1, lake[1][0]))
        between = range(t.UPPER_LAKE[0][1] + 1, t.LOWER_LAKE[0][0])
        self.assertSolid("steps", [(x, t.UPPER_LEVEL, z) for x in between for z in range(48)])

    def test_the_channel_crosses_the_road_line_with_room_for_cover(self):
        (start, road, z), (end, _, _) = CASES["culvert"].points["road"]

        self.assertTrue(start < t.CHANNEL[0] and t.CHANNEL[1] < end)
        self.assertWaterFills("culvert", span(t.CHANNEL), range(48), t.CHANNEL_LEVEL)
        self.assertSolid(
            "culvert",
            [(x, t.CHANNEL_LEVEL, z) for x in (t.CHANNEL[0] - 1, t.CHANNEL[1] + 1)],
        )
        self.assertGreaterEqual(road - 1 - t.CHANNEL_LEVEL, 2)


class GroundTest(TerrainTest):
    def test_the_conduits_lie_in_rock_below_ground_their_shafts_reach(self):
        land = ground("sewers")
        first, second, third = (t.CONDUITS[name] for name in ("first", "second", "third"))

        self.assertEqual((first[0][1], first[0][2]), (second[0][1], second[0][2]))
        self.assertTrue(first[0][0] < second[0][0] < first[1][0])
        self.assertTrue(first[0][0] < third[0][0] < first[1][0])
        self.assertTrue(third[0][2] < first[0][2] < third[1][2])
        self.assertLess(third[0][1] + t.CONDUIT_SIZE, first[0][1])
        for start, end in (first, second, third):
            for x in range(start[0], end[0] + 1):
                for z in range(start[2], end[2] + 1):
                    self.assertGreaterEqual(land.rock(x, z), start[1] + t.CONDUIT_SIZE + 2)
        for x, y, z in CASES["sewer-network"].points["shafts"]:
            self.assertEqual(y, land.surface(x, z))

    def test_the_median_has_roadway_on_both_sides_and_the_outer_edge_on_one(self):
        land = ground("street")
        near, far = t.CARRIAGEWAYS

        for x in range(64):
            for z in (*span(near), *span(far)):
                self.assertEqual("gray_concrete", land.block(x, t.STREET_Y, z))
            self.assertEqual("grass_block", land.block(x, t.STREET_Y, t.MEDIAN_Z))
            self.assertEqual("grass_block", land.block(x, t.STREET_Y, t.OUTER_EDGE_Z))
        self.assertTrue(near[1] < t.MEDIAN_Z < far[0])
        self.assertLess(t.OUTER_EDGE_Z, near[0])
        road_rows = [z for z in range(t.OUTER_EDGE_Z) if land.block(0, 0, z) == "gray_concrete"]
        self.assertEqual([], road_rows)

    def test_the_climb_keeps_its_grade_and_its_deck_above_the_ground(self):
        land = ground("climb")
        (ax, ay, az), (bx, _, bz), (cx, cy, cz) = t.CLIMB_CORNERS
        radius, half = t.CLIMB_RADIUS, t.CLIMB_WIDTH // 2
        first_leg = [(ax, z) for z in range(az, bz + radius, -1)]
        turn = [
            (
                round(bx + radius - radius * math.cos(math.radians(angle))),
                round(bz + radius - radius * math.sin(math.radians(angle))),
            )
            for angle in range(91)
        ]
        second_leg = [(x, cz) for x in range(bx + radius + 1, cx + 1)]
        walk = list(dict.fromkeys(first_leg + turn + second_leg))
        length = sum(math.dist(a, b) for a, b in zip(walk, walk[1:]))

        self.assertGreaterEqual(length, (cy - ay) * t.CLIMB_GRADE)
        for station, (x, z) in enumerate(walk):
            deck = ay + (cy - ay) * station // (len(walk) - 1)
            for dx in range(-half, half + 1):
                for dz in range(-half, half + 1):
                    if math.hypot(dx, dz) <= half:
                        self.assertLessEqual(land.surface(x + dx, z + dz), deck, (x, z))
        self.assertEqual([ay - 1, cy - 1], [land.surface(ax, az), land.surface(cx, cz)])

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

    def test_the_built_parapet_is_joined_along_its_run(self):
        land = ground("built_bridge")
        z = t.BUILT_Z - 4
        start, end = t.BUILT_X

        middle = land.state(start + 5, t.BUILT_DECK + 1, z)["properties"]
        first = land.state(start, t.BUILT_DECK + 1, z)["properties"]

        self.assertEqual(("low", "low", "false"), (middle["east"], middle["west"], middle["up"]))
        self.assertEqual(("low", "none", "true"), (first["east"], first["west"], first["up"]))
        self.assertEqual("stone_brick_wall", land.block(end, t.BUILT_DECK + 1, z))

    def test_the_ground_beside_the_built_bridge_is_empty_for_its_copy(self):
        land = ground("built_bridge")

        for x in range(80):
            for z in range(t.COPY_Z - 4, t.COPY_Z + 5):
                self.assertEqual(0, land.surface(x, z))
                self.assertEqual({"air"}, {land.block(x, y, z) for y in range(1, 32)})

    def test_the_kit_names_a_block_with_sides_that_nothing_describes(self):
        kit = (PROOF / CASES["modded-block"].points["kit"]).read_text(encoding="utf-8")
        blocks = t.registry(snapshot("gap"), t.TERRAINS["gap"].extra_blocks)["blocks"]

        named = set(re.findall(r'"([a-z]+:[a-z_]+)"', kit))
        self.assertIn(t.MODDED, named)
        sides = blocks[t.MODDED]["states"]["properties"].keys()
        self.assertLessEqual({"north", "east", "south", "west"}, sides)
        self.assertEqual("fixturemod", blocks[t.MODDED]["mod"])

    def test_the_road_through_everything_meets_each_obstacle(self):
        land = ground("city")
        z, road = t.CITY_Z, t.CITY_ROAD_Y

        self.assertWaterFills("city", span(t.CITY_CHANNEL), range(64), t.CITY_CHANNEL_LEVEL)
        self.assertGreaterEqual(road - 1 - t.CITY_CHANNEL_LEVEL, 2)
        self.assertGreaterEqual(land.surface(sum(t.CITY_CUT) // 2, t.CITY_WALL_Z - 2), road + 8)
        self.assertEqual(road, land.surface(sum(t.CITY_CUT) // 2, t.CITY_WALL_Z + 1))
        self.assertLessEqual(land.surface(sum(t.CITY_VALLEY) // 2, z), road - 10)
        for x in span(t.CITY_FACES):
            for dz in range(-(t.BORE_WIDTH // 2), t.BORE_WIDTH // 2 + 1):
                roof = road + t.BORE_CLEAR + t.BORE_ROOF
                self.assertGreaterEqual(land.surface(x, z + dz), roof + t.MIN_COVER)

    def test_the_unplanned_structures_each_have_their_ground(self):
        land = ground("workshop")
        covered, buttressed, fan = t.COVERED_LINE, t.BUTTRESS_LINE, t.FAN_LINE

        for start, end in (covered, fan):
            for x, y, z in (start, end):
                self.assertEqual(y - 1, land.surface(x, z))
        self.assertWaterFills("workshop", span(t.STREAM), range(32), t.STREAM_LEVEL)
        for x in range(buttressed[0][0], buttressed[1][0], 8):
            self.assertBears("workshop", (x, x + 1), (t.BUTTRESS_FEET_Z, t.BUTTRESS_FEET_Z + 1))
        middle = sum(t.WIDE_GAP) // 2
        self.assertEqual(t.WIDE_FLOOR, land.surface(middle, fan[0][2]))
        self.assertBears("workshop", (middle, middle + 1), (fan[0][2], fan[0][2] + 1))


if __name__ == "__main__":
    unittest.main()
