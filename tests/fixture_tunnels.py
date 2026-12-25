"""Plan two tunnel types that the built-in ones cannot write: a portal drawn from a kit section and
lights along both walls.

Each is solved by the test tunnel on a path of its own, above the flat ground, so the plan has no
finding only where the portals hold the tunnel up.
"""

import shutil

from fixture_acceptance import accept_solution
from fixture_ae import solve_stale
from fixture_capture import planned_cells, save_capture
from fixture_publication import private_site
from fixture_runtime import ROOT, validate_runtime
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
            if (y, z) == (LINE + 4, LIT_Z + across) and block == "lamp minecraft:glowstone"
        }
        assert lit == {FIRST, FIRST + 8, LAST}, (across, sorted(lit))
        assert cells[FIRST + 1, LINE + 4, LIT_Z + across] == "body minecraft:stone_bricks"


def verify_tunnel_types(runtime, target):
    """The two types load, their tunnels solve and the Engine plans both with no finding."""
    validate_runtime(runtime)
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
