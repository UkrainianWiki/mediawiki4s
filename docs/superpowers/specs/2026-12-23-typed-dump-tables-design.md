# Typed dump tables (design, 23 December 2026)

**Status:** approved on 2026-12-23. The first of four steps towards reports on articles by topic; the
later ones get designs of their own. Its background, with sources, is
[the investigation of the dumps' schema](../../research/2026-12-23-dumps-schema-and-relations.md).

In this document **decided** marks what the owner chose; everything else is the author's proposal,
open to correction at review.

## Intent

The owner wants to ask questions about the articles of a topic, subcategories included: which are
popular but short, unillustrated or unsourced, and how one topic compares between wikis (decided:
both a worklist for editors and a comparison of wikis). The answers need whole tables of several
wikis: categories, page properties, template and external links. The API is too slow for that, and
the library reads two dump tables today, `page` and `redirect`, each by a hand-written reader.

The steps (decided):

1. **Typed dump tables: this design.**
2. Topic lists that stay correct although the category tree drifts.
3. The report: a topic joined with article properties and page views.
4. A list of suspect category links, as evidence for a proposal to the community.

## Goals

- Every table Wikimedia publishes as SQL can be read with typed columns, derived from MediaWiki's
  own schema files.
- A caller names the columns they want. Only those are decoded, and reading another does not
  compile (decided).
- Columns are found by name in the dump's own `CREATE TABLE`, never by position.
- A large table is read about as fast as its file can be unpacked, using several cores where the
  caller's work allows it.
- A file is downloaded once and reused by later runs and other tasks.

## Non-goals

- Relations between tables and joins as library values: after this step, in a design of their own.
- Page text (the XML content exports), and with it exact source counts. See "Later" below.
- Recompressing downloaded files (decided: not in the first version). The reader must not depend on
  the compression, so that it can be added.
- Tables the dumps do not publish (`revision`, `actor`, `comment`, `user`, `logging`), columns that
  exist only in older schemas, writing dumps, and loading them into a database.

## Anti-goals

- A value in the wrong column. Production order differs from the schema files in `categorylinks`,
  `page_restrictions`, `site_stats` and `geo_tags`, in some cases without anything looking wrong.
- Silently partial results: a cut file, a missing column or a missing table is always an error.
- An `Option` that means "not requested" (a rule of this project).

## Constraints

- `dumps` depends on `core` and is written in direct style. Nothing is released yet, so its present
  API may change; the popular bot, `PageIndex` and their specs must keep working.
- Generated code and its inputs land in a pull request before the code that uses them.
- At most three connections at once to dumps.wikimedia.org; runs are monthly.
- No account names in recorded files, no local paths, code style and checks as in `CLAUDE.md`.

## Approaches

How a row reaches the caller was measured on `ukwiki`'s run of 1 December 2026, on 12 cores, with
throwaway code. Every reader gave the same totals for the columns compared.

| | `page`, 5.4M rows | `categorylinks`, 20.4M rows | Trade-off |
|---|---|---|---|
| today's `SqlDump` | 29.7 s | 103.8 s | every value decoded to text |
| **A. chosen columns (picked)** | 6.0 s | 11.4 s | rows look like the API's selections |
| B. one class per table | 7.6 s | 21.2 s | simplest to read; decodes everything; a schema change alters the class |
| C. a cursor over the current row | 5.2 s | 11.4 s | a kept row silently changes |
| A, two parsing threads | 2.7 s | 5.4 s | |
| A, eight parsing threads | 3.0 s | 4.9 s | |

The owner picked A, with C's technique inside it. Unpacking gzip alone takes 2.1 s and 4.0 s, so
more than two or three parsing threads gain little while one thread unpacks. The computer had other
work meanwhile, so these are upper figures: two later runs of `categorylinks` gave 8.8 to 9.5 s for
A, 3.2 to 4.6 s with two threads, 3.0 to 3.4 s with eight, and 2.8 s for unpacking alone.

## What a caller writes

Names are illustrative; the shapes are what this design fixes.

```scala
val dumps = DatabaseDumps(http, DumpStore.default)
val run = dumps.latest("uk.wikipedia", Set(PageTable, CategoryLinksTable)).get

// typed columns; p.length does not compile unless selected
val row = PageTable.id ++ PageTable.title ++ PageTable.length
run.foreach(PageTable)(row)(p => println(p.title))

// several cores: each block is folded on its own, the results are joined in file order
val sizes = run.fold(PageTable)(PageTable.length)(Stats.empty)((s, p) => s.add(p.length), _ ++ _)
```

- A selection belongs to its table: columns of two tables do not combine. Selecting a column twice
  does not compile. Rows are the named tuples the API's selections give (`RowOf`), and the check for
  duplicates is `Fields.Distinct`. `Fields` itself reads JSON and is not reused.
- `foreach` gives the rows in file order on the caller's thread. `fold` may run its first function
  on several threads at once, so that function must not touch shared state; its scaladoc says so.
- Both give their result only when the whole table was read. As today, `foreach` may have handed out
  rows before it fails on a damaged file.
- The same calls take a local file or an open stream in place of a run.
- **A raw form** reads any table, also one the library has no types for: its column names, and each
  value as bytes, text or null, by name.

## How it works

### 1. Runs and files

- The runs of a wiki are the dated folders of its listing (`/{db}/`), and a run is read from its
  `dumpstatus.json`: which tables it has, whether each is done, and each file's size and SHA-1.
  This replaces the per-table feeds under `latest/`.
- `latest` looks at the runs from the newest on. A run that still has a wanted table to finish is
  passed over for the one before it. A run that does not list a wanted table at all fails as
  `DumpError.NoTable`: an older run is never given in its place without the caller knowing. It is
  `None` only for a wiki with no run, or none finished.
- Commons has had no link tables since November 2026, so `NoTable` is an ordinary case there. A
  caller who accepts October's names that date: `run(wiki, date)` reads any run still on the site.
- `DumpStore` keeps downloaded files under `$XDG_CACHE_HOME/mediawiki4s/dumps` (else `~/.cache/…`),
  named as the site names them with the SHA-1 added. A download goes to a temporary name, is
  checked against the SHA-1 and then renamed, so an interrupted one never looks complete. Files are
  never removed automatically. Without a store, a table is streamed as today. The popular bot keeps
  streaming, so its disk use and options do not change.
- `DatabaseDumps.database` gives a wrong folder for `be-tarask`; the right one is `be_x_oldwiki`.

### 2. The scanner

- It works on bytes and keeps where each value starts and ends. A value is decoded only when its
  column was selected. This also saves binary columns: today's reader decodes everything as UTF-8,
  which destroys sort keys.
- Column positions come from the `CREATE TABLE`. A selected column that is missing fails as
  `DumpError.NoColumn` before the first row; columns the library does not know are ignored.
- It accepts what `SqlDump` accepts today: rows over any lines and statements, all of MySQL's
  escapes, `NULL`, negative and exponent numbers, other tables' statements skipped.
- For `fold`, one thread unpacks and cuts blocks, only after a line that a semicolon ends. That is
  safe because `mysqldump` writes a line break inside a value as `\n`, and every block but the first
  then starts between statements, so a file of several tables reads as with `foreach`. Statements
  are about 1 MiB, so a block of 4 MiB nearly always holds such a place; one without it grows. A
  block that does not start with a row or a statement fails as `Damaged`. The blocks in flight are
  bounded, so memory does not grow with the table.

### 3. The schema, recorded

`snapshots/tables/` holds, unedited, MediaWiki's `sql/tables.json` and the extensions' schema files
(FlaggedRevs, GeoData, Babel, Wikibase, PropertySuggester, GlobalUsage), each with its repository,
commit and licence (GlobalUsage's MIT notice is kept beside them), and the list of published tables,
each with its wiki, its run, the name of its job in that run's status and whether the newest runs
still have it (`current`) or it is kept from an earlier one (`kept`). The schema files come from the
extensions' and MediaWiki's master branch, the closest there is to what production runs.
Refreshing them is done by hand, by a `codegen` command.

"Published" means listed in a recent run of `ukwiki`, `wikidatawiki` or `commonswiki`, which
together have every table known today. Beside the schemas, the folder keeps each such table's
`CREATE TABLE` (no rows) from the newest run that has it: for `globalimagelinks` that is Commons'
of 1 October 2026. A table that stops being published stays generated until a breaking version, and
its documentation names the run it was recorded from. That holds while MediaWiki's or an extension's
master still describes it: `sbt snapshotTables` only records, and the `sbt generateModules` after it
stops at a published table that no schema file describes; what to do with it is decided then.

Caution for the Commons link tables of that run:
[the issue on their move](https://github.com/hatnote/montage/issues/625) says that since 8 September
2026 the copies on the main Commons wikireplica are no longer written. It says nothing of the dumps;
if the run was made from the same old tables, its links stop there. This is not established.

Master and production can differ for a while. The schema files decide what is generated, and the
hand-kept file lists each accepted difference with its reason: a column production lacks (selecting
it gives `NoColumn`) or one only production has (reachable through the raw form). A third kind is a
column that production lets be null and the schema does not: its type stays plain, as the schema
says, and the reason tells why no null is expected. The first and the third are also told in the
column's documentation. An unlisted difference fails the check, so a refresh needs a decision, which
one line in the file records; only a table that no schema file describes any more needs more than a
line.

A hand-kept file beside the generator's other name files says what the schema does not. It has one
line per column that needs one:

| It says | Example |
|---|---|
| the Scala name, when dropping the prefix is not enough | `img_size` (`size` is a member of every named tuple) |
| text or bytes | `cl_sortkey` is bytes; `page_title` is text |
| a boolean | `page_is_redirect` |
| which column an id refers to | `cl_from -> page.page_id`, `cl_target_id -> linktarget.lt_id` |
| that a value means none | `rd_interwiki` `''`, `rd_fragment` `''` |
| a remark for the column's documentation | `gil_page` is a page of the wiki in `gil_wiki` |

A binary column that is listed neither as text nor as bytes fails the generation, so a refresh
cannot guess. So does a line for a column that no longer exists.

### 4. The generated tables

One object per published table, in the package `dumps.tables`, written by `sbt generateModules` and
covered by CI's check that regenerating changes nothing. A column's documentation is the schema's
own comment. Types:

| Schema | Scala |
|---|---|
| `integer`, `bigint`, `smallint` | `Long`; `title.Namespace` for a namespace; an id type where the reference file names one |
| `mwtinyint` | `Boolean` when listed, else `Int` |
| `float`, `decimal` | `Double`, `BigDecimal` |
| `mwtimestamp`, `datetimetz` | `Instant`; both written forms, `20261201000000` and `2026-12-01 00:00:00`, are read as UTC |
| `mwenum` | an open enumeration, with `Other(value)` |
| `binary`, `blob`, `string`, `text` | `String` or bytes, as listed |
| an expiry | `String`, as elsewhere in the library (`infinity` or a timestamp) |

- A column is an `Option` only when the schema lets it be null or the hand-kept file says a value
  means none; the scaladoc gives the reason.
- Ids are `PageId`, `RevisionId`, `UserId` and `LogId`. A new `LinkTargetId`
  joins `categorylinks`, `pagelinks` and `templatelinks` with `linktarget`; it lives in `dumps`,
  since the API never shows it. Ids of unpublished tables (`img_actor`) stay `Long`.
- Text that is not valid UTF-8 is read with replacement characters, as today; a caller who needs the
  exact bytes uses the raw form.

### 5. What moves

`PageRow`, `RedirectRow` and `PageIndex` stay, and are read through the new tables. `PageDump`,
`RedirectDump` and `SqlDump` are removed once nothing uses them; `smoke/`, a build of its own, calls
`SqlDump.rows` too.

## Errors

`DumpError` keeps `Http`, `NoFile` and `Damaged` and gains `NoTable`, `NoColumn` and `Mismatch` (a
download of another size or SHA-1). Messages name tables, columns, files and statuses, never a row's
values.

## How it is checked

- **Scanner:** every escape, null and number form; the same input read through buffers of 1 to 64
  bytes, so each value crosses a buffer's edge somewhere; bytes that are not UTF-8 kept unchanged;
  `fold` equal to `foreach` for 1, 2 and 8 threads and for blocks cut anywhere allowed.
- **Against today's reader:** both read the same fixtures and agree on every value, before `SqlDump`
  is removed. The present fixtures of `dumps` have a shortened `CREATE TABLE` or none, so they are
  completed first.
- **Schema:** the recorded `CREATE TABLE` of every published table (columns only, no rows) must have
  exactly the columns of its generated object, but for the listed differences. A swapped order must
  not change what is read.
- **Generator:** golden files, and the failures named above.
- **Compile time:** an unselected column, a duplicate and a column of another table do not compile.
- **Runs and store:** scripted answers for a missing table, an unfinished one, a wrong checksum and
  an interrupted download.
- **Speed:** JMH benchmarks in `benchmarks`, on made-up rows. Before the pull request that adds
  `foreach` and `fold` is reported ready, both read the real `ukwiki` `categorylinks` of 1 December
  2026 from disk, selecting `cl_from`, `cl_type` and `cl_target_id` with their final types, on the
  computer used above: at most 17 s for `foreach` and 8 s for `fold` with two threads, 1.5 times the
  figures above. That is a check by hand, not in CI.

## Order of work

It is a project of four pull requests:

1. The scanner, the raw form, runs from `dumpstatus.json`, the store, the selection type and
   `LinkTargetId`.
2. The recorded schemas, the hand-kept file, the generator and the generated tables, with no other
   hand-written code.
3. Reading them (`foreach`, `fold`), and `PageIndex` and the popular bot moved over.
4. The old readers removed, `smoke/` moved over, and the documents brought up to date:
   `docs/compatibility.md`, `README.md`, `CLAUDE.md`, and the two places that still call the dumps
   twice-monthly (`DatabaseDumps` and the popular bot's README).

It starts from `main` once the opaque `Namespace` has landed: that change touches `PageRow`,
`RedirectRow` and `PageIndex`, and generating `Int` first would mean generating twice.

## Left to the builder

Names; block and buffer sizes; the default number of parsing threads (measure; about two); whether
`fold` uses plain threads or ox, given that `dumps` depends on `core` only today; how the hand-kept
file is laid out; whether the third and fourth pull requests are one.

## Later

- **Recompression.** What helps most is storing a file as independent blocks, so that unpacking runs
  on several threads too; the algorithm comes second. The same `categorylinks` (2.4 GB unpacked) in
  144 blocks, read from memory inside the JVM:

  | Format and library | 1 thread | 8 threads | Size |
  |---|---|---|---|
  | gzip, `java.util.zip` (in the JDK) | 3.2 s | 0.54 s | 248 MB |
  | zstd, zstd-jni 1.6.0-3 (native) | 1.5 s | 0.29 s | 230 MB |
  | zstd, aircompressor 2.0.3 (pure Java) | 3.2 s | 0.89 s | 230 MB |
  | lz4, lz4-java 1.16.0 (native) | 1.4 s | 0.32 s | 364 MB |
  | lz4, lz4-java 1.16.0 (pure Java) | 3.0 s | 0.45 s | 364 MB |

  So the first choice, when it is needed, is gzip in blocks: no dependency, any tool reads it, and
  `pageviews`' `SliceStore` already writes one gzip member per block. zstd-jni saves about a quarter
  of a second more on this table and brings native code. aircompressor's newer line needs Java 25.
- **Page text.** The format is still XML in bzip2, now from the
  [MediaWiki Content File Exports](https://wikitech.wikimedia.org/wiki/MediaWiki_Content_File_Exports).
  scalawiki already has a reader for it, built on Aalto, which should be ported rather than written
  again. On 655 MB of `ukwiki` text Aalto took 3.0 s, the JDK's StAX parser 3.5 s, its SAX parser
  4.1 s and Woodstox 4.3 s; scalawiki's settings for Aalto (`configureForSpeed`, no replacing of
  entity references) made no measurable difference on this text. bzip2 took 17 to 23 s to unpack it
  on one thread, so unpacking in parallel matters more there than the parser; `pageviews` already
  does that for bzip2. Recompressing pays here, unlike for the tables. The same text cut at page
  ends into 40 blocks, 8 threads in the JVM, a page parsed with Aalto:

  | Format | Unpacked | Unpacked and parsed | Size |
  |---|---|---|---|
  | bzip2 | 7.4 s | 7.5 s | 120 MB |
  | gzip | 0.53 s | 1.06 s | 174 MB |
  | zstd-jni, level 3 | 0.24 s | 0.78 s | 168 MB |
  | zstd-jni, level 9 | 0.19 s | 0.79 s | 141 MB |
  | lz4-java, native | 0.15 s | 0.71 s | 271 MB |

  And 13.07 GB, the larger of the two files of `ukwiki`'s content of 1 December 2026 (2,842,050
  pages), in 780 blocks, the same way; other work ran beside it, so only the large gaps count:

  | Format | Unpacked | Unpacked and parsed | Size |
  |---|---|---|---|
  | bzip2 | 118 s | 151 s | 1.97 GB |
  | gzip | 5.1 s | 14.7 s | 2.79 GB |
  | zstd-jni, level 3 | 2.4 s | 11.9 s | 2.56 GB |
  | zstd-jni, level 9 | 3.0 s | 12.5 s | 2.14 GB |
  | lz4-java, native | 2.6 s | 14.6 s | 4.26 GB |

  zstd at level 9 fits best: a tenth larger than bzip2 and as fast to read as the others; gzip in
  blocks is the choice without a dependency.
- **Whether an article has sources** can be told from `templatelinks` and `externallinks` without
  its text. Of 965 random `ukwiki` articles, 110 had neither a citation template nor an outside
  link, and 8 of those had footnotes. How many sources it has cannot, since a template is recorded
  once per page.
