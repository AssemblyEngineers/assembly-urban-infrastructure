"""The demo world's tour and recorder, without a server."""

from itertools import combinations
import json
from pathlib import Path
import re
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "demo"))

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


class RecorderTest(unittest.TestCase):
    def test_an_answer_names_the_stop_that_asked(self):
        line = "[04:49:36] [Server thread/INFO]: [ann: Triggered [demo] (set value to 203)]"
        found = recorder.said(line)
        self.assertEqual((found["player"], found["kind"], found["stop"]), ("ann", "answer", 3))
        self.assertEqual(found["words"], "something's off")

    def test_a_click_to_a_view_is_no_answer(self):
        line = "[04:49:36] [Server thread/INFO]: [ann: Triggered [demo] (set value to 31)]"
        self.assertIsNone(recorder.said(line))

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
