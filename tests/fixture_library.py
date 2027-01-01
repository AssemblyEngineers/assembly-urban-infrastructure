"""The library the component carries, against the real runtime: what `ae component add` locks, the
built-in types alone, a new site that names one, a site element of the same name and a user's copy
of a built-in type.
"""

import json
import re
import tempfile
from pathlib import Path

from fixture_acceptance import STRUCTURE_FILES, accept_solution
from fixture_ae import run, selectors, solve_stale
from fixture_capture import planned_cells
from fixture_kits import inputs_with_the_kit_blocks
from fixture_publication import private_site
from fixture_road import ROAD_FILES
from fixture_runtime import ROOT, validate_runtime
from fixture_world import (
    LOCK,
    WORLD_FILE,
    assembly,
    assembly_file,
    add_design,
    place,
    state,
    world_file,
)
import shipped_kits

LIBRARY = ROOT / "library"
DESIGNS = (
    "bridges.ae", "culverts.ae", "locks.ae", "tunnels.ae", "walls.ae", "weirs.ae",
    "conduits.ae")
KIT = "urban_infrastructure:kits/plain_stone.aekit"
# The highest dirt of the fixture's flat ground is at -61, and its test structures take the lowest
# block of the site, -64, for the ground under them.
BED = -64
# A level road well over the ground, so that what carries it has legs to show.
HIGH_ROAD = """road road {
  line = [[3, -52, 13], [28, -52, 13]]
  radius = []
  width = 5
  kit = "kits/road.aekit"
}
"""
BENT_BRIDGE = f"""test_structure b {{
  carries = road
  type = std_bents
  width = 5
  kit = "{KIT}"
}}
"""


def arch(name, type_name, z):
    return (
        f"test_structure {name} {{\n"
        f"  type = {type_name}\n"
        f"  path = [[2, -50, {z}], [29, -50, {z}]]\n"
        "  width = 5\n"
        f'  kit = "{KIT}"\n'
        "}\n"
    )


def locked_library(site):
    """The directory of the library that the lock names under the component's id."""
    locked = json.loads((site / LOCK).read_text())["libraries"]["urban_infrastructure"]
    return state(site) / "libraries" / locked.removeprefix("sha256:")


def files_under(directory):
    return {
        path.relative_to(directory).as_posix(): path.read_bytes()
        for path in directory.rglob("*")
        if path.is_file()
    }


def plan(ae, site, inputs):
    """Plan with no finding, and give the blocks of each element by position."""
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event
    cells = {}
    for cell in planned_cells(site / event["path"]):
        owner = cell["owner"]["element"]
        cells.setdefault(owner, {})[tuple(cell["at"])] = cell["to"]["block"]
    return cells


def assert_stale(ae, site, inputs, name):
    """Planning refuses for the named element alone, which needs a solve again."""
    event = run(ae, site, "plan", *inputs, expect=1)[-1]
    assert event["event"] == "refused", event
    found = [(one["code"], one["cause"], one["name"]) for one in event["findings"]]
    assert found == [("AE3005", "stale", name)], event["findings"]


def solve_and_accept(ae, site, inputs, designs):
    """Solve what is pending and accept each answer. `designs` gives the design file and the solved
    member of each element."""
    results = solve_stale(ae, site, inputs)
    assert sorted(results) == sorted(designs), results
    for name, result in results.items():
        design, member = designs[name]
        accept_solution(site, result, name, member, design)


def check_the_library_alone(runtime, component, earthworks):
    """A new site that adds the component gets the library, locked under the component's id. The
    library binds with no design of the site's own, and a site that declares an element with the
    name of one of the library's is told so."""
    ae = runtime / "ae"
    with tempfile.TemporaryDirectory() as folder:
        site = Path(folder).resolve()
        written = world_file(ROOT / "fixture").read_text()
        alone = re.sub(r"uses = \[.*\]", "uses = []", written)
        place(site, WORLD_FILE, alone)
        add_design(site, assembly_file(ROOT / "fixture"))
        jars = (validate_runtime(runtime), earthworks, component)
        files = [argument for jar in jars for argument in ("--file", str(jar))]
        run(ae, site, "component", "add", *files)

        stored = files_under(locked_library(site))
        assert stored == files_under(LIBRARY), sorted(stored)
        inputs = selectors(site)
        assert plan(ae, site, inputs) == {}

        for name in DESIGNS:
            add_design(site, LIBRARY / name)
            run(ae, site, "fmt", "--check", (assembly(site) / name).relative_to(site).as_posix())
            (assembly(site) / name).unlink()

        place(site, WORLD_FILE, alone.replace("uses = []", 'uses = ["urban_infrastructure"]'))
        (assembly(site) / "mine.ae").write_text("bridge_type std_piers {\n  abutment = anchorage\n}\n")
        event = run(ae, site, "plan", *inputs, expect=1)[-1]
        found = sorted(
            (one["code"], one["cause"], one["name"], Path(one["path"]).name)
            for one in event["findings"]
        )
        duplicate = ("AE2005", "duplicate_name", "std_piers")
        assert found == [(*duplicate, "bridges.ae"), (*duplicate, "mine.ae")], event["findings"]


def check_a_new_bridge(runtime, target):
    """A structure that carries a road and names std_bents solves: two legs stand at the edges of
    the deck under a crosshead, halfway along."""
    ae = runtime / "ae"
    with private_site(target) as site:
        for name in ("post.ae", "structure.ae", "types.ae"):
            (assembly(site) / name).unlink()
        (assembly(site) / "road.ae").write_text(HIGH_ROAD)
        (assembly(site) / "bridge.ae").write_text(BENT_BRIDGE)
        inputs = inputs_with_the_kit_blocks(site)
        solve_and_accept(
            ae, site, inputs, {"road": ("road.ae", ROAD_FILES), "b": ("bridge.ae", STRUCTURE_FILES)}
        )
        cells = plan(ae, site, inputs)["b"]

        roles = shipped_kits.read("plain_stone").roles
        block = {role: shipped_kits.block_of(string)[0] for role, string in roles.items()}
        middle = (15, 16)
        # The abutments under the two ends of the deck, and the bent: a footing under each leg, the
        # legs at the two edges of the deck and the crosshead across it.
        expected = {
            (x, y, z): block["leg"]
            for x in (3, 28)
            for y in range(BED + 1, -52)
            for z in range(11, 16)
        }
        expected.update({
            (x, BED + 1, z): block["footing"] for x in range(14, 18) for z in range(10, 17)
        })
        expected.update({
            (x, y, z): block["leg"]
            for x in middle
            for y in range(BED + 2, -54)
            for z in (11, 12, 14, 15)
        })
        expected.update(
            {(x, y, z): block["cap"] for x in middle for y in (-54, -53) for z in range(11, 16)}
        )
        assert cells == expected, sorted(
            (at, cells.get(at), expected.get(at))
            for at in cells.keys() | expected.keys()
            if cells.get(at) != expected.get(at)
        )[:8]


def check_a_copied_type(runtime, target):
    """A copy of std_arch, renamed, builds what std_arch builds. Changing its rise changes the
    structure that names it and leaves the one that names std_arch current."""
    ae = runtime / "ae"
    with private_site(target) as site:
        for name in ("post.ae", "road.ae", "structure.ae", "types.ae"):
            (assembly(site) / name).unlink()
        design = assembly(site) / "arches.ae"
        structures = arch("near", "std_arch", 7) + arch("far", "std_arch", 23)
        design.write_text(structures)
        inputs = inputs_with_the_kit_blocks(site)
        solved = {name: ("arches.ae", STRUCTURE_FILES) for name in ("near", "far")}
        solve_and_accept(ae, site, inputs, solved)
        original = plan(ae, site, inputs)

        library = (locked_library(site) / "bridges.ae").read_text()
        copy = re.search(r"(?ms)^bridge_type std_arch \{$.*?^\}\n", library)[0]
        copy = copy.replace("std_arch", "my_arch")
        structures = arch("near", "std_arch", 7) + arch("far", "my_arch", 23)
        design.write_text(structures + copy)
        assert_stale(ae, site, inputs, "far")
        solve_and_accept(ae, site, inputs, {"far": ("arches.ae", STRUCTURE_FILES)})
        assert plan(ae, site, inputs) == original

        # The rib and the crown it carries the beams on rise together.
        assert copy.count("share_middle = 1/5") == 2
        design.write_text(structures + copy.replace("share_middle = 1/5", "share_middle = 1/4"))
        assert_stale(ae, site, inputs, "far")
        solve_and_accept(ae, site, inputs, {"far": ("arches.ae", STRUCTURE_FILES)})
        changed = plan(ae, site, inputs)
        assert changed["near"] == original["near"]
        assert max(y for _, y, _ in changed["far"]) > max(y for _, y, _ in original["far"])


LIBRARY_CHECKS = (check_a_new_bridge, check_a_copied_type)
