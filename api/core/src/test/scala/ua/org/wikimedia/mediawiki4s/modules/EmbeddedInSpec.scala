package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageRef, PageTitle}

class EmbeddedInSpec extends AnyFlatSpec with Matchers:

  private val firstParams = Seq(
    "action" -> "query",
    "list" -> "embeddedin",
    "eititle" -> "Template:Example",
    "eilimit" -> "max"
  )
  private def first(reply: Reply) = Step.api(firstParams*)(reply)
  private def second(reply: Reply) =
    Step.api(firstParams ++ Seq("eicontinue" -> "0|3", "continue" -> "-||")*)(reply)

  private def page(name: String) = Reply.fixture("/embeddedin", name)

  "EmbeddedIn" should "follow the continuation and read the redirect flag" in {
    val backend = ScriptedBackend.sync(first(page("page1")), second(page("page2")))
    val r = Wiki(TestWiki.config, backend).pager(EmbeddedIn(PageTitle("Template:Example"))).all
    r.map(_.title) shouldBe Vector("Article One", "Article Two", "Template:Example/doc")
    r.map(_.redirect) shouldBe Vector(false, true, false)
    backend.assertExhausted()
  }

  "EmbeddedInParams" should "yield prefixed wire names" in {
    EmbeddedInParams(PageRef.page(PageTitle("Template:Example")))
      .namespace(Namespace.Main, Namespace.File)
      .limit(10)
      .filterredir(EmbeddedInParams.Filterredir.Nonredirects)
      .toParams
      .toMap shouldBe Map(
      "eititle" -> Single("Template:Example"),
      "einamespace" -> Multi(Seq("0", "6")),
      "eilimit" -> Single("10"),
      "eifilterredir" -> Single("nonredirects")
    )
    EmbeddedInParams(PageRef.Id(PageId(7))).toParams shouldBe Vector("eipageid" -> Single("7"))
  }

  "EmbeddedIn" should "serve as a generator" in {
    EmbeddedIn(PageTitle("Template:Example")).generatorParams.toMap shouldBe Map(
      "generator" -> Single("embeddedin"),
      "geititle" -> Single("Template:Example"),
      "geilimit" -> Single("max")
    )
  }
