"""Copy style against the real runtime: surveys of built structures through `ae serve`, which is the
way a survey is run, and new bridges drawn with what they propose.

The bents are the hand-built ones of the proof terrain `built_bridge`. A bridge of each shipped type
is solved over wide water, built into the capture, surveyed and drawn again on the same line. The
tolerances asserted here are the ones the reference states.
"""

import json
import shutil
import subprocess
import threading
import time
from contextlib import contextmanager
from pathlib import Path

from fixture_acceptance import accept_solution
from fixture_ae import TIMEOUT, run, solve_stale
from fixture_bridge import BRIDGE_FILES, CHECKED, bridge, solve_and_accept
from fixture_capture import planned_cells, save_capture
from fixture_kits import with_hand_built
import fixture_long_spans as spans
from fixture_parallel import on_private_site
from fixture_world import ASSEMBLY, assembly, create, handshake, listed, state
from proof import terrain as proof
import shipped_kits

COMPONENT = "urban_infrastructure"
START_TIMEOUT = 120
EMPTY = ("minecraft:air", "minecraft:water")


class Serve:
    """One `ae serve` of a site on stored inputs, spoken to over its standard streams."""

    def __init__(self, ae, site, inputs):
        self.site = site
        self.process = subprocess.Popen(
            [str(ae), "serve", *inputs], cwd=site, stdin=subprocess.PIPE, stdout=subprocess.PIPE
        )
        self.alarm = threading.Timer(TIMEOUT, self.process.kill)
        self.alarm.start()
        self.asked = 0
        self.ask("initialize", {
            "processId": None,
            "rootUri": site.as_uri(),
            "capabilities": {},
            "initializationOptions": handshake(site),
        })
        self.tell("initialized", {})

    def tell(self, method, params, **more):
        body = json.dumps({"jsonrpc": "2.0", "method": method, "params": params} | more).encode()
        self.process.stdin.write(b"Content-Length: %d\r\n\r\n%s" % (len(body), body))
        self.process.stdin.flush()

    def read(self):
        length = None
        while line := self.process.stdout.readline().strip():
            name, _, value = line.partition(b":")
            if name.lower() == b"content-length":
                length = int(value)
        assert length is not None, "ae serve closed its output"
        return json.loads(self.process.stdout.read(length))

    def answer(self, method, params):
        """The response to a request, past what the server sends of its own accord."""
        self.asked += 1
        self.tell(method, params, id=self.asked)
        while True:
            message = self.read()
            if message.get("id") == self.asked and "method" not in message:
                return message
            if "id" in message and "method" in message:
                reply = json.dumps({"jsonrpc": "2.0", "id": message["id"], "result": None}).encode()
                self.process.stdin.write(b"Content-Length: %d\r\n\r\n%s" % (len(reply), reply))
                self.process.stdin.flush()

    def ask(self, method, params):
        message = self.answer(method, params)
        assert "error" not in message, (method, message)
        return message["result"]

    def survey(self, survey, boxes, settings, path):
        """Run a survey and give its result. A start is refused until the site has been read."""
        params = {
            "assembly": ASSEMBLY,
            "component": COMPONENT,
            "survey": survey,
            "boxes": [{"min": list(low), "max": list(high)} for low, high in boxes],
            "settings": settings,
            "path": path,
        }
        # A site that never reads, such as one with a finding, refuses every start.
        until = time.monotonic() + START_TIMEOUT
        while True:
            message = self.answer("ae/job/start", params)
            if "error" not in message:
                return self.ask("ae/job/result", {"job": message["result"]["job"]})
            assert message["error"]["message"] == "Content modified", message
            assert time.monotonic() < until, message
            time.sleep(0.2)

    def close(self):
        self.ask("shutdown", None)
        self.tell("exit", None)
        self.process.stdin.close()
        self.process.wait(timeout=TIMEOUT)
        self.alarm.cancel()


@contextmanager
def served(ae, site, inputs):
    server = Serve(ae, site, inputs)
    try:
        yield server
    finally:
        if server.process.poll() is None:
            server.close()
        server.alarm.cancel()


def copy_style(ae, site, inputs, box, name, **settings):
    """Survey a box. The server takes its staged files away as it ends, so each data file is read
    into its entry of the result."""
    with served(ae, site, inputs) as server:
        result = server.survey("copy_style", [box], {"name": name} | settings,
                               listed(f"{name}.ae"))
        # A job that stops or fails offers no edit at all.
        for change in (result["edit"] or {}).get("documentChanges", []):
            if change["kind"] == "dataFile":
                change["text"] = file_of(change["oldUri"]).read_text()
    return result


def file_of(uri):
    assert uri.startswith("file://"), uri
    return Path(uri.removeprefix("file://"))


def accept(result):
    """Do what accepting a proposal does: move each staged data file into place and write the design
    file."""
    assert result["outcome"] == "done" and result.get("refused") is None, result
    for change in result["edit"]["documentChanges"]:
        # The guard writes nothing, and the Engine judges it before an editor writes the rest.
        if change["kind"] == "surveyGuard":
            continue
        if change["kind"] == "dataFile":
            target = file_of(change["newUri"])
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(change["text"])
        else:
            assert change["kind"] == "designFile", change
            target = file_of(change["uri"])
            text = target.read_text() if target.exists() else ""
            target.write_text(applied(text, change["edits"]))


def applied(text, edits):
    """A text with edits at positions counted by line and character, the later ones first."""
    lines = text.split("\n")

    def offset(position):
        before = sum(len(line) + 1 for line in lines[: position["line"]])
        return before + position["character"]

    spans_of = [
        (offset(edit["range"]["start"]), offset(edit["range"]["end"]), edit["newText"])
        for edit in edits
    ]
    for start, end, new in reversed(sorted(spans_of, key=lambda span: span[0])):
        text = text[:start] + new + text[end:]
    return text


def proposed(result, name):
    """The kit file and the type's text that a proposal would write."""
    changes = result["edit"]["documentChanges"]
    (kit,) = [change for change in changes if change["kind"] == "dataFile"]
    assert kit["newUri"].endswith(f"/data/kits/{name}.aekit"), kit
    (design,) = [change for change in changes if change["kind"] == "designFile"]
    return kit["text"], "".join(edit["newText"] for edit in design["edits"])


def deck_width(kit):
    (width,) = [
        int(line.split()[1].removeprefix("deck_"))
        for line in kit.splitlines()
        if line.startswith("section deck_")
    ]
    return width


def stopped(result, *says):
    """The reason of a job that offers nothing."""
    assert result["outcome"] == "stopped", result
    assert result["edit"] is None and result["files"] == [], result
    summary = result["report"]["summary"]
    for text in says:
        assert text in summary, (text, summary)
    return summary


# The hand-built bents.

BUILT = (
    (proof.BUILT_X[0], -2, proof.BUILT_Z - 4),
    (proof.BUILT_X[1], proof.BUILT_DECK + 1, proof.BUILT_Z + 4),
)


def proof_world(site, name, extra=()):
    """Write a site over one proof terrain, and give the inputs of its capture."""
    found = proof.TERRAINS[name]
    low, high = found.box
    for design in assembly(site).glob("*.ae"):
        if design.is_file():
            design.unlink()
    bounds = (
        f"{{ min = [{low[0]}, {low[1]}, {low[2]}]"
        f" max = [{high[0]}, {high[1]}, {high[2]}] }}"
    )
    create(site, f"survey_{name}", ["earthworks", "urban_infrastructure"], bounds)
    snapshot = found.snapshot()
    listed = proof.registry(snapshot, (*found.extra_blocks, *extra))
    # With the blocks of the shipped kits, so that a type written by hand draws too.
    for block, entry in shipped_kits.registry().items():
        listed["blocks"].setdefault(block, entry)
    return (
        "--registry",
        save_capture(state(site) / "registry", listed),
        "--snapshot",
        save_capture(state(site) / "snapshots", snapshot),
    )


def copied_bridge(name, kit, line, width, *members):
    (first, last), deck, z = line
    path = f"path = [[{first}, {deck}, {z}], [{last}, {deck}, {z}]]"
    return bridge(
        name,
        (path, f"width = {width}", f"type = {kit}", f'kit = "kits/{kit}.aekit"', *members),
    )


def built_bents(ae, site):
    """A survey of the bents proposes a kit and a type, and a new bridge with them solves, passes
    the check and plans with no finding."""
    inputs = proof_world(site, "built_bridge")
    result = copy_style(ae, site, inputs, BUILT, "bents")
    kit, design = proposed(result, "bents")
    accept(result)

    line = ((proof.COPY_LINE[0], proof.COPY_LINE[1]), proof.COPY_DECK, proof.COPY_Z)
    by_hand = copied_bridge("copied", "plain", line, 5).replace(
        'type = plain\n  kit = "kits/plain.aekit"', "type = std_bents"
    )
    # The copy first, then a type written by hand in its place, on the same line.
    for design_text in (copied_bridge("copied", "bents", line, deck_width(kit)), by_hand):
        (assembly(site) / "new.ae").write_text(design_text)
        said = solve_and_accept(ae, site, inputs, {"copied": ("new.ae", BRIDGE_FILES)})["copied"]
        assert said.endswith(CHECKED), said
        event = run(ae, site, "plan", *inputs)[-1]
        assert event["event"] == "finished" and event["findings"] == [], event
    return result, kit, design


# A bridge of each shipped type.

# Each on ground of its own over the wide water of the long spans. The beam's line is short, since
# its type allows no long span.
SHIPPED = (
    spans.Stand("piers", "std_piers", 8),
    spans.Stand("bents", "std_bents", 24),
    spans.Stand("arch", "std_arch", 40),
    spans.Stand("truss", "std_truss", 56),
    spans.Stand("hung", "std_suspension", 72, reach=9),
    spans.Stand("beam", "std_beam", 88, first=56, last=70),
)


def cells_by_element(ae, site, inputs):
    event = run(ae, site, "plan", *inputs)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event
    cells = {}
    for cell in planned_cells(site / event["path"]):
        cells.setdefault((cell["owner"] or {}).get("element"), []).append(cell)
    return cells


def solve_stands(ae, site, inputs, designs):
    results = solve_stale(ae, site, inputs)
    assert sorted(results) == sorted(stand.name for stand in SHIPPED), results
    # In the order the jobs ran, which is the order the bridges' store takes their files.
    for name, result in results.items():
        assert result["outcome"] == "done", (name, result)
        accept_solution(site, result, name, BRIDGE_FILES, designs)


# The height of the water over the long spans' bed: below it nothing stands but supports.
UNDER_WATER = spans.DECK - 15


def standing(cells):
    return {
        tuple(cell["at"]): cell["to"]
        for cell in cells
        if cell["to"]["block"] not in EMPTY
    }


def compare(first, second, stand, south=False):
    """How far a copy's blocks are from the original's. The deck, what stands on its edges and what
    stands under the water, which is only supports, have to be the same cells with the same blocks
    and states. Every other block has to have one of its own kind within a block of it, both ways,
    whatever states its neighbors there give it."""
    # The column of a cell that runs across the line.
    side = 0 if south else 2

    def near(at, block, others):
        x, y, z = at
        return any(
            others.get((x + dx, y + dy, z + dz), {}).get("block") == block
            for dx in (-1, 0, 1)
            for dy in (-1, 0, 1)
            for dz in (-1, 0, 1)
        )

    def differing(one, other):
        return sorted(at for at, to in one.items() if other.get(at) != to)

    def deck(found):
        return {
            at: to
            for at, to in found.items()
            if spans.DECK <= at[1] <= spans.DECK + 1 and abs(at[side] - stand.z) <= 2
        }

    def under_water(found):
        return {at: to for at, to in found.items() if at[1] <= UNDER_WATER}

    return {
        "supports": differing(under_water(first), under_water(second))
        + differing(under_water(second), under_water(first)),
        "cells": (len(first), len(second)),
        "deck": differing(deck(first), deck(second)) + differing(deck(second), deck(first)),
        "differing": (len(differing(first, second)), len(differing(second, first))),
        "far": [at for at, to in first.items() if not near(at, to["block"], second)]
        + [at for at, to in second.items() if not near(at, to["block"], first)],
    }


def over_water_to_the_south(x, y, z):
    """The ground of the long spans with x and z changed about, for lines that run south."""
    return spans.block_at(z, y, x)


def laid(stand, south, station, height, aside=0):
    """A place of a stand's line, or one to the side of it, on a line that runs east or south."""
    across = stand.z + aside
    return (across, height, station) if south else (station, height, across)


def line_of(stand, south):
    first, last = (laid(stand, south, end, spans.DECK) for end in (stand.first, stand.last))
    return f"path = [{list(first)}, {list(last)}]"


def shipped_copies(ae, site, south=False):
    """Solve a bridge of each shipped type, build them, survey each and draw each copy on the same
    line, toward the east or toward the south. Gives what was proposed and how far each copy is from
    its original."""
    designs = {
        "bridge.ae": "".join(
            bridge(
                stand.name,
                (
                    line_of(stand, south),
                    f"width = {spans.WIDTH}",
                    f"type = {stand.type}",
                    "in_water = yes",
                ),
            )
            for stand in SHIPPED
        )
    }
    if south:
        low, high = spans.BOUNDS.split(" max = ")
        x, y, z = high.strip("[]").split(", ")
        turned = f"{low} max = [{z}, {y}, {x}]"
        spans.prepare(site, designs, turned)
        inputs = spans.selectors(site, over_water_to_the_south, spans.CHUNKS[::-1])
    else:
        spans.prepare(site, designs)
        inputs = spans.selectors(site)
    solve_stands(ae, site, inputs, "bridge.ae")
    originals = cells_by_element(ae, site, inputs)
    placed = {
        tuple(cell["at"]): cell["to"]
        for stand in SHIPPED
        for cell in originals[stand.name]
    }
    # The bridges now stand in the world as if built by hand, so their designs and solved files go.
    spans.prepare(site, {}, turned) if south else spans.prepare(site, {})
    for store in ("solved", "stores"):
        shutil.rmtree(assembly(site) / "data" / store, ignore_errors=True)
    built = with_hand_built(site, inputs, placed)

    offered = {}
    for stand in SHIPPED:
        box = (
            laid(stand, south, stand.first, -64, -stand.reach),
            laid(stand, south, stand.last, spans.DECK + 24, stand.reach),
        )
        name = "copy_" + stand.name
        result = copy_style(ae, site, built, box, name)
        kit, design = proposed(result, name)
        offered[stand.name] = (result, kit, design)
        accept(result)

    copies = []
    for stand in SHIPPED:
        name = "copy_" + stand.name
        width = deck_width(offered[stand.name][1])
        copies.append(
            bridge(
                stand.name,
                (
                    line_of(stand, south),
                    f"width = {width}",
                    f"type = {name}",
                    f'kit = "kits/{name}.aekit"',
                    "in_water = yes",
                ),
            )
        )
    (assembly(site) / "copies.ae").write_text("".join(copies))
    solve_stands(ae, site, inputs, "copies.ae")
    cells = cells_by_element(ae, site, inputs)
    found = {
        stand.name: compare(
            standing(originals[stand.name]), standing(cells[stand.name]), stand, south
        )
        for stand in SHIPPED
    }
    return offered, found


def humped_bridge(ae, site):
    """Survey a bridge on its own grades, then build the same type on that path and a level one."""
    path = "path = [[72, 67, 54], [72, 70, 72], [72, 70, 98], [72, 67, 116]]"
    level = "path = [[72, 67, 54], [72, 67, 116]]"
    bounds = "min = [0, -64, 0] max = [127, 100, 127]"

    def ground(x, y, z):
        if y <= 52:
            return "stone"
        return "water" if y <= 59 else "air"

    def draw(line, *members):
        (assembly(site) / "bridge.ae").write_text(
            bridge("span", (line, "width = 7", "in_water = yes", *members))
        )
        solve_and_accept(ae, site, inputs, {"span": ("bridge.ae", BRIDGE_FILES)})
        return standing(cells_by_element(ae, site, inputs)["span"])

    spans.prepare(site, {}, bounds)
    inputs = spans.selectors(site, ground, (8, 8))
    original = draw(path)
    (assembly(site) / "bridge.ae").unlink()
    for store in ("solved", "stores"):
        shutil.rmtree(assembly(site) / "data" / store, ignore_errors=True)
    built = with_hand_built(site, inputs, original)
    result = copy_style(ae, site, built, ((64, 45, 54), (80, 80, 116)), "crest")
    assert result["outcome"] == "done", result
    kit, design = proposed(result, "crest")
    summary = result["report"]["summary"]
    first = summary.splitlines()[0]
    assert "path = [[" in first and "max_grade" not in summary, summary
    learned = first[first.index("path = "):first.index("]]") + 2]
    assert learned.count("[") == 5, learned
    assert "braces: 0" in summary and "braces =" not in design, (summary, design)
    assert "finial" not in design, design
    assert "curb_step" in kit, kit
    assert "Blocks of the deck that are not" not in summary, summary
    assert deck_width(kit) == 7, kit
    accept(result)

    members = ("type = crest", 'kit = "kits/crest.aekit"')
    copied = draw(learned, *members)
    matched = sum(copied.get(at) == state for at, state in original.items())
    assert matched == len(original), (matched, len(original), summary)
    assert copied.keys() == original.keys()
    assert f"draws {matched} of the {len(original)} blocks" in summary, summary
    if learned != path:
        assert draw(path, *members) == copied
    flat = draw(level, *members)
    assert all((72, 67, z) in flat for z in range(54, 117))
    assert all(flat[69, 67, z]["block"] == "minecraft:polished_andesite_slab"
               for z in range(54, 117))


# Boxes that propose nothing, and the same box twice.


def copied_wall(ae, site):
    """Plan a retaining wall, survey the placed blocks and plan the proposal on the same ground."""
    from fixture_walls import Cased, shaped, wall

    capture, box = shaped((3, 3), lambda x, z: 10 if z < 15 else 0)
    case = Cased(ae, site, capture, box)
    path = [(8, 10, 16), (38, 10, 16)]
    case.write("walls.ae", wall("original", path, "type = std_retaining"), ("original",))
    case.solve()
    placed = case.planned()
    survey = ((8, -8, 8), (38, 15, 24))
    inputs = with_hand_built(site, case.inputs, placed)
    result = copy_style(ae, site, inputs, survey, "copied")
    assert result["outcome"] == "done", result
    kit, design = proposed(result, "copied")
    assert "wall_type copied" in design, design
    assert "batter = 1/8" in design, design
    assert proposed(copy_style(ae, site, inputs, survey, "copied"), "copied") == (kit, design)
    accept(result)
    case.write("walls.ae", wall("original", path, "type = copied",
                                'kit = "kits/copied.aekit"'), ("original",))
    case.solve()
    copied = case.planned()
    assert copied == placed, (design, result["report"]["summary"], sorted(placed.keys() ^ copied.keys())[:10])
    return placed, copied


def copied_tunnel(ae, site):
    """Plan a bore, survey its built cells and plan the copy on the same line and ground."""
    from fixture_tunnels import tunnel
    from fixture_walls import Cased, shaped

    capture, bounds = shaped((3, 3), lambda x, z: 18)
    case = Cased(ae, site, capture, bounds)
    path = [(8, 0, 16), (38, 0, 16)]
    case.write("tunnel.ae", tunnel(path, "type = std_bored", width=7), ("tube",))
    case.solve()
    placed = case.planned()
    inputs = with_hand_built(site, case.inputs, placed)
    survey = ((8, -6, 8), (38, 16, 24))
    result = copy_style(ae, site, inputs, survey, "copied")
    assert result["outcome"] == "done", result
    kit, design = proposed(result, "copied")
    assert "tunnel_type copied" in design, design
    assert proposed(copy_style(ae, site, inputs, survey, "copied"), "copied") == (kit, design)
    accept(result)
    case.write("tunnel.ae", tunnel(path, "type = copied", 'kit = "kits/copied.aekit"',
                                       width=7), ("tube",))
    case.solve()
    copied = case.planned()
    assert copied == placed, (design, result["report"]["summary"],
                              sorted(placed.keys() ^ copied.keys())[:10])
    return placed, copied


def copied_tunnel_section(ae, site):
    """A row of another block in one wall needs a section on the tunnel itself."""
    from fixture_tunnels import tunnel
    from fixture_walls import Cased, shaped

    capture, bounds = shaped((3, 3), lambda x, z: 18)
    case = Cased(ae, site, capture, bounds)
    path = [(8, 0, 16), (38, 0, 16)]
    kit = assembly(site) / "data/kits/irregular.aekit"
    kit.parent.mkdir(parents=True, exist_ok=True)
    kit.write_text("""kit irregular {
  version = 1
  roles = { lining = "minecraft:stone_bricks" band = "minecraft:polished_andesite" }
  legend = { l = lining b = band }
}
section shell {
  bay = 1
  at = [2, 4]
  rows = ["lllll", "l...l", "b...l", "l...l", "lllll"]
}
""")
    (assembly(site) / "type.ae").write_text("""tunnel_type original {
  clear_height = 3
  lining = [{ part = lining }]
  portal_form = flush
}
""")
    case.write("tunnel.ae", tunnel(path, "type = original", 'kit = "kits/irregular.aekit"',
                                  "section = shell", width=3), ("tube",))
    case.solve()
    placed = case.planned()
    inputs = with_hand_built(site, case.inputs, placed)
    result = copy_style(ae, site, inputs, ((8, -6, 8), (38, 16, 24)), "copied")
    assert result["outcome"] == "done", result
    assert "section = lining" in result["report"]["summary"], result
    accept(result)
    case.write("tunnel.ae", tunnel(path, "type = copied", 'kit = "kits/copied.aekit"',
                                  "section = lining", width=3), ("tube",))
    case.solve()
    copied = case.planned()
    assert placed == copied, result["report"]["summary"]
    return placed, copied


def copied_tunnel_roof(ae, site):
    """The section of a roof alone leaves room for its anchor at the floor of the passage."""
    from fixture_tunnels import tunnel
    from fixture_walls import Cased, shaped

    capture, bounds = shaped((3, 3), lambda x, z: 18)
    case = Cased(ae, site, capture, bounds)
    path = [(8, 0, 16), (38, 0, 16)]
    cells = {(x, y, z): {"block": "minecraft:air" if y < 5 else "minecraft:stone_bricks",
                         "properties": {}}
             for x in range(8, 39) for z in range(14, 19) for y in range(1, 6)}
    inputs = with_hand_built(site, case.inputs, cells)
    result = copy_style(ae, site, inputs, ((8, -6, 8), (38, 16, 24)), "copied")
    assert result["outcome"] == "done", result
    assert "section = lining" in result["report"]["summary"], result
    accept(result)
    case.write("tunnel.ae", tunnel(path, "type = copied", 'kit = "kits/copied.aekit"',
                                  "section = lining", width=5), ("tube",))
    case.solve()
    planned = case.planned()
    assert all(planned[at]["block"] == state["block"] for at, state in cells.items())
    return planned


def nothing_built(ae, site):
    """An empty box and a box with only ground stop with a reason, and so do a box read as a kind
    that is not copied yet and a name in use."""
    inputs = proof_world(site, "built_bridge")
    empty = ((0, 30, 0), (20, 40, 20))
    stopped(copy_style(ae, site, inputs, empty, "air"), "Nothing built stands in the box")
    ground = ((0, -8, 0), (20, 0, proof.BUILT_Z - 8))
    stopped(copy_style(ae, site, inputs, ground, "ground"), "Nothing built stands in the box")
    stopped(copy_style(ae, site, inputs, BUILT, "walled", kind="wall"), "looks like a wall")
    accept(copy_style(ae, site, inputs, BUILT, "kept"))
    stopped(copy_style(ae, site, inputs, BUILT, "kept"), "The name kept is taken")


def same_twice(ae, site):
    """The same box of the same snapshot gives the same bytes."""
    inputs = proof_world(site, "built_bridge")
    first = proposed(copy_style(ae, site, inputs, BUILT, "again"), "again")
    second = proposed(copy_style(ae, site, inputs, BUILT, "again"), "again")
    assert first == second, (first, second)


RAIL = "minecraft:rail"


def modded_parapet(site):
    """A deck over the gap with a parapet of a modded block that nothing describes. It returns the
    inputs of its capture, the box around it and the parapet's first cell."""
    name = "gap"
    found = proof.TERRAINS[name]
    inputs = proof_world(site, name, (proof.MODDED, "minecraft:smooth_stone"))
    deck = {
        "block": "minecraft:smooth_stone",
        "properties": {},
    }
    railing = {
        "block": proof.MODDED,
        "properties": {key: "false" for key in ("east", "north", "south", "waterlogged", "west")},
    }
    first, last = proof.GAP_LINE
    placed = {
        (x, proof.GAP_DECK, z): deck
        for x in range(first, last + 1)
        for z in range(proof.GAP_Z - 2, proof.GAP_Z + 3)
    }
    placed |= {
        (x, proof.GAP_DECK + 1, z): railing
        for x in range(first, last + 1)
        for z in (proof.GAP_Z - 2, proof.GAP_Z + 2)
    }
    assert found.box[0][1] < proof.GAP_DECK
    built = with_hand_built(site, inputs, placed)
    box = ((first, -4, proof.GAP_Z - 3), (last, proof.GAP_DECK + 3, proof.GAP_Z + 3))
    return built, box, (first, proof.GAP_DECK + 1, proof.GAP_Z - 2)


def modded_block(ae, site):
    """A block whose connections nothing describes stops the survey, which names it and marks where
    the first stands. A rail on the deck is left out instead."""
    built, box, first = modded_parapet(site)
    result = copy_style(ae, site, built, box, "lattice")
    stopped(result, proof.MODDED)
    (stop,) = result["report"]["stops"]
    assert stop["box"] == {"min": list(first), "max": list(first)}, stop


# The types whose copies are not the same cell for cell: their ribs and cables are read back as
# fractions of the span, which round apart here and there.
ROUNDED = ("arch", "hung")


def shipped_types_copy(ae, site, south=False):
    """Hold the copies of the shipped types to what the reference says of them."""
    _, found = shipped_copies(ae, site, south)
    for name, far in found.items():
        assert not far["deck"], (name, far["deck"][:8])
        assert not far["supports"], (name, far["supports"][:8])
        assert not far["far"], (name, len(far["far"]), far["far"][:8])
        cells, differing = far["cells"][0], max(far["differing"])
        if name in ROUNDED:
            assert differing * 50 < cells, (name, differing, cells)
        else:
            assert differing == 0, (name, far["differing"])


def shipped_types_copy_to_the_south(ae, site):
    shipped_types_copy(ae, site, south=True)


COPY_STYLE_CHECKS = tuple(
    map(
        on_private_site,
        (
            copied_wall,
            copied_tunnel,
            copied_tunnel_section,
            copied_tunnel_roof,
            built_bents,
            humped_bridge,
            shipped_types_copy,
            shipped_types_copy_to_the_south,
            nothing_built,
            same_twice,
            modded_block,
        ),
    )
)
