"""Answers the cases about trees with mwparserfromhell, by the protocol of ../README.md."""

import json
import sys
import traceback

import mwparserfromhell
from mwparserfromhell.nodes import (
    Argument, Comment, ExternalLink, Heading, Tag, Template, Wikilink)

# Tags of the preprocessor, which the parser has as any other tag.
KINDS = ("includeonly", "noinclude", "onlyinclude")
# It has one kind of links for these too.
LACKS = ["category", "file", "language"]


class Reader:
    """Reads the elements of a page. The parser tells no places: they are counted from the texts of
    its nodes, which stand one after another."""

    def __init__(self, text):
        self.text = text
        self.found = []

    def read(self, code, start):
        for node in code.nodes:
            end = start + len(str(node))
            if self.text[start:end] != str(node):
                raise ValueError(f"a node is not where it was counted to be: {start}")
            self.node(node, start, end)
            start = end

    def add(self, kind, start, end, **fields):
        self.found.append({"kind": kind, "at": [start, end], **fields})

    def node(self, node, start, end):
        if isinstance(node, Template):
            self.add("template", start, end, name=str(node.name), args=[
                {"name": str(one.name).strip(), "value": str(one.value), "place": not one.showkey}
                for one in node.params])
            at = start + 2
            self.read(node.name, at)
            at += len(str(node.name))
            for one in node.params:
                at += 1
                if one.showkey:
                    self.read(one.name, at)
                    at += len(str(one.name)) + 1
                self.read(one.value, at)
                at += len(str(one.value))
        elif isinstance(node, Argument):
            self.add("parameter", start, end, name=str(node.name),
                     default=None if node.default is None else str(node.default))
            self.read(node.name, start + 3)
            if node.default is not None:
                self.read(node.default, start + 4 + len(str(node.name)))
        elif isinstance(node, Comment):
            self.add("comment", start, end)
        elif isinstance(node, Heading):
            self.add("heading", start, end, level=node.level, title=str(node.title))
            self.read(node.title, start + node.level)
        elif isinstance(node, Wikilink):
            self.add("link", start, end, target=str(node.title))
            self.read(node.title, start + 2)
            if node.text is not None:
                self.read(node.text, start + 3 + len(str(node.title)))
        elif isinstance(node, ExternalLink):
            self.read(node.url, start + node.brackets)
            if node.title is not None:
                self.read(node.title, end - node.brackets - len(str(node.title)))
        elif isinstance(node, Tag):
            self.tag(node, start, end)

    def tag(self, node, start, end):
        name = str(node.tag).strip().lower()
        content = None if node.self_closing else str(node.contents)
        if name in KINDS:
            self.add(name, start, end)
        elif not node.wiki_markup:
            self.add("tag", start, end, name=name, content=content)
        if content:
            closed = node.closing_wiki_markup if node.wiki_markup else f"</{node.closing_tag}>"
            self.read(node.contents, end - len(closed or "") - len(content))


def main():
    json.loads(sys.stdin.readline())
    print(json.dumps({"ready": mwparserfromhell.__version__}), flush=True)
    for line in sys.stdin:
        case = json.loads(line)
        answer = {"id": case["id"]}
        try:
            if case["want"] == "tree":
                code = mwparserfromhell.parse(case["text"])
                try:
                    reader = Reader(case["text"])
                    reader.read(code, 0)
                    answer.update(tree=reader.found, back=str(code) == case["text"], lacks=LACKS)
                except Exception as error:  # noqa: BLE001: what throws here is of this adapter
                    answer.update(failed=repr(error)[:300], by="adapter")
            else:
                answer["failed" if case["want"] == "text" else "cannot"] = case["want"]
        except Exception as error:  # noqa: BLE001: any error of the parser is its answer
            traceback.print_exc()
            answer["failed"] = repr(error)[:300]
        print(json.dumps(answer), flush=True)


if __name__ == "__main__":
    main()
