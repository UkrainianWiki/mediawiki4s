package ua.org.wikimedia.mediawiki4s.wikitext.html.math

import scala.annotation.tailrec
import scala.collection.mutable
import scala.util.Random

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Escaping, Notices}
import ua.org.wikimedia.mediawiki4s.wikitext.math.Formula.Mode

/** The formulas of one page. MediaWiki puts them into it when its HTML is whole, so that nothing
  * changes them (`ParserHooksHandler::onParserAfterTidy`): until then something else stands for
  * each.
  *
  * @param most
  *   how many characters they may have in the page together: a template may write one formula often
  */
final private[html] class Formulas(most: Long, notices: Notices):
  import Formulas.*

  private val made = mutable.ArrayBuffer.empty[Formula]
  private val numbers = mutable.HashMap.empty[Formula, Int]
  private val needed = mutable.LinkedHashSet.empty[String]

  /** The modules of MediaWiki's scripts that the formulas read so far need, in its order
    * (`ParserHooksHandler::addModules`); empty when there is no formula.
    */
  def scripts: Vector[String] = needed.toVector

  /** A tag was read in `mode`, with an attribute `qid` or without one. Its scripts are needed also
    * when it shows its source or an error, which nobody can tell from the HTML.
    */
  def tell(mode: Mode, hasItem: Boolean): Unit =
    needed ++= Vector("ext.math.polyfills") ++
      Option.when(hasItem)("ext.math.popup") ++
      Option.when(mode == Mode.MathJax)("ext.math.mathjax")

  /** Marks the places of this page: a page can have any text, so also what looks like one. */
  private val opening = s"${Mark}formula${Vector.fill(OwnDigits)(Random.nextInt(Base)).mkString}-"

  /** What stands for the formula that has `html` until the page is whole. In the name of its
    * heading and in an attribute it is `text`.
    */
  def placeOf(html: String, text: String): String =
    val formula = Formula(html, shortened(text))
    val number = numbers.getOrElseUpdate(
      formula, {
        made += formula
        made.size - 1
      }
    )
    s"$opening$number$Mark"

  /** `text`, a name, with the words of the formulas in their places: so many as a name may need. */
  def named(text: String): String =
    var length = 0 // scalafix:ok DisableSyntax.var
    put(text): (formula, _) =>
      length += formula.text.length
      if length <= MostInName then formula.text else ""

  /** `html`, which is whole, with the formulas in their places. */
  def shown(html: String): String = shown(Vector(html)).texts.mkString

  /** `texts`, HTML that is whole, with the formulas in their places. In a title or in what is read
    * for a picture stand the words of one, as Parsoid writes them; from another attribute it is
    * left out, since nobody has looked there whether they may do harm, as in a `style`.
    */
  def shown(texts: Vector[String]): Shown = shown(texts, most)

  /** The same for the lines of a contents box, which is made into a tree once more: they may have
    * no more than one formula may.
    */
  def inLines(lines: Vector[String]): Shown = shown(lines, most.min(MostInLines))

  private def shown(texts: Vector[String], most: Long): Shown =
    // scalafix:off DisableSyntax.var
    var length = 0L
    // scalafix:on DisableSyntax.var
    val filled = texts.map: html =>
      put(html): (formula, place) =>
        val text = place match
          case Place.Text    => formula.html
          case Place.Words   => Escaping.htmlWithApostrophe(formula.text)
          case Place.Nowhere => ""
        length += text.length
        if length <= most then text else if place == Place.Text then notice(most) else ""
    Shown(filled, length <= most)

  private def notice(most: Long): String =
    s"<span class=\"error\">${notices.text("unstrip-size-warning", most.toString)}</span>"

  private def put(text: String)(of: (Formula, Place) => String): String =
    if made.isEmpty || !text.contains(opening) then text
    else
      val out = StringBuilder()
      @tailrec def next(at: Int, state: State): Unit =
        val place = text.indexOf(opening, at)
        val end = if place < 0 then -1 else text.indexOf(Mark, place + opening.length)
        if end < 0 then out ++= text.substring(at): Unit
        else
          out ++= text.substring(at, place)
          val now = state.after(text, at, place)
          text
            .substring(place + opening.length, end)
            .toIntOption
            .flatMap(made.lift)
            .foreach(formula => out ++= of(formula, now.place))
          next(end + 1, now)
      next(0, State.Text)
      out.toString

private[html] object Formulas:

  /** Texts with their formulas; `areAll` tells whether none was too much. */
  final case class Shown(texts: Vector[String], areAll: Boolean)

  private final case class Formula(html: String, text: String)

  /** What a formula shows at a place: itself, its words or nothing. */
  private enum Place:
    case Text, Words, Nowhere

  /** Where in HTML a character stands; `isRead` tells whether a reader sees or hears the attribute.
    */
  private enum State:
    case Text, Tag, Comment
    case Quoted(quote: Char, isRead: Boolean)

    /** The state at `end` when it is this at `start`. */
    def after(html: String, start: Int, end: Int): State =
      (start until end).foldLeft(this): (state, at) =>
        (state, html.charAt(at)) match
          case (Text, '<') =>
            if html.startsWith("<!--", at) then Comment else Tag
          case (Comment, '>') if html.startsWith(Dashes, at - Dashes.length) => Text
          case (Tag, '>')                                                    => Text
          case (Tag, quote @ ('\'' | '"'))               => Quoted(quote, isReadAt(html, at))
          case (Quoted(quote, _), char) if char == quote => Tag
          case _                                         => state

    /** What a formula shows here. */
    def place: Place =
      this match
        case Text            => Place.Text
        case Quoted(_, true) => Place.Words
        case _               => Place.Nowhere

  /** The attributes that a reader sees or hears. */
  private val ReadAttributes = Vector(" title=", " alt=")

  /** Whether the value that begins at `quote` is that of one of them. */
  private def isReadAt(html: String, quote: Int): Boolean =
    ReadAttributes.exists(name => html.startsWith(name, quote - name.length))

  /** The words of one formula in a name or an attribute, no more than an anchor may have. */
  private def shortened(text: String): String =
    if text.length <= MostWords then text
    else text.substring(0, text.offsetByCodePoints(0, text.codePointCount(0, MostWords)))

  private val MostWords = 1024

  /** The words of all formulas in one name. */
  private val MostInName = 10_000

  private val MostInLines = 1_000_000L

  /** No page has it in its HTML. */
  private val Mark = '\u007f'

  private val Dashes = "--"
  private val OwnDigits = 26
  private val Base = 10
