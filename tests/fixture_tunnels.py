"""The tunnel kind against the real runtime, and two tunnel types that the built-in ones cannot
write: a portal drawn from a kit section and lights along both walls.

The `tunnel` cases shape ground of their own, solve tunnels through it, write each plan into the
capture and look at the finished world with a check of their own, apart from the solver's. The test
tunnels of the two types are solved on a path of their own above flat ground, so their plan has no
finding only where the portals hold the tunnel up.
"""

import functools
import json
import math
import shutil

from fixture_acceptance import STRUCTURE_FILES, accept_solution
from fixture_ae import run, solve_stale
from fixture_bridge import TREE_STATES, tree
from fixture_capture import AIR, MIN_Y, canonical, family, planned_cells, save_capture
from fixture_kits import with_hand_built
from fixture_publication import private_site
from fixture_runtime import ROOT
from proof import terrain
import shipped_kits
import type_cases
from type_goldens import block_name, plan

# The line's height, its two ends along x and the z of each tunnel's line.
LINE = type_cases.BED + 3
FIRST, LAST = 8, 24
GABLED_Z, LIT_Z = 8, 28

# A stepped gable with three pinnacles and a hood, which is none of the three forms. It is 11 wide
# and 10 high, its floor row on the line, round a bore 5 wide and 5 high in one layer of lining. The
# hood reaches a block past the feet on each side.
GABLE = """
section gable {
  bay = 1
  at = [5, 9]
  rows = [
    ".k...k...k.",
    ".kk.kkk.kk.",
    "kkkkkkkkkkk",
    ".kk.....kk.",
    ".kk.....kk.",
    ".kk.....kk.",
    ".kk.....kk.",
    ".kk.....kk.",
    ".kk.....kk.",
    ".kk.....kk."
  ]
}
"""

DESIGN = f"""tunnel_type gable_mouth {{
  clear_width = 5
  clear_height = 5
  lining = [{{ part = lining }}]
  portal_section = gable
  portal_long = 2
}}

tunnel_type wall_lit {{
  clear_width = 5
  clear_height = 5
  lining = [{{ part = lining }}]
  guides = [{{ name = light side = both across = 1 up = 3 }}]
  sections = [{{ part = lamp_light follows = light every = 8 }}]
}}

test_tunnel gabled {{
  type = gable_mouth
  path = [[{FIRST}, {LINE}, {GABLED_Z}], [{LAST}, {LINE}, {GABLED_Z}]]
  kit = "kits/gabled.aekit"
}}

test_tunnel lit {{
  type = wall_lit
  path = [[{FIRST}, {LINE}, {LIT_Z}], [{LAST}, {LINE}, {LIT_Z}]]
}}
"""

SITE = f"""site urban_infrastructure_tunnels {{
  language = 1
  uses = [{", ".join(f'"{name}"' for name in type_cases.COMPONENTS)}]
  dimension = "minecraft:overworld"
  bounds = {{ min = [0, {type_cases.BED}, 0] max = [{LAST + 8}, {type_cases.TOP}, {LIT_Z + 8}] }}
}}
"""


def prepare(site):
    """Put the two tunnels and the kit with the gable in a site, and give the plan's inputs."""
    for design in site.glob("*.ae"):
        if design.is_file():
            design.unlink()
    shutil.rmtree(site / "data/solved", ignore_errors=True)
    (site / "site.ae").write_text(SITE)
    (site / "tunnels.ae").write_text(DESIGN)
    plain = (ROOT / "library/data/kits/plain_stone.aekit").read_text()
    kits = site / "data/kits"
    kits.mkdir(parents=True, exist_ok=True)
    (kits / "gabled.aekit").write_text(plain.replace("kit plain_stone {", "kit gabled {") + GABLE)
    registry = save_capture(site / ".ae/registry", type_cases.registry())
    snapshot = save_capture(site / ".ae/snapshots", type_cases.world())
    return ("--registry", registry, "--snapshot", snapshot)


def check_gable(cells):
    """The gable stands over the first and last two stations, is founded beside the lining, and its
    hood overhangs."""
    mouths = {FIRST, FIRST + 1, LAST - 1, LAST}
    for across in (-4, 0, 4):
        pinnacles = {x for x, y, z in cells if (y, z) == (LINE + 9, GABLED_Z + across)}
        assert pinnacles == mouths, (across, sorted(pinnacles))
    for x in mouths:
        for y in range(type_cases.BED + 1, LINE + 10):
            assert cells[x, y, GABLED_Z - 4] == "body minecraft:smooth_stone", (x, y)
    for across in (-5, 5):
        hood = {(x, y) for x, y, z in cells if z == GABLED_Z + across}
        assert hood == {(x, LINE + 7) for x in mouths}, (across, sorted(hood))
    middle = [y for x, y, z in cells if (x, z) == (16, GABLED_Z - 3)]
    assert sorted(middle) == list(range(LINE, LINE + 7)), sorted(middle)


def check_lights(cells):
    """A light is flush in each wall at every eighth station, and nowhere else."""
    for across in (-3, 3):
        lit = {
            x
            for (x, y, z), block in cells.items()
            if (y, z) == (LINE + 4, LIT_Z + across) and block == "body minecraft:glowstone"
        }
        assert lit == {FIRST, FIRST + 8, LAST}, (across, sorted(lit))
        assert cells[FIRST + 1, LINE + 4, LIT_Z + across] == "body minecraft:stone_bricks"


def verify_tunnel_types(runtime, target):
    """The two types load, their tunnels solve and the Engine plans both with no finding."""
    ae = runtime / "ae"
    with private_site(target) as site:
        inputs = prepare(site)
        results = solve_stale(ae, site, inputs)
        assert sorted(results) == ["gabled", "lit"], sorted(results)
        for name, result in results.items():
            assert result["outcome"] == "done" and result["refused"] is None, (name, result)
            accept_solution(site, result, name, "solved", "tunnels.ae")

        cells = {}
        for cell in planned_cells(plan(ae, site, inputs)):
            cells.setdefault(cell["owner"]["element"], {})[tuple(cell["at"])] = block_name(cell)
        check_gable(cells["gabled"])
        check_lights(cells["lit"])
    print("planned a drawn portal and lights along both walls")


# The blocks of the grounds below. Anything else in a plan's way was built.
NATURAL = {"minecraft:" + name for name in (
    "air", "bedrock", "brown_mushroom", "dirt", "grass_block", "gravel", "sand", "stone", "water",
    "oak_leaves", "oak_log")}
CLEAR = 7
USES = ("earthworks", "urban_infrastructure")
ROADS = (*USES, "roadfixture")


def block(name, **properties):
    return {"block": "minecraft:" + name, "properties": properties}


def registry(snapshot):
    listed = terrain.registry(snapshot)
    listed["blocks"] |= shipped_kits.registry()
    for name in ("gravel", "sand", "stone", "cobblestone", "oak_planks", "smooth_stone"):
        listed["blocks"].setdefault("minecraft:" + name, family(True))
    for name, states in TREE_STATES.items():
        listed["blocks"]["minecraft:" + name] = family(False) | {"states": states}
    level = {"default": {"level": "0"}, "properties": {"level": list(map(str, range(16)))}}
    for name in ("water", "lava"):
        listed["blocks"]["minecraft:" + name] = family(False) | {"states": level}
    mods = dict(listed["mods"])
    for one in listed["blocks"].values():
        mods.setdefault(one["mod"], "1.0")
    listed["mods"] = mods
    return json.loads(canonical(listed))


class Ground:
    """A site on ground shaped by `shape`, whose plans are written into the capture as they are
    built."""

    def __init__(self, runtime, site, shape, chunks=(4, 3), top=-10, uses=USES):
        self.ae, self.site = runtime / "ae", site
        for file in site.glob("*.ae"):
            if file.is_file():
                file.unlink()
        shutil.rmtree(site / "data/solved", ignore_errors=True)
        names = ", ".join(f'"{name}"' for name in uses)
        (site / "site.ae").write_text(
            "site tunnels_on_ground {\n  language = 1\n"
            f"  uses = [{names}]\n"
            '  dimension = "minecraft:overworld"\n'
            f"  bounds = {{ min = [0, {MIN_Y}, 0] "
            f"max = [{16 * chunks[0] - 1}, {top}, {16 * chunks[1] - 1}] }}\n"
            "}\n")
        land = terrain.Land(*chunks)
        shape(land)
        snapshot = land.snapshot()
        self.inputs = (
            "--registry", save_capture(site / ".ae/registry", registry(snapshot)),
            "--snapshot", save_capture(site / ".ae/snapshots", snapshot))
        self.start = self.now()

    def now(self):
        """Every block of the capture that is not air, by position."""
        path = self.site / ".ae/snapshots" / (self.inputs[3] + ".json")
        found = {}
        for chunk in json.loads(path.read_bytes())["chunks"]:
            runs, held, at = chunk["runs"], chunk["palette"], 0
            for value, length in zip(runs[::2], runs[1::2]):
                content = held[value]
                if content["block"] != "minecraft:air":
                    for index in range(at, at + length):
                        layer, rest = divmod(index, 256)
                        x = chunk["chunk"][0] * 16 + rest % 16
                        z = chunk["chunk"][1] * 16 + rest // 16
                        found[x, MIN_Y + layer, z] = content
                at += length
        return found

    def place(self, blocks):
        """Put blocks into the capture by hand, and take them for part of the ground."""
        self.inputs = with_hand_built(self.site, self.inputs, blocks)
        self.start = self.now()

    def write(self, design, name="tunnel.ae"):
        (self.site / name).write_text(design)

    def stops(self, design, *words, name="tunnel.ae"):
        """Solve the design, which has to stop for a reason that holds every one of `words`."""
        self.write(design, name)
        events = run(self.ae, self.site, "solve", "--stale", *self.inputs, expect=1)
        assert events[-1]["event"] == "refused", events[-1]
        (stop,) = events[-1]["result"]["report"]["stops"]
        for word in words:
            assert word in stop["reason"], (word, stop["reason"])
        return stop

    def accept(self):
        """Solve every pending element and take the results. Gives each summary."""
        results = solve_stale(self.ae, self.site, self.inputs)
        for name, result in results.items():
            assert result["outcome"] == "done" and result["refused"] is None, (name, result)
            if name == "road":
                accept_solution(self.site, result, name, ("formation", "solved"), "road.ae")
            else:
                accept_solution(self.site, result, name, STRUCTURE_FILES, "tunnel.ae")
        return {name: result["report"]["summary"] for name, result in results.items()}

    def plan(self, expected=()):
        """The finished event of a plan and its cells. A notice that it writes nothing is no
        finding, and neither is one of the expected codes and elements."""
        event = run(self.ae, self.site, "plan", *self.inputs)[-1]
        findings = [
            one for one in event["findings"]
            if one["code"] != "AE5007" and (one["code"], one.get("name")) not in expected]
        assert event["event"] == "finished" and findings == [], event
        cells = planned_cells(self.site / event["path"])
        self.owners = {
            tuple(cell["at"]): cell["owner"]["element"] for cell in cells if cell["owner"]}
        return {tuple(cell["at"]): (cell["from"], cell.get("to", AIR)) for cell in cells}

    def build(self, expected=()):
        cells = self.plan(expected)
        standing = self.now()
        for at, (before, _) in cells.items():
            assert standing.get(at, AIR)["block"] == before["block"], (at, before, standing.get(at))
        self.inputs = with_hand_built(
            self.site, self.inputs, {at: to for at, (_, to) in cells.items()})
        return cells


def differences(one, other):
    return sorted(
        (at, one.get(at, AIR)["block"], other.get(at, AIR)["block"])
        for at in set(one) | set(other)
        if one.get(at, AIR) != other.get(at, AIR))


def centerline(corners, radii=()):
    """Points half a block apart or closer along a line, its corners rounded to their radius."""
    ends = [(corner, corner) for corner in corners]
    arcs = {}
    for i in range(1, len(corners) - 1):
        radius = radii[i - 1] if radii else 0
        if not radius:
            continue
        a, b, c = corners[i - 1], corners[i], corners[i + 1]
        u, v = ([end[0] - b[0], end[2] - b[2]] for end in (a, c))
        back, ahead = math.hypot(*u), math.hypot(*v)
        u, v = [u[0] / back, u[1] / back], [v[0] / ahead, v[1] / ahead]
        angle = math.acos(max(-1, min(1, u[0] * v[0] + u[1] * v[1])))
        along = radius / math.tan(angle / 2)
        into = (b[0] + u[0] * along, b[1] + (a[1] - b[1]) * along / back, b[2] + u[1] * along)
        out = (b[0] + v[0] * along, b[1] + (c[1] - b[1]) * along / ahead, b[2] + v[1] * along)
        half = [u[0] + v[0], u[1] + v[1]]
        far = radius / math.sin(angle / 2) / math.hypot(*half)
        ends[i] = (into, out)
        arcs[i] = ((b[0] + half[0] * far, b[2] + half[1] * far), radius)

    points = []
    for i in range(len(corners) - 1):
        first, last = ends[i][1], ends[i + 1][0]
        steps = int(max(abs(last[0] - first[0]), abs(last[2] - first[2]), 1) * 2)
        points += [
            tuple(first[k] + (last[k] - first[k]) * step / steps for k in range(3))
            for step in range(steps + 1)]
        if i + 1 in arcs:
            (middle, radius), (into, out) = arcs[i + 1], ends[i + 1]
            start = math.atan2(into[2] - middle[1], into[0] - middle[0])
            turn = math.atan2(out[2] - middle[1], out[0] - middle[0]) - start
            turn = (turn + math.pi) % (2 * math.pi) - math.pi
            steps = int(abs(turn) * radius * 2) + 1
            points += [
                (middle[0] + radius * math.cos(start + turn * step / steps),
                 into[1] + (out[1] - into[1]) * step / steps,
                 middle[1] + radius * math.sin(start + turn * step / steps))
                for step in range(steps + 1)]
    return points


def look(ground, points, width, level):
    """A check of its own of the finished world along a line: the clear space is empty and seven
    high at every point of the line, the air inside it leaves only at the two ends and meets no
    liquid, and only natural blocks of the ground were changed."""
    start, now = ground.start, ground.now()
    for at, before, _ in differences(start, now):
        assert before in NATURAL, ("changed what was built", at, before)

    def air(at):
        return now.get(at, AIR)["block"] == "minecraft:air"

    inside = []
    for x, y, z in points:
        column, base = (round(x), round(z)), round(y) + 1
        # On a climb the floor may be a block off the height of the point.
        floors = [base] if level else [base, base + 1, base - 1]
        clear = [b for b in floors if all(air((column[0], b + up, column[1])) for up in range(CLEAR))]
        assert clear, ("not clear", column, base)
        inside.append((column[0], clear[0], column[1]))

    reach = width // 2 + 2
    near = {
        (round(x) + dx, round(z) + dz)
        for x, _, z in points
        for dx in range(-reach, reach + 1)
        for dz in range(-reach, reach + 1)}
    ends = [
        (points[0], points[min(6, len(points) - 1)]),
        (points[-1], points[max(0, len(points) - 7)])]

    def past_an_end(at):
        return any(
            (at[0] - end[0]) * (end[0] - into[0]) + (at[2] - end[2]) * (end[2] - into[2]) > 0.01
            and max(abs(at[0] - end[0]), abs(at[2] - end[2])) <= width + 2
            for end, into in ends)

    seen, todo = set(inside), list(inside)
    while todo:
        x, y, z = todo.pop()
        for step in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
            at = (x + step[0], y + step[1], z + step[2])
            if at in seen or past_an_end(at):
                continue
            there = now.get(at, AIR)["block"]
            assert there not in ("minecraft:water", "minecraft:lava"), ("liquid gets in", at)
            if there == "minecraft:air":
                assert (at[0], at[2]) in near, ("the lining leaks", at)
                seen.add(at)
                todo.append(at)


def rock(land):
    land.ground(lambda x, z: -30, lambda x, z: -33)


def cave(land):
    rock(land)
    land.fill((20, 36), (-60, -46), (10, 38), AIR)
    land.fill((20, 36), (-61, -61), (10, 38), block("dirt"))


def flooded(land):
    rock(land)
    land.fill((14, 22), (-60, -50), (30, 46), block("water", level="0"))


def flooded_bend(land):
    rock(land)
    land.fill((24, 33), (-60, -50), (6, 16), block("water", level="0"))


def tunnel(path, *members, radius=(), width=5):
    points = ", ".join(f"[{x}, {y}, {z}]" for x, y, z in path)
    lines = [f"path = [{points}]", f"clear_width = {width}", *members]
    if radius:
        lines.append(f"radius = [{', '.join(map(str, radius))}]")
    return "tunnel tube {\n" + "".join(f"  {line}\n" for line in lines) + "}\n"


# Each line, its radii, the ground it goes through and where it moves to. Together they are
# straight, on a slant, curved, climbing, and climbing around a curve.
LINES = {
    "straight": (((4, -56, 24), (59, -56, 24)), (), cave, ((4, -56, 33), (59, -56, 33))),
    "slant": (((4, -56, 12), (59, -56, 34)), (), rock, ((4, -56, 16), (59, -56, 38))),
    # A wide clear space on a slant ends in a stair of cells at each mouth.
    "wide_slant": (((14, -56, 8), (47, -56, 32)), (), rock, ((14, -56, 12), (47, -56, 36)), 7),
    "curve": (((6, -56, 36), (30, -56, 36), (30, -56, 8)), (10,), flooded,
              ((10, -56, 40), (34, -56, 40), (34, -56, 12))),
    "bend": (((6, -56, 10), (26, -56, 10), (50, -56, 34)), (14,), flooded_bend,
             ((6, -56, 14), (26, -56, 14), (50, -56, 38))),
    "climb": (((4, -58, 12), (59, -50, 34)), (), cave, ((4, -58, 16), (59, -50, 38))),
    "climbing_curve": (
        ((4, -58, 40), (18, -56, 40), (30, -56, 40), (30, -56, 30), (30, -53, 6)), (0, 8, 0), rock,
        ((8, -58, 44), (22, -56, 44), (34, -56, 44), (34, -56, 34), (34, -53, 10))),
}


# Roads of which a tunnel bores a stretch: the corners, the radius and the stretch's two ends.
PARTS = {
    "on a slant": (((2, -56, 8), (61, -56, 38)), None, 8, 40),
    "into a curve": (((4, -56, 40), (34, -56, 40), (34, -56, 4)), 14, 4, 34),
}


def a_bored_line(shape, runtime, target):
    """A tunnel is solved, built, solved again with the same answer and no cell to plan, moved,
    which puts its old ground back, and moved back."""
    path, radius, land, moved, *wide = LINES[shape]
    width = wide[0] if wide else 5
    level = len({y for _, y, _ in path}) == 1
    with private_site(target) as site:
        ground = Ground(runtime, site, land)
        design = tunnel(path, radius=radius, width=width)
        ground.write(design)
        first = ground.accept()
        ground.build()
        built = ground.now()
        look(ground, centerline(path, radius), width, level)

        assert ground.accept() == first
        assert ground.plan() == {}

        ground.write(tunnel(moved, radius=radius, width=width))
        ground.accept()
        ground.build()
        with private_site(target) as other:
            alone = Ground(runtime, other, land)
            alone.write(tunnel(moved, radius=radius, width=width))
            alone.accept()
            alone.build()
            assert differences(alone.now(), ground.now()) == [], "the old ground is back"

        ground.write(design)
        ground.accept()
        ground.build()
        assert differences(built, ground.now()) == []

        if shape == "straight":
            # Deleting an element leaves its blocks, and its solved files leave with it.
            (site / "tunnel.ae").unlink()
            for file in (site / "data/solved").glob("tube.*"):
                file.unlink()
            assert ground.plan() == {}
    print(f"bored a {shape} tunnel, moved it and moved it back")


def check_ridge_lining(ground, width):
    """The roof is two layers from end to end, a rib stands about every 6 blocks and a light is set
    into the roof about every 8, and the ridge over the roof is as it was."""
    x0, x1 = terrain.RIDGE_FACES
    now, half = ground.now(), width // 2
    for x in range(x0, x1 + 1):
        for z in range(terrain.RIDGE_Z - half, terrain.RIDGE_Z + half + 1):
            for y in (CLEAR + 1, CLEAR + 2):
                assert ground.owners.get((x, y, z)) == "tube", ("roof", x, y, z)

    def stations(y, z, name):
        return [x for x in range(x0, x1 + 1)
                if now.get((x, y, z), AIR)["block"] == "minecraft:" + name]

    for found, bays in (
            (stations(3, terrain.RIDGE_Z + half + 1, "polished_andesite"), {5, 6}),
            (stations(CLEAR + 1, terrain.RIDGE_Z, "glowstone"), {8, 9})):
        assert found[:1] == [x0] and found[-1:] == [x1], found
        assert {b - a for a, b in zip(found, found[1:])} == bays, found
    above = [at for at, _, _ in differences(ground.start, now) if at[1] > CLEAR + 2]
    assert above == [], ("changed the ridge over the roof", above[:4])


def the_ridge(line, runtime, target):
    """A tunnel of about 173 blocks through the ridge, its cave lined across and nothing filled. It
    takes a clear space from the kit's bore section where it has a path of its own, and from the
    layers of the type where it carries a road. Under the pond it stops."""
    carried = line == "carried road"
    ridge = terrain.TERRAINS["ridge"]
    x0, x1 = terrain.RIDGE_FACES
    road = lambda z: (
        f"road road {{\n  line = [[{terrain.RIDGE_LINE[0]}, 0, {z}], "
        f"[{terrain.RIDGE_LINE[1]}, 0, {z}]]\n  width = 5\n  kit = \"kits/road.aekit\"\n}}\n")
    if carried:
        design = lambda z: f"tunnel tube {{\n  carries = road\n  from = {x0 - 8}\n  to = {x1 - 8}\n}}\n"
        width = 5
    else:
        design = lambda z: tunnel(((x0, 0, z), (x1, 0, z)), "section = bore", width=9)
        width = 9
    with private_site(target) as site:
        ground = Ground(runtime, site, ridge.shape, ridge.chunks, ridge.top,
                        uses=ROADS if carried else USES)
        if carried:
            ground.write(road(terrain.THIN_Z), "road.ae")
        ground.stops(design(terrain.THIN_Z), "has 1 block of ground over its lining", "needs 2",
                     "minecraft:water")

        if carried:
            ground.write(road(terrain.RIDGE_Z), "road.ae")
        ground.write(design(terrain.RIDGE_Z))
        summaries = ground.accept()
        assert f"{x1 - x0 + 1} blocks long. The least cover is 3 blocks" in summaries["tube"], \
            summaries["tube"]
        cells = ground.build()
        if carried:
            deck = {ground.owners.get((x, y, z)) for x, y, z in cells
                    if y == 0 and abs(z - terrain.RIDGE_Z) <= width // 2 and x0 <= x <= x1}
            assert deck == {"road"}, ("the tunnel leaves the deck to its road", deck)
        points = [(x, 0, terrain.RIDGE_Z) for x in range(x0, x1 + 1)]
        look(ground, points, width, True)
        check_ridge_lining(ground, width)
        now = ground.now()
        cx, _, cz = terrain.CAVE_CENTER
        assert (cx, -4, cz) not in now, "the cave below the tube stays open"
        assert now[cx, -1, cz]["block"] != "minecraft:air", "the tube is closed under"
        for x in range(cx - 7, cx + 8):
            for up in range(1, CLEAR + 1):
                assert (x, up, cz + width // 2 + 1) in now, ("the cave is lined across", x, up)
        ground.accept()
        assert ground.plan() == {}
    print("bored the ridge" + (" for the road it carries" if carried else " on a path of its own"))


def what_a_bore_meets(runtime, target):
    """A road over the tunnel, named or not, one that runs through it, and the clear spaces that
    the types and the kit give."""
    crossing = (
        'road road {\n  line = [[30, -30, 2], [30, -30, 45]]\n  width = 5\n'
        '  kit = "kits/road.aekit"\n}\n')
    path = ((4, -56, 24), (59, -56, 24))
    with private_site(target) as site:
        ground = Ground(runtime, site, rock, uses=ROADS)
        ground.write(crossing, "road.ae")
        ground.accept()
        ground.build()
        ground.start = ground.now()
        ground.write(tunnel(path))
        ground.accept()
        ground.write(tunnel(path, "crosses = [road]"))
        ground.accept()
        ground.build()
        look(ground, centerline(path), 5, True)
        # A change of the crossed road asks for the tunnel to be solved again.
        ground.write(crossing.replace("width = 5", "width = 7"), "road.ae")
        refused = run(ground.ae, ground.site, "plan", *ground.inputs, expect=1)[-1]
        assert "tube" in {one["name"] for one in refused["findings"] if one["code"] == "AE3005"}, \
            refused["findings"]

        low = (
            'road road {\n  line = [[30, -54, 24], [40, -54, 24]]\n  width = 3\n'
            '  kit = "kits/road.aekit"\n}\n')
        with private_site(target) as other:
            through = Ground(runtime, other, rock, uses=ROADS)
            through.write(low, "road.ae")
            through.accept()
            through.stops(tunnel(path, "crosses = [road]"), "would not pass under road",
                          "lets a tunnel pass under an element, not through it")

        with private_site(target) as other:
            bare = Ground(runtime, other, rock)
            bare.stops(tunnel(path, "section = nothing"), "has no section nothing")
            bare.write(tunnel(
                path, 'kit = "urban_infrastructure:kits/modern_concrete.aekit"',
                "section = bore", width=9))
            bare.accept()
            bare.build()
            look(bare, centerline(path), 9, True)
            now = bare.now()
            # The bore section is 9 wide and 7 high inside, with its floor a row under them.
            assert all((x, y, z) not in now
                       for x in range(4, 60) for y in range(-55, -48) for z in range(20, 29))
    print("crossed a road, and took a clear space from the kit's section")


def trees_and_gravel(runtime, target):
    """A tree in a cave the tunnel runs through is felled whole, one whose crown reaches out past a
    mouth too, and the ground comes back but for the trees when the tunnel moves. Gravel over the
    bore rests on its lining. Snow and plants on ground that stays are left alone."""
    path, moved = ((4, -56, 24), (59, -56, 24)), ((4, -56, 36), (59, -56, 36))

    def land(shaped):
        rock(shaped)
        shaped.fill((20, 36), (-60, -36), (20, 28), AIR)
        shaped.fill((20, 36), (-61, -61), (20, 28), block("dirt"))
        shaped.fill((8, 12), (-46, -43), (22, 26), block("gravel"))
        # A hollow at the near mouth, for a small tree whose crown reaches out past the end.
        shaped.fill((1, 6), (-55, -50), (20, 28), AIR)
        shaped.fill((1, 6), (-56, -56), (20, 28), block("dirt"))
        # Snow on the surface, on the floor of the cave under the bore and before the near mouth.
        snow = block("snow", layers="1")
        shaped.fill((0, 63), (-29, -29), (0, 47), snow)
        shaped.fill((20, 36), (-60, -60), (20, 21), snow)
        shaped.fill((1, 3), (-55, -55), (22, 26), snow)
        shaped.fill((20, 36), (-60, -60), (27, 28), block("brown_mushroom"))
        # A mushroom in a hollow of the rock that the bore takes.
        shaped.fill((44, 44), (-55, -55), (24, 24), block("brown_mushroom"))

    def loose(world):
        return {
            at: one["block"] for at, one in world.items()
            if one["block"] in ("minecraft:snow", "minecraft:brown_mushroom")}

    states = {
        "oak_log": {"axis": "y"},
        "oak_leaves": {"distance": "1", "persistent": "false", "waterlogged": "false"}}
    with private_site(target) as site:
        ground = Ground(runtime, site, land)
        trees = tree(28, 24, -61, 18) | tree(5, 24, -56, 3)
        ground.place({at: block(name, **states[name]) for at, name in trees.items()})
        ground.write(tunnel(path))
        assert "Trees felled: 2." in ground.accept()["tube"]
        ground.build()
        built = ground.now()
        look(ground, centerline(path), 5, True)
        cleared = {(44, -55, 24): "minecraft:brown_mushroom"}
        assert loose(built) | cleared == loose(ground.start)
        assert not any(one["block"].startswith("minecraft:oak_") for one in built.values())
        gravel = {(x, y, z) for x in range(8, 13) for y in range(-46, -42) for z in range(22, 27)}
        assert all(built[at]["block"] == "minecraft:gravel" for at in gravel), "it rests"
        assert ground.accept() and ground.plan() == {}
        # A second build and a third solve change nothing either, though the trees it felled are
        # gone by then. Nothing is stale, so the solve names the tunnel.
        assert ground.build() == {}
        by_name = ("tube", "--component", "urban_infrastructure", "--solver", "tunnel")
        third = run(ground.ae, ground.site, "solve", *by_name, *ground.inputs)[-1]["result"]
        accept_solution(ground.site, third, "tube", STRUCTURE_FILES, "tunnel.ae")
        assert ground.plan() == {}

        ground.write(tunnel(moved))
        ground.accept()
        ground.build()
        assert loose(ground.now()) == loose(ground.start)
        left = {before for at, before, _ in differences(ground.start, ground.now()) if at[2] < 30}
        assert left == {"minecraft:oak_leaves", "minecraft:oak_log"}, left
        ground.write(tunnel(path))
        ground.accept()
        ground.build()
        assert differences(built, ground.now()) == []
    print("felled the trees in a bore and left gravel resting on a lining")


def part_of_a_road(line, runtime, target):
    """A tunnel for a stretch of a road whose ends lie on a slanted leg or in a curve is solved,
    built and solved again with no cell to plan."""
    points, radius, first, last = PARTS[line]
    corners = ", ".join(f"[{x}, {y}, {z}]" for x, y, z in points)
    road = (
        f"road road {{\n  line = [{corners}]\n  width = 5\n  kit = \"kits/road.aekit\"\n"
        + (f"  radius = [{radius}]\n" if radius else "")
        + "}\n")
    # The road runs through rock, and nothing carries it beyond the stretch.
    beyond = (("AE4173", "road"),)
    with private_site(target) as site:
        ground = Ground(runtime, site, rock, uses=ROADS)
        ground.write(road, "road.ae")
        ground.write(f"tunnel tube {{\n  carries = road\n  from = {first}\n  to = {last}\n}}\n")
        summaries = ground.accept()
        assert f"{last - first + 1} blocks long" in summaries["tube"], summaries["tube"]
        ground.build(beyond)
        ground.accept()
        assert ground.plan(beyond) == {}
    print(f"bored a stretch of a road {line}")


def what_the_game_makes(runtime, target):
    """Blocks that the game makes and hardly anybody builds with are bored as rock is, planned with
    no finding, and come back when the tunnel moves."""
    path, moved = ((4, -56, 24), (59, -56, 24)), ((4, -56, 40), (59, -56, 40))
    made = (
        "ice", "packed_ice", "snow_block", "moss_block", "dripstone_block", "amethyst_block",
        "budding_amethyst", "calcite", "smooth_basalt", "sculk", "raw_iron_block",
        "raw_copper_block", "infested_stone", "cobweb", "magma_block", "red_mushroom_block",
        "mushroom_stem")

    def land(shaped):
        rock(shaped)
        for index, name in enumerate(made):
            x = 6 + 3 * index
            states = {"mushroom_stem": True, "red_mushroom_block": True}
            faces = {side: "true" for side in ("down", "east", "north", "south", "up", "west")}
            content = block(name, **faces) if name in states else block(name)
            # Up to the top of the lining: a cobweb over it would be no cover.
            shaped.fill((x, x), (-58, -47), (20, 28), content)

    with private_site(target) as site:
        ground = Ground(runtime, site, land)
        ground.write(tunnel(path))
        ground.accept()
        ground.build()
        now = ground.now()
        assert not any((x, y, z) in now
                       for x in range(4, 60) for y in range(-55, -48) for z in range(22, 27))
        ground.write(tunnel(moved))
        ground.accept()
        ground.build()
        old = [at for at, _, _ in differences(ground.start, ground.now()) if at[2] < 32]
        assert old == [], old[:4]
    print("bored what the game makes and gave it back")


def over_itself(runtime, target):
    """A line that climbs round and passes over itself is solved and built, and both bores are
    clear at the crossing."""
    path = ((4, -56, 8), (100, -56, 8), (100, -56, 50), (20, -44, 50), (20, -44, 2))
    with private_site(target) as site:
        ground = Ground(runtime, site, rock, chunks=(7, 4))
        ground.write(tunnel(path))
        ground.accept()
        ground.build()
        now = ground.now()
        for x in range(18, 23):
            for z in range(6, 11):
                for floor in (-55, -43):
                    assert not any((x, floor + up, z) in now for up in range(CLEAR)), (x, floor, z)
                assert (x, -44, z) in now and (x, -48, z) in now, ("between the bores", x, z)
        ground.accept()
        assert ground.plan() == {}
    print("passed a tunnel over itself")


TUNNEL_CHECKS = (
    *(functools.partial(a_bored_line, shape) for shape in LINES),
    functools.partial(the_ridge, "own path"),
    functools.partial(the_ridge, "carried road"),
    *(functools.partial(part_of_a_road, line) for line in PARTS),
    what_a_bore_meets,
    trees_and_gravel,
    what_the_game_makes,
    over_itself,
)
