"""Answers the cases about trees with wikitextparser, by the protocol of ../README.md."""

import importlib.metadata
import json
import sys
import traceback

import wikitextparser

# Tags of the preprocessor, which the parser has as any other tag.
KINDS = ("includeonly", "noinclude", "onlyinclude")
# It has one kind of links for these too.
LACKS = ["category", "file", "language"]
# Tags whose content is wikitext, and those that a page as it is viewed has as if they were not there.
HOLDING = ("abschnitt", "indicator", "poem", "ref", "references", "section",
           "noinclude", "onlyinclude")


def element(kind, node, **fields):
    return {"kind": kind, "at": list(node.span), **fields}


def tag(node):
    """A tag; None for the content of one that closes itself, which the parser gives as empty."""
    name = node.name.strip().lower()
    if name in KINDS:
        return element(name, node)
    closes_itself = not node.contents and node.string.rstrip("> \t\n").endswith("/")
    return element("tag", node, name=name, content=None if closes_itself else node.contents)


def headings(page):
    """Sections are the one kind that the parser looks for in the text itself alone, so what may hold
    some is asked too: arguments, defaults, captions, and tags that hold wikitext."""
    parts = [page, *(arg for one in page.templates for arg in one.arguments), *page.parameters,
             *page.wikilinks, *(one.parsed_contents for one in page.get_tags()
                                if one.name.strip().lower() in HOLDING)]
    found = {one.span[0]: element("heading", one, level=one.level, title=one.title)
             for part in parts for one in part.get_sections(include_subsections=False)
             if one.level}
    return found.values()


def tree(page):
    """The parser has a list of each kind, with what stands in another element too but for
    sections."""
    return [
        *(element("template", one, name=one.name, args=[
            {"name": arg.name.strip(), "value": arg.value, "place": arg.positional}
            for arg in one.arguments]) for one in page.templates),
        *(element("parameter", one, name=one.name, default=one.default)
          for one in page.parameters),
        *(element("comment", one) for one in page.comments),
        *headings(page),
        *(element("link", one, target=one.target) for one in page.wikilinks),
        *map(tag, page.get_tags())]


def is_ours(error):
    """Whether this adapter threw, and not the parser."""
    return traceback.extract_tb(error.__traceback__)[-1].filename == __file__


def main():
    json.loads(sys.stdin.readline())
    print(json.dumps({"ready": importlib.metadata.version("wikitextparser")}), flush=True)
    for line in sys.stdin:
        case = json.loads(line)
        answer = {"id": case["id"]}
        try:
            if case["want"] == "tree":
                page = wikitextparser.parse(case["text"])
                answer.update(tree=tree(page), back=page.string == case["text"], lacks=LACKS)
            else:
                answer["failed" if case["want"] == "text" else "cannot"] = case["want"]
        except Exception as error:  # noqa: BLE001: any error of the parser is its answer
            traceback.print_exc()
            answer["failed"] = repr(error)[:300]
            if is_ours(error):
                answer["by"] = "adapter"
        print(json.dumps(answer), flush=True)


if __name__ == "__main__":
    main()
