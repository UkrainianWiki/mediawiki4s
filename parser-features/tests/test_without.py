"""Tests of without.py: the cases whose answer is the same without the name."""

import pathlib
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
import expansion  # noqa: E402
import run  # noqa: E402
import without  # noqa: E402
from common import Refused, lines  # noqa: E402

SITE = {"query": {"magicwords": [
    {"name": "=", "aliases": ["="], "case-sensitive": True},
    {"name": "lc", "aliases": ["НР:", "LC:"], "case-sensitive": False},
    {"name": "pagename", "aliases": ["PAGENAME"], "case-sensitive": True}]}}
OPEN, CLOSE = without.OPEN, without.CLOSE


def found(name, text, **pages):
    return without.variants({"name": name, "text": text, "pages": pages}, SITE)


class Variants(unittest.TestCase):
    def test_a_call_in_another_is_taken_out_and_left(self):
        self.assertEqual(found("=", "{{Eq|1{{=}}2}}"), {
            "nothing": {"text": "{{Eq|12}}", "pages": {}},
            "left": {"text": "{{Eq|1" + OPEN + "{{=}}" + CLOSE + "2}}", "pages": {}}})

    def test_the_calls_of_templates_count_and_code_does_not(self):
        pages = {"Шаблон:А": "{{lc:Б}}", "Модуль:М": "return '{{lc:Б}}'"}
        self.assertEqual(found("lc", "{{А}}", **pages)["nothing"],
                         {"text": "{{А}}", "pages": {**pages, "Шаблон:А": ""}})

    def test_a_name_has_the_words_of_the_wiki(self):
        for call in ("{{lc:X}}", "{{ Lc: X}}", "{{нр:X}}", "{{#lc:X}}"):
            self.assertEqual(found("lc", f"а{call}")["nothing"]["text"], "а", call)
        self.assertEqual(found("lc", "{{lcfirst:X}}{{lcx}}"), {})
        self.assertEqual(found("pagename", "{{pagename}}"), {})

    def test_a_call_in_a_call_of_the_name_stays_whole_as_text(self):
        self.assertEqual(found("lc", "{{lc:<nowiki>{{lc:X}}</nowiki>}}")["left"]["text"].count(
            "</nowiki>"), 1)


class Told(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.sets, cls.answers = run.case_sets(), lines(without.ANSWERED)
        cls.ids = without.told_nothing(cls.sets, cls.answers)

    def test_the_cases_whose_answer_does_not_hang_on_the_name(self):
        self.assertIn("expansions/parameters-13", self.ids)
        self.assertIn("expansions/random-20261227-424", self.ids)
        # MediaWiki has other answers there without `iferror`.
        self.assertNotIn("expansions/random-20261227-550", self.ids)

    def test_no_case_of_the_pipe_is_among_them(self):
        names = {case["name"] for some in self.sets.values() for case in some.cases
                 if case["id"] in self.ids}
        self.assertNotIn("!", names)

    def test_such_a_case_does_not_tell(self):
        cases = without.marked(self.sets["expansions"].cases, self.ids)
        by_id = {case["id"]: case for case in cases}
        self.assertFalse(expansion.is_telling(by_id["expansions/parameters-13"]))
        self.assertTrue(expansion.is_telling(by_id["expansions/random-20261227-550"]))

    def test_answers_to_other_cases_are_refused(self):
        with self.assertRaises(Refused):
            without.told_nothing(self.sets, self.answers[1:])
        with self.assertRaises(Refused):
            without.told_nothing(self.sets, [{**self.answers[0], "case": "0"}, *self.answers[1:]])


if __name__ == "__main__":
    unittest.main()
