"""The water diff, the split between what a plan writes and what changed without it, and the
water the plan wrote that has not moved yet.
"""

import unittest

from fixture_capture import AIR, canonical
from gate_capture import DIRT, SOURCE, STONE, Capture, block_state, flat_capture
from gate_diff import (
    connection_updates,
    differences,
    holds_fluid,
    other_changes,
    planned_contents,
    unmoved_fluid,
    water_diff,
    water_moves,
)

FLOWING = block_state("minecraft:water", level="1")
LAVA = block_state("minecraft:lava", level="0")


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

        result = water_diff(before, after, planned)

        self.assertEqual(([], []), (result["planned"], result["unplanned"]))
        self.assertEqual((1, 1), (result["fluid_cells_before"], result["fluid_cells_after"]))

    def test_water_the_plan_places_is_planned_and_water_that_spreads_is_not(self):
        before = capture()
        after = capture(((2, -60, 2), SOURCE), ((3, -60, 2), FLOWING))
        planned = planned_contents([write((2, -60, 2), AIR, SOURCE)])

        result = water_diff(before, after, planned)

        self.assertEqual([(2, -60, 2)], positions(result["planned"]))
        self.assertEqual([(3, -60, 2)], positions(result["unplanned"]))

    def test_water_running_into_a_cleared_bank_cell_is_unplanned(self):
        bank, pool = (3, -60, 2), ((2, -60, 2), SOURCE)
        before = capture((bank, DIRT), pool)
        after = capture((bank, FLOWING), ((4, -60, 2), FLOWING), pool)

        result = water_diff(before, after, planned_contents([clear(bank, DIRT)]))

        self.assertEqual([], result["planned"])
        self.assertEqual([bank, (4, -60, 2)], positions(result["unplanned"]))
        self.assertEqual(AIR, result["unplanned"][0]["expected"])

    def test_planned_water_that_drains_away_is_reported_in_both_lists(self):
        at = (2, -60, 2)
        planned = planned_contents([write(at, AIR, SOURCE)])

        result = water_diff(capture(), capture(), planned)

        self.assertEqual([at], positions(result["planned"]))
        self.assertEqual([at], positions(result["unplanned"]))

    def test_a_waterlogged_block_that_dries_and_water_far_from_the_plan(self):
        slab = block_state("minecraft:oak_slab", type="bottom", waterlogged="true")
        dried = block_state("minecraft:oak_slab", type="bottom", waterlogged="false")
        before = capture(((1, -60, 1), slab))
        after = capture(((1, -60, 1), dried), ((1, 9, 1), SOURCE))

        result = water_diff(before, after, {})

        self.assertEqual([(1, -60, 1), (1, 9, 1)], positions(result["unplanned"]))

    def test_water_that_is_gone_and_lava_that_spread_are_both_unplanned(self):
        lava = block_state("minecraft:lava", level="0")
        flow = block_state("minecraft:lava", level="2")
        before = capture(((1, -60, 1), SOURCE), ((5, -60, 5), lava))
        after = capture(((5, -60, 5), lava), ((6, -60, 5), flow))

        result = water_diff(before, after, {})

        self.assertEqual([(1, -60, 1), (6, -60, 5)], positions(result["unplanned"]))

    def test_changes_without_water_are_listed_apart(self):
        before = capture()
        after = capture(((1, -60, 1), STONE), ((2, -60, 2), SOURCE))

        self.assertEqual([(1, -60, 1)], positions(other_changes(before, after, {})))

    def test_a_confirm_cell_writes_nothing_and_a_conflict_cannot_be_applied(self):
        self.assertEqual({}, planned_contents([{"at": [0, 0, 0], "kind": "confirm"}]))
        with self.assertRaisesRegex(ValueError, "conflict"):
            planned_contents([{"at": [0, 0, 0], "kind": "conflict"}])


def fence(**sides):
    closed = dict.fromkeys(("north", "east", "south", "west"), "false")
    return block_state("minecraft:oak_fence", **{**closed, "waterlogged": "true", **sides})


class WaterMovesTest(unittest.TestCase):
    def test_lists_the_cells_that_lost_water_and_gained_it_and_not_those_that_kept_it(self):
        lost, kept, gained, spread = (1, -60, 1), (2, -60, 1), (3, -60, 1), (4, -60, 1)
        wall = block_state("minecraft:stone_brick_wall", waterlogged="true")
        before = capture((lost, SOURCE), (kept, SOURCE))
        after = capture((lost, STONE), (kept, wall), (gained, SOURCE), (spread, FLOWING))
        planned = planned_contents([
            write(lost, SOURCE, STONE),
            write(kept, SOURCE, wall),
            write(gained, AIR, SOURCE),
        ])

        moved = water_moves(water_diff(before, after, planned))

        self.assertEqual(([list(lost)], [list(gained), list(spread)]), moved)


class ConnectionTest(unittest.TestCase):
    def test_a_standing_block_that_only_connects_to_the_plan_is_neither_water_nor_a_change(self):
        at, beside = (2, -60, 2), (3, -60, 2)
        wall = block_state("minecraft:cobblestone_wall", up="true", west="none", waterlogged="false")
        joined = block_state("minecraft:cobblestone_wall", up="false", west="low", waterlogged="false")
        before = capture((beside, fence()), ((2, -60, 3), wall))
        after = capture((at, STONE), (beside, fence(west="true")), ((2, -60, 3), joined))
        planned = planned_contents([write(at, AIR, STONE)])

        connected = connection_updates(before, after, planned)

        self.assertEqual({beside, (2, -60, 3)}, set(connected))
        self.assertEqual([], water_diff(before, after, planned, connected)["unplanned"])
        self.assertEqual([], other_changes(before, after, planned, connected))

    def test_a_planned_cell_that_changed_only_how_it_connects_still_counts(self):
        at, beside = (2, -60, 2), (3, -60, 2)
        planned = planned_contents([write(at, AIR, STONE), write(beside, AIR, fence())])
        before = capture((beside, fence()))
        after = capture((at, STONE), (beside, fence(west="true")))

        connected = connection_updates(before, after, planned)

        self.assertEqual({}, connected)
        self.assertEqual(
            [beside], positions(water_diff(before, after, planned, connected)["unplanned"])
        )

    def test_a_change_of_anything_else_or_away_from_the_plan_still_counts(self):
        at = (2, -60, 2)
        planned = planned_contents([write(at, AIR, STONE)])
        stairs = {"facing": "north", "half": "bottom", "waterlogged": "false"}
        for name, position, old, new in (
            (
                "dried",
                (3, -60, 2),
                fence(),
                fence(west="true", waterlogged="false"),
            ),
            ("not beside", (5, -60, 2), fence(), fence(west="true")),
            (
                "turned",
                (3, -60, 2),
                block_state("minecraft:oak_stairs", shape="straight", **stairs),
                block_state(
                    "minecraft:oak_stairs", shape="straight", **{**stairs, "facing": "east"}
                ),
            ),
            ("replaced", (3, -60, 2), DIRT, STONE),
        ):
            with self.subTest(name):
                before = capture((position, old))
                after = capture((at, STONE), (position, new))

                self.assertEqual({}, connection_updates(before, after, planned))


# What the registry says of the full blocks these tests use.
FULL = {"faces": ["down", "up", "north", "south", "west", "east"], "when": {}}
BLOCKS = {
    name: {"traits": {"sturdy": [FULL]}}
    for name in ("minecraft:stone", "minecraft:dirt", "minecraft:bedrock", "minecraft:stone_bricks")
}
BLOCKS["minecraft:snow"] = {
    "traits": {
        "sturdy": [
            {"faces": ["down"], "when": {"layers": "1"}},
            {**FULL, "when": {"layers": "8"}},
        ]
    }
}
BRICKS = block_state("minecraft:stone_bricks")
SLAB = block_state("minecraft:stone_slab", type="bottom", waterlogged="true")
DRY_SLAB = block_state("minecraft:stone_slab", type="bottom", waterlogged="false")
# Waterlogged, and open on every side.
CHAIN = block_state("minecraft:chain", waterlogged="true")


def stair(facing="north", half="bottom", shape="straight"):
    return block_state(
        "minecraft:stone_brick_stairs",
        facing=facing,
        half=half,
        shape=shape,
        waterlogged="true",
    )


def unmoved(written, *around):
    """The cells reported after a plan wrote `written`, as the world around it stayed dry."""
    planned = planned_contents([write(at, AIR, state) for at, state in written])
    after = capture(*around, *written)
    return {tuple(one["at"]): one["open"] for one in unmoved_fluid(after, planned, BLOCKS)}


class UnmovedFluidTest(unittest.TestCase):
    AT = (5, -59, 5)
    NORTH, SOUTH, WEST, EAST, BELOW = (
        (5, -59, 4),
        (5, -59, 6),
        (4, -59, 5),
        (6, -59, 5),
        (5, -60, 5),
    )

    def walled(self, *open_sides):
        """Bricks on every side of `AT` and below it, apart from the named ones."""
        sides = ("NORTH", "SOUTH", "WEST", "EAST", "BELOW")
        return [(getattr(self, side), BRICKS) for side in sides if side not in open_sides]

    def test_a_waterlogged_slab_in_open_air_lets_no_water_out_on_four_sides(self):
        self.assertEqual(
            {self.AT: ["down", "north", "east", "south", "west"]},
            unmoved([(self.AT, {**SLAB, "properties": {**SLAB["properties"], "type": "top"}})]),
        )
        self.assertEqual(
            {self.AT: ["north", "east", "south", "west"]}, unmoved([(self.AT, SLAB)])
        )

    def test_a_stair_in_a_wall_holds_with_its_back_to_the_open_and_not_with_its_front(self):
        back = self.walled("NORTH")
        front = self.walled("SOUTH")

        self.assertEqual({}, unmoved([(self.AT, stair(facing="north"))], *back))
        self.assertEqual({self.AT: ["south"]}, unmoved([(self.AT, stair(facing="north"))], *front))

    def test_an_inner_stair_holds_two_sides_and_an_outer_one_none(self):
        around = self.walled("NORTH", "WEST", "EAST")
        for shape, sides in (
            ("straight", ["east", "west"]),
            ("inner_left", ["east"]),
            ("inner_right", ["west"]),
            ("outer_left", ["north", "east", "west"]),
        ):
            with self.subTest(shape=shape):
                found = unmoved([(self.AT, stair(shape=shape))], *around)

                self.assertEqual({self.AT: sides}, found)

    def test_a_block_held_in_on_every_side_stays_and_is_not_reported(self):
        self.assertEqual({}, unmoved([(self.AT, CHAIN)], *self.walled()))

    def test_water_and_lava_blocks_tick_by_themselves_and_are_left_to_the_wait(self):
        lava = block_state("minecraft:lava", level="0")
        for state in (SOURCE, FLOWING, lava):
            with self.subTest(state=state):
                self.assertEqual({}, unmoved([(self.AT, state)]))

    def test_a_row_is_open_at_the_front_of_each_block_and_closed_between_them(self):
        row = [((x, -59, 5), stair()) for x in (4, 5, 6)]

        found = unmoved(row)

        self.assertEqual(["south", "west"], found[4, -59, 5])
        self.assertEqual(["south"], found[5, -59, 5])
        self.assertEqual(["east", "south"], found[6, -59, 5])

    def test_any_other_waterlogged_block_is_open_wherever_its_neighbor_is(self):
        self.assertEqual({self.AT: ["east"]}, unmoved([(self.AT, CHAIN)], *self.walled("EAST")))

    def test_a_dry_block_between_two_waters_takes_a_source_and_is_open(self):
        trench = [(at, BRICKS) for at in (
            (3, -59, 5), (7, -59, 5),
            *((x, -59, z) for x in (4, 5, 6) for z in (4, 6)),
            *((x, -60, 5) for x in (4, 5, 6)),
        )]
        lantern = block_state("minecraft:lantern", hanging="false", waterlogged="false")
        for name, dry in (("slab", DRY_SLAB), ("lantern", lantern)):
            with self.subTest(name):
                written = [((4, -59, 5), SLAB), ((5, -59, 5), dry), ((6, -59, 5), SLAB)]

                found = unmoved(written, *trench)

                self.assertEqual({(4, -59, 5): ["east"], (6, -59, 5): ["west"]}, found)

    def test_a_dry_block_beside_one_water_or_with_a_full_face_stays_dry(self):
        x, y, z = self.EAST
        double = block_state("minecraft:stone_slab", type="double", waterlogged="false")
        blocks = {**BLOCKS, "minecraft:stone_slab": {"traits": {"sturdy": [
            {**FULL, "when": {"type": "double"}}
        ]}}}
        second = ((x + 1, y, z), SOURCE)
        under = ((x, y - 1, z), SOURCE)
        for name, neighbor, around, held in (
            ("one water", DRY_SLAB, [], True),
            ("water below it", DRY_SLAB, [under], True),
            ("lava beside it", DRY_SLAB, [((x + 1, y, z), LAVA)], True),
            ("two waters", DRY_SLAB, [second], False),
            ("two waters and a full face", double, [second], True),
        ):
            with self.subTest(name):
                walls = [one for one in self.walled("EAST") if one[0] != under[0]]
                planned = planned_contents([write(self.AT, AIR, CHAIN)])
                after = capture(*walls, (self.EAST, neighbor), *around, (self.AT, CHAIN))

                self.assertEqual(held, not unmoved_fluid(after, planned, blocks))

    def test_snow_washes_away_however_deep_it_is(self):
        snow = block_state("minecraft:snow", layers="8")

        found = unmoved([(self.AT, CHAIN)], *self.walled("EAST"), (self.EAST, snow))

        self.assertEqual({self.AT: ["east"]}, found)

    def test_a_neighbor_keeps_fluid_out_only_when_it_is_full_wet_or_could_be_waterlogged(self):
        dry_fence = block_state("minecraft:oak_fence", waterlogged="false")
        for name, neighbor, held in (
            ("fence", dry_fence, True),
            ("water", FLOWING, True),
            ("lava", LAVA, False),
            ("thin snow", block_state("minecraft:snow", layers="1"), False),
            ("torch", block_state("minecraft:torch"), False),
        ):
            with self.subTest(name):
                around = [*self.walled("EAST"), (self.EAST, neighbor)]
                found = unmoved([(self.AT, CHAIN)], *around)

                self.assertEqual({} if held else {self.AT: ["east"]}, found)

    def test_only_what_the_plan_wrote_and_still_holds_is_judged(self):
        planned = planned_contents([write(self.AT, AIR, SLAB)])

        self.assertEqual([], unmoved_fluid(capture(), planned, BLOCKS))
        self.assertEqual([], unmoved_fluid(capture((self.AT, SLAB)), {}, BLOCKS))


class CaptureTest(unittest.TestCase):
    def test_a_chunk_with_too_few_cells_is_refused(self):
        snapshot = flat_capture(0, 0, 1, 1)
        snapshot["chunks"][0]["runs"][-1] -= 1

        with self.assertRaisesRegex(ValueError, "incomplete"):
            Capture(snapshot)

    def test_a_chunk_the_server_could_not_read_is_refused(self):
        snapshot = flat_capture(0, 0, 1, 1)
        snapshot["chunks"][0]["status"] = "unloaded"

        with self.assertRaisesRegex(ValueError, "is unloaded"):
            Capture(snapshot)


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
