"""Tests of run.py with made-up adapters, small Python programs. No network and no Docker."""

import collections
import io
import json
import pathlib
import queue
import subprocess
import sys
import tempfile
import textwrap
import time
import unittest
import unittest.mock

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import make  # noqa: E402
import official  # noqa: E402
import run  # noqa: E402

START = """
import json, os, sys, time
def say(**answer):
    print(json.dumps(answer), flush=True)
site = json.loads(sys.stdin.readline())["site"]
"""


def repository(name):
    """A new folder as one of git, which is asked for the files of an adapter."""
    subprocess.run(["git", "init", "--quiet", name], check=True)
    return pathlib.Path(name)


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

    def official(self, body, seconds=5.0):
        cases = [{"id": f"official/s/F/{n}", "title": "A", "text": f"t{n}", "pages": {},
                  "site": "a" if n != 3 else "b", "token": f"k{n}"} for n in ("load", 1, 2, 3)]
        judge = {one["id"]: official.State(official.digest(one), "passed", "") for one in cases}
        path = pathlib.Path(self.folder.name) / "adapter.py"
        path.write_text(START + 'say(ready="1.0")\nfor line in sys.stdin:\n    case = json.loads(line)\n'
                        '    number = case["id"].rpartition("/")[2]\n'
                        + textwrap.indent(textwrap.dedent(body), "    "), encoding="utf-8")

        def start():
            self.started += 1
            return run.Program([sys.executable, "-I", str(path)], subprocess.DEVNULL)
        wikis = {name: {"site": name, "entities": []} for name in "ab"}
        states, answers = run.official_of(start, wikis, cases, judge,
                                          run.Limits(start=20.0, case=seconds), "1.0")
        return {id_.rpartition("/")[2]: one.state for id_, one in states.items()}, answers

    def test_a_suite_is_asked_on_its_wikis(self):
        states, answers = self.official("""
            say(id=case["id"], text="k" + number if number != "2" else site)
            """)
        self.assertEqual(states, {"load": "passed", "1": "passed", "2": "failed", "3": "passed"})
        self.assertEqual(answers["official/s/F/2"]["text"], "a")
        # For the first case, and for each wiki.
        self.assertEqual(self.started, 3)

    def test_a_suite_that_does_not_load_still_has_all_its_tests(self):
        states, _ = self.official("""
            say(id=case["id"], text="did not load: x")
            """)
        self.assertEqual(states, dict.fromkeys(["load", "1", "2", "3"], "failed"))

    def test_a_parser_without_lua_is_asked_one_case(self):
        states, _ = self.official("""
            say(id=case["id"], text=case["text"], lacks=["invoke"])
            """)
        self.assertEqual(states, {"load": "no Lua"})

    def test_a_failure_of_the_adapter_ends_the_suite(self):
        states, _ = self.official("""
            say(id=case["id"], failed="KeyError", by="adapter")
            """)
        self.assertEqual(states, {"load": "unknown"})

    def test_a_test_that_is_slow_has_failed(self):
        states, _ = self.official("""
            if number == "1":
                time.sleep(60)
            say(id=case["id"], text="k" + number)
            """, seconds=0.7)
        self.assertEqual(states, {"load": "passed", "1": "slow", "2": "passed", "3": "passed"})

    def test_one_that_answers_never(self):
        states, _ = self.asked("pass", [case(1)], seconds=0.7)
        self.assertEqual(states, ["slow"])

    def test_one_that_writes_beside_its_answers(self):
        states, _ = self.asked("""
            print("a warning")
            print("[1]")
            say(id=case["id"], text="B")
            """, [case(1), case(2)])
        self.assertEqual(states, ["same", "same"])

    def test_one_that_does_not_read(self):
        def start():
            return run.Program([sys.executable, "-I", "-c", "import time; time.sleep(60)"],
                               subprocess.DEVNULL)
        began = time.monotonic()
        with self.assertRaisesRegex(run.Broken, "did not start"):
            run.begun(start, {"site": "x" * 1_000_000}, run.Limits(start=0.2, case=0.2), "1.0")
        self.assertLess(time.monotonic() - began, 10)

    def test_one_that_stops_reading_before_a_long_case(self):
        states, answers = self.asked("""
            say(id=case["id"], text="B")
            time.sleep(60 * (case["id"] == "a-1"))
            """, [case(1), case(2, pages={"A": "x" * 1_000_000})], seconds=0.5)
        self.assertEqual(states, ["same", "same"])
        self.assertEqual(self.started, 2)

    def test_what_is_queued_after_the_limit_is_not_read(self):
        program = run.Program([sys.executable, "-I", "-c", ""], subprocess.DEVNULL)
        self.addCleanup(program.stop)
        program.reader.join()
        program.said = queue.Queue()
        for line in [*[b"talk\n"] * 60_000, b'{"id": "a-1"}\n']:
            program.said.put(line)
        self.assertIsNone(program.hear("id", 0.001))

    def test_an_object_without_an_id_is_no_answer_and_no_silence(self):
        for body in ('print("{}", flush=True)', 'say(text="B")'):
            with self.assertRaisesRegex(run.Broken, "id"):
                self.asked(body, [case(1)], seconds=0.7)

    def test_an_answer_without_a_text(self):
        with self.assertRaisesRegex(run.Broken, "a-1"):
            self.asked('say(id=case["id"])', [case(1)])

    def probe(self, body, **more):
        page = "<p><b>B</b></p>"
        one = {"id": "probe/a-1", "title": "Zz", "text": "'''B'''", "pages": {}, "as": "html",
               "elements": ["b"], "expected": page, "control": False, "language": "uk", **more}
        states, answers = self.asked(body, [one])
        return states[0], answers["probe/a-1"]

    def test_a_probe_that_wants_html(self):
        state, answer = self.probe("""
            say(id=case["id"], html="<div><b>B</b></div>", told=case["want"])
            """)
        self.assertEqual((state, answer["told"]), ("same", "html"))
        self.assertEqual(self.probe('say(id=case["id"], html="<p>B</p>")')[0], "other")
        self.assertEqual(self.probe('say(id=case["id"], html="")')[0], "other")
        self.assertEqual(self.probe('say(id=case["id"], failed="Error")')[0], "failed")

    def test_a_case_that_wants_a_tree(self):
        some = [{**case(1), "as": "tree"}]
        # trees.py says whether it is right.
        with unittest.mock.patch.object(run, "state_of"):
            _, answers = self.asked("""
                say(id=case["id"], tree=[{"kind": case["want"]}], back=True)
                """, some)
        self.assertEqual(answers["a-1"]["tree"], [{"kind": "tree"}])
        with self.assertRaises(run.Broken):
            self.asked("""say(id=case["id"], tree="a")""", some)

    def test_a_failure_of_the_adapter_is_not_the_parsers(self):
        states, _ = self.asked("""
            say(id=case["id"], failed="ValueError", by="adapter")
            """, [case(1, expected="")])
        self.assertEqual(states, ["adapter"])
        self.assertEqual(self.probe('say(id=case["id"], failed="Error", by="adapter")')[0],
                         "adapter")

    def test_a_container_that_does_not_run_ends_the_run(self):
        # What `docker run` ends with when it, or the program in the container, cannot be started.
        for code in (125, 126, 127):
            with self.assertRaisesRegex(run.Broken, str(code)):
                self.asked(f"os._exit({code})", [case(1)])

    def test_one_that_cannot_make_html(self):
        self.assertEqual(self.probe('say(id=case["id"], cannot="html")')[0], "cannot")

    def test_an_answer_of_another_kind(self):
        for body in ('say(id=case["id"], text="B")', 'say(id=case["id"], cannot="text")'):
            with self.assertRaisesRegex(run.Broken, "probe/a-1"):
                self.probe(body)
        for body in ('say(id=case["id"], html="B")', 'say(id=case["id"], cannot="html")'):
            with self.assertRaisesRegex(run.Broken, "a-1"):
                self.asked(body, [case(1)])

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


class Left(unittest.TestCase):
    """A call that MediaWiki does not run is a link to a template that is not there."""

    def state(self, text, expected="[[:Шаблон:CURRENTDAY]]", control=True,
              asked="{{CURRENTDAY|x}}"):
        return run.state_of(case(1, text=asked, expected=expected, control=control),
                            {"id": "a-1", "text": text})

    def test_each_form_of_a_call_that_is_left_is_right(self):
        for text in ("{{CURRENTDAY|x}}", "[[:Шаблон:CURRENTDAY]]", "[[:Шаблон:cURRENTDAY]]",
                     "[[:Template:CURRENTDAY]]"):
            self.assertEqual(self.state(text), "same", text)
        self.assertEqual(self.state("[[:Шаблон:Б]]", "{{Б}}", asked="{{Б}}"), "same")

    def test_a_call_that_is_run_is_wrong(self):
        for text in ("2", "", "[[:Шаблон:OTHER]]", "[[:Шаблон:CURRENTDAy]]", "{{CURRENTDAY|x}} 2"):
            self.assertEqual(self.state(text), "other", text)

    def test_what_stands_beside_the_call_counts(self):
        self.assertEqual(self.state("а{{X|y}}б", "а[[:Шаблон:X]]б", asked="а{{X|y}}б"), "same")
        self.assertEqual(self.state("а{{X|y}}", "а[[:Шаблон:X]]б", asked="а{{X|y}}б"), "other")

    def test_only_of_a_control(self):
        self.assertEqual(self.state("{{CURRENTDAY|x}}", control=False), "other")


class Unordered(unittest.TestCase):
    """Lua does not say in which order `pairs()` goes."""

    DUMP = "for k, x in pairs(v) do o[#o + 1] = tostring(k) .. '=' .. show(x) end"

    def state(self, expected, text, module=DUMP):
        one = case(1, expected=expected, pages={"Модуль:M": module})
        return run.state_of({**one, "walks": run.walks(one["pages"])}, {"id": "a-1", "text": text})

    def test_the_entries_of_a_table_in_another_order(self):
        self.assertEqual(
            self.state("{a='1 2' b={c=1 d='x=y'}}", "{b={d='x=y' c=1} a='1 2'}"), "same")
        self.assertEqual(self.state("(s.a=s:x y; s.b=(n.1=n:1; s.c=b:true))",
                                    "(s.b=(s.c=b:true; n.1=n:1); s.a=s:x y)"), "same")

    def test_an_empty_table_and_a_text_in_brackets_within_a_table(self):
        self.assertEqual(self.state("{a={} b={c={} d=1}}", "{b={d=1 c={}} a={}}"), "same")
        self.assertEqual(self.state("(s.a=(); s.b=(x y); s.c=n:1)", "(s.c=n:1; s.b=(x y); s.a=())"),
                         "same")
        self.assertEqual(self.state("{a='об'єкт' b=1}", "{b=1 a='об'єкт'}"), "same")
        self.assertEqual(self.state("{a={} b=1}", "{a=1 b={}}"), "other")

    def test_another_entry_or_another_place_of_it_is_wrong(self):
        self.assertEqual(self.state("{a=1 b={c=1}}", "{a=1 b={c=2}}"), "other")
        self.assertEqual(self.state("{a=1 b={c=1}}", "{b={a=1 c=1}}"), "other")
        self.assertEqual(self.state("{a='x y' b=1}", "{a='y x' b=1}"), "other")

    def test_an_order_that_the_keys_tell_stays_compared(self):
        self.assertEqual(self.state("{1='P2' 2='P1'}", "{1='P1' 2='P2'}"), "other")

    def test_several_values_beside_each_other_keep_their_order(self):
        self.assertEqual(self.state("'a' 'b'", "'b' 'a'"), "other")

    def test_a_list_that_a_module_makes_of_the_keys(self):
        module = "local t = {} for k in pairs(math) do t[#t+1] = k end return table.concat(t, ' ')"
        self.assertEqual(self.state("sin cos|sin cos", "cos sin|cos sin", module), "same")
        self.assertEqual(self.state("sin cos|a", "cos a|sin", module), "other")
        self.assertEqual(self.state("sin cos", "sin tan", module), "other")
        module = "for k, v in pairs(a) do t[#t+1] = '[' .. k .. '=' .. v .. ']' end " \
            "return table.concat(t)"
        self.assertEqual(self.state("[1= a ][k=v]", "[k=v][1= a ]", module), "same")
        self.assertEqual(self.state("[1= a ][k=v]", "[1= a ][ k = v ]", module), "other")
        module = "for p, q in pairs(a) do all = all .. w.renderSnaks(q) .. ';' end return all"
        self.assertEqual(self.state("3 x;а, б;", "а, б;3 x;", module), "same")
        self.assertEqual(self.state("3 x;а, б;", "x 3;а, б;", module), "other")

    def test_what_stands_beside_such_a_list_keeps_its_place(self):
        module = "for k, v in pairs(a.args) do t[#t+1] = k .. '=' .. v end " \
            "return a:getTitle(), ';', table.concat(t, ';'), ';', tostring(a:getParent())"
        self.assertEqual(self.state("A b;1=x;y=z;nil", "A b;y=z;1=x;nil", module), "same")
        self.assertEqual(self.state("A b;;nil", "nil;;A b", module), "other")
        self.assertEqual(self.state("A b;1=x;y=z;nil", "nil;1=x;y=z;A b", module), "other")
        self.assertEqual(self.state("A b;1=x;y=z;nil", "A b;1=x;nil;y=z", module), "other")
        self.assertEqual(self.state("a b;nil", "b a;nil", module), "other")

    def test_a_loop_that_is_not_known_frees_no_order(self):
        module = "for k in pairs(math) do say(k) end"
        self.assertEqual(self.state("cos sin", "sin cos", module), "other")

    def test_a_list_that_a_module_sorts_keeps_its_order(self):
        module = "for k in pairs(math) do t[#t+1] = k end table.sort(t)"
        self.assertEqual(self.state("cos sin", "sin cos", module), "other")

    def test_without_pairs_every_order_counts(self):
        for module in ("for i, x in ipairs(v) do end", "return 'a b'"):
            self.assertEqual(self.state("{a=1 b=2}", "{b=2 a=1}", module), "other")

    def test_only_a_module_is_read(self):
        self.assertIsNone(run.walks({"Шаблон:A": self.DUMP}))


class Addresses(unittest.TestCase):
    SITE = {"query": {"general": {"lang": "uk", "server": "https://wiki.example.org",
                                  "servername": "wiki.example.org"}}}

    def text(self, text, host="{language}.wikipedia.org"):
        return run.at_our_address({"id": "a", "text": text}, self.SITE, host)["text"]

    def test_the_address_that_a_parser_has_built_in_is_read_as_the_wiki_s(self):
        self.assertEqual(self.text("//uk.wikipedia.org/wiki/A uk.wikipedia.org"),
                         "https://wiki.example.org/wiki/A wiki.example.org")
        self.assertEqual(self.text("https://uk.wikipedia.org/w"), "https://wiki.example.org/w")
        self.assertEqual(self.text("аhttps://uk.wikipedia.orgб аuk.wikipedia.orgб"),
                         "аhttps://wiki.example.orgб аwiki.example.orgб")

    def test_other_addresses_stay(self):
        self.assertEqual(self.text("//de.wikipedia.org uk.wikipedia.org.example"),
                         "//de.wikipedia.org uk.wikipedia.org.example")
        self.assertEqual(self.text("//uk.wikipedia.org", None), "//uk.wikipedia.org")

    def test_an_answer_without_a_text_stays(self):
        self.assertEqual(run.at_our_address({"failed": "x"}, self.SITE, "a.org"), {"failed": "x"})


class Results(unittest.TestCase):
    HEAD = "# wiki 0a1b2c3d, adapter 4e5f6a7b"

    def test_the_head_tells_of_the_wiki_and_of_the_adapter(self):
        sets = {"a": run.Cases({"query": {}, "time": "1"}, [], [])}
        with tempfile.TemporaryDirectory() as name:
            folder = repository(name)
            about = {"version": "1", "told": ["a"], "notes": [], "about": "x"}

            def head(sets=sets, adapter="a", **more):
                (folder / "adapter.py").write_text(adapter)
                (folder / "parser.json").write_text(json.dumps({**about, **more}))
                return run.head(folder, sets)
            one = head()
            self.assertRegex(one, r"^# wiki [0-9a-f]{8}, adapter [0-9a-f]{8}$")
            self.assertEqual(head(told=["b"], notes=["c"], about="y"), one)
            for other in (head(adapter="b"), head(version="2"), head(host="h"),
                          head({"a": sets["a"]._replace(site={"query": {}, "time": "2"})}),
                          head({"a": sets["a"]._replace(entities=[1])})):
                self.assertNotEqual(other, one)

    def test_two_adapters_of_one_version_have_two_images(self):
        with tempfile.TemporaryDirectory() as made:
            folder = repository(made) / "parser-a"
            folder.mkdir()

            def image(adapter):
                (folder / "parser.json").write_text('{"version": "1.0-RC"}', encoding="utf-8")
                (folder / "adapter.py").write_text(adapter, encoding="utf-8")
                return run.image_of(folder, "1.0-RC")
            self.assertRegex(image("a"),
                             r"\Amediawiki4s-parser-features/parser-a:1\.0-rc-[0-9a-f]{8}\Z")
            self.assertNotEqual(image("a"), image("b"))
            self.assertEqual(image("a"), image("a"))

    def test_who_lacks_modules_lacks_their_items_too(self):
        some = [case(1, name="mw.wikibase"), case(2, name="lc")]
        answers = {one["id"]: {"id": one["id"], "text": "x", "lacks": ["invoke"]} for one in some}
        lines = run.result(some, answers, self.HEAD)[2:]
        self.assertEqual(["yes", ""], [line.split("\t")[3] for line in lines])

    def test_a_probe_lacks_no_name(self):
        one = {"id": "probe/a-1", "title": "Zz", "text": "a", "pages": {}, "as": "html",
               "elements": ["p"], "expected": "<p>a</p>", "control": False, "language": "uk"}
        *_, line = run.result([one], {"probe/a-1": {"cannot": "html", "lacks": ["uc"]}}, "# head")
        self.assertEqual(line.split("\t")[2:], ["cannot", ""])
        self.assertNotEqual(run.digest(one), run.digest({**one, "elements": []}))

    def test_saved_answers_are_judged_anew(self):
        asked = {"id": "probe/a-1", "title": "Zz", "text": "a", "pages": {}, "as": "html",
                 "elements": ["p b"], "expected": "<p><b>a</b></p>", "control": False}
        answer = {"id": "probe/a-1", "html": "<b>a</b>"}
        saved = [{"state": "other", **asked, "answer": answer}]
        old = run.result([asked], {"probe/a-1": answer}, self.HEAD)
        now = {**asked, "elements": ["b"]}
        found = run.saved_answers([now], saved, old, self.HEAD)
        self.assertEqual(run.result([now], found, self.HEAD)[2].split("\t")[2], "same")
        for text, cases, lines, first in (
                ("another adapter or wiki", [now], saved, "# wiki 1, adapter 2"),
                ("was not asked probe/a-1", [{**now, "text": "b"}], saved, self.HEAD),
                ("was not asked probe/a-2", [now, {**now, "id": "probe/a-2"}], saved, self.HEAD),
                ("of another run", [now], [{**saved[0], "state": "same"}], self.HEAD)):
            with self.assertRaisesRegex(run.Refused, text):
                run.saved_answers(cases, lines, old, first)

    def test_saved_answers_tell_what_made_them(self):
        some = [{"id": "a-1", "text": "а"}]
        with tempfile.TemporaryDirectory() as folder:
            path = pathlib.Path(folder) / "a.jsonl"
            run.save_answers(path, self.HEAD, some)
            self.assertEqual(run.answers_in(path, self.HEAD), some)
            with self.assertRaisesRegex(run.Refused, "another adapter or wiki"):
                run.answers_in(path, "# wiki 1, adapter 2")
            path.write_text('{"id": "a-1"}\n', encoding="utf-8")
            with self.assertRaisesRegex(run.Refused, "do not tell"):
                run.answers_in(path, self.HEAD)

    def test_a_case_without_a_saved_answer_is_new(self):
        asked = {"id": "probe/a-1", "title": "Zz", "text": "a", "pages": {}, "as": "html",
                 "elements": ["b"], "expected": "<p><b>a</b></p>", "control": False}
        saved = [{"state": "same", **asked, "answer": {"id": "probe/a-1", "html": "<b>a</b>"}}]
        other, changed = {**asked, "id": "probe/a-2"}, {**asked, "text": "b"}
        self.assertEqual(run.new_ones([asked, other], saved), [other])
        self.assertEqual(run.new_ones([changed], saved), [changed])
        # A probe that moves to another wiki is asked there.
        moved = {**asked, "language": "uk"}
        self.assertEqual(run.new_ones([{**moved, "language": "en"}],
                                      [{**saved[0], **moved}]), [{**moved, "language": "en"}])
        # So is one whose wiki has other numbers.
        counted = {**asked, "statistics": {"pages": 1}}
        self.assertEqual(run.new_ones([counted], saved), [counted])
        # Another expected answer is judged anew, and asks for nothing.
        self.assertEqual(run.new_ones([{**asked, "expected": "<p>a</p>"}], saved), [])

    def test_a_line_a_case(self):
        cases = [case(1), case(2, name="tag")]
        answers = {"a-1": {"id": "a-1", "text": "B"},
                   "a-2": {"id": "a-2", "text": "x", "lacks": ["tag", "other"]}}
        head, *lines = run.result(cases, answers, self.HEAD)
        self.assertEqual(head, self.HEAD)
        self.assertEqual(lines[0], "id\tcase\tstate\tlacks")
        self.assertEqual(lines[1], f"a-1\t{run.digest(cases[0])}\tsame\t")
        self.assertEqual(lines[2], f"a-2\t{run.digest(cases[1])}\tother\tyes")

    def test_a_changed_case_has_another_digest(self):
        one = run.digest(case(1))
        self.assertEqual(len(one), 8)
        for changed in (case(1, text="x"), case(1, expected="x"), case(1, pages={"A": "b"}),
                        case(1, title="Yy"), case(1, statistics={"pages": 1})):
            self.assertNotEqual(run.digest(changed), one)
        self.assertEqual(run.digest(case(1, name="other")), one)


class Cases(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.sets = run.case_sets()

    def test_the_sets(self):
        self.assertEqual(list(self.sets), [
            "names", "uk", "en", "expansions", "expansions-en", "modules", "items", "probes-uk",
            "probes-en", "probes-de", "probes-ar", "probes-tr", "probes-sr"])
        for some in self.sets.values():
            self.assertGreater(len(some.cases), 0)
            self.assertIn("general", some.site["query"])
            self.assertTrue(all(run.is_probe(one) or one["kind"] in ("call", "library")
                                for one in some.cases))
        self.assertGreater(len(self.sets["items"].entities), 100)
        self.assertEqual(self.sets["names"].entities, [])

    def test_the_probes_are_asked_on_the_wiki_of_their_language(self):
        sets = {name: some for name, some in run.case_sets().items() if name.startswith("probes-")}
        self.assertIn("probes-ar", sets)
        for name, some in sets.items():
            self.assertEqual(run.language_of(some.site), name.removeprefix("probes-"))
            for one in some.cases:
                self.assertIn(one["as"], ("text", "html"))
                self.assertEqual(run.state_of(one, {one["as"]: one["expected"]}), "same")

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

    def test_a_case_at_which_we_throw_is_failed(self):
        read = run.lines

        def with_a_failure(path):
            found = read(path)
            if path.name == "ours.jsonl":
                at = next(at for at, one in enumerate(found) if one["id"] == self.first)
                found[at] = {"id": self.first, "failed": "Error"}
            return found
        self.first = run.case_sets()["names"].cases[0]["id"].partition("/")[2]
        with unittest.mock.patch.object(run, "lines", with_a_failure):
            answer = run.our_answers()[f"names/{self.first}"]
        self.assertEqual((answer["failed"], answer["lacks"]), ("Error", []))

    def test_our_own_answers_come_out_as_on_the_page(self):
        """The harness finds as many of ours right for each name as the tests of our modules do,
        whose counts the page has."""
        ours = run.our_answers()
        right = collections.Counter()
        for of, some in self.sets.items():
            for one in (case for case in some.cases if not run.is_probe(case)):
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
                same = run.state_of(one, ours[one["id"]]) == "same"
                self.assertTrue(same == answer["same"] or same and one["control"], one["id"])


class Question(unittest.TestCase):
    def test_a_file_is_told_as_a_page_since_parsers_have_no_word_for_files(self):
        case = {"id": "a", "title": "T", "text": "x", "pages": {"P": "p"}, "name": "ref"}
        self.assertEqual(run.question(case)["pages"], {"P": "p"})
        self.assertEqual(run.question({**case, "files": {"A.jpg": {}}})["pages"],
                         {"P": "p", "Media:A.jpg": ""})

    def test_the_numbers_of_the_wiki_are_told_as_its_api_has_them(self):
        [case] = [one for one in run.case_sets()["names"].cases
                  if one["id"] == "names/call-numberofpages-1"]
        self.assertEqual(run.question(case)["statistics"], {
            "pages": 4321987, "articles": 1234567, "edits": 43210987, "images": 101234,
            "users": 765432, "activeusers": 2345, "admins": 45})
        self.assertNotIn("statistics", run.question(
            {"id": "a", "title": "T", "text": "x", "pages": {}, "name": "ref"}))


class PagesOnly(unittest.TestCase):
    """A parser that writes HTML and gives no expanded text."""
    ABOUT = {"name": "P", "makes": ["html"]}

    def test_it_is_asked_the_probes_alone_each_for_its_page(self):
        some = [case for one in run.case_sets().values() for case in one.cases]
        found = run.asked_of(self.ABOUT, some)
        self.assertEqual([case["id"] for case in found],
                         [case["id"] for case in some if run.is_probe(case)])
        self.assertEqual({run.wanted(case) for case in found}, {"html"})
        self.assertIs(run.asked_of({"name": "P"}, some), some)

    def test_a_text_is_compared_by_the_words_of_its_page(self):
        text = {"id": "probe/a-1", "title": "Zz", "text": "{{A}}", "pages": {}, "as": "text",
                "expected": "b", "control": False, "page": "<p><b>b</b></p>"}
        case = run.by_its_page(text, self.ABOUT)
        self.assertEqual(run.state_of(case, {"id": "probe/a-1", "html": "<div>b</div>"}), "same")
        self.assertEqual(run.state_of(case, {"id": "probe/a-1", "html": "<p>{{A}}</p>"}), "other")
        self.assertNotEqual(run.digest(case), run.digest(text))
        html = {**text, "as": "html", "elements": ["p b"]}
        self.assertIs(run.by_its_page(html, self.ABOUT), html)

    def test_who_writes_no_html_either_is_compared_by_the_words_that_it_gives(self):
        about = {"name": "P", "makes": ["plain", "tree"]}
        text = {"id": "probe/a-1", "title": "Zz", "text": "{{A}}", "pages": {}, "as": "text",
                "expected": "'''b''' &lt; c", "control": False, "page": "<p><b>b</b> &lt; c</p>"}
        html = {**text, "as": "html", "elements": ["b"], "expected": "<p><b>b</b> &lt; c</p>"}
        [case, page] = run.asked_of(about, [text, {"name": "uc", "id": "names/1"}, html])
        self.assertEqual(run.question(case)["want"], "plain")
        for answer, state in (("b < c\n", "same"), ("<b>b</b> < c", "other"), ("", "other")):
            self.assertTrue(run.is_answer(case, {"plain": answer}))
            self.assertEqual(run.state_of(case, {"plain": answer}), state)
        self.assertIs(page, html)
        self.assertEqual(run.state_of(page, {"cannot": "html"}), "cannot")


class Variants(unittest.TestCase):
    ABOUT = {"name": "P", "version": "1", "variants": [
        {"key": "b", "environment": {"SETTING": "b"}}]}

    def test_a_variant_has_a_head_and_files_of_its_own(self):
        with tempfile.TemporaryDirectory() as name:
            folder = repository(name)

            def heads(about):
                (folder / "parser.json").write_text(json.dumps(about))
                return run.head(folder, {}), run.head(folder, {}, "b"), \
                    run.official_head(folder, "b")
            usual, other, official_ = heads(self.ABOUT)
            self.assertNotEqual(usual, other)
            self.assertEqual(other.split("adapter ")[1], official_.split("adapter ")[1])
            changed = {**self.ABOUT, "variants": [{"key": "b", "environment": {"SETTING": "c"}}]}
            self.assertEqual(heads(changed)[0], usual)
            self.assertNotEqual(heads(changed)[1], other)
            self.assertEqual(run.head(folder, {}), usual)
        self.assertEqual(run.version_of(self.ABOUT, run.variant_of(self.ABOUT, "b")), "1+b")
        self.assertEqual(run.version_of(self.ABOUT, run.variant_of(self.ABOUT, None)), "1")
        with self.assertRaises(run.Refused):
            run.variant_of(self.ABOUT, "c")

    def test_its_setting_goes_into_the_container(self):
        with unittest.mock.patch.object(run, "Program") as program:
            run.container("image", None, self.ABOUT["variants"][0])()
            run.container("image", None)()
        changed, usual = (call.args[0] for call in program.call_args_list)
        self.assertEqual(changed[-3:], ["--env", "SETTING=b", "image"])
        self.assertNotIn("--env", usual)


class TreesOnly(unittest.TestCase):
    def test_who_makes_trees_only_is_asked_for_nothing_else(self):
        for more in ([], ["--official", "all"], ["--cases", "uk"]):
            with unittest.mock.patch.object(sys, "stderr", io.StringIO()) as told:
                self.assertEqual(run.main(["mwparserfromhell", *more]), 2)
            self.assertIn("--trees all", told.getvalue())


class Programs(unittest.TestCase):
    def test_a_program_goes_by_what_installs_the_parser_and_not_by_the_adapter(self):
        with tempfile.TemporaryDirectory() as folder:
            parsers, programs = (repository(folder) / name for name in ("parsers", "programs"))
            (pathlib.Path(folder) / ".gitignore").write_text("target/\n", encoding="utf-8")
            for file, text in ((parsers / "a/parser.json", '{"version": "1"}'),
                               (parsers / "a/Dockerfile", "b"), (parsers / "a/a.lock", "b"),
                               (parsers / "a/adapter.py", "b"),
                               (programs / "a/Dockerfile", "COPY shared.py"),
                               (programs / "a/program.py", "b"), (programs / "shared.py", "b"),
                               (programs / "other.py", "b")):
                file.parent.mkdir(parents=True, exist_ok=True)
                file.write_text(text, encoding="utf-8")
            with unittest.mock.patch.object(run, "PARSERS", parsers), \
                    unittest.mock.patch.object(run.runs, "PROGRAMS", programs):
                for file, moves in ((parsers / "a/Dockerfile", True), (parsers / "a/a.lock", True),
                                    (programs / "a/program.py", True),
                                    (programs / "shared.py", True),
                                    (parsers / "a/adapter.py", False),
                                    (programs / "other.py", False)):
                    before = run.program_of("a")
                    file.write_text("c", encoding="utf-8")
                    self.assertEqual(run.program_of("a") != before, moves, file)
                before = run.program_of("a")
                for folder_ in (programs / "a", parsers / "a"):
                    (folder_ / "target").mkdir()
                    (folder_ / "target/built").write_bytes(b"\xff\xfe")
                self.assertEqual(run.program_of("a"), before)


if __name__ == "__main__":
    unittest.main()
