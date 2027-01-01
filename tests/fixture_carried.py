"""The stand-in road where it hangs over nothing and the structures that carry it, all against the
real runtime. The reference's "What a carried kind declares" states the rule these cases hold the
road and the structures to.

The road of `fixture/bay/road.ae` crosses the valley at x 24 to 26, which are its stations 31 to 33.
A plan with a span that nothing carries is written and blocks.
"""

import json

from fixture_acceptance import STRUCTURE_FILES, accept_solution, solved_payload
from fixture_ae import refused_over_a_conflict, run, selectors, solve_stale
from fixture_capture import planned_cells
from fixture_kits import inputs_with_the_kit_blocks, with_hand_built
from fixture_parallel import on_private_site
from fixture_road import ROAD_FILES, formation_rows
from fixture_structure import edit
from fixture_world import assembly, full, listed, world_file

# The deck over the floor of the valley, three wide.
VALLEY = {(x, -57, z) for x in range(24, 27) for z in range(2, 5)}
UNCARRIED = (
    "AE4173",
    "road",
    f"No element carries this span of {full('road')}: stations 31 to 33",
)

BRIDGE = """test_structure viaduct {
  carries = road
  width = 3
}
"""
# A second road, over the same floor of the valley.
SPUR = """road spur {
  line = [[23, -57, 9], [29, -57, 9]]
  width = 3
  kit = "kits/road.aekit"
}
"""
SPUR_UNCARRIED = (
    "AE4173",
    "spur",
    f"No element carries this span of {full('spur')}: stations 1 to 3",
)
# A road on a slant and a curve, too high over all of its ground to stand on any.
HIGH_ROAD = """road road {
  line = [[3, -55, 29], [9, -55, 29], [22, -55, 16]]
  radius = [5]
  width = 3
  kit = "kits/road.aekit"
}
"""
# A straight road with the valley in its middle, far enough from the edges of the site for a wall
# and a tunnel beside its deck.
STRAIGHT_ROAD = """road road {
  line = [[11, -57, 16], [29, -57, 16]]
  width = 3
  kit = "kits/road.aekit"
}
"""
STRAIGHT_VALLEY = {(x, -57, z) for x in range(24, 27) for z in range(15, 18)}
STRAIGHT_UNCARRIED = (
    "AE4173",
    "road",
    f"No element carries this span of {full('road')}: stations 13 to 15",
)
# The deck of the high road's last six stations, 27 to 32, on its slant.
HIGH_END = {
    (x, -55, z)
    for z, xs in (
        (15, (21,)),
        (16, (20, 21, 22)),
        (17, (19, 20, 21, 22, 23)),
        (18, (20, 21, 22)),
        (19, (20, 21)),
    )
    for x in xs
}
# Two types whose piers stand at different places along the road.
TYPES = """bridge_type low {
  supports = [ { part = pier at = 1/4 footing = pier } ]
  abutment = abutment
}
bridge_type high {
  supports = [ { part = pier at = 3/4 footing = pier } ]
  abutment = abutment
}
"""


def structure(name, *members, kind="test_structure", carries="road"):
    lines = [f"{kind} {name} {{", f"  carries = {carries}", *(f"  {one}" for one in members)]
    if kind == "test_structure":
        lines.append("  width = 3")
    return "\n".join([*lines, "}"]) + "\n"


def declare(site, **designs):
    """Leave the road as the only fixture element and add a design file for each name."""
    for name in ("post.ae", "structure.ae", "types.ae"):
        (assembly(site) / name).unlink()
    for name, text in designs.items():
        (assembly(site) / f"{name}.ae").write_text(text)


def design_of(site, element):
    """The one design file that declares an element."""
    found = [
        file.name
        for file in assembly(site).glob("*.ae")
        if file.is_file() and f" {element} {{" in file.read_text()
    ]
    assert len(found) == 1, (element, found)
    return found[0]


def solve(ae, site, inputs):
    """Solve whatever is stale and accept each result."""
    for name, result in solve_stale(ae, site, inputs).items():
        assert result["outcome"] == "done", (name, result)
        design = design_of(site, name)
        text = (assembly(site) / design).read_text()
        if f"road {name} {{" in text:
            members = ROAD_FILES
        elif f"test_structure {name} {{" in text or f"test_wall {name} {{" in text:
            members = STRUCTURE_FILES
        else:
            members = "solved"
        accept_solution(site, result, name, members, design)


def plan(ae, site, inputs):
    """Plan, and give the event and the plan's directory. The plan blocks exactly when it has an
    error."""
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished", event
    directory = site / event["path"]
    manifest = json.loads((directory / "manifest.json").read_bytes())
    # The warnings these plans can have.
    errors = [one for one in event["findings"] if one["code"] not in ("AE3006", "AE4175")]
    assert manifest["blocking"] is bool(errors), (manifest, event)
    return event, directory


def settle(ae, site, inputs):
    solve(ae, site, inputs)
    return plan(ae, site, inputs)


def findings(event):
    return [(one["code"], one["name"], one["message"]) for one in event["findings"]]


def shared_stretch(first, second):
    """The warning on each of two elements that carry one stretch of the road."""
    return [
        (
            "AE4175",
            name,
            f"{full(name)} carries the same stretch as another element: {other} on road",
        )
        for name, other in ((first, second), (second, first))
    ]


def cells_of(event):
    """The cells that the one finding of a plan lists."""
    (finding,) = event["findings"]
    return {tuple(cell) for cell in finding["cells"]}


def files_of(directory):
    return {
        file.relative_to(directory).as_posix(): file.read_bytes()
        for file in directory.rglob("*")
        if file.is_file()
    }


def assert_no_third_state(site, directory, spans):
    """Every column of the road's deck either has a row in its formation or is part of a span."""
    deck = {
        (cell["at"][0], cell["at"][2])
        for cell in planned_cells(directory)
        if cell["owner"]["element"] == "road"
    }
    pinned = {(row[0], row[1]) for row in formation_rows(solved_payload(site, "road", "formation"))}
    hanging = {(x, z) for x, _, z in spans}
    assert not pinned & hanging, sorted(pinned & hanging)
    assert pinned | hanging == deck, sorted((pinned | hanging) ^ deck)


def delete_the_bridge(ae, site):
    """With the bridge deleted the plan blocks, and with it restored the plan is what it was."""
    declare(site, bridge=BRIDGE)
    inputs = selectors(site)
    event, directory = settle(ae, site, inputs)
    assert event["findings"] == [], event
    whole = event["plan_id"], files_of(directory)

    # The Engine refuses a solved file of an element that no design declares, so the bridge's
    # solved files leave with it.
    solved = sorted((assembly(site) / "data/solved").glob("viaduct.*"))
    bridge = [assembly(site) / "bridge.ae", *solved]
    aside = site.parent / "aside"
    aside.mkdir()
    for file in bridge:
        file.rename(aside / file.name)
    event, directory = plan(ae, site, inputs)
    assert findings(event) == [UNCARRIED], event
    assert event["findings"][0]["path"] == listed("road.ae"), event
    assert cells_of(event) == VALLEY, event
    assert_no_third_state(site, directory, VALLEY)

    for file in bridge:
        (aside / file.name).rename(file)
    event, directory = plan(ae, site, inputs)
    assert event["findings"] == [], event
    assert (event["plan_id"], files_of(directory)) == whole


def shorten_the_bridge(ae, site):
    """A bridge that ends short of a span leaves the columns of the stations it lost."""
    declare(site, bridge=structure("viaduct", "to = 32"))
    inputs = selectors(site)
    event, _ = settle(ae, site, inputs)
    assert findings(event) == [UNCARRIED], event
    assert cells_of(event) == {cell for cell in VALLEY if cell[0] == 26}, event

    (assembly(site) / "bridge.ae").write_text(structure("viaduct", "from = 32"))
    event, _ = settle(ae, site, inputs)
    assert findings(event) == [UNCARRIED], event
    assert cells_of(event) == {cell for cell in VALLEY if cell[0] == 24}, event

    (assembly(site) / "bridge.ae").write_text(structure("viaduct", "from = 31", "to = 33"))
    event, _ = settle(ae, site, inputs)
    assert event["findings"] == [], event


def repoint_the_bridge(ae, site):
    """A bridge claims the deck of the element it names and of no other."""
    declare(site, spur=SPUR, bridge=BRIDGE)
    inputs = selectors(site)
    event, _ = settle(ae, site, inputs)
    assert findings(event) == [SPUR_UNCARRIED], event

    # The stale bridge names the spur now, and the Engine judges no span of an element that a
    # pending one names. Nothing names the road, so its span is found.
    (assembly(site) / "bridge.ae").write_text(structure("viaduct", carries="spur"))
    stale = ("AE3005", "viaduct", f"The solved data for {full('viaduct')} is stale.")
    assert findings(run(ae, site, "plan", *inputs, expect=1)[-1]) == [stale, UNCARRIED]
    event, _ = settle(ae, site, inputs)
    assert findings(event) == [UNCARRIED], event


def point_the_bridge_at_the_spur(ae, site):
    """The same design solved from the start."""
    declare(site, spur=SPUR, bridge=structure("viaduct", carries="spur"))
    event, _ = settle(ae, site, selectors(site))
    assert findings(event) == [UNCARRIED], event


def assert_conflict(event, *names):
    """Each of these is in a conflict with another element."""
    found = {(code, name) for code, name, _ in findings(event) if code == "AE3004"}
    assert found == {("AE3004", name) for name in names}, event


def double_the_bridge(ae, site):
    """Two identical bridges in two files conflict in every cell, so neither sets a block that
    counts and the span is uncarried too. They claim one stretch, and the plan warns of that.

    A world refuses to offer both solves together, since the second would not stand beside the
    first. One after the other they are offered, and the plan stops."""
    declare(site, a=structure("a"), b=structure("b"))
    inputs = selectors(site)
    refused_over_a_conflict(ae, site, inputs, "a", "b")
    (assembly(site) / "b.ae").unlink()
    solve(ae, site, inputs)
    (assembly(site) / "b.ae").write_text(structure("b"))
    event, _ = settle(ae, site, inputs)
    assert_conflict(event, "a", "b")
    assert UNCARRIED in findings(event), event
    assert [one for one in findings(event) if one[0] == "AE4175"] == shared_stretch("a", "b"), event
    assert len(event["findings"]) == 5, event


def double_the_bridge_in_one_file(ae, site):
    """In one file the later element takes the cells both set, so the second bridge carries the
    road. The plan warns that the two claim one stretch."""
    declare(site, bridge=structure("a") + structure("b"))
    event, directory = settle(ae, site, selectors(site))
    assert findings(event) == shared_stretch("a", "b"), event
    owners = {cell["owner"]["element"] for cell in planned_cells(directory)}
    assert owners == {"road", "b"}, owners


def interleave_two_bridges(ae, site):
    """Two bridges on one stretch whose blocks miss each other. The plan is not blocked, and it
    warns that the two claim one stretch."""
    declare(
        site,
        a=structure("a", "type = low"),
        b=structure("b", "type = high", "from = 2", "to = 34"),
        kinds=TYPES,
    )
    event, directory = settle(ae, site, selectors(site))
    assert findings(event) == shared_stretch("a", "b"), event
    owners = {cell["owner"]["element"] for cell in planned_cells(directory)}
    assert owners == {"road", "a", "b"}, owners


def build_and_solve_the_road(ae, site, inputs, directory):
    """Stand the planned blocks in the world and solve the road again over them. Gives the inputs
    of the built world."""
    placed = {tuple(cell["at"]): cell["to"] for cell in planned_cells(directory)}
    built = with_hand_built(site, inputs, placed)
    solve_the_road(ae, site, built)
    return built


def solve_the_road(ae, site, inputs):
    """Solve the road by name and accept the result."""
    by_name = ("road", "--component", "roadfixture", "--solver", "formation")
    result = run(ae, site, "solve", *by_name, *inputs)[-1]["result"]
    accept_solution(site, result, "road", ROAD_FILES, "road.ae")


def solve_the_road_over_the_standing_bridge(ae, site):
    """A bridge's blocks are no natural ground, so a road solved again over one that stands only
    over its span has the same spans."""
    declare(site, bridge=structure("viaduct", "from = 31", "to = 33"))
    inputs = selectors(site)
    _, directory = settle(ae, site, inputs)
    before = solved_payload(site, "road", "solved")
    build_and_solve_the_road(ae, site, inputs, directory)
    assert solved_payload(site, "road", "solved") == before


def solve_the_road_over_abutments_in_its_ground(ae, site):
    """A road keeps the ground it found under a station, also where an abutment replaces it. Once
    it forgets, that station is off the ground, and the structure claims it already, so nothing is
    uncarried. The test structure's abutments go down to the floor of the site, so the road gains a
    span at each end."""
    declare(site, bridge=BRIDGE)
    inputs = selectors(site)
    _, directory = settle(ae, site, inputs)
    before = solved_payload(site, "road", "solved")
    built = build_and_solve_the_road(ae, site, inputs, directory)
    assert solved_payload(site, "road", "solved") == before
    (assembly(site) / "data/stores/roadfixture/road/stations.tops").unlink()
    solve_the_road(ae, site, built)
    assert solved_payload(site, "road", "solved") != before
    solve(ae, site, built)
    event = run(ae, site, "plan", *built)[-1]
    assert event["event"] == "finished", event
    assert {one["code"] for one in event["findings"]} == {"AE5007"}, event


def straighten_the_road(site):
    """Give the site the straight road and the walls and tunnels. Gives its inputs."""
    (assembly(site) / "road.ae").write_text(STRAIGHT_ROAD)
    # The fixture site names no component with a wall or a tunnel.
    edit(world_file(site), '"structurefixture"]', '"structurefixture", "walltunnelfixture"]')
    return inputs_with_the_kit_blocks(site)


def carry_with_walls_and_tunnels(ae, site, kind, *members):
    """A wall or a tunnel claims the deck as a bridge does."""
    declare(site, carrier=structure("viaduct", *members, kind=kind))
    inputs = straighten_the_road(site)
    event, _ = settle(ae, site, inputs)
    assert event["findings"] == [], event

    (assembly(site) / "carrier.ae").write_text(structure("viaduct", *members, "to = 14", kind=kind))
    event, _ = settle(ae, site, inputs)
    assert findings(event) == [STRAIGHT_UNCARRIED], event
    assert cells_of(event) == {cell for cell in STRAIGHT_VALLEY if cell[0] == 26}, event


def go_on_from_a_bridge_with_a_wall(ae, site):
    """A wall that goes on from a bridge claims the column where they meet, which hangs. That is
    not more than half of what either claims, so the two carry no stretch twice. The bridge's
    abutment and the wall's face stand in the same cells there, so the two are in one design file,
    and the plan warns of those cells alone."""
    wall = ("type = std_headwall", "ground = -60", "from = 14")
    both = structure("viaduct", "to = 14") + structure("parapet", *wall, kind="test_wall")
    declare(site, bridge=both)
    event, _ = settle(ae, site, straighten_the_road(site))
    found = [(code, name) for code, name, _ in findings(event)]
    assert found == [("AE3006", "viaduct"), ("AE3006", "parapet")], event
    met = {tuple(cell[::2]) for one in event["findings"] for cell in one["cells"]}
    assert met == {(25, 15), (25, 16), (25, 17)}, event


def split_a_slant_and_a_curve(ae, site):
    """Two structures that divide a road between them carry all of it, and one of the two leaves
    the rest of the road."""
    first = structure("first", "to = 26")
    declare(site, bridge=first + structure("second", "from = 27"))
    (assembly(site) / "road.ae").write_text(HIGH_ROAD)
    inputs = selectors(site)
    event, _ = settle(ae, site, inputs)
    assert event["findings"] == [], event
    assert formation_rows(solved_payload(site, "road", "formation")) == []

    (assembly(site) / "bridge.ae").write_text(first)
    for file in (assembly(site) / "data/solved").glob("second.*"):
        file.unlink()
    event, _ = plan(ae, site, inputs)
    ((code, name, message),) = findings(event)
    assert (code, name) == ("AE4173", "road") and ": stations 0 to 32" in message, event
    # A finding lists its lowest cells alone once it has more than 16.
    assert "cells_omitted" not in event["findings"][0], event
    assert cells_of(event) == HIGH_END, event


def carry_with_a_wall(ae, site):
    # The crest follows the ground beside the wall, which is kept well under the deck here, so that
    # the two set no cell twice.
    carry_with_walls_and_tunnels(ae, site, "test_wall", "type = std_headwall", "ground = -60")


def carry_with_a_tunnel(ae, site):
    carry_with_walls_and_tunnels(ae, site, "test_tunnel", "type = std_bored")


CARRIED_CHECKS = tuple(
    map(
        on_private_site,
        (
            delete_the_bridge,
            shorten_the_bridge,
            repoint_the_bridge,
            point_the_bridge_at_the_spur,
            double_the_bridge,
            double_the_bridge_in_one_file,
            interleave_two_bridges,
            go_on_from_a_bridge_with_a_wall,
            solve_the_road_over_the_standing_bridge,
            solve_the_road_over_abutments_in_its_ground,
            split_a_slant_and_a_curve,
            carry_with_a_wall,
            carry_with_a_tunnel,
        ),
    )
)
