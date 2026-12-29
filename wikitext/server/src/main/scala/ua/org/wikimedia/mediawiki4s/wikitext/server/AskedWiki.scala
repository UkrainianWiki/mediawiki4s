package ua.org.wikimedia.mediawiki4s.wikitext.server

import java.util.concurrent.{Semaphore, TimeUnit, TimeoutException}

import scala.concurrent.duration.*
import scala.util.Try

import sttp.client4.*
import sttp.model.Uri
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.wikitext.api.ApiAnswer
import ua.org.wikimedia.mediawiki4s.{DecodeError, HttpError, RetriesExhausted, UserAgent}

/** A wiki that answers requests as they are, by its own API: anonymously, with nothing of the
  * client's but the parameters.
  */
private[server] trait AskedWiki:

  /** What the wiki answers, its own errors too. Another answer than one of the API throws a
    * `WikiError`, and so does one that does not come a little before `until`.
    */
  def answer(params: Vector[(String, String)], until: Deadline): ApiAnswer

private[server] object AskedWiki:

  /** How many requests one wiki is sent at the same time, as the library's own. */
  private val AtOnce = 3
  private val Timeout = 50.seconds

  /** What is left for the answer to be written, once the wiki was given up. */
  private val Rest = 1.second

  /** Parameters that are about the client's page and mean nothing for a request from here. */
  private val OfClient = Set("origin", "crossorigin")

  def apply(endpoint: Uri, backend: Backend[Identity], agent: UserAgent): AskedWiki =
    new AskedWiki:
      private val places = Semaphore(AtOnce, true)

      def answer(params: Vector[(String, String)], until: Deadline): ApiAnswer =
        def left = (until.timeLeft - Rest).min(Timeout)
        if left <= Duration.Zero || !places.tryAcquire(left.toMillis, TimeUnit.MILLISECONDS) then
          throw late
        val response =
          try send(params, left.max(1.milli))
          catch case lost: SttpClientException if !isInterrupted(lost) => throw unanswered(lost)
          finally places.release()
        if !response.code.isSuccess then
          val after = response.header("Retry-After").flatMap(_.toLongOption).map(_.seconds)
          throw HttpError(response.code.code, after, "")
        read(response.body)

      private def send(params: Vector[(String, String)], within: FiniteDuration) =
        basicRequest
          .post(endpoint)
          .body(params.filterNot((name, _) => OfClient(name))*)
          .header("User-Agent", agent.value)
          .header("Promise-Non-Write-API-Action", "true")
          .followRedirects(false)
          .readTimeout(within)
          .response(asStringAlways)
          .send(backend)

  private def unanswered(why: Throwable): RetriesExhausted = RetriesExhausted(1, why)

  private def late: RetriesExhausted = unanswered(TimeoutException())

  /** Whether the one who asked was given up. */
  private def isInterrupted(error: Throwable): Boolean =
    Iterator
      .iterate(Option(error))(_.flatMap(one => Option(one.getCause)))
      .takeWhile(_.isDefined)
      .flatten
      .exists(_.isInstanceOf[InterruptedException])

  private def read(body: String): ApiAnswer =
    val answer = Try:
      val json = ujson.read(body).obj
      val error = json.get("error").orElse(json.get("errors").flatMap(_.arr.headOption))
      ApiAnswer(ujson.Obj(json), error.map(_("code").str), Vector.empty)
    answer.toEither.left
      .map(DecodeError("the wiki's answer is none of its API", _))
      .fold(throw _, identity)
