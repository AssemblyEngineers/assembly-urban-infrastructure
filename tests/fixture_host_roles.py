"""Read actual solved hosts from a second component, independently of the host's own plan."""

from pathlib import Path
import sys

from fixture_acceptance import accept_solution, solved_payload
from fixture_ae import run
from fixture_bridge import BRIDGE_FILES, own, selectors, solve_and_accept
from fixture_capture import planned_cells
from fixture_publication import private_site
from fixture_wall_water import Wet
from fixture_walls import shaped
from fixture_weirs import stepped, terraces, weir_design
from fixture_world import assembly, world_file
from shipped_kits import KITS


def probe(ae, site, inputs, host, omit_envelope=False):
    """The probe has its own solved file. It records every lowered cell and adds no blocks."""
    omit = "omit_envelope = yes" if omit_envelope else ""
    (assembly(site) / "probe.ae").write_text(f"host_probe reader {{ source = {host} {omit} }}\n")
    result = run(ae, site, "solve", "reader", "--component", "lanefixture",
                 "--solver", "inspect", *inputs)[-1]["result"]
    assert result["outcome"] == "done", result
    accept_solution(site, result, "reader", "solved", "probe.ae")
    data = solved_payload(site, "reader", "solved")
    assert data[0] == 1
    cells, waterway = {}, set()
    for row in data[65:].decode().splitlines():
        x, y, z, role, *state = row.split()
        at = (int(x), int(y), int(z))
        assert at not in cells and at not in waterway, row
        if role == "waterway":
            waterway.add(at)
        else:
            block, *properties = state
            cells[at] = (role, {"block": block, "properties": dict(
                prop.split("=", 1) for prop in properties)})
    return cells, waterway


def bridge_with_caller_roles(runtime, target):
    """Compare each position, role and full block state against what the bridge itself writes."""
    from fixture_dependents import use

    ae = runtime / "ae"
    with private_site(target) as site:
        # The plan connects walls after lowering. Use solid parapets so every property can be
        # compared directly, including those of the slab curbs.
        kit = (KITS / "plain_stone.aekit").read_text()
        kit = kit.replace("kit plain_stone {", "kit solid {").replace(
            'parapet = "minecraft:stone_brick_wall"', 'parapet = "minecraft:stone_bricks"')
        (assembly(site) / "data/kits/solid.aekit").write_text(kit)
        use(site, "lanefixture", own("arch", 16, "type = std_bents", 'kit = "kits/solid.aekit"'))
        inputs = selectors(site)
        solve_and_accept(ae, site, inputs, {"arch": ("design.ae", BRIDGE_FILES)})
        cells, waterway = probe(ae, site, inputs, "arch")
        assert not waterway
        event = run(ae, site, "plan", *inputs)[-1]
        assert event["event"] == "finished", event
        expected = {}
        for record in planned_cells(site / event["path"]):
            owner = record["owner"]
            if owner and owner["element"] == "arch":
                role = owner["role"].replace("urban_infrastructure:", "lanefixture:")
                role = role.replace("lanefixture:surface", "lanefixture:deck")
                expected[tuple(record["at"])] = (role, record["to"])
        assert cells.keys() == expected.keys(), cells.keys() ^ expected.keys()
        for at, part in cells.items():
            assert part == expected[at], (at, part, expected[at])
        assert {role for role, _ in cells.values()} >= {
            "lanefixture:deck", "lanefixture:body", "lanefixture:edge"}
        print(f"Bridge: {len(cells)} lowered cells matched the plan, including the sweep.")


def waterway_without_envelope(runtime, target):
    """A real weir keeps its waterway separate even when the reader supplies no envelope role."""
    capture, box = shaped((4, 4), terraces, stepped)
    with private_site(target) as site:
        case = Wet(runtime / "ae", site, capture, box)
        settings = world_file(site)
        settings.write_text(settings.read_text().replace(
            '"roadfixture"]', '"roadfixture", "lanefixture"]'))
        case.write("weirs.ae", weir_design(32), ("spill",))
        case.solve()
        cells, waterway = probe(case.ae, site, case.inputs, "spill", omit_envelope=True)
        assert cells and waterway and cells.keys().isdisjoint(waterway)
        assert all(role.startswith("lanefixture:") for role, _ in cells.values())
        assert probe(case.ae, site, case.inputs, "spill") == (cells, waterway)
        print(f"Weir: {len(cells)} lowered cells and {len(waterway)} separate waterway cells.")


if __name__ == "__main__":
    runtime, target = map(Path, sys.argv[1:])
    bridge_with_caller_roles(runtime, target)
    waterway_without_envelope(runtime, target)
