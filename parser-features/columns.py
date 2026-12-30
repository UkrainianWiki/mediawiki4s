"""The columns of the first table of docs/parser-features.md: what the tables below it found of each
parser, in the form that overview.py joins into rows. make.py calls this."""

import json
import pathlib
import re

import overview
from common import NO, PARTLY, YES, Refused
from shown import DIFFERS, SAME, SAME_TEXT

HERE = pathlib.Path(__file__).resolve().parent
# What the documentation of MediaWiki's two parsers and of ours says; that of the others is in their
# parser.json.
SAID = HERE / "parsers" / "said.json"
CLASSIC, PARSOID, OURS = "Classic", "Parsoid", "Ours"

# The cases of this name are divided into rows by groups.tsv, and those rows are counted instead.
DIVIDED = ("call", "invoke")


def said():
    return json.loads(SAID.read_text(encoding="utf-8"))


def classic(rows, cases, probes, told):
    """The judge: it has what it was asked for. `rows` are those of the names, `cases` the names of
    groups of cases."""
    names = {(row["kind"], row["name"]): YES for row in rows if row["parsoid"] or row["cases"]}
    names.pop(DIVIDED, None)
    return {"name": CLASSIC, **told, "names": {**names, **{key: YES for key in cases}},
            "probes": {one["id"]: "same" for one in probes}}


def parsoid(rows, probes, told):
    """Compared with the classic parser by what a reader sees: other elements for the same text
    count as the same."""
    states = {SAME: YES, SAME_TEXT: YES, DIFFERS: PARTLY}
    names = {(row["kind"], row["name"]): states[row["parsoid"]["state"]]
             for row in rows if row["parsoid"]}
    names.pop(DIVIDED, None)
    return {"name": PARSOID, **told, "names": names, "probes": {
        one["id"]: "same" if overview.shows(one["classic"], one["parsoid"], one.get("elements", []))
        else "other" for one in probes}}


def of_expansion(expanded, place, calls):
    """The names of one parser from the rows of the tables of expansion, where it has the `place`.
    `calls` are the names of functions and variables; the other rows are groups of cases."""
    found = {}
    for row in expanded:
        name = row["name"].replace("`", "")
        key = ("call" if row["name"] in calls else "cases", name)
        one = row["states"][place]
        state = one["state"]
        if one["same"] and not one["telling"]:
            state = NO if state == PARTLY else overview.ONLY_NOTHING
        found.setdefault(key, []).append(state)
    return {key: overview.of_languages(states) for key, states in found.items()}


def ours_names(rows, expanded, calls):
    """Ours, by the rules for the others where a name has a row beside theirs, else by our own
    table."""
    names = {(row["kind"], row["name"]): row["state"] for row in rows}
    names.pop(DIVIDED, None)
    return {**names, **of_expansion(expanded, 0, calls)}


def of_library(cases, answers):
    """The probes of a tree and of changes, which have an expected answer of their own."""
    by_id = {answer["id"]: answer for answer in answers}
    keys = {"tree": "tree", "edit": "text"}
    return {case["id"]: "same" if by_id[case["id"]].get(keys[case["as"]]) == case["expect"]
            else "other" for case in cases if case["as"] in keys}


def of_probes(cells):
    return {id_: state for id_, (state, _) in cells.items() if id_.startswith("probe/")}


def anchors(text):
    """The addresses of the headings of a page in Markdown."""
    return {overview.anchor(line.lstrip("#").strip()) for line in text.splitlines()
            if re.match(r"#+ ", line)}


def check_ours(entries, docs):
    """Refuses an address of ours that does not lead from the folder `docs` to a file, or to a
    heading of it."""
    for entry in entries:
        path, _, heading = entry["url"].partition("#")
        file = docs / path
        if not path.startswith("../") or not file.is_file() or heading and \
                f"#{heading}" not in anchors(file.read_text(encoding="utf-8")):
            raise Refused(f"{OURS}: nothing is at {entry['url']}")


def made(rows, expanded, parsers, probes, library, answers, cases, docs):
    """The columns in their order: MediaWiki's two parsers, ours, the others by their names.
    `parsers` are those of the tables of expansion, ours first; `library` are the probes of a tree
    and of changes with ours among the `answers`; `cases` are the names of groups of cases."""
    told = said()
    calls = {row["name"] for row in rows if row["kind"] == "call"}
    ours, *others = parsers
    check_ours(told["ours"]["says"], docs)
    return [
        classic(rows, cases, probes, told["classic"]), parsoid(rows, probes, told["parsoid"]),
        {"name": OURS, **told["ours"], "names": ours_names(rows, expanded, calls),
         "probes": {**of_probes(ours["cells"]), **of_library(library, answers)}},
        *sorted(({"name": one["name"], "says": one["says"], "not_aim": one["not_aim"],
                  "names": of_expansion(expanded, place, calls),
                  "probes": of_probes(one["cells"] or {})}
                 for place, one in enumerate(others, 1)), key=lambda one: one["name"].lower())]


def judged(rows, cases):
    """The names of which MediaWiki's answer is known."""
    return ({(row["kind"], row["name"]) for row in rows if row["parsoid"] or row["cases"]}
            | cases) - {DIVIDED}
