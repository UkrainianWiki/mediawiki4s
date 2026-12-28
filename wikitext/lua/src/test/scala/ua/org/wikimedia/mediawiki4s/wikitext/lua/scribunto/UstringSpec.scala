package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import ua.org.wikimedia.mediawiki4s.wikitext.lua.{LuaModules, SavedModules}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind

/** What the saved pages do not tell of `mw.ustring`: long patterns, long texts and the limits. */
class UstringSpec extends AnyFlatSpec with Matchers:

  private val saved = SavedModules.answers

  /** What a module gives whose function does `body`. */
  private def run(body: String): Expansion =
    val module = s"local U, p = mw.ustring, {} function p.f() $body end return p"
    Expander(
      saved.site,
      PageSource.of(Map(PageTitle("Модуль:M") -> module)),
      Limits.Default,
      LuaModules()
    ).expand(Expanding.Page, "{{#invoke:M|f}}", saved.at)

  "A pattern of thousands of repeats" should "not run out of stack" in {
    run("return (U.find(('a'):rep(3000), ('a*'):rep(4999)))").text shouldBe "1"
    run("return (U.find(('ї'):rep(3000), ('ї?'):rep(3333)))").text shouldBe "1"
  }

  "A pattern that tries every way" should "end at the limit of work" in {
    val endless = run("return pcall(U.find, ('a'):rep(200), ('a*'):rep(20) .. 'b')")
    endless.problems.map(_.kind) shouldBe Vector(Kind.OverLimit("luaWork"))
  }

  "A long text" should "be read by its characters without going over it each time" in {
    val body =
      "local s, n = ('їa'):rep(50000), 0 " +
        "for i = 1, U.len(s) do if U.sub(s, i, i) == 'a' then n = n + 1 end end return n"
    run(body).text shouldBe "50000"
  }

  "The normal forms" should "be those of Scribunto's own test" in {
    // The one line that Scribunto has of Unicode's NormalizationTest.txt
    val forms = Vector("NFC" -> "1e0c 307", "NFD" -> "44 323 307")
    val texts = Vector("0x1e0a, 0x323", "0x1e0c, 0x307", "0x44, 0x323, 0x307")
    for
      (form, expected) <- forms
      kind <- Vector(form, form.replace("NF", "NFK"))
      codes <- texts
    do
      val body = s"local t = {} for c in U.gcodepoint(U.to$kind(U.char($codes))) do " +
        "t[#t + 1] = ('%x'):format(c) end return table.concat(t, ' ')"
      run(body).text shouldBe expected
  }

  "require('ustring')" should "give the functions of mw.ustring" in {
    run("return require('ustring').upper('ї'), require('ustring').len('їж')").text shouldBe "Ї2"
  }
