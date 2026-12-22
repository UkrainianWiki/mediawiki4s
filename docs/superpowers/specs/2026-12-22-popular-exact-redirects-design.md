# Popular articles: every redirect of the wiki, read once and kept for a day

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

- **The redirects come from the API**, all of the article namespace's, read before the ranking;
  not from the monthly `redirect.sql.gz` (a month old at worst, and it needs a new reader) and not
  from the full history dumps (10 to 48 GB a run, and they hold no deleted page, the one case the
  older tables would add).
- **Today's state groups the views:** a merged article's views go to the article it leads to now,
  whenever the merge was.
- **The redirect list is kept for a day** in the bot's store, planned with the fix, not later.
- **The merge list and the older dumps' tables are left out** for now; they may follow if a list
  shows a case they would settle.

## Goals

- An article's total is exact: its own id's views and those of every viewed id that is a redirect
  to it today, however many and however few, a chain of redirects followed to its end.
- The lookup stops at the list's last place, not at half of it: candidates are ranked by their
  exact totals before they are confirmed.
- The notes say, for every article of the list whose views came from more than one id, each id's
  title and views, and when the redirects were read.
- A second run on the same day reads no redirect list from the wiki.

## Non-goals

- A page deleted since the period: it stays in the notes as deleted, with its views, as now.
- Redirects outside the article namespace (a merged article was an article; one merged and then
  moved out of the namespace is missed).
- When a merge happened, and a list of merges.

## Approaches

- **The API's list of redirects (chosen):** `list=allpages` with `apfilterredir=redirects` in the
  article namespace, the existing `AllPages` binding: exact as of the run, no new data source;
  about 1,400 answers for the Ukrainian Wikipedia without a login (a guess: some 700,000
  redirects), a few minutes, which the store saves on a second run.
- **The monthly redirect table:** 14 MB, one download; a month old at worst, a new SQL reader.
- **The full history dump:** every revision of every existing page; 10 to 48 GB a run, no deleted
  page.

## The design

- **The port:** `PageDirectory.redirectIds(): RedirectIds`, every redirect of the article
  namespace with the instant it was read. `RedirectIds` holds the ids as a sorted `Array[Long]`
  (`contains` by binary search), so 700,000 ids cost about 6 MB, not a set of boxed numbers.
  `WikiPageDirectory` reads them with `wiki.pager(AllPages(…))`, every answer.
- **The store:** `RedirectStore(folder)` keeps one file per wiki, `{cache}/redirects/{wiki}.ids.gz`:
  a header (format, wiki, the instant it was read), the ids in order, one a line, and an end mark
  with their count, so a file cut short is noticed and read again. It is written to a temporary file
  and moved into place. A file older than a day (`RedirectStore.MaxAge`) is not used.
  `CachedDirectory(directory, store, wiki, now)` is the `PageDirectory` that `Main` builds: its
  `redirectIds` comes from the store when the store has a fresh copy, else from the wiki, saved;
  `lookup` and `redirectsOf` go to the wiki.
- **The ranker:**
  1. Takes the redirect ids once and looks up every one that has views in the tally (`lookup`,
     which follows chains to the final article).
  2. Ranks the other ids by their exact totals: own views plus the views of the redirects that lead
     to them. Only the redirects' targets change place, so the order is the table's `mostViewed`
     with those targets merged in by their totals.
  3. Confirms the candidates in that order, in steps of 500 as now, and stops when the next
     candidate's total is under the list's last place.
  4. Still asks `prop=redirects` of the articles it confirms, so a redirect made since the list was
     read (within its day) is still counted; each id's views count once, as now.
- **The notes:** `Ranking` carries, per article whose views came from more than one id, the ids
  with their titles (the dumps' last title) and views, and the instant of the redirect list;
  `Render.notes` writes one line per such article of the list and one line with the instant.
- **Documents:** the gap's entry in `bots/popular/README.md` goes, replaced by how the redirects
  are read and kept; the popular articles design's paragraph and `CLAUDE.md`'s `botsPopular` entry
  say the same; the `Ranker` scaladoc.

## Proof

- Scripted specs: the ranker over a fake wiki (a split between three ids each under half of the last
  place; a double redirect; a redirect with a handful of views; no lookup of redirects without
  views; the stop at the last place; the parts of a combined article); the port over
  `ScriptedBackend` (every answer of `list=allpages`, its exact parameters); the store (round trip,
  a stale file, another wiki, a file cut short, no temporary file left); the cached directory (the
  wiki once, then the store; after a day the wiki again); the notes.
- The 2025 list of the Ukrainian Wikipedia run again and compared with the list verified before.
