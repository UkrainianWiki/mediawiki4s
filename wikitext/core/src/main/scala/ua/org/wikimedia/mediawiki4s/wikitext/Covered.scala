package ua.org.wikimedia.mediawiki4s.wikitext

/** How many `rows` and `columns` a cell covers. Not `isKnown` when a call gives one of the two, or
  * may give it: a call may be more than one attribute, unless it stands in the value of another.
  */
private[wikitext] final case class Covered(rows: Int, columns: Int, isKnown: Boolean)

private[wikitext] object Covered:

  val One: Covered = Covered(1, 1, isKnown = true)

  /** As many rows and columns as a browser lets one cell cover. */
  private val MostRows = 65534
  private val MostColumns = 1000

  private val Rows = "rowspan"
  private val Columns = "colspan"

  /** What the attributes of a cell say, a text as [[SourceLines]] has it. A browser reads the
    * digits that a value begins with.
    */
  def of(attributes: String): Covered =
    if !attributes.contains(Siblings.Unknown) && Named.findFirstIn(attributes).isEmpty then One
    else
      val values = Attribute
        .findAllMatchIn(attributes)
        .map: found =>
          val value = found.group("double") +: Vector("single", "plain").map(found.group)
          Stretch.lowerCase(found.group("name")) -> value.flatMap(Option(_)).mkString
        .toMap
      def number(name: String): Option[Int] =
        values
          .get(name)
          .map(value => Blanks.trimmed(CharacterReferences.decoded(value)))
          .flatMap(Digits.findPrefixMatchOf)
          .map(_.group(1).toIntOption.getOrElse(Int.MaxValue))
      Covered(
        // None at all is all that follow.
        number(Rows).fold(1)(count => if count == 0 then MostRows else count.min(MostRows)),
        number(Columns).fold(1)(_.max(1).min(MostColumns)),
        isKnown = !(values.keys ++ Vector(Rows, Columns).flatMap(values.get))
          .exists(_.contains(Siblings.Unknown))
      )

  private val Named = s"(?i)$Rows|$Columns".r

  /** An attribute as `Sanitizer::decodeTagAttributes` reads it; the last of a name counts. */
  private val Attribute =
    """(?<name>[^\s/>][^\s/>=]*+)(?:\s*+=\s*+(?:"(?<double>[^"]*+)"?|'(?<single>[^']*+)'?|(?<plain>[^\s>]*+)))?+""".r

  private val Digits = """\+?+([0-9]++)""".r
