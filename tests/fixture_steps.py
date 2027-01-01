"""The edges of the steps of climbing bridges, read from the blocks of a plan by the real runtime.

Both shipped kits draw the curb as a top slab, which over a lower level leaves a half block of air
under itself, and give `curb_step`, a full block, for the edge of a step.
"""

import functools
import re

from fixture_ae import run
from fixture_bridge import BRIDGE_FILES, bridge, prepare, solve_and_accept, selectors
from fixture_capture import planned_cells
from fixture_publication import private_site
from fixture_world import assembly, assembly_file
import shipped_kits

# The highest dirt of the flat ground that the bridges stand over.
BED = -52
CHUNKS = (6, 5)
# In place of the box of the fixture site, so that the bridges stand side by side.
BOUNDS = ("max = [31, 8, 31]", "max = [95, 31, 79]")
# A line for each way a deck steps: its `path` and, where it bends, its `radius`.
LINES = {
    "up": ("[[4, -46, 6], [40, -42, 6]]", None),
    "down": ("[[52, -42, 6], [88, -46, 6]]", None),
    "hump": ("[[4, -46, 20], [22, -43, 20], [40, -46, 20]]", None),
    "slant": ("[[52, -46, 18], [88, -42, 36]]", None),
    "bend": ("[[6, -46, 36], [30, -43, 36], [30, -40, 62]]", "[6]"),
}
SIDES = ((1, 0), (-1, 0), (0, 1), (0, -1))


def flat(x, y, z):
    if y <= BED - 3:
        return "stone"
    return "dirt" if y <= BED else "air"


def designs(kit, lines=LINES, kind="std_piers"):
    """A bridge on each line, 5 wide and built of the kit a member names."""
    return "".join(
        bridge(
            name,
            (f"path = {path}", "width = 5", f"type = {kind}", f'kit = "{kit}"')
            + ((f"radius = {radius}",) if radius else ()),
        )
        for name, (path, radius) in lines.items()
    )


def planned(ae, site, inputs, lines=LINES):
    """Solve every bridge and plan with no finding, and give each bridge's blocks by position."""
    accepted = {name: ("bridge.ae", BRIDGE_FILES) for name in lines}
    solve_and_accept(ae, site, inputs, accepted)
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event
    bridges = {name: {} for name in lines}
    for one in planned_cells(site / event["path"]):
        if one["owner"] and "to" in one:
            bridges[one["owner"]["element"]][tuple(one["at"])] = one["to"]
    return bridges


def is_role(state, string):
    block, properties = shipped_kits.block_of(string)
    held = state["properties"]
    return state["block"] == block and all(held[key] == value for key, value in properties.items())


def curb_blocks(roles):
    """The curb, its step role and its double slab over a support."""
    return (roles["curb"], roles["curb_step"], roles["curb"].replace("type=top", "type=double"))


def deck_heights(cells, roles):
    """The height of the deck's surface in each column that has a block of it."""
    surface = (roles["deck"], *curb_blocks(roles))
    heights = {}
    for (x, y, z), state in cells.items():
        if any(is_role(state, string) for string in surface):
            heights[x, z] = max(y, heights.get((x, z), y))
    return heights


def lower_beside(heights, column):
    """The height of the lowest deck beside a column that is lower than its own, or None."""
    x, z = column
    beside = [heights[x + dx, z + dz] for dx, dz in SIDES if (x + dx, z + dz) in heights]
    return min((height for height in beside if height < heights[column]), default=None)


def lower_in_column(cells, roles, x, y, z):
    """A second course of the curb in a one-row deck can only be another station."""
    below = cells.get((x, y - 1, z))
    return below is not None and any(is_role(below, curb) for curb in curb_blocks(roles))


def edges_of_steps(cells, roles, without, bent):
    """The edge columns that stand over a lower deck beside them, with the two heights, and whether
    each is open: a place over the lower level with nothing, or with a top slab, which has air under
    itself."""
    heights = deck_heights(cells, roles)
    edges = {}
    for column, top in heights.items():
        x, z = column
        at_top = cells[x, top, z]
        if not any(is_role(at_top, curb) for curb in curb_blocks(roles)):
            continue
        lower = lower_beside(heights, column)
        if bent and lower is None and lower_in_column(without, roles, x, top, z):
            lower = top - 1
        if lower is None:
            # A double at a support can already be there without the kit's step role.
            if is_role(at_top, roles["curb_step"]):
                assert at_top == without[x, top, z], ("a step block with no step", column)
            continue
        over = [cells.get((x, y, z)) for y in range(lower + 1, top + 1)]
        edges[column] = any(state is None or is_role(state, roles["curb"]) for state in over)
    return edges


def assert_only_step_curbs_differ(with_step, without, roles):
    """The two plans set the same places. A block that differs is a curb over a lower deck, or a
    parapet that now joins to the full block beside it. Gives how many of each."""
    assert with_step.keys() == without.keys(), with_step.keys() ^ without.keys()
    heights = deck_heights(without, roles)
    curbs, parapets = 0, 0
    for at, state in with_step.items():
        was = without[at]
        if state == was:
            continue
        x, y, z = at
        if state["block"] == shipped_kits.block_of(roles["parapet"])[0]:
            assert was["block"] == state["block"], (at, was, state)
            parapets += 1
        else:
            assert any(is_role(was, curb) for curb in curb_blocks(roles)), (at, was, state)
            assert is_role(state, roles["curb_step"]), (at, was, state)
            assert lower_beside(heights, (x, z)) is not None or lower_in_column(
                without, roles, x, y, z
            ), (at, was, state)
            curbs += 1
    return curbs, parapets


def the_edges_of_the_steps_of_a_kit(name, runtime, target):
    """A bridge of each line, with the shipped kit and then with a copy of it that says nothing of
    steps."""
    ae = runtime / "ae"
    roles = shipped_kits.read(name).roles
    with private_site(target) as site:
        prepare(site, designs(f"urban_infrastructure:kits/{name}.aekit"))
        declared = assembly_file(site)
        narrow, wide = BOUNDS
        assert narrow in declared.read_text()
        declared.write_text(declared.read_text().replace(narrow, wide))
        inputs = selectors(site, block_at=flat, chunks_x=CHUNKS[0], chunks_z=CHUNKS[1])
        stepped = planned(ae, site, inputs)

        text = (shipped_kits.KITS / f"{name}.aekit").read_text()
        plain, removed = re.subn(r"(?m)^ *curb_step = .*\n", "", text)
        assert removed == 1
        (assembly(site) / "data/kits").mkdir(parents=True, exist_ok=True)
        (assembly(site) / "data/kits/plain_copy.aekit").write_text(plain)
        (assembly(site) / "bridge.ae").write_text(designs("kits/plain_copy.aekit"))
        as_before = planned(ae, site, inputs)

    for line, cells in stepped.items():
        without = as_before[line]
        closed = edges_of_steps(cells, roles, without, line == "bend")
        assert closed and not any(closed.values()), (line, [at for at in closed if closed[at]])
        left = edges_of_steps(without, roles, without, line == "bend")
        assert left.keys() == closed.keys() and any(left.values()), (line, sorted(left))
        for (x, y, z), state in without.items():
            if is_role(state, roles["curb_step"]):
                assert state["properties"]["type"] == "double" and (x, y - 1, z) in without
        curbs, parapets = assert_only_step_curbs_differ(cells, as_before[line], roles)
        assert curbs, line
        print(
            f"{name} {line}: {len(closed)} edge columns over a lower deck,"
            f" {sum(left.values())} open without curb_step, {curbs} curbs and {parapets} parapets differ"
        )


def over_supports(name, runtime, target):
    """Read the actual cap contacts of a level, climbing and bent deck in each kit."""
    lines = {
        "level": ("[[4, -46, 6], [40, -46, 6]]", None),
        "up": ("[[52, -46, 6], [88, -42, 6]]", None),
        "bend": LINES["bend"],
    }
    roles = shipped_kits.read(name).roles
    slab = shipped_kits.block_of(roles["curb"])[0]
    cap = shipped_kits.block_of(roles["cap"])[0]
    with private_site(target) as site:
        prepare(site, designs(f"urban_infrastructure:kits/{name}.aekit", lines, "std_bents"))
        declared = assembly_file(site)
        declared.write_text(declared.read_text().replace(*BOUNDS))
        inputs = selectors(site, block_at=flat, chunks_x=CHUNKS[0], chunks_z=CHUNKS[1])
        cells = planned(runtime / "ae", site, inputs, lines)

    for key, blocks in cells.items():
        contacts = 0
        for (x, y, z), state in blocks.items():
            if state["block"] != slab:
                continue
            below = blocks.get((x, y - 1, z), {}).get("block")
            if below == cap:
                contacts += 1
                assert state["properties"] == {"type": "double", "waterlogged": "false"}, (key, x, y, z)
            elif key == "level":
                # The first and last stations stand on abutments of the leg's block.
                expected = "double" if x in (4, 40) else "top"
                assert state["properties"]["type"] == expected, (key, x, y, z)
        assert contacts, (name, key)
        print(name, key, contacts, "slabs directly over caps")


STEP_CHECKS = tuple(
    functools.partial(check, name)
    for check in (the_edges_of_the_steps_of_a_kit, over_supports)
    for name in shipped_kits.NAMES
)
