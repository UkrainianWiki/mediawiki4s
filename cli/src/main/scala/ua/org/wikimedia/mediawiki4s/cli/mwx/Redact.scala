package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.apidocs.Layout

/** How the tool's values show a secret: the one rule behind the texts of `Built`, `Replayed`,
  * `Word` and `Command`, of a request the tool prints ([[line]]) and of the trace's exchanges
  * ([[value]], [[hiddenIn]]). A parameter is hidden when `ApiRequest.isSecret` holds for its name,
  * or when the caller knows it as secret (a name the docs mark sensitive, a value read from the
  * environment); its value is shown as `<redacted>`.
  *
  * Each text it gives avoids starting with a case class's `{prefix}(`, which ScalaTest's prettifier
  * would take for a default text and replace with the raw fields.
  */
private[mediawiki4s] object Redact:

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

  /** A query string or a form body as its pieces between `&` (an empty one kept), each its name and
    * its value as written, not decoded: split at its first `=`, the value `None` for a piece
    * without one. The pieces joined again give the text back.
    */
  private[mwx] def pairs(text: String): Vector[(String, Option[String])] =
    text.split(PairSeparator, -1).toVector.map { piece =>
      piece.indexOf(NameEnd) match
        case -1 => piece -> None
        case at => piece.substring(0, at) -> Some(piece.substring(at + 1))
    }

  /** A query string, or an address with one, with the value of each secret by name as `<redacted>`:
    * the names are read where a replay reads them ([[Replay.querySpan]]: after the address up to
    * `?`, or a leading `?`), and in the fragment after `#`, percent-decoded, a malformed one as it
    * is. Everything else is shown as written.
    */
  private[mwx] def query(text: String): String =
    val span = Replay.querySpan(text)
    val rest = text.substring(span.end)
    val tail =
      if rest.headOption.contains(Replay.FragmentStart) then
        Replay.FragmentStart.toString + hiddenValues(rest.drop(1))
      else rest
    text.substring(0, span.start) + hiddenValues(text.substring(span.start, span.end)) + tail

  /** The pieces of `text` between `&`, the value of each secret by name as `<redacted>`. */
  private def hiddenValues(text: String): String =
    pairs(text)
      .map {
        case (raw, None)        => raw
        case (raw, Some(value)) =>
          val name = Try(URLDecoder.decode(raw, StandardCharsets.UTF_8)).getOrElse(raw)
          val shown = if hidden(name, Set.empty) then ApiRequest.Redacted else value
          s"$raw$NameEnd$shown"
      }
      .mkString(PairSeparator)

  /** A JSON value with every secret value as `<redacted>`, keeping every key and their order. A key
    * that is a secret by name (`ApiRequest.isSecret`) makes everything under it secret, at any
    * depth: a scalar (a string, a number, a boolean) there is hidden, an object or a list walked, a
    * list's elements held by the list's key. Under a secret key one thing is shown: inside an
    * AuthManager field descriptor ([[fieldDescriptor]]: an object whose `type` is one of
    * AuthManager's field types and that has a `label`), the scalar values of its description keys
    * ([[Describing]], exactly so spelt), so the description of `authmanagerinfo`'s `password` field
    * reads and its `value` does not; any other object under a secret key shows nothing. Outside a
    * secret key, `tokentype` (exactly so) holding a scalar names a kind of token and is shown;
    * every other secret name is a secret key. `null` hides nothing and is kept. The rows of a read
    * and the bodies of a trace go through it.
    */
  def json(value: ujson.Value): ujson.Value = json(value, secret = false)

  private def json(value: ujson.Value, secret: Boolean): ujson.Value = value match
    case obj @ ujson.Obj(items) =>
      val descriptor = secret && fieldDescriptor(obj)
      // Through an iterator: the map of `items` would not keep the keys' order.
      ujson.Obj.from(items.iterator.map { (key, inner) =>
        val shown =
          if secret then descriptor && Describing(key) && !isContainer(inner)
          else !secretKey(key, inner)
        key -> json(inner, !shown)
      })
    case ujson.Arr(items) => ujson.Arr.from(items.map(json(_, secret)))
    case ujson.Null       => ujson.Null
    case _ if secret      => ujson.Str(ApiRequest.Redacted)
    case other            => other

  private def isContainer(value: ujson.Value): Boolean = value match
    case _: ujson.Obj | _: ujson.Arr => true
    case _                           => false

  /** The keys of an AuthManager field descriptor whose scalar values describe the input. */
  private val Describing = Set("type", "label", "help", "optional", "sensitive", "skippable")

  /** AuthManager's field types (`AuthenticationRequest::getFieldInfo`), a descriptor's `type`. */
  private val FieldTypes =
    Set("string", "password", "select", "checkbox", "multibutton", "button", "hidden", "null")

  private val TypeKey = "type"
  private val LabelKey = "label"

  /** Whether an object under a secret key is an AuthManager field descriptor: its `type` is one of
    * [[FieldTypes]] and it has a `label`.
    */
  private def fieldDescriptor(obj: ujson.Obj): Boolean =
    obj.value.get(TypeKey).flatMap(_.strOpt).exists(FieldTypes) && obj.value.contains(LabelKey)

  /** The one secret name outside a secret key that names a kind of token, not a token. */
  private val KindName = "tokentype"

  /** Whether a JSON key outside a secret key is a secret by name ([[json]]'s rule): `tokentype`
    * holding a scalar is not.
    */
  private def secretKey(key: String, inner: ujson.Value): Boolean =
    ApiRequest.isSecret(key) && !(key == KindName && !isContainer(inner))

  /** A failure shown by its class alone (its message may name a request's address or values): the
    * simple name, or the full name of a class that has none (an anonymous one).
    */
  private[mwx] def className(error: Throwable): String =
    val simple = error.getClass.getSimpleName
    if simple.isEmpty then error.getClass.getName else simple

  /** A word of the command line, `name=<redacted>` when its name is a secret by name; the docs'
    * sensitive names are not known here, and the reader refuses them from the line.
    */
  private[mwx] def word(text: String): String = Word.of(text) match
    case Word.Param(name, Some(_)) if hidden(name, Set.empty) =>
      s"$name$NameEnd${ApiRequest.Redacted}"
    case _ => text

  /** The longest value shown whole, in characters. */
  private val LongValue = 80

  /** How many characters of a longer value are shown. */
  private val ShownStart = 60

  /** A value as a trace or a printed request shows it: `<redacted>` when `secret`, else whole up to
    * 80 characters, a longer one as its first 60, `…` and its length (`({n} chars)`). Characters
    * are code points, so a cut never splits one.
    */
  private[mwx] def value(value: String, secret: Boolean): String =
    val length = value.codePointCount(0, value.length)
    if secret then ApiRequest.Redacted
    else if length <= LongValue then value
    else s"${value.substring(0, value.offsetByCodePoints(0, ShownStart))}…($length chars)"

  /** A value of `name` outside any request: hidden when the name is a secret by name or a parameter
    * of that wire name is sensitive in any module of the docs; else as [[value]] shows it.
    */
  def value(name: String, value: String, facts: Facts): String =
    this.value(value, ApiRequest.isSecret(name) || facts.sensitiveNames(name))

  /** Which names of a request are hidden: a secret by name, or a parameter the docs mark sensitive
    * in the request's layout (`wires` its parameters as sent, `action` excluded). When the docs do
    * not know the action, a name sensitive in any module ([[value]]'s rule outside a request).
    */
  private[mwx] def hiddenIn(
      action: Option[String],
      wires: Vector[(String, String)],
      facts: Facts
  ): String => Boolean =
    val layout = Layout(action, wires, facts.docs)
    if layout.action.isEmpty then name => ApiRequest.isSecret(name) || facts.sensitiveNames(name)
    else name => ParamReader.secret(name, layout.lookup(name).map(_.doc))

  /** The names of `request`'s parameters whose value is a secret ([[hiddenIn]], or one of
    * `secrets`), each once, in the request's order.
    */
  private[mwx] def secretsOf(
      request: ApiRequest,
      facts: Facts,
      secrets: Set[String]
  ): Vector[String] =
    val wires = request.params.map((name, value) => name -> Replay.wire(value))
    val hiddenByDocs = hiddenIn(Some(request.action), wires, facts)
    wires.map((name, _) => name).filter(name => secrets(name) || hiddenByDocs(name)).distinct

  /** The request as one line, `{action} name=value …` in the request's order, then each file part
    * as `name=({n} bytes)`, then `token=<redacted>` when the session would fill a token. The value
    * of a secret is `<redacted>` ([[hiddenIn]], or one of `secrets`), a long value is cut
    * ([[value]]), and a flag is its bare name.
    */
  def line(request: ApiRequest, facts: Facts, secrets: Set[String]): String =
    val wires = request.params.map((name, value) => name -> Replay.wire(value))
    val hiddenByDocs = hiddenIn(Some(request.action), wires, facts)
    val params = request.params.zip(wires).map {
      case ((name, ParamValue.Flag), _) => name
      case ((name, _), (_, wire))       =>
        s"$name$NameEnd${value(wire, secrets(name) || hiddenByDocs(name))}"
    }
    val files = request.files.map(part => s"${part.name}$NameEnd(${part.bytes.length} bytes)")
    val filled = request.token
      .filterNot(_ => request.params.exists((name, _) => name == TokenName))
      .map(_ => s"$TokenName$NameEnd${ApiRequest.Redacted}")
    (request.action +: (params ++ files ++ filled)).mkString(" ")

  /** [[line]] with no secret beyond those of the name and the docs. */
  def line(request: ApiRequest, facts: Facts): String = line(request, facts, Set.empty)
