package ua.org.wikimedia.mediawiki4s.bots.metrics.input

import java.text.Normalizer
import java.util.regex.Pattern

/** A hashtag of edit summaries, `#ExampleWeek2026`: `text` with its `#`, its letters composed. */
final case class Hashtag private (text: String):

  /** The tag without its `#`. */
  def word: String = text.stripPrefix(Hashtag.Sign)

  /** The whole tag in any case: not as the beginning of a longer one, nor glued to a word. */
  private val whole = Pattern.compile(
    s"(?<!${Hashtag.Letter})${Pattern.quote(text)}(?!${Hashtag.Letter})",
    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
  )

  /** Whether `summary` has the tag, outside what is no hashtag: the edited section's heading, which
    * the wiki writes as a comment by itself, the target of a link, a section's too, and an address.
    *
    * It decides what a pass over the history files picks: another rule here, or in what is no
    * hashtag, needs another [[KeptEdits.Format]].
    */
  def isIn(summary: String): Boolean =
    def typed = Hashtag.NoTags.foldLeft(Hashtag.composed(summary)) { (text, noTag) =>
      noTag.replaceAllIn(text, " ")
    }
    // Most summaries have no sign at all, and nothing composes to one.
    summary.contains(Hashtag.Sign) && whole.matcher(typed).find()

object Hashtag:

  private[metrics] val Sign = "#"

  /** A letter with its marks, a digit or `_`. */
  private val Letter = "[\\p{L}\\p{M}\\p{N}_]"
  private val Tag = s"$Sign$Letter+".r
  private val Number = s"$Sign\\p{N}+".r

  private val Heading = """(?s)/\*.*?\*/""".r

  /** The target of a link, up to its label or its end. */
  private val LinkTarget = """\[\[[^\[\]|]*(?=\||\]\])""".r
  private val Address = """//[\p{L}\p{N}][^\s\[\]<>"|]*""".r

  /** Another one needs another [[KeptEdits.Format]] too. */
  private val NoTags = Vector(Heading, LinkTarget, Address)

  /** The hashtag `text` is: `#`, then letters, digits or `_`, not digits alone; else `None`. */
  def of(text: String): Option[Hashtag] =
    Some(composed(text)).filter(tag => Tag.matches(tag) && !Number.matches(tag)).map(Hashtag(_))

  private def composed(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC)
