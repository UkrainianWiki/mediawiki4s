package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** The texts of the errors that an expansion writes into a page, in the wiki's own language when
  * the site has them, else in the English of MediaWiki 1.47.
  */
private[expand] final class Notices(messages: Map[String, String]):

  /** Whether the site has the text of `key`, and one that can be filled in here. */
  def isKnown(key: String): Boolean = messages.get(key).exists(isPlain)

  /** The text of `key` with `$1`, `$2` … filled in. */
  def text(key: String, values: String*): String =
    val written = messages.get(key).filter(isPlain).getOrElse(Notices.English(key))
    Notices.filled(written, values*)

  /** Not one with a call in it, as `{{PLURAL:$1|…}}`. */
  private def isPlain(text: String): Boolean = !text.contains("{{")

private[expand] object Notices:

  def filled(text: String, values: String*): String =
    Escaping
      .Replacements(values.zipWithIndex.map((value, n) => s"$$${n + 1}" -> value)*)
      .in(text)

  private val English: Map[String, String] = Map(
    "parser-template-loop-warning" -> "Template loop detected: [[:$1]]",
    "parser-template-recursion-depth-warning" -> "Template recursion depth limit exceeded ($1)",
    "unstrip-depth-warning" -> "Unstrip depth limit exceeded ($1)",
    "unstrip-size-warning" -> "Unstrip size limit exceeded ($1)"
  )
