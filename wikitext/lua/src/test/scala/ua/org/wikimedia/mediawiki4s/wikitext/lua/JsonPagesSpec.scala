package ua.org.wikimedia.mediawiki4s.wikitext.lua

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind

/** `mw.loadJsonData` of pages whose titles do not tell what they hold. */
class JsonPagesSpec extends AnyFlatSpec with Matchers:

  private lazy val saved = Answers.savedIn("/modules/json.jsonl")

  "Pages of data" should "be read as MediaWiki reads them" in {
    val wrong = saved.pages.flatMap(SavedModules.difference(_, saved))
    withClue(wrong.take(5).mkString("\n", "\n", "\n"))(wrong shouldBe empty)
    saved.pages.size should be > 20
  }

  /** What a module gets of `name`, and the pages whose models were asked for. */
  private def told(name: String): (Expansion, Vector[PageTitle]) =
    val module = s"local p = {} function p.f() return mw.loadJsonData('$name').a end return p"
    val data = """{"a":"x"}"""
    val pages = Map("Модуль:M" -> module, "Дані" -> data, "Модуль:Д.json" -> data)
    val page = PageCase("a", "A", "{{#invoke:M|f}}", pages)
    val known = page.source
    val asked = mutable.ArrayBuffer.empty[PageTitle]
    val source = new PageSource:
      export known.{exist, pages}
      override def models(titles: Vector[PageTitle]): Map[PageTitle, String] =
        asked ++= titles
        Map.empty
    val done = Expander(saved.site, source, Limits.Default, LuaModules())
      .expand(Expanding.Page, page.text, saved.at)
    (done, asked.toVector)

  "A page of a model that nobody knows" should "leave the call as it is written" in {
    val (done, asked) = told("Дані")
    done.text shouldBe "{{#invoke:M|f}}"
    done.problems.map(_.kind) shouldBe Vector(Kind.PageNotKnown(PageTitle("Дані")))
    asked shouldBe Vector(PageTitle("Дані"))
  }

  "No model" should "be asked for when the title tells it or there is no page" in {
    val (done, asked) = told("Модуль:Д.json")
    done.text shouldBe "x"
    asked shouldBe empty
    val (missing, none) = told("Нема")
    missing.problems.map(_.kind) should not contain Kind.PageNotKnown(PageTitle("Нема"))
    none shouldBe empty
  }
