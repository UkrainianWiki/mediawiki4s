package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import java.lang.management.ManagementFactory

import scala.collection.mutable

import com.sun.management.ThreadMXBean
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.html.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.{LuaLimits, LuaModules}

/** What is not seen in the pages that `SavedHtmlSpec` compares with MediaWiki's. */
class PagesTagSpec extends AnyFlatSpec with Matchers:
  import PagesTagSpec.*

  private val wiki = HtmlCases.englishScans.wiki

  private def render(
      text: String,
      source: PageSource,
      limits: Limits = Limits.Default,
      modules: Scripting = Scripting.None,
      site: ExpansionSite = wiki.site
  ): Rendered =
    val rules = PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default)
    HtmlRenderer(site, rules, source, limits, modules)
      .render(PageTitle("Example"), text, wiki.at)

  /** The bytes that this thread takes to make the page of `text`. */
  private def taken(text: String, source: PageSource, problems: Set[Kind] = Set.empty): Long =
    val threads = ManagementFactory.getPlatformMXBean(classOf[ThreadMXBean])
    val before = threads.getCurrentThreadAllocatedBytes
    kinds(render(text, source)).toSet shouldBe problems
    threads.getCurrentThreadAllocatedBytes - before

  private def kinds(page: Rendered): Vector[Kind] = page.problems.map(_.kind)

  "A work whose scans nobody knows" should "leave the tag as it is written" in {
    val page = render(tag("from=1 to=2"), PageSource.of(Map.empty))
    kinds(page) shouldBe Vector(Kind.ScansNotKnown(Index))
    page.html shouldBe "<p>&lt;pages index=&quot;Book.djvu&quot; from=1 to=2 /&gt;\n</p>"
    page.used.works shouldBe Set(Index)
    page.used.notKnown should contain(Index)
  }

  "A tag that names no scans" should "not need to know them" in {
    val page = render(tag(""), PageSource.of(HeadedBook.Pages))
    kinds(page) shouldBe empty
    page.html should include("toc;one")
  }

  it should "count the first scan among what the page is made of, and ask for all at once" in {
    val source = HeadedBook("[[A]]")
    val page = render(tag(""), source)
    page.used.pages.keySet should contain(scan(1))
    page.used.pages.keySet should not contain scan(2)
    source.asked.toVector.map(_.size) shouldBe Vector(4)
  }

  "A header" should "have the chapters that are known, and tell of what is not" in {
    val source = HeadedBook("{{Nobody knows|[[A]]}} [[Example|this]]")
    val page = render(tag("from=1 to=2 header=1"), source)
    kinds(page) shouldBe Vector(Kind.PageNotKnown(PageTitle("Template:Nobody knows")))
    page.html should include("1;<a class=\"mw-selflink selflink\">this</a>;")
    page.html should include("second")
  }

  it should "not need the table of contents when the tag names the chapters" in {
    val source = HeadedBook("{{Nobody knows}} [[Example]]")
    val page = render(tag("from=1 to=2 header=1 prev=a current=b next=c"), source)
    kinds(page) shouldBe empty
    page.html should include("1;b;")
  }

  it should "be made with one question for the pages that it needs, for all tags" in {
    val source = HeadedBook("[[A]] [[Example|this]] [[B]]")
    val page = render(tag("from=1 to=1 header=1") + tag("from=2 to=2 header=1"), source)
    kinds(page) shouldBe empty
    "1;<a class=\"mw-selflink selflink\">this</a>;".r.findAllIn(page.html).size shouldBe 2
    source.asked.toVector.map(_.size) shouldBe Vector(6, 1)
  }

  it should "count what the table of contents puts in" in {
    val source = HeadedBook("{{Long}}" * 15)
    val limits = Limits.Default.copy(includeBytes = 20_000)
    val page = render(tag("header=1") + tag("header=1"), source, limits)
    kinds(page) shouldBe empty
    val many = HeadedBook("{{Long}}{{#tag:x|{{Long}}}}" * 9)
    val tags = (1 to 50).map(n => tag("header=1").replace("Book", s"Book$n")).mkString
    kinds(render(tags, many, limits)) should contain(Unsupported.TooLong.kind)
  }

  it should "ask no more for the contents of many works than for those of one" in {
    val source = HeadedBook((1 to 100).map(n => s"{{#ifexist:{{PAGENAME}} $n|[[A]]}}").mkString)
    val tags = (1 to 20).map(n => tag("header=1").replace("Book", s"Book$n")).mkString
    kinds(render(tags, source)).distinct shouldBe Vector(Kind.OverLimit("expensive"))
    source.soughtAfter shouldBe Limits.Default.expensive
  }

  it should "share the texts that are expanded between the contents of many works" in {
    val source = HeadedBook("{{#if:1|[[A]]}}" * 100)
    val limits = Limits.Default.copy(nodes = 1_000)
    kinds(render(headersOf(2), source, limits)) shouldBe empty
    kinds(render(headersOf(20), source, limits)).distinct shouldBe Vector(Kind.OverLimit("nodes"))
  }

  it should "count what the contents put in and do not show" in {
    val source = HeadedBook("{{#if:{{Long}}|}}" * 15)
    val limits = Limits.Default.copy(includeBytes = 20_000)
    kinds(render(headersOf(2), source, limits)) shouldBe empty
    kinds(render(headersOf(50), source, limits)) should contain(Unsupported.TooLong.kind)
  }

  it should "share the work of modules between the contents of many works" in {
    val source = HeadedBook("{{#invoke:Count|f}}")
    def rendered(works: Int) =
      render(
        headersOf(works),
        source,
        modules = LuaModules(LuaLimits.Default.copy(work = 10_000_000))
      )
    kinds(rendered(2)) shouldBe empty
    kinds(rendered(20)).distinct shouldBe Vector(Kind.OverLimit("luaWork"))
  }

  it should "depend on the time when the contents do" in {
    def used(contents: String) = render(tag("header=1"), HeadedBook(contents)).used
    used("[[A]]").readsTime shouldBe false
    used("[[A]]").clockOffset shouldBe None
    used("[[{{CURRENTYEAR}}]]").readsTime shouldBe true
    used("[[{{REVISIONYEAR}}]]").clockOffset shouldBe defined
  }

  it should "read the index page once, however many tags there are" in {
    val many = 1 to 5_000
    val fields = many.map(n => s"|F$n=a").mkString
    val settings = many.map(n => s""""F$n": {"header": false}""").mkString("{", ",", ",")
    val call = PageTitle("Template:Given up")
    val source = HeadedBook(
      many.map(n => s"[[A$n]]").mkString + fields,
      Map(
        HeadedBook.Settings -> HeadedBook.Pages(HeadedBook.Settings).replaceFirst("\\{", settings),
        call -> (tag("header=1") + "{{PAGEID}}")
      )
    )
    taken(tag("header=1"), source): Unit
    taken(tag("header=1") * 200, source) should be < 3 * taken(tag("header=1"), source)
    def givenUp(times: Int) =
      taken("{{Given up}}" * times, source, Set(Kind.NoVariable("pageid")))
    givenUp(200) should be < 3 * givenUp(1)
  }

  it should "read the settings of the wiki once, however many works there are" in {
    val settings =
      (1 to 20_000).map(n => s""""F$n": {"header": false}""").mkString("{", ",", ",")
    val page = HeadedBook.Pages(HeadedBook.Settings).replaceFirst("\\{", settings)
    val source = HeadedBook("[[A]]", Map(HeadedBook.Settings -> page))
    taken(headersOf(1), source): Unit
    taken(headersOf(20), source) should be < 3 * taken(headersOf(1), source)
  }

  it should "tell of a message of its fields again after a call that was given up" in {
    val call = PageTitle("Template:Given up")
    val source = HeadedBook("[[A]]", Map(call -> (tag("header=1") + "{{PAGEID}}")))
    val lacking = "proofreadpage_default_header"
    val site = wiki.site.copy(messages = wiki.site.messages - lacking)
    val page = render("{{Given up}}" + headersOf(2), source, site = site)
    kinds(page) shouldBe Vector(Kind.NoVariable("pageid"), Kind.MessageNotKnown(lacking))
  }

  it should "tell of its contents again after a call that was given up" in {
    val call = PageTitle("Template:Given up")
    val source =
      HeadedBook("{{Nobody knows}}", Map(call -> (tag("header=1") + "{{PAGEID}}")))
    val page = render("{{Given up}}" + tag("header=1") * 2, source)
    kinds(page) shouldBe
      Vector(Kind.NoVariable("pageid"), Kind.PageNotKnown(PageTitle("Template:Nobody knows")))
  }

  it should "read a table of contents of brackets alone at once" in {
    val source = HeadedBook("[[" * 500_000 + "\n" + "[[a|" * 200_000)
    kinds(render(tag("header=1"), source)) shouldBe empty
  }

  "The scans of a work" should "be asked for with one question, and their texts with another" in {
    for count <- Vector(200, 1000) do
      val book = Book(count)
      val page = render(tag(s"from=1 to=$count"), book)
      kinds(page) shouldBe empty
      s"text ".r.findAllIn(page.html).size shouldBe count
      book.asked.toVector shouldBe Vector("scans 1", s"pages ${count + 3}", s"linked $count")
  }

  it should "count once for several tags" in {
    val book = Book(4)
    render(tag("from=1 to=2") + tag("from=3 to=4") + tag("from=1 to=4"), book): Unit
    book.asked.count(_.startsWith("scans")) shouldBe 1
    book.asked.count(_.startsWith("pages")) shouldBe 2
  }

  "Lists of numbers that no file has" should "not take a page long" in {
    val page = render(tag("include=1-99999") * 400, Book(2))
    kinds(page) should contain(Unsupported.TooLong.kind)
  }

  /** A work of one scan, which the page links to and which only leads to another, though the source
    * tells how far it is proofread, as a wiki may by the categories of its old pages.
    */
  "A link to a scan that is a redirect" should "have the class of the scan alone" in {
    val one = Book(1)
    val book = new PageSource:
      export one.{exist, pages}
      override def linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] =
        titles.map(_ -> LinkedPage.Redirect).toMap
      override def scanLevels(titles: Vector[PageTitle]): Map[PageTitle, Option[Int]] =
        titles.map(_ -> Some(3)).toMap
    val html = render("[[Page:Book.djvu/1]]", book).html
    html should include("class=\"prp-pagequality-3\"")
    html should not include "mw-redirect"
  }

  "What scans call" should "be told until their texts are as long as a page may be" in {
    val book = CallingBook(10)
    val limits = Limits.Default.copy(includeBytes = 3 * CallingBook.Text.length)
    val page = render(tag("from=1 to=10"), book, limits)
    kinds(page) should contain(Kind.OverLimit("includeBytes"))
    book.told.toVector shouldBe Vector(Vector.tabulate(4)(n => scan(n + 1)))
  }

  it should "be told once for several tags" in {
    val book = CallingBook(5)
    render(tag("from=1 to=3") + tag("from=2 to=5") + tag("from=1 to=5"), book): Unit
    book.told.toVector shouldBe Vector(Vector(1, 2, 3), Vector(4, 5)).map(_.map(scan))
  }

  "The language of scans" should "be asked of each once for several tags, told or not" in {
    val book = LanguageBook(5, there = Set(1, 2, 3))
    val page = render(tag("from=1 to=3") + tag("from=3 to=5") + tag("from=1 to=5"), book)
    "lang=\"fr\"".r.findAllIn(page.html).size shouldBe 3
    book.languagesAsked.toVector shouldBe Vector(Vector(1, 2, 3), Vector(4, 5)).map(_.map(scan))
  }

  it should "be that of the first scans that are there" in {
    val book = LanguageBook(60, there = Set(55))
    render(tag("from=1 to=60"), book).html should include("prp-pages-output\" lang=\"fr\"")
    book.languagesAsked.toVector shouldBe Vector(Vector(scan(55)))
  }

  "More than a thousand scans" should "be too many for a tag" in {
    val page = render(tag("from=1"), Book(1001))
    kinds(page) shouldBe empty
    page.html should include("<strong class=\"error\">")
    render(tag("from=1 to=1001 step=2"), Book(1001)).html should not include "error"
  }

  "Lists of numbers" should "be read at once however long they are" in {
    val lists = Vector("1-999999999999", "1-99999999999999999999", ("1-90000," * 5000) + "1")
    for list <- lists do
      render(tag(s"include=\"$list\""), Book(2)).html should include("<strong class=\"error\">")
  }

  it should "be bounded all together" in {
    val limits = Limits.Default.copy(includeBytes = 100_000)
    val page = render(tag("include=1-90000") * 100, Book(2), limits)
    kinds(page) should contain(Unsupported.TooLong.kind)
  }

  "Very many tags" should "end at the limits" in {
    val page = render(tag("from=1 to=1000") * 2000, Book(1000))
    kinds(page) should not be empty
  }

  "The templates of a page" should "be told with its scans and works" in {
    val page = render(tag("from=1 to=2"), Book(2))
    page.used.pages.keySet should contain allOf (scan(1), scan(2))
    page.used.works shouldBe Set(Index)
  }

  "Whether scans are those of a file" should "be seen by their titles as MediaWiki has it" in {
    val all = Vector(
      HtmlCases.scans,
      HtmlCases.englishScans,
      HtmlCases.persianScans,
      HtmlCases.bengaliScans,
      HtmlCases.serbianScans,
      HtmlCases.japaneseScans,
      HtmlCases.chineseScans
    )
    val works = for
      cases <- all
      one <- cases.pages
      (index, work) <- one.page.works.getOrElse(Map.empty)
      if work.scans.nonEmpty
    yield (one.page.id, index, work)
    works.map((_, _, work) => work.isFile).toSet shouldBe Set(true, false)
    for (id, index, work) <- works do withClue(id)(ScansOf.of(index, work.scans) shouldBe work)
  }

private object PagesTagSpec:

  val Index: PageTitle = PageTitle("Index:Book.djvu")

  def tag(asked: String): String = s"<pages index=\"Book.djvu\" $asked />"

  /** The headers of `count` works. */
  def headersOf(count: Int): String =
    (1 to count).map(n => tag("header=1").replace("Book", s"Book$n")).mkString

  def scan(place: Int): PageTitle = PageTitle(s"Page:Book.djvu/$place")

  /** A work whose scans call a template; it keeps of which scans it was told so. */
  final class CallingBook(count: Int) extends PageSource:
    val told: mutable.ArrayBuffer[Vector[PageTitle]] = mutable.ArrayBuffer.empty
    private val book = Book(count)
    export book.exist
    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
      book
        .pages(titles)
        .map: (title, answer) =>
          title -> (if title.value.startsWith("Page:") then PageAnswer.Found(CallingBook.Text, None)
                    else answer)
    override def scans(index: PageTitle): Option[ScansOf] = book.scans(index)
    override def expectCalled(calls: Vector[(PageTitle, Vector[PageTitle])]): Unit =
      told += calls.map((title, _) => title)

  object CallingBook:
    val Text: String = "{{T}}" + "x" * 1000

  /** A work of two scans with the table of contents `contents`, and others like it, whose names
    * have a number behind `Book`, in a wiki with the pages `more`; it keeps which pages it was
    * asked for.
    */
  final class HeadedBook(contents: String, more: Map[PageTitle, String] = Map.empty)
      extends PageSource:
    val asked: mutable.ArrayBuffer[Vector[PageTitle]] = mutable.ArrayBuffer.empty
    private val known =
      HeadedBook.Pages.updated(Index, s"{{X|Title=one|Contents=$contents}}") ++ more
    export known.{contains => has}
    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
      asked += titles
      titles
        .filterNot(_.value.contains("Nobody"))
        .map: title =>
          val one = PageTitle(title.value.replaceFirst("Book\\d+", "Book"))
          title -> known.get(one).fold(PageAnswer.Missing)(PageAnswer.Found(_, None))
        .toMap
    var soughtAfter = 0 // scalafix:ok DisableSyntax.var
    def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] =
      soughtAfter += titles.size
      titles.map(title => title -> has(title)).toMap
    override def scans(index: PageTitle): Option[ScansOf] =
      Some(ScansOf(Vector(1, 2).map(n => Scan(scan(n), n.toString)), isFile = true))

  object HeadedBook:
    val Settings: PageTitle = PageTitle("MediaWiki:Proofreadpage index data config.json")
    val Pages: Map[PageTitle, String] = Map(
      Index -> "{{X|Title=one}}",
      Settings ->
        """{"Title": {"header": true}, "Contents": {"data": "toc"}}""",
      PageTitle("MediaWiki:Proofreadpage header template") ->
        "{{{value}}};{{#if:{{{current|}}}|{{{current}}};}}{{{title}}}",
      PageTitle("MediaWiki:Proofreadpage pagenum template") -> "",
      PageTitle("Template:Long") -> "x" * 1000,
      PageTitle("Module:Count") ->
        "return {f = function() for n = 1, 1000000 do end return '[[A]]' end}",
      scan(1) -> "first",
      scan(2) -> "second"
    )

  /** A work in French, of which only the scans at the places `there` are in the wiki; it keeps of
    * which the language was asked.
    */
  final class LanguageBook(count: Int, there: Set[Int]) extends PageSource:
    val languagesAsked: mutable.ArrayBuffer[Vector[PageTitle]] = mutable.ArrayBuffer.empty
    private val book = Book(count)
    private val missing =
      (1 to count).filterNot(there).map(place => scan(place) -> PageAnswer.Missing).toMap
    export book.exist
    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
      book.pages(titles) ++ missing.view.filterKeys(titles.contains)
    override def scans(index: PageTitle): Option[ScansOf] = book.scans(index)
    override def scanLanguages(titles: Vector[PageTitle]): Map[PageTitle, String] =
      languagesAsked += titles
      there.map(scan).filter(titles.contains).map(_ -> "fr").toMap

  /** A work of `count` scans, which keeps what it was asked. */
  final class Book(count: Int) extends PageSource:
    val asked: mutable.ArrayBuffer[String] = mutable.ArrayBuffer.empty
    private val scans = Vector.tabulate(count)(n => Scan(scan(n + 1), (n + 1).toString))
    private val texts = scans.map(one => one.title -> "text ").toMap ++ Map(
      Index -> "",
      PageTitle("MediaWiki:Proofreadpage pagenum template") -> "[[{{{page}}}|{{{num}}}]]"
    )
    private def answer(title: PageTitle) =
      texts.get(title).fold(PageAnswer.Missing)(PageAnswer.Found(_, None))

    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
      asked += s"pages ${titles.size}"
      titles.map(title => title -> answer(title)).toMap
    def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] =
      asked += s"exist ${titles.size}"
      titles.map(title => title -> texts.contains(title)).toMap
    override def linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] =
      asked += s"linked ${titles.size}"
      titles.map(title => title -> LinkedPage.Page).toMap
    override def scanLevels(titles: Vector[PageTitle]): Map[PageTitle, Option[Int]] =
      titles.map(_ -> Some(1)).toMap
    override def scans(index: PageTitle): Option[ScansOf] =
      asked += "scans 1"
      Some(ScansOf.of(index, if index == Index then scans else Vector.empty))
