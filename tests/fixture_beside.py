"""Checks of bridges that stand side by side, where one names the others in `beside`.

The plans are applied to the scripted mod, so that the Engine knows who built each block, as it
does in a world."""

from types import SimpleNamespace

import fixture_apply
from fixture_acceptance import accept_solution
from fixture_ae import run, solve_stale
from fixture_bridge import (
    BRIDGE_FILES, DECK, FLOOR, HELD_BENTS, ROAD, block_at, bridge, prepare, selectors)
from fixture_capture import AIR, planned_cells
from fixture_kits import hand_built, with_hand_built
import fixture_long_spans
from fixture_publication import private_site
from fixture_road import ROAD_FILES

MODERN = 'kit = "urban_infrastructure:kits/modern_concrete.aekit"'
# Where the main road of the diamond and its four ramps run, over flat ground 96 by 48 blocks.
DIAMOND = {
    "wn_bridge": f"[[45, {DECK}, 19], [24, {DECK}, 19], [8, {DECK}, 4]]",
    "ws_bridge": f"[[45, {DECK}, 29], [24, {DECK}, 29], [8, {DECK}, 44]]",
    "en_bridge": f"[[50, {DECK}, 19], [71, {DECK}, 19], [87, {DECK}, 4]]",
    "es_bridge": f"[[50, {DECK}, 29], [71, {DECK}, 29], [87, {DECK}, 44]]",
}


def side(name, path, *members):
    return bridge(name, (f"path = {path}", "width = 5", "type = std_bents", *members))


def straight(name, x, z, *members):
    return side(name, f"[[{x}, {DECK}, {z}], [45, {DECK}, {z}]]", *members)


def leaving(name, x, z, end, *members):
    """A bridge that runs beside the one at z = 16, 24 or 32 and then leaves it for `end`."""
    path = f"[[{x}, {DECK}, {z}], [26, {DECK}, {z}], [45, {DECK}, {end}]]"
    return side(name, path, "radius = [12]", *members)


def pair(x, z=21, named=True, members=()):
    """A viaduct and a ramp whose decks share an edge. The ramp begins at `x`, the viaduct at 2,
    so at 2 their supports are wanted at the same stations."""
    names = ("beside = [viaduct_bridge]",) if named else ()
    return (
        straight("viaduct_bridge", 2, 16),
        leaving("ramp_bridge", x, z, 40, MODERN, *names, *members))


def flat(x, y, z):
    return "stone" if y <= FLOOR - 3 else "dirt" if y <= FLOOR else "air"


class Built:
    """A site of bridges, with the blocks that the applied plans left in its world."""

    def __init__(self, runtime, site, chunks=(3, 3), ground=block_at):
        self.ae, self.site, self.placed, self.files = runtime / "ae", site, {}, {}
        prepare(site, "")
        (site / "bridge.ae").unlink()
        text = (site / "site.ae").read_text()
        bounds = f"max = [{16 * chunks[0] - 1}, 8, {16 * chunks[1] - 1}]"
        (site / "site.ae").write_text(text.replace("max = [31, 8, 31]", bounds))
        self.inputs = selectors(site, block_at=ground, chunks_x=chunks[0], chunks_z=chunks[1])

    def write(self, file, *texts):
        """Write a design file, the named bridges before those that name them."""
        (self.site / file).write_text("".join(texts))
        for text in texts:
            kind, name = text.split()[:2]
            self.files[name] = (kind, file)

    def world(self, extra=None):
        return with_hand_built(self.site, self.inputs, self.placed | (extra or {}))

    def accept(self, name, result):
        assert result["outcome"] == "done", (name, result)
        kind, file = self.files[name]
        members = BRIDGE_FILES if kind == "bridge" else ROAD_FILES
        accept_solution(self.site, result, name, members, file)
        return result["report"]["summary"]

    def solve(self, name, world, expect=0):
        args = ("solve", name, "--component", "urban_infrastructure", "--solver", "bridge")
        return run(self.ae, self.site, *args, *world, expect=expect)[-1]["result"]

    def build(self):
        """Solve what is pending in one run, accept it, plan it with no finding and apply the
        plan. Give the summaries by element."""
        world = self.world()
        results = solve_stale(self.ae, self.site, world)
        summaries = {name: self.accept(name, result) for name, result in results.items()}
        event = run(self.ae, self.site, "plan", *world)[-1]
        found = [one for one in event["findings"] if one["code"] != "AE5007"]
        assert event["event"] == "finished" and not found, event
        records = planned_cells(self.site / event["path"])
        if records:
            case = SimpleNamespace(ae=self.ae, site=self.site, inputs=world)
            fixture_apply.apply(case, event["plan_id"])
            self.placed |= {tuple(one["at"]): one.get("to", AIR) for one in records}
        return summaries

    def settle(self):
        """Solve every built bridge again by name, the named ones first. Nothing is left to
        write."""
        world = self.world()
        for name, (kind, _) in self.files.items():
            if kind == "bridge":
                self.accept(name, self.solve(name, world))
        event = run(self.ae, self.site, "plan", *world)[-1]
        assert event["event"] == "finished", event
        assert planned_cells(self.site / event["path"]) == [], event


def bridges_that_part(runtime, target):
    """Two bridges whose decks share an edge, with their supports in step and out of step, in one
    design file and in two. The one that names the other gives way, before and after they are
    built. Then either road moves in one run."""
    for x, apart in ((2, False), (2, True), (3, False), (3, True)):
        with private_site(target) as site:
            built = Built(runtime, site)
            viaduct, ramp = pair(x)
            if apart:
                built.write("viaduct.ae", viaduct)
                built.write("ramp.ae", ramp)
            else:
                built.write("bridge.ae", viaduct, ramp)
            summaries = built.build()
            assert "viaduct_bridge is in the way" in summaries["ramp_bridge"], (x, summaries)
            assert "stands at station" not in summaries["viaduct_bridge"], summaries
            built.settle()

    # The last case, out of step and in two files. The ramp moves, and then the viaduct, which
    # takes no notice of the ramp: its supports go where they are wanted.
    with private_site(target) as site:
        built = Built(runtime, site)
        viaduct, ramp = pair(3)
        built.write("viaduct.ae", viaduct)
        built.write("ramp.ae", ramp)
        built.build()
        built.settle()
        built.write("ramp.ae", pair(4)[1])
        summaries = built.build()
        assert sorted(summaries) == ["ramp_bridge"], summaries
        built.settle()
        # The ramp reads the viaduct, so the move of the viaduct solves both again.
        built.write("viaduct.ae", straight("viaduct_bridge", 5, 16))
        summaries = built.build()
        assert sorted(summaries) == ["ramp_bridge", "viaduct_bridge"], summaries
        assert "stands at station" not in summaries["viaduct_bridge"], summaries
        built.settle()


def a_bridge_names_two_built_before_it(runtime, target):
    """The bridge of a main road names two that were built before it, one on each side."""
    names = "beside = [north_bridge, south_bridge]"
    for x in (2, 3):
        with private_site(target) as site:
            built = Built(runtime, site)
            north = leaving("north_bridge", x, 19, 4, MODERN)
            south = leaving("south_bridge", x, 29, 44, MODERN)
            built.write("north.ae", north)
            built.write("south.ae", south)
            built.build()
            built.write("main.ae", straight("main_bridge", 2, 24, names))
            summaries = built.build()
            assert "_bridge is in the way" in summaries["main_bridge"], summaries
            built.settle()

    # A ramp moves, and then the main road.
    moved = (
        ("north.ae", leaving("north_bridge", 4, 19, 4, MODERN)),
        ("main.ae", straight("main_bridge", 5, 24, names)),
    )
    # A bridge that found another's built block read the list of bridges, so a change of one of them
    # solves all three.
    every = ["main_bridge", "north_bridge", "south_bridge"]
    with private_site(target) as site:
        built = Built(runtime, site)
        built.write("north.ae", leaving("north_bridge", 3, 19, 4, MODERN))
        built.write("south.ae", leaving("south_bridge", 3, 29, 44, MODERN))
        built.build()
        built.write("main.ae", straight("main_bridge", 2, 24, names))
        built.build()
        built.settle()
        for file, text in moved:
            built.write(file, text)
            summaries = built.build()
            assert sorted(summaries) == every, summaries
            built.settle()


def a_diamond_junction(runtime, target):
    """A main road on a bridge and four ramps that leave it, where each ramp's bridge names the
    main one, and where the main one names the four, which were built first."""
    ramps = ("wn_bridge", "ws_bridge", "en_bridge", "es_bridge")

    def main(*members):
        return side("main_bridge", f"[[2, {DECK}, 24], [93, {DECK}, 24]]", *members)

    def ramp(name, *members):
        return side(name, DIAMOND[name], "radius = [12]", MODERN, *members)

    with private_site(target) as site:
        built = Built(runtime, site, chunks=(6, 3), ground=flat)
        built.write("bridge.ae", main(), *(ramp(name, "beside = [main_bridge]") for name in ramps))
        summaries = built.build()
        for name in ramps:
            assert "main_bridge is in the way" in summaries[name], summaries
        assert "stands at station" not in summaries["main_bridge"], summaries
        built.settle()

    with private_site(target) as site:
        built = Built(runtime, site, chunks=(6, 3), ground=flat)
        for name in ramps:
            built.write(f"{name}.ae", ramp(name))
        built.build()
        built.write("main_bridge.ae", main(f"beside = [{', '.join(ramps)}]"))
        summaries = built.build()
        assert "wn_bridge is in the way" in summaries["main_bridge"], summaries
        assert "en_bridge is in the way" in summaries["main_bridge"], summaries
        built.settle()


def a_player_block_beside_another_bridge(runtime, target):
    """A fence that a person placed stops the solve beside another bridge, whether the other
    bridge covers its column or not."""
    fence = hand_built("minecraft:dark_oak_fence")
    both = ("viaduct_bridge", "ramp_bridge")
    cases = (
        # The column under the edges of both decks.
        (4, 20, (9, FLOOR + 1, 18), both),
        # Under the deck of the ramp alone, and under that of the viaduct alone.
        (3, 21, (12, FLOOR + 1, 22), ("ramp_bridge",)),
        (3, 21, (9, FLOOR + 1, 15), ("viaduct_bridge",)),
    )
    for x, z, at, stopped in cases:
        with private_site(target) as site:
            built = Built(runtime, site)
            built.write("bridge.ae", *pair(x, z))
            built.build()
            world = built.world({at: fence})
            for name in both:
                if name in stopped:
                    result = built.solve(name, world, expect=1)
                    words = "the minecraft:dark_oak_fence at [{}, {}, {}] is neither".format(*at)
                    assert words in result["report"]["summary"], (at, result)
                else:
                    built.accept(name, built.solve(name, world))


def a_bridge_that_no_bridge_names(runtime, target):
    """Blocks of a bridge that `beside` does not name stop nothing where nothing is set. Where a
    support is wanted they are in the way, and the words suggest `beside`."""
    with private_site(target) as site:
        built = Built(runtime, site)
        viaduct, ramp = pair(3, named=False)
        built.write("viaduct.ae", viaduct)
        built.build()
        built.write("ramp.ae", ramp)
        summary = built.build()["ramp_bridge"]
        assert "Name viaduct_bridge in beside to keep the supports clear" in summary, summary
        built.settle()

    low = side("low_bridge", f"[[16, {DECK - 4}, 11], [16, {DECK - 4}, 40]]").replace(
        "width = 5", "width = 9")
    # The beams of this one run over the low bridge, and it sets nothing where that one stands.
    with private_site(target) as site:
        built = Built(runtime, site)
        built.write("low.ae", low.replace("width = 9", "width = 5"))
        built.build()
        over = straight("over_bridge", 2, 21).replace("std_bents", "std_beam").replace(
            f"[[2, {DECK}, 21], [45, {DECK}, 21]]", f"[[10, {DECK}, 21], [23, {DECK}, 21]]")
        built.write("over.ae", over)
        built.build()
        built.settle()

    # Every place of one support is in the low bridge.
    held = HELD_BENTS.replace("at = 13/27 within = 0", "every = 12").replace(
        "bridge_type held_bents {", "bridge_type held_bents {\n  max_span = 11")
    for names, words in (
        ("beside = [low_bridge]", "In the way: low_bridge at [11, -60, 24]."),
        ("", "It is a block of the bridge low_bridge. Name low_bridge in beside."),
    ):
        with private_site(target) as site:
            built = Built(runtime, site)
            built.write("low.ae", low)
            built.build()
            ramp = straight("ramp_bridge", 2, 21, names).replace("std_bents", "held_bents")
            (built.site / "ramp.ae").write_text(held + ramp)
            stopped = run(built.ae, site, "solve", "--stale", *built.world(), expect=1)[-1]
            summary = stopped["result"]["report"]["summary"]
            assert words in summary, summary


def an_abutment_in_a_bridge_that_nothing_names(runtime, target):
    """The abutments of an arch bridge reach past its deck. Where the next bridge would set its own
    in them, the solve stops and names the arch bridge, a cell and `beside`."""

    def spanning(name, z, kind):
        path = f"[[8, {fixture_long_spans.DECK}, {z}], [56, {fixture_long_spans.DECK}, {z}]]"
        return bridge(
            name, (f"path = {path}", "width = 5", f"type = {kind}", "in_water = yes"))

    with private_site(target) as site:
        built = Built(runtime, site, chunks=(5, 4), ground=fixture_long_spans.block_at)
        built.write("arch.ae", spanning("arch_bridge", 24, "std_arch"))
        built.build()
        built.write("piers.ae", spanning("pier_bridge", 33, "std_piers"))
        stopped = run(built.ae, site, "solve", "--stale", *built.world(), expect=1)[-1]
        summary = stopped["result"]["report"]["summary"]
        assert summary == (
            "The bridge pier_bridge has no layout: at station 0, the minecraft:cobblestone at"
            " [8, -47, 31] is a block of the bridge arch_bridge. Name arch_bridge in beside."
        ), summary


def a_support_with_no_place(runtime, target):
    """An abutment has one place. Where a named bridge holds it, the solve stops and names that
    bridge and the cell."""
    with private_site(target) as site:
        built = Built(runtime, site)
        built.write("bridge.ae", *pair(2, 20))
        stopped = run(built.ae, site, "solve", "--stale", *built.world(), expect=1)[-1]
        summary = stopped["result"]["report"]["summary"]
        assert summary == (
            "A support of the bridge would stand in viaduct_bridge at [2, -49, 18]. Move the"
            " bridge or the support."
        ), summary


def a_road_beside_two_bridges(runtime, target):
    """Only the blocks of bridges are passed over: a built road under a bridge still has to be
    named in `crosses`."""
    lane = ROAD.replace("road road", "road lane").replace(
        f"[[2, {DECK}, 16], [29, {DECK}, 16]]", f"[[12, {FLOOR}, 8], [12, {FLOOR}, 40]]")
    with private_site(target) as site:
        built = Built(runtime, site)
        built.write("lane.ae", lane)
        built.build()
        built.write("bridge.ae", straight("over_bridge", 2, 24))
        stopped = run(built.ae, site, "solve", "--stale", *built.world(), expect=1)[-1]
        summary = stopped["result"]["report"]["summary"]
        assert "is neither known natural ground nor named in crosses" in summary, summary


def a_wrong_name_and_a_cycle(runtime, target):
    """A name in `beside` that is no bridge stops the solve, and so do names that go round."""

    def over(name, z, names=None):
        members = () if names is None else (f"beside = [{names}]",)
        return side(name, f"[[2, {DECK}, {z}], [29, {DECK}, {z}]]", *members)

    road = ROAD.replace("road road", "road lane")
    with private_site(target) as site:
        built = Built(runtime, site, chunks=(2, 2))

        def refused(*texts):
            (built.site / "bridge.ae").write_text("".join(texts))
            events = run(built.ae, site, "solve", "--stale", *built.world(), expect=1)
            found = [(one["code"], one["message"]) for one in events[-1].get("findings", [])]
            return found, events[-1]

        found, _ = refused(over("a", 8, "ghost"), over("b", 24))
        assert ("AE3003", "a cannot be lowered: unknown_read.") in found, found

        found, last = refused(over("a", 8, "lane"), road)
        summary = last["result"]["report"]["summary"]
        assert summary == (
            "The bridge a names lane in beside, which is not a bridge. Name a bridge there, or"
            " take lane out of beside."
        ), summary

        for texts, round_ in (
            ((over("a", 8, "a"), over("b", 24)), "a"),
            ((over("a", 8, "b"), over("b", 24, "a")), "a, b"),
            ((over("a", 4, "b"), over("b", 14, "c"), over("c", 24, "a")), "a, b, c"),
        ):
            found, _ = refused(*texts)
            assert ("AE8029", f"The pending solves cannot run: cycle for {round_}.") in found, found


BESIDE_CHECKS = (
    bridges_that_part,
    a_bridge_names_two_built_before_it,
    a_diamond_junction,
    a_player_block_beside_another_bridge,
    a_bridge_that_no_bridge_names,
    an_abutment_in_a_bridge_that_nothing_names,
    a_support_with_no_place,
    a_road_beside_two_bridges,
    a_wrong_name_and_a_cycle,
)
