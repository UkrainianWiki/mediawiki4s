package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.io.InputStream
import java.util.concurrent.{ExecutionException, FutureTask, TimeUnit, TimeoutException}

import scala.concurrent.duration.{DurationInt, FiniteDuration}

import sttp.client4.*
import sttp.model.{HeaderNames, Uri}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent

/** A file from an address: a font, a logo. */
trait Fetch:
  def bytes(uri: Uri): Array[Byte]

/** One GET with the User-Agent; an answer that is not a success, longer than [[MaxBytes]] or whose
  * body has not come whole within `deadline` throws `IOException` naming the address.
  *
  * The backend's read timeout ends when the headers have come, so the body is read on a thread of
  * its own and waited for; at the deadline that thread is interrupted, which ends a read the JDK's
  * client blocks.
  */
final class HttpFetch(backend: Backend[Identity], userAgent: UserAgent, deadline: FiniteDuration)
    extends Fetch:
  import HttpFetch.MaxBytes

  def this(backend: Backend[Identity], userAgent: UserAgent) =
    this(backend, userAgent, HttpFetch.Deadline)

  def bytes(uri: Uri): Array[Byte] =
    val response =
      try
        basicRequest
          .get(uri)
          .header(HeaderNames.UserAgent, userAgent.value, DuplicateHeaderBehavior.Replace)
          .response(asInputStreamAlways(within(uri, _)))
          .send(backend)
      catch
        case failed: SttpClientException =>
          failed.getCause match
            case ours: CardsFailure => throw ours
            case _                  => throw failed
    if !response.code.isSuccess then
      throw CardsFailure(s"${uri.toString} answered ${response.code.code.toString}")
    if response.body.length > MaxBytes then
      throw CardsFailure(s"${uri.toString} is longer than ${MaxBytes.toString} bytes")
    response.body

  private def within(uri: Uri, stream: InputStream): Array[Byte] =
    val reading = FutureTask(() => stream.readNBytes(MaxBytes + 1))
    Thread.ofVirtual.start(reading)
    try reading.get(deadline.toMillis, TimeUnit.MILLISECONDS)
    catch
      case _: TimeoutException =>
        reading.cancel(true)
        throw CardsFailure(s"${uri.toString} did not answer whole within ${deadline.toString}")
      case failed: ExecutionException => throw Option(failed.getCause).getOrElse(failed)

object HttpFetch:
  /** A font or a logo comes in seconds; a body still coming after this has stalled. */
  val Deadline: FiniteDuration = 1.minute

  /** A font or a logo is far smaller. */
  val MaxBytes: Int = 4 * 1024 * 1024
