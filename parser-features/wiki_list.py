#!/usr/bin/env python3
"""The parsers that the wiki names on its page "Alternative parsers", so that no one is forgotten.

wiki_list.py --save      reads the page once from the wiki's API and writes wiki-list.tsv; `ours`, the
                         name of an entry on our pages, is written by hand and kept
wiki_list.py --compare   reads it and tells what is new, gone, renamed or moved since

Run it with python3 -I. It needs no package. The people whom the page names are not saved. Requests
name the project's page as the contact, unless MEDIAWIKI4S_USER_AGENT is set.
"""

import collections
import json
import os
import pathlib
import re
import sys
import urllib.parse
import urllib.request

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))

from common import Refused

HERE = pathlib.Path(__file__).resolve().parent
FILE = HERE / "wiki-list.tsv"
AGENT = "mediawiki4s-parser-features/0.1 (https://github.com/UkrainianWiki/mediawiki4s)"
TITLE = "Alternative parsers"
API = "https://www.mediawiki.org/w/api.php"
TIMEOUT_SECONDS = 60

Entry = collections.namedtuple("Entry", "section name address")
Line = collections.namedtuple("Line", [*Entry._fields, "ours"])

HEADING = re.compile(r"^(==+) *(.*?) *\1 *$")
MARKS = re.compile(r"<!--.*?-->|</?translate>|</?tvar[^>]*>", re.DOTALL)
TEMPLATE = re.compile(r"\{\{[^{}]*\}\}")
EXTERNAL = re.compile(r"\[(https?://[^\s\]]+) ([^\]]*)\]")
INTERNAL = re.compile(r"\[\[(?:[^|\]]*\|)?([^\]]*)\]\]")


def entry_of(section, row):
    """The entry of a row of a table: its first cell, that may be a head or not."""
    cell = re.split(r"\n[|!]|\|\|", row.lstrip("|!"), maxsplit=1)[0]
    link = EXTERNAL.search(cell)
    name = INTERNAL.sub(r"\1", EXTERNAL.sub(r"\2", cell))
    return Entry(section, " ".join(name.split()), link[1] if link else "")


def entries(wikitext):
    """The entries of every table of the page, in its order."""
    found, sections = [], {}
    # A table's own templates have to go first: they have bars and links of their own.
    text = TEMPLATE.sub("", MARKS.sub("", wikitext))
    for part in re.split(r"(?m)^(?===)", text):
        heading, _, rest = part.partition("\n")
        title = HEADING.match(heading.rstrip())
        if title:
            level = len(title[1])
            sections = {own: name for own, name in sections.items() if own < level}
            sections[level] = title[2]
        for table in re.findall(r"^\{\|.*?^\|\}", rest, re.DOTALL | re.MULTILINE):
            rows = [row.strip() for row in re.split(r"(?m)^\|-.*$", table)[1:]]
            found += [entry_of(", ".join(sections.values()), row.removesuffix("|}").strip())
                      for row in rows if row.removesuffix("|}").strip()]
    if not found:
        raise Refused("the page has no entry")
    return found


def with_ours(found, before):
    """The entries as lines, each with the name that it had by hand."""
    ours = {(one.name, one.address): one.ours for one in before}
    return [Line(*one, ours.get((one.name, one.address), "")) for one in found]


def changes(before, found):
    """What is another in `found` than in the lines of `before`, a line of words for each."""
    old = [Entry(*one[:3]) for one in before]
    had, has = {one[1:] for one in old}, {one[1:] for one in found}
    left = [one for one in old if one[1:] not in has]
    told = []
    for one in found:
        if one[1:] in had:
            continue
        renamed = next((was for was in left if was.address and was.address == one.address), None)
        moved = next((was for was in left if was.name == one.name), None)
        if renamed:
            told.append(f"renamed: {renamed.name} is {one.name} ({one.address})")
        elif moved:
            told.append(f"moved: {one.name} is at {one.address}, was at {moved.address}")
        else:
            told.append(f"new: {one.name} ({one.address})")
        if renamed or moved:
            left.remove(renamed or moved)
    return told + [f"gone: {one.name} ({one.address})" for one in left]


def write(path, of, lines):
    """The first line has the revision of the page."""
    heads = [f"# revision {of}", "\t".join(Line._fields)]
    path.write_text("\n".join([*heads, *map("\t".join, lines)]) + "\n", encoding="utf-8")


def read(path):
    return [Line(*line.split("\t")) for line in path.read_text(encoding="utf-8").splitlines()[2:]]


def revision(path):
    return path.read_text(encoding="utf-8").partition("\n")[0].removeprefix("# revision ")


def fetched():
    """The revision of the page with its day, and its text."""
    query = urllib.parse.urlencode({
        "action": "query", "prop": "revisions", "titles": TITLE, "rvslots": "main",
        "rvprop": "ids|timestamp|content", "format": "json", "formatversion": 2, "maxlag": 5})
    request = urllib.request.Request(f"{API}?{query}", headers={
        "User-Agent": os.environ.get("MEDIAWIKI4S_USER_AGENT") or AGENT})
    with urllib.request.urlopen(request, timeout=TIMEOUT_SECONDS) as answer:
        told = json.load(answer)
    if "query" not in told:
        raise Refused(f"the wiki gave no page: {told.get('error', {}).get('code')}")
    [page] = told["query"]["pages"]
    [newest] = page["revisions"]
    return f"{newest['revid']} of {newest['timestamp'][:10]}", newest["slots"]["main"]["content"]


def main(arguments):
    if arguments not in (["--save"], ["--compare"]):
        print(__doc__, file=sys.stderr)
        return 2
    try:
        before = read(FILE) if FILE.exists() else []
        of, text = fetched()
        found = entries(text)
    except (Refused, OSError) as refusal:
        print(f"wiki_list.py: {refusal}", file=sys.stderr)
        return 1
    print(f"revision {of}, {len(found)} entries", *changes(before, found), sep="\n")
    if arguments == ["--save"]:
        write(FILE, of, with_ours(found, before))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
