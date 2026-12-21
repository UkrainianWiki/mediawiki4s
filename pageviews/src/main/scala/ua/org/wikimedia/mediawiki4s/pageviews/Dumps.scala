package ua.org.wikimedia.mediawiki4s.pageviews

import sttp.client4.*
import sttp.model.{HeaderNames, StatusCode, Uri}

/** The `pageview_complete` dumps of dumps.wikimedia.org: one wiki's part of a file, counted, and
  * kept in `store`. The site allows three connections per address, so one file is read at a time.
  */
final class Dumps(http: Http, store: SliceStore, root: Uri):

  /** The counts of `wiki` (`uk.wikipedia`) in `file`, from the store when it has this version. */
  def counts(wiki: String, file: DumpFile): SliceCounts =
    val source = open(file)
    store.load(wiki, file.name, source.version).getOrElse {
      val collector = SliceCounts.Collector()
      WikiSlice(source, wiki, Dumps.Connections)
        .foreach(line => collector.add(SliceCounts.Row.parse(line)))
      val counts = collector.result(wiki, file.name, source.version)
      if counts.pages.isEmpty && counts.unattributed == 0 then
        throw PageviewsError.NoWiki(wiki, file.path)
      store.save(counts)
      counts
    }

  /** The file as it is now, by a HEAD request; [[PageviewsError.NoFile]] when there is none. */
  def open(file: DumpFile): RangeSource =
    val uri = uri"$root/${file.path.split('/').toSeq}"
    val head = http.head(uri)
    if head.code == StatusCode.NotFound then throw PageviewsError.NoFile(file.path)
    else if !head.code.isSuccess then throw PageviewsError.Http(head.code.code, uri.toString)
    else
      val facts =
        for
          version <- head.header(HeaderNames.Etag)
          size <- head.header(HeaderNames.ContentLength).flatMap(_.toLongOption)
        yield Dumps.Remote(http, uri, file.path, version, size)
      facts.getOrElse(throw PageviewsError.Damaged(s"${file.path} has no size or ETag"))

object Dumps:
  /** The site's limit of connections per address. */
  private val Connections = 3

  /** Where the dumps are published. */
  val Root: Uri = uri"https://dumps.wikimedia.org/other/pageview_complete"

  private final class Remote(
      http: Http,
      uri: Uri,
      val path: String,
      val version: String,
      val size: Long
  ) extends RangeSource:

    def read(from: Long, length: Int): Array[Byte] =
      val last = math.min(from + length, size) - 1
      val answer = http.get(uri, Map(HeaderNames.Range -> s"bytes=$from-$last"), length)
      if answer.code != StatusCode.PartialContent then
        throw PageviewsError.Http(answer.code.code, uri.toString)
      else if !answer.header(HeaderNames.Etag).contains(version) then
        throw PageviewsError.Replaced(path)
      else if answer.body.length != last - from + 1 then
        throw PageviewsError.Damaged(s"a range of $path came back short")
      else answer.body
