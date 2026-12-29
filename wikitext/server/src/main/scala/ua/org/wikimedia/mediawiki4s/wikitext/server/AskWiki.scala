package ua.org.wikimedia.mediawiki4s.wikitext.server

import ua.org.wikimedia.mediawiki4s.WikiError
import ua.org.wikimedia.mediawiki4s.wikitext.api.ApiAnswer

import HttpQuestion.Params

/** Asks `wiki` for a page that `own` cannot make whole, or not in the way that is asked for. When
  * the wiki has no answer either, that of `own` is given, with its warnings.
  */
final private[server] class AskWiki(wiki: AskedWiki, own: Answers) extends Answers:

  import AskWiki.*

  export own.refusal

  def answer(params: Params): ApiAnswer =
    val ours = own.answer(params)
    val isLacking = ours.problems.nonEmpty || ours.errorCode.contains(Passed.Unsupported)
    if isLacking && mayAsk(params) then theirs(params).getOrElse(ours) else ours

  private def theirs(params: Params): Option[ApiAnswer] =
    try Some(wiki.answer(params)).filter(_.errorCode.isEmpty)
    catch case _: WikiError => None

private[server] object AskWiki:

  private val Actions = Set("parse", "expandtemplates")

  private def mayAsk(params: Params): Boolean =
    Passed.last(params, "action").exists(Actions) && Passed.isJson(params) &&
      Passed.secret(params).isEmpty
