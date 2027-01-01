"""The probes of runs.py with mwparserfromhell: see ../README.md."""

import importlib.metadata

import mwparserfromhell
from mwparserfromhell.nodes import Argument, Comment, ExternalLink, Heading, Tag, Template, Wikilink

from protocol import first, serve

LISTS = ("ul", "ol", "dl")
ITEMS = ("li", "dt", "dd")


def call_of(code, name):
    return first(code.filter_templates(matches=lambda one: one.name.matches(name)))


def read(case):
    call = call_of(mwparserfromhell.parse(case["text"]), case["call"])
    return str(call.get(case["name"]).value) if call.has(case["name"]) else None


def changed(case):
    code = mwparserfromhell.parse(case["text"])
    call = call_of(code, case["call"])
    for name, value in case.get("set", {}).items():
        call.add(name, value)
    for name in case.get("remove", []):
        call.remove(name)
    return str(code)


def element(node):
    if isinstance(node, Template):
        return {"kind": "template", "name": str(node.name)}
    if isinstance(node, Argument):
        return {"kind": "parameter", "name": str(node.name)}
    if isinstance(node, Comment):
        return {"kind": "comment"}
    if isinstance(node, Heading):
        return {"kind": "heading", "name": node.level}
    if isinstance(node, Wikilink):
        return {"kind": "link", "name": str(node.title)}
    if isinstance(node, Tag):
        tag = str(node.tag)
        return {"kind": {"b": "bold", "table": "table"}.get(tag, "tag"), "name": tag}
    return None


def tree(case):
    """All nodes in their order, each in the innermost of its ancestors that is an element."""
    code = mwparserfromhell.parse(case["text"])
    top, made = [], {}
    for node in code.filter():
        one = element(node)
        if one is None:
            continue
        made[id(node)] = one = {**one, "children": []}
        around = [made[id(other)] for other in code.get_ancestors(node) if id(other) in made]
        (around[-1]["children"] if around else top).append(one)
    return top


def is_tag(*names):
    return lambda node: str(node.tag) in names


def cells(code):
    return [str(one.contents) for one in code.filter_tags(recursive=False,
                                                          matches=is_tag("td", "th"))]


def tables(case):
    """The cells before the first `|-` stand in the table itself, the others in its rows."""
    code = mwparserfromhell.parse(case["text"])
    return [[cells(table.contents), *(cells(row.contents) for row in table.contents.filter_tags(
                recursive=False, matches=is_tag("tr")))]
            for table in code.filter_tags(matches=is_tag("table"))]


def lists(case):
    """A mark of a list is a tag without contents: the text behind it is none of it."""
    code = mwparserfromhell.parse(case["text"])
    found = []
    for item in code.filter_tags(matches=is_tag(*ITEMS)):
        around = [str(one.tag) for one in code.get_ancestors(item)
                  if isinstance(one, Tag) and str(one.tag) in LISTS]
        tag = str(item.tag)
        kind = tag if tag != "li" else around[-1] if around else \
            {"#": "ol"}.get(item.wiki_markup, "ul")
        own = "".join(str(one) for one in item.contents.nodes
                      if not (isinstance(one, Tag) and str(one.tag) in LISTS)) \
            if item.contents else ""
        found.append([kind, max(1, len(around)), own])
    return found


def weblinks(case):
    code = mwparserfromhell.parse(case["text"])
    return [[str(one.url), None if one.title is None else str(one.title)]
            for one in code.filter_external_links()]


def html_tags(case):
    """A mark of wikitext is a tag too, with `wiki_markup`; `<nowiki>` is one like those of HTML."""
    code = mwparserfromhell.parse(case["text"])
    return [[str(one.tag), {str(each.name).strip(): str(each.value) for each in one.attributes}]
            for one in code.filter_tags()
            if not one.wiki_markup and not one.tag.matches("nowiki")]


def emphasis(case):
    code = mwparserfromhell.parse(case["text"])
    return [["bold" if str(one.tag) == "b" else "italic", str(one.contents)]
            for one in code.filter_tags(matches=is_tag("b", "i"))]


if __name__ == "__main__":
    serve(importlib.metadata.version("mwparserfromhell"), {
        "read": ("value", read), "change": ("text", changed), "stays": ("text", changed),
        "tree": ("tree", tree), "tables": ("tables", tables), "lists": ("lists", lists),
        "weblinks": ("weblinks", weblinks), "tags": ("tags", html_tags),
        "emphasis": ("emphasis", emphasis)})
