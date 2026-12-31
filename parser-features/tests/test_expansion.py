"""Tests of expansion.py on made-up results. No network."""

import json
import pathlib
import sys
import tempfile
import time
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import expansion  # noqa: E402
import run  # noqa: E402
from common import Refused  # noqa: E402
from run import digest, result  # noqa: E402


def case(id_, name="lc", kind="call", control=False, expected="a", language="uk"):
    return {"id": id_, "kind": kind, "name": name, "title": "A", "text": "{{lc:A}}", "pages": {},
            "expected": expected, "control": control, "language": language}


HEAD = "# wiki 0a1b2c3d, adapter 4e5f6a7b"


def cases(name="lc", number=3, **more):
    return [case(f"names/call-{name}-{n}", name, **more) for n in range(number)]


SAME, OTHER = ("same", ""), ("other", "")
LACKED, LEFT_AND_LACKED = ("other", "yes"), ("same", "yes")
FAILED, SLOW = ("failed", ""), ("slow", "")

ABOUT = {"name": "Parser", "version": "1.2", "about": "of 2026", "url": "https://example.org/p",
         "told": ["the names"], "notes": ["It has no clock."]}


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

    def test_a_case_at_which_the_adapter_failed_does_not_count(self):
        broken = (run.ADAPTER, "")
        self.assertEqual(shown(cases(number=4), [SAME] * 3 + [broken]), "yes")
        self.assertEqual(shown(cases(), [SAME, OTHER, broken]), "not measured")

    def test_a_control_counts_only_when_it_is_wrong(self):
        some = [*cases(), case("names/call-lc-9", control=True)]
        self.assertEqual(shown(some, [SAME] * 4), "yes")
        self.assertEqual(shown(some, [SAME] * 3 + [OTHER]), "partly 3/4")

    def test_the_state_without_controls(self):
        some = [*cases(), case("names/call-lc-9", control=True)]
        def state(*states):
            return found(some, states)["without_controls"]
        self.assertEqual(state(SAME, SAME, SAME, OTHER), "yes")
        self.assertEqual(state(SAME, SAME, OTHER, OTHER), "partly")
        self.assertEqual(state(LACKED, OTHER, OTHER, SAME), "no, says so")
        # Too few are left.
        few = [*cases(number=2), case("names/call-lc-8", control=True),
               case("names/call-lc-9", control=True)]
        self.assertEqual(found(few, [OTHER] * 4)["without_controls"], "not measured")
        # A parser that always gives nothing is right in all, which tells nothing.
        empty = cases(expected="")
        self.assertEqual(found(empty, [SAME] * 3)["without_controls"], "only 0 or nothing")
        self.assertEqual(found(empty, [SAME, SAME, OTHER])["without_controls"], "no")

    def test_the_right_cases_are_counted_without_controls(self):
        parser = {"cells": {"a/1": SAME, "a/2": ("other", ""), "a/3": SAME, "a/4": ("other", "")}}
        some = [{"id": f"a/{n}", "text": "{{lc:A}}", "expected": "a", "control": n == 4}
                for n in range(1, 5)]
        self.assertEqual(expansion.counted("lc", some, parser), [2, 3])

    def test_controls_alone_say_nothing(self):
        self.assertEqual(shown(cases(control=True), [SAME] * 3), "not measured")

    def test_two_cases_are_too_few(self):
        self.assertEqual(shown(cases(number=2), [SAME] * 2), "not measured")

    def test_a_parser_without_a_result_is_not_measured(self):
        rows = expansion.rows(cases(), {"lc": "Text"}, [], [{**ABOUT, "cells": None}])
        self.assertEqual(expansion.short(rows[0]["states"][0]), "not measured")


class Telling(unittest.TestCase):
    """Whether a right answer shows that the parser has the name."""

    def test_an_answer_that_any_parser_may_give_tells_nothing(self):
        for expected in ("", "0", " ", "nil", "{}", "true ; false", "0|0"):
            self.assertFalse(expansion.is_telling(case("a/a-1", expected=expected)), expected)
        for expected in ("a", "10", "{a=1}", "true ; x"):
            self.assertTrue(expansion.is_telling(case("a/a-1", expected=expected)), expected)

    def test_many_blanks_take_no_time(self):
        began = time.monotonic()
        self.assertTrue(expansion.is_telling(case("a/a-1", expected=" " * 27 + "x")))
        self.assertFalse(expansion.is_telling(case("a/a-1", expected=" " * 2000 + "nil ;0 ")))
        self.assertLess(time.monotonic() - began, 1)

    def test_the_text_beside_the_calls_is_not_the_answer(self):
        one = {**case("a/a-1", expected="а0б|0"), "text": "а{{PAGEID}}б|{{PAGEID|{{x}}}}"}
        self.assertFalse(expansion.is_telling(one))
        self.assertTrue(expansion.is_telling({**one, "expected": "а7б|0"}))

    def test_two_calls_beside_each_other_are_two_answers(self):
        one = {**case("a/a-1", expected="0|00"), "text": "{{X}}|{{X}}{{X}}"}
        self.assertFalse(expansion.is_telling(one))
        self.assertTrue(expansion.is_telling({**one, "text": "{{X}}|{{X}}"}))

    def test_a_control_tells_nothing(self):
        self.assertFalse(expansion.is_telling(case("a/a-1", control=True)))

    def test_a_broken_call_that_stays_beside_an_empty_answer_tells_nothing(self):
        broken = {**case("names/call-lc-0", expected="|{{X:[[}}"), "text": "{{X:}}|{{X:[[}}"}
        self.assertFalse(expansion.is_telling(broken))
        self.assertFalse(expansion.is_telling(
            {**broken, "text": "а{{X:{{y}}}}", "expected": "а{{X:{{y}}}}"}))
        self.assertTrue(expansion.is_telling({**broken, "expected": "а|{{X:[[}}"}))
        self.assertTrue(expansion.is_telling({**broken, "expected": "|{{Y:[[}}"}))

    def test_such_an_answer_counts_where_another_shows_that_the_parser_has_the_name(self):
        broken = {**case("names/call-lc-0", expected="|{{X:[[}}"), "text": "{{X:}}|{{X:[[}}"}
        some = [broken, *(case(f"names/call-lc-{n}") for n in (1, 2))]
        self.assertEqual(shown(some, [SAME, OTHER, OTHER]), "no (1/3 right, only 0 or nothing)")
        self.assertEqual(shown(some, [SAME, SAME, OTHER]), "partly 2/3")

    def test_a_cell_whose_right_answers_all_tell_nothing_is_marked(self):
        some = [*cases(number=1), *(case(f"names/call-lc-{n}", expected="0") for n in (2, 3))]
        self.assertEqual(shown(some, [OTHER, SAME, SAME]), "no (2/3 right, only 0 or nothing)")
        self.assertEqual(shown(some, [FAILED, SAME, SAME]),
                         "no, 1 failed (2/3 right, only 0 or nothing)")
        self.assertEqual(shown(some, [SAME, SAME, SAME]), "yes")
        self.assertEqual(shown(some[1:] * 2, [SAME] * 4), "yes, only 0 or nothing")
        self.assertEqual(shown(some, [OTHER] * 3), "no")


class Languages(unittest.TestCase):
    def rows(self, some):
        return [(row["name"], row["language"], row["cases"])
                for row in expansion.rows(some, {"lc": "Text"}, [], [])]

    def test_a_name_with_enough_cases_of_both_wikis_has_a_row_for_each(self):
        english = [case(f"en/call-lc-{n}", language="en") for n in range(3)]
        self.assertEqual(self.rows([*english, *cases()]), [("lc", "uk", 3), ("lc", "en", 3)])

    def test_with_fewer_of_one_they_stay_together(self):
        english = [case(f"en/call-lc-{n}", language="en") for n in range(2)]
        self.assertEqual(self.rows([*cases(), *english]), [("lc", "uk, en", 5)])
        controls = [case(f"en/call-lc-{n}", language="en", control=True) for n in range(3)]
        self.assertEqual(self.rows([*cases(), *controls]), [("lc", "uk, en", 6)])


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
        return expansion.parsers(self.root / "parsers", self.root / "results", some,
                                 lambda folder: HEAD)

    def test_the_results_by_case(self):
        some = cases(number=2)
        answers = {some[0]["id"]: {"text": "a"}, some[1]["id"]: {"text": "b", "lacks": ["lc"]}}
        self.write(lines=result(some, answers, HEAD))
        parser, = self.read(some)
        self.assertEqual(parser["cells"], {some[0]["id"]: SAME, some[1]["id"]: LACKED})

    def test_who_gives_no_expanded_text_has_answers_to_the_probes_alone(self):
        some = [*cases(number=2), {
            "id": "probe/a-1", "title": "Zz", "text": "{{A}}", "pages": {}, "as": "text",
            "expected": "b", "control": False, "page": "<p>b</p>", "language": "uk"}]
        about = {"makes": ["html"]}
        self.write(lines=result(run.asked_of(about, some), {"probe/a-1": {"html": "<p>b</p>"}},
                                HEAD))
        path = self.root / "parsers" / "p" / "parser.json"
        path.write_text(json.dumps({**json.loads(path.read_text()), **about}))
        parser, = self.read(some)
        self.assertEqual(parser["cells"], {"probe/a-1": SAME})

    def test_none_without_a_result(self):
        self.write()
        self.assertIsNone(self.read(cases())[0]["cells"])

    def test_who_makes_trees_only_and_results_about_trees_are_left_out(self):
        self.write(about={**ABOUT, "makes": ["tree"]})
        (self.root / "results" / "trees-p-1.2.tsv").write_text("")
        self.assertEqual(self.read(cases()), [])

    def test_a_result_of_another_version_is_refused(self):
        self.write(lines=[HEAD, "id\tcase\tstate\tlacks"], version="1.1")
        with self.assertRaisesRegex(Refused, "p-1.1.tsv"):
            self.read([])

    def test_a_result_to_a_case_that_has_changed_is_refused(self):
        some = cases(number=1)
        self.write(lines=result(some, {some[0]["id"]: {"text": "a"}}, HEAD))
        with self.assertRaisesRegex(Refused, "run.py p"):
            self.read([{**some[0], "expected": "other"}])

    def test_a_result_without_a_case_or_with_one_too_many_is_refused(self):
        some = cases(number=2)
        answers = {one["id"]: {"text": "a"} for one in some}
        self.write(lines=result(some, answers, HEAD))
        for asked in (cases(number=3), cases(number=1)):
            with self.assertRaisesRegex(Refused, "run.py p"):
                self.read(asked)

    def test_a_result_for_another_wiki_or_by_another_adapter_is_refused(self):
        some = cases(number=1)
        lines = result(some, {some[0]["id"]: {"text": "a"}}, HEAD)
        for head in ("# wiki 00000000, adapter 4e5f6a7b", "# wiki 0a1b2c3d, adapter 00000000"):
            self.write(lines=[head, *lines[1:]])
            with self.assertRaisesRegex(Refused, "run.py p"):
                self.read(some)
        self.write(lines=lines[1:])
        with self.assertRaisesRegex(Refused, "run.py p"):
            self.read(some)

    def test_a_case_that_is_there_twice_is_refused(self):
        some = cases(number=1)
        lines = result(some, {some[0]["id"]: {"text": "a"}}, HEAD)
        self.write(lines=[*lines, lines[-1].replace("same", "other")])
        with self.assertRaisesRegex(Refused, "twice"):
            self.read(some)

    def test_a_state_that_is_none_is_refused(self):
        some = cases(number=1)
        self.write(lines=[HEAD, "id\tcase\tstate\tlacks",
                          f"{some[0]['id']}\t{digest(some[0])}\tgood\t"])
        with self.assertRaisesRegex(Refused, "good"):
            self.read(some)


class Page(unittest.TestCase):
    def page(self, **more):
        some = cases()
        parser = {**ABOUT, "cells": {one["id"]: SAME for one in some}, **more}
        other = {**ABOUT, "name": "Another", "version": "2",
                 "cells": {one["id"]: OTHER for one in some}}
        rows = expansion.rows(some, {"lc": "Text"}, [], [other, parser])
        return "\n\n".join(expansion.section(rows, [other, parser]))

    def test_the_version_stands_in_the_heading(self):
        self.assertIn("| Name | Wiki | Cases | Another 2 | Parser 1.2 |", self.page())

    def test_the_row(self):
        self.assertIn("| `lc` | uk | 3 | no | yes |", self.page())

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
