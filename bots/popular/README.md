# Popular articles

`bots/popular` (the sbt project `botsPopular`) lists the most read articles of a Wikimedia wiki over
any period since 2015-07-01: for a yearly list such as the one Wikimedia Ukraine publishes, or for a
campaign that takes articles by their views. The wiki is named as the dumps name it, its language
code and project (`{language}.{project}`), and nothing in the bot is particular to one wiki but the
lists kept for it (below). It reads only: no login, no edits.

```bash
export MEDIAWIKI4S_USER_AGENT="{tool}/{version} ({contact page or address})"
CP="$(sbt -batch -error 'export botsPopular/Runtime/fullClasspath' | tail -n 1)"

# The 50 most read articles of a year, with all traffic beside the readers', as a wikitext table
java -cp "$CP" ua.org.wikimedia.mediawiki4s.bots.popular.Main --wiki {language}.wikipedia \
  --year 2025 --all-traffic --format wiki

# Every article read at least 10,000 times in the period
java -cp "$CP" ua.org.wikimedia.mediawiki4s.bots.popular.Main --wiki {language}.wikipedia \
  --from 2026-01-01 --to 2026-11-30 --min-views 10000 --format tsv --out articles.tsv
```

Wikimedia asks for a contact in the User-Agent; without one the bot does not start.

| Option | Meaning |
|---|---|
| `--wiki NAME` | the wiki, `{language}.{project}`, such as `de.wikipedia` or `uk.wikisource` |
| `--year YYYY`, or `--from DATE --to DATE` | the period, both days included, ending before today (UTC) |
| `--top N` | how many articles (50) |
| `--min-views N` | instead: every article with at least N views |
| `--all-traffic` | a second column with crawlers and scripts, as the lists up to 2025 were counted |
| `--exclude FILE` | titles to leave out beside the wiki's own list, one a line: the title, a tab, the reason |
| `--no-default-exclusions` | leave out the wiki's own list |
| `--format text`, `wiki` or `tsv` | the list's form |
| `--out FILE` | write the list there instead of the standard output |
| `--connections N` | connections to the dumps' site at once, 1 to 3 (3): [the site](https://dumps.wikimedia.org/) caps them at 3 per address and may block a client that uses more |
| `--cache DIR` | where the wiki's parts of the dumps are kept (`$XDG_CACHE_HOME/mediawiki4s/pageviews`, else `~/.cache/mediawiki4s/pageviews`) |

The list goes to the standard output, and what a person should check to the standard error. Exit
statuses: 0 done, 1 a source failed or a file could not be written, 2 a wrong option, 3 anything
else, such as no connection.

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

## What a person decides

Some articles are opened by an app or a link on a busy site, not by readers. Each wiki may have its
own list of titles to leave out, kept with the bot
([`exclusions/uk.wikipedia.tsv`](src/main/resources/ua/org/wikimedia/mediawiki4s/bots/popular/exclusions/uk.wikipedia.tsv):
the pages the list of 2025 left out), and changed by a pull request. The wikitable's column headers
are in the wiki's language where the bot has them (`labels/{language}.tsv` beside it, English
otherwise). `--exclude` adds titles for one
run, and `--no-default-exclusions` leaves the wiki's list out. The bot marks an article whose views
were under 5% or over 95% mobile, for a person to judge. The notes list everything left out, with its
views and the reason, and a title of the `--exclude` file that no page had (a typing error).

## Known gaps

- The dumps come a day or two late, a month's file on the first days of the next month.
- Page ids are looked up down to half of the last place's views. An article whose views are split
  between itself and a redirect that leads to it is always found, since one of them has at least
  half; one split between three ids or more, each under half of the last place, can be missed, and
  so can one reached through a chain of redirects (a double redirect: the wiki's `prop=redirects`
  lists only the redirects that lead to the page itself).
- A page deleted since the period is listed in the notes, not in the list.
- Not there yet: lists of one category or topic, the rule "1,000 views in a day", lists per country.
  Articles popular in Ukraine that the Ukrainian Wikipedia lacks are
  [listed daily](https://uk.wikipedia.org/wiki/Вікіпедія:Проєкт:Популярність/Статті_до_створення/Популярні_в_Україні)
  by another tool.
