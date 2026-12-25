package ua.org.wikimedia.mediawiki4s.bots.topics.book

import ua.org.wikimedia.mediawiki4s.bots.topics.Titles
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.{Direction, Rule}
import ua.org.wikimedia.mediawiki4s.tables.ReadError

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

  /** The lowest percentage that `share`, a part of 1, is not above; 100% for more than 1. */
  def atLeast(share: Double): Percent =
    (0 to Whole).find(_.toDouble / Whole >= share).getOrElse(Whole)

  extension (percent: Percent)
    def value: Int = percent

    /** The share of a whole: 0.15 for 15%. */
    def fraction: Double = percent.toDouble / Whole

    /** As a file writes it: `15%`. */
    def text: String = s"${percent.toString}$Sign"

  given CanEqual[Percent, Percent] = CanEqual.derived

/** The first word of a mark's line, which the reader and [[Mark.line]] share. */
private[book] object Word:
  val Lock: String = "lock"
  val Link: String = "link"
  val Share: String = "share"
  val Nested: String = "nested"
  val Avoid: String = "avoid"
  val Discuss: String = "discuss"

/** A plain fact of `marks.tsv` (a link also of a topic's file), and why it holds. Categories are
  * titles as the graph keeps them, with underscores and without a prefix.
  */
enum Mark(val reason: String):

  /** Nothing below `category` is followed, from any topic. */
  case Lock(category: String, override val reason: String) extends Mark(reason)

  /** This one link is followed or stopped. */
  case Link(direction: Direction, parent: String, child: String, override val reason: String)
      extends Mark(reason)

  /** Whether this one link belongs to its parent's subject is to be discussed on the wiki. Until
    * that is decided it stops; that is no verdict, and no finding counts it as a mistake.
    *
    * @param reason
    *   the question, or where it is discussed
    */
  case Discuss(parent: String, child: String, override val reason: String) extends Mark(reason)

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
      case Lock(category, _)                 => s"${Word.Lock} ${Titles.spaced(category)}"
      case Link(direction, parent, child, _) =>
        s"${Word.Link} ${Mark.word(direction)} ${Mark.ends(parent, child)}"
      case Discuss(parent, child, _) =>
        s"${Word.Link} ${Word.Discuss} ${Mark.ends(parent, child)}"
      case Share(a, b, _, _)       => s"${Word.Share} ${Titles.spaced(a)}, ${Titles.spaced(b)}"
      case Nested(inner, outer, _) =>
        s"${Word.Nested} ${Titles.spaced(inner)} in ${Titles.spaced(outer)}"
      case Avoid(property, _) => s"${Word.Avoid} $property"

  /** The line of `marks.tsv` that reads back as the same mark, without a line break. A tab or a
    * line break in the reason, which no reason read from a file has, becomes a space.
    */
  def line: String = s"$claim\t${reason.replaceAll("[\t\r\n]", " ")}"

  /** The same line without its reason: what the mark says. */
  def claim: String =
    val cells = this match
      case Lock(category, _)                 => Vector(Word.Lock, Mark.cell(category))
      case Link(direction, parent, child, _) =>
        Vector(Word.Link, Mark.word(direction), Mark.cell(parent), Mark.cell(child))
      case Discuss(parent, child, _) =>
        Vector(Word.Link, Word.Discuss, Mark.cell(parent), Mark.cell(child))
      case Share(a, b, ceiling, _) =>
        Vector(Word.Share, Mark.cell(a), Mark.cell(b), ceiling.text)
      case Nested(inner, outer, _) => Vector(Word.Nested, Mark.cell(inner), Mark.cell(outer))
      case Avoid(property, _)      => Vector(Word.Avoid, property)
    cells.mkString("\t")

  /** The same mark, a `share` with its pair in one order, since it says the same of both. */
  def ordered: Mark = this match
    case Share(a, b, ceiling, reason) if b < a => Share(b, a, ceiling, reason)
    case other                                 => other

object Mark:

  /** A `link` line, of `marks.tsv` or of a topic's file. */
  type OfLink = Mark.Link | Mark.Discuss

  /** The mark that `line`, a line of `marks.tsv` without its break, writes in the rulebook of
    * `wiki`, or the error that the reader of the file has for it, without a line's number. What
    * other lines say is not looked at: [[Rulebook.withEntry]] puts the mark in the place of one
    * that speaks of the same, and [[Rulebook.refusals]] tells what an `avoid` line refuses.
    */
  def read(line: String, wiki: WikiFile): Either[ReadError, Mark] =
    MarkLines.alone(wiki, line)

  /** The word a file writes for a direction. */
  private def word(direction: Direction): String =
    direction match
      case Direction.Follow => "follow"
      case Direction.Stop   => "stop"

  /** The directions by the words a file writes for them. */
  private[book] val Directions: Map[String, Direction] =
    Direction.values.map(direction => word(direction) -> direction).toMap

  private def ends(parent: String, child: String): String =
    s"${Titles.spaced(parent)} > ${Titles.spaced(child)}"

  // With the prefix, so that a title that starts with one reads back whole.
  private def cell(category: String): String =
    s"${WikiFile.CanonicalPrefix}:${Titles.spaced(category)}"

/** What a rulebook decides links by, and what `except` and the log name. */
enum Entry:
  case OfRule(rule: Rule)
  case OfMark(mark: Mark)

  def name: String =
    this match
      case OfRule(rule) => rule.name
      case OfMark(mark) => mark.name
