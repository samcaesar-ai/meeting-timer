import csv
import json
import unittest
from generate import build, ROOT


class GeneratorTests(unittest.TestCase):
    def test_checked_output(self):
        output = json.loads((ROOT / "v1/feed.json").read_text())
        with (ROOT / "weeks.csv").open() as stream:
            rows = csv.reader(stream)
            next(rows)
            self.assertEqual(output, build(rows, output["revision"]))

    def test_invalid(self):
        for row in ("2026-12-15,c3 f4 d5,15", "2026-12-14,zz,15",
                    "2026-12-14,c3 f4 d5,14", "2026-12-14,none,15"):
            with self.assertRaises(ValueError):
                build([row.split(",")], 1)

    def test_duplicate(self):
        with self.assertRaises(ValueError):
            build([["2026-12-14","none",""]]*2, 1)
