package ua.org.wikimedia.mediawiki4s.wikitext.server

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}
import java.util.regex.Pattern

import scala.annotation.tailrec

/** The parameters of a request to the API, from its address and its body. */
private[server] object HttpQuestion:

  type Params = Vector[(String, String)]

  /** The most parameters that are read, as many as PHP reads by itself. */
  private val Most = 1000

  /** The parameters of a query or of a form (`application/x-www-form-urlencoded`); `None` for one
    * that has too many.
    */
  def form(text: String): Option[Params] =
    val pairs = text.split("&", Most + 1)
    Option.when(pairs.sizeIs <= Most):
      pairs.toVector
        .filter(_.nonEmpty)
        .map: pair =>
          val (name, value) = pair.span(_ != '=')
          decoded(name) -> decoded(value.drop(1))

  /** `text` with its percent signs and plus signs read as PHP does: a sign that is none stands for
    * itself.
    */
  private def decoded(text: String): String =
    val bytes = text.getBytes(UTF_8)
    val out = ByteArrayOutputStream(bytes.length)
    def digit(at: Int): Int =
      if at < bytes.length then Character.digit(bytes(at).toChar, Hex) else -1
    @tailrec def read(at: Int): Unit =
      if at < bytes.length then
        val high = digit(at + 1)
        val low = digit(at + EscapeLength - 1)
        if bytes(at) == '%' && high >= 0 && low >= 0 then
          out.write(high * Hex + low)
          read(at + EscapeLength)
        else
          out.write(if bytes(at) == '+' then ' '.toInt else bytes(at).toInt)
          read(at + 1)
    read(0)
    out.toString(UTF_8)

  private val Hex = 16
  private val EscapeLength = 3

  /** The parameters of a body of the type `contentType`; `None` for one of another type, or that
    * does not read.
    */
  def body(contentType: String, bytes: Array[Byte]): Option[Params] =
    contentType.takeWhile(_ != ';').trim.toLowerCase match
      case "application/x-www-form-urlencoded" => form(String(bytes, UTF_8))
      case "multipart/form-data"               =>
        Boundary
          .findFirstMatchIn(contentType)
          .flatMap(_.subgroups.find(Option(_).isDefined))
          .flatMap(parts(_, String(bytes, ISO_8859_1)))
      case _ => None

  private val Boundary = "(?i);\\s*boundary=(?:\"([^\"]+)\"|([^\\s;]+))".r
  private val Name = "(?i)^content-disposition:\\s*form-data\\b.*?;\\s*name=\"([^\"]*)\"".r
  private val File = "(?i)^content-disposition:.*;\\s*filename\\*?=".r
  private val Line = "\r\n"

  /** The parts of `text`, which has a char for each byte. */
  private def parts(boundary: String, text: String): Option[Params] =
    val mark = s"--$boundary"
    // The first part's mark may stand at the very beginning, the others stand on lines of their own.
    val pieces = (Line + text).split(Pattern.quote(Line + mark), Most + Outer + 1).toVector
    Option
      .when(pieces.sizeIs > 1 && pieces.sizeIs <= Most + Outer && pieces.last.startsWith("--"))(
        pieces.drop(1).dropRight(1)
      )
      .flatMap: found =>
        val read = found.filterNot(isFile).map(part)
        Option.when(read.forall(_.isDefined))(read.flatten)

  /** What stands before the first part and after the last one. */
  private val Outer = 2

  /** Whether `piece` is a file, which is no parameter. */
  private def isFile(piece: String): Boolean =
    piece.linesIterator.drop(1).takeWhile(_.nonEmpty).exists(File.findFirstIn(_).isDefined)

  private def part(piece: String): Option[(String, String)] =
    val end = piece.indexOf(Line + Line)
    Option
      .when(end >= 0)(piece.substring(0, end))
      .flatMap(_.split(Line).iterator.flatMap(Name.findFirstMatchIn(_)).nextOption())
      .map: name =>
        val value = piece.substring(end + (Line + Line).length)
        String(name.group(1).getBytes(ISO_8859_1), UTF_8) -> String(
          value.getBytes(ISO_8859_1),
          UTF_8
        )
