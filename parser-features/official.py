#!/usr/bin/env python3
"""MediaWiki's own tests of Lua, Scribunto, Wikibase and ParserFunctions as cases for every parser.

official.py cases {out.jsonl}    writes the cases, each a page of a wiki of official/site.json
official.py counts {out.jsonl}   writes pages that tell how many tests each file of a suite has
official.py uncut {out.jsonl}    writes the files of Lua's tests, each with one cut taken back
official.py judged {answers}     from the answers of scripts/wikitext-truth.sh official to the cases:
                                 which tests MediaWiki passes, results/official-mediawiki.tsv, and
                                 what its wikis tell of themselves, official/siteinfo.jsonl
official.py asked {out.jsonl}    writes what every parser is asked: a line {"wiki","site",
                                 "entities"} for each wiki, then the cases that MediaWiki passes
official.py ours {answers} [{out.tsv}]
                                 from the answers of `wikitextTools/run official` to those cases what
                                 became of each: results/official-mediawiki4s.tsv

The suites are downloaded once, each at the commit and with the hash of official/suites.json, into
the folder of the Scala tests, $XDG_CACHE_HOME/mediawiki4s/suites (else ~/.cache/...). Their texts
never go into this repository: a result has the number of a test, a hash of its case and its state.
Run it with python3 -I.
"""

import contextlib
import collections
import hashlib
import io
import json
import os
import pathlib
import re
import shutil
import sys
import tarfile
import tempfile
import urllib.request

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from common import NOT_MEASURED, OWN, UNKNOWN, VARIANT, Refused, lines, once  # noqa: E402

HERE = pathlib.Path(__file__).resolve().parent
OFFICIAL = HERE / "official"
RESULTS = HERE / "results"
AGENT = "mediawiki4s (https://github.com/UkrainianWiki/mediawiki4s)"
ANSWER_SECONDS = 300

# A suite: what it is and where it comes from, as SuiteFiles.scala has it, the `kind` of its files
# (`modules` with tests in the form of Scribunto's TestFramework, `files` of Lua that throw, `parser
# tests` in MediaWiki's form), the address where a reader finds it (`about`), and the files that are
# run: the wiki and the page of each, and how many tests MediaWiki finds in it.
Suite = collections.namedtuple("Suite", "name version url root sha256 kind about files")
MODULES, LUA_FILES, PARSER_TESTS = "modules", "files", "parser tests"

# Lines of a file of Lua's tests that no parser is asked, from the first to the last.
Cut = collections.namedtuple("Cut", "file first last reason")

LOAD = "load"
DRIVER, LUA_TEST = "OfficialDriver", "LuaTest"
# The tags whose marks in the text the tests of mw.text take out.
TAGS = "<nowiki>NoWiki</nowiki>|<ref>General</ref>|<nowiki>PP-NoWiki</nowiki>"


def pinned():
    """The suites by their names."""
    found = json.loads((OFFICIAL / "suites.json").read_text(encoding="utf-8"))
    return {one["name"]: Suite(**one) for one in found}


def sites():
    return json.loads((OFFICIAL / "site.json").read_text(encoding="utf-8"))


def cuts():
    lines = (OFFICIAL / "lua-cuts.tsv").read_text(encoding="utf-8").splitlines()[1:]
    return [Cut(file, int(first), int(last), reason)
            for file, first, last, reason in (line.split("\t") for line in lines)]


def not_run():
    """The reasons for the files of tests that no parser is asked, by the suite and the path."""
    lines = (OFFICIAL / "not-run.tsv").read_text(encoding="utf-8").splitlines()[1:]
    return dict(line.split("\t") for line in lines)


# What a file of tests is called in a suite of each kind.
TEST_FILES = {MODULES: "Tests.lua", LUA_FILES: ".lua", PARSER_TESTS: ".txt"}


def check_all_told(suite, files, told):
    """Refuses a file of tests that is neither run nor `told` with a reason, and a reason for one
    that is run or not there."""
    end = TEST_FILES[suite.kind]
    run = {file + end for file in suite.files}
    left = {f"{suite.name}/{path}" for path in files if path.endswith(end) and path not in run}
    own = {path for path in told if path.startswith(f"{suite.name}/")}
    if left - own:
        raise Refused(f"{min(left - own)} is neither run nor in not-run.tsv")
    if own - left:
        raise Refused(f"not-run.tsv has {min(own - left)}, which is run or not there")


def cache():
    root = os.environ.get("XDG_CACHE_HOME") or pathlib.Path.home() / ".cache"
    return pathlib.Path(root) / "mediawiki4s" / "suites"


# The files

def sha(data):
    return hashlib.sha256(data).hexdigest()


def hash_of(files):
    """The hash of a suite's files, as SuiteFiles.scala makes it: a site may pack them anew."""
    return sha("".join(f"{path}\t{sha(files[path])}\n" for path in sorted(files)).encode())


def download(url):
    request = urllib.request.Request(url, headers={"User-Agent": AGENT})
    with urllib.request.urlopen(request, timeout=ANSWER_SECONDS) as answer:
        return answer.read()


def unpacked(suite, archive):
    """The files below the suite's root by their paths there. Nothing is written."""
    found = {}
    with tarfile.open(fileobj=io.BytesIO(archive), mode="r:gz") as packed:
        for one in packed:
            if one.isfile() and one.name.startswith(suite.root):
                path = pathlib.PurePosixPath(one.name[len(suite.root):])
                if path.is_absolute() or ".." in path.parts:
                    raise Refused(f"{suite.url}: the path of a file leaves its folder")
                found[str(path)] = packed.extractfile(one).read()
    return found


def files_of(suite, folder, fetch=download):
    """The suite's files, from the cache, or downloaded into it when they are not there as pinned.
    Another program, as the tests in Scala, may do the same meanwhile; then its files stay."""
    place = folder / f"{suite.name}-{suite.version}"
    if place.is_dir():
        kept = {str(path.relative_to(place)): path.read_bytes()
                for path in place.rglob("*") if path.is_file()}
        if hash_of(kept) == suite.sha256:
            return kept
    files = unpacked(suite, fetch(suite.url))
    if hash_of(files) != suite.sha256:
        raise Refused(f"{suite.name}: {suite.url} has {len(files)} files of {suite.root}, but not "
                      f"those that are pinned: their hash is {hash_of(files)}")
    folder.mkdir(parents=True, exist_ok=True)
    work = pathlib.Path(tempfile.mkdtemp(prefix=".part-", dir=folder))
    try:
        for path, data in files.items():
            (work / "new" / path).parent.mkdir(parents=True, exist_ok=True)
            (work / "new" / path).write_bytes(data)
        if place.exists():
            with contextlib.suppress(FileNotFoundError):
                place.rename(work / "old")
        try:
            (work / "new").rename(place)
        except OSError:
            if not place.is_dir():
                raise
    finally:
        shutil.rmtree(work)
    return files


def suites(folder):
    """Each suite with its files, by its name."""
    return {name: (suite, files_of(suite, folder)) for name, suite in pinned().items()}


# The cases

def halves(id_):
    """The two halves of the token of a case, as the driver gets them."""
    made = sha(id_.encode())[:16]
    return made[8:], made[:8]


def site_of(name, all_sites):
    """A wiki with what it has from the one that it is `like`."""
    own = all_sites[name]
    return {**site_of(own["like"], all_sites), **own} if "like" in own else own


def called(id_, call, *arguments):
    first, second = halves(id_)
    return {"id": id_, "text": "{{#invoke:" + "|".join(
        [DRIVER, call, *arguments, first, second, TAGS]) + "}}", "token": second + first}


def text_of(files, path, suite):
    if path not in files:
        raise Refused(f"{suite.name} has no file {path}")
    return files[path].decode("utf-8")


def modules(suite, files, driver, all_sites):
    """Of each file whether it loads, and its tests."""
    for name, file in suite.files.items():
        site = site_of(file["site"], all_sites)
        prefix = site.get("module", "Module")
        needed = {f"{name}Tests": f"{name}Tests.lua", "TestFramework": "TestFramework.lua",
                  **{path.removesuffix(".lua"): path for path in file.get("pages", [])}}
        pages = {**site.get("pages", {}), f"{prefix}:{DRIVER}": driver,
                 **{f"{prefix}:{module}": text_of(files, path, suite)
                    for module, path in needed.items()}}
        place = {"title": file["title"], "pages": pages, "site": file["site"]}
        stem = f"official/{suite.name}/{name}"
        yield {**called(f"{stem}/{LOAD}", LOAD, f"{name}Tests", "0"), **place}
        for number in range(1, file["tests"] + 1):
            yield {**called(f"{stem}/{number}", "run", f"{name}Tests", str(number)), **place}


def lua_files(suite, files, driver, all_sites, cut):
    """Each file is one test. Its lines keep their numbers when some are cut."""
    for name, file in suite.files.items():
        if f"{name}.lua" not in files:
            raise Refused(f"{suite.name} has no file {name}.lua")
        # A page is UTF-8, and these files are older: such a byte of a string is written as its number.
        lines = "".join(chr(byte) if byte < 128 else f"\\{byte}"
                        for byte in files[f"{name}.lua"]).split("\n")
        for one in cut:
            if one.file == name:
                lines[one.first - 1:one.last] = [""] * (one.last - one.first + 1)
        site = site_of(file["site"], all_sites)
        yield {**called(f"official/{suite.name}/{name}", "file", LUA_TEST, "0"),
               "title": file["title"], "site": file["site"],
               "pages": {**site.get("pages", {}), f"Module:{DRIVER}": driver,
                         f"Module:{LUA_TEST}": "\n".join(lines)}}


# The sections of a file of MediaWiki's parser tests that are read, by what they stand in.
SECTIONS = {"article": ("text", "endarticle"), "test": ("options", "wikitext", "html", "end"),
            "functionhooks": ("endfunctionhooks",)}
SECTION = re.compile(r"!!\s*(\w+)\s*")


def blocks(text, where):
    """The articles and tests of a file, each as its kind and its sections."""
    kind, found, current = None, {}, None
    for line in text.split("\n"):
        section = SECTION.fullmatch(line)
        name = section[1] if section else None
        if section and kind is None and name in SECTIONS:
            kind, found, current = name, {name: []}, name
        elif section and kind and name in SECTIONS[kind]:
            if name.startswith("end"):
                yield kind, {key: "\n".join(lines) for key, lines in found.items()}
                kind, current = None, None
            else:
                found[name], current = [], name
        elif section or line.startswith("!!") and not re.fullmatch(r"!! Version 2", line):
            raise Refused(f"{where}: nothing is known of {line}")
        elif kind:
            found[current].append(line)
    if kind:
        raise Refused(f"{where}: a {kind} has no end")


def with_options(base, options, all_sites, where):
    """The wiki like `base` that has the options of a test."""
    if not options:
        return base
    wanted = dict(line.split("=", 1) if "=" in line else (line, "")
                  for line in options.split("\n") if line.strip())
    for name, site in all_sites.items():
        if site.get("like") == base and site.get("options") == wanted:
            return name
    raise Refused(f"{where}: no wiki of site.json has {options}")


def parser_tests(suite, files, all_sites):
    """A test is a page and its HTML; the articles of a file are pages of its wiki."""
    for name, file in suite.files.items():
        where = f"{suite.name}/{name}"
        found = list(blocks(text_of(files, f"{name}.txt", suite), where))
        articles = {one["article"]: one["text"] for kind, one in found if kind == "article"}
        tests = [one for kind, one in found if kind == "test"]
        if len(tests) != file["tests"]:
            raise Refused(f"{where} has {len(tests)} tests, not {file['tests']}")
        for number, one in enumerate(tests, 1):
            if not {"wikitext", "html"} <= one.keys():
                raise Refused(f"{where}/{number} has no wikitext or no HTML")
            site = with_options(file["site"], one.get("options"), all_sites, f"{where}/{number}")
            more = site_of(site, all_sites)
            yield {"id": f"official/{where}/{number}", "title": file["title"],
                   "text": one["wikitext"], "pages": {**more.get("pages", {}), **articles},
                   "site": site, "html": one["html"],
                   **({"files": more["files"]} if "files" in more else {})}


def cases(suite, files, driver, all_sites=None, cut=None):
    """The cases of a suite, in the order of its files. `files` are its files by their paths."""
    all_sites = sites() if all_sites is None else all_sites
    if suite.kind == MODULES:
        return list(modules(suite, files, driver, all_sites))
    if suite.kind == LUA_FILES:
        return list(lua_files(suite, files, driver, all_sites, cuts() if cut is None else cut))
    return list(parser_tests(suite, files, all_sites))


def digest(case):
    """What tells that a case is no longer the one that was asked."""
    asked = [case["title"], case["text"], sorted(case["pages"].items()), case["site"],
             case.get("html", ""), case.get("files", {})]
    return sha(json.dumps(asked).encode("ascii"))[:8]


def passed(answer, token):
    """Whether the driver answered with the token and nothing else stands beside it."""
    return "failed" not in answer and answer.get("text", "").strip() == token


# What became of a case: its hash, its state and, for a page that MediaWiki answered, the hash of the
# expanded text, which is not here.
State = collections.namedtuple("State", "case state answer")
PASSED, FAILED, SLOW, UNSTEADY, NO_LUA = "passed", "failed", "slow", "unsteady", "no Lua"
JUDGE = "mediawiki"
# Over this part of a suite the driver is at fault, and not MediaWiki.
MOST_LEFT_OUT = 0.1

# What a parser has of a suite: the tests it passes of those that MediaWiki passes, how many
# MediaWiki does not pass, and the files that the parser could not read.
Share = collections.namedtuple("Share", "passed of left_out not_loaded")


def answer_hash(text):
    return sha(text.encode("utf-8"))[:16]


def is_passed(case, answer, expected):
    """Whether an answer passes. `expected` is the hash of MediaWiki's text for a page."""
    if "html" in case:
        return "failed" not in answer and answer_hash(answer.get("text", "")) == expected
    return passed(answer, case["token"])


def state_of(case, answer, expected):
    """What became of a case. Nothing is known of a parser whose adapter failed."""
    if answer.get("by") == "adapter":
        return UNKNOWN
    if answer.get("slow"):
        return SLOW
    return PASSED if is_passed(case, answer, expected) else FAILED


def is_load(id_):
    return id_.endswith(f"/{LOAD}")


def ids_of(tests):
    """The ids of one test or of some that stand together, `…/8-11`."""
    some = re.fullmatch(r"(.*/)(\d+)-(\d+)", tests)
    return [f"{some[1]}{n}" for n in range(int(some[2]), int(some[3]) + 1)] if some else [tests]


def reasons(text):
    """The tests of official/left-out.tsv with the reason of each."""
    return {id_: reason for line in text.splitlines()[1:]
            for tests, reason in [line.split("\t")] for id_ in ids_of(tests)}


def table_of_reasons():
    """The lines of official/left-out.tsv: tests, and why they are left out."""
    return [tuple(line.split("\t")) for line in
            (OFFICIAL / "left-out.tsv").read_text(encoding="utf-8").splitlines()[1:]]


def judged(asked, answers, why):
    """What MediaWiki passes, of two answers to each case. Each test that it does not pass must have
    a reason in `why`, and each reason such a test."""
    given = collections.defaultdict(list)
    for answer in answers:
        given[answer["id"]].append(answer)
    found = {}
    for case in asked:
        id_, two = case["id"], given[case["id"]]
        if len(two) != 2:
            raise Refused(f"{id_} has {len(two)} answers and not 2")
        right = [one["html"].strip() == case["html"].strip() if "html" in case
                 else passed({"text": one["expanded"]}, case["token"]) for one in two]
        state = UNSTEADY if right[0] != right[1] else PASSED if right[0] else FAILED
        if is_load(id_) and state != PASSED:
            raise Refused(f"{id_}: MediaWiki does not load it")
        if (state != PASSED) != (id_ in why):
            raise Refused(f"{id_} is {state} and has " + ("a" if id_ in why else "no") + " reason")
        found[id_] = State(digest(case), state,
                           answer_hash(two[0]["expanded"]) if "html" in case else "")
    tests = [one.state for id_, one in found.items() if not is_load(id_)]
    left = len(tests) - tests.count(PASSED)
    if left > MOST_LEFT_OUT * len(tests):
        raise Refused(f"MediaWiki does not pass {left} of {len(tests)} tests")
    return found


def written(first, states):
    return "\n".join([first, "id\tcase\tstate\tanswer",
                      *("\t".join([id_, *state]) for id_, state in states.items())]) + "\n"


def read(text, first, name):
    """The states of a result, which must have been made with what is here now."""
    head, _, *rows = text.splitlines()
    if head != first:
        raise Refused(f"{name} was made with other tests or another adapter: run it again")
    return {id_: State(*state) for id_, *state in (row.split("\t") for row in rows)}


def of_suite(name, states):
    return {id_: one for id_, one in states.items() if id_.startswith(f"official/{name}/")}


def share(name, judge, states, only=None):
    """What a parser has of the suite `name`, or of the tests `only` of it: a Share, or why there is
    none."""
    own = of_suite(name, states)
    if not own:
        return NOT_MEASURED
    for state in (NO_LUA, UNKNOWN):
        if any(one.state == state for one in own.values()):
            return state
    tests, left_out, right, not_loaded = 0, 0, 0, []
    for id_, wanted in of_suite(name, judge).items():
        if only is not None and id_ not in only:
            continue
        if wanted.state != PASSED:
            left_out += 1
            continue
        if id_ not in own or own[id_].case != wanted.case:
            raise Refused(f"{id_} is another test now, or was not asked: run it again")
        is_right = own[id_].state == PASSED
        if is_load(id_):
            if not is_right:
                not_loaded.append(id_.split("/")[2])
            continue
        tests += 1
        right += is_right
    return Share(right, tests, left_out, not_loaded)


def by_file(name, judge, states):
    """A Share for each file of the suite `name`; none for a parser that was not run."""
    if not isinstance(share(name, judge, states), Share):
        return {}
    files = {}
    for id_ in of_suite(name, judge):
        files.setdefault(id_.split("/")[2], set()).add(id_)
    return {file: share(name, judge, states, ids) for file, ids in files.items()}


def part_of(text):
    """The suite of a row of overview.tsv and the ids of its tests there, None for all of them:
    `lua`, or `parserfunctions/funcsParserTests/1-17, parserfunctions/stringFunctionTests/1`."""
    if "/" not in text:
        return text, None
    parts = text.split(", ")
    if len({part.split("/")[0] for part in parts}) != 1:
        raise Refused(f"{text}: a row has tests of two suites")
    return parts[0].split("/")[0], {id_ for part in parts for id_ in ids_of(f"official/{part}")}


def check_parts(texts, judge, names):
    """Refuses a test of the suites `names` that MediaWiki passes and that is of no row or of two."""
    left = {id_ for name in names for id_, one in of_suite(name, judge).items()
            if one.state == PASSED and not is_load(id_)}
    seen = set()
    for text in texts:
        name, ids = part_of(text)
        if ids and ids - judge.keys():
            raise Refused(f"no test is {min(ids - judge.keys())}")
        mine = {id_ for id_ in of_suite(name, judge) if not is_load(id_)} if ids is None else ids
        if mine & seen:
            raise Refused(f"{min(mine & seen)} is of two rows")
        seen |= mine
    if left - seen:
        raise Refused(f"{min(left - seen)} is of no row")


def results(parsers, folder, judge, parts=()):
    """What each parser has of the official tests: of each suite by its name (`suites`), of the tests
    of each row by what overview.tsv calls them (`parts`), and of each file of a suite (`files`).
    `parsers` gives for a name the name of its file and the head that it must have; one without a
    file is not measured. A result that is of no parser is refused."""
    # Those of a parser with another setting are read by variants.py.
    files = {path.name for path in folder.glob("official-*.tsv") if VARIANT not in path.name}
    files.discard(f"official-{JUDGE}.tsv")
    found = {}
    for name, (own, first) in parsers.items():
        file = f"official-{own}.tsv"
        states = read((folder / file).read_text(encoding="utf-8"), first, file) \
            if file in files else {}
        files.discard(file)
        found[name] = {"suites": {suite: share(suite, judge, states) for suite in pinned()},
                       "parts": {part: share(suite, judge, states, ids)
                                 for part in parts for suite, ids in [part_of(part)]},
                       "files": {suite: by_file(suite, judge, states) for suite in pinned()}}
    if files:
        raise Refused(f"results/{min(files)} is of no parser, or of another version of it")
    return found


def first_line():
    """The head of each result: the hash of all that the cases are made of."""
    files = [(name, (OFFICIAL / name).read_text(encoding="utf-8")) for name in (
        "driver.lua", "lua-cuts.tsv", "site.json", "siteinfo.jsonl", "suites.json",
        "wikibase-items.json")]
    return f"# tests {sha(json.dumps(files).encode('ascii'))[:8]}"


def judge_states():
    """What MediaWiki passes, as it is written here."""
    return read((RESULTS / f"official-{JUDGE}.tsv").read_text(encoding="utf-8"), first_line(),
                f"official-{JUDGE}.tsv")


def site_lines():
    """What each wiki of site.json tells of itself, with its limits."""
    told = {one["site"]: one for one in lines(OFFICIAL / "siteinfo.jsonl")}
    every = sites()
    found = {}
    for name in every:
        site = site_of(name, every)
        line = told.get(name) or told[every[name]["like"]]
        limits = {"expensive": site.get("settings", {}).get("wgExpensiveParserFunctionLimit"),
                  "entities": site.get("entityAccessLimit")}
        limits = {key: one for key, one in limits.items() if one}
        if not site.get("arbitraryAccess", True):
            limits["arbitraryAccess"] = False
        found[name] = {**line, "limits": limits}
    return found


def keep_judged(answers):
    """Writes what MediaWiki answered."""
    told = lines(answers)
    every = sites()
    # A wiki that only allows its pages less tells the same of itself.
    own = [json.dumps(one, ensure_ascii=False) for one in told if "site" in one
           if not {"entityAccessLimit", "arbitraryAccess"} & every[one["site"]].keys()]
    why = reasons((OFFICIAL / "left-out.tsv").read_text(encoding="utf-8"))
    states = {}
    for name, some in all_cases().items():
        states.update(judged(some, of_answers(name, told), {
            id_: reason for id_, reason in why.items() if id_.startswith(f"official/{name}/")}))
    if not why.keys() <= states.keys():
        raise Refused(f"no test is {min(why.keys() - states.keys())}")
    # The first line of the results is made of this file too.
    (OFFICIAL / "siteinfo.jsonl").write_text("\n".join(own) + "\n", encoding="utf-8")
    (RESULTS / f"official-{JUDGE}.tsv").write_text(written(first_line(), states), encoding="utf-8")


def wikis():
    """Each wiki of site.json as a parser is told of it, and the items it has."""
    items = json.loads((OFFICIAL / "wikibase-items.json").read_text(encoding="utf-8"))["entities"]
    every = sites()
    return {name: {"site": line, "entities": items if site_of(name, every).get("items") else []}
            for name, line in site_lines().items()}


def asked_of_all(judge):
    """The cases that every parser is asked, by their suites: those that MediaWiki passes."""
    found = {}
    for name, some in all_cases().items():
        for case in some:
            if judge.get(case["id"], State("", "", "")).case != digest(case):
                raise Refused(f"{case['id']} is not what MediaWiki was asked")
        found[name] = [case for case in some if judge[case["id"]].state == PASSED]
    return found


def keep_ours(answers, out=RESULTS / f"official-{OWN}.tsv"):
    judge, given = judge_states(), once(lines(answers))
    states = {case["id"]: State(digest(case),
                                state_of(case, given[case["id"]], judge[case["id"]].answer), "")
              for some in asked_of_all(judge).values() for case in some}
    pathlib.Path(out).write_text(written(first_line(), states), encoding="utf-8")


def of_answers(name, answers):
    return [one for one in answers if one.get("id", "").startswith(f"official/{name}/")]


def all_cases(folder=None):
    """All cases, by the names of their suites."""
    driver = (OFFICIAL / "driver.lua").read_text(encoding="utf-8")
    needed = suites(folder or cache())
    framework = "TestFramework.lua"
    shared = needed["scribunto"][1][framework]
    for suite, files in needed.values():
        check_all_told(suite, files, not_run())
    return {name: cases(suite, {framework: shared, **files}, driver)
            for name, (suite, files) in needed.items()}


def counting(found):
    """For each file of tests in modules a page that tells how many it has."""
    return [{**case, "id": case["id"].removesuffix(LOAD) + "count",
             "text": case["text"].replace("|load|", "|count|", 1)}
            for some in found.values() for case in some if case["id"].endswith(f"/{LOAD}")]


def uncut():
    """Each cut taken back alone: MediaWiki has to fail every one."""
    suite = pinned()["lua"]
    files = files_of(suite, cache())
    driver = (OFFICIAL / "driver.lua").read_text(encoding="utf-8")
    every = cuts()
    return [{**case, "id": f"{case['id']}-{one.first}"} for one in every
            for case in cases(suite, files, driver, cut=[cut for cut in every if cut != one])
            if case["id"] == f"official/lua/{one.file}"]


def every(found):
    return [case for some in found.values() for case in some]


def main(arguments):
    kept = {"judged": keep_judged, "ours": keep_ours}
    made = {"cases": lambda: every(all_cases()), "counts": lambda: counting(all_cases()),
            "uncut": uncut, "asked": lambda: [
                *({"wiki": name, **wiki} for name, wiki in wikis().items()),
                *every(asked_of_all(judge_states()))]}
    if not arguments or arguments[0] not in {**kept, **made} or \
            len(arguments) != 2 and not (arguments[0] == "ours" and len(arguments) == 3):
        print(__doc__, file=sys.stderr)
        return 2
    try:
        if arguments[0] in kept:
            kept[arguments[0]](*arguments[1:])
            return 0
        found = made[arguments[0]]()
    except Refused as refused:
        print(f"official.py: {refused}", file=sys.stderr)
        return 1
    with open(arguments[1], "w", encoding="utf-8") as file:
        # The wiki comes first: scripts/wikitext-truth.sh sorts the lines by it.
        file.writelines(json.dumps({"site": case["site"], **case} if "id" in case else case,
                                   ensure_ascii=False) + "\n" for case in found)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
