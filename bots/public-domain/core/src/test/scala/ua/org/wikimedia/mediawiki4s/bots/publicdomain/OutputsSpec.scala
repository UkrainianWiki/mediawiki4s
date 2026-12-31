package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikibase.model.TimePrecision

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
      Source.WikisourceAuthor(PageTitle("Автор:Приклад Третій"), 1956),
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

  it should "give a red link to an author without an article" in {
    val page = Outputs.listPage(Rows, Year, Uk)
    line(page, "Приклад Другий") should include("[[:Приклад Другий|Приклад Другий]]")
    line(page, "Приклад Другий") should include("[[:d:Q102|Q102]]")
    line(page, "Приклад Перший") should not include "[[:d:Q101"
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

  it should "show the years of death of a row for review" in {
    line(Outputs.reviewTsv(Rows, Run), "Q104").split("\t") should contain("1956, 1957")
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

  "commons.tsv" should "list the leads, the unread requests and the artists" in {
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
    wikisource should not include "Q102"
  }
