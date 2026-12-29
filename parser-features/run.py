#!/usr/bin/env python3
"""Asks another parser our cases and compares its answers with MediaWiki's.

run.py {parser}                  builds its image, asks it all cases and writes
                                 results/{parser}-{version}.tsv
run.py {parser} --cases {set}    asks one set of cases alone, and writes no result
run.py {parser} --only {id}      asks one case, and prints its answer beside MediaWiki's

The parser is a folder of parsers/, whose README has the protocol. The answers go to
$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-29-parser-adapters/ (else ~/.cache/...), never here.
Run it with python3 -I. It needs Docker; the parser runs without network.
"""

import collections
import hashlib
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
from common import COUNTED, MEDIAWIKI, is_lacked, is_left, lines, once  # noqa: E402

HERE = pathlib.Path(__file__).resolve().parent
ANSWERS = HERE / "answers"
PARSERS = HERE / "parsers"
RESULTS = HERE / "results"
SAVED = HERE.parent / "wikitext"

SAME, OTHER, FAILED, SLOW = "same", "other", "failed", "slow"

# How many of the last lines that a program wrote beside its answers are kept for a message.
KEPT = 20

Limits = collections.namedtuple("Limits", ["start", "case"])
LIMITS = Limits(start=180.0, case=10.0)

# A set of cases that one wiki answered: its siteinfo, the items it has, the cases.
Cases = collections.namedtuple("Cases", ["site", "entities", "cases"])

# The saved pages of our modules' tests: the set, its name in saved-pages.jsonl, its file.
SAVED_SETS = [
    ("expansions", "expansions", "expand/src/test/resources/expansions/mediawiki-1.47.jsonl"),
    ("expansions-en", "expansions in English",
     "expand/src/test/resources/expansions/mediawiki-1.47-en.jsonl"),
    ("modules", "modules", "lua/src/test/resources/modules/mediawiki-1.47.jsonl"),
    ("items", "items", "wikidata/src/test/resources/wikidata/mediawiki-1.47.jsonl"),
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

    def _read(self):
        for line in self.process.stdout:
            self.said.put(line)
        self.said.put(None)

    def tell(self, value):
        """Writes a line; a program that has ended is noticed when its answer is waited for."""
        try:
            self.process.stdin.write(json.dumps(value).encode("ascii") + b"\n")
            self.process.stdin.flush()
        except OSError:
            pass

    def hear(self, key, seconds):
        """The next line that is an object with `key`; None when there is none in time, and an
        EOFError when the program has ended."""
        until = time.monotonic() + seconds
        while True:
            try:
                line = self.said.get(timeout=max(0.0, until - time.monotonic()))
            except queue.Empty:
                return None
            if line is None:
                raise EOFError
            try:
                value = json.loads(line)
            except ValueError:
                value = None
            if isinstance(value, dict) and key in value:
                return value
            self.beside.append(line.decode("utf-8", "replace").rstrip())

    def end(self):
        """Lets it end by itself, and gives what it still said with an id."""
        try:
            self.process.stdin.close()
        except OSError:
            pass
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
        self.reader.join()
        self.process.stdout.close()
        try:
            self.process.stdin.close()
        except OSError:
            pass


def begun(start, site, limits, version):
    """A program that is ready for cases."""
    program = start()
    program.tell(site)
    try:
        ready = program.hear("ready", limits.start)
    except EOFError:
        ready = None
    if ready is None or ready["ready"] != version:
        program.stop()
        raise Broken("it did not start: " + "\n".join(program.beside) if ready is None else
                     f"it is version {ready['ready']} and not {version}")
    return program


def question(case):
    return {"id": case["id"], "title": case["title"], "text": case["text"],
            "pages": case["pages"], "want": "text"}


def answered(program, case, seconds):
    """The program's answer, which is `slow` or `died` when it gives none."""
    program.tell(question(case))
    try:
        answer = program.hear("id", seconds)
    except EOFError:
        code = program.process.wait()
        return {"id": case["id"], "failed": f"died with {code}", "died": True}
    if answer is None:
        return {"id": case["id"], "failed": "slow", "slow": True}
    if answer["id"] != case["id"]:
        raise Broken(f"asked {case['id']}, it answered {answer['id']}")
    if not (isinstance(answer.get("text"), str) or isinstance(answer.get("failed"), str)):
        raise Broken(f"its answer to {case['id']} has neither a text nor why it failed")
    return answer


def is_gone(answer):
    """Whether the program cannot be asked further after this answer."""
    return answer.get("died", False) or answer.get("slow", False)


def answers_of(start, site, cases, limits, version):
    """The answers by the ids of the cases. One program answers all, and after a death or a case
    that takes too long another goes on with the next. Such a case is asked once more, alone."""
    found, program = {}, None
    for case in cases:
        program = program or begun(start, site, limits, version)
        try:
            found[case["id"]] = answered(program, case, limits.case)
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
                found.update(answers_of(start, site, [case], limits, version))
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


def at_our_address(answer, site, host):
    """The answer of a parser that has the addresses of Wikimedia's wikis built in (`host`, with
    `{language}`), as if it had been told the address of the wiki that MediaWiki answered."""
    if host is None or "text" not in answer:
        return answer
    general = site["query"]["general"]
    own = re.escape(host.replace("{language}", general["lang"])) + r"(?![\w-]|\.\w)"
    text = re.sub(rf"(?:https?:)?//{own}", lambda _: general["server"], answer["text"])
    text = re.sub(rf"(?<![\w./-]){own}", lambda _: general["servername"], text)
    return {**answer, "text": text}


def state_of(case, answer):
    if answer.get("slow"):
        return SLOW
    if "failed" in answer:
        return FAILED
    return SAME if is_same(case["expected"], answer["text"]) else OTHER


def digest(case):
    """What tells that a case is no longer the one that was asked."""
    asked = [case["title"], case["text"], sorted(case["pages"].items()), case["expected"],
             case.get("items", "")]
    return hashlib.sha256(json.dumps(asked).encode("ascii")).hexdigest()[:8]


def is_told_lacked(name, answer):
    """Whether the parser says that it lacks `name`, or what `name` cannot do without: a module
    asks for an item, so a parser without `#invoke` has no `mw.wikibase`."""
    needed = {name, "invoke"} if name == "mw.wikibase" else {name}
    return not needed.isdisjoint(answer.get("lacks", []))


def result(cases, answers):
    """The lines of results/{parser}-{version}.tsv: no answers, only what became of them."""
    return ["id\tcase\tstate\tlacks", *(
        "\t".join([case["id"], digest(case), state_of(case, answer),
                   "yes" if is_told_lacked(case["name"], answer) else ""])
        for case in cases for answer in [answers[case["id"]]])]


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


def made_up(file, prefix):
    """The cases for a function or a variable that MediaWiki answered with a text."""
    site, *answers = lines(file)
    return Cases(site, [], [
        {"id": f"{prefix}/{one['id']}", "kind": one["kind"], "name": one["name"],
         "title": title_of(one["title"], site), "text": one["text"], "pages": one["pages"],
         "expected": one["given"]["text"], "control": is_left(one)}
        for one in answers if one["judged"] and one["kind"] == "call" and one["as"] == "text"])


def saved_pages():
    """The pages that our tests have and that count for one name, by their set and id."""
    return {(page["from"], page["id"]): page for page in lines(ANSWERS / "saved-pages.jsonl")}


def saved(prefix, source, file, counting):
    site, *answers = lines(SAVED / file)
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
         **({"items": items} if items else {})}
        for (of, id_), page in counting.items() if of == source and page["kind"] != "tag"])


def case_sets():
    """All cases whose answer is an expanded text, by the sets that one wiki answered."""
    counting = saved_pages()
    return {
        "names": made_up(ANSWERS / MEDIAWIKI, "names"),
        **{language: made_up(ANSWERS / "languages" / f"{language}.jsonl", language)
           for language in COUNTED},
        **{prefix: saved(prefix, source, file, counting) for prefix, source, file in SAVED_SETS},
    }


def our_answers():
    """Ours, in the protocol: they are compared as all others are."""
    found = {}

    def add(prefix, cases, answers):
        by_id = {answer["id"]: answer for answer in answers}
        for case in cases:
            answer = by_id[case["id"].removeprefix(f"{prefix}/")]
            text = {"text": case["expected"]} if answer["same"] else \
                {"failed": answer["failed"]} if "failed" in answer else \
                {"text": answer["given"]["text"]}
            lacks = [case["name"]] if is_lacked(answer, case["name"]) else []
            found[case["id"]] = {"id": case["id"], **text, "lacks": lacks}
    sets = case_sets()
    add("names", sets["names"].cases, lines(ANSWERS / "ours.jsonl"))
    in_languages = lines(ANSWERS / "ours-languages.jsonl")
    for language in COUNTED:
        add(language, sets[language].cases,
            [answer for answer in in_languages if answer["language"] == language])
    pages = saved_pages()
    for prefix, source, _ in SAVED_SETS:
        for case in sets[prefix].cases:
            page = pages[source, case["id"].removeprefix(f"{prefix}/")]
            found[case["id"]] = {"id": case["id"], "text": page.get("text", case["expected"]),
                                 "lacks": [case["name"]] if page.get("lacks") else []}
    return found


def cache():
    root = os.environ.get("XDG_CACHE_HOME") or pathlib.Path.home() / ".cache"
    return pathlib.Path(root) / "mediawiki4s" / "perf" / "2026-12-29-parser-adapters"


def container(image, log):
    """What starts the parser: no network, no folder of this computer, a disk that it cannot
    write to, 2 GB of memory, no privileges."""
    def start():
        name = f"parser-features-{uuid.uuid4().hex[:12]}"

        def stop():
            subprocess.run(["docker", "kill", name], stdout=subprocess.DEVNULL,
                           stderr=subprocess.DEVNULL, check=False)
        return Program([
            "docker", "run", "--rm", "--interactive", "--name", name, "--network", "none",
            "--read-only", "--tmpfs", "/tmp:rw,size=256m,mode=1777", "--memory", "2g",
            "--memory-swap", "2g", "--cpus", "2", "--pids-limit", "256", "--cap-drop", "ALL",
            "--security-opt", "no-new-privileges", "--user", "65534:65534", image], log, stop)
    return start


def built(folder, version, log):
    image = f"mediawiki4s-parser-features/{folder.name}:{version.lower()}"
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
    if len(arguments) % 2 == 0 or not asked.keys() <= {"--cases", "--only"}:
        print(__doc__, file=sys.stderr)
        return 2
    folder = PARSERS / arguments[0]
    about = json.loads((folder / "parser.json").read_text(encoding="utf-8"))
    version = about["version"]
    sets = case_sets()
    if "--cases" in asked:
        sets = {asked["--cases"]: sets[asked["--cases"]]}
    if "--only" in asked:
        sets = {name: some._replace(
                    cases=[one for one in some.cases if one["id"] == asked["--only"]])
                for name, some in sets.items()}
        sets = {name: some for name, some in sets.items() if some.cases}
    for part in ("logs", "answers"):
        (cache() / part).mkdir(parents=True, exist_ok=True)
    answers = {}
    try:
        with open(cache() / "logs" / f"{folder.name}-{version}.log", "wb") as log:
            start = container(built(folder, version, log), log)
            for some in sets.values():
                site = {"site": some.site, "entities": some.entities}
                found = answers_of(start, site, some.cases, LIMITS, version)
                answers.update({id_: at_our_address(answer, some.site, about.get("host"))
                                for id_, answer in found.items()})
    except Broken as broken:
        print(f"run.py: {folder.name} is not measured: {broken}", file=sys.stderr)
        return 1
    cases = [case for some in sets.values() for case in some.cases]
    if "--only" in asked:
        for case in cases:
            print(json.dumps({**case, "answer": answers[case["id"]]}, ensure_ascii=False, indent=1))
        return 0
    report(sets, answers)
    part = f".{asked['--cases']}" if "--cases" in asked else ""
    with open(cache() / "answers" / f"{folder.name}-{version}{part}.jsonl", "w",
              encoding="utf-8") as file:
        for case in cases:
            answer = answers[case["id"]]
            file.write(json.dumps({"state": state_of(case, answer), **case, "answer": answer},
                                  ensure_ascii=False) + "\n")
    if not part:
        RESULTS.mkdir(exist_ok=True)
        (RESULTS / f"{folder.name}-{version}.tsv").write_text(
            "\n".join(result(cases, answers)) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
