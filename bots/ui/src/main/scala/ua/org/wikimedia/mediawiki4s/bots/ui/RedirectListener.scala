package ua.org.wikimedia.mediawiki4s.bots.ui

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.{CompletableFuture, TimeUnit}

import scala.concurrent.duration.FiniteDuration

import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.session.OAuth2Answer

/** Where the person's browser comes back to after the wiki's authorisation page: a server on
  * 127.0.0.1 of its own for one sign-in, since a registered address is the same for everybody and
  * so cannot carry the token that [[Server]] asks of every request. It answers only a GET of its
  * one path; whose answer it is the authorisation's state tells.
  */
final class RedirectListener private (path: String):
  import RedirectListener.*

  private val reader = CompletableFuture[Map[String, String] => OAuth2Answer]()
  private val answer = CompletableFuture[Option[OAuth2Answer]]()
  private val taken = AtomicBoolean(false)
  private val http = Loopback.start(Loopback.Idle)(_ => handle)

  /** The address to have the wiki send the browser to. */
  val redirect: Uri =
    Uri.unsafeParse(s"http://${Loopback.Host}:${http.port.toString}$path")

  /** Waits for the redirect that `read` takes for ours, answering every other one 400: its code or
    * its refusal, once, or none when nobody came in `patience` or the listener was closed.
    */
  def await(
      read: Map[String, String] => OAuth2Answer,
      patience: FiniteDuration
  ): Option[OAuth2Answer] =
    reader.complete(read)
    answer.completeOnTimeout(None, patience.toMillis, TimeUnit.MILLISECONDS)
    answer.join()

  /** Stops listening and ends the wait. */
  def close(): Unit =
    answer.complete(None)
    reader.complete(_ => OAuth2Answer.NotOurs)
    http.stop()

  private def handle(exchange: Loopback.Exchange): Unit =
    val (response, found) = respond(exchange)
    exchange.send(response)
    // Only once the page is sent: whoever waits closes the listener.
    if found.nonEmpty then answer.complete(found): Unit

  private def respond(exchange: Loopback.Exchange): (Response, Option[OAuth2Answer]) =
    if exchange.rawPath != path then Response.refused(NotFound, "not found") -> None
    else if exchange.method != Method.Get.wire then Response.notAllowed(Method.Get) -> None
    else
      parameters(exchange.rawQuery.getOrElse("")).map(reader.join()) match
        case Right(code: OAuth2Answer.Code) if first() =>
          page("Signed in", "The bot has the wiki's answer. Go back to it.") -> Some(code)
        case Right(refused: OAuth2Answer.Refused) if first() =>
          page("Not signed in", "The sign-in was not approved. Go back to the bot.") ->
            Some(refused)
        case _ =>
          Response.refused(BadRequest, "this does not belong to the bot's sign-in") -> None

  private def first(): Boolean = taken.compareAndSet(false, true)

object RedirectListener:

  private val Ok = 200
  private val BadRequest = 400
  private val NotFound = 404

  /** Listens at `/{path}` on a port the system picks. */
  def open(path: String): RedirectListener = new RedirectListener(s"/$path")

  /** A query's parameters decoded, the first of a name that comes twice. */
  private def parameters(query: String): Either[String, Map[String, String]] =
    val pairs = query.split('&').toVector.filter(_.nonEmpty).map { pair =>
      val (name, value) = pair.span(_ != '=')
      for
        decodedName <- PercentText.decoded(name.replace('+', ' '))
        decodedValue <- PercentText.decoded(value.drop(1).replace('+', ' '))
      yield decodedName -> decodedValue
    }
    pairs
      .collectFirst { case Left(reason) => reason }
      .toLeft(pairs.reverse.collect { case Right(pair) => pair }.toMap)

  private def page(title: String, text: String): Response =
    Response.html(
      Ok,
      s"""<!DOCTYPE html><html lang="en"><meta charset="utf-8"><title>$title</title>""" +
        s"""<h1>$title</h1><p>$text You can close this page.</p></html>"""
    )
