"""Compare captures cell for cell, keeping what a plan writes apart from what changed without it."""

import json

from fixture_capture import AIR, MIN_Y, PLANE, canonical
from gate_capture import box_positions

# Blocks that are water or lava, or hold water whatever their properties say.
FLUID_BLOCKS = frozenset({
    "minecraft:water",
    "minecraft:lava",
    "minecraft:bubble_column",
    "minecraft:seagrass",
    "minecraft:tall_seagrass",
    "minecraft:kelp",
    "minecraft:kelp_plant",
})


def holds_fluid(content):
    """Whether the cell holds water or lava: the fluid, a water plant or a waterlogged block."""
    state = json.loads(content)
    return state["block"] in FLUID_BLOCKS or state["properties"].get("waterlogged") == "true"


def planned_contents(cells):
    """What the plan writes, by position. A `confirm` cell writes nothing."""
    planned = {}
    for cell in cells:
        if cell["kind"] == "write":
            planned[tuple(cell["at"])] = canonical(cell["to"])
        elif cell["kind"] == "clear":
            planned[tuple(cell["at"])] = canonical(AIR)
        elif cell["kind"] != "confirm":
            raise ValueError(f"A plan with a {cell['kind']} cell cannot be applied")
    return planned


def _record(position, before, after, expected):
    return {
        "at": list(position),
        "before": json.loads(before),
        "after": json.loads(after),
        "expected": json.loads(expected),
    }


def water_diff(before, after, box, planned):
    """The water and lava changes of a box, in two lists.

    `planned` holds the cells the plan writes into or out of water or lava. `unplanned` holds every
    cell that does not hold what it should, which is the plan's content where the plan writes and
    the earlier content everywhere else. A planned cell can be in both, as a cell the plan cleared
    is when water then flows into it.
    """
    result = {"planned": [], "unplanned": [], "fluid_cells_before": 0, "fluid_cells_after": 0}
    fluid = {}

    def is_fluid(content):
        if content not in fluid:
            fluid[content] = holds_fluid(content)
        return fluid[content]

    for position in box_positions(box):
        old, new = before.content(position), after.content(position)
        expected = planned.get(position, old)
        result["fluid_cells_before"] += is_fluid(old)
        result["fluid_cells_after"] += is_fluid(new)

        if expected != old and (is_fluid(old) or is_fluid(expected)):
            result["planned"].append(_record(position, old, new, expected))
        if new != expected and (is_fluid(old) or is_fluid(new) or is_fluid(expected)):
            result["unplanned"].append(_record(position, old, new, expected))
    return result


def other_changes(before, after, box, planned):
    """The unplanned changes of a box among cells that hold no water or lava."""
    changes = []
    for position in box_positions(box):
        old, new = before.content(position), after.content(position)
        expected = planned.get(position, old)
        if new != expected and not any(map(holds_fluid, (old, new, expected))):
            changes.append(_record(position, old, new, expected))
    return changes


def differences(first, second):
    """Each cell that differs between captures of the same chunks, as `(position, old, new)`."""
    if first.chunks.keys() != second.chunks.keys():
        raise ValueError("The captures cover different chunks")
    changed = []
    for (cx, cz), cells in sorted(first.chunks.items()):
        others = second.chunks[cx, cz]
        if cells == others:
            continue
        for index, (old, new) in enumerate(zip(cells, others, strict=True)):
            if old != new:
                layer, place = divmod(index, PLANE)
                z, x = divmod(place, 16)
                position = (cx * 16 + x, MIN_Y + layer, cz * 16 + z)
                changed.append((position, json.loads(old), json.loads(new)))
    return changed
