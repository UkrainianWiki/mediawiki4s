"""How much the wikis use each name: what `use/{wiki}-{date}.tsv` have, one file for each wiki that
is counted. `wikitextTools` writes them from a wiki's dumps (README.md)."""

# A name is used noticeably on a wiki that has it on this share of its pages and on as many pages.
NOTICEABLE_SHARE, NOTICEABLE_PAGES = 0.01, 100

# It is noticeable there alone when every other wiki has it on a smaller share than this.
ELSEWHERE = 0.001

# It is much higher there: among so many most used names of the wiki, and of so many of no other.
HIGH_THERE, HIGH_ELSEWHERE = 50, 100

# The libraries of Lua that our modules have. Of any other one they tell that they lack it.
OUR_LIBRARIES = {"mw.ext.ParserFunctions", "mw.ext.TemplateStyles", "mw.ext.data"}


class Refused(Exception):
    """The files do not fit together."""


def read(folder, names, wikis):
    """The count of each wiki. `wikis` are those that may be there, `names` those of all wikis."""
    known = {(row["kind"], row["name"]) for row in names}
    counts = {}
    for file in sorted(folder.glob("*.tsv")):
        head, _, *rows = file.read_text(encoding="utf-8").splitlines()
        facts = dict(part.split("=") for part in head.removeprefix("# ").split())
        wiki = facts["wiki"]
        if wiki not in wikis:
            raise Refused(f"{file.name}: {wiki} is not a wiki that is counted")
        if wiki in counts:
            raise Refused(f"{wiki} is counted twice: remove the older file")
        used = {}
        for row in rows:
            kind, name, own, all_, scans = row.split("\t")
            if kind != "library" and (kind, name) not in known:
                raise Refused(f"{file.name}: no wiki has the {kind} {name}")
            used[kind, name] = {"own": int(own), "all": int(all_), "scans": int(scans)}
        counts[wiki] = {"date": facts["date"], "names": used,
                        **{key: int(facts[key]) for key in ("pages", "scans", "lacking")}}
    return counts


def largest(counts, key, wikis=None):
    """The largest share of pages that use the name `key`, their number and the wiki, among all
    counted wikis or those of `wikis`; `None` when none uses it."""
    shares = [(count["names"][key]["all"] / count["pages"], count["names"][key]["all"], wiki)
              for wiki, count in counts.items()
              if (wikis is None or wiki in wikis) and count["names"].get(key, {"all": 0})["all"]]
    return max(shares, default=None)


def ranked(counts, keys):
    """The names `keys`, those with the largest share on any wiki first, equal ones by name."""
    def order(key):
        found = largest(counts, key)
        return (-found[0] if found else 0, key[1], key[0])
    return sorted(keys, key=order)


def is_noticeable(counts, key):
    """Whether any wiki uses the name noticeably."""
    return any(is_noticeable_on(count, key) for count in counts.values())


def is_noticeable_on(count, key):
    used = count["names"].get(key, {"all": 0})["all"]
    return used >= max(NOTICEABLE_PAGES, NOTICEABLE_SHARE * count["pages"])


def needed(counts, kept, shown):
    """What each wiki shows that the others do not: the names noticeable there alone (`only`),
    those ranked much higher there (`high`), and whether it stays; and which redundant wikis have a
    name of `only` too, on no smaller share than `ELSEWHERE` (`also`). The wikis are tried one at a
    time, the largest first, each against those still in. Those of `kept` and `shown` always stay:
    our own tools work there, or their language shows something (`shown_by_language`)."""
    places = {wiki: {key: place for place, key in enumerate(ranked({wiki: count}, [
        key for key, used in count["names"].items() if used["all"]]), 1)}
        for wiki, count in counts.items()}
    still_in, found = set(counts), {}
    for wiki in sorted(counts, key=lambda wiki: (-counts[wiki]["pages"], wiki)):
        others = {other: counts[other] for other in still_in - {wiki}}
        only = [key for key in places[wiki] if is_noticeable_on(counts[wiki], key)
                and (largest(others, key) or (0,))[0] < ELSEWHERE]
        high = [key for key, place in places[wiki].items() if place <= HIGH_THERE
                and all(places[other].get(key, HIGH_ELSEWHERE + 1) > HIGH_ELSEWHERE
                        for other in others)]
        stays = bool(only or high) or wiki in kept or wiki in shown
        if not stays:
            still_in.remove(wiki)
        found[wiki] = {"only": only, "high": high, "stays": stays}
    redundant = [wiki for wiki in counts if wiki not in still_in]
    for wiki, place in found.items():
        have = {" ".join(key): [other for other in redundant if other != wiki and
                         (largest({other: counts[other]}, key) or (0,))[0] >= ELSEWHERE]
                for key in place["only"]}
        place["also"] = {key: others for key, others in have.items() if others}
    return found


def shown_by_language(cases, answers):
    """Those wikis of `cases`, each with its language and the case that would show its reason, for
    which MediaWiki answers this case in that language as in no other of `answers`."""
    shown = set()
    for wiki, (language, case) in cases.items():
        if case not in answers.get(language, {}):
            raise Refused(f"{wiki}: no answer in {language} to the case {case}")
        if all(of.get(case) != answers[language][case]
               for other, of in answers.items() if other != language):
            shown.add(wiki)
    return shown


def percent(share):
    if share < 0.001:
        return "<0.1%"
    if 0.999 < share < 1:
        return ">99.9%"
    return f"{100 * share:.0f}%" if share >= 0.1 and share <= 0.99 or share == 1 \
        else f"{100 * share:.1f}%"


def cell(found):
    """A share with its number of pages and its wiki."""
    return "–" if found is None else f"{percent(found[0])} ({found[1]:,}, {found[2]})"
