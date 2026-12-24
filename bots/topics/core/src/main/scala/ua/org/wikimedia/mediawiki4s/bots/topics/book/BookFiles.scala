package ua.org.wikimedia.mediawiki4s.bots.topics.book

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, LinkOption, Path}
import java.security.MessageDigest

import scala.jdk.CollectionConverters.*
import scala.util.{Failure, Success, Try, Using}

import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** One file of a rulebook: its path inside the folder, with `/`, and its bytes without a BOM and
  * CRs.
  */
private[book] final class BookFile(val path: String, val bytes: Array[Byte]):

  /** The file's name, without the folder. */
  def name: String = path.substring(path.lastIndexOf('/') + 1)

  def text: Either[ReadError, String] =
    Try(UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString) match
      case Success(text)                        => Right(text)
      case Failure(_: CharacterCodingException) => Left(BookFiles.error(path, None, "not UTF-8"))
      case Failure(other)                       => throw other

  /** The lines that say something, with their cells trimmed. */
  def lines: Either[ReadError, Vector[Line]] =
    text.map { content =>
      content.split("\n", -1).toVector.zipWithIndex.collect {
        case (line, at) if line.trim.nonEmpty && !line.trim.startsWith(BookFiles.Comment) =>
          Line(path, at + 1L, line.split("\t", -1).toVector.map(_.trim))
      }
    }

/** The files a rulebook is read from. */
private[book] object BookFiles:

  val Comment: String = "#"

  private val ByteOrderMark = "\uFEFF".getBytes(UTF_8)
  private val CarriageReturn = '\r'.toByte

  /** The hex digits of a version. */
  private val VersionDigits = 12

  def error(file: String, line: Option[Long], message: String): ReadError =
    ReadError(file, line, None, message)

  /** The file at `path` inside `folder`; `None` when nothing stands there. What stands there and is
    * no file that can be read, a link that leads nowhere among it, is an error.
    */
  def file(folder: Path, path: String): Either[ReadError, Option[BookFile]] =
    val found = folder.resolve(path)
    if absent(found) then Right(None)
    else if Files.isRegularFile(found) then
      Try(Files.readAllBytes(found)).toEither
        .map(bytes => Some(BookFile(path, cleaned(bytes))))
        .left
        .map(_ => unreadable(path))
    else if Files.exists(found) then Left(error(path, None, "is not a file"))
    else Left(unreadable(path))

  /** What stands in `folder/sub` under a name that ends with `ending`, by name; nothing when there
    * is no `sub`.
    */
  def all(folder: Path, sub: String, ending: String): Vector[Either[ReadError, BookFile]] =
    val inner = folder.resolve(sub)
    if absent(inner) then Vector.empty
    else if !Files.isDirectory(inner) then
      val why = if Files.exists(inner) then error(sub, None, "is not a folder") else unreadable(sub)
      Vector(Left(why))
    else
      Try(Using.resource(Files.list(inner))(_.iterator.asScala.toVector)) match
        case Failure(_)     => Vector(Left(error(sub, None, "cannot be listed")))
        case Success(found) =>
          found
            .map(_.getFileName.toString)
            .filter(name => name.endsWith(ending) && !name.startsWith("."))
            .sorted
            .flatMap(name => file(folder, s"$sub/$name").fold(e => Some(Left(e)), _.map(Right(_))))

  // Not to be seen without following a link: what cannot be told is not absent.
  private def absent(path: Path): Boolean = Files.notExists(path, LinkOption.NOFOLLOW_LINKS)

  private def unreadable(path: String): ReadError = error(path, None, "cannot be read")

  /** SHA-256 over the paths, lengths and bytes of `files`, in the order of their paths. */
  def version(files: Vector[BookFile]): String =
    val digest = MessageDigest.getInstance("SHA-256")
    files.sortBy(_.path).foreach { file =>
      digest.update(s"${file.path}\u0000${file.bytes.length.toString}\u0000".getBytes(UTF_8))
      digest.update(file.bytes)
    }
    digest.digest().map(byte => f"$byte%02x").mkString.take(VersionDigits)

  private def cleaned(bytes: Array[Byte]): Array[Byte] =
    val start = if bytes.startsWith(ByteOrderMark) then ByteOrderMark.length else 0
    bytes.drop(start).filterNot(_ == CarriageReturn)
