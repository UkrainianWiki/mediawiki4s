"""The probes of runs.py with wikitexthtml: see ../README.md. The first half of its way to HTML,
`prepare`, gives the page as a tree of wikitextparser. A call whose template the wiki does not have
stays in it, so a program that looks for calls tells it of no templates."""

import importlib.metadata

from wikitexthtml import Page

from protocol import serve
from wikitextparser_tree import ROWS

EXPANDED = ("tables", "lists", "weblinks", "tags", "emphasis")
# In what is asked for as text, `prepare` leaves marks for `<nowiki>` and `<pre>`, which the page
# resolves: in a cell, an item, a label and a bold or italic text to the words that a reader sees.
WORDS = {"tables": lambda page, found: [[[page.resolve_snippets_as_text(cell) for cell in row]
                                         for row in table] for table in found],
         "lists": lambda page, found: [[kind, level, page.resolve_snippets_as_text(text)]
                                       for kind, level, text in found],
         "weblinks": lambda page, found: [[url, text and page.resolve_snippets_as_text(text)]
                                          for url, text in found],
         "emphasis": lambda page, found: [[kind, page.resolve_snippets_as_text(text)]
                                          for kind, text in found]}


def resolved(page, row, answer):
    if row in WORDS:
        return WORDS[row](page, answer)
    return page.resolve_snippets(answer) if isinstance(answer, str) else answer


def page_of(case):
    pages = {title.partition(":")[2]: text for title, text in case["pages"].items()} \
        if case["row"] in EXPANDED else {}

    def found(name):
        name = name.strip()
        return name[:1].upper() + name[1:]

    class CasePage(Page):
        def template_exists(self, template):
            return found(template) in pages

        def template_load(self, template):
            return pages[found(template)]

        def page_exists(self, page):
            return False
    return CasePage(case["title"])


def answered(row, key, answer):
    """The answer of a row by the tree that a page prepares, with its marks resolved."""
    def of(case):
        page = page_of(case)
        return resolved(page, row, answer(page.prepare(case["text"]), case))
    return key, of


if __name__ == "__main__":
    serve(importlib.metadata.version("wikitexthtml"),
          {row: answered(row, key, answer) for row, (key, answer) in ROWS.items()})
