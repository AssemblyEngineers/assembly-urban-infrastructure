"""Structures whose saved record names blocks that the world no longer holds: after a rollback of
everything in an earthwork's fill, after a person cleared them and in a capture of a part."""

from functools import partial

import fixture_apply
import fixture_beside
from fixture_acceptance import STRUCTURE_FILES, accept_solution
from fixture_ae import run, solve_stale
from fixture_bridge import selectors
from fixture_capture import AIR, planned_cells
from fixture_fixtures_earthwork import earthwork
from fixture_kits import with_hand_built
from fixture_publication import private_site

FLOOR = fixture_beside.FLOOR
AREA = ((0, -62, 0), (47, -40, 47))
CHANGED = "This block changed since the Saved solution was accepted."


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

    def stopped(self, world):
        """Solve the wall in `world`, which has to stop, and give the report."""
        args = ("solve", "dyke", "--component", "urban_infrastructure", "--solver", "wall")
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


ROLLED_BACK_CHECKS = (
    *(partial(rolled_back, case) for case in FILLS),
    cleared_by_hand,
    captured_in_part,
)
