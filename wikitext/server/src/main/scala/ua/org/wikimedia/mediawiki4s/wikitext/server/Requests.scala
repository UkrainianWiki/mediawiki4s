package ua.org.wikimedia.mediawiki4s.wikitext.server

import java.net.URI

import scala.util.Try
import scala.util.control.NonFatal

import com.sun.net.httpserver.HttpExchange
import ua.org.wikimedia.mediawiki4s.WikiError
import ua.org.wikimedia.mediawiki4s.wikitext.api.ApiAnswer

import HttpQuestion.Params
import Workers.NotDone

/** What a client sent. `body` is read when it is asked for, no further than to the byte after the
  * most that are taken.
  */
final private[server] class Asked(
    val method: String,
    val path: String,
    val query: Option[String],
    val header: String => Option[String],
    val body: () => Array[Byte]
)

private[server] object Asked:
  def of(exchange: HttpExchange): Asked =
    val address = exchange.getRequestURI
    Asked(
      exchange.getRequestMethod,
      address.getPath,
      Option(address.getRawQuery),
      name => Option(exchange.getRequestHeaders.getFirst(name)),
      () => exchange.getRequestBody.readNBytes(ApiServer.MostBody + 1)
    )

final private[server] case class Reply(
    status: Int,
    headers: Vector[(String, String)],
    body: String
)

/** Checks the requests of a server and answers those that pass. */
final private[server] class Requests(
    answers: Answers,
    workers: Workers,
    options: ServerOptions,
    port: Int,
    failed: Throwable => Unit
):

  import Requests.*

  def answer(asked: Asked): Reply =
    val origin = asked.header("Origin")
    val checked =
      for
        _ <- Either.cond(isOwn(asked.header("Host")), (), refused(Misdirected, "wrong host"))
        _ <- Either.cond(asked.path.endsWith("/api.php"), (), refused(NotFound, "not found"))
        _ <- origin
          .filterNot(isAllowed)
          .map(_ => refused(Forbidden, "pages of this site are not answered"))
          .toLeft(())
        reply <- byMethod(asked)
      yield reply.copy(headers = reply.headers ++ origin.fold(Vector.empty)(toOther(asked, _)))
    val reply = checked.merge
    reply.copy(headers = reply.headers ++ Always)

  private def byMethod(asked: Asked): Either[Reply, Reply] = asked.method match
    case "GET" | "HEAD" => paramsOf(asked).map(answered)
    case "POST"         =>
      for
        ofQuery <- paramsOf(asked)
        ofBody <- bodyOf(asked)
      // PHP lets those of the body win, and of several the last counts.
      yield answered(ofQuery ++ ofBody)
    case "OPTIONS" => Right(Reply(NoContent, Vector("Allow" -> Methods), ""))
    case _ => Left(refused(NotAllowed, "not allowed").copy(headers = Vector("Allow" -> Methods)))

  private def paramsOf(asked: Asked): Either[Reply, Params] =
    HttpQuestion.form(asked.query.getOrElse("")).toRight(refused(BadRequest, "bad address"))

  private def bodyOf(asked: Asked): Either[Reply, Params] =
    val kind = asked.header("Content-Type").getOrElse("")
    val isForm = Forms.exists(kind.trim.toLowerCase.startsWith)
    for
      _ <- Either.cond(isForm, (), refused(OtherType, "a form is expected"))
      bytes = asked.body()
      _ <- Either.cond(
        bytes.length <= ApiServer.MostBody,
        (),
        refused(TooLarge, s"at most ${ApiServer.MostBody} bytes are taken")
      )
      params <- HttpQuestion.body(kind, bytes).toRight(refused(BadRequest, "bad form"))
    yield params

  private def answered(params: Params): Reply =
    try replyOf(workers.run(() => answers.answer(params)).fold(notDone(params, _), identity))
    catch
      // An error in the form of the API needs what the wiki tells of itself.
      case NonFatal(error) =>
        tell(error)
        refused(BadGateway, "the wiki that has the pages did not answer")

  private def notDone(params: Params, why: NotDone): ApiAnswer = why match
    case NotDone.TooMany =>
      val text = "A concurrency limit has been exceeded. Please wait for each request to " +
        "return before submitting the next."
      answers.refusal(params, "concurrency-limit", text)
    case NotDone.TooLong =>
      val text = s"The page was not made within ${options.within.toSeconds} seconds."
      answers.refusal(params, "mediawiki4s-timeout", text)
    case NotDone.Failed(error) =>
      tell(error)
      error match
        case _: WikiError =>
          val text = "The wiki that has the pages did not answer as expected."
          answers.refusal(params, "mediawiki4s-wiki-failed", text)
        case _ =>
          val name = error.getClass.getSimpleName
          answers.refusal(params, s"internal_api_error_$name", s"Exception caught: $name")

  private def tell(error: Throwable): Unit =
    try failed(error)
    catch case NonFatal(_) => ()

  private def isOwn(host: Option[String]): Boolean =
    host.exists(name => options.hosts(nameOf(name)))

  private def isAllowed(origin: String): Boolean =
    options.origins.allow(origin) || isSame(origin)

  /** Whether `origin` is this server itself. */
  private def isSame(origin: String): Boolean =
    Try(URI(origin)).toOption.exists: from =>
      from.getScheme == "http" && from.getPort == port && Option(from.getHost).exists(options.hosts)

  /** What tells a browser that a page of `origin` may read the answer. */
  private def toOther(asked: Asked, origin: String): Vector[(String, String)] =
    val named = options.origins match
      case Origins.All     => Vector("Access-Control-Allow-Origin" -> "*")
      case Origins.Only(_) =>
        Vector("Access-Control-Allow-Origin" -> origin, "Vary" -> "Origin")
    val more =
      if asked.method != "OPTIONS" then Vector("Access-Control-Expose-Headers" -> ErrorHeader)
      else
        val headers = asked.header("Access-Control-Request-Headers")
        val isLocal = asked.header("Access-Control-Request-Private-Network").contains("true")
        Vector("Access-Control-Allow-Methods" -> Methods) ++
          headers.map("Access-Control-Allow-Headers" -> _) ++
          Option.when(isLocal)("Access-Control-Allow-Private-Network" -> "true")
    named ++ more

private[server] object Requests:

  private val Ok = 200
  private val NoContent = 204
  private val BadRequest = 400
  private val Forbidden = 403
  private val NotFound = 404
  private val NotAllowed = 405
  private val TooLarge = 413
  private val OtherType = 415
  private val Misdirected = 421
  private val BadGateway = 502

  private val Methods = "POST, GET, HEAD"
  private val Forms = Vector("application/x-www-form-urlencoded", "multipart/form-data")
  private val ErrorHeader = "MediaWiki-API-Error"
  private val Always = Vector(
    "Cache-Control" -> "private, must-revalidate, max-age=0",
    "X-Content-Type-Options" -> "nosniff"
  )

  private def replyOf(answer: ApiAnswer): Reply =
    val headers = Vector("Content-Type" -> "application/json; charset=utf-8") ++
      answer.errorCode.map(ErrorHeader -> _)
    Reply(Ok, headers, answer.json.render())

  private def refused(status: Int, why: String): Reply =
    Reply(status, Vector("Content-Type" -> "text/plain; charset=utf-8"), s"$why\n")

  /** A `Host` without its port. */
  private def nameOf(host: String): String =
    if host.startsWith("[") then host.takeWhile(_ != ']') + "]" else host.takeWhile(_ != ':')
