"""Answers the cases of parser-features with mwlib, by the protocol of ../README.md."""

import importlib.metadata
import json
import logging
import os
import re
import sys
import traceback

from mwlib.core import _locale, nshandling
from mwlib.parser.expander import Expander
from mwlib.parser.templ.magic_nodes import registry
from mwlib.parser.templ.magics import MagicResolver

TEMPLATES = 10
# What the parser writes in its log of a word that it knows by name only.
DUMMY = re.compile(r"using dummy resolver for (.*)")


def old_form(query):
    """The wiki's siteinfo as the parser reads it: the first form of the API's JSON, where the name
    of a namespace stands under `*`."""
    return {
        "general": query["general"],
        "namespaces": {id_: {**one, "*": one["name"]} for id_, one in query["namespaces"].items()},
        "namespacealiases": [{"id": one["id"], "*": one["alias"]}
                             for one in query["namespacealiases"]],
        "magicwords": query["magicwords"],
        "interwikimap": query["interwikimap"],
    }


def is_known(word):
    """Whether the parser's own tables have a function or a variable."""
    return any(name in registry or MagicResolver().has_magic(name) for name in (word, f"#{word}"))


class Page:
    def __init__(self, rawtext):
        self.rawtext = rawtext


class Pages:
    """The pages of a case, as the parser asks for them: with the methods of its own `NuWiki`, which
    reads them from files, follows redirects and has a picture's path."""

    def __init__(self, siteinfo, nshandler, names, pages):
        self.siteinfo, self.nshandler, self.names = siteinfo, nshandler, names
        self.pages = {nshandler.get_fqname(title): text for title, text in pages.items()}
        self.lacks = set()

    def get_siteinfo(self):
        return self.siteinfo

    def get_page(self, title):
        text = self.pages.get(title)
        redirect = text and self.nshandler.redirect_matcher(text)
        if redirect and redirect in self.pages:
            text = self.pages[redirect]
        return None if text is None else Page(text)

    def normalize_and_get_page(self, name, defaultns):
        page = self.get_page(self.nshandler.get_fqname(name, defaultns=defaultns))
        if page is None and defaultns == TEMPLATES:
            # It looks for a template when it finds no such function or variable.
            word = self.names.get(name.partition(":")[0].strip().lower().lstrip("#"))
            if word and not is_known(word):
                self.lacks.add(word)
        return page

    def normalize_and_get_image_path(self, name):
        # The files of a case are its pages `Media:…`.
        name = self.nshandler.splitname(name, nshandling.NS_FILE)[1]
        return f"{self.nshandler.get_nsname_by_number(nshandling.NS_MEDIA)}:{name}" in self.pages


class Log(logging.Handler):
    """What the parser writes in its log in a case."""

    def __init__(self):
        super().__init__(logging.WARNING)
        self.told = []

    def emit(self, record):
        self.told.append(record.getMessage())


def names_of(query):
    """The names of names.json by what the wiki calls its functions and variables."""
    names = {}
    for word in query["magicwords"]:
        for called in (alias.lower().strip("#:") for alias in word["aliases"]):
            # An option of a function may be called as the function is: `timef-time`.
            if called == word["name"] or called not in names:
                names[called] = word["name"]
    return names


def answer(siteinfo, nshandler, names, log, case):
    if case["want"] == "html":
        return {"cannot": "html"}
    log.told = []
    pages = Pages(siteinfo, nshandler, names, case["pages"])
    text = Expander(case["text"], pagename=case["title"], wikidb=pages).expandTemplates()
    dummies = {found[1] for found in map(DUMMY.fullmatch, log.told) if found}
    return {"text": text, "lacks": sorted(pages.lacks | dummies),
            "told": [one[:300] for one in log.told[:20]]}


def is_ours(error):
    """Whether this adapter threw, and not the parser: the last code that is of one of the two."""
    files = [frame.filename for frame in traceback.extract_tb(error.__traceback__)]
    own = [file for file in files if file == __file__ or "mwlib" in file]
    return own[-1:] == [__file__]


def main():
    # The parser prints; only answers go to where they are read from.
    out = os.fdopen(os.dup(1), "w", encoding="utf-8")
    os.dup2(2, 1)

    def say(**line):
        out.write(json.dumps(line) + "\n")
        out.flush()
    query = json.loads(sys.stdin.readline())["site"]["query"]
    siteinfo, names, log = old_form(query), names_of(query), Log()
    nshandler = nshandling.NsHandler(siteinfo)
    logging.getLogger().addHandler(log)
    # As its own program `mw-render` does.
    _locale.set_locale_from_lang(query["general"]["lang"])
    say(ready=importlib.metadata.version("mwlib"))
    for line in sys.stdin:
        case = json.loads(line)
        try:
            say(id=case["id"], **answer(siteinfo, nshandler, names, log, case))
        except Exception as error:  # noqa: BLE001: any error of the parser is its answer
            traceback.print_exc()
            say(id=case["id"], failed=f"{type(error).__name__}: {error}"[:300],
                **({"by": "adapter"} if is_ours(error) else {}))


if __name__ == "__main__":
    main()
