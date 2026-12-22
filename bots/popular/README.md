# Popular articles

`bots/popular` (the sbt project `botsPopular`) lists the most read articles of a Wikimedia wiki over
any period since 2015-07-01: for a yearly list such as the one Wikimedia Ukraine publishes, or for a
campaign that takes articles by their views. The wiki is named as the dumps name it, its language
code and project (`{language}.{project}`), and nothing in the bot is particular to one wiki. What
a list leaves out and how a card names an article are a person's decisions, kept in a review table
([below](#the-review-table)). It reads only: no login, no edits.

The bot is one jar, run on Java 21 or newer: build it with `sbt botsPopular/assembly`, which writes
`bots/popular/target/mediawiki4s-popular.jar`.

```bash
export MEDIAWIKI4S_USER_AGENT="{tool}/{version} ({contact page or address})"
JAR=bots/popular/target/mediawiki4s-popular.jar

# The 50 most read articles of a year, with all traffic beside the readers', as a wikitext table
java -jar "$JAR" --wiki {language}.wikipedia --year 2025 --all-traffic --format wiki

# Every article read at least 10,000 times in the period
java -jar "$JAR" --wiki {language}.wikipedia --from 2026-01-01 --to 2026-11-30 \
  --min-views 10000 --format tsv --out articles.tsv
```

Wikimedia asks for a contact in the User-Agent; without one the bot does not start.

| Option | Meaning |
|---|---|
| `--wiki NAME` | the wiki, `{language}.{project}`, such as `de.wikipedia` or `uk.wikisource` |
| `--year YYYY`, or `--from DATE --to DATE` | the period, both days included, ending before today (UTC) |
| `--top N` | how many articles (50) |
| `--spare N` | articles counted beyond `--top`, to take the places of those the review leaves out (50) |
| `--min-views N` | instead: every article with at least N views (not with `--spare`) |
| `--all-traffic` | a second column with crawlers and scripts, as the lists up to 2025 were counted |
| `--review FILE` | the review table to apply: what to leave out, the cards' names ([The review table](#the-review-table)) |
| `--review-out FILE` | write the review table, filled with this count, there (it may be `--review`'s file) |
| `--flag-mobile-below P`, `--flag-mobile-above P` | mark an article whose mobile share is under P% (5) or over P% (95) for a person to look at |
| `--format text`, `wiki` or `tsv` | the list's form |
| `--out FILE` | write the list there instead of the standard output |
| `--connections N` | connections to the dumps' site at once, 1 to 3 (3): [the site](https://dumps.wikimedia.org/) caps them at 3 per address and may block a client that uses more |
| `--cards DIR` | also write the list's first articles as SVG cards and a sheet there ([Cards](#cards)) |
| `--card-rows N` | the articles of a card, 1 to 13 (10; with `--cards`, at most `--top`); fewer than 10 keep the sizes of 10 |
| `--bar-width PX` | the longest bar of the Figma template the sheet fills (with `--cards`; the square card's, 952) |
| `--cache DIR` | where the wiki's parts of the dumps are kept (`$XDG_CACHE_HOME/mediawiki4s/pageviews`, else `~/.cache/mediawiki4s/pageviews`) |

The list goes to the standard output, and what a person should check to the standard error. Exit
statuses: 0 done, 1 a source failed or a file could not be written, 2 a wrong option, 3 anything
else, such as no connection. A list that the review leaves short (`list short by {n}: raise
--spare`) ends with 1 before anything is written.

## Cards

`--cards DIR` writes the list's first ten articles (`--card-rows`) as four cards and a sheet, after
the list itself:

- `blue-square.svg` and `blue-story.svg`: the blue look of Wikimedia Ukraine's earlier cards, in
  Montserrat;
- `codex-square.svg` and `codex-story.svg`: the colours and type of
  [Codex](https://doc.wikimedia.org/codex/latest/), Wikimedia's design system, in Noto Sans;
- `cards.csv`: `rank,name,views,bar` for the Figma plugin
  [Google Sheets Sync](https://docs.sheetssync.app/special-data-types.md), each `bar` a width
  such as `612w`.

A square card is 1080 by 1080 pixels, a story 1080 by 1920. A bar's length follows its views. A
name too long for its bar goes onto two lines inside it; on a story the names stand above the bars.
A bar above a longer name is lengthened, so the bars keep the list's order. A name that does not fit
even so is cut with `…` and named on the standard error (`name cut on a card`): give it a shorter
name in the review table's `card_name`.

A card names an article by the review table's `card_name`, else by its item's label on Wikidata in
the wiki's language, else by its title. In Ukrainian a person's name loses its patronymic: three
capitalised words of which exactly one of the last two ends as a patronymic does (`-ич`, `-іч`,
`-івна`, `-ївна`, `-овна`, `-ична`) become the given name and the surname, so
`Шевченко Тарас Григорович` and `Юлія Анатоліївна Свириденко` read `Тарас Шевченко` and
`Юлія Свириденко`; each shortened name is named on the standard error, and a `card_name` is
kept as it is. The title and the footer come from the wiki's language file
(`labels/{language}.tsv`), English otherwise. The fonts are fetched once from commits pinned with
their SHA-256 and kept under `{cache}/fonts` (both are under the SIL Open Font Licence). The logos
are fetched from Commons as PNG at each run; a logo that cannot be fetched leaves its place empty
and is named on the standard error. When the cards fail, the list is already written: the bot
prints `cards not written: …`, naming the font or address that failed, and ends with status 1; so
does a failed Wikidata lookup (`suggested names not looked up: …`), which leaves the review table
without suggestions, also when no cards were asked for. An
empty list (a `--min-views` that nothing reaches) writes no cards and says so.

The cards name their fonts and do not hold them: open them where Montserrat and Noto Sans are
installed (Figma has both). Each part has an id that Google Sheets Sync can fill (`#title`,
`#period`, `#bar.1` to `#bar.10` (or the card's last row), `#rank.n`, `#name.n`, `#views.n`, `#logo.1`, `#logo.2`,
`#footer`). To fill a Figma template of your own: import `cards.csv` into a Google Sheet, name the
template's layers as the ids, set `--bar-width` to the template's longest bar, and sync.

## How the views are counted

- **Several files at once:** three dump files are read together, sharing the site's three
  connections, so that one file's search for the wiki overlaps another's download and counting;
  within a file the blocks are decoded, cut into lines, parsed and compressed for the cache on several
  cores. A year of a large wiki downloads in about three minutes and is counted again from the cache
  in under a minute and a half (uk.wikipedia, 2025).
- **Readers' views** rank the list: what Wikimedia's detection takes for people (`user`). They come
  from the [`pageview_complete` dumps](https://dumps.wikimedia.org/other/pageview_complete/readme.html),
  whole months where the period has them and single days elsewhere. Only the wiki's part of each file
  is downloaded, and it is kept as the dump has it, with its counts beside it: a second run over the
  same period reads the network only to see whether a file changed, and a version of the bot that
  counts differently makes its own counts from the kept part, without downloading it again.
- **Redirects and renames are merged**, because the dumps give the id of the page that was shown. A
  page that has since become a redirect (an article merged into another) gives its views to its
  target: the bot asks the wiki for the redirects of every article it looks up and adds their ids'
  views. For 2025's top 1,000 of uk.wikipedia that added 54,785 views to 688 articles and brought one
  article into the list; the run took 54 s instead of 33 s.
- **The total is checked:** the dumps' views of the whole wiki are compared with the
  [REST API](https://doc.wikimedia.org/generated-data-platform/aqs/analytics-api/)'s.
- **All traffic** is asked of the REST API for the article's title and each redirect that leads to it
  today (the wiki's `prop=redirects`).

## The review table

Some articles are opened by an app, a link on a busy site or a search burst, not by readers; and a
card may need a shorter name than the article's. Those are a person's decisions, made while looking
at the numbers and kept from one list to the next in one TSV file, the review table, which a
spreadsheet (Google Sheets) edits:

```bash
# Count, and write the table filled with what the bot knows
java -jar "$JAR" --wiki uk.wikipedia --year 2026 --review-out review-2026.tsv
# Fill leave_out and card_name in a spreadsheet, download it as TSV, then count again with it
java -jar "$JAR" --wiki uk.wikipedia --year 2026 --review review-2026.tsv \
  --review-out review-2026.tsv --out list-2026.txt --cards cards-2026/
```

| Column | Written by | Meaning |
|---|---|---|
| `place` | the bot | the article's place in the count, before anything is left out |
| `page_id` | the bot | the article's page id, which follows a rename |
| `title` | the bot | the article's title now |
| `readers` | the bot | readers' views in the period |
| `all_traffic` | the bot | all traffic, with `--all-traffic` only |
| `mobile` | the bot | the mobile share, a whole percent |
| `flag` | the bot | `perhaps not readers` when the share is outside `--flag-mobile-below` and `--flag-mobile-above` |
| `suggested_name` | the bot | the name a card would use: the Wikidata label, else the title, without a patronymic |
| `card_name` | a person | the name a card uses instead; empty takes the suggestion |
| `leave_out` | a person | why the article is left out of the list; empty keeps it |

- The bot counts `--top` + `--spare` articles and writes them in the count's order, left out or not,
  then every row of the table read in whose article this count does not have, with `place` empty, so
  that its decision is kept for another period. A list that loses more articles than `--spare`
  holds is refused before anything is written: raise `--spare`.
- A row of the table read in is matched to an article by `page_id` when it has one, else by `title`
  (`_` read as a space, letter case as written). A row without `page_id` for an article that has
  its own row by `page_id` stops the run before anything is written: keep one of the two. The numbers always come from the count: one changed in the table is
  rewritten by the next run.
- Columns are found by their header, so they may be reordered; the bot writes only its own columns
  back. `title` and `leave_out` must be there; blank lines and lines that start with `#` are skipped,
  and cells are trimmed. Two rows for one article are refused, naming the file.
- The notes name every article left out with its views and reason, each `card_name` used, the rows
  kept from the table that this count does not have, and `list: {n} of {top} articles ({k} left
  out, {s} spare unused)`.

The list of 2025 left these pages out
([the post](http://blog.wikimedia.org.ua/2026/01/13/most-popular-2025/)): a first table for
`uk.wikipedia` may start with these lines.

```text
title	leave_out
Національна суспільна телерадіокомпанія України	technical traffic: left out of the 2025 list
Радіо Свобода	technical traffic: left out of the 2025 list
YouTube	technical traffic: left out of the 2025 list
AWStats	technical traffic: left out of the 2025 list
ChatGPT	technical traffic: left out of the 2025 list
IMGSRC.RU	technical traffic: left out of the 2025 list
```

The wikitable's column headers are in the wiki's language where the bot has them
(`labels/{language}.tsv` in its resources, English otherwise).

## Known gaps

- The dumps come a day or two late, a month's file on the first days of the next month.
- Page ids are looked up down to half of the last place's views. An article whose views are split
  between itself and a redirect that leads to it is always found, since one of them has at least
  half; one split between three ids or more, each under half of the last place, can be missed, and
  so can one reached through a chain of redirects (a double redirect: the wiki's `prop=redirects`
  lists only the redirects that lead to the page itself).
- A page deleted since the period is listed in the notes, not in the list.
- Whether Figma keeps an SVG's ids as the names of its layers on import has not been checked; if it
  does not, the layers of a card imported into Figma are named by hand.
- The cards' texts exist in Ukrainian and English only, and a card's title in Ukrainian only for
  Wikipedia.
- Not there yet: lists of one category or topic, the rule "1,000 views in a day", lists per country.
  Articles popular in Ukraine that the Ukrainian Wikipedia lacks are
  [listed daily](https://uk.wikipedia.org/wiki/Вікіпедія:Проєкт:Популярність/Статті_до_створення/Популярні_в_Україні)
  by another tool.
