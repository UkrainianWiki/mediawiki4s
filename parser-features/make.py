#!/usr/bin/env python3
"""Joins the names of wikitext, MediaWiki's answers and ours into docs/parser-features.{md,json}.

make.py           writes both documents
make.py --check   says whether they are up to date, and fails if not

Run it with python3 -I. It needs no package and no network.
"""

import collections
import json
import pathlib
import sys

HERE = pathlib.Path(__file__).resolve().parent
DOCS = HERE.parent / "docs"
ANSWERS = HERE / "answers"
MEDIAWIKI = "mediawiki-1.47.jsonl"

# With fewer cases nothing is said of a name.
FEWEST_CASES = 3

YES, PARTLY, NO = "yes", "partly", "no"
SAYS_SO, NOT_MEASURED = "no, says so", "not measured"

KINDS = {"tag": "tag", "call": "function or variable", "switch": "switch"}


class Refused(Exception):
    """The files do not fit together."""


def lines(path):
    with open(path, encoding="utf-8") as file:
        return [json.loads(line) for line in file]


def problems_in(answers):
    return sorted({problem for answer in answers for problem in answer.get("problems", [])})


def is_silent(answer):
    """Whether an answer is not MediaWiki's and does not say so."""
    return "failed" in answer or not (answer["same"] or answer["problems"])


def compared(same, cases):
    return YES if same == cases else PARTLY if same else NO


def answered(cases, ours):
    """Each case with our answer to it."""
    by_id = {answer["id"]: answer for answer in ours}
    missing = [case["id"] for case in cases if case["id"] not in by_id]
    if missing or len(by_id) != len(cases):
        raise Refused(f"our answers are not those to the cases: {missing[:3] or 'too many'}")
    return [(case, by_id[case["id"]]) for case in cases]


def states(names, cases, ours, saved):
    """A row for each of `names` with its state."""
    mine = collections.defaultdict(list)
    for case, answer in answered(cases, ours):
        mine[case["kind"], case["name"]].append((case, answer))
    counts = collections.defaultdict(list)
    for count in saved:
        counts[count["kind"], count["name"]].append(count)
    return [state(row, mine[key], counts[key])
            for row in names for key in [(row["kind"], row["name"])]]


def state(row, mine, counts):
    judged = [answer for case, answer in mine if case["judged"]]
    same = sum(answer.get("same", False) for answer in judged)
    same += sum(count["same"] for count in counts)
    silent = [answer["id"] for answer in judged if is_silent(answer)]
    silent += [case for count in counts for case in count["silent"]]
    number = len(judged) + sum(count["same"] + count["told"] + len(count["silent"])
                               for count in counts)
    problems = problems_in([*(answer for _, answer in mine), *counts])
    if number >= FEWEST_CASES:
        found = compared(same, number)
    elif number == 0 and problems:
        found = SAYS_SO
    else:
        found = NOT_MEASURED
    return {"kind": row["kind"], "name": row["name"], "group": row["group"], "wikis": row["wikis"],
            "state": found, "same": same, "cases": number, "silent": silent, "problems": problems}


def languages(cases, ours):
    """For each name its state by language, from `cases`, those of each language."""
    found = collections.defaultdict(dict)
    for language, asked in cases.items():
        mine = [answer for answer in ours if answer["language"] == language]
        by_name = collections.defaultdict(list)
        for case, answer in answered(asked, mine):
            if case["judged"]:
                by_name[case["name"]].append(answer)
        for name, answers in by_name.items():
            same = sum(answer.get("same", False) for answer in answers)
            found[name][language] = {
                "state": compared(same, len(answers)), "same": same, "cases": len(answers),
                "silent": [answer["id"] for answer in answers if is_silent(answer)],
            }
    return dict(found)


def cell(text):
    return str(text).replace("|", "\\|")


def code(name):
    return f"`{cell(name)}`"


def table(heads, rows):
    def line(cells):
        return "| " + " | ".join(cells) + " |"
    return "\n".join([line(heads), line(["---"] * len(heads)), *map(line, rows)])


def short(found):
    """The state of a row or of a language in a cell."""
    text = found["state"]
    if text == PARTLY:
        text = f"partly {found['same']}/{found['cases']}"
    return f"{text}, **silent**" if found["silent"] else text


def reasons(row):
    return ", ".join(map(code, row["problems"])) or "–"


def page(rows, by_language, mediawiki, wikis):
    number = collections.Counter(row["state"] for row in rows)
    silent = [row for row in rows if row["silent"]]
    gaps = sorted((row for row in rows if row["state"] != YES),
                  key=lambda row: (-len(row["wikis"]), row["kind"], row["name"]))
    codes = list(dict.fromkeys(code for of in by_language.values() for code in of))
    silent_languages = [
        [code(name), ", ".join(language for language in codes
                               if of.get(language, {}).get("silent"))]
        for name, of in by_language.items() if any(one["silent"] for one in of.values())]
    groups = {}
    for row in rows:
        groups.setdefault(row["group"], []).append(row)
    parts = [
        "# What our wikitext modules support",
        "Written by `parser-features/make.py`: change what it reads, not this page "
        "([how](../parser-features/README.md)). Every figure is in "
        "[parser-features.json](parser-features.json).",
        f"Every tag, parser function, variable and behaviour switch that {wikis} of Wikimedia's "
        "wikis have, and whether `mediawiki4s-wikitext` and the modules on it give what MediaWiki "
        f"gives. The judge is {mediawiki} in a container, with its answers to made-up cases and to "
        "the pages that the tests of our modules have.",
        table(["State", "Names", "Meaning"], [
            ["yes", str(number[YES]), "every answer is MediaWiki's, to the character"],
            ["partly n/m", str(number[PARTLY]), "n of m answers are"],
            ["no", str(number[NO]), "none is"],
            ["no, says so", str(number[SAYS_SO]),
             "MediaWiki's image lacks the name, so nothing was compared; we tell that we lack it"],
            ["not measured", str(number[NOT_MEASURED]),
             f"no judge and we tell nothing, or fewer than {FEWEST_CASES} cases"],
        ]),
        "**Silent** is an answer that is not MediaWiki's while we tell no problem. All others that "
        "differ are told (`Problem`), so a caller knows of them.",
        "What the page does not say: how much each name is used (to come), and that a name is "
        f"right in every case. A \"yes\" stands for its cases, at least {FEWEST_CASES}, asked on a "
        "Ukrainian and partly on an English wiki. The numbers of a wiki (`numberofedits`) were asked of an empty one.",
        "## Silent differences",
        table(["Name", "State", "Cases"], [
            [code(row["name"]), short(row), ", ".join(map(code, row["silent"]))]
            for row in silent]) if silent else "None among the names.",
        "By language:\n\n" + table(["Name", "Languages"], silent_languages)
        if silent_languages else "None by language.",
        "## Gaps",
        "Every name that is not a \"yes\", those that most wikis have first. A wiki may have a name "
        "and never use it.",
        table(["Name", "Kind", "Wikis", "State", "What we tell"], [
            [code(row["name"]), KINDS[row["kind"]], str(len(row["wikis"])), short(row),
             reasons(row)] for row in gaps]),
        "## By language",
        "The same cases on wikis of several content languages, with MediaWiki's defaults, which a "
        "wiki may have changed. They do not count for the states above. Rules for a language "
        "(`LanguageRules`) are there for `uk` and `en` alone; for another we tell `NoLanguage`.",
        table(["Name", *codes], [
            [code(name), *(short(of[language]).replace("partly ", "") if language in of else "–"
                           for language in codes)] for name, of in by_language.items()]),
        "## All names",
    ]
    for group, some in groups.items():
        parts += [f"### {group}", table(["Name", "Wikis", "State"], [
            [code(row["name"]), str(len(row["wikis"])), short(row)] for row in some])]
    return "\n\n".join(parts) + "\n"


def one_a_line(value):
    """JSON with an entry of a list or of an object a line, so that a change shows in a diff."""
    def written(one):
        return json.dumps(one, ensure_ascii=False)
    parts = []
    for key, entries in value.items():
        if isinstance(entries, list):
            inside = ",\n".join(map(written, entries))
            parts.append(f"{written(key)}: [\n{inside}\n]")
        elif isinstance(entries, dict):
            inside = ",\n".join(f"{written(name)}: {written(one)}" for name, one in entries.items())
            parts.append(f"{written(key)}: {{\n{inside}\n}}")
        else:
            parts.append(f"{written(key)}: {written(entries)}")
    return "{\n" + ",\n".join(parts) + "\n}\n"


def documents():
    names = json.loads((HERE / "names.json").read_text(encoding="utf-8"))["names"]
    site, *cases = lines(ANSWERS / MEDIAWIKI)
    rows = states(names, cases, lines(ANSWERS / "ours.jsonl"), lines(ANSWERS / "saved.jsonl"))
    # Our two languages first, then the others by their codes.
    files = sorted((ANSWERS / "languages").glob("*.jsonl"),
                   key=lambda file: (file.stem not in ("uk", "en"), file.stem))
    by_language = languages({file.stem: lines(file)[1:] for file in files},
                            lines(ANSWERS / "ours-languages.jsonl"))
    mediawiki = site["query"]["general"]["generator"]
    wikis = len(list((HERE / "siteinfo").glob("*.json")))
    told = {"mediawiki": mediawiki, "wikis": wikis, "names": rows, "languages": by_language}
    return {
        "parser-features.md": page(rows, by_language, mediawiki, wikis),
        "parser-features.json": one_a_line(told),
    }


def write(folder, made):
    for name, text in made.items():
        (folder / name).write_text(text, encoding="utf-8")


def stale(folder, made):
    """The documents in `folder` that are not as they would be made now."""
    def is_as(path, text):
        return path.exists() and path.read_text(encoding="utf-8") == text
    return [name for name, text in made.items() if not is_as(folder / name, text)]


def main(arguments):
    if arguments not in ([], ["--check"]):
        print(__doc__, file=sys.stderr)
        return 2
    try:
        made = documents()
    except Refused as refusal:
        print(f"make.py: {refusal}", file=sys.stderr)
        return 1
    if arguments:
        old = stale(DOCS, made)
        for name in old:
            print(f"docs/{name} is not up to date: run python3 -I parser-features/make.py",
                  file=sys.stderr)
        return 1 if old else 0
    write(DOCS, made)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
