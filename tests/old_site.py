"""Convert a site that an `ae` with sites left behind, and hold the world to what that `ae` did with
it: the plan, the unchanged repeat, the next solve and the rollback.

`old_site/built` was made with `ae` 0.5.2, Earthworks 0.1.8 and Infrastructure at 48810d12, over a
synthetic capture of a valley: a bridge, and a dam with a spillway over a pool that Earthworks digs,
where the dam saves a record of the pool beside its solved file. The designs were solved, accepted,
planned and applied against the scripted mod, then solved and planned again over what was built.
`old_site/recorded.json` holds what that `ae` offered when it solved each element once more, before
the first apply and after it, and `old_site/rollback.json` what it then sent to roll the apply back.
No runtime that old is needed here, so none of these can be made again by this check.
"""

import json
from pathlib import Path
import shutil
import sys
import tempfile

from fixture_ae import run
from fixture_apply import SERVER, scripted_mod
from fixture_world import ASSEMBLY, LOCK, assembly, full, receipts, state

OLD = Path(__file__).resolve().parent / "old_site"
SOLVERS = {
    "arch": ("urban_infrastructure", "bridge"),
    "dam": ("urban_infrastructure", "wall"),
    "spill": ("urban_infrastructure", "weir"),
    "grade": ("earthworks", "earthwork"),
}


def recorded():
    return json.loads((OLD / "recorded.json").read_bytes())


def converted(ae, fixture, folder, built):
    """A copy of the old site, as it stood after the apply or just before it, turned into a world."""
    site = Path(folder).resolve() / "site"
    shutil.copytree(OLD / "built", site)
    old = recorded()
    if not built:
        if (OLD / "unbuilt").is_dir():
            shutil.copytree(OLD / "unbuilt", site, dirs_exist_ok=True)
        shutil.rmtree(site / "index")
        shutil.rmtree(site / "receipts")
        shutil.rmtree(site / ".ae/plans" / old["repeat"])
    # The jars are not committed. The old site gets the ones the fixture has installed.
    (site / "ae.lock").write_bytes((fixture / LOCK).read_bytes())
    for kind in ("components", "libraries"):
        shutil.copytree(state(fixture) / kind, site / ".ae" / kind, dirs_exist_ok=True)

    convert = ("world", "convert", "--assembly", ASSEMBLY)
    preview = run(ae, site, *convert, "--preview")[-1]
    assert preview["client_refusals"] == [], preview
    run(ae, site, *convert, "--confirm", preview["fingerprint"])

    assert not (site / "site.ae").exists()
    for design in (OLD / "built").glob("*.ae"):
        if design.is_file() and design.name != "site.ae":
            assert (assembly(site) / design.name).read_bytes() == design.read_bytes(), design
    return site


def capture_of(plan):
    """The options that select the capture that a recorded plan was made from."""
    manifest = json.loads((plan / "manifest.json").read_bytes())
    registry = manifest["files"]["registry.json"].removeprefix("sha256:")
    snapshot = manifest["info"]["snapshot"].removeprefix("sha256:")
    return "--registry", registry, "--snapshot", snapshot


def offered_by_the_next_solve(ae, site, plan):
    """The digests of the files that a solve of each element offers over the plan's capture."""
    answer = {}
    for element, (component, solver) in SOLVERS.items():
        args = ("solve", element, "--component", component, "--solver", solver, *capture_of(plan))
        result = run(ae, site, *args)[-1]["result"]
        assert result["outcome"] == "done", (element, result["report"]["summary"])
        found = {}
        for change in result["edit"]["documentChanges"]:
            if change["kind"] == "solvedFile":
                found[change["newUri"].rsplit("/", 1)[1]] = change["solutionFingerprint"]
            if change["kind"] == "solverStore":
                for one in change["files"]:
                    found["stores/" + one["path"]] = one["fingerprint"]
        answer[element] = found
    return answer


def plan_over(ae, site, original):
    """Plan over the capture that the original plan was made from."""
    event = run(ae, site, "plan", *capture_of(original))[-1]
    assert event["event"] == "finished", event
    return site / event["path"], event["findings"]


def cells(plan):
    return [
        cell
        for page in sorted((plan / "cells").glob("*.json"))
        for cell in json.loads(page.read_bytes())
    ]


def same_plan(plan, original):
    """The two plans differ only in naming each element with its assembly."""
    expected = cells(original)
    for cell in expected:
        if cell["owner"]:
            cell["owner"]["element"] = full(cell["owner"]["element"])
    assert cells(plan) == expected
    for name in ("order.json", "registry.json"):
        assert (plan / name).read_bytes() == (original / name).read_bytes(), name
    new, old = (json.loads((path / "manifest.json").read_bytes()) for path in (plan, original))
    assert new["elements"] == [full(name) for name in old["elements"]], new
    for name in ("blocking", "dimension", "roles"):
        assert new[name] == old[name], name


def check_plan(ae, fixture):
    old = recorded()
    original = OLD / "built/.ae/plans" / old["plan"]
    with tempfile.TemporaryDirectory(prefix="urban-old-site-") as folder:
        site = converted(ae, fixture, folder, built=False)
        plan, findings = plan_over(ae, site, original)
        assert findings == [], findings
        assert cells(plan), plan
        same_plan(plan, original)
        offered = offered_by_the_next_solve(ae, site, original)
        assert offered == old["solved"]["unbuilt"], offered


def check_repeat_and_rollback(ae, fixture):
    old = recorded()
    repeat = OLD / "built/.ae/plans" / old["repeat"]
    with tempfile.TemporaryDirectory(prefix="urban-old-site-") as folder:
        site = converted(ae, fixture, folder, built=True)
        assert (receipts(site) / old["receipt"] / "receipt.json").is_file()

        plan, findings = plan_over(ae, site, repeat)
        # Nothing is written, and the findings are those of the old repeat.
        named = sorted([found["code"], found["name"]] for found in findings)
        assert named == old["repeat_findings"], findings
        assert cells(plan) == [], plan
        same_plan(plan, repeat)
        offered = offered_by_the_next_solve(ae, site, repeat)
        assert offered == old["solved"]["built"], offered

        manifest = json.loads((repeat / "manifest.json").read_bytes())
        with scripted_mod() as mod:
            mod.registry = (
                state(site) / "registry" / (manifest["files"]["registry.json"][7:] + ".json")
            )
            mod.snapshot = state(site) / "snapshots" / (manifest["info"]["snapshot"][7:] + ".json")
            servers = {
                SERVER: {
                    "key": "sandbox-key",
                    "port": mod.server_address[1],
                    "sandbox": True,
                    "sites": [str(site)],
                }
            }
            (site / "servers.json").write_text(json.dumps(servers))
            run(ae, site, "rollback", old["receipt"], "--server", SERVER, "--servers", "servers.json")
        assert mod.cells == json.loads((OLD / "rollback.json").read_bytes()), len(mod.cells)


def main(runtime, fixture):
    ae, fixture = runtime / "ae", fixture.resolve()
    check_plan(ae, fixture)
    check_repeat_and_rollback(ae, fixture)
    print("converted old site: plan, unchanged repeat, next solve and rollback match")


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
