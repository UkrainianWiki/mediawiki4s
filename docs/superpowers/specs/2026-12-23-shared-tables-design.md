# Shared tables: one description of a row, every output format

## Intent

The tools of this repository write the same kinds of tables, each with its own code: `mwx` writes
JSON lines, a JSON array, a terminal table and CSV (`cli/mwx/Formats`); the popular bot writes a
text table, TSV and a wikitext table (`Render`), a second CSV for its cards (`SheetsCsv`), and
writes and reads its review table as TSV (`ReviewTable`); the oversight bot writes fixed-text
reports. The tools still to be ported write more of the same: scalawiki's wlx statistics post
wikitext tables (`org.scalawiki.dto.markup.Table`: headers, rows, a caption, a CSS class) and
write and read image and monument CSVs as a cache; wlxjury streams CSV exports (FastCSV, every
cell neutralised against spreadsheet formulas), reads uploaded CSV file lists and is to get a UI,
which may show HTML tables.

A row is to be described once, as typed columns, and written in any format, and read back from
CSV or TSV by its header. The code is a library of its own, not part of `cli`: a deployed tool
(wlxjury, a web app) uses it without decline, the terminal or `mwx`.

## Goals

- One description of a row's columns gives every format: an aligned text table, TSV, CSV, JSON
  lines, a JSON array, a wikitext table and an HTML table.
- A cell is typed, so each format writes it as it should: a number as a JSON number, right-aligned
  in the text table; an empty cell as `null` in JSON and nothing in the others.
- Every format escapes what would break it: a `|` in a wikitext cell, `<` and `&` in HTML, a
  tab or a line break in TSV, quotes in CSV.
- CSV and TSV are read back by their header: columns found by name, a missing required column or
  a cell that does not parse reported with the file, line and column.
- Rows stream: a writer takes them one at a time and writes to a `java.io.Writer`, so a large
  export (wlxjury's, chunked through a pekko `Source`) holds no more than a row, and the text
  table no more than its sample.
- Formats are pluggable: a tool takes only the modules of the formats it uses, and a format
  backed by a library brings that library only to the tools that take it.

## Non-goals

- Wiki markup beyond tables (galleries, sections, categories, file links) and charts: they come
  with the port of the wlx statistics, in a design of their own.
- Spans, per-cell styles and sort keys in the wikitext and HTML tables: wlx's tables use none.
- Spreadsheet files (`.xlsx`, `.ods`).
- Rewriting wlxjury's exports in this work: wlxjury takes the module when it moves to
  mediawiki4s.

## Anti-goals

- A cell's text reaching a format unescaped, so that a title or an account's summary changes a
  table's structure or runs as a formula in a spreadsheet; only a column the caller declares as
  wiki markup is written as it is, and only into a wikitext table.
- A tool made to take a dependency for a format it does not use.
- The oversight bot's tables showing anything its reports do not (a title, a text, an account
  name): its rows hold ids, links and outcome codes only, whatever the format.

## Approaches

1. **Typed columns over the caller's row type** (chosen). A `Column[R]` is a header and a
   function from the row to a typed cell; a `Columns[R]` is the ordered columns. Each format has a
   writer over `Columns[R]` and an iterator of rows. Reading is the mirror: a typed field found by
   its header. The JSON formats keep numbers as numbers, the text table aligns them.
2. **A grid of strings**, as scalawiki's `Table`. Simplest, but every type is lost: the JSON
   formats would write numbers as strings and the text table could not align them, and each
   caller converts its values by hand, as `Render` does today.
3. **Typed columns, with every format written by hand.** Rejected by the owner: where a library
   does the work (CSV), the module reuses it.

Chosen: approach 1, with CSV on FastCSV and JSON on ujson, in three modules under one folder.

## Modules

Under a new folder `tables/`, aggregated by an unpublished project `tables` (`publish / skip`,
`compatNotPublished`), which the root aggregates; the three modules are published and enter
`compatCheck` (thirteen artifacts become sixteen).

| Folder | Artifact | Package | Formats | Depends on |
|---|---|---|---|---|
| `tables/core` | `mediawiki4s-tables` | `tables` | columns, cells, writer and reader interfaces; text table, TSV, wikitext table, HTML table | `mediawiki4s-model` (namespace ids) |
| `tables/csv` | `mediawiki4s-tables-csv` | `tables.csv` | CSV, written and read | `mediawiki4s-tables`, FastCSV |
| `tables/json` | `mediawiki4s-tables-json` | `tables.json` | JSON lines, JSON array; columns taken from JSON values | `mediawiki4s-tables`, ujson |

The packages sit under `ua.org.wikimedia.mediawiki4s` as every other. The base module depends on
`model` alone (for the namespace ids of a page link), never on `core`, so a tool that only writes
tables takes no HTTP client; `model` brought upickle until it was made JSON-free in the next pull
request ([its design](2026-12-23-json-free-model-design.md)).

FastCSV: the version wlxjury pins (4.4.1), or the newest 4.x at the time of the work. ujson: the
build's.

## The model

- `Cell`: `Text(String)`, `Whole(Long)`, `Decimal(BigDecimal)`, `Empty`, and `PageLink(namespace:
  Int, title: String, label: Option[Cell])`, a link to a wiki page by its namespace's id
  (`title.Namespace`) and prefixed title (the popular bot's wikitext table links
  each article; wlx's links a count to its gallery, `[[{gallery}|{n}]]`). Each format writes a
  link as it can: `[[title]]` or `[[title|label]]` in wikitext, `<a href>` in HTML when the
  writer is given a page address (`https://{host}/wiki/`), and elsewhere the label when there is
  one (so a count stays a number in JSON and CSV), else the title. *(Author's call: the label.)*
- Wiki markup in a cell is the caller's choice, per column, never guessed from the text (the
  owner's decision: wlx's tables put links, templates and monument names written in wikitext in
  their cells). A column is plain (the default: its text escaped in every format) or markup
  (`Column.markup`): the wikitext table writes its text exactly as given, nothing escaped, and
  every other format writes its plain form, the markup text itself unless the column gives
  another, escaped by that format's rules.
- `Column[R](header: String, cell: R => Cell, align: Align)`, with constructors for the common types
  (`Column.text`, `Column.long`, `Column.int`, `Column.decimal`, each with an `Option` form that
  gives `Empty`, and `Column.page`).
- `Columns[R]`: the columns in order; two columns with one header are refused when it is built.
- A table's caption and CSS class are options of the writers that have them (wikitext, HTML).

## Writing

- Every format writes its header (and its frame) also for no rows; `mwx` opens a table or CSV
  only at its first row, so it still prints nothing for none. *(Planning amendment.)*
- A format is a value with `write[R](columns, rows: IterableOnce[R], out: Writer): Int` (the
  count of rows written) and a streaming form, a sink that takes rows one at a time and is
  finished once (`mwx` writes as the pager reads, and must count only the rows that reached
  stdout, as `Formats.Sink` does today).
- **Text table:** `mwx`'s layout moved over as it is: a header, a rule of `-`, the first 100
  rows (`SampleRows`) set the widths, measured in code points, an optional width fits the columns
  to it (`fitted`), a cut cell ends in `…`, at most 20 columns; without a width, no cell is cut.
  A column has an alignment, from its type (`Column.long` and the other number columns right,
  text left; its header aligned with it), so an empty cell or a mixed column stays straight; the
  columns `JsonColumns.fromFirst` gives are left-aligned, as `mwx`'s are today. *(Author's call:
  the popular bot's text list takes this layout, a rule line and widths from its first 100 rows
  included, and its spec and README follow; its TSV, wikitext list, sheet and review table stay
  byte for byte.)*
- **TSV:** a header row, a line per row, `\n` line ends; no quoting (IANA's
  `text/tab-separated-values` forbids a tab or a line break in a cell), so a tab, CR or LF in a
  cell is written as a space, as the review table does today.
- **Wikitext table:** `{| class="…"`, an optional `|+ caption`, a header row (`! a !! b`), a
  `|-` and a line per row (`| a || b`), `|}`. A text cell is escaped so it cannot change the
  table: `|` as `&#124;` (not `{{!}}`, which the preprocessor turns back into a `|` before the
  table is parsed), a line break as a space, a header's `!` as `&#33;`, and a cell that holds
  markup anywhere (`[`, `]`, `{{`, `}}`, `''`, `<`, `&`, `~~~`, `__`, `://`, so external links
  and bare addresses too) wrapped in
  `<nowiki>…</nowiki>` (a `</nowiki>` inside it escaped); a character that means something at a
  line's start (`#`, `*`, `-`) needs nothing, since every cell is written after `| ` or `! `. A
  link to a category or a file (namespace 14 or 6) is written with a leading `:`, so it is
  linked, not added or shown; no other link takes one, since no page of another namespace has a
  title the wiki reads as a category, a file or another wiki, and editors write
  `[[Star Wars: Episode IV]]` without it. *(Planning amendments; the namespace rule replaced
  "a title that holds a `:`" after the final review.)* This is the rule of a plain
  column only; a markup column's cells are written as given. Numbers may be written as
  `{{formatnum:n}}`, chosen per column (the popular bot's list formats its views and not its
  rank). *(Builder check; the `&#124;` and the markup list are the author's calls.)*
- **HTML table:** `<table class="…">`, an optional `<caption>`, `<thead>` with `<th
  scope="col">`, `<tbody>`; `&`, `<`, `>`, `"` and `'` escaped in every cell and attribute.
- **CSV** (`tables.csv`): through FastCSV, RFC 4180 quoting (only where needed), CRLF line ends
  by default, LF as an option (`mwx` writes lines to stdout); an option neutralises formulas as
  wlxjury does (`=`, `+`, `-`, `@`, a tab or a CR at a text cell's start, or whitespace then one
  of the first four, gets a leading `'`; a number cell is never touched), on for exports meant
  for spreadsheets.
- **JSON** (`tables.json`): JSON lines (one object a row, keyed by header) and a JSON array (one
  row a line, `[]` for none), numbers as numbers, `Empty` as `null`. Beside the typed rows, the
  JSON writers take `ujson.Value` rows as they are, so `mwx` writes the API's answers unchanged;
  and `JsonColumns.fromFirst(row)` gives the columns of a JSON row (its scalar fields, at most 20)
  so `mwx`'s table and CSV of an answer work as today.

## Reading

- `Field[A](header, parse: String => Either[String, A])` with the common types and an optional
  form; a reader of a CSV (`tables.csv`, FastCSV's named records) or TSV (base module) file gives
  rows by which each field is read: `Either[ReadError, A]`, `ReadError(file, line, column,
  message)`.
- A byte-order mark is stripped, `\r` before a line end dropped, a header found on the first line
  that is not blank or a comment (comment lines, `#` at the start, skipped when asked: the review
  table's rule); extra columns are ignored; a required field whose column is missing fails once,
  naming the column, before any row is read.
- Trimming a cell and reading `_` as a space stay the review table's own rules, on top.

## Who takes what (first pull request)

- `mwx`: `Formats` becomes a thin layer over the three modules: `-o jsonl` and `-o json` the JSON
  writers on the answers as they are; `-o table` and `-o csv` the text table and CSV over
  `JsonColumns.fromFirst`, whose columns are left-aligned: its output stays exactly what it is,
  which `FormatsSpec` and the other `RecordingIo` specs pin.
- The popular bot: `Render`'s text, TSV and wikitext lists, `SheetsCsv` and the review table's
  writing and reading move onto the modules; the TSV, the wikitext list, the sheet and the
  review table stay byte for byte as today, and the text list takes the shared layout.
- The oversight bot: a second pull request, once the modules have landed: its planned and done
  edits as rows (wiki, item type, id, action, outcome code, link), written in a format a flag
  chooses, beside the reports as they are.
- wlxjury and the port of the wlx statistics take the modules when they move to mediawiki4s.

## Constraints

- The repository's code style (CONTRIBUTING.md): no `var` but where `Formats` already marks one,
  no tuple accessors, named constants, typed results, warnings fatal.
- Published under the binary rule (docs/compatibility.md); `CompatBaseline` stays empty until the
  first release.
- CLAUDE.md's module list, the README's module table and docs/compatibility.md name the new
  artifacts in the same pull request.

## Left to the builder

- The names of the format values and options, the exact method signatures, and how a sink is
  finished.
- How `mwx`'s `Io` (counted lines, a failed stdout) is put behind a `Writer`, as long as the
  count stays the rows that reached stdout.
- Which tests pin each format: at least a round trip of every escaping rule, a CSV and a TSV read
  of a file the writer wrote, and the popular bot's files compared with today's.
