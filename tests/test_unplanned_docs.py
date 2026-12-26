"""The worked examples of docs/types.md are the types and bridges that the plan check solves."""

from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]


class WorkedExamplesTest(unittest.TestCase):
    def test_each_type_stands_in_the_docs_as_it_is_solved(self):
        docs = (ROOT / "docs/types.md").read_text()
        designs = sorted((ROOT / "fixture/unplanned").glob("*.ae"))

        self.assertEqual(5, len(designs))
        for design in designs:
            with self.subTest(design=design.name):
                (written,) = re.findall(r"(?ms)^bridge_type .*?^\}\n", design.read_text())
                self.assertIn(f"```text\n{written}```\n", docs)

    def test_each_bridge_that_the_docs_quote_is_one_that_is_solved(self):
        docs = (ROOT / "docs/types.md").read_text()
        section = docs.split("\n## Writing your own\n")[1]
        designs = [design.read_text() for design in (ROOT / "fixture/unplanned").glob("*.ae")]

        quoted = re.findall(r"(?ms)^```text\n(bridge .*?^\}\n)```$", section)

        self.assertEqual(1, len(quoted))
        for bridge in quoted:
            self.assertTrue(any(bridge in design for design in designs), bridge)


if __name__ == "__main__":
    unittest.main()
