# The public domain lists bot

Lists the authors whose works become free in Ukraine on 1 January of a year, with the part of Article 31 of Law No. 2811-IX that frees each, and what a person has to check. It reads uk.wikipedia, uk.wikisource, Wikidata and Commons, and writes files. It writes to no wiki. The rules are in [the design](../../docs/superpowers/specs/2026-12-31-public-domain-lists-design.md).

## Running it

```bash
sbt botsPublicDomainCli/assembly
export MEDIAWIKI4S_USER_AGENT='…'   # names the operator, with a contact
java -jar bots/public-domain/cli/target/mediawiki4s-public-domain.jar prepare --year 2027 \
  --wikidata "$DUMPS/wikidatawiki/entities/20261221/wikidata-20261221-links"
java -jar bots/public-domain/cli/target/mediawiki4s-public-domain.jar list --year 2027
```

- `prepare --year Y [--decisions FILE] [--wikidata DIR]` reads the sources and keeps what it read in `mediawiki4s/public-domain/Y/prepared.json` under `XDG_CACHE_HOME`, else `~/.cache`; the next run of the year replaces it. It is the only command that uses the network, and it needs `MEDIAWIKI4S_USER_AGENT` with a contact ([DECISIONS.md](DECISIONS.md)).
- `--wikidata DIR` adds the year's dead whom uk.wikipedia's category lacks: those with an article there, and those without one who were born or died in Ukraine, were its citizens or wrote in Ukrainian or Crimean Tatar. `DIR` is the folder of the links and dates of Wikidata's dump, [made once for a dump](../../dumps/wikidata/README.md#which-item-has-which-item-as-a-value) and read in seconds. Without it `prepare` says that they were not read.
- `list --year Y [--decisions FILE] [--top N] [--out DIR]` writes the files from the kept run, without the network, into `DIR` (`public-domain-Y` in the current folder). `N` is how many rows the press sheet takes (40).

| File | What it holds |
|---|---|
| `list.wiki` | the list for uk.wikipedia, in Ukrainian |
| `review.tsv`, `review.wiki` | every candidate, also those left out, with the reasons and the links to check them by |
| `press.md` | the data sheet for a press release, in Ukrainian |
| `commons.tsv` | the deletion requests and the artists that matter for Commons |
| `wikisource.tsv` | the listed authors who wrote or translated, with their uk.wikisource page |

## The decisions file

A TSV in UTF-8 that a person keeps, to close what the sources do not settle. Its first line is the header; empty lines and lines that start with `#` are skipped.

```
item	kind	value	source
Q101	rehabilitated	1956	https://example.org/list
Q102	died	1956	https://example.org/biography
Q103	include		https://example.org/why
Q104	exclude	not an author	
Q105	note	a remark for the row	
```

A wrong line, or a line about an item that the kept run does not know, stops the command with its line number, and nothing is written. An `include` line adds its item when `prepare` reads it, so run `prepare` with the same file again after adding one.
