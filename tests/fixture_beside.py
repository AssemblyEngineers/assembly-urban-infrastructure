"""Checks of bridges that stand side by side, where one names the others in `beside`.

The plans are applied to the scripted mod, so that the Engine knows who built each block, as it
does in a world."""

import re
from pathlib import Path
from types import SimpleNamespace

import fixture_apply
from fixture_acceptance import accept_solution, solved_payload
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


def spanning(name, z, kind, *members, end=None):
    """A bridge from bank to bank of the water of fixture_long_spans."""
    last = z if end is None else end
    path = f"[[8, {fixture_long_spans.DECK}, {z}], [56, {fixture_long_spans.DECK}, {last}]]"
    members = (f"path = {path}", "width = 5", f"type = {kind}", "in_water = yes", *members)
    return bridge(name, members)


def flat(x, y, z):
    return "stone" if y <= FLOOR - 3 else "dirt" if y <= FLOOR else "air"


class Built:
    """A site of bridges, with the blocks that the applied plans left in its world."""

    def __init__(self, runtime, site, chunks=(3, 3), ground=block_at):
        self.ae, self.site, self.placed, self.files = runtime / "ae", site, {}, {}
        self.ground, self.receipts = ground, []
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
            for kind, name in re.findall(r"^(bridge|road) (\w+) \{", text, re.MULTILINE):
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

    def build(self, *expected):
        """Solve what is pending in one run, accept it, plan it with no finding but those of the
        expected codes and apply the plan. Give the summaries by element."""
        world = self.world()
        results = solve_stale(self.ae, self.site, world)
        summaries = {name: self.accept(name, result) for name, result in results.items()}
        event = run(self.ae, self.site, "plan", *world)[-1]
        found = [one for one in event["findings"] if one["code"] not in ("AE5007", *expected)]
        assert event["event"] == "finished" and not found, event
        records = planned_cells(self.site / event["path"])
        if records:
            receipt = fixture_apply.apply(self.case(world), event["plan_id"])
            self.receipts.append(receipt)
            self.placed |= {tuple(one["at"]): one.get("to", AIR) for one in records}
        return summaries

    def case(self, world):
        return SimpleNamespace(ae=self.ae, site=self.site, inputs=world)

    def standing(self):
        """The blocks that the applied plans left where the ground had another."""
        return {
            at: block
            for at, block in self.placed.items()
            if block["block"] != "minecraft:" + self.ground(*at)
        }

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


def alone(runtime, target, text, chunks=(3, 3), ground=block_at):
    """The blocks that a bridge leaves when it is the only one on the site."""
    with private_site(target) as site:
        built = Built(runtime, site, chunks=chunks, ground=ground)
        built.write("alone.ae", text)
        built.build()
        return built.standing()


def same(built, expected, view=dict):
    """The world holds these blocks over its ground, and no others."""
    got, expected = view(built.standing()), view(expected)
    wrong = sorted(at for at in got.keys() | expected.keys() if got.get(at) != expected.get(at))
    shown = [(at, got.get(at), expected.get(at)) for at in wrong[:8]]
    assert not wrong, (len(wrong), shown)


def shapes(cells):
    """The blocks without the sides that they join. The scripted mod does not join or part a pane
    or a wall when the block beside it comes or goes, as the game does."""
    sides = ("north", "east", "south", "west", "up")
    return {
        at: (block["block"], {k: v for k, v in block.get("properties", {}).items() if k not in sides})
        for at, block in cells.items()
    }


def solved(built, name):
    """The bytes of an element's solved files."""
    return {
        file.name: solved_payload(built.site, name, file.name.split(".", 1)[1])
        for file in (built.site / "data/solved").glob(name + ".*")
    }


def fixed_arch():
    """The shipped arch with its springings held to their stations, under a name of its own."""
    library = (Path(__file__).parents[1] / "library/bridges.ae").read_text()
    body = library.split("bridge_type std_arch {")[1].split("\n}\n")[0]
    body, held = re.subn(r"(\n *at = [01])\n", r"\1\n      within = 0\n", body)
    assert held == 2, "std_arch no longer has a springing at each end"
    return "bridge_type fixed_arch {" + body + "\n}\n"


def removed(text):
    """The design text with `remove = yes` on its last element."""
    assert text.endswith("\n}\n"), text
    return text[: -len("}\n")] + "  remove = yes\n}\n"


def moved_and_taken_out(built, ramp, first, away, named):
    """The named bridge moves off the other's end, and then leaves. Each time the bridge that
    named it fills its own end again. `away` is the text of the moved bridge and `named` what it
    then leaves alone."""
    both = ["ramp_bridge", "viaduct_bridge"]
    built.write(first, away)
    assert sorted(built.build()) == both
    same(built, ramp | named, shapes)
    built.settle()
    built.write(first, removed(away))
    assert sorted(built.build()) == both
    same(built, ramp, shapes)
    built.settle()


def abutments_that_meet(runtime, target):
    """An arch bridge and a bridge on piers 9 blocks apart, whose decks do not touch and whose ends
    do. Whichever names the other leaves it the cells that it fills itself, so that the two stand
    as each does alone, whether or not the named one is built first. The springings of std_arch
    have other places within reach and go to one, so the arch that names is not as it is alone."""
    ground, chunks = fixture_long_spans.block_at, (5, 4)
    for kind, declared, z, other, there, away, stays in (
        ("std_piers", "", 33, "std_arch", 24, 16, True),
        ("fixed_arch", fixed_arch(), 24, "std_piers", 33, 41, True),
        ("std_arch", "", 24, "std_piers", 33, 41, False),
    ):
        ramp = alone(
            runtime, target, declared + spanning("ramp_bridge", z, kind, MODERN), chunks, ground)
        texts = [spanning("viaduct_bridge", at, other) for at in (there, away)]
        viaduct, moved = (alone(runtime, target, text, chunks, ground) for text in texts)
        shared = {at for at in ramp.keys() & viaduct.keys() if ramp[at] != viaduct[at]}
        assert shared, (kind, "the two ends no longer meet")
        naming = declared + spanning("ramp_bridge", z, kind, MODERN, "beside = [viaduct_bridge]")

        with private_site(target) as site:
            built = Built(runtime, site, chunks=chunks, ground=ground)
            built.write("viaduct.ae", texts[0])
            built.build()
            built.write("ramp.ae", naming)
            built.build()
            stood = ramp | viaduct if stays else built.standing()
            assert stays or stood != ramp | viaduct, (kind, "the springings did not move")
            assert viaduct.keys() <= stood.keys(), kind
            same(built, stood)
            built.settle()
            files = solved(built, "ramp_bridge")
            moved_and_taken_out(built, ramp, "viaduct.ae", texts[1], moved)

        with private_site(target) as site:
            built = Built(runtime, site, chunks=chunks, ground=ground)
            built.write("bridge.ae", texts[0], naming)
            built.build()
            same(built, stood)
            built.settle()
            assert solved(built, "ramp_bridge") == files, kind
            built.write("bridge.ae", removed(texts[0]), naming)
            built.build()
            same(built, ramp, shapes)
            built.settle()


# A pier in the middle of a viaduct, wider than its deck, with a cap and a footing 3 deep that
# both reach past the deck.
BROAD_PIER = """bridge_type broad_pier {
  guides = [ { name = edge side = both } ]
  supports = [ { part = pier at = 1/2 within = 0 wide = 9 cap = cap cap_out = 2 footing = footing
    footing_deep = 3 } ]
}
"""
# A deck on beams with a pier every 8 blocks.
BEAMED = """bridge_type beamed {
  guides = [
    { name = edge side = both },
    { name = beam base = soffit up = -1 wide = 2 deep = 2 part = beam }
  ]
  supports = [ { part = pier every = 8 to = beam footing = footing } ]
}
"""
# Nothing but the walls under the two ends.
WALLS = """bridge_type walls {
  abutment = pier
  guides = [ { name = edge side = both } ]
  supports = []
}
"""


# Piers that have to stand at the ends, broad enough to reach a bridge beside.
FOOTED = """bridge_type footed {
  guides = [ { name = edge side = both } ]
  supports = [
    { part = pier at = 0 within = 0 wide = 7 cap = cap cap_out = 1 footing = footing footing_deep = 3 },
    { part = pier at = 1 within = 0 wide = 7 cap = cap cap_out = 1 footing = footing footing_deep = 3 }
  ]
}
"""


def viaduct(kind, z=16):
    return straight("viaduct_bridge", 2, z).replace("std_bents", kind)


def walls(path, *members):
    return side("ramp_bridge", path, MODERN, *members).replace("std_bents", "walls")


def an_abutment_meets_a_pier(runtime, target):
    """A bridge ends beside the middle of another: in its pier, in the corner of its pier's
    footing, and from over it, down through its deck and beams. It leaves those blocks to the
    other bridge, and takes them back when that one moves off."""
    above = [[18, DECK + 6, 40], [18, DECK + 6, 16]]
    cases = (
        ("pier", BROAD_PIER, "broad_pier", f"[[24, {DECK}, 21], [45, {DECK}, 21]]", 8),
        ("corner", BROAD_PIER, "broad_pier", f"[[25, {DECK}, 23], [45, {DECK}, 23]]", 8),
        ("deck", BEAMED, "beamed", f"{above}", 6),
    )
    for case, declared, kind, path, away in cases:
        texts = [declared + viaduct(kind, z) for z in (16, away)]
        ramp = alone(runtime, target, WALLS + walls(path), ground=flat)
        named, moved = (alone(runtime, target, text, ground=flat) for text in texts)
        shared = sorted(ramp.keys() & named.keys())
        assert shared, (case, "the ends no longer meet")
        if case == "corner":
            columns = {(x, z) for x, _, z in shared}
            top = max(y for x, y, z in ramp if (x, z) in columns)
            assert len(columns) == 1 and top > max(y for _, y, _ in shared) + 3, (columns, top)
        naming = WALLS + walls(path, "beside = [viaduct_bridge]")
        with private_site(target) as site:
            built = Built(runtime, site, ground=flat)
            built.write("viaduct.ae", texts[0])
            built.build()
            built.write("ramp.ae", naming)
            built.build()
            stood = built.standing()
            assert shapes(stood) == shapes(ramp | named), case
            built.settle()
            moved_and_taken_out(built, ramp, "viaduct.ae", texts[1], moved)
        with private_site(target) as site:
            built = Built(runtime, site, ground=flat)
            built.write("viaduct.ae", texts[0])
            built.write("ramp.ae", naming)
            built.build()
            same(built, stood, shapes)
            built.settle()


def an_abutment_that_the_other_bridge_fills(runtime, target):
    """A narrower bridge whose deck lies on another's, between its parapets, with the same two ends.
    The other bridge fills both of its abutments, so it sets its deck alone, which those blocks
    hold."""
    path = "[[2, {0}, 16], [45, {0}, 16]]"
    named = WALLS + viaduct("walls").replace("width = 5", "width = 7")
    over = walls(path.format(DECK + 1), "beside = [viaduct_bridge]")
    below = alone(runtime, target, named, ground=flat)
    ramp = alone(runtime, target, WALLS + walls(path.format(DECK + 1)), ground=flat)
    assert any(at in below for at in ramp), "the ends no longer meet"
    with private_site(target) as site:
        built = Built(runtime, site, ground=flat)
        built.write("viaduct.ae", named)
        built.build()
        built.write("ramp.ae", over)
        built.build()
        stood = built.standing()
        assert shapes(stood) == shapes(ramp | below), "the two do not stand as one"
        assert all(y > DECK for _, y, _ in stood.keys() - below.keys())
        built.settle()
    with private_site(target) as site:
        built = Built(runtime, site, ground=flat)
        built.write("viaduct.ae", named)
        built.write("ramp.ae", over)
        built.build()
        same(built, stood, shapes)
        built.settle()


# A wide pier at each end of the line, with no other place to go to.
ENDED = """bridge_type ended {
  guides = [ { name = edge side = both } ]
  supports = [
    { part = pier at = 0 within = 0 wide = 9 },
    { part = pier at = 1 within = 0 wide = 9 }
  ]
}
"""


def a_pier_at_an_end_leaves_a_column(runtime, target):
    """A pier that a type places at an end of the line shares as an abutment does: a column of it,
    from under the deck down, is in the other bridge's abutment, which is not built yet."""
    named = WALLS + viaduct("walls")

    def over(*members):
        return ENDED + straight("ramp_bridge", 2, 22, *members).replace("std_bents", "ended")

    below = alone(runtime, target, named, ground=flat)
    ramp = alone(runtime, target, over(), ground=flat)
    assert any(y > FLOOR for _, y, _ in ramp.keys() & below.keys()), "the ends no longer meet"
    with private_site(target) as site:
        built = Built(runtime, site, ground=flat)
        built.write("viaduct.ae", named)
        built.write("ramp.ae", over("beside = [viaduct_bridge]"))
        built.build()
        same(built, ramp | below, shapes)
        built.settle()


def abutments_on_a_slant(runtime, target):
    """The same as `abutments_that_meet`, with both lines at an angle to the blocks. Only the two
    ends are compared with each bridge alone: a pier along the line goes on moving."""
    ground, chunks = fixture_long_spans.block_at, (5, 4)

    def ends(cells):
        return {at: block for at, block in shapes(cells).items() if not 10 < at[0] < 53}

    for kind, declared, z, other, there in (
        ("std_piers", "", 25, "std_arch", 16),
        ("fixed_arch", fixed_arch(), 16, "std_piers", 25),
    ):
        text = spanning("viaduct_bridge", there, other, end=there + 14)
        named = alone(runtime, target, text, chunks, ground)
        ramp = declared + spanning("ramp_bridge", z, kind, MODERN, end=z + 14)
        ramp = alone(runtime, target, ramp, chunks, ground)
        naming = declared + spanning(
            "ramp_bridge", z, kind, MODERN, "beside = [viaduct_bridge]", end=z + 14)
        with private_site(target) as site:
            built = Built(runtime, site, chunks=chunks, ground=ground)
            built.write("viaduct.ae", text)
            built.build()
            built.write("ramp.ae", naming)
            built.build()
            stood = built.standing()
            assert any(at in named for at in ends(ramp)), (kind, "the ends no longer meet")
            assert ends(stood) == ends(ramp | named), kind
            built.settle()
        with private_site(target) as site:
            built = Built(runtime, site, chunks=chunks, ground=ground)
            built.write("bridge.ae", text, naming)
            built.build()
            same(built, stood)


def a_named_bridge_goes_and_the_other_is_not_solved(runtime, target):
    """A bridge that left cells to another is stale when that one leaves, so no plan takes the
    other away alone. A rollback of the other's apply is made good by the next plan."""
    named = BROAD_PIER + viaduct("broad_pier")
    naming = WALLS + walls(f"[[25, {DECK}, 23], [45, {DECK}, 23]]", "beside = [viaduct_bridge]")

    def refused(built):
        event = run(built.ae, built.site, "plan", *built.world(), expect=1)[-1]
        return {one["name"] for one in event["findings"] if one["code"] == "AE3005"}

    def both_built(site):
        built = Built(runtime, site, ground=flat)
        built.write("viaduct.ae", named)
        built.build()
        built.write("ramp.ae", naming)
        built.build()
        return built

    with private_site(target) as site:
        built = both_built(site)
        built.write("viaduct.ae", removed(named))
        assert refused(built) == {"ramp_bridge", "viaduct_bridge"}
        built.accept("viaduct_bridge", built.solve("viaduct_bridge", built.world()))
        assert refused(built) == {"ramp_bridge"}

    with private_site(target) as site:
        built = both_built(site)
        before = built.standing()
        cells = fixture_apply.rollback(built.case(built.world()), built.receipts[0])
        built.placed |= {tuple(cell["at"]): cell["write"] for cell in cells}
        assert refused(built) == {"ramp_bridge", "viaduct_bridge"}
        built.build()
        same(built, before)
        built.settle()


def a_support_with_no_place(runtime, target):
    """An abutment leaves to a named bridge only its full blocks. Where a parapet of that bridge
    stands in the abutment, the solve stops and names the bridge and the cell. So does a pier at an
    end, which could leave that bridge its footing but not its parapet. A pier with one place in the
    middle of the line is no end: it stops at that bridge's deck and leaves it nothing."""
    with private_site(target) as site:
        built = Built(runtime, site)
        viaduct_text = straight("viaduct_bridge", 2, 16)
        above = f"[[2, {DECK + 2}, 20], [45, {DECK + 2}, 20]]"
        built.write("bridge.ae", viaduct_text, WALLS + walls(above, "beside = [viaduct_bridge]"))
        stopped = run(built.ae, site, "solve", "--stale", *built.world(), expect=1)[-1]
        summary = stopped["result"]["report"]["summary"]
        assert summary == (
            f"A support of the bridge would stand in viaduct_bridge at [2, {DECK + 1}, 18]. Move"
            " the bridge or the support."
        ), summary

    with private_site(target) as site:
        built = Built(runtime, site, ground=flat)
        ends = f"[[8, {DECK + 6}, 21], [45, {DECK + 6}, 21]]"
        piered = walls(ends, "beside = [viaduct_bridge]").replace("type = walls", "type = footed")
        built.write("bridge.ae", BEAMED + viaduct("beamed"), FOOTED + piered)
        stopped = run(built.ae, site, "solve", "--stale", *built.world(), expect=1)[-1]
        summary = stopped["result"]["report"]["summary"]
        told = re.search(r"viaduct_bridge is in the way at \[(-?\d+), (-?\d+), (-?\d+)\]", summary)
        assert told, summary
        named = alone(runtime, target, BEAMED + viaduct("beamed"), ground=flat)
        block = named[tuple(map(int, told.groups()))]["block"]
        assert block.endswith(("_slab", "_wall")), (summary, block)

    with private_site(target) as site:
        built = Built(runtime, site)
        piered = straight("ramp_bridge", 2, 22, "beside = [viaduct_bridge]")
        piered = BROAD_PIER + piered.replace("std_bents", "broad_pier")
        built.write("bridge.ae", viaduct_text, piered)
        stopped = run(built.ae, site, "solve", "--stale", *built.world(), expect=1)[-1]
        summary = stopped["result"]["report"]["summary"]
        assert "at station 21, viaduct_bridge is in the way" in summary, summary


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
        unread = "no extension element is named ghost, so correct the name or declare it"
        assert ("AE3003", f"a cannot be lowered: unknown_read: {unread}") in found, found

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
    abutments_that_meet,
    an_abutment_meets_a_pier,
    an_abutment_that_the_other_bridge_fills,
    a_pier_at_an_end_leaves_a_column,
    abutments_on_a_slant,
    a_named_bridge_goes_and_the_other_is_not_solved,
    a_support_with_no_place,
    a_road_beside_two_bridges,
    a_wrong_name_and_a_cycle,
)
