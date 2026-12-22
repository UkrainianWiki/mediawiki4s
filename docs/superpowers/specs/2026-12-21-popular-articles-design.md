# Popular articles: page views from the dumps and the REST API

## Intent

Each January Wikimedia Ukraine publishes the most read articles of the Ukrainian Wikipedia
([2025](http://blog.wikimedia.org.ua/2026/01/13/most-popular-2025/)), and its campaigns pick
articles by views: the
[2026 important-articles month](http://blog.wikimedia.org.ua/2026/06/16/upgrading-and-patroling-important-articles-month-2026/)
takes any article with more than 10,000 views in a year. This tool counts the views of every page
over any period and lists the top N, or every article over a threshold.

## What the sources give (checked 2026-12-21)

| Source | Gives | Lacks |
|---|---|---|
| REST `top` ([docs](https://doc.wikimedia.org/generated-data-platform/aqs/analytics-api/)) | 1,000 pages of a day or a month | a year; the monthly tops of uk.wikipedia for 2025-01 and 2025-09 answer 404; redirects apart |
| REST `per-article` | exact views of one title, by agent (`user`, `automated`, `spider`, `all-agents`) | enumeration: the title must be known |
| REST `aggregate` | a wiki's total | articles |
| [`pageview_complete`](https://dumps.wikimedia.org/other/pageview_complete/) dumps | every title of every wiki, daily and monthly, with page ids; `user` and `automated` | `spider`; the last day or two |
| [`country_project_page`](https://analytics.wikimedia.org/published/datasets/country_project_page/) | views per country and page, with noise added | small pages |

A page outside every monthly top 1,000 of 2025 had at most about 52,000 views (the ten tops that
exist end at 3,541 to 5,254), and the published 50th place had 199,020. So the tops find a top 50's
members, but not a long list's, nor the 10,000-view rule's.

A monthly file is 4 to 5 GB, but its rows are sorted by wiki (seven files of 2016 to 2026 sampled)
and bzip2 blocks decode on their own. The uk.wikipedia part of December 2025 is 36 MB, and its rows
add up to 55,497,356 views, exactly the REST aggregate. A row's page id is the target's when the
reader came through a redirect, so summing by id merges redirects and renames.

## Approaches

- **REST only:** union of the tops, then exact counts per title. Small, but no long list, and 2025
  already lacks two months.
- **Whole dumps:** complete, but over 50 GB a year.
- **Part of the dumps by byte range.** Complete, about 400 MB a year, kept locally afterwards.
  **Chosen**, with REST for what the dumps lack (all traffic) and as the check of the total.

## The design

- `pageviews` (`mediawiki4s-pageviews`, published; direct style): `Bzip2` (block marks at any bit,
  one block decoded alone), `RangeSource`, `WikiSlice` (bisects for the wiki, then reads forward),
  `SliceCounts` (views per page id), `SliceStore` (on disk, keyed by the file's ETag, because dumps
  are regenerated: the wiki's lines as the dump has them, shared by every version, and their counts
  under the counting format's name, so versions that count differently keep theirs side by side and
  a change of counting never downloads again), `Dumps` (`counts`, and `lines` for a rule the counts
  do not keep, such as the views of one day), and `PageviewsApi` (`top`, `article`, `total`).
- **Speed:** three files at once over the site's three shared connections, and the per-block work on
  several cores; measured on uk.wikipedia: a year downloads in about 3 minutes (39 s a month read one
  after another before: the search for the wiki's start, about ten sequential range reads, took 11.6 s
  of December's 15.8 s) and is counted again from the kept lines in 1 minute 21 s (4 minutes 7 s
  before). gzip stays: zstd reads the lines 0.5 s a month faster and would bring a native library;
  writing, where gzip was slow (8 s a month), is spread over the cores as one member per block.
- **Exclusions are configured:** a list per wiki kept with the bot (`exclusions/{wiki}.tsv`, changed
  by pull request), an operator's file added for one run, and a flag that leaves the wiki's list
  out.
- `bots/popular` (package `bots.popular`): the period as whole months and single days, `Ranker` over
  a `PageDirectory` port, the report, the command line. It reads only: no edits, and a login only when
  credentials are set, to read with an account's limits (`Sites.reader`).
- **Ranked by human views** (`user`), with all traffic (`all-agents`, the page and its redirects, as
  the published list counts) in a second column on request.
- Views without a page id go to the page that has the same title in the same file; the rest (special
  pages, files) are reported as a sum.
- A page that is now a redirect gives its views to its target; a page deleted since is listed, not
  dropped silently. The wiki's redirects into the article namespace are read with their targets
  first (from the redirect table's dump with every change since applied, else `list=allredirects`;
  kept for a day), every viewed redirect joins the article its target is today, chains followed,
  the candidates are resolved down to the last place's views, and every listed redirect counted
  toward an article that reaches it is asked of the wiki, so no article split between any number of
  ids is missed and none keeps a redirect it no longer has
  ([the design of that](2026-12-22-popular-exact-redirects-design.md)).
- **Technical traffic is a person's decision:** the tool shows the mobile share and flags one under
  5% or over 95%; an exclusion file takes titles with reasons, and the report lists them.
- At most three connections to the dumps, the site's limit; the User-Agent must carry a contact.

## Verified on 2025

The whole year was read (12 files, about 8 minutes; 32 seconds again from the store) and compared
with the published top 50. 49 of the 50 are among the first 60 by readers' views; each one's all
traffic is within 0.5% of the published number. The 50th has fewer readers' views than the 60th
place. Pages the published list left out as technical traffic are in the bot's list until a person
excludes them; the mobile share flagged two of the six. The dumps' total equals the REST API's in
nine months; March to May 2025, whose dumps were made again in October, differ by at most 0.13%.

## Not in this change

Lists limited to a category; the "1,000 views in a day" rule; per-country lists (an automatic daily
update on-wiki already makes them); saving pages to the wiki; publishing the module.
