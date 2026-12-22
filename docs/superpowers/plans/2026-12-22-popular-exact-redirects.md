# Popular articles: exact redirects Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The popular bot reads every redirect of the article namespace once (kept for a day), so each article's total is exact and the lookup stops at the list's last place.

**Architecture:** A new port method `PageDirectory.redirectIds()` gives the wiki's redirects as a sorted id array (`RedirectIds`), read through the `AllPages` binding and kept by `RedirectStore` under the bot's cache folder; `CachedDirectory` chooses the store or the wiki. `Ranker` looks up every viewed redirect first, ranks the other ids by their exact totals and confirms them in that order.

**Tech Stack:** Scala 3.9, the bot's direct style on `Wiki[Identity]`, scalatest, `ScriptedBackend`.

**Spec:** `docs/superpowers/specs/2026-12-22-popular-exact-redirects-design.md`

## Global Constraints

- Bots use bindings, never raw calls: the redirects come from `wiki.pager(AllPages(params))`.
- Code style (CONTRIBUTING.md): no `var`, `null`, `return`, tuple accessors, fully qualified names or magic numbers; named constants; no default arguments; fatal warnings; `id.value` in strings; no `println`.
- Tests write typed expected values (`PageId(3)`); test data is neutral (`example.org`, made-up titles and ids).
- Every task ends green: `sbt -Dsbt.color=false "botsPopular/test"`; the last task runs the whole build: `sbt -Dsbt.color=false -J-Xmx12g scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck`.
- No personal data or local paths in files or commit messages; commit messages end with the session's attribution lines.

## Review Focus

1. A redirect the list read but which is an article again today (`lookup` says `Current`): it ranks as its own article, and nothing is added to the target it had.
2. A candidate that the list did not hold but `lookup` reports as a redirect (made within the store's day): its own views and those already joined to it go to its target, once.
3. A redirect whose target is not an article (`Redirect(None)`: the main page, another namespace, a broken redirect): its views join nothing and appear nowhere, as now.
4. A store file of another wiki, cut short, of an unknown format or dated in the future: not used, read again from the wiki, and the new file replaces it.
5. An id that comes both as a looked-up redirect and in `prop=redirects` of its article: counted once.

---

### Task 1: `RedirectIds` and `RedirectStore`

**Files:**
- Modify: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/Model.scala`
- Create: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/RedirectStore.scala`
- Test: `bots/popular/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/popular/RedirectStoreSpec.scala`

**Interfaces:**
- Produces: `final class RedirectIds private (ids: Array[Long], val readAt: Instant)` with `contains(id: PageId): Boolean`, `size: Int`, `foreach(use: PageId => Unit): Unit`; `object RedirectIds { def apply(ids: IterableOnce[PageId], readAt: Instant): RedirectIds }` (sorts, drops duplicates).
- Produces: `final class RedirectStore(folder: Path)` with `load(wiki: String, now: Instant): Option[RedirectIds]` and `save(wiki: String, redirects: RedirectIds): Unit`; `object RedirectStore { val MaxAge: Duration = Duration.ofDays(1); val Folder = "redirects" }`. The file is `{folder}/{wiki}.ids.gz`: line 1 `mediawiki4s-redirects\t1\t{wiki}\t{readAt}`, then one id a line in ascending order, last line `end\t{count}`. Written to a temporary file in the same folder and moved into place (`ATOMIC_MOVE`, `REPLACE_EXISTING`).

- [ ] **Step 1: Write the failing tests** in `RedirectStoreSpec` (a temporary folder per test):
  - `"RedirectIds" should "hold each id once, in order, and find them"`: `RedirectIds(Vector(PageId(9), PageId(3), PageId(9)), At)` has `size` 2, `contains(PageId(3))`, not `contains(PageId(4))`, and `foreach` gives `Vector(PageId(3), PageId(9))`.
  - `"RedirectStore" should "give back what it saved, with the time it was read"`: save then `load("xx.wikipedia", At.plusSeconds(60))` gives the same ids and `readAt == At`.
  - `it should "not use a list a day old or more"`: `load(wiki, At.plus(RedirectStore.MaxAge))` is `None`.
  - `it should "not use a list dated after now"`: `load(wiki, At.minusSeconds(1))` is `None`.
  - `it should "not give one wiki's list for another"`: saved for `xx.wikipedia`, `load("yy.wikipedia", …)` is `None`.
  - `it should "not use a file cut short or of another format"`: a file with the end mark removed, and one whose first line has format `2`, each load as `None`.
  - `it should "leave no temporary file behind"`: after `save`, the folder holds exactly `xx.wikipedia.ids.gz`.

- [ ] **Step 2: Run them to see them fail**

Run: `sbt -Dsbt.color=false "botsPopular/testOnly *RedirectStoreSpec"`
Expected: compile errors, `RedirectIds` and `RedirectStore` not found.

- [ ] **Step 3: Implement `RedirectIds` in `Model.scala` and `RedirectStore.scala`** as the Interfaces block says; `contains` by `java.util.Arrays.binarySearch`, imported (no qualified names). A file that does not parse is `None`, never an exception; an I/O failure of `save` propagates.

- [ ] **Step 4: Run them to see them pass**

Run: `sbt -Dsbt.color=false "botsPopular/testOnly *RedirectStoreSpec"`
Expected: 7 tests pass.

- [ ] **Step 5: Commit** `bots/popular` with the message "Popular articles: a wiki's redirect ids, kept for a day".

### Task 2: The port reads the redirects; `CachedDirectory`

**Files:**
- Modify: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/Model.scala` (`PageDirectory`)
- Modify: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/WikiPageDirectory.scala`
- Create: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/CachedDirectory.scala`
- Modify (fakes only, to compile): `RankerSpec.scala`, `RunSpec.scala` and any other `PageDirectory` in the bot's tests
- Test: `WikiPageDirectorySpec.scala`, `bots/popular/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/popular/CachedDirectorySpec.scala`

**Interfaces:**
- Consumes: `RedirectIds`, `RedirectStore` (Task 1).
- Produces: `PageDirectory.redirectIds(): RedirectIds`: every redirect of the article namespace now, with the instant it was read.
- Produces: `final class CachedDirectory(directory: PageDirectory, store: RedirectStore, wiki: String, now: () => Instant) extends PageDirectory`; `redirectIds()` is the store's list when `load(wiki, now())` gives one, else the directory's, saved; it reads at most once per instance. `lookup` and `redirectsOf` delegate.

- [ ] **Step 1: Write the failing tests**
  - `WikiPageDirectorySpec`: `"redirectIds" should "read every redirect of the article namespace over all answers"`: two scripted steps, `query("list" -> "allpages", "apfilterredir" -> "redirects", "apnamespace" -> "0", "aplimit" -> "max")` answering ids 5 and 7 with `"continue":{"apcontinue":"Next","continue":"-||"}`, then the same with `"apcontinue" -> "Next", "continue" -> "-||"` answering id 6 and no `continue`; the result `contains` 5, 6 and 7, has `size` 3, and `readAt` is the virtual clock's instant.
  - `CachedDirectorySpec` over a counting fake directory and a temporary store:
    - `"redirectIds" should "read the wiki once and then the store, within a day"`: two `CachedDirectory` instances one hour apart read the fake once; the second's ids and `readAt` equal the first's.
    - `it should "read the wiki again after a day"`: the second instance a day later reads the fake again and saves its newer `readAt`.
    - `it should "ask the wiki once per run, however often it is called"`: two calls on one instance, one read.
    - `"lookup" should "go to the wiki"`: the fake's answer comes back unchanged.

- [ ] **Step 2: Run them to see them fail**

Run: `sbt -Dsbt.color=false "botsPopular/testOnly *WikiPageDirectorySpec *CachedDirectorySpec"`
Expected: compile errors, `redirectIds` and `CachedDirectory` not found.

- [ ] **Step 3: Implement**
  - `PageDirectory.redirectIds()` with scaladoc (the article namespace only; a merged article was an article).
  - `WikiPageDirectory.redirectIds()`: `wiki.pager(AllPages(AllPagesParams().filterredir(AllPagesParams.Filterredir.Redirects).namespace(Namespace.Main)))`, folded into an id builder, so the rows are never held as a whole; `readAt` taken before the first request (`Instant.now()` through a `now: () => Instant` the class takes, so the spec passes the virtual clock's).
  - `CachedDirectory` as its Interfaces line says; the read-once rule with a `lazy val`.
  - The test fakes: `redirectIds()` returns an empty `RedirectIds` (Task 3 gives `RankerSpec`'s its own).

- [ ] **Step 4: Run them to see them pass**

Run: `sbt -Dsbt.color=false "botsPopular/test"`
Expected: all pass, the five new tests among them.

- [ ] **Step 5: Commit** with the message "Popular articles: the port reads every redirect of the article namespace, and a cached directory keeps them for a day".

### Task 3: The ranker groups by every viewed redirect and stops at the last place

**Files:**
- Modify: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/Ranker.scala`
- Modify: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/Model.scala` (`Ranking`, `Part`)
- Test: `bots/popular/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/popular/RankerSpec.scala`

**Interfaces:**
- Consumes: `PageDirectory.redirectIds()` (Task 2).
- Produces: `final case class Part(pageId: PageId, title: String, views: Long)`; `Ranking(rows: Vector[Ranked], deleted: Vector[LeftOut], parts: Map[PageId, Vector[Part]], redirectsAt: Instant)`, `parts` keyed by the article's id and present only for an article whose views came from more than one id, its own id first, then by views, most first. `title` is the tally's (`PageViews.title` with `_` as a space).

- [ ] **Step 1: Write the failing tests** in `RankerSpec`; the fake `Wiki` takes its redirect ids and answers `lookup` of a redirect id with `PageNow.Redirect(Some(target))`, recording what it was asked.
  - `"rank" should "find an article whose views are split between three ids, each under half of the last place"`: last place 100 (`Top(2)` over `1 -> 300`, `2 -> 100`); article 10 with 40 of its own and redirects 11 and 12 with 40 each: the list is `Article 1 -> 300, Article 10 -> 120`.
  - `it should "follow a redirect to the article at the end of a chain"`: redirect 21 (a double redirect on the wiki; the fake's `lookup` gives the final article 20, as `lookup` does) with 90, article 20 with 30: `Article 20 -> 120` ranks.
  - `it should "look up every viewed redirect, however few its views, and no other redirect"`: redirect ids 31 (3 views) and 32 (no views in the tally): `lookup` was asked about 31 and never about 32.
  - `it should "stop looking up at the last place"`: with `Top(1)` over `1 -> 100, 2 -> 99, 3 -> 60`, `lookup` is never asked about 3 (the old rule looked down to half, 50).
  - `it should "count a redirect that is an article again as its own"`: id 41 in the redirect ids, `lookup` says `Current`: it ranks with its own views only, and its old target gets nothing.
  - `it should "give the ids each combined article's views came from"`: for article 10 above, `parts(PageId(10))` is `Vector(Part(PageId(10), "Read as 10", 40), Part(PageId(11), "Read as 11", 40), Part(PageId(12), "Read as 12", 40))`, and `redirectsAt` is the fake's instant.
  - Update `"not look up pages far below the last place"` to the new floor (the last place itself), and keep the other existing tests passing unchanged in what they assert.

- [ ] **Step 2: Run them to see them fail**

Run: `sbt -Dsbt.color=false "botsPopular/testOnly *RankerSpec"`
Expected: the new tests fail (the three-way split and the chain are missed; 3 is looked up); `Part` and `Ranking.parts` do not compile until defined, so define them first with the old ranker filling `Map.empty`, then see the assertions fail.

- [ ] **Step 3: Implement the ranker**
  - At the start of `rank`: `val redirects = directory.redirectIds()`; the viewed ones are those with `tally.pages.viewsOf(id).nonEmpty`; look them all up in one `directory.lookup` (the engine splits them by the multi-value limit) and start `known` with the answers.
  - The joined views: for each looked-up redirect that leads to an article, its views add to that article's id (`boost: Map[PageId, Long]`).
  - The order of candidates: `tally.pages.mostViewed` without the redirect ids, with the boosted ids taken out and merged back in by their totals (own + boost), most first, ties by id. A lazy two-way merge of the boosted ids (few, sorted once) and the table's order (already sorted by own views, which are their totals) gives it without sorting the table again.
  - The floor: the next step's candidates are taken while their total is at least the last place's views (`Parts` goes); everything else (`settled`, `withRedirects`, `merged`, `result`, steps of 500) stays, so a redirect made since the list was read and found by `lookup` or by `prop=redirects` still joins its article once.
  - `parts` and `redirectsAt` filled from `merged`'s groups.
  - The class scaladoc says what the ranker now does and that a page deleted since is still only reported.

- [ ] **Step 4: Run them to see them pass**

Run: `sbt -Dsbt.color=false "botsPopular/test"`
Expected: all pass.

- [ ] **Step 5: Commit** with the message "Popular articles: every viewed redirect joins its article, and the lookup stops at the last place".

### Task 4: The notes, the wiring, the documents and the 2025 check

**Files:**
- Modify: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/Render.scala`
- Modify: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/Main.scala`
- Modify: `bots/popular/README.md`, `docs/superpowers/specs/2026-12-21-popular-articles-design.md` (lines 62 to 67), `CLAUDE.md` (the `botsPopular` entry)
- Test: `bots/popular/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/popular/RunSpec.scala`

**Interfaces:**
- Consumes: `Ranking.parts`, `Ranking.redirectsAt` (Task 3); `CachedDirectory`, `RedirectStore` (Task 2).

- [ ] **Step 1: Write the failing test** `"notes" should "say which ids an article's views came from, and when the redirects were read"`: a report whose list holds article 10 with the three parts of Task 3 gives the lines `redirects read 2026-01-02T03:04:05Z` and `combined: Article 10 = Read as 10 40 + Read as 11 40 + Read as 12 40`, in that order after the totals' line; an article with one id gives no `combined:` line.

- [ ] **Step 2: Run it to see it fail**

Run: `sbt -Dsbt.color=false "botsPopular/testOnly *RunSpec"`
Expected: the new test fails, no such lines.

- [ ] **Step 3: Implement**
  - `Render.notes`: the two kinds of line, for the reviewed list's articles only, in the list's order.
  - `Main.counted`: `CachedDirectory(WikiPageDirectory(wiki, () => Instant.now()), RedirectStore(options.cache.resolve(RedirectStore.Folder)), options.wiki, () => Instant.now())`, and a `tell` line when the redirects are read from the wiki (`reading the wiki's redirects`) and when they come from the store (`redirects from {readAt}`).
  - `bots/popular/README.md`: the gap's entry goes; the paragraph "Redirects and renames are merged" says that the bot reads every redirect of the article namespace before ranking, keeps the list for a day under `{cache}/redirects/`, joins each viewed redirect's views to the article it leads to now, chains followed, and lists the combined articles in the notes; the known gaps gain "a page deleted since the period is not joined to the article it may have led to" if it is not already said.
  - The popular articles design's paragraph and `CLAUDE.md`'s `botsPopular` entry say the same in a sentence each.

- [ ] **Step 4: Run the whole build**

Run: `sbt -Dsbt.color=false -J-Xmx12g scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck`
Expected: exit 0.

- [ ] **Step 5: The 2025 check:** run the bot of `origin/main` and then this branch's for the Ukrainian Wikipedia over 2025 with the dumps in the default cache (`--wiki uk.wikipedia --year 2025 --top 50 --out {file}`, the operator contact from `MEDIAWIKI4S_USER_AGENT`), keep both outputs under `~/.cache/mediawiki4s/perf/`, and compare them: the same 50, or each difference explained by a `combined:` line; and the branch's list against the published top 50 as the popular articles design's "Verified on 2025" did. Note the time the redirect read took and that a second run read the store.

- [ ] **Step 6: Commit** with the message "Popular articles: the notes name the combined articles; the bot keeps the wiki's redirects for a day".
