package ua.org.wikimedia.mediawiki4s.cache

import java.net.URLDecoder
import java.nio.charset.StandardCharsets.UTF_8

import sttp.client4.{GenericRequest, NoBody, StringBody}
import sttp.model.{HeaderNames, Method, RequestMetadata}
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import upickle.default.write

/** A request whose answer may be kept: the address without the query, and the parameters. */
private[cache] final case class AskedRead(endpoint: String, params: Vector[(String, String)]):

  /** The same for the same question, whatever the order of its parameters and the lag it bears. */
  def key: Array[Byte] =
    val asked = params.filter((name, _) => name != AskedRead.MaxLag).sorted
    write((endpoint, asked)).getBytes(UTF_8)

private[cache] object AskedRead:

  private val MaxLag = "maxlag"

  /** The pipeline's mark of a read sent as a POST: no write and no login or logout has it. */
  private val ReadMark = "Promise-Non-Write-API-Action"

  /** The values of `meta` that tell of the session, not of the wiki; `tokens` is a secret's name.
    */
  private val OfSession = Set("userinfo", "authmanagerinfo")

  /** The list that is meant to be another one each time. */
  private val Random = "random"

  /** What separates the values of one parameter: `|`, or U+001F when a value holds a `|`. */
  private val Separators = Array('|', '\u001f')

  /** `None` for a request whose answer must not be kept. */
  def of(request: RequestMetadata): Option[AskedRead] = request match
    case sent: GenericRequest[?, ?] =>
      for
        body <- bodyOf(sent)
        read = AskedRead(
          sent.uri.copy(querySegments = Seq.empty).toString,
          sent.uri.params.toSeq.toVector ++ body
        )
        if mayBeKept(read, sent.header(HeaderNames.Authorization).isDefined)
      yield read
    case _ => None

  /** The parameters in the body of a read; `None` when it is not known to be one. */
  private def bodyOf(request: GenericRequest[?, ?]): Option[Vector[(String, String)]] =
    request.body match
      case NoBody if request.method == Method.GET => Some(Vector.empty)
      case StringBody(form, encoding, _)
          if request.method == Method.POST && request.header(ReadMark).isDefined =>
        Some(
          form.split('&').toVector.filter(_.nonEmpty).map { pair =>
            val (name, value) = pair.splitAt(pair.indexOf('=').max(0))
            URLDecoder.decode(name, encoding) -> URLDecoder.decode(value.drop(1), encoding)
          }
        )
      case _ => None

  /** An answer to an account is kept only when the request names the account, which is then in the
    * key.
    */
  private def mayBeKept(read: AskedRead, authorized: Boolean): Boolean =
    val names = read.params.map((name, _) => name).toSet
    def values(of: String*) =
      read.params.collect { case (name, value) if of.contains(name) => value.split(Separators) }
    val asked = values("action", "meta").flatten
    val ofAccount = authorized || names("assert")
    // An action or a `meta` value that names a token answers with one.
    names("action") && !(names ++ asked).exists(ApiRequest.isSecret) && !asked.exists(OfSession) &&
    !values("list", "generator").flatten.contains(Random) &&
    (!ofAccount || names("assertuser"))
