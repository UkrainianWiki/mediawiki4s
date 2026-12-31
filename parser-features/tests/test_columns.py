import json
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
import columns  # noqa: E402
import official  # noqa: E402
from common import NO, NOT_MEASURED, ONLY_NOTHING, PARTLY, YES, Refused  # noqa: E402
from shown import DIFFERS, SAME, SAME_TEXT  # noqa: E402

NOTHING = {"for": {}, "says": [], "not_aim": [], "remarks": []}


def name(kind, text, parsoid=None, cases=0, state=NOT_MEASURED):
    return {"kind": kind, "name": text, "group": "Text", "cases": cases, "state": state,
            "parsoid": parsoid}


def expanded(text, *states, language="uk"):
    return {"group": "Text", "name": text, "language": language, "states": [
        {"state": "of all cases", "without_controls": state} for state in states]}


class MediaWiki(unittest.TestCase):
    PROBES = [{"id": "probe/a-1", "as": "html", "elements": ["p b"], "classic": "<p><b>а</b></p>",
               "parsoid": "<p>а</p>"},
              {"id": "probe/b-1", "as": "text", "expanded": "а", "classic": "<p>а</p>",
               "parsoid": "<section><p>а</p></section>"}]

    def test_the_classic_parser_has_what_it_judges(self):
        rows = [name("tag", "a", {"state": SAME}), name("call", "b", cases=3), name("tag", "c")]
        one = columns.classic(rows, {("cases", "#invoke: x")}, self.PROBES, NOTHING)
        self.assertEqual(one["names"], {("tag", "a"): YES, ("call", "b"): YES,
                                        ("cases", "#invoke: x"): YES})
        self.assertEqual(one["probes"], {"probe/a-1": "same", "probe/b-1": "same"})

    def test_parsoid_is_compared_by_what_a_reader_sees(self):
        rows = [name("tag", "a", {"state": SAME}), name("tag", "b", {"state": SAME_TEXT}),
                name("tag", "c", {"state": DIFFERS, "cases": 2, "differs": ["c-1"]}),
                name("tag", "e", {"state": DIFFERS, "cases": 1, "differs": ["e-1"]}),
                name("tag", "d")]
        one = columns.parsoid(rows, self.PROBES, NOTHING)
        self.assertEqual(one["names"], {("tag", "a"): YES, ("tag", "b"): YES, ("tag", "c"): PARTLY,
                                        ("tag", "e"): NO})
        self.assertEqual(one["probes"], {"probe/a-1": "other", "probe/b-1": "same"})


class Expanded(unittest.TestCase):
    def test_names_of_all_languages_together(self):
        rows = [expanded("lc", YES), expanded("lc", NO, language="en")]
        self.assertEqual(columns.of_expansion(rows, 0, {"lc"}), {("call", "lc"): PARTLY})

    def test_only_nothing_right_is_no_yes(self):
        rows = [expanded("a", ONLY_NOTHING), expanded("b", NO)]
        self.assertEqual(columns.of_expansion(rows, 0, {"a", "b"}),
                         {("call", "a"): NOT_MEASURED, ("call", "b"): NO})

    def test_rows_of_cases_have_their_own_kind(self):
        rows = [expanded("`mw.title`", YES)]
        self.assertEqual(columns.of_expansion(rows, 0, {"lc"}), {("cases", "mw.title"): YES})


class Ours(unittest.TestCase):
    def test_a_name_with_a_row_beside_the_others_is_judged_as_theirs(self):
        rows = [name("call", "lc", state=YES), name("tag", "ref", state=YES)]
        found = columns.own_names(rows, [expanded("lc", NO, PARTLY)], 1, {"lc"})
        self.assertEqual(found, {("call", "lc"): PARTLY, ("tag", "ref"): YES})

    def test_an_edit_is_right_when_it_is_as_expected(self):
        asked = [{"id": "probe/edit-2", "as": "edit", "expect": "а"},
                 {"id": "probe/edit-1", "as": "edit", "expect": "б"},
                 {"id": "probe/a-1", "as": "text"}]
        answers = [{"id": "probe/edit-2", "text": "а"},
                   {"id": "probe/edit-1", "text": "в"}, {"id": "probe/a-1", "text": "г"}]
        self.assertEqual(columns.of_library(asked, answers),
                         {"probe/edit-2": "same", "probe/edit-1": "other"})


class Others(unittest.TestCase):
    def test_mediawiki_s_parsers_are_first_and_the_others_as_they_are_given(self):
        def one(name_, cells):
            return {"name": name_, "cells": cells, **NOTHING}
        parsers = [one("mediawiki4s", {}), one("b", None), one("C", None),
                   one("A", {"probe/a-1": ("same", ""), "names/call-lc-1": ("other", "")})]
        found = columns.made([], [], parsers, [], [], [], set(), columns.HERE.parent / "docs")
        self.assertEqual([one["name"] for one in found],
                         ["Classic", "Parsoid", "mediawiki4s", "b", "C", "A"])
        self.assertEqual(found[5]["probes"], {"probe/a-1": "same"})

    def test_the_columns_stand_by_their_shares_of_the_official_tests(self):
        def one(name_, *shares):
            return {"name": name_, "suites": {str(at): share if isinstance(share, str)
                                              else official.Share(share, 100, 0, [])
                                              for at, share in enumerate(shares)}}
        # Without Lua, or without a result, a suite gives nothing: nobody gains by it.
        found = columns.by_tests([one("a", "no Lua", 90), one("B", 50, 50), one("c", 90, 90),
                                  one("d", "not measured", 90), one("E", "unknown", 100)])
        self.assertEqual([each["name"] for each in found], ["c", "B", "E", "a", "d"])

    def test_each_parser_has_its_own_answers(self):
        parsers = [{"name": name_, "cells": cells, **NOTHING} for name_, cells in (
            ("X", {"probe/a-1": ("same", "")}), ("mediawiki4s", {"probe/a-1": ("other", "")}),
            ("A", {"probe/a-1": ("slow", "")}))]
        edit = [{"id": "probe/edit-1", "as": "edit", "expect": "а"}]
        found = columns.made([name("call", "lc", cases=3), name("tag", "ref", state=YES)],
                             [expanded("lc", YES, PARTLY, NO)],
                             parsers, [], edit, [{"id": "probe/edit-1", "text": "а"}], set(),
                             columns.HERE.parent / "docs")
        key = ("call", "lc")
        self.assertEqual([(one["name"], one["names"].get(key), one["probes"]) for one in found[2:]],
                         [("X", YES, {"probe/a-1": "same"}),
                          ("mediawiki4s", PARTLY, {"probe/a-1": "other", "probe/edit-1": "same"}),
                          ("A", NO, {"probe/a-1": "slow"})])
        # Only its own answers to the tags were asked.
        self.assertEqual([one["names"].get(("tag", "ref")) for one in found[2:]], [None, YES, None])

    def test_the_trees_of_who_was_asked_and_of_the_judge(self):
        parsers = [{"name": name_, "cells": None, **NOTHING} for name_ in ("mediawiki4s", "A")]
        key = ("element", "calls")
        found = columns.made([], [], parsers, [], [], [], set(), columns.HERE.parent / "docs",
                             {"mediawiki4s": {key: PARTLY}, "of trees only": {key: NO}})
        self.assertEqual([one["names"].get(key) for one in found], [YES, None, PARTLY, None])

    def test_who_was_asked_for_trees_only_stands_behind_the_others(self):
        key = ("element", "calls")
        reader = {"name": "R", "version": "1", "url": "https://a.org", "purpose": "a reader",
                  "for": {"text": "https://a.org"}, "says": [], "not_aim": []}
        found = columns.made([], [], [{"name": "A", "cells": None, **NOTHING}], [], [], [], set(),
                             columns.HERE.parent / "docs", {"R": {key: PARTLY}}, [reader])
        self.assertEqual([one["name"] for one in found], ["Classic", "Parsoid", "A", "R"])
        self.assertEqual((found[3]["names"], found[3]["probes"], found[3]["for"]),
                         ({key: PARTLY}, {}, {"text": "https://a.org"}))

    def test_what_mediawiki_was_asked(self):
        rows = [name("tag", "a", {"state": SAME}), name("call", "b", cases=1), name("tag", "c")]
        self.assertEqual(columns.judged(rows, {("cases", "x")}),
                         {("tag", "a"), ("call", "b"), ("cases", "x")})


class Said(unittest.TestCase):
    def test_an_address_in_the_repository_leads_to_a_file_with_the_heading(self):
        with tempfile.TemporaryDirectory() as folder:
            docs = pathlib.Path(folder) / "docs"
            docs.mkdir()
            (docs.parent / "a.md").write_text("# A\n\n## A live wiki (`B`)\n", encoding="utf-8")
            columns.check_own([{"url": "../a.md#a-live-wiki-b"}, {"url": "../a.md"}], docs)
            (docs / "c.md").write_text("", encoding="utf-8")
            for url in ("c.md", "../b.md", "../a.md#c", "/a.md", "https://example.org/a"):
                with self.assertRaisesRegex(Refused, "mediawiki4s"):
                    columns.check_own([{"url": url}], docs)


if __name__ == "__main__":
    unittest.main()
