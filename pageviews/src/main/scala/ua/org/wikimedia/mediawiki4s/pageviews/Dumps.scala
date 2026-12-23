package ua.org.wikimedia.mediawiki4s.pageviews

import java.util.concurrent.Semaphore

import ox.flow.Flow
import sttp.client4.*
import sttp.model.{HeaderNames, StatusCode, Uri}
import ua.org.wikimedia.mediawiki4s.dumps.Http

/** The `pageview_complete` dumps at `root`: one wiki's part of a file, counted, and kept in
  * `store`. Every read of this value shares `connections`, however many files are read at once; at
  * [[Dumps.Root]] they are at most [[Dumps.SiteConnections]].
  */
final class Dumps(http: Http, store: SliceStore, root: Uri, connections: Int):
  import Dumps.*

  require(connections >= 1, "at least one connection")
  require(
    root != Root || connections <= SiteConnections,
    s"dumps.wikimedia.org allows ${SiteConnections.toString} connections per address"
  )

  /** The dumps at [[Dumps.Root]], through as many connections as the site allows. */
  def this(http: Http, store: SliceStore) = this(http, store, Dumps.Root, Dumps.SiteConnections)

  /** The dumps at [[Dumps.Root]] through `connections`, at most [[Dumps.SiteConnections]]. */
  def this(http: Http, store: SliceStore, connections: Int) =
    this(http, store, Dumps.Root, connections)

  private val free = Semaphore(connections)

  /** The counts of `wiki` (as the dumps name it: a language code and a project) in `file`, from the
    * store when it has this version, else counted from the wiki's lines (see [[lines]]).
    */
  def counts(wiki: String, file: DumpFile): SliceCounts =
    val source = open(file)
    store.load(wiki, file, source.version).getOrElse {
      val counts = fromKept(source, wiki, file).getOrElse(downloaded(source, wiki, file))
      if counts.pages.isEmpty && counts.unattributed == 0 then
        throw PageviewsError.NoWiki(wiki, file.path)
      store.save(counts)
      counts
    }

  /** The counts of `wiki` in each of `files`, given to `use` in their order on the calling thread.
    * Up to [[FilesAtOnce]] files are read at once, so that one file's search for the wiki and
    * another's counting overlap.
    */
  def counts(wiki: String, files: Seq[DumpFile])(use: SliceCounts => Unit): Unit =
    Parallel.unwrapped(
      Flow.fromIterable(files).mapPar(FilesAtOnce)(counts(wiki, _)).runForeach(use)
    )

  /** Gives `use` the lines of `wiki` in `file` as the dump has them, in its order: from the store
    * when it keeps this version of them, else from the network, keeping them. Kept lines found
    * damaged fail with [[PageviewsError.Damaged]] and are removed, so that a second call downloads.
    */
  def lines(wiki: String, file: DumpFile)(use: String => Unit): Unit =
    val source = open(file)
    if !store.readLines(wiki, file, source.version)(use) then
      store.writeLines(wiki, file, source.version) { keep =>
        WikiSlice(source, wiki, connections).foreachPart(lines =>
          Kept(lines, SliceStore.pack(lines))
        ) { kept =>
          keep(kept.packed)
          kept.lines.foreach(use)
        }
      }

  /** Counted from the kept lines; `None` when none are kept or they are damaged. */
  private def fromKept(source: RangeSource, wiki: String, file: DumpFile): Option[SliceCounts] =
    val collector = SliceCounts.Collector()
    try
      Option.when(store.readLines(wiki, file, source.version) { line =>
        collector.add(SliceCounts.Row.parse(line))
      })(collector.result(wiki, file, source.version))
    catch case _: PageviewsError.Damaged => None

  /** Read from the network: the blocks' lines are parsed and packed for the store in parallel. */
  private def downloaded(source: RangeSource, wiki: String, file: DumpFile): SliceCounts =
    val collector = SliceCounts.Collector()
    store.writeLines(wiki, file, source.version) { keep =>
      WikiSlice(source, wiki, connections).foreachPart(lines =>
        Part(lines.map(SliceCounts.Row.parse), SliceStore.pack(lines))
      ) { part =>
        keep(part.packed)
        part.rows.foreach(collector.add)
      }
    }
    collector.result(wiki, file, source.version)

  /** A request through one of the connections, waiting for one to be free. */
  private def connected[A](request: => A): A =
    free.acquire()
    try request
    finally free.release()

  /** The file as it is now, by a HEAD request; [[PageviewsError.NoFile]] when there is none. */
  private[pageviews] def open(file: DumpFile): RangeSource =
    val uri = uri"$root/${file.path.split('/').toSeq}"
    val head = connected(http.head(uri))
    if head.code == StatusCode.NotFound then throw PageviewsError.NoFile(file.path)
    else if !head.code.isSuccess then throw PageviewsError.Http(head.code.code, uri.toString)
    else
      val facts =
        for
          version <- head.header(HeaderNames.Etag)
          size <- head.header(HeaderNames.ContentLength).flatMap(_.toLongOption)
        yield Remote(
          (at, headers, limit) => connected(http.get(at, headers, limit)),
          uri,
          file.path,
          version,
          size
        )
      facts.getOrElse(throw PageviewsError.Damaged(s"${file.path} has no size or ETag"))

object Dumps:
  /** dumps.wikimedia.org's cap of connections per address, which it may enforce by blocking
    * (https://dumps.wikimedia.org/).
    */
  val SiteConnections: Int = 3

  /** Files read at once: one searches for the wiki while others are read and counted. */
  val FilesAtOnce: Int = 3

  private final case class Kept(lines: Vector[String], packed: SliceStore.Packed)

  private final case class Part(rows: Vector[SliceCounts.Row], packed: SliceStore.Packed)

  /** Where the dumps are published. */
  val Root: Uri = uri"https://dumps.wikimedia.org/other/pageview_complete"

  private final class Remote(
      get: (Uri, Map[String, String], Int) => Response[Array[Byte]],
      uri: Uri,
      val path: String,
      val version: String,
      val size: Long
  ) extends RangeSource:

    def read(from: Long, length: Int): Array[Byte] =
      val last = math.min(from + length, size) - 1
      val answer = get(uri, Map(HeaderNames.Range -> s"bytes=$from-$last"), length)
      if answer.code != StatusCode.PartialContent then
        throw PageviewsError.Http(answer.code.code, uri.toString)
      else if !answer.header(HeaderNames.Etag).contains(version) then
        throw PageviewsError.Replaced(path)
      else if answer.body.length != last - from + 1 then
        throw PageviewsError.Damaged(s"a range of $path came back short")
      else answer.body
