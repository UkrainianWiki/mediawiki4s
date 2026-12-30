# mediawiki4s-dumps-history

[How to depend on it](../../README.md#install).

## Edit history files

`mediawiki4s-dumps-history` (package `dumps.history`) reads Wikimedia's [edit history files](https://dumps.wikimedia.org/other/mediawiki_history/readme.html): every edit of a wiki with its time, page, user, summary, size and tags, without the text ([the fields](https://wikitech.wikimedia.org/wiki/Data_Platform/Data_Lake/Edits/MediaWiki_history_dumps)). `HistoryFiles` lists the versions and a wiki's files and downloads one, and `HistoryPart.revisions` gives the edits of a span in the order of time. This counts the edits of one month by namespace:

```scala
import java.time.ZoneOffset
import scala.collection.mutable
import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.dumps.{DumpSource, Http}
import ua.org.wikimedia.mediawiki4s.dumps.history.HistoryFiles
import ua.org.wikimedia.mediawiki4s.title.Namespace

val files = HistoryFiles(Http(DefaultSyncBackend()), DumpSource.site(sys.env))
files.versions.headOption.foreach { version =>
  // the last month the newest version covers
  val from = version.month.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant
  val edits = mutable.Map.empty[Option[Namespace], Int].withDefaultValue(0)
  // the files that may hold its edits: here one, the wiki's only file
  val parts =
    files.parts(version, "uk.wikiquote").filter(_.name.span.overlaps(from, version.until))
  parts.foreach { part =>
    println(s"${part.name.fileName}, size in bytes: ${part.size.fold("unknown")(_.toString)}")
    // the file is downloaded the first time only
    val read = files.file(part).revisions(from, version.until)(row => edits(row.namespace) += 1)
    println(s"${read.revisions} edits, and ${read.deleted} deleted ones not given")
  }
  edits.foreach {
    case (Some(namespace), count) => println(s"namespace ${namespace.value}: $count")
    case (None, count)            => println(s"pages the file gives no namespace for: $count")
  }
}
```

- **Versions.** The whole set, all years since 2001, is [made anew each month](https://dumps.wikimedia.org/other/mediawiki_history/readme.html) and named by the last month it covers; the site keeps [the newest two](https://dumps.wikimedia.org/other/mediawiki_history/readme.html). Names, titles and what is deleted or hidden are those of the version's time, not of the edit's. A version covers up to the end of its month (`HistoryVersion.until`). Its files also hold some edits of the first day after, not all of them, so read only up to `until`.
- **Files.** The site splits the largest wikis by month, others by year, and gives the rest [one file for all years](https://dumps.wikimedia.org/other/mediawiki_history/readme.html); `parts` reads the split from the site's listing, and `PartSpan.overlaps` tells which of them may hold the edits of a time. A file can be large: in the version 2026-11 the year 2025 of Ukrainian Wikipedia had 240 MB, and the one month 2026-11 of Wikimedia Commons 1.3 GB. `PartFile.size` tells it before the download.
- **The folder.** A file is downloaded once into the folder of downloads (`$XDG_CACHE_HOME/mediawiki4s/dumps`, else `~/.cache/mediawiki4s/dumps`), to its place in [the site's layout](../README.md#the-site-or-a-folder), and stays there until you delete it. Keep it if you need the same figures later, since the site drops old versions. `HistoryFiles.kept`, a `HistoryStore`, lists and opens the files of the folder without the site, also ones you put there by hand. A download is checked by its length, and `HistoryFiles.file` downloads a kept file again when its size is not the one the site lists. From a `DumpSource.folder` the files are read where they lie; nothing there tells that a new version is still being copied. Opened from the folder alone, a file is not checked for its size, one put there by hand included: a damaged one fails each time it is read until somebody deletes it, and one cut exactly between two of its bzip2 streams is not noticed. The files hold account names.
- **Rows.** `namespace` and `title` are `None` together for a few edits whose page the files give by its id only. `hidden` names the hidden parts of an edit (text, summary, user), so a hidden `user` or `summary`, which is `None`, is told from one the files do not give. `revisions` counts the deleted edits (`HistoryRead.deleted`) and does not give them; `HistoryPart.edits` gives them too, as `DeletedRow`s in the same order of time, which have no summary and, for many edits of 2004 to 2007, no page id; `titleIsOfEditTime` tells when a title and its namespace are not the version's. A file cut short, or a row of another layout, stops the read with `DumpError.Damaged`.
