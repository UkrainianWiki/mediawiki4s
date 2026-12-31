package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.query.PageResult.Found
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.PageTitle

class PagePropsSpec extends AnyFlatSpec with Matchers:

  private val item = PageProps(PagePropsParams().prop("wikibase_item"))

  "PageProps" should "read the properties of each page, over the parts of an answer" in {
    val asked = Seq(
      "action" -> "query",
      "titles" -> "Atom|Lens|Rook",
      "prop" -> "pageprops",
      "ppprop" -> "wikibase_item"
    )
    def page(id: Int, title: String, props: String) =
      s"""{"pageid":$id,"ns":0,"title":"$title"$props}"""
    val backend = ScriptedBackend.sync(
      Step.api(asked*)(
        Reply.json(
          s"""{"continue":{"ppcontinue":"103","continue":"||"},"query":{"pages":[${page(
              101,
              "Atom",
              ""","pageprops":{"wikibase_item":"Q101"}"""
            )},${page(102, "Lens", "")},${page(103, "Rook", "")}]}}"""
        )
      ),
      Step.api((asked ++ Seq("ppcontinue" -> "103", "continue" -> "||"))*)(
        Reply.json(
          s"""{"batchcomplete":true,"query":{"pages":[${page(101, "Atom", "")},${page(
              102,
              "Lens",
              ""
            )},${page(103, "Rook", ""","pageprops":{"wikibase_item":"Q103"}""")}]}}"""
        )
      )
    )
    val pages = Wiki(TestWiki.config, backend).query
      .titles(Seq(PageTitle("Atom"), PageTitle("Lens"), PageTitle("Rook")))
      .prop(item)
      .pages
      .all
    pages.collect { case Found(_, _, title, p, _) => title.value -> p.pageprops } shouldBe Vector(
      "Atom" -> Map("wikibase_item" -> "Q101"),
      "Lens" -> Map.empty,
      "Rook" -> Map("wikibase_item" -> "Q103")
    )
    backend.assertExhausted()
  }

  it should "ask for the properties that are named, and for all without a name" in {
    item.params shouldBe Vector("ppprop" -> Multi(Seq("wikibase_item")))
    PageProps().params shouldBe empty
  }

  it should "read a slice as a found page, and an empty array as no properties" in {
    item.decodeSlice(ujson.Obj("pageid" -> 1)) shouldBe empty
    item.decode(ujson.Obj("pageprops" -> ujson.Arr())) shouldBe empty
  }

  it should "fail naming the key for a property that is not a text" in {
    val wrong = ujson.Obj("pageprops" -> ujson.Obj("example" -> ujson.Arr(1)))
    (the[IllegalArgumentException] thrownBy item.decode(wrong)).getMessage should
      (startWith("pageprops: ") and include("example"))
  }

  it should "refuse a continuation that the engine follows by itself" in {
    (the[IllegalArgumentException] thrownBy
      PageProps(PagePropsParams().continue("1")).params).getMessage should
      startWith("ppcontinue is set")
  }
