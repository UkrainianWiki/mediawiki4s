# Popular articles

The bot in `bots/popular` (the sbt projects `botsPopular`, the engine, in `core/`; `botsPopularUi`,
the local web UI, in `ui/`; and `botsPopularCli`, the command line, in `cli/`) lists the most read articles of a Wikimedia wiki over
any period since 2015-07-01: for a yearly list such as the one Wikimedia Ukraine publishes, or for a
campaign that takes articles by their views. The wiki is named as the dumps name it, its language
code and project (`{language}.{project}`), and nothing in the bot is particular to one wiki. What
a list leaves out and how a card names an article are a person's decisions, kept in a review table
([below](#the-review-table)). It reads only: it makes no edits, and it logs in only to read more at
once.

The bot is one jar, run on Java 21 or newer: build it with `sbt botsPopularCli/assembly`, which writes
`bots/popular/cli/target/mediawiki4s-popular.jar`.

```bash
export MEDIAWIKI4S_USER_AGENT="{tool}/{version} ({contact page or address})"
JAR=bots/popular/cli/target/mediawiki4s-popular.jar

# The 50 most read articles of a year, with all traffic beside the readers', as a wikitext table
java -jar "$JAR" --wiki {language}.wikipedia --year 2025 --all-traffic --format wiki

# Every article read at least 10,000 times in the period
java -jar "$JAR" --wiki {language}.wikipedia --from 2026-01-01 --to 2026-11-30 \
  --min-views 10000 --format tsv --out articles.tsv

# The same run in a page of the browser ([The local UI](#the-local-ui))
java -jar "$JAR" ui
```

Wikimedia asks for a contact in the User-Agent; without one the bot does not start.

Without credentials the bot reads the wiki anonymously. With a bot password in the environment
(`MEDIAWIKI4S_BOT_USER` as `{account}@{bot name}` and `MEDIAWIKI4S_BOT_PASSWORD`, or an OAuth 2
token in `MEDIAWIKI4S_OAUTH2_TOKEN`) it logs in first, before anything is counted, and reads as that
account. An account with `apihighlimits` (the groups `bot` and `sysop`; for a bot password, with
its "high-volume" grant) asks for 5,000 redirects and 500 page ids or titles a request, ten times
what an anonymous reader or any other account may (500 and 50), and is less likely to be told to
slow down (HTTP 429), which the bot waits out. The first line after the start says which: `reading
anonymously` or `reading as {account}`, with the limits. The bot needs no right beyond reading, and
logs out at the end.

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
  page that has since become a redirect (an article merged into another, a title renamed) gives its
  views to the article its target is today. Before ranking, the bot reads every redirect of the wiki
  into the article namespace with the title it names: from the newest dump of the wiki's
  [`redirect` table](https://www.mediawiki.org/wiki/Manual:Redirect_table) on
  [dumps.wikimedia.org](https://dumps.wikimedia.org/) (made
  [once a month](https://meta.wikimedia.org/wiki/Data_dumps)), one download instead of one request
  per 500 redirects, with every change since a day before the dump's run read from the wiki and
  applied. The list is read from the API (`list=allredirects`) instead, and the bot says
  why, when:
  - there is no dump of the last 28 days (the recent changes reach back 30,
    [`$wgRCMaxAge`](https://www.mediawiki.org/wiki/Manual:$wgRCMaxAge));
  - the newest run does not list the `redirect` or the `page` table
    (`no table redirect in the run …`): the bot does not take an older run in its place;
  - the dump cannot be read, or its site fails or is out of reach.

  Since the dumps are made once a month, in the last days before a new run's tables are ready the
  newest run is older than 28 days, and the bot then reads the API's list, which is slower but gives
  the same exact result.

  The count goes on, and the list is as complete, only slower to read. The changes are read so that
  the list is the wiki's as it is now, not as it was on the dump's day:
  - the pages that are redirects now and were made so or edited since (`rcshow=redirect`), each with
    its own title, which leads through it to its target;
  - the edits that turned a redirect into another page, tagged `mw-removed-redirect`, or blanked it,
    tagged `mw-blank` (MediaWiki tests blanking first:
    [`ContentHandler::getChangeType`](https://gerrit.wikimedia.org/g/mediawiki/core/+/refs/heads/master/includes/content/ContentHandler.php));
  - the articles created since, whose titles may now end a chain that led nowhere;
  - the deletion, move, import and merge logs: a deleted page by the id its entry keeps, a page
    restored, moved (both titles: a move may or may not leave a redirect behind), imported (an import
    makes no recent change) or merged asked of the wiki as it is now.

  A log entry of those kinds whose page is hidden from the reader (in practice removed vandalism or
  a suppressed title) is counted and told, and what it changed is not read. The targets of the
  redirects with views are resolved, each title once and a chain of redirects to its end: offline,
  from the [`page` table](https://www.mediawiki.org/wiki/Manual:Page_table) of the same dump run,
  for every title whose way the two tables finish in the article namespace and no change since
  touched, and through the API for the rest. A redirect loop leads to no article: both the dump's
  tables and the wiki stop where a title repeats, at a redirect. The list and the resolved titles, each with the
  titles it passed, are kept under `{cache}/redirects/` for a day from when the list was read whole;
  a later run that day reads only the changes since and resolves again the titles they touched. A suppressed deletion is in no log an
  anonymous reader sees, so the wiki is also asked about every listed redirect counted toward an
  article that reaches the last place, or that the wiki lists under such an article: a redirect the
  list still has and the wiki no longer does adds nothing, and one the list leads elsewhere gives its
  views where the wiki says. An article's views from all its redirects are therefore known however many there are and
  however few views each has, and the ids are looked up only down to the list's last place. The notes
  give the instant the redirects were read and where from and, for each article of the list whose
  views came from more than one id, those ids' titles and views (`combined:`, the ten most viewed and
  how many more).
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
  its own row by `page_id` stops the run before anything is written: delete one of the two from
  the table and run again. The UI's line adds that a count must come before the next decision,
  whose save would write both rows back. The numbers always come from the count: one changed in the table is rewritten by the
  next run.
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

## The local UI

`popular ui` runs the same count in a page of the browser, with the numbers, the flags and the
cards side by side:

```bash
java -jar "$JAR" ui
```

It takes no option (`ui --help` says so), reads the same environment as the command line (the
User-Agent's contact, the credentials) and prints the page's address,
`popular ui: http://127.0.0.1:{port}/{token}/`, which it opens in the desktop's browser where there
is one; elsewhere, open the printed address. The server listens on `127.0.0.1` only, on a port the
system picks, and every address carries a random token made at the start: a request without it, or
with another `Host`, is refused. It serves until the program is stopped (Ctrl-C).

The page has five steps:

1. **Run:** the wiki, the period and the other options of a count, with the review table's path.
   A path that names nothing (or an empty file) starts a new table; the progress's first line says
   so, or how many decisions the table held.
2. **Progress:** the count's lines and the dump files counted so far. One count runs at a time;
   closing the tab does not stop it, and the page shows where it is when opened again.
3. **Review:** every counted article with its numbers and flag, and the fields `leave_out` and
   `card_name`. Each decision is saved into the review table as it is made, so the table on disk
   stays the record and a spreadsheet can still edit it between sessions.
4. **Cards:** the cards as they would be written, drawn again after each decision.
5. **Write:** the list, the cards and the review table, each where the page says. Nothing is
   written before this step but the review table.

The page loads [htmx](https://htmx.org/) 4.0.2 (BSD-0-Clause) and the stylesheet of
[Codex](https://doc.wikimedia.org/codex/latest/) 2.9.0 (GPL-2.0-or-later), Wikimedia's design
system, from the bot itself, never from another site: their addresses, checksums and licences are
pinned in `ui/src/main/resources/ua/org/wikimedia/mediawiki4s/bots/popular/ui/assets/NOTICE.md`.

## Known gaps

- The dumps come a day or two late, a month's file on the first days of the next month.
- A page deleted since the period is listed in the notes, not in the list, and is not joined to the
  article it may have led to: a wrong title that drew readers and was deleted after a rename is
  lost to its article.
- A change hidden from the reader (a log entry of a deletion, move, import or merge whose page is
  hidden) is not read: a redirect it made or unmade keeps its place in the list. The run tells how
  many there were.
- A double redirect (a redirect whose target is itself a redirect) is an error on the wiki, not a
  chain: MediaWiki follows one redirect, so its readers see the middle redirect's page, and the
  dumps count them under that redirect's id. The bot joins that id, like any redirect's, to the
  article at the end of the chain, so those views count toward an article its readers did not see,
  and a reader who followed the link on the redirect's page counts twice. A page that was an article
  in the period and is a redirect now gives its views to the end of its chain too, where the wiki
  will lead once the double redirect is fixed. The wiki lists its double redirects on
  [Special:DoubleRedirects](https://www.mediawiki.org/wiki/Help:Redirects#Double_redirects) and bots
  fix them within days, so these views are few.
- The page and redirect tables of one run are held in memory as rows: the Ukrainian Wikipedia's
  article namespace and redirects take a few gigabytes with the JVM; a larger wiki needs `-Xmx` to
  match.
- Whether Figma keeps an SVG's ids as the names of its layers on import has not been checked; if it
  does not, the layers of a card imported into Figma are named by hand.
- The cards' texts exist in Ukrainian and English only, and a card's title in Ukrainian only for
  Wikipedia.
- Not there yet: lists of one category or topic, the rule "1,000 views in a day", lists per country.
  Articles popular in Ukraine that the Ukrainian Wikipedia lacks are
  [listed daily](https://uk.wikipedia.org/wiki/Вікіпедія:Проєкт:Популярність/Статті_до_створення/Популярні_в_Україні)
  by another tool.
