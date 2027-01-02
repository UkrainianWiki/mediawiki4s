#!/usr/bin/env python3
"""Joins the names of wikitext, MediaWiki's answers and those of mediawiki4s into docs/parser-features.{md,json},
and the parsers that are not compared into docs/parser-archive.md.

make.py           writes the documents
make.py --check   says whether they are up to date, and fails if not

Run it with python3 -I. It needs no package and no network.
"""

import collections
import csv
import json
import pathlib
import sys
from html import escape

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import archive  # noqa: E402
import columns  # noqa: E402
import expansion  # noqa: E402
import official  # noqa: E402
import overview  # noqa: E402
import runs  # noqa: E402
import summary  # noqa: E402
import trees  # noqa: E402
import use  # noqa: E402
import variants  # noqa: E402
import wiki_list  # noqa: E402
import without  # noqa: E402
import words  # noqa: E402
from common import (  # noqa: E402
    COUNTED, FEWEST_CASES, LACKS, MEDIAWIKI, NO, NOT_MEASURED, PARTLY, PROBES, SAYS_SO, YES,
    OWN, Refused, cell, code, compared, expands, is_lacked, is_left, lines, makes_pages, once,
    table)
from run import (  # noqa: E402
    PARSERS as OTHER_PARSERS, RESULTS, about_of, case_sets, head, is_probe, official_head,
    runs_head, trees_head)
from shown import DIFFERS, SAME, SAME_TEXT, compared as compared_html  # noqa: E402

HERE = pathlib.Path(__file__).resolve().parent
DOCS = HERE.parent / "docs"
ANSWERS = HERE / "answers"
PARSERS = "parsers-1.47.jsonl"

KINDS = {"tag": "tag", "call": "function or variable", "switch": "switch", "library": "Lua library"}

# How many gaps are shown of each wiki.
MOST_USED = 5

# In wikis.tsv, a reason of a wiki's language that no made-up case shows.
NO_CASE = "none yet"


def table_of(path):
    """The rows of a TSV below its heading."""
    with open(path, encoding="utf-8", newline="") as file:
        return list(csv.reader(file, delimiter="\t", quoting=csv.QUOTE_NONE))[1:]


def problems_in(answers):
    return sorted({problem for answer in answers for problem in answer.get("problems", [])})


def is_right(answer, name):
    """Whether `answer` is MediaWiki's. One of a name that we lack is so by chance."""
    return answer.get("same", False) and not is_lacked(answer, name)


def is_silent(answer, name):
    """Whether an answer is not MediaWiki's and does not say so. That we lack another name does not
    tell that this one is wrong."""
    if "failed" in answer:
        return True
    told = [problem for problem in answer["problems"] if problem.split(":")[0] not in LACKS]
    return not (answer["same"] or told or is_lacked(answer, name))


def counted(judged):
    """Of the cases that MediaWiki answered, with our answers, those that count: a control, in which
    it does not run the name, does so only when we differ."""
    return [answer for case, answer in judged
            if case["judged"] and not (case.get("control") and answer.get("same"))]


def check(file, cases, answers, names):
    """Refuses `answers`, those of MediaWiki in `file`, that are not those to `cases`, a case of a
    name that no wiki has and one that is wrongly a control or none."""
    known = {(row["kind"], row["name"]) for row in names}
    by_id = {}
    for case in cases:
        if case["id"] in by_id:
            raise Refused(f"{case['id']} is there twice")
        if (case["kind"], case["name"]) not in known:
            raise Refused(f"{case['id']}: no wiki has the {case['kind']} {case['name']}")
        by_id[case["id"]] = case
    asked = {one: {key: value for key, value in answer.items()
                   if key not in ("judged", "given")} for one, answer in once(answers).items()}
    for one in [*by_id, *asked]:
        if by_id.get(one) != asked.get(one):
            raise Refused(f"{file} does not answer the case {one} as it is now: ask MediaWiki")
    for answer in answers:
        if answer["judged"] and answer["kind"] == "call" and answer["as"] == "text":
            if is_left(answer) != answer.get("control", False):
                raise Refused(f"{answer['id']} is a control when MediaWiki leaves the call, and "
                              "only then")


def check_probes(cases, answers):
    """Refuses answers of MediaWiki that are not those to the probes, and a probe that a parser
    would pass that does nothing."""
    keys = ("classic", "parsoid", "expanded")
    by_id, asked = once(cases), once(answers)
    for id_ in [*by_id, *asked]:
        answer = {key: value for key, value in asked.get(id_, {}).items() if key not in keys}
        if by_id.get(id_) != answer:
            raise Refused(f"{PROBES} does not answer the probe {id_} as it is now: ask MediaWiki")
    for id_, case in by_id.items():
        text, answer = case["text"], asked.get(id_, {})
        if case["as"] == "html":
            page, elements = answer["classic"], case["elements"]
            if not overview.shows(page, page, elements):
                raise Refused(f"{id_}: MediaWiki's page does not have its elements")
            passes = any(overview.shows(page, left, elements) for left in (text, escape(text)))
        else:
            passes = text == answer.get("expanded")
        if passes:
            raise Refused(f"{id_}: a parser that leaves the text as it is would pass")


def with_programs():
    """What became of the probes of the programs in each parser by its name."""
    some = runs.cases()
    runs.check(some, lines(runs.ANSWERED))
    abouts = {name: about_of(name) for name in runs.programs()}
    files = {f"{name}-{about['version']}": runs_head(name) for name, about in abouts.items()}
    states = runs.results(RESULTS, files, some)
    found = {columns.OWN: runs.own_states(some, lines(runs.OURS))}
    for name, about in abouts.items():
        found[about["name"]] = states[f"{name}-{about['version']}"]
    return {name: runs.by_probe(states) for name, states in found.items()}


def notes_of(rows, names, others=()):
    """What a person has to say of a name, by its kind and name, or of a `page` of our tests that
    differs silently."""
    known = {(row["kind"], row["name"]) for row in names}
    known |= {(f"parsoid {kind}", name) for kind, name in known}
    known |= {("page", page) for one in others for page in one["silent"]}
    notes = {(kind, name): note for kind, name, note in rows}
    unknown = [name for kind, name in notes if (kind, name) not in known]
    if unknown:
        raise Refused(f"a note of a name that no wiki has, or of a page that is right: "
                      f"{unknown[0]}")
    return notes


def answered(cases, ours):
    """Each case with our answer to it."""
    by_id = once(ours)
    missing = [case["id"] for case in cases if case["id"] not in by_id]
    if missing or len(by_id) != len(cases):
        raise Refused(f"our answers are not those to the cases: {missing[:3] or 'too many'}")
    return [(case, by_id[case["id"]]) for case in cases]


def states(names, cases, ours, saved):
    """A row for each of `names` with its state."""
    mine = collections.defaultdict(list)
    for case, answer in answered(cases, ours):
        mine[case["kind"], case["name"]].append((case, answer))
    counts = collections.defaultdict(list)
    for count in saved:
        counts[count["kind"], count["name"]].append(count)
    return [state(row, mine[key], counts[key])
            for row in names for key in [(row["kind"], row["name"])]]


def state(row, mine, counts):
    name = row["name"]
    is_judged = any(case["judged"] for case, _ in mine) or bool(counts)
    judged = counted(mine)
    same = sum(is_right(answer, name) for answer in judged)
    same += sum(count["same"] for count in counts)
    silent = [answer["id"] for answer in judged if is_silent(answer, name)]
    silent += [case for count in counts for case in count["silent"]]
    number = len(judged) + sum(count["same"] + count["told"] + len(count["silent"])
                               for count in counts)
    problems = problems_in([*(answer for _, answer in mine), *counts])
    if number >= FEWEST_CASES:
        found = compared(same, number)
    elif not is_judged and problems:
        found = SAYS_SO
    else:
        found = NOT_MEASURED
    stays = not is_judged and not problems and any(answer.get("stays") for _, answer in mine)
    return {"kind": row["kind"], "name": name, "group": row["group"], "wikis": row["wikis"],
            "state": found, "same": same, "cases": number, "silent": silent, "problems": problems,
            "stays": stays}


def by_parsoid(cases, shown, judged):
    """For each name how Parsoid's page is beside that of the classic parser, from the `cases` and
    `shown`, the page of each by both parsers. `judged` are the names that MediaWiki has."""
    by_id = once(shown)
    asked = {one["id"]: {key: value for key, value in one.items()
                         if key not in ("judged", "classic", "parsoid")} for one in shown}
    if asked != {case["id"]: {key: value for key, value in case.items() if key != "judged"}
                 for case in cases}:
        raise Refused(f"{PARSERS} does not have the cases as they are now: ask MediaWiki")
    found = {}
    for case in cases:
        one = by_id[case["id"]]
        is_judged = (case["kind"], case["name"]) in judged
        if one.get("judged", True) != is_judged:
            raise Refused(f"{case['id']}: {PARSERS} and {MEDIAWIKI} are of two wikis")
        if not is_judged:
            continue
        mine = found.setdefault((case["kind"], case["name"]),
                                {"state": SAME, "cases": 0, "same_text": [], "differs": []})
        mine["cases"] += 1
        how = compared_html(one["classic"], one["parsoid"])
        if how != SAME:
            mine["same_text" if how == SAME_TEXT else "differs"].append(case["id"])
    missing = judged - found.keys()
    if missing:
        raise Refused(f"no page of both parsers has {min(missing)[1]}: add a case")
    for mine in found.values():
        mine["state"] = DIFFERS if mine["differs"] else SAME_TEXT if mine["same_text"] else SAME
    return found


def same_by_parsoid(rows):
    """For each group of functions and variables how many pages were made by both of MediaWiki's
    parsers, and how many of them have the same text."""
    found = {}
    for row in rows:
        if row["kind"] == "call" and row["parsoid"]:
            pages, same = found.get(row["group"], (0, 0))
            found[row["group"]] = (pages + row["parsoid"]["cases"], same + row["parsoid"]["cases"]
                                   - len(row["parsoid"]["differs"]))
    return found


def with_languages(cases, ours, cases_by_language, ours_by_language):
    """The cases and our answers with those of the languages that count, `uk/{id}`."""
    cases = [*cases, *({**case, "id": f"{language}/{case['id']}"}
                       for language in COUNTED for case in cases_by_language.get(language, []))]
    ours = [*ours, *({**answer, "id": f"{answer['language']}/{answer['id']}"}
                     for answer in ours_by_language if answer["language"] in COUNTED)]
    return cases, ours


def languages(cases, ours):
    """For each name its state by language, from `cases`, those of each language."""
    found = collections.defaultdict(dict)
    for language, asked in cases.items():
        mine = [answer for answer in ours if answer["language"] == language]
        by_name = collections.defaultdict(list)
        for case, answer in answered(asked, mine):
            by_name[case["name"]].append((case, answer))
        for name, some in by_name.items():
            answers = counted(some)
            if not answers:
                continue
            same = sum(is_right(answer, name) for answer in answers)
            found[name][language] = {
                "state": compared(same, len(answers)), "same": same, "cases": len(answers),
                "silent": [answer["id"] for answer in answers if is_silent(answer, name)],
            }
    return dict(found)


def short(found):
    """The state of a row or of a language in a cell."""
    text = found["state"]
    if text == PARTLY:
        text = f"partly {found['same']}/{found['cases']}"
    return f"{text}, **silent**" if found["silent"] else text


def classic(row):
    """The cell of the classic parser: the judge, where it has the name."""
    return "judge" if row["parsoid"] or row["cases"] else "lacks it"


def parsoid(row):
    """The cell of Parsoid, compared with the classic parser."""
    found = row["parsoid"]
    if found is None:
        return NOT_MEASURED if row["cases"] else "lacks it"
    unlike = len(found["differs"]) or len(found["same_text"])
    return f"{found['state']} {unlike}/{found['cases']}" if unlike else found["state"]


def reasons(row):
    return ", ".join(map(code, row["problems"])) or "–"


def measured(about):
    """How the page was measured: whom we asked, and with what settings."""
    def named(one):
        return " ".join([one["name"], *([one["version"]] if "version" in one else [])])
    extensions = ", ".join(map(named, about["extensions"]))
    commits = ", ".join(f"{one['name']} `{one['commit'][:9]}`"
                        for one in about["extensions"] if "commit" in one)
    return [
        f"- **The names** are those that {about['wikis']} wikis told of themselves on "
        f"{about['asked']}, with {' and '.join(about['wikis_have'])}.",
        f"- **The judge** is {about['mediawiki']} in a container without network, set up by "
        "[wikitext-truth.sh](../scripts/wikitext-truth.sh). It is older than the wikis' own, so a "
        "name may do something newer there.",
        "- **MediaWiki has two parsers**, and each has its column. **Classic** is the judge: "
        "mediawiki4s makes its HTML, and the API's `parse` gives it on Wikimedia's wikis unless "
        "asked "
        "otherwise. **Parsoid** is the default for pages since 1.47, and what [most readers of "
        "Wikimedia's wikis](https://www.mediawiki.org/wiki/Parsoid/Parser_Unification/Updates) "
        "get. Its page of each made-up case is compared with the classic one, in the same wiki. "
        "mediawiki4s is not compared with Parsoid's.",
        f"- **Its extensions:** {extensions}. They are those of MediaWiki's image but for three, "
        f"each at a commit of its branch REL1_47: {commits}. The image has an older Scribunto, and "
        "no cldr and no JsonConfig.",
        "- **Of Wikidata** (`property`, `statements`, `wbreponame`, the library `mw.wikibase`) the "
        "judge is the same MediaWiki with [Wikibase](../scripts/wikibase-source.sh) of the branch "
        "REL1_47 and made-up items, asked for the pages of our tests alone. mediawiki4s has these "
        "names when a caller gives it a source of items (`mediawiki4s-wikitext-wikidata`).",
        "- **Its settings** are MediaWiki's defaults for a Ukrainian wiki, and for footnotes those "
        "of Cite itself: a list may stand in columns, and no note gives only a part of another. "
        "Most Wikipedias have both the other way round. Six groups of notes (`lower-alpha` and its "
        "like) have labels of their own. Some of the saved pages have a list as Wikipedias show "
        "it; none of the made-up cases has.",
    ]


def how_saved(others):
    """Which pages of mediawiki4s's tests count, and what became of the others."""
    pages, same, told = (sum(one[key] for one in others) for key in ("pages", "same", "told"))
    silent = sum(len(one["silent"]) for one in others)
    left = same + told + silent
    return [
        f"The tests of mediawiki4s have {pages} pages with MediaWiki's answers. One counts for a "
        "name when it and the templates that it calls use this name and no other: "
        f"{pages - left} do. The {left} others use several names or none. How many of these differ "
        f"from MediaWiki's: {told + silent}, of which {silent} silently "
        "([listed](#silent-differences)).",
        "A made-up case is right when every character of the answer is MediaWiki's. The saved "
        "pages are compared as our tests do it, where some things may differ:",
        "\n".join([
            "- in an expanded text, what `#tag` makes, where MediaWiki leaves a mark: only that it "
            "is the same tag at the same place;",
            "- such marks that a page shows as text, or has in a sort key: they are left out;",
            "- the number in the id of a Lua error's notice;",
            "- the tracking categories for errors of footnotes and styles, for missing files, for "
            "sizes of pictures with letters too many and for links of RFC, PMID and ISBN: "
            "mediawiki4s does not tell them.",
        ]),
    ]


def key_of(row):
    return row["kind"], row["name"]


def libraries(counts, saved):
    """A row for each library of Lua that a counted wiki uses, compared where the `saved` pages of
    our tests are about it."""
    names = {name for count in counts.values() for kind, name in count["names"]
             if kind == "library"}
    pages = {count["name"]: count for count in saved if count["kind"] == "library"}

    def row(name):
        about = {"kind": "library", "name": name, "group": "Lua libraries", "wikis": []}
        if name in pages:
            return state(about, [], [pages[name]])
        lacks = name not in use.OUR_LIBRARIES
        return {**about, "silent": [], "state": SAYS_SO if lacks else YES,
                "problems": [f"NoLuaLibrary:{name}"] if lacks else []}
    return [row(name) for name in sorted(names)]


def to_come(wikis, counts):
    """Which wikis are counted, `wikis` with their projects those that are to be."""
    left = [wiki for wiki in wikis if wiki not in counts]
    text = f"Counted are {len(counts)} of {len(wikis)} wikis"
    return f"{text}; still to come: {', '.join(left)}." if left else f"{text}."


def why_counted(places, counts):
    """What each wiki shows that the others do not, by the rule of `use.needed`."""

    def verdict(place):
        if place["kept"]:
            return "stays: our own tools work there"
        by = [word for word, is_so in (("use", place["only"] or place["high"]),
                                       ("language", place["language"])) if is_so]
        if place["stays"]:
            return f"stays, by {' and '.join(by)}"
        return "**redundant** by use; no case tests its reason yet" if place["untested"] \
            else "**redundant**"
    leaves = sum(1 for place in places.values() if not place["stays"])
    return [
        "Each wiki was chosen for a reason, written before its count. It earns its place by a name "
        f"that is **noticeable there alone** (on at least {use.NOTICEABLE_SHARE:.0%} of "
        f"its pages and {use.NOTICEABLE_PAGES} of them, and on under "
        f"{use.percent(use.ELSEWHERE)} of any other wiki's that is still in), by one that is **much higher there** "
        f"(among its {use.HIGH_THERE} most used and among the {use.HIGH_ELSEWHERE} most used of no "
        "other still in), or by its language, when MediaWiki answers the case that stands for the reason as "
        "in no other language here. The wikis are tried one at a time, the largest first, each "
        "against those still in: of two that show the same the smaller stays. So a redundant wiki "
        "is one whose names the others show as well, not one that nobody needs, and a name may be on "
        "redundant wikis too (\"also\").",
        f"By this rule {leaves} of {len(places)} are redundant and can be left out of the next "
        "count.",
        table(["Wiki", "Why it was chosen", "Noticeable there alone", "Much higher there", ""], [
            [wiki, places[wiki]["reason"], names_with(places[wiki]["only"], places[wiki]["also"]),
             names_with(places[wiki]["high"], {}), verdict(places[wiki])]
            for wiki in counts]),
    ]


def hardly_used(rows, counts):
    """The names that no counted wiki uses noticeably."""
    some = [code(row["name"]) for row in rows if not use.is_noticeable(counts, key_of(row))]
    return (f"{len(some)} of {len(rows)} names are used noticeably on no wiki that is counted: "
            f"{', '.join(some)}.")


def used_on(row, counts):
    number = sum(1 for count in counts.values() if count["names"].get(key_of(row), {"all": 0})["all"])
    return str(number) if number else "–"


def how_counted(wikis, counts):
    dates = " and ".join(sorted({count["date"] for count in counts.values()}))
    return [
        f"How much the names are used is counted over whole dumps, of the run {dates}: every page "
        "of a wiki's content namespaces that is no redirect. " + to_come(wikis, counts),
        "A page uses a name when its own text has it, or the text of a template or module that it "
        "transcludes, which the wiki's table `templatelinks` tells. **A share can be too high**: a "
        "template may never reach the branch in which the name stands. So it is with `source` on "
        "arwiki and `syntaxhighlight` on jawiktionary, which stand in helpers for finding faults of "
        "two modules that many pages take: none of 200 and of 2,000 random pages shows the tag. "
        "**It can be too low**: a "
        "template or a module may put a name together. Of a module's text only the names count "
        "that it calls by a plain string (`callParserFunction`, `extensionTag`, `preprocess`), and "
        "the libraries of extensions (`mw.wikibase`); a switch in the text that it returns does "
        "not. Nor does a name inside a tag that holds no wikitext for mediawiki4s (`<gallery>`).",
        "On a Wikisource the works, authors and other content pages are counted and not the "
        "scanned pages, nor the pages that list them (`Index:`); a work uses what the scans have "
        "that it shows.",
        lacking(counts),
        "Each share stands with its number of pages and its wiki, and it is the largest of any "
        "wiki of the project. Shares are never added up.",
    ]


def names_with(keys, also):
    """The names of `keys`, each with the redundant wikis that have it as well."""
    def others(key):
        wikis = also.get(" ".join(key))
        return f" (also {', '.join(wikis)})" if wikis else ""

    return ", ".join(code(key[1]) + others(key) for key in keys) or "–"


def lacking(counts):
    """The templates and modules that the files do not have, where they are many."""
    most = sorted(counts, key=lambda wiki: -counts[wiki]["lacking"])[:MOST_USED]
    told = ", ".join(f"{wiki} {counts[wiki]['lacking']:,}" for wiki in most)
    return ("What a page transcludes but the files of pages do not have adds nothing: templates "
            "that were deleted or never written, and modules that a page only looked for. The most "
            f"such links are on {told}.")


def checked(rows):
    """How our counts stand beside MediaWiki's own, by the rows of checked.tsv."""
    names = list(dict.fromkeys(name for _, name, *_ in rows))
    by_wiki = {}
    for wiki, name, theirs, ours in rows:
        by_wiki.setdefault(wiki, {})[name] = f"{int(theirs):,} → {int(ours):,}"
    return [
        "MediaWiki keeps for each page whether some of the names took effect there (the table "
        "`page_props`). Its number of pages → the one counted here, on ten wikis:",
        table(["Wiki", *map(code, names)], [
            [wiki, *(some.get(name, "–") for name in names)] for wiki, some in by_wiki.items()]),
        "So for a switch the count is near the truth, and for a function in a template it may be "
        "several times too high (`displaytitle` on jawiktionary). Too low is arwikisource: one "
        "module there returns the switch and the key of 922 author pages.",
    ]


def page(rows, of_lua, by_language, about, others, notes, counts, beside, glance, probes):
    number = collections.Counter(row["state"] for row in rows)
    silent = [row for row in [*rows, *of_lua] if row["silent"]]
    staying = [row for row in rows if row["stays"]]
    wikis = about["counted"]
    projects = list(dict.fromkeys(wikis.values()))
    lacked = {key_of(row): row for row in [*rows, *of_lua] if row["state"] != YES}
    gaps = [lacked[key] for key in use.ranked(counts, lacked)]

    def by_project(row):
        return [use.cell(use.largest(counts, key_of(row), {
            wiki for wiki in wikis if wikis[wiki] == project})) for project in projects]

    def gap_table(some):
        return table(["Name", "Kind", *projects, "Used on", "State", "What it tells"], [
            [code(row["name"]), KINDS[row["kind"]], *by_project(row), used_on(row, counts),
             short(row), reasons(row)] for row in some])

    def most_used(wiki):
        only = {wiki: counts[wiki]}
        some = use.ranked(only, [key for key, row in lacked.items()
                                 if row["state"] != PARTLY and key in counts[wiki]["names"]
                                 and counts[wiki]["names"][key]["all"]])
        return ", ".join(f"{code(name)} {use.percent(use.largest(only, (kind, name))[0])}"
                         for kind, name in some[:MOST_USED]) or "–"
    codes = list(dict.fromkeys(code for of in by_language.values() for code in of))
    silent_languages = [
        [code(name), ", ".join(language for language in codes
                               if of.get(language, {}).get("silent"))]
        for name, of in by_language.items() if any(one["silent"] for one in of.values())]
    silent_others = [[code(id_), one["from"], cell(notes.get(("page", id_), "–"))]
                     for one in others for id_ in one["silent"]]
    groups = {}
    for row in rows:
        groups.setdefault(row["group"], []).append(row)

    def note(row):
        return cell(notes.get((row["kind"], row["name"]), "–"))
    parts = [
        "# What mediawiki4s and other parsers of wikitext support",
        "Written by `parser-features/make.py`: change what it reads, not this page "
        "([how](../parser-features/README.md)). Every figure is in "
        "[parser-features.json](parser-features.json).",
        f"Every tag, parser function, variable and behaviour switch that {about['wikis']} of "
        "Wikimedia's wikis have, and whether `mediawiki4s-wikitext` and the modules on it give "
        "what MediaWiki gives, for made-up cases and for the pages that its own tests have. The "
        "[first tables](#at-a-glance) and [Other parsers](#other-parsers) compare it with "
        "MediaWiki itself and other parsers of wikitext; the rest goes through its names one by "
        "one.",
        "## At a glance",
        overview.HOW_TO_READ,
        *glance,
        "## How it was measured",
        "\n".join(measured(about)),
        "### The pages of our tests",
        *how_saved(others),
        "## Where MediaWiki's two parsers differ",
        "**same**: the same elements with the same attributes, and the same text. **same text** "
        "*n/m*: in n of m cases only the elements or attributes are others. **differs** *n/m*: in "
        "n of m cases the text is. Left out are spaces and what Parsoid writes for editors and "
        "scripts (`data-mw`, `typeof`, `about`, `rel`, its own ids, sections and `<meta>`), and "
        "an address counts by the page that it leads to. So \"same\" does not mean that a script "
        "for the one HTML works with the other. The cases are about names: the parsers differ "
        "more in [syntax](https://www.mediawiki.org/wiki/Parsoid/Parser_Unification/Known_Issues), "
        "which this page does not have yet.",
        table(["Name", "Parsoid", "Cases", "Why"], [
            [code(row["name"]), parsoid(row),
             ", ".join(map(code, row["parsoid"]["differs"] + row["parsoid"]["same_text"])),
             cell(notes.get((f"parsoid {row['kind']}", row["name"]), "–"))]
            for row in rows if row["parsoid"] and row["parsoid"]["state"] != SAME])
        if any(row["parsoid"] and row["parsoid"]["state"] != SAME for row in rows) else "Nowhere.",
        "## Silent differences",
        table(["Name", "State", "Cases", "Why"], [
            [code(row["name"]), short(row), ", ".join(map(code, row["silent"])), note(row)]
            for row in silent]) if silent else "None among the names.",
        *(["Switches that stay in the text of a page, and mediawiki4s tells no problem. A wiki "
           "that has the extension takes them out. No case could be compared:",
           table(["Switch", "Wikis", "Why there is no judge"], [
               [code(row["name"]), str(len(row["wikis"])), note(row)] for row in staying])]
          if staying else []),
        "By language:\n\n" + table(["Name", "Languages"], silent_languages)
        if silent_languages else "None by language.",
        "Pages of our tests that use several names or none:\n\n"
        + table(["Page", "Of", "Why"], silent_others)
        if silent_others else "None among the pages of our tests that use several names or none.",
        "## Gaps",
        "Every name that is not a \"yes\" for mediawiki4s, and the libraries of Lua that it "
        "lacks, the most used first: by the largest share of pages on any wiki.",
        *how_counted(wikis, counts),
        *checked(table_of(HERE / "checked.tsv")),
        "### Lacking or not measured",
        gap_table([row for row in gaps if row["state"] != PARTLY]),
        "### Right in part",
        gap_table([row for row in gaps if row["state"] == PARTLY]),
        "### The most used gaps of each wiki",
        "Of what is lacking or not measured, the names that most pages of the wiki use.",
        table(["Wiki", "Pages", "Gaps"], [
            [wiki, f"{counts[wiki]['pages']:,}", most_used(wiki)]
            for wiki in wikis if wiki in counts]),
        "### Why these wikis",
        *why_counted(about["places"], {wiki: counts[wiki] for wiki in wikis if wiki in counts}),
        hardly_used(rows, counts),
        "## By language",
        "The same cases on wikis of several content languages, with MediaWiki's defaults, which a "
        "wiki may have changed. In Serbian, Chinese and Crimean Tatar MediaWiki converts pages "
        "between scripts (`-{…}-`), which mediawiki4s does not: it tells the problem "
        "`ScriptConversion`. Only the cases in `uk` and `en` count for the states "
        "above (`uk/…`, `en/…`).",
        table(["Name", *codes], [
            [code(name), *(short(of[language]).replace("partly ", "") if language in of else "–"
                           for language in codes)] for name, of in by_language.items()]),
        "## Other parsers",
        *beside,
        f"## {overview.PROBES_HEADING}",
        *probes,
        "## All names",
        "The states of mediawiki4s:",
        table(["State", "Names", "Meaning"], [
            ["yes", str(number[YES]),
             "every answer is MediaWiki's, to the character for the made-up cases "
             "([how the others are compared](#the-pages-of-our-tests))"],
            ["partly n/m", str(number[PARTLY]), "n of m answers are"],
            ["no", str(number[NO]), "none is"],
            ["no, says so", str(number[SAYS_SO]),
             "the judge lacks the name, so nothing was compared; mediawiki4s tells that it lacks "
             "it"],
            ["not measured", str(number[NOT_MEASURED]),
             f"no judge and it tells nothing, or fewer than {FEWEST_CASES} cases"],
        ]),
        "**Silent** is an answer that is not MediaWiki's while mediawiki4s tells no problem. All "
        "others that differ are told (`Problem`), so a caller knows of them.",
        "What the page does not say is that a name is "
        f"right in every case. A \"yes\" stands for its cases, at least {FEWEST_CASES}, asked on a "
        "Ukrainian and partly on an English wiki. A case in which MediaWiki does not run the name "
        "and leaves its call in the text is a control: it counts only when mediawiki4s differs. "
        "The numbers of a wiki (`numberofedits`) are made up, and mediawiki4s is told them.",
        "Of a switch, \"yes\" means that it is taken out of the text, that the page looks the "
        "same, and that `Rendered.switches` tells of it. Some change nothing in the page itself "
        "(`noindex`, `hiddencat`, `nogallery`, `newsectionlink`): what the wiki does with them is "
        "left to the caller.",
    ]
    for group, some in groups.items():
        parts += [f"### {group}", table(
            ["Name", "Wikis", "Used most", "MediaWiki, classic", "MediaWiki, Parsoid",
             "mediawiki4s, as classic"],
            [[code(row["name"]), str(len(row["wikis"])),
              use.cell(use.largest(counts, key_of(row))), classic(row), parsoid(row), short(row)]
             for row in some])]
    return "\n\n".join(parts) + "\n"


def one_a_line(value):
    """JSON with an entry of a list or of an object a line, so that a change shows in a diff."""
    def written(one):
        return json.dumps(one, ensure_ascii=False)
    parts = []
    for key, entries in value.items():
        if isinstance(entries, list):
            inside = ",\n".join(map(written, entries))
            parts.append(f"{written(key)}: [\n{inside}\n]")
        elif isinstance(entries, dict):
            inside = ",\n".join(f"{written(name)}: {written(one)}" for name, one in entries.items())
            parts.append(f"{written(key)}: {{\n{inside}\n}}")
        else:
            parts.append(f"{written(key)}: {written(entries)}")
    return "{\n" + ",\n".join(parts) + "\n}\n"


def language_of(wiki):
    """The code of the language that a wiki's content has."""
    told = json.loads((HERE / "siteinfo" / f"{wiki}.json").read_text(encoding="utf-8"))
    return told["query"]["general"]["lang"]


def with_official(parsers):
    """The parsers with what they have of the official tests, in the order that it gives them."""
    # A parser without a result has no file of that name, and is not measured.
    files = {**{one["name"]: (one["name"], "") for one in parsers},
             OWN: (OWN, official.first_line())}
    for path in OTHER_PARSERS.glob("*/parser.json"):
        about = json.loads(path.read_text(encoding="utf-8"))
        if not expands(about):
            continue
        files[about["name"]] = f"{path.parent.name}-{about['version']}", official_head(path.parent)
    judge = official.judge_states()
    parts = [row.suite for row in overview.rows() if row.suite]
    official.check_parts(parts, judge, official.pinned())
    found = official.results(files, RESULTS, judge, parts)
    return columns.by_tests([{**one, **found[one["name"]]} for one in parsers])


def documents():
    names = json.loads((HERE / "names.json").read_text(encoding="utf-8"))["names"]
    site, *cases = lines(ANSWERS / MEDIAWIKI)
    check(MEDIAWIKI, lines(HERE / "cases" / "names.jsonl"), cases, names)
    # Our two languages first, then the others by their codes.
    files = sorted((ANSWERS / "languages").glob("*.jsonl"),
                   key=lambda file: (file.stem not in COUNTED, file.stem))
    asked = lines(HERE / "cases" / "languages.jsonl")
    in_languages = {file.stem: lines(file)[1:] for file in files}
    for language, answers in in_languages.items():
        check(f"languages/{language}.jsonl", asked, answers, names)
    ours_in_languages = lines(ANSWERS / "ours-languages.jsonl")
    rows = states(names, *with_languages(cases, lines(ANSWERS / "ours.jsonl"), in_languages,
                                         ours_in_languages), lines(ANSWERS / "saved.jsonl"))
    known = {(row["kind"], row["name"]) for row in names}
    judged = {(kind, name) for kind, some in site["judged"].items() for name in some} & known
    for_both = [*lines(HERE / "cases" / "names.jsonl"), *lines(HERE / "cases" / "parsers.jsonl")]
    beside = by_parsoid(for_both, lines(ANSWERS / PARSERS)[1:], judged)
    rows = [{**row, "parsoid": beside.get((row["kind"], row["name"]))} for row in rows]
    by_language = languages(in_languages, ours_in_languages)
    others = lines(ANSWERS / "saved-others.jsonl")
    wikis = [json.loads(file.read_text(encoding="utf-8"))["query"]["general"]["generator"]
             for file in sorted((HERE / "siteinfo").glob("*.json"))]
    listed = [row for row in table_of(HERE / "wikis.tsv") if row[3] == "yes"]
    projects = {wiki: project for wiki, _, project, *_ in listed}
    counts = use.read(HERE / "use", names, projects)
    of_lua = libraries(counts, lines(ANSWERS / "saved.jsonl"))
    shown = use.shown_by_language(
        {wiki: (language_of(wiki), case) for wiki, *_, case in listed if case not in ("-", NO_CASE)},
        {language: {case["id"]: case["given"] for case in answers}
         for language, answers in in_languages.items()})
    kept = {wiki for wiki, _, _, _, is_kept, *_ in listed if is_kept == "yes"}
    about = {
        "counted": projects,
        "places": {
            wiki: {**found, "kept": wiki in kept, "language": wiki in shown,
                   **next({"reason": row[5], "untested": row[6] == NO_CASE}
                              for row in listed if row[0] == wiki)}
            for wiki, found in use.needed(counts, kept, shown).items()},
        "mediawiki": site["query"]["general"]["generator"],
        "extensions": site["extensions"],
        "asked": (HERE / "asked.txt").read_text(encoding="utf-8").strip(),
        "wikis": len(wikis),
        "wikis_have": sorted(set(wikis)),
    }
    notes = notes_of(table_of(HERE / "notes.tsv"), [*names, *of_lua], others)
    check_probes(lines(HERE / "cases" / "probes.jsonl"), lines(ANSWERS / PROBES))
    sets = case_sets()
    asked_of_all = [case for some in sets.values() for case in some.cases]
    asked_of_all = without.marked(
        asked_of_all, without.told_nothing(sets, lines(without.ANSWERED)))
    of_a_name = [case for case in asked_of_all if not is_probe(case)]
    asked = expansion.parsers(OTHER_PARSERS, RESULTS, asked_of_all,
                              lambda folder: head(folder, sets))
    parsers = with_official([expansion.own(asked_of_all, columns.said()[OWN]),
                             *filter(expands, asked)])
    of_names = {row["name"]: row["group"] for row in names if row["kind"] == "call"}
    of_groups = table_of(HERE / "groups.tsv")
    folders = {json.loads(path.read_text(encoding="utf-8"))["name"]: path.parent
               for path in OTHER_PARSERS.glob("*/parser.json")}
    pages_only = words.with_counts(
        [(folders[one["name"]].name, one) for one in asked if not expands(one)], RESULTS,
        of_a_name, of_names, of_groups,
        lambda name: (head(OTHER_PARSERS / name, sets), official_head(OTHER_PARSERS / name)),
        official.judge_states(), [row.suite for row in overview.rows() if row.suite],
        words.pages(asked_of_all, lines(words.ANSWERED)))
    expanded = expansion.rows(of_a_name, of_names, of_groups, parsers)
    summed = (of_a_name, lambda case: expansion.row_of(case, of_names, of_groups)[0], parsers,
              counts, projects, same_by_parsoid(rows))
    of_cases = {("cases", one["name"]) for one in overview.cases_of_groups()}
    asked_probes = lines(HERE / "cases" / "probes.jsonl")
    of_trees = trees.cases().cases
    with_trees = trees.parsers(OTHER_PARSERS, RESULTS, trees_head)
    varied = variants.read(OTHER_PARSERS, RESULTS, asked_of_all, official.judge_states(),
                           lambda folder, key: head(folder, sets, key), official_head)
    compared_parsers = columns.made(
        rows, expanded, parsers, lines(ANSWERS / PROBES),
        with_programs(), of_cases, DOCS,
        [*pages_only,
         *(one.about for one in with_trees if one.about and not makes_pages(one.about))])
    judges = {columns.CLASSIC, columns.PARSOID}
    names_compared = [one["name"] for one in compared_parsers]
    not_compared = archive.read(table_of(HERE / "archive.tsv"), names_compared)
    archive.check_all_there(not_compared, wiki_list.read(HERE / "wiki-list.tsv"), names_compared)
    for one in compared_parsers:
        overview.check_purpose(one)
    of_rows = overview.made(overview.rows(), compared_parsers, columns.judged(rows, of_cases),
                            {("call", row["name"].replace("`", "")) for row in expanded
                             if row["name"] in of_names})
    kinds = overview.kinds_of(of_rows)
    in_rows = overview.by_support(of_rows, kinds, judges)
    first = overview.tables(in_rows, compared_parsers, kinds, judges)
    group_of = {("call" if row["name"] in of_names else "cases", row["name"].replace("`", "")):
                f"Expansion: {row['group']}" for row in expanded}
    own_group = {(row["kind"], row["name"]): row["group"] for row in rows}

    def places(parser, key):
        """The heading of the table that has a name for a parser."""
        own = parser in (columns.CLASSIC, columns.PARSOID) or key not in group_of
        return own_group.get(key, group_of.get(key)) if own else group_of[key]
    told = {**about, "glance": [group for one in first for group in one.groups],
            "tables": {one.kind: {"parsers": one.parsers, "every": one.every} for one in first},
            "tiers": overview.tiers(first, compared_parsers),
            "not_compared": [one._asdict() for one in not_compared],
            "overview": in_rows, "names": rows, "libraries": of_lua,
            "languages": by_language, "other_pages": others,
            "use": {wiki: {**count, "names": [
                {"kind": kind, "name": name, **used}
                for (kind, name), used in count["names"].items()]}
                for wiki, count in counts.items()},
            "parsers": [{key: value for key, value in parser.items()
                         if key not in ("cells", "suites", "parts", "files", "variants",
                                        "words")}
                        for parser in [*parsers, *pages_only]],
            "official": {parser["name"]: {
                suite: share if isinstance(share, str) else share._asdict()
                for suite, share in parser["suites"].items()} for parser in parsers},
            "summary": summary.made(*summed), "expansion": expanded,
            "trees": trees.made(with_trees, of_trees), "variants": variants.as_json(varied)}
    return {
        "parser-features.md": page(rows, of_lua, by_language, about, others, notes, counts,
                                   [expansion.OPENING, *summary.section(*summed),
                                    *expansion.how_to_read(of_a_name),
                                    *expansion.section(expanded, parsers, pages_only),
                                    *trees.section(with_trees, of_trees)],
                                   [*overview.first_tables(first, compared_parsers, in_rows),
                                    archive.short(not_compared), *overview.ROWS,
                                    *overview.halves(in_rows, compared_parsers, kinds),
                                    *overview.section(in_rows, first, places),
                                    f"### {overview.TESTS_HEADING}",
                                    *overview.official_section(
                                        official.pinned().values(), overview.rows(),
                                        compared_parsers, official.table_of_reasons(),
                                        official.not_run()),
                                    *variants.section(varied, parsers, overview.SUITES)],
                                   overview.probes_section(asked_probes, [
                                       one for one in compared_parsers if one["probes"]])
                                   + overview.runs_section(
                                       runs.cases(), runs.WANTED, compared_parsers)),
        "parser-features.json": one_a_line(told),
        "parser-archive.md": archive.page(
            not_compared, f"revision {wiki_list.revision(HERE / 'wiki-list.tsv')}"),
        **overview.pictures(),
    }


def write(folder, made):
    for name, text in made.items():
        (folder / name).parent.mkdir(exist_ok=True)
        (folder / name).write_text(text, encoding="utf-8")


def stale(folder, made):
    """The documents in `folder` that are not as they would be made now."""
    def is_as(path, text):
        return path.exists() and path.read_text(encoding="utf-8") == text
    return [name for name, text in made.items() if not is_as(folder / name, text)]


def main(arguments):
    if arguments not in ([], ["--check"]):
        print(__doc__, file=sys.stderr)
        return 2
    try:
        made = documents()
    except (Refused, use.Refused) as refusal:
        print(f"make.py: {refusal}", file=sys.stderr)
        return 1
    if arguments:
        old = stale(DOCS, made)
        for name in old:
            print(f"docs/{name} is not up to date: run python3 -I parser-features/make.py",
                  file=sys.stderr)
        return 1 if old else 0
    write(DOCS, made)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
