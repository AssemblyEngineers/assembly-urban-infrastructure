"""Structures that are changed, moved and taken out, of every kind, against the real runtime.

Each case builds a structure and an earthwork that fits it on shaped ground, in one stale run.
Plans are applied, so that the site knows who built each block, and then written into the capture.
What stands afterwards is compared cell for cell with the ground before the build, or with the same
structure built alone.
"""

import contextlib
import functools
import shutil
from pathlib import Path
from typing import NamedTuple

import fixture_apply
import fixture_bridge
import fixture_culverts
import fixture_locks
import fixture_weirs
from fixture_acceptance import STRUCTURE_FILES, solved_payload
from fixture_ae import run
from fixture_capture import AIR, planned_cells
from fixture_fixtures import fixtures
from fixture_fixtures_earthwork import earthwork as banks_earthwork
from fixture_kits import with_hand_built
from fixture_publication import private_site
from fixture_road import ROAD_FILES, formation_rows
from fixture_tunnels import ROADS, Ground, block, earthwork, tunnel
from fixture_wall_water import WATER, Wet, water_of
from fixture_walls import Cased, shaped, wall
from fixture_world import assembly, bindings

KIT = 'kit = "urban_infrastructure:kits/modern_concrete.aekit"'
REMOVE = "remove = yes"
# The notices of a plan that writes nothing and of an earthwork that leaves a block in its fill.
NOTICES = {"AE5007", "AE5008"}
PLANKS = {"block": "minecraft:oak_planks", "properties": {}}
BRICKS = {"block": "minecraft:bricks", "properties": {}}


def bridge(members, z=16):
    path = f"path = [[4, 1, {z}], [28, 1, {z}]]"
    return fixture_bridge.bridge("span", (path, "width = 5", *members))


def dyke(members, x=10):
    return wall("dyke", [(x, 4, 8), (x, 4, 24)], *members)


def tube(members, z=10):
    points = f"[[4, 1, {z}], [44, 1, {z}]]"
    lines = "".join(f"  {line}\n" for line in (f"path = {points}", "clear_width = 5", *members))
    return f"tunnel tube {{\n{lines}}}\n"


def posts(members, z=10):
    path = f"path = [[4, 0, {z}], [28, 0, {z}]]"
    return fixtures("posts", path, *members)


PYLONS = ('kit = "kits/fixtures.aekit"', "part = pylon", "every = 24", "link = cable")
LAMPS = (KIT, "part = lamp_single", "every = 8")


def gorge(x, _z):
    return -12 if 10 <= x <= 22 else 0


STONE = {"block": "minecraft:stone", "properties": {}}
# std_piers with an underside three deep, which reaches into the rock of the banks.
LINED = """bridge_type lined_piers {
  underside = beam
  underside_deep = 3
  guides = [
    { name = edge side = both }
  ]
  supports = [
    { part = pier every = 8 footing = footing }
  ]
  slots = [
    { name = parapet follows = edge up = 1 }
  ]
}
"""


def bare_rock(land):
    """The top of the ground is bare rock, four deep."""
    for x, z in land.columns():
        top = gorge(x, z)
        land.column(x, z, top - 3, top, STONE)


def flat(_x, _z):
    return 0


def hill(x, _z):
    return 14 if 10 <= x <= 37 else 0


class Kind(NamedTuple):
    element: str
    # Some sort before their structure and some after it.
    grade: str
    surface: object
    chunks: tuple
    area: tuple
    built: str
    changes: dict
    # Away from where a change takes the structure.
    side: tuple
    # The changes that stop where an earthwork has cut for the structure as it stands.
    unfitted: tuple = ()


def kind(name):
    if name == "bridge":
        return Kind(
            "span",
            "agrade",
            gorge,
            (2, 2),
            ((0, -20, 8), (31, 8, 31)),
            bridge(()),
            {
                "moved": bridge((), z=20),
                "retyped": bridge(("type = std_bents",)),
                "kit": bridge((KIT,)),
            },
            (0, 0, -1),
        )
    if name == "wall":
        return Kind(
            "dyke",
            "grade",
            flat,
            (2, 2),
            ((4, -8, 4), (26, 12, 28)),
            dyke(()),
            {
                "moved": dyke((), x=18),
                "retyped": dyke(("type = std_barrier",)),
                "kit": dyke((KIT,)),
            },
            (-1, 0, 0),
        )
    if name == "tunnel":
        return Kind(
            "tube",
            "a_grade",
            hill,
            (3, 3),
            ((0, -8, 0), (47, 26, 47)),
            tube(()),
            {
                "moved": tube((), z=34),
                "retyped": tube(("type = std_covered",)),
                "kit": tube((KIT,)),
            },
            (-1, 0, 0),
            unfitted=("retyped",),
        )
    return Kind(
        "posts",
        "grade",
        flat,
        (2, 2),
        ((0, -8, 4), (31, 8, 28)),
        posts(PYLONS),
        {"moved": posts(PYLONS, z=20), "kit": posts(LAMPS)},
        (0, 0, -1),
    )


class Standing:
    """A site of which `text` declares the structures and an earthwork named `grade` fits
    `fits`."""

    def __init__(self, case, grade, area, fits):
        self.case, self.grade, self.area, self.fits = case, grade, area, fits
        self.ae, self.site = case.ae, case.site
        self.start = case.now()
        self.text, self.elements = "", ()

    def declare(self, text, elements):
        self.text, self.elements = text, elements
        self.case.write("design.ae", text, elements, STRUCTURE_FILES)
        fits = [name for name in self.fits if name in elements]
        # The slopes stand a cliff, since the ground of a kind falls straight down.
        ground = earthwork(self.grade, *self.area, fits=fits, cut=32, fill=32) if fits else ""
        (assembly(self.site) / "ground.ae").write_text(ground)
        self.case.designs[self.grade] = ("ground.ae", "solved")

    def now(self):
        return self.case.now()

    def put(self, blocks):
        """Stand blocks in the world by hand."""
        self.case.inputs = with_hand_built(self.site, self.case.inputs, blocks)

    def compile(self, expect=0):
        """The finished event of a plan, its findings' codes and the blocks that it changes, each
        as it is and as it is written."""
        event = run(self.ae, self.site, "plan", *self.case.inputs, expect=expect)[-1]
        codes = {found["code"] for found in event["findings"]}
        if event["event"] != "finished":
            return event, codes, {}
        changed = {
            tuple(cell["at"]): (cell["from"], cell.get("to", AIR))
            for cell in planned_cells(self.site / event["path"])
            if cell["kind"] != "confirm"
        }
        return event, codes, changed

    def deliver(self):
        """Plan, apply and write into the capture. Gives the blocks that the plan changed."""
        event, codes, changed = self.compile()
        assert event["event"] == "finished" and codes <= NOTICES, event["findings"]
        now = self.now()
        for at, (before, after) in changed.items():
            assert before == now[at], (at, before, now[at])
            assert before != after, ("a cell is written with what it holds", at, before)
        if changed:
            fixture_apply.apply(self.case, event["plan_id"])
            self.put({at: after for at, (_, after) in changed.items()})
        return changed

    def settle(self):
        """Solve what is pending in one run, build it, and solve and plan again, which has to write
        nothing. Gives the summaries of the first run."""
        summaries = self.case.solve()
        self.deliver()
        self.case.solve()
        again = self.deliver()
        assert not again, sorted(again.items())[:8]
        return summaries

    def half(self):
        """Solve what is pending and write every other block of its plan into the capture, as a
        plan does that stops part of the way."""
        self.case.solve()
        event, codes, changed = self.compile()
        assert codes <= NOTICES and len(changed) > 1, event["findings"]
        self.put({at: changed[at][1] for at in sorted(changed)[::2]})

    def saved(self):
        files = [*assembly(self.site).glob("*.ae"), *(assembly(self.site) / "data/solved").glob("*")]
        files += (assembly(self.site) / "data/stores").rglob("*")
        # A solved file put back without the table of that time would count as stale.
        files.append(bindings(self.site))
        return {file: file.read_bytes() for file in files if file.is_file()}

    def restore(self, saved):
        for file, held in saved.items():
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_bytes(held)

    def deleted(self):
        """The findings of a plan with every structure deleted from the design, and leave the site
        as it was."""
        saved, text, elements = self.saved(), self.text, self.elements
        for name in elements:
            for file in (assembly(self.site) / "data/solved").glob(f"{name}.*"):
                file.unlink()
            for folder in (assembly(self.site) / "data/stores").glob(f"*/{name}"):
                shutil.rmtree(folder)
            del self.case.designs[name]
        kept = text
        for name in elements:
            kept = without(kept, name)
        self.declare(kept, ())
        self.case.designs.pop(self.grade)
        (assembly(self.site) / "ground.ae").write_text("")
        for file in (assembly(self.site) / "data/solved").glob(f"{self.grade}.*"):
            file.unlink()
        for folder in (assembly(self.site) / "data/stores").glob(f"*/{self.grade}"):
            shutil.rmtree(folder)
        event, codes, changed = self.compile()
        assert not changed, sorted(changed.items())[:8]
        self.restore(saved)
        self.declare(text, elements)
        return codes


def without(text, name):
    """The design without the declaration of the element `name`."""
    kept, skipping = [], False
    for line in text.splitlines(keepends=True):
        words = line.split()
        if line.endswith("{\n") and len(words) > 1 and words[1] == name:
            skipping = True
        if not skipping:
            kept.append(line)
        if line == "}\n":
            skipping = False
    return "".join(kept)


def removed(text):
    """The declarations, each of which takes its structure out."""
    return text.replace("\n}\n", f"\n  {REMOVE}\n}}\n")


def ground(runtime, site, spec):
    """A site on the shaped ground of a kind."""
    capture, box = shaped(spec.chunks, spec.surface)
    case = Cased(runtime / "ae", site, capture, box)
    return Standing(case, spec.grade, spec.area, (spec.element,))


def alone(runtime, target, spec, text, fitted=True):
    """The world in which `text` alone has been built."""
    with private_site(target) as site:
        built = ground(runtime, site, spec)
        if not fitted:
            built.fits = ()
        built.declare(text, (spec.element,))
        built.settle()
        return built.now()


def joined(content):
    """A block without the sides that the game joins it on by itself."""
    if not content["block"].endswith(("_fence", "_pane", "_wall", "iron_bars")):
        return content
    sides = ("north", "south", "east", "west", "up")
    held = {name: value for name, value in content["properties"].items() if name not in sides}
    return {**content, "properties": held}


def differing(one, other):
    found = (at for at in one if joined(one[at]) != joined(other[at]))
    return sorted((at, one[at], other[at]) for at in found)[:8]


def assert_world(now, wanted):
    assert now.keys() == wanted.keys() and not differing(now, wanted), differing(now, wanted)


def beside(world, start, side):
    """A cell next to one of the structure's blocks, on one side, that was air before the structure
    and still is, over ground that holds it."""
    air = "minecraft:air"
    built = [at for at in world if world[at] != start[at] and world[at]["block"] != air]
    found = [tuple(a + b for a, b in zip(at, side)) for at in built]
    found = [at for at in found if world[at]["block"] == air and start[at]["block"] == air]
    found = [(x, y, z) for x, y, z in found if start[x, y - 1, z]["block"] != air]
    return max(found, key=lambda at: (sum(a * b for a, b in zip(at, side)), at[1], at))


def structural(world, start):
    """The highest block that the structure laid where there was air."""
    air = "minecraft:air"
    laid = [at for at in world if world[at]["block"] != air and start[at]["block"] == air]
    return max(laid, key=lambda at: (at[1], at))


def changed_and_taken_out(name, runtime, target):
    """Move it, retype it, give it another kit and take it out. Before it is taken out, deleting it
    is told as AE5009, and afterwards it is not."""
    spec = kind(name)
    one = (spec.element,)
    with private_site(target) as site:
        built = ground(runtime, site, spec)
        start = built.start

        # A structure that was never built writes nothing.
        built.declare(removed(spec.built), one)
        summary = built.settle()[spec.element]
        assert "there is nothing to give back" in summary, summary
        assert_world(built.now(), start)

        built.declare(spec.built, one)
        built.settle()
        first = built.now()
        assert first != start

        # An edit that is not solved stops the plan.
        built.declare(spec.changes["moved"], one)
        event, codes, _ = built.compile(expect=1)
        assert event["event"] == "refused" and "AE3005" in codes, event
        built.declare(spec.built, one)

        codes = built.deleted()
        assert "AE5009" in codes, codes

        for change, text in spec.changes.items():
            if change in spec.unfitted:
                continue
            print(f"{name}: {change}")
            built.declare(text, one)
            built.settle()
            assert_world(built.now(), alone(runtime, target, spec, text))
            built.declare(spec.built, one)
            built.settle()
            assert_world(built.now(), first)

        built.declare(removed(spec.built), one)
        summary = built.settle()[spec.element]
        assert " back to what was there before " in summary, summary
        assert_world(built.now(), start)
        codes = built.deleted()
        assert "AE5009" not in codes, codes

        # A take-out needs neither the type nor the kit that the structure was built with.
        built.declare(spec.changes["kit"], one)
        built.settle()
        built.declare(removed(spec.built), one)
        built.settle()
        assert_world(built.now(), start)

        # Set back to `no` once the plan is applied.
        built.declare(spec.built, one)
        built.settle()
        assert_world(built.now(), first)

        # Moved and then taken out, with no solve of what stood there before.
        built.declare(spec.changes["moved"], one)
        built.settle()
        built.declare(removed(spec.changes["moved"]), one)
        built.settle()
        assert_world(built.now(), start)

        # A build that was applied in part is taken out.
        built.declare(spec.built, one)
        built.half()
        built.declare(removed(spec.built), one)
        built.settle()
        assert_world(built.now(), start)

        # A take-out that was applied in part is set back to `no`.
        built.declare(spec.built, one)
        built.settle()
        built.declare(removed(spec.built), one)
        built.half()
        built.declare(spec.built, one)
        built.settle()
        assert_world(built.now(), first)


def changed_without_an_earthwork(name, change, runtime, target):
    """A change that is made with no earthwork fitted, and the take-out of what it built."""
    spec = kind(name)
    one = (spec.element,)
    text = spec.changes[change]
    with private_site(target) as site:
        built = ground(runtime, site, spec)
        built.fits = ()
        built.declare(spec.built, one)
        built.settle()

        built.declare(text, one)
        built.settle()
        assert_world(built.now(), alone(runtime, target, spec, text, fitted=False))

        built.declare(removed(text), one)
        built.settle()
        assert_world(built.now(), built.start)


def beside_a_structure(name, runtime, target):
    """A block that somebody placed against a structure stays through every change and the
    take-out. No earthwork fits the structure here, since an earthwork stops at a block that
    somebody built in its Area."""
    spec = kind(name)
    one = (spec.element,)
    with private_site(target) as site:
        built = ground(runtime, site, spec)
        built.fits = ()
        built.declare(spec.built, one)
        built.settle()
        against = beside(built.now(), built.start, spec.side)
        built.put({against: PLANKS})

        for text in (*spec.changes.values(), removed(spec.built)):
            built.declare(text, one)
            built.settle()
            assert built.now()[against] == PLANKS
        assert_world(built.now(), built.start | {against: PLANKS})


def stopped_take_outs(name, runtime, target):
    """What stops a take-out: a block that somebody built in a cell of the structure, and a store
    that is missing, cut short or of another element."""
    spec = kind(name)
    one = (spec.element,)
    with private_site(target) as site:
        built = ground(runtime, site, spec)
        built.declare(spec.built, one)
        built.settle()
        first = built.now()
        taken = structural(first, built.start)

        built.put({taken: BRICKS})
        built.declare(removed(spec.built), one)
        event = run(built.ae, built.site, "solve", "--stale", *built.case.inputs, expect=1)[-1]
        (stop,) = event["result"]["report"]["stops"]
        assert "captured minecraft:bricks" in stop["reason"], stop
        assert stop["box"]["min"] == list(taken) and not event["result"]["files"], (taken, stop)
        built.put({taken: first[taken]})

        # Built after the solve, the block leaves it stale, and the plan writes nothing.
        built.case.solve()
        built.put({taken: BRICKS})
        event, codes, _ = built.compile(expect=1)
        assert event["event"] == "refused" and "AE3005" in codes, event
        built.put({taken: first[taken]})
        built.declare(spec.built, one)
        built.case.solve()

        saved = built.saved()
        stores = sorted(
            file
            for file in (assembly(built.site) / "data/stores").glob(f"*/{spec.element}/**/*")
            if file.is_file()
        )
        assert stores, "no store"
        with private_site(target) as other:
            elsewhere = ground(runtime, other, spec)
            elsewhere.declare(spec.changes["moved"], one)
            elsewhere.settle()
            of_another = {
                built.site / file.relative_to(elsewhere.site): held
                for file, held in elsewhere.saved().items()
                if "stores" in file.parts and spec.element in file.parts
            }
        with private_site(target) as other:
            neighbour = ground(runtime, other, spec)
            neighbour.fits = ()
            # It stands elsewhere: the store of a like element at the same place reads the same.
            renamed = spec.changes["moved"].replace(f" {spec.element} {{", " neighbour {")
            neighbour.declare(renamed, ("neighbour",))
            neighbour.settle()
            held_by_other = {
                built.site
                / str(file.relative_to(neighbour.site)).replace(
                    "/neighbour/", f"/{spec.element}/"
                ): held
                for file, held in neighbour.saved().items()
                if "stores" in file.parts and "neighbour" in file.parts
            }
        assert set(held_by_other) == set(stores), (held_by_other.keys(), stores)
        assert all(held_by_other[file] != saved[file] for file in stores)
        damages = {
            "missing": lambda: [file.unlink() for file in stores],
            "cut short": lambda: [
                file.write_bytes(file.read_bytes()[: file.stat().st_size // 2]) for file in stores
            ],
            "of another build": lambda: built.restore(of_another),
            "of another element": lambda: built.restore(held_by_other),
        }
        for damage, apply_damage in damages.items():
            apply_damage()
            built.declare(removed(spec.built), one)
            event = run(built.ae, built.site, "solve", "--stale", *built.case.inputs, expect=1)[-1]
            found = {finding["name"] for finding in event["findings"]}
            assert spec.element in found, (damage, event)
            for file in stores:
                file.unlink(missing_ok=True)
            built.restore(saved)


def a_bridge_with_lamps_in_one_plan(runtime, target):
    """A bridge and the lamps on it are taken out with one stale run and one plan, whichever of
    them the file declares first. Before that, deleting them is told as AE5009."""
    spec = kind("bridge")
    both = ("span", "lamps")
    span = bridge((KIT,))
    lamps = fixtures("lamps", "carries = span", "slot = parapet", "part = lamp_single", "every = 8")
    for text in (span + lamps, lamps + span):
        with private_site(target) as site:
            built = ground(runtime, site, spec)
            built.fits = both
            built.declare(text, both)
            built.settle()
            first = built.now()
            assert "AE5009" in built.deleted()

            # The lamps of a bridge that is taken out give back what they built.
            built.declare(removed(span) + lamps, both)
            summaries = built.settle()
            assert "with span, which is taken out" in summaries["lamps"], summaries["lamps"]
            assert_world(built.now(), built.start)

            built.declare(text, both)
            built.settle()
            assert_world(built.now(), first)

            # Raised by one block, the bridge builds where the lamps stand, and they leave it that.
            raised = span.replace(", 1, 16]", ", 2, 16]")
            built.declare(raised + removed(lamps), both)
            built.settle()
            built.declare(text, both)
            built.settle()
            assert_world(built.now(), first)

            built.declare(removed(span) + removed(lamps), both)
            event = built.case.solve()
            assert set(both) <= set(event), event
            built.deliver()
            built.case.solve()
            assert not built.deliver()
            assert_world(built.now(), built.start)
            assert "AE5009" not in built.deleted()


# The canal of every lock here has its two channels, which the lock stands between.
WATERS = ("head_water", "tail_water")


def dig(built, fits):
    """Declare the earthwork that digs the canal, fitted to what `fits` names."""
    (assembly(built.site) / "ground.ae").write_text(earthwork("grade", *built.area, fits=fits))
    built.case.designs["grade"] = ("ground.ae", "solved")


def dug_canal(runtime, site):
    """A canal that is dug and filled, which a lock can then be put into."""
    canal = fixture_locks.Canal(runtime, site)
    area = ((0, -20, 0), (63, 12, 31))
    built = Standing(canal.case, "grade", area, ())
    built.declare(canal.waters(), ())
    dig(built, list(WATERS))
    built.settle()
    return canal, built


def locked(canal, start=24, members=(), name="step"):
    """The canal's waters and a lock between them."""
    lines = ("upper = head_water", "lower = tail_water")
    waters = canal.waters(upper_end=start - 1)
    return waters + fixture_locks.lock(name, canal.path(start), *lines, *members)


def declare_lock(built, text, remove=False, name="step"):
    if remove:
        at = text.index(f"lock {name}")
        text = text[:at] + removed(text[at:])
    built.fits = (name, *WATERS)
    built.text, built.elements = text, (name,)
    built.case.write("design.ae", text, built.elements, STRUCTURE_FILES)
    dig(built, list(built.fits))


def a_lock_on_a_canal(runtime, target):
    """A lock is moved, given another kit and taken out, and the canal with its water is as it was
    before the lock."""

    def built_alone(start=24, members=()):
        with private_site(target) as site:
            canal, built = dug_canal(runtime, site)
            declare_lock(built, locked(canal, start, members))
            built.settle()
            return built.now()

    for gates in ((), ("gates = none",)):
        with private_site(target) as site:
            canal, built = dug_canal(runtime, site)
            start = built.now()

            declare_lock(built, locked(canal, members=gates))
            built.settle()
            first = built.now()
            if not gates:
                for moved, members in ((23, gates), (24, (fixture_locks.CONCRETE,))):
                    declare_lock(built, locked(canal, moved, members))
                    built.settle()
                    assert_world(built.now(), built_alone(moved, members))
                    declare_lock(built, locked(canal))
                    built.settle()
                    assert_world(built.now(), first)

            declare_lock(built, locked(canal, members=gates), remove=True)
            summary = built.settle()["step"]
            assert " back to what was there before it." in summary, summary
            assert_world(built.now(), start)
            declare_lock(built, locked(canal, members=gates))
            built.settle()
            assert_world(built.now(), first)


def what_holds_up_a_lock(runtime, target):
    """What the other kinds are checked for, on a lock: an edit without a solve, deleting it, a
    block that somebody built in one of its cells, a damaged store and plans applied in part."""
    with private_site(target) as site:
        canal, built = dug_canal(runtime, site)
        start = built.now()
        text = locked(canal)
        declare_lock(built, text)
        built.settle()
        first = built.now()

        declare_lock(built, locked(canal, start=23))
        event, codes, _ = built.compile(expect=1)
        assert event["event"] == "refused" and "AE3005" in codes, event
        declare_lock(built, text)
        assert "AE5009" in built.deleted()
        declare_lock(built, text)

        taken = structural(first, start)
        built.put({taken: BRICKS})
        declare_lock(built, text, remove=True)
        event = run(built.ae, built.site, "solve", "--stale", *built.case.inputs, expect=1)[-1]
        (stop,) = event["result"]["report"]["stops"]
        assert "captured minecraft:bricks" in stop["reason"], stop
        built.put({taken: first[taken]})
        declare_lock(built, text)
        built.case.solve()

        saved = built.saved()
        stores = sorted(
            file for file in (assembly(built.site) / "data/stores").glob("*/step/**/*") if file.is_file()
        )
        assert stores, "no store"
        others = {}
        for damage, name in (("of another build", "step"), ("of another element", "neighbour")):
            with private_site(target) as other:
                elsewhere_canal, elsewhere = dug_canal(runtime, other)
                moved = locked(elsewhere_canal, 23, name=name)
                declare_lock(elsewhere, moved, name=name)
                elsewhere.settle()
                others[damage] = {
                    built.site
                    / str(file.relative_to(elsewhere.site)).replace(f"/{name}/", "/step/"): held
                    for file, held in elsewhere.saved().items()
                    if "stores" in file.parts and name in file.parts
                }
            assert set(others[damage]) == set(stores), (others[damage].keys(), stores)
            assert all(others[damage][file] != saved[file] for file in stores)
        damages = {
            "missing": lambda: [file.unlink() for file in stores],
            "cut short": lambda: [
                file.write_bytes(file.read_bytes()[: file.stat().st_size // 2]) for file in stores
            ],
            "of another build": lambda: built.restore(others["of another build"]),
            "of another element": lambda: built.restore(others["of another element"]),
        }
        for damage, apply_damage in damages.items():
            apply_damage()
            declare_lock(built, text, remove=True)
            event = run(built.ae, built.site, "solve", "--stale", *built.case.inputs, expect=1)[-1]
            assert "step" in {found["name"] for found in event["findings"]}, (damage, event)
            for file in stores:
                file.unlink(missing_ok=True)
            built.restore(saved)

        declare_lock(built, text, remove=True)
        built.settle()
        assert_world(built.now(), start)
        assert "AE5009" not in built.deleted()

        # A build that was applied in part is taken out.
        declare_lock(built, text)
        built.half()
        declare_lock(built, text, remove=True)
        built.settle()
        assert_world(built.now(), start)

        # A take-out that was applied in part is set back to `no`.
        declare_lock(built, text)
        built.settle()
        declare_lock(built, text, remove=True)
        built.half()
        declare_lock(built, text)
        built.settle()
        assert_world(built.now(), first)


def beside_a_lock(runtime, target):
    """A block that somebody placed against a lock stays through its take-out. The earthwork that
    dug the canal is out of the design first, since it stops at a block built in its Area."""
    with private_site(target) as site:
        canal, built = dug_canal(runtime, site)
        start = built.now()
        for file in (assembly(built.site) / "data/solved").glob("grade.*"):
            file.unlink()
        for folder in (assembly(built.site) / "data/stores").glob("*/grade"):
            shutil.rmtree(folder)
        del built.case.designs["grade"]
        (assembly(built.site) / "ground.ae").write_text("")

        def declare(remove=False):
            declare_lock(built, locked(canal), remove=remove)
            del built.case.designs["grade"]
            (assembly(built.site) / "ground.ae").write_text("")

        declare()
        built.settle()
        against = beside(built.now(), start, (0, 0, -1))
        built.put({against: PLANKS})
        declare(remove=True)
        built.settle()
        assert_world(built.now(), start | {against: PLANKS})


# A tunnel type with a verge along each wall, which carries lamps.
VERGED = """tunnel_type verged {
  method = bored
  clear_height = 7
  min_cover = 2
  lining = [
    { part = lining },
    { part = lining where = roof },
    { part = invert where = floor }
  ]
  guides = [{ name = verge side = both across = 1 up = 0 }]
  slots = [{ name = verge follows = verge across = -1 }]
}
"""


def bored(runtime, site):
    """A site of one bored tunnel deep in rock, and no earthwork."""
    capture, box = shaped((3, 2), lambda x, z: -40)
    return Standing(Cased(runtime / "ae", site, capture, box), "grade", None, ())


def forgotten(built, name, rest, elements):
    """Delete `name` from the design with its solved files and store, leave `rest`, and give what
    those files held."""
    files = [*(assembly(built.site) / "data/solved").glob(f"{name}.*")]
    files += (assembly(built.site) / "data/stores").glob(f"*/{name}/**/*")
    saved = {file: file.read_bytes() for file in files if file.is_file()}
    for file in saved:
        file.unlink()
    for folder in (assembly(built.site) / "data/stores").glob(f"*/{name}"):
        shutil.rmtree(folder)
    del built.case.designs[name]
    built.declare(rest, elements)
    return saved


def lamps_deleted_while_they_stand(host, runtime, target):
    """Lamps are deleted from the design while they stand. With their solved files and store to put
    back, writing them again with `remove = yes` takes them out. With neither, they are broken by
    hand and AE5009 is downgraded."""
    if host == "tube":
        under = VERGED + tunnel(((6, -56, 16), (41, -56, 16)), "type = verged")
        carried = ("carries = tube", "slot = verge", "part = bollard")
    else:
        under = bridge((KIT,))
        carried = ("carries = span", "slot = parapet", "part = lamp_single")
    lamps = fixtures("lamps", *carried, "every = 8")
    one, both = (host,), (host, "lamps")

    with private_site(target) as site:
        if host == "tube":
            built = bored(runtime, site)
        else:
            built = ground(runtime, site, kind("bridge"))
            built.fits = both
        built.declare(under, one)
        built.settle()
        bare = built.now()
        built.declare(under + lamps, both)
        built.settle()
        first = built.now()
        stood = [at for at in first if first[at] != bare[at]]
        assert stood

        # The plan names the lamps, and what they stood on or in does not solve past them.
        saved = forgotten(built, "lamps", under, one)
        event, codes, _ = built.compile(expect=1)
        assert event["event"] == "refused" and {"AE5009", "AE3005"} <= codes, event
        if host == "tube":
            event = run(built.ae, built.site, "solve", "--stale", *built.case.inputs, expect=1)[-1]
            (stop,) = event["result"]["report"]["stops"]
            assert "This block changed since the Saved solution was accepted" in stop["reason"], stop
        else:
            # The earthwork knows them for blocks of the design and solves around them.
            built.case.solve()
            event, codes, changed = built.compile()
            assert "AE5009" in codes and not changed, (event["findings"], changed)

        # Written again without its solved files, the take-out of lamps in a bore finds nothing to
        # give back.
        if host == "tube":
            built.declare(under + removed(lamps), both)
            summary = built.settle()["lamps"]
            assert "there is nothing to give back" in summary, summary
            assert_world(built.now(), first)
            forgotten(built, "lamps", under, one)

        built.restore(saved)
        built.declare(under + removed(lamps), both)
        summary = built.settle()["lamps"]
        assert " back to what was there before " in summary, summary
        assert_world(built.now(), bare)
        # Deleted now, they leave no finding. An earthwork that named them in `fits` is solved
        # again.
        forgotten(built, "lamps", under, one)
        built.case.solve()
        _, codes, changed = built.compile()
        assert codes <= NOTICES and not changed, (codes, changed)

        # With neither the solved files nor the store, the blocks are broken by hand.
        built.declare(under + lamps, both)
        built.settle()
        forgotten(built, "lamps", under, one)
        built.put({at: bare[at] for at in stood})
        built.case.solve()
        event, codes, changed = built.compile()
        assert "AE5009" in codes and not changed, (event["findings"], changed)
        try:
            fixture_apply.apply(built.case, event["plan_id"])
        except AssertionError as error:
            assert "blocking" in str(error), error
        else:
            raise AssertionError("a plan with AE5009 was applied")

        release = assembly(built.site) / "release.ae"
        release.write_text('downgrade lamps { code = "AE5009" reason = "Broken by hand." }\n')
        event, codes, changed = built.compile()
        assert "AE5009" in codes and not changed, (event["findings"], changed)
        fixture_apply.apply(built.case, event["plan_id"])
        release.unlink()
        _, codes, changed = built.compile()
        assert codes <= NOTICES and not changed, (codes, changed)
        assert_world(built.now(), bare)


# The stand-in road's kit has no section seven or nine wide, so these sites have their own.
WIDE_ROAD = """kit wide_road {
  version = 1
  roles = {
    deck = "minecraft:gray_concrete"
    curb = "minecraft:smooth_stone"
  }
  legend = { d = deck c = curb }
}

section deck_7 {
  bay = 1
  at = [3, 0]
  rows = ["cdddddc"]
}

section deck_9 {
  bay = 1
  at = [4, 0]
  rows = ["cdddddddc"]
}
"""
# A road at this height goes over a gorge on a bridge and through a hill in a bored tunnel.
DECK, ROAD_Z = -29, 24
WAIVED = (
    'downgrade road {\n  code = "AE4173"\n'
    '  reason = "The structure is out while the road changes."\n}\n'
)
UNCARRIED = (("AE4173", "road"),)
CARRIERS = {
    "arch": (
        "arch.ae",
        "bridge arch {\n  carries = road\n  type = std_bents\n}\n",
        lambda x, _z: -42 if 20 <= x <= 43 else -30,
    ),
    "tube": (
        "tunnel.ae",
        "tunnel tube {\n  carries = road\n  type = std_bored\n}\n",
        lambda x, _z: -13 if 16 <= x <= 47 else -30,
    ),
}
# The blocks in the road's clear height once its carrier is out: the rock of the tunnel's bore, 32
# blocks long and 7 high and wide.
GIVEN_BACK = {"arch": 0, "tube": 32 * 7 * 7}


def over_the_road(world, width):
    half = width // 2
    return sum(
        (x, y, z) in world
        for x in range(4, 60)
        for y in range(DECK + 1, DECK + 8)
        for z in range(ROAD_Z - half, ROAD_Z + half + 1)
    )


def a_carrier_taken_out_from_under_its_road(name, runtime, target):
    """A bridge or a tunnel is taken out from under the road it carries, the road is widened from
    seven to nine, and the carrier comes back. The plan that takes it out is blocked until the road
    says why it may stand on nothing."""
    file, carrier, surface = CARRIERS[name]

    def site_for(site):
        built = Ground(runtime, site, lambda land: land.ground(surface), uses=ROADS)
        (assembly(site) / "data/kits").mkdir(parents=True, exist_ok=True)
        (assembly(site) / "data/kits/wide_road.aekit").write_text(WIDE_ROAD)
        built.write(earthwork(fits=("road", name), cut=32, fill=32), "grade.ae")
        return built

    def declare(built, width, text, waived=False):
        line = f"[[4, {DECK}, {ROAD_Z}], [59, {DECK}, {ROAD_Z}]]"
        road = (
            f"road road {{\n  line = {line}\n  width = {width}\n"
            '  kit = "kits/wide_road.aekit"\n}\n'
        )
        built.write(road + (WAIVED if waived else ""), "road.ae")
        built.write(text, file)

    def settle(built, expected=()):
        """Solve, build, and solve and plan again, which has to write nothing. Gives the element
        that owns each cell of the first plan."""
        built.accept()
        cells = built.build(expected, receipts=True)
        owners = {at: built.owners.get(at) for at in cells}
        built.accept()
        again = built.plan(expected)
        assert again == {}, sorted(again.items())[:8]
        return owners

    with private_site(target) as site:
        fresh = site_for(site)
        declare(fresh, 9, carrier)
        settle(fresh)
        wanted = fresh.now()
    with private_site(target) as site:
        built = site_for(site)
        start = built.now()
        declare(built, 7, carrier)
        road = {at for at, owner in settle(built).items() if owner == "road"}
        first = built.now()
        assert road and over_the_road(first, 7) == 0, (len(road), over_the_road(first, 7))

        declare(built, 7, removed(carrier))
        built.accept()
        built.plan(UNCARRIED)
        try:
            fixture_apply.apply(built, built.planned)
        except AssertionError as refusal:
            assert '"AE5002"' in str(refusal), refusal
        else:
            raise AssertionError("applied a plan that leaves a road on nothing")

        declare(built, 7, removed(carrier), waived=True)
        owners = settle(built, UNCARRIED)
        assert not road & owners.keys(), sorted(road & owners.keys())[:8]
        assert_world(built.now(), start | {at: first[at] for at in road})
        assert over_the_road(built.now(), 7) == GIVEN_BACK[name], over_the_road(built.now(), 7)

        declare(built, 9, removed(carrier), waived=True)
        owners = settle(built, UNCARRIED)
        assert set(owners.values()) == {"road"}, set(owners.values())

        declare(built, 9, carrier)
        settle(built)
        assert over_the_road(built.now(), 9) == 0, over_the_road(built.now(), 9)
        assert_world(built.now(), wanted)
    print("took a carrier out from under its road and put it back:", name)


def a_culvert_in_its_channel(runtime, target):
    """A culvert over a dip in the bed takes the water cells of the dip for its floor. Taken out,
    the water and the ground are as they were before it."""
    cells = {(x, z): -4 if 22 <= z < 26 else -3 for x in (30, 31, 32) for z in range(48)}
    pipe = fixture_culverts.culvert(fixture_culverts.ACROSS)
    with private_site(target) as site:
        ground = fixture_culverts.channel_with(fixture_culverts.embanked, cells)
        built = Standing(fixture_culverts.site_of(runtime, site, ground), "grade", None, ())
        start = built.now()

        built.declare(pipe, ("pipe",))
        built.settle()
        first = built.now()
        assert water_of(start) - water_of(first), "the culvert took no water cell"

        built.declare(removed(pipe), ("pipe",))
        built.settle()
        assert_world(built.now(), start)
        built.declare(pipe, ("pipe",))
        built.settle()
        assert_world(built.now(), first)


def a_culvert_under_a_road(runtime, target):
    """A culvert taken out from under a road that stays leaves the embankment as the road alone
    built it."""
    pipe = fixture_culverts.culvert(fixture_culverts.ACROSS, "crosses = [street]")
    with private_site(target) as site:
        ground = fixture_culverts.channel_with(fixture_culverts.wide_embankment)
        built = Standing(fixture_culverts.site_of(runtime, site, ground), "grade", None, ())
        built.case.write("road.ae", fixture_culverts.road(5), ("street",), ROAD_FILES)

        def declare(text, elements):
            built.declare(text, elements)
            fitted = fixture_culverts.banked(fixture_culverts.GRADED, ("street", *elements), 8)
            (assembly(built.site) / "ground.ae").write_text(fitted)

        declare("", ())
        built.settle()
        start = built.now()
        declare(pipe, ("pipe",))
        built.settle()
        assert water_of(built.now()), "no water"
        declare(removed(pipe), ("pipe",))
        built.settle()
        assert_world(built.now(), start)


KINDS = ("bridge", "wall", "tunnel", "posts")

def run_water(built, box):
    """Stand in the world the water that has run in the box, and give its cells."""
    ran = fixture_weirs.flooded(built.now(), box)
    built.put(
        {at: {"block": WATER, "properties": {"level": str(level)}} for at, level in ran.items()}
    )
    return set(ran)


def assert_given_back(built, start, ran):
    """Everything is as at the start, but for the water that ran into cells that held air."""
    now = built.now()
    kept = {
        at
        for at in set(now) | set(start)
        if now.get(at, AIR) != start.get(at, AIR)
    }
    wrong = sorted(at for at in kept if at not in ran or start.get(at, AIR) != AIR)
    assert not wrong, [(at, start.get(at, AIR), now.get(at, AIR)) for at in wrong[:8]]


def an_open_lock_taken_out_with_water_running(runtime, target):
    """An open lock is built and its water runs. The take-out gives the ground and the sources
    back, writes nothing after that, and the element can then be deleted."""
    with private_site(target) as site:
        canal, built = dug_canal(runtime, site)
        start = built.now()
        declare_lock(built, locked(canal, members=("gates = none",)))
        built.settle()
        ran = run_water(built, ((0, -20, 0), (63, 12, 31)))
        assert ran, "no water ran"
        built.case.solve()
        assert not built.deliver()

        declare_lock(built, locked(canal, members=("gates = none",)), remove=True)
        built.settle()
        assert_given_back(built, start, ran)
        assert "AE5009" not in built.deleted()


def a_weir_taken_out_with_water_running(runtime, target):
    """The same for a weir between two rivers of the world."""

    def rivers(land):
        land.water((8, 31), (30, 34), 0, lambda _x, _z: -3)
        land.water((33, 56), (30, 34), -6, lambda _x, _z: -9)

    capture, box = shaped((4, 4), fixture_weirs.terraces, rivers)
    with private_site(target) as site:
        built = Standing(Wet(runtime / "ae", site, capture, box), "grade", None, ())
        start = built.now()
        design = fixture_weirs.weir_design(32)
        built.declare(design, ("spill",))
        built.settle()
        ran = run_water(built, ((0, -12, 0), (63, 2, 63)))
        assert ran, "no water ran"
        built.case.solve()
        assert not built.deliver()

        built.declare(removed(design), ("spill",))
        assert "AE5009" in built.deleted()
        built.settle()
        assert_given_back(built, start, ran)
        assert "AE5009" not in built.deleted()


def an_underside_over_rock_banks(carried, runtime, target):
    """Rock takes the place of an underside at both ends, and an earthwork fits the bridge there.
    The first build leaves the deck closed from below, the second solve writes nothing, and taking
    a bridge with a deck of its own out gives the ground back."""
    spec = kind("bridge")
    if carried:
        road = """road road {
  line = [[4, 1, 11], [16, 1, 11], [28, 1, 23]]
  radius = [8]
  width = 5
  kit = "kits/road.aekit"
}
"""
        span = fixture_bridge.bridge("span", ("carries = road", "type = lined_piers"))
        elements = ("road", "span")
    else:
        road, span, elements = "", bridge(("type = lined_piers",)), ("span",)

    with private_site(target) as site:
        capture, box = shaped(spec.chunks, spec.surface, bare_rock)
        case = Cased(runtime / "ae", site, capture, box)
        (assembly(site) / "types.ae").write_text(LINED)
        built = Standing(case, spec.grade, spec.area, ("span",))

        def declare(text):
            built.declare(text, elements)
            if carried:
                case.designs["road"] = ("design.ae", ROAD_FILES)

        declare(road + span)
        built.settle()
        now = built.now()
        deck = [(x, z) for x in range(4, 29) for z in range(8, 27) if now[x, 1, z]["block"] != AIR["block"]]
        open_below = [
            (x, y, z) for x, z in deck for y in (0, -1, -2) if now[x, y, z]["block"] == AIR["block"]
        ]
        assert deck and not open_below, open_below[:8]

        # Without the carried bridge the road has nothing under it, so no plan takes it out.
        if not carried:
            declare(removed(span))
            built.settle()
            assert_world(built.now(), built.start)


def lined_arch():
    """The shipped arch with an underside two deep, under a name of its own."""
    library = (Path(__file__).parents[1] / "library/bridges.ae").read_text()
    body = library.split("bridge_type std_arch {")[1].split("\n}\n")[0]
    return "bridge_type lined_arch {" + body + "\n  underside = beam\n  underside_deep = 2\n}\n"


def wide_gorge(x, _z):
    return -12 if 7 <= x <= 25 else 0


def soil_on_rock(land):
    """The banks of the wide gorge are one block of soil over rock."""
    for x, z in land.columns():
        if not 7 <= x <= 25:
            land.column(x, z, -6, -1, STONE)


def an_underside_over_slanted_banks(runtime, target):
    """An arch with an underside crosses a gorge on a slanted line, and an earthwork fits it. Its
    ribs come down through columns where rock took the place of the underside, and a row held under
    that rock would leave a pit, for which the earthwork has no surface."""
    spec = kind("bridge")
    path = "path = [[4, 1, 13], [28, 1, 21]]"
    span = fixture_bridge.bridge("span", (path, "width = 5", "type = lined_arch"))

    with private_site(target) as site:
        capture, box = shaped(spec.chunks, wide_gorge, soil_on_rock)
        case = Cased(runtime / "ae", site, capture, box)
        (assembly(site) / "types.ae").write_text(lined_arch())
        built = Standing(case, spec.grade, spec.area, ("span",))
        built.declare(span, ("span",))
        built.settle()
        now = built.now()
        under = [(x, round(13 + (x - 4) / 3) + side) for x in range(4, 29) for side in (-1, 0, 1)]
        open_below = [(x, y, z) for x, z in under for y in (0, -1) if now[x, y, z]["block"] == AIR["block"]]
        assert not open_below, open_below[:8]

        built.declare(removed(span), ("span",))
        built.settle()
        assert_world(built.now(), built.start)


# The line of the road over a flared bridge and the radius of its turns, which leave both ends of
# the bridge on the banks.
COVERED_LINES = {
    "straight": ([(14, 1, 16), (49, 1, 16)], []),
    "slant": ([(14, 1, 13), (49, 1, 19)], []),
    "bent": ([(14, 1, 11), (19, 1, 16), (49, 1, 16)], [4]),
    "climb": ([(14, 1, 16), (49, 4, 16)], []),
}
# Each line over banks to cut, as 1, and banks to fill, as -1, in every width a road takes.
COVERED_ENDS = (
    ("straight", 1, 3),
    ("straight", -1, 9),
    ("slant", 1, 5),
    ("slant", -1, 7),
    ("bent", 1, 9),
    ("bent", -1, 3),
    ("climb", 1, 7),
    ("climb", -1, 5),
)
BANK_AREAS = [((4, -20, 2), (19, 8, 29)), ((44, -20, 2), (59, 8, 29))]
NATURAL = {"minecraft:air", "minecraft:dirt", "minecraft:grass_block", "minecraft:stone"}


def over_gorge(x):
    return 19 < x < 44


def banked(bank, rise, x, z):
    """A gorge between two banks, the far one `rise` higher. Where the road comes on to the deck
    the ground stands 3 over or under it, and it comes back 1 in 1 to the road's level at the edges
    of the earthwork's areas, which have to keep their ground."""
    if over_gorge(x):
        return -12
    west = x if x < 32 else 63 - x
    lift = max(0, min(3, west - 6, 19 - west, z - 4, 27 - z))
    return (0 if x < 32 else rise) + bank * lift


def deep_soil(land):
    """Soil down under the underside's place in the banks, so that a cut leaves no rock there for
    the underside to give way to."""
    for x, z in land.columns():
        if not over_gorge(x):
            land.column(x, z, -8, 0, block("dirt"))


class Banked(Standing):
    """A road and the bridge that carries it, under an earthwork 1 in 1 over the banks."""

    def declare(self, text, elements):
        self.text, self.elements = text, elements
        self.case.write("design.ae", text, elements, STRUCTURE_FILES)
        self.case.designs["road"] = ("design.ae", ROAD_FILES)
        fits = [name for name in self.fits if name in elements]
        (assembly(self.site) / "ground.ae").write_text(banks_earthwork(BANK_AREAS, fits))
        self.case.designs[self.grade] = ("ground.ae", "solved")

    def compile(self, expect=0):
        event, codes, changed = super().compile(expect)
        # A waived road says that it stands on nothing in every plan.
        return event, codes - {"AE4173"}, changed


def surfaces(site, element):
    """The height of the deck's top block over each column of a formation, by the column."""
    rows = formation_rows(solved_payload(site, element, "formation"))
    # The clear height of a row starts at its ground and takes in the deck's top block and the
    # eight over it.
    return {(x, z): top + clear - 8 for x, z, top, clear, _ in rows}


def assert_ends_met(now, ends, held):
    """The deck of each end is closed underneath, the road is clear over it, and on a bank no
    block is left open under it or beside it. Rock may stand where an underside would."""
    loose = (AIR["block"], "minecraft:dirt", "minecraft:grass_block")
    for (x, z), y in ends.items():
        assert now[x, y - 1, z]["block"] not in loose, (x, y - 1, z, now[x, y - 1, z])
        over = [above for above in (y + 1, y + 2) if now[x, above, z] != AIR]
        assert not over, (x, z, over)
        if over_gorge(x):
            continue
        open_below = [below for below in (y - 3, y - 2) if now[x, below, z] == AIR]
        assert not open_below, (x, z, open_below)
        for at in ((x - 1, z), (x + 1, z), (x, z - 1), (x, z + 1)):
            if at in held or over_gorge(at[0]):
                continue
            assert now[at[0], y - 2, at[1]] != AIR, (at, y - 2)
            assert now[at[0], y + 1, at[1]] == AIR, (at, y + 1, now[at[0], y + 1, at[1]])


def a_road_over_covered_ends(shape, bank, width, runtime, target):
    """A road is carried by a bridge with a covered underside, and one earthwork fits both. The
    underside runs through the columns of each end, where the road holds the ground one block over
    the underside's place, so the earthwork takes the road's height. The ground meets what is
    built, the second solve writes nothing, and the bridge taken out from under a level road gives
    back the ground of a site that never had it."""
    points, radius = COVERED_LINES[shape]
    line = ", ".join(str(list(point)) for point in points)
    road = (
        f"road road {{\n  line = [{line}]\n  radius = {radius}\n  width = {width}\n"
        '  fill = 4\n  kit = "kits/road.aekit"\n}\n'
    )
    span = fixture_bridge.bridge("span", ("carries = road", "type = std_flared"))
    rise = points[-1][1] - points[0][1]
    soil = deep_soil if bank > 0 else None
    capture, box = shaped((4, 2), functools.partial(banked, bank, rise), soil)

    @contextlib.contextmanager
    def scene():
        with private_site(target) as site:
            kit = assembly(site) / "data/kits/road.aekit"
            for wide in (7, 9):
                row = "c" + "d" * (wide - 2) + "c"
                section = f'bay = 1\n  at = [{wide // 2}, 0]\n  rows = ["{row}"]'
                kit.write_text(f"{kit.read_text()}\nsection deck_{wide} {{\n  {section}\n}}\n")
            case = Cased(runtime / "ae", site, capture, box)
            yield Banked(case, "grade", None, ("road", "span"))

    with scene() as built:
        built.declare(road + span, ("road", "span"))
        built.settle()
        now, start = built.now(), built.start
        held = surfaces(built.site, "road")
        # The rows under the supports in the gorge are on its floor, and every other row meets
        # the deck.
        ends = {at: y for at, y in surfaces(built.site, "span").items() if y > -6}
        shared = ends.keys() & held.keys()
        assert {x < 32 for x, _ in shared} == {True, False}, (sorted(ends), sorted(held))
        # The ground stood over the road at an end, or was missing under it, and the underside
        # takes its place in a column that the road holds too.
        probe = 1 if bank > 0 else -2
        assert any((start[x, ends[x, z] + probe, z] != AIR) == (bank > 0) for x, z in shared)
        assert any(now[x, ends[x, z] - 1, z]["block"] not in NATURAL for x, z in shared)
        assert_ends_met(now, ends, held.keys() | ends.keys())

        if rise:
            # A climbing deck steps from block to block by their edges, so without its bridge
            # parts of it hang in the air, and no plan takes the bridge out from under it.
            return
        built.declare(road + removed(span) + WAIVED, ("road", "span"))
        built.settle()
        out = built.now()
    # A road of this kind cannot be taken out, so it stands alone to compare with.
    with scene() as alone:
        alone.declare(road + WAIVED, ("road",))
        alone.settle()
        assert_world(out, alone.now())


TAKE_OUT_CHECKS = (
    *(functools.partial(changed_and_taken_out, name) for name in KINDS),
    functools.partial(changed_without_an_earthwork, "tunnel", "retyped"),
    *(functools.partial(beside_a_structure, name) for name in KINDS),
    *(functools.partial(stopped_take_outs, name) for name in KINDS),
    a_bridge_with_lamps_in_one_plan,
    *(functools.partial(an_underside_over_rock_banks, carried) for carried in (False, True)),
    an_underside_over_slanted_banks,
    *(functools.partial(a_road_over_covered_ends, *case) for case in COVERED_ENDS),
    a_lock_on_a_canal,
    what_holds_up_a_lock,
    an_open_lock_taken_out_with_water_running,
    a_weir_taken_out_with_water_running,
    beside_a_lock,
    a_culvert_in_its_channel,
    a_culvert_under_a_road,
    *(functools.partial(lamps_deleted_while_they_stand, host) for host in ("tube", "span")),
    *(functools.partial(a_carrier_taken_out_from_under_its_road, name) for name in CARRIERS),
)
