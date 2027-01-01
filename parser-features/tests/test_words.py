"""Tests of words.py: what a parser that gives no expanded text shows, counted by its words."""

import json
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
import official  # noqa: E402
import run  # noqa: E402
import words  # noqa: E402
from common import NO, NOT_MEASURED, TELLS_NOTHING, PARTLY, YES, Refused  # noqa: E402

def case(number, name="pagename", expected="А", text="{{PAGENAME}}", control=False):
    return {"id": f"names/call-{name}-{number}", "kind": "call", "name": name, "title": "А",
            "text": text, "pages": {}, "expected": expected, "control": control, "language": "uk"}


class State(unittest.TestCase):
    def test_a_case_is_right_by_the_words_of_its_page(self):
        def state(expected, **answer):
            return words.state_of(case(1, expected=expected), answer)
        self.assertEqual(state("<p>А</p>", html="<p><a href='x'>А</a>\n</p>"), "same")
        self.assertEqual(state("А", plain="А\n"), "same")
        self.assertEqual(state("<b>А</b>", plain="<b>А</b>"), "other")
        self.assertEqual(state("&lt;b>А", plain="<b>А"), "same")
        self.assertEqual(state("А", html="<p>Б</p>"), "other")
        self.assertEqual(state("", html=""), "same")
        # The mark of a list shows as no letter, and one in the text does.
        page = "<p>x</p><ul><li>a</li></ul>"
        self.assertEqual(state(page, html=page), "same")
        self.assertEqual(state(page, html="<p>x * a</p>"), "other")
        self.assertEqual(state("<p>x * a</p>", html="<p>x * a</p>"), "same")
        self.assertEqual(state("А", failed="x"), "failed")
        self.assertEqual(state("А", failed="x", by="adapter"), "adapter")
        self.assertEqual(state("А", failed="slow", slow=True), "slow")

    def test_an_official_test_is_right_by_the_words_of_its_own_html(self):
        def state(own, **answer):
            return words.test_state({"id": "official/a/b/1", "html": own}, answer)
        self.assertEqual(state("<ul><li>no</li></ul>", html="<li>no"), official.PASSED)
        self.assertEqual(state("<p>&lt;DEF&gt;</p>", plain="<DEF>"), official.PASSED)
        self.assertEqual(state("<p>а</p>", html="<p>б</p>"), official.FAILED)
        # Who lacks the function and leaves nothing shows nothing.
        self.assertEqual(state("", html=""), official.FAILED)
        self.assertEqual(state("<p>а</p>", failed="x"), official.FAILED)
        self.assertEqual(state("<p>а</p>", failed="slow", slow=True), official.SLOW)
        self.assertEqual(state("<p>а</p>", failed="x", by="adapter"), "unknown")


class Asked(unittest.TestCase):
    ABOUT = {"name": "P", "makes": ["html"]}

    def test_the_cases_of_functions_and_variables_each_for_its_page(self):
        probe = {"id": "probe/a-1"}
        some = [case(1), case(2, name="invoke"), case(3, name="mw.wikibase"), probe]
        found = words.asked(self.ABOUT, some, {case(1)["id"]: "<p>А</p>"})
        self.assertEqual([(one["id"], one["as"], one["expected"]) for one in found],
                         [("names/call-pagename-1", "html", "<p>А</p>")])
        self.assertEqual(words.asked({"makes": ["plain"]}, some,
                                     {case(1)["id"]: ""})[0]["as"], "plain")

    def test_pages_of_other_cases_are_refused(self):
        some = [case(1), case(2, name="invoke")]
        answer = {"id": case(1)["id"], "case": words.digest(case(1)), "html": "<p>А</p>"}
        self.assertEqual(words.pages(some, [answer]), {case(1)["id"]: "<p>А</p>"})
        for cases, answers in ((some, []), ([case(1, text="x")], [answer]), ([], [answer])):
            with self.assertRaisesRegex(Refused, "words.py judge"):
                words.pages(cases, answers)

    def test_who_gives_an_expanded_text_is_not_asked(self):
        with self.assertRaisesRegex(Refused, "P gives its expanded text"):
            words.asked({"name": "P", "makes": ["text"]}, [case(1)], {})


class Results(unittest.TestCase):
    """What becomes of a run: a count for each name, by the rules for all."""

    def cells(self, *states):
        return {case(n)["id"]: (state, "") for n, state in enumerate(states)}

    def names(self, some, cells):
        found = words.of_names(some, cells, {"pagename": "Titles"}, [])
        return found["names"], found["cases"]

    def test_a_name_has_its_state_and_how_many_cases_are_right(self):
        some, key = [case(n) for n in range(4)], ("call", "pagename")
        self.assertEqual(self.names(some, self.cells("same", "other", "other", "other")),
                         ({key: PARTLY}, {key: (1, 4)}))
        self.assertEqual(self.names(some, self.cells(*["same"] * 4))[0], {key: YES})
        self.assertEqual(self.names(some, self.cells(*["slow"] * 4))[0], {key: NO})

    def test_an_empty_answer_shows_nothing_and_a_control_does_not_count(self):
        some, key = [case(n, expected="") for n in range(4)], ("call", "pagename")
        self.assertEqual(self.names(some, self.cells("same", "other", "other", "other"))[0],
                         {key: NO})
        self.assertEqual(self.names(some, self.cells(*["same"] * 4))[0], {key: NOT_MEASURED})
        some = [*(case(n) for n in range(3)), case(3, control=True)]
        self.assertEqual(self.names(some, self.cells("same", "same", "other", "other"))[1],
                         {key: (2, 3)})

    def test_a_result_of_another_version_or_adapter_is_refused(self):
        with tempfile.TemporaryDirectory() as folder:
            place = pathlib.Path(folder)
            some, shown = [case(1)], {case(1)["id"]: "<p>А</p>"}
            about = {"name": "P", "version": "1", "makes": ["html"]}
            written = run.result(words.asked(about, some, shown), {some[0]["id"]: {"html": "А"}}, "# a",
                                 lambda one, answer: "same")
            (place / "words-p-1.tsv").write_text("\n".join(written) + "\n", encoding="utf-8")
            read = words.cells(place, "p", about, some, "# a", shown)
            self.assertEqual(read, {some[0]["id"]: ("same", "")})
            with self.assertRaisesRegex(Refused, "run.py p --words all"):
                words.cells(place, "p", about, some, "# b", shown)
            self.assertIsNone(words.cells(place, "q", about, some, "# a", shown))
            words.check_known(place, {"words-p-1.tsv"})
            with self.assertRaisesRegex(Refused, "words-p-1.tsv"):
                words.check_known(place, set())


if __name__ == "__main__":
    unittest.main()
