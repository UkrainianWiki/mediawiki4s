package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{IOException, InputStream, OutputStream}
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.{Files, Path}

import scala.annotation.tailrec
import scala.util.Using

import sttp.model.{HeaderNames, Uri}

/** Files that get their names only once they are whole: each is written as a temporary file of its
  * own (`.mediawiki4s-*.part`) in the folder it is for, and then renamed.
  */
private[dumps] object PartialFile:

  private val Prefix = ".mediawiki4s-"
  private val Suffix = ".part"

  /** The bytes read from the network at a time. */
  private val BufferSize = 1 << 16

  /** Makes the file `name` in `folder`, which is created when it is missing, replacing an older
    * one: `fill` writes the temporary file it is given, and its result is given back. When `fill`
    * fails the temporary file is removed and `name` stays as it was.
    */
  def write[A](folder: Path, name: String)(fill: Path => A): A =
    Files.createDirectories(folder): Unit
    val partial = Files.createTempFile(folder, Prefix, Suffix)
    try
      val filled = fill(partial)
      Files.move(partial, folder.resolve(name), ATOMIC_MOVE, REPLACE_EXISTING): Unit
      filled
    finally Files.deleteIfExists(partial): Unit

  /** What a download brought: its `length`, and the one the answer `announced`, if it did. An
    * answer sent packed (with a `Content-Encoding`) announces the length of what was sent, not of
    * the file, so it counts as announcing none.
    */
  final case class Downloaded(length: Long, announced: Option[Long])

  /** Streams the file at `address` into `partial`, giving each piece (a buffer and how much of it
    * is filled) to `seen` too. The caller checks what came. A missing file is [[DumpError.NoFile]],
    * a refusal [[DumpError.Http]], a body that breaks off [[DumpError.Damaged]] and one longer than
    * `limit` [[DumpError.Mismatch]], which stops there; a failure to write stays the `IOException`
    * it is.
    */
  def download(http: Http, address: Uri, partial: Path, limit: Long)(
      seen: (Array[Byte], Int) => Unit
  ): Downloaded =
    val response = http.stream(address)(receive(_, partial, limit, seen))
    DatabaseDumps.streamed(response, address) match
      case Received.Ended(length) =>
        val asSent = response.header(HeaderNames.ContentEncoding).isEmpty
        Downloaded(length, response.contentLength.filter(_ => asSent))
      case Received.TooLong =>
        throw DumpError.Mismatch(address.path.lastOption.getOrElse(address.toString))
      case Received.Broken(error) if !Http.interrupted(error) =>
        throw DumpError.Damaged(s"$address: cut short (${error.getClass.getSimpleName})")
      case Received.Broken(error)    => throw error
      case Received.Unwritten(error) => throw error

  /** How a body arrived. A failure is a value, so that the HTTP client does not take one of the
    * disk for one of the connection.
    */
  private enum Received:
    case Ended(length: Long)
    case TooLong
    case Broken(error: IOException)
    case Unwritten(error: IOException)

  /** Writes `in` to `partial` while it is no longer than `limit`. */
  private def receive(
      in: InputStream,
      partial: Path,
      limit: Long,
      seen: (Array[Byte], Int) => Unit
  ): Received =
    val buffer = new Array[Byte](BufferSize)

    @tailrec
    def copy(out: OutputStream, total: Long): Received =
      val read =
        try Right(in.read(buffer))
        catch case e: IOException => Left(e)
      read match
        case Left(error)                           => Received.Broken(error)
        case Right(-1)                             => Received.Ended(total)
        case Right(count) if total + count > limit => Received.TooLong
        case Right(count)                          =>
          out.write(buffer, 0, count)
          seen(buffer, count)
          copy(out, total + count)

    try Using.resource(Files.newOutputStream(partial))(copy(_, 0L))
    catch case e: IOException => Received.Unwritten(e)
