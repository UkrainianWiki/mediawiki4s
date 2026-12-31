"""What make.py, run.py and expansion.py share: the files' lines, the states, the cells."""

import hashlib
import json
import re

MEDIAWIKI = "mediawiki-1.47.jsonl"
PROBES = "probes-1.47.jsonl"

# With fewer cases nothing is said of a name.
FEWEST_CASES = 3

# The languages of our rules: their cases count for the state of a name.
COUNTED = ("uk", "en")

YES, PARTLY, NO = "yes", "partly", "no"
SAYS_SO, NOT_MEASURED = "no, says so", "not measured"
# An adapter failed, and nothing is known of its parser.
UNKNOWN = "unknown"
# A name whose right answers are all empty, 0, a word like `nil` or the call as it is written, which
# a parser without the name may give too.
ONLY_NOTHING = "only 0 or nothing"


# This repository's parser. The page is made by its authors, and it stands in the tables by its name
# as the others do.
OWN = "mediawiki4s"


# What stands between the version of a parser and the key of a variant in the name of a result:
# the parser with a setting of its own changed (variants.py).
VARIANT = "+"


class Refused(Exception):
    """The files do not fit together."""


def lines(path):
    with open(path, encoding="utf-8") as file:
        return [json.loads(line) for line in file]


# The problems that name what we lack; the others tell of a language, a message, another wiki.
LACKS = ("NoFunction", "NoVariable", "NoTag")


def is_lacked(answer, name):
    """Whether we tell with `answer` that we lack `name` itself."""
    return any(f"{kind}:{name}" in answer.get("problems", []) for kind in LACKS)


def is_left(case):
    """Whether MediaWiki left every call of the case: as it was written, or as a link to a template
    that is not there."""
    calls = case["text"].count("{{")
    given, links = re.subn(r"\[\[:[^\[\]:]+:[^\[\]]*\]\]", "", case["given"]["text"])
    return calls > 0 and links + given.count("{{") == calls and (
        given == "" or (given.startswith("{{") and given in case["text"]))


def makes_pages(about):
    """Whether a parser, by its parser.json, makes a page of a text, expanded or as HTML, and not
    only a tree of it. Only such a one is asked the cases about pages."""
    return about.get("makes", ["text", "html", "tree"]) != ["tree"]


def expands(about):
    """Whether a parser, by its parser.json, gives the text of a page with its templates expanded.
    One that only writes the HTML is asked the probes alone, each for its page."""
    return "text" in about.get("makes", ["text", "html", "tree"])


def gives_words(about):
    """Whether a parser, by its parser.json, gives a page as words without markup, and in no other
    form: neither its expanded text nor its HTML."""
    return "plain" in about.get("makes", [])


def hashed(value):
    """What tells that a value is another now."""
    return hashlib.sha256(json.dumps(value).encode("ascii")).hexdigest()[:8]


def compared(same, cases):
    return YES if same == cases else PARTLY if same else NO


def once(answers):
    """The answers by their ids, each there once."""
    by_id = {}
    for answer in answers:
        if answer["id"] in by_id:
            raise Refused(f"an answer to {answer['id']} is there twice")
        by_id[answer["id"]] = answer
    return by_id


def percent(share):
    """A share in a cell. One that is nearly all or nearly nothing is not rounded to it."""
    if share is None:
        return NOT_MEASURED
    whole = round(100 * share)
    if whole == 100 and share < 1:
        return "over 99 %"
    return "under 1 %" if whole == 0 and share > 0 else f"{whole} %"


def cell(text):
    return str(text).replace("|", "\\|")


def code(name):
    return f"`{cell(name)}`"


def table(heads, rows):
    def line(cells):
        return "| " + " | ".join(cells) + " |"
    return "\n".join([line(heads), line(["---"] * len(heads)), *map(line, rows)])


# MediaWiki's own parsers, by all the names that the tables have for them.
MEASURE = ("Classic", "Parsoid", "MediaWiki, classic")


def marked(name, address=None):
    """A parser's name at the beginning of its row: MediaWiki's own, which are the measure, in
    bold."""
    text = f"**{name}**" if name in MEASURE else broken(name)
    return f"[{text}]({address})" if address else text


def broken(name):
    """A long name that may stand in two lines."""
    return re.sub(r"^wikitext(?=\w)", "wikitext&#8203;", name)


def by_parser(about, parsers, features):
    """A table of a few features for many parsers, with a row for each parser in the order of
    `parsers`. That is for the kinds of tables that have fewer features than parsers; one with many
    names or pages has a row for each of these, by `table`. `about` are the names of what is told of
    a feature itself, as its number of cases, in rows of their own above the parsers. A feature is
    its short name, what is told of it, and a cell for each parser."""
    heads = [name for name, *_ in features]
    told = [[f"*{one}*", *(of[at] for _, of, _ in features)] for at, one in enumerate(about)]
    rows = [[parser, *(cells[at] for *_, cells in features)] for at, parser in enumerate(parsers)]
    return table(["Parser", *heads], [*told, *rows])
