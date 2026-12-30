"""Portals of tunnels whose line is at a slant: a square face up to a slant of 3 in 8, a frame of
even width beyond it, and what a mouth gets where there is no room, where the line bends and what
may stand before a square face."""

import math
import re

from fixture_capture import AIR
from fixture_joins import DECK, GAP, LINES, NAMES, road, site_of, structure
from fixture_publication import private_site
from fixture_take_out import REMOVE
from fixture_tunnels import FILLED, FORMED, ROADS, Ground, differences, tunnel

SQUARE = "gets a square face."
EVEN = "gets a frame of even width."
IN_THE_BOX = "gets a frame of even width, since a square face would reach into a protected box."
BESIDE = ("keeps the front that follows the stations, since a frame of even width would reach into "
          "another tunnel.")
JOINED = "gets a frame of even width, since a square face would reach into bridge second."

# Bored tunnels through two ridges: the line of each, whether it has a collar, and what its near and
# its far mouth get.
BORED = {
    # 1 in 8.
    "gentle": (((6, -56, 10), (54, -56, 16)), False, (IN_THE_BOX, SQUARE)),
    # 1 in 3.
    "third": (((6, -56, 34), (54, -56, 50)), True, (SQUARE, SQUARE)),
    # 19 in 48.
    "steeper": (((6, -56, 66), (54, -56, 85)), False, (EVEN, EVEN)),
    # Exactly 3 in 8.
    "limit": (((70, -56, 66), (118, -56, 84)), False, (SQUARE, SQUARE)),
    # 45 degrees.
    "diagonal": (((70, -56, 10), (112, -56, 52)), False, (EVEN, EVEN)),
}
# One column at the end of the square face that the near mouth of gentle would have. The frame of
# even width stands further in there.
BOX = "protection yard {\n  box = { min = [21, -50, 6] max = [21, -50, 6] }\n}\n"


def ridges(land):
    """Two ridges along z with cliffs for faces, over ground at the floor of the lines."""
    top = lambda x, z: -30 if 20 <= x <= 43 or 82 <= x <= 99 else -56
    land.ground(top, lambda x, z: top(x, z) - 3)


def bored(name, *members):
    path, collar, _ = BORED[name]
    before = FORMED.replace("FORM", "collar") if collar else ""
    members = (("type = formed",) if collar else ()) + members
    return before + tunnel(path, *members).replace("tunnel tube", "tunnel " + name)


def told(summary):
    """What a summary says of the mouths on a slant."""
    return tuple(re.findall(r"The (near|far) mouth is on a slant and (.*?\.)", summary))


def top_courses(ground, cells, name):
    """The columns of the highest course of a tunnel's near and far portal. Only a portal is that
    high."""
    own = [at for at, (_, to) in cells.items() if ground.owners.get(at) == name and to != AIR]
    top = max(y for _, y, _ in own)
    middle = (min(x for x, _, _ in own) + max(x for x, _, _ in own)) / 2
    return tuple({(x, z) for x, y, z in own if y == top and (x > middle) == far}
                 for far in (False, True))


def shaped(columns, line, square, case):
    """A square face is flat along x. A frame of even width steps through the plane square to the
    line. Either reaches as far to one side of the line as to the other."""
    (x, _, z), (far_x, _, far_z) = line
    run, length = (far_x - x, far_z - z), math.hypot(far_x - x, far_z - z)
    aside = [((cz - z) * run[0] - (cx - x) * run[1]) / length for cx, cz in columns]
    assert abs(max(aside) + min(aside)) <= 1.5, (case, "sides", min(aside), max(aside))
    flat = len({cx for cx, _ in columns}) == 1
    assert flat == square, (case, "face", sorted(columns))
    ahead = [((cx - x) * run[0] + (cz - z) * run[1]) / length for cx, cz in columns]
    assert square or max(ahead) - min(ahead) <= 2, (case, "plane", sorted(columns))


def slanted_mouths(runtime, target):
    """Tunnels on four slants, one of them with a collar and one with a protected box at a mouth,
    are built at once, solved again with no cell to plan, and taken out with the first ground
    back."""
    with private_site(target) as site:
        ground = Ground(runtime, site, ridges, chunks=(8, 6))
        (site / "protection.ae").write_text(BOX)
        for name in BORED:
            ground.write(bored(name), name + ".ae")
        summaries = ground.accept()
        for name, (_, _, mouths) in BORED.items():
            expected = tuple(zip(("near", "far"), mouths))
            assert told(summaries[name]) == expected, (name, summaries[name])
        cells = ground.build(receipts=True)
        for name, (path, _, mouths) in BORED.items():
            courses = top_courses(ground, cells, name)
            for side, columns, shape in zip(("near", "far"), courses, mouths):
                shaped(columns, path, shape == SQUARE, (name, side))
            # A collar stands clear of its ridge, where a headwall stands in it.
            clear = tuple(all(not 20 <= x <= 43 and not 82 <= x <= 99 for x, _ in columns)
                          for columns in courses)
            assert clear == (BORED[name][1],) * 2, (name, "collar", courses)
        ground.accept()
        left = ground.plan(notices=FILLED)
        assert not left, sorted(left.items())[:8]
        for name in BORED:
            ground.write(bored(name, REMOVE), name + ".ae")
        ground.accept()
        ground.build(notices=FILLED, receipts=True)
        now = ground.now()
        assert now == ground.start, differences(ground.start, now)[:8]
    print("portals on a slant: built, unchanged and taken out")


def covered_mouths_beside_another(runtime, target):
    """Two covered tunnels of a road on a slant of 1 in 2, two stations apart. The outer mouths get
    a frame of even width. No frame stands between the two."""
    (x, z), (far_x, far_z) = LINES["slant2"][0]
    path = ((x, DECK, z), (far_x, DECK, far_z))
    with private_site(target) as site:
        ground = Ground(runtime, site, lambda land: land.ground(lambda *_: DECK - 1), uses=ROADS)
        ground.write(road("slant2"), "road.ae")
        ground.accept()
        ground.build(receipts=True)
        ground.start = ground.now()
        designs = [structure("slant2", "tunnel-tunnel", which, 1) for which in (0, 1)]
        for design, name in zip(designs, NAMES):
            ground.write(design, name + ".ae")
        summaries = ground.accept()
        for name, mouths in zip(NAMES, ((EVEN, BESIDE), (BESIDE, EVEN))):
            assert told(summaries[name]) == tuple(zip(("near", "far"), mouths)), summaries[name]
        cells = ground.build(GAP, FILLED, receipts=True)
        for far, name in enumerate(NAMES[:2]):
            columns = top_courses(ground, cells, name)[far]
            shaped(columns, path, False, (name, "outer"))
        ground.accept()
        left = ground.plan(GAP, FILLED)
        assert not left, sorted(left.items())[:8]
        for design, name in zip(designs, NAMES):
            ground.write(design.replace("\n}\n", f"\n  {REMOVE}\n}}\n"), name + ".ae")
        ground.accept()
        ground.build(GAP, FILLED, receipts=True)
        now = ground.now()
        assert now == ground.start, differences(ground.start, now)[:8]
    print("covered mouths beside another tunnel: built, unchanged and taken out")


def a_slanted_mouth_at_a_joint(runtime, target):
    """A square face would stand across the bridge that goes on from the far mouth of a tunnel on a
    slant of 1 in 8, so that mouth gets a frame of even width. Both are built with JOIN_CHECKS."""
    with private_site(target) as site:
        ground = site_of(runtime, site, "slant8", "tunnel-truss")
        for which in (0, 1):
            ground.write(structure("slant8", "tunnel-truss", which), NAMES[which] + ".ae")
        summary = ground.accept()[NAMES[0]]
        assert told(summary) == (("near", SQUARE), ("far", JOINED)), summary
    print("a slanted mouth at a joint: even frame beside the bridge")


def a_square_face_where_the_line_bends(runtime, target):
    """The line bends through the far mouth, where the slant is slight, so that the mouth gets a
    square face."""
    path = ((6, -56, 26), (39, -56, 24), (51, -56, 28))
    with private_site(target) as site:
        ground = Ground(runtime, site, ridges, chunks=(8, 4))
        ground.write(tunnel(path, radius=(6,)), "tunnel.ae")
        summary = ground.accept()["tube"]
        assert told(summary) == (("near", SQUARE), ("far", SQUARE)), summary
        cells = ground.build(receipts=True)
        _, far = top_courses(ground, cells, "tube")
        assert len({x for x, _ in far}) == 1, sorted(far)
        ground.accept()
        left = ground.plan(notices=FILLED)
        assert not left, sorted(left.items())[:8]
    print("a square face where the line bends")


def ridge_along_x(land):
    """A ridge that rises 1 in 2 along x, 20 blocks over the floor of the lines."""
    top = lambda x, z: -56 + max(0, min(20, (x - 14) // 2, (100 - x) // 2))
    land.ground(top, lambda x, z: top(x, z) - 3)


def nothing_of_the_tunnel_before_a_square_face(runtime, target):
    """Square faces of bored tunnels 7 wide in a ridge with an earthwork that fits them. No block of
    a tunnel stands ahead of its face above the road. On the slant of 16 in 96 no ground stays
    standing before one either. On other slants some still does."""
    for rise, ground_too in ((16, True), (31, False)):
        with private_site(target) as site:
            ground = Ground(runtime, site, ridge_along_x, chunks=(8, 5))
            ground.write(tunnel(((6, -56, 24), (102, -56, 24 + rise)), "type = std_bored", width=7),
                         "tunnel.ae")
            ground.write('earthwork grade {\n  areas = [{ box = { min = [0, -60, 0] '
                         'max = [127, -20, 79] } }]\n  fits = [tube]\n  cut_slope = 1\n'
                         '  fill_slope = 1\n}\n', "grade.ae")
            summary = ground.accept()["tube"]
            assert told(summary) == (("near", SQUARE), ("far", SQUARE)), summary
            cells = ground.build(receipts=True)
            own = [at for at, (_, to) in cells.items()
                   if ground.owners.get(at) == "tube" and to != AIR]
            for side, columns in zip((-1, 1), top_courses(ground, cells, "tube")):
                face = {x for x, _ in columns}
                assert len(face) == 1, (rise, sorted(columns))
                face = face.pop()
                ahead = [at for at in own if at[1] > -56 and 0 < side * (at[0] - face) <= 6]
                assert not ahead, (rise, "ahead of the face", sorted(ahead)[:8])
                if ground_too:
                    stays = [(x, y, z) for x, y, z in ground.start
                             if y > -56 and 0 < side * (x - face) <= 6
                             and min(z for _, z in columns) <= z <= max(z for _, z in columns)
                             and (x, y, z) not in cells]
                    assert not stays, (rise, "ground before the face", sorted(stays)[:8])
    print("nothing of the tunnel stands before a square face")


TUNNEL_SLANT_CHECKS = (
    slanted_mouths, covered_mouths_beside_another, a_slanted_mouth_at_a_joint,
    a_square_face_where_the_line_bends, nothing_of_the_tunnel_before_a_square_face)
