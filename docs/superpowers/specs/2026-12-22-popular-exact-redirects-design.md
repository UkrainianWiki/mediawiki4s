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

## Amendments

Made with the owner after the first version of the branch was measured, on 2026-12-22.

- **An optional login:** with credentials in the environment the bot reads as that account
  (`Sites.reader`), so an account with `apihighlimits` asks for 5,000 redirects a request instead of
  500; without them it reads anonymously, as before.
- **The redirect table's dump, with the changes since (replaces "the redirects come from the API"
  where a dump is recent):** the API's list took most of a 30-minute run anonymously. The bot now
  reads the newest `redirect` table of the wiki's database dump (`dumps`' `RedirectDump` over a
  general reader of MariaDB dumps, `SqlDump`, and `DatabaseDumps`, the run named by the table's feed)
  when its run started within 29 days (`DumpedRedirects.Reach`; the recent changes keep 30), and
  the API's list otherwise, or when the dump cannot be read.
- **Only exact methods (the owner: no approximate speed-ups):** a list read on the dump's day is
  brought to the wiki's state now by reading every change since that can make or unmake a redirect
  (`PageDirectory.redirectChangesSince`, a `RedirectChanges`), checked in MediaWiki's source:
  - pages that are redirects now and were made so or edited since (`rcshow=redirect`,
    `rctype=edit|new`), each put in with its own title, which leads through it to its target;
  - edits tagged `mw-removed-redirect`, or `mw-blank` (`ContentHandler::getChangeType` tests
    blanking first, so a blanked redirect has only that tag; the tags are set for every edit through
    `PageUpdater`): their pages taken out;
  - articles created in the article namespace (`rcshow=!redirect`, `rctype=new`): a title only,
    touched, since a chain that led nowhere may lead to it now;
  - the deletion log (`delete`, `delete_redir` (a page moved over a redirect deletes it),
    `delete_redir2`: the page's id, kept as `logpage`, taken out; `restore`: asked), the move log
    (the old and the new title asked: `suppressredirect` says whether a redirect was left, and the
    page may have changed since), the import log (an import writes no recent change) and the merge
    log (each entry's own title asked, which covers both `merge` and `merge-into`); a title asked is
    read with `prop=info` without following redirects: a redirect is put in, any other page taken
    out.
  The pages taken out are removed first, then the redirects put in. A log entry of those kinds whose
  page is hidden from the reader (`RedirectChanges.hidden`) is counted and told, and what it changed
  is not read (see "Hidden log entries" below). A suppressed deletion is logged in the `suppress` log, which an anonymous
  reader cannot read at all: such a redirect stays in the list.
- **The guard for what no reader sees:** the ranker asks the wiki about every listed redirect counted
  toward an article that reaches the last place before it takes the next candidates, so a redirect
  the list still has and the wiki no longer does adds nothing. A redirect missing from the list keeps
  its views on its own id, which is looked up in its turn; a listed redirect the list leads to the
  wrong article (a retarget it missed) is also asked about when the wiki's `prop=redirects` puts it
  under an article that reaches the last place, since the list's answer would otherwise take its
  views there (the final review found the first version of this guard left that case out). This
  replaces the first version's "a redirect with a handful of views is added without being looked
  up".
- **Resolutions keep their path:** a resolved title keeps the titles it passed
  (`Resolution.via`, from the query engine's new `TitleMap.path`), so the cached directory brings a
  kept list up to date with the changes since its time and drops every kept resolution whose title,
  passed title or article a change touched (`Resolution.touchedBy`).
- **Measured on the Ukrainian Wikipedia's dumps of 2026-12-01:** the page table agreed with the API
  on 137,586 of 137,677 resolved titles; every one of the 91 others involved a page changed since the
  dump. The exact path, measured on the 2025 list, spent 13 of its 14 minutes resolving the
  137,742 targets through the API (about 2,755 anonymous requests and their 429 waits), so the page
  table is read too (below).
- **The dump readers have a module of their own:** `SqlDump`, `DatabaseDumps`, `RedirectDump`,
  `PageDump` and the HTTP client `Http` live in `dumps` (`mediawiki4s-dumps`, published), which
  `pageviews` and the bot depend on; a dump that cannot be read is a `DumpError` (`Http`, `NoFile`,
  `Damaged`), and `PageviewsError` stays the page views' own.
- **The offline resolver is library code:** `dumps.PageIndex` holds a run's `page` and `redirect`
  tables and follows a title through its redirects (`path`, `resolve`), as the measurement above
  did in a test kept outside the repository; over the same files it gives the same 137,586 of
  137,677. It keeps every row as an object: the Ukrainian Wikipedia's 5,417,426 pages and 1,159,138
  redirects took 32 s to read, in a 3.3 GB process (sbt included). A packed form, as `PageTable`
  is for the counts, is a follow-up if a bot needs a larger wiki.

Made with the owner after the final review, on 2026-12-23.

- **Titles resolved offline from the same run's tables:** the bot reads the `page` table of the
  redirect table's run (`DumpTables`, the newest run that has both, `PageIndex.latestRun`), of the
  article namespace only, and resolves offline every title whose way the two tables finish inside
  the article namespace and no change since touched (`DumpedTitles`: each redirect on the way has
  its row, names a page of the article namespace and no other wiki, the way ends at a page that is
  not a redirect, and no title or id of the way is in the changes); every other title (a redirect to
  a missing page, a way through another namespace or another wiki, a loop) is asked of the wiki, as
  before. Since every change since the run is in the changes, a title so resolved leads where the
  wiki would say.
- **Hidden log entries (the owner: no fallback):** a log entry hidden from the reader is in practice
  removed vandalism, a page whose title or text was suppressed for its language or for personal
  data. It is counted and told (`RedirectStep.HiddenChanges`), and the list and the kept
  resolutions are brought up to date with the other changes; it is never a reason to read the whole
  list again.
- **The change reads overlap what they follow:** the dump's changes are read from a day before its
  run began (a run takes more than its day; `DumpedRedirects.Reach` is 28 days so that the start
  stays inside the 30 days of recent changes), a kept list's from an hour before its instant
  (`RedirectChanges.Overlap`, for a change written with a time a little before it shows), and the
  API's list is brought up to date with the changes since its read began. A change read twice does
  no harm: the changes are the pages as they are now.
- **A kept list expires a day after it was read whole** (`RedirectTargets.firstReadAt`, kept in the
  store's header, format 3), however often a later run brought it up to date.
- **The dumps' site failing falls back to the API's list:** a `DumpError` or a transport failure of
  the feed or of a table (but an interrupt) is told (`DumpUnreadable`) and the API's list is read.
- **A table's file is streamed** (`Http.stream`): the rows are given as the file arrives, with no cap
  on its size, and a file that breaks off fails with `DumpError.Damaged` and is not read again (a
  retry after the rows started would give them twice).
- **Checked on the disposable MediaWiki 1.47:** `RedirectChangesContainerSpec` reads the list, makes
  every kind of change the bot follows (a new redirect, a retarget, a redirect made an article or
  blanked, an article made a redirect, a move with and without its redirect, a deletion, a deletion
  and restore) and finds, after the change read, the wiki's own list: the same ids, each leading to
  the same article.
- **Measured on the 2025 list (Ukrainian Wikipedia, anonymous, the dump of 2026-12-01):** the first
  run (no kept list) took 101 s instead of 868 s, in 3.9 GB: 137,570 of the 137,744 targets were
  resolved offline and 174 asked; the second, from the kept list, 31 s. Both lists are the same, to
  the byte, as each other and as the list the API-resolving path gave.
