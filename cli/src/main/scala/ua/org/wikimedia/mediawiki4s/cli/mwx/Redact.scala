package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue

/** How the tool's values show a secret: the one rule behind the texts of `Built`, `Replayed`,
  * `Word` and `Command`. A parameter is hidden when `ApiRequest.isSecret` holds for its name, or
  * when the caller knows it as secret (a name the docs mark sensitive, a value read from the
  * environment); its value is shown as `<redacted>`.
  *
  * Each text it gives avoids starting with a case class's `{prefix}(`, which ScalaTest's prettifier
  * would take for a default text and replace with the raw fields.
  */
object Redact:

  private val PairSeparator = "&"
  private val NameEnd = '='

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
