# Popular articles: exact redirects Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The popular bot reads every redirect into the article namespace with its target once (kept for a day, with the targets it resolved), so each article's total is exact, the lookups grow with the distinct targets, and the lookup stops at the list's last place.

**Architecture:** A typed `AllRedirects` binding in `core` reads `list=allredirects`. The bot's port gives the redirects as packed arrays (`RedirectTargets`: id → target title) and resolves titles to today's articles (`articlesAt`); `RedirectStore` keeps both under the bot's cache folder and `CachedDirectory` chooses the store or the wiki. `Ranker` resolves the viewed redirects' distinct targets, ranks the other ids by exact totals and confirms them in that order.

**Tech Stack:** Scala 3.9, the bot's direct style on `Wiki[Identity]`, scalatest, `ScriptedBackend`, the response oracle on the Docker container.

**Spec:** `docs/superpowers/specs/2026-12-22-popular-exact-redirects-design.md`

## Global Constraints

- Bots use bindings, never raw calls: the redirects come from `wiki.pager(AllRedirects(fields, params))`.
- The binding follows CLAUDE.md's "Adding a New API Action" and "The rule for response types": a field is plain when the server always sends it for its prop, `Option` only where the PHP source shows the server can leave it out, the reason in its scaladoc; entry points `apply()`, `apply(fields)`, `apply(fields, params)`, `generator(…)`; no default arguments; `{prefix}limit=max` through `BindingSupport.sized`.
- Code style (CONTRIBUTING.md): no `var`, `null`, `return`, tuple accessors, fully qualified names or magic numbers; named constants; fatal warnings; `id.value` in strings; no `println`.
- Tests write typed expected values (`PageId(3)`); fixtures and test data are neutral (`example.org`, made-up titles and ids; a recorded answer has its titles and ids replaced).
- Each task's tests are named in it; the last task runs the whole build: `sbt -Dsbt.color=false -J-Xmx12g scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck`.
- No personal data or local paths in files or commit messages; commit messages end with the session's attribution lines.

## Review Focus

1. A redirect the list read whose target title is a redirect itself today, or an article renamed since: `articlesAt` follows the chain to today's article, and the views join it once.
2. A redirect the list read that is an article again today, so the candidates hold its id: it ranks with its own views, and nothing of it joins the target it had.
3. A target that is not an article (the main page, another namespace through a chain, a broken redirect): the redirect's views join nothing and appear nowhere, as now.
4. A store file of another wiki, cut short, of an unknown format or dated in the future: not used, read again, and the new file replaces it; a targets file older than the redirects file is not used with it.
5. An id that comes both as a redirect of the list and in `prop=redirects` of its article: counted once.

---

### Task 1: The `AllRedirects` binding

**Files:**
- Create: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/AllRedirects.scala`
- Create: `core/src/test/resources/allredirects/` (`full.json`: every prop, a redirect with a fragment, one interwiki row, a `continue`; `plain.json`: the default prop)
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/AllRedirectsSpec.scala`
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/BindingsOracleSpec.scala`, `BindingStyleSpec.scala` if it lists bindings
- Modify: `apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/TypedBindings.scala`, `TypedBindingsSpec.scala`, `TypedExamplesSpec.scala` as `Redirects` (#52) did; regenerate `CoreTypedExamples.scala` (`sbt apidocsGen/run`)
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/OracleModules.scala`, `Observer.scala`, `ObserverSpec.scala`, `OracleCoverageSpec.scala`, and `Catalogue.scala` or `OracleTable` entries only if the run finds a difference to accept
- Modify: `docs/coverage.md` (`sbt coverageReport`, its own commit), `CLAUDE.md` (layering 7)

**Interfaces:**
- Produces: `object AllRedirects` with `ids: Fields["fromid" *: EmptyTuple, PageId *: EmptyTuple]`, `title: Fields["ns" *: "title" *: EmptyTuple, Int *: String *: EmptyTuple]`, `fragment: Fields["fragment" *: EmptyTuple, Option[String] *: EmptyTuple]`, `interwiki: Fields["interwiki" *: EmptyTuple, Option[String] *: EmptyTuple]`, `default` (= `title`); `apply()`, `apply(fields)`, `apply(fields, params: AllRedirectsParams)` giving a `ListModule[RowOf[N, V]] & GeneratorModule` (as `RecentChanges` does through `BindingSupport.selectedGenerator`), and `generator()`, `generator(params)` if the selected form does not already serve.

- [ ] **Step 1: Read `ApiQueryAllLinks::run` and `getAllowedParams` of MediaWiki REL1_47** (`includes/api/ApiQueryAllLinks.php`, the `allredirects` branch) and note, for the spec and the scaladoc: which keys each prop brings and when one is left out (`fragment` and `interwiki` when empty, by expectation), what `unique` refuses beside which props, and what the generator form gives (the redirect pages, or with `unique` their targets).
- [ ] **Step 2: Write the failing tests** in `AllRedirectsSpec`, scripted with `ScriptedBackend` and `Step.api`:
  - `"AllRedirects" should "send its props and the limit max, and read every field"`: `wiki.pager(AllRedirects(AllRedirects.ids ++ AllRedirects.title ++ AllRedirects.fragment ++ AllRedirects.interwiki)).all` sends `list=allredirects`, `arprop=fragment|ids|interwiki|title` (the order `propParameter` gives), `arlimit=max`, and reads `full.json`'s rows with `fromid == PageId(…)`, the fragment as `Some(…)` or `None`, the interwiki row's prefix.
  - `it should "follow the continuation"`: two answers, the second sent with the first's `arcontinue` and `continue`.
  - `it should "read the default prop"`: `AllRedirects()` sends `arprop=title` and reads `plain.json`.
  - `it should "refuse unique beside the props it cannot take, before anything is sent"`: per Step 1's finding; no request goes out (the backend holds no step).
  - `it should "give the redirect pages as a generator"`: `wiki.query.generator(AllRedirects(…)).pages` (the selected-generator form, one value for the list and the generator) sends `generator=allredirects` with `garlimit=max` and gives the redirect pages; with `unique`, their targets.
  - The `BindingsOracleSpec` line for the list and the generator form; `TypedBindings`' entry and the specs that pin it (`TypedBindingsSpec`, `TypedExamplesSpec`) as for `Redirects`; `ObserverSpec`'s reading of `allredirects`; `OracleCoverageSpec`'s claim of every field.
- [ ] **Step 3: Run them to see them fail**

Run: `sbt -Dsbt.color=false "core/testOnly *AllRedirectsSpec *BindingsOracleSpec *BindingStyleSpec ua.org.wikimedia.mediawiki4s.oracle.*Spec" "apidocs/testOnly *TypedBindingsSpec *TypedExamplesSpec"`
Expected: compile errors, `AllRedirects` not found.

- [ ] **Step 4: Implement** the binding (scaladoc as `Redirects.scala`'s: the tier line `Response tier: selected.`, what the rows are, that the server lists redirects from every namespace into `arnamespace`, an example), `TypedBindings`' entry, the oracle's module and reading, and regenerate `CoreTypedExamples.scala`.
- [ ] **Step 5: Run them to see them pass**, the same command. Expected: all pass.
- [ ] **Step 6: The response oracle on the container**: start Docker (`rdctl start`, wait for `docker info`), `scripts/mediawiki-container.sh up`, `eval "$(scripts/mediawiki-container.sh env)"` (never printed), `sbt "core/testOnly *ResponseOracleSpec"`; read `target/response-oracle/summary.md` for `query+allredirects`: no unexpected finding; an accepted one gets its `OracleTable` entry with the PHP reason. Then `scripts/mediawiki-container.sh down` and `rdctl shutdown`.
- [ ] **Step 7: Commit** "A typed list=allredirects binding: each redirect's id with its target", then `sbt coverageReport` and commit `docs/coverage.md` alone ("Coverage: allredirects typed"); `CLAUDE.md`'s layering 7 names `AllRedirects` beside `AllPages`.

### Task 2: `RedirectTargets` and `RedirectStore`

**Files:**
- Modify: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/Model.scala`
- Create: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/RedirectTargets.scala`, `RedirectStore.scala`
- Test: `bots/popular/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/popular/RedirectStoreSpec.scala`

**Interfaces:**
- Produces: `final class RedirectTargets private (…, val readAt: Instant)` with `size: Int`, `targetOf(id: PageId): Option[String]` (binary search over the ids), `foreach(use: (PageId, String) => Unit): Unit` in id order; `object RedirectTargets { def builder(readAt: Instant): Builder }` with `Builder.add(id: PageId, target: String): Unit` and `result(): RedirectTargets` (ids sorted, a later duplicate id wins, titles stored once each as UTF-8 bytes end to end with an index per id).
- Produces: `final class RedirectStore(folder: Path)` with `loadRedirects(wiki: String, now: Instant): Option[RedirectTargets]`, `saveRedirects(wiki: String, redirects: RedirectTargets): Unit`, `loadArticles(wiki: String, redirectsReadAt: Instant): Map[String, Option[Article]]` (empty unless the file was written for that redirect list), `saveArticles(wiki: String, redirectsReadAt: Instant, articles: Map[String, Option[Article]]): Unit`; `object RedirectStore { val MaxAge: Duration = Duration.ofDays(1); val Folder = "redirects" }`. Files `{folder}/{wiki}.redirects.tsv.gz` (header `mediawiki4s-redirects\t1\t{wiki}\t{readAt}`, `{id}\t{target}` lines, `end\t{count}`) and `{folder}/{wiki}.targets.tsv.gz` (header `mediawiki4s-targets\t1\t{wiki}\t{redirectsReadAt}`, `{title}\t{id}\t{article}` or `{title}` lines, `end\t{count}`); a title holds no tab or line break (MediaWiki refuses them). Both written to a temporary file in the folder and moved into place (`ATOMIC_MOVE`, `REPLACE_EXISTING`).

- [ ] **Step 1: Write the failing tests** (a temporary folder per test; `At` a fixed instant):
  - `"RedirectTargets" should "keep each redirect once, in id order, with its target"`: built from `(9, "B")`, `(3, "A")`, `(5, "A")`, `(9, "C")`: `size` 3, `targetOf(PageId(9)) == Some("C")`, `targetOf(PageId(4)) == None`, `foreach` in order 3, 5, 9.
  - `it should "store a target title once however many redirects lead to it"`: 10,000 redirects to `"A"` hold one copy of its bytes (a package-private `titleBytes` size equal to `"A"`'s length).
  - `"RedirectStore" should "give back the redirects it saved, with the time they were read"`, `"not use a list a day old or more"`, `"not use a list dated after now"`, `"not give one wiki's list for another"`, `"not use a file cut short or of another format"` (the end mark removed; format `2`), `"leave no temporary file behind"`.
  - `it should "give back the resolved articles for the same redirect list only"`: saved for `At`, `loadArticles(wiki, At)` gives the map, including a title that leads to no article as `None`; `loadArticles(wiki, At.plusSeconds(1))` is empty.
  - `it should "keep a title with spaces and letters outside ASCII as it is"`: `"Приклад сторінки"` round-trips.
- [ ] **Step 2: Run them to see them fail**

Run: `sbt -Dsbt.color=false "botsPopular/testOnly *RedirectStoreSpec"`
Expected: compile errors.

- [ ] **Step 3: Implement** as the Interfaces block says; a file that does not parse is `None` or empty, never an exception; an I/O failure of a save propagates.
- [ ] **Step 4: Run them to see them pass**, the same command. Expected: all pass.
- [ ] **Step 5: Commit** "Popular articles: a wiki's redirects with their targets, kept for a day".

### Task 3: The port reads the redirects and resolves titles; `CachedDirectory`

**Files:**
- Modify: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/Model.scala` (`PageDirectory`), `WikiPageDirectory.scala`
- Create: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/CachedDirectory.scala`
- Modify (fakes only, to compile): every `PageDirectory` of the bot's tests
- Test: `WikiPageDirectorySpec.scala`, `bots/popular/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/popular/CachedDirectorySpec.scala`

**Interfaces:**
- Consumes: `AllRedirects` (Task 1); `RedirectTargets`, `RedirectStore` (Task 2).
- Produces: `PageDirectory.redirectTargets(): RedirectTargets` (every redirect into the article namespace, interwiki rows left out) and `PageDirectory.articlesAt(titles: Vector[String]): Map[String, Option[Article]]` (each title to today's article, chains followed; `None` for a title that leads to no article; every title given is a key).
- Produces: `final class CachedDirectory(directory: PageDirectory, store: RedirectStore, wiki: String, now: () => Instant) extends PageDirectory`.

- [ ] **Step 1: Write the failing tests**
  - `WikiPageDirectorySpec`:
    - `"redirectTargets" should "read every redirect into the article namespace over all answers, without interwiki ones"`: `query("list" -> "allredirects", "arprop" -> "ids|interwiki|title", "arnamespace" -> "0", "arlimit" -> "max")` answering `fromid` 5 and 7 to `"A"` and an interwiki row, with `"continue":{"arcontinue":"B|8","continue":"-||"}`, then the same with `"arcontinue" -> "B|8", "continue" -> "-||"` answering 8 to `"B"`: `size` 3, `targetOf(PageId(7)) == Some("A")`, the interwiki row absent, `readAt` the virtual clock's instant.
    - `"articlesAt" should "give each title today's article, through redirects, and none for other pages"`: `titles=A|B|C` with `redirects` answering A as an article, B redirecting to an article and C to a project page: `A -> Some(...)`, `B -> Some(target)`, `C -> None`. (The `prop=info` and `redirects` parameters as `targetsOf` sends them today; `targetsOf` becomes this method.)
    - `it should "ask nothing for no titles"`.
  - `CachedDirectorySpec` over a counting fake directory and a temporary store:
    - `"redirectTargets" should "read the wiki once and then the store, within a day"`; `it should "read the wiki again after a day"`; `it should "ask the wiki once per instance however often it is called"`.
    - `"articlesAt" should "ask the wiki only for titles the store has not resolved for this redirect list"`: a first run resolves `A` and `B`; a second instance within the day asked `A`, `B` and `C` asks the fake for `C` alone and gives all three.
    - `it should "not reuse titles resolved for an older redirect list"`: after a day the list is read again and `A` is asked again.
    - `"lookup" should "go to the wiki"`.
- [ ] **Step 2: Run them to see them fail**

Run: `sbt -Dsbt.color=false "botsPopular/testOnly *WikiPageDirectorySpec *CachedDirectorySpec"`
Expected: compile errors.

- [ ] **Step 3: Implement**
  - `WikiPageDirectory(wiki, now: () => Instant)`: `redirectTargets()` with `wiki.pager(AllRedirects(AllRedirects.ids ++ AllRedirects.title ++ AllRedirects.interwiki, AllRedirectsParams().namespace(Namespace.Main)))` folded into a `RedirectTargets.builder(now())`, rows never held as a whole; `articlesAt` from today's `targetsOf`, keyed by every title asked, in steps of the session's multi-value limit (the engine splits).
  - `CachedDirectory`: `redirectTargets` once per instance (`lazy val`): the store's when `loadRedirects` gives one, else the directory's, saved. `articlesAt`: the store's articles for that list's `readAt`, the directory asked for the rest, the union saved.
  - The test fakes: an empty `RedirectTargets` and `articlesAt` of `None` for every title (Task 4 gives `RankerSpec`'s its own).
- [ ] **Step 4: Run them to see them pass**: `sbt -Dsbt.color=false "botsPopular/test"`. Expected: all pass.
- [ ] **Step 5: Commit** "Popular articles: the port reads every redirect with its target, and a cached directory keeps them and their articles for a day".

### Task 4: The ranker groups by target and stops at the last place

**Files:**
- Modify: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/Ranker.scala`, `Model.scala` (`Ranking`, `Part`)
- Test: `bots/popular/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/popular/RankerSpec.scala`

**Interfaces:**
- Consumes: `PageDirectory.redirectTargets()`, `articlesAt` (Task 3).
- Produces: `final case class Part(pageId: PageId, title: String, views: Long)`; `final case class Combined(parts: Vector[Part], more: Int)`; `Ranking(rows: Vector[Ranked], deleted: Vector[LeftOut], combined: Map[PageId, Combined], redirectsAt: Instant)`, `combined` only for an article whose views came from more than one id: its own id first, then the others by views (most first, then by id), at most `Ranker.PartsShown` (10) in all, `more` the count left out. `title` is the tally's with `_` as a space.

- [ ] **Step 1: Write the failing tests** in `RankerSpec`; the fake `Wiki` takes its redirects (id → target title) and its titles' articles, and records what `lookup` and `articlesAt` were asked.
  - `"rank" should "find an article whose views are split between three ids, each under half of the last place"`: `Top(2)` over `1 -> 300`, `2 -> 100`, article 10 with 40 and redirects 11 and 12 to its title with 40 each: `Article 1 -> 300, Article 10 -> 120`.
  - `it should "follow a redirect whose target title is itself a redirect"`: redirect 21 to `"Old 20"`, which the fake's `articlesAt` resolves to article 20 (as the wiki does through the chain): `Article 20` takes 21's views.
  - `it should "resolve each target once however many redirects lead to it"`: 1,000 redirects with one view each to `"Article 30"`: `articlesAt` was asked once, with that one title, and article 30 ranks with its own views plus 1,000.
  - `it should "resolve the targets of viewed redirects only"`: a redirect without views in the tally: its target is never asked.
  - `it should "stop looking up at the last place"`: `Top(1)` over `1 -> 100, 2 -> 99, 3 -> 60`: `lookup` is never asked about 3.
  - `it should "count a redirect that is an article again as its own"`: id 41 among the redirects, its target resolved, but `lookup` says `Current`: it ranks with its own views and its target gets nothing of it.
  - `it should "give the ids each combined article's views came from, at most ten"`: for article 10, `combined(PageId(10)) == Combined(Vector(Part(PageId(10), "Read as 10", 40), Part(PageId(11), "Read as 11", 40), Part(PageId(12), "Read as 12", 40)), 0)`; for article 30, ten parts and `more == 991`; `redirectsAt` is the fake's instant.
  - Update `"not look up pages far below the last place"` to the new floor; the other existing tests keep what they assert.
- [ ] **Step 2: Run them to see them fail**

Run: `sbt -Dsbt.color=false "botsPopular/testOnly *RankerSpec"`
Expected: define `Part`, `Combined` and the new `Ranking` fields first (the old ranker filling them empty), then the new tests fail on their assertions.

- [ ] **Step 3: Implement the ranker**
  - At the start of `rank`: `val redirects = directory.redirectTargets()`; the viewed ones are those with `tally.pages.viewsOf(id).nonEmpty` (walk the redirects, binary search the table); their distinct target titles go to one `directory.articlesAt`; each viewed redirect whose target resolved to an article adds its views to that article's id (`boost: Map[PageId, Long]`, and the joining ids per article for `combined`).
  - The candidates: `tally.pages.mostViewed` without the viewed redirect ids, the boosted ids taken out and merged back in by their totals (own + boost), most first, ties by id: a lazy two-way merge of the boosted ids (few, sorted once) with the table's order (sorted by own views, which are their totals), so the table is not sorted again.
  - The floor: a step's candidates are taken while their total is at least the last place's views (`Parts` goes). `lookup`, `settled`, `withRedirects`, `merged`, `result` and the steps of 500 stay, with the redirect ids of the list known as already owned by their articles, so a redirect made since the list was read and found by `lookup` or `prop=redirects` still joins its article once, and an id is counted once.
  - The class scaladoc says what the ranker does now, and that a page deleted since is still only reported.
- [ ] **Step 4: Run them to see them pass**: `sbt -Dsbt.color=false "botsPopular/test"`. Expected: all pass.
- [ ] **Step 5: Commit** "Popular articles: every viewed redirect joins its article by target, and the lookup stops at the last place".

### Task 5: The notes, the wiring, the documents and the 2025 check

**Files:**
- Modify: `bots/popular/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/popular/Render.scala`, `Main.scala`
- Modify: `bots/popular/README.md`, `docs/superpowers/specs/2026-12-21-popular-articles-design.md` (lines 62 to 67), `CLAUDE.md` (the `botsPopular` entry)
- Test: `bots/popular/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/popular/RunSpec.scala`

**Interfaces:**
- Consumes: `Ranking.combined`, `Ranking.redirectsAt` (Task 4); `CachedDirectory`, `RedirectStore`, `WikiPageDirectory(wiki, now)` (Task 3).

- [ ] **Step 1: Write the failing test** `"notes" should "say which ids an article's views came from, and when the redirects were read"`: a report whose list holds article 10 with the three parts and article 30 with ten parts and 991 more gives, after the totals' line, `redirects read 2026-01-02T03:04:05Z`, `combined: Article 10 = Read as 10 40 + Read as 11 40 + Read as 12 40` and `combined: Article 30 = … + 991 more`; an article with one id gives no `combined:` line.
- [ ] **Step 2: Run it to see it fail**: `sbt -Dsbt.color=false "botsPopular/testOnly *RunSpec"`. Expected: the new test fails.
- [ ] **Step 3: Implement**
  - `Render.notes`: the two kinds of line, for the reviewed list's articles only, in the list's order.
  - `Main.counted`: `CachedDirectory(WikiPageDirectory(wiki, () => Instant.now()), RedirectStore(options.cache.resolve(RedirectStore.Folder)), options.wiki, () => Instant.now())`; `tell` lines when the redirects are read from the wiki (`reading the wiki's redirects`, then their count) and when they come from the store (`redirects from {readAt}`).
  - `bots/popular/README.md`: the gap's entry goes; "Redirects and renames are merged" says that the bot reads every redirect into the article namespace with its target before ranking, keeps them and the resolved targets for a day under `{cache}/redirects/`, joins each viewed redirect's views to the article its target is today, chains followed, and names the combined articles in the notes; the known gaps keep "a page deleted since the period is listed in the notes, not in the list" and add that it is not joined to the article it may have led to.
  - The popular articles design's paragraph and `CLAUDE.md`'s `botsPopular` entry say the same in a sentence each.
- [ ] **Step 4: Run the whole build**

Run: `sbt -Dsbt.color=false -J-Xmx12g scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck`
Expected: exit 0.

- [ ] **Step 5: The 2025 check**: run the bot of `origin/main` and then this branch's for the Ukrainian Wikipedia over 2025 with the dumps in the default cache (`--wiki uk.wikipedia --year 2025 --top 50 --out {file}`, the operator contact from `MEDIAWIKI4S_USER_AGENT`), keep both outputs and the notes under `~/.cache/mediawiki4s/perf/`, and compare: the same 50, or each difference explained by a `combined:` line; the branch's list against the published top 50 as the popular articles design's "Verified on 2025" did. Note how long the redirect read took, how many redirects and distinct viewed targets there were, and that a second run read the store and resolved nothing.
- [ ] **Step 6: Commit** "Popular articles: the notes name the combined articles; the bot keeps the wiki's redirects for a day".
