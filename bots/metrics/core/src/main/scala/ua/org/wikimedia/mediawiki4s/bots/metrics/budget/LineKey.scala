package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.text.Normalizer
import java.util.Locale

/** What a line is known by in its fund and year: letters, digits and `-`. The bot makes it from the
  * line's name, and it stays when the name or the number changes.
  */
opaque type LineKey = String

object LineKey:

  /** The key of the workbook's own total, which no other line gets. */
  val Total: LineKey = "total"

  private val Written = """[\p{L}\p{M}\p{Nd}]+(?:-[\p{L}\p{M}\p{Nd}]+)*""".r
  private val Others = """[^\p{L}\p{M}\p{Nd}]+""".r
  private val Dashes = "^-+|-+$".r

  /** The key of a name without a letter or a digit. */
  private val Nameless = "line"

  private val MostLetters = 40

  /** The number of the second line of one name. */
  private val Second = 2

  /** The key that a cell has. */
  def read(text: String): Option[LineKey] = Some(text).filter(Written.matches)

  /** A key for the line of this `name` that is not one of those `taken`: `prizes`, or `prizes-2`
    * where another line has that.
    */
  def of(name: String, taken: Set[LineKey]): LineKey =
    free(bare(name, Nameless), of => of == Total || taken(of))

  /** The letters and digits of a `name` as a key has them, or `nameless` without any. */
  private[budget] def bare(name: String, nameless: String): String =
    val lower = Normalizer.normalize(name, Normalizer.Form.NFC).toLowerCase(Locale.ROOT)
    val whole = Dashes.replaceAllIn(Others.replaceAllIn(lower, "-"), "")
    val short = Dashes.replaceAllIn(cut(whole), "")
    if short.isEmpty then nameless else short

  /** `name`, or with a number, `name-2`, when it is one of those `taken`. */
  private[metrics] def free(name: String, taken: String => Boolean): String =
    (name +: LazyList.from(Second).map(number => s"$name-${number.toString}"))
      .find(!taken(_))
      .getOrElse(name)

  /** At most [[MostLetters]], and no half of a letter that takes two. */
  private def cut(text: String): String =
    if text.length <= MostLetters then text
    else
      val short = text.take(MostLetters)
      if short.last.isHighSurrogate then short.init else short

  extension (key: LineKey) def value: String = key

/** The id of a [[Source]] in its file. */
opaque type SourceId = String

object SourceId:
  def apply(id: String): SourceId = id
  extension (id: SourceId) def value: String = id
