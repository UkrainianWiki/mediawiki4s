# Wikimedia's dumps

The artifact `mediawiki4s-dumps` reads the tables of the database dumps, `mediawiki4s-dumps-categories` builds the category graph from them. Each other kind of dump has its own: [the edit history files](history/README.md), [the texts of pages](pages/README.md), [Wikidata's items](wikidata/README.md) and [page views](pageviews/README.md). [How to depend on it](../README.md#install).

## Database dumps

`mediawiki4s-dumps` reads the SQL tables of the wikis' [database dumps](https://dumps.wikimedia.org/backup-index.html), which are made [once a month](https://meta.wikimedia.org/wiki/Data_dumps). Each table Wikimedia publishes has an object in `dumps.tables` with a typed value for each of its columns. You select the columns you want: only those are decoded, and reading another does not compile. Columns are found by their names in the dump, never by position. It is blocking code, as the page views' is.

```scala
import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, DumpSource, Http}
import ua.org.wikimedia.mediawiki4s.dumps.tables.PageTable
import ua.org.wikimedia.mediawiki4s.title.Namespace

val dumps = DatabaseDumps(Http(DefaultSyncBackend()), DumpSource.site(sys.env))
val fields = PageTable.namespace ++ PageTable.title ++ PageTable.length
dumps.latest("uk.wikipedia", Set(PageTable)).foreach { run =>
  // every row in the file's order, on this thread
  val large = Vector.newBuilder[fields.Row]
  val pages = run.foreach(PageTable)(fields) { page =>
    if page.namespace == Namespace.Main && page.length > 300_000 then large += page
  }
  println(s"$pages pages on ${run.date}, the largest articles:")
  large.result().sortBy(-_.length).foreach(page => println(s"${page.title}: ${page.length}"))

  // a sum over all rows, on several threads
  val bytes = run.fold(PageTable)(PageTable.length)(0L)((sum, page) => sum + page.length, _ + _)
  println(s"$bytes bytes of text")
}
```

The example downloads one file of about 180 MB, ukwiki's `page` table (182,967,299 bytes in the [run of 1 December 2026](https://dumps.wikimedia.org/ukwiki/20261201/)), which stays in the folder of downloads until you delete it or the site makes it again.

`DumpSource.site` keeps every downloaded file in `$XDG_CACHE_HOME/mediawiki4s/dumps` (else `~/.cache/mediawiki4s/dumps`), checked against the size and SHA-1 its run gives, so the second read above downloads nothing. With `DumpSource.site(sys.env).streaming` nothing is kept and a table is read as it streams. `fold` cuts the table into blocks, folds them on two threads (or as many as you say) and joins the results in the file's order, so the function that adds a row must not touch shared state.

`CategoryGraph`, of `mediawiki4s-dumps-categories` (package `dumps.categories`), reads from a run its categories with their subcategories, articles and Wikidata items, and keeps them in a file. `ArticleRatings`, beside it, has the quality and importance that each project of the wiki gives an article, on a wiki that keeps them in categories of talk pages, as the Ukrainian Wikipedia does; `RatingNames` says how that wiki names them. All projects' ratings are kept apart: which of them counts is yours to decide.

`run.raw("page")` gives every row by the names of its columns, also of a table the library has no object for; `TableFile` reads a file or a stream of your own in the same ways; and `PageIndex` holds a run's `page` and `redirect` tables in memory and follows a title through its redirects, offline.

## The site or a folder

The tables, the [edit history files](history/README.md#edit-history-files), the [page texts](pages/README.md#page-texts) and the [page views](pageviews/README.md#page-views) are read from a `DumpSource`: the dumps' site or a folder with its files. Choose it once for a run, and say which it is:

```scala
import java.time.LocalDate
import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, DumpSource, Http}
import ua.org.wikimedia.mediawiki4s.dumps.history.HistoryFiles
import ua.org.wikimedia.mediawiki4s.pageviews.*

val source = DumpSource.fromEnv()
println(s"reading ${source.line}")
val http = Http(DefaultSyncBackend())
val tables = DatabaseDumps(http, source)
val edits = HistoryFiles(http, source)
val views = Dumps(http, SliceStore(SliceStore.defaultFolder(sys.env)), source)
println(tables.runs("uk.wikipedia").take(3))
println(edits.versions)
val day = DumpFile(DumpSpan.Day(LocalDate.of(2026, 12, 1)), Agent.User)
println(views.counts("uk.wikipedia", day).pages.top(3))
```

- **Which one.** `DumpSource.fromEnv()` takes the folder that `MEDIAWIKI4S_DUMPS` names, else `/public/dumps/public`, where [Toolforge](https://wikitech.wikimedia.org/wiki/Help:Shared_storage) has the dumps, when that is there, else the site. `MEDIAWIKI4S_DUMPS=site` takes the site also where a folder is mounted. A variable that names no folder is an error. `DumpSource.site(sys.env)` and `DumpSource.folder(path)` choose one outright.
- **The layout** is the site's own, in a mounted folder, in the folder of downloads and in one you fill by hand, so a wiki's folder can be copied from one to another as it is:

  ```text
  ukwiki/20261201/dumpstatus.json
  ukwiki/20261201/ukwiki-20261201-page.sql.gz
  other/mediawiki_history/2026-11/ukwiki/2026-11.ukwiki.2025.tsv.bz2
  other/mediawiki_content_current/ukwiki/2026-12-01/xml/bzip2/SHA256SUMS
  other/pageview_complete/…
  ```

- **A folder** is only read, and nothing is asked of the network. A folder that is not there, or a file that it is asked for and lacks, is an error that names it (`NoFile`). A wiki or a version of which it has nothing is an empty list, or no run, as at the site (for the page texts a `NoFile` that names the wiki). Nothing is ever downloaded instead. The size of a table's file is compared with the run's `dumpstatus.json`. `DumpSource.Folder(path, verify = true)` compares its SHA-1 too, and the SHA-256 of a file of page texts, which reads the whole file once more. The site gives no checksums of the history and the page view files, so there `verify` changes nothing.
- **By hand.** Copy `dumpstatus.json` along with the tables: without it nothing of them is checked, and a program that reads the same run from the site first hashes them all.
- **Downloads.** Tables, history files and page texts stay in the folder until you delete them. When the site has made a table or a file of page texts again, the old file is removed as soon as the run is read from the site, and the new one is downloaded when you read it. Two programs of one account may use the folder at once; another account, or a mirror of the site, needs a folder of its own. `Dumps` keeps its parts of the page view files in its `SliceStore`, not there.
- **Files of earlier builds**, with a SHA-1 in their names or in `mediawiki4s/history`, are not read any more and never deleted. Move a history file `{version}.{db}.{…}.tsv.bz2` to `other/mediawiki_history/{version}/{db}/` in the folder of downloads. Tables are downloaded again; delete the old ones.
