"""Plan the kits the extension ships in the fixture site, against the real runtime.

Each kit is named in turn by a test structure, which builds its deck. No kind that exists yet builds
the sections and parts, so `cells` elements lay their blocks out as they are drawn, and the plan has
to work out how the walls, panes and fences among them connect. Last, test structures solve every
built-in bridge type with each kit.
"""

import json
import re
import shutil
import struct
import zipfile

from fixture_acceptance import accept_solution
from fixture_ae import run, solve_stale
from fixture_capture import GROUND_Y, MIN_Y, PLANE, RISE, planned_cells, save_capture, world
from fixture_publication import private_site
from fixture_road import ROAD_FILES
from fixture_structure import STRUCTURE_FILES
from fixture_runtime import ROOT, validate_runtime
import shipped_kits

# Where each section and part is laid: its first x and first z, over flat ground, a cell or more
# apart and inside the capture, so that every side of every wall is known. A section is drawn over
# `LENGTH` columns along x.
SECTIONS = {
    "bore": (1, 1),
    "deck_9": (1, 13),
    "deck_7": (1, 23),
    "deck_5": (5, 1),
    "wall_face": (5, 7),
    "culvert": (5, 12),
    "conduit": (5, 18),
}
PARTS = {"lamp_single": (9, 1), "lamp_double": (9, 5), "bollard": (9, 9)}
LENGTH = 3
# The lowest cell of what is laid, on the dirt.
FLOOR = -60
# Where each lamp part stands among hand-built blocks, far enough apart that no two share one.
AMONG = {"lamp_single": (4, 4), "lamp_double": (12, 12), "bollard": (20, 20)}
# What a street is likely to have beside a lamp: a slab, a stair and a whole block.
HAND_BUILT = tuple("minecraft:" + one for one in ("stone_brick_slab", "stone_brick_stairs", "stone_bricks"))
# The lines the built-in bridge types are solved along, high enough over the bed for an arch below
# the deck: a `path` and, for the curve, its `radius`. A type whose `max_span` is below the longest
# of them, in stations, takes the short ones.
LINES = {
    "straight": ("[[3, -40, 16], [28, -40, 16]]", None),
    "slanted": ("[[3, -40, 8], [28, -40, 23]]", None),
    "curved": ("[[4, -40, 8], [20, -40, 8], [20, -40, 26]]", "[9]"),
}
SHORT_LINES = {
    "straight": ("[[8, -40, 16], [22, -40, 16]]", None),
    "slanted": ("[[8, -40, 12], [19, -40, 19]]", None),
    "curved": ("[[10, -40, 10], [19, -40, 10], [19, -40, 19]]", "[6]"),
}
LONGEST = 41
# A solve that is planned as well. Its line is slanted, and some of its parapet walls have iron bars
# or chains over them.
PLANNED_CASE = "std_suspension_slanted_plain_stone"
# The types with sloped lines. Every one of their solves is planned, since the Engine counts a sloped
# line as floating unless the joints of its braces close it. The last two are types of the fixture.
JOINED = ("std_truss", "covered_bridge", "cable_stayed_fan")
# The solves of the fan whose chains stand on the parapet wall of `plain_stone`. The post of a wall
# goes by what stands on it, and a block pack cannot say yet that a chain raises it only when the
# chain stands upright, so the Engine cannot predict it. These go once the pinned Engine can tell.
CHAIN_ON_PARAPET = ("cable_stayed_fan_slanted_plain_stone", "cable_stayed_fan_curved_plain_stone")
# A road on a slant, level, and the types whose structures carry it in turn.
SLANTED_ROAD = (
    "test_road slanted_road {\n  line = [[3, -40, 8], [28, -40, 23]]\n  width = 5\n"
    '  kit = "kits/road.aekit"\n}\n'
)
CARRYING = ("std_truss", "cable_stayed_fan")
# A straight parapet, long enough for every part to stand on it apart from the others.
PARAPET_RUN = tuple((x, FLOOR, 8) for x in range(4, 29))
SIDES = ("east", "north", "south", "west")
# Where each part stands along the run.
ON_PARAPET = {"lamp_single": 8, "lamp_double": 16, "bollard": 24}
# The bytes each constant of a class file takes after its tag, by tag. Text, tag 1, gives its own
# length.
CONSTANT_SIZES = {
    3: 4, 4: 4, 5: 8, 6: 8, 7: 2, 8: 2, 9: 4, 10: 4, 11: 4, 12: 4, 15: 3, 16: 2, 17: 4, 18: 4,
    19: 2, 20: 2,
}


def inputs_with_the_kit_blocks(site):
    """The fixture world, with a registry that also lists the blocks of the kits."""
    registry, snapshot = world(site)
    directory = site / ".ae/registry"
    listed = json.loads((directory / (registry + ".json")).read_bytes())
    listed["blocks"] |= shipped_kits.registry()
    return ("--registry", save_capture(directory, listed), "--snapshot", snapshot)


def assert_nothing_falls(pack):
    with zipfile.ZipFile(pack) as jar:
        families = json.loads(jar.read("families.json"))
    falling = {
        block for block, family in families.items()
        if family.get("physics", {}).get("role") == "falls"
    }
    assert falling, "the pack names no falling block"
    for name in shipped_kits.NAMES:
        strings = shipped_kits.block_strings(shipped_kits.read(name))
        blocks = {shipped_kits.block_of(string)[0] for string in strings}
        assert not blocks & falling, (name, blocks & falling)


def texts_of(data):
    """The text constants of a class file."""
    (count,) = struct.unpack_from(">H", data, 8)
    texts, at, index = [], 10, 1
    while index < count:
        tag = data[at]
        at += 1
        if tag == 1:
            (length,) = struct.unpack_from(">H", data, at)
            texts.append(data[at + 2 : at + 2 + length].decode("utf-8", "replace"))
            at += 2 + length
        else:
            at += CONSTANT_SIZES[tag]
        # A long and a double take two places in the count.
        index += 2 if tag in (5, 6) else 1
    return texts


def natural_blocks(site):
    """The blocks Earthworks takes for ground, soil or what grows in it, read from the component
    the site has installed.

    `earthworks.Terrain` names them all by id, in its tables `NATURAL`, `VEGETATION` and
    `PLANTED_TREE_BLOCKS`. `NATURAL` covers `Ground.ROCK` and `Ground.SOIL` of the authoring part.
    ASS-163 is to export the tables, and this should then read the export.
    """
    fingerprint = json.loads((site / "ae.lock").read_text())["components"]["earthworks"]
    jar = site / ".ae/components" / (fingerprint.removeprefix("sha256:") + ".jar")
    with zipfile.ZipFile(jar) as earthworks:
        texts = texts_of(earthworks.read("earthworks/Terrain.class"))
    blocks = {text for text in texts if text.startswith("minecraft:")}
    assert {"minecraft:stone", "minecraft:andesite", "minecraft:dirt"} <= blocks, sorted(blocks)
    return blocks


def assert_nothing_natural(site):
    """An earthwork takes a natural block for part of a hill and may cut it away, so no kit uses
    one. Every block a part or a section places is a role of its kit."""
    natural = natural_blocks(site)
    for name in shipped_kits.NAMES:
        strings = shipped_kits.block_strings(shipped_kits.read(name))
        blocks = {shipped_kits.block_of(string)[0] for string in strings}
        assert not blocks & natural, (name, blocks & natural)


def assert_canonical(ae, site):
    (site / "data/kits").mkdir(parents=True, exist_ok=True)
    for name in shipped_kits.NAMES:
        path = f"data/kits/{name}.aekit"
        shutil.copyfile(shipped_kits.KITS / (name + ".aekit"), site / path)
        run(ae, site, "fmt", "--check", path)


def assert_plan(ae, site, inputs):
    """Plan with no finding, and give the cells by position."""
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event
    plan = site / event["path"]
    assert json.loads((plan / "manifest.json").read_bytes())["blocking"] is False
    return {tuple(cell["at"]): cell["to"] for cell in planned_cells(plan)}


def assert_wall_post_unknown(ae, site, inputs, element):
    """Plan with one finding and no other: the post of a wall that `element` sets cannot be
    predicted."""
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished", event
    found = [(one["code"], one["cause"], one["name"]) for one in event["findings"]]
    assert found == [("AE5270", "unknown_shape", element)], (element, event)


# A type with nothing but the deck and the abutments under its ends. It gives `abutment`, since the
# kits define the roles of the built-in types and no role of that name.
PROBE_TYPE = """
bridge_type probe_deck {
  guides = [
    { name = edge side = both }
  ]
  abutment = anchorage
}
"""


def whole(string):
    """A block string as the whole state planned for it, with the block's defaults filled in."""
    block, properties = shipped_kits.block_of(string)
    state = hand_built(block)
    return {"block": block, "properties": state["properties"] | properties}


def parapet(string, x):
    """The parapet of the probe's deck at one x, joined along the deck and to the ground beside it,
    which stands a block above the deck where the terrain rises."""
    state = whole(string)
    wall = state["block"].endswith("_wall")
    sides = {"east": True, "west": x > 3}
    sides["north"] = sides["south"] = RISE.get(x, GROUND_Y) >= -59
    for side, joined in sides.items():
        state["properties"][side] = ("low" if joined else "none") if wall else str(joined).lower()
    if wall:
        # A wall has a post where it ends.
        state["properties"]["up"] = "true" if x == 3 else "false"
    return state


def plan_a_structure_of_each_kit(ae, site, inputs):
    """One test structure names the kits in turn. It is solved again for each and built of its
    deck section, on an abutment at each end."""
    design = site / "structure.ae"
    for name in shipped_kits.NAMES:
        design.write_text(
            "test_structure probe {\n"
            "  type = probe_deck\n"
            "  path = [[3, -60, 8], [28, -60, 8]]\n"
            "  width = 9\n"
            f'  kit = "urban_infrastructure:kits/{name}.aekit"\n'
            "}\n" + PROBE_TYPE
        )
        results = solve_stale(ae, site, inputs)
        assert list(results) == ["probe"], results
        accept_solution(site, results["probe"], "probe", STRUCTURE_FILES, "structure.ae")

        roles = shipped_kits.read(name).roles
        expected = {}
        for x in range(3, 29):
            for z in range(4, 13):
                edge = z in (4, 12)
                expected[x, -60, z] = whole(roles["curb" if edge else "deck"])
                if edge:
                    expected[x, -59, z] = parapet(roles["parapet"], x)
                if x in (3, 28):
                    # Down to the bottom of the site, which the test kind takes for its bed.
                    expected.update({(x, y, z): whole(roles["anchorage"]) for y in range(-63, -60)})
        cells = assert_plan(ae, site, inputs)
        assert cells == expected, (name, [
            (at, cells.get(at), expected.get(at))
            for at in sorted(cells.keys() | expected.keys())
            if cells.get(at) != expected.get(at)
        ][:8])


def laid_cells(kit):
    """The role of each cell of every section and part of a kit, by where it is laid."""
    assert SECTIONS.keys() == kit.sections.keys() and PARTS.keys() == kit.parts.keys()

    laid = {}
    for name, (first_x, first_z) in SECTIONS.items():
        cells = kit.sections[name].cells
        left = min(across for across, _ in cells)
        lowest = min(up for _, up in cells)
        for (across, up), role in cells.items():
            for x in range(first_x, first_x + LENGTH):
                laid[x, FLOOR + up - lowest, first_z + across - left] = role
    for name, (first_x, first_z) in PARTS.items():
        cells = kit.parts[name]
        left = min(right for _, _, right in cells)
        for (forward, up, right), role in cells.items():
            laid[first_x + forward, FLOOR + up, first_z + right - left] = role
    return laid


def cells_element(number, at, string):
    block, properties = shipped_kits.block_of(string)
    held = " ".join(f"{key} = {value}" for key, value in properties.items())
    position = ", ".join(map(str, at))
    return (
        f"cells laid_{number} {{\n"
        f"  box = {{ min = [{position}] max = [{position}] }}\n"
        f'  block = "{block}"\n'
        + (f"  properties = {{ {held} }}\n" if held else "")
        + "}\n"
    )


def assert_parapets_join(name, kit, cells):
    """The middle cell of each parapet connects to the cells before and after it along the run."""
    for section, (first_x, first_z) in SECTIONS.items():
        if not section.startswith("deck_"):
            continue
        middle = (first_x + 1, FLOOR + 1, first_z)
        found = cells[middle]["properties"]
        assert found["east"] not in ("none", "false") and found["west"] == found["east"], (
            name,
            section,
            found,
        )


def plan_every_section_and_part(ae, site, inputs):
    """Lay each kit's sections and parts on the ground, one kit to a plan."""
    (site / "structure.ae").unlink()
    for path in solved_files(site, "probe"):
        path.unlink()
    design = site / "laid.ae"
    for name in shipped_kits.NAMES:
        kit = shipped_kits.read(name)
        laid = laid_cells(kit)
        design.write_text(
            "\n".join(
                cells_element(number, at, kit.roles[role])
                for number, (at, role) in enumerate(sorted(laid.items()))
            )
        )

        cells = assert_plan(ae, site, inputs)
        assert cells.keys() == laid.keys(), (name, sorted(cells.keys() ^ laid.keys()))
        for at, role in laid.items():
            assert cells[at]["block"] == shipped_kits.block_of(kit.roles[role])[0], (name, at)
        assert_parapets_join(name, kit, cells)


def with_hand_built(site, inputs, placed):
    """The inputs with a capture in which the blocks of `placed` stand, owned by no element."""
    directory = site / ".ae/snapshots"
    snapshot = json.loads((directory / (inputs[3] + ".json")).read_bytes())
    for chunk in snapshot["chunks"]:
        runs, held = chunk["runs"], chunk["palette"]
        lengths = zip(runs[::2], runs[1::2])
        blocks = [held[value] for value, length in lengths for _ in range(length)]
        for (x, y, z), content in placed.items():
            if [x // 16, z // 16] == chunk["chunk"]:
                blocks[(y - MIN_Y) * PLANE + z % 16 * 16 + x % 16] = content

        # The Engine reads a palette in the order in which its blocks first appear.
        palette, runs = [], []
        for block in blocks:
            if block not in palette:
                palette.append(block)
            value = palette.index(block)
            if runs and runs[-2] == value:
                runs[-1] += 1
            else:
                runs += [value, 1]
        chunk |= {"palette": palette, "runs": runs}
    return (*inputs[:3], save_capture(directory, snapshot))


def hand_built(block):
    return {"block": block, "properties": shipped_kits.registry()[block]["states"]["default"]}


def beside(cells):
    """The cells that touch a side of one of `cells`."""
    sides = ((1, 0), (-1, 0), (0, 1), (0, -1))
    return {(x + dx, y, z + dz) for x, y, z in cells for dx, dz in sides} - set(cells)


def plan_lamps_among_hand_built_blocks(ae, site, inputs):
    """A lamp or a bollard has to plan wherever a street puts it, beside blocks that nobody
    designed and whose faces depend on their state."""
    design = site / "laid.ae"
    for name in shipped_kits.NAMES:
        kit = shipped_kits.read(name)
        laid = {}
        for part, (x0, z0) in AMONG.items():
            for (forward, up, right), role in kit.parts[part].items():
                laid[x0 + forward, FLOOR + up, z0 + right] = role
        design.write_text(
            "\n".join(
                cells_element(number, at, kit.roles[role])
                for number, (at, role) in enumerate(sorted(laid.items()))
            )
        )

        for block in HAND_BUILT:
            placed = dict.fromkeys(beside(laid), hand_built(block))
            cells = assert_plan(ae, site, with_hand_built(site, inputs, placed))
            assert cells.keys() == laid.keys(), (name, block, sorted(cells.keys() ^ laid.keys()))


def plan_parts_on_a_parapet(ae, site, inputs):
    """The lamps and bollards stand on a parapet, as the comment of the kit that has walls says.
    The run is straight, so a wall under a part has a post only because the part raises it."""
    design = site / "laid.ae"
    for name in shipped_kits.NAMES:
        kit = shipped_kits.read(name)
        laid = dict.fromkeys(PARAPET_RUN, "parapet")
        for part, x in ON_PARAPET.items():
            for (forward, up, right), role in kit.parts[part].items():
                laid[x + forward, FLOOR + 1 + up, 8 + right] = role
        design.write_text(
            "\n".join(
                cells_element(number, at, kit.roles[role])
                for number, (at, role) in enumerate(sorted(laid.items()))
            )
        )

        cells = assert_plan(ae, site, inputs)
        assert cells.keys() == laid.keys(), (name, sorted(cells.keys() ^ laid.keys()))
        if kit.roles["parapet"].endswith("_wall"):
            posts = {x: cells[x, FLOOR, 8]["properties"]["up"] for x in ON_PARAPET.values()}
            assert posts == dict.fromkeys(ON_PARAPET.values(), "true"), (name, posts)


def plan_a_wall_beside_a_slab_or_stair(ae, site, inputs):
    """A slab or a stair built by hand can stand beside a wall, as the comment of the kit that has
    walls says. The sides and the post are written out here, since a server keeps a wrong one: it
    works out a side only when the block there changes."""
    slab, stair, whole = map(hand_built, HAND_BUILT)
    turned = {
        shape: stair | {"properties": stair["properties"] | {"facing": facing, "shape": shape}}
        for facing, shape in (("north", "inner_left"), ("west", "straight"))
    }
    x, y, z = at = (4, FLOOR, 4)
    corner = {
        (x - 1, y, z): whole,
        (x + 1, y, z): turned["inner_left"],
        (x + 1, y, z + 1): turned["straight"],
    }
    # A wall joins a stair at its full faces: the back, and the left as well in this corner.
    cases = (
        (dict.fromkeys(beside([at]), slab), (), "true"),
        (dict.fromkeys(beside([at]), stair), ("south",), "true"),
        (corner, ("east", "west"), "false"),
    )
    (site / "laid.ae").write_text(cells_element(0, at, "minecraft:stone_brick_wall"))
    for placed, joined, post in cases:
        cells = assert_plan(ae, site, with_hand_built(site, inputs, placed))
        assert cells.keys() == {at}, (placed, sorted(cells))
        sides = {side: "low" if side in joined else "none" for side in SIDES}
        found = cells[at]["properties"]
        assert found == sides | {"up": post, "waterlogged": "false"}, (placed, found)


def refuse_what_a_wall_cannot_stand_by(ae, site, inputs):
    """What still stops a wall, as the comment of the kit that has walls says: a block set on it
    whose shape no pack gives, and a stair beside it whose shape the plan would change."""
    run_of_wall = {(x, FLOOR, 8): "minecraft:stone_brick_wall" for x in range(4, 13)}
    held_corner = hand_built(HAND_BUILT[1])
    held_corner["properties"] = held_corner["properties"] | {"shape": "inner_left"}
    # The stair this one stands behind turns it into a corner.
    turning = {(8, FLOOR, 6): HAND_BUILT[1] + "[facing=west]"}
    cases = (
        ("unknown_shape", {(8, FLOOR + 1, 8): "minecraft:chain[axis=y]"}, {}),
        ("unknown_shape", {(8, FLOOR + 1, 8): "minecraft:lantern"}, {}),
        ("unsettled_neighbor", {}, {(8, FLOOR, 7): held_corner}),
        ("unsettled_neighbor", turning, {(8, FLOOR, 7): hand_built(HAND_BUILT[1])}),
    )
    for cause, added, placed in cases:
        (site / "laid.ae").write_text(
            "\n".join(
                cells_element(number, at, block)
                for number, (at, block) in enumerate(sorted((run_of_wall | added).items()))
            )
        )
        event = run(ae, site, "plan", *with_hand_built(site, inputs, placed))[-1]
        found = [(finding["code"], finding["cause"]) for finding in event["findings"]]
        assert found == [("AE5270", cause)], (added, placed, event)


def bridge_cases():
    """A test structure for each built-in bridge type and each joined type of the fixture, shipped
    kit and line, by name."""
    built_in = (ROOT / "library/bridges.ae").read_text()
    own = (ROOT / "fixture/types.ae").read_text()
    types = re.findall(r"^bridge_type (\w+) \{$(.*?)^\}", built_in + own, re.M | re.S)
    assert len(types) == 8, [name for name, _ in types]

    cases = {}
    for type_name, body in types:
        span = re.search(r"max_span = (\d+)", body)
        lines = SHORT_LINES if span and int(span[1]) < LONGEST else LINES
        for line, (path, radius) in lines.items():
            for kit in shipped_kits.NAMES:
                name = f"{type_name}_{line}_{kit}"
                cases[name] = (
                    f"test_structure {name} {{\n"
                    f"  type = {type_name}\n"
                    f"  path = {path}\n"
                    + (f"  radius = {radius}\n" if radius else "")
                    + "  width = 5\n"
                    f'  kit = "urban_infrastructure:kits/{kit}.aekit"\n'
                    "}\n"
                )
    return cases


def carrying_cases():
    """A test structure that carries the slanted road, for each of its types and shipped kits, by
    name."""
    return {
        f"{type_name}_carrying_{kit}": (
            f"test_structure {type_name}_carrying_{kit} {{\n"
            f"  type = {type_name}\n"
            "  carries = slanted_road\n"
            "  width = 5\n"
            f'  kit = "urban_infrastructure:kits/{kit}.aekit"\n'
            "}\n"
        )
        for type_name in CARRYING
        for kit in shipped_kits.NAMES
    }


def solve_every_bridge_type_with_each_kit(ae, site, inputs):
    """The test kind reads bridge types alone, so no solver takes a wall or a tunnel type yet.
    `ShippedKitTest` lays those out with each kit. `PLANNED_CASE` and every solve of a `JOINED` type
    are planned here, each by itself, and have to plan with no finding, but for those of
    `CHAIN_ON_PARAPET`, which have to give theirs."""
    cases = bridge_cases()
    (site / "bridge_cases.ae").write_text("".join(cases.values()))
    results = solve_stale(ae, site, inputs)
    assert sorted(results) == sorted(cases), sorted(results)
    for name, result in results.items():
        assert result["outcome"] == "done" and result["refused"] is None, (name, result)

    planned = [name for name in cases if name.startswith(JOINED) or name == PLANNED_CASE]
    assert len(planned) == 19, planned
    assert set(CHAIN_ON_PARAPET) <= set(planned), planned
    for name in planned:
        accept_solution(site, results[name], name, STRUCTURE_FILES, "bridge_cases.ae")
    # A solved file of an element that the site does not declare stops a plan, so each is put back
    # for its own plan alone.
    held = {path: path.read_bytes() for name in planned for path in solved_files(site, name)}
    for path in held:
        path.unlink()
    for name in planned:
        (site / "bridge_cases.ae").write_text(cases[name])
        for path in solved_files(site, name):
            path.write_bytes(held[path])
        if name in CHAIN_ON_PARAPET:
            assert_wall_post_unknown(ae, site, inputs, name)
        else:
            cells = assert_plan(ae, site, inputs)
            if name == PLANNED_CASE:
                solve_over_the_built_structure(ae, site, inputs, cells)
        for path in solved_files(site, name):
            path.unlink()


def solve_over_the_built_structure(ae, site, inputs, cells):
    """Building the structure makes its solution stale, since the solve read the cells it sets. It
    solves again over itself, and then there is nothing to write."""
    built = with_hand_built(site, inputs, cells)
    (finding,) = run(ae, site, "plan", *built, expect=1)[-1]["findings"]
    assert (finding["code"], finding["cause"]) == ("AE3005", "stale"), finding

    results = solve_stale(ae, site, built)
    accept_solution(site, results[PLANNED_CASE], PLANNED_CASE, STRUCTURE_FILES, "bridge_cases.ae")
    event = run(ae, site, "plan", *built)[-1]
    (finding,) = event["findings"]
    assert (finding["code"], finding["cause"]) == ("AE5007", "nothing_written"), finding
    assert planned_cells(site / event["path"]) == []


def solved_files(site, name):
    return [site / "data/solved" / f"{name}.{member}" for member in STRUCTURE_FILES]


def plan_what_carries_a_slanted_road(ae, site, inputs, name):
    """Solve and plan one of the carrying cases. The site is its own, since the road's formation
    could not be planned without the structure that carried it."""
    (site / "bridge_cases.ae").write_text(SLANTED_ROAD + carrying_cases()[name])
    results = solve_stale(ae, site, inputs)
    assert name in results, sorted(results)
    for solved, result in results.items():
        member = ROAD_FILES if solved == "slanted_road" else STRUCTURE_FILES
        accept_solution(site, result, solved, member, "bridge_cases.ae")
    assert_plan(ae, site, inputs)


def verify_shipped_kits(runtime, target):
    assert_nothing_falls(validate_runtime(runtime))
    ae = runtime / "ae"
    with private_site(target) as site:
        for name in ("post.ae", "road.ae", "structure.ae"):
            (site / name).unlink()
        inputs = inputs_with_the_kit_blocks(site)
        assert_nothing_natural(site)
        assert_canonical(ae, site)
        plan_a_structure_of_each_kit(ae, site, inputs)
        plan_every_section_and_part(ae, site, inputs)
        plan_lamps_among_hand_built_blocks(ae, site, inputs)
        plan_parts_on_a_parapet(ae, site, inputs)
        plan_a_wall_beside_a_slab_or_stair(ae, site, inputs)
        refuse_what_a_wall_cannot_stand_by(ae, site, inputs)
    with private_site(target) as site:
        for name in ("post.ae", "road.ae", "structure.ae"):
            (site / name).unlink()
        solve_every_bridge_type_with_each_kit(ae, site, inputs_with_the_kit_blocks(site))
    for case in carrying_cases():
        with private_site(target) as site:
            for name in ("post.ae", "road.ae", "structure.ae"):
                (site / name).unlink()
            plan_what_carries_a_slanted_road(ae, site, inputs_with_the_kit_blocks(site), case)
    print("planned the shipped kits and solved every built-in bridge type with each")
