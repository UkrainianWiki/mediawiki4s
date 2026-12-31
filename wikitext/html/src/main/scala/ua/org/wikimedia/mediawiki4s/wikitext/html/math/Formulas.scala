package ua.org.wikimedia.mediawiki4s.wikitext.html.math

import scala.annotation.tailrec
import scala.collection.mutable
import scala.util.Random

/** The formulas of one page. MediaWiki puts them into it when its HTML is whole, so that nothing
  * changes them (`ParserHooksHandler::onParserAfterTidy`): until then something else stands for
  * each.
  */
final private[html] class Formulas:
  import Formulas.*

  private val made = mutable.ArrayBuffer.empty[Formula]
  private val numbers = mutable.HashMap.empty[Formula, Int]

  /** Marks the places of this page: a page can have any text, so also what looks like one. */
  private val opening = s"${Mark}formula${Vector.fill(OwnDigits)(Random.nextInt(Base)).mkString}-"

  /** What stands for the formula that has `html` until the page is whole. In the name of its
    * heading it is `text`.
    */
  def placeOf(html: String, text: String): String =
    val formula = Formula(html, text)
    val number = numbers.getOrElseUpdate(
      formula, {
        made += formula
        made.size - 1
      }
    )
    s"$opening$number$Mark"

  /** `text` with the words of the formulas in their places. */
  def named(text: String): String = put(text, 0)((formula, _) => formula.text)

  /** `html`, which is whole, with the formulas in their places. One in an attribute is lost. */
  def shown(html: String): String =
    put(html, 0)((formula, isInTag) => if isInTag then "" else formula.html)

  /** `isInTag` of `of` tells whether the place is in a tag. */
  private def put(text: String, from: Int)(of: (Formula, Boolean) => String): String =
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
            .foreach(formula => out ++= of(formula, now != State.Text))
          next(end + 1, now)
      next(from, State.Text)
      out.toString

private[html] object Formulas:

  private final case class Formula(html: String, text: String)

  /** Where in HTML a character stands. */
  private enum State:
    case Text, Tag, Single, Double, Comment

    /** The state at `end` when it is this at `start`. */
    def after(html: String, start: Int, end: Int): State =
      (start until end).foldLeft(this): (state, at) =>
        (state, html.charAt(at)) match
          case (Text, '<') =>
            if html.startsWith("<!--", at) then Comment else Tag
          case (Comment, '>') if html.startsWith(Dashes, at - Dashes.length) => Text
          case (Tag, '>')                                                    => Text
          case (Tag, '\'')                                                   => Single
          case (Tag, '"')                                                    => Double
          case (Single, '\'') | (Double, '"')                                => Tag
          case _                                                             => state

  /** No page has it in its HTML. */
  private val Mark = '\u007f'

  private val Dashes = "--"
  private val OwnDigits = 26
  private val Base = 10
