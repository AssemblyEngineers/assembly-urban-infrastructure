"""The protection that the solve of a tunnel with `guard = bore` proposes around its bore, against
the real runtime, in rock: what the design holds after each solve is accepted, and what the
protection stops and lets through."""

import re

from fixture_ae import run
from fixture_fixtures import fixtures
from fixture_publication import private_site
from fixture_tunnels import ROADS, Ground, rock, tunnel
from fixture_world import assembly

# A line 56 blocks long and one 8 blocks to its side, deep in the rock.
PATH = ((4, -56, 24), (59, -56, 24))
MOVED = ((4, -56, 30), (59, -56, 30))
# The box around the clear space and lining of a tunnel 5 wide on PATH.
BOX = ((4, -57, 21), (59, -47, 27))

SOLVE = ("--component", "urban_infrastructure", "--solver", "tunnel")

GUARD = "guard = bore"


def protections(ground, file="tunnel.ae"):
    """Each protection of a design file by name, as its box and the names it allows."""
    text = (assembly(ground.site) / file).read_text()
    found = re.findall(
        r"protection (\w+) \{\s*box = \{ min = \[([^\]]*)\] max = \[([^\]]*)\] \}\s*"
        r"allows = \[([^\]]*)\]\s*\}", text)
    assert len(found) == text.count("protection "), text
    corner = lambda three: tuple(map(int, three.split(",")))
    return {
        name: ((corner(low), corner(high)), allows.split(", "))
        for name, low, high, allows in found}


def solved_again(ground, name="tube"):
    """Solve an element that has a saved solve, and give the design edits it proposes."""
    result = run(ground.ae, ground.site, "solve", name, *SOLVE, *ground.inputs)[-1]["result"]
    assert result["outcome"] == "done" and result["refused"] is None, result
    return [one for one in result["edit"]["documentChanges"] if one["kind"] == "designFile"]


def inside(box, at):
    low, high = box
    return all(low[axis] <= at[axis] <= high[axis] for axis in range(3))


def a_protected_bore(runtime, target):
    """With guard = bore the first solve proposes the protection, a second one proposes nothing, a
    moved line moves the same block, leaving the member out keeps it and guard = none takes it
    away."""
    with private_site(target) as site:
        ground = Ground(runtime, site, rock, uses=ROADS)
        ground.write(tunnel(PATH, GUARD))
        summary = ground.accept()["tube"]
        assert "The protection tube_guard covers the bore and its lining" in summary, summary
        assert protections(ground) == {"tube_guard": (BOX, ["tube"])}, protections(ground)
        cells = ground.plan()
        outside = [at for at in cells if ground.owners.get(at) == "tube" and not inside(BOX, at)]
        assert cells and outside == [], outside[:8]
        assert solved_again(ground) == []

        text = (assembly(site) / "tunnel.ae").read_text()
        ground.write(text.replace(tunnel(PATH, GUARD), tunnel(MOVED, GUARD)))
        ground.accept()
        moved = ((4, -57, 27), (59, -47, 33))
        assert protections(ground) == {"tube_guard": (moved, ["tube"])}, protections(ground)

        # Left out, the member leaves the protection as it is.
        text = (assembly(site) / "tunnel.ae").read_text()
        ground.write(text.replace(tunnel(MOVED, GUARD), tunnel(MOVED)))
        ground.accept()
        assert protections(ground) == {"tube_guard": (moved, ["tube"])}, protections(ground)
        assert solved_again(ground) == []

        text = (assembly(site) / "tunnel.ae").read_text()
        ground.write(text.replace(tunnel(MOVED), tunnel(MOVED, "guard = none")))
        ground.accept()
        assert protections(ground) == {}, protections(ground)
        assert solved_again(ground) == []
        ground.plan()
    print("protected a bore, moved its protection with the line and took it away")


def what_a_protection_stops_and_allows(runtime, target):
    """Lamps that stand in the box of a slanted bore, beside the tunnel, are listed when the
    protection first appears and keep their places. A tunnel crossing under, which would cut into
    the bore, stops."""
    slanted = ((4, -44, 12), (59, -44, 34))
    lamps = fixtures(
        "lamps", "path = [[10, -44, 31], [30, -44, 31]]", "part = lamp_single", "every = 5")
    with private_site(target) as site:
        ground = Ground(runtime, site, rock, uses=ROADS)
        ground.write(tunnel(slanted))
        ground.write(lamps, "lamps.ae")
        ground.accept()
        ground.build(receipts=True)
        standing = [at for at, owner in ground.owners.items() if owner == "lamps"]

        ground.write(tunnel(slanted, GUARD))
        ground.accept()
        ((box, allows),) = protections(ground).values()
        assert allows == ["tube", "lamps"], allows
        assert standing and all(inside(box, at) for at in standing), (box, standing)
        # The lamps are allowed, so the protection does not leave their solve stale, and solved
        # again they take the places they took before.
        assert ground.accept() == {}
        assert ground.plan() == {}
        again = run(
            ground.ae, ground.site, "solve", "lamps", "--component", "urban_infrastructure",
            "--solver", "fixtures", *ground.inputs)[-1]["result"]
        assert "5 of 5 places take a part" in again["report"]["summary"], again["report"]

        other = tunnel(((30, -52, 2), (30, -52, 45))).replace("tunnel tube", "tunnel under")
        ground.write(other, "under.ae")
        ground.stops(
            other, "which the structure under would touch",
            "it can be listed in the allows of that protection", name="under.ae")
    print("kept lamps in the box of a slanted bore and stopped a tunnel under it")


def cliff(land):
    """A cliff at x 32 over a gorge, for a road that leaves a tunnel onto a bridge."""
    land.ground(lambda x, _z: -26 if x <= 32 else (-52 if x <= 50 else -43))


def beside_a_protected_bore(runtime, target):
    """A bridge that starts where a protected bore ends, and a second tunnel whose lining touches
    the first one's, are solved and built as they are without the protections."""
    road = (
        "road road {\n  line = [[4, -42, 24], [59, -42, 24]]\n  width = 5\n"
        '  kit = "kits/road.aekit"\n}\n')
    carried = "tunnel tube {\n  carries = road\n  from = 0\n  to = 28\n  guard = bore\n}\n"
    span = "bridge span {\n  type = std_beam\n  carries = road\n  from = 29\n  to = 49\n}\n"
    with private_site(target) as site:
        ground = Ground(runtime, site, cliff, uses=ROADS)
        ground.write(road, "road.ae")
        ground.write(carried)
        ground.write(span, "span.ae")
        ground.accept()
        # The bridge was solved before the tunnel's protection was in the design.
        ground.accept()
        box = ((4, -44, 21), (32, -33, 27))
        assert protections(ground) == {"tube_guard": (box, ["tube", "road"])}, protections(ground)
        ground.build(receipts=True)
        ground.accept()
        assert ground.plan() == {}

    twin = tunnel(tuple((x, y, z - 7) for x, y, z in PATH), GUARD).replace("tube", "twin")
    with private_site(target) as site:
        ground = Ground(runtime, site, rock, uses=ROADS)
        ground.write(tunnel(PATH, GUARD))
        ground.write(twin, "twin.ae")
        ground.accept()
        ground.accept()
        assert protections(ground) == {"tube_guard": (BOX, ["tube"])}, protections(ground)
        other = ((4, -57, 14), (59, -47, 20))
        assert protections(ground, "twin.ae") == {"twin_guard": (other, ["twin"])}
        ground.build(receipts=True)
        ground.accept()
        assert ground.plan() == {}
    print("built a bridge at the mouth of a protected bore, and two protected tunnels side by side")


TUNNEL_GUARD_CHECKS = (
    a_protected_bore,
    what_a_protection_stops_and_allows,
    beside_a_protected_bore,
)
