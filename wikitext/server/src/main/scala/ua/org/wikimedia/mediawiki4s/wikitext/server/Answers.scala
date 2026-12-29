package ua.org.wikimedia.mediawiki4s.wikitext.server

import ua.org.wikimedia.mediawiki4s.wikitext.api.ApiAnswer

/** Answers the requests of the API, each by its parameters in the order in which they came. Several
  * threads ask at once.
  */
trait Answers:

  def answer(params: Vector[(String, String)]): ApiAnswer

  /** The error `code` in the form that the request asks for. */
  def refusal(params: Vector[(String, String)], code: String, text: String): ApiAnswer
