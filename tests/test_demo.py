"""The demo world's tour and recorder, without a server."""

from itertools import combinations
import json
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "demo"))

import gate  # noqa: E402
import gate_rules  # noqa: E402
import gate_sandbox  # noqa: E402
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
