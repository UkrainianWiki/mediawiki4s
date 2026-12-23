# Typed Dump Tables Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every table Wikimedia publishes as SQL is read by typed, chosen columns, matched by name,
from a run that is downloaded once.

**Architecture:** A byte scanner finds where each value of a row starts and ends; a selection
(`TableFields`, the dump-side sibling of `query.Fields`) decodes only its columns into a named tuple.
Runs come from `dumpstatus.json`, files from an optional store. The table objects are generated from
MediaWiki's schema files plus a hand-kept file of what the schema does not say.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, sttp client4, ujson (through `core`), ScalaTest (FlatSpec),
JMH. No new dependency.

**Spec:** `docs/superpowers/specs/2026-12-23-typed-dump-tables-design.md` (approved 2026-12-23).

## Global Constraints

- Starts from `origin/main` once the opaque `title.Namespace` has landed there.
- `dumps` keeps depending on `core` alone: `fold` uses plain JDK threads, not ox.
- Columns are matched by name from the dump's `CREATE TABLE`, never by position.
- A cut file, a missing column and a missing table are always errors. Messages name tables, columns,
  files and statuses, never a row's values.
- `Option` only for a column the schema lets be null, or one whose listed value means none.
- No default arguments: overloads. No tuple accessors, nested `flatMap` or magic numbers.
- At most three connections at once to dumps.wikimedia.org; the User-Agent names the project page.
- Test data is made up (`example.org`, `ExampleUser`); recorded files carry no account names.
- Every pull request passes `sbt test`, `sbt "scalafixAll --check"`, `sbt scalafmtCheckAll
  scalafmtSbtCheck` and `sbt compatCheck`. None is merged without the owner's approval of it.

## Review Focus

1. The caller's own function throws inside `foreach` or `fold`: that very exception reaches the
   caller, not `Damaged`, and no thread keeps running (Tasks 9, 10).
2. The caller is interrupted during `fold`: it ends promptly and the workers stop (Task 10).
3. A row has more or fewer values than the `CREATE TABLE` has columns: `Damaged`, never a shifted
   value (Task 1).
4. A table without rows: a count of 0, and still `NoColumn` for a column it lacks (Task 9).
5. A kept file whose size is not the run's (disk full, copied by hand): downloaded again, not read
   (Task 4).

## Files

Below, `D` is `dumps/src/main/scala/ua/org/wikimedia/mediawiki4s/dumps`, `DT` its test folder, `G`
is `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen` and `GT` its test folder.

| File | Holds |
|---|---|
| `D/SqlScanner.scala` | `CREATE TABLE` and rows, as byte ranges |
| `D/ColumnType.scala`, `D/TableFields.scala` | how one value is read; selections and `DumpTable` |
| `D/LinkTargetId.scala` | the id of a `linktarget` row |
| `D/RunStatus.scala`, `D/DumpRun.scala` | `dumpstatus.json`; one run of one wiki |
| `D/DumpStore.scala` | downloaded files |
| `D/TableReader.scala` | `raw`, `foreach`, `fold`; `TableFile` for local files and streams |
| `D/tables/*.scala` | generated table objects |
| `snapshots/tables/` | recorded schemas and `CREATE TABLE`s |
| `G/TableSchema.scala`, `G/TableNotes.scala`, `G/TableRenderer.scala`, `G/TableCrawl.scala` | reading them, the hand-kept files, rendering, refreshing |

---

## Pull request 1: scanner, selections, runs, store, raw form

Branch `dump-tables-scanner`. Its first commit adds the research note, the spec and this plan.

### Task 1: The scanner

**Files:** Create `D/SqlScanner.scala`; Test `DT/SqlScannerSpec.scala`

**Interfaces — Produces:**

```scala
/** The values of the current row, by position; valid until the next row. */
private[mediawiki4s] trait RowView:
  def size: Int
  def isNull(index: Int): Boolean
  def long(index: Int): Long          // NumberFormatException when it is not a whole number
  def text(index: Int): String        // escapes read, UTF-8 with replacement characters
  def bytes(index: Int): Array[Byte]  // escapes read, a copy

private[dumps] final class SqlScanner(in: InputStream, table: String, bufferSize: Int) extends RowView:
  def columns: Vector[String]         // reads up to the table's first row on first use
  def next(): Boolean
object SqlScanner:
  val BufferSize: Int = 1 << 20
  /** A scanner of rows alone, whose columns are known (a block of `fold`). */
  def ofRows(in: InputStream, table: String, columns: Vector[String]): SqlScanner
```

- [ ] **Step 1: Write the failing tests.** A helper `scan(text, table, bufferSize)` gives
  `(columns, rows as Vector[Vector[Option[String]]])`. The cases, with a two-line `CREATE TABLE`
  naming every column:
  - columns are `Vector("rd_from", "rd_title")`; `KEY` and `PRIMARY KEY` lines are not columns;
  - `(1,'A\\B\"C\'D'),(2,'Line\nbreak\ttab\0end\Z')` gives `A\B"C'D` and
    `"Line\nbreak\ttab\u0000end\u001a"`; `NULL` is `None`, `'NULL'` is `Some("NULL")`;
  - `-1`, `0.87` and `1.5e-7` keep their text;
  - rows on one line, on several lines and over two `INSERT` statements; another table's statements,
    comments, and a quoted text holding ``INSERT INTO `redirect` VALUES`` are passed over;
  - bytes that are not UTF-8 (`0xDC 0x00 0xFF`) come back unchanged from `bytes`;
  - the same input through buffers of 1 to 64 bytes gives the same rows;
  - `Damaged` for: end of input inside a row or a string, no `CREATE TABLE` before the rows, a row
    with one value too many and one with one too few (`damaged dump: redirect table: a row has 3
    values, not 2`);
  - for each fixture text of `SqlDumpSpec`, completed with a full `CREATE TABLE`, the rows equal
    `SqlDump.rows`'.
- [ ] **Step 2:** `sbt "dumps/testOnly *SqlScannerSpec"`: does not compile (`SqlScanner` missing).
- [ ] **Step 3: Implement.** Keep `start`, `end` and an "has escapes" flag per value in reused
  arrays that grow with the columns. On refilling, move the current row to the buffer's front; double
  the buffer when one row fills it. Escapes as `SqlDump.unescaped`.
- [ ] **Step 4:** the same command passes.
- [ ] **Step 5:** Commit `Dumps: a scanner of a table's rows as bytes, columns by name`.

### Task 2: Column types, selections, errors, LinkTargetId

**Files:** Create `D/ColumnType.scala`, `D/TableFields.scala`, `D/LinkTargetId.scala`; Modify
`D/DumpError.scala`; Test `DT/TableFieldsSpec.scala`

**Interfaces — Consumes:** `RowView`; `query.RowOf`, `query.Fields.Distinct`, `Fields.Reserved`.
**Produces:**

```scala
opaque type LinkTargetId = Long   // apply, value, unapply, CanEqual: as id.PageId

abstract class DumpTable(val tableName: String, val job: String):
  protected def column[L <: String & Singleton, A](label: L, name: String, of: ColumnType[A])
      : DumpTable.Column[this.type, L, A]
object DumpTable:
  type Column[T <: DumpTable, L <: String, A] = TableFields[T, L *: EmptyTuple, A *: EmptyTuple]

final class TableFields[T <: DumpTable, N <: Tuple, V <: Tuple]:
  type Row = RowOf[N, V]
  def ++[N2 <: Tuple, V2 <: Tuple](that: TableFields[T, N2, V2])(using Fields.Distinct[N, N2])
      : TableFields[T, Tuple.Concat[N, N2], Tuple.Concat[V, V2]]
  /** Finds its columns, NoColumn naming the first one missing; the function decodes a row. */
  private[dumps] def reader(table: String, columns: Vector[String]): RowView => Row

private[mediawiki4s] trait ColumnType[A]:
  def read(row: RowView, index: Int): A
private[mediawiki4s] object ColumnType:
  val long, int, boolean, double, decimal, text, bytes, instant, expiry, namespace,
    pageId, revisionId, userId, logId, linkTargetId   // each a ColumnType of its Scala type
  def enumeration[A](of: String => A): ColumnType[A]
  def nullable[A](of: ColumnType[A]): ColumnType[Option[A]]
  def noneWhen[A](none: String, of: ColumnType[A]): ColumnType[Option[A]]  // NULL is None too

// DumpError gains
final case class NoTable(table: String, run: String)     // "no table {table} in the run {run}"
final case class NoColumn(table: String, column: String) // "the {table} table has no column {column}"
// "{file} is not the file its run describes: another size or checksum"
final case class Mismatch(file: String)
```

- [ ] **Step 1: Write the failing tests**, on a hand-written `object SampleTable extends
  DumpTable("sample", "sampletable")` with columns `id: PageId`, `title: String`, `lang:
  Option[String]`, `touched: Instant`, and an `OtherTable`:

```scala
val row = SampleTable.title ++ SampleTable.id
read("(7,'Example','','20261201000000')", row).title shouldBe "Example"   // CREATE TABLE has id first
typeCheckErrors("read(line, SampleTable.title).id") should not be empty
typeCheckErrors("SampleTable.id ++ SampleTable.id").map(_.message).mkString should include("selected twice: id")
typeCheckErrors("SampleTable.id ++ OtherTable.id") should not be empty
```

  Also: `20261201000000` and `2026-12-01 00:00:00` are the same `Instant`; a boolean of `2`, a
  timestamp of `0000-00-00 00:00:00` and a number of `x` fail as `Damaged` naming the table and
  column and not the value; `null` in a column that is not nullable does too; `noneWhen("", text)`
  reads `''` and `NULL` as `None`; a missing column is `NoColumn("sample", "s_lang")`; a label in
  `Fields.Reserved` is refused when the column is made; `LinkTargetId(1) == PageId(1)` does not
  compile.
- [ ] **Step 2:** `sbt "dumps/testOnly *TableFieldsSpec"`: does not compile.
- [ ] **Step 3: Implement** to the signatures.
- [ ] **Step 4:** the same command passes.
- [ ] **Step 5:** Commit `Dumps: selections of a table's columns; LinkTargetId`.

### Task 3: Runs

**Files:** Create `D/RunStatus.scala`, `D/DumpRun.scala`; Modify `D/DatabaseDumps.scala`; Test
`DT/DumpRunSpec.scala` (scripted as `RedirectDumpSpec` scripts `Http`)

**Interfaces — Produces:**

```scala
// DatabaseDumps, beside its present members, which stay until Task 13
def runs(wiki: String): Vector[LocalDate]                    // newest first; empty for a 404
def run(wiki: String, date: LocalDate): DumpRun              // NoFile when it has no dumpstatus.json
def latest(wiki: String, tables: Set[DumpTable]): Option[DumpRun]

final class DumpRun:
  def wiki: String
  def date: LocalDate
  def tables: Set[String]              // the finished ones, by table name
private[dumps] final case class TableDump(name: String, address: Uri, size: Long, sha1: String)
```

- [ ] **Step 1: Write the failing tests.** The listing is `/{db}/`, its links `href="20261201/"`
  (`latest/` and others ignored). A status has the jobs `pagetable` and `categorylinkstable`, each
  `{"status": "done", "files": {"xxwiki-20261201-page.sql.gz": {"size": …, "sha1": …}}}`.
  - `latest` gives 1 December when both tables are done there;
  - with `categorylinkstable` `waiting` and without files on 1 December, it gives 1 November;
  - with `categorylinkstable` absent on 1 December and done on 1 November, it throws
    `NoTable("categorylinks", "xxwiki 20261201")` and never asks for November's status;
  - a newest folder without a `dumpstatus.json` yet (404) is passed over;
  - no runs, or none finished: `None`; a status that is not JSON: `Damaged`;
  - `DatabaseDumps.database("be-tarask.wikipedia") shouldBe "be_x_oldwiki"`.
- [ ] **Step 2:** `sbt "dumps/testOnly *DumpRunSpec"`: does not compile.
- [ ] **Step 3: Implement.** A job is found by `DumpTable.job`, because the site's job names are not
  the tables' (`changetagstable` holds `change_tag`); a table's name comes from its file name. The
  listing and the status are read with a limit of 4 MiB each.
- [ ] **Step 4:** the same command passes, and so does `sbt "dumps/test"`.
- [ ] **Step 5:** Commit `Dumps: runs from dumpstatus.json`.

### Task 4: The store

**Files:** Create `D/DumpStore.scala`; Modify `D/DatabaseDumps.scala` (a constructor that takes a
store); Test `DT/DumpStoreSpec.scala`

**Interfaces — Consumes:** `TableDump`, `Http.stream`. **Produces:**

```scala
final class DumpStore(folder: Path):
  private[dumps] def file(http: Http, dump: TableDump): Path   // downloaded when it is not there
object DumpStore:
  def defaultFolder(env: Map[String, String]): Path  // $XDG_CACHE_HOME/mediawiki4s/dumps, else ~/.cache/…
  def default: DumpStore
// DatabaseDumps
def this(http: Http, store: DumpStore)
```

- [ ] **Step 1: Write the failing tests**, in a temporary folder:
  - the first call downloads to `{folder}/xxwiki-20261201-page.{sha1}.sql.gz`; the second
    sends nothing;
  - a body whose SHA-1 differs throws `Mismatch` and leaves the folder empty;
  - a body that breaks off throws `Damaged` and leaves the folder empty;
  - a kept file of another size than the run's is downloaded again and replaced;
  - two threads asking for the same file both get it whole.
- [ ] **Step 2:** `sbt "dumps/testOnly *DumpStoreSpec"`: does not compile.
- [ ] **Step 3: Implement.** Each download has a temporary name of its own in the same folder
  (`Files.createTempFile`), its SHA-1 taken as it is written, then an atomic move; the temporary file
  is deleted on every failure. A kept file is checked by size only: hashing gigabytes on every read
  costs more than reading them.
- [ ] **Step 4:** the same command passes.
- [ ] **Step 5:** Commit `Dumps: a store of downloaded files`.

### Task 5: The raw form, from runs, files and streams

**Files:** Create `D/TableReader.scala`; Modify `D/DumpRun.scala`; Test `DT/TableReaderSpec.scala`

**Interfaces — Produces:**

```scala
trait TableReader:
  /** Opens the unpacked SQL of `table`; the stream is closed after `use`. */
  private[dumps] def open[A](table: String)(use: InputStream => A): A
  final def raw(table: String)(use: RawRow => Unit): Long
final class RawRow:                         // valid only during `use`
  def columns: Vector[String]
  def text(column: String): Option[String]  // None for NULL; NoColumn for an unknown name
  def bytes(column: String): Option[Array[Byte]]
object TableFile:
  def apply(path: Path): TableReader                 // gzip told by its first two bytes, else plain
  def apply(open: () => InputStream): TableReader    // already unpacked
// DumpRun extends TableReader: from the store when there is one, else streamed
```

- [ ] **Step 1: Write the failing tests:** a gzip file, a plain file and a stream give the same rows
  and count; a scripted run gives them streamed, and through a store with one download; a table the
  run lacks is `NoTable`; a gzip file cut in half is `Damaged` after the rows before the cut; an
  `IllegalStateException("mine")` and an `IOException("mine")` thrown by `use` reach the caller as
  they are.
- [ ] **Step 2:** `sbt "dumps/testOnly *TableReaderSpec"`: does not compile.
- [ ] **Step 3: Implement.** Only a failure of reading the stream becomes `Damaged`: wrap the input
  so that its own `IOException`s are told from the caller's.
- [ ] **Step 4:** the same command passes; then the whole list of Global Constraints.
- [ ] **Step 5:** Commit `Dumps: any table by column name`; open the pull request.

---

## Pull request 2: recorded schemas and generated tables

Branch `dump-tables-generated`, from `main` after pull request 1. Generator inputs, the generator,
its output and their tests only.

### Task 6: Record the schemas

**Files:** Create `G/TableCrawl.scala`, `snapshots/tables/`; Modify `G/Main.scala`, `build.sbt`
(alias `snapshotTables`); Test `GT/TableCrawlSpec.scala`

**Interfaces — Produces:** `snapshots/tables/sources.tsv` (`file`, `repository`, `commit`, `path`;
edited by hand to refresh), `schemas/{file}.json` as downloaded, `published.tsv` (`table`, `wiki`,
`run`), `created/{table}.sql` (from `CREATE TABLE` to the closing `;`, no rows), and
`codegen/run snapshot-tables`.

- [ ] **Step 1: Write the failing test** `TableCrawlSpec` against a scripted backend: each source is
  asked for once at `https://raw.githubusercontent.com/{repository}/{commit}/{path}`; a table's file
  is read only up to the end of its `CREATE TABLE`; a file that is not a JSON array of tables, or a
  dump without a `CREATE TABLE`, fails with a `CrawlError` and nothing is written.
- [ ] **Step 2:** `sbt "codegen/testOnly *TableCrawlSpec"`: does not compile.
- [ ] **Step 3: Implement**, one request after another, `published.tsv` made from the newest runs of
  `ukwiki`, `wikidatawiki` and `commonswiki` in that order, a table recorded from the first that has
  it and an already listed table that none has any more kept as it is.
- [ ] **Step 4:** the test passes. Run `sbt snapshotTables` once. Expect the 29 tables of `ukwiki`
  and four of `wikidatawiki`; add `globalimagelinks` by hand from `commonswiki`'s 20261001 run. Read
  the diff for names.
- [ ] **Step 5:** Commit `Snapshots: the schemas of the published dump tables`.

### Task 7: What the schema does not say

**Files:** Create `G/TableSchema.scala`, `G/TableNotes.scala`,
`codegen/src/main/resources/table-names.tsv`, `table-columns.tsv`, `table-differences.tsv`; Test
`GT/TableSchemaSpec.scala`

**Interfaces — Produces:**

```scala
final case class SchemaColumn(name: String, kind: String, nullable: Boolean, values: Vector[String],
    comment: Option[String])
final case class SchemaTable(name: String, comment: Option[String], columns: Vector[SchemaColumn])
object TableSchema:
  def read(directory: Path): Vector[SchemaTable]              // the published tables, by name
  def created(directory: Path): Map[String, Vector[String]]   // each CREATE TABLE's columns
final case class ColumnNote(name: Option[String], kind: Option[String], refers: Option[String],
    none: Option[String])
object TableNotes:
  def load(): TableNotes   // className(table), job(table), column(table, column), differences
```

The files, read with `TsvFile.entries` (`-` for an empty field):
- `table-names.tsv`: table, class name (`CategoryLinksTable`), job (`categorylinkstable`);
- `table-columns.tsv`: `table.column`, Scala name, kind (`text`, `bytes`, `boolean`, `namespace`,
  `expiry`), what it refers to (`page.page_id`, `linktarget.lt_id`, `revision.rev_id`,
  `user.user_id`, `logging.log_id`, …), the value that means none (`''`, `0`). All 36 references of
  the research note's section 1 are entered; the later relations use them too;
- `table-differences.tsv`: `table.column`, `not in production` or `only in production`, the reason.

- [ ] **Step 1: Write the failing tests:** on small made-up schemas, a `GenerationError` for a binary
  column with neither `text` nor `bytes`; for a note on a column that does not exist; for a published
  table without a name line; for a difference between a schema and its `CREATE TABLE` that is not
  listed, and for a listed one that is gone. A column in another order is no difference. On the real
  snapshot: `load` and `read` agree without an error.
- [ ] **Step 2:** `sbt "codegen/testOnly *TableSchemaSpec"`: does not compile.
- [ ] **Step 3: Implement**, and fill the files. `text` or `bytes` is decided from the schema's
  comment and MediaWiki's code: `cl_sortkey` is `bytes`, `cl_sortkey_prefix` `text`.
- [ ] **Step 4:** the same command passes.
- [ ] **Step 5:** Commit `Codegen: the dump tables' names, types and references`.

### Task 8: The generated tables

**Files:** Create `G/TableRenderer.scala`, `D/tables/*.scala` (generated); Modify `G/Main.scala`
(`generate` also writes the tables), `.gitattributes` (`…/dumps/tables/** linguist-generated`); Test
`GT/TableRendererSpec.scala` with golden files, `DT/tables/GeneratedTablesSpec.scala`

**Interfaces — Produces:** in package `dumps.tables`, one object per published table:

```scala
object CategoryLinksTable extends DumpTable("categorylinks", "categorylinkstable"):
  /** {the schema's comment} */
  val from: DumpTable.Column[CategoryLinksTable.type, "from", PageId] =
    column("from", "cl_from", ColumnType.pageId)
  enum Type:
    case Page, Subcat, File
    case Other(value: String)
```

- [ ] **Step 1: Write the failing tests.**
  - Golden: one made-up schema with every row of the spec's type table, a nullable column, a `none`
    value, a keyword name (`type`), a reserved label given a name, and a comment holding `*/`.
  - `GenerationError` for a label in the list of `Fields.Reserved` (repeated in the generator, which
    depends on no project; `GeneratedTablesSpec` checks the two lists agree) and for two columns with
    one label.
  - `GeneratedTablesSpec`, with `snapshots/tables` on the test classpath: for every
    `created/{table}.sql`, the object's columns are exactly the statement's but for the listed
    differences; reversing the statement's columns and a row's values gives the same row.
- [ ] **Step 2:** `sbt "codegen/testOnly *TableRendererSpec"`: does not compile.
- [ ] **Step 3: Implement** with the types of the spec's section 4. A label is the column's name
  without the text up to its first `_`, camel-cased at the others, unless a note names it. Files are
  written through `Output.plan`, all checked before any set is written.
- [ ] **Step 4:** `sbt generateModules`, then again: `git status` shows no change after the second
  run. `sbt "codegen/test" "dumps/test"` passes, then the Global Constraints.
- [ ] **Step 5:** Commit `Dumps: every published table's columns, generated`; open the pull request.

---

## Pull request 3: reading by columns

Branch `dump-tables-reading`, from `main` after pull request 2.

### Task 9: foreach

**Files:** Modify `D/TableReader.scala`; Test `DT/TableReaderSpec.scala`

**Interfaces — Produces:**
`final def foreach[T <: DumpTable, N <: Tuple, V <: Tuple](table: T)(fields: TableFields[T, N, V])(use: fields.Row => Unit): Long`

- [ ] **Step 1: Write the failing tests:** three `PageTable` rows by `id ++ title ++ length`, in file
  order, count 3; a table with no `INSERT` gives 0, and `NoColumn` when the selected column is not in
  its `CREATE TABLE`; `NoColumn` comes before `use` is called; a row kept from one call is unchanged
  after the next; an exception of `use` reaches the caller as it is.
- [ ] **Step 2:** `sbt "dumps/testOnly *TableReaderSpec"`: does not compile.
- [ ] **Step 3: Implement** over `SqlScanner` and `TableFields.reader`.
- [ ] **Step 4:** passes. **Step 5:** Commit `Dumps: a table's rows by chosen columns`.

### Task 10: fold

**Files:** Create `D/Blocks.scala`; Modify `D/TableReader.scala`; Test `DT/FoldSpec.scala`

**Interfaces — Produces:**

```scala
final def fold[T <: DumpTable, N <: Tuple, V <: Tuple, A](table: T)(fields: TableFields[T, N, V])(
    zero: => A)(add: (A, fields.Row) => A, join: (A, A) => A): A       // TableReader.Threads (2)
// and the same with (table: T, threads: Int); IllegalArgumentException below 1
private[dumps] final class Blocks(in: InputStream, size: Int)          // Blocks.Size: 4 MiB
```

`zero` is evaluated once per block, so a mutable accumulator is safe. `join` runs on the caller's
thread, in file order.

- [ ] **Step 1: Write the failing tests:** on 1,000 made-up rows with quotes, `\n`, `(`, `),` and `;`
  in their titles, `fold` into a `Vector` equals `foreach`'s rows for 1, 2 and 8 threads and block
  sizes of 64, 1,000 and 1,000,000 bytes; a block that starts inside a value (a raw line break in a
  quoted text) is `Damaged`; at most `2 * threads` blocks are held at once (counted by a gated
  `add`); an exception of `add` or `join` reaches the caller as it is and every worker has ended when
  it does; interrupting the caller while `add` waits on a latch ends `fold` with
  `InterruptedException` and the workers with it. Gates, no sleeps.
- [ ] **Step 2:** `sbt "dumps/testOnly *FoldSpec"`: does not compile.
- [ ] **Step 3: Implement.** The caller's thread unpacks, cuts at the last line end of each block
  (reading on when a block has none) and joins the results that are ready, in order; a fixed pool of
  daemon threads folds blocks with `SqlScanner.ofRows`. In a `finally`, `shutdownNow` and wait.
- [ ] **Step 4:** passes. **Step 5:** Commit `Dumps: a table folded on several threads`.

### Task 11: PageIndex and the popular bot

**Files:** Modify `D/PageIndex.scala` (`PageRow` and `RedirectRow` stay where they are until Task 13),
`bots/popular/.../DumpedRedirects.scala`, and their specs

**Interfaces — Produces:** `PageIndex.read(run: DumpRun): PageIndex`;
`PageIndex.latest(dumps: DatabaseDumps, wiki: String): Option[DumpRun]`. `DumpTables` keeps its three
members; its counts become `Long`.

- [ ] **Step 1:** Change `PageIndexSpec` and `DumpedRedirectsSpec` to them, with full `CREATE TABLE`s
  and scripted statuses; `rd_interwiki` and `rd_fragment` of `''` stay `None`. Add: a run without a
  `redirect` table leaves the bot on the API's list, as a `DumpError` does today.
- [ ] **Step 2:** `sbt "dumps/testOnly *PageIndexSpec" "botsPopular/testOnly *DumpedRedirectsSpec"`:
  does not compile.
- [ ] **Step 3: Implement.** The bot is given no store: it streams, as today.
- [ ] **Step 4:** passes, with the whole of `botsPopular/test`.
- [ ] **Step 5:** Commit `Popular bot, PageIndex: read by the generated tables`.

### Task 12: Speed

**Files:** Create `benchmarks/src/main/scala/ua/org/wikimedia/mediawiki4s/dumps/TableBenchmark.scala`

- [ ] **Step 1:** Benchmarks `foreach`, `fold` (2 threads) and `sqlDump` over 100,000 made-up
  `categorylinks` rows from a fixed seed, as `RowParseBenchmark` is set up. Run
  `sbt "benchmarks/Jmh/run TableBenchmark"`; expect `foreach` well below `sqlDump`.
- [ ] **Step 2:** On the real `ukwiki-20261201-categorylinks.sql.gz` from disk, selecting `from`,
  `type` and `targetId`, with nothing else running: `foreach` at most 17 s, `fold` with two threads
  at most 8 s, both 20,429,489 rows. Put the figures in the pull request's description. If one is
  over, profile before going on; do not raise the limit.
- [ ] **Step 3:** Commit `Benchmarks: a table's rows by columns`; the Global Constraints; open the
  pull request.

---

## Pull request 4: the old readers go

### Task 13: Removal and documents

**Files:** Delete `D/SqlDump.scala`, `D/PageDump.scala`, `D/RedirectDump.scala` and their specs;
Create `D/PageRow.scala` (`PageRow`, `RedirectRow`); Modify `D/DatabaseDumps.scala` (`latestRun`,
`rows` and the feeds removed), `DT/SqlScannerSpec.scala` (the comparison with `SqlDump` replaced by
its expected rows), `benchmarks/.../TableBenchmark.scala`, `smoke/src/main/scala/smoke/Smoke.scala`,
`examples/` with `README.md`, `docs/compatibility.md`, `CLAUDE.md`, `CONTRIBUTING.md`,
`bots/popular/README.md`

- [ ] **Step 1:** `Smoke` reads its sample, with a full `CREATE TABLE`, through
  `TableFile(() => …).foreach(PageTable)(PageTable.id)`, count 1.
- [ ] **Step 2:** Remove the files; `sbt test` passes; `git grep -nE 'SqlDump|PageDump|RedirectDump'`
  finds only `docs/`.
- [ ] **Step 3:** Documents: `README.md` gets a compiled example (reading `ukwiki`'s largest articles
  by `foreach`); `docs/compatibility.md` says a schema refresh may add a table, a column or an enum
  case, and that a removed or retyped one waits for a breaking version; `CONTRIBUTING.md` says how to
  refresh `snapshots/tables/`; `CLAUDE.md` describes the module; the dumps are monthly in
  `DatabaseDumps`' scaladoc and the bot's README.
- [ ] **Step 4:** Publish locally and run `smoke/` as `CLAUDE.md` describes; the Global Constraints.
- [ ] **Step 5:** Commit `Dumps: the readers by position removed`; open the pull request.
