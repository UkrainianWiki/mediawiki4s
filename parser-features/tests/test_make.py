"""Tests of make.py on made-up answers. No network."""

import json
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import make  # noqa: E402


def row(name, kind="call", group="Text", wikis=("firstwiki",)):
    return {"kind": kind, "name": name, "as": [], "group": group, "wikis": list(wikis)}


def asked(name, number, judged=True, kind="call"):
    return {"id": f"{kind}-{name}-{number}", "kind": kind, "name": name, "judged": judged,
            "text": "{{x}}"}


def ours(case, same=None, problems=(), **more):
    answer = {"id": case["id"], "problems": list(problems), **more}
    return answer if same is None else {**answer, "same": same}


def state(answers, saved=(), judged=True):
    """The state of the name `a`, whose cases our answers are `(same, problems)`."""
    cases = [asked("a", n, judged) for n, _ in enumerate(answers)]
    given = [ours(case, *answer) for case, answer in zip(cases, answers)]
    return make.states([row("a")], cases, given, list(saved))[0]


SAME = (True,)
TOLD = (False, ["NoFunction:a"])
SILENT = (False,)


def count(same=0, told=0, silent=(), name="a"):
    return {"from": "x", "kind": "call", "name": name, "same": same, "told": told,
            "silent": list(silent), "problems": ["NoTag:z"] if told else []}


class States(unittest.TestCase):
    def test_all_the_same(self):
        self.assertEqual(state([SAME] * 3)["state"], "yes")

    def test_some_the_same(self):
        found = state([SAME, TOLD, SAME])
        self.assertEqual((found["state"], found["same"], found["cases"]), ("partly", 2, 3))
        self.assertEqual(found["silent"], [])

    def test_none_the_same(self):
        found = state([TOLD] * 3)
        self.assertEqual((found["state"], found["problems"]), ("no", ["NoFunction:a"]))

    def test_two_cases_are_too_few(self):
        self.assertEqual(state([SAME, SAME])["state"], "not measured")

    def test_a_silent_case_is_named(self):
        found = state([SAME, SILENT, SAME])
        self.assertEqual((found["state"], found["silent"]), ("partly", ["call-a-1"]))

    def test_a_silent_case_is_named_with_two_cases_too(self):
        self.assertEqual(state([SAME, SILENT])["silent"], ["call-a-1"])

    def test_a_case_that_fails_is_silent(self):
        case = asked("a", 0)
        found = make.states([row("a")], [case], [{"id": case["id"], "failed": "x"}], [])[0]
        self.assertEqual(found["silent"], [case["id"]])

    def test_no_judge(self):
        self.assertEqual(state([(None, ["NoFunction:a"])], judged=False)["state"], "no, says so")
        self.assertEqual(state([(None, [])], judged=False)["state"], "not measured")

    def test_no_case(self):
        self.assertEqual(state([])["state"], "not measured")

    def test_saved_cases_count(self):
        found = state([SAME], [count(same=2), count(told=1), count(same=9, name="b")])
        self.assertEqual((found["state"], found["same"], found["cases"]), ("partly", 3, 4))
        self.assertEqual(found["problems"], ["NoTag:z"])
        self.assertEqual(state([], [count(same=3, silent=["z"])])["silent"], ["z"])

    def test_an_answer_that_is_missing_is_refused(self):
        with self.assertRaises(make.Refused):
            make.states([row("a")], [asked("a", 0)], [], [])


class Languages(unittest.TestCase):
    def test_a_language_that_we_lack_beside_one_that_we_have(self):
        cases = [asked("a", n) for n in range(2)]
        lines = [
            {"language": "uk", **ours(cases[0], True)},
            {"language": "uk", **ours(cases[1], True)},
            {"language": "de", **ours(cases[0], True)},
            {"language": "de", **ours(cases[1], False, ["NoLanguage:de"])},
        ]
        found = make.languages({"uk": cases, "de": cases}, lines)
        self.assertEqual(
            {language: found["a"][language]["state"] for language in ("uk", "de")},
            {"uk": "yes", "de": "partly"},
        )
        self.assertEqual(found["a"]["de"]["silent"], [])

    def test_a_silent_one(self):
        case = asked("a", 0)
        found = make.languages({"tr": [case]}, [{"language": "tr", **ours(case, False)}])
        self.assertEqual((found["a"]["tr"]["state"], found["a"]["tr"]["silent"]),
                         ("no", ["call-a-0"]))


class Documents(unittest.TestCase):
    def test_check_fails_when_a_document_was_changed(self):
        with tempfile.TemporaryDirectory() as folder:
            docs = pathlib.Path(folder)
            made = make.documents()
            make.write(docs, made)
            self.assertEqual(make.stale(docs, made), [])
            page = docs / "parser-features.md"
            page.write_text(page.read_text(encoding="utf-8") + "x", encoding="utf-8")
            self.assertEqual(make.stale(docs, made), ["parser-features.md"])
            (docs / "parser-features.json").unlink()
            self.assertEqual(len(make.stale(docs, made)), 2)

    def test_the_json_has_every_name_once(self):
        told = json.loads(make.documents()["parser-features.json"])
        names = json.loads((make.HERE / "names.json").read_text(encoding="utf-8"))["names"]
        self.assertEqual([(r["kind"], r["name"]) for r in told["names"]],
                         [(r["kind"], r["name"]) for r in names])

    def test_a_bar_in_a_cell_does_not_end_it(self):
        self.assertEqual(make.cell("a|b"), "a\\|b")


if __name__ == "__main__":
    unittest.main()
