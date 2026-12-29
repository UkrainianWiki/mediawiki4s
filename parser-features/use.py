"""How much the wikis use each name: what `use/{wiki}-{date}.tsv` have, one file for each wiki that
is counted. `wikitextTools` writes them from a wiki's dumps (README.md)."""

# A name is used noticeably on a wiki that has it on this share of its pages and on as many pages.
NOTICEABLE_SHARE, NOTICEABLE_PAGES = 0.01, 100

# The libraries of Lua that our modules have. Of any other one they tell that they lack it.
OUR_LIBRARIES = {"mw.ext.ParserFunctions", "mw.ext.data"}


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
    return any(used["all"] >= max(NOTICEABLE_PAGES, NOTICEABLE_SHARE * count["pages"])
               for count in counts.values() for used in [count["names"].get(key)] if used)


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
