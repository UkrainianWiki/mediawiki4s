package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import scala.util.matching.Regex

/** A pattern over the text of an article about a posthumously rehabilitated person: a hint for a
  * reviewer, never a source of the year.
  */
object RehabilitationHint:

  private val Comments = "(?s)<!--.*?-->".r
  private val References = "(?is)<ref[^>]*/>|<ref[^>]*>.*?</ref>".r

  /** A line's end, or a full stop before a capital letter or a bracket; not one after an initial.
    */
  private val SentenceEnd =
    """\n+|(?<=[.!?…])(?<!(?<!\p{L})\p{Lu}\.)\s+(?=[\p{Lu}«\[{])""".r

  private val Rehabilitated = """(?iU)\bреабілітов""".r
  private val Year: Regex = """(?<!\d)(?:1[89]|20)\d\d(?!\d)""".r

  /** The years in the sentences of `text` that have a word starting with «реабілітов», each once,
    * in the order of the text. References and comments are not read.
    */
  def years(text: String): Vector[Int] =
    SentenceEnd
      .split(written(text))
      .toVector
      .filter(Rehabilitated.findFirstIn(_).isDefined)
      .flatMap(yearsIn)
      .distinct

  /** The years that `text` writes, in its order. */
  private[publicdomain] def yearsIn(text: String): Vector[Int] =
    Year.findAllIn(text).map(_.toInt).toVector

  /** `text` without its comments and references. */
  private[publicdomain] def written(text: String): String =
    References.replaceAllIn(Comments.replaceAllIn(text, " "), "")
