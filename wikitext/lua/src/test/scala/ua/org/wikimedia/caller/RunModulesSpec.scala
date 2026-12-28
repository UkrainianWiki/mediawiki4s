package ua.org.wikimedia.caller

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Answers, Expander, Limits, PageSource}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.{LuaLimits, LuaModules}

/** Runs a module as a user of the library does, who sees only what is public. */
class RunModulesSpec extends AnyFlatSpec with Matchers:

  private val pages = PageSource.of(
    Map(
      PageTitle("Модуль:Привіт") ->
        "local p = {} function p.who(frame) return 'Привіт, ' .. frame.args[1] end return p"
    )
  )

  "A module" should "run for a caller outside the library" in {
    val answers = Answers.saved
    for modules <- Vector(LuaModules(), LuaModules(LuaLimits.Default).without(Set("mw.wikibase")))
    do
      val expander = Expander(answers.site, pages, Limits.Default, modules)
      val done = expander.expand(PageTitle("Зразок"), "{{#invoke:Привіт|who|світе}}!", answers.at)
      done.text shouldBe "Привіт, світе!"
      done.problems shouldBe empty
  }
