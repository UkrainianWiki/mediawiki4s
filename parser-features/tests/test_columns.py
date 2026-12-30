import json
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
import columns  # noqa: E402
from common import NO, NOT_MEASURED, PARTLY, YES, Refused  # noqa: E402
from shown import DIFFERS, SAME, SAME_TEXT  # noqa: E402

NOTHING = {"says": [], "not_aim": []}


def name(kind, text, parsoid=None, cases=0, state=NOT_MEASURED):
    return {"kind": kind, "name": text, "group": "Text", "cases": cases, "state": state,
            "parsoid": parsoid}


def expanded(text, *states, language="uk"):
    return {"group": "Text", "name": text, "language": language, "states": [
        {"state": state, "same": same, "telling": telling} for state, same, telling in states]}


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
                name("tag", "c", {"state": DIFFERS}), name("tag", "d")]
        one = columns.parsoid(rows, self.PROBES, NOTHING)
        self.assertEqual(one["names"], {("tag", "a"): YES, ("tag", "b"): YES, ("tag", "c"): PARTLY})
        self.assertEqual(one["probes"], {"probe/a-1": "other", "probe/b-1": "same"})


class Expanded(unittest.TestCase):
    def test_names_of_all_languages_together(self):
        rows = [expanded("lc", (YES, 4, 4)), expanded("lc", (NO, 0, 0), language="en")]
        self.assertEqual(columns.of_expansion(rows, 0, {"lc"}), {("call", "lc"): PARTLY})

    def test_only_nothing_right_is_no_yes(self):
        rows = [expanded("a", (YES, 4, 0)), expanded("b", (PARTLY, 2, 0))]
        self.assertEqual(columns.of_expansion(rows, 0, {"a", "b"}),
                         {("call", "a"): NOT_MEASURED, ("call", "b"): NO})

    def test_rows_of_cases_have_their_own_kind(self):
        rows = [expanded("`mw.title`", (YES, 4, 4))]
        self.assertEqual(columns.of_expansion(rows, 0, {"lc"}), {("cases", "mw.title"): YES})


class Ours(unittest.TestCase):
    def test_a_name_with_a_row_beside_the_others_is_judged_as_theirs(self):
        rows = [name("call", "lc", state=YES), name("tag", "ref", state=YES),
                name("call", "invoke", state=YES)]
        found = columns.ours_names(rows, [expanded("lc", (PARTLY, 2, 2))], {"lc"})
        self.assertEqual(found, {("call", "lc"): PARTLY, ("tag", "ref"): YES})

    def test_a_tree_and_an_edit_are_right_when_they_are_as_expected(self):
        asked = [{"id": "probe/tree-1", "as": "tree", "expect": [{"name": "А"}]},
                 {"id": "probe/edit-1", "as": "edit", "expect": "б"},
                 {"id": "probe/a-1", "as": "text"}]
        answers = [{"id": "probe/tree-1", "tree": [{"name": "А"}]},
                   {"id": "probe/edit-1", "text": "в"}, {"id": "probe/a-1", "text": "г"}]
        self.assertEqual(columns.of_library(asked, answers),
                         {"probe/tree-1": "same", "probe/edit-1": "other"})


class Said(unittest.TestCase):
    def test_an_address_in_the_repository_leads_to_a_file_with_the_heading(self):
        with tempfile.TemporaryDirectory() as folder:
            docs = pathlib.Path(folder) / "docs"
            docs.mkdir()
            (docs.parent / "a.md").write_text("# A\n\n## A live wiki (`B`)\n", encoding="utf-8")
            columns.check_ours([{"url": "../a.md#a-live-wiki-b"}, {"url": "../a.md"}], docs)
            for url in ("../b.md", "../a.md#c", "/a.md", "https://example.org/a"):
                with self.assertRaisesRegex(Refused, "Ours"):
                    columns.check_ours([{"url": url}], docs)


if __name__ == "__main__":
    unittest.main()
