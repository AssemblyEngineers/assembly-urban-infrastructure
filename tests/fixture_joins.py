"""Two structures that meet on one road, on slants and a curve: each column at the joint is one's,
and both get built."""

import functools

from fixture_publication import private_site
from fixture_tunnels import FILLED, ROADS, Ground, differences

DECK = -29
# Each road: its corners, the radius at each inner one, the last station of its first structure, and
# (dx, dz, limit) for the columns on that structure's side of the joint, dx * x + dz * z <= limit.
LINES = {
    "axis": (((4, 24), (59, 24)), (), 27, (1, 0, 31)),
    "slant8": (((4, 24), (60, 31)), (), 31, (1, 0, 32)),
    "shallow": (((4, 24), (59, 32)), (), 28, (1, 0, 28)),
    "slant2": (((8, 10), (54, 33)), (), 34, (2, 1, 83)),
    "bend": (((6, 36), (30, 36), (30, 6)), (14,), 26, (0, -1, -31)),
}
TYPES = {"bridge": "  type = std_bents\n", "tunnel": "  type = std_covered\n", "wall": ""}
NAMES = ("first", "second")
# What the plan finds where no structure carries part of the road.
GAP = (("AE4173", "road"),)


def road(line):
    corners, radii, _, _ = LINES[line]
    points = ", ".join(f"[{x}, {DECK}, {z}]" for x, z in corners)
    bend = f"  radius = {list(radii)}\n" if radii else ""
    return (f"road road {{\n  line = [{points}]\n{bend}  width = 5\n  fill = 0\n"
            '  kit = "kits/road.aekit"\n}\n')


def structure(line, kinds, which, gap=0):
    """The design of the first or the second structure. A gap leaves that many stations beside the
    joint to neither."""
    kind, split = kinds.split("-")[which], LINES[line][2]
    stretch = f"  to = {split - gap}\n" if which == 0 else f"  from = {split + 1 + gap}\n"
    return f"{kind} {NAMES[which]} {{\n  carries = road\n{TYPES[kind]}{stretch}}}\n"


def site_of(runtime, site, line, kinds):
    """A road on level ground where a tunnel carries it, and over lower ground elsewhere."""
    dx, dz, limit = LINES[line][3]
    pair = kinds.split("-")

    def top(x, z):
        return DECK - 1 if pair[dx * x + dz * z > limit] == "tunnel" else DECK - 9

    ground = Ground(runtime, site, lambda land: land.ground(top), uses=ROADS)
    ground.write(road(line), "road.ae")
    return ground


def settle(ground, expected=()):
    """Solve and build what is pending, and leave nothing for a second plan."""
    ground.accept()
    ground.build(expected, FILLED, receipts=True)
    ground.accept()
    left = ground.plan(expected, FILLED)
    assert not left, sorted(left.items())[:8]


def whole(line, kinds, runtime, target, gaps=(0, 0)):
    """The world with both structures solved and built together."""
    with private_site(target) as site:
        ground = site_of(runtime, site, line, kinds)
        for which in (0, 1):
            ground.write(structure(line, kinds, which, gaps[which]), NAMES[which] + ".ae")
        settle(ground, GAP if any(gaps) else ())
        return ground.now()


def both_at_once(line, kinds, runtime, target):
    whole(line, kinds, runtime, target)
    print("built at once:", line, kinds)


def planned(ground, expected):
    """Solve, and put what the plan would build into the world without applying it, since a road
    that nothing carries somewhere blocks an apply."""
    ground.accept()
    ground.build(expected, FILLED)
    return ground.now()


def one_after_the_other(line, kinds, runtime, target):
    """The first is built on a road that ends at the joint. Then the road goes on and the second
    comes, and both have their columns."""
    corners, radii, split, boundary = LINES[line]
    (x, z), (far_x, far_z) = corners
    along = split / max(abs(far_x - x), abs(far_z - z))
    end = (x + round((far_x - x) * along), z + round((far_z - z) * along))
    with private_site(target) as site:
        LINES[line] = ((corners[0], end), radii, split, boundary)
        ground = site_of(runtime, site, line, kinds)
        ground.write(structure(line, kinds, 0), NAMES[0] + ".ae")
        settle(ground, (("AE4091", NAMES[0]),))
        LINES[line] = (corners, radii, split, boundary)
        ground.write(road(line), "road.ae")
        ground.write(structure(line, kinds, 1), NAMES[1] + ".ae")
        settle(ground)
    print("built one after the other:", line, kinds)


def moved_away(line, kinds, moved, runtime, target):
    """Where one leaves the joint, the other takes its columns back."""
    gaps = (8, 0) if moved == 0 else (0, 8)
    expected = (*GAP, ("AE4091", NAMES[0]), ("AE4091", NAMES[1]))
    with private_site(target) as site:
        ground = site_of(runtime, site, line, kinds)
        for which in (0, 1):
            ground.write(structure(line, kinds, which), NAMES[which] + ".ae")
        settle(ground)
        ground.write(structure(line, kinds, moved, 8), NAMES[moved] + ".ae")
        now = planned(ground, expected)
    with private_site(target) as site:
        ground = site_of(runtime, site, line, kinds)
        for which in (0, 1):
            ground.write(structure(line, kinds, which, gaps[which]), NAMES[which] + ".ae")
        fresh = planned(ground, expected)
    assert now == fresh, differences(now, fresh)[:8]
    print("moved away:", line, kinds, NAMES[moved])


def taken_out(line, kinds, runtime, target):
    """A structure cannot take over blocks that another has built, so on a slant a joint is moved
    by taking both out first."""
    expected = (*GAP, ("AE4091", NAMES[0]), ("AE4091", NAMES[1]))
    with private_site(target) as site:
        ground = site_of(runtime, site, line, kinds)
        for which in (0, 1):
            ground.write(structure(line, kinds, which), NAMES[which] + ".ae")
        settle(ground)
        for which in (0, 1):
            design = structure(line, kinds, which).replace("\n}\n", "\n  remove = yes\n}\n")
            ground.write(design, NAMES[which] + ".ae")
        planned(ground, expected)
        for which in (0, 1):
            ground.write(structure(line, kinds, which, 8 * which), NAMES[which] + ".ae")
        now = planned(ground, expected)
    with private_site(target) as site:
        ground = site_of(runtime, site, line, kinds)
        for which in (0, 1):
            ground.write(structure(line, kinds, which, 8 * which), NAMES[which] + ".ae")
        fresh = planned(ground, expected)
    assert now == fresh, differences(now, fresh)[:8]
    print("taken out and built again:", line, kinds)


JOIN_CHECKS = (
    *(functools.partial(both_at_once, "shallow", kinds)
      for kinds in ("tunnel-bridge", "bridge-tunnel", "tunnel-tunnel", "bridge-bridge")),
    functools.partial(both_at_once, "bend", "tunnel-bridge"),
    functools.partial(both_at_once, "bend", "bridge-tunnel"),
    functools.partial(both_at_once, "slant8", "tunnel-wall"),
    functools.partial(both_at_once, "slant8", "wall-bridge"),
    functools.partial(both_at_once, "slant2", "tunnel-wall"),
    functools.partial(one_after_the_other, "axis", "tunnel-tunnel"),
    functools.partial(moved_away, "axis", "tunnel-bridge", 0),
    functools.partial(moved_away, "axis", "tunnel-bridge", 1),
    functools.partial(taken_out, "slant8", "tunnel-bridge"),
)
