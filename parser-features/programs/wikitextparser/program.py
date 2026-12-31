"""The probes of runs.py with wikitextparser: see ../README.md."""

import importlib.metadata

import wikitextparser

from protocol import first, serve

KINDS = {"*": "ul", "#": "ol", ";": "dt", ":": "dd"}


def call_of(page, name):
    return first(one for one in page.templates if one.normal_name(capitalize=True) == name)


def read(case):
    argument = call_of(wikitextparser.parse(case["text"]), case["call"]).get_arg(case["name"])
    return None if argument is None else argument.value


def changed(case):
    page = wikitextparser.parse(case["text"])
    call = call_of(page, case["call"])
    for name, value in case.get("set", {}).items():
        call.set_arg(name, value, preserve_spacing=True)
    for name in case.get("remove", []):
        call.del_arg(name)
    return page.string


def tree(case):
    """The parser has a list of each kind, and `span`, where each stands: one stands in another when
    its span does."""
    page = wikitextparser.parse(case["text"])
    some = [
        *(("template", one.name, one) for one in page.templates),
        *(("parameter", one.name, one) for one in page.parameters),
        *(("comment", None, one) for one in page.comments),
        *(("tag", one.name, one) for one in page.get_tags()),
        *(("link", one.target, one) for one in page.wikilinks),
        *(("bold", None, one) for one in page.get_bolds()),
        *(("table", None, one) for one in page.tables),
        *(("heading", one.level, one) for one in page.get_sections(include_subsections=False)
          if one.level)]
    top, open_ = [], []
    for kind, name, one in sorted(some, key=lambda one: (one[2].span[0], -one[2].span[1])):
        start, end = one.span
        if kind == "heading":
            # A section is its heading with what follows; its title ends the heading.
            end = start + one.string.index("\n") if "\n" in one.string else end
        while open_ and open_[-1][0] <= start:
            open_.pop()
        made = {"kind": kind, "name": name, "children": []}
        (open_[-1][1] if open_ else top).append(made)
        open_.append((end, made["children"]))
    return top


def tables(case):
    """`tables` has those of wikitext. Of HTML there are tags, and those that stand in them."""
    page = wikitextparser.parse(case["text"])
    return [*(table.data(span=False) for table in page.tables),
            *([[cell.contents for cell in row.get_tags() if cell.name in ("td", "th")]
               for row in table.get_tags() if row.name == "tr"] for table in page.get_tags("table"))]


def lists(case):
    found = []

    def add(some):
        for one in sorted(some, key=lambda one: one.span):
            for place, (full, item) in enumerate(zip(one.fullitems, one.items)):
                mark = full.lstrip()[0] if full.startswith(":") and one.level == 1 \
                    else full[one.level - 1]
                found.append([KINDS[mark], one.level, item])
                add(one.sublists(place))
    page = wikitextparser.parse(case["text"])
    # The lists of a page leave out those that stand in a call.
    add([*page.get_lists(), *(one for call in page.templates for one in call.get_lists())])
    # Of HTML there are tags, and those that stand in them.
    around = [one for name in ("ul", "ol") for one in page.get_tags(name)]
    for item in sorted(page.get_tags("li"), key=lambda one: one.span):
        lists_ = [one for one in around if one.span[0] < item.span[0] < one.span[1]]
        own = item.contents
        for inner in around:
            if item.span[0] < inner.span[0] < item.span[1]:
                own = own.replace(inner.string, "")
        found.append([max(lists_, key=lambda one: one.span[0]).name, len(lists_), own])
    return found


if __name__ == "__main__":
    serve(importlib.metadata.version("wikitextparser"), {
        "read": ("value", read), "change": ("text", changed), "stays": ("text", changed),
        "tree": ("tree", tree), "tables": ("tables", tables), "lists": ("lists", lists)})
