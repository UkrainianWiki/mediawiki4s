"""Asks WikiExtractor our cases: a line of JSON in, a line of JSON out (see ../README.md)."""

import datetime
import json
import os
import sys
import traceback
from xml.sax.saxutils import escape

from wikiextractor.extract import Extractor, define_template, ignoredTags, ignoreTag
from wikiextractor.WikiExtractor import __version__

VERSION = f"{__version__}-eeaae04"
# Bold and italics, which it writes as tags from their marks and then takes away with all such tags.
WRITTEN = ("b", "i")


def as_in_dump(text):
    """The text of a page as an XML dump has it, which is how the parser gets pages."""
    return escape(text, {'"': "&quot;"})


class Wiki:
    """A wiki as the parser takes it: from the head of a dump the names of its namespaces, and the
    time that a run has."""

    def __init__(self, site):
        query = site["query"]
        spaces = query["namespaces"].values()
        names = {name for one in spaces for name in (one["name"], one.get("canonical")) if name}
        time = datetime.datetime.strptime(site["time"], "%Y%m%d%H%M%S")
        self.settings = {
            "templatePrefix": f"{query['namespaces']['10']['name']}:",
            "knownNamespaces": names, "currentTime": time.replace(tzinfo=datetime.timezone.utc)}
        self.messages = {f"MediaWiki:{name[:1].upper()}{name[1:]}": text
                         for name, text in site.get("messages", {}).items()}
        self.names = names

    def extractor(self, asked, **more):
        templates, redirects = {}, {}
        for title, text in {**self.messages, **asked["pages"]}.items():
            define_template(title, as_in_dump(text).splitlines(keepends=True), templates, redirects)
        return Extractor("0", "", "", asked["title"], [], templates=templates,
                         redirects=redirects, **self.settings, **more)

    def expanded(self, asked):
        one = self.extractor(asked)
        # The variables of a page are set where it cleans a text.
        one.clean_text("")
        return one.expandTemplates(asked["text"])

    def html(self, asked):
        """What its options `--html`, `--namespaces` and `--no-html-safe` lead to: without the last
        some tags of the HTML come out as text. Its class takes more settings than its program:
        it leaves the bold and italics that it writes, and gives no heading as text too."""
        one = self.extractor(asked, HtmlFormatting=True, keepLinks=True, keepSections=False,
                             acceptedNamespaces=self.names, ignored_tag_patterns=[
                                 ignoreTag(tag) for tag in ignoredTags if tag not in WRITTEN])
        return "\n".join(one.clean_text(as_in_dump(asked["text"]), html_safe=False))


def is_ours(error):
    """Whether this adapter threw, and not the parser."""
    return traceback.extract_tb(error.__traceback__)[-1].filename == os.path.abspath(__file__)


def main():
    # A parser may print; only answers go to where they are read from.
    out = os.fdopen(os.dup(1), "w", encoding="utf-8")
    os.dup2(2, 1)

    def say(line):
        out.write(json.dumps(line) + "\n")
        out.flush()
    wiki = Wiki(json.loads(sys.stdin.readline())["site"])
    say({"ready": VERSION})
    for line in sys.stdin:
        asked = json.loads(line)
        answer = {"id": asked["id"]}
        try:
            if asked["want"] == "html":
                answer["html"] = wiki.html(asked)
            else:
                answer["text"] = wiki.expanded(asked)
        except Exception as error:  # noqa: BLE001: any error of the parser is its answer
            traceback.print_exc()
            answer = {"id": asked["id"], "failed": type(error).__name__, "told": [str(error)[:200]]}
            if is_ours(error):
                answer["by"] = "adapter"
        say(answer)


if __name__ == "__main__":
    main()
