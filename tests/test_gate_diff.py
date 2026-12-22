"""The water diff, and the split between what a plan writes and what changed without it."""

import unittest

from fixture_capture import AIR, canonical
from gate_capture import DIRT, SOURCE, STONE, Capture, block_state, flat_capture
from gate_diff import differences, holds_fluid, other_changes, planned_contents, water_diff

BOX = ((0, -64, 0), (15, 8, 15))
FLOWING = block_state("minecraft:water", level="1")


def cell(position):
    return (position, position)


def capture(*fills):
    return Capture(flat_capture(0, 0, 1, 1, [(cell(at), state) for at, state in fills]))


def write(position, old, new):
    return {"at": list(position), "kind": "write", "from": old, "to": new, "owner": None}


def clear(position, old):
    return {"at": list(position), "kind": "clear", "from": old, "owner": None}


def positions(changes):
    return [tuple(change["at"]) for change in changes]


class FluidTest(unittest.TestCase):
    def test_water_lava_water_plants_and_waterlogged_blocks_hold_fluid(self):
        wet = [
            SOURCE,
            block_state("minecraft:lava", level="0"),
            block_state("minecraft:kelp", age="1"),
            block_state("minecraft:seagrass"),
            block_state("minecraft:tall_seagrass", half="upper"),
            block_state("minecraft:bubble_column", drag="true"),
            block_state("minecraft:oak_slab", type="bottom", waterlogged="true"),
        ]
        dry = [STONE, block_state("minecraft:oak_slab", type="bottom", waterlogged="false")]

        self.assertTrue(all(holds_fluid(canonical(state)) for state in wet))
        self.assertFalse(any(holds_fluid(canonical(state)) for state in dry))


class WaterDiffTest(unittest.TestCase):
    def test_a_plan_that_touches_no_water_has_an_empty_diff_beside_standing_water(self):
        pond = ((8, -60, 8), SOURCE)
        before = capture(pond)
        after = capture(pond, ((2, -60, 2), STONE))
        planned = planned_contents([write((2, -60, 2), AIR, STONE)])

        result = water_diff(before, after, BOX, planned)

        self.assertEqual(([], []), (result["planned"], result["unplanned"]))
        self.assertEqual((1, 1), (result["fluid_cells_before"], result["fluid_cells_after"]))

    def test_water_the_plan_places_is_planned_and_water_that_spreads_is_not(self):
        before = capture()
        after = capture(((2, -60, 2), SOURCE), ((3, -60, 2), FLOWING))
        planned = planned_contents([write((2, -60, 2), AIR, SOURCE)])

        result = water_diff(before, after, BOX, planned)

        self.assertEqual([(2, -60, 2)], positions(result["planned"]))
        self.assertEqual([(3, -60, 2)], positions(result["unplanned"]))

    def test_water_running_into_a_cleared_bank_cell_is_unplanned(self):
        bank, pool = (3, -60, 2), ((2, -60, 2), SOURCE)
        before = capture((bank, DIRT), pool)
        after = capture((bank, FLOWING), ((4, -60, 2), FLOWING), pool)

        result = water_diff(before, after, BOX, planned_contents([clear(bank, DIRT)]))

        self.assertEqual([], result["planned"])
        self.assertEqual([bank, (4, -60, 2)], positions(result["unplanned"]))
        self.assertEqual(AIR, result["unplanned"][0]["expected"])

    def test_planned_water_that_drains_away_is_reported_in_both_lists(self):
        at = (2, -60, 2)
        planned = planned_contents([write(at, AIR, SOURCE)])

        result = water_diff(capture(), capture(), BOX, planned)

        self.assertEqual([at], positions(result["planned"]))
        self.assertEqual([at], positions(result["unplanned"]))

    def test_a_waterlogged_block_that_dries_and_water_outside_the_box(self):
        slab = block_state("minecraft:oak_slab", type="bottom", waterlogged="true")
        dried = block_state("minecraft:oak_slab", type="bottom", waterlogged="false")
        before = capture(((1, -60, 1), slab))
        after = capture(((1, -60, 1), dried), ((1, 9, 1), SOURCE))

        result = water_diff(before, after, BOX, {})

        self.assertEqual([(1, -60, 1)], positions(result["unplanned"]))

    def test_changes_without_water_are_listed_apart(self):
        before = capture()
        after = capture(((1, -60, 1), STONE), ((2, -60, 2), SOURCE))

        self.assertEqual([(1, -60, 1)], positions(other_changes(before, after, BOX, {})))

    def test_a_confirm_cell_writes_nothing_and_a_conflict_cannot_be_applied(self):
        self.assertEqual({}, planned_contents([{"at": [0, 0, 0], "kind": "confirm"}]))
        with self.assertRaisesRegex(ValueError, "conflict"):
            planned_contents([{"at": [0, 0, 0], "kind": "conflict"}])


class DifferencesTest(unittest.TestCase):
    def test_a_capture_gives_each_cell_back(self):
        world = capture(((3, -60, 4), STONE))

        self.assertEqual(STONE, world.state((3, -60, 4)))
        self.assertEqual(AIR, world.state((4, -60, 3)))

    def test_every_differing_cell_is_found_at_its_place(self):
        first = capture(((15, 319, 14), STONE))
        second = capture(((0, -64, 1), STONE))

        changed = differences(first, second)

        self.assertEqual([(0, -64, 1), (15, 319, 14)], [at for at, _, _ in changed])
        self.assertEqual((block_state("minecraft:bedrock"), STONE), changed[0][1:])
        self.assertEqual([], differences(first, capture(((15, 319, 14), STONE))))

    def test_captures_of_other_chunks_are_not_comparable(self):
        with self.assertRaisesRegex(ValueError, "different chunks"):
            differences(capture(), Capture(flat_capture(1, 0, 1, 1)))


if __name__ == "__main__":
    unittest.main()
