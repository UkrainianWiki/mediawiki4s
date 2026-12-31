#!/usr/bin/env python3
"""What a parser shows that gives no expanded text, counted by the words of its page.

Such a parser is asked the probes alone, so a feature that its documentation or source has "partly"
would count a half, however much of it is right. `run.py {parser} --words all` asks it the pages of
the official tests of ParserFunctions and of the cases of functions and variables too, each for its
page, and writes results/words-{parser}-{version}.tsv and results/words-official-{parser}-….tsv.
overview.py takes the counts in the place of the half.

words.py judge     asks MediaWiki for its own pages of these cases, by whose words a page is right,
                   and writes answers/words-1.47.jsonl (it needs Docker)

Run it with python3 -I.
"""

import html
import json
import pathlib
import subprocess
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import columns  # noqa: E402
import expansion  # noqa: E402
import official  # noqa: E402
import run  # noqa: E402
from common import (  # noqa: E402
    MEDIAWIKI, UNKNOWN, Refused, expands, gives_words, hashed, lines, once)
from overview import shows  # noqa: E402
from shown import Shown  # noqa: E402

# The suite whose pages need no Lua, which none of these parsers runs.
SUITE = "parserfunctions"
# What only a module asks for.
OF_MODULES = ("invoke", "mw.wikibase")
HERE = pathlib.Path(__file__).resolve().parent
ANSWERED = HERE / "answers" / "words-1.47.jsonl"
# How scripts/wikitext-truth.sh is asked for the pages of each set of cases: as the wiki was that
# answered the set, with the same extensions.
MODES = {"names": ("parsers", "uk"), "uk": ("parsers", "uk"), "en": ("parsers", "en"),
         "expansions": ("html",), "expansions-en": ("html", "en"), "items": ("wikidata",)}
# What a saved answer has of the wiki's, and not of what it was asked.
ANSWERS_OF_WIKI = ("judged", "given", "expanded", "defaultSort", "displayTitle", "usage")


def of_page(page):
    """The words of a page in HTML, without blanks."""
    return "".join(Shown(page, set()).words)


def page_of(answer):
    """The page of an answer: the words of who writes no HTML are the text of one."""
    return html.escape(answer["plain"]) if "plain" in answer else answer["html"]


def state_of(case, answer):
    """What became of a case of `asked`, whose `expected` is MediaWiki's page. As `run.state_of`
    tells it of an expanded text."""
    if "html" not in answer and "plain" not in answer:
        return run.state_of(case, answer)
    is_right = of_page(page_of(answer)) == of_page(case["expected"])
    return run.SAME if is_right else run.OTHER


def test_state(case, answer):
    """What became of an official test, whose HTML is its own."""
    if answer.get("by") == run.ADAPTER:
        return UNKNOWN
    if answer.get("slow"):
        return official.SLOW
    is_right = "failed" not in answer and "cannot" not in answer and shows(
        case["html"], page_of(answer), [])
    return official.PASSED if is_right else official.FAILED


def wanted(about):
    if expands(about):
        raise Refused(f"{about['name']} gives its expanded text, which is compared itself")
    return "plain" if gives_words(about) else "html"


def of_functions(cases):
    """The cases of functions and variables that need no module."""
    return [case for case in cases if not run.is_probe(case) and case["name"] not in OF_MODULES]


def digest(case):
    """What tells that a case is no longer the one whose page MediaWiki gave."""
    return hashed([case["title"], case["text"], sorted(case["pages"].items()), case["expected"]])


def pages(cases, answers):
    """MediaWiki's page of each case of functions and variables, by the ids."""
    by_id, some = once(answers), of_functions(cases)
    if by_id.keys() != {case["id"] for case in some} or any(
            by_id[case["id"]]["case"] != digest(case) for case in some):
        raise Refused(f"{ANSWERED.name} is of other cases: run words.py judge again")
    return {id_: one["html"] for id_, one in by_id.items()}


def asked(about, cases, shown):
    """The cases of functions and variables, each for the page, which is right when it shows the
    words of MediaWiki's own (`shown`)."""
    want = wanted(about)
    return [{**case, "as": want, "expected": shown[case["id"]]} for case in of_functions(cases)]


def file_of(folder, about):
    return f"words-{folder}-{about['version']}.tsv"


def tests_file_of(folder, about):
    return f"words-official-{folder}-{about['version']}.tsv"


def again(folder):
    return f"python3 -I parser-features/run.py {folder} --words all"


def cells(results, folder, about, cases, head, shown):
    """The state of each case, None without a result."""
    path = pathlib.Path(results) / file_of(folder, about)
    if not path.is_file():
        return None
    try:
        return expansion.states_in(path, folder, asked(about, cases, shown), head)
    except Refused as refused:
        raise Refused(f"{refused} ({again(folder)})") from None


def of_names(cases, found, names, groups):
    """The state of each name and how many of its cases are right, by the rules for the parsers
    that give the expanded text. `names` has the group of each name."""
    rows = expansion.rows(cases, names, groups, [{"cells": found}])
    return {"names": columns.of_expansion(rows, 0, names),
            "cases": columns.counts_of(rows, 0, names),
            "not_firm": columns.not_firm(rows, 0, names)}


def of_tests(results, folder, about, head, judge, parts):
    """The share of the tests of each row, by what overview.tsv calls them."""
    file = tests_file_of(folder, about)
    states = official.read((pathlib.Path(results) / file).read_text(encoding="utf-8"), head, file)
    return {part: official.share(suite, judge, states, ids) for part in parts
            for suite, ids in [official.part_of(part)] if suite == SUITE}


def check_known(results, known):
    """Refuses a result that is of no parser, or of another version of it."""
    left = {path.name for path in pathlib.Path(results).glob("words-*.tsv")} - known
    if left:
        raise Refused(f"results/{min(left)} is of no parser, or of another version of it")


def with_counts(parsers, results, cases, names, groups, heads, judge, parts, shown):
    """The `parsers`, pairs of a folder's name and what is told of the parser, each with `words`
    where it was asked. `heads` gives the two heads that the results must have, `shown` has
    MediaWiki's page of each case."""
    known, made = set(), []
    cases = [case for case in cases if not run.is_probe(case)]
    for folder, about in parsers:
        head, tests_head = heads(folder)
        found = cells(results, folder, about, cases, head, shown)
        if found is None:
            made.append(about)
            continue
        known |= {file_of(folder, about), tests_file_of(folder, about)}
        some = [case for case in cases if case["id"] in found]
        used = {case["name"] for case in some}
        made.append({**about, "words": {
            **of_names(some, found, names, [line for line in groups if line[0] in used]),
            "tests": of_tests(results, folder, about, tests_head, judge, parts)}})
    check_known(results, known)
    return made


def questions(name, ids):
    """What MediaWiki is asked for the pages of a set of cases: its lines as they were asked before,
    with the numbers, files and items that they need."""
    file = {"names": run.ANSWERS / MEDIAWIKI,
            **{one: run.ANSWERS / "languages" / f"{one}.jsonl" for one in run.COUNTED},
            **{one: run.SAVED / files[0] for one, _, files in run.SAVED_SETS}}[name]
    _, *some = lines(file)
    first, more = [], {}
    if "entities" in some[0]:
        first = [{"entities": some[0]["entities"]}]
        more = {"MediaWiki:Wikibase-SortedProperties": some[0]["order"]}
    return first + [
        {**{key: value for key, value in one.items() if key not in ANSWERS_OF_WIKI},
         "pages": {**one["pages"], **more}} for one in some if one.get("id") in ids]


def judge():
    """Asks MediaWiki, and writes its pages."""
    folder = run.cache() / "words"
    folder.mkdir(parents=True, exist_ok=True)
    with open(ANSWERED, "w", encoding="utf-8") as file:
        for name, some in run.case_sets().items():
            cases = of_functions(some.cases)
            if not cases:
                continue
            mode, *language = MODES[name]
            given, taken = folder / f"{name}-in.jsonl", folder / f"{name}-out.jsonl"
            some = questions(name, {case["id"].partition("/")[2] for case in cases})
            given.write_text("".join(json.dumps(one, ensure_ascii=False) + "\n" for one in some),
                             encoding="utf-8")
            subprocess.run([HERE.parent / "scripts" / "wikitext-truth.sh", mode, given, taken,
                            *language], check=True)
            found = once([one for one in lines(taken) if "id" in one])
            for case in cases:
                one = found[case["id"].partition("/")[2]]
                page = one["classic"] if mode == "parsers" else one["html"]
                file.write(json.dumps({"id": case["id"], "case": digest(case), "html": page},
                                      ensure_ascii=False) + "\n")


if __name__ == "__main__":
    if sys.argv[1:] != ["judge"]:
        print(__doc__, file=sys.stderr)
        sys.exit(2)
    judge()
