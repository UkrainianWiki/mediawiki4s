package ua.org.wikimedia.mediawiki4s.api

import java.net.ConnectException
import java.net.MalformedURLException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.URISyntaxException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.net.http.HttpConnectTimeoutException
import java.nio.channels.ClosedByInterruptException
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.Locale

import scala.annotation.tailrec
import scala.concurrent.duration.*
import scala.util.Try

import sttp.client4.Backend
import sttp.client4.Request
import sttp.client4.Response
import sttp.client4.SttpClientException
import sttp.client4.asStringAlways
import sttp.client4.basicRequest
import sttp.client4.multipart
import sttp.model.HeaderNames
import sttp.model.StatusCode
import sttp.model.Uri
import sttp.monad.MonadError
import sttp.monad.syntax.*
import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.ApiMessage
import ua.org.wikimedia.mediawiki4s.DecodeError
import ua.org.wikimedia.mediawiki4s.HttpError
import ua.org.wikimedia.mediawiki4s.RetriesExhausted
import ua.org.wikimedia.mediawiki4s.WikiConfig
import ua.org.wikimedia.mediawiki4s.WikiError
import ua.org.wikimedia.mediawiki4s.api.ParamValue.*
import ua.org.wikimedia.mediawiki4s.session.CookieJar

private[mediawiki4s] object Pipeline:

  /** Actions that never carry `maxlag`. */
  val NoMaxLagActions: Set[String] = Set("paraminfo", "login", "clientlogin", "logout")

  /** Actions MediaWiki runs as write-mode modules, so a POST of them never carries
    * `Promise-Non-Write-API-Action`, which MediaWiki would refuse with `promised-nonwrite-api`.
    */
  val SessionActions: Set[String] = Set("login", "clientlogin", "logout")

  /** The top-level key of the answer a dry run gives instead of sending a write; the server never
    * sends it.
    */
  val DryRunKey: String = "mediawiki4s-dryrun"

  /** The answer to a write a dry run did not send: `{"mediawiki4s-dryrun":{"action":…}}`, without
    * warnings or continuation and complete. It names the action only, never a parameter value.
    */
  def dryRunResponse(request: ApiRequest): ApiResponse =
    ApiResponse(ujson.Obj(DryRunKey -> ujson.Obj("action" -> request.action)), Nil, None, true)

  /** Whether the response is the marker of `dryRunResponse` rather than an answer of the server
    * (`ApiResponse.isDryRun`).
    */
  def isDryRun(response: ApiResponse): Boolean = response.isDryRun

  /** The longest URL-encoded form that is still sent as a GET. */
  val MaxGetBytes: Int = 2000

  enum Transport:
    case Get, PostForm, PostMultipart

  private val Separator = '\u001f'

  private val TooManyRequests: Int = StatusCode.TooManyRequests.code

  private val MillisPerSecond: Int = 1000

  private val FixedNames: Set[String] =
    Set("action", "format", "formatversion", "errorformat", "maxlag")

  def encodeValue(value: ParamValue): String = value match
    case Single(v) => v
    case Flag      => ""
    case Multi(vs) =>
      if vs.exists(_.indexOf(Separator) >= 0) then
        throw new IllegalArgumentException("a multi-value must not contain U+001F")
      else if vs.exists(_.contains("|")) then vs.map(Separator.toString + _).mkString
      else vs.mkString("|")

  private def isMetaOnly(request: ApiRequest): Boolean =
    val names = request.params.toMap.keySet
    request.action == "query" && names("meta") && !Seq("prop", "list", "generator").exists(names)

  def fixedParams(request: ApiRequest, config: WikiConfig): Vector[(String, ParamValue)] =
    val base = Vector[(String, ParamValue)](
      "format" -> Single("json"),
      "formatversion" -> Single("2"),
      "errorformat" -> Single("plaintext")
    )
    config.maxLag match
      case Some(n) if !NoMaxLagActions(request.action) && !isMetaOnly(request) =>
        base :+ ("maxlag" -> Single(n.toString))
      case _ => base

  /** `action` first, then the caller's parameters, then the fixed ones, and a parameter named
    * `token` last of all, so that a body cut short cannot carry a valid token.
    */
  def encode(request: ApiRequest, config: WikiConfig): Vector[(String, String)] =
    request.token.foreach { t =>
      if !hasToken(request) then
        throw new IllegalArgumentException(s"token type '$t' is not resolved yet")
    }
    val (token, caller) =
      request.params
        .filterNot((name, _) => FixedNames(name))
        .partition((name, _) => name == "token")
    ("action" -> request.action) +:
      (caller ++ fixedParams(request, config) ++ token).map((name, value) =>
        name -> encodeValue(value)
      )

  /** Multipart with files; a form POST for `post`, a write, a token type, any parameter that can
    * hold a secret (`ApiRequest.isSecret`: `token`, `lgpassword`, `logintoken`, `retype`, …) or a
    * long query; else GET. So a login or an account request built by hand never puts a password or
    * a token in a URL, where an exception message or a server log would show it. Such a POST
    * carries `Promise-Non-Write-API-Action` unless it is a write or a session action
    * (`SessionActions`), like any other read sent as a POST.
    */
  def transport(request: ApiRequest, encoded: Vector[(String, String)]): Transport =
    if request.files.nonEmpty then Transport.PostMultipart
    else if request.post || request.write || request.token.isDefined ||
      request.params.exists((name, _) => ApiRequest.isSecret(name)) ||
      urlEncodedLength(encoded) > MaxGetBytes
    then Transport.PostForm
    else Transport.Get

  private def hasToken(request: ApiRequest): Boolean =
    request.params.exists((name, _) => name == "token")

  /** Refuses a request with two parameters named `token`, naming no value. */
  def requireOneToken(request: ApiRequest): Unit =
    if request.params.count((name, _) => name == "token") > 1 then
      throw new IllegalArgumentException("a request must not carry two parameters named token")

  private def urlEncodedLength(encoded: Vector[(String, String)]): Int =
    def enc(s: String) = URLEncoder.encode(s, StandardCharsets.UTF_8)
    encoded.map((k, v) => s"${enc(k)}=${enc(v)}").mkString("&").length

  /** One message object of an `errors` or `warnings` array, or of a module's answer: a missing
    * `code` or `text` reads as `""`.
    */
  def message(value: ujson.Value): ApiMessage =
    ApiMessage(
      value.obj.get("code").flatMap(_.strOpt).getOrElse(""),
      value.obj.get("text").flatMap(_.strOpt).getOrElse(""),
      value.obj.get("module").flatMap(_.strOpt),
      value.obj.getOrElse("data", ujson.Null)
    )

  /** The messages of an `errors` or `warnings` array (or of a list of messages inside a module's
    * answer, such as `action=move`'s `talkmove-errors`): none for anything that is not an array.
    */
  def messages(value: Option[ujson.Value]): List[ApiMessage] = value match
    case Some(ujson.Arr(items)) => items.iterator.filter(_.objOpt.isDefined).map(message).toList
    case _                      => Nil

  /** Turns an HTTP answer into a response or the error it carries. */
  def decode(
      status: Int,
      retryAfter: Option[String],
      body: String,
      now: Instant
  ): Either[WikiError, ApiResponse] =
    if !StatusCode(status).isSuccess then
      Left(HttpError(status, retryAfter.flatMap(HttpError.parseRetryAfter(_, now)), body))
    else
      Try(ujson.read(body)).toEither match
        case Left(cause)            => Left(DecodeError("the response is not JSON", cause))
        case Right(json: ujson.Obj) => Right(json).flatMap(fromObject)
        case Right(_)               =>
          Left(DecodeError("the response is not a JSON object", new IllegalArgumentException(body)))

  private def fromObject(json: ujson.Obj): Either[WikiError, ApiResponse] =
    val errors = messages(json.value.get("errors"))
    val legacy = json.value.get("error").flatMap(_.objOpt)
    errors match
      case first :: rest =>
        Left(ApiError(first.code, first.text, first.module, first.data, rest))
      case Nil if legacy.isDefined =>
        val e = legacy.get
        Left(
          ApiError(
            e.get("code").flatMap(_.strOpt).getOrElse(""),
            e.get("info").flatMap(_.strOpt).getOrElse("")
          )
        )
      case Nil =>
        Right(
          ApiResponse(
            json,
            messages(json.value.get("warnings")),
            json.value.get("continue").flatMap(_.objOpt).map(o => Continuation.fromJson(o)),
            json.value.get("batchcomplete").contains(ujson.True)
          )
        )

  /** Codes by which the server refused a request; retried for reads and writes alike. */
  val RefusedCodes: Set[String] = Set("maxlag", "readonly", "ratelimited")

  /** The wait before the next attempt, or `None` when the failure is final. A write is retried only
    * when the server refused it or the connection was never made (judged by the transport
    * exception's cause), because any other failure may have reached the wiki. A failure that an
    * interrupt caused ([[interrupted]]) is final: the caller is being cancelled.
    */
  def retryDelay(
      policy: RetryPolicy,
      write: Boolean,
      failure: Throwable,
      retryAfter: Option[FiniteDuration],
      failedAttempts: Int
  ): Option[FiniteDuration] =
    val retryable = failure match
      case f if interrupted(f)                          => false
      case HttpError(TooManyRequests, _, _)             => true
      case e: ApiError if RefusedCodes(e.code)          => true
      case e: SttpClientException if failedToConnect(e) => true
      case _ if write                                   => false
      case HttpError(status, _, _)                      => StatusCode(status).isServerError
      case e: SttpClientException                       => !unbuildable(e)
      case _: DecodeError                               => true
      case e: ApiError => e.code.startsWith("internal_api_error_DB")
      case _           => false
    Option.when(retryable) {
      val wait = retryAfter.fold(policy.backoff(failedAttempts))(_ min policy.maxDelay)
      failure match
        case e: ApiError if e.code == "maxlag" => wait max policy.lagFloor
        case _                                 => wait
    }

  /** Whether the failure's cause chain holds an interrupt: an `InterruptedException` or a
    * `ClosedByInterruptException`. An `InterruptedIOException` alone is not one: it is also how a
    * socket timeout and OkHttp's call timeout are typed, and a read that an interrupt ended keeps
    * the thread's interrupt flag set, which the retry loop checks.
    */
  private[api] def interrupted(failure: Throwable): Boolean =
    @tailrec def go(current: Option[Throwable], seen: Set[Throwable]): Boolean =
      current match
        case None                                => false
        case Some(c) if seen(c)                  => false
        case Some(_: InterruptedException)       => true
        case Some(_: ClosedByInterruptException) => true
        case Some(c)                             => go(Option(c.getCause), seen + c)
    go(Option(failure), Set.empty)

  /** Whether the failure ends a call that is being cancelled: an interrupt caused it
    * ([[interrupted]]), or, on a runtime that cancels by interrupt
    * ([[ApiRuntime.cancelsByInterrupt]]), it came while the thread's interrupt flag is set. Such a
    * failure belongs to its caller only: it is neither retried nor shared with other callers.
    */
  private[mediawiki4s] def cancelled(runtime: ApiRuntime[?], failure: Throwable): Boolean =
    interrupted(failure) || runtime.cancelsByInterrupt && Thread.currentThread().isInterrupted

  /** The line logged before a retry wait: the action, the reason (an HTTP status, an API error code
    * or an exception class), the wait and the attempt that failed. It carries no parameter value
    * and no message text, which may hold one.
    */
  def retryNotice(
      action: String,
      failure: Throwable,
      delay: FiniteDuration,
      attempt: Int,
      maxAttempts: Int
  ): String =
    s"$action: attempt $attempt of $maxAttempts failed with ${reason(failure)}; " +
      s"retrying in ${seconds(delay)} s"

  private def reason(failure: Throwable): String = failure match
    case HttpError(status, _, _) => s"HTTP $status"
    case e: ApiError             => s"API error ${e.code}"
    case e: SttpClientException  =>
      Option(e.cause).fold(e.getClass.getName)(c =>
        s"${e.getClass.getName} (${c.getClass.getName})"
      )
    case e => e.getClass.getName

  private def seconds(delay: FiniteDuration): String =
    if delay.toMillis % MillisPerSecond == 0 then delay.toSeconds.toString
    else (BigDecimal(delay.toMillis) / MillisPerSecond).bigDecimal.stripTrailingZeros.toPlainString

  /** Logs `retryNotice` at level `INFO` through the logger of `WikiConfig.logWarning`. */
  private def logRetry(notice: String): Unit =
    System.getLogger(WikiConfig.LoggerName).log(System.Logger.Level.INFO, notice)

  /** Whether the request never left: sttp also files a protocol error, which may come after the
    * request was sent, under `ConnectException`, so the cause decides.
    */
  private def failedToConnect(e: SttpClientException): Boolean = e.cause match
    case _: ConnectException | _: UnknownHostException | _: NoRouteToHostException |
        _: PortUnreachableException | _: HttpConnectTimeoutException =>
      true
    case _ => false

  /** A request sttp could not build fails the same way every time. */
  private def unbuildable(e: SttpClientException): Boolean = e.cause match
    case _: MalformedURLException | _: URISyntaxException => true
    case _                                                => false

  /** The warning given once when a Wikimedia wiki is asked without an operator contact. */
  val ContactWarning: ApiMessage = ApiMessage(
    "mediawiki4s-user-agent-contact",
    "The User-Agent names no operator contact, which the Wikimedia User-Agent policy asks for; " +
      "set MEDIAWIKI4S_USER_AGENT to a text with a bot page or an address.",
    None,
    ujson.Null
  )

/** Sends requests of one wiki: one attempt after another until a response, a final failure or
  * `RetriesExhausted`, all inside a permit of the wiki's limiter; paced writes are also spaced by
  * `writeInterval`. Every attempt carries the wiki's cookies and, once set, its bearer token, and
  * every answer's `Set-Cookie` headers are stored, whatever its status, unless the cookie jar was
  * cleared after its request was sent. A request with a body is never redirected: a 3xx answer to
  * it fails with `HttpError`. On a `dryRun` configuration a write is not sent. Construction only
  * allocates.
  *
  * Permits: a read takes a permit of the main limiter around its attempts and their retry waits.
  * The single write permit is the wiki's write slot. A paced write first takes it, waits out
  * `writeInterval` since the end of the last write holding only that permit, then takes a main
  * permit around its attempts and their retry waits, and records the end of the write before it
  * gives the write permit back. [[withWriteSlot]] takes the slot and waits the same way, then runs
  * a whole read-then-write in it: its reads take main permits as any read does, and its writes
  * ([[Pacing.InSlot]]) take no second write permit. Nothing takes the write permit while it holds a
  * main permit, so the locks are always taken in one order, and a writer waiting for its interval
  * does not hold up reads.
  */
private[mediawiki4s] final class Pipeline[F[_]](
    config: WikiConfig,
    backend: Backend[F],
    runtime: ApiRuntime[F]
):
  import Pipeline.*

  /** A failed attempt and the `Retry-After` its response carried. */
  private type Failure = (Throwable, Option[FiniteDuration])

  private val monad: MonadError[F] = backend.monad
  private given MonadError[F] = monad
  private val limiter: Limiter[F] = runtime.unsafeLimiter(config.maxConcurrent)
  private val writeLimiter: Limiter[F] = runtime.unsafeLimiter(1)
  private val lastWrite: Cell[F, Option[FiniteDuration]] = runtime.unsafeCell(None)
  private val contactWarningDue: Cell[F, Boolean] = runtime.unsafeCell(
    config.endpoint.host.exists(WikiConfig.isWikimediaHost) && !config.userAgent.hasContact
  )

  /** The cookies of this wiki's endpoint, sent with every attempt. */
  val cookies: Cell[F, CookieJar] = runtime.unsafeCell(CookieJar.forEndpoint(config.endpoint))

  /** An OAuth 2 access token, sent as `Authorization: Bearer` with every attempt once set. */
  val bearer: Cell[F, Option[String]] = runtime.unsafeCell(None)

  /** Sends the request. A write is spaced from the other writes of this wiki as `pacing` says
    * ([[Pacing]]); for a read, `pacing` changes nothing. On a `dryRun` configuration a write is
    * passed to `config.onDryRun` and answered with `dryRunResponse`: nothing is encoded or sent, no
    * permit is taken and no time passes. A request with two parameters named `token` fails inside
    * `F` before anything else, a dry run included.
    */
  def run(request: ApiRequest, pacing: Pacing = Pacing.Paced): F[ApiResponse] =
    monad.suspend {
      requireOneToken(request)
      if request.write && config.dryRun then
        monad.map(monad.eval(config.onDryRun(request)))(_ => dryRunResponse(request))
      else
        val http = httpRequest(request, encode(request, config))
        def send: F[ApiResponse] = limiter.withPermit {
          monad.map(attempts(http, request.action, request.write)) { r =>
            r.warnings.foreach(config.onWarning)
            r
          }
        }
        // A def: on Identity a val would send before the write permit is taken.
        def spaced: F[ApiResponse] = monad.flatMap(untilInterval)(_ => recorded(send))
        monad.flatMap(warnAboutContact) { _ =>
          if !request.write then send
          else
            pacing match
              case Pacing.Paced     => writeLimiter.withPermit(spaced)
              case Pacing.InSlot(_) => spaced
              case Pacing.Unpaced   => send
        }
    }

  /** Runs `body` in the write slot: it takes the write permit, waits until `writeInterval` has
    * passed since the end of the last write, exactly as a paced write does, and then runs `body`
    * with [[Pacing.InSlot]], keeping the permit until `body` ends, however it ends (a success, a
    * failure, a cancellation). So `body` can read and then write with no wait between the two: its
    * first write goes out at once, and no other paced write or slot can come between. A write of
    * `body` sent again (a repair of the session) waits out the interval since the end of the one
    * before, as a paced write would. A slot that `body` does not use for a write leaves the time of
    * the last write as it was, so the next writer waits at most what remains of the interval after
    * the last real write. A wait that fails ends here: `body` does not run and nothing is recorded.
    *
    * Later writers queue behind the whole of `body`, its reads included; `body` must not take the
    * slot again (the write permit is not re-entrant). On a `dryRun` configuration `body` runs at
    * once with [[Pacing.Paced]]: no permit is taken, no time passes, and its writes are dry runs.
    */
  def withWriteSlot[A](body: Pacing => F[A]): F[A] =
    monad.suspend {
      if config.dryRun then body(Pacing.Paced)
      else
        writeLimiter.withPermit(
          monad.flatMap(untilInterval)(_ => body(Pacing.InSlot(new WriteSlot)))
        )
    }

  private def warnAboutContact: F[Unit] =
    monad.flatMap(contactWarningDue.modify(due => (false, due))) { due =>
      if due then monad.eval(config.onWarning(ContactWarning)) else monad.unit(())
    }

  private def httpRequest(
      request: ApiRequest,
      encoded: Vector[(String, String)]
  ): Request[String] =
    val base = basicRequest.header("User-Agent", config.userAgent.value).response(asStringAlways)
    val post =
      if request.write || SessionActions(request.action) then base
      else base.header("Promise-Non-Write-API-Action", "true")
    transport(request, encoded) match
      case Transport.Get      => base.get(config.endpoint.addParams(encoded*))
      case Transport.PostForm =>
        post.body(encoded, "utf-8").post(config.endpoint).followRedirects(false)
      case Transport.PostMultipart =>
        val (token, others) = encoded.partition((name, _) => name == "token")
        def text(pairs: Vector[(String, String)]) =
          pairs.map((name, value) => multipart(name, value))
        val files = request.files.map { f =>
          multipart(f.name, f.bytes).fileName(f.fileName).contentType(f.contentType)
        }
        post
          .multipartBody(text(others) ++ files ++ text(token))
          .post(config.endpoint)
          .followRedirects(false)

  /** Completes once `writeInterval` has passed since the previous write finished (at once when
    * there was none). Only a holder of the write permit calls it, so no write ends meanwhile; a
    * wait that fails ends there, and what follows it does not run.
    */
  private def untilInterval: F[Unit] =
    for
      now <- runtime.monotonic
      last <- lastWrite.get
      wait = last.fold(Duration.Zero)(_ + config.writeInterval - now)
      _ <- if wait > Duration.Zero then runtime.sleep(wait) else monad.unit(())
    yield ()

  /** Writes, and records when this write finished, whether it succeeded, failed or was cancelled.
    */
  private def recorded(write: => F[ApiResponse]): F[ApiResponse] =
    monad.ensure2(
      write,
      monad.flatMap(runtime.monotonic)(end => lastWrite.modify(_ => (Some(end), ())))
    )

  private def attempts(
      http: Request[String],
      action: String,
      write: Boolean
  ): F[ApiResponse] =
    val policy = config.retry
    runtime.loop(1) { attempt =>
      monad.flatMap(once(http)) {
        case Right(response)             => monad.unit(Right(response))
        case Left((failure, retryAfter)) =>
          retryDelay(policy, write, failure, retryAfter, attempt) match
            case None => monad.error(failure)
            // a failure while the thread is interrupted (a virtual thread's socket read
            // reports it as a transport failure and keeps the flag) is not retried, on a runtime
            // whose calls an interrupt cancels
            case Some(_) if cancelled(runtime, failure)   => monad.error(failure)
            case Some(_) if attempt >= policy.maxAttempts =>
              monad.error(RetriesExhausted(policy.maxAttempts, failure))
            case Some(wait) =>
              val notice = retryNotice(action, failure, wait, attempt, policy.maxAttempts)
              monad.flatMap(monad.eval(logRetry(notice))) { _ =>
                monad.map(runtime.sleep(wait))(_ => Left(attempt + 1))
              }
      }
    }

  /** One send with the session headers as they are now; the answer's cookies are stored before it
    * is judged, unless the jar was cleared since the attempt read it. A failure of the transport or
    * of the answer is returned for classification; an `Error` (such as a test's script mismatch) is
    * not caught.
    */
  private def once(http: Request[String]): F[Either[Failure, ApiResponse]] =
    for
      (request, epoch) <- withSession(http)
      sent <- monad.handleError(monad.map(backend.send(request))(Right(_))) { case e: Exception =>
        monad.unit(Left((e, None)))
      }: F[Either[Failure, Response[String]]]
      result <- sent match
        case Left(failure)   => monad.unit(Left(failure))
        case Right(response) =>
          monad.map(storeCookies(response, epoch)) { _ =>
            outcome(response, http.options.followRedirects)
          }
    yield result

  /** The attempt with the session headers, and the epoch of the jar its `Cookie` header came from:
    * the jar is read once per attempt.
    */
  private def withSession(http: Request[String]): F[(Request[String], Long)] =
    monad.flatMap(cookies.get) { jar =>
      monad.map(bearer.get) { token =>
        val withCookies = http.header(HeaderNames.Cookie, jar.header(Instant.now()))
        (withCookies.header(HeaderNames.Authorization, token.map(t => s"Bearer $t")), jar.epoch)
      }
    }

  /** Stores the answer's `Set-Cookie` values while the jar is still in `epoch`, the one its request
    * was sent in; after a clear they belong to a session that is gone and are dropped. Nothing is
    * stored either when the HTTP client followed a redirect to another host. Without a redirect the
    * answer is from the endpoint, whatever request metadata the backend attached to it.
    */
  private def storeCookies(response: Response[String], epoch: Long): F[Unit] =
    val setCookie = response.headers(HeaderNames.SetCookie)
    val elsewhere =
      response.history.nonEmpty && lowerHost(response.request.uri) != lowerHost(config.endpoint)
    if setCookie.isEmpty || elsewhere then monad.unit(())
    else
      val now = Instant.now()
      cookies.modify { jar =>
        (if jar.epoch == epoch then jar.updated(setCookie, now) else jar, ())
      }

  private def lowerHost(uri: Uri): Option[String] = uri.host.map(_.toLowerCase(Locale.ROOT))

  private def outcome(
      response: Response[String],
      followsRedirects: Boolean
  ): Either[Failure, ApiResponse] =
    val now = Instant.now()
    val retryAfter = response.header("Retry-After")
    if response.isRedirect && !followsRedirects then
      Left((HttpError(response.code.code, None, redirectNotFollowed(response)), None))
    else
      decode(response.code.code, retryAfter, response.body, now).left.map { error =>
        (error, retryAfter.flatMap(HttpError.parseRetryAfter(_, now)))
      }

  /** Names only the host of `Location`: its path or query may carry a token. */
  private def redirectNotFollowed(response: Response[String]): String =
    val target = response.header(HeaderNames.Location) match
      case None           => "no Location"
      case Some(location) =>
        Uri.parse(location.trim).toOption match
          case None      => "an unreadable Location"
          case Some(uri) => s"host ${uri.host.orElse(config.endpoint.host).getOrElse("")}"
    s"redirect to $target not followed: a request with a body is never redirected"
