package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.apidocs.Layout

/** How the tool's values show a secret: the one rule behind the texts of `Built`, `Replayed`,
  * `Word` and `Command`, and of a request the tool prints ([[line]]). A parameter is hidden when
  * `ApiRequest.isSecret` holds for its name, or when the caller knows it as secret (a name the docs
  * mark sensitive, a value read from the environment); its value is shown as `<redacted>`.
  *
  * Each text it gives avoids starting with a case class's `{prefix}(`, which ScalaTest's prettifier
  * would take for a default text and replace with the raw fields.
  */
object Redact:

  private val PairSeparator = "&"
  private val NameEnd = '='

  /** The parameter the session fills with the token of a request's token type. */
  private val TokenName = "token"

  /** Whether the value of `name` is hidden: a secret by name, or one of `secrets`. */
  private[mwx] def hidden(name: String, secrets: Set[String]): Boolean =
    ApiRequest.isSecret(name) || secrets(name)

  /** The value as shown: `<redacted>` when `name` is hidden. */
  private[mwx] def shown(name: String, value: Any, secrets: Set[String]): String =
    if hidden(name, secrets) then ApiRequest.Redacted else value.toString

  /** Parameters as `Vector((name,value), …)`, a hidden value as `<redacted>`. */
  private[mwx] def params(params: Seq[(String, ParamValue)], secrets: Set[String]): String =
    params
      .map((name, value) => s"($name,${shown(name, value, secrets)})")
      .mkString("Vector(", ", ", ")")

  /** A query string with the value of each secret by name as `<redacted>`; the names are read
    * percent-decoded, a malformed one as it is.
    */
  private[mwx] def query(text: String): String =
    text
      .split(PairSeparator, -1)
      .map { piece =>
        piece.indexOf(NameEnd) match
          case -1 => piece
          case at =>
            val raw = piece.substring(0, at)
            val name =
              Try(URLDecoder.decode(raw, StandardCharsets.UTF_8)).getOrElse(raw)
            if hidden(name, Set.empty) then s"$raw$NameEnd${ApiRequest.Redacted}" else piece
      }
      .mkString(PairSeparator)

  /** A word of the command line, `name=<redacted>` when its name is a secret by name; the docs'
    * sensitive names are not known here, and the reader refuses them from the line.
    */
  private[mwx] def word(text: String): String = Word.of(text) match
    case Word.Param(name, Some(_)) if hidden(name, Set.empty) =>
      s"$name$NameEnd${ApiRequest.Redacted}"
    case _ => text

  /** The request as one line, `{action} name=value …` in the request's order, then each file part
    * as `name=({n} bytes)`, then `token=<redacted>` when the session would fill a token. The value
    * of a secret is `<redacted>`: a secret by name, a parameter the docs mark sensitive in the
    * request's layout, or one of `secrets`. A flag is its bare name.
    */
  def line(request: ApiRequest, facts: Facts, secrets: Set[String]): String =
    val layout =
      Layout(
        Some(request.action),
        request.params.map((name, value) => name -> Replay.wire(value)),
        facts.docs
      )
    def secret(name: String) =
      secrets(name) || ParamReader.secret(name, layout.lookup(name).map(_.doc))
    val params = request.params.map {
      case (name, ParamValue.Flag)   => name
      case (name, _) if secret(name) => s"$name$NameEnd${ApiRequest.Redacted}"
      case (name, value)             => s"$name$NameEnd${Replay.wire(value)}"
    }
    val files = request.files.map(part => s"${part.name}$NameEnd(${part.bytes.length} bytes)")
    val filled = request.token
      .filterNot(_ => request.params.exists((name, _) => name == TokenName))
      .map(_ => s"$TokenName$NameEnd${ApiRequest.Redacted}")
    (request.action +: (params ++ files ++ filled)).mkString(" ")

  /** [[line]] with no secret beyond those of the name and the docs. */
  def line(request: ApiRequest, facts: Facts): String = line(request, facts, Set.empty)
