package ua.org.wikimedia.mediawiki4s.wikitext

import scala.util.matching.Regex

/** The comments of a wikitext, which a wiki drops before it reads a template's call. */
private[wikitext] object Comments:

  /** `wikitext` without its comments. What looks like one inside `<nowiki>` or `<pre>` stays; one
    * that is never closed goes on to the end.
    */
  def dropped(wikitext: String): String =
    CommentOrLiteral.replaceAllIn(
      wikitext,
      found => Regex.quoteReplacement(Option(found.group("literal")).getOrElse(""))
    )

  private val CommentOrLiteral =
    """(?is)(?<literal><(?<tag>nowiki|pre)\b[^<>]*+(?<!/)>.*?</\k<tag>\s*>)|<!--.*?(?:-->|\z)""".r
