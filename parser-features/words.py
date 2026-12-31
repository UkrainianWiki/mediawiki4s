"""What a parser shows that gives no expanded text, counted by the words of its page.

Such a parser is asked the probes alone, so a feature that its documentation or source has "partly"
would count a half, however much of it is right. `run.py {parser} --words all` asks it the pages of
the official tests of ParserFunctions and of the cases of functions and variables too, each for its
page, and writes results/words-{parser}-{version}.tsv and results/words-official-{parser}-….tsv.
overview.py takes the counts in the place of the half.
"""

import html
import pathlib
import re

import columns
import expansion
import official
import run
from common import UNKNOWN, Refused, expands, gives_words
from overview import shows
from shown import Shown

# The suite whose pages need no Lua, which none of these parsers runs.
SUITE = "parserfunctions"
# What only a module asks for.
OF_MODULES = ("invoke", "mw.wikibase")
CATEGORY = "14"
LINK = re.compile(r"\[\[(:?)([^\[\]|{}]*)(?:\|([^\[\]]*))?\]\]")


def of_page(page):
    """The words of a page in HTML, without blanks."""
    return "".join(Shown(page, set()).words)


def of_text(text, site):
    """The words that a reader sees of an expanded text: its links by their words, categories not
    at all, without the marks of bold text and the elements."""
    category = site["query"]["namespaces"][CATEGORY]
    names = {category[key].lower() for key in ("name", "canonical")}

    def link(found):
        colon, target, label = found.groups()
        if not colon and target.partition(":")[0].strip().lower() in names:
            return ""
        return target if label is None else label
    return of_page(re.sub("'{2,}", "", LINK.sub(link, text)))


def page_of(answer):
    """The page of an answer: the words of who writes no HTML are the text of one."""
    return html.escape(answer["plain"]) if "plain" in answer else answer["html"]


def state_of(case, answer, site):
    """What became of a case, as `run.state_of` tells it of an expanded text."""
    if "html" not in answer and "plain" not in answer:
        return run.state_of(case, answer)
    is_right = of_page(page_of(answer)) == of_text(case["expected"], site)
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


def asked(about, cases):
    """The cases of functions and variables that need no module, each for the page."""
    want = wanted(about)
    return [{**case, "as": want} for case in cases
            if not run.is_probe(case) and case["name"] not in OF_MODULES]


def file_of(folder, about):
    return f"words-{folder}-{about['version']}.tsv"


def tests_file_of(folder, about):
    return f"words-official-{folder}-{about['version']}.tsv"


def again(folder):
    return f"python3 -I parser-features/run.py {folder} --words all"


def cells(results, folder, about, cases, head):
    """The state of each case, None without a result."""
    path = pathlib.Path(results) / file_of(folder, about)
    if not path.is_file():
        return None
    try:
        return expansion.states_in(path, folder, asked(about, cases), head)
    except Refused as refused:
        raise Refused(f"{refused} ({again(folder)})") from None


def of_names(cases, found, names, groups):
    """The state of each name and how many of its cases are right, by the rules for the parsers
    that give the expanded text. `names` has the group of each name."""
    rows = expansion.rows(cases, names, groups, [{"cells": found}])
    return {"names": columns.of_expansion(rows, 0, names),
            "cases": columns.counts_of(rows, 0, names)}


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


def with_counts(parsers, results, cases, names, groups, heads, judge, parts):
    """The `parsers`, pairs of a folder's name and what is told of the parser, each with `words`
    where it was asked. `heads` gives the two heads that the results must have."""
    known, made = set(), []
    cases = [case for case in cases if not run.is_probe(case)]
    for folder, about in parsers:
        head, tests_head = heads(folder)
        found = cells(results, folder, about, cases, head)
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
