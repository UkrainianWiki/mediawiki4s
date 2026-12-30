package ua.org.wikimedia.mediawiki4s.wikitext.server

import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.{FutureTask, Semaphore, TimeUnit, TimeoutException}

import scala.concurrent.duration.*
import scala.util.Try
import scala.util.control.NonFatal

import org.eclipse.jetty.server.Request
import ua.org.wikimedia.mediawiki4s.WikiError
import ua.org.wikimedia.mediawiki4s.wikitext.api.ApiAnswer

import HttpQuestion.Params
import Workers.NotDone

/** What a client sent. `body` is read when it is asked for, no more bytes than it is asked for;
  * `None` when the client stops sending it.
  */
final private[server] class Asked(
    val method: String,
    val path: String,
    val query: Option[String],
    val header: String => Option[String],
    val body: Int => Option[Array[Byte]]
)

private[server] object Asked:
  def of(request: Request): Asked =
    Asked(
      request.getMethod,
      Request.getPathInContext(request),
      Option(request.getHttpURI.getQuery),
      name => Option(request.getHeaders.get(name)),
      bodyOf(request, _)
    )

  private def bodyOf(request: Request, most: Int): Option[Array[Byte]] =
    try
      val bytes = new Array[Byte](most)
      // Into an array: the other `readNBytes` asks once more for 0 bytes, for which Jetty waits.
      Some(bytes.take(Request.asInputStream(request).readNBytes(bytes, 0, most)))
    catch case late: IOException if late.getCause.isInstanceOf[TimeoutException] => None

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

  private val hosts = options.hosts.map(nameOf)

  /** A permit for each byte of a body that is held. */
  private val room = Semaphore(options.room)

  def answer(asked: Asked): Reply =
    val origin = asked.header("Origin")
    val checked =
      for
        _ <- Either.cond(isOwn(asked.header("Host")), (), refused(Misdirected, "wrong host"))
        _ <- Either.cond(asked.path.endsWith("/api.php"), (), refused(NotFound, "not found"))
        _ <- origin
          .filterNot(isAllowed)
          .map(_ => refused(Forbidden, NotThisSite))
          .toLeft(())
        _ <- Either.cond(origin.isDefined || !isOfOther(asked), (), refused(Forbidden, NotThisSite))
        reply <- byMethod(asked)
      yield reply.copy(headers = reply.headers ++ origin.fold(Vector.empty)(toOther(asked, _)))
    val reply = checked.merge
    reply.copy(headers = reply.headers ++ Always)

  private def byMethod(asked: Asked): Either[Reply, Reply] = asked.method match
    case "GET" | "HEAD" => paramsOf(asked).map(answered)
    case "POST"         =>
      holding(sizeOf(asked)):
        for
          ofQuery <- paramsOf(asked)
          ofBody <- bodyOf(asked)
        // PHP lets those of the body win, and of several the last counts.
        yield answered(ofQuery ++ ofBody)
    case "OPTIONS" => Right(Reply(NoContent, Vector("Allow" -> Methods), ""))
    case _ => Left(refused(NotAllowed, "not allowed").copy(headers = Vector("Allow" -> Methods)))

  /** The most bytes that the body of `asked` may have. */
  private def sizeOf(asked: Asked): Int =
    val most = ApiServer.MostBody + 1
    asked
      .header("Content-Length")
      .flatMap(_.toLongOption)
      .fold(if asked.header("Transfer-Encoding").isEmpty then 0 else most)(_.min(most).toInt)

  /** Does `work` while it holds room for `size` bytes, or refuses it when there is none. */
  private def holding(size: Int)(work: => Either[Reply, Reply]): Either[Reply, Reply] =
    if room.tryAcquire(size) then
      try work
      finally room.release(size)
    else Left(refused(Busy, "too much is being answered"))

  private def paramsOf(asked: Asked): Either[Reply, Params] =
    HttpQuestion.form(asked.query.getOrElse("")).toRight(refused(BadRequest, "bad address"))

  private def bodyOf(asked: Asked): Either[Reply, Params] =
    asked.header("Content-Type") match
      case None if sizeOf(asked) == 0 => Right(Vector.empty)
      case kind                       => formOf(asked, kind.getOrElse(""))

  private def formOf(asked: Asked, kind: String): Either[Reply, Params] =
    val isForm = Forms.exists(kind.trim.toLowerCase.startsWith)
    for
      _ <- Either.cond(isForm, (), refused(OtherType, "a form is expected"))
      bytes <- asked
        .body(sizeOf(asked))
        .toRight(refused(TimedOut, "the rest of the request did not come"))
      _ <- Either.cond(
        bytes.length <= ApiServer.MostBody,
        (),
        refused(TooLarge, s"at most ${ApiServer.MostBody} bytes are taken")
      )
      params <- HttpQuestion.body(kind, bytes).toRight(refused(BadRequest, "bad form"))
    yield params

  private def answered(params: Params): Reply =
    workers.run(answers.answer(params, _)) match
      case Right(answer) => replyOf(answer)
      case Left(why)     =>
        // An error in the form of the API needs what the wiki tells of itself, which may not come.
        val written = FutureTask[ApiAnswer](() => notDone(params, why))
        val thread = Thread.startVirtualThread(written)
        try replyOf(written.get(RefusalWithin.toMillis, TimeUnit.MILLISECONDS))
        catch
          case NonFatal(error) =>
            thread.interrupt()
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
    host.exists(name => hosts(nameOf(name)))

  /** Whether a browser says that a page of another site asks, which it does also where it sends no
    * `Origin`, such as for a picture.
    */
  private def isOfOther(asked: Asked): Boolean =
    options.origins != Origins.All && asked.header("Sec-Fetch-Site").exists(OfOthers)

  private def isAllowed(origin: String): Boolean =
    options.origins.allow(origin) || isSame(origin)

  /** Whether `origin` is this server itself. */
  private def isSame(origin: String): Boolean =
    Try(URI(origin)).toOption.exists: from =>
      val asked = if from.getPort < 0 then HttpPort else from.getPort
      from.getScheme == "http" && asked == port && Option(from.getHost)
        .map(nameOf)
        .exists(hosts)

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

  /** The port that an address of `http` leaves out. */
  private val HttpPort = 80

  private val Ok = 200
  private val NoContent = 204
  private val BadRequest = 400
  private val Forbidden = 403
  private val NotFound = 404
  private val NotAllowed = 405
  private val TimedOut = 408
  private val TooLarge = 413
  private val OtherType = 415
  private val Misdirected = 421
  private val BadGateway = 502
  private val Busy = 503

  /** How long an error in the form of the API may take to be written. */
  private val RefusalWithin = 2.seconds

  private val NotThisSite = "pages of this site are not answered"
  private val OfOthers = Set("cross-site", "same-site")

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

  /** A `Host` without its port, or a name of the server's own, both in one form: `[::1]` for an
    * address of six.
    */
  private def nameOf(host: String): String =
    val name =
      if host.startsWith("[") then host.takeWhile(_ != ']') + "]"
      else if host.count(_ == ':') > 1 then s"[$host]"
      else host.takeWhile(_ != ':')
    name.toLowerCase(Locale.ROOT)
