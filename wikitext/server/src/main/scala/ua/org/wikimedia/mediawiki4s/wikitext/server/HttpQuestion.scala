package ua.org.wikimedia.mediawiki4s.wikitext.server

import java.net.URLDecoder
import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}
import java.util.regex.Pattern

import scala.util.Try

/** The parameters of a request to the API, from its address and its body. */
private[server] object HttpQuestion:

  type Params = Vector[(String, String)]

  /** The parameters of a query or of a form (`application/x-www-form-urlencoded`); `None` for one
    * whose percent signs do not read.
    */
  def form(text: String): Option[Params] =
    def decoded(part: String) = Try(URLDecoder.decode(part, UTF_8)).toOption
    text
      .split('&')
      .toVector
      .filter(_.nonEmpty)
      .foldLeft(Option(Vector.empty[(String, String)])): (all, pair) =>
        val (name, value) = pair.span(_ != '=')
        for
          before <- all
          name <- decoded(name)
          value <- decoded(value.drop(1))
        yield before :+ (name -> value)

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
  private val Line = "\r\n"

  /** The parts of `text`, which has a char for each byte. */
  private def parts(boundary: String, text: String): Option[Params] =
    val mark = s"--$boundary"
    // The first part's mark may stand at the very beginning, the others stand on lines of their own.
    val pieces = (Line + text).split(Pattern.quote(Line + mark), -1).toVector
    Option
      .when(pieces.sizeIs > 1 && pieces.last.startsWith("--"))(pieces.drop(1).dropRight(1))
      .flatMap: found =>
        val read = found.map(part)
        Option.when(read.forall(_.isDefined))(read.flatten)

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
