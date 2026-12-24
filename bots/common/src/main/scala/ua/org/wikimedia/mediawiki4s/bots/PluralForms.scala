package ua.org.wikimedia.mediawiki4s.bots

import java.util.Locale

import net.xyzsd.plurals.{PluralRule, PluralRuleType}

/** The plural forms of a language for whole numbers, by CLDR's rules; one form for all of them in a
  * language CLDR has no rule for.
  */
private[bots] final case class PluralForms(language: String):

  private val rule =
    PluralRule.createOrDefault(Locale.forLanguageTag(language), PluralRuleType.CARDINAL)

  /** The categories that whole numbers fall in, in CLDR's order: zero, one, two, few, many, other.
    */
  private val categories = PluralForms.Samples.map(rule.select(_)).distinct.sorted

  /** How many forms the language has. */
  def size: Int = categories.size

  /** The form of `forms` that goes with the number; `None` when its own was left out. */
  def of[A](number: Long, forms: Vector[A]): Option[A] =
    forms.lift(categories.indexOf(rule.select(number)))

private object PluralForms:

  /** Numbers of every category of every language: the rules go by a number's last two digits, or by
    * whether it is so many millions.
    */
  private val Samples: Vector[Long] = Vector.range(0L, 200L) :+ 1_000_000L
