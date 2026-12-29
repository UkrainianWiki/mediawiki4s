package ua.org.wikimedia.mediawiki4s.wikibase

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.modules.ModuleUnavailable
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikibase.model.UsedEntity

/** `prop=wbentityusage`, scripted on hand-built answers whose keys follow
  * `ApiPropsEntityUsage::formatResult`.
  */
class WbEntityUsageSpec extends AnyFlatSpec with Matchers:

  private val names = Vector("Example A", "Example B", "Example C")

  private def step(more: (String, String)*)(reply: Reply): Step = Step.api(
    Vector(
      "action" -> "query",
      "prop" -> "wbentityusage",
      "titles" -> names.mkString("|"),
      "wbeulimit" -> "max"
    ) ++ more*
  )(reply)

  private def usage(steps: Step*): Map[String, Vector[UsedEntity]] =
    val backend = ScriptedBackend.sync(steps*)
    val pages = Wiki(TestWiki.config, backend).query
      .titles(names.map(PageTitle(_)))
      .prop(WbEntityUsage())
      .pages
      .all
    backend.assertExhausted()
    pages.collect { case PageResult.Found(_, _, title, page, _) =>
      title.value -> page.wbentityusage
    }.toMap

  "WbEntityUsage" should "read what each page takes, nothing for one without items" in {
    usage(step()(Reply.fixture("/wikibase", "usage"))) shouldBe Map(
      "Example A" -> Vector(
        UsedEntity("Q101", Vector("C.P102", "O")),
        UsedEntity("Q102", Vector("L.en"))
      ),
      "Example B" -> Vector.empty
    )
  }

  it should "join the items of two answers, and one that was cut in two" in {
    def answer(more: String, page: String): Reply = Reply.json(
      s"""{$more,"query":{"pages":[{"pageid":201,"ns":0,"title":"Example A",
         |"wbentityusage":$page}]}}""".stripMargin
    )
    usage(
      step()(
        answer(
          """"continue":{"wbeucontinue":"201|Q102|L.en","continue":"||"}""",
          """{"Q101":{"aspects":["S"]},"Q102":{"aspects":["C.P102","C.P103"]}}"""
        )
      ),
      step("wbeucontinue" -> "201|Q102|L.en", "continue" -> "||")(
        answer(
          """"batchcomplete":true""",
          """{"Q102":{"aspects":["L.en"]},"Q103":{"aspects":["T"]}}"""
        )
      )
    ) shouldBe Map(
      "Example A" -> Vector(
        UsedEntity("Q101", Vector("S")),
        UsedEntity("Q102", Vector("C.P102", "C.P103", "L.en")),
        UsedEntity("Q103", Vector("T"))
      )
    )
  }

  it should "fail with ModuleUnavailable on a wiki without Wikibase" in {
    val unknown = Reply.json(
      """{"batchcomplete":true,"warnings":[{"code":"unrecognizedvalues","text":"x",
        |"data":{"values":["wbentityusage"]},"module":"query"}],"query":{}}""".stripMargin
    )
    the[ModuleUnavailable] thrownBy usage(step()(unknown)) shouldBe
      ModuleUnavailable("query+wbentityusage")
  }

  it should "refuse a continuation of the caller, which the engine owns" in {
    val module = WbEntityUsage(WbEntityUsageParams().continue("201|Q101|S"))
    (the[IllegalArgumentException] thrownBy module.params).getMessage should
      startWith("wbeucontinue is set")
  }

  it should "fail loudly for an item without aspects" in {
    val page = ujson.Obj("wbentityusage" -> ujson.Obj("Q101" -> ujson.Obj()))
    (the[IllegalArgumentException] thrownBy WbEntityUsage().decode(page)).getMessage should
      include("key aspects is absent")
  }
