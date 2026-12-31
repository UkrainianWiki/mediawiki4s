package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.title.{Category, CategoryName, Namespace, PageRef}
import ua.org.wikimedia.mediawiki4s.{ApiError, Wiki}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.query.{ListModule, QueryTestKit}
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.id.PageId

class CategoryMembersSpec extends AnyFlatSpec with Matchers:

  private val firstParams = Seq(
    "action" -> "query",
    "list" -> "categorymembers",
    "cmtitle" -> "Category:Test",
    "cmlimit" -> "max"
  )
  private def first(reply: Reply) = Step.api(firstParams*)(reply)
  private def second(reply: Reply) =
    Step.api(firstParams ++ Seq("cmcontinue" -> "page|TOKEN123|456", "continue" -> "||")*)(reply)

  private def page(name: String) = Reply.fixture("/categorymembers", name)

  "CategoryMembers" should "follow the whole continuation and keep member order" in {
    val backend = ScriptedBackend.sync(first(page("page1")), second(page("page2")))
    val members = Wiki(TestWiki.config, backend).pager(CategoryMembers(Category("Test"))).all
    members.map(_.title) shouldBe
      Vector("Article One", "Article Two", "Article Three", "Category:Subcategory")
    members.map(_.pageid) shouldBe Vector(PageId(1), PageId(2), PageId(3), PageId(4))
    backend.assertExhausted()
  }

  it should "send a category given by its name or its title as its title" in {
    def title(module: ListModule[?]) = module.params.toMap.get("cmtitle")
    title(CategoryMembers(CategoryName("Example files"))) shouldBe
      Some(Single("Category:Example files"))
    title(CategoryMembers(Category("Example files"))) shouldBe
      Some(Single("Category:Example files"))
  }

  it should "stop after the first response when two members are taken" in {
    val backend = ScriptedBackend.sync(first(page("page1")))
    val wiki = Wiki(TestWiki.config, backend)
    wiki.pager(CategoryMembers(Category("Test"))).take(2).map(_.title) shouldBe
      Vector("Article One", "Article Two")
    backend.assertExhausted()
  }

  it should "decode a query without categorymembers as no members" in {
    val backend = ScriptedBackend.sync(first(page("no_members")))
    Wiki(TestWiki.config, backend).pager(CategoryMembers(Category("Test"))).all shouldBe empty
    backend.assertExhausted()
  }

  it should "fail with ApiError on an API error response" in {
    val backend = ScriptedBackend.sync(first(Reply.fixture("/errors", "invalidcategory")))
    val error = intercept[ApiError](
      Wiki(TestWiki.config, backend).pager(CategoryMembers(Category("Test"))).all
    )
    error.code shouldBe "invalidcategory"
    error.info should include("not valid")
    backend.assertExhausted()
  }

  it should "give its parameters a g prefix as a generator" in {
    CategoryMembers(
      CategoryMembersParams(PageRef.category(Category("Example")))
        .namespace(Namespace.File)
        .limitMax()
    ).generatorParams.toMap shouldBe Map(
      "generator" -> Single("categorymembers"),
      "gcmtitle" -> Single("Category:Example"),
      "gcmnamespace" -> Multi(Seq("6")),
      "gcmlimit" -> Single("max")
    )
  }

  it should "generate the page set of a query" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "generator" -> "categorymembers",
        "gcmtitle" -> "Category:Example",
        "gcmlimit" -> "max"
      )(Reply.json(QueryTestKit.pagesJson(Seq("Article One"))))
    )
    Wiki(TestWiki.config, backend).query
      .generator(CategoryMembers(Category("Example")))
      .pages
      .all
      .map(_.title) shouldBe Vector(Some("Article One"))
    backend.assertExhausted()
  }

  it should "compose with a real prop module and follow the generator continuation" in {
    val gen = Seq(
      "action" -> "query",
      "generator" -> "categorymembers",
      "gcmtitle" -> "Category:Example",
      "gcmlimit" -> "max",
      "prop" -> "info"
    )
    def info(id: Int, title: String) =
      ujson.Obj(
        "pageid" -> id,
        "ns" -> 0,
        "title" -> title,
        "contentmodel" -> "wikitext",
        "pagelanguage" -> "en",
        "touched" -> "2026-01-01T00:00:00Z",
        "lastrevid" -> (500 + id),
        "length" -> 10
      )
    def body(pages: ujson.Obj*)(extra: (String, ujson.Value)*) = Reply.json(
      ujson.write(
        ujson.Obj.from(extra :+ ("query" -> ujson.Obj("pages" -> pages.toSeq)))
      )
    )
    val backend = ScriptedBackend.sync(
      Step.api(gen*)(
        body(info(1, "Article One"))(
          "continue" -> ujson.Obj("gcmcontinue" -> "page|X|2", "continue" -> "gcmcontinue||")
        )
      ),
      Step.api(gen ++ Seq("gcmcontinue" -> "page|X|2", "continue" -> "gcmcontinue||")*)(
        body(info(2, "Article Two"))("batchcomplete" -> true)
      )
    )
    val result = Wiki(TestWiki.config, backend).query
      .generator(CategoryMembers(Category("Example")))
      .prop(Info())
      .pages
      .all
    result.map(_.title) shouldBe Vector(Some("Article One"), Some("Article Two"))
    backend.assertExhausted()
  }

  "CategoryMembersParams" should "yield prefixed wire names" in {
    CategoryMembersParams(PageRef.category(Category("Test")))
      .limit(10)
      .namespace(Namespace.Main, Namespace.Category)
      .`type`(CategoryMembersParams.Type.Page, CategoryMembersParams.Type.Subcat)
      .toParams shouldBe Vector(
      "cmtitle" -> Single("Category:Test"),
      "cmlimit" -> Single("10"),
      "cmnamespace" -> Multi(Seq("0", "14")),
      "cmtype" -> Multi(Seq("page", "subcat"))
    )
    CategoryMembersParams(PageRef.Id(PageId(7))).toParams shouldBe Vector("cmpageid" -> Single("7"))
  }
