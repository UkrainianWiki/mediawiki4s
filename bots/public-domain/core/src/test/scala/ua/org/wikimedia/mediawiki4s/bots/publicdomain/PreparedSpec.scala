package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.{Instant, LocalDate}
import java.util.Comparator

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.item.TimePrecision

/** A made-up kept run of the list of 2027. */
class PreparedSpec extends AnyFlatSpec with Matchers with EitherValues:

  private def item(number: Int): EntityId = EntityId.parse(s"Q$number").get

  private val Article = PageTitle("Приклад Перший")
  private val Author = PageTitle("Автор:Приклад Перший")

  private val Full = Person(
    item = item(101),
    labels = Map("uk" -> "Приклад Перший", "en" -> "Example First"),
    description = Some("вигаданий поет"),
    names = Vector("Приклад Перший", "Example First"),
    article = Some(Article),
    wikisource = Some(Author),
    born = Some(1901),
    died = Vector(DeathDate(1956, TimePrecision.Day)),
    occupations = Vector(Named(item(201), Some("поет"), Some(PageTitle("Поет")))),
    works = Vector(Named(item(301), None, None)),
    commonsCategory = Some("Example First"),
    commonsCreator = Some("Example Firstson"),
    esu = Some("101"),
    vue = Some("Приклад"),
    sitelinks = 3,
    views = 12345L,
    sources = Vector(
      Source.DiedCategory(1956),
      Source.WikidataDump(LocalDate.of(2026, 12, 21), 1956, Tie.values.toVector),
      Source.PosthumouslyRehabilitated,
      Source.WikisourceAuthor(Author, Some(1956)),
      Source.WikipediaHint(Article, 1956),
      Source.Decided
    )
  )

  private val Bare = Person(
    item(102),
    Map.empty,
    None,
    Vector.empty,
    None,
    None,
    None,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    None,
    None,
    None,
    None,
    0,
    0L,
    Vector.empty
  )

  private val Run = Prepared(
    year = 2027,
    made = Instant.parse("2027-01-02T03:04:05Z"),
    people = Vector(Full, Bare),
    withoutItem = Vector(PageTitle("Приклад Без Елемента")),
    unconfirmed = Vector(PageTitle("Автор:Приклад Непевний")),
    missing = Vector(item(105)),
    leads = Vector(
      Lead(PageTitle("Commons:Deletion requests/A"), LeadKind.Undelete, Vector(item(101))),
      Lead(PageTitle("Commons:Deletion requests/B"), LeadKind.FreedomOfPanorama, Vector.empty)
    ),
    unread = Vector(PageTitle("Commons:Deletion requests/C"))
  )

  private def inFolder[A](use: Path => A): A =
    val folder = Files.createTempDirectory("public-domain")
    try use(folder)
    finally
      Using.resource(Files.walk(folder)) { paths =>
        paths.sorted(Comparator.reverseOrder[Path]).iterator.asScala.foreach(Files.delete)
      }

  "Prepared.file" should "be the run of a year under the cache" in {
    Prepared.file(Path.of("cache"), 2027) shouldBe
      Path.of("cache", "mediawiki4s", "public-domain", "2027", "prepared.json")
  }

  "Prepared" should "save and load a run" in inFolder { folder =>
    val file = Prepared.file(folder, 2027)
    Prepared.save(Run.copy(people = Vector.empty), file)
    Prepared.save(Run, file)

    Prepared.load(file, 2027).value shouldBe Run
    Using.resource(Files.list(file.getParent))(_.iterator.asScala.toVector) shouldBe Vector(file)
  }

  it should "refuse a file of another year" in inFolder { folder =>
    val file = Prepared.file(folder, 2028)
    Prepared.save(Run, file)

    Prepared.load(file, 2028).left.value should include("2027")
  }

  it should "say that there is no file" in inFolder { folder =>
    Prepared.load(Prepared.file(folder, 2027), 2027).left.value should include("no prepared run")
  }

  it should "refuse a broken file" in inFolder { folder =>
    val file = folder.resolve("prepared.json")
    Vector("{\"year\":2027", "{\"year\":2027}", "[]").foreach { text =>
      Files.writeString(file, text, UTF_8)
      Prepared.load(file, 2027).left.value should include("cannot be read")
    }
  }
