"""Tests of variants.py on made-up parsers and results. No network."""

import json
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import official  # noqa: E402
import run  # noqa: E402
import variants  # noqa: E402
from common import Refused  # noqa: E402

CASES = [{"id": f"{name}/a-{number}", "title": "A", "text": "b", "pages": {}, "expected": "c",
          "control": False, "name": "invoke"} for name in ("modules", "items") for number in (1, 2)]
ABOUT = {"name": "P", "version": "1", "variants": [
    {"key": "b", "usual": "as it comes", "name": "with b", "about": "What b is.",
     "environment": {}}]}
HEAD = "# head"


class Variants(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = pathlib.Path(folder.name)
        (self.root / "p").mkdir()
        (self.root / "p" / "parser.json").write_text(json.dumps(ABOUT))
        self.judge = {f"official/{suite}/a/{number}": official.State("x", "passed", "")
                      for suite in official.pinned() for number in range(4)}

    def write(self):
        answers = {case["id"]: {"text": "c" if case["id"] != "modules/a-2" else "d"}
                   for case in CASES}
        (self.root / "p-1+b.tsv").write_text(
            "\n".join(run.result(CASES, answers, HEAD)) + "\n")
        states = {id_: one._replace(state="failed" if id_.endswith("/3") else "passed")
                  for id_, one in self.judge.items()}
        (self.root / "official-p-1+b.tsv").write_text(official.written(HEAD, states))

    def read(self, head=HEAD):
        return variants.read(self.root, self.root, CASES, self.judge,
                             lambda *_: head, lambda *_: head)

    def test_its_shares_stand_beside_those_of_the_parser_as_it_comes(self):
        self.write()
        usual = {"name": "P", "suites": {suite: "not measured" for suite in official.pinned()},
                 "cells": {case["id"]: ("same", "") for case in CASES}}
        found = self.read()
        text = "\n".join(variants.section(found, [usual], {
            suite: suite for suite in official.pinned()}))
        self.assertIn("**P with b.** What b is.", text)
        self.assertIn("|  | P as it comes | P with b |", text)
        self.assertIn("| lua | not measured | 75 %, 3 of 4 |", text)
        self.assertIn("| Our cases of Lua modules | 100 % | 50 % |", text)
        self.assertEqual(variants.as_json(found)[0]["sets"], {"modules": 0.5, "items": 1})

    def test_a_result_that_is_missing_old_or_of_nobody_is_refused(self):
        with self.assertRaisesRegex(Refused, "--variant b"):
            self.read()
        self.write()
        with self.assertRaises(Refused):
            self.read("# another")
        (self.root / "p-1+c.tsv").write_text("")
        with self.assertRaisesRegex(Refused, "of no variant"):
            self.read()


if __name__ == "__main__":
    unittest.main()
