package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.net.URLDecoder
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

import scala.util.Try

import sttp.capabilities.Effect
import sttp.client4.Backend
import sttp.client4.BasicBodyPart
import sttp.client4.BasicMultipartBody
import sttp.client4.ByteArrayBody
import sttp.client4.ByteBufferBody
import sttp.client4.FileBody
import sttp.client4.GenericRequest
import sttp.client4.InputStreamBody
import sttp.client4.Response
import sttp.client4.StringBody
import sttp.client4.wrappers.DelegateBackend
import sttp.model.HeaderNames
import sttp.model.MediaType
import sttp.model.Part
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.ApiRequest

/** `--trace`: passes each exchange to `delegate` and writes it to `err`. Before it, the wait since
  * the previous exchange ended when over half a second (`… waited {ms} ms`), then `→ {METHOD}
  * {endpoint} {params}`, the endpoint without its query, user or fragment and the parameters those
  * of the query or of the form body, each through [[Redact]] (a secret `<redacted>`, a long value
  * cut), a multipart file part as `name=({n} bytes)` (`(a stream)` for a stream). After it,
  * `← {status} in {ms} ms` with `, {k} warnings` when the JSON answer has some, or
  * `← failed in {ms} ms: {class}` (its message may name the request's address, so it is left out);
  * with [[TraceLevel.Bodies]] the answer, pretty, the value of every key that is a secret by name
  * hidden at any depth, cut at 65,536 characters, and an answer that is not JSON (which cannot be
  * searched for secrets) as its length and type only. No header is ever shown: the `Cookie`,
  * `Set-Cookie` and `Authorization` headers carry the session and a bearer token.
  *
  * @param clock
  *   the time in milliseconds, from any fixed origin
  */
final class TraceBackend(
    delegate: Backend[Identity],
    level: TraceLevel,
    facts: Facts,
    err: String => Unit,
    clock: () => Long
) extends DelegateBackend[Identity, Any](delegate)
    with Backend[Identity]:

  import TraceBackend.*

  /** When the previous exchange ended; none before the first. */
  private val lastEnd = AtomicReference[Option[Long]](None)

  def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
    val start = clock()
    lastEnd.get.map(start - _).filter(_ > ShortWait).foreach(gap => err(s"… waited $gap ms"))
    err(s"→ ${request.method.method} ${endpoint(request)}${shown(params(request))}")
    val response =
      try delegate.send(request)
      catch
        // Told also for an interrupt, then passed on as it came.
        case e: Throwable =>
          val end = clock()
          lastEnd.set(Some(end))
          err(s"← failed in ${end - start} ms: ${Redact.className(e)}")
          throw e
    val end = clock()
    lastEnd.set(Some(end))
    val body = response.body match
      case text: String => Some(text)
      case _            => None
    val json = body.flatMap(text => Try(ujson.read(text)).toOption)
    err(s"← ${response.code.code} in ${end - start} ms${json.fold("")(warnings)}")
    if level == TraceLevel.Bodies then
      body.foreach { text =>
        json match
          case Some(value) => cut(ujson.write(redacted(value, false), indent = Indent)).foreach(err)
          case None        =>
            val kind = response.contentType.flatMap(mediaType).getOrElse(UnknownType)
            err(s"(${text.length} chars of $kind)")
      }
    response

  /** The parameters, each `name=value` through [[Redact]], a file part `name=({n} bytes)` or
    * `name=(a stream)`.
    */
  private def shown(params: Vector[Param]): String =
    val texts = params.collect { case Param.Text(name, value) => name -> value }
    val action = texts.collectFirst { case (ActionName, value) => value }
    val hidden = Redact.hiddenIn(action, texts.filterNot((name, _) => name == ActionName), facts)
    params.map {
      case Param.Text(name, value) => s" $name=${Redact.value(value, hidden(name))}"
      case Param.File(name, bytes) => s" $name=${bytes.fold(Stream)(n => s"($n bytes)")}"
    }.mkString

object TraceBackend:

  /** A gap between two exchanges this long or shorter is not told, in milliseconds. */
  private val ShortWait = 500L

  /** A body is cut after this many characters. */
  private val BodyLimit = 65536

  private val Indent = 2

  private val ActionName = "action"
  private val WarningsKey = "warnings"
  private val UnknownType = "an unknown type"

  /** How a file part read from a stream shows, whose size is not known before it is sent. */
  private val Stream = "(a stream)"

  private val FormType = MediaType.ApplicationXWwwFormUrlencoded.toString
  private val TypeEnd = ';'

  /** A parameter as sent. */
  private enum Param:
    case Text(name: String, value: String)
    case File(name: String, bytes: Option[Long])

  /** The address without its query, user and fragment. */
  private def endpoint(request: GenericRequest[?, ?]): String =
    request.uri.copy(querySegments = Nil, fragmentSegment = None).userInfo(None).toString

  /** The query's parameters, then the form body's, or the multipart body's parts, in order. */
  private def params(request: GenericRequest[?, ?]): Vector[Param] =
    val query = request.uri.paramsSeq.toVector.map((name, value) => Param.Text(name, value))
    val body = request.body match
      case StringBody(text, encoding, _) if form(request) => formParams(text, encoding)
      case BasicMultipartBody(parts)                      => parts.toVector.map(part)
      case _                                              => Vector.empty
    query ++ body

  private def form(request: GenericRequest[?, ?]): Boolean =
    request.headers
      .find(_.is(HeaderNames.ContentType))
      .exists(_.value.toLowerCase(Locale.ROOT).startsWith(FormType))

  private def formParams(text: String, encoding: String): Vector[Param] =
    val charset = Try(Charset.forName(encoding)).getOrElse(Charset.defaultCharset)
    def decode(piece: String) = Try(URLDecoder.decode(piece, charset)).getOrElse(piece)
    Redact.pairs(text).collect {
      case (name, value) if name.nonEmpty || value.isDefined =>
        Param.Text(decode(name), value.fold("")(decode))
    }

  /** A part with a file name is a file, shown by its size (none for a stream); any other is a text.
    */
  private def part(part: Part[BasicBodyPart]): Param = (part.body, part.fileName) match
    case (StringBody(text, _, _), None) => Param.Text(part.name, text)
    case (body, _)                      => Param.File(part.name, size(body))

  private def size(body: BasicBodyPart): Option[Long] = body match
    case StringBody(text, encoding, _) =>
      Some(Try(text.getBytes(encoding).length.toLong).getOrElse(text.length.toLong))
    case ByteArrayBody(bytes, _)   => Some(bytes.length.toLong)
    case ByteBufferBody(buffer, _) => Some(buffer.remaining.toLong)
    case InputStreamBody(_, _)     => None
    case FileBody(file, _)         => Some(file.size)

  /** `, {k} warnings` of an answer's `warnings` (a list, or an object of modules), else nothing. */
  private def warnings(json: ujson.Value): String =
    val count = json.objOpt.flatMap(_.get(WarningsKey)).map {
      case ujson.Arr(items) => items.size
      case ujson.Obj(items) => items.size
      case _                => 1
    }
    count.filter(_ > 0).fold("")(k => if k == 1 then ", 1 warning" else s", $k warnings")

  /** The value with every value under a key that is a secret by name as `<redacted>`: a scalar
    * replaced, an object or a list kept with each scalar inside it replaced (`tokens` keeps its
    * keys, `logintoken` among them, and hides their values).
    */
  private def redacted(json: ujson.Value, hidden: Boolean): ujson.Value = json match
    case ujson.Obj(items) =>
      ujson.Obj.from(items.map { (key, value) =>
        key -> redacted(value, hidden || ApiRequest.isSecret(key))
      })
    case ujson.Arr(items) => ujson.Arr.from(items.map(redacted(_, hidden)))
    case _ if hidden      => ujson.Str(ApiRequest.Redacted)
    case other            => other

  /** The text whole, or its first [[BodyLimit]] characters and a line with its length. */
  private def cut(text: String): Vector[String] =
    if text.length <= BodyLimit then Vector(text)
    else
      // A cut between the two halves of a surrogate pair keeps neither.
      val end =
        if Character.isHighSurrogate(text.charAt(BodyLimit - 1)) then BodyLimit - 1 else BodyLimit
      Vector(text.take(end), s"…(${text.length} chars)")

  /** The media type of a `Content-Type` value, without its parameters. */
  private def mediaType(contentType: String): Option[String] =
    Some(contentType.takeWhile(_ != TypeEnd).strip).filter(_.nonEmpty)
