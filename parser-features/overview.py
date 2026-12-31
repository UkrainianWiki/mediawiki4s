"""The first tables of docs/parser-features.md: ten groups of things a parser may do, and whether
each parser does them, in a table for each of two kinds of parsers. overview.tsv has the rows;
make.py calls this."""

import collections
import csv
import enum
import json
import math
import pathlib
import re
from fractions import Fraction

import official
from common import (MEASURE, NO, NOT_MEASURED, ONLY_NOTHING, PARTLY, SAYS_SO, UNKNOWN, YES,
                    Refused, broken, by_parser, cell as escaped, code, marked, percent, table)
from shown import HIDDEN, VOID, Shown

HERE = pathlib.Path(__file__).resolve().parent

# What a cell comes from.
RUN, SAYS, TESTS = "run", "says", "tests"
# What the count of a cell that comes from a documentation or a source was made by.
WORDS = "words"
# An address of a program's source, where nobody says it but we read it so.
SOURCE = re.compile(r"[^?#]+\.(?:java|js|php|pyx?|rs|scala|toml|ts)(?:#.*)?")

KINDS = ("tag", "call", "switch", "cases")
# The group whose names may stand in another group too.
FAMILIES = "Families of wikis"

# What the parsers are for, each a table of its own: they make a page, or read and change wikitext.
PAGE, TEXT = "page", "text"
# The tables that a row stands in, by its cell in overview.tsv.
TABLES = {PAGE: (PAGE,), TEXT: (TEXT,), "both": (PAGE, TEXT)}

# A row of overview.tsv: `tables` are the kinds of parsers that it is asked of, `names` are pairs of
# a kind and a name, `probes` is the beginning of the ids of its probes, `ANY` or nothing, `suite`
# the official tests that speak for the row in the place of them (a suite, or some of its tests, see
# `official.part_of`), or nothing, `note` what a reader has to know of the row.
Row = collections.namedtuple("Row", "group name tables names probes suite note")


def tsv(path):
    """The rows of a TSV below its heading."""
    with open(path, encoding="utf-8", newline="") as file:
        return list(csv.reader(file, delimiter="\t", quoting=csv.QUOTE_NONE))[1:]


def rows_of(path, names):
    """The rows of the file, in its order. `names` are those of names.json and, of the kind `cases`,
    the rows that groups.tsv makes of the cases of one name."""
    projects = {wiki: project for wiki, _, project, *_ in tsv(HERE / "wikis.tsv")}
    known = {(one["kind"], one["name"]): one for one in names}
    of_project = collections.defaultdict(set)
    for key, one in known.items():
        having = {projects[wiki] for wiki in one["wikis"]}
        if len(having) == 1:
            of_project[having.pop()].add(key)
    lines = tsv(path)
    for line in lines:
        if len(line) != len(Row._fields):
            raise Refused(f"overview.tsv: {' '.join(line)} has not {len(Row._fields)} cells")
    for _, row, kind, *_ in lines:
        if kind not in TABLES:
            raise Refused(f"overview.tsv: {row} is in no table: {kind or 'nothing'} is none of "
                          f"{', '.join(TABLES)}")
    entries = [(group, row, TABLES[kind], re.split(r", (?=[a-z]+:)", some) if some else [], probes,
                suite, note) for group, row, kind, some, probes, suite, note in lines]
    of_families = {key for _, _, _, some, *_ in entries for entry in some
                   if entry.startswith("only:") for key in of_project[entry[len("only:"):]]}

    def taken(entry):
        kind, _, name = entry.partition(":")
        if kind == "only":
            found = of_project[name]
        elif kind == "area":
            found = {key for key, one in known.items()
                     if one["group"] == name and key not in of_families}
        else:
            found = {(kind, name)} & known.keys() if kind in KINDS else set()
        if not found:
            raise Refused(f"overview.tsv: nothing is called {entry}")
        return found
    rows = [Row(group, row, tables, frozenset(key for entry in some for key in taken(entry)),
                probes, suite, note) for group, row, tables, some, probes, suite, note in entries]
    seen, by_name = set(), {}
    for row in rows:
        if row.name in seen:
            raise Refused(f"overview.tsv has the row {row.name} twice")
        seen.add(row.name)
        for key in row.names if row.group != FAMILIES else ():
            if key in by_name:
                raise Refused(f"overview.tsv: {':'.join(key)} is in two rows, {by_name[key]} and "
                              f"{row.name}")
            by_name[key] = row.name
    left = known.keys() - {key for row in rows for key in row.names}
    if left:
        raise Refused("overview.tsv: no row takes "
                      + ", ".join(":".join(key) for key in sorted(left)))
    return rows


# The function whose cases groups.tsv divides into rows, which stand for it.
DIVIDED = ("call", "invoke")


def cases_of_groups():
    """The rows that groups.tsv makes of the cases of one name, as names of the kind `cases`. Their
    marks for code are left out."""
    found = dict.fromkeys((group, row.replace("`", "")) for _, _, group, row in
                          tsv(HERE / "groups.tsv"))
    return [{"kind": "cases", "name": row, "group": group, "wikis": []} for group, row in found]


def rows():
    names = json.loads((HERE / "names.json").read_text(encoding="utf-8"))["names"]
    return [row._replace(names=row.names - {DIVIDED}) for row in
            rows_of(HERE / "overview.tsv", [*names, *cases_of_groups()])]


def of_names(states):
    """Whether a row is there, by the states of its names. One that was not measured, or that has
    nothing but empty answers right, tells nothing."""
    told = {YES: YES, PARTLY: PARTLY, NO: NO, SAYS_SO: NO, NOT_MEASURED: None, ONLY_NOTHING: None}
    states = list(states)
    unknown = [state for state in states if state not in told]
    if unknown:
        raise Refused(f"no state of a name is called {unknown[0]}")
    return joined(told[state] for state in states)


def joined(found):
    """One state of several; None are left out."""
    some = {state for state in found if state is not None}
    if not some:
        return UNKNOWN
    return some.pop() if len(some) == 1 else PARTLY


# What a link to a page that is not there has behind it: it leads to the same page.
NOT_THERE = re.compile(r"\?action=edit&redlink=1$")
# A step of a path to an element, and what it may ask of an attribute: `[href]`, to be as in the
# expected page, or `[src=*]`, not to be empty.
STEP = re.compile(r"(\w+)(?:\[(\w+)(=\*)?\])?")


# Elements that show their letters as another does.
SAME_LETTERS = {"strong": "b", "em": "i"}


def found_at(path, parts):
    """The elements at the end of a `path`, from outside to inside (`table tr td`), that a page of
    `parts` has, and how often: each as its words and the attribute that has to be as expected."""
    steps = [STEP.fullmatch(step) for step in path.split()]
    if None in steps:
        raise Refused(f"no element is called {path}")
    steps = [step.groups() for step in steps]

    def is_step(element, step):
        name, key, filled = step
        tag = SAME_LETTERS.get(element["tag"], element["tag"])
        return tag == name and not (filled and not element["attributes"].get(key))
    opened, found = [], []
    for part in parts:
        if isinstance(part, str):
            opened.pop()
        elif not part[0]:
            if not any(one["tag"] in HIDDEN for one in opened):
                for one in opened:
                    one["words"] += part[1]
        else:
            one = {"tag": part[0], "attributes": dict(part[1:]), "words": ""}
            around = iter(opened)
            if is_step(one, steps[-1]) and all(
                    any(is_step(outer, step) for outer in around) for step in steps[:-1]):
                found.append(one)
            if one["tag"] not in VOID:
                opened.append(one)
    _, key, filled = steps[-1]
    return collections.Counter(
        (one["words"], NOT_THERE.sub("", one["attributes"].get(key) or "")
         if key and not filled else None) for one in found)


def shows(expected, html, elements):
    """Whether a page has the text of the `expected` one for a reader, and at each path of
    `elements` the elements that the expected one has there, with the same words in them, `strong`
    and `em` for `b` and `i` too. Other elements, attributes and spaces do not count."""
    one, other = Shown(expected, set()), Shown(html, set())
    text = "".join(other.words)
    if not text or text != "".join(one.words):
        return False
    return all(wanted and not wanted - found_at(path, other.parts)
               for path in elements for wanted in [found_at(path, one.parts)])


def probes_of(row, states):
    """The states of a row's probes, by their ids."""
    if not row.probes:
        return {}
    own = re.compile(rf"probe/{re.escape(row.probes)}(-\d+)?")
    return {id_: state for id_, state in states.items() if own.fullmatch(id_)}


# The state of a probe that ran. One that a parser cannot be asked at all has not run, nor one at
# which our adapter failed.
OF_PROBE = {"same": YES, "other": NO, "failed": NO, "slow": NO}


# In the place of a row's probes: any right answer that a parser gave in a run speaks for the row.
ANY = "any"


def by_any_run(parser):
    """The state of a row that asks for no more than that a parser gave some right answer in a run,
    with one such answer: a probe, else a name that is right at least in part."""
    probe = next(({id_: state} for id_, state in parser["probes"].items()
                  if OF_PROBE.get(state) == YES), None)
    name = next(([[*key, state]] for key, state in sorted(parser["names"].items())
                 if state in (YES, PARTLY)), None)
    if not (probe or name):
        return None, {}
    return YES, {"right": 1, "in_part": 0, "of": 1, "left": 0,
                 **({"probes": probe} if probe else {"names": name})}


def counts_in(names, parser):
    """Of each name that is right in part how many of its cases are right and how many there are,
    where they were counted."""
    of = parser.get("cases", {})
    some = [[*key, *of[key]] for key, state in names.items() if state == PARTLY and key in of]
    return {"counts": some} if some else {}


def by_words(row, parser, judged, asked, answer):
    """What a parser shows of a row that it is said to have, whole or in part, by the words of its
    pages (words.py): the row's official tests, else its functions and variables. None where a row
    is mostly tags, or functions of which no parser is `asked` a case. Every other row can be
    counted, so one without a count is refused, or what is said would count a half or a whole
    beside the others' counts."""
    calls = {key for key in row.names & judged & asked if key[0] == "call"}
    if not row.suite and 2 * len(calls) <= len(row.names & judged):
        return None
    told, why = parser.get("words"), "nobody counted what it shows of it"
    if told and row.suite in told["tests"]:
        share = told["tests"][row.suite]
        if isinstance(share, official.Share):
            return {"by": WORDS, "tests": {"passed": share.passed, "of": share.of}}
        why = f"its share of the official tests is {share}"
    if told and not row.suite:
        names = {key: told["names"][key] for key in sorted(calls) if key in told["names"]}
        states = [of_names([state]) for state in names.values()
                  if state not in (NOT_MEASURED, ONLY_NOTHING)]
        if 2 * len(states) >= len(calls):
            return {"by": WORDS, "right": states.count(YES), "in_part": states.count(PARTLY),
                    "of": len(states), **counts_in(names, told)}
    raise Refused(f"{parser['name']}: {row.name} is \"{answer}\" by what is said, and {why}: "
                  "python3 -I parser-features/run.py {parser} --words all")


def by_run(row, parser, judged):
    """What the runs of a parser say of a row: its state, or None, with how many names and probes
    are right, right in part, asked and left out, and with them all.
    `judged` are the names of which MediaWiki's answer is known. A few of them do not speak for the
    row: without a probe a parser has to be asked for half."""
    if row.probes == ANY:
        return by_any_run(parser)
    given = probes_of(row, parser["probes"])
    probes = {id_: state for id_, state in given.items() if state in OF_PROBE}
    names = {key: parser["names"][key] for key in sorted(row.names) if key in parser["names"]}
    behind = {**({"probes": probes} if probes else {}),
              **({"names": [[*key, state] for key, state in names.items()]} if names else {})}
    asked = [state for state in names.values() if state not in (NOT_MEASURED, ONLY_NOTHING)]
    if not probes and 2 * len(asked) < len(row.names & judged):
        return None, behind
    states = [OF_PROBE[state] for state in probes.values()] + [of_names([one]) for one in asked]
    if not states:
        return None, behind
    return joined(states), {"right": states.count(YES), "in_part": states.count(PARTLY),
                            "of": len(states), **counts_in(names, parser),
                            "left": len(row.names) - len(asked)
                            + len(given) - len(probes),
                            **behind}


# Where it says so: outside, or a file of this repository (columns.py looks whether it is there).
ADDRESS = re.compile(r"(?:https://|\.\./)\S+")


def check_says(parser, rows):
    """Refuses what a parser's documentation is told to say without an address, of a row that is not
    there or twice of one row."""
    known, seen = {row.name for row in rows}, set()
    entries = [(entry["row"], entry) for entry in parser["says"]]
    remarks = [(row, None) for one in parser["remarks"] for row in one["rows"]]
    for row, entry in [*entries, *remarks]:
        where = f"{parser['name']}: what is said of {row}"
        if row not in known:
            raise Refused(f"{where} is of no row of overview.tsv")
        if entry is None:
            continue
        if row in seen:
            raise Refused(f"{where} is there twice")
        if not ADDRESS.fullmatch(entry.get("url", "")):
            raise Refused(f"{where} needs the address where it stands")
        if entry.get("answer", YES) not in (YES, PARTLY, NO):
            raise Refused(f"{where} is neither yes, partly nor no")
        seen.add(row)


DAY = re.compile(r"\d{4}-\d\d-\d\d")


def check_purpose(parser):
    """Refuses a parser of which nobody told in a sentence what it is, what it is written in and when
    it was changed last. That is for the reader and decides nothing."""
    if not parser.get("purpose"):
        raise Refused(f"{parser['name']}: `purpose` needs a sentence of what it is")
    if not parser.get("language"):
        raise Refused(f"{parser['name']}: `language` needs what it is written in")
    if not DAY.fullmatch(parser.get("changed", "")):
        raise Refused(f"{parser['name']}: `changed` needs the day of its source's last change")


def of_said(entry):
    """The state of what a documentation says, or a source shows."""
    answer = entry["answer"]
    return f"{answer}, by its source" if SOURCE.fullmatch(entry["url"]) else f"says {answer}"


# With fewer tests a cell has their number, and no share.
FEWEST_TESTS = 10


def of_tests(share, behind):
    """The cell of a row that goes by official tests. A parser without Lua lacks the row whole; what
    `by_run` found stands `behind` and does not count."""
    if not isinstance(share, official.Share):
        return {"state": NO if share == official.NO_LUA else share, "from": TESTS, **behind}
    return {"state": f"tests {percent(share.passed / share.of)}" if share.of >= FEWEST_TESTS
            else f"{share.passed} of {share.of} tests", "from": TESTS, **behind,
            "tests": share._asdict()}


def cell_of(row, parser, judged, asked=frozenset()):
    """The state of a row for a parser and what it comes from: a run, then what its documentation
    says or its source shows. What a run overrules stays beside it."""
    state, behind = by_run(row, parser, judged)
    said = next((entry for entry in parser["says"] if entry["row"] == row.name), None)
    remark = next((one["note"] for one in parser["remarks"] if row.name in one["rows"]), None)
    if row.suite and "parts" in parser:
        return of_tests(parser["parts"][row.suite], {
            **behind, **({"remark": remark} if remark else {})})
    found = {**behind,
             **({"says": said["answer"]} if said else {}),
             **({"url": said["url"]} if said else {}),
             **({"note": said["note"]} if "note" in (said or {}) else {}),
             **({"remark": remark} if remark else {})}
    if state:
        return {"state": state, "from": RUN, **found}
    if said:
        count = by_words(row, parser, judged, asked, said["answer"]) \
            if said["answer"] != NO else None
        return {"state": of_said(said), "from": SAYS, **found,
                **({"count": count} if count else {})}
    return {"state": UNKNOWN, **found}


def made(rows, parsers, judged, asked=frozenset()):
    """The rows with what each holds and a cell for each parser, `parsers` in the order of the
    columns."""
    for parser in parsers:
        check_says(parser, rows)

    def probes(row):
        ids = {id_ for parser in parsers for id_ in probes_of(row, parser["probes"])}
        return sorted((id_.removeprefix("probe/") for id_ in ids),
                      key=lambda id_: [int(part) if part.isdigit() else part
                                       for part in re.split(r"(\d+)", id_)])
    return [{"group": row.group, "row": row.name, "tables": list(row.tables), "note": row.note,
             "suite": row.suite,
             "names": [list(key) for key in sorted(
                 row.names, key=lambda key: (key[1].lower(), key))],
             "probes": probes(row),
             "cells": {parser["name"]: cell_of(row, parser, judged, asked)
                       for parser in parsers}}
            for row in rows]


WIKTIONARY = "Wiktionary"
# It waits for real pages.
NO_NAMES, NOT_YET = "no names of its own", "not measured yet"


def anchor(heading):
    """The address of a heading in a page of GitHub."""
    return "#" + re.sub(r"[^\w\- ]", "", heading.lower()).replace(" ", "-")


# How the ids of the probes of the programs begin (runs.py).
RUNS = "run-"
HALVES_HEADING = "How partly counts"
PROBES_HEADING, TESTS_HEADING = "The probes", "The official tests"


def link_of(cell, parser, places):
    """Where the page has what a cell comes from: a table of names when there is no probe, or when a
    name takes away from the state; else the probes. `places` gives the heading of a name's table
    for a parser."""
    if cell.get("from") == TESTS:
        return anchor(TESTS_HEADING)
    if cell.get("from") != RUN:
        return cell.get("url")
    names = [((kind, name), state) for kind, name, state in cell.get("names", [])
             if state not in (NOT_MEASURED, ONLY_NOTHING)]
    lesser = [key for key, state in names if state != YES]
    if lesser or not cell.get("probes"):
        return anchor(places(parser, lesser[0] if lesser else names[0][0]))
    return anchor(PROBES_HEADING)


def of_languages(states):
    """One state of a name that has a row for each language."""
    state = of_names(states)
    return NOT_MEASURED if state == UNKNOWN else state


HOW_TO_READ = "\n".join([
    "- To make a page, or its text with the templates put in, look at the first table; to read or "
    "change wikitext, at the second. In both, those that did best stand first, behind MediaWiki's "
    "two.",
    "- One word for each group of things a parser may do: it does **all**, **most**, "
    "**some**, **few** or **none** of them. Below a parser's name stand its language and the "
    "month of its last change.",
    "- `*`: some of it by the parser's documentation or source, not by a run. `?`: some of it is "
    "unknown and counts as not there. **unknown**: not run, and we found no word of it. \"All\" "
    "has to be run wherever any parser was.",
    "- Classic and Parsoid, in **bold**, are MediaWiki's two parsers and the measure for the "
    "others; Classic is the judge. Every "
    "[parser](#what-the-parsers-were-told) is judged by what it does, not by what its authors say "
    "of their aims: what it does not do is \"no\", for all alike, and what it does puts it into "
    "one table or both.",
    "- mediawiki4s's authors write this page and chose the names and cases where there are no "
    "official tests. A group's name leads to its features and [their "
    "counts](#the-features-and-their-counts).",
])

ROWS = [
    "### The features and their counts",
    "Open a group to see its features, the most widely supported first, with a row for each "
    "parser.",
    "\n".join([
        "- **tests n %**: the share of [the official tests](#the-official-tests) of the feature "
        "that "
        "the parser passes, or their number where they are fewer than ten. Our own cases do not "
        "count there; they are [below](#cases-right-by-area). Who gives no expanded text, as "
        "Parsoid, was not asked these tests.",
        "- **yes**, **partly, n of m**, **no**: we ran it, mostly as a Ukrainian wiki. A feature "
        "stands for some names (tags, functions, variables, areas of Lua) and probes (small pages "
        "made for these tables). Of the m that were measured n are right in every case. One that "
        "is right in some cases only is not among the n; it counts as \"in part\". So \"0 of 7 "
        "(6 in part)\" works for many pages: [the share of cases](#cases-right-by-area) tells how "
        "many, for an English wiki too. \"Yes\" is all m, \"no\" is none, not even in part.",
        "- **not measured**: so many names and probes of the feature are not in m. MediaWiki or "
        "the "
        "parser was not asked for them, or for too few cases, or all that was right was 0 or "
        "nothing, which a parser may always say. A \"yes\" does not speak for them.",
        "- **says yes**, **says partly**, **says no**: nobody ran it here; the parser's own "
        "documentation says so, at the link. **yes**, **partly** or **no, by its source**: its "
        "authors do not say it, we read it in its code, at the link. Where we tried something, a "
        "note below the table tells it. **n of m by its words**: such a parser gives no expanded "
        "text, so we compared the words of its pages: of the official tests, or of our cases of "
        "the feature's functions and variables.",
        "- **unknown** does not mean \"no\". **only … was run**: the others were not asked, so "
        "they had no chance to show it.",
        "- Classic's \"yes\" is so by definition, but in the features that "
        "[a program](#the-probes) was run for: there it was asked as the others were. Parsoid is "
        "compared by what a reader sees.",
        "- **The word of a group** is the mean of its features, each feature counting the same: a "
        "feature "
        "gives its share of official tests, else n of m, and what is right in part "
        "[by its count](#how-partly-counts); a "
        "\"yes\" that nobody ran gives 1, \"no\", \"unknown\" and "
        "\"not measured\" nothing. The feature of Wiktionary, which nobody measured yet, "
        "is left out. \"All\" is every feature whole, and needs a "
        "run of each feature that any parser was run for: resting on documentation or source "
        "there, "
        "it is \"most\" at best. \"Most\" is two thirds and "
        "more, \"some\" one third and more, \"few\" less than that, \"none\" nothing at all.",
    ]),
]


def probes_section(cases, parsers):
    """The probes, each with what became of it in each parser."""
    words = {"same": YES, "other": NO, "failed": "no, failed", "slow": "no, too slow",
             "cannot": "cannot be asked", "adapter": "our adapter failed"}
    asked = {"text": "expanded text", "html": "HTML"}

    def by_what(parser):
        """What was compared in the place of an expanded text."""
        return ", by its words" if parser.get("by_words") else \
            ", by its page" if parser.get("by_page") else ""
    return [
        "Small pages made for the first tables, for what no name stands for. Expanded text has to "
        "be MediaWiki's to the character. Who gives none, as Parsoid, has its page compared as "
        "HTML is, which tells less (\"by its page\"). Who writes no HTML either, but gives a page "
        "as words without markup, has these compared (\"by its words\"). HTML has to show the "
        "same words as the classic parser's and to have the elements named here, `strong` and "
        "`em` being as good "
        "as `b` and `i`; other elements, attributes and spaces do not count. The pages of "
        "`html-1` and "
        "`html-2` need templates. The texts are in "
        "[probes.jsonl](../parser-features/cases/probes.jsonl).",
        table(["Probe", "Wiki", "Asked for", *(parser["name"] for parser in parsers)], [
            [f"`{case['id'].removeprefix('probe/')}`", case["language"],
             asked[case["as"]] + (f" with {', '.join(f'`{one}`' for one in case['elements'])}"
                                  if case.get("elements") else ""),
             *(words.get(parser["probes"].get(case["id"]), "not asked")
               + (by_what(parser) if case["as"] == "text" else "")
               for parser in parsers)]
            for case in cases])]


def runs_section(cases, wanted, parsers):
    """The probes of the programs: how many of each row a parser has right, and each by itself."""
    asked = [parser for parser in parsers
             if any(id_.startswith(f"probe/{RUNS}") for id_ in parser["probes"])]
    states = {"same": YES, "other": NO, "failed": "no, failed", "slow": "no, too slow",
              "cannot": "–", "adapter": "our program failed"}
    by_row = {}
    for case in cases:
        by_row.setdefault(case["row"], []).append(f"probe/{RUNS}{case['id'].split('/')[1]}")

    def share(parser, ids):
        known = [state for id_ in ids for state in [parser["probes"][id_]] if state in OF_PROBE]
        return f"{known.count('same')} of {len(known)}" if known else "–"
    return [
        "**What a program does with a parser.** For each parser that has something to call we "
        "wrote a small [program](../parser-features/programs/README.md) as its documentation "
        "shows it, and asked all the same small pages: to change, add or remove a value of a "
        "call, to read one, to give the tree, the cells of tables and the items of lists. "
        "mediawiki4s's authors made the pages, 81 of them with their right answers before any "
        "parser was run, mediawiki4s too. Three, `run-tree-13` to `run-tree-15`, came after a "
        "first look at four parsers: each of the first twelve trees had a template call, so a "
        "parser that expands calls before it makes its tree could show nothing of what it has. "
        "All were asked them. mwlib, Bliki and XOWA have three right pages more by them, and "
        "mediawiki4s has all three wrong. The pages stand in "
        "[runs.jsonl](../parser-features/cases/runs.jsonl). MediaWiki was asked whether these are "
        "right: a changed call has to give the new value there, and the cells, items and elements "
        "are those of its page. In a change neither the blanks beside the marks of a call count "
        "nor how many blanks stand outside of it; in \"all but the change as it was\" every "
        "character does. Tables and lists are those of the page with its templates put in, for "
        "whoever can expand them. \"–\": the parser has nothing to call for it.",
        "**Who keeps the blanks around a value** that is changed: mwparserfromhell, "
        "wikitextparser (and wikitexthtml by it), Parsoid and mediawiki4s do by themselves. In "
        "the trees of Classic, wikiparser-node, Sweble, wikitextprocessor, XOWA and "
        "MwParserFromScratch they are part of the value, and our program puts them "
        "around the new one, as who uses these parsers would have to.",
        by_parser([], [marked(parser["name"]) for parser in asked], [
            (wanted[row], [], [share(parser, ids) for parser in asked])
            for row, ids in by_row.items()]),
        folded("Each of these pages", table(["Page", *(parser["name"] for parser in asked)], [
            [f"`{id_.removeprefix('probe/')}`",
             *(states[parser["probes"][id_]] for parser in asked)]
            for ids in by_row.values() for id_ in ids]))]


SUITES = {"lua": "Lua 5.1", "scribunto": "Scribunto", "wikibase": "Wikibase",
          "parserfunctions": "ParserFunctions"}


def not_asked(parsers):
    """Who gives no expanded text, and so was not asked the official tests."""
    return [parser["name"] for parser in parsers
            if parser.get("by_page") and "suites" not in parser and parser["name"] != "Parsoid"]


def order_of_columns(parsers):
    """How the parsers' order is made, with what each suite weighs in it."""
    asked = [parser for parser in parsers if "suites" in parser]
    of = {}
    for parser in asked:
        of.update({suite: share.of for suite, share in parser["suites"].items()
                   if isinstance(share, official.Share)})
    least, most = min(of, key=of.get), max(of, key=of.get)
    pages = not_asked(parsers)
    left = (f" Not asked, and so with 0: {', '.join(pages)}, which give no expanded text to "
            "compare." if pages else "")
    return (f"**The order of the parsers**, here and in every table but that of [parsers that read "
            f"or change wikitext]({anchor(HEADINGS[TEXT])}), goes by each one's "
            f"plain mean of its percentages in these {len(of)} suites, the highest first. A suite "
            f"that a parser cannot run counts 0. Every suite weighs "
            f"the same, whatever its size: {SUITES[least]}'s {of[least]} tests weigh as much as "
            f"{SUITES[most]}'s {of[most]}.{left}")


# Files of Scribunto's tests whose names are not those of a library `mw.…`.
LIBRARIES = {"Common": "the frame, `require` and the rest", "LibraryUtil": "`libraryUtil`"}


def libraries_table(parsers):
    """What each parser that runs Lua has of each library of Scribunto, the one with the most tests
    first."""
    asked = {parser["name"]: parser["files"]["scribunto"] for parser in parsers
             if parser.get("files", {}).get("scribunto")}
    of = {file: share.of for file, share in next(iter(asked.values())).items() if share.of}
    every = sum(of.values())

    def name(file):
        return LIBRARIES.get(file) or f"`mw.{file.removesuffix('Library').lower()}`"

    def told(share):
        return "not loaded" if share.not_loaded else \
            f"{percent(share.passed / share.of)}, {share.passed}"
    return table(["Library", "How many", *map(broken, asked)], [
        [name(file), f"{of[file]}, {percent(of[file] / every)} of all",
         *(told(files[file]) for files in asked.values())]
        for file in sorted(of, key=lambda file: (-of[file], file))])


def not_loaded(parsers):
    """The files of tests that do not begin in a parser, for each that has such."""
    found = [(parser["name"], file) for parser in parsers
             for share in parser.get("suites", {}).values() if isinstance(share, official.Share)
             for file in share.not_loaded]
    return "; ".join(f"{name}: " + ", ".join(f"`{file}`" for one, file in found if one == name)
                     for name in dict.fromkeys(name for name, _ in found))


def folded(title, *parts):
    return "\n\n".join([f"<details>\n<summary>{title}</summary>", *parts, "</details>"])


def official_table(suites, rows, parsers):
    """The suites, and what each parser that was asked has of each. `rows` are the names of the rows
    that they speak for, by the suites."""
    asked = [parser for parser in parsers if "suites" in parser]

    def told(share):
        if not isinstance(share, official.Share):
            return "runs no Lua" if share == official.NO_LUA else share
        count = f"{share.passed} of {share.of}"
        return f"{percent(share.passed / share.of)}, {count}" if share.of >= FEWEST_TESTS else count

    def feature(suite):
        found = [parser["suites"][suite.name] for parser in asked]
        some = next(one for one in found if isinstance(one, official.Share))
        return (f"[{SUITES[suite.name]}]({suite.about})",
                [", ".join(rows[suite.name]), str(some.of), str(some.left_out)],
                list(map(told, found)))
    return by_parser(["Features", "How many", "Left out"], [marked(one["name"]) for one in asked],
                     list(map(feature, suites)))


def official_section(suites, rows, parsers, reasons, not_run):
    """`reasons` are pairs of tests and why they are left out, `not_run` those of files by their
    paths."""
    of_suites = {}
    for row in rows:
        if row.suite:
            of_suites.setdefault(official.part_of(row.suite)[0], []).append(row.name)

    def names(tests):
        _, suite, file, *numbers = tests.split("/")
        return f"{SUITES[suite]}, `{file}`" + (f" {numbers[0]}" if numbers else "")

    def path(file):
        suite, name = file.split("/")
        return f"{SUITES[suite]}, `{name}`"
    return [
        "Lua's authors and MediaWiki's developers wrote these tests, for their own programs. We "
        "took them as they are, each at one commit, and ask every parser the same pages: those "
        "that MediaWiki 1.47 passes in our container, and no others.",
        official_table(suites, of_suites, parsers),
        order_of_columns(parsers),
        folded("Scribunto's tests by library", libraries_table(parsers)),
        "\n".join([
            "- **mediawiki4s was built with these tests at hand**, and mended where it failed "
            "them. Whether another parser's authors used them is not known. So its share says more "
            "of that work than of pages that nobody has tried.",
            "- A test counts when its whole answer is right. Lua's own tests are few and long: one "
            "mistake fails a whole file.",
            "- **runs no Lua**: such a parser was not asked further; its cell is \"no\". **not "
            "loaded**: files of tests of which nothing ran, since something that they need as "
            "they begin is lacking; all their tests count as not passed. "
            f"{not_loaded(parsers)}.",
            "- The tests ask for some things that Wikimedia's wikis have switched off, such as "
            "`setfenv` in modules and `{{#len:}}`.",
            "- Lines of Lua's files that no wiki could run are "
            "[cut](../parser-features/official/lua-cuts.tsv), for all parsers alike.",
            "- [How they are run](../parser-features/README.md#the-official-tests)."]),
        folded("Tests that are left out, and files that are not run", "\n".join([
            "- **Left out**, for all parsers, since MediaWiki does not pass them here:",
            *(f"  - {names(tests)}: {reason}." for tests, reason in reasons),
            "- **Not run**, for all parsers:",
            *(f"  - {path(file)}: {reason}." for file, reason in not_run.items()),
            "  - What the suites test in PHP, which no page can ask."]))]


def words(cell):
    """A cell of a row."""
    if "count" in cell:
        found = cell["count"]
        told = f"{found['tests']['passed']} of {found['tests']['of']} tests" if "tests" in found \
            else f"{found['right']} of {found['of']}" + in_brackets(
                [f"{found['in_part']} in part" if found["in_part"] else ""])
        return f"{cell['state']}, {told} by its words"
    if cell.get("from") != RUN:
        return cell["state"]
    beside = [f"{cell['in_part']} in part" if cell["state"] == PARTLY and cell["in_part"] else "",
              f"{cell['left']} not measured" if cell["left"] else ""]
    count = f", {cell['right']} of {cell['of']}" if cell["state"] == PARTLY else ""
    return cell["state"] + count + in_brackets(beside)


def in_brackets(some):
    some = ", ".join(filter(None, some))
    return f" ({some})" if some else ""


ALL, MOST, SOME, FEW, NONE = "all", "most", "some", "few", "none"
# The least share of a word, from the most to the least.
SHARES = ((ALL, Fraction(1)), (MOST, Fraction(2, 3)), (SOME, Fraction(1, 3)))
# What is right in part and has no count.
HALF = Fraction(1, 2)
OF_SAID = {"yes": Fraction(1), "partly": HALF, "no": Fraction(0)}
SAID = re.compile("yes|partly|no")


def share_of_names(found):
    """The mean of the names and probes: one that is right in part gives the share of its cases that
    are right, or a half where nobody counted them."""
    counts = [Fraction(same, cases) for *_, same, cases in found.get("counts", [])]
    left = found["in_part"] - len(counts)
    return Fraction(found["right"] + sum(counts) + HALF * left) / found["of"]


def share_of(cell):
    """How much of a row a parser does, from 0 to 1. What is unknown gives nothing, so that nobody
    gains by it."""
    found = cell.get("count", cell)
    if "tests" in found:
        return Fraction(found["tests"]["passed"], found["tests"]["of"])
    if cell.get("from") == RUN or "count" in cell:
        return share_of_names(found)
    if cell["state"] in (UNKNOWN, NOT_MEASURED):
        return Fraction(0)
    return OF_SAID[SAID.search(cell["state"])[0]]


# So many digits of a share are kept: with two, one just under a bar would look to be on it.
DIGITS = 4


def is_run(cell):
    return cell.get("from") == RUN or "tests" in cell


def share_by_halves(cell):
    """The share of a cell if all that is right in part counted a half, as it did until
    2026-12-31, and what is said to be right counted whole."""
    if "count" in cell:
        return OF_SAID[SAID.search(cell["state"])[0]]
    if cell.get("from") == RUN:
        return share_of({**cell, "counts": []})
    return share_of(cell)


def in_short(cells, others_run=(), share_of=share_of):
    """The cells of a group's rows in one word, with the share that it goes by, and whether some row
    was `said` and not run, or is `unknown`. `others_run` tells of each cell whether any parser was
    run for its row: without a run of its own there a parser has not "all"."""
    shares = list(map(share_of, cells))
    unknown = [cell for cell in cells if cell["state"] in (UNKNOWN, NOT_MEASURED)]
    if len(unknown) == len(shares):
        return {"word": UNKNOWN, "said": False, "unknown": False}
    mean = Fraction(sum(shares)) / len(shares)
    word = next((word for word, least in SHARES if mean >= least), FEW if mean else NONE)
    if word == ALL and any(run and not is_run(cell) for cell, run in zip(cells, others_run)):
        word = MOST
    return {"word": word, "share": round(float(mean), DIGITS),
            "said": any(cell.get("from") == SAYS for cell in cells), "unknown": bool(unknown)}


# What a parser has to do, at least in part, to stand in a table: put templates in or write HTML, or
# change wikitext.
MAKES_A_PAGE = ("expanded text", "HTML")
EDITING = "Editing"
OUTPUT, TEMPLATES, BASIC_HTML = "Output", "Templates", "Basic markup in HTML"


def kinds_of(found):
    """For each parser the tables that it stands in, by what the rows of `made` have of it. Whether a
    run shows it, or its documentation or source, is the same."""
    asked = {PAGE: [one for one in found if one["row"] in MAKES_A_PAGE],
             TEXT: [one for one in found if one["group"] == EDITING]}
    return {name: {kind for kind, rows in asked.items()
                   if any(share_of(one["cells"][name]) for one in rows)}
            for name in found[0]["cells"]}


def by_support(found, kinds, judges):
    """The rows of each group by how widely they are supported, the most widely first: by the mean
    share over the parsers but the `judges`, that stand in a table with the row by `kinds`. Rows with
    the same keep their order."""
    def support(one):
        shares = [share_of(cell) for name, cell in one["cells"].items()
                  if name not in judges and not kinds[name].isdisjoint(one["tables"])]
        return Fraction(sum(shares)) / len(shares) if shares else Fraction(0)
    return [one for mine in by_group(found).values() for one in sorted(
        mine, key=lambda one: (one["row"] == WIKTIONARY, -support(one)))]


# The ground, the letters and the edge of each word's picture. The scale differs by lightness too,
# for who does not tell red from green: the dark green is a little blue and the red a little yellow.
DARK, WHITE = "#1f2328", "#ffffff"
COLOURS = {
    ALL: ("#00452e", WHITE, "#3a8f6a"),
    MOST: ("#8fdba6", DARK, "#8fdba6"),
    SOME: ("#ffe45c", DARK, "#ffe45c"),
    FEW: ("#ee8a2f", DARK, "#ee8a2f"),
    NONE: ("#d73027", WHITE, "#d73027"),
    UNKNOWN: ("#c4cad1", DARK, "#c4cad1"),
}
# Beside the page, whose links to them are relative.
FOLDER = "parser-features"


def address(word):
    return f"{FOLDER}/{word}.svg"


def pictures():
    """The picture of each word by its address: GitHub takes no colours in a table."""
    return {address(word): (
        '<svg xmlns="http://www.w3.org/2000/svg" width="52" height="20" viewBox="0 0 52 20" '
        f'role="img">\n<title>{word}</title>\n'
        f'<rect x="0.5" y="0.5" width="51" height="19" rx="4" fill="{ground}" stroke="{edge}"/>\n'
        f'<text x="26" y="14" text-anchor="middle" font-family="sans-serif" font-size="11" '
        f'fill="{letters}">{word}</text>\n</svg>\n')
        for word, (ground, letters, edge) in COLOURS.items()}


def group_anchor(group):
    return "group-" + anchor(group)[1:]


def by_group(found):
    groups = {}
    for one in found:
        groups.setdefault(one["group"], []).append(one)
    return groups


def alone(rows):
    """The one parser that was run for the rows, if it was one."""
    ran = {name for one in rows for name, cell in one["cells"].items()
           if is_run(cell)}
    return ran.pop() if len(ran) == 1 else None


def only_one_run(rows):
    """What to say below a table of rows of which one parser alone was run."""
    by_name = {}
    for one in rows:
        by_name.setdefault(alone([one]), []).append(one["row"])
    return [f"- **Only {name} was run** for: {'; '.join(some)}." for name, some in by_name.items()
            if name]


def glance(found, parsers, share_of=share_of):
    """Each group with a word for each parser. What is not measured yet has no part in it."""
    def line(rows):
        run = [any(map(is_run, one["cells"].values())) for one in rows]
        return {parser["name"]: in_short([one["cells"][parser["name"]] for one in rows], run,
                                         share_of)
                for parser in parsers}
    return [{"group": group, "cells": line([one for one in mine if one["row"] != WIKTIONARY])}
            for group, mine in by_group(found).items()]


# One of the first tables: its `kind`, the `groups` of `glance` with a cell for each parser of the
# kind, the names of the `parsers` that have a row, and of `every` parser of the kind.
Table = collections.namedtuple("Table", "kind groups parsers every")
# The group that says nothing of how well a parser reads or changes wikitext.
SOURCES = "Where the data comes from"


class Tier(enum.Enum):
    """Where a parser that was run stands: in a first table, or in the table
    of narrower ones."""
    MAIN = "main"
    NARROWER = "narrower"


def tier_of(cells, kind):
    """The tier of a parser for a table of `kind`, by its words of the groups (`in_short`), which go
    by the shares before these are rounded. It is the same bar for all, and knows no names: who
    makes a page needs "some" of Templates, and "most" of Output or of basic HTML; who reads or
    changes wikitext needs "most" of Editing."""
    def has(group, *words):
        return cells.get(group, {"word": UNKNOWN})["word"] in words
    high = (ALL, MOST)
    fits = has(EDITING, *high) if kind == TEXT else \
        has(TEMPLATES, *high, SOME) and (has(OUTPUT, *high) or has(BASIC_HTML, *high))
    return Tier.MAIN if fits else Tier.NARROWER


def support_of(cells):
    """How much of the groups of a table a parser has: the mean of their shares. What is unknown
    gives nothing."""
    return math.fsum(cell.get("share", 0) for cell in cells) / len(cells) if cells else 0


def mean_of_tests(parser):
    """The mean of a parser's shares of the official tests. A suite without a share gives nothing,
    so that nobody gains by it, and so do all when it was not asked."""
    shares = [Fraction(share.passed, share.of) if isinstance(share, official.Share) else Fraction(0)
              for share in parser.get("suites", {}).values()]
    return sum(shares, Fraction(0)) / len(shares) if shares else Fraction(0)


def tables(found, parsers, kinds, judges=()):
    """The first tables: for each kind of parsers its groups, who is asked of it by `kinds`, and who
    has a row by `tier_of`. MediaWiki's own (`judges`) have one always and stand first. The others
    that make a page stand by their official tests, and those with the same by their shares in the
    table; no such tests are of reading and changing, so there the shares alone decide, but for
    where the data comes from."""
    made = []
    for kind in (PAGE, TEXT):
        some = [parser for parser in parsers if kind in kinds[parser["name"]]]
        groups = [{"kind": kind, **one} for one in glance(
            [one for one in found if kind in one["tables"]], some)]
        cells = {one["name"]: [group["cells"][one["name"]] for group in groups] for one in some}
        ordering = {one["name"]: [group["cells"][one["name"]] for group in groups
                                  if kind == PAGE or group["group"] != SOURCES] for one in some}
        tests = {one["name"]: mean_of_tests(one) if kind == PAGE else 0 for one in some}
        names = sorted(cells, key=lambda name: (name not in judges, *(
            () if name in judges else (-tests[name], -support_of(ordering[name]), name.lower()))))
        tiers = {name: tier_of({one["group"]: one["cells"][name] for one in groups}, kind)
                 for name in names}
        made.append(Table(kind, groups, [name for name in names if name in judges
                                         or tiers[name] == Tier.MAIN], names))
    return made


def narrower(made, parsers):
    """The names of those that stand in no first table, in the alphabet's order."""
    main = {name for one in made for name in one.parsers}
    return sorted({parser["name"] for parser in parsers} - main, key=str.lower)


def tiers(made, parsers):
    """The names of each tier."""
    low = narrower(made, parsers)
    return {Tier.MAIN.value: sorted((parser["name"] for parser in parsers
                                     if parser["name"] not in low), key=str.lower),
            Tier.NARROWER.value: low}


def picture(cell):
    marks = ("\\*" if cell["said"] else "") + ("?" if cell["unknown"] else "")
    return f"![{cell['word']}]({address(cell['word'])})" + (f"&nbsp;{marks}" if marks else "")


def month(day):
    return day[:len("2026-12")]


def introduced(parser):
    """A parser at the beginning of its row, with what it is written in and the month of its last
    change below its name: columns of their own would make the table wider than a page."""
    changed = month(parser["changed"]).replace("-", "&#8209;")
    return f"{marked(parser['name'], parser['url'])}<br>{parser['language']}, {changed}"


# The groups whose names are too long for the first tables, with the head of their column there.
SHORT = {"Tags of extensions": "Tags", "Where the data comes from": "Data"}


def shortened(one):
    """What the short heads of a table of `tables` stand for."""
    return "; ".join(f"*{SHORT[group['group']]}*: {group['group'][0].lower()}{group['group'][1:]}"
                     for group in one.groups if group["group"] in SHORT)


# A browser makes a picture smaller where the words of its column's name are shorter than it.
WIDTH_OF_A_PICTURE = 5


def wide(name):
    """The name of a column of pictures, with a space at both ends if all its words are short."""
    missing = WIDTH_OF_A_PICTURE - max(map(len, name.split()))
    space = "&nbsp;" * max(missing, 0)
    return f"{space}{name}{space}"


# A change of a share by so many points of a percent is told by its name.
TOLD = 3


def moved(found, parsers, kinds):
    """What the counts change against a half for each: who gained and who lost at least `TOLD`
    points in a group, by the numbers that a table shows, and who has another word."""
    gained, lost, words_ = {}, {}, {}
    for kind in (PAGE, TEXT):
        rows = [one for one in found if kind in one["tables"]]
        some = [parser for parser in parsers if kind in kinds[parser["name"]]]
        for now, before in zip(glance(rows, some), glance(rows, some, share_by_halves)):
            group = now["group"]
            for name, cell in now["cells"].items():
                old = before["cells"][name]
                was, is_ = (round(100 * one.get("share", 0)) for one in (old, cell))
                if abs(is_ - was) >= TOLD:
                    (gained if is_ > was else lost).setdefault(name, {})[group] = \
                        f"{group} {was} to {is_} %"
                if old["word"] != cell["word"]:
                    words_.setdefault(name, {})[group] = \
                        f"{group}, {cell['word']} in the place of {old['word']}"

    def line(head, of):
        return f"- **{head}**: " + "; ".join(
            f"{name} ({', '.join(some.values())})" for name, some in of.items()) + "."
    return [line(head, of) for head, of in (
        ("Gained", gained), ("Lost", lost), ("Another word", words_)) if of]


def halves(found, parsers, kinds):
    """How what is right in part counts, what that changes, and for whom a half is left, by the
    rows with their cells."""
    left = {}
    for one in found:
        for name, cell in one["cells"].items():
            some = cell.get("count", cell)
            if cell["state"] in (UNKNOWN, NOT_MEASURED) or "tests" in some:
                continue
            if cell.get("from") == RUN or "count" in cell:
                is_left = some["in_part"] > len(some.get("counts", []))
            else:
                is_left = SAID.search(cell["state"])[0] == PARTLY
            if is_left:
                left.setdefault(name, []).append(one["row"])
    changes = moved(found, parsers, kinds)
    return [
        f"#### {HALVES_HEADING}",
        "Something that works in part counts by how much of it works, wherever we counted that: a "
        "function that is right in 3 of its 10 cases gives 30 % of a function, and a feature of "
        "which a parser shows 5 of 18 official tests right gives 28 % of a feature. This holds for "
        "every parser, mediawiki4s too. The official tests of a parser that gives an expanded text "
        "always counted so. Until 2026-12-31 a half was counted for a name that is right in part, "
        "and for a feature that a parser without an expanded text is said to have in part. **We "
        "changed that after we had seen the results**, since a half was more than some parsers "
        "show and less than others do. WikiCloth left the first table by it, and the order of the "
        "others stayed.",
        "**Tags are not counted alike for all.** A tag that is right in part counts by its cases "
        "for mediawiki4s, from the tests of its own authors, who write this page, and by the "
        "compared pages for Parsoid. For the other parsers nobody counted the cases of tags, so "
        "what they have in part there keeps a half, which may be more or less than they do.",
        *([f"What differs by {TOLD} points or more from a half for each, and which words:\n\n"
           + "\n".join(changes)] if changes else []),
        *(["A half is left only where nobody counted: "
           + "; ".join(f"{name} ({', '.join(rows)})" for name, rows in left.items()) + "."]
          if left else [])]


def without_not_firm(parser):
    """The parser as if it had none of its names that are right only by answers that are empty or
    leave a call as it is written."""
    names = {key: NO if key in parser.get("not_firm", ()) else state
             for key, state in parser["names"].items()}
    more = {"words": without_not_firm(parser["words"])} if "words" in parser else {}
    return {**parser, "names": names, **more}


def had(row, name):
    """How many names and probes of a row a parser has, whole or in part."""
    cell = row["cells"][name]
    some = cell.get("count", cell)
    return some.get("right", 0) + some.get("in_part", 0)


def doubtful(found, less, parsers, kinds):
    """Who has names only by answers that a parser without them may give too, and the most that
    this adds to a share of Templates: `less` are the rows without these names."""
    numbers = {name: sum(had(one, name) - had(other, name)
                         for one, other in zip(found, less) if one["group"] == TEMPLATES)
               for parser in parsers for name in [parser["name"]] if PAGE in kinds[name]}
    some = [one for one in parsers if numbers.get(one["name"])]
    if not some:
        return []

    def cells(rows):
        return {group["group"]: group["cells"] for group in glance(rows, some)}
    now, then = cells(found), cells(less)

    def told(name, number):
        was, is_ = (round(100 * one[TEMPLATES][name]["share"]) for one in (now, then))
        change = f"{was} to {is_} %" if was != is_ else f"{was} % with and without"
        return f"{name} ({number} name{'s' if number > 1 else ''}, {change})"

    def tier(groups, name):
        return tier_of({group: line[name] for group, line in groups.items()}, PAGE)
    moves = [one["name"] for one in some if tier(now, one["name"]) != tier(then, one["name"])]
    return [
        "**Some names are right in part only by empty answers.** In these cases MediaWiki's answer "
        "is nothing, or a broken call that stays as it is written, and a parser that does not know "
        "the name may give the same. Templates with these names and, if they counted nothing, "
        "without: " + "; ".join(told(one["name"], numbers[one["name"]]) for one in some) + ". "
        + (f"Without them the first table would not have {', '.join(moves)}." if moves else
           "No parser would leave the first table by it.")]


def groups_table(one, parsers):
    """A row for each parser of a table of `tables`, with its word of each group, whose name leads
    to the group's features."""
    by_name = {parser["name"]: parser for parser in parsers}
    mine = [by_name[name] for name in one.parsers]

    def head(name):
        return f"[{wide(SHORT.get(name, name))}](#{group_anchor(name)})"
    return by_parser([], list(map(introduced, mine)), [
        (head(group["group"]), [],
         [picture(group["cells"][name]) for name in one.parsers]) for group in one.groups])


HEADINGS = {PAGE: "Parsers that make a page", TEXT: "Parsers that read or change wikitext"}
INTRODUCTIONS = {
    PAGE: "They put templates in or write HTML. The bar: \"some\" of Templates or more, and "
          "\"most\" of Output or of Basic markup in HTML. Hardly a page of a wiki is without "
          "templates. **We chose the bars of both tables with these results in view**; a program "
          "applies them, to mediawiki4s as to the others, and MediaWiki's two always have a "
          "row, as the measure. Behind these two the others stand by the mean of their shares of "
          "[four suites of official "
          "tests](#the-official-tests), which mediawiki4s was built with, and those with the same "
          "mean by their shares in this table.",
    TEXT: "They change wikitext. The bar: \"most\" of Editing or more. No official tests are "
          "of that, so behind MediaWiki's two they stand by the mean of their shares in this "
          "table, without the group of where the data comes from, which says nothing of reading. "
          "What was run is by [small pages](#the-probes) that mediawiki4s's authors made, nearly "
          "all before they ran any parser, with right answers that MediaWiki confirms."}


def enumerated(names):
    """Names in a sentence: "A", "A and B", "A, B and C"."""
    *others, last = names
    return f"{', '.join(others)} and {last}" if others else last


def introduction(one, parsers):
    """What stands above a table of `tables`, with who could not be asked what makes its order."""
    left = [name for name in not_asked(parsers) if name in one.parsers] if one.kind == PAGE else []
    if not left:
        return INTRODUCTIONS[one.kind]
    were = "was not asked these tests, since it gives" if len(left) == 1 else \
        "were not asked these tests, since they give"
    stands = "it stands" if len(left) == 1 else "they stand"
    return (f"{INTRODUCTIONS[one.kind]} {enumerated(left)} {were} no expanded text, and so "
            f"{stands} last, whatever the table shows.")


# Every parser was run so, which says nothing of what one can do.
WITHOUT_NETWORK = "without a network"


def what_it_has(found, name):
    """What a parser does by the rows, for one that no table shows."""
    cells = [(one["row"], one["cells"][name], share_of(one["cells"][name])) for one in found
             if one["row"] != WITHOUT_NETWORK]
    whole = [row for row, _, share in cells if share == 1]
    in_part = [f"{row} ({cell['right']} of {cell['of']})" if cell.get("from") == RUN else row
               for row, cell, share in cells if 0 < share < 1]
    return "; ".join(filter(None, [", ".join(whole),
                                   f"in part: {', '.join(in_part)}" if in_part else ""]))


NARROWER = "Narrower parsers"
SHOWN = (OUTPUT, TEMPLATES, EDITING)


def narrower_table(names, by_name, found):
    """A row for each parser that was run and stands in no first table."""
    groups = {one["group"]: one["cells"] for one in glance(found, by_name.values())
              if one["group"] in SHOWN}

    def told_share(cell):
        return "<br>".join([picture(cell),
                            *([percent(cell["share"])] if cell.get("share") else [])])

    def told(name):
        one = by_name[name]
        return [introduced(one), one["purpose"],
                *(told_share(groups[group][name]) if group in groups else NOT_MEASURED
                  for group in SHOWN)]
    return table(["Parser", "What it is", *map(wide, SHOWN)], map(told, names))


# The groups that decide of a table (`tier_of`).
DECIDING = {PAGE: (TEMPLATES, OUTPUT, BASIC_HTML), TEXT: (EDITING,)}


def below_the_bar(one, made):
    """Who is asked of a table and has no row there, with its share of each group that decides, and
    where it stands."""
    others = [other for other in made if other is not one]

    def told(name):
        shares = ", ".join(
            f"{group['group']} {percent(cell['share']) if 'share' in cell else cell['word']}"
            for wanted in DECIDING[one.kind] for group in one.groups if group["group"] == wanted
            for cell in [group["cells"][name]])
        other = next((other for other in others if name in other.parsers), None)
        place = f"in [the other table]({anchor(HEADINGS[other.kind])})" if other else \
            f"[narrower]({anchor(NARROWER)})"
        return f"{name} ({'; '.join(filter(None, [shares, place]))})"
    low = [name for name in one.every if name not in one.parsers]
    return [f"Below the bar here, with the shares that decide: {', '.join(map(told, low))}."] \
        if low else []


# Who is over a bar by less than this is told below the table, as those under it are.
NEAR = Fraction(1, 20)


def over_the_bar(one, judges):
    """Who has a row of a table by little, with the share and the bar to a tenth of a percent. Of
    the two groups of which one is enough, the better one decides."""
    bars = dict((word, float(least)) for word, least in SHARES)
    wanted = [((TEMPLATES,), bars[SOME]), ((OUTPUT, BASIC_HTML), bars[MOST])] \
        if one.kind == PAGE else [((EDITING,), bars[MOST])]
    cells = {group["group"]: group["cells"] for group in one.groups}

    def tenth(share):
        return f"{100 * share:.1f} %"

    def told(name):
        for groups, bar in wanted:
            share, group = max(((cells[group][name].get("share", 0), group) for group in groups
                                if name in cells.get(group, {})), key=lambda pair: pair[0],
                               default=(0, None))
            if group and share < bar + NEAR:
                yield f"{group} {tenth(share)}, with a bar of {tenth(bar)}"
    low = [f"{name} ({'; '.join(some)})" for name in one.parsers if name not in judges
           for some in [list(told(name))] if some]
    return [f"Just over the bar, by less than {round(100 * NEAR)} points in a share that decides: "
            f"{', '.join(low)}. The bars are compared unrounded."] if low else []


def first_tables(made, parsers, found):
    """The first tables in Markdown, then who is in neither. `found` has the rows of all."""
    by_name = {parser["name"]: parser for parser in parsers}
    low = narrower(made, parsers)
    asked = {name for one in made for name in one.every}
    has = [(name, what_it_has(found, name)) for name in low if name not in asked]
    told = "\n".join(f"- **{name}** has: {some}." for name, some in has if some)
    return [*(part for one in made for part in (
        f"### {HEADINGS[one.kind]}", introduction(one, parsers), groups_table(one, parsers),
        *([f"{shortened(one)}."] if shortened(one) else []),
        *over_the_bar(one, MEASURE), *below_the_bar(one, made))),
        *([f"### {NARROWER}",
           "They were run too, and do something of use, but not the work of a table above on a "
           "page of a wiki. What each has right stands in "
           "[the features](#the-features-and-their-counts) and [the probes](#the-probes), "
           "all else in [parser-features.json](parser-features.json).",
           narrower_table(low, by_name, found)] if low else []),
        *(["No feature that decides of a table is \"yes\" or \"partly\" for these, so they have no "
           f"row in the tables of the features either:\n\n{told}"] if told else [])]


def tests_of(suite):
    """The official tests of a row in words."""
    name, ids = official.part_of(suite)
    if ids is None:
        return f"the official tests of {SUITES[name]}"
    some = [part.removeprefix(f"{name}/").replace("/", " ") for part in suite.split(", ")]
    return f"of the official tests of {SUITES[name]} {', '.join(some)}"


# More probes than these are told by the first and the last.
MANY = 6


def holds(one):
    """The names and probes behind a row, and what is to be known of it."""
    names = [f"`<{name}>`" if kind == "tag" else escaped(name) if kind == "cases"
             else code(name)
             for kind, name in one["names"]]
    probes = [f"`{id_}`" for id_ in one["probes"]]
    if len(probes) > MANY:
        probes = [f"{probes[0]} to {probes[-1]}"]
    # The names of groups of cases have commas themselves.
    between = "; " if any(kind == "cases" for kind, _ in one["names"]) else ", "
    parts = [between.join(names), f"probes {', '.join(probes)}" if probes else ""]
    text = "; ".join(filter(None, parts))
    if one.get("suite"):
        text = f"{tests_of(one['suite'])}; for Parsoid {text}"
    note = f"{one['note'][:1].upper()}{one['note'][1:]}." if one["note"] else ""
    text = " ".join(filter(None, [f"{text}." if text else "", note]))
    return f"- **{one['row']}**: {text}" if text else None


def section(found, made, places):
    """The groups, each a line that opens to a table with a column for each of its rows, for every
    parser that is asked of a table of `made` with the group, whatever its tier. The place that
    its name leads to is outside of what is closed, since a browser may not go to what it does not
    show."""
    parts = []
    for group, mine in by_group(found).items():
        columns = list(dict.fromkeys(
            name for one in made if group in {some["group"] for some in one.groups}
            for name in one.every))

        def shown(one, name):
            if one["row"] == WIKTIONARY:
                return NOT_YET
            cell = one["cells"][name]
            link = link_of(cell, name, places)
            return f"[{words(cell)}]({link})" if link else words(cell)
        notes = [f"- **{name}**, {one['row']}: {cell['note']}." for one in mine for name in columns
                 for cell in [one["cells"][name]] if "note" in cell and cell["from"] != RUN]
        notes = [*only_one_run(mine), *(f"- **{WIKTIONARY}** has {NO_NAMES}." for one in mine
                                        if one["row"] == WIKTIONARY), *notes]
        remarks = {}
        for one in mine:
            for name in columns:
                if "remark" in one["cells"][name]:
                    remarks.setdefault((name, one["cells"][name]["remark"]), []).append(one["row"])
        notes += [f"- **{name}**, {', '.join(rows)}: {remark}."
                  for (name, remark), rows in remarks.items()]
        held = list(filter(None, map(holds, mine)))
        parts.append("\n\n".join([
            f'<a name="{group_anchor(group)}"></a>',
            f"<details>\n<summary><b>{group}</b></summary>",
            by_parser([], list(map(marked, columns)), [
                (one["row"], [], [shown(one, name) for name in columns]) for one in mine]),
            *(["\n".join(notes)] if notes else []),
            *(["What each feature holds:", "\n".join(held)] if held else []),
            "</details>"]))
    return parts
