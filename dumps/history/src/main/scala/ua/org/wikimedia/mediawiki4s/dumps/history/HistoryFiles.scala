package ua.org.wikimedia.mediawiki4s.dumps.history

import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.locks.ReentrantLock

import scala.util.matching.Regex

import sttp.client4.*
import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, DumpError, Http}

/** Wikimedia's edit history files at `root` (https://dumps.wikimedia.org/other/mediawiki_history/,
  * described at https://dumps.wikimedia.org/other/mediawiki_history/readme.html): every edit of a
  * wiki without its text. The whole set is made anew each month and the site keeps the newest
  * versions only. Which files a wiki has is read from the site's listing. A file is downloaded once
  * into `store`; one can be over a gigabyte, and [[PartFile.size]] tells before.
  *
  * One `HistoryFiles` asks the site one thing at a time, also when several threads use it: a call
  * waits for the one before it, a download included. A refusal is [[DumpError.Http]]; a connection
  * that never opens stays sttp's `SttpClientException`, after the attempts of `http`.
  */
final class HistoryFiles(http: Http, root: Uri, store: HistoryStore):
  import HistoryFiles.*

  private val site = ReentrantLock()

  /** The files at [[HistoryFiles.Root]]. */
  def this(http: Http, store: HistoryStore) = this(http, HistoryFiles.Root, store)

  /** The versions the site has, the newest first; [[DumpError.NoFile]] when `root` has no listing.
    * A listing in a form the library does not know gives none.
    */
  def versions: Vector[HistoryVersion] =
    val address = root.addPath("")
    val listed = listing(address).getOrElse(throw DumpError.NoFile(address.toString))
    HistoryVersion.newestFirst(
      VersionLink
        .findAllMatchIn(listed)
        .flatMap(link => HistoryVersion.parse(link.group(1)))
        .toVector
    )

  /** The files of `wiki` (`{language}.{project}`) in `version`, in the order of time: one for all
    * years, one a year or one a month, as the site splits it. None for a wiki, or a version, that
    * the site does not have, and for a listing in a form the library does not know.
    */
  def parts(version: HistoryVersion, wiki: String): Vector[PartFile] =
    val database = DatabaseDumps.database(wiki)
    val listed = listing(root.addPath(version.text, database, "")).getOrElse("")
    val files =
      for
        case Regex.Groups(link, size) <- FileLink.findAllMatchIn(listed)
        name <- PartName.parse(link)
      yield PartFile(name, Option(size).flatMap(_.toLongOption))
    PartFile.of(files.toVector, version, database)

  /** The file of `part`, downloaded unless the store has it, and then the site is asked nothing. A
    * kept file of another size than `part.size` is downloaded again and replaced; without that size
    * it is taken as it is.
    *
    * It fails with [[DumpError.NoFile]] when the site does not have the file, [[DumpError.Http]]
    * when it refuses, [[DumpError.Damaged]] when the body breaks off or neither the listing nor the
    * answer gives a length to check it by, and [[DumpError.Mismatch]] when its length is not the
    * listed or the announced one. A connection that never opens is sttp's `SttpClientException`, a
    * failure to write to the folder an `IOException`. An interrupt of the thread gives an
    * `InterruptedException`, or, once the body has started to arrive, the `IOException` of that
    * read. The store then keeps nothing of the download, and a file it had stays.
    */
  def file(part: PartFile): HistoryPart = file(part, _ => ())

  /** The same, telling `seen` how many bytes of a download have come so far, at each piece of it;
    * nothing when the store has the file. A failure of `seen` ends the download.
    */
  def file(part: PartFile, seen: Long => Unit): HistoryPart =
    store
      .whole(part)
      .getOrElse(alone {
        // Another thread may have downloaded it while this one waited.
        store.whole(part).getOrElse(store.download(http, addressOf(part.name), part, seen))
      })

  private def addressOf(name: PartName): Uri =
    root.addPath(name.version.text, name.database, name.fileName)

  private def listing(address: Uri): Option[String] =
    alone(DatabaseDumps.listing(http, address)).map(String(_, UTF_8))

  private def alone[A](ask: => A): A =
    site.lockInterruptibly()
    try ask
    finally site.unlock()

object HistoryFiles:

  /** Where Wikimedia's edit history files are. */
  val Root: Uri = uri"https://dumps.wikimedia.org/other/mediawiki_history"

  /** A version's folder in the root's listing. */
  private val VersionLink = """href="([^"/]+)/"""".r

  /** A link of a wiki's listing to a file beside it, with the size when the line ends with one. */
  private val FileLink = """(?m)href="([^"/]+)"(?:.*[ \t]([0-9]+)[ \t]*$)?""".r
