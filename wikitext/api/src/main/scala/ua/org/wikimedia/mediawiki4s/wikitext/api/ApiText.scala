package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.util.regex.Matcher

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Escaping

/** A sentence of an answer: `template` as MediaWiki has it in its English messages, with `<var>`
  * and `<kbd>` around names, and `$1`, `$2` for `values`, which may hold anything.
  */
final private[api] case class ApiText(template: String, values: Vector[String]):

  import ApiText.*

  /** Without markup, names in quotes. */
  def plain: String = filled(Tags.replaceAllIn(template, "\""), identity)

  def html: String = filled(template, Escaping.html)

  def wikitext: String = filled(template, AsCodes.in)

  private def filled(text: String, written: String => String): String =
    Places.replaceAllIn(
      text,
      found => Matcher.quoteReplacement(written(values(found.group(1).toInt - 1)))
    )

private[api] object ApiText:

  private val Tags = "</?(?:var|kbd)>".r

  /** What would be read as markup (`wfEscapeWikiText`). */
  private val AsCodes = Escaping.Replacements(
    "\"\'&<=>[]{|};".map(char => char.toString -> s"&#${char.toInt};")*
  )

  private val Places = "\\$([1-9])".r

  def apply(template: String, values: String*): ApiText = ApiText(template, values.toVector)

/** Why a request is not answered. `code` is MediaWiki's, or [[Unsupported.Code]]. */
final private[api] case class ApiFailure(
    module: String,
    code: String,
    said: ApiText,
    data: Option[ujson.Obj]
)

private[api] object ApiFailure:

  def apply(module: String, code: String, said: ApiText): ApiFailure =
    ApiFailure(module, code, said, None)

/** What an answer tells beside its result. */
final private[api] case class ApiWarning(
    module: String,
    code: String,
    said: ApiText,
    data: Option[ujson.Obj]
)

private[api] object ApiWarning:

  def apply(module: String, code: String, said: ApiText): ApiWarning =
    ApiWarning(module, code, said, None)

/** How an answer writes its errors and warnings (`errorformat`), `Old` the form that MediaWiki
  * calls `bc`.
  */
private[api] enum ErrorForm(val wire: String):
  case Old extends ErrorForm("bc")
  case Plaintext extends ErrorForm("plaintext")
  case Wikitext extends ErrorForm("wikitext")
  case Html extends ErrorForm("html")
  case CodeOnly extends ErrorForm("none")

/** How an answer is written: `isOld` for `formatversion=1`. */
final private[api] case class AnswerForm(isOld: Boolean, errors: ErrorForm)
