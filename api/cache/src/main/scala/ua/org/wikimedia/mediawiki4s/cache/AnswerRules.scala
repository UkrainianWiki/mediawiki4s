package ua.org.wikimedia.mediawiki4s.cache

import java.util.Base64

import scala.util.{Success, Try}

import sttp.client4.caching.CachedResponse
import sttp.model.{Header, HeaderNames, MediaType, ResponseMetadata, StatusCode}

/** Which answers are kept, and what of them: the body, which is JSON, and nothing else. A kept
  * `Set-Cookie` would put an old session back, and the body is no longer packed as its headers say.
  */
private[cache] object AnswerRules:

  /** MediaWiki answers an error with the status 200 and names it here. */
  private val ErrorHeader = "MediaWiki-API-Error"

  private val Errors = Vector("errors", "error")

  private val Json = List(
    Header(HeaderNames.ContentType, s"${MediaType.ApplicationJson}; charset=utf-8")
  )

  def isKept(response: ResponseMetadata): Boolean =
    response.code == StatusCode.Ok && response.header(ErrorHeader).isEmpty &&
      response.contentType.exists(_.startsWith(MediaType.ApplicationJson.toString))

  /** Whether `body` is a whole answer that is no error. The header tells of most errors; an answer
    * that is cut, or an error without the header, would else be given to each of the retries.
    */
  def isWhole(body: Array[Byte]): Boolean =
    Try(ujson.read(body)).toOption
      .flatMap(_.objOpt)
      .exists(answer => !Errors.exists(answer.contains))

  // sttp's own form has the body in Base64, which packs badly.
  def packed(answer: CachedResponse): Array[Byte] = Base64.getDecoder.decode(answer.body)

  def unpacked(body: Array[Byte]): Try[CachedResponse] = Success(
    CachedResponse(Base64.getEncoder.encodeToString(body), StatusCode.Ok, "", Json)
  )
