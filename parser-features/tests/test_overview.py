"""Tests of overview.py on made-up rows, answers and parsers. No network."""

import pathlib
import sys
import tempfile
import unittest
import xml.etree.ElementTree
from fractions import Fraction

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import official  # noqa: E402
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
    ("Templates", "conditions", "page", "call:#if", ""),
    ("Templates", "dates", "page", "area:Dates and times", ""),
    ("Lua", "the language", "page", "cases:calls, arguments and frames, tag:ref", "lua"),
    ("Families of wikis", "Wikisource", "page", "only:Wikisources", ""),
    ("Families of wikis", "Wikivoyage", "page", "only:Wikivoyage", ""),
]


class Rows(unittest.TestCase):
    def rows(self, lines, names=NAMES):
        with tempfile.TemporaryDirectory() as folder:
            path = pathlib.Path(folder) / "overview.tsv"
            path.write_text("\n".join(["group\trow\ttable\tnames\tprobes\tsuite\tnote",
                                       *("\t".join([*line, "", ""] if len(line) == 5 else line)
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
        rows = self.rows([*ALL, ("Tags", "scans", "page", "tag:pages", "")])
        self.assertIn(("tag", "pages"), rows["scans"].names)

    def test_a_name_that_no_wiki_has(self):
        self.refused("nosuch", [*ALL, ("Tags", "a", "page", "tag:nosuch", "")])

    def test_a_name_that_two_rows_take(self):
        self.refused("ref.*the language.*a", [*ALL, ("Tags", "a", "page", "tag:ref", "")])

    def test_a_name_that_no_row_takes(self):
        self.refused("poem", ALL, [*NAMES, name("tag", "poem")])

    def test_an_unknown_kind_or_area(self):
        self.refused("word:a", [*ALL, ("Tags", "a", "page", "word:a", "")])
        self.refused("Nowhere", [*ALL, ("Tags", "a", "page", "area:Nowhere", "")])
        self.refused("Wikinews", [*ALL, ("Tags", "a", "page", "only:Wikinews", "")])
        self.refused("ref", [*ALL, ("Tags", "a", "page", "ref", "")])

    def test_a_row_that_is_there_twice(self):
        self.refused("dates", [*ALL, ("Templates", "dates", "page", "", "x")])

    def test_a_line_with_another_number_of_cells(self):
        self.refused("a line", [*ALL, ("Tags", "a line", "page")])


    def test_the_tables_of_a_row(self):
        rows = self.rows([*ALL, ("Output", "tree", "text", "", "x"), ("Output", "a", "both", "", "y")])
        self.assertEqual([rows[name].tables for name in ("dates", "tree", "a")],
                         [("page",), ("text",), ("page", "text")])

    def test_a_row_in_neither_table(self):
        self.refused("tree is in no table: nothing", [*ALL, ("Output", "tree", "", "", "x")])
        self.refused("tree is in no table: html", [*ALL, ("Output", "tree", "html", "", "x")])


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
        # The two elements of bold letters are one for a reader, and those of italics.
        self.assertTrue(overview.shows("<p><b>a</b> <i>b</i></p>",
                                       "<strong>a</strong> <em>b</em>", ["b", "i"]))
        self.assertFalse(overview.shows("<p><b>a</b></p>", "<em>a</em>", ["b"]))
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


def row(name="a dump", names=(), probes="", group="Lua", note="", tables=("page",)):
    return overview.Row(group, name, tables, frozenset(names), probes, "", note)


def parser(name="Other", names=None, probes=None, says=(), remarks=(), kinds=("page",)):
    return {"name": name, "kinds": set(kinds), "url": "https://example.org/a",
            "purpose": f"what {name} is for", "language": f"{name}-tongue",
            "changed": "2026-07-01",
            "names": names or {}, "probes": probes or {}, "says": list(says),
            "remarks": list(remarks)}


def kinds_in(parsers):
    """The tables that a test puts its parsers in; `Kinds` tests how the rows do it."""
    return {one["name"]: one["kinds"] for one in parsers}


A, B, C = (("call", name) for name in "abc")
URL = "https://example.org/a"


class Cells(unittest.TestCase):
    """What a cell says and what it comes from."""

    def cell(self, one, other, judged=frozenset({A, B, C})):
        return overview.cell_of(one, other, judged)

    def test_a_row_of_any_run_is_there_for_who_gave_one_right_answer(self):
        mine = row(name="without a network", probes=overview.ANY)
        for one, behind in (
                (parser(probes={"probe/a-1": "other", "probe/html-3": "same"}),
                 {"probes": {"probe/html-3": "same"}}),
                (parser(names={A: "no", B: "partly"}), {"names": [[*B, "partly"]]})):
            cell = self.cell(mine, one)
            self.assertEqual((cell["state"], cell["from"], cell["right"], cell["of"]),
                             ("yes", "run", 1, 1))
            self.assertEqual({key: cell[key] for key in behind}, behind)
            self.assertEqual(overview.words(cell), "yes")

    def test_a_row_of_any_run_goes_by_the_documentation_without_a_right_answer(self):
        mine = row(probes=overview.ANY)
        says = [{"row": "a dump", "answer": "yes", "url": URL}]
        wrong = {"probes": {"probe/a-1": "other"}, "names": {A: "only 0 or nothing", B: "no"}}
        self.assertEqual(self.cell(mine, parser(**wrong, says=says))["from"], "says")
        self.assertEqual(self.cell(mine, parser(**wrong))["state"], "unknown")

    def test_the_order_run_says_unknown(self):
        says = [{"row": "a dump", "answer": "yes", "url": URL}]
        mine = row(names=[A])
        ran = self.cell(mine, parser(names={A: "no"}, says=says))
        self.assertEqual((ran["state"], ran["from"]), ("no", "run"))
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
                           "https://github.com/a/b/blob/0a1b/a.py", "../dumps/A.scala",
                           "https://github.com/a/b/blob/0a1b/pyproject.toml#L3"):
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


class Counted(unittest.TestCase):
    """The counts in the place of the half."""
    SUITE = "parserfunctions/a/1-9"

    def said(self, answer="partly", **more):
        return {**parser(says=[{"row": "a", "answer": answer, "url": URL}]),
                "by_page": True, **more}

    def test_a_run_keeps_the_count_of_each_name_that_is_right_in_part(self):
        one = {**parser(names={A: "yes", B: "partly", C: "partly"}),
               "cases": {A: (3, 3), B: (1, 4)}}
        cell = overview.cell_of(row(names=[A, B, C]), one, {A, B, C})
        self.assertEqual(cell["counts"], [[*B, 1, 4]])
        self.assertEqual(overview.share_of(cell), Fraction(1 + Fraction(1, 4) + overview.HALF, 3))

    def test_official_tests_beside_what_is_said_to_be_in_part_need_their_count(self):
        mine = row("a")._replace(suite=self.SUITE)
        with self.assertRaisesRegex(Refused, "Other: a is \"partly\".*--words all"):
            overview.cell_of(mine, self.said(), set())
        one = self.said(words={"tests": {self.SUITE: official.Share(5, 9, 0, [])}, "names": {},
                               "cases": {}})
        self.assertEqual(overview.cell_of(mine, one, set())["count"],
                         {"by": "words", "tests": {"passed": 5, "of": 9}})
        self.assertNotIn("count", overview.cell_of(mine, self.said("no"), set()))

    def test_a_yes_beside_official_tests_or_functions_needs_its_count_too(self):
        mine = row("a")._replace(suite=self.SUITE)
        with self.assertRaisesRegex(Refused, "Other: a is \"yes\".*--words all"):
            overview.cell_of(mine, self.said("yes"), set())
        with self.assertRaisesRegex(Refused, "is \"yes\""):
            overview.cell_of(row("a", names=[A]), self.said("yes"), {A}, {A})
        one = self.said("yes", words={"tests": {self.SUITE: official.Share(5, 9, 0, [])}})
        self.assertEqual(overview.share_of(overview.cell_of(mine, one, set())), Fraction(5, 9))

    def test_a_share_that_nobody_knows_is_refused(self):
        mine = row("a")._replace(suite=self.SUITE)
        for share_ in ("unknown", "not measured"):
            one = self.said(words={"tests": {self.SUITE: share_}, "names": {}, "cases": {}})
            with self.assertRaisesRegex(Refused, f"Other: a is \"partly\".*{share_}"):
                overview.cell_of(mine, one, set())

    def test_functions_and_variables_said_to_be_in_part_need_their_count(self):
        mine = row("a", names=[A, B, C])
        with self.assertRaisesRegex(Refused, "--words all"):
            overview.cell_of(mine, self.said(), {A, B, C}, {A, B, C})
        # So has who gives its expanded text, or trees alone: a half is for nobody here.
        with self.assertRaisesRegex(Refused, "Other: a is \"partly\""):
            overview.cell_of(mine, self.said(by_page=False), {A, B, C}, {A, B, C})
        # Functions of which no parser is asked a case cannot be counted.
        self.assertNotIn("count", overview.cell_of(mine, self.said(), {A, B, C}, {A}))
        one = self.said(words={"tests": {}, "names": {A: "yes", B: "partly", C: "no"},
                               "cases": {B: (1, 4)}})
        count = overview.cell_of(mine, one, {A, B, C}, {A, B, C})["count"]
        self.assertEqual(overview.share_of({"state": "says partly", "from": "says",
                                            "count": count}), Fraction(5, 12))

    def test_tags_and_probes_have_no_count_and_keep_the_half(self):
        # A function among them does not speak for the row.
        names = {("tag", "math"), A}
        cell = overview.cell_of(row("a", names=names, probes="math"), self.said(), names, {A})
        self.assertNotIn("count", cell)
        self.assertEqual(overview.share_of(cell), overview.HALF)


class Halves(unittest.TestCase):
    def test_the_page_tells_for_whom_a_half_is_left(self):
        rows = [row("a", names=[A, B]), row("b", names=[("tag", "math")])]
        some = [{**parser("Counted", {A: "partly", B: "no"}), "cases": {A: (1, 3)}},
                parser("Half", {A: "partly", B: "no"},
                       says=[{"row": "b", "answer": "partly", "url": URL}]),
                parser("Yes", says=[{"row": "b", "answer": "yes", "url": URL}]),
                {**parser("Tests", says=[{"row": "c", "answer": "partly", "url": URL}]),
                 "words": {"tests": {"parserfunctions/a/1": official.Share(1, 4, 0, [])}}}]
        rows.append(row("c")._replace(suite="parserfunctions/a/1"))
        *_, told = overview.halves(overview.made(rows, some, {A, B}), some, kinds_in(some))
        self.assertEqual(told, "A half is left only where nobody counted: Half (a, b).")
        self.assertNotIn("A half is left", "".join(overview.halves(
            overview.made(rows, some[:1], {A, B}), some[:1], kinds_in(some))))

    def test_the_page_tells_what_counted_by_its_share_before(self):
        text = "\n".join(overview.halves([], [], {}))
        self.assertIn("The official tests of a parser that gives an expanded text always counted "
                      "so.", text)
        self.assertNotIn("each of these counted a half", text)

    def test_the_page_names_each_change_of_three_points(self):
        rows = [row("a", names=[A, B]), row("c", names=[C], group="Output")]
        some = [{**parser("Less", {A: "partly", B: "partly"}), "cases": {A: (1, 10), B: (1, 2)}},
                {**parser("More", {A: "yes", B: "partly"}), "cases": {B: (9, 10)}},
                {**parser("Same", {A: "partly", B: "no"}), "cases": {A: (51, 100)}}]
        found = overview.made(rows, some, {A, B, C})
        text = "\n".join(overview.halves(found, some, kinds_in(some)))
        self.assertIn("- **Gained**: More (Lua 75 to 95 %).", text)
        self.assertIn("- **Lost**: Less (Lua 50 to 30 %).", text)
        self.assertIn("- **Another word**: Less (Lua, few in the place of some).", text)
        self.assertNotIn("Same", text)

    def test_what_is_said_to_be_right_counted_whole_before(self):
        rows = [row("c")._replace(suite="parserfunctions/a/1")]
        some = [{**parser(name, says=[{"row": "c", "answer": answer, "url": URL}]),
                 "words": {"tests": {"parserfunctions/a/1": official.Share(5, 9, 0, [])}}}
                for name, answer in (("Whole", "yes"), ("Part", "partly"))]
        text = "\n".join(overview.halves(overview.made(rows, some, set()), some, kinds_in(some)))
        self.assertIn("- **Gained**: Part (Lua 50 to 56 %).", text)
        self.assertIn("- **Lost**: Whole (Lua 100 to 56 %).", text)


class Doubtful(unittest.TestCase):
    """Names that are right only by answers that a parser without them may give."""

    def told(self, *some):
        rows = [row("a", names=[A, B], group="Templates"),
                row("HTML", names=[C], group="Output")]

        def of(parsers):
            return overview.made(rows, parsers, {A, B, C}, {A, B, C})
        found = of(some)
        return "".join(overview.doubtful(found, of(list(map(overview.without_not_firm, some))),
                                         some, kinds_in(some)))

    def test_what_they_add_is_told_of_each_that_has_some(self):
        some = {**parser("Some", {A: "partly", B: "partly", C: "yes"}),
                "cases": {A: (1, 5), B: (4, 5)}, "not_firm": {A}}
        firm = {**parser("Firm", {A: "partly", B: "partly", C: "yes"}), "not_firm": set()}
        text = self.told(some, firm)
        self.assertIn("without: Some (1 name, 50 to 40 %). No parser would leave", text)
        self.assertNotIn("Firm", text)
        self.assertEqual(self.told(firm), "")

    def test_who_would_leave_the_first_table_is_named(self):
        text = self.told({**parser("Some", {A: "partly", B: "partly", C: "yes"}),
                          "cases": {A: (3, 5), B: (2, 5)}, "not_firm": {A}})
        self.assertIn("Without them the first table would not have Some.", text)

    def test_a_parser_that_is_judged_by_words_too(self):
        words = {"names": {A: "partly", B: "yes"}, "cases": {A: (1, 5)}, "not_firm": {A},
                 "tests": {}}
        text = self.told({**parser("Words", {C: "yes"},
                                   says=[{"row": "a", "answer": "partly", "url": URL}]),
                          "words": words})
        self.assertIn("Words (1 name, 60 to 50 %)", text)


class Said(unittest.TestCase):
    """What may be told of a documentation."""

    def refused(self, text, says=()):
        with self.assertRaisesRegex(Refused, text):
            overview.made([row()], [parser(says=says)], set())

    def test_without_an_address(self):
        self.refused("address", [{"row": "a dump", "answer": "yes"}])
        self.refused("address", [{"row": "a dump", "answer": "yes", "url": "README"}])

    def test_of_a_row_that_is_not_there(self):
        self.refused("no row", [{"row": "a dumb", "answer": "yes", "url": URL}])

    def test_twice(self):
        one = {"row": "a dump", "answer": "yes", "url": URL}
        self.refused("twice", [one, one])

    def test_neither_yes_nor_no(self):
        self.refused("neither", [{"row": "a dump", "answer": "perhaps", "url": URL}])

    def test_a_remark_is_of_a_row_that_is_there(self):
        with self.assertRaisesRegex(Refused, "a dumb"):
            overview.made([row()], [parser(remarks=[{"rows": ["a dumb"], "note": "x"}])], set())


class Section(unittest.TestCase):
    def section(self, rows, parsers):
        found = overview.made(rows, parsers, {A, B})
        return overview.section(found, overview.tables(found, parsers, kinds_in(parsers)),
                                lambda name, key: f"Expansion: {key[1]}, by {name}")

    def test_a_note_of_what_is_said_stands_below_its_table(self):
        say = {"state": "says yes", "from": "says", "url": "https://example.org/a",
               "note": "an example beside it"}
        ran = {"state": "yes", "from": "run", "probes": {"probe/a-1": "same"}, "left": 0,
               "url": "https://example.org/a", "note": "overruled"}
        text = "\n".join(overview.section(
            [{"group": "G", "row": "a dump", "names": [], "probes": [], "note": "",
              "cells": {"A": say, "B": ran}}],
            [overview.Table("page", [{"group": "G"}], [], ["A", "B"])], lambda *_: "G"))
        self.assertIn("- **A**, a dump: an example beside it.", text)
        self.assertNotIn("overruled", text)
        self.assertLess(text.index("| Parser | a dump |"), text.index("- **A**"))

    def test_a_group_opens_to_its_rows(self):
        rows = [row("the language", [A], "lua"), row("libraries", [B]), row("a dump", group="Data")]
        first, second = self.section(rows, [
            parser("mediawiki4s", {A: "yes", B: "partly"}, {"probe/lua-1": "same"}),
            parser("Other", says=[{"row": "libraries", "answer": "yes", "url": URL}])])
        self.assertIn("<summary><b>Lua</b></summary>\n\n| Parser | the language | libraries |", first)
        self.assertIn("| mediawiki4s | [yes](#the-probes) | "
                      "[partly, 0 of 1 (1 in part)](#expansion-b-by-mediawiki4s) |", first)
        self.assertIn(f"| Other | unknown | [says yes]({URL}) |", first)
        self.assertIn("- **Only mediawiki4s was run** for: the language; libraries.", first)
        self.assertTrue(first.startswith('<a name="group-lua"></a>\n\n<details>'))
        self.assertTrue(first.endswith("</details>"))
        self.assertIn("| Parser | a dump |\n| --- | --- |\n| mediawiki4s | unknown |\n"
                      "| Other | unknown |", second)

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
        found, = self.section(
            [row("the language", names, "lua", note="of made-up pages"), row("a dump")],
            [parser("P", {}, {"probe/lua-2": "same", "probe/lua-10": "other",
                              "probe/other-1": "same"})])
        self.assertIn("- **the language**: `lc`; mw.title, all; `<ref>`; `toc`; probes `lua-2`, "
                      "`lua-10`. Of made-up pages.", found)
        self.assertNotIn("**a dump**", found)
        self.assertLess(found.index("What each feature holds"), found.index("- **the language**"))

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
        self.assertIn("| Parser | Wiktionary |\n| --- | --- |\n| P | not measured yet |", found)
        self.assertIn("- **Wiktionary** has no names of its own.", found)
        self.assertNotIn("unknown", found)

    def test_the_address_of_a_heading(self):
        self.assertEqual(overview.anchor("Expansion: Dates and times"),
                         "#expansion-dates-and-times")
        self.assertEqual(overview.anchor("Lua's libraries, a/b"), "#luas-libraries-ab")


class Languages(unittest.TestCase):
    def test_one_state_of_the_rows_of_a_name(self):
        def state(*states):
            return overview.of_languages(iter(states))
        self.assertEqual(state("yes", "no"), "partly")
        self.assertEqual(state("no"), "no")
        self.assertEqual(state("not measured"), "not measured")


def ran(right, of, in_part=0, counts=()):
    state = "yes" if right == of else "partly" if right or in_part else "no"
    return {"state": state, "from": "run", "right": right, "of": of, "in_part": in_part,
            "counts": [["call", name_, *some] for name_, *some in counts]}


def said(state):
    return {"state": state, "from": "says"}


UNKNOWN = {"state": "unknown"}


class Glance(unittest.TestCase):
    """The groups in one word each."""

    def word(self, *cells):
        found = overview.in_short(cells)
        return found["word"] + (" *" if found["said"] else "") + (" ?" if found["unknown"] else "")

    def test_all_needs_a_run_where_others_were_run(self):
        def words(cells, run):
            return overview.in_short(cells, run)["word"]
        says = said("says yes")
        self.assertEqual(words([ran(2, 2), says], [True, True]), "most")
        self.assertEqual(words([ran(2, 2), says], [True, False]), "all")
        self.assertEqual(words([ran(2, 2), {"state": "tests 100 %", "from": "tests", "tests": {
            "passed": 9, "of": 9}}], [True, True]), "all")
        self.assertEqual(words([ran(1, 2), says, UNKNOWN], [True] * 3), "some")

    def test_the_word_of_a_column_goes_by_what_the_others_were_run_for(self):
        found = overview.made([row("a", [A])], [
            parser("P", {A: "yes"}),
            parser("Q", says=[{"row": "a", "answer": "yes", "url": "https://a.org"}])], {A})
        shown = overview.glance(found, [parser("P"), parser("Q")])[0]["cells"]
        self.assertEqual((shown["P"]["word"], shown["Q"]["word"]), ("all", "most"))

    def test_the_share_of_a_row(self):
        for one, share in ((ran(2, 2), 1), (ran(0, 3), 0), (ran(1, 4), 0.25),
                           (ran(1, 4, in_part=2), 0.5), (said("says yes"), 1),
                           (said("yes, by its source"), 1), (said("says partly"), 0.5),
                           (said("partly, by its source"), 0.5), (said("says no"), 0),
                           (said("no, by its source"), 0), (UNKNOWN, 0)):
            self.assertEqual(overview.share_of(one), share, one)

    def test_a_name_that_is_right_in_part_gives_its_share_of_cases(self):
        one = ran(1, 4, in_part=2, counts=[("a", 1, 10), ("b", 9, 10)])
        self.assertEqual(overview.share_of(one), Fraction(2, 4))
        one = ran(0, 2, in_part=2, counts=[("a", 1, 10), ("b", 2, 10)])
        self.assertEqual(overview.share_of(one), Fraction(3, 20))
        # The half is left for the name without a count.
        one = ran(0, 2, in_part=2, counts=[("a", 1, 10)])
        self.assertEqual(overview.share_of(one), Fraction(3, 10))

    def test_what_is_said_to_be_in_part_gives_its_share_where_there_is_a_count(self):
        tests = {**said("says partly"), "count": {"by": "words", "tests": {"passed": 5, "of": 18}}}
        self.assertEqual(overview.share_of(tests), Fraction(5, 18))
        names = {**said("partly, by its source"), "count": {
            "by": "words", "right": 1, "in_part": 1, "of": 4, "counts": [["call", "a", 1, 5]]}}
        self.assertEqual(overview.share_of(names), Fraction(3, 10))
        self.assertEqual(overview.words(tests), "says partly, 5 of 18 tests by its words")
        self.assertEqual(overview.words(names),
                         "partly, by its source, 1 of 4 (1 in part) by its words")

    def test_the_word_goes_by_the_mean_of_the_rows(self):
        self.assertEqual(self.word(ran(3, 3), ran(9, 9)), "all")
        self.assertEqual(self.word(ran(98, 99), ran(1, 1)), "most")
        self.assertEqual(self.word(ran(2, 3)), "most")
        self.assertEqual(self.word(ran(65, 99)), "some")
        self.assertEqual(self.word(ran(1, 3)), "some")
        self.assertEqual(self.word(ran(32, 99)), "few")
        self.assertEqual(self.word(ran(0, 9), ran(0, 1)), "none")
        # Thirds are compared exactly.
        self.assertEqual(self.word(ran(1, 1), ran(1, 1), ran(0, 1)), "most")
        # Each row counts the same, whatever it holds.
        self.assertEqual(self.word(ran(0, 99), ran(1, 1)), "some")

    def test_what_is_right_in_part_is_not_like_nothing(self):
        self.assertEqual(self.word(ran(0, 10, in_part=7)), "some")
        self.assertEqual(self.word(ran(0, 99, in_part=1)), "few")

    def test_nobody_gains_by_what_is_unknown(self):
        self.assertEqual(self.word(ran(1, 1), UNKNOWN), "some ?")
        self.assertEqual(self.word(ran(0, 1), UNKNOWN), "none ?")
        self.assertEqual(self.word(UNKNOWN, UNKNOWN), "unknown")

    def test_what_a_parser_does_not_do_counts_as_nothing(self):
        self.assertEqual(self.word(ran(1, 1), said("says no")), "some *")
        self.assertEqual(self.word(ran(1, 1), said("no, by its source")), "some *")

    def test_what_nobody_ran_is_marked(self):
        self.assertEqual(self.word(ran(1, 1), said("says yes")), "all *")
        self.assertEqual(self.word(said("says no"), UNKNOWN), "none * ?")

    def test_the_table_has_a_line_for_each_parser(self):
        rows = [row("the language", [A]), row("libraries", [B]), row("Commons", [A], group="F"),
                row("Wiktionary", group="F"), row("a dump", group="Data")]
        parsers = [parser("P", {A: "yes", B: "partly"}), parser("Other", {A: "yes"}),
                   parser("Third", says=[{"row": "a dump", "answer": "yes", "url": URL},
                                         {"row": "libraries", "answer": "partly", "url": URL}])]
        parsers[2]["by_page"] = True
        parsers[2]["words"] = {"tests": {}, "names": {B: "partly"}, "cases": {B: (1, 2)}}

        def picture(word):
            return f"![{word}](parser-features/{word}.svg)"

        def wide(name):
            space = "&nbsp;" * (5 - len(name))
            return f"{space}{name}{space}"
        first, _ = overview.tables(overview.made(rows, parsers, {A, B}), parsers,
                                   kinds_in(parsers), {"P", "Other", "Third"})
        self.assertEqual(overview.groups_table(first, parsers), "\n".join([
            f"| Parser | [{wide('Lua')}](#group-lua) | [{wide('F')}](#group-f) | "
            f"[{wide('Data')}](#group-data) |", "| --- | --- | --- | --- |",
            f"| [P]({URL})<br>P-tongue, 2026&#8209;07 | {picture('most')} | {picture('all')} | "
            f"{picture('unknown')} |",
            f"| [Other]({URL})<br>Other-tongue, 2026&#8209;07 | {picture('some')}&nbsp;? | "
            f"{picture('all')} | {picture('unknown')} |",
            f"| [Third]({URL})<br>Third-tongue, 2026&#8209;07 | {picture('few')}&nbsp;\\*? | "
            f"{picture('unknown')} | {picture('all')}&nbsp;\\* |"]))

    def test_a_short_head_is_told_below(self):
        one = overview.Table("page", [{"group": "Lua"}, {"group": "Tags of extensions"},
                                      {"group": "Where the data comes from"}], [], [])
        self.assertEqual("*Tags*: tags of extensions; *Data*: where the data comes from",
                         overview.shortened(one))

    def test_a_column_of_pictures_is_not_narrower_than_they_are(self):
        self.assertEqual(overview.wide("Templates"), "Templates")
        self.assertEqual(overview.wide("Families of wikis"), "Families of wikis")
        self.assertEqual(overview.wide("Data of it"), "&nbsp;" + "Data of it" + "&nbsp;")

    def test_the_rows_of_a_group_stand_by_how_widely_they_are_supported(self):
        rows = [row("a", [A]), row("b", [B]), row("c", [C]), row("z", group="G"),
                row("d", [("tag", "d")])]
        parsers = [parser("Classic", {C: "yes"}),
                   parser("P", {A: "no", B: "yes", ("tag", "d"): "no"}),
                   parser("Q", {A: "no", B: "partly", C: "partly", ("tag", "d"): "no"})]
        found = overview.by_support(overview.made(rows, parsers, set()), kinds_in(parsers),
                                    {"Classic"})
        self.assertEqual([one["row"] for one in found], ["b", "c", "a", "d", "z"])
        # Who is not for the table of a row says nothing of it.
        reader = parser("R", {A: "yes"}, kinds=["text"])
        found = overview.by_support(overview.made(rows, [*parsers, reader], set()),
                                    kinds_in([*parsers, reader]), {"Classic"})
        self.assertEqual([one["row"] for one in found], ["b", "c", "a", "d", "z"])


class Tables(unittest.TestCase):
    """The first tables: one for each kind of parsers."""
    ROWS = [row("HTML", [A], group="Output", tables=("page", "text")),
            row("a call", [B], group="Templates"),
            row("a change", [C], group="Editing", tables=("text",))]

    def tables(self, *parsers, judges=()):
        return overview.tables(overview.made(self.ROWS, parsers, {A, B, C}), parsers,
                               kinds_in(parsers), judges)

    def test_a_group_and_a_parser_stand_where_they_belong(self):
        page, text = self.tables(parser("P", {A: "yes"}), parser("R", {A: "yes"}, kinds=["text"]),
                                 parser("Both", {A: "yes"}, kinds=["page", "text"]))
        self.assertEqual([page.kind, text.kind], ["page", "text"])
        self.assertEqual([[one["group"] for one in some.groups] for some in (page, text)],
                         [["Output", "Templates"], ["Output", "Editing"]])
        self.assertEqual({one["kind"] for one in text.groups}, {"text"})
        self.assertEqual((page.every, text.every), (["Both", "P"], ["Both", "R"]))
        self.assertEqual(list(page.groups[0]["cells"]), ["P", "Both"])

    def test_the_order_is_by_support(self):
        kinds = ["page", "text"]
        parsers = [parser("Judge", kinds=kinds), parser("few", {A: "no", C: "yes"}, kinds=kinds),
                   parser("all", {A: "yes", C: "yes"}, kinds=kinds), parser("none", kinds=kinds)]
        page, text = self.tables(*parsers, judges={"Judge"})
        self.assertEqual(page.every, ["Judge", "all", "few", "none"])
        self.assertEqual(text.every, ["Judge", "all", "few", "none"])
        # Of those that make a page the official tests decide first; reading has none.
        parsers[3]["suites"] = {"lua": share(1, 10), "scribunto": "no Lua"}
        parsers[1]["suites"] = {"lua": "no Lua", "scribunto": "no Lua"}
        page, text = self.tables(*parsers, judges={"Judge"})
        self.assertEqual(page.every, ["Judge", "none", "all", "few"])
        self.assertEqual(text.every, ["Judge", "all", "few", "none"])

    def tier(self, kind, **words):
        return overview.tier_of({group.replace("_", " "): {"word": word}
                                 for group, word in words.items()}, kind)

    def test_the_bar_of_who_makes_a_page(self):
        main, narrower = overview.Tier.MAIN, overview.Tier.NARROWER
        for some, tier in ((("some", "most", "none"), main), (("most", "none", "most"), main),
                           (("all", "all", "unknown"), main), (("some", "some", "some"), narrower),
                           (("few", "all", "all"), narrower), (("unknown", "all", "all"), narrower)):
            templates, output, html = some
            self.assertEqual(self.tier("page", Templates=templates, Output=output,
                                       Basic_markup_in_HTML=html), tier, some)

    def test_the_bar_of_who_reads_or_changes_wikitext(self):
        for word, tier in (("all", "MAIN"), ("most", "MAIN"), ("some", "NARROWER"),
                           ("none", "NARROWER"), ("unknown", "NARROWER")):
            self.assertEqual(self.tier("text", Output="all", Editing=word).name, tier, word)

    def test_a_share_just_below_two_thirds_is_under_the_bar(self):
        def cell(right, of):
            return overview.in_short([{"state": "partly", "from": overview.RUN, "right": right,
                                       "in_part": 0, "of": of}])
        self.assertEqual(overview.tier_of({"Editing": cell(2, 3)}, "text"), overview.Tier.MAIN)
        under = cell(6666, 10000)
        self.assertEqual(under["share"], 0.6666)
        self.assertEqual(overview.tier_of({"Editing": under}, "text"), overview.Tier.NARROWER)

    def test_the_bar_is_the_same_for_every_name_but_mediawikis(self):
        both = ["page", "text"]
        for own in ("Other", "mediawiki4s"):
            some = [parser("Judge", kinds=both), parser("P", {A: "yes", B: "yes"}),
                    parser(own, {A: "yes", B: "no", C: "yes"}, kinds=both),
                    parser("low", {A: "yes", B: "no", C: "no"}, kinds=both)]
            page, text = made = self.tables(*some, judges={"Judge"})
            self.assertEqual((page.parsers, text.parsers), (["Judge", "P"], ["Judge", own]))
            self.assertEqual(sorted(page.every), sorted(["Judge", "P", own, "low"]))
            # Who stands in one table is not among the narrower ones.
            self.assertEqual(overview.narrower(made, some), ["low"])

    def test_the_narrower_ones_have_a_row_each(self):
        some = [parser("P", {A: "yes", B: "yes"}), parser("low", {A: "partly", B: "no"}),
                parser("Out", {A: "no"}, kinds=())]
        found = overview.made(self.ROWS, some, {A, B, C})
        text = "\n".join(overview.first_tables(self.tables(*some), some, found))
        self.assertIn("### Narrower parsers", text)
        self.assertIn(f"| [low]({URL})<br>low-tongue, 2026&#8209;07 | what low is for | ", text)
        self.assertIn(f"| [Out]({URL})<br>", text)
        self.assertNotIn(f"| [P]({URL})", text.split("### Narrower parsers")[1])
        self.assertIn("low (Templates 0 %, Output 50 %; [narrower](#narrower-parsers)).", text)

    def test_who_was_not_asked_the_tests_is_told_above_the_table(self):
        def above(*names):
            parsers = [parser("P", {A: "yes"}), {"name": "Parsoid", "by_page": True},
                       *({"name": name, "by_page": True} for name in names)]
            return [overview.introduction(overview.Table(kind, [], ["P", "Parsoid", *names], ["P", "Parsoid", *names]),
                                          parsers) for kind in ("page", "text")]
        page, text = above("H")
        self.assertIn("H was not asked these tests, since it gives no expanded text, and so it "
                      "stands last", page)
        self.assertNotIn("H was", text)
        self.assertIn("H and I were not asked", above("H", "I")[0])
        self.assertIn("H, I and J were not asked", above("H", "I", "J")[0])
        self.assertNotIn("asked these tests", above()[0])

    def test_where_the_data_comes_from_makes_no_order_of_readers(self):
        rows = [row("a tree", [A], group="Output", tables=("text",)),
                row("a wiki", [B], group=overview.SOURCES, tables=("text",))]
        parsers = [parser("reads", {A: "yes", B: "no"}, kinds=["text"]),
                   parser("fetches", {A: "partly", B: "yes"}, kinds=["text"])]
        _, text = overview.tables(overview.made(rows, parsers, {A, B}), parsers,
                                  kinds_in(parsers))
        self.assertEqual(text.every, ["reads", "fetches"])
        self.assertEqual([one["group"] for one in text.groups], ["Output", overview.SOURCES])

    def test_who_is_below_the_bar_of_one_table_is_led_to_the_other(self):
        both = [parser("P", {A: "yes", B: "yes", C: "no"}, kinds=["page", "text"]),
                parser("Q", {A: "yes", B: "no", C: "yes"}, kinds=["page", "text"])]
        text = "\n".join(overview.first_tables(self.tables(*both), both, []))
        page, reads = text.split("### Parsers that read or change wikitext")
        self.assertIn("Below the bar here, with the shares that decide: Q (Templates 0 %, "
                      "Output 100 %; in [the other table]"
                      "(#parsers-that-read-or-change-wikitext)).", page)
        self.assertIn("Below the bar here, with the shares that decide: P (Editing 0 %; "
                      "in [the other table]"
                      "(#parsers-that-make-a-page)).", reads)
        self.assertNotIn("### Narrower", text)

    def test_who_is_just_over_the_bar_is_told_as_those_under_it(self):
        def near(templates, output=(1, 1), html=(0, 1), kind="page", editing=(1, 1)):
            groups = [{"group": group, "cells": {"P": overview.in_short([ran(*share)])}}
                      for group, share in (("Templates", templates), ("Output", output),
                                           ("Basic markup in HTML", html), ("Editing", editing))]
            return overview.over_the_bar(overview.Table(kind, groups, ["P"], ["P"]), set())
        self.assertEqual(near((336, 1000)), [
            "Just over the bar, by less than 5 points in a share that decides: P (Templates "
            "33.6 %, with a bar of 33.3 %). The bars are compared unrounded."])
        self.assertEqual(near((1, 2)), [])
        self.assertIn("P (Output 67.0 %, with a bar of 66.7 %)", near((1, 2), (67, 100))[0])
        # The other of the two carries it.
        self.assertEqual(near((1, 2), (67, 100), (1, 1)), [])
        self.assertIn("P (Editing 70.0 %", near((0, 1), kind="text", editing=(7, 10))[0])
        self.assertEqual(overview.over_the_bar(overview.Table("page", [], ["P"], ["P"]), {"P"}),
                         [])

    def test_who_has_no_column_is_told_with_what_it_has(self):
        some = [parser("P", {A: "yes", B: "yes"}),
                parser("Q", {A: "partly", B: "yes", C: "no"}, kinds=())]
        found = overview.made(self.ROWS, some, {A, B, C})
        text = "\n".join(overview.first_tables(self.tables(*some), some, found))
        self.assertIn("- **Q** has: a call; in part: HTML (0 of 1).", text)
        some[1] = parser("Q", {A: "no"}, kinds=())
        found = overview.made(self.ROWS, some, {A, B, C})
        text = "\n".join(overview.first_tables(self.tables(*some), some, found))
        self.assertNotIn("**Q** has", text)

    def test_what_a_parser_is_needs_a_sentence(self):
        overview.check_purpose(parser("P"))
        for purpose in ("", None):
            with self.assertRaisesRegex(Refused, "purpose"):
                overview.check_purpose({**parser("P"), "purpose": purpose})
        with self.assertRaisesRegex(Refused, "language"):
            overview.check_purpose({**parser("P"), "language": ""})
        for changed in ("", "2026", "July 2026"):
            with self.assertRaisesRegex(Refused, "changed"):
                overview.check_purpose({**parser("P"), "changed": changed})


class Kinds(unittest.TestCase):
    """The tables that a parser stands in go by what it does."""
    ROWS = [row("expanded text", [A], group="Output"), row("HTML", [B], group="Output"),
            row("a tree", [("call", "d")], group="Output"), row("a change", [C], group="Editing"),
            row("the rest stays", group="Editing"), row("plain text", group="Output")]

    def kinds(self, names=None, **says):
        told = [{"row": name.replace("_", " "), "answer": answer, "url": URL}
                for name, answer in says.items()]
        return overview.kinds_of(overview.made(self.ROWS, [parser("P", names, says=told)],
                                               {A, B, C, ("call", "d")}))["P"]

    def test_who_puts_templates_in_or_writes_html_makes_a_page(self):
        for names in ({A: "yes"}, {B: "yes"}, {A: "no", B: "partly"}):
            self.assertEqual(self.kinds(names), {"page"}, names)

    def test_who_has_some_of_editing_changes_wikitext(self):
        self.assertEqual(self.kinds({C: "partly"}), {"text"})
        self.assertEqual(self.kinds({A: "yes", C: "yes"}), {"page", "text"})

    def test_it_is_the_same_who_tells_it(self):
        self.assertEqual(self.kinds(expanded_text="yes"), {"page"})
        self.assertEqual(self.kinds(HTML="yes", the_rest_stays="partly"), {"page", "text"})
        self.assertEqual(self.kinds(plain_text="partly"), set())
        self.assertEqual(self.kinds(HTML="no", the_rest_stays="no"), set())

    def test_a_run_overrules_what_is_said(self):
        self.assertEqual(self.kinds({B: "no"}, HTML="yes"), set())

    def test_nothing_else_makes_a_place(self):
        self.assertEqual(self.kinds({("call", "d"): "yes"}), set())
        self.assertEqual(self.kinds(), set())

    def test_the_rows_that_decide_are_there(self):
        rows = overview.rows()
        self.assertLessEqual(set(overview.MAKES_A_PAGE), {one.name for one in rows})
        self.assertIn(overview.EDITING, {one.group for one in rows})


def share(passed, of, not_loaded=()):
    return official.Share(passed, of, 1, list(not_loaded))


class OfficialTests(unittest.TestCase):
    """A row with official tests goes by them, and not by the cases of this page."""
    ROW = row("libraries", [A])._replace(suite="scribunto")

    def cell(self, found, names=None):
        one = {**parser("P", names or {A: "yes"}), "parts": {"scribunto": found}}
        return overview.cell_of(self.ROW, one, {A})

    def test_the_share_stands_in_the_place_of_our_count(self):
        for found, words in ((share(93, 100), "tests 93 %"), (share(999, 1000), "tests over 99 %"),
                             (share(1, 1000), "tests under 1 %"), (share(10, 10), "tests 100 %"),
                             (share(0, 10), "tests 0 %"), (share(7, 9), "7 of 9 tests")):
            self.assertEqual(overview.words(self.cell(found)), words)

    def test_who_has_no_share_says_why(self):
        for found, words, part in (("no Lua", "no", 0), ("not measured", "not measured", 0),
                                   ("unknown", "unknown", 0)):
            cell = self.cell(found)
            self.assertEqual((overview.words(cell), overview.share_of(cell)), (words, part))

    def test_the_word_of_the_group_goes_by_the_tests(self):
        for found, word in ((share(10, 10), "all"), (share(99, 100), "most"), (share(1, 2), "some"),
                            (share(1, 9), "few"), (share(0, 9), "none"), ("no Lua", "none"),
                            ("not measured", "unknown")):
            self.assertEqual(overview.in_short([self.cell(found)])["word"], word)
        self.assertTrue(overview.in_short([self.cell(share(1, 1)), self.cell("unknown")])["unknown"])

    def test_a_remark_stands_beside_a_share(self):
        one = {**parser("P", remarks=[{"rows": ["libraries"], "note": "a"}]),
               "parts": {"scribunto": share(7, 9)}}
        self.assertEqual(overview.cell_of(self.ROW, one, {A})["remark"], "a")

    def test_who_was_not_to_be_asked_keeps_its_cell(self):
        cell = overview.cell_of(self.ROW, parser("Parsoid", {A: "yes"}), {A})
        self.assertEqual(overview.words(cell), "yes")

    def test_a_cell_leads_to_the_tests(self):
        self.assertEqual(overview.link_of(self.cell(share(7, 9)), "P", None), "#the-official-tests")
        self.assertEqual(overview.link_of(self.cell("no Lua"), "P", None), "#the-official-tests")

    def test_the_row_says_that_it_goes_by_the_tests(self):
        made = overview.made([self.ROW], [parser("P", {A: "yes"})], {A})
        self.assertEqual(overview.holds(made[0]), "- **libraries**: the official tests of Scribunto; "
                         "for Parsoid `a`.")
        some = self.ROW._replace(suite="scribunto/A/1-17, scribunto/B/2")
        made = overview.made([some], [parser("P", {A: "yes"})], {A})
        self.assertEqual(overview.holds(made[0]), "- **libraries**: of the official tests of "
                         "Scribunto A 1-17, B 2; for Parsoid `a`.")

    def test_a_row_goes_by_its_own_tests_alone(self):
        some = self.ROW._replace(suite="scribunto/A/1-17")
        one = {**parser("P", {A: "yes"}), "suites": {"scribunto": share(1, 100)},
               "parts": {"scribunto/A/1-17": share(17, 17)}}
        self.assertEqual(overview.words(overview.cell_of(some, one, {A})), "tests 100 %")

    def test_who_passed_or_failed_official_tests_was_run(self):
        def cells(**some):
            return [{"cells": {"Classic": {"state": "yes", "from": overview.RUN}, **some}}]
        tested = self.cell(share(0, 9))
        self.assertEqual(overview.alone(cells(P=tested)), None)
        for found in ("no Lua", "not measured"):
            self.assertEqual(overview.alone(cells(P=self.cell(found))), "Classic")

    def test_the_table_of_the_suites(self):
        suites = [official.Suite("scribunto", "1", "", "", "", "modules",
                                 "https://example.org/s", {})]
        parsers = [{"name": "P", "suites": {"scribunto": share(93, 100, ["Site"])}},
                   {"name": "Q", "suites": {"scribunto": "no Lua"}}, {"name": "Parsoid"}]
        table = overview.official_table(suites, {"scribunto": ["libraries", "dates"]}, parsers)
        self.assertEqual(table.splitlines(), [
            "| Parser | [Scribunto](https://example.org/s) |", "| --- | --- |",
            "| *Features* | libraries, dates |", "| *How many* | 100 |", "| *Left out* | 1 |",
            "| P | 93 %, 93 of 100 |", "| Q | runs no Lua |"])
        self.assertEqual(overview.not_loaded(parsers), "P: `Site`")


    def test_a_long_name_may_stand_in_two_lines(self):
        parsers = [parser("wikitextprocessor", {A: "yes"}), parser("P", {A: "yes"})]
        rows = overview.made([row("a", [A])], parsers, {A})
        found, = overview.section(
            rows, overview.tables(rows, parsers, kinds_in(parsers)), lambda *_: "G")
        self.assertIn("| P | [yes](#g) |\n| wikitext&#8203;processor | [yes](#g) |", found)

    def test_the_libraries_stand_by_their_numbers_of_tests(self):
        parsers = [{"name": "P", "files": {"scribunto": {
            "SiteLibrary": share(0, 29, ["SiteLibrary"]), "Common": share(80, 87),
            "UriLibrary": share(8, 280)}}},
            {"name": "Q", "files": {"scribunto": {}}}, {"name": "Parsoid"}]
        text = overview.libraries_table(parsers)
        self.assertEqual(text.splitlines()[0], "| Library | How many | P |")
        self.assertEqual(text.splitlines()[2:], [
            "| `mw.uri` | 280, 71 % of all | 3 %, 8 |",
            "| the frame, `require` and the rest | 87, 22 % of all | 92 %, 80 |",
            "| `mw.site` | 29, 7 % of all | not loaded |"])

    def test_the_way_to_the_order_is_told_with_the_sizes_of_the_suites(self):
        parsers = [{"name": "P", "suites": {"lua": share(1, 12), "scribunto": share(9, 923)}}]
        said = overview.order_of_columns(parsers)
        self.assertIn("plain mean of its percentages in these 2 suites", said)
        self.assertIn("counts 0", said)
        self.assertIn("Lua 5.1's 12 tests weigh as much as Scribunto's 923", said)
        self.assertNotIn("Not asked", said)
        said = overview.order_of_columns([*parsers, {"name": "H", "by_page": True},
                                          {"name": "Parsoid", "by_page": True}])
        self.assertIn("Not asked, and so with 0: H, which give no expanded text", said)


class Pictures(unittest.TestCase):
    def light(self, colour):
        parts = [int(colour[at:at + 2], 16) / 255 for at in (1, 3, 5)]
        parts = [one / 12.92 if one <= 0.04045 else ((one + 0.055) / 1.055) ** 2.4
                 for one in parts]
        return 0.2126 * parts[0] + 0.7152 * parts[1] + 0.0722 * parts[2]

    def contrast(self, one, other):
        low, high = sorted((self.light(one), self.light(other)))
        return (high + 0.05) / (low + 0.05)

    def test_each_word_has_a_picture_that_can_be_read(self):
        pictures = overview.pictures()
        self.assertEqual(sorted(pictures), sorted(f"parser-features/{name}.svg" for name in (
            "all", "most", "some", "few", "none", "unknown")))
        sizes = set()
        for text in pictures.values():
            root = xml.etree.ElementTree.fromstring(text)
            sizes.add((root.get("width"), root.get("height")))
            ground = root.find("{*}rect").get("fill")
            letters = root.find("{*}text")
            self.assertGreaterEqual(self.contrast(ground, letters.get("fill")), 4.5, text)
            self.assertEqual({one.tag.split("}")[1] for one in root}, {"title", "rect", "text"})
            self.assertEqual(root.find("{*}title").text, letters.text)
            self.assertNotIn("href", text)
        self.assertEqual(len(sizes), 1)

    def test_the_scale_can_be_told_by_its_lightness(self):
        grounds = [ground for ground, *_ in list(overview.COLOURS.values())[:5]]
        for at, one in enumerate(grounds):
            for other in grounds[at + 1:]:
                self.assertGreaterEqual(self.contrast(one, other), 1.2, (one, other))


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

    def test_a_text_that_was_compared_by_its_page_says_so(self):
        cases = [{"id": f"probe/a-{at}", "language": "uk", "as": as_}
                 for at, as_ in enumerate(("text", "html"))]
        found = overview.probes_section(cases, [{"name": "P", "by_page": True, "probes": {
            "probe/a-0": "same", "probe/a-1": "same"}}])[1].splitlines()
        self.assertTrue(found[-2].endswith("| expanded text | yes, by its page |"), found[-2])
        self.assertTrue(found[-1].endswith("| HTML | yes |"), found[-1])
        found = overview.probes_section(cases, [
            {"name": "P", "by_page": True, "by_words": True, "probes": {"probe/a-0": "same"}}])
        self.assertIn("| expanded text | yes, by its words |", found[1])


if __name__ == "__main__":
    unittest.main()
