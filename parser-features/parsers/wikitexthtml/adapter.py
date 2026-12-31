"""Answers the cases of parser-features with wikitexthtml, by the protocol of ../README.md."""

import importlib.metadata
import json
import os
import re
import sys
import traceback

from wikitexthtml import Page

TEMPLATES, FILES = 10, 6
# The one file that the wiki of the probes has.
EXAMPLE = "Example.png"
# What the parser tells of a function that it does not have.
NOT_THERE = re.compile(r'Parser function "(.*)" does not exist\.', re.DOTALL)


class Wiki:
    """What a program that uses the parser knows of its wiki: which page a title means."""

    def __init__(self, site):
        query = site["query"]
        self.names = {int(id_): one["name"] for id_, one in query["namespaces"].items()}
        self.ids = {name.lower(): int(id_) for id_, one in query["namespaces"].items()
                    for name in (one["name"], one.get("canonical", "")) if name}
        self.ids.update({one["alias"].lower(): one["id"] for one in query["namespacealiases"]})
        self.address = query["general"]["articlepath"]
        # What the wiki calls its functions, by the names of names.json.
        self.words = {}
        for word in query["magicwords"]:
            for called in (alias.lower().strip("#:") for alias in word["aliases"]):
                # An option of a function may be called as the function is: `timef-time`.
                if called == word["name"] or called not in self.words:
                    self.words[called] = word["name"]

    def title(self, written, namespace=0):
        """The whole title of a page, which stands in `namespace` when its name tells none."""
        text = re.sub(r"[ _]+", " ", written).strip()
        if text.startswith(":"):
            text, namespace = text[1:].strip(), 0
        prefix, colon, rest = text.partition(":")
        if colon and prefix.strip().lower() in self.ids:
            namespace, text = self.ids[prefix.strip().lower()], rest.strip()
        name = self.names.get(namespace, "")
        return (f"{name}:" if name else "") + text[:1].upper() + text[1:]


def page_of(wiki, case):
    """The page of a case, with the methods that the parser leaves to its user."""
    pages = {wiki.title(title): text for title, text in case["pages"].items()}
    files = {wiki.title(EXAMPLE), *(wiki.title(title.partition(":")[2]) for title in case["pages"]
                                    if title.startswith("Media:"))}

    class CasePage(Page):
        def page_load(self, page):
            return case["text"]

        def page_exists(self, page):
            return wiki.title(page) in pages or wiki.title(page) == wiki.title(case["title"])

        def template_exists(self, template):
            return wiki.title(template, TEMPLATES) in pages

        def template_load(self, template):
            return pages[wiki.title(template, TEMPLATES)]

        def file_exists(self, file):
            return wiki.title(file) in files

        def clean_url(self, url):
            return wiki.address.replace("$1", wiki.title(url).replace(" ", "_")) if url else url

        def clean_title(self, title):
            return title

        def file_get_link(self, url):
            return wiki.address.replace("$1", f"{wiki.names[FILES]}:{url}".replace(" ", "_"))

        def file_get_img(self, url, thumb=None):
            return f"/images/{url}"

    return CasePage(case["title"])


def answer(wiki, case):
    page = page_of(wiki, case)
    if case["want"] == "html":
        text = page.render().html
    else:
        # What it has taken out of the way of its later steps stands in marks, which it resolves.
        text = page.resolve_snippets(page.prepare(case["text"]).string)
    missing = [found[1].strip().lower().lstrip("#") for found in map(NOT_THERE.fullmatch, page.errors)
               if found]
    return {case["want"]: text, "lacks": sorted({wiki.words.get(one, one) for one in missing}),
            "told": [one[:300] for one in page.errors[:20]]}


def is_ours(error):
    """Whether this adapter threw, and not the parser: the last code that is of one of the two, or
    of the parser it is built on."""
    files = [frame.filename for frame in traceback.extract_tb(error.__traceback__)]
    own = [file for file in files if file == __file__ or "/wikitexthtml/" in file
           or "/wikitextparser/" in file]
    return own[-1:] == [__file__]


def main():
    # The parser may print; only answers go to where they are read from.
    out = os.fdopen(os.dup(1), "w", encoding="utf-8")
    os.dup2(2, 1)

    def say(**line):
        out.write(json.dumps(line) + "\n")
        out.flush()
    wiki = Wiki(json.loads(sys.stdin.readline())["site"])
    say(ready=importlib.metadata.version("wikitexthtml"))
    for line in sys.stdin:
        case = json.loads(line)
        try:
            say(id=case["id"], **answer(wiki, case))
        except Exception as error:  # noqa: BLE001: any error of the parser is its answer
            traceback.print_exc()
            say(id=case["id"], failed=f"{type(error).__name__}: {error}"[:300],
                **({"by": "adapter"} if is_ours(error) else {}))


if __name__ == "__main__":
    main()
