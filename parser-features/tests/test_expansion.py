"""Tests of expansion.py on made-up results. No network."""

import json
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import expansion  # noqa: E402
from common import Refused  # noqa: E402
from run import digest, result  # noqa: E402


def case(id_, name="lc", kind="call", control=False):
    return {"id": id_, "kind": kind, "name": name, "title": "A", "text": "{{lc:A}}", "pages": {},
            "expected": "a", "control": control}


def cases(name="lc", number=3, **more):
    return [case(f"names/call-{name}-{n}", name, **more) for n in range(number)]


SAME, OTHER = ("same", ""), ("other", "")
LACKED, LEFT_AND_LACKED = ("other", "yes"), ("same", "yes")
FAILED, SLOW = ("failed", ""), ("slow", "")

ABOUT = {"name": "Parser", "version": "1.2", "about": "of 2026", "url": "https://example.org/p",
         "told": ["the names"], "notes": ["It has no clock."], "not_aim": []}


def found(some, states, about=ABOUT):
    """The cell of the only row, for a parser that has `states` for the cases `some`."""
    parser = {**about, "cells": {one["id"]: state for one, state in zip(some, states)}}
    rows = expansion.rows(some, {"lc": "Text"}, [], [parser])
    return rows[0]["states"][0]


def shown(some, states, about=ABOUT):
    return expansion.short(found(some, states, about))


class Cells(unittest.TestCase):
    def test_every_case_right(self):
        self.assertEqual(shown(cases(), [SAME] * 3), "yes")

    def test_some_right(self):
        self.assertEqual(shown(cases(), [SAME, OTHER, SAME]), "partly 2/3")

    def test_none_right(self):
        self.assertEqual(shown(cases(), [OTHER] * 3), "no")

    def test_none_right_and_the_parser_says_that_it_lacks_the_name(self):
        self.assertEqual(shown(cases(), [LACKED, OTHER, LACKED]), "no, says so")

    def test_a_name_that_it_lacks_is_not_right_by_chance(self):
        self.assertEqual(shown(cases(), [LEFT_AND_LACKED] * 3), "no, says so")

    def test_some_right_and_some_lacked_is_partly(self):
        self.assertEqual(shown(cases(), [SAME, SAME, LACKED]), "partly 2/3")

    def test_what_failed_or_was_slow_is_told(self):
        self.assertEqual(shown(cases(), [SAME, FAILED, SLOW]), "partly 1/3, 1 failed, 1 slow")

    def test_a_control_counts_only_when_it_is_wrong(self):
        some = [*cases(), case("names/call-lc-9", control=True)]
        self.assertEqual(shown(some, [SAME] * 4), "yes")
        self.assertEqual(shown(some, [SAME] * 3 + [OTHER]), "partly 3/4")

    def test_controls_alone_say_nothing(self):
        self.assertEqual(shown(cases(control=True), [SAME] * 3), "not measured")

    def test_two_cases_are_too_few(self):
        self.assertEqual(shown(cases(number=2), [SAME] * 2), "not measured")

    def test_a_parser_without_a_result_is_not_measured(self):
        rows = expansion.rows(cases(), {"lc": "Text"}, [], [{**ABOUT, "cells": None}])
        self.assertEqual(expansion.short(rows[0]["states"][0]), "not measured")

    def test_not_its_aim(self):
        about = {**ABOUT, "not_aim": [{"rows": ["lc"], "url": "https://example.org/aim"}]}
        self.assertEqual(shown(cases(), [OTHER] * 3, about),
                         "[not its aim](https://example.org/aim)")
        self.assertEqual(shown(cases(), [SAME, OTHER, OTHER], about), "partly 1/3")


class Rows(unittest.TestCase):
    def test_a_name_whose_cases_have_groups_has_a_row_for_each(self):
        some = [case("modules/title new-1", "invoke"), case("modules/title new-2", "invoke"),
                case("modules/title new extra-1", "invoke")]
        groups = [["invoke", "title", "Lua", "mw.title"],
                  ["invoke", "title new extra", "Lua", "extra"]]
        rows = expansion.rows(some, {"invoke": "Lua"}, groups, [])
        self.assertEqual([(row["group"], row["name"], row["cases"]) for row in rows],
                         [("Lua", "mw.title", 2), ("Lua", "extra", 1)])

    def test_a_group_of_cases_without_a_row_is_refused(self):
        with self.assertRaisesRegex(Refused, "modules/title new-1"):
            expansion.rows([case("modules/title new-1", "invoke")], {}, [], [])

    def test_a_line_of_groups_for_no_case_is_refused(self):
        with self.assertRaisesRegex(Refused, "gone"):
            expansion.rows(cases(), {"lc": "Text"}, [["invoke", "gone", "Lua", "x"]], [])

    def test_the_name_of_the_wiki_goes_with_its_group(self):
        row, = expansion.rows(cases(), {"lc": "Text"}, [], [])
        self.assertEqual((row["group"], row["name"]), ("Text", "lc"))


class Read(unittest.TestCase):
    """A folder of parsers and one of results."""

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = pathlib.Path(folder.name)
        (self.root / "parsers" / "p").mkdir(parents=True)
        (self.root / "results").mkdir()

    def write(self, about=ABOUT, lines=None, version="1.2"):
        (self.root / "parsers" / "p" / "parser.json").write_text(json.dumps(about))
        if lines is not None:
            (self.root / "results" / f"p-{version}.tsv").write_text("\n".join(lines) + "\n")

    def read(self, some):
        return expansion.parsers(self.root / "parsers", self.root / "results", some)

    def test_the_results_by_case(self):
        some = cases(number=2)
        answers = {some[0]["id"]: {"text": "a"}, some[1]["id"]: {"text": "b", "lacks": ["lc"]}}
        self.write(lines=result(some, answers))
        parser, = self.read(some)
        self.assertEqual(parser["cells"], {some[0]["id"]: SAME, some[1]["id"]: LACKED})

    def test_none_without_a_result(self):
        self.write()
        self.assertIsNone(self.read(cases())[0]["cells"])

    def test_a_result_of_another_version_is_refused(self):
        self.write(lines=["id\tcase\tstate\tlacks"], version="1.1")
        with self.assertRaisesRegex(Refused, "p-1.1.tsv"):
            self.read([])

    def test_a_result_to_a_case_that_has_changed_is_refused(self):
        some = cases(number=1)
        self.write(lines=result(some, {some[0]["id"]: {"text": "a"}}))
        with self.assertRaisesRegex(Refused, "run.py p"):
            self.read([{**some[0], "expected": "other"}])

    def test_a_result_without_a_case_or_with_one_too_many_is_refused(self):
        some = cases(number=2)
        answers = {one["id"]: {"text": "a"} for one in some}
        self.write(lines=result(some, answers))
        for asked in (cases(number=3), cases(number=1)):
            with self.assertRaisesRegex(Refused, "run.py p"):
                self.read(asked)

    def test_a_state_that_is_none_is_refused(self):
        some = cases(number=1)
        self.write(lines=["id\tcase\tstate\tlacks", f"{some[0]['id']}\t{digest(some[0])}\tgood\t"])
        with self.assertRaisesRegex(Refused, "good"):
            self.read(some)

    def test_not_its_aim_needs_an_address(self):
        for url in ({}, {"url": ""}, {"url": "said so"}):
            self.write(about={**ABOUT, "not_aim": [{"rows": ["lc"], **url}]})
            with self.assertRaisesRegex(Refused, "address"):
                self.read(cases())


class Page(unittest.TestCase):
    def page(self, **more):
        some = cases()
        parser = {**ABOUT, "cells": {one["id"]: SAME for one in some}, **more}
        ours = {"name": "Ours", "version": "", "not_aim": [],
                "cells": {one["id"]: OTHER for one in some}}
        rows = expansion.rows(some, {"lc": "Text"}, [], [ours, parser])
        return "\n\n".join(expansion.section(rows, [ours, parser]))

    def test_the_version_stands_in_the_heading(self):
        self.assertIn("| Name | Cases | Ours | Parser 1.2 |", self.page())

    def test_the_row(self):
        self.assertIn("| `lc` | 3 | no | yes |", self.page())

    def test_what_the_parser_was_told_and_its_notes(self):
        page = self.page()
        self.assertIn("[Parser 1.2](https://example.org/p)**, of 2026", page)
        self.assertIn("the names", page)
        self.assertIn("It has no clock.", page)

    def test_a_name_with_too_few_cases_for_everybody_has_no_row(self):
        some = cases(number=2)
        parser = {**ABOUT, "cells": {one["id"]: SAME for one in some}}
        rows = expansion.rows(some, {"lc": "Text"}, [], [parser])
        page = "\n\n".join(expansion.section(rows, [parser]))
        self.assertNotIn("| `lc` |", page)
        self.assertIn("fewer than 3 cases", page)


if __name__ == "__main__":
    unittest.main()
