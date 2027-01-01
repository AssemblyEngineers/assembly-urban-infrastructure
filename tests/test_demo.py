"""The demo world's tour and recorder, without a server."""

from itertools import combinations
import json
import math
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "demo"))

import everything  # noqa: E402
from fixture_world import ASSEMBLY_FILE, WORLD_FILE
import gate  # noqa: E402
from gate_capture import Capture  # noqa: E402
import gate_rules  # noqa: E402
import gate_sandbox  # noqa: E402
import land  # noqa: E402
from proof.catalog import CASES  # noqa: E402
import recorder  # noqa: E402
import tour  # noqa: E402

SELECTOR = re.compile(
    r"@a\[x=(-?\d+),y=(-?\d+),z=(-?\d+),dx=(\d+),dy=(\d+),dz=(\d+)\] demo_stop (\d+)$"
)
# Half the width of a standing player, and the height.
HALF_WIDTH, TALL = 0.3, 1.8


def stops_at(commands, x, y, z):
    """The stops whose selector in the `where` function takes a player with the feet at x, y, z. A
    box from a selector ends one block past its last one, and takes whoever reaches into it."""
    body = ((x - HALF_WIDTH, x + HALF_WIDTH), (y, y + TALL), (z - HALF_WIDTH, z + HALF_WIDTH))
    found = set()
    for command in commands:
        match = SELECTOR.search(command)
        if match:
            *box, number = map(int, match.groups())
            ends = zip(box[:3], box[3:], body, strict=True)
            if all(low < first + size + 1 and first < high for first, size, (low, high) in ends):
                found.add(number)
    return found


class TourTest(unittest.TestCase):
    def test_every_view_stands_in_a_plot_whose_name_the_bar_shows(self):
        for stop in tour.STOPS:
            for view in stop.views:
                x, y, z = view.at
                holding = [
                    (x1, x2, z1, z2)
                    for (x1, x2, z1, z2), (y1, y2) in stop.parts()
                    if x1 <= x <= x2 and y1 <= y <= y2 and z1 <= z <= z2
                ]
                self.assertTrue(holding, (stop.title, view.label))

    def test_the_sites_bounds_hold_every_plot(self):
        text = (everything.DEMO / "designs" / ASSEMBLY_FILE).read_text(encoding="utf-8")
        corner = r"\[(-?\d+), -?\d+, (-?\d+)\]"
        bounds = re.search(f"bounds = {{ min = {corner} max = {corner} }}", text).groups()
        low_x, low_z, high_x, high_z = map(int, bounds)
        for stop in tour.STOPS:
            for (x1, x2, z1, z2), _ in stop.parts():
                with self.subTest(stop.title):
                    self.assertTrue(low_x <= x1 and x2 <= high_x, (x1, x2))
                    self.assertTrue(low_z <= z1 and z2 <= high_z, (z1, z2))

    def test_no_player_can_stand_in_the_plots_of_two_stops(self):
        # Plots over one another have to leave more than a player's height between them.
        for one, other in combinations(tour.STOPS, 2):
            for (ax1, ax2, az1, az2), (ay1, ay2) in one.parts():
                for (bx1, bx2, bz1, bz2), (by1, by2) in other.parts():
                    beside = ax2 < bx1 or bx2 < ax1 or az2 < bz1 or bz2 < az1
                    over = max(by1 - ay2, ay1 - by2) > TALL + 1
                    self.assertTrue(beside or over, (one.title, other.title))

    def test_the_bar_names_the_right_stop_over_and_under_another(self):
        where = tour.functions("abc1234")["where"]
        for stop, at in (
            (14, (80.5, 8, 512.5)),  # on the road
            (15, (120.5, 8, 512.5)),  # on the bridge
            (15, (120.5, -4, 500.5)),  # in the valley
            (15, (135.5, 7, 500.5)),  # on the last slope of the valley
            (15, (145.5, 8, 512.5)),  # on the road over the sewer
            (15, (141.5, 8, 494.5)),  # on the ground at the north shaft
            (15, (141.5, 7.1875, 494.5)),  # on its closed hatch
            (15, (153.5, 8, 512.5)),  # in the mouth of the tunnel
            (19, (180.5, 8, 512.5)),  # in the tunnel
            (18, (141.5, 5, 494.5)),  # on the ladder of the north shaft
            (18, (141.5, 8, 530.5)),  # at the south shaft
            *((18, (142.5, -4, z + 0.5)) for z in range(494, 531)),  # in the sewer
            (20, (65.5, 8, 590.5)),  # on the first of the slanted roads
            (20, (201.5, 8, 601.5)),  # in the tunnel of the second one
        ):
            self.assertEqual(stops_at(where, *at), {stop}, at)

    def test_a_view_looks_from_the_eyes_at_its_point(self):
        eyes = tour.EYES
        for look, wanted in (
            ((0, eyes, 9), (0, 0)),
            ((-9, eyes, 0), (90, 0)),
            ((9, eyes, 0), (-90, 0)),
            ((0, eyes - 9, 9), (0, 45)),
        ):
            yaw, pitch = tour.angles(tour.View("", (0, 0, 0), look))
            self.assertEqual((abs(yaw - wanted[0]), abs(pitch - wanted[1])), (0, 0), look)

    def test_a_view_of_a_night_stop_sets_midnight_and_every_other_view_noon(self):
        made = tour.functions("abc1234")
        self.assertTrue(any(stop.night for stop in tour.STOPS))
        self.assertIn("time set noon", made["join"])
        for number, stop in enumerate(tour.STOPS, 1):
            wanted = "time set midnight" if stop.night else "time set noon"
            for place in range(1, len(stop.views) + 1):
                commands = made[f"view{tour.view_number(number, place)}"]
                set_to = [command for command in commands if command.startswith("time ")]
                self.assertEqual(set_to, [wanted], (stop.title, place))

    def test_every_click_the_chat_offers_does_something(self):
        made = tour.functions("abc1234")
        handled = []
        for command in made["click"]:
            match = re.search(r"matches (\d+)(?:\.\.(\d+))? run function demo:(\w+)", command)
            if match:
                self.assertIn(match[3], made)
            match = re.search(r"matches (\d+)(?:\.\.(\d+))? run", command)
            if match:
                handled.append(range(int(match[1]), int(match[2] or match[1]) + 1))
        offered = re.findall(r"/trigger demo set (\d+)", json.dumps(made))
        self.assertTrue(offered)
        for value in map(int, offered):
            self.assertEqual(sum(value in one for one in handled), 1, value)

    def test_the_list_marks_what_nobody_answered_for_as_new(self):
        first, *others = [stop.title for stop in tour.STOPS]
        marked = [line for line in tour.functions("v", others)["list"] if '"  new"' in line]
        self.assertEqual(len(marked), 1)
        self.assertIn(first, marked[0])
        self.assertNotIn('"  new"', "".join(tour.functions("v")["list"]))


class EverythingTest(unittest.TestCase):
    def test_every_coordinate_moves_and_all_else_stays_as_written(self):
        design = """
road street {
  line = [[28, 4, 32], [200, 4, 32]]
  width = 9 # not [1, 2, 3]
}
conduit sewer {
  path = [[110, -8, 14]]
  shafts = [0, 36]
}
fixtures lamps {
  from_at = [36, 4, 32]
  to_at = [64, 4, 32]
  offset = 6
}
water_body head_water {
  points = [[31, 0, 48]]
  level = -2
  depth = 2
}
earthwork grade {
  areas = [{ box = { min = [0, -16, 8] max = [204, 36, 56] } }]
  pads = [{ box = { min = [38, -16, 21] max = [62, 36, 23] } level = 16 }]
  cut_slope = 12
}
"""
        wanted = """
road street {
  line = [[128, 14, 1032], [300, 14, 1032]]
  width = 9 # not [1, 2, 3]
}
conduit sewer {
  path = [[210, 2, 1014]]
  shafts = [0, 36]
}
fixtures lamps {
  from_at = [136, 14, 1032]
  to_at = [164, 14, 1032]
  offset = 6
}
water_body head_water {
  points = [[131, 10, 1048]]
  level = 8
  depth = 2
}
earthwork grade {
  areas = [{ box = { min = [100, -6, 1008] max = [304, 46, 1056] } }]
  pads = [{ box = { min = [138, -6, 1021] max = [162, 46, 1023] } level = 26 }]
  cut_slope = 12
}
"""
        with mock.patch.object(everything, "MOVE", (100, 10, 1000)):
            self.assertEqual(everything.moved(design), wanted)

    def test_a_form_it_does_not_know_stops_the_build(self):
        for written in (
            "at = [1, 2, 3]",
            "from_at = [1, 2]",
            "from_at = [1.5, 2, 3]",
            "path = [[1, 2, 3], 4]",
            "level = [1]",
            "width = [1, 2, 3]",
            "shafts = [[1, 2, 3]]",
            "areas = [[1, 2, 3]]",
            "box = { near = [1, 2, 3] }",
        ):
            with self.subTest(written), self.assertRaisesRegex(ValueError, "cannot move"):
                everything.moved(f"road street {{ {written} }}")
        with self.assertRaisesRegex(ValueError, "cannot read"):
            everything.moved("road street { width = 1 + 2 }")

    def test_the_proofs_designs_move_beside_the_demos_own(self):
        proof = sorted(everything.DESIGNS.glob("*.ae"))
        own = sorted((everything.DEMO / "designs").glob("*.ae"))
        with tempfile.TemporaryDirectory() as folder:
            written = everything.write(Path(folder))
            self.assertEqual(len(written), len(proof) - len(everything.DEFINITIONS))
            self.assertEqual(everything.names(written), everything.names(proof))
            self.assertFalse(everything.names(written) & everything.names(own))

    def test_a_name_the_demo_already_has_stops_the_build(self):
        with tempfile.TemporaryDirectory() as folder:
            designs = Path(folder) / "designs"
            designs.mkdir()
            for name in everything.DEFINITIONS:
                shutil.copy(everything.DEMO / "designs" / name, designs)
            (designs / "own.ae").write_text("road street {\n}\n")
            with mock.patch.object(everything, "DEMO", Path(folder)):
                with self.assertRaisesRegex(ValueError, "both declare"):
                    everything.write(Path(folder) / "moved")

    def test_the_world_holds_the_proofs_ground_moved(self):
        dx, dy, dz = everything.MOVE
        columns = {"valley": (75, 5), "ridge": (124, 10), "stream": (23, 5), "flat": (10, 60)}
        proof = Capture(CASES[everything.CASE].world())
        world = land.world()
        wanted = {((x + dx) // 16, (z + dz) // 16) for x, z in columns.values()}
        there = [chunk for chunk in world["chunks"] if tuple(chunk["chunk"]) in wanted]
        demo = Capture({**world, "chunks": there})

        def top(capture, x, z):
            for y in range(319, -65, -1):
                content = capture.state((x, y, z))
                if content["block"] != "minecraft:air":
                    return y, content["block"]
            return None

        for name, (x, z) in columns.items():
            with self.subTest(name):
                y, block = top(proof, x, z)
                self.assertEqual(top(demo, x + dx, z + dz), (y + dy, block))

    def test_a_site_that_the_demos_definition_does_not_cover_stops_the_build(self):
        for name, old, new, wanted in (
            (ASSEMBLY_FILE, r"max = \[.*?\]", "max = [271, 95, 463]", "does not fit"),
            (WORLD_FILE, r', "roadfixture"', "", "does not use"),
        ):
            with self.subTest(wanted), tempfile.TemporaryDirectory() as folder:
                designs = Path(folder) / "designs"
                shutil.copytree(everything.DEMO / "designs", designs)
                definition = (designs / name).read_text(encoding="utf-8")
                changed, count = re.subn(old, new, definition)
                self.assertEqual(count, 1)
                (designs / name).write_text(changed, encoding="utf-8")
                with mock.patch.object(everything, "DEMO", Path(folder)):
                    with self.assertRaisesRegex(ValueError, wanted):
                        everything.write(Path(folder) / "moved")

    def test_its_ground_lies_past_the_first_thirteen_stops_and_before_stop_20(self):
        columns = set()

        class Laid:
            def column(self, x, z, low, high, content):
                columns.add((x, z))

        everything.ground(Laid())
        xs, zs = zip(*columns, strict=True)
        width = 16 * land.CHUNKS[0]
        past, before = max(stop.plot[3] for stop in tour.STOPS[:13]), tour.STOPS[19].plot[2]
        self.assertTrue(0 <= min(xs) and max(xs) < width, (min(xs), max(xs)))
        self.assertTrue(past < min(zs) and max(zs) < before, (min(zs), max(zs)))


class JoinsTest(unittest.TestCase):
    def test_the_designs_meet_where_the_hill_starts(self):
        text = (everything.DEMO / "designs/joins.ae").read_text(encoding="utf-8")
        lines = re.findall(r"line = \[\[(\d+), 7, (\d+)\], \[(\d+), 7, (\d+)\]\]", text)
        made = [((int(a), int(b)), (int(c) - int(a), int(d) - int(b))) for a, b, c, d in lines]
        self.assertEqual(made, list(land.JOINS))
        ends = [int(station) for station in re.findall(r"\bto = (\d+)", text)]
        starts = [int(station) for station in re.findall(r"\bfrom = (\d+)", text)]
        self.assertEqual(ends, [land.JOINS_TUNNEL - 1] * len(land.JOINS))
        self.assertEqual(starts, [land.JOINS_TUNNEL] * len(land.JOINS))

    def test_no_rock_stands_on_a_bridge_and_the_hill_covers_each_tunnel(self):
        for (x0, z0), (dx, dz) in land.JOINS:
            for station in range(dx + dz + 1):
                # A column on the line that is `station` steps in x and z from the start.
                along_x = round(station * dx / (dx + dz))
                top = land.surface(x0 + along_x, z0 + station - along_x)
                if station < land.JOINS_TUNNEL:
                    self.assertLessEqual(top, land.BASE, (x0, station))
                else:
                    self.assertEqual(top, land.BASE + 14, (x0, station))

    def test_the_views_show_the_joints(self):
        side, into, out = tour.STOPS[19].views

        def place(point, road):
            """How many stations along a road of the joins a point lies, and how far aside."""
            (x0, z0), (dx, dz) = land.JOINS[road]
            x, z = point[0] - x0, point[2] - z0
            squared = dx * dx + dz * dz
            return (x * dx + z * dz) / squared * (dx + dz), (z * dx - x * dz) / squared**0.5

        joint = land.JOINS_TUNNEL
        with self.subTest(side.label):
            (x0, z0), (dx, dz) = land.JOINS[0]
            at_joint = (x0 + dx * joint / (dx + dz), z0 + dz * joint / (dx + dz))
            x, y, z = side.at
            self.assertLess(math.dist((side.look[0], side.look[2]), at_joint), 3)
            self.assertLess(math.dist((x, z), at_joint), 32)
            # Off the road, on open ground that no hill covers.
            self.assertGreater(abs(place(side.at, 0)[1]), 10)
            self.assertLessEqual(land.surface(x, z), land.BASE)
            self.assertEqual(y, land.surface(x, z) + 1)
        # The other two views stand on a deck and look along it through a mouth.
        for view, road in ((into, 0), (out, 1)):
            with self.subTest(view.label):
                self.assertEqual(view.at[1], land.BASE + 1)
                self.assertLess(abs(place(view.at, road)[1]), 3)
                self.assertLess(abs(place(view.look, road)[1]), 3)
        with self.subTest(into.label):
            self.assertTrue(joint - 16 <= place(into.at, 0)[0] <= joint + 8, place(into.at, 0))
            self.assertGreaterEqual(place(into.look, 0)[0], joint)
        with self.subTest(out.label):
            dx, dz = land.JOINS[1][1]
            self.assertTrue(joint <= place(out.at, 1)[0] <= dx + dz, place(out.at, 1))
            self.assertLess(place(out.look, 1)[0], joint)

    def test_their_ground_leaves_the_other_stops_as_they_were(self):
        past = max(stop.plot[3] for stop in tour.STOPS[:19])
        width, depth = (16 * chunks for chunks in land.CHUNKS)
        changed = {z for x in range(width) for z in range(depth) if land.joins(x, z)}
        self.assertTrue(past < min(changed) and max(changed) < depth, (min(changed), max(changed)))


def in_demo(code):
    """What the code prints as JSON where `demo/server.py` is loaded as `server`. It has a process
    of its own, since loading it changes the names of the gate."""
    root = Path(__file__).resolve().parent.parent
    start = f"import json, sys; sys.path.insert(0, {str(root / 'demo')!r}); import server\n"
    result = subprocess.run(
        [sys.executable, "-B", "-c", start + code], capture_output=True, text=True, check=False
    )
    if result.returncode:
        raise AssertionError(result.stderr)
    return json.loads(result.stdout.splitlines()[-1])


NAMES = ("PREFIX", "LABEL", "CHECKOUT_LABEL", "SERVER", "FORWARDER", "VOLUME", "NETWORK")
# A server that starts and then fails, with what was asked of it in `asked`.
FAILING = """
from pathlib import Path
import tempfile
asked = []
class Fake:
    claimed = False
    def __init__(self, *ports): pass
    def require_free(self): asked.append("free")
    def log(self): return "its log"
def build(sandbox, online, source):
    asked.append("build")
    sandbox.claimed = CLAIMED
    raise RuntimeError("apply failed")
server.HOME = Path(tempfile.mkdtemp())
server.gate_sandbox.Sandbox = Fake
server.gate_sandbox.remove_owned = lambda: asked.append("removed")
server.build = build
try:
    server.up(True)
except RuntimeError as error:
    asked.append(str(error))
print(json.dumps(asked))
"""


class ServerTest(unittest.TestCase):
    def test_it_shares_no_name_label_directory_or_port_with_the_gate(self):
        used = in_demo(f"""
rules, sandbox = server.gate_rules, server.gate_sandbox
print(json.dumps([
    [getattr(rules, name) for name in {NAMES!r}],
    [getattr(sandbox, name) for name in {NAMES!r}],
    str(sandbox.DIRECTORY),
    [server.GAME_PORT, server.SYNC_PORT],
]))""")
        rules, sandbox, directory, ports = used
        self.assertEqual(rules, sandbox, "the sandbox was loaded before the names were set")
        for name, value in zip(NAMES, rules, strict=True):
            self.assertNotEqual(value, getattr(gate_rules, name), name)
        self.assertNotEqual(directory, str(gate_sandbox.DIRECTORY))
        self.assertFalse(set(ports) & {gate.GAME_PORT, gate.SYNC_PORT})

    def test_every_service_carries_the_demos_name_and_label(self):
        compose = in_demo("""
from pathlib import Path
print(json.dumps(server.compose_file(Path("/x"), 1, 2, "v", True)))""")
        self.assertEqual(len(compose["services"]), 3)
        for service in compose["services"].values():
            self.assertTrue(service["container_name"].startswith(compose["name"]))
            self.assertNotIn(gate_rules.LABEL, service["labels"])
            self.assertEqual(service["labels"]["org.assemblyengine." + compose["name"]], "true")

    def test_a_second_up_names_the_demos_own_command(self):
        told = in_demo("""
rules = server.gate_rules
one = rules.Resource("container", rules.SERVER, {rules.LABEL: "true"}, True)
try:
    rules.require_unclaimed([one])
except rules.Refused as refusal:
    print(json.dumps(str(refusal)))""")
        self.assertIn("demo/server.py down", told)
        self.assertNotIn("gate.py", told)

    def test_a_server_that_started_and_failed_is_removed(self):
        asked = in_demo(FAILING.replace("CLAIMED", "True"))
        self.assertEqual(asked, ["free", "build", "removed", "apply failed"])

    def test_nothing_is_removed_where_no_server_was_made(self):
        asked = in_demo(FAILING.replace("CLAIMED", "False"))
        self.assertEqual(asked, ["free", "build", "apply failed"])

    def test_a_record_of_a_stop_this_checkout_lacks_can_still_be_read(self):
        titles = in_demo("print(json.dumps([server.title(n) for n in (None, 0, 1, 999)]))")
        self.assertEqual(titles, ["start", "start", tour.STOPS[0].title, "unknown"])


class RecorderTest(unittest.TestCase):
    def test_an_answer_names_the_stop_that_asked(self):
        line = "[04:49:36] [Server thread/INFO]: [ann: Triggered [demo] (set value to 2003)]"
        found = recorder.said(line)
        self.assertEqual((found["player"], found["kind"], found["stop"]), ("ann", "answer", 3))
        self.assertEqual(found["words"], "something's off")

    def test_a_click_to_a_view_is_no_answer(self):
        for number, stop in enumerate(tour.STOPS, 1):
            for place in range(1, len(stop.views) + 1):
                value = tour.view_number(number, place)
                click = f"[ann: Triggered [demo] (set value to {value})]"
                line = "[04:49:36] [Server thread/INFO]: " + click
                self.assertIsNone(recorder.said(line), value)

    def test_chat_is_kept_with_or_without_a_signature(self):
        for mark in ("", "[Not Secure] "):
            found = recorder.said(f"[04:50:11] [Server thread/INFO]: {mark}<ann> too <steep>")
            self.assertEqual((found["player"], found["words"]), ("ann", "too <steep>"))

    def test_the_log_is_read_by_whole_lines_and_over_its_change(self):
        with tempfile.TemporaryDirectory() as folder:
            log = Path(folder) / "latest.log"
            log.write_text("before\n")
            tail = recorder.Tail(log)
            with log.open("a") as output:
                output.write("one\ntw")
            self.assertEqual(tail.lines(), ["one"])
            with log.open("a") as output:
                output.write("o\n")
            self.assertEqual(tail.lines(), ["two"])
            log.rename(log.with_name("old.log"))
            log.write_text("three\n")
            self.assertEqual(tail.lines(), ["three"])


if __name__ == "__main__":
    unittest.main()
