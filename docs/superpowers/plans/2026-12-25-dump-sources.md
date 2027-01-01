# Dump sources Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** On Toolforge the dump modules read the mounted files without downloading them, found by themselves, and every folder of dump files has the site's own layout.

**Architecture:** A `DumpSource` is the site (with a folder that downloads are kept in, or none) or a folder that is only read. `DatabaseDumps`, `HistoryFiles` and `pageviews.Dumps` take one. A private `SiteLayout` is the only place that knows the paths, the same for a folder and an address; `DumpStore`, `DumpFolder` and `HistoryStore` keep their names and use it.

**Tech Stack:** Scala 3.9.0, the existing `dumps`, `pageviews` and bots modules, scalatest.

**Spec:** `docs/superpowers/specs/2026-12-25-replicas-design.md`, section "Dump files on Toolforge".

## Global Constraints

- One pull request, on a branch of its own from `origin/main`; it needs nothing of the plan `2026-12-25-replicas.md`. It touches the topics, metrics and popular bots: before it starts, look at the open pull requests on them and tell the owner which land first.
- The layout under a root is the site's: `{db}/{yyyyMMdd}/dumpstatus.json`, `{db}/{yyyyMMdd}/{db}-{yyyyMMdd}-{table}.sql.gz`, `other/mediawiki_history/{version}/{db}/{file}`, `other/pageview_complete/{path of DumpFile}`.
- `DumpSource.fromEnv` takes `MEDIAWIKI4S_DUMPS`, else `/public/dumps/public` when it is a folder, else the site with downloads in `$XDG_CACHE_HOME/mediawiki4s/dumps`.
- A source is chosen once for a run, and a bot tells which. A file that a folder lacks is `NoFile` naming the folder; nothing falls back to the network.
- Nothing is written into a folder that is only read. The old flat names are not read any more.
- An error names files and folders of dumps, never a value of a row.
- Direct style; CONTRIBUTING.md's code style; no `--no-verify`; no local path or account name in the repository.

## Review Focus

1. A run whose table the site made again between two reads must never give the old rows under the new status (Task 1).
2. A process killed between removing the old file and writing the new status must leave a folder that the next run repairs by itself (Task 1).
3. `MEDIAWIKI4S_DUMPS` naming a folder that is not there must fail at once and name the variable, not download gigabytes (Task 2).
4. A newest run on the mount that is still being written must be passed over for the newest complete one (Task 2).
5. A mount without a wiki's history files must end the metrics run with a message that says so and names `--no-history` (Task 5).

## File Structure

`D` stands for `dumps/core/src/main/scala/ua/org/wikimedia/mediawiki4s/dumps`, `H` for `dumps/history/src/main/scala/ua/org/wikimedia/mediawiki4s/dumps/history`, `V` for `pageviews/src/main/scala/ua/org/wikimedia/mediawiki4s/pageviews`.

| file | holds |
|---|---|
| `D/SiteLayout.scala` (new) | the paths under a root as `Vector[String]`, and as a file's `Path` or an address's `Uri` |
| `D/DumpSource.scala` (new) | the source and `fromEnv` |
| `D/DumpStore.scala`, `DumpFolder.scala` | downloads kept in the layout; runs opened from it |
| `D/DatabaseDumps.scala` | the runs of a source |
| `H/HistoryStore.scala`, `HistoryFiles.scala` | the same for the history files |
| `V/Dumps.scala`, `LocalFile.scala` (new) | page view files of a source; a `RangeSource` of a file |

---

### Task 1: One layout for the files on disk

**Files:**
- Create: `D/SiteLayout.scala`; Modify: `D/DumpStore.scala`, `D/DumpFolder.scala`; Test: `SiteLayoutSpec`, `DumpStoreSpec`, `DumpFolderSpec` in `dumps/core/src/test/…/dumps/`

**Interfaces:**
- Produces:
  - `private[mediawiki4s] object SiteLayout`: `run(database: String, date: LocalDate): Vector[String]`, `status(database, date)`, `table(database, date, name)`, `History: Vector[String]` = `Vector("other", "mediawiki_history")`, `Pageviews` = `Vector("other", "pageview_complete")`; `in(root: Path, parts: Vector[String]): Path` (a part that is empty, `.`, `..` or holds a separator refused as `DumpError.Damaged`), `at(root: Uri, parts: Vector[String]): Uri`
  - `DumpStore(root: Path)`, its methods still `private[dumps]`: `file(http: Http, dump: TableDump, run: Vector[String]): Path`, `keepStatus(run: Vector[String], bytes: Array[Byte], status: RunStatus): Unit`
  - `DumpFolder(root: Path)`, `DumpFolder(root: Path, verify: Boolean)`; `runs(wiki)`, `run(wiki, date)` as before

- [ ] **Step 1: Write the failing tests.**
  - `SiteLayoutSpec`: each path of the constraints; `..` and `a/b` refused.
  - `DumpStoreSpec`: a downloaded table lies at `ukwiki/20261201/ukwiki-20261201-page.sql.gz` beside `dumpstatus.json`; asked again it is not downloaded; when a new status gives it another SHA-1, the old file is gone before the new status is there (a status whose writing fails leaves neither), and the next read downloads; a table with the same SHA-1 stays; a file no kept status describes is hashed once, used when it is the announced one and replaced when not; one of the right size and wrong bytes is replaced; a failed download leaves no file under the table's name.
  - `DumpFolderSpec`: the cases it has, in the new layout; without `verify` a file of the right size and wrong SHA-1 is read and one of another size is `Mismatch`; with `verify` the first is `Mismatch` too; a run folder without a status gives what lies there, `described` `false`; a file of the old flat names is not seen; nothing is written (the folder's listing is the same after).
- [ ] **Step 2: Run** `sbt "dumpsCore/testOnly *SiteLayoutSpec *DumpStoreSpec *DumpFolderSpec"`: fails.
- [ ] **Step 3: Implement.** In `DumpStore.file` a kept file counts when its size is the announced one and the kept status gives it the announced SHA-1, or else its own hash is that. `keepStatus` compares the kept status's SHA-1s with the new one's, removes the files that differ, then replaces the status through `PartialFile`.
- [ ] **Step 4: Run again:** PASS. **Commit** `dumps: kept files in the site's own layout`.

### Task 2: The source, and the database dumps from it

**Files:**
- Create: `D/DumpSource.scala`; Modify: `D/DatabaseDumps.scala`, `D/DumpRun.scala`; Test: `DumpSourceSpec`, `DatabaseDumps`' cases in `DumpRunSpec`

**Interfaces:**
- Produces:

```scala
sealed trait DumpSource:
  /** What a program tells its user: "the dumps' site" or "the dumps in {folder}". */
  def line: String

object DumpSource:
  final case class Site(root: Uri, keptIn: Option[Path]) extends DumpSource:
    def streaming: Site                       // keeps nothing
  final case class Folder(root: Path, verify: Boolean) extends DumpSource
  val Mounted: Path                           // /public/dumps/public
  def site(env: Map[String, String]): Site    // Wikimedia's, kept in defaultFolder(env)
  def folder(root: Path): Folder              // verify = false
  def fromEnv(env: Map[String, String]): DumpSource
  private[dumps] def fromEnv(env: Map[String, String], mounted: Path): DumpSource
  def defaultFolder(env: Map[String, String]): Path
```

  - `DatabaseDumps(http: Http, source: DumpSource)` in place of the four constructors; `runs`, `run`, `latest` keep their signatures. `DumpStore.default` and `defaultFolder` go.

- [ ] **Step 1: Write the failing tests.** `DumpSourceSpec`: the three steps of `fromEnv` over temporary folders; the variable set to a missing folder is an `IllegalArgumentException` that names `MEDIAWIKI4S_DUMPS`; an empty variable counts as unset. For a folder source: `runs` newest first, a link or folder named `latest` left out; `latest` passes over a run whose status has not finished the tables, and one without a status; a run that does not list a table is `NoTable`, as at the site; the HTTP client is never called (a backend that fails on any request); `titleCodec` reads the mounted file.
- [ ] **Step 2: Run** `sbt "dumpsCore/test"`: does not compile. **Step 3: Implement** over `DumpFolder` for a folder and the present code for the site. **Step 4: Run again:** PASS.
- [ ] **Step 5: Commit** `dumps: read from the site or from a folder, found by itself on Toolforge`.

### Task 3: The history files

**Files:** Modify: `H/HistoryStore.scala`, `H/HistoryFiles.scala`; Test: `HistoryStoreSpec`, `HistoryFilesSpec`

**Interfaces:**
- Produces: `HistoryStore(root: Path)` (the dumps' root; files at `other/mediawiki_history/{version}/{db}/{name}`; `versions`, `parts`, `has`, `file` as before, `parts` now with each file's size); `HistoryFiles(http: Http, source: DumpSource)` with `val kept: HistoryStore`, `versions`, `parts`, `file`. A site source that keeps nothing is refused with `IllegalArgumentException`, since a file is always downloaded whole. `HistoryStore.defaultFolder` goes.

- [ ] **Step 1: Write the failing tests:** the cases both specs have, in the new layout; for a folder source `versions` and `parts` come from the folder's names (`readme.html` and other names left out), `file` gives the file where it lies and `NoFile` when it is not there, no request is sent and nothing is written.
- [ ] **Step 2: Run** `sbt dumpsHistory/test` (fails), **implement**, **run again** (PASS). **Commit** `dumps history: the same source and layout`.

### Task 4: Page views

**Files:** Create: `V/LocalFile.scala`; Modify: `V/Dumps.scala`; Test: `WikiSliceSpec`, `ServicesSpec`

**Interfaces:**
- Consumes: `trait RangeSource { def path: String; def version: String; def size: Long; def read(from: Long, length: Int): Array[Byte] }`
- Produces: `Dumps(http: Http, store: SliceStore, source: DumpSource)`, `Dumps(http, store, source, connections: Int)`; `Dumps(http, store)` stays Wikimedia's site; `private[pageviews] final class LocalFile(root: Path, val path: String) extends RangeSource`, its `version` made of the file's size, its file key (the inode) where the file system gives one, and the time of its last change in the full precision that the file system keeps

- [ ] **Step 1: Write the failing tests:** the counts of a made-up file are the same from a folder and from the site's fake; a missing file is `PageviewsError.NoFile`; a file changed between two reads of one count is `PageviewsError.Replaced`; a file replaced by another of the same size, with the same time of change, has another version where the file system gives a file key, so the count is `Replaced` and its kept slices are not used; a read at the end of the file gives what is left; the kept slices are written to the `SliceStore` and used the second time; more connections than the site allows are refused for the site only.
- [ ] **Step 2: Run** `sbt pageviews/test` (fails), **implement** with a `FileChannel` opened per read, **run again** (PASS). **Commit** `pageviews: count from a folder of the dumps`.

### Task 5: The bots

**Files:** Modify: `bots/topics/core/…/Runs.scala`, `bots/topics/cli/…/Main.scala`, `bots/metrics/core/…/HistorySource.scala`, `bots/metrics/cli/…/Main.scala`, `bots/popular/core/…/LiveSources.scala`, their specs, the three READMEs

- [ ] **Step 1: Write the failing tests.**
  - topics: `prepare` without `--folder` uses `DumpSource.fromEnv` and tells its `line`; `--folder` reads the site's layout with `verify = true`, so the `.checked` mark keeps its meaning; a mounted folder does not count as checked.
  - metrics: `HistorySource(files: HistoryFiles, tell)` takes its store from `files.kept`; over a folder no `Downloading` event is told; a wiki the folder lacks ends as `HistoryRefused` whose line names the folder and `--no-history`; a damaged file there is told without "delete the file".
  - popular: page views and redirect tables come from the source; at the site the redirect tables are streamed as now (`streaming`), so nothing new is kept.
- [ ] **Step 2: Run** `sbt botsTopics/test botsTopicsCli/test botsMetrics/test botsMetricsCli/test botsPopular/test botsPopularCli/test` (fails), **implement**, **run again** (PASS).
- [ ] **Step 3: Update the READMEs:** what each bot reads on Toolforge, `MEDIAWIKI4S_DUMPS`, where downloads now lie.
- [ ] **Step 4: Commit** `Bots: the mounted dumps on Toolforge`.

### Task 6: Documents, a try on real files, pull request

**Files:** Modify: `README.md`, `CLAUDE.md`, `examples/…/DumpTables.scala`, `EditHistory.scala`, `PageViews.scala`, the design's section (built)

- [ ] **Step 1: Update the documents and examples;** `sbt "examples/testOnly *DocSnippetsSpec"` passes.
- [ ] **Step 2: Move the owner's own kept history files** into the new layout, only after they say yes and with the commands shown first (`history/2026-11.ukwiki.2025.tsv.bz2` to `dumps/other/mediawiki_history/2026-11/ukwiki/`). Move, never delete.
- [ ] **Step 3: Try it on real files,** in the project's `perf` cache folder: download one small wiki's run with the library, open the same folder as a `DumpSource.Folder` and compare the row counts of `page` and `redirect`. Then ask the owner to run the topics jar's `prepare` for a small wiki on Toolforge, and to look whether `/public/dumps/public` is there in a job; the answer goes into the design's "Not established".
- [ ] **Step 4: Run everything:** `sbt test "scalafixAll --check" scalafmtCheckAll scalafmtSbtCheck compatCheck` and the three bots' `assembly`. Expected: all pass.
- [ ] **Step 5: Open the pull request,** answer and resolve its review threads, and stop until the owner approves the merge.
