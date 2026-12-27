"""A built tunnel that changes, each story as it ends today.

A story that goes through is held to the design built alone on untouched ground. A solve cannot read
the hill that stood where an earthwork cut or filled for the last build, so some changes stop. Those
take the way that the message names and are held to the same answer.
"""

from fixture_acceptance import STRUCTURE_FILES, accept_solution
from fixture_ae import run
from fixture_publication import private_site
from fixture_tunnels import (FILLED, Ground, differences, earthwork, rock, saddle, sunken,
                             tunnel)

# A bored type of the design's own, with a lamp and a rib spacing that a story can change.
OWN_TYPE = """tunnel_type mine {
  method = bored
  clear_height = 7
  min_cover = 2
  lining = [
    { part = lining },
    { part = lining where = roof },
    { part = invert where = floor }
  ]
  rib = tunnel_rib
  rib_every = %(ribs)d
  portal_out = 3
  guides = [
    { name = roof base = crown up = 1 }
  ]
  sections = [
    { part = lamp_light follows = roof every = %(lamps)d }
  ]
}
"""


def line(z=36, y=-56, end=123):
    return tunnel(((4, y, z), (end, y, z)))


def own(lamps, ribs):
    design = tunnel(((4, -56, 36), (123, -56, 36)), "type = mine")
    return OWN_TYPE % {"lamps": lamps, "ribs": ribs} + design


def works(ground, design):
    ground.write(design)
    for name, low, high in (("grade", 0, 63), ("grade_far", 64, 127)):
        ground.write(earthwork(name, (low, -62, 0), (high, -12, 111)), name + ".ae")


def build(ground):
    ground.accept()
    ground.build(notices=FILLED, receipts=True)
    # Nothing has changed since the build, so the tunnel solves and does not stop.
    solve_tunnel(ground)


def alone(runtime, target, design):
    with private_site(target) as site:
        ground = Ground(runtime, site, saddle, chunks=(8, 7))
        works(ground, design)
        build(ground)
        return ground.now()


def solve_tunnel(ground):
    """Solve the tunnel and take the result, leaving the earthworks as they are."""
    result = run(ground.ae, ground.site, "solve", "tube", "--component", "urban_infrastructure",
                 "--solver", "tunnel", *ground.inputs)[-1]["result"]
    assert result["outcome"] == "done", result
    accept_solution(ground.site, result, "tube", STRUCTURE_FILES, "tunnel.ae")


def stopped(ground):
    """Solve the tunnel alone, which has to stop over the ground of its last build."""
    result = run(ground.ae, ground.site, "solve", "tube", "--component", "urban_infrastructure",
                 "--solver", "tunnel", *ground.inputs, expect=1)[-1]["result"]
    assert result["outcome"] == "stopped", result
    told = result["report"]["summary"]
    assert "was cut or filled for the last build of this tunnel" in told, told


def stops(runtime, target, before, after):
    """Build `before`. `after` stops, and the way that the message names leads to what `after` built
    alone gives."""
    with private_site(target) as site:
        ground = Ground(runtime, site, saddle, chunks=(8, 7))
        works(ground, before)
        build(ground)
        ground.write(after)
        stopped(ground)

        for design in (line(84), after):
            ground.write(design)
            build(ground)
        left = differences(alone(runtime, target, after), ground.now())
        assert left == [], (len(left), left[:12])
        ground.accept()
        assert ground.plan(notices=FILLED) == {}, "the same answer over what stands"


def other_lamps_and_ribs(runtime, target):
    stops(runtime, target, own(lamps=8, ribs=6), own(lamps=12, ribs=8))


def a_line_three_longer_at_one_end(runtime, target):
    stops(runtime, target, line(36), line(36, end=126))


def moved_back(runtime, target, between):
    """Build a line, build it nine blocks aside, and take it back over the rock that the tunnel
    gave back, which is its own block now. `between` is solved and not built."""
    with private_site(target) as site:
        ground = Ground(runtime, site, rock)
        ground.write(line(24, end=59))
        build(ground)
        first = ground.now()
        ground.write(line(33, end=59))
        build(ground)
        for design in between:
            ground.write(design)
            ground.accept()
        ground.write(line(24, end=59))
        build(ground)
        left = differences(first, ground.now())
        assert left == [], (len(left), left[:12])


def a_move_back_over_what_the_tunnel_gave_back(runtime, target):
    moved_back(runtime, target, between=())


def a_move_back_that_the_record_forgot(runtime, target):
    moved_back(runtime, target, between=(line(40, end=59),))


def a_covered_mouth_moved_over_a_fill(runtime, target):
    """A covered end that moves aside under an earthwork's fill stops. By way of a place clear of
    that fill, it gets what it gets when built there alone."""
    def covered(z):
        return tunnel(((22, -56, z), (41, -56, z)), "type = std_covered")

    def filled(ground, z):
        ground.write(covered(z))
        ground.write(earthwork(low=(0, -62, 0), high=(63, -12, 95)), "grade.ae")
        build(ground)

    with private_site(target) as site:
        ground = Ground(runtime, site, sunken, chunks=(4, 6))
        filled(ground, 28)
        wanted = ground.now()
    with private_site(target) as site:
        ground = Ground(runtime, site, sunken, chunks=(4, 6))
        filled(ground, 20)
        ground.write(covered(28))
        stopped(ground)

        for z in (76, 28):
            filled(ground, z)
        left = differences(wanted, ground.now())
        assert left == [], (len(left), left[:12])
        ground.accept()
        assert ground.plan(notices=FILLED) == {}, "the same answer over what stands"


MOVED_TUNNEL_CHECKS = (
    a_move_back_over_what_the_tunnel_gave_back,
    a_move_back_that_the_record_forgot,
    a_covered_mouth_moved_over_a_fill,
    other_lamps_and_ribs,
    a_line_three_longer_at_one_end,
)
