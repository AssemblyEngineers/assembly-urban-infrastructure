"""The protection a tunnel's solve proposes around its bore, against the real runtime, under flat
ground of rock: what the design holds after each solve is accepted, and what the protection stops and
lets through."""

import re

from fixture_ae import run
from fixture_fixtures import fixtures
from fixture_publication import private_site
from fixture_tunnels import ROADS, Ground, rock, tunnel

# A line 56 blocks long and one 8 blocks to its side, deep in the rock.
PATH = ((4, -56, 24), (59, -56, 24))
MOVED = ((4, -56, 30), (59, -56, 30))
# The box around the clear space and lining of a tunnel 5 wide on PATH, one block larger all round.
BOX = ((3, -58, 20), (60, -46, 28))

SOLVE = ("--component", "urban_infrastructure", "--solver", "tunnel")


def protections(ground):
    """Each protection of tunnel.ae by name, as its box and the names it allows."""
    text = (ground.site / "tunnel.ae").read_text()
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
    """The first solve proposes the protection, a second one proposes nothing, a moved line moves
    the same block, and guard = none takes it away."""
    with private_site(target) as site:
        ground = Ground(runtime, site, rock, uses=ROADS)
        ground.write(tunnel(PATH))
        summary = ground.accept()["tube"]
        assert "The protection tube_guard covers the bore and its lining" in summary, summary
        assert protections(ground) == {"tube_guard": (BOX, ["tube"])}, protections(ground)
        cells = ground.plan()
        outside = [at for at in cells if ground.owners.get(at) == "tube" and not inside(BOX, at)]
        assert cells and outside == [], outside[:8]
        assert solved_again(ground) == []

        text = (site / "tunnel.ae").read_text()
        ground.write(text.replace(tunnel(PATH), tunnel(MOVED)))
        ground.accept()
        moved = ((3, -58, 26), (60, -46, 34))
        assert protections(ground) == {"tube_guard": (moved, ["tube"])}, protections(ground)

        text = (site / "tunnel.ae").read_text()
        ground.write(text.replace(tunnel(MOVED), tunnel(MOVED, "guard = none")))
        ground.accept()
        assert protections(ground) == {}, protections(ground)
        assert solved_again(ground) == []
        ground.plan()
    print("protected a bore, moved its protection with the line and took it away")


def what_a_protection_stops_and_allows(runtime, target):
    """Lamps that stand in the margin are listed when the protection first appears and keep their
    places. A tunnel crossing under, whose lining would reach the margin, stops."""
    low = ((4, -44, 24), (59, -44, 24))
    lamps = fixtures(
        "lamps", "path = [[10, -44, 28], [50, -44, 28]]", "part = lamp_single", "every = 10")
    with private_site(target) as site:
        ground = Ground(runtime, site, rock, uses=ROADS)
        ground.write(tunnel(low, "guard = none"))
        ground.write(lamps, "lamps.ae")
        ground.accept()
        ground.build(receipts=True)
        standing = [at for at, owner in ground.owners.items() if owner == "lamps"]
        assert any(at[2] == 28 for at in standing), standing

        ground.write(tunnel(low))
        ground.accept()
        box = ((3, -46, 20), (60, -34, 28))
        assert protections(ground) == {"tube_guard": (box, ["tube", "lamps"])}, protections(ground)
        # The lamps are allowed, so the protection does not leave their solve stale, and solved
        # again they take the places they took before.
        assert ground.accept() == {}
        assert ground.plan() == {}
        again = run(
            ground.ae, ground.site, "solve", "lamps", "--component", "urban_infrastructure",
            "--solver", "fixtures", *ground.inputs)[-1]["result"]
        assert "5 of 5 places take a part" in again["report"]["summary"], again["report"]

        other = tunnel(((30, -55, 2), (30, -55, 45))).replace("tunnel tube", "tunnel under")
        ground.write(other, "under.ae")
        ground.stops(other, "The site protects the box from [3, -46, 20]", name="under.ae")
    print("kept lamps in the margin and stopped a tunnel under them")


TUNNEL_GUARD_CHECKS = (
    a_protected_bore,
    what_a_protection_stops_and_allows,
)
