package ua.org.wikimedia.mediawiki4s.testkit

import java.net.URLDecoder
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

import scala.concurrent.ExecutionContext
import scala.concurrent.Future

import sttp.capabilities.Effect
import sttp.client4.*
import sttp.client4.testing.BackendStub
import sttp.client4.testing.ResponseStub
import sttp.client4.testing.StubBody
import sttp.model.Header
import sttp.model.MediaType
import sttp.model.Part
import sttp.model.StatusCode
import sttp.monad.FutureMonad
import sttp.monad.IdentityMonad
import sttp.monad.MonadError
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.ApiRequest

/** A file part of a multipart request. `size` is -1 for an input stream, which is not read. */
final case class SentFile(name: String, fileName: String, contentType: String, size: Int)

/** A request as the scripted backend received it. Its `toString` shows the value of a parameter
  * that can hold a secret (a name that contains `token` or `password`, or is `retype`), in `params`
  * and in the query of `uri`, and the `cookie` and `authorization` headers as `<redacted>`; the
  * fields themselves hold the values as sent.
  */
final case class SentRequest(
    method: String, // "GET" or "POST"
    uri: String, // as sent, percent-encoded
    params: Map[String, String], // query string, form body or multipart text parts, decoded
    headers: Map[String, String], // names in lower case
    files: Vector[SentFile],
    followRedirects: Boolean = true // the request's own option; this backend follows nothing
):
  override def toString: String =
    import Redaction.*
    s"SentRequest($method,${redactedUri(uri)},${redactedParams(params).toString}," +
      s"${redactedHeaders(headers).toString},${files.toString},$followRedirects)"

/** How the kit shows a value that may be a secret: a real password or token must never reach a test
  * report, also when the code under test reads `Credentials.fromEnv` in a CI job.
  */
private[testkit] object Redaction:
  val Redacted: String = "<redacted>"

  /** The headers whose values are a session: `cookie`, `authorization`, `set-cookie`. */
  private val SecretHeaders = Set("cookie", "authorization", "set-cookie")

  def isSecret(name: String): Boolean = ApiRequest.isSecret(name)

  def value(name: String, value: String): String = if isSecret(name) then Redacted else value

  def redactedParams(params: Map[String, String]): Map[String, String] =
    params.map((name, v) => name -> value(name, v))

  def redactedHeaders(headers: Map[String, String]): Map[String, String] =
    headers.map((name, v) =>
      name -> (if SecretHeaders(name.toLowerCase(Locale.ROOT)) then Redacted else v)
    )

  /** `uri` with the value of every secret query parameter replaced. */
  def redactedUri(uri: String): String =
    uri.indexOf('?') match
      case -1 => uri
      case at =>
        val query = uri.drop(at + 1).split('&').map { pair =>
          val name = pair.takeWhile(_ != '=')
          val decoded = URLDecoder.decode(name, StandardCharsets.UTF_8)
          if pair.contains('=') && isSecret(decoded) then s"$name=$Redacted" else pair
        }
        uri.take(at + 1) + query.mkString("&")

object SentRequest:

  private val FormType = MediaType.ApplicationXWwwFormUrlencoded.toString

  private[testkit] def from(request: GenericRequest[?, ?]): SentRequest =
    val (bodyParams, files) = request.body match
      case StringBody(s, encoding, _) if isForm(request) => (formParams(s, encoding), Vector.empty)
      case BasicMultipartBody(parts)                     =>
        parts.toVector.partitionMap { part =>
          part.body match
            case StringBody(s, _, _) if part.fileName.isEmpty => Left(part.name -> s)
            case _                                            => Right(file(part))
        }
      case _ => (Vector.empty, Vector.empty)
    SentRequest(
      request.method.method,
      request.uri.toString,
      (request.uri.params.toSeq ++ bodyParams).toMap,
      request.headers.map(h => h.name.toLowerCase(Locale.ROOT) -> h.value).toMap,
      files,
      request.options.followRedirects
    )

  private def isForm(request: GenericRequest[?, ?]): Boolean =
    request.contentType.exists(_.toLowerCase(Locale.ROOT).startsWith(FormType))

  private def formParams(body: String, encoding: String): Vector[(String, String)] =
    val charset = Charset.forName(encoding)
    def decode(s: String) = URLDecoder.decode(s, charset)
    body.split('&').toVector.filter(_.nonEmpty).map { pair =>
      pair.indexOf('=') match
        case -1 => decode(pair) -> ""
        case at => decode(pair.take(at)) -> decode(pair.drop(at + 1))
    }

  private def file(part: Part[BasicBodyPart]): SentFile =
    SentFile(
      part.name,
      part.fileName.getOrElse(""),
      part.contentType.getOrElse(part.body.defaultContentType.toString),
      sizeOf(part.body)
    )

  private def sizeOf(body: BasicBodyPart): Int = body match
    case StringBody(s, encoding, _) => s.getBytes(encoding).length
    case ByteArrayBody(b, _)        => b.length
    case ByteBufferBody(b, _)       => b.remaining
    case InputStreamBody(_, _)      => -1
    case FileBody(f, _)             => f.size.toInt

/** What the scripted backend answers to a request that matches its step. */
sealed trait Reply

object Reply:
  private[testkit] final case class Respond(code: Int, body: String, headers: Seq[(String, String)])
      extends Reply
  private[testkit] final case class Fail(error: Throwable) extends Reply

  /** HTTP 200 with the given body. */
  def json(body: String): Reply = status(StatusCode.Ok.code, body)

  /** HTTP 200 with the fixture `{directory}/{name}.json`. */
  def fixture(directory: String, name: String): Reply = json(Fixtures.load(directory, name))

  /** HTTP 200 with the given body and one `Set-Cookie` header per value. */
  def jsonWithCookies(body: String, setCookie: String*): Reply =
    status(StatusCode.Ok.code, body, setCookie.map("Set-Cookie" -> _))

  def status(code: Int, body: String = "", headers: Seq[(String, String)] = Nil): Reply =
    Respond(code, body, headers)

  /** The send fails in `F`; sttp turns a `java.net` exception into an `SttpClientException`. */
  def fail(error: Throwable): Reply = Fail(error)

/** One expected request, by its complete decoded parameter map, and the reply to it. */
final case class Step(expected: Map[String, String], reply: Reply):

  /** This step as a wiki sends it while credentials are set but no user is stored (after a failed
    * login, or while a login runs): without `assertuser`, so with `assert` alone.
    */
  def withoutUser: Step = copy(expected = expected - "assertuser")

  /** This step as a wiki that never logged in sends it: without `assert` and `assertuser`. */
  def anonymous: Step = copy(expected = expected - "assert" - "assertuser")

object Step:
  private val Fixed =
    Map("format" -> "json", "formatversion" -> "2", "errorformat" -> "plaintext")

  /** The assertions of a wiki logged in as [[TestSession.user]]. */
  private val Asserted =
    Map("assert" -> "user", "assertuser" -> TestSession.user.name)

  /** The parameters plus `format=json`, `formatversion=2` and `errorformat=plaintext`. */
  def api(params: (String, String)*)(reply: Reply): Step = Step(params.toMap ++ Fixed, reply)

  /** Exactly the parameters given. */
  def exact(params: (String, String)*)(reply: Reply): Step = Step(params.toMap, reply)

  /** A request of a wiki logged in as [[TestSession.user]]: [[api]] plus `assert=user` and
    * `assertuser` = the user's name (`ExampleAdmin`). A pair given here replaces a default of the
    * same name; [[Step.withoutUser]] drops `assertuser`.
    */
  def user(params: (String, String)*)(reply: Reply): Step =
    Step(Fixed ++ Asserted ++ params, reply)

  /** A write of a logged-in wiki: [[user]] plus `token` = [[TestSession.CsrfToken]]. A pair given
    * here replaces a default of the same name.
    */
  def write(params: (String, String)*)(reply: Reply): Step =
    Step(Fixed ++ Asserted + ("token" -> TestSession.CsrfToken) ++ params, reply)

final class ScriptMismatch(message: String) extends AssertionError(message)

/** A backend that answers its requests from a script. Request n is compared with step n's parameter
  * map; a difference, or a request past the end, fails the send in `F` with [[ScriptMismatch]].
  * Every request is recorded in `sent`, a mismatched one too, and the first mismatch is kept, so
  * that `assertExhausted()` reports it even when the code under test swallowed it.
  *
  * No message of it shows the value of a parameter that can hold a secret (a name that contains
  * `token` or `password`, or is `retype`): such a value is `<redacted>` on the expected and the
  * sent side and in a URL, and a secret that differs is reported as `differs (redacted)`.
  */
final class ScriptedBackend[F[_]] private (val monad: MonadError[F], steps: Vector[Step])
    extends Backend[F]:

  private val log = new AtomicReference(Vector.empty[SentRequest])
  private val first = new AtomicReference(Option.empty[ScriptMismatch])

  private val stub: Backend[F] =
    BackendStub[F](monad).whenAnyRequest.thenRespondF((request: GenericRequest[?, ?]) =>
      answer(request)
    )

  def sent: Vector[SentRequest] = log.get

  def remaining: Int = (steps.size - log.get.size).max(0)

  /** The first request that did not match its step, if any. */
  def firstMismatch: Option[ScriptMismatch] = first.get

  /** Rethrows the first mismatch, if any; else fails with [[ScriptMismatch]] when steps remain. */
  def assertExhausted(): Unit =
    first.get.foreach(e => throw e)
    val used = log.get.size
    if used < steps.size then
      throw new ScriptMismatch(
        s"${steps.size - used} of ${steps.size} steps not used; step ${used + 1} expects " +
          steps(used).expected.toVector.sorted
            .map((k, v) => s"$k=${Redaction.value(k, v)}")
            .mkString("&")
      )

  def send[T](request: GenericRequest[T, Any & Effect[F]]): F[Response[T]] = stub.send(request)

  def close(): F[Unit] = monad.unit(())

  private def answer(request: GenericRequest[?, ?]): F[Response[StubBody]] =
    val record = SentRequest.from(request)
    val index = log.updateAndGet(_ :+ record).size - 1
    steps.lift(index) match
      case None =>
        fail(
          new ScriptMismatch(
            s"request ${index + 1} is past the end of the script (${steps.size} steps): " +
              s"${record.method} ${Redaction.redactedUri(record.uri)} " +
              s"${Redaction.redactedParams(record.params).toString}"
          )
        )
      case Some(step) if step.expected != record.params =>
        fail(mismatch(index + 1, step, record))
      case Some(step) =>
        step.reply match
          case Reply.Respond(code, body, headers) =>
            val response = ResponseStub.adjust(
              body,
              StatusCode(code),
              headers.map((name, value) => Header(name, value)).toList
            )
            monad.unit(response.copy(request = request.onlyMetadata))
          case Reply.Fail(error) => monad.error(error)

  private def fail[T](error: ScriptMismatch): F[T] =
    first.compareAndSet(None, Some(error))
    monad.error(error)

  private def mismatch(number: Int, step: Step, record: SentRequest): ScriptMismatch =
    val expected = step.expected
    val actual = record.params
    val keys = (expected.keySet ++ actual.keySet).filter(k => expected.get(k) != actual.get(k))
    def show(k: String, value: Option[String]) =
      value.fold("absent")(v => if Redaction.isSecret(k) then Redaction.Redacted else s"\"$v\"")
    val lines = keys.toVector.sorted.map { k =>
      val line = s"  $k: expected ${show(k, expected.get(k))}, sent ${show(k, actual.get(k))}"
      if Redaction.isSecret(k) && expected.contains(k) && actual.contains(k) then
        s"$line; differs (redacted)"
      else line
    }
    new ScriptMismatch(
      (s"step $number: the parameters differ at ${keys.toVector.sorted.mkString(", ")}" +:
        lines :+ s"  request: ${record.method} ${Redaction.redactedUri(record.uri)}").mkString("\n")
    )

object ScriptedBackend:
  def apply[F[_]](monad: MonadError[F])(steps: Step*): ScriptedBackend[F] =
    new ScriptedBackend(monad, steps.toVector)

  def sync(steps: Step*): ScriptedBackend[Identity] = apply(IdentityMonad)(steps*)

  def future(steps: Step*)(using ExecutionContext): ScriptedBackend[Future] =
    apply(new FutureMonad())(steps*)
