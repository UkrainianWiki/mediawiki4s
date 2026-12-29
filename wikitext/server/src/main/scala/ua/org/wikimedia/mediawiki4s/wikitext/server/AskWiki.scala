package ua.org.wikimedia.mediawiki4s.wikitext.server

import scala.concurrent.duration.Deadline

import ua.org.wikimedia.mediawiki4s.WikiError
import ua.org.wikimedia.mediawiki4s.wikitext.api.ApiAnswer

import HttpQuestion.Params

/** Asks `wiki` for a page that `own` cannot make whole, or not in the way that is asked for. When
  * the wiki has no answer either, that of `own` is given, with its warnings.
  */
final private[server] class AskWiki(wiki: AskedWiki, own: Answers) extends Answers:

  import AskWiki.*

  export own.refusal

  def answer(params: Params, until: Deadline): ApiAnswer =
    val ours = own.answer(params, until)
    val isLacking = ours.problems.nonEmpty || ours.errorCode.contains(Passed.Unsupported)
    if isLacking && mayAsk(params) then theirs(params, until).getOrElse(ours) else ours

  private def theirs(params: Params, until: Deadline): Option[ApiAnswer] =
    try Some(wiki.answer(params, until)).filter(_.errorCode.isEmpty)
    catch case _: WikiError => None

private[server] object AskWiki:

  private val Actions = Set("parse", "expandtemplates")

  private def mayAsk(params: Params): Boolean =
    Passed.last(params, "action").exists(Actions) && Passed.isJson(params) &&
      Passed.secret(params).isEmpty && Passed.hasPlainNames(params) && !isSigned(params)

  /** Whether the wiki would sign the text, with the address of this server. */
  private def isSigned(params: Params): Boolean =
    params.exists((name, _) => Saved(name)) && params.exists((_, value) => value.contains("~~~"))

  private val Saved = Set("pst", "onlypst")
