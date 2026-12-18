package ua.org.wikimedia.mediawiki4s.oracle.scan

import java.net.URLDecoder
import java.nio.charset.Charset
import java.util.Locale

import scala.util.Try
import scala.util.matching.Regex

import sttp.capabilities.Effect
import sttp.client4.Backend
import sttp.client4.BasicMultipartBody
import sttp.client4.GenericRequest
import sttp.client4.Response
import sttp.client4.StringBody
import sttp.client4.wrappers.DelegateBackend
import sttp.model.HeaderNames
import sttp.model.MediaType
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.ApiRequest

/** One request and its answer as the scan records them: the method, the parameters of the query and
  * the form body, the HTTP status and the body, through [[Evidence]]; no header (the session's
  * cookies and a bearer token travel there). `status` and `body` are None when no answer came.
  */
final case class Exchange(
    method: String,
    params: Vector[(String, String)],
    status: Option[Int],
    body: Option[String]
)

/** Passes each request to `delegate` and keeps the latest exchange of each thread, so that a
  * failure can be reported with the request that met it and its answer.
  */
final class ExchangeLog(delegate: Backend[Identity])
    extends DelegateBackend[Identity, Any](delegate)
    with Backend[Identity]:

  private val latest = ThreadLocal.withInitial[Option[Exchange]](() => None)

  /** The latest exchange of the calling thread; None before its first. */
  def last: Option[Exchange] = latest.get

  /** The latest exchange of the calling thread when it is not `before` (compared by reference): the
    * one a step sent, given what [[last]] held when the step began; None when it sent nothing.
    */
  def since(before: Option[Exchange]): Option[Exchange] =
    last.filterNot(sent => before.exists(_ eq sent))

  def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
    val method = request.method.method
    val sent = Evidence.params(ExchangeLog.params(request))
    try
      val response = delegate.send(request)
      val body = ExchangeLog.text(response.body).map(Evidence.body)
      latest.set(Some(Exchange(method, sent, Some(response.code.code), body)))
      response
    catch
      // recorded without an answer, then passed on as it came
      case e: Throwable =>
        latest.set(Some(Exchange(method, sent, None, None)))
        throw e

object ExchangeLog:

  private val FormType = MediaType.ApplicationXWwwFormUrlencoded.toString

  /** The query's parameters, then the form body's or the multipart body's text parts, in order. */
  private[oracle] def params(request: GenericRequest[?, ?]): Vector[(String, String)] =
    val query = request.uri.paramsSeq.toVector
    val body = request.body match
      case StringBody(text, encoding, _) if form(request) => formParams(text, encoding)
      case BasicMultipartBody(parts)                      =>
        parts.toVector.collect {
          case part if part.fileName.isEmpty =>
            part.name -> (part.body match
              case StringBody(text, _, _) => text
              case _                      => "")
        }
      case _ => Vector.empty
    query ++ body

  private def form(request: GenericRequest[?, ?]): Boolean =
    request.headers
      .find(_.is(HeaderNames.ContentType))
      .exists(_.value.toLowerCase(Locale.ROOT).startsWith(FormType))

  private def formParams(text: String, encoding: String): Vector[(String, String)] =
    val charset = Try(Charset.forName(encoding)).getOrElse(Charset.defaultCharset)
    def decode(piece: String) = Try(URLDecoder.decode(piece, charset)).getOrElse(piece)
    text.split('&').toVector.filter(_.nonEmpty).map { pair =>
      pair.indexOf('=') match
        case -1 => decode(pair) -> ""
        case at => decode(pair.take(at)) -> decode(pair.drop(at + 1))
    }

  /** The body when it is text (the pipeline reads every answer as a string). */
  private def text(body: Any): Option[String] = body match
    case s: String        => Some(s)
    case Right(s: String) => Some(s)
    case Left(s: String)  => Some(s)
    case _                => None

/** What a scan's evidence may hold: no secret. A value under a key that `ApiRequest.isSecret` names
  * (any key containing `token` or `password`, or `retype`) or that [[SessionKeys]] holds is
  * `<redacted>` at any depth, and a body is cut at [[MaxBody]] characters.
  */
object Evidence:

  val MaxBody = 4096

  val Redacted = "<redacted>"

  /** Secret keys `ApiRequest.isSecret` does not name: the session id an older `action=login` answers
    * a successful login with (REL1_27's `ApiLogin` adds `sessionid`, beside `lgtoken` and
    * `cookieprefix`, as deprecated outputs).
    */
  val SessionKeys: Set[String] = Set("sessionid")

  /** Whether the evidence hides the value of a key or parameter of this name. */
  def isSecret(name: String): Boolean = ApiRequest.isSecret(name) || SessionKeys(name)

  /** The body with every value under a secret key replaced by [[Redacted]], at any depth: a scalar
    * under such a key, or anywhere inside an object or array under one.
    */
  def redact(body: ujson.Value): ujson.Value = hidden(body, secret = false)

  private def hidden(value: ujson.Value, secret: Boolean): ujson.Value = value match
    case ujson.Obj(fields) =>
      ujson.Obj.from(
        fields.iterator.map((key, v) => key -> hidden(v, secret || isSecret(key)))
      )
    case ujson.Arr(items) => ujson.Arr.from(items.map(hidden(_, secret)))
    case other            => if secret then ujson.Str(Redacted) else other

  /** The parameters with the value of each secret one replaced by [[Redacted]]. */
  def params(pairs: Vector[(String, String)]): Vector[(String, String)] =
    pairs.map((name, value) => name -> (if isSecret(name) then Redacted else value))

  /** A JSON string's key and value, as `"key":"value"` with any spacing. */
  private val QuotedPair: Regex =
    """"((?:[^"\\]|\\.)*)"(\s*:\s*)"(?:[^"\\]|\\.)*"""".r

  /** A body as the evidence keeps it, cut at [[MaxBody]]: JSON through [[redact]], written compact;
    * any other text (a PHP warning before the JSON, an HTML error page) with the value of every
    * `"key":"value"` pair whose key is a secret replaced.
    */
  def body(text: String): String =
    val kept = Try(ujson.read(text)).toOption match
      case Some(json) => ujson.write(redact(json))
      case None       =>
        QuotedPair.replaceAllIn(
          text,
          found =>
            Regex.quoteReplacement(
              if isSecret(found.group(1)) then
                s""""${found.group(1)}"${found.group(2)}"$Redacted""""
              else found.matched
            )
        )
    kept.take(MaxBody)
