"""The table "Expansion" of docs/parser-features.md: the parsers but MediaWiki's, by the results
that run.py wrote. make.py calls it."""

import collections
import functools
import json
import re

from common import (COUNTED, FEWEST_CASES, NO, NOT_MEASURED, TELLS_NOTHING, OWN, PARTLY, SAYS_SO,
                    VARIANT, YES, Refused, cell, code, compared, makes_pages, table)
from run import (ADAPTER, CANNOT, FAILED, OTHER, SAME, SLOW, asked_of, digest, is_probe,
                 our_answers, state_of)


OPENING = (
    "What the parsers but MediaWiki's make of the cases above whose answer is an expanded text: "
    "functions, variables, modules of Lua and items of Wikidata. Tags and switches are not here: "
    "MediaWiki leaves them in an expanded text, so a parser that did nothing would be right. "
    "First the sums in percent, then the [tables by name](#how-to-read-the-tables-by-name). "
    "Nothing is said of speed.")


def how_to_read(cases):
    """What stands before the tables by name."""
    ukrainian = sum(case["language"] == "uk" for case in cases)
    return [
        "### How to read the tables by name",
        f"**Read it with care.** Many of the {len(cases):,} cases ask about edges that a page "
        "seldom has. The judge is MediaWiki, and an answer is right only when every character is "
        "the same, so a parser that is right for its own purpose may have a \"partly\" or a "
        "\"no\".",
        f"**Most cases, {ukrainian:,}, are on a wiki in Ukrainian**, the others on one in English. "
        "A parser that knows only the English rules or names is wrong there, and may well serve an "
        "English wiki. A name with enough cases on both has a row for each (`uk`, `en`).",
        "The wiki of most cases is small and new. It has no articles by its own count and most "
        "pages are asked as not saved yet, so for some numbers of the wiki and facts of a revision "
        "the right answer is 0 or nothing. A parser that always says so is right there without "
        "having the name: such a cell is marked **tells nothing**.",
        "The cases that ask for the numbers of a wiki (`NUMBEROFARTICLES`) have a wiki with "
        "made-up ones, but for one in each language. They were told to all that have a place for "
        "them: mediawiki4s, wikiapi and XOWA. The others have none, which is their lack: "
        "[the notes on each](#what-the-parsers-were-told) tell what they do. "
        "scatter-wikitext-expand has no variables at all. In nine cases more (`REVISIONUSER`, "
        "`PROTECTIONLEVEL` and others of that kind, asked of another page) only mediawiki4s was "
        "told of the last revision or the protection of that page: no other has a place for it.",
        "mediawiki4s is run by a program of this repository, each other parser in a container "
        "without network, all with the clock at the time at which "
        "MediaWiki answered, and all get the pages, templates and modules of a case. "
        "[How they are asked](../parser-features/parsers/README.md), with each adapter. An answer "
        "that is wrong through our adapter is our mistake: please tell us.",
        "\n".join([
            "- **partly** *n/m*: n of m cases are right. A case in which MediaWiki leaves the call "
            "(a control) counts only when the parser does something else, so m may be other for "
            "another parser;",
            "- **tells nothing**: a parser without the name may give every right answer of the "
            "cell too. It is empty, 0 or such a word as `nil`, `true` or `false`, or has a broken "
            "call that stays as it is written, or MediaWiki gives the same with the call taken out "
            "or left as it is written: `{{Eq|1{{=}}2}}` is `q` whatever `{{=}}` gives. When others "
            "are wrong, the cell is a \"no\", and says how many were right so;",
            "- **no**: none is right; **no, says so**: none is, and the parser itself tells that "
            "it lacks the name. wikitextprocessor, wikiparser-node and wikitexthtml tell it by an "
            "error, Bliki, Sweble and mwlib by their lists of names (mwlib by its log too), "
            "scatter-wikitext-expand by its count of the calls that it left, mediawiki4s by a "
            "`Problem`: one that is in a list and does nothing is a \"no\". So a \"no\" of "
            "[all names](#all-names) may be a \"no, says so\" here;",
            "- **failed**: the parser gave an error or ended; **slow**: no answer in 10 seconds, "
            "twice;",
            f"- **not measured**: fewer than {FEWEST_CASES} cases, or no result;",
            "- the [first tables](#at-a-glance) leave the controls out, so a \"partly\" here may "
            "be a \"yes\" there;",
        ]),
        "Not held against any of them:",
        "\n".join([
            "- the digits in the id of a Lua error (the texts of the errors are compared);",
            "- how a tag made by `#tag` is written, where MediaWiki leaves a mark;",
            "- in a control, how the call is left: as it was written, or as MediaWiki's link to a "
            "template that is not there;",
            "- the order in which a module of a case writes what it walks over with `pairs()`, "
            "which Lua does not define. The order of a list counts.",
        ]),
        "What is not compared: the sort key that `DEFAULTSORT` sets and the title that "
        "`DISPLAYTITLE` shows, since neither is in the text. What may look worse than it "
        "is: in a case that is no control, a template that is not there has to be written as "
        "MediaWiki's link. The wiki's system messages were given to each parser that has a place "
        "for them: mediawiki4s, wikiparser-node, wikitextprocessor and scatter-wikitext-expand. "
        "Nobody was told the gender of an account.",
    ]


def parsers(folder, results, cases, head_of):
    """The parsers of `folder` with the state and "lacks" of each case, by its id, or None for one
    without a result. A result that is not one to the cases as they are now is refused, and one
    whose head is not `head_of` the parser's folder."""
    # Those to the official tests are read by official.py, those about trees by trees.py, those of
    # the programs by runs.py, and those of a parser with another setting by variants.py.
    files = {path.name for path in results.glob("*.tsv")
             if not path.name.startswith(("official-", "trees-", "runs-", "words-"))
             and VARIANT not in path.name}
    found = []
    for path in sorted(folder.glob("*/parser.json")):
        about = json.loads(path.read_text(encoding="utf-8"))
        if not makes_pages(about):
            continue
        name = path.parent.name
        file = f"{name}-{about['version']}.tsv"
        cells = None
        if file in files:
            cells = states_in(results / file, name, asked_of(about, cases), head_of(path.parent))
        files.discard(file)
        found.append({**about, "cells": cells})
    if files:
        raise Refused(f"results/{min(files)} is of no parser, or of another version of it")
    return found


def states_in(path, name, cases, head):
    first, *found = path.read_text(encoding="utf-8").splitlines()
    rows = [line.split("\t") for line in found[1:]]
    asked = {(case["id"], digest(case)) for case in cases}
    if first != head or {(id_, of) for id_, of, *_ in rows} != asked:
        raise Refused(f"{path.name} is not a result to the cases, the wiki and the adapter as they "
                      f"are now: python3 -I parser-features/run.py {name}")
    if len(rows) != len(cases):
        raise Refused(f"{path.name} has a case twice")
    for id_, _, state, _ in rows:
        if state not in (SAME, OTHER, FAILED, SLOW, CANNOT, ADAPTER):
            raise Refused(f"{path.name}: {id_} has the state {state}")
    return {id_: (state, lacks) for id_, _, state, lacks in rows}


def own(cases, about):
    """mediawiki4s as a parser among the others, by the same rules. `about` is what the others have
    in their parser.json."""
    answers = our_answers()
    return {"name": OWN, **about, "cells": {
        case["id"]: (state_of(case, answer), "yes" if not is_probe(case)
                     and case["name"] in answer["lacks"] else "")
        for case in cases for answer in [answers[case["id"]]]}}


def row_of(case, names, groups):
    """The group and the name of the row that a case counts for: `groups` divides the cases of a
    name by the beginning of their ids, the longest that fits, and `names` has the others."""
    of_name = [line for line in groups if line[0] == case["name"]]
    if not of_name and case["name"] in names:
        return names[case["name"]], case["name"]
    kind = re.sub(r"-\d+$", "", case["id"].partition("/")[2])
    fitting = [line for line in of_name if re.match(rf"{re.escape(line[1])}(?![^\s-])", kind)]
    if not fitting:
        raise Refused(f"{case['id']} has no row: add its beginning to groups.tsv")
    _, _, group, row = max(fitting, key=lambda line: len(line[1]))
    return group, row


def languages_of(cases):
    """The cases of a row by the language of their wiki, when each has enough that count; else all
    together."""
    by_language = {}
    for case in sorted(cases, key=lambda case: COUNTED.index(case["language"])):
        by_language.setdefault(case["language"], []).append(case)
    if all(sum(not case["control"] for case in some) >= FEWEST_CASES
           for some in by_language.values()):
        return list(by_language.items())
    return [(", ".join(by_language), cases)]


def rows(cases, names, groups, some):
    """A row for each name, or for each group of cases of a name, and for each language with enough
    cases, with a state for each parser of `some`, and the state that the first tables take, which
    leave the controls out. `names` has the group of each name."""
    of_row = collections.defaultdict(list)
    for case in cases:
        of_row[row_of(case, names, groups)].append(case)
    used = {(case["name"], line[1]) for case in cases for line in groups
            if line[0] == case["name"] and case["id"].partition("/")[2].startswith(line[1])}
    idle = [line[1] for line in groups if (line[0], line[1]) not in used]
    if idle:
        raise Refused(f"groups.tsv: no case begins with {idle[0]}")
    return [{"group": group, "name": name, "language": language, "cases": len(mine),
             "states": [{**state(name, mine, parser),
                         "without_controls": without_controls(name, mine, parser),
                         "counted": counted(name, mine, parser)}
                        for parser in some]}
            for (group, name), all_ in of_row.items() for language, mine in languages_of(all_)]


CALL = re.compile(r"\{\{(?:[^{}]|\{(?!\{)|\}(?!\}))*\}\}")
PLAIN = r"(?:0|nil|true|false|\{\}|\(\))"
# What one call may give without telling anything: nothing, or such words, also several.
SAYS_NOTHING = rf"(?:{PLAIN})?(?:[\s|;,]+{PLAIN})*[\s|;,]*"


# What stands in the place of a call, with its number.
STANDS = re.compile("\0(\\d+)\0")


def with_marked(text, calls):
    return STANDS.sub(lambda mark: calls[int(mark[1])], text)


def without_calls(text, of):
    """The text with a mark in the place of each call, and what `of` makes of each, the inner ones
    first."""
    before, calls = None, []

    def kept(call):
        calls.append(of(with_marked(call[0], calls)))
        return f"\0{len(calls) - 1}\0"
    while before != text:
        before, text = text, CALL.sub(kept, text)
    return text, calls


def with_calls(text, of):
    """The text with each call as `of` makes it, the inner ones first."""
    return with_marked(*without_calls(text, of))


# Each case is asked about for every parser.
@functools.cache
def is_answered_by(text, expected, answer_of):
    """Whether the expected text is that of a case with an answer for each call that stands in no
    other: `answer_of` gives its pattern from the call as it is written."""
    text, calls = without_calls(text, lambda call: call)
    parts = STANDS.split(text)
    return re.fullmatch("".join(answer_of(calls[int(part)]) if place % 2 else re.escape(part)
                                for place, part in enumerate(parts)), expected) is not None


def of_nothing_or_itself(call):
    return f"(?:{SAYS_NOTHING}|{re.escape(call)})"


def is_telling(case):
    """Whether a right answer shows that a parser has the name: not where MediaWiki leaves the call,
    nor where each call gives nothing, 0 or one such word, or stays as it is written, nor where
    the answer is the same without the name (`without.py`), since a parser that lacks it may give
    the same."""
    return not (case["control"] or "without" in case or is_answered_by(
        case["text"], case["expected"], of_nothing_or_itself))


def state(name, cases, parser):
    """What a parser makes of a row. A control, in which MediaWiki leaves the call as it is written,
    counts only when the parser does something else; a right answer of a parser that says it lacks
    the name is no right one. A case at which the adapter failed tells nothing, and where all right
    answers tell nothing (`is_telling`) while others are wrong, the parser does not have the name."""
    if parser["cells"] is None:
        return {"state": NOT_MEASURED, "same": 0, "cases": 0, "telling": 0, "failed": 0, "slow": 0}
    telling = sum(parser["cells"][case["id"]] == (SAME, "") and is_telling(case) for case in cases)
    judged = [found for case in cases for found in [parser["cells"][case["id"]]]
              if found[0] != ADAPTER and not (case["control"] and found[0] == SAME)]
    same = sum(found == (SAME, "") for found in judged)
    told = {"same": same, "cases": len(judged), "telling": telling,
            "failed": sum(how == FAILED for how, _ in judged),
            "slow": sum(how == SLOW for how, _ in judged)}
    if len(judged) < FEWEST_CASES:
        return {**told, "state": NOT_MEASURED}
    if telling or same == len(judged):
        return {**told, "state": compared(same, len(judged))}
    return {**told, "state": SAYS_SO if any(lacks for _, lacks in judged) else NO}


def without_controls(name, cases, parser):
    """The state by the cases in which MediaWiki runs the name: that a parser does something else
    with a call that is written wrongly does not take the name from it."""
    found = state(name, [case for case in cases if not case["control"]], parser)
    return TELLS_NOTHING if found["state"] == YES and not found["telling"] else found["state"]


def counted(name, cases, parser):
    """How many of the cases in which MediaWiki runs the name are right, and how many there are."""
    found = state(name, [case for case in cases if not case["control"]], parser)
    return [found["same"], found["cases"]]


def short(found):
    """A state in a cell."""
    text = f"{PARTLY} {found['same']}/{found['cases']}" if found["state"] == PARTLY \
        else found["state"]
    if found["state"] in (PARTLY, NO):
        text += "".join(f", {found[how]} {how}" for how in ("failed", "slow") if found[how])
    if found["same"] and not found["telling"]:
        text += ", tells nothing" if found["state"] == YES else \
            f" ({found['same']}/{found['cases']} right, tells nothing)"
    return text


def headed(parser):
    return " ".join(filter(None, [parser["name"], parser["version"]]))


def about_of(parser):
    """What a parser is, what it was told and what is to be known of its cells."""
    parts = [f"- **[{headed(parser)}]({parser['url']})**, {parser['about']}."]
    if parser["told"]:
        parts.append(f"  - It was told {'; '.join(parser['told'])}.")
    parts += [f"  - {note}" for note in parser["notes"]]
    if parser["cells"] is None:
        parts.append("  - It is not measured.")
    return "\n".join(parts)


def section(found, some, pages_only=()):
    """The table, by groups of names, and below it what each parser was told. `pages_only` are those
    that give no expanded text, and so have no column."""
    shown = [row for row in found if any(one["state"] != NOT_MEASURED for one in row["states"])]
    left = [name_of(row["name"]) for row in found if row not in shown]
    groups = {}
    for row in shown:
        groups.setdefault(row["group"], []).append(row)
    parts = []
    for group, mine in groups.items():
        parts += [f"### Expansion: {group}", table(
            ["Name", "Wiki", "Cases", *map(headed, some)],
            [[name_of(row["name"]), row["language"], str(row["cases"]), *map(short, row["states"])]
             for row in mine])]
    if left:
        parts.append(f"Without a row, since fewer than {FEWEST_CASES} cases count: "
                     f"{', '.join(left)}.")
    return [*parts, "### What the parsers were told",
            "\n".join(about_of(parser) for parser in [*some, *pages_only])]


def name_of(name):
    """A name of the wiki as code; that of a group of cases is written with its own marks."""
    return cell(name) if "`" in name or " " in name else code(name)
