package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.model
import ua.org.wikimedia.mediawiki4s.query.PageResult.*
import ua.org.wikimedia.mediawiki4s.query.QueryTestKit
import ua.org.wikimedia.mediawiki4s.testkit.*

class CategoryInfoSpec extends AnyFlatSpec with Matchers:

  "CategoryInfo" should "read a category's counts and be None elsewhere" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "titles" -> "Main Page|Category:Example|NoSuchPageXyz123",
        "prop" -> "info|categoryinfo"
      )(Reply.fixture("/info", "pages"))
    )
    val results = Wiki(TestWiki.config, backend).query
      .titles(
        Seq(PageTitle("Main Page"), PageTitle("Category:Example"), PageTitle("NoSuchPageXyz123"))
      )
      .prop(Info())
      .prop(CategoryInfo())
      .pages
      .all
    def of(title: String) = results.collectFirst { case Found(_, _, PageTitle(`title`), p, _) =>
      p.categoryinfo
    }
    of("Category:Example") shouldBe Some(Some(model.CategoryInfo(3, 1, 1, 1)))
    of("Main Page") shouldBe Some(None)
    results.collect { case m: Missing => m } should have size 1
    backend.assertExhausted()
  }

  it should "read a slice as it reads a found page and send no parameter" in {
    val module = CategoryInfo()
    module.params shouldBe empty
    module.decodeSlice(ujson.Obj("pageid" -> 1)) shouldBe None
    module.decode(ujson.Obj("pageid" -> 1)) shouldBe None
    module.decode(
      ujson.Obj(
        "categoryinfo" -> ujson.Obj(
          "size" -> 2,
          "pages" -> 1,
          "files" -> 0,
          "subcats" -> 1,
          "hidden" -> true
        )
      )
    ) shouldBe
      Some(model.CategoryInfo(2, 1, 0, 1, true))
  }

  it should "fail naming the key and the reader's reason for a malformed categoryinfo" in {
    val module = CategoryInfo()
    val mistyped = the[IllegalArgumentException] thrownBy module.decode(
      ujson.Obj("categoryinfo" -> ujson.Obj("size" -> "two", "pages" -> 1, "files" -> 0))
    )
    mistyped.getMessage should (startWith("categoryinfo: ") and include("size"))
    mistyped.getMessage should include("\"two\"")
    val notAnObject =
      the[IllegalArgumentException] thrownBy module.decode(ujson.Obj("categoryinfo" -> 5))
    notAnObject.getMessage shouldBe "categoryinfo: not an object: 5"
  }

  it should "give one Missing per title over the missing generator pages" in {
    val generated = Seq("generator" -> "links", "gpllimit" -> "max")
    val base = Seq("action" -> "query", "prop" -> "categoryinfo")
    val backend = ScriptedBackend.sync(
      Step.api(base ++ generated*)(Reply.fixture("/query", "all_missing1")),
      Step.api(
        base ++ generated ++ Seq("gplcontinue" -> "1|0|Example_C", "continue" -> "gplcontinue||")*
      )(Reply.fixture("/query", "all_missing2"))
    )
    Wiki(TestWiki.config, backend).query
      .generator(QueryTestKit.links)
      .prop(CategoryInfo())
      .pages
      .all shouldBe Vector(
      Missing(Some(PageTitle("Example A")), None),
      Missing(Some(PageTitle("Example B")), None),
      Missing(Some(PageTitle("Example C")), None)
    )
    backend.assertExhausted()
  }

  it should "refuse a caller's cicontinue inside F, sending nothing" in {
    val backend = ScriptedBackend.sync()
    val query = Wiki(TestWiki.config, backend).query
      .titles(Seq(PageTitle("Category:Example")))
      .prop(CategoryInfo(CategoryInfoParams().continue("Example")))
      .pages
    (the[IllegalArgumentException] thrownBy query.all).getMessage shouldBe
      "cicontinue is set: the query engine continues prop=categoryinfo itself; resume a query " +
      "from its pager's continuation instead"
    backend.sent shouldBe empty
    backend.assertExhausted()
  }
