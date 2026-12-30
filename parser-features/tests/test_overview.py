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


class Shows(unittest.TestCase):
    PAGE = '<table class="a"><tr><th>City</th></tr><tr><td>Kyiv <b>482</b></td></tr></table>'

    def shows(self, html, elements=("table tr td", "td b")):
        return overview.shows(self.PAGE, html, elements)

    def test_other_classes_spaces_and_elements_beside(self):
        self.assertTrue(self.shows(self.PAGE))
        self.assertTrue(self.shows(
            '<div id="x"><table><tbody>\n<tr><th> City</th></tr><tr><td>Kyiv\n<b>482</b></td></tr>'
            '</tbody></table></div>'))

    def test_an_element_that_is_missing(self):
        self.assertFalse(self.shows("<table><tr><th>City</th></tr></table><p>Kyiv <b>482</b></p>"))

    def test_an_element_in_another_place(self):
        self.assertFalse(self.shows("<table><tr><th>City</th></tr><tr><td>Kyiv</td></tr></table>"
                                    "<b>482</b>"))

    def test_a_word_that_is_missing_or_too_many(self):
        self.assertFalse(self.shows(self.PAGE.replace("Kyiv", "")))
        self.assertFalse(self.shows(self.PAGE + "<p>Error</p>"))

    def test_markup_that_is_left(self):
        self.assertFalse(self.shows(self.PAGE.replace("Kyiv", "[[Kyiv]]")))
        self.assertFalse(self.shows(self.PAGE.replace("<b>482</b>", "<b>'''482'''</b>")))

    def test_nothing(self):
        self.assertFalse(self.shows(""))
        self.assertFalse(self.shows("", ()))

    def test_html_that_ends_in_the_middle(self):
        self.assertFalse(self.shows(self.PAGE[:-30]))
        self.assertTrue(overview.shows("<p>a <b>b</b></p>", "<p>a <b>b</b", ["p b"]))

    def test_an_attribute_that_must_be_there(self):
        page = '<div dir="rtl"><a href="/a">a</a></div>'
        self.assertTrue(overview.shows(page, page, ["div[dir=rtl] a"]))
        self.assertFalse(overview.shows(page, "<div><a>a</a></div>", ["div[dir=rtl] a"]))


def row(name="a dump", names=(), probes="", group="Lua"):
    return overview.Row(group, name, frozenset(names), probes)


def parser(name="Other", names=None, probes=None, says=(), not_aim=()):
    return {"name": name, "names": names or {}, "probes": probes or {}, "says": list(says),
            "not_aim": list(not_aim)}


A, B, C = (("call", name) for name in "abc")
URL = "https://example.org/a"


class Cells(unittest.TestCase):
    """What a cell says and what it comes from."""

    def cell(self, one, other, judged=frozenset({A, B, C})):
        return overview.cell_of(one, other, judged)

    def test_the_order_run_not_its_aim_says_unknown(self):
        says = [{"row": "a dump", "answer": "yes", "url": URL}]
        aims = [{"rows": ["a dump"], "url": URL + "im"}]
        mine = row(names=[A])
        ran = self.cell(mine, parser(names={A: "no"}, says=says, not_aim=aims))
        self.assertEqual((ran["state"], ran["from"]), ("no", "run"))
        aim = self.cell(mine, parser(says=says, not_aim=aims))
        self.assertEqual((aim["state"], aim["from"], aim["url"]),
                         ("not its aim", "not_aim", URL + "im"))
        said = self.cell(mine, parser(says=says))
        self.assertEqual((said["state"], said["from"], said["url"]), ("says yes", "says", URL))
        self.assertEqual(self.cell(mine, parser()), {"state": "unknown"})

    def test_a_run_that_says_no_keeps_what_the_documentation_says_beside_it(self):
        found = self.cell(row(names=[A]), parser(
            names={A: "no, says so"}, says=[{"row": "a dump", "answer": "yes", "url": URL}]))
        self.assertEqual(found, {"state": "no", "from": "run", "says": "yes", "url": URL,
                                 "names": [["call", "a", "no, says so"]]})

    def test_says_no(self):
        found = self.cell(row(), parser(says=[{"row": "a dump", "answer": "no", "url": URL}]))
        self.assertEqual(found["state"], "says no")

    def test_probes(self):
        def state(*states):
            return self.cell(row(probes="tree"), parser(probes={
                f"probe/tree-{at}": one for at, one in enumerate(states)}))["state"]
        self.assertEqual(state("same", "same"), "yes")
        self.assertEqual(state("same", "other"), "partly")
        self.assertEqual(state("same", "failed"), "partly")
        self.assertEqual(state("failed", "slow"), "no")
        self.assertEqual(state("cannot"), "unknown")
        self.assertEqual(state(), "unknown")
        self.assertEqual(self.cell(row(probes="tree"), parser(
            probes={"probe/trees-1": "same"}))["state"], "unknown")
        self.assertEqual(self.cell(row(probes="tree-1"), parser(
            probes={"probe/tree-1": "same", "probe/tree-2": "other"}))["state"], "yes")

    def test_names_and_probes_decide_together(self):
        def state(name, probe):
            return self.cell(row(names=[A], probes="tree"), parser(
                names={A: name}, probes={"probe/tree-1": probe}))["state"]
        self.assertEqual(state("yes", "same"), "yes")
        self.assertEqual(state("no", "same"), "partly")
        self.assertEqual(state("only 0 or nothing", "same"), "yes")
        self.assertEqual(state("only 0 or nothing", "other"), "no")

    def test_a_few_of_the_names_do_not_speak_for_the_row(self):
        mine = row(names=[A, B, C])
        self.assertEqual(self.cell(mine, parser(names={A: "yes"}))["state"], "unknown")
        self.assertEqual(self.cell(mine, parser(names={A: "yes", B: "yes"}))["state"], "yes")
        # What MediaWiki was not asked either does not count.
        self.assertEqual(self.cell(mine, parser(names={A: "yes"}), {A, B})["state"], "yes")


class Said(unittest.TestCase):
    """What may be told of a documentation."""

    def refused(self, text, says=(), not_aim=()):
        with self.assertRaisesRegex(Refused, text):
            overview.made([row()], [parser(says=says, not_aim=not_aim)], set())

    def test_without_an_address(self):
        self.refused("address", [{"row": "a dump", "answer": "yes"}])
        self.refused("address", [{"row": "a dump", "answer": "yes", "url": "README"}])
        self.refused("address", not_aim=[{"rows": ["a dump"]}])

    def test_of_a_row_that_is_not_there(self):
        self.refused("no row", [{"row": "a dumb", "answer": "yes", "url": URL}])

    def test_twice(self):
        one = {"row": "a dump", "answer": "yes", "url": URL}
        self.refused("twice", [one, one])
        self.refused("twice", [one], [{"rows": ["a dump"], "url": URL}])

    def test_neither_yes_nor_no(self):
        self.refused("neither", [{"row": "a dump", "answer": "partly", "url": URL}])


class Section(unittest.TestCase):
    def section(self, rows, parsers):
        return overview.section(overview.made(rows, parsers, {A, B}), parsers,
                                lambda name, key: f"Expansion: {key[1]}, by {name}")

    def test_a_note_of_what_is_said_stands_below_its_table(self):
        say = {"state": "says yes", "from": "says", "url": "https://example.org/a",
               "note": "an example beside it"}
        ran = {"state": "yes", "from": "run", "probes": {"probe/a-1": "same"},
               "url": "https://example.org/a", "note": "overruled"}
        text = "\n".join(overview.section(
            [{"group": "G", "row": "a dump", "cells": {"A": say, "B": ran}}],
            [{"name": "A"}, {"name": "B"}], lambda *_: "G"))
        self.assertIn("- **A**, a dump: an example beside it.", text)
        self.assertNotIn("overruled", text)
        self.assertLess(text.index("| a dump |"), text.index("- **A**"))

    def test_a_group_opens_to_its_rows(self):
        rows = [row("the language", [A], "lua"), row("libraries", [B]), row("a dump", group="Data")]
        first, second = self.section(rows, [
            parser("Ours", {A: "yes", B: "partly"}, {"probe/lua-1": "same"}),
            parser("Other", says=[{"row": "libraries", "answer": "yes", "url": URL}])])
        self.assertIn("<summary><b>Lua</b>: Ours yes 1, partly 1; Other says yes 1, unknown 1"
                      "</summary>\n\n|  | Ours | Other |", first)
        self.assertIn("| the language | [yes](#the-probes) | unknown |", first)
        self.assertIn(f"| libraries | [partly](#expansion-b-by-ours) | [says yes]({URL}) |", first)
        self.assertTrue(first.startswith("<details>") and first.endswith("</details>"))
        self.assertIn("| a dump | unknown | unknown |", second)

    def test_a_cell_leads_to_what_makes_it_less_than_yes(self):
        rows = [row("the language", [A], "lua")]
        def link(name, probe):
            return self.section(rows, [parser("P", {A: name}, {"probe/lua-1": probe})])[0]
        self.assertIn("(#expansion-a-by-p)", link("no", "same"))
        self.assertIn("(#the-probes)", link("yes", "other"))

    def test_wiktionary_has_no_names(self):
        found, = self.section([row("Wiktionary", group="Families of wikis"), row("Commons", [A])],
                              [parser("P", {A: "yes"})])[:1]
        self.assertIn("| Wiktionary (no names of its own; waits for real pages) | – |", found)
        self.assertNotIn("unknown", found)

    def test_the_address_of_a_heading(self):
        self.assertEqual(overview.anchor("Expansion: Dates and times"),
                         "#expansion-dates-and-times")
        self.assertEqual(overview.anchor("Lua's libraries, a/b"), "#luas-libraries-ab")


if __name__ == "__main__":
    unittest.main()
