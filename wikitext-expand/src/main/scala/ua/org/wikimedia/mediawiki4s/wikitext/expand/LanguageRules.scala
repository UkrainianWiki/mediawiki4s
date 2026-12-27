package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title}

/** What a language decides about numbers, words and dates in MediaWiki 1.47.
  *
  * @param code
  *   its code, as `uk`
  * @param decimal
  *   what stands before the fraction of a number
  * @param group
  *   what stands between the thousands
  * @param leastGrouped
  *   how many digits before the fraction a number has at least that is written in groups
  */
private[expand] final case class LanguageRules(
    code: String,
    decimal: String,
    group: String,
    leastGrouped: Int
)

private[expand] object LanguageRules:

  private val Ukrainian =
    LanguageRules(code = "uk", decimal = ",", group = "\u00a0", leastGrouped = 5)

  /** Every number goes through the formatter, short ones too. */
  private val English = LanguageRules(code = "en", decimal = ".", group = ",", leastGrouped = 0)

  private val ByCode: Map[String, LanguageRules] =
    Vector(Ukrainian, English).map(rules => rules.code -> rules).toMap

  /** The rules of the language `code`, `None` for one that is not here. */
  def of(code: String): Option[LanguageRules] = ByCode.get(code)

  /** The language that `page` is written in, on a wiki in `language`: a text of the interface may
    * be in another, `MediaWiki:Sunday/en`.
    */
  def codeOf(page: Title, language: String): String =
    val name = page.text.value
    Option
      .when(page.ns == Namespace.MediaWiki)(name.substring(name.lastIndexOf('/') + 1))
      .filter(last => last.length < name.length && LanguageCode.matches(last))
      .getOrElse(language)

  private val LanguageCode = "[a-z]{2,}(?:-[a-z0-9]+)*".r
