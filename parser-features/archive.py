"""The parsers that were looked at and not run, by archive.tsv: the candidates, which wait for a
run, and the archive, each with a reason that anybody can check. make.py writes
docs/parser-archive.md and a line of the first tables from it."""

import collections
import re

from common import Refused, cell, table

DAY = re.compile(r"\d{4}-\d\d-\d\d")
UNKNOWN = "unknown"
# So long without a change of the source and without a release.
YEARS = 3

CANDIDATE, UNMAINTAINED, GONE, USES = "candidate", "unmaintained", "gone", "uses"
BELOW = "below-the-bar"
# What the facts of BELOW tell, one for the bar of each table.
BOTH_BARS = ("For a page: ", "For a change: ")
# The reasons, in the order of the page: a heading and what it means.
REASONS = {
    USES: ("They read wikitext by a parser that is compared",
           "To compare them would be to compare that parser twice."),
    "other-input": ("They do not read wikitext", "The table says what they read."),
    "one-purpose": ("They take a few fields",
                    "Of one kind of page or of one wiki, or a few parts of a page and no more."),
    BELOW: ("They cannot reach the bar of either table",
            "Their source shows it, whatever their age: they put no templates of a MediaWiki wiki "
            "into a page, and they do not change a call of a template and write it back. A run "
            "could show only what else they do, which may be much."),
    UNMAINTAINED: ("No change for three years, and short of the bar",
                   "Neither the source was changed nor a release made for three years, and by the "
                   "documentation, the source or a run something is missing that a table of the "
                   "comparison asks for. Age alone archives nobody."),
    GONE: ("Not to be had",
           "Neither source nor program was found, at the address nor in web archives nor by name."),
    "does-not-start": ("They did not start",
                       "We tried to build and to run them. The table says what was tried."),
}

Entry = collections.namedtuple("Entry", "name url language changed gives reason facts looked")


def is_old(changed, looked):
    year, rest = int(looked[:4]), looked[4:]
    return changed <= f"{year - YEARS}{rest}"


def check(entry, compared):
    """Refuses a line whose reason lacks the facts that it needs. `compared` are the names of the
    parsers that were run, and MediaWiki's two."""
    name = entry.name or "a line"
    if not all(entry):
        raise Refused(f"archive.tsv: {name} needs an address, a language, its last change, what it "
                      "gives, a reason, facts and the day it was looked at")
    if entry.reason != CANDIDATE and entry.reason not in REASONS:
        raise Refused(f"archive.tsv: {name}: {entry.reason} is no reason")
    may_lack_it = entry.reason != UNMAINTAINED and entry.changed == UNKNOWN
    if not DAY.fullmatch(entry.looked) or not (may_lack_it or DAY.fullmatch(entry.changed)):
        raise Refused(f"archive.tsv: {name} needs the day of its last change and that of our look")
    if name in compared:
        raise Refused(f"archive.tsv: {name} was run")
    if entry.reason == UNMAINTAINED and not is_old(entry.changed, entry.looked):
        raise Refused(f"archive.tsv: {name} was changed on {entry.changed}, less than {YEARS} "
                      "years before it was looked at")
    if entry.reason == USES and not any(one in entry.facts for one in compared):
        raise Refused(f"archive.tsv: {name}: no parser that is compared stands in the facts")
    if entry.reason == BELOW and not all(one in entry.facts for one in BOTH_BARS):
        raise Refused(f"archive.tsv: {name}: the facts do not tell of both tables")
    if entry.reason == GONE and "web archive" not in entry.facts:
        raise Refused(f"archive.tsv: {name}: the facts tell of no web archive")


def read(lines, compared):
    entries = []
    for line in lines:
        if len(line) != len(Entry._fields):
            raise Refused(f"archive.tsv: {' '.join(line)} has not {len(Entry._fields)} cells")
        entry = Entry(*line)
        check(entry, compared)
        if any(entry.name == other.name for other in entries):
            raise Refused(f"archive.tsv: {entry.name} is there twice")
        entries.append(entry)
    return entries


def check_all_there(entries, listed, compared):
    """Refuses an entry of the wiki's list, by its name on our pages, that is nowhere."""
    known = {*compared, *(entry.name for entry in entries)}
    for line in listed:
        if line.ours not in known:
            raise Refused(f"wiki-list.tsv: {line.name} of the wiki's list is neither compared nor "
                          "in archive.tsv")


def having(entries, reason):
    return sorted((entry for entry in entries if entry.reason == reason),
                  key=lambda entry: entry.name.lower())


def short(entries):
    """The line of the first tables."""
    waiting = having(entries, CANDIDATE)
    others = f"{len(entries) - len(waiting)} others"
    if not waiting:
        return f"[The archive](parser-archive.md) has {others}, with the reason for each."
    return (f"**Candidates**, not run yet: {', '.join(entry.name for entry in waiting)}. [The "
            f"archive](parser-archive.md) says why these, and why {others} are not compared.")


def shown(entries, facts):
    return table(["Parser", "What it gives", "Written in", "Last change", facts, "Looked at"], [
        [f"[{entry.name}]({entry.url})", cell(entry.gives), cell(entry.language),
         entry.changed if entry.changed == UNKNOWN else entry.changed[:len("2026-12")],
         cell(entry.facts), entry.looked] for entry in entries])


def page(entries, revision):
    """docs/parser-archive.md; `revision` is that of the wiki's list."""
    waiting = having(entries, CANDIDATE)
    parts = [
        "# Parsers of wikitext that are not compared",
        "Written by `parser-features/make.py`: change `parser-features/archive.tsv`, not this page "
        "([how](../parser-features/README.md)).",
        "[The comparison](parser-features.md#at-a-glance) shows the parsers that were run. Here is "
        "everybody else of the wiki's list [Alternative "
        f"parsers](https://www.mediawiki.org/wiki/Alternative_parsers) ({revision}), and some that "
        "it does not have.",
        "\n".join([
            "- We looked at each shortly, by its source or its documentation, and ran none but "
            "JAMWiki, whose line has what came out. This is no judgement of how well a parser does "
            "what it does.",
            "- A licence, few users, or what the authors say of their aims is no reason. "
            "[The bar](parser-features.md#parsers-that-make-a-page) is that of the comparison.",
            "- A parser comes back when its reason no longer holds: each line has the day of our "
            "look."])]
    if waiting:
        parts += ["## Candidates, not run yet",
                  "No reason below holds for them. Their tier follows from a run. Where a run needs "
                  "more than a small program of ours, the table says what.",
                  shown(waiting, "What its source or documentation shows")]
    for reason, (heading, meaning) in REASONS.items():
        some = having(entries, reason)
        if some:
            parts += [f"## {heading}", meaning, shown(some, "Facts")]
    return "\n\n".join(parts) + "\n"
