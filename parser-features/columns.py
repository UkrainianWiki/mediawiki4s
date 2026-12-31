"""The columns of the first tables of docs/parser-features.md: what the tables below them found of
each parser, in the form that overview.py joins into rows. make.py calls this."""

import json
import pathlib
import re

import overview
from common import (
    NO, NOT_MEASURED, ONLY_NOTHING, OWN, PARTLY, SAYS_SO, YES, Refused, gives_words, makes_pages)
from shown import DIFFERS

HERE = pathlib.Path(__file__).resolve().parent
# What the documentation of MediaWiki's two parsers and of mediawiki4s says; that of the others is
# in their parser.json.
SAID = HERE / "parsers" / "said.json"
CLASSIC, PARSOID = "Classic", "Parsoid"


def said():
    """For each parser what it says and what we remark of its rows."""
    return {name: {"remarks": [], **told}
            for name, told in json.loads(SAID.read_text(encoding="utf-8")).items()}


def classic(rows, cases, probes, told):
    """The judge: it has what it was asked for. `rows` are those of the names, `cases` the names of
    groups of cases."""
    names = {(row["kind"], row["name"]): YES for row in rows if row["parsoid"] or row["cases"]}
    return {"name": CLASSIC, **told, "names": {**names, **{key: YES for key in cases}},
            "probes": {one["id"]: "same" for one in probes}}


def parsoid(rows, probes, told):
    """Compared with the classic parser by what a reader sees: other elements for the same text
    count as the same."""
    def state(found):
        if found["state"] != DIFFERS:
            return YES
        return PARTLY if len(found["differs"]) < found["cases"] else NO
    names = {(row["kind"], row["name"]): state(row["parsoid"]) for row in rows if row["parsoid"]}
    cases = {(row["kind"], row["name"]): (found["cases"] - len(found["differs"]), found["cases"])
             for row in rows for found in [row["parsoid"]] if found and found["state"] == DIFFERS}
    return {"name": PARSOID, **told, "by_page": True, "names": names, "cases": cases, "probes": {
        one["id"]: "same" if overview.shows(one["classic"], one["parsoid"], one.get("elements", []))
        else "other" for one in probes}}


def of_expansion(expanded, place, calls):
    """The names of one parser from the rows of the tables of expansion, where it has the `place`.
    `calls` are the names of functions and variables; the other rows are groups of cases."""
    found = {}
    for row in expanded:
        name = row["name"].replace("`", "")
        key = ("call" if row["name"] in calls else "cases", name)
        found.setdefault(key, []).append(row["states"][place]["without_controls"])
    return {key: overview.of_languages(states) for key, states in found.items()}


def counts_of(expanded, place, calls):
    """How many cases of each name are right and how many there are, of all languages
    together. As in its state, a language in which nothing tells does not count, and right answers that are all
    empty beside wrong ones are none."""
    found = {}
    for row in expanded:
        name, state = row["name"].replace("`", ""), row["states"][place]
        if "counted" not in state or state["without_controls"] in (NOT_MEASURED, ONLY_NOTHING):
            continue
        key = ("call" if row["name"] in calls else "cases", name)
        same, cases = found.get(key, (0, 0))
        right = 0 if state["without_controls"] in (NO, SAYS_SO) else state["counted"][0]
        found[key] = same + right, cases + state["counted"][1]
    return found


def not_firm(expanded, place, calls):
    """The names that a parser has, whole or in part, only by answers that are empty or leave a call
    as it is written, in every language."""
    found = {}
    for row in expanded:
        state = row["states"][place]
        key = ("call" if row["name"] in calls else "cases", row["name"].replace("`", ""))
        telling, firm = found.get(key, (0, 0))
        found[key] = telling + state.get("telling", 0), firm + state.get("firm", 0)
    return {key for key, (telling, firm) in found.items() if telling and not firm}


def own_counts(rows, expanded, place, calls):
    """Those of mediawiki4s: a name without a row beside the others' has the count of its own
    table."""
    cases = {(row["kind"], row["name"]): (row["same"], row["cases"]) for row in rows
             if row["cases"] and "same" in row}
    return {**cases, **counts_of(expanded, place, calls)}


def own_names(rows, expanded, place, calls):
    """Those of mediawiki4s, by the rules for all where a name has a row beside the others', else by its
    own table."""
    names = {(row["kind"], row["name"]): row["state"] for row in rows}
    return {**names, **of_expansion(expanded, place, calls)}


def of_probes(cells):
    return {id_: state for id_, (state, _) in cells.items() if id_.startswith("probe/")}


def anchors(text):
    """The addresses of the headings of a page in Markdown."""
    return {overview.anchor(line.lstrip("#").strip()) for line in text.splitlines()
            if re.match(r"#+ ", line)}


def check_own(entries, docs):
    """Refuses an address in this repository that does not lead from the folder `docs` to a file, or
    to a heading of it."""
    for entry in entries:
        path, _, heading = entry["url"].partition("#")
        file = docs / path
        if not path.startswith("../") or not file.is_file() or heading and \
                f"#{heading}" not in anchors(file.read_text(encoding="utf-8")):
            raise Refused(f"{OWN}: nothing is at {entry['url']}")


def by_tests(parsers):
    """The parsers by the mean of their shares of the official tests, the highest first. A suite
    without a share gives nothing, so that nobody gains by it; equal ones stand by their names."""
    return sorted(parsers, key=lambda one: (-overview.mean_of_tests(one), one["name"].lower()))


def about(one):
    """What a parser tells of itself, by its parser.json."""
    shown = ("name", "purpose", "language", "changed", "url", "says")
    return {**{key: one[key] for key in shown if key in one},
            "remarks": one.get("remarks", [])}


def made(rows, expanded, parsers, probes, programs, cases, docs, readers=()):
    """The columns in their order: MediaWiki's two parsers, then the others as `parsers` has them,
    those of the tables of expansion in the order of their states there. `programs` has what became
    of the probes of the programs in a parser by its name; `cases` are the names of groups of cases.
    `readers` are the parsers that give no expanded text: they were asked for trees only, or for the
    pages of the probes."""
    told = said()
    calls = {row["name"] for row in rows if row["kind"] == "call"}
    others = []
    for place, one in enumerate(parsers):
        names, given = of_expansion(expanded, place, calls), of_probes(one["cells"] or {})
        counts = counts_of(expanded, place, calls)
        if one["name"] == OWN:
            check_own(one["says"], docs)
            names = own_names(rows, expanded, place, calls)
            counts = own_counts(rows, expanded, place, calls)
        others.append({**about(one), "names": names, "cases": counts, "probes": given,
                       "not_firm": not_firm(expanded, place, calls),
                       **{key: one[key] for key in ("suites", "parts", "files") if key in one}})
    others += [{**about(one), "names": {},
                "probes": of_probes(one.get("cells") or {}),
                **({"words": one["words"]} if "words" in one else {}),
                **({"by_page": True} if makes_pages(one) else {}),
                **({"by_words": True} if gives_words(one) else {})} for one in readers]
    others = [classic(rows, cases, probes, told["classic"]),
              parsoid(rows, probes, told["parsoid"]), *others]
    for one in others:
        one["probes"] = {**one["probes"], **programs.get(one["name"], {})}
    return others


def judged(rows, cases):
    """The names of which MediaWiki's answer is known."""
    return ({(row["kind"], row["name"]) for row in rows if row["parsoid"] or row["cases"]}
            | cases)
