# Page text from the dumps: `mediawiki4s-dumps-pages`

Status: approved by the owner on 2026-12-26.

## What and why

A module that reads the text of every page of a wiki from Wikimedia's
[content file exports](https://wikitech.wikimedia.org/wiki/MediaWiki_Content_File_Exports). Three uses wait for it:

- the wikitext parser is checked against MediaWiki on whole wikis ([its design](2026-12-26-wikitext-parser-design.md), section "The pages"; that
  design is on its own branch until its first pull request lands);
- scalawiki's own reader (`scalawiki-dumps`) can be dropped when scalawiki moves to this library;
- reports over a wiki's text, which now take a script each time.

**Goals.** Each page once, with its text and the facts of its newest revision; millions of pages in constant memory; several threads, since
unpacking bzip2 is nearly all of the time; the same rules for finding, keeping and checking files as the other dump modules.

**Not goals.** Older revisions (`mediawiki_content_history`: the same XML, so the reader can be widened later), writing XML, an index into the
middle of a file, a database, parsing the wikitext.

## The files

Measured on the exports of 2026-12-01:

- `other/mediawiki_content_current/{db}/{yyyy-MM-dd}/xml/bzip2/`: `SHA256SUMS` and files `{db}-{date}-p{first}p{last}.xml.bz2`, one for most
  wikis, two for the Ukrainian Wikipedia, about twenty for the English one. The newest five months are kept.
- All namespaces are there, talk and user pages too, and each page has one revision.
- Not every wiki is there: `ukwikinews` has no export, only an empty folder. The older `pages-articles` dump, which has the same XML without talk and
  user pages, still has it. `pages-meta-current` is announced to stop, and is already a 404 for `ukwikinews`.
- A file is one bzip2 stream of many blocks, which can be unpacked apart from one another.
- `<text>` has its length and SHA-1 (base 36) as attributes. In six whole wikis (201,050 pages) the SHA-1 fitted the text in all but one of the
  200,607 pages with text. So a reader can prove what it read.
- An empty page is `<text bytes="0" />`. A hidden comment or author is an element with `deleted="deleted"`.
- On Commons most files have a second text, their structured data: `<content>` with `<role>mediainfo</role>`, a `<model>` and a `<text>` of its
  own inside the revision (7,387 of the first 8,671 pages of one file).
- About 1% of the pages are not wikitext (JavaScript, CSS, Lua, JSON); `<model>` tells.

## What it looks like

```scala
val dumps = PageDumps(http, DumpSource.fromEnv())
val run = dumps.latest("uk.wikipedia")            // a PageRun: wiki, date, files, sizes

run.foreach { page =>                             // in the file's order, on the caller's thread
  println(s"${page.title.value}: ${page.text.length}")
}

val calls = run.pages(_.namespace == Namespace.Main)
  .fold(8)(0L)((n, page) => n + count(page.text), _ + _)
```

- `PageDumps`: `runs(wiki)`, the dates, the newest first; `run(wiki, date)`; `latest(wiki)`. A date without `SHA256SUMS` is not finished and is
  passed over by `latest`. A wiki without a folder, or for `latest` without a finished run, is `DumpError.NoFile`, which
  names the wiki; `pages-articles` is never read in its place unasked.
- `PageFile(path)` reads a file that the caller has: XML packed with bzip2 or not packed, with one revision a page, as the content files and
  `pages-articles` are. A page with a second revision, or a text of which only the `id` or `location` is given (a file of stubs), is refused
  as `DumpError.Damaged`, which says what kind of file it seems to be. A guess at which revision was meant would be a silent mistake.
  A text that the wiki itself could not give (a length without a text; one page in the 5.4 million of the Ukrainian Wikipedia) closes no
  file: the page comes with `""`, and `textMissing` tells it from an empty one.
- `PageText`, one page: `id: PageId`, `namespace: Namespace`, `title: PageTitle`, `redirect: Option[PageTitle]`, `revision: RevisionId`,
  `parent: Option[RevisionId]`, `time: Instant`, `contributor: Contributor`, `comment: Option[String]`, `minor: Boolean`, `model: String`,
  `text: String`, `bytes: Long`, `sha1: Option[Sha1]`, `slots: Vector[SlotText]`, `visibility: Visibility`. An empty page has the text `""` and
  no SHA-1; a hidden text is `""` too and `visibility.contentHidden` says so. `text` is always the main one; `slots` has the others (`role`,
  `model`, `text`, `bytes`, `sha1`, `hidden`), which on Commons is the structured data as JSON.
- `toRecords(codec)` gives the shared `PageRecord` and `RevisionRecord`, their titles read by a `TitleCodec` that the caller chooses.
- `pages(filter)` takes a `PageHead` (id, namespace, title, redirect), which comes first in the XML: the text of a page left out is never made
  into a string.
- `foreach` and `fold` do what they do for the tables. `fold`'s blocks are cut where a page ends and joined in the order of the file, so `zero`
  and `add` share nothing.
- `head: FileHead`, what stands at the top of the file: the site's name, its database's, the generator, the case rule and the namespaces
  (`NamespaceInfo`). It is not a `title.SiteInfo`, which needs the server, the main page and more that the file lacks. `head.titleCodec` is good
  for the file's own titles; it knows no aliases and no interwiki prefixes, so for typed names or links `wiki.site.titleCodec` is the one to use.
- A temporary account cannot be told from a named one in the XML, so it reads as `Contributor.Named`, as where else the source does not say.

## How it works

1. **Bytes.** The file is read once, cut into bzip2 blocks, and each is unpacked on a thread. `pageviews` does this already (`Bzip2`): that object
   moves to `dumps/core`, private to the library, and both use it.
2. **Pages.** The unpacked blocks are joined and cut after `</page>`. A page's text cannot hold those characters, since `<` is escaped in it.
3. **XML.** Each piece is read by a StAX parser, ported from scalawiki's `XmlParser`: it goes from element to element, passes over
   those it does not know, and so stands new ones. scalawiki's looks for an element by name at any depth; here the depth counts, or the
   `<text>` of a file's structured data could be taken for the page's.

Memory is a few blocks for each thread and the longest page.

**What fails.** `DumpError`, as in the other modules: a file cut short or not XML (`Damaged`, with the file's name and the id of the last whole
page), another checksum (`Mismatch`), a file that is not there (`NoFile`). Never a title, an account or a text. Pages before the damage have been
given; `foreach` returns the number of pages only when the file was read to its end. A page of over 64 MB of XML is `Damaged` too, since only a
file with older revisions, or without any page, is known to look so, and gathering it to find out could fill the memory.

**Keeping files.** By the `DumpSource`, as for the tables:

- the site with a folder: a run's files are downloaded there in the site's own layout, one at a time, and checked against `SHA256SUMS`, which is
  kept beside them. A kept file is used again when the kept list has the checksum that the site lists now and its size is the site's; it is not
  hashed again at each opening, which for the English Wikipedia would mean over 40 GB;
- the site without a folder: a file is read as it streams, and its checksum is compared at its end, so a `Mismatch` comes after the pages;
- a folder that is only read, as on Toolforge: the files are read where they lie, and their checksums compared only with `verify`.

`SHA256SUMS` has no sizes, so they come from the site's listing, and a `PageRun` tells them before anything is downloaded.

As built: one `PageDumps` asks the site one thing at a time, so a function given to a read that streams must not ask it (an
`IllegalStateException`); a list that names another file than the run's, or pages twice, is `Damaged`; damage names the last whole page of its
own file, not of the one before.

## Approaches

| | For | Against |
| --- | --- | --- |
| **A module of its own, blocks unpacked in parallel** (recommended) | fits "`dumps` is a group of modules"; the whole of the Ukrainian Wikipedia in minutes | needs `Bzip2` moved out of `pageviews` |
| scalawiki's reader as it is, on one thread | least work | bzip2 alone took 17 to 23 s for 655 MB on one thread, so over ten minutes for the Ukrainian Wikipedia |
| Our own packed copy (zstd or gzip in blocks) made at the first read | unpacks 20 to 50 times faster than bzip2 | a second copy on the disk and a format to look after; can be added later without a change to callers |

**The XML parser.** On 655 MB Aalto (scalawiki's) took 3.0 s and the JDK's 3.5 s, while bzip2 took five times as long. Recommended: the JDK's, so the
module brings no library. Both have the same interface, so scalawiki's code is ported all the same.

## Tests

- Made-up files in the real form: a page with structured data, whose text comes after the main one, a file of stubs, a page with two revisions,
  an empty page, a redirect, a hidden author and comment, an IP author, a page of another model, an element
  the reader does not know, text with escaped markup, emoji and `]]>`, a page longer than a bzip2 block, a page cut across two blocks.
- `fold` with 1, 2 and 8 threads gives what `foreach` gives; a file cut at any of a hundred places is `Damaged` and never a short count.
- A site of the tests' own for listings, checksums, a run not finished, a wiki without an export, a kept file used again.
- By hand, over the whole Ukrainian Wikipedia and Wikisource: the number of pages, and each text's SHA-1 and length against the file's
  attributes; the pages where they differ are listed. The speed and the memory go into a research note.

## Order of work

1. `Bzip2` to `dumps/core`; the module with `PageFile` and `PageText`: everything about reading, on a file the caller has. It needs nothing that
   is not on `main`, and is enough for the parser's check.
2. `PageDumps`: runs, downloads, checksums, written on `DumpSource`.

## Decided here, approved with the design

- Only the newest revision for now.
- The JDK's XML parser, not Aalto.
- `pages-articles` is read only when the caller gives the file.
- Files with several revisions a page and files of stubs are refused, not read in part.
- Structured data is given as text, not decoded.
- A text whose SHA-1 does not fit is given as it is, since the one such page found is the site's own mismatch; only the check by hand looks.
