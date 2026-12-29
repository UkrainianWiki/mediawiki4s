"""The table "Expansion" of docs/parser-features.md: other parsers beside ours, by the results
that run.py wrote. make.py calls it."""

import collections
import json
import re

from common import (FEWEST_CASES, NO, NOT_MEASURED, PARTLY, SAYS_SO, YES, Refused, cell, code,
                    compared, table)
from run import FAILED, OTHER, SAME, SLOW, digest, our_answers, state_of

NOT_AIM = "not its aim"

INTRODUCTION = [
    "What other parsers of wikitext make of the cases above whose answer is an expanded text: "
    "functions, variables, modules of Lua and items of Wikidata. Tags and switches are not here: "
    "MediaWiki leaves them in an expanded text, so a parser that did nothing would be right.",
    "**Read it with care.** The cases were written to test our own modules, which are tested with "
    "them at every change; the others met them here for the first time. Many ask about edges that "
    "a page seldom has. The judge is MediaWiki, and an answer is right only when every character "
    "is the same, so a parser that is right for its own purpose may have a \"partly\" or a \"no\". "
    "There is no sum over the names, since a sum would count a rare function as much as a common "
    "one, and nothing is said of speed.",
    "The wiki of the cases is small and new. It has no articles by its own count and most pages "
    "are asked as not saved yet, so for some numbers of the wiki and facts of a revision the right "
    "answer is 0 or nothing, and a parser that always says so has a \"yes\" there.",
    "Each parser runs in a container without network, with the clock at the time at which "
    "MediaWiki answered, and gets the pages, templates and modules of a case. "
    "[How they are asked](../parser-features/parsers/README.md), with each adapter. An answer that "
    "is wrong through our adapter is our mistake: please tell us.",
    "\n".join([
        "- **partly** *n/m*: n of m cases are right. A case in which MediaWiki leaves the call as "
        "it is written counts only when the parser does something else, so m may be other for "
        "another parser;",
        "- **no**: none is right; **no, says so**: none is, and the parser itself tells that it "
        "lacks the name, by an error or by its list of names. Ours are read in the same way, so a "
        "\"no\" of [all names](#all-names) may be a \"no, says so\" here;",
        "- **failed**: the parser gave an error or ended; **slow**: no answer in 10 seconds, "
        "twice;",
        f"- **not measured**: fewer than {FEWEST_CASES} cases, or no result;",
        "- **not its aim**: its own pages say so.",
    ]),
    "Two things are not held against anybody: the digits in the id of a Lua error, and how a tag "
    "made by `#tag` is written, where MediaWiki leaves a mark. The texts of Lua's errors are "
    "compared. No parser was told the wiki's system messages but where it is said, nor the gender "
    "of an account.",
]


def parsers(folder, results, cases):
    """The parsers of `folder` with the state and "lacks" of each case, by its id, or None for one
    without a result. A result that is not one to the cases as they are now is refused."""
    files = {path.name for path in results.glob("*.tsv")}
    found = []
    for path in sorted(folder.glob("*/parser.json")):
        about = json.loads(path.read_text(encoding="utf-8"))
        name = path.parent.name
        for aim in about["not_aim"]:
            if not re.match(r"https://\S+$", aim.get("url", "")):
                raise Refused(f"{name}: what is not its aim needs the address where it says so")
        file = f"{name}-{about['version']}.tsv"
        cells = states_in(results / file, name, cases) if file in files else None
        files.discard(file)
        found.append({**about, "cells": cells})
    if files:
        raise Refused(f"results/{min(files)} is of no parser, or of another version of it")
    return found


def states_in(path, name, cases):
    rows = [line.split("\t") for line in path.read_text(encoding="utf-8").splitlines()[1:]]
    if {(id_, asked) for id_, asked, *_ in rows} != {(case["id"], digest(case)) for case in cases}:
        raise Refused(f"{path.name} is not a result to the cases as they are now: "
                      f"python3 -I parser-features/run.py {name}")
    for id_, _, state, _ in rows:
        if state not in (SAME, OTHER, FAILED, SLOW):
            raise Refused(f"{path.name}: {id_} has the state {state}")
    return {id_: (state, lacks) for id_, _, state, lacks in rows}


def ours(cases):
    """Our modules as a parser among the others, by the same rules."""
    answers = our_answers()
    return {"name": "Ours", "version": "", "not_aim": [], "cells": {
        case["id"]: (state_of(case, answer), "yes" if case["name"] in answer["lacks"] else "")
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


def rows(cases, names, groups, some):
    """A row for each name, or for each group of cases of a name, with a state for each parser of
    `some`. `names` has the group of each name."""
    of_row = collections.defaultdict(list)
    for case in cases:
        of_row[row_of(case, names, groups)].append(case)
    used = {(case["name"], line[1]) for case in cases for line in groups
            if line[0] == case["name"] and case["id"].partition("/")[2].startswith(line[1])}
    idle = [line[1] for line in groups if (line[0], line[1]) not in used]
    if idle:
        raise Refused(f"groups.tsv: no case begins with {idle[0]}")
    return [{"group": group, "name": name, "cases": len(mine),
             "states": [state(name, mine, parser) for parser in some]}
            for (group, name), mine in of_row.items()]


def state(name, cases, parser):
    """What a parser makes of a row. A control, in which MediaWiki leaves the call as it is written,
    counts only when the parser does something else; a right answer of a parser that says it lacks
    the name is no right one."""
    if parser["cells"] is None:
        return {"state": NOT_MEASURED, "same": 0, "cases": 0, "failed": 0, "slow": 0}
    judged = [found for case in cases for found in [parser["cells"][case["id"]]]
              if not (case["control"] and found[0] == SAME)]
    same = sum(found == (SAME, "") for found in judged)
    told = {"same": same, "cases": len(judged),
            "failed": sum(how == FAILED for how, _ in judged),
            "slow": sum(how == SLOW for how, _ in judged)}
    if len(judged) < FEWEST_CASES:
        return {**told, "state": NOT_MEASURED}
    if same:
        return {**told, "state": compared(same, len(judged))}
    for aim in parser["not_aim"]:
        if name in aim["rows"]:
            return {**told, "state": NOT_AIM, "url": aim["url"]}
    return {**told, "state": SAYS_SO if any(lacks for _, lacks in judged) else NO}


def short(found):
    """A state in a cell."""
    if found["state"] == NOT_AIM:
        return f"[{NOT_AIM}]({found['url']})"
    text = f"{PARTLY} {found['same']}/{found['cases']}" if found["state"] == PARTLY \
        else found["state"]
    if found["state"] in (PARTLY, NO):
        text += "".join(f", {found[how]} {how}" for how in ("failed", "slow") if found[how])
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


def section(found, some):
    """The table, by groups of names, and below it what each parser was told."""
    shown = [row for row in found if any(one["state"] != NOT_MEASURED for one in row["states"])]
    left = [code(row["name"]) for row in found if row not in shown]
    groups = {}
    for row in shown:
        groups.setdefault(row["group"], []).append(row)
    parts = []
    for group, mine in groups.items():
        parts += [f"### Expansion: {group}", table(
            ["Name", "Cases", *map(headed, some)],
            [[name_of(row["name"]), str(row["cases"]), *map(short, row["states"])]
             for row in mine])]
    if left:
        parts.append(f"Without a row, since fewer than {FEWEST_CASES} cases count: "
                     f"{', '.join(left)}.")
    return [*parts, "### What the other parsers were told",
            "\n".join(about_of(parser) for parser in some if "told" in parser)]


def name_of(name):
    """A name of the wiki as code; that of a group of cases is written with its own marks."""
    return cell(name) if "`" in name or " " in name else code(name)
