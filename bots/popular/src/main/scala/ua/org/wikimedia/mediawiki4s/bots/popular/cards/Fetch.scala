package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.io.IOException

import sttp.client4.*
import sttp.model.{HeaderNames, Uri}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent

/** A file from an address: a font, a logo. */
trait Fetch:
  def bytes(uri: Uri): Array[Byte]

/** One GET with the User-Agent; an answer that is not a success, or longer than [[MaxBytes]],
  * throws `IOException` naming the address.
  */
final class HttpFetch(backend: Backend[Identity], userAgent: UserAgent) extends Fetch:
  import HttpFetch.MaxBytes

  def bytes(uri: Uri): Array[Byte] =
    val response = basicRequest
      .get(uri)
      .header(HeaderNames.UserAgent, userAgent.value, DuplicateHeaderBehavior.Replace)
      .response(asInputStreamAlways(_.readNBytes(MaxBytes + 1)))
      .send(backend)
    if !response.code.isSuccess then
      throw IOException(s"${uri.toString} answered ${response.code.code.toString}")
    if response.body.length > MaxBytes then
      throw IOException(s"${uri.toString} is longer than ${MaxBytes.toString} bytes")
    response.body

object HttpFetch:
  /** A font or a logo is far smaller. */
  val MaxBytes: Int = 4 * 1024 * 1024
