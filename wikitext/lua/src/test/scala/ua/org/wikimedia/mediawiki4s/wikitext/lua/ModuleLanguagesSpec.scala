package ua.org.wikimedia.mediawiki4s.wikitext.lua

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.SavedLanguages
import ua.org.wikimedia.mediawiki4s.wikitext.languagenames.AllLanguageNames

/** Compares what `mw.language` has of each language with MediaWiki's own. */
class ModuleLanguagesSpec extends AnyFlatSpec with Matchers:

  private val saved = SavedLanguages.in("/modules/languages.jsonl")

  /** Where MediaWiki's own answer is a mistake: what `SavedLanguagesSpec` of the expansion tells of
    * these languages.
    */
  private val Differs = Map("module-numbers" -> Set("apc"), "module-plural" -> Set("ksh"))

  for id <- saved.ids do
    s"The calls $id" should "give in each language what MediaWiki gives" in {
      saved.check(id, LuaModules().naming(AllLanguageNames), Differs.getOrElse(id, Set.empty))
    }
