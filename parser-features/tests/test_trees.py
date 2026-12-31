"""Tests of trees.py: MediaWiki's trees as elements, and the comparing. No network, no Docker."""

import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import trees  # noqa: E402
from common import Refused  # noqa: E402

SITE = {"query": {
    "general": {"lang": "en"},
    "namespaces": {"0": {"id": 0, "name": ""}, "6": {"id": 6, "name": "File", "canonical": "File"},
                   "10": {"id": 10, "name": "Template", "canonical": "Template"},
                   "14": {"id": 14, "name": "Category", "canonical": "Category"}},
    "namespacealiases": [{"id": 6, "alias": "Image"}],
    "interwikimap": [{"prefix": "de", "language": "Deutsch"}, {"prefix": "far"}],
    "extensiontags": ["<ref>", "<nowiki>"]}}
NONE = {"local": [], "media": [], "category": [], "special": [], "interwiki": [], "language": []}


def line(row, text, tree=(), transcluded=(), **links):
    return {"id": f"tree/{row}-1", "row": row, "sort": "usual", "text": text, "tree": list(tree),
            "transcluded": list(transcluded), "links": {**NONE, **links}}


def template(name, *args):
    return ["template", [name], [list(arg) for arg in args]]


class Expected(unittest.TestCase):
    def test_a_call_with_its_place_and_arguments(self):
        found = trees.expected(line("calls", "é {{Card|a|b= c }}", [
            "é ", template("Card", [None, ["a"]], [["b"], [" c "]])]))
        self.assertEqual(found, [{
            "kind": "template", "at": [2, 18], "name": "Card", "args": [
                {"name": "1", "value": "a", "place": True},
                {"name": "b", "value": " c ", "place": False}]}])

    def test_calls_within_each_other_and_within_a_tag(self):
        inner = template("Note")
        text = "{{Card|<ref>{{Note}}</ref>}}"
        found = trees.expected(line("calls", text, [
            template("Card", [None, [["ext", "ref", "<ref>{{Note}}</ref>", "{{Note}}", [inner]]]])]))
        self.assertEqual([(one["name"], one["at"]) for one in found],
                         [("Card", [0, 28]), ("Note", [12, 20])])
        self.assertEqual(found[0]["args"][0]["value"], "<ref>{{Note}}</ref>")

    def test_a_parameter_has_its_first_default(self):
        found = trees.expected(line("parameters", "{{{1|a|b}}} {{{c}}} {{{d|e=f}}}", [
            ["tplarg", ["1"], [[None, ["a"]], [None, ["b"]]]], " ", ["tplarg", ["c"], []], " ",
            ["tplarg", ["d"], [[["e"], ["f"]]]]]))
        self.assertEqual([(one["name"], one["default"]) for one in found],
                         [("1", "a"), ("c", None), ("d", "e=f")])

    def test_a_comment_without_the_blanks_that_go_with_it(self):
        found = trees.expected(line("comments", "a\n <!-- b --> \nc", [
            "a\n", ["comment", " <!-- b --> \n"], "c"]))
        self.assertEqual(found, [{"kind": "comment", "at": [3, 13]}])

    def test_a_comment_that_does_not_end(self):
        found = trees.expected(line("comments", "a<!-- b", ["a", ["comment", "<!-- b"]]))
        self.assertEqual(found[0]["at"], [1, 7])

    def test_a_heading_without_its_marks_and_the_comment_after_it(self):
        found = trees.expected(line("headings", "== A = == <!-- b -->\n=====", [
            ["h", 2, ["== A = == ", ["comment", "<!-- b -->"]]], "\n", ["h", 2, ["====="]]]))
        self.assertEqual([(one["level"], one["title"]) for one in found], [(2, "A ="), (2, "=")])

    def test_what_only_other_pages_get_and_what_they_do_not(self):
        only = trees.expected(line("includeonly", "a<includeonly>b", [
            "a", ["ignore", "<includeonly>b"]]))
        self.assertEqual(only, [{"kind": "includeonly", "at": [1, 15]}])
        none = trees.expected(line("noinclude", "<noinclude>b</noinclude>c", transcluded=[
            ["ignore", "<noinclude>b</noinclude>"], "c"]))
        self.assertEqual(none, [{"kind": "noinclude", "at": [0, 24]}])

    def test_all_that_other_pages_get(self):
        text = "a<onlyinclude>b</onlyinclude> <onlyinclude>c</onlyinclude>"
        found = trees.expected(line("onlyinclude", text, transcluded=[
            ["ignore", "a<onlyinclude>"], "b", ["ignore", "</onlyinclude> <onlyinclude>"], "c",
            ["ignore", "</onlyinclude>"]]))
        self.assertEqual([one["at"] for one in found], [[1, 29], [30, 58]])

    def test_links_by_their_kinds(self):
        found = trees.expected(line("links", "", local=[[14, "A", ""]], media=[[6, "B.jpg", ""]],
                                    interwiki=[[0, "C", "far"]]), SITE)
        self.assertEqual([(one["kind"], one["target"]) for one in found], [
            ("link", "Category:A"), ("link", "far:C")])

    def test_a_tree_that_is_not_the_text_is_refused(self):
        with self.assertRaises(Refused):
            trees.expected(line("calls", "{{Card}} ", [template("Card")]))


def state(row, expected, tree, **more):
    one = {"id": "tree/a-1", "row": row, "text": "a" * 99, "expected": expected}
    return trees.state_of(one, {"id": "tree/a-1", "tree": tree, "back": True, **more}, SITE)


class Compared(unittest.TestCase):
    CARD = {"kind": "template", "at": [0, 8], "name": " Card<!-- a -->\n", "args": []}

    def test_a_row_compares_its_own_fields_alone(self):
        given = {**self.CARD, "at": [0, 9], "name": "card"}
        self.assertEqual(state("names", [self.CARD], [given]), "same")
        self.assertEqual(state("calls", [self.CARD], [given]), "other")

    def test_names_as_the_wiki_reads_them(self):
        for name in ("Card", "card", "Template:Card", "template: Card", "Card "):
            self.assertEqual(state("names", [self.CARD], [{**self.CARD, "name": name}]), "same")
        for name in ("Cards", ":Card", "User:Card", "{{Card}}"):
            self.assertEqual(state("names", [self.CARD], [{**self.CARD, "name": name}]), "other")

    def test_blanks_count_only_in_an_argument_by_place(self):
        def call(value, place):
            return [{**self.CARD, "args": [{"name": "1", "value": value, "place": place}]}]
        self.assertEqual(state("arguments", call(" a", False), call("a", False)), "same")
        self.assertEqual(state("arguments", call(" a", True), call("a", True)), "other")
        self.assertEqual(state("arguments", call("a", True), call("a", False)), "other")

    def test_an_element_too_many_or_too_few_is_wrong(self):
        self.assertEqual(state("calls", [self.CARD], []), "other")
        self.assertEqual(state("calls", [self.CARD], [self.CARD, self.CARD]), "other")

    def test_the_order_in_which_they_are_told_does_not_count(self):
        other = {**self.CARD, "at": [10, 20]}
        self.assertEqual(state("calls", [self.CARD, other], [other, self.CARD]), "same")

    def test_other_kinds_and_tags_of_html_do_not_count(self):
        ref = {"kind": "tag", "at": [0, 12], "name": "ref", "content": "a"}
        bold = {**ref, "at": [2, 5], "name": "b"}
        self.assertEqual(state("tags", [ref], [{**ref, "name": "REF"}, bold, self.CARD]), "same")
        self.assertEqual(state("tags", [ref], [{**ref, "content": None}]), "other")
        nowiki = {**ref, "name": "nowiki"}
        self.assertEqual(state("nowiki", [nowiki], [nowiki, ref]), "same")

    def test_targets_as_the_wiki_reads_them_and_each_once(self):
        def links(*targets, kind="link"):
            return [{"kind": kind, "at": [0, 9], "target": target} for target in targets]
        self.assertEqual(state("links", links("A b"), links(" a_b#c", "A b")), "same")
        self.assertEqual(state("links", links("Category:A"), links(":category:a")), "same")
        self.assertEqual(state("files", links("File:A.jpg", kind="file"),
                               links("image:a.jpg", kind="file")), "same")
        self.assertEqual(state("languages", links("de:beispiel", kind="language"),
                               links("DE: beispiel", kind="language")), "same")
        self.assertEqual(state("links", links("A"), links("B")), "other")

    def test_a_parser_that_does_not_tell_kinds_apart(self):
        given = [{"kind": "link", "at": [0, 9], "target": target} for target in
                 ("A", "File:B.jpg", "Category:C", "de:D", ":Category:E")]
        lacks = ["file", "category", "language"]
        expected = [{"kind": "link", "target": "A"}, {"kind": "link", "target": "Category:E"}]
        self.assertEqual(state("links", expected, given, lacks=lacks), "same")
        self.assertEqual(state("links", expected, given), "other")
        self.assertEqual(state("files", [], given, lacks=lacks), "cannot")

    def test_a_link_may_have_no_place_since_its_target_alone_is_compared(self):
        link = {"kind": "link", "target": "A"}
        self.assertEqual(state("links", [link], [link]), "same")
        self.assertEqual(state("links", [link], [{**link, "at": None}]), "adapter")
        heading = {"kind": "heading", "level": 2, "title": "A"}
        other = {**heading, "title": "0"}
        both = [{**heading, "at": [0, 7]}, {**other, "at": [8, 9]}]
        self.assertEqual(state("headings", both, [heading, other]), "same")
        self.assertEqual(state("headings", both, [other, heading]), "other")
        comment = {"kind": "comment"}
        self.assertEqual(state("comments", [{**comment, "at": [0, 9]}], [comment]), "adapter")

    def test_an_element_in_no_form_is_the_adapters_fault(self):
        good = {"kind": "tag", "at": [0, 9], "name": "ref", "content": None}
        self.assertEqual(state("tags", [good], [{**good}]), "same")
        del good["content"]
        self.assertEqual(state("tags", [good | {"content": None}], [good]), "same")
        for wrong in (5, None, {}, {**good, "kind": "tags"}, {**good, "kind": []},
                      {**good, "at": None}, {**good, "at": [1]}, {**good, "at": [5, 4]},
                      {**good, "at": [0, 100]}, {**good, "at": [-1, 4]}, {**good, "at": [0, "4"]},
                      {**good, "name": None}, {**good, "content": 5},
                      {**self.CARD, "args": None}, {**self.CARD, "args": ["a"]},
                      {**self.CARD, "args": [{"name": 1, "value": "a", "place": True}]},
                      {"kind": "heading", "at": [0, 9], "level": "2", "title": "A"},
                      {"kind": "parameter", "at": [0, 9]}, {"kind": "link", "at": [0, 9]}):
            self.assertEqual(state("tags", [good], [good, wrong]), "adapter", wrong)

    def test_failures(self):
        one = {"id": "a", "row": "calls", "expected": []}
        for answer, expected in (({"failed": "x"}, "failed"), ({"failed": "x", "slow": True}, "slow"),
                                 ({"failed": "x", "by": "adapter"}, "adapter")):
            self.assertEqual(trees.state_of(one, answer, SITE), expected)


class Results(unittest.TestCase):
    def test_written_and_read(self):
        cases = trees.cases().cases[:2]
        answers = {cases[0]["id"]: {"tree": [], "back": True},
                   cases[1]["id"]: {"tree": [], "back": False}}
        written = trees.result(cases, answers, SITE, "# head")
        with tempfile.TemporaryDirectory() as folder:
            path = pathlib.Path(folder) / "a.tsv"
            path.write_text("\n".join(written) + "\n", encoding="utf-8")
            self.assertEqual(trees.read(path, "# head", cases), {
                cases[0]["id"]: ("other", "yes"), cases[1]["id"]: ("other", "no")})
            with self.assertRaises(Refused):
                trees.read(path, "# another", cases)
            with self.assertRaises(Refused):
                trees.read(path, "# head", cases[:1])


class Cases(unittest.TestCase):
    def test_what_the_page_has_goes_before_the_preprocessor(self):
        by_id = {case["id"]: case for case in trees.cases().cases}
        self.assertEqual([one["title"] for one in by_id["tree/headings-12"]["expected"]], ["A"])
        self.assertNotIn("{{}}", {case["text"][:4] for case in by_id.values()})

    def test_each_row_has_enough_and_of_each_sort(self):
        by_row = {}
        for one in trees.cases().cases:
            by_row.setdefault(one["row"], []).append(one["sort"])
        self.assertEqual(list(by_row), list(trees.ROWS))
        for row, sorts in by_row.items():
            self.assertGreaterEqual(len(sorts), 5, row)
            self.assertEqual(set(sorts), {"usual", "nested", "broken"}, row)

    def test_mediawiki_answered_the_cases_that_are_there(self):
        self.assertEqual(len(trees.cases().cases), len(trees.asked()))


def some_cases(*sorts):
    return [{"id": f"tree/{row}-{at}", "row": row, "sort": sort}
            for row in trees.ROWS for at, sort in enumerate(sorts, 1)]


def parser(name, state, about=None):
    """A parser whose state of a case `state` tells by the row and its number."""
    return trees.Parser(name, about, {
        case["id"]: (state(case["row"], int(case["id"][-1])), "yes")
        for case in some_cases("usual", "broken")})


class Page(unittest.TestCase):
    SOME = some_cases("usual", "broken")

    def test_the_share_is_without_what_the_adapter_failed_at(self):
        calls = self.SOME[:2]
        self.assertEqual(trees.share(calls, parser("A", lambda row, at: "same")), 1)
        self.assertEqual(trees.share(calls, parser(
            "A", lambda row, at: "same" if at == 1 else "adapter")), 1)
        self.assertEqual(trees.share(calls, parser(
            "A", lambda row, at: "same" if at == 1 else "slow")), 0.5)
        files = [case for case in self.SOME if case["row"] == "files"]
        self.assertEqual(trees.share(files, parser("A", lambda row, at: "cannot")), "cannot")
        self.assertIsNone(trees.share(calls, parser("A", lambda row, at: "adapter")))

    def test_a_kind_that_a_tree_does_not_have_is_not_right(self):
        # A file is among its links; a call is nowhere.
        only_links = parser("A", lambda row, at: "same" if row == "links" else "cannot")
        self.assertEqual(trees.share(self.SOME[:2], only_links), 0)
        usual = [case for case in self.SOME if case["sort"] == "usual"]
        links = [case for case in usual if trees.ROWS[case["row"]].kind in trees.LINKS.values()]
        self.assertEqual(trees.share(usual, only_links), 1 / (len(usual) - len(links) + 1))

    def test_a_comment_may_have_the_blanks_and_the_end_of_its_line(self):
        one = {"id": "tree/comments-1", "row": "comments", "text": "a\n <!-- b -->\nc",
               "expected": [{"kind": "comment", "at": [3, 13]}]}
        for at, state in (([3, 13], "same"), ([2, 14], "same"), ([1, 14], "same"),
                          ([4, 13], "other")):
            answer = {"tree": [{"kind": "comment", "at": at}], "back": True}
            self.assertEqual(trees.state_of(one, answer, SITE), state, at)

    def test_the_section_has_percentages_and_names_who_makes_trees_only(self):
        about = {"version": "1", "url": "https://example.org", "about": "of 2026",
                 "notes": ["A note."]}
        found = [parser("A", lambda row, at: "cannot" if row == "files" else
                        "same" if at == 1 else "other", {**about, "makes": ["tree"]}),
                 parser("B", lambda row, at: "same", about)]
        page = "\n".join(trees.section(found, self.SOME))
        self.assertIn("| links to pages | 2 | 50 % | 100 % |", page)
        self.assertIn("| files | 2 | not told apart | 100 % |", page)
        self.assertIn("| Parser | usual |", page)
        self.assertIn("| *Texts* | 15 |", page)
        self.assertIn("| A 1 | 100 % |", page)
        self.assertIn("| the text comes back unchanged | 30 | 100 % | 100 % |", page)
        self.assertIn("- **[A 1](https://example.org)**, of 2026. A note.", page)
        self.assertNotIn("- **[B 1]", page)

    def test_a_result_of_no_parser_is_refused(self):
        with tempfile.TemporaryDirectory() as name:
            folder = pathlib.Path(name)
            (folder / "trees-a-1.tsv").write_text("", encoding="utf-8")
            with self.assertRaises(Refused):
                trees.parsers(folder, folder, lambda _: "")


if __name__ == "__main__":
    unittest.main()
