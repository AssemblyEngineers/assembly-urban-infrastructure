"""Compare captures cell for cell, keeping what a plan writes apart from what changed without it.

The comparisons cover every cell of a capture, not only the box a case's plan must stay in.
"""

from collections import Counter
import json

from fixture_capture import AIR, MIN_Y, PLANE, canonical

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

COMPASS = ("north", "east", "south", "west")
# Placing one of these queues its fluid tick, so the wait itself shows where it goes.
SELF_TICKING = frozenset({"minecraft:water", "minecraft:lava"})

# The sides a fluid can leave a cell by, and the face the neighbor on that side turns toward it.
SIDES = {
    "down": ((0, -1, 0), "up"),
    "north": ((0, 0, -1), "south"),
    "east": ((1, 0, 0), "west"),
    "south": ((0, 0, 1), "north"),
    "west": ((-1, 0, 0), "east"),
}
# The properties the game changes when a block next to it appears or goes, by the block id's ending.
CONNECTIONS = {
    "_fence": set(COMPASS),
    "_pane": set(COMPASS),
    "_wall": {*COMPASS, "up"},
    "_stairs": {"shape"},
    "_fence_gate": {"in_wall"},
    "minecraft:iron_bars": set(COMPASS),
    "minecraft:redstone_wire": set(COMPASS),
    "minecraft:tripwire": set(COMPASS),
}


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


def shaped_faces(state):
    """The sides on which a slab or a stair holds its water in.

    No other waterlogged block, and no water plant, is taken to hold anything in.
    """
    block, properties = state["block"], state["properties"]
    if block.endswith("_slab"):
        halves = {"bottom": {"down"}, "top": {"up"}, "double": {"down", "up", *COMPASS}}
        return halves.get(properties.get("type"), set())
    if block.endswith("_stairs"):
        faces = {"down" if properties.get("half") == "bottom" else "up"}
        facing = COMPASS.index(properties["facing"])
        turns = {"straight": (0,), "inner_left": (0, -1), "inner_right": (0, 1)}
        faces.update(COMPASS[(facing + turn) % 4] for turn in turns.get(properties["shape"], ()))
        return faces
    return set()


def full_face(blocks, state, side):
    """Whether the registry's blocks give the state a full face on that side.

    Snow never counts: water washes it away, even at eight layers.
    """
    if state["block"] == "minecraft:snow":
        return False
    traits = blocks.get(state["block"], {}).get("traits", {})
    return any(
        side in one["faces"]
        and all(state["properties"].get(name) == value for name, value in one["when"].items())
        for one in traits.get("sturdy", ())
    )


def _water_sides(after, position):
    """How many of the four horizontal sides of a cell hold water."""
    x, y, z = position
    contents = [
        after.content((x + dx, y + dy, z + dz))
        for (dx, dy, dz), _ in (SIDES[side] for side in COMPASS)
    ]
    return sum(
        holds_fluid(content) and json.loads(content)["block"] != "minecraft:lava"
        for content in contents
    )


def _would_enter(blocks, after, position, face):
    """Whether water would change the neighbor at `position`, which turns `face` toward it.

    Flowing water cannot enter a block that can be waterlogged, but the game forms a source between
    two sources, and that does enter one beside them. Anything the registry does not give a full
    face is taken to let water in.
    """
    neighbor = after.state(position)
    if holds_fluid(after.content(position)):
        return neighbor["block"] == "minecraft:lava"
    if full_face(blocks, neighbor, face):
        return False
    if "waterlogged" not in neighbor["properties"]:
        return True
    return face in COMPASS and _water_sides(after, position) >= 2


def unmoved_fluid(after, planned, blocks):
    """The water the plan wrote that has a side open and has not flowed out of it.

    This judges waterlogged blocks and water plants. The game schedules no tick for a waterlogged
    block the plan writes, so it stays dry around until a neighbor changes, however long the wait
    is. A water or lava block ticks when it is placed, so an open side of one shows as unplanned
    fluid after the wait. `blocks` is the `blocks` table of the registry.
    """
    found = []
    for position, content in sorted(planned.items()):
        if not (holds_fluid(content) and holds_fluid(after.content(position))):
            continue
        state = after.state(position)
        if state["block"] in SELF_TICKING:
            continue
        held = shaped_faces(state)
        x, y, z = position
        open_sides = [
            side
            for side, ((dx, dy, dz), face) in SIDES.items()
            if side not in held
            and y + dy >= MIN_Y
            and _would_enter(blocks, after, (x + dx, y + dy, z + dz), face)
        ]
        if open_sides:
            found.append({"at": list(position), "holds": state, "open": open_sides})
    return found


def _connection_only(old, new):
    if old["block"] != new["block"]:
        return False
    allowed = next(
        (names for ending, names in CONNECTIONS.items() if old["block"].endswith(ending)), set()
    )
    changed = {
        name
        for name in old["properties"].keys() | new["properties"].keys()
        if old["properties"].get(name) != new["properties"].get(name)
    }
    return bool(changed) and changed <= allowed


def connection_updates(before, after, planned):
    """The blocks beside a planned cell that changed only how they connect, by position."""
    found = {}
    for position, old, new in differences(before, after):
        x, y, z = position
        offsets = ((0, 1, 0), *(offset for offset, _ in SIDES.values()))
        if (
            position not in planned
            and _connection_only(old, new)
            and any((x + dx, y + dy, z + dz) in planned for dx, dy, dz in offsets)
        ):
            found[position] = {"at": list(position), "before": old, "after": new}
    return found


def _touched(before, after, planned):
    """Each position the plan writes or the captures differ at, by y, then z, then x."""
    changed = {position for position, _, _ in differences(before, after)}
    return sorted(changed | planned.keys(), key=lambda position: position[::-1])


def _record(position, before, after, expected):
    return {
        "at": list(position),
        "before": json.loads(before),
        "after": json.loads(after),
        "expected": json.loads(expected),
    }


def _fluid_cells(capture):
    return sum(
        count
        for cells in capture.chunks.values()
        for content, count in Counter(cells).items()
        if holds_fluid(content)
    )


def water_diff(before, after, planned, connected=()):
    """The water and lava changes of the captures, in two lists.

    `planned` holds the cells the plan writes into or out of water or lava. `unplanned` holds every
    cell that does not hold what it should, which is the plan's content where the plan writes and
    the earlier content everywhere else. A planned cell can be in both, as a cell the plan cleared
    is when water then flows into it. A cell in `connected` only changed how it connects.
    """
    result = {
        "planned": [],
        "unplanned": [],
        "fluid_cells_before": _fluid_cells(before),
        "fluid_cells_after": _fluid_cells(after),
    }
    for position in _touched(before, after, planned):
        old, new = before.content(position), after.content(position)
        expected = planned.get(position, old)
        if expected != old and (holds_fluid(old) or holds_fluid(expected)):
            result["planned"].append(_record(position, old, new, expected))
        if position in connected:
            continue
        if new != expected and any(map(holds_fluid, (old, new, expected))):
            result["unplanned"].append(_record(position, old, new, expected))
    return result


def water_moves(water):
    """From the lists of a water diff, the cells that held water or lava before and hold none
    after, and those that hold it only after, each sorted."""
    lost, gained = set(), set()
    for one in water["planned"] + water["unplanned"]:
        before = holds_fluid(canonical(one["before"]))
        if before != holds_fluid(canonical(one["after"])):
            (lost if before else gained).add(tuple(one["at"]))
    return sorted(map(list, lost)), sorted(map(list, gained))


def other_changes(before, after, planned, connected=()):
    """The unplanned changes among cells that hold no water or lava."""
    changes = []
    for position in _touched(before, after, planned):
        old, new = before.content(position), after.content(position)
        expected = planned.get(position, old)
        if (
            position not in connected
            and new != expected
            and not any(map(holds_fluid, (old, new, expected)))
        ):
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
