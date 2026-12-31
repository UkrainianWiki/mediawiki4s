"""Parsers asked once more with a setting of their own changed, such as another engine for Lua: what
they have so beside what they have as they come. The cells of all other tables are of parsers as they
come. make.py calls this."""

import collections
import json

import expansion
import official
from common import VARIANT, Refused, percent, table
from run import ADAPTER, SAME

# `suites` has a share of each suite of official tests, `sets` one of each set of cases of `SETS`.
Variant = collections.namedtuple("Variant", "parser usual name about suites sets")
# The sets of cases that a table shows, by the beginnings of the ids.
SETS = {"modules": "Our cases of Lua modules", "items": "Our cases of modules and Wikidata"}


def share(cells, name):
    """How much of a set of cases is right, without those at which the adapter failed."""
    states = [state for id_, (state, _) in cells.items() if id_.startswith(f"{name}/")
              and state != ADAPTER]
    return states.count(SAME) / len(states)


def read(folder, results, cases, judge, head_of, official_head_of):
    """The variants that the parser.json of the parsers name, each with both of its results, which
    have to be there and to be of the cases as they are now. A result of no variant is refused."""
    files = {path.name for path in results.glob(f"*{VARIANT}*.tsv")}
    found = []
    for path in sorted(folder.glob("*/parser.json")):
        about = json.loads(path.read_text(encoding="utf-8"))
        for one in about.get("variants", []):
            own = f"{path.parent.name}-{about['version']}{VARIANT}{one['key']}"
            missing = {f"{own}.tsv", f"official-{own}.tsv"} - files
            if missing:
                raise Refused(f"results/{min(missing)} is not there: python3 -I parser-"
                                       f"features/run.py {path.parent.name} --variant {one['key']}")
            files -= {f"{own}.tsv", f"official-{own}.tsv"}
            cells = expansion.states_in(results / f"{own}.tsv", f"{path.parent.name} --variant "
                                        f"{one['key']}", cases, head_of(path.parent, one["key"]))
            states = official.read(
                (results / f"official-{own}.tsv").read_text(encoding="utf-8"),
                official_head_of(path.parent, one["key"]), f"official-{own}.tsv")
            found.append(Variant(about["name"], one["usual"], one["name"], one["about"], {
                suite: official.share(suite, judge, states) for suite in official.pinned()},
                {name: share(cells, name) for name in SETS}))
    if files:
        raise Refused(f"results/{min(files)} is of no variant of a parser")
    return found


def as_json(found):
    return [{"parser": one.parser, "name": one.name, "sets": one.sets,
             "suites": {suite: of._asdict() for suite, of in one.suites.items()}} for one in found]


def section(found, parsers, suites):
    """For each variant what it is and its shares beside those of the parser as it comes. `suites`
    has the names of the suites in words."""
    by_name = {one["name"]: one for one in parsers}

    def official_share(one):
        return f"{percent(one.passed / one.of)}, {one.passed} of {one.of}" \
            if isinstance(one, official.Share) else one
    return [part for one in found for usual in [by_name[one.parser]] for part in (
        f"**{one.parser} {one.name}.** {one.about}",
        table(["", f"{one.parser} {one.usual}", f"{one.parser} {one.name}"], [
            *([suites[suite], official_share(usual["suites"][suite]), official_share(of)]
              for suite, of in one.suites.items()),
            *([SETS[name], percent(share(usual["cells"], name)), percent(of)]
              for name, of in one.sets.items())]))]
