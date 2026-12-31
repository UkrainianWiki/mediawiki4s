"""Tests of official.py with made-up suites. No network, no Docker, no Lua."""

import contextlib
import hashlib
import io
import json
import pathlib
import re
import sys
import tarfile
import tempfile
import unittest
from unittest import mock

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
import official  # noqa: E402
from common import Refused  # noqa: E402

SUITE_FILES = (HERE.parent.parent / "wikitext/core/src/test/scala/ua/org/wikimedia/mediawiki4s"
               / "wikitext/suites/SuiteFiles.scala")

TESTS = {"MadeUpTests.lua": b"return 1", "TestFramework.lua": b"return 2",
         "Data.json": b"{}", "Other.php": b"<?php"}


def packed(files, root):
    """The files as an archive of a site."""
    out = io.BytesIO()
    with tarfile.open(fileobj=out, mode="w:gz") as archive:
        for path, text in files.items():
            one = tarfile.TarInfo(root + path)
            one.size = len(text)
            archive.addfile(one, io.BytesIO(text))
    return out.getvalue()


def suite(**more):
    fields = {"name": "made-up", "version": "1", "url": "https://example.org/made-up.tar.gz",
              "root": "made-up-1/", "sha256": official.hash_of(TESTS), "kind": "modules",
              "about": "https://example.org/", "files": {
                  "MadeUp": {"tests": 3, "site": "en", "title": "Main Page",
                             "pages": ["Data.json"]}}}
    return official.Suite(**{**fields, **more})


SITES = {"en": {"pages": {"A page": "its text"}}, "en-ja": {"like": "en", "options": {"language": "ja"}}}


class Files(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.cache = pathlib.Path(folder.name)

    def test_they_are_downloaded_once(self):
        asked = []

        def fetch(url):
            asked.append(url)
            return packed(TESTS, "made-up-1/")
        for _ in range(2):
            self.assertEqual(official.files_of(suite(), self.cache, fetch), TESTS)
        self.assertEqual(asked, ["https://example.org/made-up.tar.gz"])

    def test_an_archive_that_changed_is_refused(self):
        changed = packed({**TESTS, "MadeUpTests.lua": b"return 3"}, "made-up-1/")
        with self.assertRaisesRegex(Refused, "made-up"):
            official.files_of(suite(), self.cache, lambda _: changed)
        self.assertEqual(list(self.cache.iterdir()), [])

    def test_kept_files_that_changed_are_downloaded_again(self):
        official.files_of(suite(), self.cache, lambda _: packed(TESTS, "made-up-1/"))
        (self.cache / "made-up-1" / "MadeUpTests.lua").write_bytes(b"other")
        again = official.files_of(suite(), self.cache, lambda _: packed(TESTS, "made-up-1/"))
        self.assertEqual(again, TESTS)

    def test_files_that_another_writer_puts_there_meanwhile_stay(self):
        place = self.cache / "made-up-1"

        def fetch(_):
            place.mkdir()
            (place / "MadeUpTests.lua").write_bytes(b"of the other")
            return packed(TESTS, "made-up-1/")
        # As if the other came after the look.
        with mock.patch.object(pathlib.Path, "exists", return_value=False):
            self.assertEqual(official.files_of(suite(), self.cache, fetch), TESTS)
        self.assertEqual((place / "MadeUpTests.lua").read_bytes(), b"of the other")
        self.assertEqual(list(self.cache.iterdir()), [place])

    def test_files_that_another_writer_takes_away_meanwhile_are_written(self):
        with mock.patch.object(pathlib.Path, "exists", return_value=True):
            official.files_of(suite(), self.cache, lambda _: packed(TESTS, "made-up-1/"))
        self.assertEqual((self.cache / "made-up-1" / "Data.json").read_bytes(), b"{}")

    def test_a_path_that_leaves_the_folder_is_refused(self):
        with self.assertRaisesRegex(Refused, "leaves"):
            official.files_of(suite(), self.cache,
                              lambda _: packed({"../x": b""}, "made-up-1/"))

    def test_the_pins_are_those_of_the_scala_tests(self):
        scala = SUITE_FILES.read_text(encoding="utf-8")
        for one in official.pinned().values():
            with self.subTest(one.name):
                place = scala.index(f'name = "{one.name}"')
                block = scala[place:scala.index("\n  )", place)]
                self.assertIn(f'"{one.sha256}"', block)
                self.assertIn(f'"{one.version}"', block)
                self.assertIn(one.version, one.url + one.name + "5.1")


class KeepJudged(unittest.TestCase):
    def test_answers_that_are_refused_change_no_file(self):
        with tempfile.TemporaryDirectory() as name:
            folder = pathlib.Path(name)
            (folder / "siteinfo.jsonl").write_text("as it was", encoding="utf-8")
            (folder / "left-out.tsv").write_text("id\treason\n", encoding="utf-8")
            (folder / "answers.jsonl").write_text('{"site": "en"}\n', encoding="utf-8")
            some = official.cases(suite(), TESTS, "the driver", SITES)
            with (mock.patch.multiple(official, OFFICIAL=folder, RESULTS=folder,
                                      sites=lambda: SITES,
                                      all_cases=lambda: {"made-up": some}),
                  self.assertRaises(Refused)):
                official.keep_judged(folder / "answers.jsonl")
            self.assertEqual((folder / "siteinfo.jsonl").read_text(encoding="utf-8"), "as it was")


class Cases(unittest.TestCase):
    def cases(self, **more):
        return official.cases(suite(**more), TESTS, "the driver", SITES)

    def test_a_test_is_a_case_with_a_steady_id(self):
        found = self.cases()
        self.assertEqual([case["id"] for case in found], [
            "official/made-up/MadeUp/load", *(f"official/made-up/MadeUp/{n}" for n in (1, 2, 3))])
        self.assertEqual(found, self.cases())

    def test_its_pages_are_the_wiki_s_and_the_modules_it_needs(self):
        self.assertEqual(self.cases()[1]["pages"], {
            "A page": "its text", "Module:TestFramework": "return 2", "Module:MadeUpTests": "return 1",
            "Module:Data.json": "{}", "Module:OfficialDriver": "the driver"})

    def test_the_token_stands_nowhere_in_what_a_parser_is_given(self):
        for case in self.cases():
            given = json.dumps([case["id"], case["title"], case["text"], case["pages"]])
            self.assertNotIn(case["token"], given)
        self.assertEqual(len({case["token"] for case in self.cases()}), 4)

    def test_the_two_halves_of_the_token_are_told_the_other_way_round(self):
        case = self.cases()[1]
        halves = re.search(r"\|(\w+)\|(\w+)\|", case["text"][case["text"].index("|1|") + 2:])
        self.assertEqual(halves[2] + halves[1], case["token"])

    def test_a_file_that_the_suite_lacks_is_refused(self):
        with self.assertRaisesRegex(Refused, "NoneTests.lua"):
            self.cases(files={"None": {"tests": 1, "site": "en", "title": "Main Page"}})

    def test_a_changed_page_changes_the_hash_of_the_case(self):
        case = self.cases()[1]
        other = {**case, "pages": {**case["pages"], "A page": "another text"}}
        self.assertNotEqual(official.digest(case), official.digest(other))
        self.assertNotEqual(official.digest(case), official.digest({**case, "site": "en-ja"}))


class Passed(unittest.TestCase):
    def setUp(self):
        self.case = official.cases(suite(), TESTS, "the driver", SITES)[1]
        self.token = self.case["token"]

    def test_only_the_token_alone_passes(self):
        self.assertTrue(official.passed({"text": self.token}, self.token))
        self.assertTrue(official.passed({"text": f"{self.token}\n"}, self.token))
        for text in ("", self.case["text"], f"error: {self.token}", "failed: 1 is not 2",
                     f'<strong class="error">{self.token}</strong>', self.token * 2):
            self.assertFalse(official.passed({"text": text}, self.token), text)

    def test_no_answer_is_no_pass(self):
        self.assertFalse(official.passed({"failed": self.token}, self.token))
        self.assertFalse(official.passed({"text": self.token, "failed": "x"}, self.token))


PARSER_TESTS = """!! Version 2
# a remark
!! functionhooks
time
!! endfunctionhooks

!! article
File:A.jpg
!! text
two
lines
!! endarticle

!! test
A name
!! wikitext
{{#if:x|

y}}
!! html
<p>y
</p>
!! end

!! test
In Japanese
!! options
language=ja
!! wikitext
b
!! html

!!end
"""


class ParserTests(unittest.TestCase):
    def cases(self, text=PARSER_TESTS):
        files = {"some.txt": text.encode()}
        return official.cases(suite(kind="parser tests", files={
            "some": {"tests": 2, "site": "en", "title": "Parser test"}}), files, "", SITES)

    def test_a_test_is_its_wikitext_and_the_page_to_get(self):
        first, second = self.cases()
        self.assertEqual(first["id"], "official/made-up/some/1")
        self.assertEqual(first["text"], "{{#if:x|\n\ny}}")
        self.assertEqual(first["html"], "<p>y\n</p>")
        self.assertEqual(first["pages"], {"A page": "its text", "File:A.jpg": "two\nlines"})
        self.assertEqual(second["html"], "")

    def test_the_options_choose_the_wiki(self):
        self.assertEqual([case["site"] for case in self.cases()], ["en", "en-ja"])
        with self.assertRaisesRegex(Refused, "language=nl"):
            self.cases(PARSER_TESTS.replace("language=ja", "language=nl"))

    def test_what_is_not_known_is_refused(self):
        with self.assertRaisesRegex(Refused, "metadata"):
            self.cases(PARSER_TESTS.replace("!! options", "!! metadata"))
        with self.assertRaisesRegex(Refused, "2"):
            self.cases(PARSER_TESTS.replace("!! test\nA name", "!! test\nA name\n!! end\n!! test\nB"))


class Cut(unittest.TestCase):
    def test_lines_go_and_the_others_keep_their_numbers(self):
        files = {"calls.lua": b"a\nb\nc\nd\n"}
        cuts = [official.Cut("calls", 2, 3, "needs b")]
        made = official.cases(suite(kind="files", files={
            "calls": {"site": "en", "title": "Main Page"}}), files, "", SITES, cuts)
        self.assertEqual([case["id"] for case in made], ["official/made-up/calls"])
        self.assertEqual(made[0]["pages"]["Module:LuaTest"], "a\n\n\nd\n")

    def test_bytes_that_no_page_can_have_become_their_numbers(self):
        made = official.cases(suite(kind="files", files={
            "calls": {"site": "en", "title": "Main Page"}}), {"calls.lua": b"x = '\xe1'"}, "", SITES, [])
        self.assertEqual(made[0]["pages"]["Module:LuaTest"], "x = '\\225'")


def told(case, *texts, **more):
    return [{"id": case["id"], "expanded": text, **more} for text in texts]


class Judged(unittest.TestCase):
    def setUp(self):
        self.cases = official.cases(suite(files={"MadeUp": {
            "tests": 20, "site": "en", "title": "Main Page"}}), TESTS, "the driver", SITES)
        self.answers = [one for case in self.cases for one in told(case, *[case["token"]] * 2)]

    def with_answers(self, number, *texts):
        self.answers[2 * number:2 * number + 2] = told(self.cases[number], *texts)

    def test_what_mediawiki_passes(self):
        found = official.judged(self.cases, self.answers, {})
        self.assertEqual({one.state for one in found.values()}, {"passed"})
        self.assertEqual(found["official/made-up/MadeUp/1"].case, official.digest(self.cases[1]))

    def test_what_it_fails_needs_a_reason(self):
        self.with_answers(3, "failed: x", "failed: x")
        with self.assertRaisesRegex(Refused, "MadeUp/3"):
            official.judged(self.cases, self.answers, {})
        found = official.judged(self.cases, self.answers, {"official/made-up/MadeUp/3": "why"})
        self.assertEqual(found["official/made-up/MadeUp/3"].state, "failed")

    def test_another_state_the_second_time_is_told_apart(self):
        self.with_answers(3, self.cases[3]["token"], "failed: x")
        found = official.judged(self.cases, self.answers, {"official/made-up/MadeUp/3": "why"})
        self.assertEqual(found["official/made-up/MadeUp/3"].state, "unsteady")

    def test_a_reason_for_a_test_that_passes_is_refused(self):
        with self.assertRaisesRegex(Refused, "MadeUp/4"):
            official.judged(self.cases, self.answers, {"official/made-up/MadeUp/4": "why"})

    def test_a_missing_answer_is_refused(self):
        with self.assertRaisesRegex(Refused, "MadeUp/20"):
            official.judged(self.cases, self.answers[:-1], {})

    def test_a_file_that_does_not_load_is_refused(self):
        self.with_answers(0, "did not load: x", "did not load: x")
        with self.assertRaisesRegex(Refused, "load"):
            official.judged(self.cases, self.answers, {"official/made-up/MadeUp/load": "why"})

    def test_too_many_failures_are_the_fault_of_the_driver(self):
        for number in (3, 4, 5):
            self.with_answers(number, "", "")
        with self.assertRaisesRegex(Refused, "3 of 20"):
            official.judged(self.cases, self.answers,
                            {f"official/made-up/MadeUp/{n}": "why" for n in (3, 4, 5)})

    def test_a_page_is_judged_by_its_html_and_others_by_its_text(self):
        case = {"id": "official/x/y/1", "title": "", "text": "", "pages": {}, "site": "en",
                "html": "<p>a\n</p>"}
        found = official.judged([case], told(case, "a", "a", html="<p>a\n</p>\n"), {})
        one = found["official/x/y/1"]
        self.assertEqual((one.state, one.answer), ("passed", official.sha(b"a")[:16]))
        self.assertTrue(official.is_passed(case, {"text": "a"}, one.answer))
        self.assertFalse(official.is_passed(case, {"text": "a\n"}, one.answer))
        self.assertFalse(official.is_passed(case, {"failed": "a"}, one.answer))

    def test_a_result_is_read_as_it_was_written(self):
        found = official.judged(self.cases, self.answers, {})
        written = official.written("# x", found)
        self.assertEqual(official.read(written, "# x", "it"), found)
        with self.assertRaisesRegex(Refused, "it was made"):
            official.read(written, "# y", "it")


class Reasons(unittest.TestCase):
    def test_a_line_is_for_a_test_or_for_some_that_stand_together(self):
        self.assertEqual(official.reasons("tests\treason\na/b\tx\na/c/2-4\ty\n"),
                         {"a/b": "x", "a/c/2": "y", "a/c/3": "y", "a/c/4": "y"})


class Parts(unittest.TestCase):
    """The official tests of a row: a suite whole, or some of its tests."""

    def test_a_suite_or_some_of_its_tests(self):
        self.assertEqual(official.part_of("lua"), ("lua", None))
        self.assertEqual(official.part_of("a/B/8-9, a/C/1"), (
            "a", {"official/a/B/8", "official/a/B/9", "official/a/C/1"}))

    def test_of_two_suites_is_refused(self):
        with self.assertRaisesRegex(Refused, "two suites"):
            official.part_of("a/B/1, b/B/1")

    def test_each_test_belongs_to_one_row(self):
        judge = {f"official/a/B/{n}": official.State("", state, "")
                 for n, state in ((1, "passed"), (2, "passed"), (3, "failed"))}
        official.check_parts(["a/B/1", "a/B/2"], judge, ["a"])
        official.check_parts(["a"], judge, ["a"])
        for parts, why in ((["a/B/1"], "a/B/2 is of no row"), ([], "a/B/1 is of no row"),
                           (["a/B/1-2", "a/B/2"], "a/B/2 is of two rows"),
                           (["a", "a/B/2"], "a/B/2 is of two rows"),
                           (["a", "a/B/9"], "no test is official/a/B/9")):
            with self.assertRaisesRegex(Refused, why):
                official.check_parts(parts, judge, ["a"])


class NotRun(unittest.TestCase):
    """Every file of tests is asked, or told with the reason why not."""
    FILES = {"MadeUpTests.lua": b"", "OtherTests.lua": b"", "TestFramework.lua": b"",
             "Data.json": b"", "Helper.lua": b"", "X.php": b""}

    def test_a_file_that_nobody_told_of_is_refused(self):
        with self.assertRaisesRegex(Refused, "made-up/OtherTests.lua is neither run nor"):
            official.check_all_told(suite(), self.FILES, {})
        official.check_all_told(suite(), self.FILES, {"made-up/OtherTests.lua": "a"})

    def test_a_reason_is_for_a_file_that_is_there_and_not_run(self):
        for path in ("made-up/NoneTests.lua", "made-up/MadeUpTests.lua"):
            with self.assertRaisesRegex(Refused, path):
                official.check_all_told(suite(), self.FILES, {
                    "made-up/OtherTests.lua": "a", path: "b"})

    def test_the_files_of_the_other_kinds(self):
        for kind, name in (("files", "a.lua"), ("parser tests", "a.txt")):
            one = suite(kind=kind, files={"a": {}})
            official.check_all_told(one, {name: b"", "sub/c.c": b""}, {})
            with self.assertRaisesRegex(Refused, "neither run nor"):
                official.check_all_told(one, {name: b"", f"b{name[1:]}": b""}, {})

    def test_the_reasons_are_of_suites_that_are_there(self):
        self.assertLessEqual({path.split("/")[0] for path in official.not_run()},
                             official.pinned().keys())


class StateOf(unittest.TestCase):
    def test_what_became_of_an_answer(self):
        case = official.cases(suite(), TESTS, "the driver", SITES)[1]
        for answer, state in [({"text": case["token"]}, "passed"), ({"text": ""}, "failed"),
                              ({"failed": "x"}, "failed"), ({"failed": "x", "slow": True}, "slow"),
                              ({"failed": "x", "by": "adapter"}, "unknown")]:
            self.assertEqual(official.state_of(case, answer, ""), state)


class Share(unittest.TestCase):
    MEDIAWIKI = {f"official/s/F/{n}": official.State("h", "failed" if n == 5 else "passed", "")
                 for n in ("load", 1, 2, 3, 4, 5)}

    def states(self, *states, load="passed"):
        return {"official/s/F/load": official.State("h", load, ""),
                **{f"official/s/F/{n}": official.State("h", state, "")
                   for n, state in enumerate(states, 1)}}

    def test_only_what_mediawiki_passes_counts(self):
        share = official.share("s", self.MEDIAWIKI, self.states("passed", "failed", "slow", "passed"))
        self.assertEqual(share, official.Share(passed=2, of=4, left_out=1, not_loaded=[]))

    def test_a_part_and_each_file_have_shares_of_their_own(self):
        states = self.states("passed", "failed", "slow", "passed")
        some = official.share("s", self.MEDIAWIKI, states, {"official/s/F/1", "official/s/F/3"})
        self.assertEqual(some, official.Share(passed=1, of=2, left_out=0, not_loaded=[]))
        judge = {**self.MEDIAWIKI, "official/s/G/1": official.State("h", "passed", "")}
        own = {**states, "official/s/G/1": official.State("h", "passed", "")}
        self.assertEqual({file: one[:2] for file, one in official.by_file("s", judge, own).items()},
                         {"F": (2, 4), "G": (1, 1)})
        self.assertEqual(official.by_file("s", judge, {}), {})

    def test_a_file_that_did_not_load_is_named(self):
        share = official.share("s", self.MEDIAWIKI, self.states(*["failed"] * 4, load="failed"))
        self.assertEqual((share.passed, share.not_loaded), (0, ["F"]))

    def test_a_parser_without_lua_or_without_a_result_has_no_share(self):
        for state in ("no Lua", "unknown"):
            self.assertEqual(official.share("s", self.MEDIAWIKI, {
                "official/s/F/load": official.State("h", state, "")}), state)
        self.assertEqual(official.share("s", self.MEDIAWIKI, {}), "not measured")

    def test_a_result_with_another_case_or_without_one_is_refused(self):
        states = self.states("passed", "failed", "slow", "passed")
        changed = {**states, "official/s/F/2": official.State("g", "passed", "")}
        with self.assertRaisesRegex(Refused, "F/2"):
            official.share("s", self.MEDIAWIKI, changed)
        del states["official/s/F/4"]
        with self.assertRaisesRegex(Refused, "F/4"):
            official.share("s", self.MEDIAWIKI, states)


if __name__ == "__main__":
    unittest.main()
