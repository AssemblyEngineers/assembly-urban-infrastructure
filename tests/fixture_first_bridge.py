"""The designs that docs/reference.md and docs/your-own-type.md tell a builder to write, as written
there.

Each is read out of the page, solved and planned on the practice valley that the reference's
commands make: the first bridge with its earthwork, the same bridge two blocks wider, the same
bridge after the change that the reference makes, each whole type of the page on it, with the stop
that the page quotes for the first of them, and the page's bridges for the three structures nobody
planned for.
"""

import functools
import json
import re
import shutil

from fixture_acceptance import accept_solution
from fixture_ae import run, solve_stale
from fixture_bridge import BRIDGE_FILES
from fixture_capture import save_capture
from fixture_parallel import on_private_site
from fixture_runtime import ROOT
from fixture_world import ASSEMBLY, assembly, assembly_file, assembly_text, mark, state, world_file
from proof import terrain
import shipped_kits

UNPLANNED = ROOT / "fixture/unplanned"
# The copy of std_piers, which the page says does not stand in this river.
STOPS = "wide_piers 0"
# The one after it, whose summary the page quotes.
WARNS = "wide_piers 1"


def blocks(page, start):
    """The `text` blocks of a page that begin with `start`, in the order the page has them."""
    text = (ROOT / page).read_text()
    found = [
        block for block in re.findall(r"^```text\n(.*?)^```$", text, re.MULTILINE | re.DOTALL)
        if block.startswith(start)
    ]
    assert found, (page, start)
    return found


def first_design():
    return blocks("docs/reference.md", "bridge river_bridge {")[0]


def with_type(name):
    design = first_design()
    assert "type = std_arch" in design, design
    return design.replace("type = std_arch", "type = " + name)


def unplanned(name, type_name):
    """The bridge the page draws for a type of `fixture/unplanned`, and that type's file."""
    page = "docs/your-own-type.md"
    bridge, = [one for one in blocks(page, "bridge ") if f"type = {type_name}\n" in one]
    types = (UNPLANNED / (name + ".ae")).read_text().split("\nbridge ")[0]
    return types, bridge


def changed_type():
    """The type that the reference's "Change it" step tells the reader to set."""
    name, = re.findall(
        r"change `type = std_arch` to\s+`type = (\w+)`", (ROOT / "docs/reference.md").read_text())
    return name


def cases():
    """Each design to plan, by name: what goes into types.ae and into bridge.ae."""
    wider = first_design().replace("width = 5", "width = 7")
    assert wider != first_design(), wider
    found = {
        "first": ("", first_design()), "wider": ("", wider),
        "changed": ("", with_type(changed_type()))}
    for at, types in enumerate(blocks("docs/your-own-type.md", "bridge_type ")):
        name = types.split()[1]
        found[f"{name} {at}"] = (types, with_type(name))
    earthwork = first_design()[first_design().index("earthwork "):]
    for name, type_name in (("covered", "covered_rafters"), ("fan", "stayed_fan")):
        types, bridge = unplanned(name, type_name)
        found[name] = (types, bridge + "\n" + earthwork)
    found["buttress"] = unplanned("buttress", "buttressed_walk")
    return found


def practice_valley():
    """A flat world after the reference's commands: bedrock, two layers of dirt, one of grass, and
    what each command fills."""
    land = terrain.Land(4, 2)
    for x, z in land.columns():
        land.column(x, z, -64, -64, terrain.BEDROCK)
        land.column(x, z, -63, -62, terrain.DIRT)
        land.column(x, z, -61, -61, terrain.GRASS)
    contents = {
        "stone": terrain.STONE, "grass_block": terrain.GRASS, "water": terrain.SOURCE}
    commands = blocks("docs/reference.md", "/fill ")[0].splitlines()
    for command in commands:
        _, *numbers, block = command.split()
        x, y, z, to_x, to_y, to_z = map(int, numbers)
        land.fill((x, to_x), (y, to_y), (z, to_z), contents[block.removeprefix("minecraft:")])
    return land


def created():
    """The assembly's file as the reference's `ae world create` writes it."""
    found, = re.findall(
        r"^ae world create river_crossing --assembly (\w+) --dimension (\S+) \\\n"
        r"\s+--min (\S+) --max (\S+)$",
        (ROOT / "docs/reference.md").read_text(), re.MULTILINE)
    name, dimension, low, high = found
    assert name == ASSEMBLY, found
    low, high = ("[" + ", ".join(corner.split(",")) + "]" for corner in (low, high))
    return assembly_text(f"{{ min = {low} max = {high} }}", dimension)


def prepare(site, types, design):
    """The reference's world with one of the designs, on a valley with a river along z. Gives the
    arguments that name its capture."""
    for file in assembly(site).glob("*.ae"):
        if file.is_file():
            file.unlink()
    shutil.rmtree(assembly(site) / "data/solved", ignore_errors=True)
    world_file(site).write_text(blocks("docs/reference.md", "world river_crossing {")[0])
    mark(site, "river_crossing")
    assembly_file(site).write_text(created())
    (assembly(site) / "types.ae").write_text(types)
    (assembly(site) / "bridge.ae").write_text(design)
    (assembly(site) / "data/kits").mkdir(parents=True, exist_ok=True)
    shutil.copy(UNPLANNED / "data/kits/timber.aekit", assembly(site) / "data/kits/timber.aekit")
    snapshot = practice_valley().snapshot()
    registry = terrain.registry(snapshot)
    registry["blocks"] |= shipped_kits.registry()
    return (
        "--registry", save_capture(state(site) / "registry", registry),
        "--snapshot", save_capture(state(site) / "snapshots", snapshot))


def plans(name, ae, site):
    types, design = cases()[name]
    inputs = prepare(site, types, design)
    if name == STOPS:
        event = run(ae, site, "solve", "--stale", *inputs, expect=1)[-1]
        said = [stop["reason"] + "\n" for stop in event["result"]["report"]["stops"]]
        assert said == blocks("docs/your-own-type.md", "The bridge river_bridge has no"), said
        print("stopped as the page says:", name)
        return
    results = solve_stale(ae, site, inputs)
    declared = re.findall(r"^(bridge|earthwork) (\w+) \{", design, re.MULTILINE)
    assert sorted(results) == sorted(element for _, element in declared), results
    kinds = {element: kind for kind, element in declared}
    if name == WARNS:
        said, = blocks("docs/your-own-type.md", '"summary":"')
        saved = (state(site) / "jobs" / results["river_bridge"]["job"] / "result.json").read_text()
        assert said.removesuffix(" ...\n") in saved, saved
    if name == "fan":
        assert "stands at station" in results["river_bridge"]["report"]["summary"], results
    # In the order the jobs ran, which is the order the bridge's store takes its files.
    for element, result in results.items():
        assert result["outcome"] == "done", (name, element, result)
        files = BRIDGE_FILES if kinds[element] == "bridge" else "solved"
        accept_solution(site, result, element, files, "bridge.ae")
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished", (name, event)
    manifest = json.loads((site / event["path"] / "manifest.json").read_bytes())
    assert manifest["blocking"] is False, (name, event["findings"])
    print("planned a design of the pages:", name)


FIRST_BRIDGE_CHECKS = tuple(
    on_private_site(functools.partial(plans, name)) for name in cases())
