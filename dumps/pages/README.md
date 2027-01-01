# mediawiki4s-dumps-pages

[How to depend on it](../../README.md#install).

## Page texts

`mediawiki4s-dumps-pages` (package `dumps.pages`) reads the text of every page of a wiki, talk and user pages too, from Wikimedia's monthly [content file exports](https://wikitech.wikimedia.org/wiki/MediaWiki_Content_File_Exports). `PageDumps` finds a wiki's runs in the [site or a folder](../README.md#the-site-or-a-folder), and a `PageRun` reads all files of one:

```scala
import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.dumps.{DumpSource, Http}
import ua.org.wikimedia.mediawiki4s.dumps.pages.PageDumps
import ua.org.wikimedia.mediawiki4s.title.Namespace

val dumps = PageDumps(Http(DefaultSyncBackend()), DumpSource.fromEnv())
val run = dumps.latest("uk.wikivoyage")
println(s"${run.date}: ${run.files.size} file(s), ${run.files.map(_.bytes).sum} bytes")

// every page in the files' order, on this thread
val pages = run.foreach { page =>
  if page.text.length > 100_000 then println(s"${page.title}: ${page.text.length}")
}
println(s"$pages pages")

// a sum over the articles, on eight threads; no text is made of the other pages
val articles = run.pages(page => page.namespace == Namespace.Main && page.redirect.isEmpty)
val withTables = articles.fold(8)(0)(
  (count, page) => if page.text.contains("{|") then count + 1 else count,
  _ + _
)
println(s"$withTables articles with a table")
```

`PageFile` reads one file that you have:

```scala
import java.nio.file.Path
import ua.org.wikimedia.mediawiki4s.dumps.pages.PageFile

val file = PageFile(Path.of("ukwikinews-20261201-pages-articles.xml.bz2"))
println(s"${file.head.siteName}, written by ${file.head.generator}")
println(s"${file.foreach(page => println(page.title))} pages")
```

- **A page** is a `PageText`: its id, namespace, title and redirect, and its newest revision with the time, the author, the summary, the content model and the text. On Wikimedia Commons `slots` has the file's structured data as JSON.
- **Which files.** XML with one revision for each page, packed with bzip2 or not: the exports of `mediawiki_content_current`, and the older `pages-articles` dumps. Not every wiki has the exports: `latest` then fails with `DumpError.NoFile`, which names the wiki, and nothing else is read in their place. Such a wiki still has its `pages-articles` dump in its folder at [dumps.wikimedia.org](https://dumps.wikimedia.org/backup-index.html), without talk and user pages, which `PageFile` reads. A file with older revisions too, or one of stubs, is refused with `DumpError.Damaged`, which says what it seems to be.
- **Downloads and checks.** Where no folder of dumps is found, `DumpSource.fromEnv()` is `DumpSource.site(sys.env)`, so the example downloads into the folder of downloads. From that source a file is downloaded once, when it is first read, to its place there, checked against the run's `SHA256SUMS`, and stays there until you delete it; `run.files` tells the sizes before that. With `.streaming` nothing is kept: a file is read as it arrives, its checksum is compared at its end, so a `DumpError.Mismatch` comes after its pages, and each read asks the site again. In a folder that is only read the checksums are compared with `verify = true`, else nothing is.
- **One question at a time.** While a run streams, the functions you give to `foreach`, `fold` and `pages` must not ask the run or its `PageDumps` for anything: that is an `IllegalStateException`. Take what they need, such as `run.head.titleCodec`, before the read.
- **Threads.** `foreach` gives the pages in the file's order on your thread. `fold` reads them on as many threads as you say and joins the results in the file's order, so the function that adds a page must not touch shared state. Memory is a few MB for each thread and the longest page ([measured on whole wikis](../../docs/research/2026-12-26-dumps-page-text.md)).
- **Damage.** A file cut short, or one that does not read, fails with `DumpError.Damaged`, which names the file and the last whole page; the count that `foreach` gives is always of the whole file. `PageFile` compares no checksum: check a download against the list beside it.
- **Texts that are not there.** A hidden text is `""` and `visibility.contentHidden` tells it. In rare cases the wiki could not give a text when the file was written: that is `""` too, and `textMissing` tells it from an empty page. A temporary account cannot be told from a named one in these files.
