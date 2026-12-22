# Popular articles: every redirect of the wiki with its target, read once and kept for a day

## Intent

The popular bot ranks a wiki's articles by the views of their page ids in the dumps. A reader who
followed a redirect is counted under the target's id, so a redirect's own id has views only from
the time it was an article itself (an article later merged into another). The ranker adds those
views to the article the redirect leads to today, but it finds them only by looking ids up in the
order of their views, down to half of the list's last place, and through `prop=redirects` of the
articles it finds. So it can miss an article whose views are split between three ids or more, each
under half of the last place, and one reached through a chain of redirects (`prop=redirects` lists
only the redirects that lead to the page itself). The owner asked to close that gap
(`bots/popular/README.md`, "Known gaps").

## Decided by the owner

- **The redirects come from the API** with their targets, through a new typed `AllRedirects`
  binding in `core` (`list=allredirects`), read before the ranking;
  not from the monthly `redirect.sql.gz` (a month old at worst, and it needs a new reader) and not
  from the full history dumps (10 to 48 GB a run, and they hold no deleted page, the one case the
  older tables would add).
- **Today's state groups the views:** a merged article's views go to the article it leads to now,
  whenever the merge was.
- **The redirect list is kept for a day** in the bot's store, planned with the fix, not later, and
  so are the targets the bot resolved from it.
- **Lookups go by target, not by redirect:** an article with a million viewed redirects costs one
  lookup, not twenty thousand.
- **The merge list and the older dumps' tables are left out** for now; they may follow if a list
  shows a case they would settle.

## Goals

- An article's total is exact: its own id's views and those of every viewed id that is a redirect
  to it today, however many and however few, a chain of redirects followed to its end.
- The lookup stops at the list's last place, not at half of it: candidates are ranked by their
  exact totals before they are confirmed.
- The notes say, for every article of the list whose views came from more than one id, each id's
  title and views, and when the redirects were read.
- A second run on the same day reads no redirect list from the wiki, and resolves no target title
  it resolved before.
- The lookups grow with the number of distinct articles the viewed redirects lead to, never with the
  number of redirects.

## Non-goals

- A page deleted since the period: it stays in the notes as deleted, with its views, as now.
- When a merge happened, and a list of merges.

## Approaches

- **The API's list of redirects with their targets (chosen):** `list=allredirects` with
  `arprop=ids|title|interwiki`, targets in the article namespace: each row is a redirect's own id
  (`fromid`) and the title it leads to, 500 to an answer, so about 1,400 answers for the Ukrainian
  Wikipedia without a login (a guess: some 700,000 redirects), a few minutes, which the store saves
  on a second run. It lists redirects from every namespace that lead into the article namespace.
  It needs a typed binding, which `core` lacks.
- **The API's list of redirect pages (`list=allpages`, `apfilterredir=redirects`):** the existing
  `AllPages` binding, the same number of answers, but ids and titles only: every viewed redirect
  would be looked up on its own, so a million redirects of one article would be twenty thousand
  lookups.
- **The monthly redirect table:** 14 MB, one download; a month old at worst, a new SQL reader.
- **The full history dump:** every revision of every existing page; 10 to 48 GB a run, no deleted
  page.

## The design

- **The binding:** `modules/AllRedirects.scala` in `core`, a list module of a selection that is also
  a generator (`BindingSupport.selectedGenerator`, as `RecentChanges`): `ids` (`fromid`, a
  `PageId`), `title` (the target's `ns` and `title`), `fragment` and `interwiki` (each an `Option`,
  `None` when the server leaves the key out), `default` the server's `title`. Its fields and its
  refusals (`unique` beside the props it cannot take) are read from `ApiQueryAllLinks` in
  MediaWiki's PHP source (REL1_47). It comes with fixtures, a scripted spec, a line in
  `BindingsOracleSpec`, an entry of `TypedBindings`, the response oracle's reading of it
  (`OracleModules`, `Observer`; the seeder already makes redirects), `docs/coverage.md` and
  `CLAUDE.md`.
- **The port:** `PageDirectory.redirectTargets(): RedirectTargets`, every redirect that leads into the
  article namespace, each id with its target's title, and the instant they were read; interwiki
  rows are left out. `RedirectTargets` holds the ids as a sorted `Array[Long]`, beside each one the
  index of its target in a table of distinct titles packed as UTF-8 bytes end to end (as
  `PageTable` keeps its titles), so 700,000 redirects cost about 20 MB. `PageDirectory.articlesAt(
  titles): Map[String, Option[Article]]` resolves titles to today's articles, chains followed (the
  `redirects` of the query engine, as `lookup` already does for the targets of redirects).
- **The store:** `RedirectStore(folder)` keeps two files per wiki under `{cache}/redirects/`:
  `{wiki}.redirects.tsv.gz`, the redirects (a header with the format, the wiki and the instant, one
  `{id}\t{target}` line a redirect, an end mark with the count), and `{wiki}.targets.tsv.gz`, the
  titles resolved since (`{title}\t{article id}\t{article title}`, or the title alone when it leads
  to no article), with the same header and end mark. Each is written to a temporary file and moved
  into place; a file older than a day (`RedirectStore.MaxAge`), dated after now, of another wiki or
  format, or cut short is not used. `CachedDirectory(directory, store, wiki, now)` is the
  `PageDirectory` that `Main` builds: `redirectTargets` from the store when it has a fresh copy,
  else from the wiki, saved; `articlesAt` resolves from the store the titles it holds and asks the
  wiki for the rest, then saves the union; `lookup` and `redirectsOf` go to the wiki.
- **The ranker:**
  1. Takes the redirects once; the viewed ones are those with views in the tally. Their targets'
     distinct titles are resolved with one `articlesAt`, so a million redirects to one article are
     one title.
  2. Ranks the other ids by their exact totals: own views plus the views of the redirects that lead
     to them. Only the redirects' targets change place, so the order is the table's `mostViewed`
     with those targets merged in by their totals.
  3. Confirms the candidates in that order, in steps of 500 as now, and stops when the next
     candidate's total is under the list's last place.
  4. Still asks `prop=redirects` of the articles it confirms, so a redirect made since the list was
     read (within its day) is still counted; each id's views count once, as now.
- **The notes:** `Ranking` carries, per article whose views came from more than one id, the ids
  with their titles (the dumps' last title) and views, at most `Ranker.PartsShown` of them by views
  with the count of the rest, and the instant of the redirect list; `Render.notes` writes one line
  per such article of the list and one line with the instant.
- **Documents:** the gap's entry in `bots/popular/README.md` goes, replaced by how the redirects
  are read and kept; the popular articles design's paragraph and `CLAUDE.md`'s `botsPopular` entry
  say the same; the `Ranker` scaladoc.

## Proof

- Scripted specs: the ranker over a fake wiki (a split between three ids each under half of the last
  place; a double redirect; a redirect with a handful of views; no lookup of redirects without
  views; the stop at the last place; the parts of a combined article; a million redirects to one article
  resolved as one title); the binding (its fields over recorded fixtures, its exact parameters, its
  refusals, its generator form); the port over `ScriptedBackend` (every answer of
  `list=allredirects`, its exact parameters, interwiki rows left out); the store (both files' round trips,
  a stale file, another wiki, a file cut short, no temporary file left); the cached directory (the
  wiki once, then the store; after a day the wiki again; only unresolved titles asked); the notes.
- The response oracle on the container reads `allredirects` with every field claimed.
- The 2025 list of the Ukrainian Wikipedia run again and compared with the list verified before.
