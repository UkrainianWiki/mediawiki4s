package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import scala.util.matching.Regex

/** A pattern over the text of an article about a posthumously rehabilitated person: a hint for a
  * reviewer, never a source of the year.
  */
object RehabilitationHint:

  private val Comments = "(?s)<!--.*?-->".r
  private val References = "(?is)<ref[^>]*/>|<ref[^>]*>.*?</ref>".r

  /** What a full stop follows without ending a sentence: years, places, parts of names and titles,
    * the months, and an initial.
    */
  private val Abbreviations =
    "р|рр|м|с|смт|ст|обл|т|ім|св|проф|акад|див|січ|лют|бер|квіт|трав|черв|лип|серп|вер|жовт|листоп|груд"

  /** A line's end, or a full stop before what may start a sentence: a capital, a digit, a quote or
    * a bracket.
    */
  private val SentenceEnd =
    ("""\n+|(?<=[.!?…])(?<!(?<!\p{L})(?:""" + Abbreviations +
      """|\p{Lu})\.)\s+(?=[\p{Lu}\p{Nd}«"„'(\[{])""").r

  private val Stress = "\u0301"
  private val Rehabilitated = """(?iU)\bреабілітов""".r
  private val Year: Regex = """(?<!\d)(?:1[89]|20)\d\d(?!\d)""".r

  /** The years in the sentences of `text` that have a word starting with «реабілітов», each once,
    * in the order of the text. References and comments are not read. It may err wide, and take a
    * year of the next sentence after an abbreviation.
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

  /** `text` without its comments, references and stress marks. */
  private[publicdomain] def written(text: String): String =
    References.replaceAllIn(Comments.replaceAllIn(text, " "), "").replace(Stress, "")
