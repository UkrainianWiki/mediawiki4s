"""The probes of runs.py with mwlib: see ../README.md. It reads a page twice: first its calls and
parameters, then the page that they were expanded in. It has no wikitext to give back."""

import importlib.metadata

from mwlib.network.siteinfo import get_siteinfo
from mwlib.parser import advtree
from mwlib.parser.expander import find_template, get_template_args, get_templates
from mwlib.parser.nodes import URL, ItemList, Link, NamedURL, Table, TagNode, Text
from mwlib.parser.refine.uparser import parse_string
from mwlib.parser.templ.evaluate import Expander
from mwlib.parser.templ.misc import DictDB
from mwlib.parser.templ.nodes import Template, Variable
from mwlib.parser.templ.parser import parse

from protocol import first, serve

ITEMS = (advtree.Item, advtree.DefinitionTerm, advtree.DefinitionDescription)
# The tags of HTML that are no TagNode but a style, as marks are.
STYLES = (advtree.Small, advtree.Big, advtree.Sub, advtree.Sup, advtree.Cite, advtree.Underline)
LISTS = (ItemList, advtree.DefinitionList, *ITEMS)


# What the first step of a parser tells apart, by ../README.md.
OF_FIRST = {"template", "parameter", "tag", "comment"}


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


def read(case):
    """By the functions with which its own programs read the calls of a page about a picture."""
    name = first(name for name in get_templates(case["text"])
                 if name.strip()[:1].upper() + name.strip()[1:] == case["call"])
    call = find_template(case["text"], name)
    return get_template_args(call, Expander("", wikidb=DictDB())).get(case["name"], None)


def tree_of_calls(case):
    """Its first step, a tree of calls and parameters with texts."""
    def walked(node):
        if isinstance(node, str):
            return []
        name, *others = node if isinstance(node, (Template, Variable)) else (None, *node)
        inside = [found for child in others for found in walked(child)]
        if name is None:
            return inside
        kind = "template" if isinstance(node, Template) else "parameter"
        return [{"kind": kind, "name": name if isinstance(name, str) else "",
                 "children": walked(name) + inside}]
    return walked(parse(case["text"], replace_tags=Expander("", wikidb=DictDB()).replace_tags))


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
    if OF_FIRST.issuperset(case["kinds"]):
        return tree_of_calls(case)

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


def text_of(node):
    """The words that a reader sees. Its own `get_all_display_text` gives of a link both the page and
    the words, and `as_text` nothing for a link without words."""
    if isinstance(node, Text):
        return node.caption
    if isinstance(node, Link) and not node.children:
        return node.target
    return "".join(map(text_of, node.children))


def tables(case):
    return [[[text_of(cell) for cell in row.cells] for row in table.rows]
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
        found.append([kind, level, "".join(text_of(child) for child in node
                                           if not isinstance(child, LISTS))])
    return found


def weblinks(case):
    return [[node.caption, text_of(node) if node.children else None]
            for node in parsed(case).allchildren() if isinstance(node, (URL, NamedURL))]


def tags(case):
    return [[node._tag, {name: str(value) for name, value in node.get_attributes().items()}]
            for node in parsed(case).allchildren() if isinstance(node, (TagNode, *STYLES))]


def emphasis(case):
    return [["bold" if isinstance(node, advtree.Strong) else "italic", text_of(node)]
            for node in parsed(case).allchildren()
            if isinstance(node, (advtree.Strong, advtree.Emphasized))]


if __name__ == "__main__":
    serve(importlib.metadata.version("mwlib"), {
        "read": ("value", read), "tree": ("tree", tree),
        "tables": ("tables", tables), "lists": ("lists", lists),
        "weblinks": ("weblinks", weblinks), "tags": ("tags", tags),
        "emphasis": ("emphasis", emphasis)})
