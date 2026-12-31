"""The probes of runs.py with mwlib: see ../README.md. It expands templates before it makes its
tree, and has no wikitext to give back."""

import importlib.metadata

from mwlib.network.siteinfo import get_siteinfo
from mwlib.parser import advtree
from mwlib.parser.nodes import ItemList, Link, Table
from mwlib.parser.refine.uparser import parse_string

from protocol import serve

ITEMS = (advtree.Item, advtree.DefinitionTerm, advtree.DefinitionDescription)
LISTS = (ItemList, advtree.DefinitionList, *ITEMS)


class Page:
    def __init__(self, rawtext):
        self.rawtext = rawtext


class Pages:
    """The pages of a case, on an English wiki, whose settings the parser brings."""

    def __init__(self, pages):
        self.pages = {title.partition(":")[2]: text for title, text in pages.items()}

    def get_siteinfo(self):
        return get_siteinfo("en")

    def get_url(self, title, revision=None):
        return None

    def normalize_and_get_page(self, title, defaultns=0):
        text = self.pages.get(title.rpartition(":")[2])
        return None if text is None else Page(text)


def parsed(case):
    page = parse_string(title=case["title"], raw=case["text"], wikidb=Pages(case["pages"]))
    advtree.build_advanced_tree(page)
    return page


def element(node):
    if isinstance(node, Link):
        return {"kind": "link", "name": node.full_target or node.target}
    if isinstance(node, advtree.Section):
        return {"kind": "heading", "name": node.level}
    if isinstance(node, advtree.Strong):
        return {"kind": "bold"}
    if isinstance(node, Table):
        return {"kind": "table"}
    if isinstance(node, advtree.Reference):
        return {"kind": "tag", "name": "ref"}
    return None


def tree(case):
    def walked(node):
        one = element(node)
        if one is None:
            return [found for child in node for found in walked(child)]
        if one["kind"] == "heading":
            # The first child of a section is its heading, the others are what follows.
            title, *others = node.children
            return [{**one, "children": walked(title)},
                    *(found for child in others for found in walked(child))]
        return [{**one, "children": [found for child in node for found in walked(child)]}]
    return walked(parsed(case))


def tables(case):
    return [[[cell.get_all_display_text() for cell in row.cells] for row in table.rows]
            for table in parsed(case).find(Table)]


def lists(case):
    found = []
    for node in parsed(case).allchildren():
        if isinstance(node, advtree.DefinitionTerm):
            kind = "dt"
        elif isinstance(node, advtree.DefinitionDescription):
            kind = "dd"
        elif isinstance(node, advtree.Item):
            kind = "ol" if node.parent.numbered else "ul"
        else:
            continue
        level = 1 + sum(isinstance(one, ITEMS) for one in node.get_parents())
        found.append([kind, level, "".join(child.get_all_display_text() for child in node
                                           if not isinstance(child, LISTS))])
    return found


if __name__ == "__main__":
    serve(importlib.metadata.version("mwlib"), {
        "tree": ("tree", tree), "tables": ("tables", tables), "lists": ("lists", lists)})
