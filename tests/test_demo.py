"""The demo world's tour and recorder, without a server."""

from itertools import combinations
import json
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
import gate  # noqa: E402
import gate_rules  # noqa: E402
import gate_sandbox  # noqa: E402
import land  # noqa: E402
import recorder  # noqa: E402
import tour  # noqa: E402


class TourTest(unittest.TestCase):
    def test_every_view_stands_in_the_plot_whose_name_the_bar_shows(self):
        for stop in tour.STOPS:
            x1, x2, z1, z2 = stop.plot
            for view in stop.views:
                x, _, z = view.at
                self.assertTrue(x1 <= x <= x2 and z1 <= z <= z2, (stop.title, view.label))

    def test_no_two_plots_share_a_column(self):
        for one, other in combinations(tour.STOPS, 2):
            ax1, ax2, az1, az2 = one.plot
            bx1, bx2, bz1, bz2 = other.plot
            apart = ax2 < bx1 or bx2 < ax1 or az2 < bz1 or bz2 < az1
            self.assertTrue(apart, (one.title, other.title))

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
            self.assertEqual(len(written), len(proof) - 1)
            self.assertEqual(everything.names(written), everything.names(proof))
            self.assertFalse(everything.names(written) & everything.names(own))

    def test_a_name_the_demo_already_has_stops_the_build(self):
        with tempfile.TemporaryDirectory() as folder:
            designs = Path(folder) / "designs"
            designs.mkdir()
            shutil.copy(everything.DEMO / "designs/site.ae", designs)
            (designs / "own.ae").write_text("road street {\n}\n")
            with mock.patch.object(everything, "DEMO", Path(folder)):
                with self.assertRaisesRegex(ValueError, "both declare"):
                    everything.write(Path(folder) / "moved")

    def test_its_ground_lies_past_the_first_thirteen_stops_and_inside_the_world(self):
        columns = set()

        class Laid:
            def column(self, x, z, low, high, content):
                columns.add((x, z))

        everything.ground(Laid())
        xs, zs = zip(*columns, strict=True)
        width, depth = (16 * chunks for chunks in land.CHUNKS)
        past = max(stop.plot[3] for stop in tour.STOPS[:13])
        self.assertTrue(0 <= min(xs) and max(xs) < width, (min(xs), max(xs)))
        self.assertTrue(past < min(zs) and max(zs) < depth, (min(zs), max(zs)))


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
