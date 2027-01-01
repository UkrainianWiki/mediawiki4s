#!/usr/bin/env python3
"""The probes of what a program does with a parser's tree: the tree itself, the cells of tables, the
items of lists, links to the web, tags of HTML, bold and italic texts, reading and changing a
template call. Their judging, the same for every parser;
run.py asks the parsers, make.py and overview.py have the page.

runs.py judge     asks MediaWiki for its answers to cases/runs.jsonl and writes
                  answers/runs-1.47.jsonl (it needs Docker)

Run it with python3 -I.
"""

import collections
import html
import html.parser
import json
import os
import pathlib
import re
import subprocess
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import trees  # noqa: E402
from common import OWN, Refused, hashed, lines, once  # noqa: E402

HERE = pathlib.Path(__file__).resolve().parent
ASKED = HERE / "cases" / "runs.jsonl"
ANSWERED = HERE / "answers" / "runs-1.47.jsonl"
OURS = HERE / "answers" / "ours-runs.jsonl"
PROGRAMS = HERE / "programs"

# What an answer has, by the row of the probe.
KEYS = {"tree": "tree", "tables": "tables", "lists": "lists", "read": "value", "change": "text",
        "stays": "text", "weblinks": "weblinks", "tags": "tags", "emphasis": "emphasis"}
# What a program is told of a probe.
TOLD = ("id", "row", "title", "text", "pages", "kinds", "call", "name", "set", "remove",
        "labels")
# The kinds of elements of which a probe asks no name.
NAMELESS = {"comment", "bold", "table"}
# What a row asks for, in the words of the page.
WANTED = {"tree": "a tree", "read": "a value", "change": "a change of a call",
          "stays": "all but the change as it was", "tables": "the cells of tables",
          "lists": "the items of lists", "weblinks": "the links to the web",
          "tags": "the tags of HTML", "emphasis": "the bold and italic texts"}
# The program failed and not the parser, of which nothing is known then.
PROGRAM = "program"

COMMENT = re.compile(r"<!--.*?-->", re.DOTALL)
# What the preprocessor's tree tells of the kinds of a probe; its HTML tells of the others.
OF_TREE = {"template", "parameter", "tag", "comment", "heading"}


def cases():
    return lines(ASKED)


def question(case):
    return {key: case[key] for key in TOLD if key in case}


# What the answers are compared by.

def words(text):
    return " ".join(html.unescape(text).split())


def name_of(kind, name):
    """The name of an element as it is compared: without comments, `_` and the blanks around it, a
    template's with any first letter."""
    if kind in NAMELESS:
        return None
    name = words(COMMENT.sub("", str(name)).replace("_", " "))
    if kind == "template":
        return name[:1].lower() + name[1:]
    return name.lower() if kind == "tag" else name


def flat(tree, kinds):
    """The elements of these kinds in the order of the text, each with the place of the innermost
    one that it stands in."""
    found = []

    def walk(some, parent):
        for one in some:
            inside = parent
            if one["kind"] in kinds:
                found.append((one["kind"], name_of(one["kind"], one.get("name")), parent))
                inside = len(found) - 1
            walk(one.get("children", []), inside)
    walk(tree, None)
    return found


def of_kinds(expect, kinds):
    """The elements of `expect` that are of these kinds, their places told anew."""
    kept, found = {}, []
    for place, (kind, name, parent) in enumerate(expect):
        while parent is not None and parent not in kept:
            parent = expect[parent][2]
        if kind in kinds:
            kept[place] = len(found)
            found.append((kind, name_of(kind, name), None if parent is None else kept[parent]))
    return found


def is_same_cell(given, wanted, sources):
    """Whether a cell or an item has the words that a reader sees, or is written as the page has
    it."""
    given = words(given)
    return given == words(wanted) or given in map(words, sources.get(wanted, []))


def same_links(given, case):
    """Whether these are the same links to the web, by their addresses, and by their labels where
    the page asks for them."""
    sources = case.get("sources", {})
    return len(given) == len(case["expect"]) and all(
        is_same_cell(address, wanted, sources)
        and (not case.get("labels") or is_same_cell(label or "", of or "", sources))
        for (address, label), (wanted, of) in zip(given, case["expect"]))


def tag_of(name, attributes):
    return name.lower(), {key.lower(): words(value) for key, value in attributes.items()}


def same_texts(given, expect, sources):
    """Whether these are the same bold and italic texts. Of one that is both, either may come
    first: a tree has one in the other, and which is outside means nothing."""
    given = [list(one) for one in given]
    for at, (one, other) in enumerate(zip(expect, expect[1:])):
        if one[1] == other[1] and [pair[0] for pair in given[at:at + 2]] == [other[0], one[0]]:
            given[at:at + 2] = given[at + 1], given[at]
    return [kind for kind, _ in given] == [kind for kind, _ in expect] and all(
        is_same_cell(text, wanted, sources) for (_, text), (_, wanted) in zip(given, expect))


BRACES = re.compile(r"\{\{|\}\}")
# In what a `|` and a `=` are no marks of the call that it stands in.
WHOLE = re.compile(r"<!--.*?-->|<nowiki>.*?</nowiki>|\[\[[^\[\]]*\]\]", re.DOTALL)
BLANKS = re.compile(r"\s+")


def outermost(text):
    """Where the calls stand that are closed and are in no other."""
    calls, open_ = [], []
    for mark in BRACES.finditer(text):
        if mark[0] == "{{":
            open_.append(mark.start())
        elif open_:
            start = open_.pop()
            calls = [one for one in calls if one[0] < start] + [(start, mark.end())]
    return calls


def with_calls(text, beside):
    """A text with its calls trimmed, and what stands outside of them as `beside` makes it."""
    found, at = [], 0
    for start, end in outermost(text):
        found += [beside(text[at:start]), trimmed(text[start:end])]
        at = end
    return "".join([*found, beside(text[at:])])


def trimmed(call):
    """A call without the blanks around its name and around the names and values of its arguments.
    Those within a value are the value's."""
    inside = call[2:-2]
    hidden = inside
    for start, end in [*outermost(inside), *(one.span() for one in WHOLE.finditer(inside))]:
        hidden = hidden[:start] + "x" * (end - start) + hidden[end:]
    parts, at = [], 0
    for part in hidden.split("|"):
        written = inside[at:at + len(part)]
        # What the call is called has no name of its own.
        value = part.find("=") + 1 if parts else 0
        name, equals = (written[:value - 1].strip(), "=") if value else ("", "")
        parts.append(name + equals + with_calls(written[value:].strip(), str))
        at += len(part) + 1
    return "{{" + "|".join(parts) + "}}"


def squeezed(text):
    """A text as a change is judged: with its calls trimmed. Outside of a call some blanks are as
    good as others: "stays" is what measures them."""
    return with_calls(text, lambda other: BLANKS.sub(" ", other).strip())


def is_right(case, given):
    row, expect, sources = case["row"], case["expect"], case.get("sources", {})
    if row == "tree":
        return flat(given, set(case["kinds"])) == of_kinds(expect, set(case["kinds"]))
    if row == "tables":
        given = [[cells for cells in one if cells] for one in given]
        return [list(map(len, one)) for one in given] == [list(map(len, one)) for one in expect] \
            and all(is_same_cell(cell, wanted, sources)
                    for one, of in zip(given, expect) for cells, row_ in zip(one, of)
                    for cell, wanted in zip(cells, row_))
    if row == "lists":
        given = [one for one in given if words(one[2])]
        return [one[:2] for one in given] == [one[:2] for one in expect] and all(
            is_same_cell(one[2], wanted[2], sources) for one, wanted in zip(given, expect))
    if row == "weblinks":
        return same_links(given, case)
    if row == "tags":
        return [tag_of(*one) for one in given] == [tag_of(*one) for one in expect]
    if row == "emphasis":
        return same_texts(given, expect, sources)
    if row == "read":
        return (None if given is None else given.strip()) in expect
    if row == "change":
        return squeezed(given) in map(squeezed, expect)
    return given in expect


# The forms of the answers that are lists of two things each.
PAIRS = {
    "weblinks": lambda address, label: isinstance(address, str)
    and (label is None or isinstance(label, str)),
    "tags": lambda name, attributes: isinstance(name, str) and isinstance(attributes, dict)
    and all(isinstance(value, str) for value in attributes.values()),
    "emphasis": lambda kind, text: kind in ("bold", "italic") and isinstance(text, str)}


def is_answer(case, answer):
    """Whether an answer has the form of parsers/README.md."""
    given = answer.get(KEYS[case["row"]], 0)
    if case["row"] == "read":
        return given is None or isinstance(given, str)
    if case["row"] in ("change", "stays"):
        return isinstance(given, str)
    if case["row"] in PAIRS:
        return isinstance(given, list) and all(
            isinstance(one, list) and len(one) == 2 and PAIRS[case["row"]](*one) for one in given)
    try:
        json.dumps(is_right(case, given))
        return isinstance(given, list)
    except (AttributeError, IndexError, KeyError, TypeError):
        return False


def state_of(case, answer):
    if answer.get("slow"):
        return trees.SLOW
    if "failed" in answer:
        return trees.ADAPTER if answer.get("by") == PROGRAM else trees.FAILED
    if "cannot" in answer:
        return trees.CANNOT
    return trees.SAME if is_right(case, answer[KEYS[case["row"]]]) else trees.OTHER


# The results.

def result(some, answers, first):
    """The lines of results/runs-{parser}-{version}.tsv: `first`, its head, and for each probe what
    became of it."""
    return [first, "id\tcase\tstate", *(
        "\t".join([case["id"], digest(case), state_of(case, answers[case["id"]])])
        for case in some)]


def read(path, first, some):
    """The states of a result by the ids of the probes."""
    head, _, *rows = path.read_text(encoding="utf-8").splitlines()
    if head != first:
        raise Refused(f"{path.name} is of another program: run run.py --runs all again")
    found = [row.split("\t") for row in rows]
    if [row[:2] for row in found] != [[case["id"], digest(case)] for case in some]:
        raise Refused(f"{path.name} is of other probes: run run.py --runs all again")
    return {id_: state for id_, _, state in found}


def results(folder, heads, some):
    """The states of each result by the parser and version in its name, of which `heads` has the
    first lines. One that is missing, or of no program, is refused."""
    files = {path.name for path in folder.glob("runs-*.tsv")}
    wanted = {f"runs-{name}.tsv": name for name in heads}
    if files != wanted.keys():
        file = min(files ^ wanted.keys())
        raise Refused(f"results/{file} is of no program, or of another version of its parser"
                      if file in files else f"results/{file} is not there: run run.py --runs all")
    return {name: read(folder / file, heads[name], some) for file, name in wanted.items()}


def programs():
    """The parsers that have a program, by the names of its folder."""
    return sorted(folder.name for folder in PROGRAMS.iterdir() if folder.is_dir()
                  and (folder / "Dockerfile").is_file())


def by_probe(states):
    """The states of a parser by the ids that the first tables ask for."""
    return {f"probe/run-{id_.removeprefix('run/')}": state for id_, state in states.items()}


def own_states(some, answers):
    """What became of the probes in mediawiki4s, whose answers are saved and judged here."""
    by_id = once(answers)
    if list(by_id) != [case["id"] for case in some]:
        raise Refused(f"{OURS.name} does not answer the probes: write our answers again")
    return {case["id"]: state_of(case, by_id[case["id"]]) for case in some}


# MediaWiki's answers.

class Page(html.parser.HTMLParser):
    """The cells of the tables and the items of the lists of a page, each with its own words, its
    links to the web, its bold and italic texts and its tags."""

    ITEMS = {"li": None, "dt": "dt", "dd": "dd"}

    def __init__(self, text):
        super().__init__()
        self.tables, self.items, self.targets = [], [], []
        self.bold = 0
        self.weblinks, self.emphasis, self.all_tags = [], [], []
        # The links, bold and italic texts that are open: all of them take the words.
        self.around = []
        # What is open: a table, a list or a cell, item or caption, with what takes its words.
        self.open = []
        self.feed(text)
        self.close()

    def handle_starttag(self, tag, attrs):
        self.all_tags.append([tag, {name: value or "" for name, value in attrs}])
        self.begin(tag, dict(attrs))
        if tag == "table":
            self.tables.append([])
            self.open.append((tag, self.tables[-1]))
        elif tag == "tr":
            next(one for name, one in reversed(self.open) if name == "table").append([])
        elif tag in ("td", "th", "caption"):
            cell = [""]
            if tag != "caption":
                next(one for name, one in reversed(self.open) if name == "table")[-1].append(cell)
            self.open.append((tag, cell))
        elif tag in ("ul", "ol", "dl"):
            self.open.append((tag, None))
        elif tag in self.ITEMS:
            lists = [name for name, _ in self.open if name in ("ul", "ol", "dl")]
            item = [self.ITEMS[tag] or lists[-1], len(lists), ""]
            self.items.append(item)
            self.open.append((tag, item))
        elif tag == "a":
            self.targets.append(dict(attrs).get("title", ""))
        self.bold += tag == "b"

    def begin(self, tag, attrs):
        """What begins with a tag and has words that stand within others."""
        classes = (attrs.get("class") or "").split()
        if tag == "a" and "external" in classes:
            self.weblinks.append([attrs["href"], "" if "text" in classes else None])
            self.around.append((tag, self.weblinks[-1]))
        elif tag in ("b", "i"):
            self.emphasis.append(["bold" if tag == "b" else "italic", ""])
            self.around.append((tag, self.emphasis[-1]))

    def tags(self, names):
        return [one for one in self.all_tags if one[0] in names]

    def handle_endtag(self, tag):
        if any(name == tag for name, _ in self.around):
            while self.around.pop()[0] != tag:
                pass
        if any(name == tag for name, _ in self.open):
            while self.open.pop()[0] != tag:
                pass

    def handle_data(self, data):
        for _, one in self.around:
            if one[1] is not None:
                one[1] += data
        for name, one in reversed(self.open):
            if one is not None and name != "table":
                one[-1] += data
                return

    def cells(self):
        return [[[words(cell[0]) for cell in row] for row in one if row] for one in self.tables]

    def all_items(self):
        return [[kind, level, words(text)] for kind, level, text in self.items if words(text)]


# What MediaWiki in Ukrainian tells behind the title of a page that is not there.
MISSING = " (такої сторінки не існує)"
SHOWS, ENDS, ABSENT = "⟦", "⟧", "НЕМА"


def after(case):
    """The texts whose call is read to see whether a right answer is right, and the name that is
    read with what its value has to be."""
    if case["row"] == "read":
        value = case.get("shown", case["expect"][0])
        return [case["text"]], case["name"], ABSENT if value is None else value
    if "remove" in case:
        return case["expect"], case["remove"][0], ABSENT
    (name, value), = case["set"].items()
    return case["expect"], name, case.get("shown", value)


def of_trees(line):
    """MediaWiki's tree of a text as elements, one in another."""
    def made(nodes):
        found = []
        for node in nodes:
            if isinstance(node, str):
                continue
            one = trees.element(node, 0)
            kind, *rest = node
            inside = []
            if kind == "h":
                inside = made(rest[1])
            elif kind in ("template", "tplarg"):
                inside = made(rest[0]) + [
                    element for name, value in rest[1] for element in [*made(name or []), *made(value)]]
            elif kind == "ext" and rest[0].lower() == "ref":
                inside = made(rest[3] or [])
            if one:
                name = one.get("level", one.get("name"))
                found.append({"kind": one["kind"], "name": name, "children": inside})
        return found
    return made(line["tree"])


def check(some, answers):
    """Refuses a probe whose right answer is not MediaWiki's."""
    by_id = once(answers)
    if list(by_id) != [case["id"] for case in some]:
        raise Refused(f"{ANSWERED.name} does not answer the probes: ask MediaWiki again")
    for case in some:
        answer, row, expect = by_id[case["id"]], case["row"], case["expect"]
        if answer["case"] != digest(case):
            raise Refused(f"{ANSWERED.name} answers another {case['id']}: ask MediaWiki again")
        if row == "tree":
            page, kinds = Page(answer["html"]), set(case["kinds"])
            count = collections.Counter(kind for kind, _, _ in expect)
            targets = {name for kind, name, _ in expect if kind == "link"}
            is_so = flat(of_trees(answer), kinds & OF_TREE) == of_kinds(expect, kinds & OF_TREE) \
                and targets <= {title.removesuffix(MISSING) for title in page.targets} \
                and ("bold" not in kinds or page.bold == count["bold"]) \
                and ("table" not in kinds or len(page.tables) == count["table"])
        elif row in ("tables", "lists"):
            page = Page(answer["html"])
            is_so = (page.cells() if row == "tables" else page.all_items()) == expect
        elif row in PAIRS:
            page = Page(answer["html"])
            found = {"weblinks": page.weblinks, "emphasis": page.emphasis,
                     "tags": page.tags({name for name, _ in expect})}[row]
            is_so = is_right({**case, "labels": True, "sources": {}}, found)
        else:
            _, _, value = after(case)
            is_so = answer["shown"] == [value] * len(answer["shown"])
        if not is_so:
            raise Refused(f"{case['id']}: MediaWiki has another answer")


def judge():
    """Asks MediaWiki, and writes its answers."""
    some = cases()
    root = os.environ.get("XDG_CACHE_HOME") or pathlib.Path.home() / ".cache"
    folder = pathlib.Path(root) / "mediawiki4s" / "perf" / "2026-12-31-parser-editing-runs" / "judge"
    folder.mkdir(parents=True, exist_ok=True)

    def asked(mode, questions):
        given, taken = folder / f"{mode}-in.jsonl", folder / f"{mode}-out.jsonl"
        given.write_text("".join(json.dumps(one, ensure_ascii=False) + "\n" for one in questions),
                         encoding="utf-8")
        subprocess.run([HERE.parent / "scripts" / "wikitext-truth.sh", mode, given, taken],
                       check=True)
        return {one["id"]: one for one in lines(taken) if "id" in one}
    keys = ("id", "title", "text", "pages")
    of_tree = asked("elements", [{"id": case["id"], "text": case["text"]} for case in some
                                 if case["row"] == "tree"])
    pages = asked("html", [{key: case[key] for key in keys} for case in some
                           if case["row"] in ("tree", "tables", "lists", *PAIRS)])
    calls = asked("expand", [
        {"id": f"{case['id']}/{place}", "title": case["title"], "text": text, "pages": {
            **case["pages"],
            f"Шаблон:{case['call']}": f"{SHOWS}{{{{{{{name}|{ABSENT}}}}}}}{ENDS}"}}
        for case in some if "call" in case for texts, name, _ in [after(case)]
        for place, text in enumerate(texts)])

    def shown(text):
        return text.partition(SHOWS)[2].partition(ENDS)[0].strip()
    with open(ANSWERED, "w", encoding="utf-8") as file:
        for case in some:
            id_ = case["id"]
            answer = {"id": id_, "case": digest(case),
                      **({"tree": of_tree[id_]["tree"]} if id_ in of_tree else {}),
                      **({"html": pages[id_]["html"]} if id_ in pages else {}),
                      **({"shown": [shown(calls[f"{id_}/{place}"]["expanded"])
                                    for place in range(len(after(case)[0]))]}
                         if "call" in case else {})}
            file.write(json.dumps(answer, ensure_ascii=False) + "\n")


def digest(case):
    """What tells that a probe is no longer the one that was asked."""
    return hashed(sorted(case.items()))


if __name__ == "__main__":
    if sys.argv[1:] != ["judge"]:
        print(__doc__, file=sys.stderr)
        sys.exit(2)
    judge()
    for one in cases():
        try:
            check([one], [answer for answer in lines(ANSWERED) if answer["id"] == one["id"]])
        except Refused as refused:
            print(refused)
