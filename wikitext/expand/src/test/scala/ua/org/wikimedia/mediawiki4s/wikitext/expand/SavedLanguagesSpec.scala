package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Compares numbers, words and dates in every language with MediaWiki's own. */
class SavedLanguagesSpec extends AnyFlatSpec with Matchers:

  private val saved = SavedLanguages.in("/expansions/languages.jsonl")

  for id <- saved.ids do
    s"The calls $id" should "give in each language what MediaWiki gives" in {
      saved.check(id, Scripting.None)
    }
