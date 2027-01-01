"""Two structures that meet on one road, on slants and a curve: each column at the joint is one's,
and both get built."""

import functools
import shutil

from fixture_publication import private_site
from fixture_tunnels import FILLED, ROADS, Ground, differences
from fixture_world import assembly

DECK = -29
# Each road: its corners, the radius at each inner one, the last station of its first structure, and
# (dx, dz, limit) for the columns on that structure's side of the joint, dx * x + dz * z <= limit.
LINES = {
    "axis": (((4, 24), (59, 24)), (), 27, (1, 0, 31)),
    "slant8": (((4, 24), (60, 31)), (), 31, (1, 0, 32)),
    "shallow": (((4, 24), (59, 32)), (), 28, (1, 0, 28)),
    "slant2": (((8, 10), (54, 33)), (), 34, (2, 1, 83)),
    "bend": (((6, 36), (30, 36), (30, 6)), (14,), 26, (0, -1, -31)),
    "uturn": (((4, 10), (60, 10), (60, 26), (4, 26)), (8, 8), 14, (1, 0, 18)),
    "hairpin": (((4, 10), (60, 10), (60, 28), (4, 28)), (8, 8), 30, (0, 1, 19)),
}
TYPES = {"bridge": "  type = std_bents\n", "tunnel": "  type = std_covered\n", "wall": "",
         "arch": "  type = std_arch\n", "truss": "  type = std_truss\n"}
# The bridges that are named by their type above.
BRIDGES = ("arch", "truss")
NAMES = ("first", "second", "third")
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
    written = "bridge" if kind in BRIDGES else kind
    return f"{written} {NAMES[which]} {{\n  carries = road\n{TYPES[kind]}{stretch}}}\n"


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


def end_to_end(kinds, splits, runtime, target, width=5, climb=0, mound=0, line="shallow"):
    """Structures one after the other on a slant, each but the last ending at a station of `splits`,
    built at once. `mound` raises the ground over the first joint of the shallow line to that many
    blocks above the deck. A road can't climb on a slant, so one that climbs a block in `climb`
    runs along x."""
    (x, z), (far_x, far_z) = LINES["axis" if climb else line][0]
    pair = kinds.split("-")

    def deck(station):
        return DECK + (station // climb if climb else 0)

    def top(column, _):
        station = max(0, min(far_x - x, column - x))
        if mound and abs(station - splits[0]) <= 8:
            return DECK + mound
        kind = pair[sum(station > split for split in splits)]
        return deck(station) - (1 if kind == "tunnel" else 9)

    with private_site(target) as site:
        ground = Ground(runtime, site, lambda land: land.ground(top), uses=ROADS)
        if width != 5:
            kit = assembly(site) / "data/kits/road.aekit"
            kit.write_text(f"{kit.read_text()}\nsection deck_{width} {{\n  bay = 1\n"
                           f'  at = [{width // 2}, 0]\n  rows = ["c{"d" * (width - 2)}c"]\n}}\n')
        ground.write(f"road road {{\n  line = [[{x}, {DECK}, {z}], [{far_x}, {deck(far_x - x)}, {far_z}]]\n"
                     f'  width = {width}\n  fill = 0\n  kit = "kits/road.aekit"\n}}\n', "road.ae")
        ends = (-1, *splits, far_x - x)
        for which, kind in enumerate(pair):
            stretch = "".join((f"  from = {ends[which] + 1}\n" if which else "",
                               f"  to = {ends[which + 1]}\n" if which < len(splits) else ""))
            ground.write(f"{kind} {NAMES[which]} {{\n  carries = road\n{TYPES[kind]}{stretch}}}\n",
                         NAMES[which] + ".ae")
        settle(ground)
        if mound:
            in_the_way = road_blocked(ground.now(), splits[0], (far_x - x, far_z - z))
            assert not in_the_way, in_the_way[:8]
    print("built end to end:", line, kinds, splits, f"width {width}, climb {climb}, mound {mound}")


def road_blocked(now, split, run):
    """The blocks that stand over the road of the shallow line, 8 stations to both sides of one."""
    (x, z), (dx, dz) = LINES["shallow"][0][0], run
    reach = 2 * (dx * dx + dz * dz) ** 0.5
    return sorted((px, y, pz) for px, y, pz in now
                  if abs(px - x - split) <= 8 and DECK + 2 <= y <= DECK + 6
                  and abs((px - x) * dz - (pz - z) * dx) <= reach)


def both_at_once(line, kinds, runtime, target):
    whole(line, kinds, runtime, target)
    print("built at once:", line, kinds)


def doubled_back(runtime, target):
    """A leg that comes back beside the joint is built as with its own structure alone, however far
    along the road it is."""
    worlds = []
    for built in ((0, 1), (1,)):
        with private_site(target) as site:
            ground = site_of(runtime, site, "hairpin", "bridge-bridge")
            for which in built:
                ground.write(structure("hairpin", "bridge-bridge", which), NAMES[which] + ".ae")
            now = planned(ground, GAP if built == (1,) else ())
        worlds.append({at: block for at, block in now.items() if at[2] >= 22})
    assert worlds[0] == worlds[1], differences(*worlds)[:8]
    print("built as alone beside the joint")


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


def one_taken_out(line, kinds, runtime, target):
    """The first is taken out. The second keeps off the columns that it held for as long as it is
    declared, and takes them in the plan after that."""
    hanging = (("AE4091", NAMES[1]),)
    with private_site(target) as site:
        ground = site_of(runtime, site, line, kinds)
        for which in (0, 1):
            ground.write(structure(line, kinds, which), NAMES[which] + ".ae")
        settle(ground)
        design = structure(line, kinds, 0).replace("\n}\n", "\n  remove = yes\n}\n")
        ground.write(design, NAMES[0] + ".ae")
        settle(ground, (("AE4091", NAMES[0]),))
        for saved in (assembly(site) / (NAMES[0] + ".ae"),
                      *(assembly(site) / "data/solved").glob(NAMES[0] + ".*")):
            saved.unlink()
        shutil.rmtree(assembly(site) / "data/stores/urban_infrastructure" / NAMES[0])
        settle(ground, hanging)
        now = ground.now()
    with private_site(target) as site:
        ground = site_of(runtime, site, line, kinds)
        ground.write(structure(line, kinds, 1), NAMES[1] + ".ae")
        settle(ground, hanging)
        alone = ground.now()
    assert now == alone, differences(now, alone)[:8]
    print("one of two taken out:", line, kinds)


def refused(line, kinds, runtime, target):
    """Where a bridge cannot stand at a joint, the reason names the other structure and what
    helps."""
    with private_site(target) as site:
        ground = site_of(runtime, site, line, kinds)
        for which in (0, 1):
            ground.write(structure(line, kinds, which), NAMES[which] + ".ae")
        try:
            ground.accept()
        except AssertionError as failure:
            for part in ("columns stand clear of the structure that it meets",
                         "The bridge first meets tunnel second between stations",
                         "Meet on a straight piece along x or z"):
                assert part in str(failure), str(failure)
        else:
            raise AssertionError("solved")
    print("refused:", line, kinds)


JOIN_CHECKS = (
    *(functools.partial(both_at_once, "shallow", kinds)
      for kinds in ("tunnel-bridge", "bridge-tunnel", "tunnel-tunnel", "bridge-bridge")),
    functools.partial(both_at_once, "bend", "tunnel-bridge"),
    functools.partial(both_at_once, "bend", "bridge-tunnel"),
    functools.partial(both_at_once, "slant8", "tunnel-wall"),
    functools.partial(both_at_once, "slant8", "wall-bridge"),
    functools.partial(both_at_once, "slant2", "tunnel-wall"),
    # A guide of an arch or a truss ends where the other's columns start.
    functools.partial(both_at_once, "slant8", "tunnel-truss"),
    functools.partial(both_at_once, "slant2", "arch-tunnel"),
    functools.partial(refused, "slant2", "truss-tunnel"),
    doubled_back,
    # The offsets at the tunnel's end stop where the far bend of the road can lay no more.
    functools.partial(both_at_once, "uturn", "tunnel-bridge"),
    functools.partial(one_after_the_other, "axis", "tunnel-tunnel"),
    functools.partial(moved_away, "axis", "tunnel-bridge", 0),
    functools.partial(moved_away, "axis", "tunnel-bridge", 1),
    functools.partial(taken_out, "slant8", "tunnel-bridge"),
    functools.partial(one_taken_out, "slant8", "tunnel-tunnel"),
    functools.partial(end_to_end, "tunnel-bridge", (28,), climb=6),
    functools.partial(end_to_end, "bridge-tunnel", (28,), climb=10),
    functools.partial(end_to_end, "tunnel-bridge", (28,), width=7),
    functools.partial(end_to_end, "bridge-tunnel", (28,), width=9),
    functools.partial(end_to_end, "tunnel-bridge-tunnel", (22, 30)),
    functools.partial(end_to_end, "bridge-tunnel-bridge", (22, 30)),
    functools.partial(end_to_end, "tunnel-tunnel", (28,), mound=7),
    # A slot of one tunnel has no place left beside the other.
    functools.partial(end_to_end, "tunnel-tunnel", (24,), width=9, line="slant2"),
)
