package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.io.{IOException, InputStream}
import java.lang.Byte as JByte
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, NoSuchFileException, Path}
import java.security.MessageDigest
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

import scala.util.Try

import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.dumps.*

/** The content files of a source, as [[PageDumps]] asks for them: of the site ([[SiteContent]]) or
  * of a folder ([[FolderContent]]).
  */
private[pages] trait ContentParts:

  /** The days that `database` has a folder for, the newest first; `None` when it has none itself.
    */
  def runs(database: String): Option[Vector[LocalDate]]

  /** The files of the run in `folder`, in the order of page ids; `None` when it has no
    * `SHA256SUMS`, so that it is not finished, or not there.
    */
  def files(folder: ContentFolder): Option[Vector[ContentFile]]

  /** The `file` of the run in `folder`, which is looked for when it is read. */
  def source(folder: ContentFolder, file: ContentFile): PagesSource

  /** How a failure names what is at `parts`. */
  def place(parts: Vector[String]): String

private[pages] object ContentParts:

  def of(http: Http, source: DumpSource): ContentParts = source match
    case DumpSource.Site(root, keptIn)   => SiteContent(http, root, keptIn.map(ContentStore(_)))
    case DumpSource.Folder(root, verify) => FolderContent(root, verify)

  /** The days that `names`, those of folders, are, the newest first. */
  private[pages] def days(names: Vector[String]): Vector[LocalDate] =
    names
      .filter(Day.matches)
      .flatMap(name => Try(LocalDate.parse(name)).toOption)
      .distinct
      .sorted(using Ordering[LocalDate].reverse)

  private val Day = "[0-9]{4}-[0-9]{2}-[0-9]{2}".r

/** The files of the site at `root`, asked one request at a time, and kept in `store` when there is
  * one.
  */
private[pages] final class SiteContent(http: Http, root: Uri, store: Option[ContentStore])
    extends ContentParts:

  private val site = ReentrantLock()

  /** The threads of the read of a file that streams, which has the site until the file is read. */
  private val streaming = AtomicReference[Option[PageThreads]](None)

  def runs(database: String): Option[Vector[LocalDate]] =
    listing(SiteLayout.Content :+ database).map(text =>
      ContentParts.days(SiteListing.folders(text))
    )

  def files(folder: ContentFolder): Option[Vector[ContentFile]] =
    val address = SiteLayout.at(root, folder.sums)
    alone(DatabaseDumps.listing(http, address)).map { sums =>
      val sizes = listing(folder.parts).fold(Map.empty[String, Long]) { text =>
        SiteListing.files(text).flatMap(file => file.size.map(file.name -> _)).toMap
      }
      val files = folder.files(sums, address.toString) { name =>
        sizes.getOrElse(name, throw DumpError.Damaged(s"$name: the site's listing gives no size"))
      }
      store.foreach(_.keepSums(folder, sums, files))
      files
    }

  def source(folder: ContentFolder, file: ContentFile): PagesSource =
    val address = SiteLayout.at(root, folder.parts :+ file.name)
    store.fold(Streamed(file, address)) { kept =>
      OpenedFile(file.name, () => kept.open(folder, file)(download(kept, folder, file, address)))
    }

  def place(parts: Vector[String]): String = SiteLayout.at(root, parts).toString

  /** Looks for the file again in its turn: another thread may have downloaded it while this one
    * waited.
    */
  private def download(
      kept: ContentStore,
      folder: ContentFolder,
      file: ContentFile,
      address: Uri
  ): Unit =
    alone {
      if kept.find(folder, file).isEmpty then kept.download(http, address, folder, file)
    }

  private def listing(parts: Vector[String]): Option[String] =
    alone(DatabaseDumps.listing(http, SiteLayout.at(root, parts).addPath("")))
      .map(String(_, UTF_8))

  /** What `ask` gives, once no other request is under way. A caller's function that asks while its
    * own read streams would wait for that read, which waits for it, so it is refused.
    */
  private def alone[A](ask: => A): A =
    if streaming.get.exists(_.waitForCurrentThread) then
      throw IllegalStateException(
        "asked within the read of a file that streams, while the site is asked one thing at a time: " +
          "ask before the read, also for the run's head, or keep the files in a folder"
      )
    site.lockInterruptibly()
    try Interruptible(ask)
    finally site.unlock()

  /** The file as it streams. Its checksum is compared once it was read whole: a failure from within
    * the stream would lose what was read just before it.
    */
  private final class Streamed(file: ContentFile, address: Uri) extends PagesSource:

    def name: String = file.name

    def read[A](workers: PageThreads)(use: InputStream => A): A = streamed(workers) { in =>
      val made = use(in)
      if in.sha256 != file.sha256 then throw DumpError.Mismatch(name)
      made
    }

    override def top[A](workers: PageThreads)(use: InputStream => A): A = streamed(workers)(use)

    /** What fails once the body has started is a value for the HTTP client, which would take it for
      * a failure of its own.
      */
    private def streamed[A](workers: PageThreads)(use: SummedBody => A): A =
      val made = alone {
        streaming.set(Some(workers))
        try
          val response = http.stream(address) { in =>
            try Right(use(SummedBody(in)))
            catch case e: Throwable => Left(e)
          }
          DatabaseDumps.streamed(response, address)
        finally streaming.set(None)
      }
      made.fold(throw _, identity)

/** The body of an answer, whose checksum is taken as it is read. One that breaks off ends there, so
  * that what came before is not lost: the text then lacks its end, which its reader tells with what
  * [[brokenOff]] says. An interrupt stays the failure it is.
  */
private final class SummedBody(in: InputStream) extends InputStream, BrokenOff:

  private val digest: MessageDigest = Sha256.digest()
  private val single = new Array[Byte](1)

  // scalafix:off DisableSyntax.var
  private var failure = Option.empty[IOException]
  // scalafix:on DisableSyntax.var

  def brokenOff: Option[String] = failure.map(_.getClass.getSimpleName)

  /** The checksum of what was read; asked once. */
  def sha256: String = Sha256.text(digest)

  def read(): Int = if read(single, 0, 1) < 0 then -1 else JByte.toUnsignedInt(single(0))

  override def read(bytes: Array[Byte], from: Int, length: Int): Int =
    val count =
      try in.read(bytes, from, length)
      catch
        case e: IOException if !Http.interrupted(e) =>
          failure = Some(e)
          -1
    if count > 0 then digest.update(bytes, from, count)
    count

  override def close(): Unit = in.close()

/** A file that was found to have the checksum `sha256`. */
private final case class Verified(file: CheckedFile, sha256: String)

/** The files under `root`, a folder of dumps, which is only read. */
private[pages] final class FolderContent(root: Path, verify: Boolean) extends ContentParts:

  /** The files found to have a checksum, as they were then, with that checksum. */
  private val verified = ConcurrentHashMap.newKeySet[Verified]()

  def runs(database: String): Option[Vector[LocalDate]] =
    val found = FolderFiles.listed(SiteLayout.in(root, SiteLayout.Content :+ database))
    if found.isEmpty then requireContent()
    found.map(entries =>
      ContentParts.days(entries.filter(FolderFiles.isFolder).map(_.getFileName.toString))
    )

  def files(folder: ContentFolder): Option[Vector[ContentFile]] =
    val sums = SiteLayout.in(root, folder.sums)
    if !FolderFiles.isFile(sums) then
      requireContent()
      None
    else
      Some(folder.files(Files.readAllBytes(sums), sums.toString) { name =>
        val path = SiteLayout.in(root, folder.parts :+ name)
        FolderFiles.sizeOf(path).getOrElse(throw DumpError.NoFile(path.toString))
      })

  def source(folder: ContentFolder, file: ContentFile): PagesSource =
    val path = SiteLayout.in(root, folder.parts :+ file.name)
    OpenedFile(file.name, () => open(path, file))

  def place(parts: Vector[String]): String = SiteLayout.in(root, parts).toString

  private def open(path: Path, file: ContentFile): InputStream =
    try
      CheckedFile.open(path.toString, () => ()) {
        val state = CheckedFile.stateOf(path).getOrElse(throw NoSuchFileException(path.toString))
        val checked = CheckedFile(path, state)
        if state.size != file.bytes || (verify && !isVerified(checked, file)) then
          throw DumpError.Mismatch(path.toString)
        checked
      }
    catch case _: NoSuchFileException => throw DumpError.NoFile(path.toString)

  private def isVerified(checked: CheckedFile, file: ContentFile): Boolean =
    val listed = Verified(checked, file.sha256)
    verified.contains(listed) || {
      val same = Sha256.of(checked.path) == file.sha256
      if same then verified.add(listed): Unit
      same
    }

  /** Fails as [[DumpError.NoFile]] of the root, or of the folder of the content files in it, when
    * that is no folder.
    */
  private def requireContent(): Unit =
    FolderFiles
      .missing(root, SiteLayout.Content)
      .foreach(missing => throw DumpError.NoFile(missing.toString))
