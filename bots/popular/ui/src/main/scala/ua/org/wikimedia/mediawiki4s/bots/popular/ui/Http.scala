package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest

/** The methods the UI answers, each with its name on the wire. */
enum Method(val wire: String):
  case Get extends Method("GET")
  case Post extends Method("POST")

/** A request the guard let through: its path without the token, each segment percent-decoded, and
  * the fields of a posted form (none for a GET).
  */
final case class Request(
    method: Method,
    path: Vector[String],
    host: Option[String],
    fields: Vector[(String, String)]
):

  /** The first value of the field `name`, as sent (not trimmed). */
  def field(name: String): Option[String] =
    fields.collectFirst { case (`name`, value) => value }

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
  private val TextType = "text/plain; charset=utf-8"

  /** Markup as an HTML answer. */
  def page(status: Int, html: Html): Response =
    Response(status, HtmlType, html.text.getBytes(UTF_8), Vector.empty)

  /** A file the pages use. */
  def asset(contentType: String, bytes: Array[Byte]): Response =
    Response(Ok, contentType, bytes, Vector.empty)

  /** Sends the browser to `location`, a path of this server: 303, so it asks again with a GET. */
  def redirect(location: String): Response =
    Response(SeeOther, TextType, s"see $location".getBytes(UTF_8), Vector("Location" -> location))

  /** A plain text saying why there is no page. */
  def refused(status: Int, text: String): Response =
    Response(status, TextType, text.getBytes(UTF_8), Vector.empty)

  /** 405 with a plain text, its `Allow` naming the methods the address takes. */
  def notAllowed(text: String, allowed: Method*): Response =
    val methods = allowed.map(_.wire).mkString(", ")
    Response(NotAllowed, TextType, text.getBytes(UTF_8), Vector("Allow" -> methods))

/** What the UI answers once the guard has let a request through. */
trait Routes:
  /** The answer to a request whose token and host are checked; `path` without the token. */
  def apply(request: Request): Response

/** The checks before any route: every address starts with the token, and the `Host` is the server's
  * own, so that neither another local user's browser nor a page of another site is answered.
  */
final class Guard(token: String, port: Int, routes: Routes):

  private val BadRequest = 400
  private val NotFound = 404
  private val Misdirected = 421
  private val tokenBytes = token.getBytes(UTF_8)
  private val ownHost = s"127.0.0.1:${port.toString}"

  /** 404 without the token, 421 for another `Host`, 405 for another method, a redirect from the
    * token without its closing slash to the token with it, else the routes. `body` is read only
    * after those checks, and only for a POST to the routes: it gives the body's text, or the answer
    * that refuses it (413 for a body too large).
    */
  def apply(
      method: String,
      rawPath: String,
      host: Option[String],
      body: => Either[Response, String]
  ): Response =
    val answer =
      for
        segments <- afterToken(rawPath)
        _ <- Either.cond(
          host.contains(ownHost),
          (),
          Response.refused(Misdirected, "this address is not the bot's")
        )
        known <- methodOf(method)
        _ <- underToken(known, segments)
        path <- pathOf(segments)
        fields <- fieldsOf(known, body)
      yield routes(Request(known, path, host, fields))
    answer.merge

  /** The token without its closing slash is no page: the pages' addresses are relative and resolve
    * under the token only after the slash, so a GET is sent there and anything else is not found.
    */
  private def underToken(method: Method, segments: Vector[String]): Either[Response, Unit] =
    if segments.nonEmpty then Right(())
    else
      method match
        case Method.Get  => Left(Response.redirect(s"/$token/"))
        case Method.Post => Left(Response.refused(NotFound, "not found"))

  /** The path's segments after the token, compared in constant time. */
  private def afterToken(rawPath: String): Either[Response, Vector[String]] =
    rawPath.split("/", -1).toVector match
      case "" +: offered +: rest if MessageDigest.isEqual(offered.getBytes(UTF_8), tokenBytes) =>
        Right(rest)
      case _ => Left(Response.refused(NotFound, "not found"))

  private def methodOf(method: String): Either[Response, Method] =
    Method.values
      .find(_.wire == method)
      .toRight(Response.notAllowed("only GET and POST are answered", Method.values*))

  /** The segments decoded; the one empty segment of a closing slash after the token is no path. */
  private def pathOf(segments: Vector[String]): Either[Response, Vector[String]] =
    val named = if segments == Vector("") then Vector.empty[String] else segments
    val decoded = named.map(Form.decoded)
    decoded
      .collectFirst { case Left(reason) => Response.refused(BadRequest, s"the address $reason") }
      .toLeft(decoded.collect { case Right(segment) => segment })

  private def fieldsOf(
      method: Method,
      body: => Either[Response, String]
  ): Either[Response, Vector[(String, String)]] =
    method match
      case Method.Get  => Right(Vector.empty)
      case Method.Post => body.flatMap(Form.read(_).left.map(Response.refused(BadRequest, _)))
