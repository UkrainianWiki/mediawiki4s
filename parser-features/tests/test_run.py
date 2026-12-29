"""Tests of run.py with made-up adapters, small Python programs. No network and no Docker."""

import collections
import json
import pathlib
import subprocess
import sys
import tempfile
import textwrap
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import make  # noqa: E402
import run  # noqa: E402

START = """
import json, os, sys, time
def say(**answer):
    print(json.dumps(answer), flush=True)
site = json.loads(sys.stdin.readline())["site"]
"""


def case(number, text="{{uc:b}}", expected="B", **more):
    return {"id": f"a-{number}", "kind": "call", "name": "uc", "title": "Zz", "text": text,
            "pages": {}, "expected": expected, "control": False, **more}


class Adapters(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.started = 0

    def asked(self, body, cases, seconds=5.0, ready='say(ready="1.0")'):
        path = pathlib.Path(self.folder.name) / "adapter.py"
        path.write_text(START + ready + "\nfor line in sys.stdin:\n    case = json.loads(line)\n"
                        + textwrap.indent(textwrap.dedent(body), "    "), encoding="utf-8")

        def start():
            self.started += 1
            return run.Program([sys.executable, "-I", str(path)], subprocess.DEVNULL)
        answers = run.answers_of(start, {"site": {"lang": "uk"}, "entities": []}, cases,
                                 run.Limits(start=20.0, case=seconds), "1.0")
        return [run.state_of(one, answers[one["id"]]) for one in cases], answers

    def test_right_and_wrong(self):
        states, _ = self.asked("""
            say(id=case["id"], text="B" if case["id"] == "a-1" else "C")
            """, [case(1), case(2)])
        self.assertEqual(states, ["same", "other"])
        self.assertEqual(self.started, 1)

    def test_what_a_case_is_asked_with(self):
        _, answers = self.asked("""
            say(id=case["id"], text=json.dumps([site, sorted(case), case["want"]]))
            """, [case(1)])
        self.assertEqual(json.loads(answers["a-1"]["text"]), [
            {"lang": "uk"}, ["id", "pages", "text", "title", "want"], "text"])

    def test_a_failure_is_no_empty_answer(self):
        states, _ = self.asked("""
            say(id=case["id"], failed="ValueError")
            """, [case(1, expected="")])
        self.assertEqual(states, ["failed"])

    def test_one_that_dies_is_asked_again_alone_and_the_others_still(self):
        states, answers = self.asked("""
            if case["id"] == "a-2":
                os._exit(3)
            say(id=case["id"], text="B")
            """, [case(1), case(2), case(3)])
        self.assertEqual(states, ["same", "failed", "same"])
        self.assertIn("died", answers["a-2"]["failed"])
        # At first, after the death, and for the second case alone.
        self.assertEqual(self.started, 3)

    def test_one_that_dies_only_after_others(self):
        states, _ = self.asked("""
            seen = globals().setdefault("seen", [])
            seen.append(1)
            if len(seen) == 2:
                os._exit(3)
            say(id=case["id"], text="B")
            """, [case(1), case(2)])
        self.assertEqual(states, ["same", "same"])

    def test_one_that_sleeps(self):
        states, _ = self.asked("""
            if case["id"] == "a-1":
                time.sleep(60)
            say(id=case["id"], text="B")
            """, [case(1), case(2)], seconds=0.7)
        self.assertEqual(states, ["slow", "same"])

    def test_one_that_answers_twice(self):
        with self.assertRaisesRegex(run.Broken, "a-1"):
            self.asked("""
                say(id=case["id"], text="B")
                say(id=case["id"], text="B")
                """, [case(1), case(2)])

    def test_one_that_answers_the_last_twice(self):
        with self.assertRaisesRegex(run.Broken, "a-1"):
            self.asked("""
                say(id=case["id"], text="B")
                say(id=case["id"], text="B")
                """, [case(1)])

    def test_one_that_answers_never(self):
        states, _ = self.asked("pass", [case(1)], seconds=0.7)
        self.assertEqual(states, ["slow"])

    def test_one_that_writes_beside_its_answers(self):
        states, _ = self.asked("""
            print("a warning")
            print("{}")
            print("[1]")
            say(id=case["id"], text="B")
            """, [case(1), case(2)])
        self.assertEqual(states, ["same", "same"])

    def test_an_answer_without_a_text(self):
        with self.assertRaisesRegex(run.Broken, "a-1"):
            self.asked('say(id=case["id"])', [case(1)])

    def test_another_version(self):
        with self.assertRaisesRegex(run.Broken, "2.0"):
            self.asked("pass", [case(1)], ready='say(ready="2.0")')

    def test_one_that_never_starts(self):
        with self.assertRaisesRegex(run.Broken, "start"):
            self.asked("pass", [case(1)], ready="os._exit(1)")


class States(unittest.TestCase):
    def state(self, expected, text, **more):
        return run.state_of(case(1, expected=expected), {"id": "a-1", "text": text, **more})

    def test_nothing_is_trimmed(self):
        self.assertEqual(self.state("a\n", "a"), "other")
        self.assertEqual(self.state("&#32;a", " a"), "other")

    def test_the_id_of_a_lua_error(self):
        error = '<span class="scribunto-error mw-scribunto-error-{}">'
        self.assertEqual(self.state(error.format("0a1b2c3d"), error.format("ffffffff")), "same")
        self.assertEqual(self.state(error.format("0a1b2c3d"), error.format("")), "other")

    def test_a_tag_that_was_made_where_mediawiki_leaves_its_mark(self):
        mark = "x\x7f'\"`UNIQ--ref-00000005-QINU`\"'\x7fy"
        self.assertEqual(self.state(mark, "x<ref name=a>b</ref>y"), "same")
        self.assertEqual(self.state(mark, "x<ref/>y"), "same")
        self.assertEqual(self.state(mark, mark), "same")
        self.assertEqual(self.state(mark, "x<nowiki>b</nowiki>y"), "other")
        self.assertEqual(self.state(mark, "x<ref>b</ref><ref>c</ref>y"), "other")
        self.assertEqual(self.state(mark, "xy"), "other")


class Addresses(unittest.TestCase):
    SITE = {"query": {"general": {"lang": "uk", "server": "https://wiki.example.org",
                                  "servername": "wiki.example.org"}}}

    def text(self, text, host="{language}.wikipedia.org"):
        return run.at_our_address({"id": "a", "text": text}, self.SITE, host)["text"]

    def test_the_address_that_a_parser_has_built_in_is_read_as_the_wiki_s(self):
        self.assertEqual(self.text("//uk.wikipedia.org/wiki/A uk.wikipedia.org"),
                         "https://wiki.example.org/wiki/A wiki.example.org")
        self.assertEqual(self.text("https://uk.wikipedia.org/w"), "https://wiki.example.org/w")

    def test_other_addresses_stay(self):
        self.assertEqual(self.text("//de.wikipedia.org uk.wikipedia.org.example"),
                         "//de.wikipedia.org uk.wikipedia.org.example")
        self.assertEqual(self.text("//uk.wikipedia.org", None), "//uk.wikipedia.org")

    def test_an_answer_without_a_text_stays(self):
        self.assertEqual(run.at_our_address({"failed": "x"}, self.SITE, "a.org"), {"failed": "x"})


class Results(unittest.TestCase):
    def test_who_lacks_modules_lacks_their_items_too(self):
        some = [case(1, name="mw.wikibase"), case(2, name="lc")]
        answers = {one["id"]: {"id": one["id"], "text": "x", "lacks": ["invoke"]} for one in some}
        lines = run.result(some, answers)[1:]
        self.assertEqual(["yes", ""], [line.split("\t")[3] for line in lines])

    def test_a_line_a_case(self):
        cases = [case(1), case(2, name="tag")]
        answers = {"a-1": {"id": "a-1", "text": "B"},
                   "a-2": {"id": "a-2", "text": "x", "lacks": ["tag", "other"]}}
        lines = run.result(cases, answers)
        self.assertEqual(lines[0], "id\tcase\tstate\tlacks")
        self.assertEqual(lines[1], f"a-1\t{run.digest(cases[0])}\tsame\t")
        self.assertEqual(lines[2], f"a-2\t{run.digest(cases[1])}\tother\tyes")

    def test_a_changed_case_has_another_digest(self):
        one = run.digest(case(1))
        self.assertEqual(len(one), 8)
        for changed in (case(1, text="x"), case(1, expected="x"), case(1, pages={"A": "b"}),
                        case(1, title="Yy")):
            self.assertNotEqual(run.digest(changed), one)
        self.assertEqual(run.digest(case(1, name="other")), one)


class Cases(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.sets = run.case_sets()

    def test_the_sets(self):
        self.assertEqual(list(self.sets), ["names", "uk", "en", "expansions", "expansions-en",
                                           "modules", "items"])
        for some in self.sets.values():
            self.assertGreater(len(some.cases), 0)
            self.assertIn("general", some.site["query"])
            self.assertTrue(all(one["kind"] in ("call", "library") for one in some.cases))
        self.assertGreater(len(self.sets["items"].entities), 100)
        self.assertEqual(self.sets["names"].entities, [])

    def test_a_title_is_given_as_the_wiki_writes_it(self):
        """A dump has no page `istanbul`, and MediaWiki itself has made it `Istanbul`."""
        titles = {one["title"] for some in self.sets.values() for one in some.cases}
        self.assertIn("Istanbul", titles)
        self.assertIn("Isparta", titles)
        self.assertIn("ქართული", titles)
        self.assertIn("Категорія:Istanbul", titles)
        self.assertIn("Category:Istanbul", titles)
        self.assertIn("ExampleWiki:Зразок сторінки/Частина один", titles)
        self.assertNotIn("istanbul", titles)

    def test_an_id_is_there_once(self):
        ids = [one["id"] for some in self.sets.values() for one in some.cases]
        self.assertEqual(len(ids), len(set(ids)))

    def test_a_control_is_a_call_that_mediawiki_leaves(self):
        by_id = {one["id"]: one for some in self.sets.values() for one in some.cases}
        self.assertTrue(any(one["control"] for one in by_id.values()))
        for one in by_id.values():
            if one["control"]:
                self.assertTrue(one["expected"] == "" or "{{" in one["expected"]
                                or "[[:" in one["expected"], one["id"])

    def test_our_own_answers_come_out_as_on_the_page(self):
        """The harness finds as many of ours right for each name as the tests of our modules do,
        whose counts the page has."""
        ours = run.our_answers()
        right = collections.Counter()
        for of, some in self.sets.items():
            for one in some.cases:
                answer = ours[one["id"]]
                right[of, one["name"]] += \
                    run.state_of(one, answer) == "same" and one["name"] not in answer["lacks"]
        sets = {source: of for of, source, _ in run.SAVED_SETS}
        for count in make.lines(run.ANSWERS / "saved.jsonl"):
            if count["from"] in sets and count["kind"] != "tag":
                self.assertEqual(right[sets[count["from"]], count["name"]], count["same"], count)
        for answer in make.lines(run.ANSWERS / "ours.jsonl"):
            one = {case["id"]: case for case in self.sets["names"].cases}.get(
                f"names/{answer['id']}")
            if one:
                self.assertEqual(run.state_of(one, ours[one["id"]]) == "same", answer["same"])


if __name__ == "__main__":
    unittest.main()
