package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

class RedirectsSpec extends AnyFlatSpec with Matchers:

  private def pages(fixture: String): Vector[ujson.Obj] =
    ujson
      .read(Fixtures.load("/redirects", fixture))("query")("pages")
      .arr
      .map(_.obj)
      .toVector
      .map(ujson.Obj.from(_))

  private def page(fixture: String, id: Int): ujson.Obj =
    pages(fixture).find(_.value.get("pageid").exists(_.num == id)).get

  private val every = Redirects.pageid ++ Redirects.title ++ Redirects.fragment

  "Redirects" should "read exactly the selected fields" in {
    Redirects(every)
      .decode(page("full", 101))
      .map(r => (r.pageid, r.ns, r.title, r.fragment)) shouldBe
      Vector(
        (PageId(201), Namespace.Main, "Example redirect", None),
        (PageId(202), Namespace.Main, "Example section redirect", Some("History"))
      )
    Redirects().decode(page("plain", 101)).map(r => (r.pageid, r.title)) shouldBe
      Vector((PageId(201), "Example redirect"), (PageId(202), "Example section redirect"))
    Redirects(Redirects.pageid).decode(page("plain", 101)).map(_.pageid) shouldBe Vector(
      PageId(201),
      PageId(202)
    )
  }

  it should "read the empty row of a redirect without a fragment, which PHP writes as []" in {
    val page = ujson.read("""{"pageid":1,"redirects":[[],{"fragment":"History"}]}""").obj
    Redirects(Redirects.fragment).decode(ujson.Obj.from(page)).map(_.fragment) shouldBe
      Vector(None, Some("History"))
    the[NoSuchElementException] thrownBy Redirects(Redirects.pageid).decode(ujson.Obj.from(page))
  }

  it should "give no rows for a page without redirects, and for a missing page" in {
    Redirects().decode(page("full", 102)) shouldBe empty
    Redirects().decode(pages("full").find(_.value.contains("missing")).get) shouldBe empty
  }

  it should "ask for the props its selection needs and no other" in {
    Redirects().name shouldBe "redirects"
    Redirects().params.toMap shouldBe
      Map("rdlimit" -> Single("max"), "rdprop" -> Multi(Seq("pageid", "title")))
    Redirects(Redirects.title ++ Redirects.fragment).params.toMap.apply("rdprop") shouldBe
      Multi(Seq("fragment", "title"))
    val ignored = RedirectsParams().prop(RedirectsParams.Prop.Fragment)
    Redirects(Redirects.pageid, ignored).params.toMap.apply("rdprop") shouldBe Multi(Seq("pageid"))
    Redirects(
      Redirects.pageid,
      RedirectsParams().limit(3).show(RedirectsParams.Show.Fragment)
    ).params.toMap shouldBe Map(
      "rdshow" -> Multi(Seq("fragment")),
      "rdlimit" -> Single("3"),
      "rdprop" -> Multi(Seq("pageid"))
    )
  }

  it should "not compile a read of a field that was not selected" in {
    typeCheckErrors("Redirects().decode(page(\"plain\", 101)).head.fragment").head.message should
      include("value fragment is not a member of")
    typeCheckErrors(
      "Redirects(Redirects.pageid).decode(page(\"plain\", 101)).head.title"
    ).head.message should include("value title is not a member of")
    typeCheckErrors("Redirects.title ++ Redirects.title") should not be empty
  }

  it should "fail loudly when a selected field is missing from a row" in {
    val thrown = the[NoSuchElementException] thrownBy
      Redirects(Redirects.pageid).decode(ujson.Obj("redirects" -> ujson.Arr(ujson.Obj("ns" -> 0))))
    thrown.getMessage should include("pageid")
  }

  it should "read a slice as it reads a found page and work as a generator" in {
    Redirects().decodeSlice(page("plain", 101)) shouldBe Redirects().decode(page("plain", 101))
    Redirects.generator().generatorParams shouldBe
      Vector("generator" -> Single("redirects"), "grdlimit" -> Single("max"))
    Redirects.generator(RedirectsParams().limit(5)).generatorParams shouldBe
      Vector("generator" -> Single("redirects"), "grdlimit" -> Single("5"))
  }

  it should "give each page its redirects through the query engine, over several answers" in {
    val first = Reply.json(
      """{"continue":{"rdcontinue":"101|202","continue":"||"},"query":{"pages":[
        |{"pageid":101,"ns":0,"title":"Example","redirects":[{"pageid":201,"ns":0,"title":"A"}]},
        |{"pageid":102,"ns":0,"title":"Other"}]}}""".stripMargin
    )
    val second = Reply.json(
      """{"batchcomplete":true,"query":{"pages":[
        |{"pageid":101,"ns":0,"title":"Example","redirects":[{"pageid":202,"ns":0,"title":"B"}]},
        |{"pageid":102,"ns":0,"title":"Other"}]}}""".stripMargin
    )
    val asked = Seq(
      "action" -> "query",
      "prop" -> "redirects",
      "titles" -> "Example|Other",
      "rdlimit" -> "max",
      "rdprop" -> "pageid|title"
    )
    val backend = ScriptedBackend.sync(
      Step.api(asked*)(first),
      Step.api((asked :+ ("rdcontinue" -> "101|202") :+ ("continue" -> "||"))*)(second)
    )
    val wiki = Wiki(TestWiki.config, backend)
    val found = wiki.query
      .titles(Seq(PageTitle("Example"), PageTitle("Other")))
      .prop(Redirects())
      .pages
      .all
      .collect { case PageResult.Found(_, _, title, props, _) =>
        title -> props.redirects.map(_.title)
      }
    found shouldBe Vector("Example" -> Vector("A", "B"), "Other" -> Vector.empty)
    backend.assertExhausted()
  }
