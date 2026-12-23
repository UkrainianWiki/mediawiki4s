package ua.org.wikimedia.mediawiki4s.dumps

import java.time.Instant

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
    send(basicRequest.get(uri).headers(headers).response(body), 1)

  private[mediawiki4s] def head(uri: Uri): Response[Array[Byte]] =
    send(basicRequest.head(uri).response(asByteArrayAlways), 1)

  @tailrec
  private def send(request: Request[Array[Byte]], attempt: Int): Response[Array[Byte]] =
    val answer =
      try
        Right(
          request
            .header(HeaderNames.UserAgent, userAgent.value, DuplicateHeaderBehavior.Replace)
            .send(backend)
        )
      catch case e: SttpClientException if !interrupted(e) => Left(e)
    answer match
      case Right(response) if !isBusy(response.code) => response
      case Right(response) if attempt >= Attempts    => response
      case Left(e) if attempt >= Attempts            => throw e
      case Right(response)                           =>
        pause(retryAfter(response).getOrElse(backoff(attempt)))
        send(request, attempt + 1)
      case Left(_) =>
        pause(backoff(attempt))
        send(request, attempt + 1)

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

  private def interrupted(error: Throwable): Boolean =
    Thread.currentThread.isInterrupted ||
      Iterator
        .iterate(Option(error))(_.flatMap(e => Option(e.getCause)))
        .takeWhile(_.isDefined)
        .flatten
        .exists(_.isInstanceOf[InterruptedException])
