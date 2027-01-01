package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import java.text.Normalizer
import java.util.Locale
import java.util.regex.Pattern

/** Whether a text names a person: a name of two words or more as whole words, in any case. A run of
  * spaces, line breaks and underscores is one space, as in the name of a file, and the apostrophes
  * `’`, `‘` and `ʼ` are `'`. A one-word name is ignored: it names too many.
  */
object NameMatch:

  private val Spaces = Pattern.compile("[\\s\\p{Z}_]+")
  private val Apostrophes = Pattern.compile("[’‘ʼ]")
  private val WordCharacter = "[\\p{L}\\p{M}\\p{N}]"

  def matches(text: String, names: Vector[String]): Boolean =
    Names(names).in(fold(text))

  /** `text` in the form that [[Names.in]] reads. */
  private[publicdomain] def fold(text: String): String =
    val composed = Normalizer.normalize(text, Normalizer.Form.NFC)
    val plain = Apostrophes.matcher(composed).replaceAll("'")
    Spaces.matcher(plain).replaceAll(" ").toLowerCase(Locale.ROOT)

  /** The names of one person, prepared once for many texts. */
  private[publicdomain] final class Names(names: Vector[String]):

    private val patterns: Vector[(String, Pattern)] =
      names
        .map(fold(_).strip)
        .filter(_.contains(' '))
        .distinct
        .map { name =>
          name -> Pattern.compile(s"(?<!$WordCharacter)${Pattern.quote(name)}(?!$WordCharacter)")
        }

    /** Whether the text, already folded, names the person. */
    def in(folded: String): Boolean =
      patterns.exists { (name, pattern) =>
        folded.contains(name) && pattern.matcher(folded).find()
      }
