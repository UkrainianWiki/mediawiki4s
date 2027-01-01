package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.nio.charset.StandardCharsets.UTF_8

import scala.collection.mutable
import scala.concurrent.duration.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{FileRepository, FileRules, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*

/** `<timeline>`, held against what uk.wikipedia gave for made-up texts, which only
  * `scripts/live-timelines.py` writes: its extension is newer than MediaWiki 1.47.
  */
class TimelinesSpec extends AnyFlatSpec with Matchers:
  import TimelinesSpec.*

  private val wiki = HtmlCases.saved.wiki

  private def render(
      text: String,
      source: PageSource,
      limits: Limits = Limits.Default,
      files: FileRules = Files
  ): Rendered =
    val rules = PageRules(wiki.links, ReferenceRules.Default, files, StyleRules.Default)
    HtmlRenderer(wiki.site, rules, source, limits).render(PageTitle("Приклад"), text, wiki.at)

  private def withAreas(areas: String): String =
    val one = Timelines.nameOf("[[a]]")
    val page = render("<timeline>[[a]]</timeline>", Drawing(Map(one -> Drawn(areas))))
    page.problems shouldBe empty
    page.html.replace(one, "x")

  "The name of a timeline" should "be that of the wiki" in {
    Timelines.nameOf(tried("Example")) shouldBe "l6xqfqtxiyxwbr8hw59gyph94urdt7q"
    Timelines.nameOf(tried("[[Example]]")) shouldBe "oshpla2doolnp2w4wqy5evt9o2vorsq"
  }

  it should "have 31 signs, whatever the text is" in {
    for n <- 1 to 5_000 do
      Timelines.nameOf("a" * (n % 50) + n) should fullyMatch regex "[0-9a-z]{31}"
    Timelines.nameOf("") should have length 31
  }

  "A timeline" should "be shown as uk.wikipedia shows it" in {
    val drawn = saved.filterNot(_.html.contains("timeline-error"))
    drawn should have size 14
    for one <- drawn do
      withClue(s"${one.id}\n"):
        val page = render(one.text, Drawing(one.files))
        page.html.stripTrailing shouldBe one.html.stripTrailing
        page.problems shouldBe empty
  }

  it should "be shown as it is written when the wiki has no picture of it" in {
    val wrong = saved.filter(_.html.contains("timeline-error"))
    wrong should have size 3
    for one <- wrong do
      withClue(s"${one.id}\n"):
        val page = render(one.text, Drawing(Map.empty))
        page.html should include("&lt;timeline")
        page.html should not include "<img"
        page.problems shouldBe
          Vector(Problem(Problem.Kind.TimelineNotDrawn, page.problems.head.call))
        page.problems.head.call.in(one.text) shouldBe one.text
  }

  it should "have its address when nobody looked for it" in {
    val source = PageSource.of(Map.empty, wiki.site.syntax)
    val page = render("<timeline>[[a]]</timeline>", source)
    page.html shouldBe "<div class=\"timeline-wrapper\"><img src=\"//upload.wikimedia.org/" +
      s"wikipedia/uk/timeline/${Timelines.nameOf("[[a]]")}.svg\" /></div>"
    page.problems.map(_.kind) shouldBe Vector(Problem.Kind.TimelineNotSeen)
  }

  it should "be told as a tag that is not read when nobody knows where files lie" in {
    val page = render("<timeline>a</timeline>", Drawing(Map.empty), files = Files.copy(Map.empty))
    page.html should include("&lt;timeline&gt;a")
    page.problems.map(_.kind) shouldBe Vector(Problem.Kind.NoTag("timeline"))
  }

  "The areas of a timeline" should "have only what a page may have" in {
    def map(areas: String) =
      s"<div class=\"timeline-wrapper\"><map name=\"timeline_x\">$areas</map>" +
        "<img usemap=\"#timeline_x\" src=\"//upload.wikimedia.org/wikipedia/uk/timeline/x.svg\" /></div>"
    val removed = "<!-- illegal element removed -->\n"
    for (written, shown) <- Vector(
        "<area shape=\"circle\" coords=\"1,2,3\" href=\"/a\" alt=\"b\" tabindex=\"1\" title=\"c\" />" ->
          "<area shape=\"circle\" coords=\"1,2,3\" href=\"/a\" alt=\"b\" tabindex=\"1\" title=\"c\" />",
        "<area href=\"https://a.example/?b&c=&lt;&amp;\" >" ->
          "<area href=\"https://a.example/?b&amp;c=&lt;&amp;\" />",
        "<area href=\"/a\" onclick=\"b\" />" -> removed,
        "<area href=\"/a\" id=\"b\" /><area href=\"/b\" />" -> s"$removed<area href=\"/b\" />",
        "<area href=\"javascript:a\" />" -> removed,
        "<area href=\" https://a.example\" />" -> removed,
        "<area href=\"&#106;avascript:a\" />" -> removed,
        "<area HREF=\"javascript:a\" />" -> removed,
        "<area title=\"&quot; onclick=&quot;a&lt;b&gt;\" />" ->
          "<area title=\"&quot; onclick=&quot;a&lt;b&gt;\" />",
        "<script>a</script><b><area href=\"/a\" /></b>c<!-- d -->" -> "",
        "<AREA href=\"/a\" />" -> "<area href=\"/a\" />"
      )
    do withClue(s"$written\n")(withAreas(written) shouldBe map(shown))
  }

  they should "leave no map when there are none" in {
    for nothing <- Vector("", " \n\t") do withAreas(nothing) should not include "map"
  }

  "Areas that are no XML" should "leave the timeline as it is written" in {
    for wrong <- Vector(
        "<area",
        "<area href=/a />",
        "</map><map>",
        "</map><script>a</script>",
        "<area a=\"1\" a=\"2\" />",
        "<!DOCTYPE a [<!ENTITY b SYSTEM \"file:///etc/hostname\">]><area title=\"&b;\" />",
        "<area title=\"&#0;\" />",
        "&#xFFFFFFFFF;"
      )
    do
      withClue(s"$wrong\n"):
        val page =
          render("<timeline>a</timeline>", Drawing(Map(Timelines.nameOf("a") -> Drawn(wrong))))
        page.html should not include "<map"
        page.problems.map(_.kind) shouldBe Vector(Problem.Kind.TimelineNotDrawn)
  }

  "The timelines of a page" should "be asked about in one question, each once" in {
    val source = Drawing(Map.empty)
    val text = "<timeline>a</timeline><ref><timeline>[[b]]</timeline></ref>" +
      "<timeline>a</timeline><timeline>x LINK:y</timeline><timeline>[//c d]</timeline><references/>"
    render(text, source).problems.map(_.kind).toSet shouldBe Set(Problem.Kind.TimelineNotDrawn)
    source.asked.map(_.toSet) shouldBe Vector(
      Set("a" -> false, "[[b]]" -> true, "x LINK:y" -> true, "[//c d]" -> true)
        .map((text, hasLinks) => TimelineAsked(Timelines.nameOf(text), hasLinks))
    )
  }

  it should "be asked about with those of footnotes, without those of calls that are given up" in {
    val names = Vector("a", "b", "c", "d").map(text => text -> Timelines.nameOf(text)).toMap
    val source = new Drawing(names.values.map(_ -> TimelineFile.Drawn(None)).toMap):
      override def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
        titles
          .filter(_.value == "Шаблон:G")
          .map: title =>
            title -> PageAnswer.Found("<timeline>d</timeline>{{NUMBEROFARTICLES}}", None)
          .toMap
    val page = render(
      "<timeline>a</timeline>{{G}}<ref group=\"g\"><timeline>b</timeline></ref>" +
        "<references group=\"g\"/><ref><timeline>c</timeline></ref>",
      source
    )
    source.asked.map(_.map(_.name).toSet) shouldBe Vector(Set("a", "b", "c").map(names))
    for name <- Vector("a", "b", "c").map(names) do page.html should include(s"$name.svg")
    page.html should include("{{G}}")
  }

  "A timeline that no wiki draws" should "not be asked about" in {
    val source = Drawing(Map.empty)
    for text <- Vector(
        s"<timeline>${"ї" * 100_001}</timeline>",
        "{{#tag:timeline|a<nowiki>b</nowiki>}}"
      )
    do render(text, source).problems.map(_.kind) shouldBe Vector(Problem.Kind.TimelineNotDrawn)
    source.asked shouldBe empty
  }

  "Timelines" should "not be held without a bound" in {
    val text = s"<timeline>${"a" * 3_000}</timeline>" * 3
    val page = render(text, Drawing(Map.empty), Limits.Default.copy(includeBytes = 300))
    page.problems.map(_.kind).toSet shouldBe
      Set(Problem.Kind.TimelineNotDrawn, Problem.Kind.OverLimit("includeBytes"))
  }

  "Thousands of timelines" should "be shown in a time that grows with them" in {
    val names = (1 to 10_000).map(n => Timelines.nameOf(s"[$n]") -> Drawn("<area href=\"/a\" />"))
    val text = (1 to 10_000).map(n => s"<timeline>[$n]</timeline>").mkString
    val page = Soon.within(60.seconds)(render(text, Drawing(names.toMap)))
    "<area ".r.findAllIn(page.html) should have size 10_000
  }

  "A file of 5 MB" should "be read in a short time" in {
    for part <- Vector("<area href=\"/a\" />", "&", "<area ", "<b>", " >", "&#1", "<!--") do
      val areas = part * (5_000_000 / part.length)
      val source = Drawing(Map(Timelines.nameOf("a") -> Drawn(areas)))
      withClue(part):
        Soon.within(60.seconds)(render("<timeline>a</timeline>", source).html.length) should be > 0
  }

object TimelinesSpec:

  private def Drawn(areas: String) = TimelineFile.Drawn(Some(areas))

  /** A wiki that has drawn `files` and no other timeline, and keeps what it was asked. */
  private class Drawing(files: Map[String, TimelineFile]) extends PageSource:
    val asked: mutable.ArrayBuffer[Vector[TimelineAsked]] = mutable.ArrayBuffer.empty
    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] = Map.empty
    def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = Map.empty
    override def timelines(names: Vector[TimelineAsked]): Map[String, TimelineFile] =
      asked += names
      names.map(one => one.name -> files.getOrElse(one.name, TimelineFile.NotDrawn)).toMap

  private val Files: FileRules =
    val uploads = "//upload.wikimedia.org/wikipedia/uk"
    HtmlCases.Files.copy(repositories = Map("local" -> FileRepository(uploads, s"$uploads/thumb")))

  /** The text of the two timelines of which the first tries knew the names. */
  private def tried(words: String): String =
    """ImageSize = width:200 height:100
      |PlotArea = left:40 bottom:20 right:10 top:10
      |DateFormat = yyyy
      |Period = from:2000 till:2010
      |TimeAxis = orientation:horizontal
      |ScaleMajor = unit:year increment:5 start:2000
      |PlotData=
      |  bar:A from:2001 till:2005 text:""".stripMargin + words + "\n"

  private final case class Saved(
      id: String,
      text: String,
      html: String,
      files: Map[String, TimelineFile]
  )

  private lazy val saved: Vector[Saved] =
    val lines = Using.resource(getClass.getResourceAsStream("/html/timelines.jsonl")): in =>
      String(in.readAllBytes, UTF_8)
    lines.linesIterator
      .map: line =>
        val json = ujson.read(line)
        val files = json("files").obj.view.mapValues: file =>
          if file("drawn").bool then TimelineFile.Drawn(file("areas").strOpt)
          else TimelineFile.NotDrawn
        Saved(json("id").str, json("text").str, json("html").str, files.toMap)
      .toVector
