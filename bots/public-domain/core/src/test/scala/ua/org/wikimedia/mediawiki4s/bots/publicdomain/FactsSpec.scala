package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*

import org.scalatest.OptionValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.{BackendStub, ResponseStub}
import sttp.client4.{Backend, GenericRequest, UriContext}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.{UserAgent, Wiki}
import ua.org.wikimedia.mediawiki4s.dumps.Http
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.pageviews.PageviewsApi
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.item.TimePrecision

/** Made-up people, for the list of 2027. */
class FactsSpec extends AnyFlatSpec with Matchers with OptionValues:

  private val Year = 2027
  private val Root = uri"https://example.org/pageviews"
  private val Agent = UserAgent("Example/1.0 (https://example.org)")

  private def id(text: String): EntityId = EntityId.parse(text).value

  private def title(text: String): PageTitle = PageTitle(text)

  /** A service of views that gives each request `days` and remembers its address. */
  private final class Views(days: Int*):
    private val asked = ConcurrentLinkedQueue[String]()
    private val body =
      s"""{"items":[${days.map(views => s"""{"views":$views}""").mkString(",")}]}"""
    private val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest
      .thenRespondF { (request: GenericRequest[?, ?]) =>
        asked.add(request.uri.toString)
        ResponseStub.adjust(body.getBytes(UTF_8))
      }
    val api: PageviewsApi = PageviewsApi(Http(backend, Agent, _ => ()), Root)
    def addresses: Vector[String] = asked.asScala.toVector

  private def terms(values: (String, String)*): String =
    values
      .map((language, value) => s""""$language":{"language":"$language","value":"$value"}""")
      .mkString("{", ",", "}")

  private def links(values: (String, String)*): String =
    values
      .map((site, page) => s""""$site":{"site":"$site","title":"$page","badges":[]}""")
      .mkString("{", ",", "}")

  private def snak(property: String, datatype: String, value: String): String =
    s"""{"snaktype":"value","property":"$property",
       |"datavalue":{"type":"$datatype","value":$value}}""".stripMargin

  private def statement(mainsnak: String, rank: String = "normal"): String =
    s"""{"mainsnak":$mainsnak,"rank":"$rank"}"""

  private def time(property: String, text: String, precision: Int): String =
    snak(
      property,
      "time",
      s"""{"time":"$text","precision":$precision,"calendarmodel":"http://www.wikidata.org/entity/Q1985727"}"""
    )

  private def item(property: String, value: String): String =
    snak(property, "wikibase-entityid", s"""{"id":"$value"}""")

  private def text(property: String, value: String): String =
    snak(property, "string", s""""$value"""")

  private def claims(values: (String, Vector[String])*): String =
    values
      .map((property, statements) => s""""$property":[${statements.mkString(",")}]""")
      .mkString("{", ",", "}")

  private def entity(
      item: String,
      labels: String = "{}",
      descriptions: String = "{}",
      aliases: String = "{}",
      statements: String = "{}",
      sitelinks: String = "{}",
      redirected: String = ""
  ): (String, String) =
    val from =
      if redirected.isEmpty then ""
      else s""","redirects":{"from":"$redirected","to":"$item"}"""
    val asked = if redirected.isEmpty then item else redirected
    asked ->
      s"""{"type":"item","id":"$item","labels":$labels,"descriptions":$descriptions,
         |"aliases":$aliases,"claims":$statements,"sitelinks":$sitelinks$from}""".stripMargin

  private def missing(item: String): (String, String) = item -> s"""{"id":"$item","missing":""}"""

  private def answer(entities: Seq[(String, String)]): Reply =
    val body = entities.map((key, value) => s""""$key":$value""").mkString(",")
    Reply.json(s"""{"entities":{$body},"success":1}""")

  private def people(ids: String*)(entities: (String, String)*): Step =
    Step.api(
      "action" -> "wbgetentities",
      "ids" -> ids.mkString("|"),
      "languages" -> "uk|en|ru",
      "props" -> "aliases|claims|descriptions|labels|sitelinks"
    )(answer(entities))

  private def named(ids: String*)(entities: (String, String)*): Step =
    Step.api(
      "action" -> "wbgetentities",
      "ids" -> ids.mkString("|"),
      "languages" -> "uk|en",
      "sitefilter" -> "ukwiki",
      "props" -> "labels|sitelinks"
    )(answer(entities))

  private def found(item: String, article: Option[String] = None): Found =
    Found(id(item), Vector(Source.DiedCategory(1956)), article.map(title), None)

  private def read(views: Views, found: Vector[Found])(steps: Step*): People =
    val backend = ScriptedBackend.sync(steps*)
    val people = Facts.people(Wiki(TestWiki.config, backend), views.api, found, Year)
    backend.assertExhausted()
    people

  "Facts.people" should "make a person of an item" in {
    val statements = claims(
      "P569" -> Vector(statement(time("P569", "+1901-02-03T00:00:00Z", TimePrecision.Day))),
      "P570" -> Vector(
        statement(time("P570", "+1955-00-00T00:00:00Z", TimePrecision.Year)),
        statement(time("P570", "+1956-05-06T00:00:00Z", TimePrecision.Day), "preferred")
      ),
      "P106" -> Vector(statement(item("P106", "Q201"))),
      "P800" -> Vector(statement(item("P800", "Q301")), statement(item("P800", "Q302"))),
      "P373" -> Vector(statement(text("P373", "Ivan Example"))),
      "P1472" -> Vector(statement(text("P1472", "Ivan Exampleson"))),
      "P4613" -> Vector(statement(text("P4613", "101"))),
      "P9765" -> Vector(statement(text("P9765", "Приклад")))
    )
    val person = entity(
      "Q101",
      labels = terms("uk" -> "Іван Приклад", "en" -> "Ivan Example", "ru" -> "Иван Пример"),
      descriptions = terms("uk" -> "вигаданий поет", "en" -> "made-up poet"),
      aliases = """{"en":[{"language":"en","value":"I. Example"}],
                  |"uk":[{"language":"uk","value":"І. Приклад"}]}""".stripMargin,
      statements = statements,
      sitelinks = links(
        "ukwiki" -> "Приклад Іван",
        "ukwikisource" -> "Автор:Іван Приклад",
        "enwiki" -> "Ivan Example"
      )
    )
    val result = read(Views(1), Vector(found("Q101")))(
      people("Q101")(person),
      named("Q201", "Q301", "Q302")(
        entity(
          "Q201",
          labels = terms("uk" -> "поет", "en" -> "poet"),
          sitelinks = links("ukwiki" -> "Поет")
        ),
        entity(
          "Q301",
          labels = terms("uk" -> "Вірші"),
          sitelinks = links("ukwiki" -> "Вірші (збірка)")
        ),
        entity("Q302", labels = terms("en" -> "Songs"))
      )
    )
    result shouldBe People(
      Vector(
        Person(
          id("Q101"),
          Map("uk" -> "Іван Приклад", "en" -> "Ivan Example", "ru" -> "Иван Пример"),
          Some("вигаданий поет"),
          Vector("Іван Приклад", "Ivan Example", "Иван Пример", "I. Example"),
          Some(title("Приклад Іван")),
          Some(title("Автор:Іван Приклад")),
          Some(1901),
          Vector(DeathDate(1956, TimePrecision.Day)),
          Vector(Named(id("Q201"), Some("поет"), Some(title("Поет")))),
          Vector(
            Named(id("Q301"), Some("Вірші"), Some(title("Вірші (збірка)"))),
            Named(id("Q302"), Some("Songs"), None)
          ),
          Some("Ivan Example"),
          Some("Ivan Exampleson"),
          Some("101"),
          Some("Приклад"),
          3,
          1L,
          Vector(Source.DiedCategory(1956))
        )
      ),
      Vector.empty
    )
  }

  it should "keep the year written in a death date coarser than a year" in {
    val statements = claims(
      "P570" -> Vector(
        statement(time("P570", "+1950-00-00T00:00:00Z", TimePrecision.Decade)),
        statement("""{"snaktype":"somevalue","property":"P570"}""")
      )
    )
    val result = read(Views(), Vector(found("Q101")))(
      people("Q101")(entity("Q101", statements = statements))
    )
    result.people.map(_.died) shouldBe Vector(Vector(DeathDate(1950, TimePrecision.Decade)))
  }

  it should "keep the pages a wiki named where the item has none" in {
    val named = Found(
      id("Q101"),
      Vector(Source.PosthumouslyRehabilitated),
      Some(title("Приклад")),
      Some(title("Автор:Приклад"))
    )
    val result = read(Views(), Vector(named))(people("Q101")(entity("Q101")))
    result.people.map(person => (person.article, person.wikisource)) shouldBe
      Vector((Some(title("Приклад")), Some(title("Автор:Приклад"))))
  }

  it should "join the sources of one item" in {
    val page = title("Автор:Приклад")
    val twice = Vector(
      found("Q101"),
      Found(id("Q101"), Vector(Source.WikisourceAuthor(page, Some(1956))), None, Some(page))
    )
    val result = read(Views(), twice)(people("Q101")(entity("Q101")))
    result.people.map(_.sources) shouldBe
      Vector(Vector(Source.DiedCategory(1956), Source.WikisourceAuthor(page, Some(1956))))
  }

  it should "join an item with the one that redirects to it" in {
    val redirected = Vector(
      found("Q100"),
      Found(id("Q101"), Vector(Source.PosthumouslyRehabilitated), None, None)
    )
    val result = read(Views(), redirected)(
      people("Q100", "Q101")(entity("Q101", redirected = "Q100"), entity("Q101"))
    )
    result.people.map(person => person.item -> person.sources) shouldBe
      Vector(id("Q101") -> Vector(Source.DiedCategory(1956), Source.PosthumouslyRehabilitated))
    result.missing shouldBe empty
  }

  it should "name a missing item" in {
    val result = read(Views(), Vector(found("Q101"), found("Q102")))(
      people("Q101", "Q102")(missing("Q101"), entity("Q102"))
    )
    result.people.map(_.item) shouldBe Vector(id("Q102"))
    result.missing shouldBe Vector(id("Q101"))
  }

  it should "name an item whose statements cannot be read as missing" in {
    val broken = entity("Q101", statements = """{"P570":[{"rank":"normal"}]}""")
    val result = read(Views(), Vector(found("Q101")))(people("Q101")(broken))
    result shouldBe People(Vector.empty, Vector(id("Q101")))
  }

  it should "ask for at most 50 items at a time" in {
    val ids = (101 to 151).map(number => s"Q$number")
    val result = read(Views(), ids.map(found(_)).toVector)(
      people(ids.take(50)*)(ids.take(50).map(entity(_))*),
      people(ids.drop(50)*)(ids.drop(50).map(entity(_))*)
    )
    result.people.map(_.item) shouldBe ids.map(id).toVector
  }

  it should "sum the views of the year before" in {
    val views = Views(2, 3)
    val result = read(views, Vector(found("Q101", Some("Приклад Іван")), found("Q102")))(
      people("Q101", "Q102")(entity("Q101"), entity("Q102"))
    )
    result.people.map(_.views) shouldBe Vector(5L, 0L)
    views.addresses should have size 1
    views.addresses.head should include("/per-article/uk.wikipedia/all-access/user/")
    views.addresses.head should endWith("/daily/20260101/20261231")
  }

  it should "ask for nothing where no item is found" in {
    read(Views(), Vector.empty)() shouldBe People(Vector.empty, Vector.empty)
  }
