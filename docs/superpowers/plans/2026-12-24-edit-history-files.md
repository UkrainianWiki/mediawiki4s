# Edit history files Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The metrics bot reads the edits of finished months from Wikimedia's monthly history files instead of asking the wikis about each article, checks the participants a register names, and counts pages proofread on Wikisource.

**Architecture:** A published module `mediawiki4s-dumps-history` finds, downloads and reads the files as typed rows. In the bot a layer `HistoryReads` implements the reading interface `Wikis`: it answers questions about edits from the files and passes all others to the kept answers and the live wikis under it. The rules that count do not change.

**Tech Stack:** Scala 3.9.0, commons-compress (`CommonsCompressVersion` of `build.sbt`), sttp client4 through `dumps.Http`, scalatest, decline.

**Spec:** `docs/superpowers/specs/2026-12-24-edit-history-files-design.md`

## Global Constraints

- Three pull requests, in this order: the library module (Tasks 1–4), the bot (5–9), participants and proofread pages (10–12). The second does not land before each difference of the 2025 comparison is explained. None is merged without the owner's approval of that pull request.
- Files are read by default; `--no-history` reads everything from the wikis; `--history-version {yyyy-MM}` asks for one version and takes it from the folder without the site when it is there.
- One run uses one version, the newest that has the files of every wiki needed. A file that cannot be had stops the run with a message that names `--no-history`; the bot never falls back by itself.
- A wiki whose files are split by month is read as now, its hashtags through the tool.
- An activity's edits come from one source: the file when its version covers the activity to its last second, else the wiki for all of them.
- Every row has exactly 78 columns. A wrong layout stops the read and names the file, the row's number and the column, never a value.
- Nothing the files answer goes into the bot's kept answers.
- Account names appear in `local/` only. Specs, docs and commit messages have made-up names (`ExampleUser`), no affiliate and no local path. Real files, registers and results stay in the user's cache folder.
- Direct style; CONTRIBUTING.md's code style; no `--no-verify`; docs cite outside sources by full URL; texts of the report in `en`, `uk` and `qqq` together.
- Requests to the dumps' site go one at a time, with the User-Agent of `MEDIAWIKI4S_USER_AGENT`.

## Review Focus

1. An activity that begins on 1 January in a time zone east of UTC needs the last hours of the year before, and so that year's file: its first hours must not be missing (Task 7).
2. A download broken off half-way must not be read as a whole file by the next run (Task 2).
3. An account renamed between the version and today must be one person with the name on a sign-up list, and not two (Task 7).
4. A newer version appearing between two runs must not mix two versions in one report (Task 8).
5. A wiki without a history file (closed or new) must stop the run with a message that says which wiki and what to do, not count zero edits (Task 8).

## File Structure

| file | holds |
|---|---|
| `dumps/history/src/main/scala/ua/org/wikimedia/mediawiki4s/dumps/history/HistoryVersion.scala` | the version (`2026-11`) and what it covers |
| `…/HistoryPart.scala` | which span a file holds, and reading its rows |
| `…/HistoryFiles.scala`, `HistoryStore.scala` | the site's listing, the download, the folder |
| `…/RevisionRow.scala`, `RowReader.scala` | a typed row, and the strict parser of one line |
| `bots/metrics/core/…/metrics/HistoryReads.scala` | the layer over `Wikis` |
| `…/EditIndex.scala` | the edits of one wiki that some activity wants, in memory |
| `…/HistorySource.scala` | which version and parts a run needs, and their download |

---

## Pull request 1: the library module

### Task 1: Versions, parts and a row

**Files:**
- Modify: `build.sbt` (project `dumpsHistory` in `dumps/history`, name `mediawiki4s-dumps-history`, on `dumpsCore % "compile->compile;test->test"` and commons-compress, with `compatSettings` and `styleChecks` as `dumpsCategories`; add it to the aggregate `dumps`)
- Create: `HistoryVersion.scala`, `HistoryPart.scala` (the span only), `RevisionRow.scala`, `RowReader.scala`
- Test: `dumps/history/src/test/scala/ua/org/wikimedia/mediawiki4s/dumps/history/RowReaderSpec.scala`, `HistoryVersionSpec.scala`, and `Rows.scala` (makes a line of 78 columns from named values)

**Interfaces, produced:**

```scala
final case class HistoryVersion(month: YearMonth):   // text "2026-11"
  def until: Instant                                  // 2026-12-01T00:00:00Z, not covered itself
object HistoryVersion:
  def parse(text: String): Option[HistoryVersion]

enum PartSpan:
  case AllTime
  case OfYear(year: Int)
  case OfMonth(month: YearMonth)
object PartSpan:
  def parse(text: String): Option[PartSpan]           // "all-time", "2025", "2025-03"

final case class PartName(version: HistoryVersion, database: String, span: PartSpan):
  def fileName: String                                // 2026-11.ukwiki.2025.tsv.bz2

final case class RevisionRow(
    at: Instant, revision: RevisionId, parent: Option[RevisionId],
    page: PageId, namespace: Namespace, title: String, pageBegun: Option[Instant],
    user: Option[UserTarget.Actor], userId: Option[UserId],
    summary: Option[String], bytes: Option[Long], delta: Option[Long],
    tags: Set[String], reverted: Boolean)

private[history] object RowReader:
  def read(line: Array[Byte], length: Int, number: Long, name: PartName): RowReader.Line
  enum Line { case Revision(row: RevisionRow); case Deleted; case Other }
```

Columns, counted from 0: 0 wiki, 2 entity (`revision` is kept, others are `Other`), 4 time (`yyyy-MM-dd HH:mm:ss.S`, UTC), 5 summary, 6 user id, 9 user name as at the version, 19 anonymous, 20 temporary, 28 page id, 30 title and 33 namespace as at the version, 36 page deleted, 38 the page's first edit, 60 revision, 61 parent, 63 hidden parts (a list of `text`, `comment`, `user`), 65 bytes, 66 change in bytes, 70 deleted with its page, 77 tags (separated by commas). `title` has spaces for `_` and no namespace prefix. `reverted` is the tag `mw-reverted`.

The files write a tab and a line's end of a summary as `\t`, `\n` and `\r` and do not escape a backslash itself, so these three are decoded in summaries only.

A user is `None` when the hidden parts name `user`; asked first, then anonymous (`Ip`), temporary (`Temp`), a name with `>` (`Interwiki`), else `Name`. A parent of `0` or empty is `None`. A page deleted or a revision deleted with its page is `Deleted`.

- [x] **Step 1: Write the failing specs**, one case each: a plain edit with every field; an IP address, a temporary account, an imported name; a hidden user of a row that says it is not anonymous; a hidden summary; no change in bytes; a deleted page; a row of `page` and one of `user` as `Other`; a summary with `\t`, `\n` and `\r` decoded and every other backslash kept, a title's too; 77 and 79 columns, another wiki in column 0, a time and an id that do not read, each a `DumpError.Damaged` whose message has the file's name, the row's number and the column's name and not the value; `HistoryVersion.parse("2026-11").map(_.until)` is `2026-12-01T00:00:00Z`, `"2026-13"` and `"readme"` are `None`; the three spans and `fileName`.
- [x] **Step 2: Run** `sbt "dumpsHistory/test"`, expected: does not compile, then fails.
- [x] **Step 3: Implement.** Find the tabs in the bytes first and decode only the columns used, so that rows of other entities cost no strings.
- [x] **Step 4: Run** the same, expected: all pass. **Step 5: Commit** (`Dumps: a row of the edit history files`).

### Task 2: The site and the folder

**Files:** create `HistoryFiles.scala`, `HistoryStore.scala`; test `HistoryFilesSpec.scala`, `HistoryStoreSpec.scala` on a stub backend as `DumpSite` does.

**Interfaces, produced:**

```scala
final class HistoryFiles(http: Http, root: Uri, store: HistoryStore):
  def this(http: Http, store: HistoryStore)           // HistoryFiles.Root
  def versions: Vector[HistoryVersion]                // the newest first
  def parts(version: HistoryVersion, wiki: String): Vector[PartFile]
  def file(part: PartFile): HistoryPart               // downloaded unless the store has it
object HistoryFiles:
  val Root: Uri                                       // https://dumps.wikimedia.org/other/mediawiki_history

final case class PartFile(name: PartName, size: Option[Long])  // the listing's size; None from a folder

final class HistoryStore(folder: Path):
  def versions: Vector[HistoryVersion]
  def parts(version: HistoryVersion, wiki: String): Vector[PartFile]  // those in the folder
  def has(name: PartName): Boolean
  def file(name: PartName): HistoryPart               // DumpError.NoFile without it
object HistoryStore:
  def defaultFolder(env: Map[String, String]): Path   // CacheFolder.of("history", env)
```

`wiki` is `{language}.{project}` and its database `DatabaseDumps.database(wiki)`. `versions` reads the links `href="{yyyy-MM}/"`, `parts` the links to files of that version and database in `{root}/{version}/{database}/` with the size at the end of the line; a wiki without a folder has no parts. A download goes to `.mediawiki4s-*.part` in the folder, is compared with the `Content-Length` of the answer and with the listing's size, and is moved into place; other lengths are `DumpError.Mismatch`, a body that breaks off `DumpError.Damaged`, and the part file is removed. A file under its name is whole, so the store asks the site nothing about it.

- [x] **Step 1: Failing specs:** two versions listed among `../` and `readme.html`, the newest first; yearly, monthly and all-time listings; a 404 for the wiki gives no parts, a 500 is `DumpError.Http`; a file is downloaded once and the second `file` sends nothing; a body cut short leaves neither the file nor a `.part`, and the next call downloads again; a length other than the listing's is refused; a store alone lists and opens what lies in the folder and ignores a `.part`; a listing's link that leads out of the folder is not taken.
- [x] **Step 2: Run** `sbt "dumpsHistory/testOnly *HistoryFilesSpec *HistoryStoreSpec"`, expected: FAIL. **Step 3: Implement.** Move what `DumpStore` and this one share (the copy to a part file and the move) into a `private[dumps]` helper of `dumpsCore`; `DumpStoreSpec` stays as it is and passes. **Step 4: Run** `sbt dumpsCore/test dumpsHistory/test`, expected: PASS. **Step 5: Commit** (`Dumps: the edit history files found and kept`).

### Task 3: Reading a part

**Files:** modify `HistoryPart.scala`; test `HistoryPartSpec.scala`.

**Interfaces, produced:**

```scala
final class HistoryPart private[history] (val name: PartName, path: Path):
  def revisions(from: Instant, until: Instant)(use: RevisionRow => Unit): HistoryRead
final case class HistoryRead(revisions: Long, deleted: Long)
```

`until` is not in it. Rows of all entities are in the order of time: a time earlier than the row before it is `DumpError.Damaged`, a row without a time (events of users and pages may lack one) is passed over. Reading ends at the first row at or after `until`; a file read to its end must end as a whole bzip2 stream.

- [x] **Step 1: Failing specs** on files compressed in the spec: rows at `from`, one second before it, at `until` and one second before that; the counts; several bzip2 streams in one file; a file cut inside a block, and one without its end, are `Damaged`; a row out of order; a row of 77 columns after `until` is not looked at; an exception of `use` reaches the caller and the file is closed.
- [x] **Step 2: Run**, expected: FAIL. **Step 3: Implement** with `BZip2CompressorInputStream(in, true)` over a buffered stream, lines cut from bytes. **Step 4: Run**, expected: PASS.
- [x] **Step 5: Measure** a year's file of a large wiki from the cache folder, reading its first to its last day and counting, three times. Write the time in the report. When the middle one is over 120 s: move `pageviews`' `Bzip2` to `dumpsCore` as `private[mediawiki4s]` (its failure a `DumpError.Damaged`, mapped in `pageviews` to its own), decode blocks on `availableProcessors` threads and give the rows in the file's order on the caller's thread; `pageviews`' specs pass unchanged. At 120 s or less nothing is moved.
- [x] **Step 6: Commit** (`Dumps: a history file's revisions in the order of time`).

### Task 4: Documentation and the first pull request

**Files:** modify `README.md` (the table of artifacts, the section on dumps with a compiled example in `examples`), `docs/compatibility.md` (the artifact; the site's file layout is not promised), `CLAUDE.md` (the module, "eighteen published artifacts"), `CONTRIBUTING.md` where the modules are listed, `smoke/build.sbt` and `Smoke.scala` (a `HistoryVersion` parsed offline), `build.sbt` (`examples` depends on `dumpsHistory`).

- [x] **Step 1:** Write the documents and the example: the revisions of one month of a wiki, counted by namespace.
- [x] **Step 2: Run** `sbt -J-Xmx4g test "scalafixAll --check" scalafmtCheckAll scalafmtSbtCheck compatCheck`, expected: all pass.
- [x] **Step 3: Check on real files** (not committed): read the Wikipedia and Wikisource files in the cache and compare the numbers of revisions with the counts recorded in the design (2,867,154 revisions of which 56,610 deleted, for Wikipedia's 2025).
- [x] **Step 4:** Commit, branch review, pull request.

---

## Pull request 2: the bot reads the files

### Task 5: The reading interface, by page id and in batches

**Files:** modify `Reads.scala`, `LiveReads.scala`, `CachedReads.scala` (`Format` 8), `Collector.scala`, `Credits.scala`, `FakeReads.scala` and their specs.

**Interfaces, produced** (in `WikiReads`; the rest of the interface stays):

```scala
final case class PageFacts(id: PageId, ns: Namespace, title: String, redirect: Boolean)
final case class PagesRead(found: Vector[PageFacts], missing: Int)
final case class Begun(at: Instant, by: Option[Actor])      // by: None when the source did not read it
final case class ArticleFacts(page: PageFacts, created: Instant, creator: Option[Actor])

def pages(titles: Vector[String]): PagesRead
def pagesById(ids: Vector[PageId]): PagesRead
def begun(pages: Vector[PageFacts], period: Period): Map[PageId, Begun]
def creators(pages: Vector[PageFacts]): Map[PageId, Actor]
def edits(pages: Vector[PageFacts], period: Period): Map[PageId, Vector[Edit]]
def accountsById(ids: Vector[UserId]): Map[UserId, AccountFacts]
```

`articles(titles, period)` and `edits(article, period)` go. `AccountFacts` gets `id: UserId`, `TaggedEdit` gets `pageId: Option[PageId]`. `Collector` asks `pages`, then `begun`, decides created or improved, then `creators` for those created whose `by` is `None`, then `edits` for all that need them in one call. `CachedReads` keeps one answer for each page of `edits` and `begun`, so that a longer list reuses the shorter one's; the live `begun` gives `by` always, so a run without files asks no more than now. A tagged edit's page is looked up by its id when it has one, and the namespace and the title are those of the answer.

- [x] **Step 1: Change the specs first:** `CollectorSpec` (creators asked only for created articles that lack one; the edits of three articles in one call; a tagged edit of a page moved since, by id), `LiveReadsSpec` (requests as before for `begun` and `edits`; `pagesById` 50 at a time), `CachedReadsSpec` (one kept answer for each page). Every figure asserted in `RulesSpec`, `EngineSpec`, `ReportSpec` and `YearSpec` stays the same.
- [x] **Step 2: Run** `sbt botsMetrics/test`, expected: FAIL. **Step 3: Implement. Step 4: Run**, expected: PASS. **Step 5: Commit** (`Metrics bot: pages and edits read by id, many at once`).

### Task 6: The edits in memory

**Files:** create `EditIndex.scala`; test `EditIndexSpec.scala`.

**Interfaces, produced:**

```scala
private[metrics] final class EditIndex:
  def ofPages(pages: Set[PageId], period: Period): Map[PageId, Vector[IndexedEdit]]
  def begun(pages: Set[PageId], period: Period): Map[PageId, IndexedBegun]
  def tagged(tag: Hashtag, period: Period): Vector[IndexedTag]
private[metrics] object EditIndex:
  def read(parts: Vector[HistoryPart], wanted: Vector[Wanted]): EditIndex

/** What one activity asks of one wiki's edits. */
final case class Wanted(period: Period, pages: Set[PageId], tags: Set[Hashtag])
final case class IndexedEdit(user: Option[UserTarget.Actor], userId: Option[UserId], at: Instant,
    delta: Option[Long], reverted: Boolean, restores: Boolean)
final case class IndexedBegun(at: Instant, first: Option[IndexedEdit])  // first: when it is among the rows
final case class IndexedTag(page: PageId, ns: Namespace, title: String, edit: IndexedEdit)
```

*Changed on 24 December 2026 (the owner's idea):* the lists of all activities are read first, and one pass keeps only what they want. A row is kept when, for one of `wanted`, its time is in the period and its page is among the pages or its summary has one of the tags. The user names are kept once each, a summary never. A question about a page or a tag that was not wanted is an `IllegalArgumentException`, never an empty answer. `restores` is one of `LiveReads.RestoringTags`, shared and not copied. The parts are read in the order of their spans.

- [x] **Step 1: Failing specs:** two overlapping periods keep a row once; a row between two periods is not kept; a row that nobody wants is not kept; a question about what was not wanted is refused; edits of a page oldest first; `begun` from the first-edit column of a page begun earlier, and with the edit for one begun inside; the tag in any case, not inside a longer tag nor in a section's heading (`Hashtag.isIn`); a hidden summary has no tag; two parts, the older second in the list.
- [x] **Step 2: Run**, expected: FAIL. **Step 3: Implement. Step 4: Run**, expected: PASS.
- [x] **Step 5: Measure** with a year's real file and the whole year as the period: the index's memory and the time in the report; it must work with the jar's default heap on this computer and with `-Xmx2g`. **Step 6: Commit.**

### Task 7: The layer over the wikis

**Files:** create `HistoryReads.scala`; modify `Reads.scala`, `Collector.scala`; test `HistoryReadsSpec.scala`, and `SourcesSpec.scala` (the rules over both sources).

**Interfaces, produced:**

```scala
// in WikiReads: every edit with the tag, when the source knows them all by itself
def allTagged(tag: Hashtag, period: Period): Option[Vector[(Actor, TaggedEdit)]]   // live and kept: None

final class HistoryReads(under: Wikis, indexes: Map[String, () => EditIndex], covered: Instant) extends Wikis:
  def usedFor(wiki: String, period: Period): Boolean    // an index, and period.until not after covered
  def articlesAskedOfWiki: Int                          // for want of a change in size
```

- `edits`: from the index; a page with an edit whose `delta` is `None` is asked of `under` as a whole. `begun`: from the index, the others of `under`. `allTagged`: from the index. All else goes to `under`.
- Names: the user ids of an answer are looked up with `under(wiki).accountsById`, all of one call at once; an id the wiki lacks, or an edit without one, keeps the file's name. An `Actor` is made as `LiveReads.actor` makes it, shared and not copied.
- `Collector.gather(activity)` reads the rows and finds the listed pages; `gathered.wanted` is its `Map[String, Wanted]`; `collect(gathered)` counts without reading the rows again. `collect(activity)` is the two in turn.
- `Collector.tagged` uses `allTagged` when it is `Some`: it does not ask the tool, and gives no notes `ToolLacks` and `TaggersUnknown`.

- [x] **Step 1: Failing specs:** each method from the index and from `under` (its calls recorded); an activity that ends after `covered` asks the index nothing; an account renamed since is counted once with the name on the sign-up list; a missing change in size; an activity from 1 January in `Europe/Paris` with an edit at `2024-12-31T23:30:00Z`. In `SourcesSpec` one made-up year is given both as `FakeReads` and as history rows and gives equal `ActivityCount`s, with a page moved, a page deleted and an account renamed after the version.
- [x] **Step 2: Run**, expected: FAIL. **Step 3: Implement. Step 4: Run** `sbt botsMetrics/test`, expected: PASS. **Step 5: Commit** (`Metrics bot: edits from the history files`).

### Task 8: The run: versions, downloads, options, report

**Files:** create `HistorySource.scala`; modify `Engine.scala`, `Options.scala`, `Report.scala`, `WikiReport.scala`, `i18n/{en,uk,qqq}.json`, `CommandLine.scala`, `Main.scala`, `build.sbt` (`botsMetrics` on `dumpsHistory`); test `HistorySourceSpec.scala`, `EngineSpec`, `ReportSpec`, `CommandLineSpec`.

**Interfaces, produced:**

```scala
enum HistoryChoice { case Newest; case Of(version: HistoryVersion); case Off }   // Options.history

final class HistorySource(files: HistoryFiles, store: HistoryStore, tell: String => Unit):
  def plan(choice: HistoryChoice, needs: Map[String, Vector[Period]]): Option[HistoryPlan]
  def read(plan: HistoryPlan, wanted: Vector[Map[String, Wanted]]): Map[String, EditIndex]
final case class HistoryPlan(version: HistoryVersion, parts: Map[String, Vector[HistoryPart]])
```

- The order of a run: the version, the listings and the downloads (`plan`); the lists of the activities that use a file (`gather`); each wiki's files, once (`read`); then the activities are counted (`collect`) over the kept answers of their lists. A list that cannot be read fails its activity alone.

- `needs` has the wikis that a run asks about edits: those of `category`, `template` and `hashtag` rows but Commons. With no need there is no plan and no request.
- `Newest`: the newest version whose listing has parts for every wiki in need. `Of`: the folder first; the site is asked only for what it lacks.
- A wiki with monthly parts is left out of the plan. An activity's periods choose the parts: the all-time file, or each year that a period touches in UTC.
- Before a download: `downloading 2026-11.ukwiki.2025.tsv.bz2, 240 MB`. A wiki of which nothing is wanted is not read.
- Failures stop the run before anything is counted (`Outcome.Refused`): `no history files of {wiki} at version {v}: run with --no-history to ask the wikis instead`; the same ending for a version that is not to be had and for a failed download.
- `Counted` gets `history: Map[String, HistoryVersion]` by activity. `notes.txt` names each activity's version and how many of its articles were asked of the wiki; `report.wiki` says once which version the edits come from and which activities were read from the wikis. An activity read from a file is final when it was over by the version's end; its other answers follow the rule for old answers as now.
- `--no-history` and `--history-version` together are a usage error.

- [x] **Step 1: Failing specs:** the newest version lacks one wiki, so the one before is used for all; a given version from the folder sends no request; the messages, with exit status 2; monthly parts left out; the parts for a period across two years; both options refused; a run without files gives the report it gives now; the report names the version in both languages.
- [x] **Step 2: Run** `sbt botsMetrics/test botsMetricsCli/test`, expected: FAIL. **Step 3: Implement. Step 4: Run**, expected: PASS. **Step 5: Commit** (`Metrics bot: history files by default`).

### Task 9: A whole year both ways, and the second pull request

**Files:** modify `bots/metrics/README.md` (the options, what comes from where, the folder and its size, that a report's files should be kept with its inputs, hashtags without the tool), `CLAUDE.md`.

- [x] **Step 1:** Build the jar. Count the 2025 register from the wikis (`--no-history`) and from the files, on one day, each with a cache folder of its own and into a folder of its own, outside the repository. Record both times, with the download and without.
- [x] **Step 2:** Compare `activity-figures.tsv` cell by cell and `local/people.tsv` line by line. Trace each difference to an edit and give each a reason. Explain the 9 changes in size and the one start of a page of the design first. A reason that is a fault of the bot is fixed with a spec that has it.
- [x] **Step 3:** For hashtags: the file's edits contain all that the other way found, or each lacking one is explained.
- [x] **Step 4:** Put the numbers and reasons, without names, in the design's section "How it is checked". Run the whole build as in Task 4. Commit, branch review, pull request, and give the owner the comparison.

---

## Pull request 3: participants and proofread pages

### Task 10: What named participants did

**Files:** modify `Reads.scala`, `EditIndex.scala`, `HistoryReads.scala`, `Collector.scala`, `Rules.scala`, `Report.scala`, `Decisions.scala` (rows of `local/differences.tsv`); specs beside them.

**Interfaces, produced:** in `WikiReads`

```scala
/** How many pages each of `accounts` edited in `period`; None when the source cannot tell. */
def editedPages(accounts: Set[UserId], period: Period): Option[Map[UserId, Int]]   // live and kept: None
```

- It is asked for the accounts that rows with `counts` = `editors` name, on that row's wiki. They stay editors whatever it says. `HistorySource`'s needs take in these wikis, and in Task 11 those of `proofread` rows.
- The accounts named are added to `Wanted`, by their ids on the wiki, so `gather` looks them up; the index then keeps their edits in the activity's days, or only the pages of these.
- Notes: `Named as editors and without an edit on the wiki in the activity's days: {n}`, or, when it is `None`, `Whether those named as editors edited was not checked`. `local/differences.tsv` has a row for each such account under the rule `named`, with an empty decision; a decision on it is refused by `Decisions.read` with `take the name off the list instead`.

- [x] **Step 1: Failing specs:** one named account without an edit is counted, told and listed; one who edited a day before the activity is told as well; an account the wiki lacks; without files the other note; the refused decision; the public files name nobody.
- [x] **Step 2: Run**, expected: FAIL. **Step 3: Implement. Step 4: Run**, expected: PASS. **Step 5: Commit.**

### Task 11: The source `proofread`

**Files:** modify `Register.scala`, `Reads.scala`, `LiveReads.scala`, `CachedReads.scala`, `EditIndex.scala`, `HistoryReads.scala`, `Collector.scala`, `Rules.scala`, `Metric.scala`, `Report.scala`, `WikiReport.scala`, `i18n/*.json`; specs beside them.

**Interfaces, produced:**

```scala
case Proofread(works: Option[String])                    // Reading; None for the value *
case PagesValidated(project: String)                     // Metric, pages_validated:wikisource, never summed

// in WikiReads
/** The works whose index pages `page` links to, by their titles without the namespace, redirects
  * followed, and the wiki's namespace of scanned pages; None on a wiki without ProofreadPage. */
def works(page: Option[String]): Option[WorksRead]
final case class WorksRead(pages: Namespace, titles: Set[String])

/** The pages that `accounts` raised to a level in `period`; None when the source cannot tell. */
def proofread(works: WorksRead, all: Boolean, accounts: Set[UserId], period: Period): Option[ProofreadRead]
final case class ProofreadRead(proofread: Set[PageId], validated: Set[PageId], levelUnknown: Int)
```

- The works (or all, for `*`) and the scanned pages' levels are added to `Wanted`: `gather` reads the page that links to the works, and the pass keeps the level of every scanned page of them. Nothing is read twice, and a question about a work that was not wanted is refused.
- The levels are the tags `proofreadpage-quality0` to `proofreadpage-quality4`. A page is proofread when an edit of one of `accounts` in the period has level 3 and the page's last level before it was lower or none; validated when level 4 follows another level. The index keeps the last level of every scanned page, so for a wiki with such rows each part of the plan is read from its first row, not from the first period; no further part is downloaded for the levels. `levelUnknown` counts the pages proofread that began before the first row read and had no level in it.
- A work is the page's title (as at the version) up to its last `/`. The namespaces are found by their canonical names, `Page` and `Index`, in `siteinfo`.
- The accounts are the activity's editors from its other rows, bots and `--not-people` left out.
- Where an activity has both named editors and works, a note says how many of the named edited no page of the works, and `local/differences.tsv` names them as in Task 10.
- The pages count as `PagesCreated("wikisource")`, one `PageKey` each, so that a page of two activities is once in the year.
- Problems of the register, each with its line: a wiki that is not a Wikisource; `counts` not empty; no other row that names or finds editors; `pages_created:wikisource` typed in the same activity.
- Without files the pages are not counted: the cell is empty, and the note is `Pages proofread were not counted: only the edit history files tell of them, and they were not read for this activity`. The report says that the year's Wikisource pages are pages proofread.

- [x] **Step 1: Failing specs:** raised twice, by a listed person after another, lowered and raised again, already proofread before the first day, raised by someone not listed; a work renamed since; `*`; a named editor who edited only outside the works; a contest's page that links to no work gives 0 and the note of a row that gives nothing; validated beside proofread and not added; each problem of the register; without files; the figure in the year's totals once for a page of two activities.
- [x] **Step 2: Run**, expected: FAIL. **Step 3: Implement. Step 4: Run** `sbt botsMetrics/test botsMetricsCli/test`, expected: PASS. **Step 5: Commit** (`Metrics bot: pages proofread on Wikisource`).

*Built otherwise than written above (Tasks 10 and 11):* `editedPages` gives an `EditedPages` for each account, with the pages that stand and the number of those deleted since; a second question, `editedWorks`, tells who edited a page of the works (`WorksEditors`: on pages that stand, or only on deleted ones); `ProofreadRead` also has the pages saved as validated without a known level (`validatedUnknown`), which count in neither figure; the notes say how far the files show it, and that the check was not made for some only.

### Task 11b: Edits on pages deleted since

*Added on 25 December 2026 (the owner's decision).* `HistoryPart.edits(from, until)(standing, deleted)` gives the deleted edits as `DeletedRow`s in the same pass, and the check of named editors looks at them. No figure does.

- [x] Specs, then the library's `edits`, `DeletedRow` and `HistoryPart.size`.
- [x] The index keeps the deleted pages and works of the accounts named; two more notes and details.

### Task 11c: Picked edits kept for the next run

*Added on 25 December 2026 (the owner's decision).* `KeptEdits` and `KeptFile`: what a pass picked is kept in the cache folder under the whole question. The downloads stay first, and the picks go to the bot's cache folder.

- [x] Specs, then the form (`KeptEdits.Format`, pinned by `KeptEditsSpec`), the key and the messages.
- [x] Measured on two real wikis: 63.0 and 22.7 s for the pass, 1.7 and 0.3 s for reading back.

### Task 11d: The rule `year`

*Added on 25 December 2026 (the owner's decision: a rule with `end`, `start` and `days`, `end` built in).* `RuleBook` reads it, `Register.of(year, rules)` gives a year's activities, each with its `share` under `days`; `Collector` and `Rules` count the days of the year only.

- [x] Specs (`AcrossYearsSpec`), then the rule, the notes and the texts of `report.wiki`.
- [x] A part counts in the year of its outermost whole.
- [x] A decision `count` holds only in a year in which the person did something; those not applied are told in `notes.txt` and `report.wiki`.

### Task 12: The contests, documents, and the third pull request

**Files:** modify `bots/metrics/README.md` (the source, a made-up example, the check of participants), `CLAUDE.md`, the design (the contests' differences).

- [x] **Step 1:** Put `proofread` rows for the Wikisource contests of the year in a copy of the register outside the repository (`*` for the one open to any work), and count. Expected: what the design's trial gave; a different number is explained.
- [x] **Step 2:** Explain the contest that is far from its published number: list the works in which listed people proofread pages in those days and that the contest's page does not link to, and compare with its results page. Write the reason in the design.
- [ ] **Step 3:** Run the whole build as in Task 4. Commit, branch review, pull request, and give the owner the numbers beside the published ones.

*Done on 25 December 2026:* the counts are those of the trial but for one contest, which was not traced; the reasons for the differences from the published totals are in the design, section "The proofreading contests". Of step 3 the documents are written; the whole build, the branch review and the pull request are still to do.
