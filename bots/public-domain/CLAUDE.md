# The public domain lists bot

It lists the authors whose works become free in Ukraine on 1 January of a year (Law No. 2811-IX, Article 31). The design is [2026-12-31-public-domain-lists-design.md](../../docs/superpowers/specs/2026-12-31-public-domain-lists-design.md), the operators' page [README.md](README.md), decisions and known gaps [DECISIONS.md](DECISIONS.md).

`botsPublicDomain` (`core/`, package `bots.publicdomain`) is the engine; `botsPublicDomainCli` (`cli/`) is the command line.

## What holds

- **The bot writes to no wiki.** It reads and writes files.
- **A list is never capped.** A hard case is listed with its review reason, never dropped.
- **Nothing is filled in from memory:** every fact names its source, and what the sources do not settle is a review reason that a person closes in the decisions file. Copyright law stays in this bot, not in the library.
- **Wikidata's dump (`--wikidata`, `DumpCandidates`) only names candidates:** no fact is taken from it, since it is some days old.

## The rule of a row

`Term.verdict` is a pure function of a person, the decisions and the year of the list, in this order:

1. An `Exclude` decision.
2. The death year: a `Died` decision, else the item's dates that have at least a year, with the year of the death category.
3. The rehabilitation year: a `Rehabilitated` decision, else uk.wikisource's field, of any year. A year from a uk.wikipedia article's text is a hint and never a source; it counts only after the death, and in the counted year or for one who died in it, and one that disagrees with uk.wikisource's year holds the row. A rehabilitated author with no year at all is held when the death rule would free them in the year of the list.
4. A rehabilitation after the death counts from its own year (part 6); one before it was in life, and the death counts (part 2), as for one in the death year, which gets no "in life" note.
5. An `Include` decision takes the hint's year and lets an unknown rehabilitation pass. It does not settle a death date, or rehabilitation years that disagree (also a hint against uk.wikisource): those need `Died` or `Rehabilitated`.
6. A row with a reason is for review. A row free in another year is told which.

Notes by occupation (`Occupations`) never hold a row back.
