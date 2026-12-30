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
            path.write_text("\n".join(["group\trow\tnames\tprobes\tnote",
                                       *("\t".join([*line, ""] if len(line) == 4 else line)
                                         for line in lines)]) + "\n",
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

    def test_the_function_whose_cases_have_rows_of_their_own_is_in_none(self):
        lua = [row for row in overview.rows() if row.group == "Lua"]
        self.assertTrue(lua)
        self.assertNotIn(("call", "invoke"), {key for row in lua for key in row.names})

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
        # An empty page shows nothing, also where nothing is expected.
        self.assertFalse(overview.shows("<p></p>", "", ()))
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

    def test_the_words_inside_an_element(self):
        page = "<p>Kyiv <b>482</b> <i>x</i></p>"
        self.assertTrue(overview.shows(page, "<p>Kyiv <b><u>4</u>82</b> <b>x</b></p>", ["p b"]))
        self.assertFalse(overview.shows(page, "<p><b>Kyiv</b> 482 x</p>", ["p b"]))
        self.assertFalse(overview.shows(page, "<p>Kyiv 482 x<b></b></p>", ["p b"]))
        # Each one that the expected page has.
        self.assertFalse(overview.shows("<ul><li>a</li><li>a</li></ul>",
                                        "<ul><li>a</li></ul>a", ["ul li"]))

    def test_an_attribute_that_is_as_expected(self):
        page = '<p><a href="/wiki/%D0%90">a</a></p>'
        self.assertTrue(overview.shows(
            page, '<p><a title="a" href="https://wiki.example.org/wiki/А">a</a></p>', ["a[href]"]))
        for other in ("<p><a>a</a></p>", '<p><a href="">a</a></p>', '<p><a href="/b">a</a></p>'):
            self.assertFalse(overview.shows(page, other, ["a[href]"]), other)
        # A link to a page that is not there leads to the same page.
        self.assertTrue(overview.shows(page, '<p><a href="https://wiki.example.org/wiki/А'
                                       '?action=edit&amp;redlink=1">a</a></p>', ["a[href]"]))

    def test_an_attribute_that_is_not_empty(self):
        page = '<p>a <img src="/a.png"></p>'
        self.assertTrue(overview.shows(page, '<p>a <img src="/b.png"></p>', ["img[src=*]"]))
        for other in ("<p>a <img></p>", '<p>a <img src=""></p>'):
            self.assertFalse(overview.shows(page, other, ["img[src=*]"]), other)

    def test_a_form_of_a_step_that_nobody_knows(self):
        with self.assertRaisesRegex(Refused, "a.b"):
            overview.shows("<p>a</p>", "<p>a</p>", ["p a.b"])

    def test_elements_that_the_expected_page_lacks(self):
        self.assertFalse(overview.shows("<p>a</p>", "<p>a</p>", ["b"]))


def row(name="a dump", names=(), probes="", group="Lua", note=""):
    return overview.Row(group, name, frozenset(names), probes, note)


def parser(name="Other", names=None, probes=None, says=(), not_aim=(), remarks=()):
    return {"name": name, "names": names or {}, "probes": probes or {}, "says": list(says),
            "not_aim": list(not_aim), "remarks": list(remarks)}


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
        self.assertEqual(found, {"state": "no", "from": "run", "right": 0, "in_part": 0, "of": 1,
                                 "left": 0, "says": "yes", "url": URL, "names": [["call", "a", "no, says so"]]})

    def test_what_the_documentation_says_is_told_from_what_we_read_in_the_source(self):
        def state(answer, url):
            return self.cell(row(), parser(
                says=[{"row": "a dump", "answer": answer, "url": url}]))["state"]
        page = "https://github.com/a/b/blob/0a1b/README.md?plain=1#L3-L5"
        for answer in ("yes", "partly", "no"):
            self.assertEqual(state(answer, URL), f"says {answer}")
            self.assertEqual(state(answer, page), f"says {answer}")
            self.assertEqual(state(answer, "https://example.org/README.md"), f"says {answer}")
            for source in ("https://github.com/a/b/blob/0a1b/src/A.java#L3-L5",
                           "https://github.com/a/b/blob/0a1b/a.py", "../dumps/A.scala"):
                self.assertEqual(state(answer, source), f"{answer}, by its source")

    def test_how_many_names_and_probes_are_right(self):
        def counts(names, probes, judged=frozenset({A, B, C})):
            found = self.cell(row(names=[A, B, C], probes="tree"), parser(names=names, probes={
                f"probe/tree-{at}": one for at, one in enumerate(probes)}), judged)
            return [found["state"], *(found[key] for key in ("right", "in_part", "of", "left"))]
        self.assertEqual(counts({A: "yes", B: "partly", C: "no"}, ["same", "other"]),
                         ["partly", 2, 1, 5, 0])
        self.assertEqual(counts({A: "yes"}, ["same"]), ["yes", 2, 0, 2, 2])
        self.assertEqual(counts({A: "no, says so", B: "only 0 or nothing", C: "not measured"},
                                ["cannot", "adapter", "slow"]), ["no", 0, 0, 2, 4])
        # None right as a whole, but not nothing either.
        self.assertEqual(counts({A: "partly", B: "partly", C: "no"}, []), ["partly", 0, 2, 3, 0])

    def test_probes(self):
        def state(*states):
            return self.cell(row(probes="tree"), parser(probes={
                f"probe/tree-{at}": one for at, one in enumerate(states)}))["state"]
        self.assertEqual(state("same", "same"), "yes")
        self.assertEqual(state("same", "other"), "partly")
        self.assertEqual(state("same", "failed"), "partly")
        self.assertEqual(state("failed"), "no")
        self.assertEqual(state("slow"), "no")
        self.assertEqual(state("cannot"), "unknown")
        self.assertEqual(state("adapter"), "unknown")
        self.assertEqual(state("adapter", "same"), "yes")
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
        nothing = {A: "yes", B: "only 0 or nothing", C: "not measured"}
        self.assertEqual(self.cell(mine, parser(names=nothing))["state"], "unknown")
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

    def test_what_is_not_its_aim_may_be_a_row_of_another_table(self):
        aims = [{"rows": ["mw.wikibase", "a dump"], "url": URL}]
        found, = overview.made([row()], [parser(not_aim=aims)], set(), {"mw.wikibase"})
        self.assertEqual(found["cells"]["Other"]["state"], "not its aim")
        # One that no table has is a slip of the pen.
        with self.assertRaisesRegex(Refused, "mw.wikibase"):
            overview.made([row()], [parser(not_aim=aims)], set())

    def test_neither_yes_nor_no(self):
        self.refused("neither", [{"row": "a dump", "answer": "perhaps", "url": URL}])

    def test_a_remark_is_of_a_row_that_is_there(self):
        with self.assertRaisesRegex(Refused, "a dumb"):
            overview.made([row()], [parser(remarks=[{"rows": ["a dumb"], "note": "x"}])], set())


class Section(unittest.TestCase):
    def section(self, rows, parsers):
        return overview.section(overview.made(rows, parsers, {A, B}), parsers,
                                lambda name, key: f"Expansion: {key[1]}, by {name}")

    def test_a_note_of_what_is_said_stands_below_its_table(self):
        say = {"state": "says yes", "from": "says", "url": "https://example.org/a",
               "note": "an example beside it"}
        ran = {"state": "yes", "from": "run", "probes": {"probe/a-1": "same"}, "left": 0,
               "url": "https://example.org/a", "note": "overruled"}
        text = "\n".join(overview.section(
            [{"group": "G", "row": "a dump", "names": [], "probes": [], "note": "",
              "cells": {"A": say, "B": ran}}],
            [{"name": "A"}, {"name": "B"}], lambda *_: "G"))
        self.assertIn("- **A**, a dump: an example beside it.", text)
        self.assertNotIn("overruled", text)
        self.assertLess(text.index("| a dump ("), text.index("- **A**"))

    def test_a_group_opens_to_its_rows(self):
        rows = [row("the language", [A], "lua"), row("libraries", [B]), row("a dump", group="Data")]
        first, second = self.section(rows, [
            parser("Ours", {A: "yes", B: "partly"}, {"probe/lua-1": "same"}),
            parser("Other", says=[{"row": "libraries", "answer": "yes", "url": URL}])])
        self.assertIn("<summary><b>Lua</b></summary>\n\n|  | Ours | Other |", first)
        self.assertIn("| the language (only Ours was run) | [yes](#the-probes) | unknown |", first)
        self.assertIn("| libraries (only Ours was run) | "
                      f"[partly, 0 of 1 (1 in part)](#expansion-b-by-ours) | [says yes]({URL}) |",
                      first)
        self.assertTrue(first.startswith('<a name="group-lua"></a>\n\n<details>'))
        self.assertTrue(first.endswith("</details>"))
        self.assertIn("| a dump | unknown | unknown |", second)

    def test_a_cell_tells_how_many_are_right_and_how_many_were_not_measured(self):
        rows = [row("the language", [A, B, C], "lua")]
        def cell(names, *probes):
            found = overview.made(rows, [parser("P", names, {
                f"probe/lua-{at}": one for at, one in enumerate(probes)})], {A, B, C})
            return overview.words(found[0]["cells"]["P"])
        self.assertEqual(cell({A: "yes", B: "yes", C: "yes"}, "same"), "yes")
        self.assertEqual(cell({A: "yes", B: "yes"}, "same"), "yes (1 not measured)")
        self.assertEqual(cell({A: "yes", B: "yes", C: "no"}, "same"), "partly, 3 of 4")
        self.assertEqual(cell({A: "partly", B: "no"}, "other"),
                         "partly, 0 of 3 (1 in part, 1 not measured)")
        self.assertEqual(cell({A: "no"}, "other"), "no (2 not measured)")

    def test_a_row_tells_what_it_holds(self):
        names = [("tag", "ref"), ("call", "lc"), ("cases", "mw.title, all"), ("switch", "toc")]
        found, = overview.section(overview.made(
            [row("the language", names, "lua", note="of made-up pages"), row("a dump")],
            [parser("P", {}, {"probe/lua-2": "same", "probe/lua-10": "other",
                              "probe/other-1": "same"})], set()), [parser("P")], lambda *_: "G")
        self.assertIn("- **the language**: `lc`; mw.title, all; `<ref>`; `toc`; probes `lua-2`, "
                      "`lua-10`. Of made-up pages.", found)
        self.assertNotIn("**a dump**", found)
        self.assertLess(found.index("What each row holds"), found.index("- **the language**"))

    def test_names_of_two_kinds_always_stand_in_one_order(self):
        names = [(kind, name) for name in "abcdefgh" for kind in ("call", "tag")]
        found, = overview.made([row(names=names)], [parser()], set())
        self.assertEqual(found["names"], [list(key) for key in names])

    def test_a_remark_stands_once_for_its_rows_also_when_they_were_run(self):
        rows = [row("a", [A]), row("b", [B]), row("c", group="Data")]
        first, second = self.section(rows, [parser("P", {A: "no"}, remarks=[
            {"rows": ["a", "b"], "note": "it leaves marks"}])])
        self.assertEqual(first.count("- **P**, a, b: it leaves marks."), 1)
        self.assertNotIn("it leaves marks", second)

    def test_a_cell_leads_to_what_makes_it_less_than_yes(self):
        rows = [row("the language", [A], "lua")]
        def link(name, probe):
            return self.section(rows, [parser("P", {A: name}, {"probe/lua-1": probe})])[0]
        self.assertIn("(#expansion-a-by-p)", link("no", "same"))
        self.assertIn("(#the-probes)", link("yes", "other"))
        # Of two names the one that is not right, and none that tells nothing.
        found, = self.section([row("both", [A, B])], [parser("P", {A: "yes", B: "partly"})])
        self.assertIn("(#expansion-b-by-p)", found)
        found, = self.section([row("both", [A, B])], [parser("P", {A: "not measured", B: "yes"})])
        self.assertIn("(#expansion-b-by-p)", found)

    def test_wiktionary_has_no_names(self):
        found, = self.section([row("Wiktionary", group="Families of wikis"), row("Commons", [A])],
                              [parser("P", {A: "yes"})])[:1]
        self.assertIn("| Wiktionary (no names of its own) | not measured yet |", found)
        self.assertNotIn("unknown", found)

    def test_the_address_of_a_heading(self):
        self.assertEqual(overview.anchor("Expansion: Dates and times"),
                         "#expansion-dates-and-times")
        self.assertEqual(overview.anchor("Lua's libraries, a/b"), "#luas-libraries-ab")


class Languages(unittest.TestCase):
    def test_one_state_of_the_rows_of_a_name(self):
        def state(*states):
            return overview.of_languages(iter(states))
        self.assertEqual(state("yes", "not its aim"), "partly")
        self.assertEqual(state("not its aim"), "no")
        self.assertEqual(state("not measured"), "not measured")


def ran(right, of, in_part=0):
    state = "yes" if right == of else "partly" if right or in_part else "no"
    return {"state": state, "from": "run", "right": right, "of": of, "in_part": in_part}


def said(state):
    return {"state": state, "from": "says"}


UNKNOWN = {"state": "unknown"}


class Glance(unittest.TestCase):
    """The groups in one cell each."""

    def test_one_state_of_all_rows_is_that_state(self):
        for cell in (ran(2, 2), ran(0, 3), said("says yes"), said("no, by its source"), UNKNOWN,
                     {"state": "not its aim", "from": "not_aim"}):
            self.assertEqual(overview.in_short([cell] * 3), cell["state"])

    def test_names_and_probes_of_what_was_run_are_added_up(self):
        self.assertEqual(overview.in_short([ran(31, 33), ran(0, 7)]), "31 of 40")
        self.assertEqual(overview.in_short([ran(0, 33, 20), ran(1, 7, 2)]), "1 of 40 (22 in part)")
        self.assertEqual(overview.in_short([ran(2, 3)]), "2 of 3")

    def test_what_was_not_run_is_told_apart(self):
        self.assertEqual(overview.in_short(
            [ran(2, 2), ran(1, 1), said("says yes"), said("yes, by its source"), UNKNOWN]),
            "3 of 3; 2 said yes, 1 unknown")
        self.assertEqual(overview.in_short(
            [said("says no"), said("no, by its source"), said("says partly"),
             {"state": "not its aim", "from": "not_aim"}]),
            "1 said partly, 2 said no, 1 not its aim")

    def test_the_table_has_a_line_for_each_group(self):
        rows = [row("the language", [A]), row("libraries", [B]), row("Commons", [A], group="F"),
                row("Wiktionary", group="F"), row("a dump", group="Data")]
        parsers = [parser("Ours", {A: "yes", B: "partly"}), parser("Other", {A: "yes"}),
                   parser("Third")]
        self.assertEqual(overview.groups_table(overview.made(rows, parsers, {A, B}), parsers),
                         "\n".join([
            "|  | Ours | Other | Third |", "| --- | --- | --- | --- |",
            "| [Lua](#group-lua) | 1 of 2 (1 in part) | 1 of 1; 1 unknown | unknown |",
            "| [F](#group-f) | yes | yes | unknown |",
            "| [Data](#group-data) | unknown | unknown | unknown |"]))

    def test_a_group_of_which_only_ours_was_run_says_so(self):
        found = overview.groups_table(overview.made(
            [row("a", [A]), row("b", group="G")], [parser("Ours", {A: "yes"}), parser("Other")],
            {A}), [parser("Ours"), parser("Other")])
        self.assertIn("| [Lua](#group-lua) (only Ours was run) | yes | unknown |", found)
        self.assertIn("| [G](#group-g) | unknown | unknown |", found)


class Probes(unittest.TestCase):
    def test_the_words_of_each_state(self):
        case = {"id": "probe/a-1", "language": "uk", "as": "html", "elements": ["b"]}
        def words(state):
            found = {"probe/a-1": state} if state else {}
            return overview.probes_section([case], [{"name": "P", "probes": found}])[1] \
                .splitlines()[-1]
        for state, word in {"same": "yes", "other": "no", "failed": "no, failed",
                            "slow": "no, too slow", "cannot": "cannot be asked",
                            "adapter": "our adapter failed", None: "not asked"}.items():
            self.assertEqual(words(state), f"| `a-1` | uk | HTML with `b` | {word} |")


if __name__ == "__main__":
    unittest.main()
