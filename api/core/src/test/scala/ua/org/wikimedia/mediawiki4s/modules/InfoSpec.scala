package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.{DecodeError, Wiki}
import ua.org.wikimedia.mediawiki4s.model.Protection
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.query.PageResult.*
import ua.org.wikimedia.mediawiki4s.query.QueryTestKit
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

class InfoSpec extends AnyFlatSpec with Matchers:

  private def info(pairs: (String, String)*)(reply: Reply) =
    Step.api(
      Seq("action" -> "query", "titles" -> "Main Page|Category:Example|NoSuchPageXyz123") ++ pairs*
    )(reply)

  private def pages = Reply.fixture("/info", "pages")

  private def wiki(backend: ScriptedBackend[Identity]) = Wiki(TestWiki.config, backend)

  private def titles = Seq("Main Page", "Category:Example", "NoSuchPageXyz123")

  private def byTitle[R, P](results: Vector[PageResult[R, P]], title: String): PageResult[R, P] =
    results.find(_.title.contains(title)).getOrElse(fail(s"no result for $title"))

  /** One found page, "Example page", with the keys MediaWiki sends for every existing page. */
  private val infoFixture = ujson.Obj(
    "pageid" -> 101,
    "ns" -> 0,
    "title" -> "Example page",
    "contentmodel" -> "wikitext",
    "pagelanguage" -> "en",
    "touched" -> "2026-01-01T00:00:00Z",
    "lastrevid" -> 201,
    "length" -> 1234
  )

  private def infoWithout(key: String): ujson.Obj =
    ujson.Obj.from(infoFixture.value.filter((name, _) => name != key))

  /** The props of the one found page of an answer holding `page`, read with `Info()`. */
  private def onePage(page: ujson.Obj): (info: Info.default.Row) =
    val answer =
      ujson.Obj("batchcomplete" -> true, "query" -> ujson.Obj("pages" -> ujson.Arr(page)))
    val backend = ScriptedBackend.sync(
      Step.api(Seq("action" -> "query", "titles" -> "Example page", "prop" -> "info")*)(
        Reply.json(ujson.write(answer))
      )
    )
    val results = wiki(backend).query.titles(Seq(PageTitle("Example page"))).prop(Info()).pages.all
    backend.assertExhausted()
    results match
      case Vector(Found(_, _, _, props, _)) => props
      case other                            => fail(s"not one found page: $other")

  "Info.default" should "read plain what every existing page has" in {
    val row = onePage(infoFixture).info
    val touched: Instant = row.touched
    val lastrevid: RevisionId = row.lastrevid
    val length: Int = row.length
    val model: String = row.contentmodel
    val language: String = row.pagelanguage
    (touched, lastrevid, length, model, language) shouldBe (
      Instant.parse("2026-01-01T00:00:00Z"),
      RevisionId(201),
      1234,
      "wikitext",
      "en"
    )
  }

  it should "fail a found page without touched" in {
    val error = intercept[DecodeError](onePage(infoWithout("touched")))
    error.getMessage should startWith("prop info could not decode page \"Example page\", pageid ")
  }

  "Info" should "send no inprop by default and read the always-present fields" in {
    val backend = ScriptedBackend.sync(info("prop" -> "info")(pages))
    val results = wiki(backend).query.titles(titles.map(PageTitle(_))).prop(Info()).pages.all
    byTitle(results, "Main Page") match
      case Found(PageId(101L), Namespace.Main, PageTitle("Main Page"), p, _) =>
        (
          p.info.contentmodel,
          p.info.touched,
          p.info.lastrevid,
          p.info.length,
          p.info.redirect
        ) shouldBe (
          "wikitext",
          Instant.parse("2026-01-01T00:00:00Z"),
          RevisionId(201),
          1234,
          false
        )
      case other => fail(s"not the found page: $other")
    byTitle(results, "NoSuchPageXyz123") shouldBe Missing(Some(PageTitle("NoSuchPageXyz123")), None)
    backend.assertExhausted()
  }

  it should "send the selection as sorted inprop and read its fields" in {
    val backend =
      ScriptedBackend.sync(info("prop" -> "info", "inprop" -> "protection|talkid|url")(pages))
    val module = Info(Info.default ++ Info.url ++ Info.protection ++ Info.talkid)
    val results = wiki(backend).query.titles(titles.map(PageTitle(_))).prop(module).pages.all
    byTitle(results, "Main Page") match
      case Found(_, _, _, p, _) =>
        p.info.fullurl shouldBe "https://example.org/wiki/Main_Page"
        p.info.protection.head shouldBe Protection("edit", "sysop", "infinity")
        p.info.talkid shouldBe Some(PageId(102))
      case other => fail(s"not the found page: $other")
    backend.assertExhausted()
  }

  it should "read a cascading protection's source as the page it comes from" in {
    val text =
      """{"type": "edit", "level": "sysop", "expiry": "infinity", "cascade": true, "source": "Main_Page"}"""
    val protection = upickle.default.read[Protection](text)
    val source: Option[PageTitle] = protection.source
    source shouldBe Some(PageTitle("Main Page"))
    protection.cascade shouldBe true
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
      Missing(Some(PageTitle("Example A")), None),
      Missing(Some(PageTitle("Example B")), None),
      Missing(Some(PageTitle("Example C")), None)
    )
    backend.assertExhausted()
  }

  it should "read the classes that links to a page have, None from a wiki that does not tell" in {
    def classesIn(page: ujson.Obj): Option[Vector[String]] =
      val answer =
        ujson.Obj("batchcomplete" -> true, "query" -> ujson.Obj("pages" -> ujson.Arr(page)))
      val backend = ScriptedBackend.sync(
        Step.api(
          "action" -> "query",
          "titles" -> "Example page",
          "prop" -> "info",
          "inprop" -> "linkclasses"
        )(Reply.json(ujson.write(answer)))
      )
      val asked = wiki(backend).query.titles(Seq(PageTitle("Example page")))
      asked.prop(Info(Info.linkclasses)).pages.all match
        case Vector(Found(_, _, _, props, _)) => props.info.linkclasses
        case other                            => fail(s"not one found page: $other")
    val classed = infoWithout("none")
    classed("linkclasses") = ujson.Arr("mw-redirect", "mw-disambig")
    classesIn(classed) shouldBe Some(Vector("mw-redirect", "mw-disambig"))
    classesIn(infoFixture) shouldBe None
  }

  it should "send an empty inprop never, and decode without failing" in {
    InfoParams().toParams shouldBe empty
    Info().params shouldBe empty
    Info(Info.url).params.map((name, _) => name) shouldBe Vector("inprop")
  }

  "the row" should "hold exactly the props requested" in {
    summon[
      Info.default.Row =:= (
          contentmodel: String,
          pagelanguage: String,
          touched: Instant,
          lastrevid: RevisionId,
          length: Int,
          redirect: Boolean,
          newpage: Boolean
      )
    ]
    typeCheckErrors(
      "Wiki(TestWiki.config, ScriptedBackend.sync()).query.titles(Seq(PageTitle(\"A\"))).prop(Info()).pages.all.collect { case Found(_, _, _, p, _) => p.revisions }"
    ).head.message should include("value revisions is not a member of")
  }

  it should "refuse a caller's incontinue inside F, sending nothing" in {
    val backend = ScriptedBackend.sync()
    val query =
      wiki(backend).query
        .titles(Seq(PageTitle("A")))
        .prop(Info(Info.url, InfoParams().continue("7")))
        .pages
    (the[IllegalArgumentException] thrownBy query.all).getMessage shouldBe
      "incontinue is set: the query engine continues prop=info itself; resume a query from its " +
      "pager's continuation instead"
    backend.sent shouldBe empty
    backend.assertExhausted()
  }
