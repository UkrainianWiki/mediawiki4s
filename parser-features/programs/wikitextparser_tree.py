"""What a program does with the tree of wikitextparser: the one that it makes itself, and the one that
wikitexthtml gives."""

from protocol import first

KINDS = {"*": "ul", "#": "ol", ";": "dt", ":": "dd"}


def call_of(page, name):
    return first(one for one in page.templates if one.normal_name(capitalize=True) == name)


def read(page, case):
    argument = call_of(page, case["call"]).get_arg(case["name"])
    return None if argument is None else argument.value


def changed(page, case):
    call = call_of(page, case["call"])
    for name, value in case.get("set", {}).items():
        call.set_arg(name, value, preserve_spacing=True)
    for name in case.get("remove", []):
        call.del_arg(name)
    return page.string


def tree(page, _):
    """The parser has a list of each kind, and `span`, where each stands: one stands in another when
    its span does."""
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


def tables(page, _):
    """`tables` has those of wikitext. Of HTML there are tags, and those that stand in them."""
    return [*(table.data(span=False) for table in page.tables),
            *([[cell.contents for cell in row.get_tags() if cell.name in ("td", "th")]
               for row in table.get_tags() if row.name == "tr"] for table in page.get_tags("table"))]


def lists(page, _):
    found = []

    def add(some):
        for one in sorted(some, key=lambda one: one.span):
            for place, (full, item) in enumerate(zip(one.fullitems, one.items)):
                mark = full.lstrip()[0] if full.startswith(":") and one.level == 1 \
                    else full[one.level - 1]
                found.append([KINDS[mark], one.level, item])
                add(one.sublists(place))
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


def weblinks(page, _):
    return [[one.url, one.text] for one in page.external_links]


def tags(page, _):
    """`<nowiki>` is a tag for it like those of HTML."""
    return [[one.name, one.attrs] for one in sorted(page.get_tags(), key=lambda one: one.span)
            if one.name != "nowiki"]


def emphasis(page, _):
    some = [*(("bold", one) for one in page.get_bolds()),
            *(("italic", one) for one in page.get_italics())]
    return [[kind, one.text] for kind, one in
            sorted(some, key=lambda one: (one[1].span[0], -one[1].span[1]))]


# For each row the key of its answer, and what gives it from a tree and the case.
ROWS = {"read": ("value", read), "change": ("text", changed), "stays": ("text", changed),
        "tree": ("tree", tree), "tables": ("tables", tables), "lists": ("lists", lists),
        "weblinks": ("weblinks", weblinks), "tags": ("tags", tags),
        "emphasis": ("emphasis", emphasis)}
