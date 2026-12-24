package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.text.Normalizer
import java.util.regex.Pattern

/** A hashtag of edit summaries, `#ExampleWeek2026`: `text` with its `#`, its letters composed. */
final case class Hashtag private (text: String):

  /** The tag without its `#`. */
  def word: String = text.stripPrefix(Hashtag.Sign)

  /** The whole tag in any case, so not as the beginning of a longer one, nor after a word, where a
    * link to a section has it.
    */
  private val whole = Pattern.compile(
    s"(?<!${Hashtag.Letter})${Pattern.quote(text)}(?!${Hashtag.Letter})",
    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
  )

  /** Whether `summary` has the tag. */
  def isIn(summary: String): Boolean = whole.matcher(Hashtag.composed(summary)).find()

object Hashtag:

  private val Sign = "#"

  /** A letter with its marks, a digit or `_`. */
  private val Letter = "[\\p{L}\\p{M}\\p{N}_]"
  private val Tag = s"$Sign$Letter+".r
  private val Number = s"$Sign\\p{N}+".r

  /** The hashtag `text` is: `#`, then letters, digits or `_`, not digits alone; else `None`. */
  def of(text: String): Option[Hashtag] =
    Some(composed(text)).filter(tag => Tag.matches(tag) && !Number.matches(tag)).map(Hashtag(_))

  private def composed(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC)
