#!/usr/bin/env python3
"""Asks another parser our cases and compares its answers with MediaWiki's.

run.py {parser}                  builds its image, asks it all cases and writes
                                 results/{parser}-{version}.tsv
run.py {parser} --cases {set}    asks one set of cases alone, and writes no result
run.py {parser} --only {id}      asks one case, and prints its answer beside MediaWiki's
run.py {parser} --official all   asks it MediaWiki's own tests (official.py) and writes
                                 results/official-{parser}.tsv
run.py {parser} --official {suite}    asks one suite alone, and writes no result
run.py {parser} --trees all      asks it for the trees of texts (trees.py) and writes
                                 results/trees-{parser}.tsv
run.py {parser} --trees {row}    asks the cases of one row alone, and writes no result
run.py {parser} --runs all       asks its program (programs/) the probes of trees, tables, lists and
                                 template calls (runs.py) and writes results/runs-{parser}.tsv
run.py {parser} --runs {row}     asks the probes of one row alone, and writes no result
run.py {parser} --words all      asks one that gives no expanded text the pages of the official
                                 tests of ParserFunctions and of the functions and variables, to
                                 count what its page shows of them (words.py): writes
                                 results/words-{parser}.tsv and results/words-official-{parser}.tsv
run.py {parser} --judge saved    asks nobody: judges the saved answers of its last run anew, after
                                 a change of what a probe's page has to have, of an expected answer
                                 or of the rules, and writes the result
run.py {parser} --ask new        asks only the cases that are new since its last run, or changed,
                                 takes the saved answers of the others and writes the result
run.py {parser} … --variant {key}     any of these but the trees with a setting of the parser
                                 changed, as `variants` of its parser.json has it; the results are
                                 {parser}-{version}+{key}.tsv

The parser is a folder of parsers/, whose README has the protocol. The answers go to
$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-30-parser-overview/ (else ~/.cache/...), never here.
Run it with python3 -I. It needs Docker; the parser runs without network.
"""

import collections
import contextlib
import hashlib
import html
import json
import os
import pathlib
import queue
import re
import subprocess
import sys
import threading
import time
import uuid

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import official  # noqa: E402
import runs  # noqa: E402
import trees  # noqa: E402
from common import (  # noqa: E402
    COUNTED, MEDIAWIKI, PROBES, UNKNOWN, VARIANT, Refused, expands, gives_words, hashed, is_lacked,
    is_left, lines, makes_pages, once)
from overview import shows  # noqa: E402

HERE = pathlib.Path(__file__).resolve().parent
ANSWERS = HERE / "answers"
PARSERS = HERE / "parsers"
RESULTS = HERE / "results"
SAVED = HERE.parent / "wikitext"

# A parser that does not make what is wanted at all has not run: `cannot`.
SAME, OTHER, FAILED, SLOW, CANNOT = "same", "other", "failed", "slow", "cannot"
# The adapter failed and not the parser, of which nothing is known then.
ADAPTER = "adapter"
# What `docker run` ends with when it, or the program in the container, could not be started.
NOT_RUN = (125, 126, 127)

# How many of the last lines that a program wrote beside its answers are kept for a message.
KEPT = 20

Limits = collections.namedtuple("Limits", ["start", "case"])
LIMITS = Limits(start=180.0, case=10.0)

# A set of cases that one wiki answered: its siteinfo, the items it has, the cases.
Cases = collections.namedtuple("Cases", ["site", "entities", "cases"])

# The saved pages of mediawiki4s's tests: the set, its name in saved-pages.jsonl, its files, which
# one wiki answered.
SAVED_SETS = [
    ("expansions", "expansions", ["expand/src/test/resources/expansions/mediawiki-1.47.jsonl"]),
    ("expansions-en", "expansions in English",
     ["expand/src/test/resources/expansions/mediawiki-1.47-en.jsonl"]),
    ("modules", "modules", ["lua/src/test/resources/modules/mediawiki-1.47.jsonl",
                            "lua/src/test/resources/modules/titles.jsonl"]),
    ("items", "items", ["wikidata/src/test/resources/wikidata/mediawiki-1.47.jsonl"]),
]


class Broken(Exception):
    """The adapter does not keep to the protocol: nothing is said of its parser."""


class Program:
    """A process that answers a line with a line. `stop` ends it, whatever it does."""

    def __init__(self, command, log, stop=None):
        self.process = subprocess.Popen(command, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                        stderr=log)
        self.kill = stop
        self.said = queue.Queue()
        self.beside = collections.deque(maxlen=KEPT)
        self.reader = threading.Thread(target=self._read, daemon=True)
        self.reader.start()
        self.told = queue.Queue()
        self.writer = threading.Thread(target=self._write, daemon=True)
        self.writer.start()

    def _read(self):
        for line in self.process.stdout:
            self.said.put(line)
        self.said.put(None)

    def _write(self):
        """Writes what is to be told, until there is a None. It is a thread of its own, since a
        program that does not read holds up who writes to it."""
        try:
            for value in iter(self.told.get, None):
                self.process.stdin.write(json.dumps(value).encode("ascii") + b"\n")
                self.process.stdin.flush()
        except OSError:
            pass
        finally:
            with contextlib.suppress(OSError):
                self.process.stdin.close()

    def tell(self, value):
        """Has a line written. A program that has ended, or does not read, is noticed when its
        answer is waited for."""
        self.told.put(value)

    def hear(self, key, seconds):
        """The next line that is an object, which must have `key`; None when there is none in time,
        and an EOFError when the program has ended. Any other line is talk."""
        until = time.monotonic() + seconds
        while True:
            left = until - time.monotonic()
            if left <= 0:
                return None
            try:
                line = self.said.get(timeout=left)
            except queue.Empty:
                return None
            if line is None:
                raise EOFError
            try:
                value = json.loads(line)
            except ValueError:
                value = None
            if isinstance(value, dict):
                if key not in value:
                    raise Broken(f"it said an object without `{key}`")
                return value
            self.beside.append(line.decode("utf-8", "replace").rstrip())

    def end(self):
        """Lets it end by itself, and gives what it still said with an id."""
        self.told.put(None)
        try:
            return self.hear("id", LIMITS.case)
        except EOFError:
            return None
        finally:
            self.stop()

    def stop(self):
        if self.kill:
            self.kill()
        self.process.kill()
        self.process.wait()
        self.told.put(None)
        self.writer.join()
        self.reader.join()
        self.process.stdout.close()


def begun(start, site, limits, version):
    """A program that is ready for cases."""
    program = start()
    program.tell(site)
    try:
        ready = program.hear("ready", limits.start)
    except EOFError:
        ready = None
    except Broken:
        program.stop()
        raise
    if ready is None or ready["ready"] != version:
        program.stop()
        raise Broken("it did not start: " + "\n".join(program.beside) if ready is None else
                     f"it is version {ready['ready']} and not {version}")
    return program


def wanted(case):
    """What a case asks for: `text`, or of some probes `html` or `plain`."""
    return case.get("as", "text")


def question(case):
    """What an adapter is told. The files of the wiki, which only MediaWiki's own tests have, are
    pages of the namespace Media there: these parsers have no other place for them, and look for
    `#ifexist:Media:…` among the pages."""
    return {"id": case["id"], "title": case["title"], "text": case["text"],
            "pages": {**case["pages"], **{f"Media:{name}": "" for name in case.get("files", {})}},
            "want": wanted(case),
            **({"statistics": case["statistics"]} if "statistics" in case else {})}


def is_answer(case, answer):
    """Whether an answer of an adapter has what was asked for."""
    want = wanted(case)
    cannot = want != "text" and answer.get("cannot") == want
    return cannot or isinstance(answer.get(want), list if want == "tree" else str)


# How a case is put to a program, and what an answer to it is.
Asking = collections.namedtuple("Asking", "question is_answer")
OF_ADAPTER = Asking(question, is_answer)
OF_PROGRAM = Asking(runs.question, lambda case, answer: "cannot" in answer
                    or runs.is_answer(case, answer))


def answered(program, case, seconds, asking=OF_ADAPTER):
    """The program's answer, which is `slow` or `died` when it gives none."""
    program.tell(asking.question(case))
    try:
        answer = program.hear("id", seconds)
    except EOFError:
        code = program.process.wait()
        if code in NOT_RUN:
            raise Broken(f"its container did not run: it ended with {code}") from None
        return {"id": case["id"], "failed": f"died with {code}", "died": True}
    if answer is None:
        return {"id": case["id"], "failed": "slow", "slow": True}
    if answer["id"] != case["id"]:
        raise Broken(f"asked {case['id']}, it answered {answer['id']}")
    if not (isinstance(answer.get("failed"), str) or asking.is_answer(case, answer)):
        raise Broken(f"its answer to {case['id']} has neither what was asked nor why it failed")
    return answer


def is_gone(answer):
    """Whether the program cannot be asked further after this answer."""
    return answer.get("died", False) or answer.get("slow", False)


def answers_of(start, site, cases, limits, version, asking=OF_ADAPTER):
    """The answers by the ids of the cases. One program answers all, and after a death or a case
    that takes too long another goes on with the next. Such a case is asked once more, alone."""
    found, program = {}, None
    for case in cases:
        program = program or begun(start, site, limits, version)
        try:
            found[case["id"]] = answered(program, case, limits.case, asking)
        except Broken:
            program.stop()
            raise
        if is_gone(found[case["id"]]):
            program.stop()
            program = None
    if program:
        left = program.end()
        if left is not None:
            raise Broken(f"it answered {left['id']} twice")
    if len(cases) > 1:
        for case in cases:
            if is_gone(found[case["id"]]):
                found.update(answers_of(start, site, [case], limits, version, asking))
    return found


ERROR_ID = re.compile(r"(mw-scribunto-error-)[0-9a-f]{8}")
MARK = re.compile("\x7f'\"`UNIQ--([^\x7f]*?)-[0-9A-F]{8}-QINU`\"'\x7f")


def is_same(expected, text):
    """Whether two expanded texts are the same to the character, but for two things that no parser
    can know: the digits in the id of a Lua error, made from MediaWiki's own calls, and the mark
    that MediaWiki leaves where `#tag` made a tag, for which any one tag of that name stands."""
    expected, text = (ERROR_ID.sub(r"\1{id}", one) for one in (expected, text))
    if expected == text:
        return True
    parts = MARK.split(expected)
    if len(parts) == 1:
        return False
    # Of the split, every second part is the name of a tag.
    pattern = "".join(
        rf"<{re.escape(part)}\b(?:[^>]*/>|[^>]*>(?:(?!</?{re.escape(part)}\b).)*"
        rf"(?:</{re.escape(part)}\s*>)?)" if number % 2 else re.escape(part)
        for number, part in enumerate(parts))
    return re.fullmatch(pattern, text, re.DOTALL) is not None


LEFT_LINK = re.compile(r"\[\[:[^\[\]:|]+:([^\[\]|]*)\]\]")
LEFT_CALL = re.compile(r"\{\{([^{}|]*)(?:\|[^{}]*)?\}\}")


def as_left(text):
    """A text in which each call that was left has one form: written as it was, or as the link to a
    template that is not there, whatever the namespace is called and the first letter is."""
    def one(found):
        name = found[1].strip().replace("_", " ")
        return f"\0{name[:1].lower()}{name[1:]}\0"
    before = None
    while before != text:
        before, text = text, LEFT_CALL.sub(one, text)
    return LEFT_LINK.sub(one, text)


# A loop of Lua that writes what a table holds.
DUMPS = re.compile(r"\bpairs\([^\n]*?'=' ?\.\. ?\w+\(\w+\) end")
# A loop that makes a list of the keys, `t[#t + 1] = k .. '=' .. v`, and one that adds to a text,
# `all = all .. f(v) .. ';'`.
LISTS = re.compile(r"\bpairs\([^\n]*?\) do (\w+)\[#\1 ?\+ ?1\] = ([^\n]*?) end\b")
ADDS = re.compile(r"\bpairs\([^\n]*?\) do (\w+) = \1 \.\. ([^\n]*?) end\b")
QUOTED = re.compile(r"""(?:'([^'\n]*)'|"([^"\n]*)")""")


def entry_of(written, between):
    """A pattern for what a loop writes for a key: the words that its Lua puts together, and
    between them anything but what stands between two entries, or between two calls of a page."""
    words = [(one[1] or one[2] or "") if one else None
             for one in map(QUOTED.fullmatch, re.split(r" ?\.\. ?", written))]
    ends = between or "".join(filter(None, words))
    other = f"[^|{re.escape(ends)}]*"
    return "".join(other if word is None else re.escape(word) for word in words)


def walks(pages):
    """What the modules of a case write in the order of `pairs()`, which Lua does not define:
    `tables`, whether it is whole tables with their keys, and `lists`, for each list made of the
    keys that nothing sorts a pattern of its entries and what stands between them. None when there
    is no such thing; the order of a loop of another form counts."""
    code = "\n".join(text for title, text in pages.items()
                     if title.startswith(("Модуль:", "Module:")))
    rest = DUMPS.sub("", code)
    lists = []
    for name, written in LISTS.findall(rest):
        joined = re.search(rf"\btable\.concat\({name}(?:, ?{QUOTED.pattern})?\)", rest)
        if joined and "table.sort(" not in code:
            between = joined[1] or joined[2] or ""
            lists.append([entry_of(written, between), between])
    lists += [[entry_of(written, ""), ""] for _, written in ADDS.findall(rest)]
    found = {"tables": rest != code, "lists": lists}
    return found if any(found.values()) else None


PAIRED = {"{": "}", "(": ")"}
ENTRY = re.compile(r"[^\s=]+=")


def without_order(text):
    """A text in which the entries of each table that is written out, `{a=1 b={c=2}}` or
    `(a=1; b=(c=2))`, are sorted. A key stands in its entry, so the order of a list still counts."""
    def table(start):
        """The entries from `start` on, and where the table ends."""
        close = PAIRED[text[start - 1]]
        entries, entry, at, is_quoted = [], "", start, False
        while at < len(text):
            char = text[at]
            if is_quoted:
                is_quoted = not (char == "'" and text[at + 1:at + 2] in ("", " ", close))
            elif char == "'" and entry.endswith("="):
                is_quoted = True
            elif char == close:
                return [*entries, entry], at + 1
            elif char in PAIRED and entry.endswith("="):
                inner, at = written(at)
                entry += inner
                continue
            elif close == "}" and char == " " and ENTRY.match(text, at + 1) \
                    or close == ")" and text.startswith("; ", at):
                entries.append(entry)
                entry, at = "", at + (1 if close == "}" else 2)
                continue
            entry += char
            at += 1
        return None, at

    def written(at):
        """What stands at `at`, a bracket, in one order, and where it ends."""
        entries, end = table(at + 1)
        if entries is None:
            return text[at], at + 1
        if not all(ENTRY.match(entry) for entry in entries):
            return text[at:end], end
        return text[at] + "\0".join(sorted(entries)) + PAIRED[text[at]], end
    parts, at = [], 0
    while at < len(text):
        part, at = written(at) if text[at] in PAIRED else (text[at], at + 1)
        parts.append(part)
    return "".join(parts)


def sorted_list(text, entry, between):
    """A text in which each list of entries that stand one after another is sorted. What stands
    beside a list stays where it is."""
    whole = re.compile(f"{entry}(?:{re.escape(between)}{entry})*")

    def one(found):
        some = found[0].split(between) if between else re.findall(entry, found[0])
        return between.join(sorted(some))
    return whole.sub(one, text)


def at_our_address(answer, site, host):
    """The answer of a parser that has the addresses of Wikimedia's wikis built in (`host`, with
    `{language}`), as if it had been told the address of the wiki that MediaWiki answered."""
    if host is None or "text" not in answer:
        return answer
    general = site["query"]["general"]
    own = re.escape(host.replace("{language}", general["lang"])) + r"(?![A-Za-z0-9_-]|\.\w)"
    text = re.sub(rf"(?:https?:)?//{own}", lambda _: general["server"], answer["text"])
    text = re.sub(rf"(?<![A-Za-z0-9_./-]){own}", lambda _: general["servername"], text)
    return {**answer, "text": text}


def is_right(case, text):
    """Whether a text is MediaWiki's, by the same rules for everybody."""
    expected = case["expected"]
    if is_same(expected, text):
        return True
    if case["control"] and as_left(expected) == as_left(text):
        return True
    walked = case.get("walks")
    if not walked:
        return False
    if walked["tables"]:
        expected, text = without_order(expected), without_order(text)
    for entry, between in walked["lists"]:
        expected, text = (sorted_list(one, entry, between) for one in (expected, text))
    return is_same(expected, text)


def state_of(case, answer):
    if answer.get("slow"):
        return SLOW
    if "failed" in answer:
        return ADAPTER if answer.get("by") == ADAPTER else FAILED
    if "cannot" in answer:
        return CANNOT
    if wanted(case) == "text":
        right = is_right(case, answer["text"])
    else:
        page = html.escape(answer["plain"]) if wanted(case) == "plain" else answer["html"]
        right = shows(case["expected"], page, case["elements"])
    return SAME if right else OTHER


def digest(case):
    """What tells that a case is no longer the one that was asked."""
    asked = [case["title"], case["text"], sorted(case["pages"].items()), case["expected"],
             case.get("items", "")]
    if is_probe(case):
        asked += [wanted(case), case.get("elements", [])]
    if "statistics" in case:
        asked.append(case["statistics"])
    return hashed(asked)


def is_probe(case):
    """Whether a case is one of the short table, which is about no name."""
    return "name" not in case


def is_told_lacked(name, answer):
    """Whether the parser says that it lacks `name`, or what `name` cannot do without: a module
    asks for an item, so a parser without `#invoke` has no `mw.wikibase`."""
    needed = {name, "invoke"} if name == "mw.wikibase" else {name}
    return not needed.isdisjoint(answer.get("lacks", []))


def variant_of(about, key):
    """The setting of a parser that its parser.json calls `key`, None for the parser as it comes."""
    if key is None:
        return None
    for one in about.get("variants", []):
        if one["key"] == key:
            return one
    raise Refused(f"{about['name']} has no variant {key}")


def version_of(about, variant):
    """The version as the files of a result are called."""
    return about["version"] + (f"{VARIANT}{variant['key']}" if variant else "")


def sources(folder):
    """The files of a folder and below that git has or would take: not what a build leaves there."""
    listed = subprocess.run(
        ["git", "-C", folder, "ls-files", "-z", "--cached", "--others", "--exclude-standard"],
        check=True, capture_output=True, text=True).stdout
    paths = {folder / name for name in listed.split("\0") if name}
    return sorted(path for path in paths if path.is_file())


def adapter_of(folder, key=None):
    """The hash of an adapter, without what parser.json only tells the reader, and with what is set
    for the variant `key`."""
    about = json.loads((folder / "parser.json").read_text(encoding="utf-8"))
    files = [(str(path.relative_to(folder)), path.read_text(encoding="utf-8"))
             for path in sources(folder) if path.name != "parser.json"]
    variant = variant_of(about, key)
    return hashed([about["version"], about.get("host"), files,
                   *([variant["environment"]] if variant else [])])


def head(folder, sets, key=None):
    """What a result was made with beside its cases: the wikis, with their messages, clocks and
    items, and the adapter."""
    wiki = hashed([[name, some.site, some.entities] for name, some in sets.items()])
    return f"# wiki {wiki}, adapter {adapter_of(folder, key)}"


def trees_head(folder):
    """The same of a result of the trees: their wiki, and the adapter."""
    return f"# wiki {hashed(trees.cases().site)}, adapter {adapter_of(folder)}"


def official_head(folder, key=None):
    """The same of a result of the official tests."""
    return f"{official.first_line()}, {head(folder, {}, key).partition(', ')[2]}"


def result(cases, answers, first, judged=state_of):
    """The lines of results/{parser}-{version}.tsv: `first`, its head, and for each case no
    answer, only what became of it, as `judged` tells it."""
    return [first, "id\tcase\tstate\tlacks", *(
        "\t".join([case["id"], digest(case), judged(case, answer),
                   "yes" if not is_probe(case) and is_told_lacked(case["name"], answer) else ""])
        for case in cases for answer in [answers[case["id"]]])]


# What a parser is asked with. The rest of a case is for the judging.
ASKED = ("title", "text", "pages", "as", "language", "statistics")


def save_answers(path, first, some):
    """Writes the lines of a run behind what made them: the wikis and the adapter, by the head of its
    result."""
    with open(path, "w", encoding="utf-8") as file:
        for line in ({"head": first}, *some):
            file.write(json.dumps(line, ensure_ascii=False) + "\n")


def answers_in(path, first):
    """The lines of a run, which has to be of the wikis and the adapter as they are now."""
    head, *some = lines(path)
    if "head" not in head:
        raise Refused(f"the answers in {path.name} do not tell what made them: ask the parser anew")
    if head["head"] != first:
        raise Refused(f"the answers in {path.name} are of another adapter or wiki: "
                      "ask the parser anew")
    return some


def is_asked(case, saved):
    """Whether the line `saved` of a run, or None, is an answer to the case as it is now."""
    return saved is not None and all(saved.get(key) == case.get(key) for key in ASKED)


def new_ones(cases, saved):
    """The cases that the run with the lines `saved` was not asked as they are now."""
    by_id = once(saved)
    return [case for case in cases if not is_asked(case, by_id.get(case["id"]))]


def saved_answers(cases, saved, old, first):
    """The answers of a run by the ids of the `cases`, from its `saved` lines, to be judged anew.
    `old` are the lines of its result. They have to be of the wikis and the adapter as they are now
    (`first`), to the same questions, and of the very run that made the result."""
    if old[0] != first:
        raise Refused("the result is of another adapter or wiki: ask the parser again")
    states = {id_: state for id_, _, state, _ in (line.split("\t") for line in old[2:])}
    by_id = once(saved)
    for case in cases:
        one = by_id.get(case["id"])
        if not is_asked(case, one):
            raise Refused(f"the parser was not asked {case['id']} as it is now: ask it again")
        if one["state"] != states.get(case["id"]):
            raise Refused(f"the saved answers are of another run than the result ({case['id']})")
    return {case["id"]: by_id[case["id"]]["answer"] for case in cases}


def title_of(title, site):
    """The title of a page as the wiki has it: its namespace by its name, its first letter a
    capital."""
    prefix, colon, name = title.partition(":")
    spaces = site["query"]["namespaces"]
    ids = {one[key].lower(): id_ for id_, one in spaces.items() for key in ("name", "canonical")
           if one.get(key)}
    id_ = ids.get(prefix.lower()) if colon else None
    if id_ is None:
        return title[:1].title() + title[1:]
    return f"{spaces[id_]['name']}:{name[:1].title()}{name[1:]}"


def language_of(site):
    return site["query"]["general"]["lang"]


def statistics_of(numbers):
    """The numbers of a wiki by the names that MediaWiki's API gives them (`siprop=statistics`)."""
    return {**{name: numbers[name] for name in ("pages", "articles", "edits", "users")},
            "images": numbers["files"], "activeusers": numbers["activeUsers"],
            "admins": numbers["inGroups"]["sysop"]}


def made_up(file, prefix):
    """The cases for a function or a variable that MediaWiki answered with a text."""
    site, *answers = lines(file)
    return Cases(site, [], [
        {"id": f"{prefix}/{one['id']}", "kind": one["kind"], "name": one["name"],
         "title": title_of(one["title"], site), "text": one["text"], "pages": one["pages"],
         "expected": one["given"]["text"], "control": is_left(one), "language": language_of(site),
         **({"statistics": statistics_of(one["numbers"])} if "numbers" in one else {})}
        for one in answers if one["judged"] and one["kind"] == "call" and one["as"] == "text"])


def saved_pages():
    """The pages that our tests have and that count for one name, by their set and id."""
    return {(page["from"], page["id"]): page for page in lines(ANSWERS / "saved-pages.jsonl")}


def saved(prefix, source, files, counting):
    site, *answers = lines(SAVED / files[0])
    for file in files[1:]:
        other, *more = lines(SAVED / file)
        if other != site:
            raise Refused(f"{file} is of another wiki than {files[0]}")
        answers += more
    entities, more, items = [], {}, ""
    if "entities" in answers[0]:
        entities, order = answers[0]["entities"], answers[0]["order"]
        more = {"MediaWiki:Wikibase-SortedProperties": order}
        items = hashlib.sha256(json.dumps(entities).encode("ascii")).hexdigest()
        answers = answers[1:]
    by_id = once(answers)
    return Cases(site, entities, [
        {"id": f"{prefix}/{id_}", "kind": page["kind"], "name": page["name"],
         "title": title_of(by_id[id_]["title"], site), "text": by_id[id_]["text"],
         "pages": {**by_id[id_]["pages"], **more}, "expected": by_id[id_]["expanded"],
         "control": is_left({"text": by_id[id_]["text"],
                             "given": {"text": by_id[id_]["expanded"]}}),
         "language": language_of(site), "walks": walks(by_id[id_]["pages"]),
         **({"items": items} if items else {})}
        for (of, id_), page in counting.items() if of == source and page["kind"] != "tag"])


def probes():
    """The probes that MediaWiki answered, by the language of the wiki, which is the one that
    answered the cases of that language."""
    by_language = {}
    for one in lines(ANSWERS / PROBES):
        by_language.setdefault(one["language"], []).append(one)
    sites = {language: lines(ANSWERS / "languages" / f"{language}.jsonl")[0]
             for language in by_language}
    return {f"probes-{language}": Cases(sites[language], [], [
        {"id": one["id"], "title": title_of(one["title"], sites[language]), "text": one["text"],
         "pages": one["pages"], "as": one["as"], "elements": one.get("elements", []),
         "expected": one["expanded" if one["as"] == "text" else "classic"], "control": False,
         "page": one["classic"], "language": language} for one in some]) for language, some in by_language.items()}


def case_sets():
    """All cases that other parsers are asked, by the sets that one wiki answered: those whose
    answer is an expanded text, and the probes."""
    counting = saved_pages()
    return {
        "names": made_up(ANSWERS / MEDIAWIKI, "names"),
        **{language: made_up(ANSWERS / "languages" / f"{language}.jsonl", language)
           for language in COUNTED},
        **{prefix: saved(prefix, source, files, counting) for prefix, source, files in SAVED_SETS},
        **probes(),
    }


def by_its_page(case, about):
    """A probe as it is asked of a parser that gives no expanded text: its page has to show the
    words of MediaWiki's, as Parsoid's is compared. Who writes no HTML gives the words alone."""
    return case if wanted(case) == "html" else \
        {**case, "as": "plain" if gives_words(about) else "html", "elements": [],
         "expected": case["page"]}


def asked_of(about, cases):
    """The cases that a parser is asked, by its parser.json."""
    return cases if expands(about) else \
        [by_its_page(case, about) for case in cases if is_probe(case)]


def our_answers():
    """Those of mediawiki4s, in the protocol: they are compared as all others are."""
    found = {}

    def add(prefix, cases, answers):
        by_id = {answer["id"]: answer for answer in answers}
        for case in cases:
            answer = by_id[case["id"].removeprefix(f"{prefix}/")]
            text = {"failed": answer["failed"]} if "failed" in answer else \
                {"text": case["expected"]} if answer["same"] else \
                {"text": answer["given"]["text"]}
            lacks = [case["name"]] if is_lacked(answer, case["name"]) else []
            found[case["id"]] = {"id": case["id"], **text, "lacks": lacks}
    sets = case_sets()
    add("names", sets["names"].cases, lines(ANSWERS / "ours.jsonl"))
    in_languages = lines(ANSWERS / "ours-languages.jsonl")
    for language in COUNTED:
        add(language, sets[language].cases,
            [answer for answer in in_languages if answer["language"] == language])
    for answer in lines(ANSWERS / "ours-probes.jsonl"):
        found[answer["id"]] = {**answer, "lacks": []}
    pages = saved_pages()
    for prefix, source, _ in SAVED_SETS:
        for case in sets[prefix].cases:
            page = pages[source, case["id"].removeprefix(f"{prefix}/")]
            found[case["id"]] = {"id": case["id"], "text": page.get("text", case["expected"]),
                                 "lacks": [case["name"]] if page.get("lacks") else []}
    return found


def official_of(start, wikis, cases, judge, limits, version):
    """What became of the cases of one suite, and the answers. The first case tells of a parser that
    runs no Lua, which is not asked the others; nor is one whose adapter fails."""
    first, *rest = cases
    answers = answers_of(start, wikis[first["site"]], [first], limits, version)
    if is_told_lacked("invoke", answers[first["id"]]):
        return {first["id"]: official.State(official.digest(first), official.NO_LUA, "")}, answers
    if answers[first["id"]].get("by") != ADAPTER:
        for site in dict.fromkeys(case["site"] for case in rest):
            answers.update(answers_of(start, wikis[site], [
                case for case in rest if case["site"] == site], limits, version))
    states = {case["id"]: official.State(official.digest(case), official.state_of(
                  case, answers[case["id"]], judge[case["id"]].answer), "")
              for case in cases if case["id"] in answers}
    unknown = [id_ for id_, one in states.items() if one.state == UNKNOWN]
    return ({unknown[0]: states[unknown[0]]} if unknown else states), answers


def run_official(folder, about, suite, variant=None):
    """Asks the parser the official tests: all, which makes its result, or a suite."""
    version, judge = about["version"], official.judge_states()
    called = version_of(about, variant)
    found, wikis = official.asked_of_all(judge), official.wikis()
    if suite != "all":
        found = {suite: found[suite]}
    states = {}
    with open(cache() / "logs" / f"{folder.name}-{called}-official.log", "wb") as log, \
            open(cache() / "answers" / f"official-{folder.name}-{called}.{suite}.jsonl", "w",
                 encoding="utf-8") as file:
        start = container(built(folder, version, log), log, variant)
        for name, cases in found.items():
            of_suite, answers = official_of(start, wikis, cases, judge, LIMITS, version)
            states.update(of_suite)
            for id_, one in of_suite.items():
                file.write(json.dumps({"state": one.state, **answers[id_]}, ensure_ascii=False)
                           + "\n")
            print(f"{name}: {official.share(name, judge, states)}", flush=True)
    if suite == "all":
        (RESULTS / f"official-{folder.name}-{called}.tsv").write_text(official.written(
            official_head(folder, variant and variant["key"]), states), encoding="utf-8")


def run_words(folder, about):
    """Asks a parser that gives no expanded text for the pages of words.py, and writes its two
    results."""
    # It takes from here what every run has.
    import words
    version, judge, sets, want = about["version"], official.judge_states(), case_sets(), \
        words.wanted(about)
    shown = words.pages([case for some in sets.values() for case in some.cases],
                        lines(words.ANSWERED))
    tests = [{**case, "as": want} for case in official.asked_of_all(judge)[words.SUITE]]
    wikis, lines_, given = official.wikis(), {}, []
    with open(cache() / "logs" / f"{folder.name}-{version}-words.log", "wb") as log:
        start = container(built(folder, version, log), log)
        answers = {}
        for site in dict.fromkeys(case["site"] for case in tests):
            answers.update(answers_of(start, wikis[site], [
                case for case in tests if case["site"] == site], LIMITS, version))
        states = {case["id"]: official.State(official.digest(case), words.test_state(
            case, answers[case["id"]]), "") for case in tests}
        for some in sets.values():
            cases = words.asked(about, some.cases, shown)
            if not cases:
                continue
            found = answers_of(start, {"site": some.site, "entities": some.entities}, cases,
                               LIMITS, version)
            answers.update(found)
            for case in cases:
                lines_[case["id"]] = words.state_of(case, found[case["id"]])
            given += cases
    with open(cache() / "answers" / f"words-{folder.name}-{version}.jsonl", "w",
              encoding="utf-8") as file:
        for id_, answer in answers.items():
            state = states[id_].state if id_ in states else lines_[id_]
            file.write(json.dumps({"state": state, **answer}, ensure_ascii=False) + "\n")
    print("official tests:", dict(collections.Counter(one.state for one in states.values())))
    print("cases:", dict(collections.Counter(lines_.values())))
    (RESULTS / words.tests_file_of(folder.name, about)).write_text(
        official.written(official_head(folder), states), encoding="utf-8")
    (RESULTS / words.file_of(folder.name, about)).write_text("\n".join(result(
        given, answers, head(folder, sets), lambda case, _: lines_[case["id"]])) + "\n",
        encoding="utf-8")


def run_trees(folder, about, row):
    """Asks the parser for trees: of all cases, which makes its result, or of a row."""
    version, (site, cases) = about["version"], trees.cases()
    if row != "all":
        cases = [case for case in cases if case["row"] == row]
    with open(cache() / "logs" / f"{folder.name}-{version}-trees.log", "wb") as log:
        answers = answers_of(container(built(folder, version, log), log),
                             {"site": site, "entities": []}, cases, LIMITS, version)
    with open(cache() / "answers" / f"trees-{folder.name}-{version}.{row}.jsonl", "w",
              encoding="utf-8") as file:
        for case in cases:
            answer = answers[case["id"]]
            file.write(json.dumps({"state": trees.state_of(case, answer, site), **case,
                                   "answer": answer}, ensure_ascii=False) + "\n")
    for name in dict.fromkeys(case["row"] for case in cases):
        states = collections.Counter(trees.state_of(case, answers[case["id"]], site)
                                     for case in cases if case["row"] == name)
        print(f"{name}: " + ", ".join(f"{state} {number}" for state, number in states.items()))
    if row == "all":
        (RESULTS / f"trees-{folder.name}-{version}.tsv").write_text(
            "\n".join(trees.result(cases, answers, site, trees_head(folder))) + "\n",
            encoding="utf-8")


def program_of(name):
    """What a program was made with: its version of the parser and what installs that, its files and
    those that it shares. The adapter itself is not part of it."""
    folder = runs.PROGRAMS / name
    built_by = (folder / "Dockerfile").read_text(encoding="utf-8")
    files = [(str(path.relative_to(runs.PROGRAMS)), path.read_text(encoding="utf-8"))
             for path in sources(runs.PROGRAMS)
             if folder in path.parents or path.parent == runs.PROGRAMS and path.name in built_by]
    installed = [(path.name, path.read_text(encoding="utf-8"))
                 for path in (sources(PARSERS / name) if (PARSERS / name).is_dir() else [])
                 if path.parent == PARSERS / name and path.name != "parser.json"
                 and not path.name.lower().startswith("adapter")]
    return hashed([about_of(name)["version"], installed, files])


def about_of(name):
    """The parser of a program, by its parser.json; one of MediaWiki's own has it beside the
    program."""
    for folder in (PARSERS / name, runs.PROGRAMS / name):
        if (folder / "parser.json").is_file():
            return json.loads((folder / "parser.json").read_text(encoding="utf-8"))
    raise Refused(f"no parser is called {name}")


def runs_head(name):
    """The first line of a result of the programs."""
    return f"# program {program_of(name)}"


def built_program(name, version, log):
    """The image of a program: that of the parser's adapter with the program in it."""
    image = f"mediawiki4s-parser-features/{name}-program:{version.lower()}-{program_of(name)}"
    parser = ["--build-arg", f"PARSER={built(PARSERS / name, version, log)}"] \
        if (PARSERS / name).is_dir() else []
    found = subprocess.run(["docker", "build", "--tag", image, *parser, "--file",
                            str(runs.PROGRAMS / name / "Dockerfile"), str(runs.PROGRAMS)],
                           stdout=log, stderr=log, check=False)
    if found.returncode:
        raise Broken(f"the image of its program could not be built: see {log.name}")
    return image


def run_program(name, row):
    """Asks a parser's program the probes: all, which makes its result, or those of a row."""
    version = about_of(name)["version"]
    some = [case for case in runs.cases() if row in ("all", case["row"])]
    with open(cache() / "logs" / f"{name}-{version}-runs.log", "wb") as log:
        answers = answers_of(container(built_program(name, version, log), log), {}, some, LIMITS,
                             version, OF_PROGRAM)
    with open(cache() / "answers" / f"runs-{name}-{version}.{row}.jsonl", "w",
              encoding="utf-8") as file:
        for case in some:
            answer = answers[case["id"]]
            file.write(json.dumps({"state": runs.state_of(case, answer), **case,
                                   "answer": answer}, ensure_ascii=False) + "\n")
    for one in dict.fromkeys(case["row"] for case in some):
        states = collections.Counter(runs.state_of(case, answers[case["id"]])
                                     for case in some if case["row"] == one)
        print(f"{one}: " + ", ".join(f"{state} {number}" for state, number in states.items()))
    if row == "all":
        (RESULTS / f"runs-{name}-{version}.tsv").write_text(
            "\n".join(runs.result(some, answers, runs_head(name))) + "\n", encoding="utf-8")


def cache():
    root = os.environ.get("XDG_CACHE_HOME") or pathlib.Path.home() / ".cache"
    return pathlib.Path(root) / "mediawiki4s" / "perf" / "2026-12-30-parser-overview"


def container(image, log, variant=None):
    """What starts the parser: no network, no folder of this computer, a disk that it cannot
    write to, 2 GB of memory, no privileges. A `variant` sets some of its environment."""
    changed = [part for key, value in (variant or {}).get("environment", {}).items()
               for part in ("--env", f"{key}={value}")]

    def start():
        name = f"parser-features-{uuid.uuid4().hex[:12]}"

        def stop():
            subprocess.run(["docker", "kill", name], stdout=subprocess.DEVNULL,
                           stderr=subprocess.DEVNULL, check=False)
        return Program([
            "docker", "run", "--rm", "--interactive", "--name", name, "--network", "none",
            "--read-only", "--tmpfs", "/tmp:rw,size=256m,mode=1777", "--memory", "2g",
            "--memory-swap", "2g", "--cpus", "2", "--pids-limit", "256", "--cap-drop", "ALL",
            "--security-opt", "no-new-privileges", "--user", "65534:65534", *changed, image], log, stop)
    return start


def image_of(folder, version):
    """The name of a parser's image, another for each adapter: a run in another checkout does not
    put its image in the place of this one."""
    return f"mediawiki4s-parser-features/{folder.name}:{version.lower()}-{adapter_of(folder)}"


def built(folder, version, log):
    image = image_of(folder, version)
    found = subprocess.run(["docker", "build", "--tag", image, str(folder)], stdout=log,
                           stderr=log, check=False)
    if found.returncode:
        raise Broken(f"its image could not be built: see {log.name}")
    return image


def report(sets, answers):
    """How many cases of each set are in which state."""
    for name, some in sets.items():
        states = collections.Counter(state_of(case, answers[case["id"]]) for case in some.cases)
        print(f"{name}: " + ", ".join(f"{state} {number}" for state, number in states.items()))


def main(arguments):
    asked = dict(zip(arguments[1::2], arguments[2::2]))
    if len(arguments) % 2 == 0 or not asked.keys() <= {
            "--cases", "--only", "--official", "--trees", "--variant", "--judge", "--ask",
            "--runs", "--words"} or len(asked) > 1 and not asked.keys().isdisjoint(
                {"--runs", "--words"}) or asked.get("--words", "all") != "all" or \
            {"--trees", "--variant"} <= asked.keys() or \
            "--judge" in asked and (asked["--judge"] != "saved"
                                    or not asked.keys() <= {"--judge", "--variant"}) or \
            "--ask" in asked and (asked["--ask"] != "new"
                                  or not asked.keys() <= {"--ask", "--variant"}):
        print(__doc__, file=sys.stderr)
        return 2
    if "--runs" in asked:
        for part in ("logs", "answers"):
            (cache() / part).mkdir(parents=True, exist_ok=True)
        try:
            run_program(arguments[0], asked["--runs"])
        except (Broken, Refused) as broken:
            print(f"run.py: {arguments[0]} is not measured: {broken}", file=sys.stderr)
            return 1
        return 0
    folder = PARSERS / arguments[0]
    about = json.loads((folder / "parser.json").read_text(encoding="utf-8"))
    if not makes_pages(about) and "--trees" not in asked:
        print(f"run.py: {folder.name} makes trees only: ask it with --trees all", file=sys.stderr)
        return 2
    try:
        variant = variant_of(about, asked.get("--variant"))
    except Refused as refused:
        print(f"run.py: {refused}", file=sys.stderr)
        return 2
    if "--official" in asked and not expands(about):
        print(f"run.py: {folder.name} gives no expanded text, which these tests compare",
              file=sys.stderr)
        return 2
    version, called = about["version"], version_of(about, variant)
    for part in ("logs", "answers"):
        (cache() / part).mkdir(parents=True, exist_ok=True)
    if "--words" in asked:
        try:
            run_words(folder, about)
        except (Broken, Refused) as broken:
            print(f"run.py: {folder.name} is not measured: {broken}", file=sys.stderr)
            return 1
        return 0
    if "--official" in asked or "--trees" in asked:
        try:
            if "--trees" in asked:
                run_trees(folder, about, asked["--trees"])
            else:
                run_official(folder, about, asked["--official"], variant)
        except Broken as broken:
            print(f"run.py: {folder.name} is not measured: {broken}", file=sys.stderr)
            return 1
        return 0
    sets = case_sets()
    first = head(folder, sets, asked.get("--variant"))
    sets = {name: some._replace(cases=asked_of(about, some.cases)) for name, some in sets.items()}
    sets = {name: some for name, some in sets.items() if some.cases}
    if "--cases" in asked:
        sets = {asked["--cases"]: sets[asked["--cases"]]}
    if "--only" in asked:
        sets = {name: some._replace(
                    cases=[one for one in some.cases if one["id"] == asked["--only"]])
                for name, some in sets.items()}
        sets = {name: some for name, some in sets.items() if some.cases}
    cases = [case for some in sets.values() for case in some.cases]
    answers = {}
    try:
        if "--judge" in asked or "--ask" in asked:
            saved = answers_in(cache() / "answers" / f"{folder.name}-{called}.jsonl", first)
            new = {case["id"] for case in new_ones(cases, saved)} if "--ask" in asked else set()
            answers = saved_answers(
                [case for case in cases if case["id"] not in new], saved,
                (RESULTS / f"{folder.name}-{called}.tsv").read_text(encoding="utf-8").splitlines(),
                first)
        else:
            new = {case["id"] for case in cases}
        if new:
            with open(cache() / "logs" / f"{folder.name}-{called}.log", "wb") as log:
                start = container(built(folder, version, log), log, variant)
                for some in sets.values():
                    site = {"site": some.site, "entities": some.entities}
                    found = answers_of(start, site, [case for case in some.cases
                                                     if case["id"] in new], LIMITS, version)
                    answers.update({id_: at_our_address(answer, some.site, about.get("host"))
                                    for id_, answer in found.items()})
    except Refused as refused:
        print(f"run.py: {refused}", file=sys.stderr)
        return 2
    except Broken as broken:
        print(f"run.py: {folder.name} is not measured: {broken}", file=sys.stderr)
        return 1
    if "--only" in asked:
        for case in cases:
            print(json.dumps({**case, "answer": answers[case["id"]]}, ensure_ascii=False, indent=1))
        return 0
    report(sets, answers)
    part = f".{asked['--cases']}" if "--cases" in asked else ""
    save_answers(cache() / "answers" / f"{folder.name}-{called}{part}.jsonl", first, [
        {"state": state_of(case, answer), **case, "answer": answer}
        for case in cases for answer in [answers[case["id"]]]])
    if not part:
        RESULTS.mkdir(exist_ok=True)
        (RESULTS / f"{folder.name}-{called}.tsv").write_text(
            "\n".join(result(cases, answers, first)) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
