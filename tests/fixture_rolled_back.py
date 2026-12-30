"""Structures whose saved record names blocks that the world doesn't hold: after a rollback of
everything in an earthwork's fill, after a person cleared them, in a capture of a part, after a
solve with another kit whose plan wasn't applied and while an apply's receipt is open."""

import re
from functools import partial

import fixture_apply
import fixture_beside
import shipped_kits
from fixture_acceptance import STRUCTURE_FILES, accept_solution
from fixture_ae import run, solve_stale
from fixture_bridge import selectors
from fixture_capture import AIR, planned_cells
from fixture_fixtures_earthwork import earthwork
from fixture_kits import hand_built, with_hand_built
from fixture_publication import private_site

FLOOR = fixture_beside.FLOOR
AREA = ((0, -62, 0), (47, -40, 47))
CHANGED = "This block changed since the Saved solution was accepted."
SHIPPED = "urban_infrastructure:kits/{}.aekit"
PLAIN, MODERN = SHIPPED.format("plain_stone"), SHIPPED.format("modern_concrete")


def grade(level=None):
    """An earthwork over the site, which levels a pad under the structures at `level`."""
    pad = f"pads = [{{ box = {{ min = [8, -60, 6] max = [39, -40, 30] }} level = {level} }}]"
    return earthwork([AREA], [], *([pad] if level else []))


def bridge(name, z):
    deck = FLOOR + 10
    return fixture_beside.side(name, f"[[8, {deck}, {z}], [39, {deck}, {z}]]")


def wall():
    return f"wall dyke {{\n  path = [[8, {FLOOR + 4}, 16], [39, {FLOOR + 4}, 16]]\n}}\n"


# The designs of a case and the level of the fill, into which a second solve takes the supports.
FILLS = {
    "a bridge": ({"viaduct_bridge": bridge("viaduct_bridge", 16)}, FLOOR + 4),
    "two bridges": (
        {name: bridge(name, z) for name, z in (("viaduct_bridge", 11), ("other_bridge", 24))},
        FLOOR + 4,
    ),
    "a wall": ({"dyke": wall()}, FLOOR + 3),
}


def lamps():
    return (
        f"fixtures lamps {{\n  path = [[8, {FLOOR}, 16], [39, {FLOOR}, 16]]\n"
        "  part = lamp_single\n  every = 8\n}\n"
    )


# The element, its design, its solver, the kit that builds it before the design gets another, which
# of its blocks somebody changes and to what.
KIT_CHANGES = {
    "lamps": ("lamps", lamps(), "fixtures", PLAIN, max, hand_built("minecraft:spruce_planks")),
    "a wall": ("dyke", wall(), "wall", "kits/stone.aekit", min, AIR),
    "a bridge": ("viaduct_bridge", bridge("viaduct_bridge", 16), "bridge", PLAIN, min, AIR),
}


class Site(fixture_beside.Built):
    """A site of structures over flat ground, on which an earthwork may raise a fill."""

    def __init__(self, runtime, site):
        super().__init__(runtime, site, ground=fixture_beside.flat)

    def put(self, name, text, members=STRUCTURE_FILES):
        (self.site / (name + ".ae")).write_text(text)
        self.files[name] = members

    def accept(self, name, result):
        assert result["outcome"] == "done", (name, result["report"])
        accept_solution(self.site, result, name, self.files[name], name + ".ae")
        return result["report"]["summary"]

    def build(self):
        world = self.world()
        results = solve_stale(self.ae, self.site, world)
        summaries = {name: self.accept(name, result) for name, result in results.items()}
        event = run(self.ae, self.site, "plan", *world)[-1]
        # A fill and what stands in it write some cells in turn, which the plan notes.
        found = [one for one in event["findings"] if one["code"] not in ("AE5007", "AE5008")]
        assert event["event"] == "finished" and not found, event
        records = planned_cells(self.site / event["path"])
        if records:
            self.receipts.append(fixture_apply.apply(self.case(world), event["plan_id"]))
            self.placed |= {tuple(one["at"]): one.get("to", AIR) for one in records}
        return summaries

    def roll_back(self):
        for receipt in reversed(self.receipts):
            for cell in fixture_apply.rollback(self.case(self.world()), receipt):
                self.placed[tuple(cell["at"])] = cell["write"]
        self.receipts = []
        assert not self.standing(), list(self.standing().items())[:5]

    def stopped(self, world, name="dyke", solver="wall"):
        """Solve `name` in `world`, which has to stop, and give the report."""
        args = ("solve", name, "--component", "urban_infrastructure", "--solver", solver)
        result = run(self.ae, self.site, *args, *world, expect=1)[-1]["result"]
        assert result["outcome"] == "stopped" and result["files"] == [], result
        return result["report"]

    def part_of_the_world(self):
        """The world in a capture that ends before the far end of the wall."""
        inputs = selectors(self.site, block_at=self.ground, chunks_x=2, chunks_z=3)
        held = {at: block for at, block in self.placed.items() if at[0] < 32}
        return with_hand_built(self.site, inputs, held)


def dropped(name, summary):
    """The sentences with which `summary` says that the record of `name` was dropped."""
    said = f"The saved record of {name} was dropped"
    assert said in summary, summary
    return summary[summary.index(said) :]


def rolled_back(case, runtime, target):
    """A structure that stands in a fill takes the fill for the first ground when it is solved
    again. The rollback removes the fill, and the next solve has to make the first plan again."""
    designs, level = FILLS[case]
    with private_site(target) as site:
        built = Site(runtime, site)
        for name, text in designs.items():
            built.put(name, text)
        built.put("grade", grade(level), "solved")
        built.build()
        first = built.standing()
        built.build()
        built.roll_back()
        summaries = built.build()
        said = [dropped(name, summaries[name]) for name in designs]
        again = built.standing()
        assert again == first, [at for at in first.keys() | again if first.get(at) != again.get(at)]
    print(f"{case} in a fill, rolled back: {len(first)} cells compared, all as first built.")
    print(*said, sep="\n")


def cleared_by_hand(runtime, target):
    """One block that the wall set keeps it standing, and the solve stops as it did. With that
    block gone too nothing shows the wall, and it is solved as never built."""
    with private_site(target) as site:
        built = Site(runtime, site)
        built.put("dyke", wall())
        built.build()
        set_by_the_wall = [at for at, block in built.standing().items() if block != AIR]
        last = max(set_by_the_wall, key=lambda at: at[1])
        built.placed |= {at: AIR for at in set_by_the_wall if at != last}
        report = built.stopped(built.world())
        assert report["summary"].count(CHANGED) == 1, report
        assert "was dropped" not in report["summary"], report
        print(f"cleared but {list(last)} of {len(set_by_the_wall)} blocks: {report['summary']}")
        built.placed[last] = AIR
        world = built.world()
        summaries = {
            name: built.accept(name, result)
            for name, result in solve_stale(built.ae, built.site, world).items()
        }
    print(f"cleared {len(set_by_the_wall)} blocks: {dropped('dyke', summaries['dyke'])}")


def captured_in_part(runtime, target):
    """A capture that leaves out the far end of the wall can't show that the wall is gone, whether
    it stands there or everything was rolled back."""
    said = "To tell whether dyke still stands, capture at least the box from "
    with private_site(target) as site:
        built = Site(runtime, site)
        built.put("dyke", wall())
        built.build()
        far = [at for at in built.standing() if at[0] >= 32]
        assert far, built.standing()
        standing = dict(built.placed)
        whole = built.stopped(built.part_of_the_world())
        # With the captured part cleared, only the part outside can still stand.
        built.placed |= {at: AIR for at, block in standing.items() if at[0] < 32 and block != AIR}
        only_far = built.stopped(built.part_of_the_world())
        built.placed = standing
        built.roll_back()
        undone = built.stopped(built.part_of_the_world())
    reports = {"standing": whole, "only the far end standing": only_far, "rolled back": undone}
    for case, report in reports.items():
        assert said in report["summary"], report
        assert all(said in stop["reason"] for stop in report["stops"]), report
        assert "was dropped" not in report["summary"], report
        print(f"{case}, {len(far)} cells outside the capture: {report['summary']}")


def stone_kit(site):
    """A site's own kit, kits/stone.aekit, which builds a wall of plain stone."""
    text = (shipped_kits.KITS / "plain_stone.aekit").read_text()
    text = re.sub(r"(?m)^kit \w+ \{", "kit stone {", text)
    for role in ("wall", "band", "plinth", "coping", "footing"):
        text = re.sub(rf'(?m)^    {role} = ".*"$', f'    {role} = "minecraft:stone"', text)
    (site / "data/kits").mkdir(parents=True, exist_ok=True)
    (site / "data/kits/stone.aekit").write_text(text)


def with_kit(design, kit):
    return design[: design.rindex("}")] + f'  kit = "{kit}"\n}}\n'


def kit_changed(case, runtime, target):
    """A solve with another kit whose plan isn't applied leaves a solved file that names blocks
    which were never written. With one block changed by hand the solve stops as it did, since the
    Engine still finds the others as the plan wrote them."""
    name, design, solver, old, pick, by_hand = KIT_CHANGES[case]
    with private_site(target) as site:
        built = Site(runtime, site)
        stone_kit(site)
        built.put(name, with_kit(design, old))
        built.build()
        built.put(name, with_kit(design, MODERN))
        for one, result in solve_stale(built.ae, site, built.world()).items():
            built.accept(one, result)
        own = [at for at, block in built.standing().items() if block != AIR]
        spot = pick(own, key=lambda at: (at[1], at))
        built.placed[spot] = by_hand
        report = built.stopped(built.world(), name, solver)
    assert CHANGED in report["summary"] and "was dropped" not in report["summary"], report
    cell = {"min": list(spot), "max": list(spot)}
    assert any(stop["box"] == cell for stop in report["stops"]), (spot, report)
    print(f"{case} of another kit, {list(spot)} changed, {len(own)} blocks: {report['summary']}")


def lose_the_apply(built):
    """Apply what the site now plans, and lose the connection, so that a receipt stays open."""
    world = built.world()
    event = run(built.ae, built.site, "plan", *world)[-1]
    assert event["event"] == "finished" and planned_cells(built.site / event["path"]), event
    fixture_apply.apply_cut_off(built.case(world), event["plan_id"])


def apply_lost(case, other, runtime, target):
    """An apply lost its connection: that of the other kit's plan, or with `other` that of a wall
    beside the structure, before the other kit's solve. While its receipt is open the Engine gives
    no block of the site as the structure's own, and the structure's history still does. With one
    block changed by hand the solve stops, and with that block put right the structure can be taken
    out."""
    name, design, solver, old, pick, by_hand = KIT_CHANGES[case]
    with private_site(target) as site:
        built = Site(runtime, site)
        stone_kit(site)
        built.put(name, with_kit(design, old))
        built.build()
        own = {at: block for at, block in built.standing().items() if block != AIR}
        if other:
            beside = f"[[8, {FLOOR + 4}, 40], [20, {FLOOR + 4}, 40]]"
            built.put("other", f"wall other {{\n  path = {beside}\n}}\n")
            for one, result in solve_stale(built.ae, site, built.world()).items():
                built.accept(one, result)
            lose_the_apply(built)
        built.put(name, with_kit(design, MODERN))
        for one, result in solve_stale(built.ae, site, built.world()).items():
            built.accept(one, result)
        if not other:
            lose_the_apply(built)
        spot = pick(own, key=lambda at: (at[1], at))
        built.placed[spot] = by_hand
        report = built.stopped(built.world(), name, solver)
        assert CHANGED in report["summary"] and "was dropped" not in report["summary"], report
        cell = {"min": list(spot), "max": list(spot)}
        assert any(stop["box"] == cell for stop in report["stops"]), (spot, report)
        built.placed[spot] = own[spot]
        built.put(name, with_kit(design, MODERN).replace("kit =", "remove = yes\n  kit ="))
        for one, result in solve_stale(built.ae, site, built.world()).items():
            built.accept(one, result)
        event = run(built.ae, site, "plan", *built.world())[-1]
        assert event["event"] == "finished", event
        given = {tuple(one["at"]) for one in planned_cells(site / event["path"])}
        assert set(own) <= given, sorted(set(own) - given)
    whose = "a wall beside it" if other else "the other kit"
    print(f"{case}, apply of {whose} lost, {list(spot)} changed: {report['summary']}")
    print(f"put right and taken out: all {len(own)} blocks given back")


def kit_applied(case, runtime, target):
    """Here the other kit's plan is applied to a structure in a fill, and everything is rolled back.
    No block of either kit is left, and the record is dropped."""
    name, design, _, old, _, _ = KIT_CHANGES[case]
    with private_site(target) as site:
        built = Site(runtime, site)
        stone_kit(site)
        built.put(name, with_kit(design, old))
        built.put("grade", grade(FILLS[case][1]), "solved")
        built.build()
        built.build()
        built.put(name, with_kit(design, MODERN))
        built.build()
        built.roll_back()
        summary = built.build()[name]
    print(f"{case} of the other kit in a fill, rolled back: {dropped(name, summary)}")


ROLLED_BACK_CHECKS = (
    *(partial(rolled_back, case) for case in FILLS),
    cleared_by_hand,
    captured_in_part,
    *(partial(kit_changed, case) for case in KIT_CHANGES),
    *(partial(apply_lost, case, False) for case in ("lamps", "a wall")),
    *(partial(apply_lost, case, True) for case in ("lamps", "a bridge")),
    *(partial(kit_applied, case) for case in KIT_CHANGES if case in FILLS),
)
