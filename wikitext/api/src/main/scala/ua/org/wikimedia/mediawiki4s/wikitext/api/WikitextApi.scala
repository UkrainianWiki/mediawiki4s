package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.HtmlRenderer
import ua.org.wikimedia.mediawiki4s.wikitext.wikidata.Wikidata

/** Answers `action=parse` and `action=expandtemplates` as the API of `wiki` would, without asking
  * it: with the same names, warnings and errors as MediaWiki 1.47. A request for anything else gets
  * an error of MediaWiki's form, and so does a parameter that is known and not supported, with the
  * code `mediawiki4s-unsupported`; nothing fails but what `wiki` throws.
  *
  * What of a page is not as MediaWiki has it is told by warnings with the code
  * `mediawiki4s-notrendered`. Use one for all requests to a wiki; several threads may.
  *
  * @param scripting
  *   runs the modules of the wiki's pages
  * @param clock
  *   gives the time that pages tell
  */
final class WikitextApi(
    wiki: ServedWiki,
    scripting: Scripting,
    limits: Limits,
    clock: () => Instant
):

  private val asked = AskedPages(wiki)
  private val expander = Expander(wiki.site, wiki.source, limits, scripting)
  private val expansions = ExpandAnswer(wiki, asked, expander)
  private val pages = ParseAnswer(
    wiki,
    asked,
    expander,
    HtmlRenderer(wiki.site, wiki.rules, wiki.source, limits, scripting)
  )
  private val answers = AnswerJson(wiki.site.general, Protocols(wiki.site.syntax.words.protocols))

  /** The answer to a request with the parameters `params`, in the order in which they came. Of a
    * parameter that is given twice the last one counts.
    */
  def answer(params: Vector[(String, String)]): ApiAnswer =
    val now = clock()
    val read = Question.read(params)
    val made = read.outcome.flatMap:
      case Question.Expand(asked) => expansions.of(asked, now)
      case Question.Parse(asked)  => pages.of(asked, now)
    val warnings = made.fold(
      _ => read.warnings,
      one =>
        read.warnings ++ inOwnLanguage(read.extras) ++ one.warnings ++ read.later ++
          AnswerJson.notRendered(one.action, one.problems)
    )
    ApiAnswer(
      answers.of(read, now, warnings, made.map(one => one.action -> one.told)),
      made.left.toOption.map(_.code),
      made.fold(_ => Vector.empty, _.problems)
    )

  /** The error `code`, told by `text`, in the form that the request with `params` asks for: for
    * whoever puts this behind HTTP and has reasons of its own to refuse a request.
    */
  def refusal(params: Vector[(String, String)], code: String, text: String): ApiAnswer =
    val read = Question.read(params)
    val failure = ApiFailure(Main, code, ApiText("$1", text))
    ApiAnswer(
      answers.of(read, clock(), Vector.empty, Left(failure)),
      Some(code),
      Vector.empty
    )

  /** Texts of the interface are here in no language but the wiki's. */
  private def inOwnLanguage(extras: Extras): Option[ApiWarning] =
    val own = wiki.site.general.lang
    extras.language
      .filterNot(asked => asked == own || asked == "content" || asked == "user")
      .map: _ =>
        ApiWarning(
          Main,
          "mediawiki4s-uselang",
          ApiText("Texts of the interface are in the wiki's language here, $1.", own)
        )

object WikitextApi:

  /** The messages of a wiki that answers show, for [[ExpansionSite.messages]]; one that is not
    * there is in English.
    */
  val MessageKeys: Vector[String] =
    (ExpansionSite.MessageKeys ++ ApiMessages.English.keys ++ Wikidata.MessageKeys).distinct.sorted

/** An answer of a [[WikitextApi]].
  *
  * @param errorCode
  *   the code of the error that `json` tells, which MediaWiki also sends as the header
  *   `MediaWiki-API-Error`, with the HTTP status 200
  * @param problems
  *   what of the page is not as MediaWiki has it
  */
final case class ApiAnswer(json: ujson.Obj, errorCode: Option[String], problems: Vector[Problem])

/** What was made for an action. */
final private[api] case class Made(
    action: String,
    told: Told,
    warnings: Vector[ApiWarning],
    problems: Vector[Problem]
)
