package ua.org.wikimedia.mediawiki4s.bots.topics.book

import ua.org.wikimedia.mediawiki4s.bots.topics.rule.{Direction, Rule}

/** A whole percentage from 0 to 100, the ceiling of what two subjects may share. An opaque type
  * over `Int`.
  */
opaque type Percent = Int

object Percent:

  private val Sign = "%"
  private val Whole = 100

  /** The percentage `text` writes: digits, from 0 to 100, and `%`. */
  def parse(text: String): Option[Percent] =
    val digits = text.stripSuffix(Sign)
    val written = text.endsWith(Sign) && digits.forall(c => c >= '0' && c <= '9')
    if written then digits.toIntOption.filter(_ <= Whole) else None

  extension (percent: Percent)
    def value: Int = percent

    /** The share of a whole: 0.15 for 15%. */
    def fraction: Double = percent.toDouble / Whole

    /** As a file writes it: `15%`. */
    def text: String = s"${percent.toString}$Sign"

  given CanEqual[Percent, Percent] = CanEqual.derived

/** A plain fact of `marks.tsv` (a link also of a topic's file), and why it holds. Categories are
  * titles as the graph keeps them, with underscores and without a prefix.
  */
enum Mark(val reason: String):

  /** Nothing below `category` is followed, from any topic. */
  case Lock(category: String, override val reason: String) extends Mark(reason)

  /** This one link is followed or stopped. */
  case Link(direction: Direction, parent: String, child: String, override val reason: String)
      extends Mark(reason)

  /** The subjects `a` and `b` may hold the same articles, up to `ceiling`. */
  case Share(a: String, b: String, ceiling: Percent, override val reason: String)
      extends Mark(reason)

  /** The subject `inner` lies inside `outer`. */
  case Nested(inner: String, outer: String, override val reason: String) extends Mark(reason)

  /** No rule may use `property`, written as Wikidata does: `P47`. */
  case Avoid(property: String, override val reason: String) extends Mark(reason)

  /** A short text that names the mark: `lock Абстрактні поняття`. */
  def name: String =
    this match
      case Lock(category, _)                 => s"lock ${Mark.spaced(category)}"
      case Link(direction, parent, child, _) =>
        s"link ${Mark.word(direction)} ${Mark.spaced(parent)} > ${Mark.spaced(child)}"
      case Share(a, b, _, _)       => s"share ${Mark.spaced(a)}, ${Mark.spaced(b)}"
      case Nested(inner, outer, _) => s"nested ${Mark.spaced(inner)} in ${Mark.spaced(outer)}"
      case Avoid(property, _)      => s"avoid $property"

  /** The line of `marks.tsv` that reads back as the same mark, without a line break. A tab or a
    * line break in the reason, which no reason read from a file has, becomes a space.
    */
  def line: String =
    val cells = this match
      case Lock(category, _)                 => Vector("lock", Mark.cell(category))
      case Link(direction, parent, child, _) =>
        Vector("link", Mark.word(direction), Mark.cell(parent), Mark.cell(child))
      case Share(a, b, ceiling, _) =>
        Vector("share", Mark.cell(a), Mark.cell(b), ceiling.text)
      case Nested(inner, outer, _) => Vector("nested", Mark.cell(inner), Mark.cell(outer))
      case Avoid(property, _)      => Vector("avoid", property)
    (cells :+ reason.replaceAll("[\t\r\n]", " ")).mkString("\t")

object Mark:

  /** The words a file writes for a [[Direction]]. */
  private[book] val Directions: Map[String, Direction] =
    Map("follow" -> Direction.Follow, "stop" -> Direction.Stop)

  private def word(direction: Direction): String =
    direction match
      case Direction.Follow => "follow"
      case Direction.Stop   => "stop"

  private[book] def spaced(category: String): String = category.replace('_', ' ')

  // With the prefix, so that a title that starts with one reads back whole.
  private def cell(category: String): String =
    s"${WikiFile.CanonicalPrefix}:${spaced(category)}"

/** What a rulebook decides links by, and what `except` and the log name. */
enum Entry:
  case OfRule(rule: Rule)
  case OfMark(mark: Mark)

  def name: String =
    this match
      case OfRule(rule) => rule.name
      case OfMark(mark) => mark.name
