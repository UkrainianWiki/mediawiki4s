package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Compares numbers, words and dates in every language with MediaWiki's own. */
class SavedLanguagesSpec extends AnyFlatSpec with Matchers:

  private val saved = SavedLanguages.in("/expansions/languages.jsonl")

  /** Where MediaWiki's own answer is a mistake, by the calls and the languages. In `apc` a digit is
    * read back as an Arabic one. For `ksh` a program takes only a whole 1 for one: `1.0`, `-1` and
    * what is no number have the form of many.
    */
  private val Differs = Map(
    "numbers" -> Set("apc"),
    "numbers-plain" -> Set("apc"),
    "plural" -> Set("apc", "ksh")
  )

  for id <- saved.ids do
    s"The calls $id" should "give in each language what MediaWiki gives" in {
      saved.check(id, Scripting.None, Differs.getOrElse(id, Set.empty))
    }
