package ua.org.wikimedia.mediawiki4s.pageviews

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.{ClosedByInterruptException, FileChannel}
import java.nio.file.attribute.{BasicFileAttributes, FileTime}
import java.nio.file.{FileSystemException, Files, NoSuchFileException, Path}

import scala.annotation.tailrec
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.dumps.{FolderFiles, SiteLayout}

/** The page view file of `path` ([[DumpFile.path]]) under `root`, the root of a folder of dumps,
  * read where it lies.
  *
  * It is the file that was there when this was made: each read opens it anew and, before it gives
  * the bytes, looks whether that file is still in its place and unchanged, so the bytes of two
  * files are never mixed. Another file there is [[PageviewsError.Replaced]]. None there, taken away
  * or never put, is [[PageviewsError.NoFile]] with the full path of what is missing: a second run
  * would find no more. What may not be read fails as the `IOException` that names it.
  */
private[pageviews] final class LocalFile(root: Path, val path: String) extends RangeSource:
  import LocalFile.*

  private val file = SiteLayout.in(root, Dumps.placeOf(path))
  private val opened = now()

  def version: String = opened.text

  def size: Long = opened.size

  def read(from: Long, length: Int): Array[Byte] =
    val expected = math.max(math.min(from + length, size) - from, 0).toInt
    // Looked at also after a read that failed: a file replaced or taken away is then the reason.
    val bytes =
      try bytesOf(file, from, expected)
      finally if now() != opened then throw PageviewsError.Replaced(path)
    if bytes.length != expected then
      throw PageviewsError.Damaged(s"a range of $path came back short")
    bytes

  /** What is in the file's place now. */
  private def now(): State =
    try
      FolderFiles
        .attributes(file)
        .filter(_.isRegularFile)
        .map(State(_, inodeOf(file)))
        .getOrElse(throw missing)
    catch case _: NoSuchFileException => throw missing

  private def missing: PageviewsError =
    val first = FolderFiles.missing(root, SiteLayout.Pageviews).getOrElse(file)
    PageviewsError.NoFile(first.toString)

private[pageviews] object LocalFile:

  /** At most `length` bytes of `file` from `from` on, fewer at its end. */
  def bytesOf(file: Path, from: Long, length: Int): Array[Byte] =
    val buffer = ByteBuffer.allocate(length)
    Using.resource(FileChannel.open(file)) { channel =>
      @tailrec
      def fill(): Unit =
        if buffer.hasRemaining && channel.read(buffer, from + buffer.position()) >= 0 then fill()
      naming(file)(fill())
    }
    buffer.array.take(buffer.position())

  /** `read`, whose failure names `file`: that of a read from an open channel does not. An interrupt
    * stays what it is.
    */
  private def naming(file: Path)(read: => Unit): Unit =
    try read
    catch
      case e: ClosedByInterruptException => throw e
      case e: IOException                =>
        val named = FileSystemException(file.toString, Option.empty[String].orNull, e.getMessage)
        named.initCause(e): Unit
        throw named

  /** What tells a file from another in its place. The size and the time alone would not: a file
    * made again can have both, when its time is set to that of the site's.
    *
    * @param modified
    *   the time of the last change, as finely as the file system keeps it
    * @param inode
    *   the file's number, where the file system has one. The number of the device, which Java's
    *   `fileKey` has beside it, is left out: for a network folder it differs between computers and
    *   after each mount, and every one of them would count the same file anew.
    */
  private final case class State(size: Long, modified: FileTime, inode: Option[String]):

    /** Kept with the counts, so another text would have every file counted anew. */
    def text: String =
      s"size=$size modified=$modified" + inode.fold("")(number => s" inode=$number")

  private object State:
    def apply(attributes: BasicFileAttributes, inode: Option[String]): State =
      State(attributes.size, attributes.lastModifiedTime, inode)

  /** The attributes of Unix, those that Java has no type for. */
  private val UnixView = "unix"

  private def inodeOf(file: Path): Option[String] =
    Option.when(file.getFileSystem.supportedFileAttributeViews.contains(UnixView))(
      Files.getAttribute(file, s"$UnixView:ino").toString
    )
