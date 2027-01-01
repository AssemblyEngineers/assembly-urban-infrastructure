"""Install the pinned components into an offline site, then solve and plan it with the runtime."""

import functools
import json
from pathlib import Path
import shutil
import sys
import tempfile

from fixture_acceptance import STRUCTURE_FILES, accept_solution, solved_payload
from fixture_beside import BESIDE_CHECKS
from fixture_bridge import BRIDGE_CHECKS
from fixture_buried import BURIED_CHECKS
from fixture_long_gate import LONG_GATE_CHECKS
from fixture_long_spans import LONG_SPAN_CHECKS
from fixture_ae import run, selectors, solve_stale
from fixture_capture import AIR, planned_cells
from fixture_carried import CARRIED_CHECKS
from fixture_conduits import CONDUIT_CHECKS
from fixture_covered import COVERED_CHECKS
from fixture_crossed import CROSSED_CHECKS
from fixture_culverts import CULVERT_CHECKS
from fixture_dependents import DEPENDENT_CHECKS
from fixture_ends import ENDS_CHECKS
from fixture_everything import EVERYTHING_CHECKS
from fixture_falls import FALL_CHECKS
from fixture_fixtures import FIXTURE_CHECKS
from fixture_fixtures_earthwork import FIXTURE_EARTHWORK_CHECKS
from fixture_first_bridge import FIRST_BRIDGE_CHECKS
from fixture_guides import GUIDE_CHECKS
from fixture_java import light_runtime
from fixture_joins import JOIN_CHECKS
from fixture_kits import KIT_CHECKS, no_kit_block_falls
from fixture_library import LIBRARY_CHECKS, check_the_library_alone
from fixture_locks import LOCK_CHECKS
from fixture_parallel import run_checks
from fixture_publication import private_site, staging_site
from fixture_road import ROAD_FILES, check_deck, check_formation
from fixture_runtime import ROOT, RuntimeRefused, sha, validate_runtime
from fixture_staleness import STALENESS_CHECKS
from fixture_steps import STEP_CHECKS
from fixture_structure import STRUCTURE_CHECKS
from fixture_support_trials import TRIAL_CHECKS
from fixture_survey import COPY_STYLE_CHECKS
from fixture_take_out import TAKE_OUT_CHECKS
from fixture_tunnel_guard import TUNNEL_GUARD_CHECKS
from fixture_tunnel_moves import MOVED_TUNNEL_CHECKS
from fixture_tunnel_decks import DECK_CHECKS
from fixture_tunnel_roads import ROAD_TUNNEL_CHECKS
from fixture_tunnel_slants import TUNNEL_SLANT_CHECKS
from fixture_tunnels import TUNNEL_CHECKS, verify_tunnel_types
from fixture_tunnel_trial import TUNNEL_TRIAL_CHECKS
from fixture_turned import TURNED_CHECKS
from fixture_unplanned import UNPLANNED_CHECKS
from fixture_viaduct import VIADUCT_CHECKS
from fixture_wall import WALL_CHECKS
from fixture_wall_gate import WALL_GATE_CHECKS
from fixture_wall_water import WALL_WATER_CHECKS
from fixture_walls import WALL_KIND_CHECKS
from fixture_weir_pools import POOL_CHECKS
from fixture_weirs import WEIR_CHECKS
from fixture_world import LOCK, add_design, assembly, assembly_file, state, world_file
from type_goldens import TYPE_CHECKS

FIXTURE = ROOT / "fixture"
STONE = {"block": "minecraft:stone", "properties": {}}
# The design file and the solved members of each element that the post and road check accepts.
ELEMENTS = {
    "post": ("post.ae", "column"),
    "road": ("road.ae", ROAD_FILES),
    "over": ("structure.ae", STRUCTURE_FILES),
}
# The structure that check keeps: nothing else is under the road where it crosses the valley.
OVER = """test_structure over {
  carries = road
  width = 3
}
"""
# Edits no deck can be laid from: what road.ae writes, what replaces it and the solve's reason.
ROAD_EDITS = (
    ("radius = [4, 0, 0]", "radius = [4, 0]", "one radius for each corner between its ends: 3, not 2"),
    ("radius = [4, 0, 0]", "radius = [9, 0, 0]", "A radius is too large"),
    ("width = 3", "width = 4", "an odd number of at least 3, not 4"),
    (
        "[[3, -60, 13], [3, -60, 3], [8, -60, 3], [26, -57, 3], [30, -57, 3]]\n  radius = [4, 0, 0]",
        "[[4, -60, 6], [7, -60, 3], [7, -60, 9], [5, -60, 6], [5, -60, 12]]\n  radius = [1, 1, 0]",
        "folds back on itself at corner 4",
    ),
    (
        "[[3, -60, 13], [3, -60, 3], [8, -60, 3], [26, -57, 3], [30, -57, 3]]\n"
        "  radius = [4, 0, 0]\n  width = 3",
        "[[5, -60, 5], [25, -60, 5], [25, -60, 7]]\n  radius = [0]\n  width = 9",
        "A deck this wide cannot be laid along the line.",
    ),
)


def add_components(runtime, site, jars, expect=0):
    files = [argument for jar in jars for argument in ("--file", str(jar))]
    return run(runtime / "ae", site, "component", "add", *files, expect=expect)


def check_lock(site, jars):
    """The lock names exactly the requested jars, and the site holds their bytes."""
    expected = {name: "sha256:" + sha(jar.read_bytes()) for name, jar in jars.items()}
    locked = json.loads((site / LOCK).read_text()).get("components")
    if locked != expected:
        raise ValueError(f"The component lock does not match the requested jars: {locked}")
    for name, fingerprint in expected.items():
        digest = fingerprint.removeprefix("sha256:")
        if sha((state(site) / "components" / (digest + ".jar")).read_bytes()) != digest:
            raise ValueError(f"The installed {name} component differs from the requested jar")


def install(runtime, target, component, earthworks, post, road, structure, walls, *dependents):
    """Publish the fixture site once the real loader has accepted every component.

    The loader holds each component to the bytecode allow-list as it adds it, so a forbidden class
    in this component's Engine part fails here.
    """
    jars = {
        "vanilla_1_20_1": validate_runtime(runtime),
        "earthworks": earthworks,
        "urban_infrastructure": component,
        "postfixture": post,
        "roadfixture": road,
        "structurefixture": structure,
        "walltunnelfixture": walls,
    }
    jars.update(zip(("lanefixture", "pennantfixture"), dependents))
    with staging_site(target) as site:
        add_design(site, world_file(FIXTURE))
        for name in ("assembly.ae", "settings.ae", "types.ae", "post.ae", "road.ae", "structure.ae"):
            add_design(site, assembly(FIXTURE) / name)
        shutil.copytree(assembly(FIXTURE) / "data", assembly(site) / "data")
        add_components(runtime, site, jars.values())
        check_lock(site, jars)
        selectors(site)
    print("fixture site", target)


def post_cells(height):
    """The design's two stone posts standing on the dirt, in plan order: by height, then by x."""
    return [
        {
            "at": [x, y, 7],
            "kind": "write",
            "from": AIR,
            "to": STONE,
            "owner": {"element": "post", "role": "postfixture:post"},
        }
        for y in range(-60, -60 + height)
        for x in (7, 9)
    ]


def assert_waits_for_solve(ae, site, inputs, pending, blocked=()):
    """Planning refuses until each pending element, by name, is solved for the given cause. The
    blocked ones wait for an element they name."""
    event = run(ae, site, "plan", *inputs, expect=1)[-1]
    assert event["event"] == "refused" and event["reason"] == "needs_solve", event
    found = {
        finding["name"]: (finding["code"], finding["cause"], finding["standing"])
        for finding in event["findings"]
    }
    expected = {name: ("AE3005", cause, "pending") for name, cause in pending.items()}
    expected.update({name: ("AE3003", "dependency", "pending") for name in blocked})
    assert found == expected and len(event["findings"]) == len(expected), event["findings"]


def assert_plan(ae, site, inputs, height):
    """Plan with no findings, and give the road's deck by column."""
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event
    plan = site / event["path"]
    manifest = json.loads((plan / "manifest.json").read_bytes())
    assert manifest["blocking"] is False, manifest

    cells = planned_cells(plan)
    deck = [cell for cell in cells if cell["owner"]["element"] == "road"]
    posts = [cell for cell in cells if cell["owner"]["element"] == "post"]
    assert posts == post_cells(height), posts
    return check_deck(deck)


def assert_bad_road_waits_for_solve(ae, site, inputs):
    """A road with an accepted formation, edited into members no deck can be laid from, asks to be
    solved again, and the solve says why."""
    design = assembly(site) / "road.ae"
    accepted = design.read_text()
    one = ("road", "--component", "roadfixture", "--solver", "formation")
    for written, edit, reason in ROAD_EDITS:
        assert written in accepted, written
        design.write_text(accepted.replace(written, edit))
        assert_waits_for_solve(ae, site, inputs, {"road": "stale"}, blocked=["over"])
        result = run(ae, site, "solve", *one, *inputs, expect=1)[-1]["result"]
        assert result["outcome"] == "stopped", result
        assert reason in result["report"]["summary"], result
    design.write_text(accepted)


def verify_solve_and_plan(runtime, target):
    """The post, the road and the structure that carries the road are pending, solved by the real
    workers, accepted and planned.

    The first round solves every stale element at once. The second edits the design and names the
    one element, so both forms of `ae solve` run against the published site. The test structures
    have a check of their own, and `over` alone stays here.
    """
    ae = runtime / "ae"
    with private_site(target) as site:
        (assembly(site) / "structure.ae").write_text(OVER)
        inputs = selectors(site)
        absent = {"post": "absent", "road": "absent"}
        assert_waits_for_solve(ae, site, inputs, absent, blocked=["over"])
        results = solve_stale(ae, site, inputs)
        assert sorted(results) == ["over", "post", "road"], results
        for name, result in results.items():
            design, members = ELEMENTS[name]
            accept_solution(site, result, name, members, design)
        assert solved_payload(site, "post", "column") == b"\x01\x02"
        deck = assert_plan(ae, site, inputs, height=2)
        check_formation(solved_payload(site, "road", "formation"), deck)

        design = assembly(site) / "post.ae"
        text = design.read_text()
        edited = text.replace("height = 2", "height = 3")
        assert edited != text, text
        design.write_text(edited)
        assert_waits_for_solve(ae, site, inputs, {"post": "stale"})
        one = ("post", "--component", "postfixture", "--solver", "column")
        accept_solution(site, run(ae, site, "solve", *one, *inputs)[-1]["result"], "post", "column")
        assert solved_payload(site, "post", "column") == b"\x01\x03"
        assert_plan(ae, site, inputs, height=3)
        assert_bad_road_waits_for_solve(ae, site, inputs)
    print("solved and planned the fixture kinds")


def verify_type_names(runtime, target):
    """The Engine checks the names a type gives to its own records, and leaves those of the kit."""
    ae = runtime / "ae"
    edits = (
        ("{ part = pier at = 0", "{ part = not_in_a_kit at = 0", []),
        ("follows = pier", "follows = peir", [("AE2520", "undefined_name")]),
        ("from = tower to = tower", "from = towr to = tower", [("AE2520", "undefined_name")]),
        (
            "{ name = high side = right up = -2 }",
            "{ name = high side = right up = -2 }, { name = high side = left }",
            [("AE2520", "duplicate_name")] * 2,
        ),
    )
    with private_site(target) as site:
        for name in ("post.ae", "road.ae", "structure.ae"):
            (assembly(site) / name).unlink()
        types = assembly(site) / "types.ae"
        written = types.read_text()
        inputs = selectors(site)
        for old, new, wanted in edits:
            assert old in written, old
            types.write_text(written.replace(old, new, 1))
            event = run(ae, site, "plan", *inputs, expect=1 if wanted else 0)[-1]
            found = [(finding["code"], finding["cause"]) for finding in event["findings"]]
            assert found == wanted, event
    print("checked the names in the structure types")


def verify_earthwork_follows_road(runtime, target):
    """An earthwork that lists the road in `fits` solves after it, in one `ae solve --stale`."""
    ae = runtime / "ae"
    with private_site(target) as site:
        (assembly(site) / "post.ae").unlink()
        (assembly(site) / "structure.ae").unlink()
        add_design(site, assembly(FIXTURE) / "grade.ae")
        results = solve_stale(ae, site, selectors(site))
        assert list(results) == ["road", "grade"], list(results)
        assert all(result["outcome"] == "done" for result in results.values()), results
    print("solved an earthwork after the road it fits")


def verify_allow_list(runtime, component, earthworks, forbidden):
    """The loader refuses a build of the fixture component that reads a clock, and locks nothing."""
    pack = validate_runtime(runtime)
    with tempfile.TemporaryDirectory() as folder:
        site = Path(folder)
        add_design(site, world_file(FIXTURE))
        add_design(site, assembly_file(FIXTURE))
        jars = (pack, earthworks, component, forbidden)
        event = add_components(runtime, site, jars, expect=1)[-1]
        assert event["event"] == "refused", event
        (finding,) = event["findings"]
        assert (finding["code"], finding["cause"], finding["name"]) == (
            "AE8006",
            "unlisted_class",
            "postfixture",
        ), finding
        assert 'in "fixture.post.Material": "java.lang.System"' in finding["message"], finding
        assert not (site / LOCK).exists()
    print("allow-list refusal:", finding["message"])


def verify(runtime, target, component, earthworks, forbidden):
    validate_runtime(runtime)
    on_the_site = (
        # The groups that hold the slowest checks come first, so that none of those runs on alone at
        # the end.
        *TYPE_CHECKS,
        *STALENESS_CHECKS,
        *STRUCTURE_CHECKS,
        *EVERYTHING_CHECKS,
        *LONG_SPAN_CHECKS,
        *LONG_GATE_CHECKS,
        *COPY_STYLE_CHECKS,
        *GUIDE_CHECKS,
        *KIT_CHECKS,
        *BRIDGE_CHECKS,
        *BESIDE_CHECKS,
        *FALL_CHECKS,
        *CROSSED_CHECKS,
        *COVERED_CHECKS,
        *STEP_CHECKS,
        *VIADUCT_CHECKS,
        *FIXTURE_CHECKS,
        *FIXTURE_EARTHWORK_CHECKS,
        *CARRIED_CHECKS,
        *ENDS_CHECKS,
        *WALL_CHECKS,
        *WALL_KIND_CHECKS,
        *TUNNEL_CHECKS,
        *ROAD_TUNNEL_CHECKS,
        *DECK_CHECKS,
        *MOVED_TUNNEL_CHECKS,
        *TUNNEL_SLANT_CHECKS,
        *TUNNEL_GUARD_CHECKS,
        *WALL_WATER_CHECKS,
        *BURIED_CHECKS,
        *LOCK_CHECKS,
        *CULVERT_CHECKS,
        *TAKE_OUT_CHECKS,
        *TURNED_CHECKS,
        *WALL_GATE_CHECKS,
        *WEIR_CHECKS,
        *POOL_CHECKS,
        *CONDUIT_CHECKS,
        *JOIN_CHECKS,
        *LIBRARY_CHECKS,
        *DEPENDENT_CHECKS,
        *TRIAL_CHECKS,
        *TUNNEL_TRIAL_CHECKS,
        *UNPLANNED_CHECKS,
        *FIRST_BRIDGE_CHECKS,
        verify_solve_and_plan,
        verify_type_names,
        verify_earthwork_follows_road,
        verify_tunnel_types,
    )
    with light_runtime(runtime) as light:
        run_checks(
            [
                *(functools.partial(check, light, target) for check in on_the_site),
                # These read or install the runtime of the pin, so they take that one itself.
                functools.partial(no_kit_block_falls, runtime, target),
                functools.partial(check_the_library_alone, runtime, component, earthworks),
                functools.partial(verify_allow_list, runtime, component, earthworks, forbidden),
            ]
        )


if __name__ == "__main__":
    command, *args = sys.argv[1:]
    commands = {"install": install, "verify": verify}
    if command not in commands:
        raise SystemExit("expected install or verify")
    try:
        commands[command](*map(Path, args))
    except RuntimeRefused as refusal:
        raise SystemExit(str(refusal))
