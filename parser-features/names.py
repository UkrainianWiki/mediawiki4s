#!/usr/bin/env python3
"""The names of wikitext that Wikimedia's wikis have: tags, functions, variables and switches.

names.py           asks every wiki of wikis.tsv about itself, one at a time, and writes
                   siteinfo/{wiki}.json for each, names.json and the day (asked.txt), all or nothing
names.py --join    makes names.json of siteinfo/ again, without network
names.py --check   says whether names.json is that of siteinfo/, and fails if not

Run it with python3 -I. It needs no package. Requests name the project's page as the contact, unless
MEDIAWIKI4S_USER_AGENT is set.
"""

import csv
import dataclasses
import datetime
import json
import os
import pathlib
import sys
import time
import urllib.parse
import urllib.request

HERE = pathlib.Path(__file__).resolve().parent
AGENT = "mediawiki4s-parser-features/0.1 (https://github.com/UkrainianWiki/mediawiki4s)"
PAUSE_SECONDS = 5
TIMEOUT_SECONDS = 60
WIKISOURCES = "Wikisources"
OTHER = "Other"

# What is kept of a wiki's answer: the names, their words, and what mediawiki4s needs to read a page.
SECTIONS = [
    "general", "namespaces", "namespacealiases", "magicwords", "extensiontags", "functionhooks",
    "variables", "doubleunderscores", "protocols",
]
# The rest of `general` tells of the wiki's servers and changes every day.
GENERAL = [
    "mainpage", "base", "sitename", "generator", "case", "lang", "rtl", "fallback", "variants",
    "linktrail", "linkprefixcharset", "server", "articlepath", "scriptpath", "wikiid", "timezone",
    "misermode", "minuploadchunksize",
]

GROUPS = {
    "Tags": "tag:*",
    "Switches": "switch:*",
    "Conditions and calculation": "if ifeq iferror ifexist ifexpr switch expr",
    "Text": """lc lcfirst uc ucfirst padleft padright urlencode anchorencode titleparts ! = tag
        special speciale formal bidi rel2abs isbn""",
    "Languages": """formatnum plural grammar gender int language dir bcp47 directionmark
        contentlanguage pagelanguage userlanguage numberofwikis commaSeparatedList isin uic""",
    "Dates and times": """time timel timef timefl formatdate calendar currentday currentday2
        currentdayname currentdow currenthour currentmonth currentmonth1 currentmonthabbrev
        currentmonthname currentmonthnamegen currenttime currenttimestamp currentweek currentyear
        localday localday2 localdayname localdow localhour localmonth localmonth1 localmonthabbrev
        localmonthname localmonthnamegen localtime localtimestamp localweek localyear""",
    "Titles and namespaces": """ns nse basepagename basepagenamee fullpagename fullpagenamee
        namespace namespacee namespacenumber pagename pagenamee rootpagename rootpagenamee
        subjectpagename subjectpagenamee subjectspace subjectspacee subpagename subpagenamee
        talkpagename talkpagenamee talkspace talkspacee""",
    "Addresses and links": """localurl localurle fullurl fullurle canonicalurl canonicalurle
        filepath articlepath scriptpath stylepath server servername interlanguagelink interwikilink
        noexternallanglinks""",
    "The page and its revision": """pageid pagesize contentmodel revisionid revisionday revisionday2
        revisionmonth revisionmonth1 revisionsize revisiontimestamp revisionuser revisionyear
        protectionlevel protectionexpiry cascadingsources displaytitle defaultsort categorysort
        shortdesc pendingchangelevel translatablepage translation""",
    "The wiki": """sitename currentversion numberofactiveusers numberofadmins numberofarticles
        numberofedits numberoffiles numberofpages numberofusers numberingroup pagesincategory""",
    "Modules and Wikidata": "invoke property statements wbreponame",
    "Parts of other pages": "lst lsth lstx",
}
KINDS = ["tag", "call", "switch"]


class Refused(Exception):
    """A wiki's answer that cannot be used."""


@dataclasses.dataclass(frozen=True)
class Wiki:
    name: str
    host: str
    project: str
    reason: str
    counted: bool
    kept: bool


def wikis_of(root):
    """The wikis of wikis.tsv, in its order."""
    with open(root / "wikis.tsv", encoding="utf-8", newline="") as file:
        return [
            Wiki(
                row["wiki"], row["host"], row["project"], row["reason"],
                counted=row["counted"] == "yes", kept=row["kept_for_our_tools"] == "yes",
            )
            for row in csv.DictReader(file, delimiter="\t", quoting=csv.QUOTE_NONE)
        ]


def group_of(kind, name):
    for group, listed in GROUPS.items():
        if listed == f"{kind}:*" or kind == "call" and name in listed.split():
            return group
    return OTHER


def joined(answers):
    """A row for each name of the wikis' answers: a function and a variable of one name are one."""
    rows = {}

    def add(wiki, kind, name, form):
        row = rows.setdefault((kind, name), {"as": set(), "wikis": set()})
        row["as"].add(form)
        row["wikis"].add(wiki)

    for wiki, query in answers.items():
        for tag in query["extensiontags"]:
            add(wiki, "tag", tag.removeprefix("<").removesuffix(">").lower(), "tag")
        for name in query["functionhooks"]:
            add(wiki, "call", name, "function")
        for name in query["variables"]:
            add(wiki, "call", name, "variable")
        for name in query["doubleunderscores"]:
            add(wiki, "switch", name, "switch")
    return [
        {
            "kind": kind, "name": name, "as": sorted(row["as"]), "group": group_of(kind, name),
            "wikis": sorted(row["wikis"]),
        }
        for (kind, name), row in sorted(
            rows.items(), key=lambda one: (KINDS.index(one[0][0]), one[0][1])
        )
    ]


def ask(host, params):
    url = f"https://{host}/w/api.php?{urllib.parse.urlencode(params)}"
    agent = os.environ.get("MEDIAWIKI4S_USER_AGENT") or AGENT
    request = urllib.request.Request(url, headers={"User-Agent": agent})
    with urllib.request.urlopen(request, timeout=TIMEOUT_SECONDS) as answer:
        return json.load(answer)


def described(wiki, asking):
    """What `wiki` tells of itself, as it is kept."""
    is_wikisource = wiki.project == WIKISOURCES
    params = {
        "action": "query", "format": "json", "formatversion": "2",
        "meta": "siteinfo|proofreadinfo" if is_wikisource else "siteinfo",
        "siprop": "|".join(SECTIONS),
    }
    if is_wikisource:
        params["piprop"] = "namespaces"
    answer = asking(wiki.host, params)
    query = answer.get("query")
    if "error" in answer or not isinstance(query, dict):
        raise Refused(f"{wiki.name} did not describe itself: {answer.get('error', {}).get('code')}")
    wanted = SECTIONS + (["proofreadnamespaces"] if is_wikisource else [])
    missing = [name for name in wanted if name not in query]
    if missing:
        raise Refused(f"{wiki.name} did not tell its {', '.join(missing)}")
    if query["general"].get("wikiid") != wiki.name:
        raise Refused(f"{wiki.host} is not {wiki.name}")
    kept = {name: query[name] for name in wanted}
    kept["general"] = {key: kept["general"][key] for key in GENERAL if key in kept["general"]}
    return kept


def lines(value):
    """JSON with one entry a line, so that a change of a wiki shows as a few lines."""
    def entries(section):
        if isinstance(section, dict):
            pairs = [f"{dumped(key)}: {dumped(one)}" for key, one in section.items()]
            return "{\n" + ",\n".join(pairs) + "\n}"
        return "[\n" + ",\n".join(dumped(one) for one in section) + "\n]"

    def dumped(one):
        return json.dumps(one, ensure_ascii=False)

    [(name, held)] = value.items()
    if isinstance(held, dict):
        inner = ",\n".join(f"{dumped(key)}: {entries(one)}" for key, one in held.items())
        return f'{{"{name}": {{\n{inner}\n}}}}\n'
    return f'{{"{name}": {entries(held)}}}\n'


def update(root, wikis, asking=ask, pause=lambda: time.sleep(PAUSE_SECONDS), today=None):
    """Asks the wikis and writes what they told, when all have answered."""
    day = today or datetime.datetime.now(datetime.timezone.utc).date().isoformat()
    answers = {}
    for wiki in wikis:
        if answers:
            pause()
        answers[wiki.name] = described(wiki, asking)
    folder = root / "siteinfo"
    folder.mkdir(exist_ok=True)
    for name, query in answers.items():
        (folder / f"{name}.json").write_text(lines({"query": query}), encoding="utf-8")
    (root / "names.json").write_text(lines({"names": joined(answers)}), encoding="utf-8")
    (root / "asked.txt").write_text(f"{day}\n", encoding="utf-8")


def kept_answers(root, wikis):
    return {
        wiki.name: json.loads(
            (root / "siteinfo" / f"{wiki.name}.json").read_text(encoding="utf-8")
        )["query"]
        for wiki in wikis
    }


def is_current(root, wikis):
    made = lines({"names": joined(kept_answers(root, wikis))})
    return (root / "names.json").read_text(encoding="utf-8") == made


def main(args):
    wikis = wikis_of(HERE)
    if args == ["--check"]:
        if not is_current(HERE, wikis):
            sys.exit("names.json is not that of siteinfo/: run names.py --join")
        return
    if args == ["--join"]:
        text = lines({"names": joined(kept_answers(HERE, wikis))})
        (HERE / "names.json").write_text(text, encoding="utf-8")
    elif args:
        sys.exit(__doc__)
    else:
        try:
            update(HERE, wikis)
        except (Refused, OSError) as failure:
            sys.exit(f"names.py: {failure}")
    rows = json.loads((HERE / "names.json").read_text(encoding="utf-8"))["names"]
    print(f"{len(rows)} names of {len(wikis)} wikis")
    others = [f"{row['kind']} {row['name']}" for row in rows if row["group"] == OTHER]
    if others:
        print(f"without a group: {', '.join(others)}")


if __name__ == "__main__":
    main(sys.argv[1:])
