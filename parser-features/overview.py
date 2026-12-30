"""The first table of docs/parser-features.md: ten groups of things that a parser may do, and whether
each parser does them. overview.tsv has the rows; make.py calls this."""

import collections
import csv
import json
import pathlib
import re

from common import NO, NOT_MEASURED, PARTLY, SAYS_SO, YES, Refused, table
from shown import VOID, Shown

HERE = pathlib.Path(__file__).resolve().parent

UNKNOWN, SAYS_YES, SAYS_NO, NOT_AIM = "unknown", "says yes", "says no", "not its aim"
# What a cell comes from.
RUN, SAYS, AIM = "run", "says", "not_aim"
# A name whose right answers are all empty, 0 or a word like `nil`, which a parser may always say.
ONLY_NOTHING = "only 0 or nothing"

KINDS = ("tag", "call", "switch", "cases")
# The group whose names may stand in another group too.
FAMILIES = "Families of wikis"

# A row of overview.tsv: `names` are pairs of a kind and a name, `probes` is the beginning of the ids
# of its probes or nothing.
Row = collections.namedtuple("Row", "group name names probes")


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
    entries = [(group, row, re.split(r", (?=[a-z]+:)", some) if some else [], probes)
               for group, row, some, probes in lines]
    of_families = {key for _, _, some, _ in entries for entry in some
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
    rows = [Row(group, row, frozenset(key for entry in some for key in taken(entry)), probes)
            for group, row, some, probes in entries]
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
        raise Refused(f"overview.tsv: no row takes {', '.join(':'.join(key) for key in sorted(left))}")
    return rows


def cases_of_groups():
    """The rows that groups.tsv makes of the cases of one name, as names of the kind `cases`. Their
    marks for code are left out."""
    found = dict.fromkeys((group, row.replace("`", "")) for _, _, group, row in
                          tsv(HERE / "groups.tsv"))
    return [{"kind": "cases", "name": row, "group": group, "wikis": []} for group, row in found]


def rows():
    names = json.loads((HERE / "names.json").read_text(encoding="utf-8"))["names"]
    return rows_of(HERE / "overview.tsv", [*names, *cases_of_groups()])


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


# A step of a path to an element.
STEP = re.compile(r"(\w+)(?:\[(\w+)=(\w+)\])?")


def is_there(path, parts):
    """Whether the elements of `path`, from outside to inside (`table tr td`), stand in one another
    in a page of `parts`. A step may ask for an attribute, `div[dir=rtl]`."""
    steps = [found.groups() for found in map(STEP.fullmatch, path.split())]
    opened = []
    for part in parts:
        if isinstance(part, str):
            opened.pop()
            continue
        tag, *attributes = part
        if not tag:
            continue
        opened.append((tag, dict(attributes)))
        left = iter(opened)
        fits = all(any(one == name and (key is None or some.get(key) == value)
                       for one, some in left) for name, key, value in steps)
        if fits and opened[-1][0] == steps[-1][0]:
            return True
        if tag in VOID:
            opened.pop()
    return False


def shows(expected, html, elements):
    """Whether a page has the text of the `expected` one for a reader, and each of `elements`.
    Other elements, attributes and spaces do not count."""
    one, other = Shown(expected, set()), Shown(html, set())
    text = "".join(other.words)
    return text != "" and text == "".join(one.words) and all(
        is_there(path, other.parts) for path in elements)


def probes_of(row, states):
    """The states of a row's probes, by their ids."""
    if not row.probes:
        return {}
    ours = re.compile(rf"probe/{re.escape(row.probes)}(-\d+)?")
    return {id_: state for id_, state in states.items() if ours.fullmatch(id_)}


# The state of a probe that ran. One that a parser cannot be asked at all has not run.
OF_PROBE = {"same": YES, "other": NO, "failed": NO, "slow": NO}


def by_run(row, parser, judged):
    """What the runs of a parser say of a row, or None, with the names and probes behind it.
    `judged` are the names of which MediaWiki's answer is known. A few of them do not speak for the
    row: without a probe a parser has to be asked for half."""
    probes = {id_: state for id_, state in probes_of(row, parser["probes"]).items()
              if state in OF_PROBE}
    names = {key: parser["names"][key] for key in sorted(row.names) if key in parser["names"]}
    behind = {"probes": probes, "names": [[kind, name, state] for (kind, name), state
                                          in names.items()]}
    asked = [key for key, state in names.items() if state not in (NOT_MEASURED, ONLY_NOTHING)]
    if not probes and 2 * len(asked) < len(row.names & judged):
        return None, behind
    of_all_names = of_names(names.values())
    state = joined([*(OF_PROBE[state] for state in probes.values()),
                    None if of_all_names == UNKNOWN else of_all_names])
    return None if state == UNKNOWN else state, behind


# Where it says so: outside, or a file of this repository (columns.py looks whether it is there).
ADDRESS = re.compile(r"(?:https://|\.\./)\S+")


def check_says(parser, rows):
    """Refuses what a parser's documentation is told to say without an address, of a row that is not
    there or twice of one row."""
    known, seen = {row.name for row in rows}, set()
    entries = [(entry["row"], entry) for entry in parser["says"]]
    entries += [(row, aim) for aim in parser["not_aim"] for row in aim["rows"] if row in known]
    for row, entry in entries:
        where = f"{parser['name']}: what is said of {row}"
        if row not in known:
            raise Refused(f"{where} is of no row of overview.tsv")
        if row in seen:
            raise Refused(f"{where} is there twice")
        if not ADDRESS.fullmatch(entry.get("url", "")):
            raise Refused(f"{where} needs the address where it stands")
        if entry.get("answer", "yes") not in ("yes", "no"):
            raise Refused(f"{where} is neither yes nor no")
        seen.add(row)


def cell_of(row, parser, judged):
    """The state of a row for a parser and what it comes from: a run, then what is not its aim, then
    what its documentation says. What a run overrules stays beside it."""
    state, behind = by_run(row, parser, judged)
    said = next((entry for entry in parser["says"] if entry["row"] == row.name), None)
    aim = next((one for one in parser["not_aim"] if row.name in one["rows"]), None)
    found = {**({"probes": behind["probes"]} if behind["probes"] else {}),
             **({"names": behind["names"]} if behind["names"] else {}),
             **({"says": said["answer"]} if said else {}),
             **({"url": (aim or said)["url"]} if aim or said else {}),
             **({"note": (aim or said)["note"]} if "note" in (aim or said or {}) else {})}
    if state:
        return {"state": state, "from": RUN, **found}
    if aim:
        return {"state": NOT_AIM, "from": AIM, **found}
    if said:
        return {"state": SAYS_YES if said["answer"] == "yes" else SAYS_NO, "from": SAYS, **found}
    return {"state": UNKNOWN, **found}


def made(rows, parsers, judged):
    """The rows with a cell for each parser, `parsers` in the order of the columns."""
    for parser in parsers:
        check_says(parser, rows)
    return [{"group": row.group, "row": row.name,
             "cells": {parser["name"]: cell_of(row, parser, judged) for parser in parsers}}
            for row in rows]


# The words of a cell in the line of a group, the best first.
ORDER = (YES, PARTLY, SAYS_YES, NO, SAYS_NO, NOT_AIM, UNKNOWN)

WIKTIONARY = "Wiktionary"
NO_NAMES = "no names of its own; waits for real pages"


def anchor(heading):
    """The address of a heading in a page of GitHub."""
    return "#" + re.sub(r"[^\w\- ]", "", heading.lower()).replace(" ", "-")


PROBES_HEADING = "The probes"


def link_of(cell, parser, places):
    """Where the page has what a cell comes from: a table of names when there is no probe, or when a
    name takes away from the state; else the probes. `places` gives the heading of a name's table
    for a parser."""
    if cell.get("from") != RUN:
        return cell["url"] if "from" in cell else None
    names = [((kind, name), state) for kind, name, state in cell.get("names", [])
             if state not in (NOT_MEASURED, ONLY_NOTHING)]
    lesser = [key for key, state in names if state != YES]
    if lesser or not cell.get("probes"):
        return anchor(places(parser, lesser[0] if lesser else names[0][0]))
    return anchor(PROBES_HEADING)


def of_languages(states):
    """One state of a name that has a row for each language."""
    state = of_names(NO if one == NOT_AIM else one for one in states)
    return NOT_MEASURED if state == UNKNOWN else state


HOW_TO_READ = "\n".join([
    "- **The columns:** Classic and Parsoid are MediaWiki's own two parsers, Ours the modules of this "
    "repository, the rest [four others](#what-the-other-parsers-were-told). Classic is the judge, "
    "so its \"yes\" is so by definition; Parsoid is compared by what a reader sees.",
    "- **yes**, **partly**, **no**: we ran it. Every name and probe of the row was right, some were, "
    "or none. **\"Partly\" may be nearly all or very little**: [the sums in "
    "percent](#cases-right-by-area) tell which.",
    "- **says yes**, **says no**: nobody ran it here. The parser's own documentation or source says "
    "so, at the link. A note below the table tells where that is less than it looks.",
    "- **not its aim** is what the parser leaves to others. **unknown**: what the row stands for "
    "was not run, and we found no word of it. It does not mean \"no\".",
    "- **Ours has an advantage:** the names, cases and probes (small pages made for this table) were "
    "chosen by those who write it. A \"yes\" stands for a few cases, not for every page.",
])


def probes_section(cases, parsers):
    """The probes, each with what became of it in each parser."""
    words = {"same": YES, "other": NO, "failed": "no, failed", "slow": "no, too slow",
             "cannot": "cannot be asked"}
    asked = {"text": "expanded text", "html": "HTML", "tree": "the calls of a page",
             "edit": "a change of a call"}
    return [
        "Small pages made for the first table, for what no name stands for. Expanded text has to be "
        "MediaWiki's to the character. HTML has to show the same words as the classic parser's and "
        "to have the elements named here; other elements, attributes and spaces do not count. The "
        "texts are in [probes.jsonl](../parser-features/cases/probes.jsonl). The other parsers were "
        "not asked for a tree or a change yet (–).",
        table(["Probe", "Wiki", "Asked for", *(parser["name"] for parser in parsers)], [
            [f"`{case['id'].removeprefix('probe/')}`", case["language"],
             asked[case["as"]] + (f" with {', '.join(f'`{one}`' for one in case['elements'])}"
                                  if case.get("elements") else ""),
             *(words.get(parser["probes"].get(case["id"]), "–") for parser in parsers)]
            for case in cases])]


def section(found, parsers, places):
    """The groups, each a line that opens to a table of its rows."""
    columns = [parser["name"] for parser in parsers]
    groups = {}
    for one in found:
        groups.setdefault(one["group"], []).append(one)
    parts = []
    for group, mine in groups.items():
        told = [one for one in mine if one["row"] != WIKTIONARY]
        short = []
        for name in columns:
            number = collections.Counter(one["cells"][name]["state"] for one in told)
            short.append(f"{name} " + ", ".join(
                f"{state} {number[state]}" for state in ORDER if number[state]))

        def shown(one, name):
            if one["row"] == WIKTIONARY:
                return "–"
            cell = one["cells"][name]
            link = link_of(cell, name, places)
            return f"[{cell['state']}]({link})" if link else cell["state"]
        notes = [f"- **{name}**, {one['row']}: {cell['note']}." for one in mine for name in columns
                 for cell in [one["cells"][name]] if "note" in cell and cell["from"] != RUN]
        parts.append("\n\n".join([
            f"<details>\n<summary><b>{group}</b>: {'; '.join(short)}</summary>",
            table(["", *columns], [
                [one["row"] + (f" ({NO_NAMES})" if one["row"] == WIKTIONARY else ""),
                 *(shown(one, name) for name in columns)] for one in mine]),
            *(["\n".join(notes)] if notes else []),
            "</details>"]))
    return parts
