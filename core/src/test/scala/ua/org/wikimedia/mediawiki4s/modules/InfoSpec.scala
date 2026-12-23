package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.model.Protection
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.query.PageResult.*
import ua.org.wikimedia.mediawiki4s.query.QueryTestKit
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}

class InfoSpec extends AnyFlatSpec with Matchers:

  private def info(pairs: (String, String)*)(reply: Reply) =
    Step.api(
      Seq("action" -> "query", "titles" -> "Main Page|Category:Example|NoSuchPageXyz123") ++ pairs*
    )(reply)

  private def pages = Reply.fixture("/info", "pages")

  private def wiki(backend: ScriptedBackend[Identity]) = Wiki(TestWiki.config, backend)

  private def titles = Seq("Main Page", "Category:Example", "NoSuchPageXyz123")

  private def byTitle[R](results: Vector[PageResult[R]], title: String): PageResult[R] =
    results.find(_.title.contains(title)).getOrElse(fail(s"no result for $title"))

  "Info" should "send no inprop by default and read the always-present fields" in {
    val backend = ScriptedBackend.sync(info("prop" -> "info")(pages))
    val results = wiki(backend).query.titles(titles).prop(Info()).pages.all
    byTitle(results, "Main Page") match
      case Found(PageId(101L), 0, "Main Page", p, _) =>
        (
          p.info.contentmodel,
          p.info.touched,
          p.info.lastrevid,
          p.info.length,
          p.info.redirect
        ) shouldBe (
          Some("wikitext"),
          Some(Instant.parse("2026-01-01T00:00:00Z")),
          Some(RevisionId(201)),
          Some(1234),
          false
        )
      case other => fail(s"not the found page: $other")
    byTitle(results, "NoSuchPageXyz123") shouldBe Missing(Some("NoSuchPageXyz123"), None)
    backend.assertExhausted()
  }

  it should "send the selection as sorted inprop and read its fields" in {
    val backend =
      ScriptedBackend.sync(info("prop" -> "info", "inprop" -> "protection|talkid|url")(pages))
    val module = Info(Info.default ++ Info.url ++ Info.protection ++ Info.talkid)
    val results = wiki(backend).query.titles(titles).prop(module).pages.all
    byTitle(results, "Main Page") match
      case Found(_, _, _, p, _) =>
        p.info.fullurl shouldBe Some("https://example.org/wiki/Main_Page")
        p.info.protection.get.head shouldBe Protection("edit", "sysop", "infinity")
        p.info.talkid shouldBe Some(PageId(102))
      case other => fail(s"not the found page: $other")
    backend.assertExhausted()
  }

  it should "keep its values when a later or an earlier fragment has no info keys" in {
    val page = ujson
      .read(Fixtures.load("/info", "pages"))("query")("pages")
      .arr
      .find(_("title").str == "Main Page")
      .get
      .obj
    val full = Info.default.decode(page)
    val bare = Info.default.decode(ujson.Obj("pageid" -> 101))
    Info.default.merge(full, bare).touched should be(defined)
    Info.default.merge(bare, full).touched should be(defined)
    bare.redirect shouldBe false
  }

  it should "read nothing for the missing pages of a generator" in {
    val generated = Seq("generator" -> "links", "gpllimit" -> "max")
    val base = Seq("action" -> "query", "prop" -> "info")
    val backend = ScriptedBackend.sync(
      Step.api(base ++ generated*)(Reply.fixture("/query", "all_missing1")),
      Step.api(
        base ++ generated ++ Seq("gplcontinue" -> "1|0|Example_C", "continue" -> "gplcontinue||")*
      )(Reply.fixture("/query", "all_missing2"))
    )
    wiki(backend).query
      .generator(QueryTestKit.links)
      .prop(Info())
      .pages
      .all shouldBe Vector(
      Missing(Some("Example A"), None),
      Missing(Some("Example B"), None),
      Missing(Some("Example C"), None)
    )
    backend.assertExhausted()
  }

  it should "send an empty inprop never, and decode without failing" in {
    InfoParams().toParams shouldBe empty
    Info().params shouldBe empty
    Info(Info.url).params.map((name, _) => name) shouldBe Vector("inprop")
  }

  "the row" should "hold exactly the props requested" in {
    summon[
      Info.default.Row =:= (
          contentmodel: Option[String],
          pagelanguage: Option[String],
          touched: Option[Instant],
          lastrevid: Option[RevisionId],
          length: Option[Int],
          redirect: Boolean,
          newpage: Boolean
      )
    ]
    typeCheckErrors(
      "Wiki(TestWiki.config, ScriptedBackend.sync()).query.titles(Seq(\"A\")).prop(Info()).pages.all.collect { case Found(_, _, _, p, _) => p.revisions }"
    ).head.message should include("value revisions is not a member of")
  }

  it should "refuse a caller's incontinue inside F, sending nothing" in {
    val backend = ScriptedBackend.sync()
    val query =
      wiki(backend).query.titles(Seq("A")).prop(Info(Info.url, InfoParams().continue("7"))).pages
    (the[IllegalArgumentException] thrownBy query.all).getMessage shouldBe
      "incontinue is set: the query engine continues prop=info itself; resume a query from its " +
      "pager's continuation instead"
    backend.sent shouldBe empty
    backend.assertExhausted()
  }
