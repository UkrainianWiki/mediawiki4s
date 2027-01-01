package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import java.time.{Instant, LocalDate}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.item.TimePrecision

/** The outputs of a made-up run of the list of 2027. */
class OutputsSpec extends AnyFlatSpec with Matchers:

  private val Year = 2027
  private val Top = 10
  private val Uk = Label.texts("uk")

  private def item(number: Int): EntityId = EntityId.parse(s"Q$number").get

  private val Writer = Named(item(36180), Some("письменник"), None)
  private val Painter = Named(item(1028181), Some("художник"), None)

  private def person(
      number: Int,
      name: String,
      died: Vector[Int],
      views: Long = 0L,
      sitelinks: Int = 1,
      article: Boolean = false,
      occupations: Vector[Named] = Vector.empty,
      sources: Vector[Source] = Vector.empty
  ): Person =
    Person(
      item = item(number),
      labels = Map("uk" -> name),
      description = None,
      names = Vector(name),
      article = Option.when(article)(PageTitle(name)),
      wikisource = None,
      born = None,
      died = died.map(DeathDate(_, TimePrecision.Year)),
      occupations = occupations,
      works = Vector.empty,
      commonsCategory = None,
      commonsCreator = None,
      esu = None,
      vue = None,
      sitelinks = sitelinks,
      views = views,
      sources = sources
    )

  private val First = person(
    101,
    "Приклад Перший",
    Vector(1956),
    views = 500,
    sitelinks = 10,
    article = true,
    occupations = Vector(Writer),
    sources = Vector(Source.DiedCategory(1956))
  ).copy(
    born = Some(1890),
    description = Some("автор роману «Вигаданий Роман»"),
    works = Vector(Named(item(201), Some("Твір Один"), Some(PageTitle("Твір Один")))),
    wikisource = Some(PageTitle("Автор:Приклад Перший")),
    commonsCategory = Some("Приклад Перший"),
    esu = Some("12345")
  )
  private val Second =
    person(102, "Приклад Другий", Vector(1956), sitelinks = 20, occupations = Vector(Painter))
      .copy(commonsCreator = Some("Приклад Другий"))
  private val Third = person(
    103,
    "Приклад Третій",
    Vector(1938),
    sitelinks = 5,
    occupations = Vector(Writer),
    sources = Vector(
      Source.WikisourceAuthor(PageTitle("Автор:Приклад Третій"), Some(1956)),
      Source.PosthumouslyRehabilitated
    )
  )
  private val Fourth =
    person(104, "Приклад Четвертий", Vector(1956, 1957), views = 300, sitelinks = 3, article = true)
  private val Fifth = person(105, "Приклад П’ятий", Vector(1960))
  private val Sixth = person(106, "Приклад Шостий", Vector(1956))
  private val Seventh = person(107, "Ааа Приклад", Vector(1956), occupations = Vector(Writer))

  private val Decided = Vector(Decision.Exclude(item(106), "не автор"))

  private val Run = Prepared(
    year = Year,
    made = Instant.parse("2026-12-31T00:00:00Z"),
    people = Vector(Sixth, Fifth, Fourth, Third, Second, First, Seventh),
    withoutItem = Vector(PageTitle("Без Елемента")),
    unconfirmed = Vector(PageTitle("Автор:Непідтверджений")),
    missing = Vector(item(999)),
    leads = Vector(
      Lead(PageTitle("Commons:Deletion requests/Example"), LeadKind.Undelete, Vector(item(102)))
    ),
    unread = Vector(PageTitle("Commons:Deletion requests/Unread"))
  )

  private val Rows = Outputs.rows(Run, Decided)

  private def line(text: String, containing: String): String =
    text.linesIterator.find(_.contains(containing)).getOrElse(fail(s"no line with $containing"))

  "rows" should "order by views, then sitelinks" in {
    Rows.map(_.person.item) shouldBe Vector(101, 104, 102, 103, 107, 105, 106).map(item)
  }

  "the list" should "keep only listed rows in the list" in {
    val page = Outputs.listPage(Rows, Year, Uk)
    page should startWith(Outputs.Start)
    page.stripTrailing should endWith(Outputs.End)
    for listed <- Vector(First, Second, Third, Seventh) do page should include(listed.names.head)
    for left <- Vector(Fourth, Fifth, Sixth) do page should not include left.names.head
  }

  it should "give no red link to an author without an article, but a link to the item" in {
    val page = Outputs.listPage(Rows, Year, Uk)
    val review = Outputs.reviewWiki(Rows, Run, Uk)
    for text <- Vector(page, review) do
      line(text, "Q102") should include("| Приклад Другий ([[:d:Q102|Q102]]) |")
      text should not include "[[:Приклад Другий"
    line(page, "Приклад Перший") should include("[[:Приклад Перший|Приклад Перший]]")
    line(page, "Приклад Перший") should not include "[[:d:Q101"
  }

  /** The text outside the `<nowiki>` parts, where markup is read. */
  private def read(text: String): String = text.replaceAll("<nowiki>.*?</nowiki>", "")

  it should "keep the page's markup whole whatever a label holds" in {
    val hostile = "Приклад | ]] {{x}} <b> ~~~ __NOTOC__"
    val marked = person(108, hostile, Vector(1956), article = true, occupations = Vector(Writer))
      .copy(works = Vector(Named(item(202), Some(hostile), Some(PageTitle(hostile)))))
    val bare = person(109, hostile, Vector(1956))
    val rows = Outputs.rows(Run.copy(people = Vector(marked, bare)), Vector.empty)
    val page = Outputs.listPage(rows, Year, Uk)
    val review = Outputs.reviewWiki(rows, Run.copy(people = Vector(marked, bare)), Uk)
    val plain = "<nowiki>Приклад &#124; ]] {{x}} &lt;b> ~~~ __NOTOC__</nowiki>"
    for (text, cells) <- Vector((page, 11), (review, 9)) do
      for number <- Vector(108, 109) do
        val row = line(text, s"Q$number")
        row should include(plain)
        row.split("\\|\\|", -1).length shouldBe cells
      for markup <- Vector("{{x", "<b>", "~~~", "__NOTOC__", "]] {{") do
        read(text) should not include markup
  }

  it should "cite part 6 for a rehabilitated author" in {
    val page = Outputs.listPage(Rows, Year, Uk)
    val third = line(page, "Приклад Третій")
    third should include("посмертна реабілітація 1956")
    third should include("стаття 31, частина 6")
    third should not include "стаття 31, частина 2"
    line(page, "Приклад Перший") should include("смерть 1956")
    line(page, "Приклад Перший") should include("стаття 31, частина 2")
    page should include("https://zakon.rada.gov.ua/laws/show/2811-20")
  }

  it should "write a label from Wikidata as plain text" in {
    val marked = person(108, "Приклад [[Посилання]]", Vector(1956))
    val page =
      Outputs.listPage(Outputs.rows(Run.copy(people = Vector(marked)), Vector.empty), Year, Uk)
    page should include("<nowiki>Приклад [[Посилання]]</nowiki>")
    page should not include "[[:Приклад [[Посилання]]"
  }

  "the outputs" should "name no work outside P800" in {
    val press = Outputs.press(Rows, Year, Top, Uk)
    press should include("Твір Один")
    press should not include "Вигаданий Роман"
    Outputs.listPage(Rows, Year, Uk) should not include "Вигаданий Роман"
    line(press, "Приклад Другий") should not include "Відомі твори"
  }

  "the review table" should "put every candidate in the review table" in {
    val tsv = Outputs.reviewTsv(Rows, Run)
    val wiki = Outputs.reviewWiki(Rows, Run, Uk)
    for table <- Vector(tsv, wiki) do
      for number <- 101 to 107 do table should include(s"Q$number")
      table should include("Без Елемента")
      table should include("Автор:Непідтверджений")
      table should include("Q999")
    line(tsv, "Q106") should include("excluded: не автор")
    line(tsv, "Q105") should include("free from 2031")
    line(tsv, "Q104") should include("the years of death disagree: 1956, 1957")
    line(tsv, "Без Елемента") should include("no Wikidata item")
    line(tsv, "Автор:Непідтверджений") should include("the template does not confirm the year")
    line(tsv, "Q999") should include("not read from Wikidata")
    line(wiki, "Q104") should include("роки смерті розходяться: 1956, 1957")
  }

  it should "link a decision's source, and write one that is no plain address as text" in {
    val decided = Vector(
      Decision.Died(item(104), 1956, "https://example.org/source?a=1"),
      Decision.Include(item(105), "https://example.org/x]]{{y}}")
    )
    val review = Outputs.reviewWiki(Outputs.rows(Run, decided), Run, Uk)
    line(review, "Q104") should include(
      "рішення: смерть 1956 ([https://example.org/source?a=1 джерело])"
    )
    line(review, "Q105") should include("<nowiki>https://example.org/x]]{{y}}</nowiki>")
    read(review) should not include "{{y}}"
  }

  it should "show the years of death of a row for review" in {
    line(Outputs.reviewTsv(Rows, Run), "Q104").split("\t") should contain("1956, 1957")
  }

  it should "say why Wikidata's dump named a candidate" in {
    val source = Source.WikidataDump(LocalDate.of(2026, 12, 21), 1956, Vector(Tie.Born, Tie.Died))
    val run = Run.copy(people =
      Vector(person(108, "Приклад Восьмий", Vector(1956), sources = Vector(source)))
    )
    val rows = Outputs.rows(run, Vector.empty)
    line(Outputs.reviewTsv(rows, run), "Q108") should include(
      "Wikidata, the dump of 2026-12-21: died in 1956 (born in Ukraine, died in Ukraine)"
    )
    Outputs.reviewWiki(rows, run, Uk) should include(
      "Вікідані, дамп від 2026-12-21: смерть у 1956 році (місце народження в Україні, "
    )
  }

  it should "link Open List for the rehabilitated only" in {
    val tsv = Outputs.reviewTsv(Rows, Run)
    val search = "https://ru.openlist.wiki/index.php?search="
    line(tsv, "Q103") should include(search + "%D0%9F%D1%80%D0%B8%D0%BA%D0%BB%D0%B0%D0%B4%20")
    for number <- Vector(101, 102, 104, 105, 106, 107) do
      line(tsv, s"Q$number") should not include search
    line(tsv, "Q101") should include("https://esu.com.ua/search_articles.php?id=12345")
  }

  "the press sheet" should "quote the law and give the first rows, then the rows to check" in {
    val press = Outputs.press(Rows, Year, 2, Uk)
    press should include("2027")
    press should include("наступного за роком смерті автора")
    press should include("наступного за роком реабілітації автора")
    press should include("Частини 3–5 статті 31 встановлюють винятки")
    press should include("Приклад Перший")
    press should include("Приклад Другий")
    press should not include "Приклад Третій"
    val check = press.indexOf(Uk(Label.PressCheckHeading))
    check should be > press.indexOf("Приклад Другий")
    press.indexOf("Приклад Четвертий") should be > check
  }

  it should "write a label from Wikidata as plain text" in {
    val marked = person(108, "Приклад *Зірка* [x](y)", Vector(1956))
    val press =
      Outputs.press(Outputs.rows(Run.copy(people = Vector(marked)), Vector.empty), Year, Top, Uk)
    press should include("""Приклад \*Зірка\* \[x\]\(y\)""")
  }

  "commons.tsv" should "name the first year still protected in the US: the list's less 95" in {
    val note = line(Outputs.commonsTsv(Run, Rows), "Creator:Приклад Другий")
    note should include("published in 1932 or later")
    note should not include "1931"
  }

  it should "list the leads, the unread requests and the artists" in {
    val commons = Outputs.commonsTsv(Run, Rows)
    line(commons, "Deletion requests/Example") should include("Q102")
    line(commons, "Deletion requests/Example") should include(
      "https://commons.wikimedia.org/wiki/Commons:Deletion_requests/Example"
    )
    line(commons, "Deletion requests/Unread") should include("unread")
    line(commons, "Creator:Приклад Другий") should include("Q102")
    commons should not include "Q101\t"
  }

  "wikisource.tsv" should "give uk.wikisource's page or its red link" in {
    val wikisource = Outputs.wikisourceTsv(Rows)
    line(wikisource, "Q101") should include("Автор:Приклад Перший")
    line(wikisource, "Q103").split("\t") should contain("Автор:Приклад Третій")
    line(wikisource, "Q103").split("\t") should contain("yes")
    line(wikisource, "Q107").split("\t") should contain("Автор:Ааа Приклад")
    line(wikisource, "Q107").split("\t") should contain("no")
    wikisource.linesIterator.next().split("\t") should contain("linked")
    wikisource should not include "Q102"
  }
