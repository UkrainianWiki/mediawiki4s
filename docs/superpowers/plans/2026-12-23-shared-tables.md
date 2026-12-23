# Shared Tables (pull request 1) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Three published modules under `tables/` that describe a row once as typed columns and
write it as a text table, TSV, wikitext, HTML, CSV or JSON, and read CSV and TSV back by header;
`mwx` and the popular bot moved onto them.

**Architecture:** `tables/core` (on `model` alone, for namespace ids; amended after review) holds `Cell`, `Column`, `Columns`, the
`TableFormat` and `RowSink` interfaces, the four formats without a library, and the reading model
(`Field`, `Record`, `ReadError`) with the TSV reader. `tables/csv` wraps FastCSV and `tables/json`
writes with ujson. `mwx`'s `Formats` keeps its JSON-value rows and its counting, now through an
`Io`-backed `Writer`; the popular bot's list, sheet and review table are column descriptions.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, FastCSV 4.4.1 (`de.siegmar:fastcsv`, a Java library),
ujson 4.4.1, scalatest 3.2.20.

**Spec:** `docs/superpowers/specs/2026-12-23-shared-tables-design.md`

## Global Constraints

- Folders, artifacts, packages: `tables/core` = `mediawiki4s-tables`, package
  `ua.org.wikimedia.mediawiki4s.tables`; `tables/csv` = `mediawiki4s-tables-csv`, package
  `…tables.csv`; `tables/json` = `mediawiki4s-tables-json`, package `…tables.json`.
- `tables/core` depends on `model` alone (amended after review: namespace ids), never on `core`; `tables/csv` on it and FastCSV;
  `tables/json` on it and ujson.
- An unpublished aggregate project `tables` (`publish / skip := true`, `compatNotPublished`); the
  root aggregates it; the three modules have `compatSettings` and `styleChecks` (thirteen
  published artifacts become sixteen).
- Code style (CONTRIBUTING.md): no `var` (one marked `// scalafix:ok DisableSyntax.var` where a
  sink counts, as `Formats` does today), no `null`, `return`, tuple accessors, default arguments,
  fully qualified names or magic numbers; overloads instead of defaults; warnings fatal.
- A plain column's text is escaped in every format; only a markup column reaches a wikitext table
  as given (spec, anti-goals).
- The popular bot's TSV list, wikitext list, sheet and review table stay byte for byte; its text
  list takes the shared layout; `mwx`'s output stays exactly as it is.
- No personal data or local paths in any file or commit (CLAUDE.md); fixtures use `Example Page`
  and the like.

## Review Focus

1. A cell text with `|`, `||`, `!!`, `[[…]]`, `{{…}}` or a line break in a plain column of a
   wikitext table: the table keeps its shape (Task 3 test "keep a plain cell from changing the
   table").
2. A CSV text cell `=1+1`, ` =x`, `-5` and `-x`: neutralised when asked, `-5` untouched, a number
   cell never touched (Task 5).
3. A TSV or CSV file with a BOM, CRLF line ends, comment and blank lines before the header, a
   short row: read as the review table reads it today (Task 4, Task 5).
4. `mwx` with stdout failing in the middle of a table's sample: the count stays the rows whose
   line reached stdout (Task 7, the existing `RunSpec`/`FormatsSpec` cases kept green, plus the
   new `IoLinesSpec`).
5. A `Long` above 2^53 and a `BigDecimal` in JSON: written exactly, not through a `Double`
   (Task 6).

---

## File Structure

```
tables/core/src/main/scala/ua/org/wikimedia/mediawiki4s/tables/
  Cell.scala        Cell, Align
  Column.scala      Column, Columns
  TableFormat.scala TableFormat, RowSink
  Plain.scala       private[tables]: a cell's text, a cell on one line
  TextTable.scala   the aligned text table
  Tsv.scala         TSV writing and reading
  WikiTable.scala   wikitext table
  HtmlTable.scala   HTML table
  Reading.scala     Field, Record, ReadError, ReadOptions, the shared header logic
tables/core/src/test/scala/…/tables/  ColumnsSpec, TextTableSpec, TsvSpec, WikiTableSpec, HtmlTableSpec, ReadingSpec
tables/csv/src/main/scala/…/tables/csv/   Csv.scala (writer and reader), Formulas.scala
tables/csv/src/test/scala/…/tables/csv/   CsvSpec, FormulasSpec
tables/json/src/main/scala/…/tables/json/ JsonLines.scala, JsonArray.scala, JsonColumns.scala, JsonCell.scala
tables/json/src/test/scala/…/tables/json/ JsonSpec, JsonColumnsSpec
cli/src/main/scala/…/cli/mwx/Formats.scala   rewritten over the modules
cli/src/main/scala/…/cli/mwx/IoLines.scala   a Writer that gives io.out a line at each \n
bots/popular/…/Render.scala, cards/SheetsCsv.scala, review/ReviewTable.scala   over the modules
```

`…` is `ua/org/wikimedia/mediawiki4s`.

---

### Task 1: The modules and the column model

**Files:**
- Modify: `build.sbt` (projects `tablesCore`, `tablesCsv`, `tablesJson`, aggregate `tables`; root
  aggregates `tables`)
- Create: `tables/core/src/main/scala/…/tables/Cell.scala`, `Column.scala`, `TableFormat.scala`,
  `Plain.scala`
- Test: `tables/core/src/test/scala/…/tables/ColumnsSpec.scala`

**Interfaces:**
- Produces:
  - `enum Cell { case Text(value: String); case Whole(value: Long); case Decimal(value: BigDecimal); case Empty; case PageLink(title: String, label: Option[Cell]) }`
  - `enum Align { case Left, Right }`
  - `final case class Column[R](header: String, cell: R => Cell, align: Align, markup: Option[R => String])`
    (invariant in `R`, so `Columns[Row](Column.long("n")(_.n))` infers): `cell` is the plain
    form, `markup` the wikitext a markup column writes.
  - `object Column`: `text[R](header: String)(get: R => String)`, `optionalText`,
    `long`, `optionalLong`, `int`, `optionalInt`, `decimal`, `optionalDecimal` (numbers
    `Align.Right`, texts `Align.Left`, `None` → `Cell.Empty`), `page[R](header)(title: R => String)`
    (`PageLink(title, None)`, left), `cell[R](header: String, align: Align)(get: R => Cell)`,
    `markup[R](header: String)(get: R => String)` (plain form `Text` of the same string) and
    `markup[R](header: String, plain: R => Cell)(get: R => String)`; each with
    `markup = None` but the two `markup` constructors.
  - `final case class Columns[R](columns: Vector[Column[R]])`: `apply(columns: Column[R]*)`,
    `headers: Vector[String]`, `isEmpty: Boolean`; two columns with one header fail with
    `IllegalArgumentException` naming the header when built; zero columns allowed.
  - `trait RowSink[-R] { def emit(row: R): Unit; def finish(): Unit }`: `finish` writes what the
    format still holds and its end, flushes `out` and does not close it.
  - `trait TableFormat { def sink[R](columns: Columns[R], out: Writer, onRow: () => Unit): RowSink[R]; final def write[R](columns: Columns[R], rows: IterableOnce[R], out: Writer): Int; final def text[R](columns: Columns[R], rows: IterableOnce[R]): String }`:
    `onRow` runs once per row right after that row's text was written to `out`; `write` returns
    how many times it ran; `text` writes to a `StringWriter`.
  - `private[tables] object Plain`: `text(cell: Cell): String` (`Text` as is, `Whole` its digits,
    `Decimal` `bigDecimal.toPlainString`, `Empty` `""`, `PageLink` its label's text else the
    title) and `oneLine(text: String): String` (every control character as a space).

- [ ] **Step 1: Add the four projects to `build.sbt`** after `model`: `tablesCore`
  (`file("tables/core")`, `compatSettings`, `styleChecks`, name `mediawiki4s-tables`, a one-line
  `description`, scalatest in Test), `tablesCsv` (`file("tables/csv")`, `dependsOn(tablesCore)`,
  `"de.siegmar" % "fastcsv" % "4.4.1"`), `tablesJson` (`file("tables/json")`,
  `dependsOn(tablesCore)`, `"com.lihaoyi" %% "ujson" % "4.4.1"`), and `tables`
  (`file("tables")`, `.aggregate(tablesCore, tablesCsv, tablesJson)`, `compatNotPublished`,
  `publish / skip := true`); add `tables` to the root's `aggregate`. A comment above them in the
  file's style says what they are.

- [ ] **Step 2: Write `ColumnsSpec`**

```scala
final case class Row(n: Long, title: String, share: Option[Int])
"Column" should "give typed cells, numbers right-aligned" in {
  val columns = Columns[Row](
    Column.long("n")(_.n), Column.text("title")(_.title), Column.optionalInt("share")(_.share)
  )
  columns.headers shouldBe Vector("n", "title", "share")
  columns.columns.map(_.align) shouldBe Vector(Align.Right, Align.Left, Align.Right)
  columns.columns.map(_.cell(Row(5, "A", None))) shouldBe
    Vector(Cell.Whole(5), Cell.Text("A"), Cell.Empty)
}
it should "keep a markup column's wikitext beside its plain form" in {
  val link = Column.markup[Row]("gallery", row => Cell.Whole(row.n))(row => s"[[G|${row.n}]]")
  link.cell(Row(3, "A", None)) shouldBe Cell.Whole(3)
  link.markup.map(_(Row(3, "A", None))) shouldBe Some("[[G|3]]")
  Column.text[Row]("t")(_.title).markup shouldBe None
}
"Columns" should "refuse two columns with one header" in {
  val error = intercept[IllegalArgumentException](
    Columns[Row](Column.text("t")(_.title), Column.long("t")(_.n))
  )
  error.getMessage should include("t")
}
"Plain" should "write each cell's text" in {
  Plain.text(Cell.Decimal(BigDecimal("1E+3"))) shouldBe "1000"
  Plain.text(Cell.PageLink("Example Page", Some(Cell.Whole(12)))) shouldBe "12"
  Plain.text(Cell.PageLink("Example Page", None)) shouldBe "Example Page"
  Plain.oneLine("a\tb\r\nc") shouldBe "a b  c"
}
```

- [ ] **Step 3: Run it to see it fail**

Run: `sbt "tablesCore/testOnly *ColumnsSpec"`
Expected: compilation fails, `Columns` not found.

- [ ] **Step 4: Write `Cell.scala`, `Column.scala`, `TableFormat.scala`, `Plain.scala`** as the
  Interfaces block says, scaladoc on each public member.

- [ ] **Step 5: Run it to see it pass**

Run: `sbt "tablesCore/testOnly *ColumnsSpec" tablesCsv/compile tablesJson/compile`
Expected: 4 tests pass, both projects compile.

- [ ] **Step 6: Commit** (`build.sbt`, `tables/`): "Tables: the modules and the column model".

---

### Task 2: The text table and TSV

**Files:**
- Create: `tables/core/src/main/scala/…/tables/TextTable.scala`, `Tsv.scala` (writing part)
- Test: `TextTableSpec.scala`, `TsvSpec.scala`

**Interfaces:**
- Consumes: Task 1's `Columns`, `TableFormat`, `RowSink`, `Plain`.
- Produces:
  - `final case class TextTable(width: Option[Int]) extends TableFormat`; `object TextTable`:
    `Gap = "  "`, `Cut = "…"`, `SampleRows = 100`, `private[tables] def fitted(natural: Vector[Int], room: Int): Vector[Int]`
    and `private[tables] def cut(text: String, width: Int): String` (moved from `Formats` as they
    are).
  - `object Tsv extends TableFormat` (reading added in Task 4).

The text table holds the first `SampleRows` rows, then writes the header, a rule of `-` per
column, and the held rows; each later row is written as it comes, cut to the widths. Widths are
the widest of the header and the sample's cells in code points (`Plain.oneLine(Plain.text(cell))`
of the plain form), fitted to `width - Gap.length * (columns - 1)` when `width` is set; a cell
is cut only when `width` is set. A `Right` column pads on the left, header included; every line
has its trailing whitespace stripped. For no rows it writes the header and the rule.

TSV writes the header line when the sink is made, then a line per row; cells are the plain text
with tab, CR and LF as spaces; line end `\n`.

- [ ] **Step 1: Write the specs**

```scala
// TextTableSpec
final case class Ranked(rank: Int, readers: Long, mobile: String, title: String)
private val columns = Columns[Ranked](
  Column.int("#")(_.rank), Column.long("readers")(_.readers),
  Column.text("mobile")(_.mobile), Column.text("article")(_.title)
)
"TextTable" should "align numbers right and texts left under a rule" in {
  TextTable(None).text(columns, Vector(Ranked(1, 100, "70%", "One"), Ranked(2, 45, "0% ?", "Two"))) shouldBe
    """#  readers  mobile  article
      |-  -------  ------  -------
      |1      100  70%     One
      |2       45  0% ?    Two
      |""".stripMargin
}
it should "write the header and the rule for no rows" in {
  TextTable(None).text(columns, Vector.empty) shouldBe
    "#  readers  mobile  article\n-  -------  ------  -------\n"
}
it should "cut cells to the width and count each row once its line is out" in {
  val out = java.io.StringWriter()
  val seen = scala.collection.mutable.ArrayBuffer.empty[Int]
  val sink = TextTable(Some(20)).sink(columns, out, () => seen += out.toString.count(_ == '\n'))
  sink.emit(Ranked(1, 100, "70%", "A title longer than the room"))
  seen shouldBe empty                 // held in the sample
  sink.finish()
  seen shouldBe Vector(3)             // header, rule, the row
  out.toString.linesIterator.forall(_.codePointCount(0, _.length) <= 20) shouldBe true
  out.toString should include(TextTable.Cut)
}
"TextTable.fitted" should "keep narrow columns and share the rest" in { /* the four cases of FormatsSpec, as they are */ }
"TextTable.cut" should "cut by code points" in { /* the three cases of FormatsSpec */ }

// TsvSpec
"Tsv" should "write a header and a line per row, breaks and tabs as spaces" in {
  Tsv.text(columns, Vector(Ranked(1, 100, "70%", "Example\tPage\r\nTwo"))) shouldBe
    "#\treaders\tmobile\tarticle\n1\t100\t70%\tExample Page  Two\n"
}
it should "write an empty cell as nothing" in {
  Tsv.text(Columns[Ranked](Column.optionalLong("all")(_ => None), Column.text("t")(_.title)),
    Vector(Ranked(1, 1, "", "A"))) shouldBe "all\tt\n\tA\n"
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `sbt "tablesCore/testOnly *TextTableSpec *TsvSpec"`
Expected: compilation fails, `TextTable` and `Tsv` not found.

- [ ] **Step 3: Write `TextTable.scala` and the writing part of `Tsv.scala`**

- [ ] **Step 4: Run them to see them pass**

Run: `sbt "tablesCore/testOnly *TextTableSpec *TsvSpec"`
Expected: all pass.

- [ ] **Step 5: Commit**: "Tables: the text table and TSV".

---

### Task 3: The wikitext and HTML tables

**Files:**
- Create: `tables/core/src/main/scala/…/tables/WikiTable.scala`, `HtmlTable.scala`
- Test: `WikiTableSpec.scala`, `HtmlTableSpec.scala`

**Interfaces:**
- Consumes: Task 1.
- Produces:
  - `final case class WikiTable(options: WikiTable.Options) extends TableFormat`;
    `final case class WikiTable.Options(cssClass: String, caption: Option[String], formatnum: Set[String])`
    (`formatnum`: the headers whose whole and decimal cells are written as `{{formatnum:n}}`);
    `WikiTable.Options.Default = Options("wikitable sortable", None, Set.empty)`.
  - `final case class HtmlTable(options: HtmlTable.Options) extends TableFormat`;
    `final case class HtmlTable.Options(cssClass: String, caption: Option[String], pageBase: Option[String])`;
    `HtmlTable.Options.Default = Options("wikitable sortable", None, None)`.

Wikitext, as the spec says: `{| class="{cssClass}"`, `|+ {caption}` when set, `! h1 !! h2`, then
per row `|-` and `| c1 || c2`, then `|}`; trailing whitespace stripped on each line. A plain
cell's text: line breaks (every control character) as a space, `|` as `&#124;`, and wrapped in
`<nowiki>…</nowiki>` (`</nowiki>` inside as `&lt;/nowiki>`) when it holds `[[`, `]]`, `{{`,
`}}`, `''`, `<`, `&`, `~~~` or `__`, looked for in the text before it is escaped; a header gets
the same plus `!` as `&#33;`. A markup column
writes `markup(row)` as given (line breaks too). `PageLink(title, label)`: `[[title]]` or
`[[title|label]]`, the title with a leading `:` when it holds a `:`, the label's text by the
plain-cell rule.

HTML, one element per line: `<table class="…">`, `<caption>…</caption>` when set, `<thead>`,
`<tr><th scope="col">h</th>…</tr>`, `</thead>`, `<tbody>`, `<tr><td>c</td>…</tr>` per row,
`</tbody>`, `</table>`; `&`, `<`, `>`, `"`, `'` as `&amp;`, `&lt;`, `&gt;`, `&quot;`, `&#39;` in
every text and attribute. A markup column writes its plain form. `PageLink` with `pageBase`:
`<a href="{pageBase}{title with spaces as _, URLEncoder-encoded in UTF-8, %2F and %3A back to / and :}">{label text or title}</a>`;
without it, the text.

- [ ] **Step 1: Write the specs**

```scala
// WikiTableSpec
final case class Row(rank: Int, title: String, readers: Long, note: String)
private val columns = Columns[Row](
  Column.int("#")(_.rank), Column.page("Article")(_.title),
  Column.long("Readers")(_.readers), Column.text("Note")(_.note)
)
private val options = WikiTable.Options("wikitable sortable", None, Set("Readers"))
"WikiTable" should "write the popular list's form" in {
  WikiTable(options).text(columns, Vector(Row(1, "One", 100, "x"))) shouldBe
    """{| class="wikitable sortable"
      |! # !! Article !! Readers !! Note
      ||-
      || 1 || [[One]] || {{formatnum:100}} || x
      ||}
      |""".stripMargin
}
it should "keep a plain cell from changing the table" in {
  val line = WikiTable(options).text(columns, Vector(Row(1, "One", 1, "a || b\n|} [[X]] {{t}}")))
    .linesIterator.toVector(3)
  line shouldBe "| 1 || [[One]] || {{formatnum:1}} || <nowiki>a &#124;&#124; b &#124;} [[X]] {{t}}</nowiki>"
}
it should "escape a header's ! and leave an apostrophe alone" in {
  WikiTable(WikiTable.Options.Default)
    .text(Columns[Row](Column.text("Readers' views!!")(_.note)), Vector.empty) should
    include("! Readers' views&#33;&#33;")
}
it should "write a markup column as given and link a namespaced title with a colon" in {
  val cols = Columns[Row](
    Column.markup[Row]("Gallery", r => Cell.Whole(r.readers))(r => s"[[${r.title}|${r.readers}]]"),
    Column.page("Page")(_ => "Category:Example")
  )
  WikiTable(WikiTable.Options.Default).text(cols, Vector(Row(1, "G", 12, ""))) should
    include("| [[G|12]] || [[:Category:Example]]")
}
it should "write a caption and the frame for no rows" in {
  WikiTable(WikiTable.Options("wikitable", Some("Top"), Set.empty))
    .text(Columns[Row](Column.text("t")(_.note)), Vector.empty) shouldBe
    "{| class=\"wikitable\"\n|+ Top\n! t\n|}\n"
}

// HtmlTableSpec
"HtmlTable" should "escape every text and link a page under the base" in {
  val html = HtmlTable(HtmlTable.Options("wikitable", Some("A & B"), Some("https://example.org/wiki/")))
    .text(Columns[Row](Column.page("Page")(_.title), Column.text("Note")(_.note)),
      Vector(Row(1, "Example Page/Sub", 1, "<b>\"x\" & 'y'</b>")))
  html shouldBe
    """<table class="wikitable">
      |<caption>A &amp; B</caption>
      |<thead>
      |<tr><th scope="col">Page</th><th scope="col">Note</th></tr>
      |</thead>
      |<tbody>
      |<tr><td><a href="https://example.org/wiki/Example_Page/Sub">Example Page/Sub</a></td><td>&lt;b&gt;&quot;x&quot; &amp; &#39;y&#39;&lt;/b&gt;</td></tr>
      |</tbody>
      |</table>
      |""".stripMargin
}
it should "write a markup column's plain form and a link without a base as text" in {
  val cols = Columns[Row](
    Column.markup[Row]("G", r => Cell.Whole(r.readers))(_ => "[[G|12]]"), Column.page("P")(_.title)
  )
  HtmlTable(HtmlTable.Options.Default).text(cols, Vector(Row(1, "A", 12, ""))) should
    include("<tr><td>12</td><td>A</td></tr>")
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `sbt "tablesCore/testOnly *WikiTableSpec *HtmlTableSpec"`
Expected: compilation fails.

- [ ] **Step 3: Write `WikiTable.scala` and `HtmlTable.scala`**

- [ ] **Step 4: Run them to see them pass**

Run: `sbt "tablesCore/testOnly *WikiTableSpec *HtmlTableSpec"`
Expected: all pass.

- [ ] **Step 5: Commit**: "Tables: the wikitext and HTML tables".

---

### Task 4: Reading by header, and the TSV reader

**Files:**
- Create: `tables/core/src/main/scala/…/tables/Reading.scala`
- Modify: `Tsv.scala` (reading)
- Test: `ReadingSpec.scala`

**Interfaces:**
- Produces:
  - `final case class Field[A](header: String, columnRequired: Boolean, read: String => Either[String, A], absent: Option[A])`:
    `read` takes the cell (an empty cell is `""`); `absent` is the value when the column is
    missing (`None` for a field whose column must be there). `def requireColumn: Field[A]` makes
    the header carry the column, the value still as read.
  - `object Field`: `text(header)` (column required, an empty cell fails `no {header}`),
    `optionalText(header)` (`Field[Option[String]]`, `""` → `None`, a missing column → `None`),
    `long`, `optionalLong`, `int`, `optionalInt`, `decimal`, `optionalDecimal` (a cell that
    does not parse fails `{header} {cell} is not a whole number` / `… not a number`).
  - `final case class ReadError(file: String, line: Option[Long], column: Option[String], message: String)`
    with `def text: String`: `{file}: the header has no {column} column` for a missing column,
    `{file}:{line}: {message}` for a cell.
  - `final case class Record(file: String, line: Long, cells: Map[String, String])`:
    `apply[A](field: Field[A]): Either[ReadError, A]`, `where: String` (`{file}:{line}`); a cell a
    short row lacks is `""`; with two columns of one header, the first.
  - `final case class ReadOptions(comment: Option[Char], skipBlank: Boolean)`;
    `ReadOptions.Default = ReadOptions(None, true)`.
  - `private[tables] object Headers { def check(header: Vector[String], fields: Seq[Field[?]], file: String): Either[ReadError, Unit] }`
    (first missing required column, in field order), shared with the CSV reader.
  - `Tsv.records(lines: Iterator[String], file: String, fields: Seq[Field[?]], options: ReadOptions): Either[ReadError, Iterator[Record]]`:
    a BOM at the start of the first line stripped, a `\r` at a line's end dropped, blank lines
    (`isBlank`) skipped when `skipBlank`, lines starting with the comment character skipped; the
    first remaining line is the header (no header: `Right` of an empty iterator, no check); the
    check runs before any record; line numbers are the file's, from 1; cells split on tab, none
    dropped.

- [ ] **Step 1: Write `ReadingSpec`**

```scala
private val title = Field.text("title")
private val id = Field.optionalLong("page_id")
private val leaveOut = Field.optionalText("leave_out").requireColumn
private def read(lines: String*) =
  Tsv.records(lines.iterator, "review.tsv", Vector(title, id, leaveOut), ReadOptions(Some('#'), true))
    .map(_.toVector)

"Tsv.records" should "find columns by header, skipping a BOM, CRs, comments and blank lines" in {
  val records = read("\uFEFF# note", "", "leave_out\ttitle\tpage_id\textra\r", "x\tExample Page\t12\t?").toOption.get
  records.map(r => (r.line, r(title), r(id), r(leaveOut))) shouldBe
    Vector((4L, Right("Example Page"), Right(Some(12L)), Right(Some("x"))))
}
it should "name a missing required column once, before any row" in {
  read("title\tpage_id", "Example Page\t12").left.map(_.text) shouldBe
    Left("review.tsv: the header has no leave_out column")
}
it should "read a missing optional column and a short row's cell as none" in {
  read("title\tleave_out", "Example Page").toOption.get.map(r => (r(id), r(leaveOut))) shouldBe
    Vector((Right(None), Right(None)))
}
it should "name the file, line and column of a cell that does not parse" in {
  read("title\tpage_id\tleave_out", "A\tx12\t").toOption.get.head(id).left.map(_.text) shouldBe
    Left("review.tsv:2: page_id x12 is not a whole number")
  read("title\tleave_out", "\tx").toOption.get.head(title).left.map(_.text) shouldBe
    Left("review.tsv:2: no title")
}
it should "give no records for a file without a header" in {
  read("# only a comment", "").map(_.size) shouldBe Right(0)
}
it should "read back what Tsv wrote" in {
  final case class Row(title: String, id: Option[Long])
  val written = Tsv.text(Columns[Row](Column.text("title")(_.title), Column.optionalLong("page_id")(_.id)),
    Vector(Row("Example Page", Some(12)), Row("Other Page", None)))
  Tsv.records(written.linesIterator, "t.tsv", Vector(title, id), ReadOptions.Default)
    .map(_.map(r => (r(title), r(id))).toVector) shouldBe
    Right(Vector((Right("Example Page"), Right(Some(12L))), (Right("Other Page"), Right(None))))
}
```

- [ ] **Step 2: Run it to see it fail**

Run: `sbt "tablesCore/testOnly *ReadingSpec"`
Expected: compilation fails.

- [ ] **Step 3: Write `Reading.scala` and `Tsv.records`**

- [ ] **Step 4: Run it to see it pass**

Run: `sbt "tablesCore/testOnly *ReadingSpec"`
Expected: all pass.

- [ ] **Step 5: Commit**: "Tables: reading by header, and TSV read back".

---

### Task 5: CSV on FastCSV

**Files:**
- Create: `tables/csv/src/main/scala/…/tables/csv/Csv.scala`, `Formulas.scala`
- Test: `CsvSpec.scala`, `FormulasSpec.scala`

**Interfaces:**
- Consumes: Tasks 1 and 4 (`TableFormat`, `Field`, `Record`, `ReadError`, `ReadOptions`,
  `Headers.check`; `Plain` is `private[tables]`, so reachable from `tables.csv`).
- Produces:
  - `enum LineEnd { case Crlf, Lf }` in `tables.csv`.
  - `final case class Csv(options: Csv.Options) extends TableFormat`;
    `final case class Csv.Options(lineEnd: LineEnd, neutraliseFormulas: Boolean)`;
    `Csv.Options.Files = Options(LineEnd.Crlf, false)`,
    `Csv.Options.Spreadsheets = Options(LineEnd.Crlf, true)`.
  - `Csv.records[A](in: Reader, file: String, fields: Seq[Field[?]], options: ReadOptions)(use: Iterator[Record] => A): Either[ReadError, A]`:
    closes its FastCSV reader after `use`.
  - `object Formulas { val Starts: Set[Char] = Set('=', '+', '-', '@', '\t', '\r'); def neutralised(text: String): String }`.

Writing: FastCSV's `CsvWriter.builder()` with `fieldSeparator(',')`, `quoteCharacter('"')`,
`commentCharacter('\u0000')` (so a field starting with `#` is not quoted, as wlxjury does),
`lineDelimiter` from `lineEnd`, `bufferSize(0)` (unbuffered, so a record is in `out` when
`onRow` runs; the caller buffers `out`), built on `out`; the header record when the sink is made,
a record per row of the plain cells' text; with `neutraliseFormulas` a `Text` cell (also a markup
column's plain `Text`) goes through `Formulas.neutralised`, never a number cell.
`Formulas.neutralised`: a text matching `-?\d+(\.\d+)?` as it is; else one whose first character
is in `Starts`, or whose first non-whitespace character is `=`, `+`, `-` or `@`, with `'` before
it; else as it is.

Reading: `CsvReader.builder()` with `commentStrategy(SKIP)` and `commentCharacter` when
`options.comment` is set (else `NONE`), `skipEmptyLines(options.skipBlank)`,
`allowExtraFields(true)`, `allowMissingFields(true)`, `ofNamedCsvRecord(in)`; a BOM at the start
of the first header name stripped; `Headers.check` before the first record; a record's line is
`getStartingLineNumber`; a `CsvParseException` (or FastCSV's unchecked parse error) becomes a
`ReadError` with the line it names.

- [ ] **Step 1: Write the specs**

```scala
// FormulasSpec
"Formulas.neutralised" should "quote a formula's start and pass numbers" in {
  Formulas.neutralised("=1+1") shouldBe "'=1+1"
  Formulas.neutralised("  =x") shouldBe "'  =x"
  Formulas.neutralised("\tx") shouldBe "'\tx"
  Formulas.neutralised("-x") shouldBe "'-x"
  Formulas.neutralised("-5") shouldBe "-5"
  Formulas.neutralised("3.25") shouldBe "3.25"
  Formulas.neutralised("'=x") shouldBe "'=x"
  Formulas.neutralised("Example Page") shouldBe "Example Page"
}

// CsvSpec
final case class Row(rank: Int, name: String, views: Long)
private val columns = Columns[Row](Column.int("rank")(_.rank), Column.text("name")(_.name), Column.long("views")(_.views))
"Csv" should "quote only where needed, CRLF for files" in {
  Csv(Csv.Options.Files).text(columns, Vector(Row(1, "B, \"q\"", 5), Row(2, "#x", -3))) shouldBe
    "rank,name,views\r\n1,\"B, \"\"q\"\"\",5\r\n2,#x,-3\r\n"
}
it should "end lines with LF when asked and neutralise text cells only" in {
  Csv(Csv.Options(LineEnd.Lf, true)).text(columns, Vector(Row(1, "=SUM(A1)", -3))) shouldBe
    "rank,name,views\n1,'=SUM(A1),-3\n"
}
it should "count a row once its record is in the writer" in {
  val out = java.io.StringWriter()
  val sink = Csv(Csv.Options.Files).sink(columns, out, () => out.toString should endWith("\r\n"))
  sink.emit(Row(1, "a", 1)); sink.finish()
}
it should "read back what it wrote, by header, skipping comments and a BOM" in {
  val name = Field.text("name"); val views = Field.long("views")
  val text = "\uFEFF" + "# a note\r\n" + Csv(Csv.Options.Files).text(columns, Vector(Row(1, "B, \"q\"", 5)))
  Csv.records(java.io.StringReader(text), "c.csv", Vector(name, views), ReadOptions(Some('#'), true))(
    _.map(r => (r.line, r(name), r(views))).toVector) shouldBe
    Right(Vector((3L, Right("B, \"q\""), Right(5L))))
}
it should "name a missing column" in {
  Csv.records(java.io.StringReader("a,b\r\n1,2\r\n"), "c.csv", Vector(Field.text("name")), ReadOptions.Default)(_.size)
    .left.map(_.text) shouldBe Left("c.csv: the header has no name column")
}
```

  Should FastCSV count the BOM line or the comment differently, the expected line is the file's
  physical line of the record (3 here); fix the code, not the number.

- [ ] **Step 2: Run them to see them fail**

Run: `sbt "tablesCsv/testOnly *FormulasSpec *CsvSpec"`
Expected: compilation fails.

- [ ] **Step 3: Write `Formulas.scala` and `Csv.scala`**

- [ ] **Step 4: Run them to see them pass**

Run: `sbt "tablesCsv/testOnly *FormulasSpec *CsvSpec"`
Expected: all pass.

- [ ] **Step 5: Commit**: "Tables: CSV on FastCSV".

---

### Task 6: JSON lines and the JSON array

**Files:**
- Create: `tables/json/src/main/scala/…/tables/json/JsonCell.scala`, `JsonLines.scala`,
  `JsonArray.scala`, `JsonColumns.scala`
- Test: `JsonSpec.scala`, `JsonColumnsSpec.scala`

**Interfaces:**
- Consumes: Task 1.
- Produces:
  - `object JsonLines extends TableFormat` and `def values(out: Writer, onRow: () => Unit): RowSink[ujson.Value]`:
    one compact object (keys the headers in order) or value per line; nothing for no rows.
  - `object JsonArray extends TableFormat` and the same `values`: `[`, each row on its line,
    held until the next shows whether it takes a comma (`onRow` when it is written), `]`; `[]`
    for no rows (mwx's form).
  - `private[json] object JsonCell { def text(cell: Cell): String }`: `Text` as
    `ujson.write(ujson.Str(s))`, `Whole` its digits, `Decimal` `toPlainString`, `Empty` `null`,
    `PageLink` its label's JSON else the title as a string. A markup column writes its plain form.
  - `object JsonColumns { val MaxColumns = 20; val ValueColumn = "value"; def fromFirst(first: ujson.Value): Columns[ujson.Value] }`:
    the first row's scalar fields (all its fields when none is scalar), at most `MaxColumns`, or
    one column `value` when it is not an object; cells as `Formats` gives them today (a string as
    it is, `null` `Empty`, anything else compact JSON as `Text`; a row that is not an object under
    an object first row goes in the first column, the others `Empty`), every column `Align.Left`.

- [ ] **Step 1: Write the specs**

```scala
// JsonSpec
final case class Row(title: String, views: Long, share: Option[BigDecimal])
private val columns = Columns[Row](Column.text("title")(_.title), Column.long("views")(_.views),
  Column.optionalDecimal("share")(_.share))
"JsonLines" should "write typed rows with numbers exact and empties as null" in {
  JsonLines.text(columns, Vector(Row("A \"q\"", Long.MaxValue, Some(BigDecimal("0.125"))), Row("B", 1, None))) shouldBe
    "{\"title\":\"A \\\"q\\\"\",\"views\":9223372036854775807,\"share\":0.125}\n{\"title\":\"B\",\"views\":1,\"share\":null}\n"
}
"JsonArray" should "write one array a row to a line, [] for none" in {
  JsonArray.text(columns, Vector(Row("A", 1, None), Row("B", 2, None))) shouldBe
    "[\n{\"title\":\"A\",\"views\":1,\"share\":null},\n{\"title\":\"B\",\"views\":2,\"share\":null}\n]\n"
  JsonArray.text(columns, Vector.empty) shouldBe "[]\n"
}
"values" should "write JSON values unchanged and count each as it is written" in {
  val out = java.io.StringWriter(); var count = 0 // scalafix:ok DisableSyntax.var
  val sink = JsonArray.values(out, () => count += 1)
  sink.emit(ujson.read("""{"a":[1]}""")); count shouldBe 0
  sink.emit(ujson.Str("x")); count shouldBe 1
  sink.finish(); count shouldBe 2
  out.toString shouldBe "[\n{\"a\":[1]},\n\"x\"\n]\n"
}

// JsonColumnsSpec
"JsonColumns.fromFirst" should "take the first row's scalar fields, nested values as compact JSON" in {
  val columns = JsonColumns.fromFirst(ujson.read("""{"pageid":1,"title":"A","revisions":[{"revid":10}]}"""))
  columns.headers shouldBe Vector("pageid", "title")
  columns.columns.map(_.cell(ujson.read("""{"pageid":22,"title":{"x":1}}"""))) shouldBe
    Vector(Cell.Text("22"), Cell.Text("{\"x\":1}"))
  columns.columns.map(_.align).distinct shouldBe Vector(Align.Left)
}
it should "show a row that is not an object in the first column" in {
  JsonColumns.fromFirst(ujson.Str("a")).headers shouldBe Vector("value")
  val objects = JsonColumns.fromFirst(ujson.read("""{"a":1,"b":2}"""))
  objects.columns.map(_.cell(ujson.Num(2))) shouldBe Vector(Cell.Text("2"), Cell.Empty)
}
it should "take at most 20 columns, and none of an object without fields" in {
  JsonColumns.fromFirst(ujson.Obj.from((1 to 25).map(n => s"c$n" -> ujson.Num(n)))).headers.size shouldBe 20
  JsonColumns.fromFirst(ujson.Obj()).isEmpty shouldBe true
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `sbt "tablesJson/testOnly *JsonSpec *JsonColumnsSpec"`
Expected: compilation fails.

- [ ] **Step 3: Write the four files**

- [ ] **Step 4: Run them to see them pass**

Run: `sbt "tablesJson/testOnly *JsonSpec *JsonColumnsSpec"`
Expected: all pass.

- [ ] **Step 5: Commit**: "Tables: JSON lines and the JSON array".

---

### Task 7: `mwx` on the modules

**Files:**
- Modify: `build.sbt` (`cli` `.dependsOn(…, tablesCsv, tablesJson)`)
- Create: `cli/src/main/scala/…/cli/mwx/IoLines.scala`
- Modify: `cli/src/main/scala/…/cli/mwx/Formats.scala`
- Test: `cli/src/test/scala/…/cli/mwx/IoLinesSpec.scala`; `FormatsSpec.scala` (the `fitted` and
  `cut` cases removed, now in `TextTableSpec`; every other case unchanged)

**Interfaces:**
- Consumes: `TextTable`, `Csv`, `LineEnd`, `JsonLines.values`, `JsonArray.values`,
  `JsonColumns.fromFirst`, `RowSink`.
- Produces: `Formats` keeps `chosen`, `write`, `Sink`, `Sink.apply` and `NoColumns` with their
  signatures (`Run.scala` is unchanged); `MaxColumns`, `Cut`, `Gap`, `ValueColumn`, `SampleRows`,
  `fitted` and `cut` leave `Formats` for the modules.
  `private[mwx] final class IoLines(io: Io) extends java.io.Writer`: gives `io.out` each line at
  its `\n` (without it), `flush` does nothing, `close` gives a line left without `\n`.

`Formats.Sink(output, io)`: `Jsonl` and `Json` are `JsonLines.values` / `JsonArray.values` on an
`IoLines`; `Table` and `Csv` open, at the first row, `TextTable(Some(io.width))` or
`Csv(Csv.Options(LineEnd.Lf, false))` over `JsonColumns.fromFirst(first)` on an `IoLines`, or,
when those columns are empty, tell `NoColumns` on stderr once and count every row as written, as
today. Every sink counts through `onRow = () => if !io.outFailed then count += 1`; `finish`
finishes the module's sink (if one was opened), closes the `IoLines` and gives the count.

- [ ] **Step 1: Write `IoLinesSpec`**

```scala
"IoLines" should "give io.out a line at each line end, and the rest on close" in {
  val io = RecordingIo(terminal = false, 80)
  val lines = IoLines(io)
  lines.write("a\nb"); io.outText shouldBe Vector("a")
  lines.write("c\n\nd"); io.outText shouldBe Vector("a", "bc", "")
  lines.close(); io.outText shouldBe Vector("a", "bc", "", "d")
}
```

- [ ] **Step 2: Run it to see it fail**

Run: `sbt "cli/testOnly *IoLinesSpec"`
Expected: compilation fails, `IoLines` not found.

- [ ] **Step 3: Add the dependencies, write `IoLines.scala`, rewrite `Formats.scala`, move the
  `fitted` and `cut` cases out of `FormatsSpec`**

  If a `FormatsSpec` or `RunSpec` case pins a CSV cell with a line break inside its quotes as one
  recorded `io.out` call, it now records two calls with the same bytes on stdout: change that
  expectation only, and ledger it.

- [ ] **Step 4: Run the cli's tests**

Run: `sbt "cli/testOnly *IoLinesSpec *FormatsSpec *RunSpec *RowsSpec *MwxEntrySpec"`
Expected: all pass, `FormatsSpec`'s output cases unchanged.

- [ ] **Step 5: Commit**: "mwx: its output formats on the shared tables".

---

### Task 8: The popular bot on the modules

**Files:**
- Modify: `build.sbt` (`botsPopular` `.dependsOn(…, tablesCore, tablesCsv)`)
- Modify: `bots/popular/src/main/scala/…/bots/popular/Render.scala`,
  `cards/SheetsCsv.scala`, `review/ReviewTable.scala`
- Test: `RunSpec.scala` (the text list's expectation), `ReviewTableSpec.scala`,
  `SheetsCsvSpec.scala` (unchanged, must stay green)
- Modify: `bots/popular/README.md` (the text list's sample, if it shows one)

**Interfaces:**
- Consumes: `Columns`, `Column`, `TextTable`, `Tsv`, `WikiTable`, `Csv`, `Field`, `Tsv.records`,
  `ReadOptions`.
- Produces: `Render.list`, `SheetsCsv.render`, `ReviewTable.read` and `ReviewTable.write` keep
  their signatures and messages.

- `Render.list`: `Format.Text` is `TextTable(None)` over `#` (int), `readers` (long), `all`
  (optional long, only when a row has all traffic), `mobile` (text: the share and ` ?` when
  flagged), `article` (text); `Format.Tsv` is `Tsv` over `rank`, `title`, `page_id`, `readers`,
  `desktop`, `mobile`, `all_traffic` (optional long, always present); `Format.Wiki` is
  `WikiTable(WikiTable.Options("wikitable sortable", None, Set(labels.readers, labels.all)))` over
  `labels.rank` (int), `labels.article` (page), `labels.readers` (long), `labels.all` (optional
  long, only when a row has all traffic).
- `SheetsCsv.render`: `Csv(Csv.Options.Files)` over `rank`, `name`, `views` (text,
  `text.views(row.views)`), `bar` (text, `{n}w`).
- `ReviewTable.read`: `Tsv.records(lines.iterator, file, Vector(Field.optionalText(Title).requireColumn, Field.optionalText(LeaveOut).requireColumn), ReadOptions(Some('#'), true))`,
  a `ReadError` given as its `text`; the cells it reads (`Title`, `PageIdColumn`, `CardName`,
  `LeaveOut`) are `optionalText` fields, trimmed and empty read as none, `_` in the title as a
  space, the page id and duplicate checks and their messages as today (`record.where` in place
  of `s"$file:$number"`).
- `ReviewTable.write`: `Tsv.text` over `Columns` built from the column names in `Columns`
  (`all_traffic` only when counted): place, mobile optional int; page id, readers, all traffic
  optional long; title text; flag, suggested name, card name, leave out optional text.

- [ ] **Step 1: Change `RunSpec`'s text expectation to the shared layout**

```scala
Render.list(ranking.rows, Format.Text, Labels.English, MobileFlag.Default) shouldBe
  """#  readers  all  mobile  article
    |-  -------  ---  ------  -------
    |1      100  157  70%     One
    |2       45   46  0% ?    Two
    |""".stripMargin
```

- [ ] **Step 2: Run it to see it fail**

Run: `sbt "botsPopular/testOnly *RunSpec"`
Expected: FAIL on the text list (no rule line, the mobile share right-aligned); the wiki and TSV
cases pass.

- [ ] **Step 3: Add the dependencies; rewrite `Render`'s three formats, `SheetsCsv.render` and
  `ReviewTable`'s `read` and `write` over the modules**

- [ ] **Step 4: Run the bot's tests**

Run: `sbt "botsPopular/testOnly *RunSpec *ReviewTableSpec *ReviewFilesSpec *ReviewSpec *SheetsCsvSpec *CardsSpec *MainSpec"`
Expected: all pass; `ReviewTableSpec`, `SheetsCsvSpec` and the wiki and TSV cases of `RunSpec`
unchanged.

- [ ] **Step 5: Update `bots/popular/README.md`** where it shows the text list, to the layout of
  Step 1.

- [ ] **Step 6: Commit**: "Popular bot: its list, sheet and review table on the shared tables".

---

### Task 9: Documents and the whole build

**Files:**
- Modify: `CLAUDE.md` (a module entry for `tables` after `model`; "thirteen" → "sixteen"; the
  `cli` and `botsPopular` entries name the modules they use), `README.md` (the module table: the
  three artifacts, one line each), `docs/releasing.md` ("thirteen artifacts" → "sixteen", the
  tables named), `smoke/build.sbt` (`"tables", "tables-csv", "tables-json"` in its list)

- [ ] **Step 1: Write the document changes** (repository-relative paths only).

- [ ] **Step 2: Run the whole build**

Run: `sbt -J-Xmx12g scalafmtAll scalafmtSbt scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck > {workspace}/full-build.log 2>&1; echo $?`
Expected: `0`; the log's last summary shows no failed test. (The popular bot's
`FontMeasureSpec` has failed now and then before this work; a failure there is reported by name,
not hidden.)

- [ ] **Step 3: Commit**: "Shared tables: documents and the published artifacts".
