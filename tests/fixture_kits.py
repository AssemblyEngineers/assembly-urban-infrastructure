"""Plan the kits the extension ships in the fixture site, against the real runtime.

Each kit is named in turn by a test structure, which builds its deck. No kind that exists yet builds
the sections and parts, so `cells` elements lay their blocks out as they are drawn, and the plan has
to work out how the walls and panes among them connect.
"""

import json
import shutil
import zipfile

from fixture_acceptance import accept_solution
from fixture_ae import run, solve_stale
from fixture_capture import planned_cells, save_capture, world
from fixture_publication import private_site
from fixture_runtime import validate_runtime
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


def plan_a_structure_of_each_kit(ae, site, inputs):
    """One test structure names the kits in turn. It is solved again for each and built of its
    deck."""
    design = site / "structure.ae"
    for name in shipped_kits.NAMES:
        design.write_text(
            "test_structure probe {\n"
            "  path = [[3, -60, 8], [28, -60, 8]]\n"
            "  width = 9\n"
            f'  kit = "urban_infrastructure:kits/{name}.aekit"\n'
            "}\n"
        )
        results = solve_stale(ae, site, inputs)
        assert list(results) == ["probe"], results
        accept_solution(site, results["probe"], "probe", "solved", "structure.ae")

        block, properties = shipped_kits.block_of(shipped_kits.read(name).roles["deck"])
        deck = {"block": block, "properties": properties}
        expected = {(x, -60, z): deck for x in range(3, 29) for z in range(4, 13)}
        cells = assert_plan(ae, site, inputs)
        assert cells == expected, (name, sorted(set(cells) ^ set(expected)))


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
    (site / "data/solved/probe.solved").unlink()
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


def verify_shipped_kits(runtime, target):
    assert_nothing_falls(validate_runtime(runtime))
    ae = runtime / "ae"
    with private_site(target) as site:
        for name in ("post.ae", "road.ae", "structure.ae"):
            (site / name).unlink()
        inputs = inputs_with_the_kit_blocks(site)
        assert_canonical(ae, site)
        plan_a_structure_of_each_kit(ae, site, inputs)
        plan_every_section_and_part(ae, site, inputs)
    print("planned the shipped kits")
