"""Tests of make.py on made-up answers. No network."""

import json
import pathlib
import re
import sys
import tempfile
import unittest
import unittest.mock

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import make  # noqa: E402


def row(name, kind="call", group="Text", wikis=("firstwiki",)):
    return {"kind": kind, "name": name, "as": [], "group": group, "wikis": list(wikis)}


def asked(name, number, judged=True, kind="call", **more):
    return {"id": f"{kind}-{name}-{number}", "kind": kind, "name": name, "judged": judged,
            "text": "{{x}}", **more}


def ours(case, same=None, problems=(), **more):
    answer = {"id": case["id"], "problems": list(problems), **more}
    return answer if same is None else {**answer, "same": same}


def state(answers, saved=(), judged=True):
    """The state of the name `a`, whose cases our answers are `(same, problems)`."""
    cases = [asked("a", n, judged) for n, _ in enumerate(answers)]
    given = [ours(case, *answer) for case, answer in zip(cases, answers)]
    return make.states([row("a")], cases, given, list(saved))[0]


def of_answers(*answers, name="a", controls=()):
    """The state of `name` whose cases have `answers`; the cases of the numbers `controls` are."""
    cases = [asked(name, n, **({"control": True} if n in controls else {}))
             for n, _ in enumerate(answers)]
    given = [ours(case, *answer) for case, answer in zip(cases, answers)]
    return make.states([row(name)], cases, given, [])[0]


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

    def test_a_name_that_we_say_we_lack_is_never_a_yes(self):
        # MediaWiki may leave a call as it is, as we do, and we tell that we have no such function.
        for problem in ("NoFunction:a", "NoVariable:a", "NoTag:a"):
            found = of_answers(*[(True, [problem])] * 3)
            self.assertEqual((found["state"], found["same"], found["silent"]), ("no", 0, []))
        self.assertEqual(of_answers(SAME, SAME, (True, ["NoFunction:a"]))["state"], "partly")
        self.assertEqual(of_answers(*[(True, ["NoFunction:b"])] * 3)["state"], "yes")

    def test_a_control_counts_only_when_it_differs(self):
        found = of_answers(TOLD, TOLD, TOLD, SAME, controls=[3])
        self.assertEqual((found["state"], found["cases"]), ("no", 3))
        self.assertEqual(of_answers(SAME, SAME, SAME, controls=[2])["state"], "not measured")
        found = of_answers(SAME, SAME, SAME, SILENT, controls=[3])
        self.assertEqual((found["state"], found["silent"]), ("partly", ["call-a-3"]))
        found = of_answers(TOLD, TOLD, TOLD, (True, ["NoFunction:a"]), controls=[3])
        self.assertEqual((found["state"], found["cases"]), ("no", 3))

    def test_a_problem_of_another_name_does_not_tell_of_this_one(self):
        self.assertEqual(of_answers(SAME, (False, ["NoFunction:b"]))["silent"], ["call-a-1"])
        for problem in ("NoFunction:a", "NoLanguage:de", "MessageNotKnown:b", "OtherWiki:de"):
            self.assertEqual(of_answers(SAME, (False, [problem]))["silent"], [])

    def test_a_switch_that_stays_in_the_text_is_marked(self):
        def found(**more):
            case = asked("a", 0, False, "switch")
            return make.states([row("a", "switch")], [case], [ours(case, **more)], [])[0]
        self.assertEqual((found(stays=True)["state"], found(stays=True)["stays"]),
                         ("not measured", True))
        self.assertFalse(found()["stays"])
        self.assertFalse(found(stays=True, problems=["NoTag:a"])["stays"])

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


    def test_a_control_and_a_name_that_we_lack(self):
        cases = [asked("a", 0), asked("a", 1, control=True)]
        lines = [{"language": "de", **ours(cases[0], True, ["NoFunction:a"])},
                 {"language": "de", **ours(cases[1], True)}]
        found = make.languages({"de": cases}, lines)["a"]["de"]
        self.assertEqual((found["state"], found["cases"]), ("no", 1))

    def test_our_two_languages_count_for_the_state_and_no_other(self):
        cases = [asked("a", n) for n in range(3)]
        by_language = {"uk": cases, "de": cases}
        lines = [{"language": language, **ours(case, language == "uk" and case is not cases[1])}
                 for language in by_language for case in cases]
        found = make.states([row("a")], *make.with_languages([], [], by_language, lines), [])[0]
        self.assertEqual((found["same"], found["cases"], found["silent"]), (2, 3, ["uk/call-a-1"]))


class Checked(unittest.TestCase):
    """That MediaWiki's answers are those to the cases."""

    names = [row("a")]
    case = {"id": "call-a-1", "kind": "call", "name": "a", "as": "text", "title": "Zz",
            "text": "{{a}}", "pages": {}}

    def answer(self, text="b", **more):
        return {**self.case, "judged": True, "given": {"text": text}, **more}

    def check(self, answers, cases=None):
        make.check("x.jsonl", cases or [self.case], answers, self.names)

    def refuses(self, told, *arguments):
        with self.assertRaisesRegex(make.Refused, told):
            self.check(*arguments)

    def test_the_same(self):
        self.check([self.answer()])
        self.check([{**self.case, "judged": False}])

    def test_a_case_that_was_changed_added_or_taken_away(self):
        self.refuses("call-a-1", [self.answer(title="Yy")])
        self.refuses("call-a-1", [])
        self.refuses("call-a-2", [self.answer(), self.answer(id="call-a-2")])
        self.refuses("call-a-1", [self.answer(control=True)])

    def test_a_name_that_no_wiki_has(self):
        case = {**self.case, "name": "b"}
        self.refuses("call-a-1.*no wiki", [{**self.answer(), "name": "b"}], [case])

    def test_two_cases_with_one_id(self):
        self.refuses("twice", [self.answer()] * 2, [self.case] * 2)

    def test_a_call_that_mediawiki_leaves_must_be_a_control(self):
        left = "[[:Шаблон:A]]"
        self.refuses("control", [self.answer(left)])
        control = {**self.case, "control": True}
        self.check([{**self.answer(left), "control": True}], [control])
        self.refuses("control", [{**self.answer("b"), "control": True}], [control])

    def test_what_mediawiki_leaves(self):
        def left(text, given):
            return make.is_left({**self.answer(given), "text": text})
        self.assertTrue(left("{{#isbn:}}", "{{#isbn:}}"))
        self.assertTrue(left("{{a}}{{A|x}}", "[[:Шаблон:A]][[:Шаблон:A]]"))
        self.assertTrue(left("{{URL:}}{{URL:[[}}", "[[:Шаблон:URL:]]{{URL:[[}}"))
        self.assertFalse(left("{{a}}{{A|x}}", "b[[:Шаблон:A]]"))
        self.assertFalse(left("{{a}}{{a:}}", "[[:Шаблон:A]]"))
        self.assertFalse(left("{{lc:ab}}", "ab"))
        self.assertFalse(left("{{a}}", ""))


class ByParsoid(unittest.TestCase):
    """The column of Parsoid."""

    def found(self, *pages, judged=("a",)):
        cases = [asked("a", n) for n, _ in enumerate(pages)]
        shown = [{**case, "judged": True, "classic": classic, "parsoid": parsoid}
                 for case, (classic, parsoid) in zip(cases, pages)]
        return make.by_parsoid(cases, shown, {("call", name) for name in judged})["call", "a"]

    def test_the_worst_case_counts_and_is_named(self):
        same, marked, other = ("<p>а</p>",) * 2, ("<p>а</p>", "<i>а</i>"), ("<p>а</p>", "<p>б</p>")
        cells = [make.parsoid({"parsoid": self.found(*pages)}) for pages in (
            [same, same], [same, marked], [other, marked, same])]
        self.assertEqual(cells, ["same", "same text 1/2", "differs 1/3"])
        self.assertEqual(self.found(other, marked)["differs"], ["call-a-0"])

    def test_a_name_that_mediawiki_lacks(self):
        case = asked("a", 0)
        found = make.by_parsoid([case], [{**case, "judged": False}], set())
        self.assertEqual(found, {})
        self.assertEqual(self.judges(cases=0), ("lacks it", "lacks it"))

    def judges(self, cases):
        found = {"parsoid": None, "cases": cases}
        return make.classic(found), make.parsoid(found)

    def test_a_name_that_only_the_judge_of_our_tests_has(self):
        self.assertEqual(self.judges(cases=1), ("judge", "not measured"))

    def test_answers_to_other_cases_are_refused(self):
        with self.assertRaisesRegex(make.Refused, "ask MediaWiki"):
            make.by_parsoid([asked("a", 0)], [], {("call", "a")})
        case = asked("a", 0)
        shown = {**case, "classic": "", "parsoid": ""}
        for wrong in ([{**shown, "text": "{{y}}"}], [shown, shown]):
            with self.assertRaisesRegex(make.Refused, "ask MediaWiki|twice"):
                make.by_parsoid([case], wrong, {("call", "a")})
        with self.assertRaisesRegex(make.Refused, "two wikis"):
            self.found(("", ""), judged=())
        with self.assertRaisesRegex(make.Refused, "no page .* b: add"):
            self.found(("", ""), judged=("a", "b"))


class Probes(unittest.TestCase):
    CASES = [
        {"id": "probe/a-1", "as": "html", "language": "uk", "text": "'''a'''", "elements": ["b"]},
        {"id": "probe/b-1", "as": "text", "language": "uk", "text": "{{a}}"}]
    ANSWERS = [
        {**CASES[0], "classic": "<p><b>a</b></p>", "parsoid": "<p><b>a</b></p>"},
        {**CASES[1], "expanded": "b", "classic": "<p>b</p>", "parsoid": "<p>b</p>"}]

    def refused(self, text, cases, answers):
        with self.assertRaisesRegex(make.Refused, text):
            make.check_probes(cases, answers)

    def test_the_same(self):
        make.check_probes(self.CASES, self.ANSWERS)

    def test_answers_of_other_probes(self):
        self.refused("probe/a-1", [{**self.CASES[0], "text": "'''b'''"}, self.CASES[1]],
                     self.ANSWERS)
        self.refused("probe/b-1", self.CASES, self.ANSWERS[:1])
        self.refused("probe/b-1", self.CASES[:1], self.ANSWERS)

    def test_a_probe_that_its_own_source_would_pass(self):
        text = {**self.CASES[1], "text": "b"}
        self.refused("probe/b-1", [self.CASES[0], text],
                     [self.ANSWERS[0], {**self.ANSWERS[1], "text": "b"}])
        html = {"id": "probe/a-1", "as": "html", "language": "uk", "text": "a", "elements": []}
        self.refused("probe/a-1", [html], [{**html, "classic": "<p>a</p>", "parsoid": ""}])
        # Its characters may have to be written as codes.
        less = {**html, "text": "a<b"}
        self.refused("probe/a-1", [less], [{**less, "classic": "<p>a&lt;b</p>", "parsoid": ""}])

    def test_a_probe_whose_elements_mediawiki_does_not_make(self):
        case = {**self.CASES[0], "elements": ["i"]}
        self.refused("probe/a-1", [case], [{**self.ANSWERS[0], "elements": ["i"]}])

    def test_those_that_are_there(self):
        make.check_probes(make.lines(make.HERE / "cases" / "probes.jsonl"),
                          make.lines(make.ANSWERS / "probes-1.47.jsonl"))


class Answers(unittest.TestCase):
    """What is joined by the id of a case."""

    def test_two_answers_to_one_case_are_refused(self):
        case = asked("a", 0)
        with self.assertRaisesRegex(make.Refused, "call-a-0 is there twice"):
            make.answered([case], [ours(case, False), ours(case, True)])


class Notes(unittest.TestCase):
    def test_a_note_of_a_name_that_no_wiki_has_is_refused(self):
        self.assertEqual(make.notes_of([["call", "a", "why"]], [row("a")]), {("call", "a"): "why"})
        with self.assertRaisesRegex(make.Refused, "b"):
            make.notes_of([["call", "b", "why"]], [row("a")])

    def test_a_note_of_a_page(self):
        others = [{"silent": ["z-1"]}]
        self.assertEqual(make.notes_of([["page", "z-1", "why"]], [], others),
                         {("page", "z-1"): "why"})
        with self.assertRaisesRegex(make.Refused, "z-2"):
            make.notes_of([["page", "z-2", "why"]], [], others)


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

    def test_no_name_is_a_yes_while_we_tell_that_we_lack_it(self):
        told = json.loads(make.documents()["parser-features.json"])
        wrong = [r["name"] for r in told["names"] if r["state"] == "yes" and {
            f"{kind}:{r['name']}" for kind in ("NoFunction", "NoVariable", "NoTag")
        } & set(r["problems"])]
        self.assertEqual(wrong, [])

    def test_the_page_tells_how_it_was_measured(self):
        made = make.documents()
        told = json.loads(made["parser-features.json"])
        page = made["parser-features.md"]
        self.assertRegex(told["asked"], r"^\d{4}-\d\d-\d\d$")
        for part in [told["asked"], told["mediawiki"], *told["wikis_have"], "Parsoid",
                     *(one["name"] for one in told["extensions"])]:
            self.assertIn(part, page)

    def test_the_sums_with_a_parser_that_has_no_result(self):
        parsers = make.expansion.parsers

        def and_one(*asked):
            found = parsers(*asked)
            return [*found, {**found[-1], "name": "Another", "cells": None}]
        with unittest.mock.patch.object(make.expansion, "parsers", and_one):
            self.check_the_sums(number_without=1)

    def test_the_sums_open_the_section_of_other_parsers(self):
        self.check_the_sums()

    def check_the_sums(self, number_without=0):
        made = make.documents()
        told = json.loads(made["parser-features.json"])
        page = made["parser-features.md"].split("## Other parsers")[1].split("## All names")[0]
        self.assertLess(page.index("### Cases right, by area"), page.index("### Expansion: Text"))
        self.assertLess(page.index("written for mediawiki4s"), page.index("| *Cases* |"))
        # Who gives no expanded text has no sums, and stands behind the others.
        parsers = [one for one in told["parsers"] if "makes" not in one]
        self.assertEqual(told["parsers"][:len(parsers)], parsers)
        cases = {}
        for language, areas in told["summary"]["by_area"].items():
            for area, number, shares in areas:
                self.assertEqual(len(shares), len(parsers))
                cases[area, language] = number, shares
        # A row by name that is wholly of telling cases adds to the area what it shows.
        text = [row for row in told["expansion"] if row["group"] == "Text"]
        without = [at for at in range(len(parsers))
                   if all(row["states"][at]["state"] == "not measured"
                          for row in told["expansion"])]
        self.assertEqual(len(without), number_without)
        for at in without:
            self.assertEqual({shares[at] for _, shares in cases.values()}, {None})
        for at in set(range(len(parsers))) - set(without):
            right = sum(row["states"][at]["telling"] for row in text)
            whole = sum(number * shares[at] for (area, _), (number, shares) in cases.items()
                        if area == "Text")
            self.assertAlmostEqual(right, whole)

    def test_the_page_opens_with_the_parsers_at_a_glance(self):
        made = make.documents()
        page = made["parser-features.md"]
        self.assertLess(page.index("## At a glance"), page.index("## How it was measured"))
        self.assertLess(page.index("## All names"), page.index("| State | Names | Meaning |"))
        whole = json.loads(made["parser-features.json"])
        order = {name: 0 for name in ("Classic", "Parsoid", *whole["official"])}
        columns = {kind: one["parsers"] for kind, one in whole["tables"].items()}
        official = [name for name in columns["page"] if name in order]
        self.assertEqual(official[:2], ["Classic", "Parsoid"])
        glance = page.split("## At a glance")[1].split("## How it was measured")[0]
        told = json.loads(made["parser-features.json"])["overview"]
        groups = list(dict.fromkeys(one["group"] for one in told))
        first, *opened = glance.split("<details>")
        opened = [re.sub("&#8203;", "", one) for one in opened if one.count("<b>")]
        kinds = {group: [one["kind"] for one in whole["glance"] if one["group"] == group]
                 for group in groups}
        self.assertEqual({tuple(some) for some in kinds.values()},
                         {("page",), ("text",), ("page", "text")})

        def beginnings(text):
            """The parsers of the rows of the first table of a text."""
            text = re.sub("&#8203;", "", text)
            rows = re.search(r"^\| Parser \|.*\n\| ---.*\n((?:\|.*\n)+)", text, re.MULTILINE)[1]
            return [re.sub(r"^\[|\]\(.*|\*", "", row.split(" | ")[0].removeprefix("| "))
                    for row in rows.splitlines()]
        self.assertEqual([beginnings(one) for one in opened], [list(dict.fromkeys(
            name for kind in kinds[group] for name in whole["tables"][kind]["every"]))
            for group in groups])
        mains = [first.split(f"### {heading}\n")[1] for heading in make.overview.HEADINGS.values()]
        self.assertEqual(list(map(beginnings, mains)), list(columns.values()))
        lines = re.findall(r"^\| Parser \| \[.*", first, re.MULTILINE)
        self.assertEqual(re.findall(r"\[([^\]]+)\]\(#group-", " ".join(lines).replace("&nbsp;", "")),
                         [make.overview.SHORT.get(one["group"], one["group"])
                          for one in whole["glance"]])
        # Who has no row is told by name below the table, and stands elsewhere.
        narrower = first.split("### Narrower parsers")[1].split("\n### ")[0].replace("&#8203;", "")
        for kind, one in whole["tables"].items():
            asked = {name for some in whole["glance"] if some["kind"] == kind
                     for name in some["cells"]}
            self.assertEqual(set(one["every"]), asked)
            for name in set(one["every"]) - set(one["parsers"]):
                self.assertIn(f"{name} (", first)
        main = {name for names in columns.values() for name in names}
        self.assertEqual(sorted(re.findall(r"^\| \[([^\]]+)\]\(http", narrower, re.MULTILINE)),
                         sorted({name for one in told for name in one["cells"]} - main))
        self.assertEqual(whole["tiers"], {
            "main": sorted(main, key=str.lower),
            "narrower": re.findall(r"^\| \[([^\]]+)\]\(http", narrower, re.MULTILINE)})
        self.assertEqual(groups, list(dict.fromkeys(row.group for row in make.overview.rows())))
        self.assertEqual(sorted(one["row"] for one in told),
                         sorted(row.name for row in make.overview.rows()))
        # The guide is short, and each cell is one word, as a picture that is there.
        guide = first[:first.index("###")].strip().splitlines()
        self.assertLessEqual(len(guide), 5)
        rows = [line for main in mains for line in
                re.findall(r"^\| \[.*", main.split("\n### ")[0], re.MULTILINE)]
        self.assertEqual(len(rows), sum(map(len, columns.values())))
        for line in rows:
            for cell in line.split(" | ")[1:]:
                found = re.fullmatch(r"!\[([a-z ]+)\]\((parser-features/[a-z-]+\.svg)\)"
                                     r"(?:&nbsp;(?:\\\*)?\??)?(?: \|)?", cell)
                self.assertTrue(found, cell)
                self.assertIn(f">{found[1]}</text>", made[found[2]])
        for one in told:
            for state in one["cells"].values():
                self.assertEqual("from" in state, state["state"] != "unknown")
                self.assertEqual("url" in state, state.get("from") not in ("run", "tests") and "from" in state
                                 or "says" in state)

    def test_mediawiki4s_is_a_parser_like_the_others(self):
        made = make.documents()
        page, told = made["parser-features.md"], json.loads(made["parser-features.json"])
        order = [one["name"] for one in told["parsers"] if "makes" not in one]
        self.assertEqual(sorted(order, key=str.lower), [
            "Bliki", "mediawiki4s", "mwlib", "react-wikitext", "scatter-wikitext-expand",
            "Sweble", "wikiapi", "WikiExtractor", "wikiparser-java", "wikiparser-node",
            "wikitexthtml", "wikitextprocessor", "XOWA"])
        self.assertEqual({one["name"]: one["makes"] for one in told["parsers"] if "makes" in one},
                         {"rWikiText": ["html"], "wikitext2html": ["html"],
                          "WikiCloth": ["html"], "wtf_wikipedia": ["html"],
                          "WikiOxide": ["plain"], "wikrs": ["plain"]})

        def mean(name):
            return sum(0 if isinstance(one, str) else one["passed"] / one["of"]
                       for one in told["official"][name].values())
        self.assertEqual(order, sorted(order, key=lambda name: (-mean(name), name.lower())))
        for one in told["parsers"]:
            self.assertLessEqual({"name", "version", "about", "url", "told", "notes", "says"},
                                 set(one), one["name"])
            self.assertFalse({"for", "not_aim"} & set(one), one["name"])
            self.assertIn(f"- **[{one['name']} {one['version']}]({one['url']})**", page)
        self.assertEqual({tuple(one["cells"]) for one in told["overview"]}, {(
            "Classic", "Parsoid", *(one["name"] for one in told["parsers"]),
            "mwparserfromhell", "MwParserFromScratch", "ParseWiki", "wikitextparser")})
        for line in page.splitlines():
            if line.startswith(("| Name | Wiki |", "| Probe |")):
                places = [line.index(name) for name in order]
                self.assertEqual(places, sorted(places), line)
        # "We" are those who made the page, not a parser.
        self.assertEqual(re.findall(r"\b(?:[Oo]urs|[Oo]ur (?:own )?(?:wikitext )?modules|[Ww]e "
                                    r"(?:tell|lack|do|believe|differ))\b", page), [])

    def test_the_official_tests_have_the_same_place_for_all(self):
        made = make.documents()
        page = made["parser-features.md"].split("### The official tests")[1].split("\n## ")[0]
        page = page.replace("&#8203;", "")
        told = json.loads(made["parser-features.json"])["official"]
        rows = re.findall(r"^\| ([^|]+) \|", page.split("| *Left out* |")[1].split("\n\n")[0],
                          re.MULTILINE)
        self.assertEqual(rows, list(told))
        self.assertEqual({len(suites) for suites in told.values()}, {4})
        # Each test is of one row, and each suite in the order once.
        make.official.check_parts([row.suite for row in make.overview.rows() if row.suite],
                                  make.official.judge_states(), make.official.pinned())
        # What is left out and what is not run is told line by line, with its reason.
        for tests, reason in make.official.table_of_reasons():
            self.assertRegex(page, rf"(?m)^  - .*: {re.escape(reason)}\.$")
        for path, reason in make.official.not_run().items():
            self.assertIn(f"`{path.split('/')[1]}`: {reason}.", page)

    def test_a_row_of_times_does_not_speak_for_conditions(self):
        rows = {row.name: row.suite for row in make.overview.rows()}
        self.assertEqual({name: len(make.official.part_of(rows[name])[1]) for name in (
            "conditions and calculation", "dates", "text functions")},
            {"conditions and calculation": 18, "dates": 17, "text functions": 8})

    def test_mediawiki4s_has_remarks_as_the_others(self):
        page = make.documents()["parser-features.md"]
        self.assertRegex(page, r"(?m)^- \*\*mediawiki4s\*\*, Scribunto's libraries: .*`mw\.site`")
        self.assertRegex(page, r"(?m)^- \*\*mediawiki4s\*\*, items in modules: ")

    def test_every_link_within_the_page_leads_to_a_heading(self):
        page = make.documents()["parser-features.md"]
        links = set(re.findall(r"\]\((#[^)]+)\)", page))
        self.assertGreater(len(links), 10)
        named = {f"#{name}" for name in re.findall(r'^<a name="([^"]+)"></a>$', page, re.MULTILINE)}
        self.assertFalse(named & make.columns.anchors(page))
        self.assertEqual(links - make.columns.anchors(page) - named, set())

    def test_the_gaps_stand_by_their_use(self):
        made = make.documents()
        told = json.loads(made["parser-features.json"])
        self.assertLessEqual(set(told["use"]), set(told["counted"]))
        gaps = made["parser-features.md"].split("## Gaps")[1].split("## By language")[0]
        table, by_wiki = gaps.split("### The most used gaps of each wiki")
        names = [line.split("`")[1] for line in table.splitlines() if line.startswith("| `")]
        self.assertEqual(names[0], "templatedata")
        in_part = table.split("### Right in part")[1]
        self.assertIn("| `pages` | tag |", in_part)
        self.assertIn("| `mw.wikibase` | Lua library |", in_part)
        self.assertIn("| `invoke` |", in_part)
        self.assertNotIn("| `math` |", in_part)
        self.assertNotIn("mw.ext.data", names)
        lacked = {r["name"] for r in told["names"] if r["state"] != "yes"}
        self.assertEqual(lacked - set(names), set())
        for wiki, count in told["use"].items():
            self.assertIn(f"| {wiki} | {count['pages']:,} |", by_wiki)

    def test_a_library_has_its_state_from_the_pages_that_read_it(self):
        counts = {"firstwiki": {"names": {("library", name): {} for name in
                                          ("mw.ext.data", "mw.x", "mw.y")}}}
        saved = [{"kind": "library", "name": "mw.x", "same": 4, "told": 1, "silent": ["x-1"],
                  "problems": ["NoLanguage:zh"]}]
        found = {r["name"]: r for r in make.libraries(counts, saved)}
        self.assertEqual({name: r["state"] for name, r in found.items()},
                         {"mw.ext.data": "yes", "mw.x": "partly", "mw.y": "no, says so"})
        self.assertEqual(make.short(found["mw.x"]), "partly 4/6, **silent**")
        self.assertEqual(found["mw.y"]["problems"], ["NoLuaLibrary:mw.y"])

    def test_a_tag_and_a_function_of_one_name_have_wikis_of_their_own(self):
        also = {"tag x": ["a"], "call x": ["b"]}
        self.assertEqual(make.names_with([("tag", "x"), ("call", "x")], also),
                         "`x` (also a), `x` (also b)")

    def test_a_name_that_only_scans_have_is_not_used_on_the_wiki(self):
        counts = {"a": {"names": {("call", "x"): {"all": 0, "scans": 5}}},
                  "b": {"names": {("call", "x"): {"all": 1, "scans": 0}}}}
        self.assertEqual(make.used_on({"kind": "call", "name": "x"}, counts), "1")

    def test_a_wiki_that_is_still_to_be_counted_is_told(self):
        left = make.to_come({"a": "Wikipedias", "b": "Wikisources"}, {"a": {}})
        self.assertIn("1 of 2", left)
        self.assertIn("b", left)
        self.assertNotIn("still", make.to_come({"a": "Wikipedias"}, {"a": {}}))

    def test_a_bar_in_a_cell_does_not_end_it(self):
        self.assertEqual(make.cell("a|b"), "a\\|b")


if __name__ == "__main__":
    unittest.main()
