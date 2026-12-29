package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Expander, Notices}

/** The texts of the interface that answers show, in the wiki's language where the site has them,
  * else in English.
  */
final private[api] class ApiMessages(messages: Map[String, String], expander: Expander):

  /** The text of `key` with `values` in it, which must be the wiki's own, its `{{PLURAL:…}}` read.
    */
  def text(key: String, values: String*): String =
    val filled = Notices.filled(messages.getOrElse(key, ApiMessages.English(key)), values*)
    if filled.contains("{{") then expander.expand(Anywhere, filled, Instant.EPOCH).text else filled

  /** The text of `key` with `value` in it as it is written: nothing in it is expanded. */
  def around(key: String, value: String): String = text(key).replace("$1", value)

  /** No text of these goes by the page. */
  private val Anywhere = PageTitle("API")

private[api] object ApiMessages:

  val English: Map[String, String] = Map(
    "redirectto" -> "Redirect to:",
    "pagecategories" -> "{{PLURAL:$1|Category|Categories}}",
    "pagecategorieslink" -> "Special:Categories",
    "hidden-categories" -> "{{PLURAL:$1|Hidden category|Hidden categories}}",
    "newsectionsummary" -> "/* $1 */ new section",
    "autocomment-top" -> "top"
  )
