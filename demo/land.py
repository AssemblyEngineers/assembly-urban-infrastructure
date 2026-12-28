"""The ground of the demo world: one plot for each stop, side by side."""

from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "tests"))

import everything  # noqa: E402
from proof.terrain import Land, block_state, plain  # noqa: E402

CHUNKS = (17, 34)
BASE = 7
RIVER = (166, 233)
STREAM = (190, 205)
LAKE = (166, 221)
# The x of the two mouths, and the corner x and z of the terrace. The terrace ends one block behind
# the line of its wall: a wall whose front stands in rock stops at that rock and leaves it bare.
TUNNEL = (28, 112)
TERRACE = (219, 319)
# The first and last x of the level top of the two ridges in the last row, whose sides rise 2 blocks
# in 5, and the z between which they have their full height.
RIDGES = ((56, 76), (192, 212))
RIDGES_Z = (366, 449)
RIDGE_UP = 20
# How deep the sand and the gravel of the second ridge go.
SOFT = 6
SIDES = ("east", "north", "south", "west")
FENCE = block_state("minecraft:oak_fence", waterlogged="false", **dict.fromkeys(SIDES, "false"))


def ramp(value, low, high):
    """0 at `low` and below, 1 at `high` and above, straight between."""
    return min(1.0, max(0.0, (value - low) / (high - low)))


def ridge(value, low, high, slope):
    """1 between `low` and `high`, falling to 0 over `slope` blocks on both sides."""
    return min(ramp(value, low - slope, low), 1 - ramp(value, high, high + slope))


def surface(x, z):
    # The hillside of the straight climb: a hollow, then a slope up to the far end.
    along = -6 * ridge(x, 44, 60, 18) + 16 * ramp(x, 70, 126)
    height = along * ridge(z, 12, 34, 10) * (1 - ramp(x, 134, 144))
    # The hillside of the curved climb rises along its second leg.
    up = -4 * ridge(x, 40, 84, 14) * ridge(z, 62, 90, 8)
    up += 17 * ramp(z, 104, 146) * (1 - ramp(z, 156, 174)) * ridge(x, 86, 108, 18)
    height += up
    # The two banks of the gorge, the far one higher.
    side = ridge(z, 14, 34, 10)
    height += 8 * ridge(x, 146, 158, 4) * side + 14 * ridge(x, 242, 262, 8) * side
    height -= 7 * ridge(x, 176, 226, 16) * side
    # Banks that slope down to the river and the stream.
    height -= 6 * ridge(x, *RIVER, 12) * ridge(z, 58, 102, 4)
    height -= 6 * ridge(x, *STREAM, 7) * ridge(z, 106, 133, 4)
    height -= 3 * ridge(x, *LAKE, 6) * ridge(z, 138, 166, 5)
    # The hills that the S curve and the steep ramp end on.
    height += 31 * ramp(x, 130, 161) * (1 - ramp(x, 180, 215)) * ridge(z, 244, 271, 12)
    height += 25 * ramp(x, 238, 263) * ridge(z, 184, 200, 6)
    # The hill of the tunnel, with a steep face at each mouth.
    if TUNNEL[0] <= x <= TUNNEL[1]:
        height += (13 + 10 * ridge(x, 48, 92, 20)) * ridge(z, 300, 336, 8)
    # The terrace of the retaining wall, steep where the wall holds it.
    if x <= TERRACE[0] and z <= TERRACE[1]:
        height += (5 + 8 * ramp(x, 156, 212)) * ramp(x, 140, 148) * ramp(z, 290, 298)
    for low, high in RIDGES:
        height += RIDGE_UP * ridge(x, low, high, RIDGE_UP * 5 / 2) * ridge(z, *RIDGES_Z, 13)
    return BASE + round(height)


def soft(land):
    """Turn the soil of the second ridge into sand on its near side and gravel on its far one."""
    low, high = RIDGES[1]
    for z in range(353, 463):
        for x in range(low - 50, high + 51):
            top = surface(x, z)
            if top > BASE:
                content = plain("sand") if x < (low + high) / 2 else plain("gravel")
                land.column(x, z, top - SOFT + 1, top, content)


def shape(land):
    land.ground(surface)
    soft(land)
    # Things that somebody left on the way into the first mouth of the tunnel through steep faces.
    land.column(25, 306, BASE + 1, BASE + 1, FENCE)
    land.column(26, 310, BASE + 1, BASE + 1, plain("torch"))
    land.water(RIVER, (58, 102), 0, lambda x, _z: -2 - min(5, x - RIVER[0], RIVER[1] - x))
    land.water(STREAM, (106, 133), 0, lambda x, _z: -2)
    land.water(LAKE, (138, 166), 3, lambda _x, _z: 0)
    everything.ground(land)


def world():
    land = Land(*CHUNKS)
    shape(land)
    return land.snapshot()
