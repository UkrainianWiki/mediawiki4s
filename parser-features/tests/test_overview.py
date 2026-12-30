"""Tests of overview.py on made-up rows, answers and parsers. No network."""

import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import overview  # noqa: E402
from common import Refused  # noqa: E402


def name(kind, name_, group="Tags", wikis=("ukwiki", "enwikisource")):
    return {"kind": kind, "name": name_, "group": group, "wikis": list(wikis)}


NAMES = [
    name("tag", "ref"), name("tag", "pages", wikis=["ukwikisource", "enwikisource"]),
    name("call", "#if", "Conditions"), name("call", "time", "Dates and times"),
    name("call", "calendar", "Dates and times", ["enwikivoyage"]),
    name("switch", "expectwithoutscans", "Switches", ["enwikisource"]),
    name("cases", "calls, arguments and frames", "Lua modules", []),
]
ALL = [
    ("Templates", "conditions", "call:#if", ""),
    ("Templates", "dates", "area:Dates and times", ""),
    ("Lua", "the language", "cases:calls, arguments and frames, tag:ref", "lua"),
    ("Families of wikis", "Wikisource", "only:Wikisources", ""),
    ("Families of wikis", "Wikivoyage", "only:Wikivoyage", ""),
]


class Rows(unittest.TestCase):
    def rows(self, lines, names=NAMES):
        with tempfile.TemporaryDirectory() as folder:
            path = pathlib.Path(folder) / "overview.tsv"
            path.write_text("\n".join(["group\trow\tnames\tprobes", *map("\t".join, lines)]) + "\n",
                            encoding="utf-8")
            return {row.name: row for row in overview.rows_of(path, names)}

    def refused(self, text, lines, names=NAMES):
        with self.assertRaisesRegex(Refused, text):
            self.rows(lines, names)

    def test_each_form_of_an_entry(self):
        rows = self.rows(ALL)
        self.assertEqual(rows["conditions"].names, {("call", "#if")})
        self.assertEqual(rows["the language"].names,
                         {("cases", "calls, arguments and frames"), ("tag", "ref")})
        self.assertEqual((rows["the language"].group, rows["the language"].probes),
                         ("Lua", "lua"))
        self.assertEqual(rows["Wikisource"].names,
                         {("tag", "pages"), ("switch", "expectwithoutscans")})

    def test_an_area_leaves_out_what_only_one_family_of_wikis_has(self):
        rows = self.rows(ALL)
        self.assertEqual(rows["dates"].names, {("call", "time")})
        self.assertEqual(rows["Wikivoyage"].names, {("call", "calendar")})

    def test_the_names_that_only_wikisources_have(self):
        rows = overview.rows()
        found = next(row for row in rows if row.name == "Wikisource")
        self.assertEqual({one for _, one in found.names},
                         {"pages", "pagelist", "pagequality", "expectwithoutscans"})

    def test_a_name_of_a_family_may_stand_in_another_group_too(self):
        rows = self.rows([*ALL, ("Tags", "scans", "tag:pages", "")])
        self.assertIn(("tag", "pages"), rows["scans"].names)

    def test_a_name_that_no_wiki_has(self):
        self.refused("nosuch", [*ALL, ("Tags", "a", "tag:nosuch", "")])

    def test_a_name_that_two_rows_take(self):
        self.refused("ref.*the language.*a", [*ALL, ("Tags", "a", "tag:ref", "")])

    def test_a_name_that_no_row_takes(self):
        self.refused("poem", ALL, [*NAMES, name("tag", "poem")])

    def test_an_unknown_kind_or_area(self):
        self.refused("word:a", [*ALL, ("Tags", "a", "word:a", "")])
        self.refused("Nowhere", [*ALL, ("Tags", "a", "area:Nowhere", "")])
        self.refused("Wikinews", [*ALL, ("Tags", "a", "only:Wikinews", "")])
        self.refused("ref", [*ALL, ("Tags", "a", "ref", "")])

    def test_a_row_that_is_there_twice(self):
        self.refused("dates", [*ALL, ("Templates", "dates", "", "x")])

    def test_a_line_with_another_number_of_cells(self):
        self.refused("a line", [*ALL, ("Tags", "a line")])


class OfNames(unittest.TestCase):
    def test_all_some_none(self):
        self.assertEqual(overview.of_names(["yes", "yes"]), "yes")
        self.assertEqual(overview.of_names(["yes", "no, says so"]), "partly")
        self.assertEqual(overview.of_names(["partly"]), "partly")
        self.assertEqual(overview.of_names(["partly", "no"]), "partly")
        self.assertEqual(overview.of_names(["no", "no, says so"]), "no")

    def test_what_was_not_measured_is_left_out(self):
        self.assertEqual(overview.of_names(["yes", "not measured"]), "yes")
        self.assertEqual(overview.of_names(["not measured"]), "unknown")
        self.assertEqual(overview.of_names([]), "unknown")

    def test_nothing_never_makes_a_yes(self):
        self.assertEqual(overview.of_names([overview.ONLY_NOTHING]), "unknown")
        self.assertEqual(overview.of_names([overview.ONLY_NOTHING, "no"]), "no")

    def test_a_state_that_nobody_knows(self):
        with self.assertRaises(Refused):
            overview.of_names(["perhaps"])


if __name__ == "__main__":
    unittest.main()
