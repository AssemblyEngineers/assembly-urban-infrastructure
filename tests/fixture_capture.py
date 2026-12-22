"""Create the synthetic one-chunk world the fixture plans against, and read what a plan changes."""

import json

from fixture_runtime import sha

MIN_Y = -64
HEIGHT = 384
PLANE = 16 * 16
GROUND_Y = -61
SOIL_DEPTH = 3
AIR = {"block": "minecraft:air", "properties": {}}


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
    """Save flat ground with its topmost dirt at GROUND_Y, over bedrock down to the lowest layer.

    Returns the registry and snapshot IDs. The same content always gets the same IDs.
    """
    families = {
        "minecraft:bedrock": family(True),
        "minecraft:dirt": family(True),
        "minecraft:air": family(False),
        "minecraft:stone": family(True),
    }
    registry = {"game": "1.20.1", "mods": {"minecraft": "1.20.1"}, "blocks": families}

    layers = GROUND_Y - MIN_Y + 1
    chunk = {
        "chunk": [0, 0],
        "status": "ok",
        "palette": [
            {"block": block, "properties": {}}
            for block in ("minecraft:bedrock", "minecraft:dirt", "minecraft:air")
        ],
        "runs": [
            0,
            PLANE * (layers - SOIL_DEPTH),
            1,
            PLANE * SOIL_DEPTH,
            2,
            PLANE * (HEIGHT - layers),
        ],
    }
    snapshot = {
        "dimension": "minecraft:overworld",
        "tick": 800,
        "min_y": MIN_Y,
        "height": HEIGHT,
        "box": {"cx": 0, "cz": 0, "count_x": 1, "count_z": 1},
        "chunks": [chunk],
    }
    return (
        save_capture(site / ".ae/registry", registry),
        save_capture(site / ".ae/snapshots", snapshot),
    )


def planned_cells(plan):
    """Every cell record of the plan, in the order the plan's pages hold them."""
    return [
        cell
        for page in sorted((plan / "cells").glob("*.json"))
        for cell in json.loads(page.read_bytes())
    ]
