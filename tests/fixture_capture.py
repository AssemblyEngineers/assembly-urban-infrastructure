"""Create the synthetic four-chunk world the fixture plans against, and read what a plan changes."""

import json

from fixture_runtime import sha
from fixture_world import local, state

MIN_Y = -64
HEIGHT = 384
PLANE = 16 * 16
CHUNKS_X = 2
CHUNKS_Z = 2
GROUND_Y = -61
SOIL_DEPTH = 3
AIR = {"block": "minecraft:air", "properties": {}}


# The ground under the climbing road, by x, where it is not at GROUND_Y: a rise with a valley
# under the top of the road. It steps one block at a time, so an earthwork may hold it as it is.
RISE = {
    **{x: -60 for x in (*range(11, 17), 23, 27)},
    **{x: -59 for x in (*range(17, 23), 28)},
    **{x: -58 for x in range(29, 32)},
}


def chunk_runs(chunk_x):
    """The palette runs of one chunk, layer by layer from the lowest, each layer in z then x."""
    runs = []
    for y in range(MIN_Y, MIN_Y + HEIGHT):
        for index in range(PLANE):
            top = RISE.get(chunk_x * 16 + index % 16, GROUND_Y)
            block = 0 if y <= top - SOIL_DEPTH else 1 if y <= top else 2
            if runs and runs[-2] == block:
                runs[-1] += 1
            else:
                runs += [block, 1]
    return runs


def canonical(value):
    return json.dumps(value, separators=(",", ":"), sort_keys=True).encode()


def save_capture(directory, value):
    data = canonical(value)
    digest = sha(data)
    directory.mkdir(parents=True, exist_ok=True)
    (directory / (digest + ".json")).write_bytes(data)
    return digest


def family(sturdy):
    traits = {"block_entity": False}
    if sturdy:
        traits["sturdy"] = [{"faces": ["down", "up", "north", "south", "west", "east"], "when": {}}]
    return {
        "mod": "minecraft",
        "states": {"default": {}, "properties": {}},
        "traits": traits,
    }


def world(site):
    """Save flat ground with its topmost dirt at GROUND_Y but for the rise, over stone down to the
    lowest layer.

    Returns the registry and snapshot IDs. The same content always gets the same IDs.
    """
    families = {
        "minecraft:dirt": family(True),
        "minecraft:air": family(False),
        "minecraft:stone": family(True),
        "minecraft:gray_concrete": family(True),
        "minecraft:smooth_stone": family(True),
        "minecraft:bricks": family(True),
        "minecraft:oak_planks": family(True),
        "minecraft:stone_bricks": family(True),
    }
    registry = {"game": "1.20.1", "mods": {"minecraft": "1.20.1"}, "blocks": families}

    palette = [
        {"block": block, "properties": {}}
        for block in ("minecraft:stone", "minecraft:dirt", "minecraft:air")
    ]
    snapshot = {
        "dimension": "minecraft:overworld",
        "tick": 800,
        "min_y": MIN_Y,
        "height": HEIGHT,
        "box": {"cx": 0, "cz": 0, "count_x": CHUNKS_X, "count_z": CHUNKS_Z},
        "chunks": [
            {"chunk": [x, z], "status": "ok", "palette": palette, "runs": chunk_runs(x)}
            for z in range(CHUNKS_Z)
            for x in range(CHUNKS_X)
        ],
    }
    return (
        save_capture(state(site) / "registry", registry),
        save_capture(state(site) / "snapshots", snapshot),
    )


def planned_cells(plan):
    """Every cell record of the plan, in the order the plan's pages hold them."""
    return [
        named(cell)
        for page in sorted((plan / "cells").glob("*.json"))
        for cell in json.loads(page.read_bytes())
    ]


def named(cell):
    """A plan cell with its elements named as the designs name them, without the assembly."""
    for owner in (cell.get("owner"), *cell.get("co_owners", [])):
        if owner:
            owner["element"] = local(owner["element"])
    if "elements" in cell:
        cell["elements"] = [local(element) for element in cell["elements"]]
    return cell
