package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.net.URLDecoder
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import sttp.client4.testing.{ResponseStub, SyncBackendStub}
import sttp.client4.{GenericRequest, StringBody}
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.testkit.TestWiki
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ExpansionSite, Limits, PageSource}
import ua.org.wikimedia.mediawiki4s.wikitext.html.{HtmlCases, PageRules, ReferenceRules, StyleRules}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

/** What a live wiki is asked for the 200 scans of a page, which call 69 templates. */
class ScansOfLiveWikiSpec extends AnyFlatSpec with Matchers:

  import ScansOfLiveWikiSpec.*

  /** What was asked of each kind, as a wiki answers it, 50 texts at a time. */
  private def askedFor(wiki: BookWiki)(params: (String, String)*): Map[String, Int] =
    val answer = wiki.render(params*)
    val html = answer.json("parse")("text").str
    (1 to Scans).filterNot(n => html.contains(s"text $n of template ")) shouldBe empty
    html should include("class=\"prp-pages-output\" lang=\"fr\"")
    wiki.takeAsked().filterNot((kind, _) => kind == "usage" || kind == "messages")

  private val Once = Map("saved" -> 1, "scans" -> 1)

  "The templates of scans" should "be asked for together when the page calls nothing" in:
    askedFor(BookWiki())("page" -> "Bare") shouldBe
      Once ++ Map("texts" -> 5, "templates" -> 2, "pages" -> 1, "links" -> 1)

  it should "be asked for together when the page's own templates are kept" in:
    val wiki = BookWiki()
    wiki.render("page" -> "Chapter 1"): Unit
    wiki.takeAsked(): Unit
    askedFor(wiki)("page" -> "Chapter 2") shouldBe
      Map("saved" -> 1, "texts" -> 4, "templates" -> 2, "pages" -> 1, "links" -> 1)

  it should "be asked for together for a text that is not saved" in:
    val text = BookWiki.Texts("Chapter 2")
    askedFor(BookWiki())(
      "title" -> "New",
      "contentmodel" -> "wikitext",
      "text" -> text
    ) shouldBe
      Once ++ Map("texts" -> 6, "templates" -> 4, "pages" -> 4, "links" -> 1)

  "The header of a work" should "come with the scans and be made with one request more" in:
    val wiki = BookWiki()
    wiki.render("page" -> "Headed").json("parse")("text").str should include("Work, before")
    wiki.takeAsked().filterNot((kind, _) => kind == "usage" || kind == "messages") shouldBe
      Once ++ Map("texts" -> 5, "templates" -> 3, "pages" -> 1, "links" -> 1)

private object ScansOfLiveWikiSpec:

  private val Scans = 200
  private val OfScans = 69
  private val AtOnce = 50

  private val Index = "Index:Book.djvu"
  private val OfNumbers = "MediaWiki:Proofreadpage pagenum template"
  private val OfHeader = "MediaWiki:Proofreadpage header template"

  private def scan(place: Int) = s"Page:Book.djvu/$place"

  /** A wiki with a book of two chapters, which keeps what it was asked. */
  final class BookWiki:

    import BookWiki.*

    private val asked = AtomicReference(Vector.empty[(String, Int)])

    private val backend = SyncBackendStub.whenAnyRequest.thenRespondF: request =>
      ResponseStub.adjust(ujson.write(answer(paramsOf(request))))

    private val live =
      val wiki = Wiki(TestWiki.config, backend)
      LiveWiki(wiki, wiki, wiki)

    private val served = new ServedWiki:
      def site: ExpansionSite = HtmlCases.englishScans.wiki.site
      def rules: PageRules = PageRules(
        HtmlCases.englishScans.wiki.links,
        ReferenceRules.Default,
        HtmlCases.Files,
        StyleRules.Default
      )
      def source: PageSource = live.source
      def saved(page: PageAsked): Option[SavedPage] = live.saved(page)
      override def expect(page: PageTitle, called: Vector[PageTitle]): Unit =
        live.expect(page, called)

    private val api = WikitextApi(served, LuaModules(), Limits.Default, () => Instant.now())

    def render(params: (String, String)*): ApiAnswer =
      api.answer(
        Vector("action" -> "parse", "formatversion" -> "2", "prop" -> "text") ++ params
      )

    /** How often the wiki was asked since the last time, by what for. */
    def takeAsked(): Map[String, Int] =
      asked.getAndSet(Vector.empty).groupMapReduce((kind, _) => kind)((_, times) => times)(_ + _)

    private def count(kind: String, texts: Int = 1): Unit =
      asked.updateAndGet(_ :+ (kind -> (texts.toDouble / AtOnce).ceil.toInt.max(1))): Unit

    private def answer(params: Map[String, String]): ujson.Value =
      val titles = params.get("titles").fold(Vector.empty)(_.split('|').toVector)
      val props = params.get("prop").fold(Vector.empty)(_.split('|').toVector)
      if params.get("list").contains("proofreadpagesinindex") then
        count("scans")
        val all = (1 to 2 * Scans).map: n =>
          ujson.Obj("pageoffset" -> n, "title" -> scan(n), "formattedPageNumber" -> n.toString)
        query("proofreadpagesinindex" -> ujson.Arr.from(all))
      else if params.get("meta").contains("allmessages") then
        count("messages")
        val keys = params("ammessages").split('|').toVector
        query(
          "allmessages" -> ujson.Arr.from(
            keys.map(key => ujson.Obj("name" -> key, "normalizedname" -> key, "missing" -> true))
          )
        )
      else if props.contains("wbentityusage") then
        count("usage")
        pages(Vector.empty)
      else
        params.get("generator") match
          case Some("templates") =>
            val found = titles.flatMap(usedBy).distinct
            count("templates", found.size)
            pages(found.map(textOf))
          case Some("links") =>
            count("links")
            pages(titles.flatMap(usedBy).filter(_.startsWith("Page:")).distinct.map(stateOf))
          case _ if props.contains("revisions") =>
            count(if titles.size == 1 && !titles.head.contains(':') then "saved" else "texts")
            pages(titles.map(textOf))
          case _ =>
            count("pages")
            pages(titles.map(stateOf))

  object BookWiki:

    private val OfBook =
      def put(from: Int) = s"""<pages index="Book.djvu" from=$from to=${from + Scans - 1} />"""
      Map(
        "Bare" -> put(Scans + 1),
        "Chapter 1" -> s"{{Own}}${put(1)}",
        "Chapter 2" -> s"{{Own}}${put(Scans + 1)}",
        "Headed" -> put(Scans + 1).replace(" />", " header=1 />"),
        Index -> "{{Any|Title=Work|Contents={{Links}} [[Headed]]}}",
        OfHeader -> "{{{title}}}, {{Before}}",
        "MediaWiki:Proofreadpage index data config.json" ->
          """{"Title": {"header": true}, "Contents": {"data": "toc"}}""",
        "Template:Any" -> "",
        "Template:Before" -> "before",
        "Template:Links" -> "[[Bare]]",
        OfNumbers -> "[[{{{page}}}|{{{num}}}]]",
        "Template:Own" -> "own ",
        "Template:Deep" -> "template"
      )

    /** All that the wiki has. The chapters have templates of their own. */
    val Texts: Map[String, String] =
      def of(chapter: String, n: Int) = s"text $n of {{$chapter${n % OfScans}}} "
      val scans = (1 to Scans).flatMap: n =>
        Vector(scan(n) -> of("A", n), scan(Scans + n) -> of("B", n))
      val templates = for
        chapter <- Vector("A", "B")
        n <- 0 until OfScans
      yield s"Template:$chapter$n" -> (if n == 0 then "{{Deep}}" else "template")
      OfBook ++ scans ++ templates

    private val Numbers = Texts.keys.toVector.sorted.zipWithIndex.toMap
    private val Call = "(?<!\\{)\\{\\{(\\w+)[|}]".r
    private val Put = "<pages .*from=(\\d+)".r.unanchored

    /** All that a page puts in, as the wiki has it in its table of templates. */
    private def usedBy(title: String): Vector[String] =
      val text = Texts.getOrElse(title, "")
      val scans = text match
        case Put(from) => OfNumbers +: Vector.tabulate(Scans)(n => scan(from.toInt + n))
        case _         => Vector.empty
      val own = Call.findAllMatchIn(text).map(found => s"Template:${found.group(1)}").toVector
      (own ++ scans).flatMap(name => name +: usedBy(name)).distinct

    private def query(one: (String, ujson.Value)) =
      ujson.Obj("batchcomplete" -> true, "query" -> ujson.Obj(one))

    private def pages(all: Vector[ujson.Obj]) = query("pages" -> ujson.Arr.from(all))

    private def found(title: String)(more: (String, ujson.Value)*): ujson.Obj =
      val page = ujson.Obj("ns" -> 0, "title" -> title)
      Numbers.get(title) match
        case None         => page("missing") = true
        case Some(number) =>
          page("pageid") = number + 1
          more.foreach((name, value) => page(name) = value)
      page

    private def textOf(title: String): ujson.Obj =
      val slot = ujson.Obj(
        "contentmodel" -> "wikitext",
        "contentformat" -> "text/x-wiki",
        "content" -> Texts.getOrElse(title, "")
      )
      found(title)(
        "revisions" -> ujson.Arr(
          ujson.Obj(
            "revid" -> 7001,
            "parentid" -> 0,
            "timestamp" -> "2026-01-01T00:00:00Z",
            "user" -> "ExampleUser",
            "slots" -> ujson.Obj("main" -> slot)
          )
        )
      )

    private def stateOf(title: String): ujson.Obj = found(title)(
      "contentmodel" -> "wikitext",
      "pagelanguage" -> "fr",
      "pagelanguagehtmlcode" -> "fr",
      "pagelanguagedir" -> "ltr",
      "touched" -> "2026-01-01T00:00:00Z",
      "lastrevid" -> 7001,
      "length" -> 1,
      "linkclasses" -> ujson.Arr("prp-pagequality-3")
    )

    private def paramsOf(request: GenericRequest[?, ?]): Map[String, String] =
      val sent = request.body match
        case StringBody(text, _, _) => text
        case _                      => ""
      val ofBody = sent
        .split('&')
        .map(_.split("=", 2))
        .collect { case Array(name, value) =>
          URLDecoder.decode(name, UTF_8) -> URLDecoder.decode(value, UTF_8)
        }
      request.uri.params.toMap ++ ofBody
