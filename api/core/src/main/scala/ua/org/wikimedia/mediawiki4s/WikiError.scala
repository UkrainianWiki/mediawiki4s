package ua.org.wikimedia.mediawiki4s

import java.time.format.DateTimeFormatter
import java.time.{Duration, Instant}

import scala.concurrent.duration.{FiniteDuration, SECONDS}
import scala.util.Try

/** A warning or further error reported by the API. */
final case class ApiMessage(code: String, text: String, module: Option[String], data: ujson.Value)

/** Everything the request pipeline can fail with. */
sealed abstract class WikiError(message: String) extends RuntimeException(message)

/** The one open case: an error that belongs to one binding's action and lives with the binding (for
  * example `EditError`). Everything else the pipeline fails with is closed.
  */
abstract class ModuleError(message: String) extends WikiError(message)

/** An error reported by the MediaWiki API in the response body: the first error of the answer, with
  * the rest in `others`.
  */
final case class ApiError(
    code: String,
    info: String,
    module: Option[String] = None,
    data: ujson.Value = ujson.Null,
    others: List[ApiMessage] = Nil
) extends WikiError(s"$code: $info")

final case class HttpError(status: Int, retryAfter: Option[FiniteDuration], body: String)
    extends WikiError(s"HTTP $status")

object HttpError:

  /** Reads a `Retry-After` value: delta-seconds or an HTTP date; a past date gives zero. */
  def parseRetryAfter(value: String, now: Instant): Option[FiniteDuration] =
    val text = value.trim
    if text.nonEmpty && text.forall(_.isDigit) then
      Try(FiniteDuration(text.toLong, SECONDS)).toOption
    else
      Try(Instant.from(DateTimeFormatter.RFC_1123_DATE_TIME.parse(text))).toOption.map { at =>
        val seconds = Duration.between(now, at).getSeconds
        FiniteDuration(math.max(seconds, 0L), SECONDS)
      }

final case class DecodeError(detail: String, cause: Throwable) extends WikiError(detail):
  initCause(cause)

final case class RetriesExhausted(attempts: Int, last: Throwable)
    extends WikiError(s"gave up after $attempts attempts"):
  initCause(last)

/** A login the wiki refused: `result` is its result code (`Failed`, `NeedToken`, `Aborted`, ...)
  * and `reason` its explanation. Neither the password nor the login token is kept.
  */
final case class LoginFailed(result: String, reason: Option[String])
    extends WikiError(s"login failed: $result${reason.fold("")(": " + _)}")
