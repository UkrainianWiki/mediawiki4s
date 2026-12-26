# Page Text from the Dumps — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A published module `mediawiki4s-dumps-pages` that gives each page of a wiki once, with its text and the facts of its newest revision, from Wikimedia's content file exports.

**Architecture:** A file's bzip2 blocks are found in one pass and unpacked on several threads (`Bzip2`, moved from `pageviews` to `dumps/core`). The unpacked text is cut after `</page>` into pieces, and the JDK's StAX parser reads each piece. `PageFile` reads a file the caller has; `PageDumps` finds, downloads and checks a wiki's files through a `DumpSource`.

**Tech Stack:** Scala 3.9.0, the JDK's `javax.xml.stream`, commons-compress (already used), scalatest.

**Spec:** `docs/superpowers/specs/2026-12-26-dumps-page-text-design.md`

## Global Constraints

- The newest revision only: a page with a second revision, or a text of which only the `id` or `location` is given, is `DumpError.Damaged`, which says what kind of file it seems to be. A length without a text and without those is a page whose `textMissing` is true.
- An error names files and page ids, never a title, an account or a text.
- `foreach` runs on the caller's thread in the file's order and returns the number of pages only when the file was read to its end. `fold` joins in the file's order; `zero` and `add` share nothing.
- Memory: a few blocks for each thread and the longest page. Never a list of all pages.
- No new library. Direct style; overloads, never default arguments; CONTRIBUTING.md's code style; warnings are fatal.
- Fixtures are made up (`ExampleUser`, `example.org`): no page, title or account of a real wiki in the repository. No local path.
- Two pull requests: Tasks 1 to 4; Tasks 5 and 6, once `dump-sources` has landed. Never merge without the owner's word.

## Review Focus

1. Compressed data that holds a block's mark by accident (about one read in 10,000 of the Ukrainian Wikipedia's 3 GB) must not end as `Damaged` (Task 1).
2. A file cut exactly between two blocks must be `Damaged`, not a wiki with fewer pages (Task 2).
3. A page with a million `&lt;` must be read on every JDK from 21 on, whose limits for XML entities grow stricter (Task 3).
4. On Commons `text` must be the wikitext, also when the structured data stands beside it or the main text is empty (Task 3).
5. A caller whose function throws, or whose thread is interrupted, must get that failure at once, with no thread left behind (Task 4).

## File Structure

`C` is `dumps/core/src/main/scala/ua/org/wikimedia/mediawiki4s/dumps`, `P` is `dumps/pages/src/main/scala/ua/org/wikimedia/mediawiki4s/dumps/pages`, `T` the same under `src/test/scala`.

| file | holds |
| --- | --- |
| `C/Bzip2.scala` (moved) | a bzip2 file's blocks: found, cut, unpacked one by one |
| `P/PageText.scala`, `P/FileHead.scala` | what a page and the top of a file hold |
| `P/PagePieces.scala` | a file's bytes as pieces of XML that end at a page's end |
| `P/PageXml.scala` | one piece's pages, by StAX |
| `P/PageFile.scala`, `P/Pages.scala` | a file the caller has; `foreach`, `fold`, the filter |
| `P/PageDumps.scala`, `P/PageRun.scala`, `P/ContentParts.scala` | a wiki's runs and their files, by the source |
| `T/MadeExport.scala` | made-up exports, packed with small blocks |
| `T/CheckTexts.scala` | the check by hand over a real file |

---

### Task 1: `Bzip2` for whole files

**Files:**
- Move: `pageviews/…/Bzip2.scala` to `C/Bzip2.scala`, `Bzip2Spec` to `dumps/core/src/test/…/dumps/`; Modify: `pageviews/…/WikiSlice.scala`, `build.sbt` (commons-compress for `dumpsCore`)

**Interfaces:**
- Produces: `private[mediawiki4s] object Bzip2` with `Mark`, `marks`, `Block`, `Cutter` as they are, but `Block.data: Option[Array[Byte]]` (`None` when it does not unpack; `WikiSlice` turns that into the `PageviewsError.Damaged` it gives today), `Block.joined(next: Block): Option[Block]` (the bits of both, when they touch), and `Cutter.finished: Boolean` (the last mark seen was a stream's end).

- [ ] **Step 1: Write the failing tests** in `Bzip2Spec`, beside those it has:
  - `marks` over 1 MB of random bytes with marks written at each of the 8 bit offsets, at the first bit and at the last possible one, finds them all and no other
  - a block cut in two at a made-up place (a `Mark` that is none): the first half's `data` is `None`, and `first.joined(second).flatMap(_.data)` is the block's text; blocks of different buffers or with a gap give `None` or the right text, never another
  - `finished` is `true` after a whole file and after two streams end to end, `false` when the file is cut before its trailer
- [ ] **Step 2: Run** `sbt "dumpsCore/testOnly *Bzip2Spec"`: does not compile.
- [ ] **Step 3: Implement.** `marks` tests a whole byte at a time: for each of the 8 offsets the bytes that lie wholly inside a mark are known, so a table by byte value rules out nearly every place, and only the rest is compared bit by bit. Measure on 200 MB of a real file: at least 300 MB/s on one thread, or the marks are looked for on the unpacking threads.
- [ ] **Step 4: Run** `sbt dumpsCore/test pageviews/test`: PASS, `pageviews`' specs unchanged. **Commit** `dumps: bzip2 blocks for whole files, shared with pageviews`.

### Task 2: From bytes to pieces

**Files:**
- Create: `P/PagePieces.scala`, `T/MadeExport.scala`; Modify: `build.sbt` (project `dumpsPages` in `dumps/pages`, on `dumpsCore` `compile->compile;test->test`, in the aggregate `dumps`); Test: `T/PagePiecesSpec.scala`

**Interfaces:**
- Consumes: `Bzip2`
- Produces:
  - `private[pages] final class PagePieces(in: InputStream, name: String, threads: Int) extends Iterator[Array[Byte]], AutoCloseable`: UTF-8 XML in order; the first piece ends after `</siteinfo>` and its line end, each other one after a `</page>` and its line end; the last holds `</mediawiki>` alone
  - `MadeExport(pages: Vector[String]).xml: String`, `.bzip2: Array[Byte]` (blocks of 100 kB), and `MadeExport.page(id: Long, title: String, text: String): String`

- [ ] **Step 1: Write the failing tests.**
  - The pieces joined are the file, for: no page; one page; 1,000 pages; a page of 3 MB that spans blocks; `</page>` cut across two blocks; the same not packed; two bzip2 streams end to end.
  - `Damaged` that names the file for: a file cut at each of a hundred places spread over it, exactly between two blocks, and inside the trailer; a flipped byte in a block; a file that is not XML; an empty file. The whole pieces before the damage come first.
  - A mark by accident: a `Bzip2.Block` that does not unpack is joined with the next one, up to three times, before the file is `Damaged` (tested through a constructor that takes the blocks).
  - 200 blocks with `threads = 2`: never more than 6 unpacked blocks held at once (counted by a hook of the test).
- [ ] **Step 2: Run** `sbt "dumpsPages/testOnly *PagePiecesSpec"`: FAIL.
- [ ] **Step 3: Implement.** The caller's thread reads and cuts into blocks; a pool of daemon threads unpacks; results are taken in order from a bounded queue, as `Blocks.fold` does. `</page>` is looked for as bytes, since `<` is escaped inside a text.
- [ ] **Step 4: Run again:** PASS. **Commit** `dumps-pages: a content file cut at the ends of its pages`.

### Task 3: A page

**Files:**
- Create: `P/PageText.scala`, `P/FileHead.scala`, `P/PageXml.scala`; Test: `T/PageXmlSpec.scala`

**Interfaces:**
- Produces:

```scala
final case class PageHead(id: PageId, namespace: Namespace, title: PageTitle, redirect: Option[PageTitle])

final case class PageText(
    id: PageId, namespace: Namespace, title: PageTitle, redirect: Option[PageTitle],
    revision: RevisionId, parent: Option[RevisionId], time: Instant,
    contributor: Contributor, comment: Option[String], minor: Boolean,
    model: String, text: String, bytes: Long, sha1: Option[Sha1],
    slots: Vector[SlotText], visibility: Visibility
):
  def toRecords(codec: TitleCodec): Either[TitleError, (PageRecord, RevisionRecord)]
final case class SlotText(role: String, model: String, text: String, bytes: Long, sha1: Option[Sha1], hidden: Boolean)

final case class FileHead(
    siteName: String, database: String, generator: String,
    caseRule: NamespaceInfo.Case, namespaces: Vector[NamespaceInfo]
):
  def titleCodec: TitleCodec

private[pages] object PageXml:
  def head(piece: Array[Byte], name: String): FileHead
  def pages(piece: Array[Byte], name: String, wanted: PageHead => Boolean): Iterator[PageText]
```

- [ ] **Step 1: Write the failing tests**, each on a made-up `<page>` in the form of the real files:
  - an ordinary page: every field; `minor` with `<minor />`; no `<parentid>` and no `<comment>`: `None`; the text `a &lt;b&gt; &amp;amp; ]]&gt; 😀\n` comes unescaped with its last line break
  - `<text bytes="0" />`: `""`, `sha1` `None`; `<text bytes="12" deleted="deleted" />`: `""` and `contentHidden`; `<comment deleted="deleted" />`: `None` and `commentHidden`; `<contributor deleted="deleted" />`: `Contributor.Hidden` and `contributorHidden`
  - `<ip>192.0.2.1</ip>`: `Contributor.Ip`; `<username>` with the id 0: `Unregistered`; `imported>ExampleUser`: `Unregistered`; else `Named`
  - a `<content>` with the role `mediainfo` after the main text: `text` and `model` are the main ones, `slots` has the other; the same with an empty main text; the same with `<content>` before `<text>`
  - an element nobody knows, holding a `<text>` and an `<id>` of its own, before and after the known ones: ignored
  - a second `<revision>`: `Damaged` whose message says that the file holds older revisions; `<text bytes="12" id="7" />`: `Damaged` that says that it holds no texts; both name the page's id and not its title
  - a page not `wanted`: absent, and its text never made into a string (a page of 20 MB given to `pages` with nothing wanted allocates under 5 MB on its thread, by `ThreadMXBean.getThreadAllocatedBytes`)
  - a text with 1,000,000 `&lt;`: read whole, also with the system property `jdk.xml.totalEntitySizeLimit=1000`; a `<!DOCTYPE` at the top: `Damaged`, nothing fetched
  - `toRecords`: the page's and the revision's records, field by field; a redirect's target; a title the codec refuses: `Left`
  - `head`: the names, `first-letter` and `case-sensitive`, a namespace with its own case, the main one's empty name; `titleCodec` reads `Приклад:A` by the file's own name of namespace 4
- [ ] **Step 2: Run** `sbt "dumpsPages/testOnly *PageXmlSpec"`: FAIL.
- [ ] **Step 3: Implement**, porting the way of scalawiki's `XmlParser` (element by element, unknown ones passed over) but with the depth counted: a child is looked for only among the children of its parent, and an unknown element is skipped with all it holds. One `XMLInputFactory`, made by `XMLInputFactory.newDefaultFactory()` so that no other parser on the class path takes its place, with `SUPPORT_DTD` and external entities off.
- [ ] **Step 4: Run again:** PASS. **Commit** `dumps-pages: a page read from its XML`.

### Task 4: A file

**Files:**
- Create: `P/Pages.scala`, `P/PageFile.scala`, `T/CheckTexts.scala`, `docs/research/2026-12-26-dumps-page-text.md`, `examples/…/PageTexts.scala`; Modify: `build.sbt`, README, `docs/compatibility.md`, `docs/releasing.md`, `smoke/`, CLAUDE.md; Test: `T/PageFileSpec.scala`

**Interfaces:**
- Consumes: `PagePieces`, `PageXml`
- Produces:

```scala
trait Pages:
  def foreach(use: PageText => Unit): Long
  def fold[A](threads: Int)(zero: => A)(add: (A, PageText) => A, join: (A, A) => A): A
  def pages(wanted: PageHead => Boolean): Pages      // both filters hold when used twice
final class PageFile(path: Path) extends Pages:
  def head: FileHead
```

- [ ] **Step 1: Write the failing tests.**
  - `foreach` gives the pages of a made-up file in order and their number; `fold` with 1, 2 and 8 threads gives the same list by `Vector` and `++`; each with a filter and with two; a file without pages gives 0 and `zero`
  - a damaged file: the pages before the damage are given, then `Damaged` with the file's name and the last whole page's id
  - `use`, `add` or `join` throws: that exception comes out unwrapped, and within 5 s no thread named `dump-pages-` lives; the same for an interrupt, as an `InterruptedException`
  - a missing file: `NoFile` with the file's name; two reads of one `PageFile` give the same; `threads = 0`: `IllegalArgumentException`
- [ ] **Step 2: Run** `sbt "dumpsPages/testOnly *PageFileSpec"`: FAIL. **Step 3: Implement.** `foreach` unpacks on as many threads as there are processors, at most four, and calls `use` on the caller's. **Step 4: Run again:** PASS.
- [ ] **Step 5: `CheckTexts {file}`**, a main in the test sources: the pages, by model and by namespace, those hidden, those whose text has another length or SHA-1 than its attributes (their ids), the seconds and the largest heap. A spec runs it on a made-up file with one wrong SHA-1.
- [ ] **Step 6: By hand**, in `$XDG_CACHE_HOME/mediawiki4s/perf/{date}-dumps-page-text/`: `CheckTexts` with `-Xmx2g` over both files of the Ukrainian Wikipedia, the Ukrainian Wikisource and the six small wikis of 2026-12-01, and one file of Commons. Expected: every page (the number of `<page>` lines that `bzcat | grep -c` counts), and no text that differs but those that `sha1sum` confirms as the file's own. At most 4 minutes for the Ukrainian Wikipedia on 8 threads on an idle machine. The results go into the research note.
- [ ] **Step 7: Documents:** README's list of artifacts and a compiled example, the counts of artifacts, `smoke/`, CLAUDE.md (the module, known gaps: newest revision only, temporary accounts read as named).
- [ ] **Step 8: Run** `sbt test "scalafixAll --check" scalafmtCheckAll scalafmtSbtCheck compatCheck`: PASS. **Commit** `dumps-pages: each page of a content file`, open the first pull request.

### Task 5: A wiki's runs

Starts when `dump-sources` is on `main`; read its `SourceParts.scala`, `SiteLayout.scala` and `DumpSource.scala` first, since the names below are the branch's of 2026-12-26.

**Files:**
- Create: `P/PageDumps.scala`, `P/PageRun.scala`, `P/ContentParts.scala`; Modify: `C/SiteLayout.scala`; Test: `T/PageDumpsSpec.scala`

**Interfaces:**
- Consumes: `DumpSource.Site(root, keptIn)`, `DumpSource.Folder(root, verify)`, `SiteLayout.in`/`at`, `PartialFile.write`/`download`, `Http`, `DatabaseDumps.database(wiki)`
- Produces:

```scala
final class PageDumps(source: DumpSource, http: Http):
  def runs(wiki: String): Vector[LocalDate]            // the newest first; finished or not
  def run(wiki: String, date: LocalDate): PageRun
  def latest(wiki: String): PageRun
final class PageRun extends Pages:
  def wiki: String
  def date: LocalDate
  def files: Vector[ContentFile]                       // in the order of page ids
  def head: FileHead
final case class ContentFile(name: String, first: PageId, last: PageId, bytes: Long, sha256: String)
// SiteLayout
def content(database: String, date: LocalDate): Vector[String]   // other/mediawiki_content_current/{db}/{yyyy-MM-dd}/xml/bzip2
```

- [ ] **Step 1: Write the failing tests** against a site of the test's own (as `DumpSite` in `dumps/core`):
  - `runs` from the listing; `latest` passes over a date without `SHA256SUMS`; a date without it asked by `run` is `NoFile`; a wiki without a folder is `NoFile` that names the wiki, and nothing else is asked
  - two files of page ranges are read as one run, in the order of ids whatever the list's order, `fold` across both; `files` has the sizes before anything is downloaded
  - with a folder: downloaded into the site's layout with `SHA256SUMS` beside it, one request at a time; a second `PageRun` downloads nothing; another size, or another checksum on the site, downloads again; wrong bytes are `Mismatch` and leave no file under the name; a listed name with `/` or `..` is refused
  - without a folder: streamed, the pages first and `Mismatch` at the end when the checksum differs, nothing written
  - `Folder`: read where it lies with no request sent; without `verify` a wrong checksum is read, with it `Mismatch`; a file that is not there is `NoFile` naming the folder
- [ ] **Step 2: Run** `sbt "dumpsPages/testOnly *PageDumpsSpec"`: FAIL. **Step 3: Implement**, `ContentParts` with one class for the site and one for a folder, as `SourceParts` in `dumps/history`. **Step 4: Run again:** PASS. **Commit** `dumps-pages: a wiki's runs, from the site or a folder`.

### Task 6: Try it, and the documents

- [ ] **Step 1: By hand:** `latest("uk.wikivoyage")` from the site with a folder and without, then from that folder as a `Folder` with `verify`: the same number of pages three times; `latest("uk.wikinews")`: `NoFile`.
- [ ] **Step 2:** The README's example and CLAUDE.md for `PageDumps`; the sentence on `pages-articles` for a wiki without an export.
- [ ] **Step 3: Run** the whole check of Task 4, Step 8: PASS. **Commit** `dumps-pages: documents`, open the second pull request.
