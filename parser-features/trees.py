"""The cases about trees: what a page has in it, and where. MediaWiki's answers as elements, the
comparing, and the section "Trees" of docs/parser-features.md. run.py and make.py call this."""

import collections
import json
import pathlib
import re

from common import NO, OWN, PARTLY, YES, Refused, hashed, lines, makes_pages, once, percent, table

HERE = pathlib.Path(__file__).resolve().parent
ASKED = HERE / "cases" / "trees.jsonl"
ANSWERED = HERE / "answers" / "trees-1.47.jsonl"

SAME, OTHER, FAILED, SLOW, CANNOT, ADAPTER = \
    "same", "other", "failed", "slow", "cannot", "adapter"

# What a row is called, which kind of elements it compares, and what of them.
Row = collections.namedtuple("Row", "name kind fields")
ROWS = {
    "calls": Row("calls of templates, and where they stand", "template", ("at",)),
    "names": Row("names of the templates", "template", ("name",)),
    "arguments": Row("arguments, their names and values", "template", ("args",)),
    "parameters": Row("parameters of a template, with defaults", "parameter",
                      ("at", "name", "default")),
    "tags": Row("tags of extensions, as `<ref>`", "tag", ("at", "name", "content")),
    "nowiki": Row("`<nowiki>`", "tag", ("at", "content")),
    "comments": Row("comments", "comment", ("at",)),
    "headings": Row("headings", "heading", ("level", "title")),
    "includeonly": Row("`<includeonly>`", "includeonly", ("at",)),
    "noinclude": Row("`<noinclude>`", "noinclude", ("at",)),
    "onlyinclude": Row("`<onlyinclude>`", "onlyinclude", ("at",)),
    "links": Row("links to pages", "link", ("target",)),
    "categories": Row("categories", "category", ("target",)),
    "files": Row("files", "file", ("target",)),
    "languages": Row("links to other languages", "language", ("target",)),
}
# The kinds of links as MediaWiki records them. Some parsers have one kind for all of them.
LINKS = {"local": "link", "special": "link", "interwiki": "link", "media": "file",
         "category": "category", "language": "language"}
FILE, CATEGORY, TEMPLATE = 6, 14, 10

Cases = collections.namedtuple("Cases", ["site", "cases"])


# MediaWiki's answers as elements.

def source(node):
    """The text that a node was read from: the preprocessor keeps every character."""
    if isinstance(node, str):
        return node
    kind, *rest = node
    if kind in ("comment", "ignore"):
        return rest[0]
    if kind == "ext":
        return rest[1]
    if kind == "h":
        return joined(rest[1])
    marks = {"template": 2, "tplarg": 3}[kind]
    name, arguments = rest
    return "{" * marks + joined(name) + "".join(
        "|" + ("" if one is None else joined(one) + "=") + joined(value)
        for one, value in arguments) + "}" * marks


def joined(nodes):
    return "".join(map(source, nodes))


COMMENT = re.compile(r"<!--.*?(?:-->|\Z)", re.DOTALL)


def placed(nodes, start):
    """Every node that is no text, from outside to inside, with the place where it begins."""
    for node in nodes:
        if not isinstance(node, str):
            yield node, start
            kind, *rest = node
            if kind == "h":
                yield from placed(rest[1], start)
            elif kind == "ext" and rest[3] is not None:
                close = re.search(r"</[^<>]*>\Z", rest[1])
                end = start + (close.start() if close else len(rest[1]))
                yield from placed(rest[3], end - len(rest[2]))
            elif kind in ("template", "tplarg"):
                at = start + (2 if kind == "template" else 3)
                yield from placed(rest[0], at)
                at += len(joined(rest[0]))
                for name, value in rest[1]:
                    at += 1
                    if name is not None:
                        yield from placed(name, at)
                        at += len(joined(name)) + 1
                    yield from placed(value, at)
                    at += len(joined(value))
        start += len(source(node))


def arguments_of(some):
    found, place = [], 0
    for name, value in some:
        place += name is None
        found.append({"name": str(place) if name is None else joined(name),
                      "value": joined(value), "place": name is None})
    return found


def title_of(level, text):
    """The words of a heading: without the comments and blanks after it and its marks."""
    text = COMMENT.sub("", text).strip()
    return text[level:len(text) - level].strip()


def element(node, start):
    """A node as an element; None for one that is none of a page as it is viewed."""
    kind, *rest = node
    at = [start, start + len(source(node))]
    if kind == "template":
        return {"kind": "template", "at": at, "name": joined(rest[0]),
                "args": arguments_of(rest[1])}
    if kind == "tplarg":
        first = rest[1][0] if rest[1] else None
        return {"kind": "parameter", "at": at, "name": joined(rest[0]),
                "default": None if first is None else
                "=".join(joined(part) for part in first if part is not None)}
    if kind == "ext":
        return {"kind": "tag", "at": at, "name": rest[0], "content": rest[2]}
    if kind == "h":
        return {"kind": "heading", "at": at, "level": rest[0],
                "title": title_of(rest[0], joined(rest[1]))}
    if kind == "comment":
        # Blanks around a comment that stands alone in its line go with it.
        found = COMMENT.search(rest[0])
        return {"kind": "comment", "at": [start + found.start(), start + found.end()]}
    if re.match(r"<includeonly\b", rest[0], re.IGNORECASE):
        return {"kind": "includeonly", "at": at}
    return None


OPEN, CLOSE = "<onlyinclude>", "</onlyinclude>"


def of_transcluded(nodes):
    """What other pages do not get of a text, and what they get alone: MediaWiki tells it when it
    reads the text for them."""
    ignored = [(node[1], start) for node, start in placed(nodes, 0) if node[0] == "ignore"]
    begun = [start + len(text) - len(OPEN) for text, start in ignored if text.endswith(OPEN)]
    ended = [start + len(CLOSE) for text, start in ignored if text.startswith(CLOSE)]
    return [
        *({"kind": "noinclude", "at": [start, start + len(text)]} for text, start in ignored
          if re.match(r"<noinclude\b", text, re.IGNORECASE)),
        *({"kind": "onlyinclude", "at": list(one)} for one in zip(begun, ended))]


def expected(line, site=None):
    """The elements of the kind of a case's row that MediaWiki found, in the order of the text."""
    for tree in (line["tree"], line["transcluded"]):
        if tree and joined(tree) != line["text"]:
            raise Refused(f"{line['id']}: MediaWiki's tree is not of this text")
    found = [element(node, start) for node, start in placed(line["tree"], 0)]
    found += of_transcluded(line["transcluded"])
    if site:
        names = namespaces(site)[1]
        for type_, some in line["links"].items():
            for id_, name, wiki in some:
                title = f"{names[id_]}:{name}" if id_ else name
                found.append({"kind": LINKS[type_], "target": f"{wiki}:{name}" if wiki else title})
    return [one for one in found if one and one["kind"] == ROWS[line["row"]].kind]


def asked():
    """The cases as they were written. `page` has what stands in the page where the preprocessor
    alone does not tell it: it finds no heading behind a comment, which a later step does."""
    return lines(ASKED)


def cases():
    """The wiki, and the cases with MediaWiki's answers in the place of its trees."""
    site, *answers = lines(ANSWERED)
    by_id, wanted = once(answers), asked()
    if [(one["id"], one["row"], one["text"]) for one in wanted] != \
            [(one["id"], one["row"], one["text"]) for one in answers]:
        raise Refused(f"{ANSWERED.name} does not answer the cases of {ASKED.name}")
    return Cases(site, [
        {"id": one["id"], "row": one["row"], "sort": one["sort"], "title": "Sample",
         "text": one["text"], "pages": {}, "as": "tree",
         "expected": one.get("page") or expected(by_id[one["id"]], site)} for one in wanted])


# The comparing, the same for every parser.

def namespaces(site):
    """The ids of the namespaces by their names in small letters, and their names by the ids."""
    query = site["query"]
    some = query["namespaces"].values()
    ids = {one[key].lower(): one["id"] for one in some for key in ("canonical", "name")
           if one.get(key)}
    ids.update({one["alias"].lower(): one["id"] for one in query["namespacealiases"]})
    return ids, {one["id"]: one["name"] for one in some}


def without_comments(text):
    return COMMENT.sub("", text)


def read_title(text, site, namespace=0):
    """A title as the wiki reads it: whether a colon stands before it, its wiki, the id of its
    namespace, its name. `namespace` is that of a title that names none."""
    ids, _ = namespaces(site)
    text = " ".join(without_comments(text).partition("#")[0].replace("_", " ").split())
    has_colon = text.startswith(":")
    text = text[has_colon:].strip()
    prefix, colon, name = (part.strip() for part in text.partition(":"))
    wikis = {one["prefix"] for one in site["query"]["interwikimap"]}
    if colon and prefix.lower() in ids:
        return has_colon, "", ids[prefix.lower()], name[:1].upper() + name[1:]
    if colon and prefix.lower() in wikis:
        return has_colon, prefix.lower(), 0, name
    return has_colon, "", 0 if has_colon else namespace, text[:1].upper() + text[1:]


def called(name, site):
    """The name of a template: the page that it calls, unless something is expanded in it."""
    name = without_comments(name).strip()
    return name if "{" in name else read_title(name, site, TEMPLATE)[1:]


def argument(one):
    value = without_comments(one["value"])
    return (without_comments(one["name"]).strip(), value if one["place"] else value.strip(),
            one["place"])


def compared(one, field, site):
    """What is compared of a field of an element."""
    value = one.get(field)
    if field == "name" and one["kind"] == "template":
        return called(value, site)
    if field == "args":
        return tuple(map(argument, value))
    if field == "target":
        return read_title(value, site)[1:]
    if field == "name":
        return without_comments(value).strip().lower() if one["kind"] == "tag" else \
            without_comments(value).strip()
    if field == "default":
        return None if value is None else without_comments(value)
    if field == "title":
        return without_comments(value).strip()
    return tuple(value) if isinstance(value, list) else value


def kind_of(one, lacks, site):
    """The kind of an element. Who has one kind for all links gives a file as a link: it is not
    counted among the links to pages, nor as a file."""
    if one["kind"] != "link" or not lacks:
        return one["kind"]
    has_colon, wiki, id_, _ = read_title(one["target"], site)
    languages = {other["prefix"] for other in site["query"]["interwikimap"] if "language" in other}
    kind = "link" if has_colon else "language" if wiki in languages else \
        {FILE: "file", CATEGORY: "category"}.get(id_, "link")
    return kind if kind in lacks else "link"


def of_row(row, elements, lacks, site):
    """What a row compares of some elements: in the order of the text, or, of links, each target
    once, since MediaWiki tells no more of them."""
    kind, fields = ROWS[row].kind, ROWS[row].fields
    tags = {tag.strip("<>") for tag in site["query"]["extensiontags"]}
    some = [one for one in elements if kind_of(one, lacks, site) == kind
            and (kind != "tag" or one["name"].lower() in ({"nowiki"} if row == "nowiki" else tags))]
    if fields == ("target",):
        return sorted({compared(one, "target", site) for one in some})
    return [tuple(compared(one, field, site) for field in fields)
            for one in sorted(some, key=lambda one: one["at"])]


def without_blanks(one, text):
    """A comment that stands alone in its line has the blanks around it and the end of the line in
    some parsers, as in MediaWiki's own tree."""
    if one["kind"] != "comment":
        return one
    start, end = one["at"]
    found = COMMENT.search(text[start:end])
    return {**one, "at": [start + found.start(), start + found.end()]} if found else one


def is_text(value):
    return isinstance(value, str)


def is_text_or_none(value):
    return value is None or is_text(value)


def is_argument(value):
    return isinstance(value, dict) and is_text(value.get("name")) and is_text(
        value.get("value")) and isinstance(value.get("place"), bool)


# The fields that an element of each kind has beside its place, and what they may be.
FIELDS = {
    "template": {"name": is_text,
                 "args": lambda some: isinstance(some, list) and all(map(is_argument, some))},
    "parameter": {"name": is_text, "default": is_text_or_none},
    "tag": {"name": is_text, "content": is_text_or_none},
    "heading": {"level": lambda value: type(value) is int, "title": is_text},
    **{kind: {} for kind in ("comment", "includeonly", "noinclude", "onlyinclude")},
    **{kind: {"target": is_text} for kind in ("link", "file", "category", "language")},
}


def is_element(one, text):
    """Whether an adapter gave an element in the form of parsers/README.md, within the text. Some
    writers of JSON leave out what is null."""
    if not isinstance(one, dict) or not is_text(one.get("kind")) or one["kind"] not in FIELDS:
        return False
    at = one.get("at")
    return (isinstance(at, list) and [type(place) for place in at] == [int, int]
            and 0 <= at[0] <= at[1] <= len(text)
            and all(is_right(one.get(key)) for key, is_right in FIELDS[one["kind"]].items()))


def state_of(case, answer, site):
    if "failed" in answer:
        return SLOW if answer.get("slow") else ADAPTER if answer.get("by") == ADAPTER else FAILED
    lacks = answer.get("lacks", [])
    if answer.get("cannot") or ROWS[case["row"]].kind in lacks:
        return CANNOT
    if not all(is_element(one, case["text"]) for one in answer["tree"]):
        return ADAPTER
    found = [without_blanks(one, case["text"]) for one in answer["tree"]]
    right = of_row(case["row"], case["expected"], [], site) == \
        of_row(case["row"], found, lacks, site)
    return SAME if right else OTHER


# The results.

def digest(case):
    return hashed([case["row"], case["text"], case["expected"]])


BACK = {True: "yes", False: "no", None: "cannot"}


def result(some, answers, site, first):
    """The lines of results/trees-{parser}-{version}.tsv: `first`, its head, and for each case what
    became of it, and whether the parser gives the text back as it was."""
    return [first, "id\tcase\tstate\tback", *(
        "\t".join([case["id"], digest(case), state_of(case, answer, site),
                   "" if "failed" in answer else BACK[answer.get("back")]])
        for case in some for answer in [answers[case["id"]]])]


def read(path, first, some):
    """The states of a result by the ids of the cases, with whether the text came back."""
    head, _, *rows = path.read_text(encoding="utf-8").splitlines()
    if head != first:
        raise Refused(f"{path.name} is of another wiki or adapter: run run.py --trees again")
    found = [row.split("\t") for row in rows]
    if [row[:2] for row in found] != [[case["id"], digest(case)] for case in some]:
        raise Refused(f"{path.name} is of other cases: run run.py --trees again")
    return {id_: (state, back) for id_, _, state, back in found}


# The page.

HEADING = "Trees"
ELEMENT = "element"
YES_BACK = BACK[True]
SORTS = {"usual": "usual", "nested": "one in another", "broken": "broken or odd"}
# A kind that the parser has not apart from others.
NOT_TOLD = "not told apart"

Parser = collections.namedtuple("Parser", "name about found")


def ours(some, site):
    """What mediawiki4s has of each case, by the rules for all."""
    answers = once(lines(HERE / "answers" / "ours-trees.jsonl"))
    if list(answers) != [case["id"] for case in some]:
        raise Refused("ours-trees.jsonl does not answer the cases: run Main answers again")
    return {case["id"]: (state_of(case, answers[case["id"]], site),
                         BACK[answers[case["id"]]["back"]]) for case in some}


def parsers(folder, results, head_of):
    """The parsers that were asked for trees, by their names, this repository's among them. A result
    of no parser is refused."""
    site, some = cases()
    files = {path.name for path in results.glob("trees-*.tsv")}
    found = [Parser(OWN, None, ours(some, site))]
    for path in folder.glob("*/parser.json"):
        about = json.loads(path.read_text(encoding="utf-8"))
        file = f"trees-{path.parent.name}-{about['version']}.tsv"
        if file in files:
            files.discard(file)
            found.append(Parser(about["name"], about,
                                read(results / file, head_of(path.parent), some)))
    if files:
        raise Refused(f"results/{min(files)} is of no parser, or of another version of it")
    return sorted(found, key=lambda one: one.name.lower())


def share(some, parser):
    """The share of right cases, without those at which the adapter failed; `CANNOT` when the parser
    does not tell the kind apart, None when there is nothing."""
    states = [parser.found[case["id"]][0] for case in some]
    known = [state for state in states if state not in (ADAPTER, CANNOT)]
    if known:
        return states.count(SAME) / len(known)
    return CANNOT if CANNOT in states else None


def of_rows(some):
    return {row: [case for case in some if case["row"] == row] for row in ROWS}


def states_of(parser, some):
    """The state of each row for the first tables: right in every case, in some or in none, or not
    told apart."""
    found = {}
    for row, mine in of_rows(some).items():
        right = share(mine, parser)
        if right is not None:
            found[ELEMENT, row] = NOT_TOLD if right == CANNOT else \
                NO if right == 0 else YES if right == 1 else PARTLY
    return found


def names():
    """The rows as names of the first tables."""
    return [{"kind": ELEMENT, "name": row, "group": HEADING, "wikis": []} for row in ROWS]


def made(found, some):
    """The figures, as the JSON has them."""
    def shares(mine):
        return {one.name: share(mine, one) for one in found}

    def back(one):
        states = [one.found[case["id"]][1] for case in some]
        known = [state for state in states if state]
        return known.count(YES_BACK) / len(known) if known else None
    return {
        "rows": [{"row": ROWS[row].name, "cases": len(mine), "shares": shares(mine)}
                 for row, mine in of_rows(some).items()],
        "sorts": [{"sort": sort, "cases": len(mine), "shares": shares(mine)} for sort in SORTS
                  for mine in [[case for case in some if case["sort"] == sort]]],
        "back": {one.name: back(one) for one in found}}


INTRODUCTION = (
    "What a parser finds in a page, and where: we asked for the calls, tags, links and the like of "
    "{cases} short made-up texts on an English wiki, and compare them with what MediaWiki's own "
    "preprocessor and its lists of links tell. **mediawiki4s's authors wrote the texts**, before "
    "any parser was asked, and about half of them are nested, broken or odd ones, which real pages "
    "seldom have: what a parser has right of the usual ones stands in the last table. "
    "mediawiki4s was built to give the trees of this very preprocessor and is tested against it "
    "with other texts, which the others are not, so its shares are what was to be expected.\n\n"
    "**XOWA, Bliki, wikitextprocessor and mwlib have trees too, and we did not ask them.** We "
    "began with the parsers whose main product is a tree. Each of the other four needs an adapter that reads "
    "its own kinds of nodes, and we have not written these yet. That is our lack and says "
    "nothing of their trees.")

HOW = "\n".join([
    "- **n %**: of the texts of the row, those in which every element of the kind is as "
    "MediaWiki has it, with no more and no fewer. Of links only the pages are compared, since "
    "MediaWiki tells no more. Comments and blanks around names do not count.",
    f"- **{NOT_TOLD}**: the parser gives such links as links of one kind; who uses it has to look "
    "at the name of the page. They are not counted against it among the links to pages.",
    "- **Where the page has something else than the preprocessor**, the page decides. We looked at "
    "MediaWiki's HTML of every text. Behind a comment on its line the preprocessor finds no "
    "heading, and the page has one (`<!-- a -->== A ==`): it is expected here, and mediawiki4s "
    "does not find it. One text was taken out: `{{}}`, a call for the preprocessor and plain text on the "
    "page. `{{{}}}` stays, as a parameter without a name.",
    "- **The text comes back unchanged** is certain in advance for mediawiki4s and wikitextparser, "
    "which keep the text itself. The others write it anew from their trees.",
    "- The title of a heading is cut out of its line for mediawiki4s, whose tree has the line.",
    "- Tables, lists, bold text and HTML have no row: MediaWiki has no tree of them to compare "
    "with.",
    "- A page is read as one that is viewed; `<noinclude>` and `<onlyinclude>` as another page "
    "gets it, by who can read it so.",
])


def told(right):
    return NOT_TOLD if right == CANNOT else percent(right)


def section(found, some):
    figures = made(found, some)
    heads = [f"{one.name} {one.about['version']}" if one.about else one.name for one in found]

    def cells(shares):
        return [told(shares[one.name]) for one in found]
    alone = [one for one in found if one.about and not makes_pages(one.about)]
    return [
        f"### {HEADING}", INTRODUCTION.format(cases=len(some)), HOW,
        table(["What", "Texts", *heads], [
            *([one["row"], str(one["cases"]), *cells(one["shares"])] for one in figures["rows"]),
            ["the text comes back unchanged", str(len(some)), *cells(figures["back"])]]),
        "The same by the sort of the text, all rows together:",
        table(["Texts", "How many", *heads], [
            [SORTS[one["sort"]], str(one["cases"]), *cells(one["shares"])]
            for one in figures["sorts"]]),
        *(["Only asked for trees:\n\n" + "\n".join(
            f"- **[{one.name} {one.about['version']}]({one.about['url']})**, {one.about['about']}."
            + "".join(f" {note}" for note in one.about["notes"]) for one in alone)]
          if alone else [])]
