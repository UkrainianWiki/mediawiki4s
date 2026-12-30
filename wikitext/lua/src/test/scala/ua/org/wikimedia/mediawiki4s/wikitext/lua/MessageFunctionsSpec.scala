package ua.org.wikimedia.mediawiki4s.wikitext.lua

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind

/** `mw.message` over a wiki whose source tells of its messages. */
class MessageFunctionsSpec extends AnyFlatSpec with Matchers:

  private lazy val saved = Answers.savedIn("/modules/messages.jsonl")

  "Modules that ask for messages" should "get what MediaWiki tells them" in {
    val wrong = saved.pages.flatMap(SavedModules.difference(_, saved))
    withClue(wrong.take(5).mkString("\n", "\n", "\n"))(wrong shouldBe empty)
    saved.pages.size should be > 40
  }

  private def told(body: String, messages: (String, Option[String])*): Expansion =
    val page = PageCase(
      "a",
      "A",
      "{{#invoke:M|f}}",
      Map("Модуль:M" -> s"local p = {} function p.f() return tostring($body) end return p"),
      messages = messages.toMap
    )
    Expander(saved.site, page.source, Limits.Default, LuaModules())
      .expand(Expanding.Page, page.text, saved.at)

  "A message that nobody knows about" should "stop the module, also when it is the second" in {
    val asked = "mw.message.newFallbackSequence('one', 'two')"
    for what <- Vector("plain", "exists", "isBlank", "isDisabled") do
      val done = told(s"$asked:$what()", "one" -> None)
      done.text shouldBe "{{#invoke:M|f}}"
      done.problems.map(_.kind) shouldBe Vector(Kind.MessageNotKnown("two"))
      told(s"$asked:$what()", "one" -> Some("a")).problems shouldBe empty
  }

  it should "stop it for the software's own text though the wiki's is known" in {
    told("mw.message.new('one'):useDatabase(false):plain()", "one" -> Some("a")).problems
      .map(_.kind) shouldBe Vector(Kind.MessageNotKnown("one"))
  }
