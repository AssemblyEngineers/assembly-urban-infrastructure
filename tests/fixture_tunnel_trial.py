"""A dependent checks and proposes tunnels through the published authoring library."""

import copy
import json
import subprocess

from fixture_acceptance import STRUCTURE_FILES, accept_solution
from fixture_ae import run, solve_stale
from fixture_publication import private_site
from fixture_runtime import ROOT
from fixture_tunnels import Ground, USES, block, rock
from fixture_world import assembly


LANE = """trial_lane causeway {
  line = [[5, -56, 24], [59, -56, 24]]
  width = 5
  over = std_piers
  under = local_bore
  tunnel_kit = "kits/trial.aekit"
  bridge_kit = "urban_infrastructure:kits/plain_stone.aekit"
}
"""
TYPE = """tunnel_type local_bore {
  method = bored
  clear_height = 7
  lining = [ { part = lining }, { part = lining where = roof }, { part = invert where = floor } ]
}
"""


def trial(runtime, site, design=LANE):
    ground = Ground(runtime, site, rock, uses=(*USES, "lanefixture"))
    ground.write(design, "design.ae")
    ground.write(TYPE, "type.ae")
    kit = assembly(site) / "data/kits/trial.aekit"
    kit.write_text((ROOT / "library/data/kits/plain_stone.aekit").read_text())
    return ground


def offer(ground):
    result = run(ground.ae, ground.site, "solve", "causeway", "--component", "lanefixture",
                 "--solver", "tunnel_trial", *ground.inputs)[-1]["result"]
    assert result["outcome"] == "done" and result["refused"] is None, result
    return result


def approve(ground, result, expected=True):
    """Ask the Engine about the entire guarded review, while this test alone owns the site."""
    checked = subprocess.run(
        [str(ground.ae), "--json", "check-solve", *ground.inputs], cwd=ground.site,
        input=json.dumps({"open": {}, "offers": [result]}), text=True, capture_output=True,
        timeout=600, check=False)
    event = json.loads(checked.stdout)
    if expected:
        assert checked.returncode == 0 and event["event"] == "approved", event
    else:
        assert checked.returncode == 1 and event["event"] == "refused", event


def accept(ground, result):
    approve(ground, result)
    # The fixture writer takes only file changes. Give it a copy after the Engine approves.
    checked = copy.deepcopy(result)
    assert checked["edit"]["documentChanges"].pop()["kind"] == "solveGuard"
    accept_solution(ground.site, checked, "causeway", "solved", "design.ae")


def adjoining_proposals(runtime, target):
    """One prediction per incoming question suffices for both kinds and for two matches."""
    for join, names in (("bridge", {"first", "span"}), ("tunnel", {"first", "second"})):
        with private_site(target) as site:
            design = LANE.replace("  over", f"  join = {join}\n  over")
            ground = trial(runtime, site, design)
            result = offer(ground)
            assert result["report"]["summary"].startswith("Fits 12 to 25"), result
            accept(ground, result)
            pending = solve_stale(ground.ae, site, ground.inputs)
            assert set(pending) == names, pending
            for name, answer in pending.items():
                assert answer["outcome"] == "done", (name, answer)
                accept_solution(site, answer, name, STRUCTURE_FILES, "design.ae")
            assert not solve_stale(ground.ae, site, ground.inputs)
        print("accepted a tunnel and an adjoining", join)


def changed_inputs(runtime, target):
    """Change one input at a time after the offer and after acceptance, including a refusal."""
    with private_site(target) as site:
        ground = trial(runtime, site)
        result = offer(ground)
        assert result["report"]["summary"].startswith("Fits 12 to 38"), result
        accept(ground, result)
        assert not solve_stale(ground.ae, site, ground.inputs)

        # Reopen the offer over the accepted solution. Rejection must follow from the changed
        # input, not from trying to accept a solved file for a second time.
        pending = offer(ground)
        approve(ground, pending)

        def changed(label):
            approve(ground, pending, False)
            assert "causeway" in solve_stale(ground.ae, site, ground.inputs), label

        for path, old, new in (
            ("design.ae", "width = 5", "width = 3"),
            ("type.ae", "clear_height = 7", "clear_height = 8"),
            ("data/kits/trial.aekit", 'lining = "minecraft:stone_bricks"',
             'lining = "minecraft:cobblestone"'),
        ):
            file = assembly(site) / path
            before = file.read_text()
            assert old in before, path
            file.write_text(before.replace(old, new))
            changed(path)
            file.write_text(before)

        protection = assembly(site) / "protected.ae"
        protection.write_text("""protection keep {
  box = { min = [26, -55, 27] max = [26, -55, 27] }
  allows = [causeway]
}
""")
        changed("protection for a new element")
        blocked = offer(ground)
        assert "protects the box" in blocked["report"]["summary"], blocked
        accept(ground, blocked)
        pending = offer(ground)
        approve(ground, pending)
        protection.unlink()
        changed("protection removed after a refusal")
        accept(ground, offer(ground))
        pending = offer(ground)
        approve(ground, pending)

        ground.place({(26, -46, 21): block("water", level="0")})
        changed("one cover cell")
        blocked = offer(ground)
        assert "ground over its lining" in blocked["report"]["summary"], blocked
    print("recorded changed tunnel inputs and a refusal")


def crossing_changes(runtime, target):
    """A crossing that still fits is a new input to the lane, even if the lane itself is unchanged."""
    with private_site(target) as site:
        design = LANE.replace("  over", "  crossing = above\n  crossing_ground = none\n  over")
        ground = trial(runtime, site, design)
        crossing = assembly(site) / "above.ae"
        crossing.write_text("""lane above {
  line = [[26, -33, 2], [26, -33, 45]]
  width = 5
  over = std_piers
}
""")
        result = offer(ground)
        assert result["report"]["summary"].startswith("Fits 12 to 38"), result
        accept(ground, result)
        result = offer(ground)
        approve(ground, result)
        crossing.write_text(crossing.read_text().replace("-33", "-34"))
        approve(ground, result, False)
        assert "causeway" in solve_stale(ground.ae, site, ground.inputs)
        # A changed answer about the ground is a separate input even when every surface stays put.
        result = offer(ground)
        accept(ground, result)
        result = offer(ground)
        approve(ground, result)
        source = assembly(site) / "design.ae"
        source.write_text(source.read_text().replace("crossing_ground = none", "crossing_ground = unknown"))
        approve(ground, result, False)
        assert "causeway" in solve_stale(ground.ae, site, ground.inputs)
        blocked = offer(ground)
        assert "above stands on its own ground" in blocked["report"]["summary"], blocked
        # The five-wide crossing centered on x = 26 first reaches x = 24, station 19.
        assert "station 19" in blocked["report"]["summary"], blocked
    print("recorded a changed crossing and its ground")


TUNNEL_TRIAL_CHECKS = (adjoining_proposals, changed_inputs, crossing_changes)
