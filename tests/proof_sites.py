"""Load each proof case's ground into a fixture site and plan a design with nothing in it.

Cases that share a terrain share its plan, and at most four plans run at once.
"""

from concurrent.futures import ThreadPoolExecutor
import json
import os
from pathlib import Path
import sys

from fixture import run
from fixture_capture import planned_cells, save_capture
from fixture_publication import private_site
from fixture_runtime import RuntimeRefused, validate_runtime
from proof import real
from proof.catalog import CASES, REAL_CUTS
from proof.terrain import TERRAINS, registry

PLANS_AT_ONCE = 4


def design(box):
    """A site that uses the extension and declares no element."""
    low, high = (", ".join(map(str, corner)) for corner in box)
    return (
        "site proof_terrain {\n"
        "  language = 1\n"
        '  uses = ["earthworks", "urban_infrastructure"]\n'
        '  dimension = "minecraft:overworld"\n'
        f"  bounds = {{ min = [{low}] max = [{high}] }}\n"
        "}\n"
    )


def plan_nothing(ae, fixture, capture, box, extra_blocks=()):
    """Plan an empty design over the capture, which must give no finding and no cell."""
    with private_site(fixture) as site:
        for file in site.glob("*.ae"):
            if file.is_file():
                file.unlink()
        (site / "site.ae").write_text(design(box))
        blocks = save_capture(site / ".ae/registry", registry(capture, extra_blocks))
        snapshot = save_capture(site / ".ae/snapshots", capture)

        event = run(ae, site, "plan", "--registry", blocks, "--snapshot", snapshot)[-1]
        assert event["event"] == "finished" and event["findings"] == [], event
        plan = site / event["path"]
        assert json.loads((plan / "manifest.json").read_bytes())["blocking"] is False
        assert planned_cells(plan) == []


def terrain_job(ae, fixture, name):
    terrain = TERRAINS[name]
    plan_nothing(ae, fixture, terrain.snapshot(), terrain.box, terrain.extra_blocks)


def real_job(ae, fixture, name):
    """Why the cut was skipped, or None once it has been planned."""
    capture, skipped = real.find(name, REAL_CUTS[name], os.environ)
    if capture is None:
        return skipped
    plan_nothing(ae, fixture, capture, real.inner_box(capture))
    return None


def verify(runtime, fixture):
    validate_runtime(runtime)
    ae = runtime / "ae"
    os.environ.setdefault("AE_PLAN_MAX_HEAP", "2g")

    with ThreadPoolExecutor(max_workers=PLANS_AT_ONCE) as pool:
        terrains = {name: pool.submit(terrain_job, ae, fixture, name) for name in TERRAINS}
        cuts = {name: pool.submit(real_job, ae, fixture, name) for name in REAL_CUTS}
        for job in terrains.values():
            job.result()
        skipped = {name: job.result() for name, job in cuts.items() if job.result() is not None}

    for case in CASES.values():
        print(f"proof case {case.name}: planned over terrain {case.terrain} with no finding")
    for name in REAL_CUTS:
        if name not in skipped:
            print(f"real cut {name}: planned with no finding")
    if skipped:
        print(f"Real terrain: {len(skipped)} of {len(REAL_CUTS)} cuts were skipped:")
        for name, reason in skipped.items():
            cases = ", ".join(case.name for case in CASES.values() if case.real == name)
            print(f"  {name} (cases {cases}): {reason}")


if __name__ == "__main__":
    try:
        verify(*map(Path, sys.argv[1:]))
    except RuntimeRefused as refusal:
        raise SystemExit(str(refusal))
