"""The first table of docs/parser-features.md: ten groups of things that a parser may do, and whether
each parser does them. overview.tsv has the rows; make.py calls this."""

import collections
import csv
import json
import pathlib
import re

from common import NO, NOT_MEASURED, PARTLY, SAYS_SO, YES, Refused
from shown import VOID, Shown

HERE = pathlib.Path(__file__).resolve().parent

UNKNOWN = "unknown"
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
