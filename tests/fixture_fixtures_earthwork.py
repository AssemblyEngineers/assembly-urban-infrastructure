"""Fixtures in the area of an earthwork that fits them: on a pad it levels, beside a road on a hill
it cuts and on the parapet of a bridge whose banks it grades. The earthwork is solved again over
what stands, and again after the parts move."""

import fixture_bridge
from fixture_acceptance import STRUCTURE_FILES, accept_solution
from fixture_ae import run, solve_stale
from fixture_capture import AIR, planned_cells
from fixture_kits import with_hand_built
from fixture_publication import private_site
from fixture_road import ROAD_FILES

TOP = fixture_bridge.TOP
FENCE = "minecraft:dark_oak_fence"
DESIGNS = {
    "arch": ("arch.ae", fixture_bridge.BRIDGE_FILES),
    "road": ("road.ae", ROAD_FILES),
    "lamps": ("lamps.ae", STRUCTURE_FILES),
    "grade": ("grade.ae", "solved"),
}


def earthwork(areas, fits, *members):
    boxes = ", ".join(
        f"{{ box = {{ min = {list(low)} max = {list(high)} }} }}" for low, high in areas
    )
    lines = [f"areas = [{boxes}]", "cut_slope = 1", "fill_slope = 1", "replant = none", *members]
    if fits:
        lines.append(f"fits = [{', '.join(fits)}]")
    return "earthwork grade {\n" + "".join(f"  {line}\n" for line in lines) + "}\n"


def lamps(*members):
    return "fixtures lamps {\n" + "".join(f"  {line}\n" for line in members) + "}\n"


def write(site, **designs):
    for name, text in designs.items():
        (site / DESIGNS[name][0]).write_text(text)


def first_grade(ae, site, inputs):
    """Solve the earthwork by name, which an unsolved one needs, and accept the answer."""
    by_name = ("grade", "--component", "earthworks", "--solver", "earthwork")
    result = run(ae, site, "solve", *by_name, *inputs)[-1]["result"]
    assert result["outcome"] == "done", result
    accept_solution(site, result, "grade", "solved", DESIGNS["grade"][0])


def solved(ae, site, inputs):
    """Solve and accept what is pending, and give each summary by element."""
    results = solve_stale(ae, site, inputs)
    for name, result in results.items():
        assert result["outcome"] == "done", (name, result)
        design, members = DESIGNS[name]
        accept_solution(site, result, name, members, design)
    return {name: result["report"]["summary"] for name, result in results.items()}


def applied(ae, site, inputs):
    """Plan with no finding but that an element writes nothing. Give the inputs with the planned
    cells in the capture, and the block each of those cells gets."""
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished", event
    assert {found["code"] for found in event["findings"]} <= {"AE5007"}, event["findings"]
    placed = {
        tuple(cell["at"]): cell.get("to", AIR) for cell in planned_cells(site / event["path"])
    }
    return (with_hand_built(site, inputs, placed) if placed else inputs), placed


def settled(ae, site, inputs, pending):
    """Solve what is pending, which has to hold `pending`, and build the plan. Then solve what the
    build leaves pending, after which the plan is empty. Give the inputs, the summaries of the
    first solve and the block the plan puts in each cell."""
    summaries = solved(ae, site, inputs)
    assert set(pending) <= set(summaries), summaries
    built, placed = applied(ae, site, inputs)
    solved(ae, site, built)
    _, again = applied(ae, site, built)
    assert not again, sorted(again)[:8]
    return built, summaries, {at: to["block"] for at, to in placed.items()}


def fences(placed, block=FENCE):
    return sorted((x, z) for (x, _, z), to in placed.items() if to == block)


def bollards_on_a_leveled_pad(runtime, target):
    """A pad is built, then bollards on it, which the pad fits. The bollards move, and then the pad
    and the bollards go one block down."""
    ae = runtime / "ae"
    area = ((0, -62, 22), (9, -40, 30))

    def pad(level, fits):
        box = f"pads = [{{ box = {{ min = [3, -60, 24] max = [7, -40, 28] }} level = {level} }}]"
        return earthwork([area], fits, box)

    def row(level, z, every):
        members = ("part = bollard", f"every = {every}")
        return lamps(f"path = [[3, {level}, {z}], [7, {level}, {z}]]", *members)

    with private_site(target) as site:
        fixture_bridge.prepare(site, "")
        write(site, grade=pad(TOP - 1, []))
        inputs = fixture_bridge.selectors(site)
        first_grade(ae, site, inputs)
        inputs, _ = applied(ae, site, inputs)

        write(site, grade=pad(TOP - 1, ["lamps"]), lamps=row(TOP - 1, 26, 2))
        inputs, _, placed = settled(ae, site, inputs, ["grade", "lamps"])
        assert fences(placed) == [(3, 26), (5, 26), (7, 26)], fences(placed)

        write(site, lamps=row(TOP - 1, 24, 4))
        inputs, _, placed = settled(ae, site, inputs, ["grade", "lamps"])
        assert fences(placed) == [(3, 24), (7, 24)], fences(placed)
        assert fences(placed, AIR["block"]) == [(3, 26), (5, 26), (7, 26)], placed

        write(site, grade=pad(TOP - 2, ["lamps"]), lamps=row(TOP - 2, 24, 4))
        inputs, _, placed = settled(ae, site, inputs, ["grade", "lamps"])
        assert {at[1] for at, to in placed.items() if to == FENCE} == {TOP - 1}, placed


def bollards_beside_a_road_on_a_cut_hill(runtime, target):
    """A road's earthwork cuts a hill, and bollards stand beside the road where it cut. Then the
    bollards move."""
    ae = runtime / "ae"
    road = (
        f"road road {{\n  line = [[2, {TOP}, 26], [7, {TOP}, 26]]\n"
        '  radius = []\n  width = 3\n  kit = "kits/road.aekit"\n}\n'
    )
    areas = [((0, -62, 22), (9, -40, 30))]
    hill = {(x, TOP + 1, z): "dirt" for x in range(3, 7) for z in range(23, 30)}

    def row(every):
        members = ("part = bollard", f"every = {every}", "side = both", "offset = 2")
        return lamps("carries = road", *members)

    with private_site(target) as site:
        fixture_bridge.prepare(site, "")
        write(site, road=road, grade=earthwork(areas, ["road"]))
        inputs = fixture_bridge.selectors(site, hill)
        inputs, _, _ = settled(ae, site, inputs, ["grade", "road"])

        write(site, grade=earthwork(areas, ["road", "lamps"]), lamps=row(4))
        inputs, summaries, placed = settled(ae, site, inputs, ["grade", "lamps"])
        assert summaries["lamps"].startswith("4 of 4 places take a part."), summaries
        assert fences(placed) == [(x, z) for x in (2, 6) for z in (24, 28)], fences(placed)

        write(site, lamps=row(8))
        inputs, _, placed = settled(ae, site, inputs, ["grade", "lamps"])
        assert fences(placed, AIR["block"]) == [(6, 24), (6, 28)], placed


def lamps_on_a_bridge_with_banks(runtime, target):
    """Lamps on the parapet of a built bridge stand in the areas of the earthwork at its ends, which
    fits both. Fewer lamps, none and all of them again are each planned over what stands. An
    earthwork that fits only the bridge stops at them."""
    ae = runtime / "ae"
    areas = [((0, -62, 10), (3, -40, 22)), ((28, -62, 10), (31, -40, 22))]
    keep = "keep = [{ box = { min = [0, -44, 0] max = [31, 8, 31] } }]"

    def parapet(every, *members):
        return lamps("carries = arch", "slot = parapet", "part = lamp_single", every, *members)

    with private_site(target) as site:
        fixture_bridge.prepare(site, "")
        (site / "arch.ae").write_text(fixture_bridge.own("arch", 16))
        write(site, grade=earthwork(areas, ["arch"]))
        inputs = fixture_bridge.selectors(site)
        inputs, _, _ = settled(ae, site, inputs, ["arch", "grade"])

        write(site, grade=earthwork(areas, ["arch", "lamps"]), lamps=parapet("every = 8"))
        inputs, summaries, placed = settled(ae, site, inputs, ["grade", "lamps"])
        assert summaries["lamps"].startswith("8 of 8 places take a part."), summaries

        write(site, lamps=parapet("every = 16"))
        inputs, _, placed = settled(ae, site, inputs, ["grade", "lamps"])
        assert set(fences(placed, AIR["block"])) == {(x, z) for x in (10, 26) for z in (14, 18)}

        write(site, lamps=parapet("every = 16", keep))
        inputs, summaries, _ = settled(ae, site, inputs, ["grade", "lamps"])
        assert summaries["lamps"].startswith("0 of 4 places take a part."), summaries

        write(site, lamps=parapet("every = 8"))
        inputs, summaries, _ = settled(ae, site, inputs, ["grade", "lamps"])
        assert summaries["lamps"].startswith("8 of 8 places take a part."), summaries

        write(site, grade=earthwork(areas, ["arch"]))
        event = run(ae, site, "solve", "--stale", *inputs, expect=1)[-1]
        stop = event["result"]["report"]["summary"]
        assert "built or unknown block" in stop, event


def pylons_sunk_in_a_bank(runtime, target):
    """Pylons on a line at the foot of a bank that rises to the south, their posts 4 deep in it.
    An earthwork that fits them leaves the bank as it is."""
    ae = runtime / "ae"
    bank = {
        (x, TOP + up, z): "dirt"
        for x in range(10)
        for z in range(23, 32)
        for up in range(1, min(z - 22, 4) + 1)
    }
    row = lamps(
        f"path = [[2, {TOP}, 26], [8, {TOP}, 26]]",
        "part = pylon",
        'kit = "kits/fixtures.aekit"',
        "every = 3",
    )
    areas = [((0, -62, 22), (9, -36, 31))]

    with private_site(target) as site:
        fixture_bridge.prepare(site, "")
        write(site, lamps=row)
        inputs = fixture_bridge.selectors(site, bank)
        inputs, summaries, _ = settled(ae, site, inputs, ["lamps"])
        assert summaries["lamps"].startswith("3 of 3 places take a part."), summaries

        write(site, grade=earthwork(areas, ["lamps"]))
        first_grade(ae, site, inputs)
        _, placed = applied(ae, site, inputs)
        assert not placed, sorted(placed.items())[:8]


def a_road_of_stone_with_bollards_across_it(runtime, target):
    """A path of bollards crosses a built road of stone, which nothing tells from the ground. A
    keep box over the road leaves its columns to it, and the earthwork fits both."""
    ae = runtime / "ae"
    road = (
        f"road road {{\n  line = [[1, {TOP}, 26], [8, {TOP}, 26]]\n"
        '  radius = []\n  width = 3\n  kit = "kits/stone.aekit"\n}\n'
    )
    areas = [((0, -62, 22), (9, -40, 30))]
    keep = f"keep = [{{ box = {{ min = [0, {TOP}, 25] max = [9, {TOP + 8}, 27] }} }}]"
    row = lamps(f"path = [[4, {TOP}, 23], [4, {TOP}, 29]]", "part = bollard", "every = 2", keep)

    with private_site(target) as site:
        fixture_bridge.prepare(site, "")
        kit = (site / "data/kits/road.aekit").read_text()
        for block in ("gray_concrete", "smooth_stone"):
            kit = kit.replace(f'"minecraft:{block}"', '"minecraft:stone"')
        (site / "data/kits/stone.aekit").write_text(kit)
        write(site, road=road, grade=earthwork(areas, ["road"]))
        inputs = fixture_bridge.selectors(site)
        inputs, _, _ = settled(ae, site, inputs, ["grade", "road"])

        write(site, grade=earthwork(areas, ["road", "lamps"]), lamps=row)
        _, summaries, placed = settled(ae, site, inputs, ["grade", "lamps"])
        assert summaries["lamps"].startswith("2 of 4 places take a part. Skipped: keep_box 2."), (
            summaries
        )
        assert fences(placed) == [(4, 23), (4, 29)], fences(placed)


# Each has a site of its own, so they can run side by side.
FIXTURE_EARTHWORK_CHECKS = (
    bollards_on_a_leveled_pad,
    bollards_beside_a_road_on_a_cut_hill,
    lamps_on_a_bridge_with_banks,
    pylons_sunk_in_a_bank,
    a_road_of_stone_with_bollards_across_it,
)
