package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.Namespace

/** `list=allredirects`: each redirect's own id with the page it leads to. */
class AllRedirectsSpec extends AnyFlatSpec with Matchers:

  private def fixture(name: String) = Reply.fixture("/allredirects", name)

  private val every =
    AllRedirects.ids ++ AllRedirects.title ++ AllRedirects.fragment ++ AllRedirects.interwiki

  private val everyRequest = Seq(
    "action" -> "query",
    "list" -> "allredirects",
    "arprop" -> "fragment|ids|interwiki|title",
    "arlimit" -> "max"
  )

  "AllRedirects" should "send its props and the limit max, and read every field" in {
    val backend = ScriptedBackend.sync(Step.api(everyRequest*)(fixture("full")))
    val rows = Wiki(TestWiki.config, backend).pager(AllRedirects(every)).step(None).items
    backend.assertExhausted()
    rows.map(row => (row.fromid, row.ns, row.title, row.fragment, row.interwiki)) shouldBe Vector(
      (PageId(1201), Namespace.Main, "Example target", None, None),
      (PageId(1202), Namespace.Main, "Example target", Some("Example section"), None),
      (PageId(1203), Namespace.Main, "Example article", None, Some("de"))
    )
  }

  it should "follow the continuation" in {
    val backend = ScriptedBackend.sync(
      Step.api(everyRequest*)(fixture("full")),
      Step.api(
        (everyRequest ++ Seq("arcontinue" -> "Example_target|1204", "continue" -> "-||"))*
      )(fixture("next"))
    )
    val rows = Wiki(TestWiki.config, backend).pager(AllRedirects(every)).all
    backend.assertExhausted()
    rows.map(_.fromid) shouldBe Vector(PageId(1201), PageId(1202), PageId(1203), PageId(1204))
  }

  it should "read the default prop, the target's title" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "list" -> "allredirects",
        "arprop" -> "title",
        "arlimit" -> "max"
      )(
        fixture("plain")
      )
    )
    val rows = Wiki(TestWiki.config, backend).pager(AllRedirects()).all
    backend.assertExhausted()
    rows.map(row => (row.ns, row.title)) shouldBe Vector(
      (Namespace.Main, "Example target"),
      (Namespace.Main, "Example target")
    )
  }

  it should "send the params' own parameters and limit" in {
    AllRedirects(
      AllRedirects.ids,
      AllRedirectsParams().namespace(Namespace.Project).limit(20)
    ).params shouldBe
      Vector(
        "arprop" -> Multi(Seq("ids")),
        "arnamespace" -> Single("4"),
        "arlimit" -> Single("20")
      )
  }

  it should "give the redirect pages as a generator, without the selection" in {
    AllRedirects(
      AllRedirects.ids,
      AllRedirectsParams().namespace(Namespace.Project)
    ).generatorParams shouldBe
      Vector(
        "generator" -> Single("allredirects"),
        "garnamespace" -> Single("4"),
        "garlimit" -> Single("max")
      )
  }
