"""Install the pinned components into an offline site, then solve and plan it with the runtime."""

import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

from fixture_acceptance import accept_solution, solved_payload
from fixture_capture import AIR, planned_cells, world
from fixture_publication import private_site, staging_site
from fixture_road import check_deck, check_formation
from fixture_runtime import ROOT, RuntimeRefused, sha, validate_runtime

FIXTURE = ROOT / "fixture"
STONE = {"block": "minecraft:stone", "properties": {}}
# The solved data file member of each fixture element.
MEMBERS = {"post": "column", "road": "formation", "grade": "solved"}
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


def run(ae, site, *args, expect=0):
    result = subprocess.run(
        [str(ae), "--json", *args],
        cwd=site,
        capture_output=True,
        text=True,
        timeout=120,
        check=False,
    )
    # A launcher that never starts also exits 1, and says why on stderr alone.
    if result.returncode != expect or not result.stdout.strip():
        raise AssertionError(
            f"{args}: wanted {expect} and events, got {result.returncode}\n"
            f"{result.stdout}\n{result.stderr}"
        )
    return [json.loads(line) for line in result.stdout.splitlines()]


def selectors(site):
    registry, snapshot = world(site)
    return ("--registry", registry, "--snapshot", snapshot)


def add_components(runtime, site, jars, expect=0):
    files = [argument for jar in jars for argument in ("--file", str(jar))]
    return run(runtime / "ae", site, "component", "add", *files, expect=expect)


def check_lock(site, jars):
    """The lock names exactly the requested jars, and the site holds their bytes."""
    expected = {name: "sha256:" + sha(jar.read_bytes()) for name, jar in jars.items()}
    locked = json.loads((site / "ae.lock").read_text()).get("components")
    if locked != expected:
        raise ValueError(f"The component lock does not match the requested jars: {locked}")
    for name, fingerprint in expected.items():
        digest = fingerprint.removeprefix("sha256:")
        if sha((site / ".ae/components" / (digest + ".jar")).read_bytes()) != digest:
            raise ValueError(f"The installed {name} component differs from the requested jar")


def install(runtime, target, component, earthworks, post, road):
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
    }
    with staging_site(target) as site:
        for name in ("site.ae", "settings.ae", "types.ae", "post.ae", "road.ae"):
            shutil.copyfile(FIXTURE / name, site / name)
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


def assert_waits_for_solve(ae, site, inputs, pending):
    """Planning refuses until each pending element, by name, is solved for the given cause."""
    event = run(ae, site, "plan", *inputs, expect=1)[-1]
    assert event["event"] == "refused" and event["reason"] == "needs_solve", event
    found = {
        finding["name"]: (finding["code"], finding["cause"], finding["standing"])
        for finding in event["findings"]
    }
    expected = {name: ("AE3005", cause, "pending") for name, cause in pending.items()}
    assert found == expected and len(event["findings"]) == len(pending), event["findings"]


def assert_plan(ae, site, inputs, height):
    """Plan with no findings, and give the road's deck by column."""
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event
    plan = site / event["path"]
    manifest = json.loads((plan / "manifest.json").read_bytes())
    assert manifest["blocking"] is False, manifest

    cells = planned_cells(plan)
    deck = [cell for cell in cells if cell["owner"]["element"] == "road"]
    posts = [cell for cell in cells if cell["owner"]["element"] != "road"]
    assert posts == post_cells(height), posts
    return check_deck(deck)


def solve_stale(ae, site, inputs):
    """Solve every pending element, and give each result by element name in the order they ran."""
    events = run(ae, site, "solve", "--stale", *inputs)
    assert events[-1]["event"] == "finished", events[-1]
    names = [event["element"] for event in events if event["event"] == "job"]
    return dict(zip(names, events[-1]["review"], strict=True))


def assert_bad_road_waits_for_solve(ae, site, inputs):
    """A road with an accepted formation, edited into members no deck can be laid from, asks to be
    solved again, and the solve says why."""
    design = site / "road.ae"
    accepted = design.read_text()
    one = ("road", "--component", "roadfixture", "--solver", "formation")
    for written, edit, reason in ROAD_EDITS:
        assert written in accepted, written
        design.write_text(accepted.replace(written, edit))
        assert_waits_for_solve(ae, site, inputs, {"road": "stale"})
        result = run(ae, site, "solve", *one, *inputs, expect=1)[-1]["result"]
        assert result["outcome"] == "stopped", result
        assert reason in result["report"]["summary"], result
    design.write_text(accepted)


def verify_solve_and_plan(runtime, target):
    """The fixture kinds are pending, solved by the real workers, accepted and planned.

    The first round solves every stale element at once. The second edits the design and names the
    one element, so both forms of `ae solve` run against the published site.
    """
    ae = runtime / "ae"
    with private_site(target) as site:
        inputs = selectors(site)
        assert_waits_for_solve(ae, site, inputs, {"post": "absent", "road": "absent"})
        results = solve_stale(ae, site, inputs)
        assert sorted(results) == ["post", "road"], results
        for name, result in results.items():
            accept_solution(site, result, name, MEMBERS[name])
        assert solved_payload(site, "post", "column") == b"\x01\x02"
        deck = assert_plan(ae, site, inputs, height=2)
        check_formation(solved_payload(site, "road", "formation"), deck)

        design = site / "post.ae"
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
        ("{ part = pier every = 8", "{ part = not_in_a_kit every = 8", []),
        ("follows = crown", "follows = crwn", [("AE2520", "undefined_name")]),
        ("from = tower to = tower", "from = towr to = tower", [("AE2520", "undefined_name")]),
        (
            "{ name = crown side = right }",
            "{ name = crown side = right }, { name = crown side = left }",
            [("AE2520", "duplicate_name")] * 2,
        ),
    )
    with private_site(target) as site:
        for name in ("post.ae", "road.ae"):
            (site / name).unlink()
        types = site / "types.ae"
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
        (site / "post.ae").unlink()
        shutil.copyfile(FIXTURE / "grade.ae", site / "grade.ae")
        results = solve_stale(ae, site, selectors(site))
        assert list(results) == ["road", "grade"], list(results)
        assert all(result["outcome"] == "done" for result in results.values()), results
    print("solved an earthwork after the road it fits")


def verify_allow_list(runtime, component, earthworks, forbidden):
    """The loader refuses a build of the fixture component that reads a clock, and locks nothing."""
    pack = validate_runtime(runtime)
    with tempfile.TemporaryDirectory() as folder:
        site = Path(folder)
        shutil.copyfile(FIXTURE / "site.ae", site / "site.ae")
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
        assert not (site / "ae.lock").exists()
    print("allow-list refusal:", finding["message"])


def verify(runtime, target, component, earthworks, forbidden):
    validate_runtime(runtime)
    verify_solve_and_plan(runtime, target)
    verify_type_names(runtime, target)
    verify_earthwork_follows_road(runtime, target)
    verify_allow_list(runtime, component, earthworks, forbidden)


if __name__ == "__main__":
    command, *args = sys.argv[1:]
    commands = {"install": install, "verify": verify}
    if command not in commands:
        raise SystemExit("expected install or verify")
    try:
        commands[command](*map(Path, args))
    except RuntimeRefused as refusal:
        raise SystemExit(str(refusal))
