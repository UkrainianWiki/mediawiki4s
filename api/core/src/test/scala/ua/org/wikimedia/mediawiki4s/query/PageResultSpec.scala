package ua.org.wikimedia.mediawiki4s.query

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.query.PageResult.*
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

class PageResultSpec extends AnyFlatSpec with Matchers:

  private def page(json: String): PageResult[Int, String] =
    PageResult.fromPage(ujson.read(json).obj)(7, "slice")

  "fromPage" should "classify a page object" in {
    page("""{"pageid":1,"ns":0,"title":"A"}""") should matchPattern {
      case Found(PageId(1L), Namespace.Main, PageTitle("A"), 7, _) =>
    }
    page("""{"ns":0,"title":"A","missing":true}""") shouldBe Missing(Some(PageTitle("A")), None)
    page("""{"pageid":9,"missing":true}""") shouldBe Missing(None, Some(PageId(9L)))
    page("""{"ns":6,"title":"File:Shared.jpg","missing":true,"known":true}""") should matchPattern {
      case Known(Namespace.File, PageTitle("File:Shared.jpg"), "slice", _) =>
    }
    // errorformat=plaintext: ApiPageSet formats the reason as a message object
    page(
      """{"title":"Bad<Title","invalid":true,""" +
        """"invalidreason":{"code":"title-invalid-characters","text":"bad"}}"""
    ) shouldBe Invalid(PageTitle("Bad<Title"), Some("bad"))
    page("""{"ns":-1,"title":"Special:Version","special":true}""") shouldBe
      Special(PageTitle("Special:Version"))
    intercept[NoSuchElementException](page("""{"ns":0,"title":"A"}"""))
  }

  it should "read a reason given as a bare string, the form of errorformat=bc" in {
    page("""{"title":"Bad<Title","invalidreason":"bad","invalid":true}""") shouldBe
      Invalid(PageTitle("Bad<Title"), Some("bad"))
  }

  it should "give no reason for an invalid title without one" in {
    page("""{"title":"Bad<Title","invalid":true}""") shouldBe Invalid(PageTitle("Bad<Title"), None)
  }

  it should "not evaluate props for a page without any" in {
    noException should be thrownBy PageResult.fromPage(
      ujson.read("""{"ns":0,"title":"A","missing":true}""").obj
    )(sys.error("no"), sys.error("no"))
  }

  it should "evaluate only the found row for a found page and only the slice for a known one" in {
    PageResult.fromPage(ujson.read("""{"pageid":1,"ns":0,"title":"A"}""").obj)(
      7,
      sys.error("no slice")
    ) should matchPattern { case Found(PageId(1L), Namespace.Main, PageTitle("A"), 7, _) => }
    PageResult.fromPage(
      ujson.read("""{"ns":6,"title":"File:A.jpg","missing":true,"known":true}""").obj
    )(sys.error("no row"), "slice") should matchPattern {
      case Known(Namespace.File, PageTitle("File:A.jpg"), "slice", _) =>
    }
  }

  "map" should "change a found page's props and keep the other cases" in {
    Found(PageId(1L), Namespace.Main, PageTitle("A"), 7, ujson.Obj()).map(
      _ + 1
    ) should matchPattern { case Found(PageId(1L), Namespace.Main, PageTitle("A"), 8, _) =>
    }
    val known: PageResult[Int, Int] = Known(Namespace.File, PageTitle("File:A.jpg"), 7, ujson.Obj())
    known.map(_ + 1) should matchPattern {
      case Known(Namespace.File, PageTitle("File:A.jpg"), 7, _) =>
    }
    Missing(Some(PageTitle("A")), None).map((_: Int) + 1) shouldBe Missing(
      Some(PageTitle("A")),
      None
    )
    Found(PageId(1L), Namespace.Main, PageTitle("A"), 7, ujson.Obj()).title shouldBe Some(
      PageTitle("A")
    )
    Missing(None, Some(PageId(9L))).title shouldBe None
    Interwiki(PageTitle("fr:A"), "fr").title shouldBe Some(PageTitle("fr:A"))
  }

  it should "treat a flag that is false as not set" in {
    page("""{"pageid":1,"ns":0,"title":"A","missing":false}""") should matchPattern {
      case Found(PageId(1L), Namespace.Main, PageTitle("A"), 7, _) =>
    }
  }

  it should "name the page in the failure for a malformed page" in {
    intercept[NoSuchElementException](page("""{"pageid":41,"ns":0}""")).getMessage should include(
      "41"
    )
    intercept[NoSuchElementException](
      page("""{"ns":0,"title":"NoId"}""")
    ).getMessage should include(
      "NoId"
    )
    intercept[NoSuchElementException](
      page("""{"pageid":1,"title":"NoNs"}""")
    ).getMessage should include("NoNs")
    intercept[NoSuchElementException](
      page("""{"title":"NoNs","missing":true,"known":true}""")
    ).getMessage should include("NoNs")
  }

  it should "truncate the page in the failure message to 200 characters" in {
    val long = "x" * 500
    val message =
      intercept[NoSuchElementException](page(s"""{"pageid":1,"title":"$long"}""")).getMessage
    message should include("xxx")
    message.length should be < 400
  }
