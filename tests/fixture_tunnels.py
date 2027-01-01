"""The tunnel kind against the real runtime, and two tunnel types that the built-in ones cannot
write: a portal drawn from a kit section and lights along both walls.

The `tunnel` cases shape ground of their own, solve tunnels through it, write each plan into the
capture and look at the finished world with a check of their own, apart from the solver's. The test
tunnels of the two types are solved on a path of their own above flat ground, so their plan has no
finding only where the portals hold the tunnel up.
"""

import functools
import json
import re
import math
import shutil
from types import SimpleNamespace

from fixture_acceptance import STRUCTURE_FILES, accept_solution, solved_payload
from fixture_ae import run, solve_stale
import fixture_apply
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
        assert lit == {FIRST + 8}, (across, sorted(lit))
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
TALL_PLANTS = ("minecraft:tall_grass", "minecraft:large_fern")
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
    halves = {"default": {"half": "lower"}, "properties": {"half": ["lower", "upper"]}}
    for name in TALL_PLANTS:
        listed["blocks"][name] = family(False) | {"states": halves}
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
            design = "tunnel.ae" if name == "tube" else name + ".ae"
            if name == "road":
                accept_solution(self.site, result, name, ("formation", "solved"), design)
            elif name.startswith("grade"):
                accept_solution(self.site, result, name, "solved", design)
            else:
                accept_solution(self.site, result, name, STRUCTURE_FILES, design)
        return {name: result["report"]["summary"] for name, result in results.items()}

    def plan(self, expected=(), notices=("AE5007",)):
        """The finished event of a plan and its cells. A notice that it writes nothing is no
        finding, and neither is one of the expected codes and elements, or one of the codes in
        `notices`."""
        event = run(self.ae, self.site, "plan", *self.inputs)[-1]
        findings = [
            one for one in event["findings"]
            if one["code"] not in notices and (one["code"], one.get("name")) not in expected]
        assert event["event"] == "finished" and findings == [], event
        self.planned = event["plan_id"]
        cells = planned_cells(self.site / event["path"])
        self.owners = {
            tuple(cell["at"]): cell["owner"]["element"] for cell in cells if cell["owner"]}
        return {tuple(cell["at"]): (cell["from"], cell.get("to", AIR)) for cell in cells}

    def build(self, expected=(), notices=("AE5007",), receipts=False):
        """Plan and put the cells into the capture. With `receipts`, the plan is applied first,
        with `ae apply`, so that the site knows who built each block."""
        cells = self.plan(expected, notices)
        standing = self.now()
        for at, (before, _) in cells.items():
            assert standing.get(at, AIR)["block"] == before["block"], (at, before, standing.get(at))
        if receipts and cells:
            fixture_apply.apply(self, self.planned)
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

# Columns of those roads, as x and z, just past an end of the stretch, where a wall of the tunnel
# would stand across the road.
PAST = {"into a curve": ((31, 32), (32, 33))}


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
            (stations(3, terrain.RIDGE_Z + half + 1, "polished_andesite"), {6, 7}),
            (stations(CLEAR + 1, terrain.RIDGE_Z, "glowstone"), {8, 9})):
        assert x0 < found[0] and found[-1] < x1, found
        if 6 in bays:
            assert found[0] == x0 + 1 and found[-1] == x1 - 1, found
        assert {b - a for a, b in zip(found, found[1:])} == bays, found
    above = [at for at, _, _ in differences(ground.start, now) if at[1] > CLEAR + 2]
    assert {at[0] for at in above} == {x0, x1}, ("only the headwalls rise over the roof", above[:4])
    assert all(ground.owners.get(at) == "tube" for at in above), "the headwalls are the tunnel's"


def the_ridge(line, runtime, target):
    """A tunnel of about 173 blocks through the ridge, its cave lined across and nothing filled,
    with a portal at each face. It takes a clear space from the kit's bore section where it has a
    path of its own, whose line runs on to both sides and is built from the faces, and from the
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
        ends = terrain.RIDGE_LINE
        design = lambda z: tunnel(((ends[0], 0, z), (ends[1], 0, z)), "section = bore", width=9)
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
        assert "The near portal stands at station" in summaries["tube"], summaries["tube"]
        assert "The far portal stands at station" in summaries["tube"], summaries["tube"]
        cells = ground.build()
        if carried:
            deck = {ground.owners.get((x, y, z)) for x, y, z in cells
                    if y == 0 and abs(z - terrain.RIDGE_Z) <= width // 2 and x0 <= x <= x1}
            assert deck == {"road"}, ("the tunnel leaves the deck to its road", deck)
        points = [(x, 0, terrain.RIDGE_Z) for x in range(x0, x1 + 1)]
        look(ground, points, width, True)
        check_ridge_lining(ground, width)
        for mouth in (points[0], points[-1]):
            no_gap(ground, points, mouth, width, CLEAR)
        now = ground.now()
        cx, _, cz = terrain.CAVE_CENTER
        assert (cx, -4, cz) not in now, "the cave below the tube stays open"
        assert now[cx, -1, cz]["block"] != "minecraft:air", "the tube is closed under"
        for x in range(cx - 7, cx + 8):
            for up in range(1, CLEAR + 1):
                assert (x, up, cz + width // 2 + 1) in now, ("the cave is lined across", x, up)
        ground.accept()
        assert ground.plan() == {}
        if not carried:
            earthworks_at_the_faces(ground, design)
    print("bored the ridge" + (" for the road it carries" if carried else " on a path of its own"))


def earthworks_at_the_faces(ground, design):
    """An earthwork at each portal of the ridge tunnel fits it, with slopes that stand a cliff, and
    the three are solved again with no cell to plan, moved, moved back and deleted."""
    x0, x1 = terrain.RIDGE_FACES
    low, high, top = 0, 16 * 14 - 1, terrain.TERRAINS["ridge"].top
    for name, first, last in (("grade", low, x0 + 23), ("grade_far", x1 - 23, high)):
        ground.write(earthwork(name, (first, -62, 0), (last, top, 63), cut=32, fill=32), name + ".ae")
    ground.accept()
    ground.build(notices=FILLED)
    built = ground.now()
    ground.accept()
    assert ground.plan(notices=FILLED) == {}, "the same answer over what stands"

    ground.write(design(terrain.RIDGE_Z + 4))
    ground.accept()
    ground.build(notices=FILLED)
    ground.write(design(terrain.RIDGE_Z))
    ground.accept()
    ground.build(notices=FILLED)
    assert differences(built, ground.now()) == [], "moved back"

    for name in ("tube", "grade", "grade_far"):
        (ground.site / ("tunnel.ae" if name == "tube" else name + ".ae")).unlink()
        for file in (ground.site / "data/solved").glob(name + ".*"):
            file.unlink()
    assert ground.plan(notices=FILLED) == {}


def no_gap(ground, points, at, width, height):
    """A check of its own of the finished world around the portal at a point of the line: no air
    lies under a block but in the clear space, so no slot or pocket is left between the cutting,
    the portal and the lining."""
    now = ground.now()
    reach = width // 2 + 8
    for x in range(round(at[0]) - 8, round(at[0]) + 9):
        for z in range(round(at[2]) - reach, round(at[2]) + reach + 1):
            near = min(points, key=lambda point: math.hypot(point[0] - x, point[2] - z))
            over = math.hypot(near[0] - x, near[2] - z)
            floor = round(near[1])
            covered = False
            for y in range(floor + 40, floor - 4, -1):
                if now.get((x, y, z), AIR)["block"] != "minecraft:air":
                    covered = True
                elif covered:
                    inside = over <= width / 2 + 1 and floor <= y <= floor + height + 1
                    assert inside, ("a gap at the portal", (x, y, z))


def no_slot(ground, points):
    """A check of its own that no strip is cut away behind a portal, open to the sky, as could
    happen at the stairs of a slanted mouth. The lines here run mostly along x."""
    now = ground.now()
    top = {}
    for x, y, z in now:
        top[x, z] = max(y, top.get((x, z), y))
    middle = (points[0][0] + points[-1][0]) / 2
    for (x, y, z), owner in ground.owners.items():
        behind = (x + (1 if x < middle else -1), y, z)
        cut = ground.start.get(behind, AIR) != AIR and behind not in now
        assert owner != "tube" or not cut or top.get((behind[0], z), -64) > y, ("a slot", behind)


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
    built and solved again with no cell to plan, and leaves the road past its ends alone."""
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
        now = ground.now()
        for x, z in PAST.get(line, ()):
            over = {now.get((x, y, z), AIR)["block"] for y in range(-55, -48)}
            assert over == {"minecraft:stone"}, ((x, z), over)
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


# Covered tunnels. The flat ground of these has its grass at y = -30, its soil below it and its rock
# from -33 down. A line at y is clear from y + 1 to y + 7, with its roof at y + 8 and y + 9, and so
# needs ground up to y + 11.
SURFACE = -30
GROUND = {"minecraft:" + name for name in ("dirt", "grass_block", "gravel", "sand", "stone")}


def flat(land):
    land.ground(lambda x, z: SURFACE, lambda x, z: -33)


def hollow(land):
    """Flat ground with a dip of a block over the middle of the line."""
    land.ground(lambda x, z: SURFACE - (1 if 24 <= x <= 39 else 0), lambda x, z: -34)


def earthwork(name="grade", low=(0, -62, 0), high=(63, -12, 47), fits=("tube",), cut=1, fill=1):
    return (
        f"earthwork {name} {{\n"
        f"  areas = [{{ box = {{ min = {list(low)} max = {list(high)} }} }}]\n"
        f"  cut_slope = {cut}\n  fill_slope = {fill}\n  replant = none\n"
        f"  fits = [{', '.join(fits)}]\n}}\n")


def surface_of(world, x, z):
    """The highest natural block of a column."""
    return max(y for y in range(MIN_Y, 0) if world.get((x, y, z), AIR)["block"] in GROUND)


def covered_ground(ground, points, width, roof_over_line=9):
    """Every column over the clear space has its ground back: two natural blocks or more over the
    roof, none below where it started, and nothing but ground between the roof and the surface."""
    start, now = ground.start, ground.now()
    for x, y, z in points:
        column = (round(x), round(z))
        top = surface_of(now, *column)
        assert top >= surface_of(start, *column), ("the surface is restored", column, top)
        roof = round(y) + roof_over_line
        for over in (roof + 1, roof + 2):
            assert now.get((column[0], over, column[1]), AIR)["block"] in GROUND, (column, over)


# Once a fill is built, a plan that would put it again says that it leaves those cells.
FILLED = ("AE5007", "AE5008")


# Each covered line, its radii and where it moves to, straight, on a slant, curved, climbing and
# climbing around a curve. The upper ends of the climbs lie so high that the earthwork raises the
# ground over them. A climb moves clear of the columns it stood on, since a column that an
# earthwork raised keeps its height for a box that stands there again.
COVERED_LINES = {
    "straight": (((4, -42, 24), (59, -42, 24)), (), ((4, -42, 32), (59, -42, 32))),
    "slant": (((4, -42, 12), (59, -42, 34)), (), ((4, -42, 16), (59, -42, 38))),
    "curve": (((6, -42, 36), (30, -42, 36), (30, -42, 8)), (10,),
              ((10, -42, 38), (34, -42, 38), (34, -42, 10))),
    "climb": (((4, -46, 8), (59, -39, 22)), (), ((4, -46, 28), (59, -39, 42))),
    "climbing_curve": (
        ((4, -45, 40), (18, -43, 40), (24, -43, 40), (24, -43, 30), (24, -40, 8)), (0, 6, 0),
        ((34, -45, 40), (48, -43, 40), (54, -43, 40), (54, -43, 30), (54, -40, 8))),
}


def a_covered_line(shape, runtime, target):
    """A covered tunnel and an earthwork over it are solved and built together, solved again with
    the same answer, moved, which restores the ground it left, and moved back."""
    path, radius, moved = COVERED_LINES[shape]
    level = len({y for _, y, _ in path}) == 1
    kit = ('kit = "urban_infrastructure:kits/modern_concrete.aekit"',) if shape == "slant" else ()

    def design(line):
        return tunnel(line, "type = std_covered", *kit, radius=radius)

    with private_site(target) as site:
        ground = Ground(runtime, site, flat)
        ground.write(design(path))
        ground.write(earthwork(), "grade.ae")
        first = ground.accept()
        assert first["tube"].startswith("A covered tunnel of std_covered"), first["tube"]
        ground.build()
        built = ground.now()
        points = centerline(path, radius)
        look(ground, points, 5, level)
        covered_ground(ground, points, 5) if level else None

        ground.accept()
        assert ground.plan(notices=FILLED) == {}, "the earthwork solves to the same answer"

        ground.write(design(moved))
        ground.accept()
        ground.build(notices=FILLED)
        with private_site(target) as other:
            alone = Ground(runtime, other, flat)
            alone.write(design(moved))
            alone.write(earthwork(), "grade.ae")
            alone.accept()
            alone.build()
            left = differences(alone.now(), ground.now())
            assert left == [], ("the old ground is back", len(left), left[:12])

        ground.write(design(path))
        ground.accept()
        ground.build(notices=FILLED)
        left = differences(built, ground.now())
        assert left == [], ("moved back", len(left), left[:12])

        if shape == "straight":
            # Deleting the two leaves their blocks, and their solved files leave with them.
            for name in ("tube", "grade"):
                (site / ("tunnel.ae" if name == "tube" else name + ".ae")).unlink()
                for file in (site / "data/solved").glob(name + ".*"):
                    file.unlink()
            assert ground.plan(notices=FILLED) == {}
    print(f"covered a {shape} tunnel with an earthwork, moved it and moved it back")


def a_box_under_shallow_ground(runtime, target):
    """The tunnel alone plans the box and its clear space and leaves the ground over the roof. An
    earthwork solved over the built tunnel leaves the same world as one solved with the tunnel
    before either stood, and puts a block of ground over the dip."""
    path = ((4, -41, 24), (59, -41, 24))
    design = tunnel(path, "type = std_covered")
    with private_site(target) as site:
        ground = Ground(runtime, site, hollow)
        ground.write(design)
        ground.write(earthwork(), "grade.ae")
        ground.accept()
        ground.build()
        together = ground.now()

    with private_site(target) as site:
        ground = Ground(runtime, site, hollow)
        ground.write(design)
        ground.accept()
        alone = ground.build()
        # Only natural ground is taken, and nothing over the roof.
        assert all(before["block"] in NATURAL for before, _ in alone.values())
        roof = -41 + 9
        assert not [at for at in alone if at[1] > roof], "the ground over the roof stands"
        look(ground, centerline(path), 5, True)

        ground.write(earthwork(), "grade.ae")
        ground.accept()
        raised = ground.build(notices=FILLED)
        covered_ground(ground, centerline(path), 5)
        assert all(to["block"] in GROUND for _, to in raised.values()), raised
        assert surface_of(ground.now(), 30, 24) == SURFACE
        assert surface_of(ground.now(), 10, 24) == SURFACE
        other = differences(together, ground.now())
        assert other == [], ("the same answer over the built tunnel", len(other), other[:12])
        ground.accept()
        assert ground.plan(notices=FILLED) == {}
    print("covered a box under shallow ground and solved the earthwork again over it")


# Covered where the ground is thin, bored where it is not.
EITHER_WAY = """tunnel_type either_way {
  method = either
  lining = [
    { part = lining },
    { part = lining where = roof },
    { part = invert where = floor }
  ]
  rib = tunnel_rib
}
"""


def hill(land):
    """Flat ground a block lower than a covered tunnel needs, under a hill in the middle that rises
    a block for each block."""
    land.ground(lambda x, z: -32 + max(0, min(x - 15, 48 - x, 6)), lambda x, z: -36)


def bored_between_two_covered_ends(runtime, target):
    """A tunnel of a type that goes either way is covered at both ends and bored under the hill
    between them. An earthwork at each portal fits it, with its edge where the tunnel asks nothing."""
    path = ((4, -42, 24), (59, -42, 24))
    design = EITHER_WAY + tunnel(path, "type = either_way")
    with private_site(target) as site:
        ground = Ground(runtime, site, hill)
        ground.write(design)
        ground.write(earthwork("grade", (0, -62, 8), (31, -12, 40)), "grade.ae")
        ground.write(earthwork("grade_far", (32, -62, 8), (63, -12, 40)), "grade_far.ae")
        summary = ground.accept()["tube"]
        assert "Method by station: 0 to 11: covered, 12 to 43: bored, 44 to 55: covered." \
            in summary, summary
        cells = ground.build()
        look(ground, centerline(path), 5, True)
        now = ground.now()
        for x in (4, 10, 15, 48, 59):
            assert surface_of(now, x, 24) == -31, ("raised over a thin roof", x)
        assert surface_of(now, 30, 24) == -26, "the hill stands"
        assert cells
        ground.accept()
        assert ground.plan(notices=FILLED) == {}
    print("covered both ends of a tunnel that is bored under a hill, with an earthwork at each")


def stacked_tunnels(with_road, runtime, target):
    """One earthwork fits two crossing bores. Neither fills the ground between the rooms."""
    from fixture_tunnel_roads import road

    def deep(land):
        land.ground(lambda x, z: -27, lambda x, z: -32)

    crosses = ("crosses = [road]",) if with_road else ()
    lower = tunnel(((4, -55, 24), (59, -55, 24)), "type = std_covered", *crosses)
    upper = tunnel(((30, -39, 4), (30, -39, 44)), "type = std_covered", *crosses)
    with private_site(target) as site:
        ground = Ground(runtime, site, deep, uses=ROADS)
        fits = ("tube", "over")
        if with_road:
            ground.write(road().replace("-29", "-26"), "road.ae")
            fits += ("road",)
        ground.write(lower)
        ground.write(upper.replace("tube", "over"), "over.ae")
        ground.write(earthwork(fits=fits), "grade.ae")
        ground.accept()
        ground.build(notices=FILLED)
        now = ground.now()
        for x in range(28, 33):
            for z in range(22, 27):
                for line in (-55, -39):
                    assert not any((x, line + up, z) in now for up in range(1, 8)), (x, z, line)
                assert (x, -43, z) in now
        ground.accept()
        assert ground.plan(notices=FILLED) == {}
    print("built two crossing tunnels", "under a road" if with_road else "on their own")


def a_covered_road(runtime, target):
    """A covered tunnel carries a road under shallow ground. An earthwork that fits the tunnel, or
    the tunnel and the road, puts the ground back over both."""
    road = ('road road {\n  line = [[4, -42, 24], [59, -42, 24]]\n  width = 5\n'
            '  kit = "kits/road.aekit"\n}\n')
    design = "tunnel tube {\n  carries = road\n  type = std_covered\n}\n"
    with private_site(target) as site:
        ground = Ground(runtime, site, flat, uses=ROADS)
        ground.write(road, "road.ae")
        ground.write(design)
        ground.write(earthwork(), "grade.ae")
        ground.accept()
        ground.build()
        points = [(x, -42, 24) for x in range(4, 60)]
        look(ground, points, 5, True)
        covered_ground(ground, points, 5)
        ground.accept()
        assert ground.plan(notices=FILLED) == {}

        ground.write(earthwork(fits=("tube", "road")), "grade.ae")
        ground.accept()
        assert ground.plan(notices=FILLED) == {}, "fitting the road too changes nothing"
    print("covered a road, with an earthwork that fits the tunnel, then the road too")


def half_plants(world):
    """The halves of plants of two blocks that stand without their other half."""
    alone = []
    for (x, y, z), there in world.items():
        if there["block"] in TALL_PLANTS:
            other = y + 1 if there["properties"]["half"] == "lower" else y - 1
            if world.get((x, other, z), AIR)["block"] != there["block"]:
                alone.append((x, y, z))
    return alone


def under_tall_plants(runtime, target):
    """A covered tunnel and its earthwork under tall grass and large ferns. The line is raised a
    block at a time, so that the plants stand over its roof, then in it, then partly in its clear
    space, and it is then shortened, lowered and taken away. Each change solves, plans nothing
    when solved again, and leaves no half of a plant."""
    columns = (
        (12, 24, "minecraft:tall_grass"), (30, 21, "minecraft:large_fern"),
        (52, 24, "minecraft:large_fern"), (52, 26, "minecraft:tall_grass"))
    steps = (
        ("half in the roof", ((8, -38, 24), (55, -38, 24))),
        ("all in the roof", ((8, -37, 24), (55, -37, 24))),
        ("partly in the clear space", ((8, -36, 24), (55, -36, 24))),
        ("shorter", ((8, -36, 24), (40, -36, 24))),
        ("lower", ((8, -38, 24), (40, -38, 24))),
        ("taken away", ((4, -52, 40), (14, -52, 40))))
    with private_site(target) as site:
        ground = Ground(runtime, site, flat)
        ground.place({
            (x, SURFACE + up, z): {"block": name, "properties": {"half": half}}
            for x, z, name in columns for up, half in ((1, "lower"), (2, "upper"))})
        ground.write(earthwork(), "grade.ae")
        for label, path in steps:
            ground.write(tunnel(path, "type = std_covered"))
            ground.accept()
            ground.build(notices=FILLED)
            assert half_plants(ground.now()) == [], (label, half_plants(ground.now()))
            ground.accept()
            assert ground.plan(notices=FILLED) == {}, (label, "solves to the same answer")
    print("covered tall plants, raised, shortened, lowered and took the tunnel away")


def hillside_of_tall_plants(runtime, target):
    """A level line out of a hillside with tall plants on it stands on them at some stations, where
    the floor takes their upper halves and an earthwork fills the ground over their lower ones.
    Once the line is raised, a lower half that the floor leaves is empty for one plan, and the
    earthwork fills it in the next."""

    def surface(x, z):
        return -44 + max(0, min(22, (x - 26) // 3))

    columns = [(x, z, TALL_PLANTS[i % 2])
               for i, x in enumerate(range(5, 60, 3)) for z in range(18, 32, 2)]
    with private_site(target) as site:
        ground = Ground(
            runtime, site, lambda land: land.ground(surface, lambda x, z: surface(x, z) - 4))
        ground.place({
            (x, surface(x, z) + up, z): {"block": name, "properties": {"half": half}}
            for x, z, name in columns for up, half in ((1, "lower"), (2, "upper"))})
        ground.write(earthwork(), "grade.ae")
        for label, y, plans in (("out of the hill", -41, 1), ("raised by one", -40, 2)):
            ground.write(tunnel(((22, y, 24), (58, y, 24)), "type = std_covered"))
            for _ in range(plans):
                ground.accept()
                ground.build(notices=FILLED)
                assert half_plants(ground.now()) == [], (label, half_plants(ground.now()))
            ground.accept()
            assert ground.plan(notices=FILLED) == {}, (label, "solves to the same answer")
    print("covered tall plants on a hillside, solved again and raised the tunnel")


def water_over_a_box(runtime, target):
    """A pond over a box with cover enough is left as it is. Where the ground under it is thin, the
    tunnel solves and the earthwork stops, since it keeps the shore."""
    path = ((4, -42, 24), (59, -42, 24))

    def pond(bed):
        def shaped(land):
            flat(land)
            land.water((24, 39), (16, 32), SURFACE, lambda x, z: bed)

        return shaped

    for bed, stops in ((-31, False), (-33, True)):
        with private_site(target) as site:
            ground = Ground(runtime, site, pond(bed))
            ground.write(tunnel(path, "type = std_covered"))
            ground.accept()
            ground.write(earthwork(), "grade.ae")
            if stops:
                ground.stops(earthwork(), "Keep the shore", name="grade.ae")
                continue
            ground.accept()
            ground.build()
            look(ground, centerline(path), 5, True)
            water = {at for at, one in ground.start.items() if one["block"] == "minecraft:water"}
            now = ground.now()
            assert water and all(now[at]["block"] == "minecraft:water" for at in water)
    print("left a pond over a box, and stopped the earthwork at one over a thin roof")


# Lines through the hill of `saddle`, with the ground sloping along them, or across them too, and
# a cliff. The cover that a bored end needs is there a way in from each end, and the line goes past.
def lowland(land):
    land.ground(lambda x, z: -56, lambda x, z: -59)


def sunken(land):
    """Flat ground three under the floor of a line at y -56."""
    land.ground(lambda x, z: -59, lambda x, z: -61)


def saddle(land):
    """A hill that rises a block for every two along x."""
    top = lambda x, z: -56 + max(0, min(16, (x - 20) // 2, (107 - x) // 2))
    land.ground(top, lambda x, z: top(x, z) - 3)


def leaning(land):
    """The saddle, which also falls across the line."""
    top = lambda x, z: -56 + max(0, min(18, (x - 20) // 2, (107 - x) // 2) + (z - 24) // 2)
    land.ground(top, lambda x, z: top(x, z) - 3)


def gentle(land):
    """A hill 16 high that rises a block for every three along x, as steep as the default slopes."""
    top = lambda x, z: -56 + max(0, min(16, (x - 16) // 3, (112 - x) // 3))
    land.ground(top, lambda x, z: top(x, z) - 3)


def scarp(land):
    """A plateau between two cliffs of 26 blocks."""
    top = lambda x, z: -30 if 30 <= x <= 97 else -56
    land.ground(top, lambda x, z: top(x, z) - 3)


GABLED = """tunnel_type gable_mouth {
  clear_width = 5
  clear_height = 5
  lining = [{ part = lining }]
  portal_section = gable
}
"""

# A type that goes either way but for its portal, written as `portal_form` says.
FORMED = """tunnel_type formed {
  lining = [
    { part = lining },
    { part = lining where = roof },
    { part = invert where = floor }
  ]
  rib = tunnel_rib
  portal_form = FORM
}
"""

CONCRETE = 'kit = "urban_infrastructure:kits/modern_concrete.aekit"'

# Each case: the ground, the line, its radii, where it moves to, the members of the tunnel, what is
# written before it, the slopes of its earthworks and whether the ground is cut.
PORTAL_CASES = {
    "straight": (saddle, ((4, -56, 24), (123, -56, 24)), (), ((4, -56, 72), (123, -56, 72)),
                 (), "", (1, 1), True),
    "slant in concrete": (saddle, ((4, -56, 16), (123, -56, 36)), (),
                          ((4, -56, 64), (123, -56, 84)), (CONCRETE,), "", (1, 1), True),
    "bent at an end": (saddle, ((4, -56, 16), (72, -56, 16), (108, -56, 40)), (14,),
                       ((4, -56, 58), (72, -56, 58), (108, -56, 82)), (), "", (1, 1), True),
    "climbing": (saddle, ((4, -58, 24), (123, -52, 24)), (), ((4, -58, 72), (123, -52, 72)),
                 (CONCRETE,), "", (1, 1), True),
    "across a slope": (leaning, ((4, -56, 24), (123, -56, 24)), (),
                       ((4, -56, 72), (123, -56, 72)), (), "", (2, 2), True),
    "a collar at a cliff": (scarp, ((4, -56, 24), (123, -56, 24)), (),
                            ((4, -56, 72), (123, -56, 72)), ("type = formed",),
                            FORMED.replace("FORM", "collar"), (32, 32), False),
    "flush": (saddle, ((4, -56, 24), (123, -56, 24)), (), ((4, -56, 72), (123, -56, 72)),
              ("type = formed",), FORMED.replace("FORM", "flush"), (1, 1), True),
    "drawn": (saddle, ((4, -56, 24), (123, -56, 24)), (), ((4, -56, 72), (123, -56, 72)),
              ("type = gable_mouth", 'kit = "kits/gabled.aekit"'), GABLED, (1, 1), True),
    "covered on a slant": (lowland, ((30, -56, 16), (97, -56, 30)), (),
                           ((30, -56, 64), (97, -56, 78)), ("type = std_covered",), "", (1, 1),
                           False),
}


def portal_stations(ground, points, height):
    """The first and the last point of the line with the tunnel's blocks over its clear space."""
    built = [
        index for index, (x, y, z) in enumerate(points)
        if ground.owners.get((round(x), round(y) + height + 1, round(z))) == "tube"]
    return built[0], built[-1]


def portals(shape, runtime, target):
    """A tunnel with a portal at each end and an earthwork at each that fits it are built with no
    gap between them, solved again with no cell to plan, moved and moved back."""
    land, path, radius, moved, members, before, slopes, cuts = PORTAL_CASES[shape]
    level = len({y for _, y, _ in path}) == 1

    def design(line):
        return before + tunnel(line, *members, radius=radius)

    with private_site(target) as site:
        ground = Ground(runtime, site, land, chunks=(8, 7))
        if shape == "drawn":
            plain = (ROOT / "library/data/kits/plain_stone.aekit").read_text()
            (site / "data/kits").mkdir(parents=True, exist_ok=True)
            (site / "data/kits/gabled.aekit").write_text(
                plain.replace("kit plain_stone {", "kit gabled {") + GABLE)
        ground.write(design(path))
        summaries = ground.accept()
        told = summaries["tube"]
        assert "stands at station" in told or "mouth is at station" in told, told
        cells = ground.plan(notices=FILLED)
        points = centerline(path, radius)
        height = 5 if shape == "drawn" else CLEAR
        first, last = portal_stations(ground, points, height)
        # A covered stretch takes one earthwork over all of it, since no fill ends at an Area's edge.
        areas = (("grade", 0, 63), ("grade_far", 64, 127))
        if "covered" in shape:
            areas = (("grade", 0, 127),)
        for name, low, high in areas:
            ground.write(
                earthwork(name, (low, -62, 0), (high, -12, 111), cut=slopes[0], fill=slopes[1]),
                name + ".ae")
        summaries = ground.accept()
        cells = ground.build(notices=FILLED)
        untouched = all(" cut 0," in summaries[name] for name, _, _ in areas)
        assert untouched != cuts, summaries
        built = ground.now()
        inside = points[first:last + 1]
        if shape != "drawn":
            look(ground, inside, 5, level)
        for mouth in (inside[0], inside[-1]):
            no_gap(ground, points, mouth, 5, height)
        no_slot(ground, points)

        ground.accept()
        assert ground.plan(notices=FILLED) == {}, "the same answer over what stands"

        ground.write(design(moved))
        ground.accept()
        ground.build(notices=FILLED)
        ground.write(design(path))
        ground.accept()
        ground.build(notices=FILLED)
        left = differences(built, ground.now())
        assert left == [], ("moved back", len(left), left[:12])
    print(f"built the portals of a tunnel, {shape}")


def a_collar_at_the_surveyed_surface(runtime, target):
    """The collar clears a low shoulder whose surveyed surface the approach pins."""
    def shoulder(land):
        def surface(x, z):
            if x in (29, 98):
                return -54
            return -30 if 30 <= x <= 97 else -56

        land.ground(surface, lambda x, z: surface(x, z) - 3)

    with private_site(target) as site:
        ground = Ground(runtime, site, shoulder, chunks=(8, 4))
        path = ((4, -56, 24), (123, -56, 24))
        ground.write(FORMED.replace("FORM", "collar") + tunnel(path, "type = formed"))
        ground.write(earthwork(high=(127, -12, 63), cut=32, fill=32), "grade.ae")
        ground.accept()
        cells = ground.build(notices=FILLED)
        assert len(cells) == 5524, len(cells)
        built = ground.now()
        for x in (29, 98):
            for z in range(22, 27):
                for y in range(-55, -48):
                    assert (x, y, z) not in built, (x, y, z)
        ground.accept()
        assert ground.plan(notices=FILLED) == {}


def a_road_through_portals(runtime, target):
    """A tunnel that carries a road through the hill takes its portals where the cover starts, and
    an earthwork at each cuts the approach to the road's deck, so that nothing stands over the road
    up to the clear height on the way in."""
    road = ('road road {\n  line = [[4, -56, 24], [123, -56, 24]]\n  width = 5\n'
            '  kit = "kits/road.aekit"\n}\n')
    design = "tunnel tube {\n  carries = road\n}\n"
    with private_site(target) as site:
        ground = Ground(runtime, site, saddle, chunks=(8, 4), uses=ROADS)
        ground.write(road, "road.ae")
        ground.write(design)
        told = ground.accept()["tube"]
        assert "The near portal stands at station" in told, told
        for name, low, high in (("grade", 0, 63), ("grade_far", 64, 127)):
            design = earthwork(name, (low, -62, 0), (high, -12, 63), fits=("road", "tube"))
            ground.write(design, name + ".ae")
        ground.accept()
        ground.build(notices=FILLED, receipts=True)
        now = ground.now()
        for x in range(4, 124):
            for z in range(22, 27):
                for up in range(1, CLEAR + 1):
                    assert (x, -56 + up, z) not in now, ("over the road", x, up, z)
        points = centerline(((4, -56, 24), (123, -56, 24)))
        no_gap(ground, points, (40.0, -56.0, 24.0), 5, CLEAR)
        no_slot(ground, points)
        ground.accept()
        assert ground.plan(notices=FILLED) == {}, "the same answer over what stands"

        # The road solved again over the cuttings saves another answer, which moves no portal.
        for name, component, solver, members in (
                ("road", "roadfixture", "formation", ("formation", "solved")),
                ("tube", "urban_infrastructure", "tunnel", STRUCTURE_FILES)):
            result = run(ground.ae, site, "solve", name, "--component", component,
                         "--solver", solver, *ground.inputs)[-1]["result"]
            assert result["outcome"] == "done", (name, result)
            accept_solution(site, result, name, members, "tunnel.ae" if name == "tube" else "road.ae")
        ground.accept()
        assert ground.plan(notices=FILLED) == {}, "the same answer once both are solved again"
    print("built the portals of a tunnel that carries a road")


def road_ridge(land):
    """A hill 20 high that rises a block for each block along x, over a road's deck at y -46."""
    top = lambda x, z: -47 + max(0, min(20, x - 23, 104 - x))
    land.ground(top, lambda x, z: top(x, z) - 3)


def a_road_through_a_ridge(runtime, target):
    """A covered tunnel whose ends are both deep in the hill that its road runs through has its
    portals from the first solve, before anything has cut the road's way in. A bored one that takes
    the road on from it has none between the two."""
    road = ('road road {\n  line = [[4, -46, 24], [123, -46, 24]]\n  width = 5\n'
            '  kit = "kits/road.aekit"\n}\n')
    whole = "tunnel tube {\n  carries = road\n  type = std_covered\n  from = 32\n  to = 88\n}\n"
    bored = "tunnel next {\n  carries = road\n  from = 60\n  to = 88\n}\n"
    # The road counts only what stands on the ground before the cut as not to be carried.
    notices = (*FILLED, "AE4173")
    for design, more in ((whole, ""), (whole.replace("to = 88", "to = 59"), bored)):
        with private_site(target) as site:
            ground = Ground(runtime, site, road_ridge, chunks=(8, 4), uses=ROADS)
            ground.write(road, "road.ae")
            ground.write(design)
            fits = ("road", "tube")
            if more:
                ground.write(more, "next.ae")
                fits += ("next",)
            ground.write(earthwork(high=(127, -12, 63), fits=fits, cut=2, fill=2), "grade.ae")
            told = " ".join(ground.accept().values())
            assert "The near portal stands at station 32" in told, told
            assert "The far portal stands at station 88" in told, told
            joined = told.count("gets no portal, since another tunnel is to take the road on from there")
            assert joined == (2 if more else 0), told
            ground.build(notices=notices)
            built = ground.now()
            look(ground, [(x, -46, 24) for x in range(36, 93)], 5, True)
            # The tunnel asks for two stations past each mouth, and this road for none in the hill.
            for x in range(34, 95):
                for z in range(22, 27):
                    for up in range(1, CLEAR + 1):
                        assert (x, -46 + up, z) not in built, ("over the road", x, up, z)
            ground.accept()
            assert ground.plan(notices=notices) == {}, "the same answer over what stands"
    print("built the portals of a road's tunnels deep in a ridge")


def a_road_through_sheer_faces(runtime, target):
    """A tunnel through a ridge whose faces fall 12 blocks in one column, under an earthwork with
    slopes of 12 that fits the road and the tunnel. The road's way in lies a block lower before each
    face, and the earthwork must not cut the face back for that: the next solve of the built tunnel
    would stop for the ground it needs over its lining."""
    ridge = lambda x, z: -34 if 24 <= x <= 40 else -46
    road = ('road road {\n  line = [[4, -46, 24], [52, -46, 24]]\n  width = 5\n'
            '  kit = "kits/road.aekit"\n}\n')
    line = "  carries = road\n  from_at = [24, -46, 24]\n  to_at = [40, -46, 24]\n"
    # The road counts only what stands on the ground before the cut as not to be carried.
    notices = (*FILLED, "AE4173")
    for kind in ("std_bored", "std_covered"):
        with private_site(target) as site:
            ground = Ground(
                runtime, site, lambda land: land.ground(ridge, lambda x, z: ridge(x, z) - 3),
                uses=ROADS)
            ground.write(road, "road.ae")
            ground.write(f"tunnel tube {{\n{line}  type = {kind}\n}}\n")
            ground.write(earthwork(cut=12, fill=12, fits=("road", "tube")), "grade.ae")
            ground.accept()
            ground.build(notices=notices)
            built = ground.now()
            lower = [
                (x, z) for x in range(24, 41) for z in range(48)
                if built.get((x, -34, z), AIR)["block"] == "minecraft:air"]
            assert lower == [], ("the ridge lost ground over the tunnel", kind, lower[:8])
            ground.accept()
            assert ground.plan(notices=notices) == {}, "the same answer over what stands"
    print("kept the sheer faces over a road's tunnel")


def tunnels_that_do_not_meet(runtime, target):
    """Two tunnels of one road with something open between them have a portal each on it: one
    station deep in the hill, and a hollow before a bored one. Where the bored one is written from
    the start of the hollow, it says from where to write it."""
    road = ('road road {\n  line = [[4, -46, 24], [123, -46, 24]]\n  width = 5\n'
            '  kit = "kits/road.aekit"\n}\n')
    first = "tunnel tube {\n  carries = road\n%s  from = 32\n  to = 59\n}\n"
    second = "tunnel next {\n  carries = road\n  from = %d\n  to = 88\n}\n"
    notices = (*FILLED, "AE4173")

    def hollow_ridge(land):
        ridge = lambda x: -47 + max(0, min(20, x - 23, 104 - x))
        top = lambda x, z: -47 if 64 <= x <= 77 else ridge(x)
        land.ground(top, lambda x, z: top(x, z) - 3)

    covered = "  type = std_covered\n"
    for shape, one, start in (
            (road_ridge, first % "", 61),
            (road_ridge, first % covered, 61),
            (hollow_ridge, first % covered, 60)):
        with private_site(target) as site:
            ground = Ground(runtime, site, shape, chunks=(8, 4), uses=ROADS)
            ground.write(road, "road.ae")
            ground.write(one)
            ground.write(second % start, "next.ae")
            # The sides of the hollow are steeper than an earthwork would lay them, and it is about
            # the portals.
            if shape is road_ridge:
                ground.write(
                    earthwork(high=(127, -12, 63), fits=("road", "tube", "next"), cut=2, fill=2),
                    "grade.ae")
            else:
                told = solve_stale(ground.ae, site, ground.inputs)["next"]["report"]["summary"]
                assert "another tunnel meets it at station 59, " in told, told
                (start,) = re.findall(r"it is built only from station (\d+)\.", told)
                ground.write(second % int(start), "next.ae")
            summaries = ground.accept()
            for name in ("tube", "next"):
                assert "another tunnel meets it" not in summaries[name], summaries[name]
                assert "gets no portal" not in summaries[name], summaries[name]
            assert "The far portal stands at station 59" in summaries["tube"], summaries["tube"]
            ground.build(notices=notices)
            ground.accept()
            assert ground.plan(notices=notices) == {}, "the same answer over what stands"
    print("built two tunnels of one road with an opening between them")


def a_built_tunnel_moved(runtime, target):
    """A tunnel moved a little over the cutting of its last build stops and says what works, which
    gives what a site that had never been cut gives. A raise solves as it is."""
    def line(z, y=-56):
        return tunnel(((4, y, z), (123, y, z)))

    def works(ground, name="tunnel.ae"):
        ground.write(line(36), name)
        for name, low, high in (("grade", 0, 63), ("grade_far", 64, 127)):
            ground.write(earthwork(name, (low, -62, 0), (high, -12, 111)), name + ".ae")

    def settle(ground):
        ground.accept()
        ground.build(notices=FILLED, receipts=True)

    def alone(z, y=-56):
        with private_site(target) as other:
            ground = Ground(runtime, other, saddle, chunks=(8, 7))
            works(ground)
            ground.write(line(z, y))
            settle(ground)
            return ground.now()

    with private_site(target) as site:
        ground = Ground(runtime, site, saddle, chunks=(8, 7))
        works(ground)
        settle(ground)

        ground.write(line(38))
        stopped = run(ground.ae, site, "solve", "tube", "--component", "urban_infrastructure",
                      "--solver", "tunnel", *ground.inputs, expect=1)[-1]["result"]
        assert stopped["outcome"] == "stopped", stopped
        told = stopped["report"]["summary"]
        assert "was cut or filled for the last build of this tunnel" in told, told
        assert "Move the line clear of that ground, solve and build" in told, told

        for z in (84, 38):
            ground.write(line(z))
            settle(ground)
        left = differences(alone(38), ground.now())
        assert left == [], ("by way of a clear place", len(left), left[:12])

        ground.write(line(38, -54))
        settle(ground)
        left = differences(alone(38, -54), ground.now())
        assert left == [], ("raised", len(left), left[:12])
    print("moved a built tunnel")


def the_readme_example(runtime, target):
    """One earthwork over the whole of a hill, with the default slopes, as the reference has it."""
    with private_site(target) as site:
        ground = Ground(runtime, site, gentle, chunks=(8, 6))
        ground.write(tunnel(((4, -56, 48), (123, -56, 48))))
        ground.write(
            "earthwork grade {\n"
            "  areas = [{ box = { min = [0, -62, 0] max = [127, -12, 95] } }]\n"
            "  fits = [tube]\n}\n", "grade.ae")
        told = ground.accept()["tube"]
        assert "The near portal stands at station 45" in told, told
        assert "The far portal stands at station 75" in told, told
        ground.build(notices=FILLED)
        look(ground, [(x, -56, 48) for x in range(4 + 45, 4 + 75 + 1)], 5, True)
        now = ground.now()
        for x in (*range(4, 4 + 45), *range(4 + 75 + 1, 124)):
            for up in range(1, CLEAR + 1):
                assert (x, -56 + up, 48) not in now, ("in the approach", x, up)
        ground.accept()
        assert ground.plan(notices=FILLED) == {}, "the same answer over what stands"
    print("built the reference's tunnel example")


def a_covered_mouth_over_low_ground(runtime, target):
    """A covered end over ground that lies under its floor stays open under the earthwork's fill,
    and the floor before it is filled up to the tunnel's."""
    with private_site(target) as site:
        ground = Ground(runtime, site, sunken)
        ground.write(tunnel(((22, -56, 24), (41, -56, 24)), "type = std_covered"))
        ground.write(earthwork(low=(0, -62, 0), high=(63, -12, 47)), "grade.ae")
        ground.accept()
        ground.build(notices=FILLED)
        now = ground.now()
        for x, z in [(x, z) for x in (20, 21, 42, 43) for z in range(22, 27)]:
            for up in range(1, CLEAR + 1):
                assert (x, -56 + up, z) not in now, ("before the mouth", x, up, z)
            assert (x, -56, z) in now, ("no floor before the mouth", x, z)
        ground.accept()
        assert ground.plan(notices=FILLED) == {}, "the same answer over what stands"
    print("kept a covered mouth open over low ground")


def parts_in_a_bore_leave_its_tunnel_solvable(runtime, target):
    """Posts are built on the verges of a bored tunnel, which empties the cells that they stand in.
    The tunnel is solved again over them, since the receipt of their apply says who built them."""
    verged = """tunnel_type verged {
  method = bored
  clear_height = 7
  min_cover = 2
  lining = [
    { part = lining },
    { part = lining where = roof },
    { part = invert where = floor }
  ]
  guides = [{ name = verge side = both across = 1 up = 0 }]
  slots = [{ name = verge follows = verge across = -1 }]
}
"""
    design = verged + tunnel(((6, -56, 16), (41, -56, 16)), "type = verged")
    posts = "fixtures posts {\n  carries = tube\n  slot = verge\n  part = bollard\n  every = 8\n}\n"

    def rock(land):
        land.ground(lambda x, z: -40, lambda x, z: -44)

    with private_site(target) as site:
        ground = Ground(runtime, site, rock)

        def build():
            event = run(ground.ae, site, "plan", *ground.inputs)[-1]
            assert event["event"] == "finished", event
            cells = {tuple(c["at"]): c.get("to", AIR) for c in planned_cells(site / event["path"])}
            if cells:
                fixture_apply.apply(
                    SimpleNamespace(ae=ground.ae, site=site, inputs=ground.inputs),
                    event["plan_id"])
                ground.inputs = with_hand_built(site, ground.inputs, cells)
            return cells

        ground.write(design)
        ground.accept()
        build()
        ground.write(posts, "posts.ae")
        ground.accept()
        stood = {at for at, to in build().items() if to["block"] == "minecraft:dark_oak_fence"}
        assert stood, "no post was built"
        one = ("tube", "--component", "urban_infrastructure", "--solver", "tunnel")
        result = run(ground.ae, site, "solve", *one, *ground.inputs)[-1]["result"]
        assert result["outcome"] == "done", result
        accept_solution(site, result, "tube", STRUCTURE_FILES, "tunnel.ae")
        ground.accept()
        assert not stood & set(build()), "the plan changes a post"

        # Two moves that nobody builds, the first of which puts the lining where posts stand.
        for z in (17, 22):
            ground.write(design.replace(", 16]", f", {z}]"))
            ground.accept()
        ground.write(design.replace(", 16]", ", 8]"))
        ground.accept()
        build()
        now = ground.now()
        lost = {at for at in stood if ground.start.get(at) != now.get(at)}
        assert not lost, ("the rock under the posts did not come back", sorted(lost))
    print("solved a tunnel again with posts built in its bore")


def a_wall_slot_at_a_portal(runtime, target):
    """The wall guides reach the two headwalls. A fixture can still use each wall slot there."""
    with private_site(target) as site:
        ground = Ground(runtime, site, saddle, chunks=(8, 7))
        # Set the slot one block above the floor so each lamp has a bearing.
        lit = FORMED.replace("FORM", "headwall\n  portal = portal").replace(
            "rib = tunnel_rib", """rib = tunnel_rib
  guides = [{ name = wall side = both across = 1 up = 0 }]
  slots = [{ name = wall follows = wall across = -1 }]""")
        ground.write(lit + tunnel(((4, -56, 24), (123, -56, 24)), "type = formed"))
        told = ground.accept()["tube"]
        assert "The near portal stands at station" in told, told
        built = ground.build(notices=FILLED)
        plain = (ROOT / "library/data/kits/plain_stone.aekit").read_text()
        kits = site / "data/kits"
        kits.mkdir(parents=True, exist_ok=True)
        (kits / "sconce.aekit").write_text(
            plain.replace("kit plain_stone {", "kit sconce {")
            + "\npart sconce { cells = [{ at = [0, 0, 0] role = lamp_head }] }\n")
        ground.write(
            'fixtures lamps {\n  carries = tube\n  slot = wall\n  part = sconce\n'
            '  kit = "kits/sconce.aekit"\n  every = 1\n}\n', "lamps.ae")
        told = ground.accept()
        cells = ground.plan(notices=FILLED)
        lamps = {(x, z) for x, y, z in cells if ground.owners.get((x, y, z)) == "lamps"}
        assert lamps, told["lamps"]
        near = min(x for (x, y, z), (_, to) in built.items()
                   if to["block"] == "minecraft:smooth_stone")
        assert {(near, 22), (near, 26)} <= lamps, sorted(lamps)
        for z in (21, 27):
            assert built[near, -51, z][1]["block"] == "minecraft:stone_bricks"
            assert built[near + 1, -51, z][1]["block"] == "minecraft:polished_andesite"
    print("planned lamps on a tunnel's wall slots at a portal")


def rings_on_a_bend(runtime, target):
    """Read both faces of a ring at a bend and solve the tunnel again over its own blocks."""
    from fixture_tunnel_moves import solve_tunnel

    with private_site(target) as site:
        ground = Ground(runtime, site, rock)
        path = ((6, -56, 36), (30, -56, 36), (30, -56, 8))
        ground.write(tunnel(path, CONCRETE, radius=(12,), width=7))
        ground.accept()
        cells = ground.build(receipts=True)

        def ribs(y):
            return {(x, z) for (x, height, z), (_, to) in cells.items()
                    if height == y and to["block"] == "minecraft:white_concrete"}

        floor, roof = ribs(-56), ribs(-48)
        assert floor
        assert roof <= floor, roof - floor
        assert all(cells[x, -48, z][1]["block"] == "minecraft:sea_lantern"
                   for x, z in floor - roof)
        solve_tunnel(ground)
        assert ground.plan() == {}
    print("built and solved again a tunnel with ribs around a bend")


TUNNEL_CHECKS = (
    rings_on_a_bend,
    a_wall_slot_at_a_portal,
    *(functools.partial(portals, shape) for shape in PORTAL_CASES),
    a_collar_at_the_surveyed_surface,
    a_road_through_portals,
    a_road_through_a_ridge,
    a_road_through_sheer_faces,
    tunnels_that_do_not_meet,
    a_built_tunnel_moved,
    a_covered_mouth_over_low_ground,
    the_readme_example,
    *(functools.partial(a_covered_line, shape) for shape in COVERED_LINES),
    a_box_under_shallow_ground,
    under_tall_plants,
    hillside_of_tall_plants,
    bored_between_two_covered_ends,
    parts_in_a_bore_leave_its_tunnel_solvable,
    functools.partial(stacked_tunnels, False),
    functools.partial(stacked_tunnels, True),
    a_covered_road,
    water_over_a_box,
    *(functools.partial(a_bored_line, shape) for shape in LINES),
    functools.partial(the_ridge, "own path"),
    functools.partial(the_ridge, "carried road"),
    *(functools.partial(part_of_a_road, line) for line in PARTS),
    what_a_bore_meets,
    trees_and_gravel,
    what_the_game_makes,
    over_itself,
)
