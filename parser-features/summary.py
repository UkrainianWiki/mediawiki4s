"""The small tables in percent that open the section "Other parsers" of docs/parser-features.md, by
the same cells as the tables by name. make.py calls it."""

import collections
import math

from common import COUNTED, FEWEST_CASES, table
from expansion import headed, is_telling
from run import ADAPTER, SAME

WIKIS = {"uk": "Ukrainian", "en": "English"}
NOT_RUN = "not run yet"

# An area with fewer cases has no share, and a table by use needs names that make this part of all
# uses on each wiki.
FEWEST_IN_AREA = 10
FEWEST_USES = 1 / 3

# The function that runs a module: a page cannot do without it, whatever else a parser has.
LUA = "invoke"


def share_right(cases, parser):
    """The share of `cases` that a parser has right, without those at which its adapter failed; None
    when there is no other, and for a parser without a result."""
    if parser["cells"] is None:
        return None
    found = [parser["cells"][case["id"]] for case in cases]
    known = [cell for cell in found if cell[0] != ADAPTER]
    return sum(cell == (SAME, "") for cell in known) / len(known) if known else None


def telling_in(cases, language):
    return [case for case in cases if case["language"] == language and is_telling(case)]


def by_area(cases, area_of, parsers, language):
    """For each area the number of cases that tell something, and the share that each has right. The
    areas stand in the order of all cases, the same for every language."""
    areas = {area_of(case): [] for case in cases}
    for case in telling_in(cases, language):
        areas[area_of(case)].append(case)
    return [(area, len(some), [share_right(some, parser) for parser in parsers])
            for area, some in areas.items() if some]


def spread(shares):
    """The mean of some wikis' shares with the lowest and the highest. `math.fsum` gives the same on
    every version of Python, where `sum` does not."""
    if not shares or None in shares:
        return None
    return math.fsum(shares) / len(shares), min(shares), max(shares)


def by_use(cases, parsers, counts, projects, language):
    """For each project the share of right cases, where a function or variable counts by how many
    pages of a wiki use it. Every wiki of a project counts the same. `covered` is the least that the
    names with enough cases make of all uses on a wiki, also on one where that is nothing and which
    therefore has no share."""
    by_name = collections.defaultdict(list)
    for case in telling_in(cases, language):
        by_name[case["name"]].append(case)
    right = {name: [share_right(some, parser) for parser in parsers]
             for name, some in by_name.items() if len(some) >= FEWEST_CASES and name != LUA}
    found = collections.defaultdict(list)
    for wiki, count in counts.items():
        used = {name: one["all"] for (kind, name), one in count["names"].items()
                if kind == "call" and name != LUA}
        weight = sum(pages for name, pages in used.items() if name in right)
        if any(used.values()):
            shares = [None if any(right[name][at] is None for name in used.keys() & right.keys())
                      else math.fsum(pages * right[name][at] for name, pages in used.items()
                                     if name in right) / weight
                      for at in range(len(parsers))] if weight else None
            found[projects[wiki]].append((weight / sum(used.values()), shares))
    return [{"project": project, "wikis": len(some), "covered": min(part for part, _ in some),
             "shares": [spread([shares[at] for _, shares in some if shares])
                        for at in range(len(parsers))]}
            for project, some in found.items()]


def lua(cases, parsers, counts, projects):
    """Which parsers run no module of any case, None for one without a result, and on how many
    pages of a project's wikis there is one: the lowest and the highest share."""
    asked = [case for case in cases if case["name"] == LUA and is_telling(case)]
    lacking = [None if share is None else share == 0
               for share in (share_right(asked, parser) for parser in parsers)]
    shares = collections.defaultdict(list)
    for wiki, count in counts.items():
        pages = count["names"].get(("call", LUA), {"all": 0})["all"]
        shares[projects[wiki]].append(pages / count["pages"])
    return lacking, [(project, min(some), max(some)) for project, some in shares.items()]


def percent(share):
    """A share in a cell. One that is nearly all or nearly nothing is not rounded to it."""
    if share is None:
        return "not measured"
    whole = round(100 * share)
    if whole == 100 and share < 1:
        return "over 99 %"
    return "under 1 %" if whole == 0 and share > 0 else f"{whole} %"


def between(low, high):
    low, high = percent(low), percent(high)
    return low if low == high else f"{low} to {high}".replace(" % to", " to")


def made(cases, area_of, parsers, counts, projects, parsoid):
    """All figures of the tables, as the JSON has them."""
    lacking, pages = lua(cases, parsers, counts, projects)
    return {
        "by_area": {language: by_area(cases, area_of, parsers, language) for language in COUNTED},
        "by_use": {language: by_use(cases, parsers, counts, projects, language)
                   for language in COUNTED},
        "lua": {"lacking": lacking, "pages": pages},
        "parsoid": parsoid,
    }


INTRODUCTION = (
    "**These cases were written for our own modules, which are changed until they pass.** So our "
    "column says how far that work is, and little about pages in general; the others met the cases "
    "here for the first time, so theirs are not what they would have with such work. Compare the "
    "other parsers with each other rather than with ours.")

COLUMNS = (
    "**MediaWiki, classic** is the judge, so it has 100 % by definition. **Parsoid** was not asked "
    "these cases. *n % of m pages* is measured with others: m made-up pages of "
    "[its own comparison](#where-mediawikis-two-parsers-differ) have a name of the area, and n % "
    "of them the text of the classic parser. *By design* was not measured: Parsoid gives a page's "
    "templates to MediaWiki's own preprocessor, which is the judge here, unless a developer's "
    f"option says otherwise. **XOWA** is {NOT_RUN}.")


def section(cases, area_of, parsers, counts, projects, parsoid):
    """The tables. `parsoid` has for an area how many pages were compared with the classic parser's
    and how many have the same text."""
    found = made(cases, area_of, parsers, counts, projects, parsoid)
    names = ["MediaWiki, classic", "Parsoid", *map(headed, parsers), "XOWA"]

    def beside_parsoid(area):
        if area not in parsoid:
            return "by design"
        pages, same = parsoid[area]
        return f"{percent(same / pages)} of {pages} pages"
    parts = [INTRODUCTION, COLUMNS, "### Cases right, by area",
             "Of the cases of an area, how many a parser has right to the character. Left out are "
             "cases that a parser may have right without the name: those in which MediaWiki leaves "
             "the call, and those whose answer is nothing, 0 or a word like `nil`. An area "
             "counts what we chose to ask, a rare function as much as a common one."]
    few = []
    for language, every in found["by_area"].items():
        areas = [one for one in every if one[1] >= FEWEST_IN_AREA]
        few += [f"on the {WIKIS[language]} wiki " + ", ".join(
            f"{area} ({number})" for area, number, _ in every if number < FEWEST_IN_AREA)
            for _ in range(len(areas) < len(every))]
        if areas:
            parts += [f"On the {WIKIS[language]} wiki:", table(["Area", "Cases", *names], [
                [area, str(number), "100 %", beside_parsoid(area), *map(percent, shares), NOT_RUN]
                for area, number, shares in areas])]
    if few:
        parts.append(f"Without a row, since they have fewer than {FEWEST_IN_AREA} cases: "
                     f"{'; '.join(few)}.")
    parts += ["### Functions and variables, by how many pages use them",
              "The same share by name, where a name counts by how many pages of a wiki use it, "
              "their templates included ([how that is counted](#gaps)). Each cell has the mean of "
              "a project's wikis, and in brackets the lowest and the highest. It is no share of "
              "pages that come out right: a page needs all of its names, and "
              "real pages seldom ask for the edges that our cases do. Modules "
              "(`#invoke`) are left out. *Covered* is how much of all "
              "uses the names with enough cases make, on the wiki with the least."]
    for language, uses in found["by_use"].items():
        covered = [one["covered"] for one in uses]
        if uses and min(covered) < FEWEST_USES:
            parts.append(
                f"By the cases of the {WIKIS[language]} wiki there is no such table: the names "
                f"with enough of its cases make as little as {percent(min(covered))} of all uses. "
                "The table by area has these cases.")
        elif uses:
            parts += [f"By the cases of the {WIKIS[language]} wiki:", table(
                ["Pages of", "Wikis", "Covered", *names],
                [[one["project"], str(one["wikis"]), percent(one["covered"]), "100 %", "by design",
                  *(percent(None) if some is None else percent(some[0]) if some[1] == some[2]
                    else f"{percent(some[0])} ({between(*some[1:])})" for some in one["shares"]),
                  NOT_RUN] for one in uses])]
    wikis = collections.Counter(projects[wiki] for wiki in counts)
    lacking = found["lua"]["lacking"]
    parts += ["### Pages that need Lua",
              "The share of pages, on the wiki with the lowest and on that with the highest, that "
              "call a module, mostly through a template. A parser that runs none cannot give such "
              "a page whole. The share may be too high, since a template may not reach the "
              "call on every page. A dash: the parser runs modules, which does not mean that it "
              "runs all of them.",
              table(["Pages of", "Wikis", *names], [
                  [project, str(wikis[project]), "–", "–",
                   *(percent(None) if lacks is None else between(low, high) if lacks else "–"
                     for lacks in lacking), NOT_RUN]
                  for project, low, high in found["lua"]["pages"]])]
    return parts
