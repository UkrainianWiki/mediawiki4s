"""The first table of docs/parser-features.md: ten groups of things that a parser may do, and whether
each parser does them. overview.tsv has the rows; make.py calls this."""

import collections
import csv
import json
import pathlib
import re

from common import (NO, NOT_MEASURED, ONLY_NOTHING, PARTLY, SAYS_SO, YES, Refused, cell as escaped,
                    code, table)
from shown import HIDDEN, VOID, Shown

HERE = pathlib.Path(__file__).resolve().parent

UNKNOWN, NOT_AIM = "unknown", "not its aim"
# What a cell comes from.
RUN, SAYS, AIM = "run", "says", "not_aim"
# An address of a program's source, where nobody says it but we read it so.
SOURCE = re.compile(r"[^?#]+\.(?:java|js|php|py|scala|ts)(?:#.*)?")

KINDS = ("tag", "call", "switch", "cases")
# The group whose names may stand in another group too.
FAMILIES = "Families of wikis"

# A row of overview.tsv: `names` are pairs of a kind and a name, `probes` is the beginning of the ids
# of its probes or nothing, `note` what a reader has to know of the row.
Row = collections.namedtuple("Row", "group name names probes note")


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
    entries = [(group, row, re.split(r", (?=[a-z]+:)", some) if some else [], probes, note)
               for group, row, some, probes, note in lines]
    of_families = {key for _, _, some, *_ in entries for entry in some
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
    rows = [Row(group, row, frozenset(key for entry in some for key in taken(entry)), probes,
                note) for group, row, some, probes, note in entries]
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


def found_at(path, parts):
    """The elements at the end of a `path`, from outside to inside (`table tr td`), that a page of
    `parts` has, and how often: each as its words and the attribute that has to be as expected."""
    steps = [STEP.fullmatch(step) for step in path.split()]
    if None in steps:
        raise Refused(f"no element is called {path}")
    steps = [step.groups() for step in steps]

    def is_step(element, step):
        name, key, filled = step
        return element["tag"] == name and not (filled and not element["attributes"].get(key))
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
    `elements` the elements that the expected one has there, with the same words in them. Other
    elements, attributes and spaces do not count."""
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
    ours = re.compile(rf"probe/{re.escape(row.probes)}(-\d+)?")
    return {id_: state for id_, state in states.items() if ours.fullmatch(id_)}


# The state of a probe that ran. One that a parser cannot be asked at all has not run, nor one at
# which our adapter failed.
OF_PROBE = {"same": YES, "other": NO, "failed": NO, "slow": NO}


def by_run(row, parser, judged):
    """What the runs of a parser say of a row: its state, or None, with how many names and probes
    are right, right in part, asked and left out, and with them all. `judged` are the names of which
    MediaWiki's answer is known. A few of them do not speak for the row: without a probe a parser
    has to be asked for half."""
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
                            "of": len(states),
                            "left": len(row.names) - len(asked) + len(given) - len(probes),
                            **behind}


# Where it says so: outside, or a file of this repository (columns.py looks whether it is there).
ADDRESS = re.compile(r"(?:https://|\.\./)\S+")


def check_says(parser, rows, others):
    """Refuses what a parser's documentation is told to say without an address, of a row that is not
    there or twice of one row. `others` are the rows of the other tables, which may be not its aim
    too."""
    known, seen = {row.name for row in rows}, set()
    entries = [(entry["row"], entry) for entry in parser["says"]]
    entries += [(row, aim) for aim in parser["not_aim"] for row in aim["rows"]
                if row not in others - known]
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


def of_said(entry):
    """The state of what a documentation says, or a source shows."""
    answer = entry["answer"]
    return f"{answer}, by its source" if SOURCE.fullmatch(entry["url"]) else f"says {answer}"


def cell_of(row, parser, judged):
    """The state of a row for a parser and what it comes from: a run, then what is not its aim, then
    what its documentation says. What a run overrules stays beside it."""
    state, behind = by_run(row, parser, judged)
    said = next((entry for entry in parser["says"] if entry["row"] == row.name), None)
    aim = next((one for one in parser["not_aim"] if row.name in one["rows"]), None)
    remark = next((one["note"] for one in parser["remarks"] if row.name in one["rows"]), None)
    found = {**behind,
             **({"says": said["answer"]} if said else {}),
             **({"url": (aim or said)["url"]} if aim or said else {}),
             **({"note": (aim or said)["note"]} if "note" in (aim or said or {}) else {}),
             **({"remark": remark} if remark else {})}
    if state:
        return {"state": state, "from": RUN, **found}
    if aim:
        return {"state": NOT_AIM, "from": AIM, **found}
    if said:
        return {"state": of_said(said), "from": SAYS, **found}
    return {"state": UNKNOWN, **found}


def made(rows, parsers, judged, others=frozenset()):
    """The rows with what each holds and a cell for each parser, `parsers` in the order of the
    columns. `others` are the names of the rows of the other tables."""
    for parser in parsers:
        check_says(parser, rows, others)

    def probes(row):
        ids = {id_ for parser in parsers for id_ in probes_of(row, parser["probes"])}
        return sorted((id_.removeprefix("probe/") for id_ in ids),
                      key=lambda id_: [int(part) if part.isdigit() else part
                                       for part in re.split(r"(\d+)", id_)])
    return [{"group": row.group, "row": row.name, "note": row.note,
             "names": [list(key) for key in sorted(
                 row.names, key=lambda key: (key[1].lower(), key))],
             "probes": probes(row),
             "cells": {parser["name"]: cell_of(row, parser, judged) for parser in parsers}}
            for row in rows]


WIKTIONARY = "Wiktionary"
# It waits for real pages.
NO_NAMES, NOT_YET = "no names of its own", "not measured yet"


def anchor(heading):
    """The address of a heading in a page of GitHub."""
    return "#" + re.sub(r"[^\w\- ]", "", heading.lower()).replace(" ", "-")


PROBES_HEADING = "The probes"


def link_of(cell, parser, places):
    """Where the page has what a cell comes from: a table of names when there is no probe, or when a
    name takes away from the state; else the probes. `places` gives the heading of a name's table
    for a parser."""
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
    state = of_names(NO if one == NOT_AIM else one for one in states)
    return NOT_MEASURED if state == UNKNOWN else state


HOW_TO_READ = "\n".join([
    "- **The columns:** Classic and Parsoid are MediaWiki's own two parsers, Ours the modules of this "
    "repository, the rest [four others](#what-the-other-parsers-were-told). Classic is the judge, "
    "so its \"yes\" is so by definition; Parsoid is compared by what a reader sees.",
    "- **yes**, **partly, n of m**, **no**: we ran it, mostly as a Ukrainian wiki. A row stands for "
    "some names (tags, functions, variables, areas of Lua) and probes (small pages made for this "
    "table). Of the m that were measured n are right in every case. One that is right in some cases "
    "only is not among the n; it counts as \"in part\". So \"0 of 7 (6 in part)\" works for many "
    "pages: [the share of cases](#cases-right-by-area) tells how many, for an English wiki too. "
    "\"Yes\" is all m, \"no\" is none, not even in part.",
    "- **not measured**: so many names and probes of the row are not in m. MediaWiki or the parser "
    "was not asked for them, or for too few cases, or all that was right was 0 or nothing, which a "
    "parser may always say. A \"yes\" does not speak for them.",
    "- **says yes**, **says partly**, **says no**: nobody ran it here; the parser's own "
    "documentation says so, at the link. **yes**, **partly** or **no, by its source**: its authors "
    "do not say it, we read it in its code, at the link.",
    "- **not its aim** is what the parser leaves to others. **unknown**: it was not run, and we "
    "found no word of it. It does not mean \"no\".",
    "- **Ours has an advantage:** the names, cases and probes were chosen by those who write it. "
    "Where \"only Ours was run\", its \"yes\" is by its own authors' pages and right answers, and "
    "nobody else had the chance.",
])


def probes_section(cases, parsers):
    """The probes, each with what became of it in each parser."""
    words = {"same": YES, "other": NO, "failed": "no, failed", "slow": "no, too slow",
             "cannot": "cannot be asked", "adapter": "our adapter failed"}
    asked = {"text": "expanded text", "html": "HTML", "tree": "the calls of a page",
             "edit": "a change of a call"}
    return [
        "Small pages made for the first table, for what no name stands for. Expanded text has to be "
        "MediaWiki's to the character. HTML has to show the same words as the classic parser's and "
        "to have the elements named here; other elements, attributes and spaces do not count. The "
        "texts are in [probes.jsonl](../parser-features/cases/probes.jsonl). The other parsers were "
        "not asked for a tree or a change yet.",
        table(["Probe", "Wiki", "Asked for", *(parser["name"] for parser in parsers)], [
            [f"`{case['id'].removeprefix('probe/')}`", case["language"],
             asked[case["as"]] + (f" with {', '.join(f'`{one}`' for one in case['elements'])}"
                                  if case.get("elements") else ""),
             *(words.get(parser["probes"].get(case["id"]), "not asked") for parser in parsers)]
            for case in cases])]


def words(cell):
    """A cell of a row."""
    if cell.get("from") != RUN:
        return cell["state"]
    beside = [f"{cell['in_part']} in part" if cell["state"] == PARTLY and cell["in_part"] else "",
              f"{cell['left']} not measured" if cell["left"] else ""]
    count = f", {cell['right']} of {cell['of']}" if cell["state"] == PARTLY else ""
    return cell["state"] + count + in_brackets(beside)


def in_brackets(some):
    some = ", ".join(filter(None, some))
    return f" ({some})" if some else ""


def in_short(cells):
    """The cells of a group's rows in one: the state of all, or how many names and probes of those
    that were run are right, and how many rows were not run."""
    states = {cell["state"] for cell in cells}
    if len(states) == 1 and states != {PARTLY}:
        return states.pop()
    ran = [cell for cell in cells if cell.get("from") == RUN]
    right, in_part, of = (sum(cell[key] for cell in ran) for key in ("right", "in_part", "of"))
    parts = [f"{right} of {of}" + in_brackets([f"{in_part} in part" if in_part else ""])] \
        if ran else []
    left = [cell["state"] for cell in cells if cell.get("from") != RUN]
    told = collections.Counter(
        state if state in (UNKNOWN, NOT_AIM) else f"said {SAID.search(state)[0]}" for state in left)
    beside = [f"{told[state]} {state}" for state in (
        "said yes", "said partly", "said no", NOT_AIM, UNKNOWN) if told[state]]
    return "; ".join([*parts, *([", ".join(beside)] if beside else [])])


SAID = re.compile("yes|partly|no")

MARKS = ("**n of m** and **in part** add up the names and probes of the group's rows that were run, "
         "so a row with many names weighs more. **said yes**, **said no**, **unknown**: so many "
         "rows were not run, and the documentation or the source has a word of them or not. What was "
         "not measured is told in the rows, so the m of two parsers may differ. A "
         "group's name leads to its rows: open its line there.")


def group_anchor(group):
    return "group-" + anchor(group)[1:]


def by_group(found):
    groups = {}
    for one in found:
        groups.setdefault(one["group"], []).append(one)
    return groups


def alone(rows):
    """What to say of rows of which one parser alone was run."""
    ran = {name for one in rows for name, cell in one["cells"].items() if cell.get("from") == RUN}
    return f" (only {ran.pop()} was run)" if len(ran) == 1 else ""


def groups_table(found, parsers):
    """A line for each group, whose name leads to its rows."""
    columns = [parser["name"] for parser in parsers]
    return table(["", *columns], [
        [f"[{group}](#{group_anchor(group)}){alone(mine)}", *(
            in_short([one["cells"][name] for one in mine if one["row"] != WIKTIONARY])
            for name in columns)] for group, mine in by_group(found).items()])


def holds(one):
    """The names and probes behind a row, and what is to be known of it."""
    names = [f"`<{name}>`" if kind == "tag" else escaped(name) if kind == "cases" else code(name)
             for kind, name in one["names"]]
    probes = [f"`{id_}`" for id_ in one["probes"]]
    # The names of groups of cases have commas themselves.
    between = "; " if any(kind == "cases" for kind, _ in one["names"]) else ", "
    parts = [between.join(names), f"probes {', '.join(probes)}" if probes else ""]
    text = "; ".join(filter(None, parts))
    note = f"{one['note'][:1].upper()}{one['note'][1:]}." if one["note"] else ""
    text = " ".join(filter(None, [f"{text}." if text else "", note]))
    return f"- **{one['row']}**: {text}" if text else None


def section(found, parsers, places):
    """The groups, each a line that opens to a table of its rows. The place that its name leads to
    is outside of what is closed, since a browser may not go to what it does not show."""
    columns = [parser["name"] for parser in parsers]
    parts = []
    for group, mine in by_group(found).items():
        def shown(one, name):
            if one["row"] == WIKTIONARY:
                return NOT_YET
            cell = one["cells"][name]
            link = link_of(cell, name, places)
            return f"[{words(cell)}]({link})" if link else words(cell)
        notes = [f"- **{name}**, {one['row']}: {cell['note']}." for one in mine for name in columns
                 for cell in [one["cells"][name]] if "note" in cell and cell["from"] != RUN]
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
            table(["", *columns], [
                [one["row"] + (f" ({NO_NAMES})" if one["row"] == WIKTIONARY else alone([one])),
                 *(shown(one, name) for name in columns)] for one in mine]),
            *(["\n".join(notes)] if notes else []),
            *(["What each row holds:", "\n".join(held)] if held else []),
            "</details>"]))
    return parts
