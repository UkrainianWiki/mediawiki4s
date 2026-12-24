package ua.org.wikimedia.mediawiki4s.dumps

import java.io.InputStream
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

import scala.annotation.tailrec
import scala.concurrent.duration.*

import sttp.client4.*
import sttp.model.{HeaderNames, StatusCode, Uri}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.{HttpError, UserAgent}

/** Sends requests to Wikimedia's dumps and analytics services, one attempt after another: a busy or
  * failing server (429, 5xx) and a broken connection are tried again, after the server's
  * `Retry-After` or a growing wait. `pause` waits; tests replace it.
  */
final class Http(backend: Backend[Identity], userAgent: UserAgent, pause: FiniteDuration => Unit):
  import Http.*

  /** The User-Agent of `MEDIAWIKI4S_USER_AGENT` ([[UserAgent.fromEnv]]), waiting with a sleep. */
  def this(backend: Backend[Identity]) =
    this(backend, UserAgent.fromEnv, wait => Thread.sleep(wait.toMillis))

  /** The answer with at most `limit` bytes of its body; what is longer is not downloaded. */
  private[mediawiki4s] def get(
      uri: Uri,
      headers: Map[String, String],
      limit: Int
  ): Response[Array[Byte]] =
    val body = asInputStreamAlways(_.readNBytes(limit))
    send(basicRequest.get(uri).headers(headers).response(body), 1, Always)

  private[mediawiki4s] def head(uri: Uri): Response[Array[Byte]] =
    send(basicRequest.head(uri).response(asByteArrayAlways), 1, Always)

  /** The answer, its body given to `use` as it arrives when the server answers with success (`Left`
    * of the body's text otherwise). A failure before `use` starts is tried again as any request is;
    * once `use` has started, a broken connection is thrown and nothing is sent again, so `use`
    * reads the body once.
    */
  private[mediawiki4s] def stream[A](uri: Uri)(use: InputStream => A): Response[Either[String, A]] =
    stream(uri, Map.empty[String, String])(use)

  /** [[stream]] with `headers` on the request. */
  private[mediawiki4s] def stream[A](uri: Uri, headers: Map[String, String])(
      use: InputStream => A
  ): Response[Either[String, A]] =
    val started = AtomicBoolean(false)
    val body = asInputStream { in =>
      started.set(true)
      use(in)
    }
    send(basicRequest.get(uri).headers(headers).response(body), 1, () => !started.get)

  @tailrec
  private def send[T](request: Request[T], attempt: Int, again: () => Boolean): Response[T] =
    val answer =
      try
        Right(
          request
            .header(HeaderNames.UserAgent, userAgent.value, DuplicateHeaderBehavior.Replace)
            .send(backend)
        )
      catch case e: SttpClientException if !interrupted(e) && again() => Left(e)
    answer match
      case Right(response) if !isBusy(response.code) => response
      case Right(response) if attempt >= Attempts    => response
      case Left(e) if attempt >= Attempts            => throw e
      case Right(response)                           =>
        pause(retryAfter(response).getOrElse(backoff(attempt)))
        send(request, attempt + 1, again)
      case Left(_) =>
        pause(backoff(attempt))
        send(request, attempt + 1, again)

object Http:
  private val Attempts = 6
  private val FirstWait = 2.seconds
  private val LongestWait = 2.minutes

  private def isBusy(code: StatusCode): Boolean =
    code == StatusCode.TooManyRequests || code.isServerError

  private def backoff(attempt: Int): FiniteDuration = FirstWait * (1L << (attempt - 1))

  private def retryAfter(response: Response[?]): Option[FiniteDuration] =
    response
      .header(HeaderNames.RetryAfter)
      .flatMap(HttpError.parseRetryAfter(_, Instant.now()))
      .map(_.min(LongestWait))

  /** Every failure may be tried again. */
  private val Always: () => Boolean = () => true

  /** Whether `error` came of an interrupt, or the thread is being interrupted. */
  private[mediawiki4s] def interrupted(error: Throwable): Boolean =
    Thread.currentThread.isInterrupted ||
      Iterator
        .iterate(Option(error))(_.flatMap(e => Option(e.getCause)))
        .takeWhile(_.isDefined)
        .flatten
        .exists(_.isInstanceOf[InterruptedException])
