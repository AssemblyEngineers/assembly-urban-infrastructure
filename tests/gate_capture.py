"""Engine snapshot captures: decode the ones the sandbox answers, and declare synthetic ones.

A capture is the JSON of a sync protocol snapshot. A gate case's starting world is one too, so the
world the harness writes and the world it reads back are compared in the same form.
"""

import json

from fixture_capture import AIR, GROUND_Y, HEIGHT, MIN_Y, PLANE, SOIL_DEPTH, canonical

DIMENSION = "minecraft:overworld"


def block_state(block, **properties):
    return {"block": block, "properties": properties}


BEDROCK = block_state("minecraft:bedrock")
DIRT = block_state("minecraft:dirt")
GRASS = block_state("minecraft:grass_block", snowy="false")
STONE = block_state("minecraft:stone")
SAND = block_state("minecraft:sand")
SOURCE = block_state("minecraft:water", level="0")


def box_positions(box):
    """Every cell of an inclusive `((x, y, z), (x, y, z))` box, by y, then z, then x."""
    (min_x, min_y, min_z), (max_x, max_y, max_z) = box
    for y in range(min_y, max_y + 1):
        for z in range(min_z, max_z + 1):
            for x in range(min_x, max_x + 1):
                yield x, y, z


def cell_index(x, y, z):
    """The place of a cell in its chunk's cells: y from the bottom, then z, then x."""
    return (y - MIN_Y) * PLANE + (z % 16) * 16 + x % 16


def expand(palette, runs):
    """The values a chunk's run pairs stand for, in order."""
    values = []
    for index, count in zip(runs[::2], runs[1::2], strict=True):
        values.extend([palette[index]] * count)
    return values


def compress(values):
    """A palette in the order the values first appear, and the run pairs that cover them."""
    places, runs = {}, []
    for value in values:
        place = places.setdefault(value, len(places))
        if runs and runs[-2] == place:
            runs[-1] += 1
        else:
            runs.extend([place, 1])
    return list(places), runs


def with_blocks(snapshot, placed):
    """The snapshot with the contents of `placed` at their positions."""
    chunks = []
    for chunk in snapshot["chunks"]:
        cells = expand([canonical(content) for content in chunk["palette"]], chunk["runs"])
        for (x, y, z), content in placed.items():
            if [x // 16, z // 16] == list(chunk["chunk"]):
                cells[cell_index(x, y, z)] = canonical(content)
        palette, runs = compress(cells)
        chunks.append({**chunk, "palette": [json.loads(one) for one in palette], "runs": runs})
    return {**snapshot, "chunks": chunks}


class Capture:
    """The cells of one snapshot, each held as the canonical bytes of its content."""

    def __init__(self, snapshot):
        if (snapshot["dimension"], snapshot["min_y"], snapshot["height"]) != (
            DIMENSION,
            MIN_Y,
            HEIGHT,
        ):
            raise ValueError("A gate capture must be a full-height overworld snapshot")
        self.chunks = {}
        for chunk in snapshot["chunks"]:
            if chunk["status"] != "ok":
                raise ValueError(f"Chunk {chunk['chunk']} of the capture is {chunk['status']}")
            palette = [canonical(content) for content in chunk["palette"]]
            cells = expand(palette, chunk["runs"])
            if len(cells) != PLANE * HEIGHT:
                raise ValueError(f"Chunk {chunk['chunk']} of the capture is incomplete")
            self.chunks[tuple(chunk["chunk"])] = cells

    def content(self, position):
        x, y, z = position
        return self.chunks[x // 16, z // 16][cell_index(x, y, z)]

    def state(self, position):
        return json.loads(self.content(position))

    def cell_count(self):
        return sum(map(len, self.chunks.values()))


def flat_capture(cx, cz, count_x, count_z, fills=()):
    """Flat dirt on bedrock with its top at GROUND_Y, then each `(box, content)` fill in order."""
    ground = [BEDROCK] * (GROUND_Y - MIN_Y + 1 - SOIL_DEPTH) + [DIRT] * SOIL_DEPTH
    layers = ground + [AIR] * (HEIGHT - len(ground))
    column = [canonical(content) for content in layers for _ in range(PLANE)]
    chunks = {
        (x, z): list(column) for z in range(cz, cz + count_z) for x in range(cx, cx + count_x)
    }

    for box, content in fills:
        for x, y, z in box_positions(box):
            chunks[x // 16, z // 16][cell_index(x, y, z)] = canonical(content)

    encoded = []
    for (x, z), cells in chunks.items():
        palette, runs = compress(cells)
        encoded.append({
            "chunk": [x, z],
            "status": "ok",
            "palette": [json.loads(content) for content in palette],
            "runs": runs,
        })
    return {
        "dimension": DIMENSION,
        "tick": 0,
        "min_y": MIN_Y,
        "height": HEIGHT,
        "box": {"cx": cx, "cz": cz, "count_x": count_x, "count_z": count_z},
        "chunks": encoded,
    }
