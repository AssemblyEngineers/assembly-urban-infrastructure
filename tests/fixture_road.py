"""What the stand-in road in fixture/bay/road.ae must plan and publish, worked out by hand.

The road runs north along x = 3 from z = 13 at y -60, rounds the corner at (3, 3) with radius 4,
and runs east along z = 3. It climbs 3 blocks in the 18 cells from x = 8 to x = 26 and runs level
to x = 30. The deck is 3 wide. The ground's top is at y -61 but for the rise under the climb and
the valley past it (see fixture_capture).
"""

import struct

from fixture_capture import AIR

# The road's solved members, in the order a solve offers them.
ROAD_FILES = ("formation", "solved")

# The arc's legs end 4 cells from the corner, at z = 7 on the first leg and x = 7 on the second.
# Between them the planned columns lie in this square, all at the curve's height.
CURVE = [(x, z) for x in range(2, 7) for z in range(2, 7)]
CURVE_Y = -60

# Both ends and the curve at the heights the design writes, and the halves of the climb going up:
# 2.5 blocks of rise is reached 15 cells past x = 8, at x = 23.
NORTH_LEG = {z: -60 for z in range(7, 14)}
EAST_LEG = {
    **{x: -60 for x in range(7, 11)},
    **{x: -59 for x in range(11, 17)},
    **{x: -58 for x in range(17, 23)},
    **{x: -57 for x in range(23, 31)},
}

# A deck at -57 stands on ground at -60 or higher, with at most 2 empty cells below it. Only the
# floor of the valley, at -61, is too far down.
OFF_GROUND_X = range(24, 27)
CLEAR_ABOVE = 9


def part(block, role):
    state = {"block": "minecraft:" + block, "properties": {}}
    return state, {"element": "road", "role": "roadfixture:" + role}


SURFACE = part("gray_concrete", "deck")
EDGE = part("smooth_stone", "edge")


def straight_cells():
    """Every deck cell of the two straight legs, by its column: height, block and owner."""
    cells = {}
    for z, y in NORTH_LEG.items():
        for x, material in ((2, EDGE), (3, SURFACE), (4, EDGE)):
            cells[x, z] = (y, *material)
    for x, y in EAST_LEG.items():
        for z, material in ((2, EDGE), (3, SURFACE), (4, EDGE)):
            cells[x, z] = (y, *material)
    return cells


def check_deck(cells):
    """Every column of the deck has one cell, at the height and of the part the design says."""
    columns = {}
    for cell in cells:
        x, y, z = cell["at"]
        assert cell["kind"] == "write" and cell["from"] == AIR, cell
        assert (x, z) not in columns, f"Two deck cells in column {(x, z)}"
        columns[x, z] = (y, cell["to"], cell["owner"])

    expected = straight_cells()
    straight = {column: cell for column, cell in columns.items() if column not in CURVE}
    wrong = sorted(
        column for column in straight.keys() | expected if straight.get(column) != expected.get(column)
    )
    assert not wrong, {column: (straight.get(column), expected.get(column)) for column in wrong[:4]}

    curve = {column: cell for column, cell in columns.items() if column in CURVE}
    assert all(cell[0] == CURVE_Y for cell in curve.values()), curve
    # The corner is rounded: the deck cuts inside it and leaves the outside corner empty.
    assert (4, 4) in curve and (2, 2) not in curve, sorted(curve)

    for (x, z), (y, _, _) in columns.items():
        for beside in ((x + 1, z), (x, z + 1)):
            if beside in columns:
                assert abs(columns[beside][0] - y) <= 1, ((x, z), beside)
    return columns


def formation_rows(data):
    """The rows of an Earthworks formation: x, z, top y, clear cells above and faces. The file is
    of version 4 where it claims cleared cells, of version 3 where it claims others, with no opening,
    and of version 1 where it claims none."""
    assert data[:5] in (b"AEFM\1", b"AEFM\3", b"AEFM\4"), data[:5]
    (count,) = struct.unpack_from(">i", data, 5)
    end = 9 + 20 * count
    if data[4] == 1:
        assert len(data) == end, (count, len(data))
    else:
        assert data[end : end + 4] == bytes(4), data[end : end + 4]
    return [struct.unpack_from(">5i", data, 9 + 20 * index) for index in range(count)]


def check_formation(data, columns):
    """A column under the whole deck where the road stands on the ground, and none elsewhere."""
    expected = sorted(
        (x, z, y - 1, CLEAR_ABOVE, 0)
        for (x, z), (y, _, _) in columns.items()
        if x not in OFF_GROUND_X
    )
    rows = formation_rows(data)
    assert rows == expected, sorted(set(rows) ^ set(expected))
