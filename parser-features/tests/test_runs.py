"""Tests of runs.py: how the answers of the programs are judged. No network, no Docker."""

import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import overview  # noqa: E402
import runs  # noqa: E402
import trees  # noqa: E402
from common import Refused  # noqa: E402


def case(row, expect, **more):
    return {"id": f"run/{row}-1", "row": row, "title": "Зразок", "text": "a", "pages": {},
            "expect": expect, **more}


def element(kind, name=None, *children):
    return {"kind": kind, "name": name, "children": list(children)}


class Judging(unittest.TestCase):
    def test_a_tree_by_its_kinds_names_and_places(self):
        one = case("tree", [["template", "Картка", None], ["link", "Київ", 0], ["bold", None, 1]],
                   kinds=["template", "link", "bold"])
        right = [element("template", " картка ", element("tag", "ref",
                 element("link", "Київ", element("bold", "'''"))))]
        self.assertTrue(runs.is_right(one, right))
        for wrong in ([element("template", "Картка"), element("link", "Київ", element("bold"))],
                      [element("template", "Інша", element("link", "Київ", element("bold")))],
                      [element("template", "Картка", element("link", "Київ"))], []):
            self.assertFalse(runs.is_right(one, wrong))

    def test_a_kind_that_is_not_asked_leaves_its_children(self):
        one = case("tree", [["link", "Київ", None]], kinds=["link"])
        self.assertTrue(runs.is_right(one, [element("bold", None, element("link", "Київ"))]))

    def test_cells_by_their_words_or_as_the_page_writes_them(self):
        one = case("tables", [[["а", "Київ"], ["|"]]], sources={"Київ": ["[[Київ]]"]})
        self.assertTrue(runs.is_right(one, [[["а ", "[[Київ]]"], [], ["&#124;"]]]))
        for wrong in ([[["а", "Київ", ""], ["|"]]], [[["а"], ["Київ", "|"]]], [], [[["а", "Київ"]]]):
            self.assertFalse(runs.is_right(one, wrong))

    def test_items_by_their_kind_level_and_words(self):
        one = case("lists", [["ul", 1, "а"], ["dd", 2, "б"]])
        self.assertTrue(runs.is_right(one, [["ul", 1, " а\n"], ["ul", 1, ""], ["dd", 2, "б"]]))
        for wrong in ([["ul", 1, "а"], ["dd", 1, "б"]], [["ul", 1, "а"], ["ul", 2, "б"]],
                      [["ul", 1, "а б"]]):
            self.assertFalse(runs.is_right(one, wrong))

    def test_links_to_the_web_by_their_addresses_and_labels_only_where_asked(self):
        expect = [["https://example.org/a?b=1&c=2", "Назва"], ["https://example.org/d", None]]
        one = case("weblinks", expect)
        written = ["https://example.org/a?b=1&amp;c=2", None], ["https://example.org/d", "x"]
        self.assertTrue(runs.is_right(one, list(written)))
        self.assertFalse(runs.is_right({**one, "labels": True}, list(written)))
        for blank in (None, "", " "):
            self.assertTrue(runs.is_right({**one, "labels": True},
                                          [[expect[0][0], " Назва\n"], [expect[1][0], blank]]))
        for wrong in (expect[::-1], expect[:1], [*expect, expect[1]], [],
                      [expect[0], ["https://example.org/d.", None]]):
            self.assertFalse(runs.is_right(one, wrong))

    def test_an_address_and_a_label_may_be_as_the_page_writes_them(self):
        one = case("weblinks", [["https://example.org/%D0%B0", "а б"]], labels=True,
                   sources={"а б": ["а ''б''"], "https://example.org/%D0%B0":
                            ["https://example.org/а"]})
        self.assertTrue(runs.is_right(one, [["https://example.org/а", "а ''б''"]]))

    def test_tags_by_their_names_and_attributes(self):
        one = case("tags", [["span", {"class": "а б", "title": "в & г"}], ["br", {}]])
        self.assertTrue(runs.is_right(one, [["SPAN", {"Title": "в &amp; г", "class": " а  б"}],
                                            ["br", {}]]))
        for wrong in ([["span", {"class": "а б"}], ["br", {}]], [["br", {}]],
                      [["span", {"class": "а", "title": "в & г"}], ["br", {}]],
                      [["span", {"class": "а б", "title": "в & г", "id": ""}], ["br", {}]],
                      [["br", {}], ["span", {"class": "а б", "title": "в & г"}]]):
            self.assertFalse(runs.is_right(one, wrong))

    def test_bold_and_italic_texts_by_their_kind_and_words(self):
        one = case("emphasis", [["bold", "а б"], ["italic", "б"], ["bold", "в"], ["italic", "в"]],
                   sources={"а б": ["а ''б''"]})
        self.assertTrue(runs.is_right(one, [["bold", "а ''б''"], ["italic", "б"],
                                            ["italic", "в"], ["bold", " в"]]))
        for wrong in ([["italic", "а б"], ["italic", "б"], ["bold", "в"], ["italic", "в"]],
                      [["italic", "б"], ["bold", "а б"], ["bold", "в"], ["italic", "в"]],
                      [["bold", "а б"], ["italic", "б"], ["bold", "в"]],
                      [["bold", "а б"], ["italic", "б"], ["bold", "в"], ["bold", "в"]]):
            self.assertFalse(runs.is_right(one, wrong))

    def test_a_link_tag_or_text_of_another_form_is_none(self):
        for row, expect, others in (
                ("weblinks", [["a", "б"]], ([["a"]], [[None, None]], ["ab"], {}, "a", [[1, "б"]])),
                ("tags", [["br", {"a": "б"}]], ([["br"]], [["br", []]], [[None, {}]], "br",
                                                [["br", {"a": None}]])),
                ("emphasis", [["bold", "а"]], ([["bold"]], [["bold", None]], [["b", "а"]], {}))):
            for other in others:
                self.assertFalse(runs.is_answer(case(row, expect, labels=True), {row: other}),
                                 (row, other))
            self.assertTrue(runs.is_answer(case(row, expect), {row: expect}))
            self.assertTrue(runs.is_answer(case(row, expect), {row: []}))

    def test_what_mediawikis_page_has_of_them(self):
        page = runs.Page(
            '<p><a class="external text" href="https://example.org/a?b&amp;c">На<i>зва</i></a> '
            '<a class="external free" href="https://example.org/d">https://example.org/d</a>'
            '<a class="external autonumber" href="//example.org/e">[1]</a><a href="/w">ні</a>'
            '<b>а <i>б</i></b><br /><span class="x" title="у">в</span></p>')
        self.assertEqual(page.weblinks, [["https://example.org/a?b&c", "Назва"],
                                         ["https://example.org/d", None],
                                         ["//example.org/e", None]])
        self.assertEqual(page.emphasis, [["italic", "зва"], ["bold", "а б"], ["italic", "б"]])
        self.assertEqual(page.tags(["br", "span"]),
                         [["br", {}], ["span", {"class": "x", "title": "у"}]])

    def test_a_value_may_have_blanks_around_it_and_be_absent(self):
        self.assertTrue(runs.is_right(case("read", ["5"]), " 5\n"))
        self.assertFalse(runs.is_right(case("read", ["5"]), None))
        self.assertTrue(runs.is_right(case("read", [None]), None))
        self.assertFalse(runs.is_right(case("read", [None]), ""))

    def test_a_change_may_put_blanks_beside_the_marks_and_the_rest_may_not_change(self):
        given, wanted = "{{А | б = 1\n}}  в", "{{А|б=1}}  в"
        self.assertTrue(runs.is_right(case("change", [wanted]), given))
        # What stands outside of the call is measured by the other row.
        self.assertTrue(runs.is_right(case("change", [wanted]), " {{А|б=1}}\nв\n"))
        for wrong in ("{{А|б=1}}", "{{А|б=1}} в в", "{{А|б =2}}  в", "{{Аб=1}}  в"):
            self.assertFalse(runs.is_right(case("change", [wanted]), wrong))
        self.assertFalse(runs.is_right(case("stays", [wanted]), given))
        self.assertTrue(runs.is_right(case("stays", [wanted]), wanted))

    def test_blanks_count_but_beside_the_marks_of_a_call_and_as_one_outside(self):
        for text, less in (("a  |  b = c", "a | b = c"), ("a {{ А | б  в }} c", "a{{А|б  в}}c"),
                           ("{{ А | {{ Б }} | в }} | г", "{{А|{{Б}}|в}}| г"),
                           ("{{ А | б\n\n{{ В | г }}", "{{ А | б{{В|г}}")):
            self.assertEqual(runs.squeezed(text), less)

    def test_the_blanks_within_a_value_are_the_values(self):
        for text, less in (
                ("{{А | б = [[В | г]] {{ Ґ |д }} є }}", "{{А|б=[[В | г]] {{Ґ|д}} є}}"),
                ("{{А| б = в = г  ґ |{{Д| е = є}}= ж}}", "{{А|б=в = г  ґ|{{Д| е = є}}=ж}}"),
                ("{{А|<nowiki>б | в</nowiki> | <!-- г = ґ --> д}}",
                 "{{А|<nowiki>б | в</nowiki>|<!-- г = ґ --> д}}")):
            self.assertEqual(runs.squeezed(text), less)
        one = case("change", ["{{А|б=[[В|г]] {{Ґ|д}}}}"])
        self.assertTrue(runs.is_right(one, "{{А| б = [[В|г]] {{Ґ|д}} }}"))
        self.assertFalse(runs.is_right(one, "{{А|б=[[В|г]]{{Ґ|д}}}}"))

    def test_the_state_of_an_answer(self):
        one = case("read", ["5"])
        for answer, state in (
                ({"value": "5"}, trees.SAME), ({"value": "6"}, trees.OTHER),
                ({"failed": "x"}, trees.FAILED), ({"cannot": "read"}, trees.CANNOT),
                ({"failed": "x", "by": "program"}, trees.ADAPTER), ({"slow": True}, trees.SLOW)):
            self.assertEqual(runs.state_of(one, answer), state)

    def test_an_answer_of_another_form_is_none(self):
        for one, given in ((case("read", ["5"]), 5), (case("tables", []), "a"),
                           (case("lists", [["ul", 1, "а"]]), [["ul"]]), (case("change", ["a"]), None)):
            self.assertFalse(runs.is_answer(one, {runs.KEYS[one["row"]]: given}))
        self.assertTrue(runs.is_answer(case("read", ["5"]), {"value": None}))


class OfTheTables(unittest.TestCase):
    CASES = [{"id": f"run/{row}-{n}", "row": row} for row in ("tree", "read") for n in (1, 2)]

    def test_the_counts_leave_out_what_did_not_run(self):
        states = {"tree-1": "same", "tree-2": "adapter", "read-1": "cannot", "read-2": "cannot"}
        one = {"name": "A", "probes": runs.by_probe(
            {f"run/{id_}": state for id_, state in states.items()})}
        other = {"name": "B", "probes": {"probe/html-1": "same"}}
        text = "\n".join(overview.runs_section(self.CASES, runs.WANTED, [one, other]))
        for line in ("| Parser | a tree | a value |", "| A | 1 of 1 | – |", "| `run-tree-2` | our program failed |"):
            self.assertIn(line, text)
        self.assertNotIn("| B |", text)

    def test_the_answers_of_mediawiki4s_are_judged_by_the_same_code(self):
        some = [case("read", ["5"])]
        self.assertEqual(runs.own_states(some, [{"id": "run/read-1", "value": "5"}]),
                         {"run/read-1": trees.SAME})
        with self.assertRaisesRegex(Refused, "write our answers again"):
            runs.own_states(some, [])


class Results(unittest.TestCase):
    def test_each_program_has_one_and_there_is_no_other(self):
        some = [case("read", ["5"])]
        written = "\n".join(runs.result(some, {"run/read-1": {"value": "5"}}, "# program 1")) + "\n"
        with tempfile.TemporaryDirectory() as folder:
            folder = pathlib.Path(folder)
            (folder / "runs-a-1.tsv").write_text(written, encoding="utf-8")
            self.assertEqual(runs.results(folder, {"a-1": "# program 1"}, some),
                             {"a-1": {"run/read-1": trees.SAME}})
            for heads, why in (({}, "of no program"), ({"a-1": "# program 2"}, "another program"),
                               ({"a-1": "# program 1", "b-1": "# program 1"}, "not there")):
                with self.assertRaisesRegex(Refused, why):
                    runs.results(folder, heads, some)


class Probes(unittest.TestCase):
    def setUp(self):
        self.cases, self.answers = runs.cases(), runs.lines(runs.ANSWERED)

    def test_the_right_answers_are_those_of_mediawiki(self):
        runs.check(self.cases, self.answers)

    def test_another_right_answer_is_refused_in_every_row(self):
        for row, other in (("tree", [["template", "Інша", None]]), ("tables", [[["інша"]]]),
                           ("lists", [["ul", 1, "інший"]]), ("read", ["інше"])):
            place = next(at for at, one in enumerate(self.cases) if one["row"] == row)
            changed = {**self.cases[place], "expect": other}
            answers = [{**one, "case": runs.digest(changed)} if at == place else one
                       for at, one in enumerate(self.answers)]
            some = [changed if at == place else one for at, one in enumerate(self.cases)]
            with self.assertRaisesRegex(Refused, "MediaWiki has another answer"):
                runs.check(some, answers)

    def test_a_link_to_a_page_whose_name_only_begins_so_is_refused(self):
        place = next(at for at, one in enumerate(self.cases) if one["id"] == "run/tree-13")
        changed = {**self.cases[place], "expect": [
            [kind, name[:1] if kind == "link" else name, parent]
            for kind, name, parent in self.cases[place]["expect"]]}
        answers = [{**self.answers[place], "case": runs.digest(changed)}]
        with self.assertRaisesRegex(Refused, "MediaWiki has another answer"):
            runs.check([changed], answers)

    def test_an_answer_to_another_probe_is_refused(self):
        some = [{**self.cases[0], "text": "інша"}, *self.cases[1:]]
        with self.assertRaisesRegex(Refused, "ask MediaWiki again"):
            runs.check(some, self.answers)


if __name__ == "__main__":
    unittest.main()
