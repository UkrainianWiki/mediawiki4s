"""The probes of runs.py with wikitextprocessor: see ../README.md."""

from wikitextprocessor import NodeKind, WikiNode, Wtp

from protocol import NotFound, serve

KINDS = {"*": "ul", "#": "ol", ";": "dt", ":": "dd"}
LEVELS = {NodeKind.LEVEL1: 1, NodeKind.LEVEL2: 2, NodeKind.LEVEL3: 3, NodeKind.LEVEL4: 4,
          NodeKind.LEVEL5: 5, NodeKind.LEVEL6: 6}
CELLS = NodeKind.TABLE_CELL | NodeKind.TABLE_HEADER_CELL
TEMPLATES = 10
wtp = Wtp()


def parsed(case, **how):
    wtp.start_page(case["title"])
    return wtp.parse(case["text"], **how)


def expanded(case):
    """The page with its templates put in, on a wiki that has the pages of this case only."""
    global wtp
    wtp.close_db_conn()
    wtp = Wtp()
    for title, text in case["pages"].items():
        wtp.add_page(f"Template:{title.partition(':')[2]}", TEMPLATES, body=text)
    wtp.db_conn.commit()
    return parsed(case, expand_all=True)


def call_of(root, name):
    for call in root.find_child_recursively(NodeKind.TEMPLATE):
        if call.template_name[:1].upper() + call.template_name[1:] == name:
            return call
    raise NotFound("the parser found no such call")


def split(argument):
    """The name of an argument as it is written, None for one without, and its value. The `=` is one
    of its texts: that of a call in it is in a node."""
    for place, part in enumerate(argument):
        if isinstance(part, str) and "=" in part:
            before, _, behind = part.partition("=")
            return wtp.node_to_wikitext([*argument[:place], before]), \
                wtp.node_to_wikitext([behind, *argument[place + 1:]])
    return None, wtp.node_to_wikitext(argument)


def place_of(call, name):
    """Where the last argument of a name stands, None for nowhere."""
    count, found = 0, None
    for place, argument in enumerate(call.largs[1:], 1):
        own, _ = split(argument)
        count += own is None
        if (str(count) if own is None else own.strip()) == name:
            found = place
    return found


def read(case):
    """By the arguments of a call in the tree: `template_parameters` leaves out an empty value and
    has the first of two with one name, and `template_fn` gets values with their calls expanded."""
    call = call_of(parsed(case), case["call"])
    place = place_of(call, case["name"])
    return None if place is None else split(call.largs[place])[1]


def changed(case):
    """The arguments of a call are lists that a program may change; there is no method for it. The
    blanks around a value are in them, so they are kept."""
    nodes = {name: parsed({**case, "text": value}).children
             for name, value in case.get("set", {}).items()}
    root = parsed(case)
    call = call_of(root, case["call"])
    for name, value in case.get("set", {}).items():
        place = place_of(call, name)
        if place is None:
            call.largs.append([f"{name}=", *nodes[name]])
        else:
            own, was = split(call.largs[place])
            before = was[:len(was) - len(was.lstrip())]
            behind = was[len(was.rstrip()):] if was.strip() else ""
            call.largs[place] = ["" if own is None else f"{own}=", before, *nodes[name], behind]
    for name in case.get("remove", []):
        place = place_of(call, name)
        if place is not None:
            del call.largs[place]
    return wtp.node_to_wikitext(root)


def element(node):
    if node.kind == NodeKind.TEMPLATE:
        return {"kind": "template", "name": node.template_name}
    if node.kind == NodeKind.TEMPLATE_ARG:
        return {"kind": "parameter", "name": wtp.node_to_wikitext(node.largs[0])}
    if node.kind == NodeKind.LINK:
        return {"kind": "link", "name": wtp.node_to_wikitext(node.largs[0])}
    if node.kind == NodeKind.HTML:
        return {"kind": "tag", "name": node.tag}
    if node.kind in LEVELS:
        return {"kind": "heading", "name": LEVELS[node.kind]}
    if node.kind == NodeKind.BOLD:
        return {"kind": "bold"}
    if node.kind == NodeKind.TABLE:
        return {"kind": "table"}
    return None


def tree(case):
    def walked(some):
        found = []
        for node in some:
            if isinstance(node, (list, tuple)):
                found += walked(node)
            elif isinstance(node, WikiNode):
                one, behind = element(node), walked(node.children)
                inside = walked(node.largs or [])
                if one is None:
                    found += inside + behind
                elif one["kind"] == "heading":
                    # What a section holds stands behind its heading, not in it.
                    found += [{**one, "children": inside}, *behind]
                else:
                    found.append({**one, "children": inside + behind})
        return found
    return walked([parsed(case)])


def tables(case):
    """Those of wikitext, and those written in HTML, which are other nodes of the same tree."""
    root = expanded(case)

    def text(cell):
        return wtp.node_to_wikitext(
            list(cell.invert_find_child(NodeKind.TABLE, include_empty_str=True)))
    return [
        *([[text(cell) for cell in row.find_child(CELLS)]
           for row in table.find_child(NodeKind.TABLE_ROW)]
          for table in root.find_child_recursively(NodeKind.TABLE)),
        *([[text(cell) for cell in row.find_child(NodeKind.HTML) if cell.tag in ("td", "th")]
           for row in table.find_html_recursively("tr")]
          for table in root.find_html_recursively("table"))]


def lists(case):
    found = []

    def add(item):
        marks = item.sarg
        own = list(item.invert_find_child(NodeKind.LIST, include_empty_str=True))
        found.append([KINDS[marks[-1]], len(marks), wtp.node_to_wikitext(own)])
        if item.definition:
            found.append(["dd", len(marks), wtp.node_to_wikitext(item.definition)])

    def of_html(node, level):
        for one in node.find_child(NodeKind.HTML):
            if one.tag not in ("ul", "ol"):
                of_html(one, level)
                continue
            for item in one.find_html("li"):
                own = [child for child in item.children
                       if not (isinstance(child, WikiNode) and child.kind == NodeKind.HTML
                               and child.tag in ("ul", "ol"))]
                found.append([one.tag, level, wtp.node_to_wikitext(own)])
                of_html(item, level + 1)
    root = expanded(case)
    for item in root.find_child_recursively(NodeKind.LIST_ITEM):
        add(item)
    of_html(root, 1)
    return found


def written(nodes):
    return wtp.node_to_wikitext(nodes)


def weblinks(case):
    return [[written(one.largs[0]), written(one.largs[1]) if len(one.largs) > 1 else None]
            for one in expanded(case).find_child_recursively(NodeKind.URL)]


def tags(case):
    return [[one.tag, one.attrs] for one in expanded(case).find_child_recursively(NodeKind.HTML)]


def emphasis(case):
    return [["bold" if one.kind == NodeKind.BOLD else "italic", written(one.children)]
            for one in expanded(case).find_child_recursively(NodeKind.BOLD | NodeKind.ITALIC)]


if __name__ == "__main__":
    serve("76598f8", {
        "read": ("value", read), "change": ("text", changed), "stays": ("text", changed),
        "tree": ("tree", tree), "tables": ("tables", tables), "lists": ("lists", lists),
        "weblinks": ("weblinks", weblinks), "tags": ("tags", tags),
        "emphasis": ("emphasis", emphasis)})
