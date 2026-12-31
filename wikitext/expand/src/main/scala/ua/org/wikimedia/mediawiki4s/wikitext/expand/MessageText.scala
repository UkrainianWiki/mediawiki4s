package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.annotation.tailrec

import MessageText.*

/** The `text` of a message, read once for its places `$1`, `$2` … A number that has no value ends
  * before its last digits: with one value `$12` is that and a `2`.
  */
private[expand] final class MessageText(val text: String):

  private lazy val places: Vector[Place] =
    Numbered.findAllMatchIn(text).map(found => Place(found.start, found.group(1))).toVector

  private lazy val hasMarkup = mayHaveMarkup(text)

  /** Whether it is the same whatever it is given. */
  def isFixed: Boolean = places.isEmpty

  /** Whether nothing in it can be a call, a tag or a comment once it has `values`. */
  def isPlain(values: Vector[String]): Boolean = !hasMarkup && !values.exists(mayHaveMarkup)

  /** How many characters it has with `values`. */
  def length(values: Vector[String]): Long =
    val digits = digitsOf(values)
    places.foldLeft(text.length.toLong): (sum, place) =>
      place.taken(values, digits).fold(sum)(taken => sum + taken.value.length - taken.length)

  /** It with `values` in their places, or at least the first `most` characters of that. */
  def filled(values: Vector[String], most: Long = Long.MaxValue): String =
    if isFixed then text
    else
      val digits = digitsOf(values)
      val out = StringBuilder()
      def add(from: String, start: Int, end: Int): Unit =
        val length = (most - out.length).min((end - start).toLong).toInt
        out.underlying.append(from, start, start + length): Unit
      @tailrec def fill(next: Int, from: Int): Unit =
        if out.length < most then
          if next == places.length then add(text, from, text.length)
          else
            val place = places(next)
            place.taken(values, digits) match
              case None        => fill(next + 1, from)
              case Some(taken) =>
                add(text, from, place.start)
                add(taken.value, 0, taken.value.length)
                fill(next + 1, place.start + taken.length)
      fill(0, 0)
      out.toString

private[expand] object MessageText:

  private val Numbered = "\\$([1-9][0-9]*)".r

  /** What the characters of a call, a tag, a comment or a heading begin with. */
  private def mayHaveMarkup(text: String): Boolean =
    text.exists(char => char == '{' || char == '<' || char == '=')

  /** How many digits the number of one of `values` may have. */
  private def digitsOf(values: Vector[String]): Int = values.size.toString.length

  /** A `value`, and how many characters of the message it stands for. */
  private final case class Taken(value: String, length: Int)

  private final class Place(val start: Int, number: String):

    /** What stands here for `values`, whose numbers have no more than `most` digits. */
    def taken(values: Vector[String], most: Int): Option[Taken] =
      longest(values, number.take(most))

    @tailrec private def longest(values: Vector[String], digits: String): Option[Taken] =
      if digits.isEmpty then None
      else
        values.lift(digits.toInt - 1) match
          case Some(value) => Some(Taken(value, 1 + digits.length))
          case None        => longest(values, digits.init)
