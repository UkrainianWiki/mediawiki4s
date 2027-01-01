#!/usr/bin/env python3
"""Cases whose answer would be the same if the name that they are of did nothing.

`{{Eq|1{{=}}2}}` asks for `=`, and the template Eq writes `q` whatever it gets. A parser without `=`
is right there too, so the case tells nothing of the name. MediaWiki judges it: it is asked the text
and the pages of each case twice more, with every call of the name taken out, and with every one
left as it is written. Where one of these answers is the expected one, a right answer counts for the
name only beside one that tells (`is_telling` in expansion.py).

without.py judge   asks MediaWiki, and writes answers/without-1.47.jsonl (it needs Docker)

Run it with python3 -I.
"""

import json
import pathlib
import re
import subprocess
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import expansion  # noqa: E402
import run  # noqa: E402
import words  # noqa: E402
from common import Refused, lines, once  # noqa: E402

HERE = pathlib.Path(__file__).resolve().parent
ANSWERED = HERE / "answers" / "without-1.47.jsonl"
# How scripts/wikitext-truth.sh is asked for the expanded text of each set of cases.
MODES = {"names": ("names", "uk"), "uk": ("names", "uk"), "en": ("names", "en"),
         "expansions": ("expand",), "expansions-en": ("expand", "en")}
# Around a call that is left as it is written, to know our `<nowiki>` from one of the case.
MARK = "\ue000"
OPEN, CLOSE = f"<nowiki>{MARK}", f"{MARK}</nowiki>"
MODULES = ("Модуль:", "Module:")


def nothing(_):
    return ""


def left(call):
    """The call as text. A `<nowiki>` in it would end ours, so it keeps none."""
    return f"{OPEN}{re.sub(f'</?nowiki>|{MARK}', '', call)}{CLOSE}"


WAYS = {"nothing": nothing, "left": left}


def is_of(name, site):
    """Tells whether a call is of the name, by the words that the wiki has for it."""
    word = next((one for one in site["query"]["magicwords"] if one["name"] == name),
                {"aliases": [name]})
    exact = word.get("case-sensitive", False)

    def plain(text):
        text = text.strip().removeprefix("#")
        return text if exact else text.lower()
    aliases = {plain(alias.rstrip(":")) for alias in word["aliases"]}
    return lambda call: plain(call[2:-2].partition("|")[0].partition(":")[0]) in aliases


def changed(text, is_one, way):
    """The text with each call of the name, wherever it stands, as `way` makes it."""
    return expansion.with_calls(text, lambda call: way(call) if is_one(call) else call)


def variants(case, site):
    """The text and the pages of a case for each way, none when it has no call of the name. What
    stands in a module is code, and stays."""
    is_one = is_of(case["name"], site)

    def of(way):
        return {"text": changed(case["text"], is_one, way), "pages": {
            title: text if title.startswith(MODULES) else changed(text, is_one, way)
            for title, text in case["pages"].items()}}
    as_it_is = {"text": case["text"], "pages": case["pages"]}
    found = {name: of(way) for name, way in WAYS.items()}
    return {} if found["nothing"] == as_it_is else found


def asked(sets):
    """For each set the cases that seem to tell something of a name, with their variants."""
    return {name: [(case, found) for case in words.of_functions(sets[name].cases)
                   if expansion.is_telling(case)
                   for found in [variants(case, sets[name].site)] if found] for name in MODES}


def told_nothing(sets, answers):
    """The ids of the cases that have the expected answer without the name too."""
    by_id = once(answers)
    cases = {case["id"]: case for some in asked(sets).values() for case, _ in some}
    if by_id.keys() != cases.keys() or any(
            by_id[id_]["case"] != words.digest(case) for id_, case in cases.items()):
        raise Refused(f"{ANSWERED.name} is of other cases: run without.py judge again")
    return {id_ for id_, one in by_id.items()
            if cases[id_]["expected"] in (one[way] for way in WAYS)}


def marked(cases, ids):
    """The cases, with those of `ids` marked for `is_telling`."""
    return [{**case, "without": True} if case["id"] in ids else case for case in cases]


def answer_of(one):
    text = one["given"]["text"] if "given" in one else one["expanded"]
    return text.replace(OPEN, "").replace(CLOSE, "")


def judge():
    """Asks MediaWiki, and writes its answers."""
    folder = run.cache() / "without"
    folder.mkdir(parents=True, exist_ok=True)
    with open(ANSWERED, "w", encoding="utf-8") as file:
        for name, some in asked(run.case_sets()).items():
            by_id = {case["id"].partition("/")[2]: found for case, found in some}
            questions = [{**one, "id": f"{way}/{one['id']}", **by_id[one["id"]][way]}
                         for one in words.questions(name, by_id.keys()) for way in WAYS]
            given, taken = folder / f"{name}-in.jsonl", folder / f"{name}-out.jsonl"
            given.write_text("".join(json.dumps(one, ensure_ascii=False) + "\n"
                                     for one in questions), encoding="utf-8")
            mode, *language = MODES[name]
            subprocess.run([HERE.parent / "scripts" / "wikitext-truth.sh", mode, given, taken,
                            *language], check=True)
            found = once([one for one in lines(taken) if "id" in one])
            for case, _ in some:
                own = case["id"].partition("/")[2]
                file.write(json.dumps({"id": case["id"], "case": words.digest(case), **{
                    way: answer_of(found[f"{way}/{own}"]) for way in WAYS}},
                    ensure_ascii=False) + "\n")


if __name__ == "__main__":
    if sys.argv[1:] != ["judge"]:
        print(__doc__, file=sys.stderr)
        sys.exit(2)
    judge()
