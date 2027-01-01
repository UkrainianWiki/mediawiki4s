package ua.org.wikimedia.mediawiki4s.bots.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest

/** The methods a server answers, each with its name on the wire. */
enum Method(val wire: String):
  case Get extends Method("GET")
  case Post extends Method("POST")
  case Put extends Method("PUT")

/** A request the guard let through: its path without the token, each segment percent-decoded, its
  * `Content-Type` and its body's bytes as they came (none for a GET).
  */
final case class Request(
    method: Method,
    path: Vector[String],
    host: Option[String],
    contentType: Option[String],
    body: Vector[Byte]
)

/** An answer: its status, its content type, its body and the headers of its own (`Location`). */
final case class Response(
    status: Int,
    contentType: String,
    body: Array[Byte],
    headers: Vector[(String, String)]
)

object Response:

  private val Ok = 200
  private val SeeOther = 303
  private val NotAllowed = 405
  private val HtmlType = "text/html; charset=utf-8"
  private val JsonType = "application/json; charset=utf-8"
  private val TextType = "text/plain; charset=utf-8"

  /** Markup, safe to put in a page as it is, as an HTML answer. */
  def html(status: Int, text: String): Response =
    Response(status, HtmlType, text.getBytes(UTF_8), Vector.empty)

  /** A JSON text as an answer. */
  def json(status: Int, text: String): Response =
    Response(status, JsonType, text.getBytes(UTF_8), Vector.empty)

  /** A file the pages use. */
  def asset(contentType: String, bytes: Array[Byte]): Response =
    Response(Ok, contentType, bytes, Vector.empty)

  /** A file for the browser to save as `name`, of ASCII letters without quotes. */
  def file(contentType: String, name: String, bytes: Array[Byte]): Response =
    val saved = "Content-Disposition" -> s"attachment; filename=\"$name\""
    Response(Ok, contentType, bytes, Vector(saved))

  /** Sends the browser to `location`, a path of this server: 303, so it asks again with a GET. */
  def redirect(location: String): Response =
    Response(SeeOther, TextType, s"see $location".getBytes(UTF_8), Vector("Location" -> location))

  /** A plain text saying why there is no page. */
  def refused(status: Int, text: String): Response =
    Response(status, TextType, text.getBytes(UTF_8), Vector.empty)

  /** 405 with a plain text naming the methods the address takes, as its `Allow` does. */
  def notAllowed(allowed: Method*): Response =
    val methods = allowed.map(_.wire)
    val earlier = methods.dropRight(1).mkString(", ")
    val listed = (Vector(earlier).filter(_.nonEmpty) ++ methods.lastOption).mkString(" and ")
    val text = s"this address takes only $listed"
    Response(NotAllowed, TextType, text.getBytes(UTF_8), Vector("Allow" -> methods.mkString(", ")))

/** What a server answers once the guard has let a request through. */
trait Routes:
  /** The answer to a request whose token and host are checked; `path` without the token. */
  def apply(request: Request): Response

  /** The methods `path` takes, none when no route has it: the guard's 405 for a method it never
    * answers names them, as a route's 405 does.
    */
  def allowed(path: Vector[String]): Vector[Method]

/** The checks before any route: every address starts with the token, and the `Host` is the server's
  * own, so that neither another local user's browser nor a page of another site is answered.
  */
final class Guard(token: String, port: Int, routes: Routes):

  private val BadRequest = 400
  private val NotFound = 404
  private val Misdirected = 421
  private val tokenBytes = token.getBytes(UTF_8)
  private val ownHost = s"127.0.0.1:${port.toString}"

  /** 404 without the token, 421 for another `Host`, 400 for a path that does not decode, 405 with
    * the methods the routes give the path for a method other than GET, POST and PUT (404 when they
    * give none), a redirect from the token without its closing slash to the token with it, else the
    * routes. `body` is read only after those checks, and only for a POST or a PUT to the routes: it
    * gives the body's bytes, or the answer that refuses it (413 for a body too large).
    */
  def apply(
      method: String,
      rawPath: String,
      host: Option[String],
      contentType: Option[String],
      body: => Either[Response, Vector[Byte]]
  ): Response =
    val answer =
      for
        segments <- afterToken(rawPath)
        _ <- Either.cond(
          host.contains(ownHost),
          (),
          Response.refused(Misdirected, "this address is not the bot's")
        )
        path <- pathOf(segments)
        known <- methodOf(method, path)
        _ <- underToken(known, segments)
        bytes <- bodyOf(known, body)
      yield routes(Request(known, path, host, contentType, bytes))
    answer.merge

  /** The token without its closing slash is no page: the pages' addresses are relative and resolve
    * under the token only after the slash, so a GET is sent there and anything else is not found.
    */
  private def underToken(method: Method, segments: Vector[String]): Either[Response, Unit] =
    if segments.nonEmpty then Right(())
    else
      method match
        case Method.Get               => Left(Response.redirect(s"/$token/"))
        case Method.Post | Method.Put => Left(Response.refused(NotFound, "not found"))

  /** The path's segments after the token, compared in constant time. */
  private def afterToken(rawPath: String): Either[Response, Vector[String]] =
    rawPath.split("/", -1).toVector match
      case "" +: offered +: rest if MessageDigest.isEqual(offered.getBytes(UTF_8), tokenBytes) =>
        Right(rest)
      case _ => Left(Response.refused(NotFound, "not found"))

  /** The method, or for one the guard never answers the routes' 405 of `path`, else 404. */
  private def methodOf(method: String, path: Vector[String]): Either[Response, Method] =
    Method.values.find(_.wire == method).toRight {
      val allowed = routes.allowed(path)
      if allowed.isEmpty then Response.refused(NotFound, "not found")
      else Response.notAllowed(allowed*)
    }

  /** The segments decoded; the one empty segment of a closing slash after the token is no path. */
  private def pathOf(segments: Vector[String]): Either[Response, Vector[String]] =
    val named = if segments == Vector("") then Vector.empty[String] else segments
    val decoded = named.map(PercentText.decoded)
    decoded
      .collectFirst { case Left(reason) => Response.refused(BadRequest, s"the address $reason") }
      .toLeft(decoded.collect { case Right(segment) => segment })

  private def bodyOf(
      method: Method,
      body: => Either[Response, Vector[Byte]]
  ): Either[Response, Vector[Byte]] =
    method match
      case Method.Get               => Right(Vector.empty)
      case Method.Post | Method.Put => body
