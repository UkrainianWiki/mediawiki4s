package ua.org.wikimedia.mediawiki4s.pageviews

import java.util.Locale
import java.util.concurrent.Semaphore

import ox.flow.Flow
import sttp.model.{HeaderNames, StatusCode, Uri}
import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, DumpSource, Http, SiteLayout}

/** The `pageview_complete` dumps of `source`: one wiki's part of a file, counted, and kept in
  * `store`. A file is read by ranges, only where the wiki's rows are, at most `connections` ranges
  * at once by this value, however many files are read.
  *
  * Of a `DumpSource.Site` each read is a request through `http`, and Wikimedia's own site takes at
  * most [[Dumps.SiteConnections]] at once. What is kept goes to `store`; the folder that the source
  * keeps files in is not used.
  *
  * Of a `DumpSource.Folder` nothing is asked of the network (`http` is not used), nothing is
  * written but in `store`, and any number of ranges may be read at once. The site gives no checksum
  * of these files, so `verify` changes nothing. A file that is not there is
  * [[PageviewsError.NoFile]] with its full path, also when it is taken away while it is read, and
  * so is a folder that is itself not there; what may not be read fails as the `IOException` that
  * names it. A file changed or replaced while it is read is [[PageviewsError.Replaced]]. It is told
  * by its size, the time of its change and, where the file system has one, its inode number, so a
  * change that keeps them all is not seen.
  *
  * The store keeps one version of each file, and the same file at the site and in a folder has two:
  * programs that read both keep a store for each, or each reads the file anew after the other.
  */
final class Dumps(http: Http, store: SliceStore, source: DumpSource, connections: Int):
  import Dumps.*

  require(connections >= 1, "at least one connection")
  require(
    connections <= SiteConnections || !isWikimedia(source),
    s"dumps.wikimedia.org allows ${SiteConnections.toString} connections per address"
  )

  /** The dumps of `source`, [[Dumps.SiteConnections]] ranges at once. */
  def this(http: Http, store: SliceStore, source: DumpSource) =
    this(http, store, source, Dumps.SiteConnections)

  /** The dumps at Wikimedia's site, through as many connections as it allows. */
  def this(http: Http, store: SliceStore) =
    this(http, store, DumpSource.Site(DatabaseDumps.Root, None))

  private val free = Semaphore(connections)

  /** The counts of `wiki` (as the dumps name it: a language code and a project) in `file`, from the
    * store when it has this version, else counted from the wiki's lines (see [[lines]]).
    */
  def counts(wiki: String, file: DumpFile): SliceCounts =
    val opened = open(file)
    store.load(wiki, file, opened.version).getOrElse {
      val counts = fromKept(opened, wiki, file).getOrElse(counted(opened, wiki, file))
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
    * when it keeps this version of them, else from the source, keeping them. Kept lines found
    * damaged fail with [[PageviewsError.Damaged]] and are removed, so that a second call reads the
    * source.
    */
  def lines(wiki: String, file: DumpFile)(use: String => Unit): Unit =
    val opened = open(file)
    if !store.readLines(wiki, file, opened.version)(use) then
      store.writeLines(wiki, file, opened.version) { keep =>
        WikiSlice(opened, wiki, connections).foreachPart(lines =>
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

  /** Read from the source: the blocks' lines are parsed and packed for the store in parallel. */
  private def counted(source: RangeSource, wiki: String, file: DumpFile): SliceCounts =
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

  /** A read through one of the connections, waiting for one to be free. */
  private def connected[A](read: => A): A =
    free.acquire()
    try read
    finally free.release()

  /** The file as it is now; [[PageviewsError.NoFile]] when there is none. */
  private[pageviews] def open(file: DumpFile): RangeSource = source match
    case DumpSource.Site(root, _)   => remote(root, file)
    case DumpSource.Folder(root, _) => InTurn(LocalFile(root, file.path))

  /** The file at the site, by a HEAD request. */
  private def remote(root: Uri, file: DumpFile): RangeSource =
    val uri = SiteLayout.at(root, placeOf(file.path))
    val head = connected(http.head(uri))
    if head.code == StatusCode.NotFound then throw PageviewsError.NoFile(file.path)
    else if !head.code.isSuccess then throw PageviewsError.Http(head.code.code, uri.toString)
    else
      val facts =
        for
          version <- head.header(HeaderNames.Etag)
          size <- head.header(HeaderNames.ContentLength).flatMap(_.toLongOption)
        yield InTurn(Remote(http, uri, file.path, version, size))
      facts.getOrElse(throw PageviewsError.Damaged(s"${file.path} has no size or ETag"))

  /** `file`, each of its reads through one of the connections. */
  private final class InTurn(file: RangeSource) extends RangeSource:
    def path: String = file.path
    def version: String = file.version
    def size: Long = file.size
    def read(from: Long, length: Int): Array[Byte] = connected(file.read(from, length))

object Dumps:
  /** dumps.wikimedia.org's cap of connections per address, which it may enforce by blocking
    * (https://dumps.wikimedia.org/).
    */
  val SiteConnections: Int = 3

  /** Files read at once: one searches for the wiki while others are read and counted. */
  val FilesAtOnce: Int = 3

  private final case class Kept(lines: Vector[String], packed: SliceStore.Packed)

  private final case class Part(rows: Vector[SliceCounts.Row], packed: SliceStore.Packed)

  /** Whether `source` is at Wikimedia's host, however its address is written. */
  private def isWikimedia(source: DumpSource): Boolean = source match
    case DumpSource.Site(root, _) => hostOf(root) == hostOf(DatabaseDumps.Root)
    case DumpSource.Folder(_, _)  => false

  /** The host of `address` in lower case, without the dot that may end it. */
  private def hostOf(address: Uri): Option[String] =
    address.host.map(_.toLowerCase(Locale.ROOT).stripSuffix("."))

  /** Where the file of `path` ([[DumpFile.path]]) lies under the root of the dumps. */
  private[pageviews] def placeOf(path: String): Vector[String] =
    SiteLayout.Pageviews ++ path.split('/')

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
