package ua.org.wikimedia.mediawiki4s.wikitext.server

import scala.concurrent.duration.Deadline

import ua.org.wikimedia.mediawiki4s.wikitext.api.ApiAnswer

/** Answers the requests of the API, each by its parameters in the order in which they came. Several
  * threads ask at once.
  */
trait Answers:

  /** The answer, which nobody waits for any more after `until`. */
  def answer(params: Vector[(String, String)], until: Deadline): ApiAnswer

  /** The error `code` in the form that the request asks for. It may fail or not come, when the wiki
    * does not tell of itself.
    */
  def refusal(params: Vector[(String, String)], code: String, text: String): ApiAnswer
