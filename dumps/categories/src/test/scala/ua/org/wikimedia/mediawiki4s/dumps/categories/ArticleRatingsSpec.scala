package ua.org.wikimedia.mediawiki4s.dumps.categories

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, NoSuchFileException, Path}
import java.time.LocalDate
import java.util.zip.{GZIPInputStream, GZIPOutputStream}

import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpSite
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.record.Rating
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class ArticleRatingsSpec extends AnyFlatSpec with Matchers:

  private val RunDay = LocalDate.of(2026, 12, 1)

  private def page(id: Long, namespace: Int, title: String, redirect: Boolean = false): String =
    s"($id,$namespace,'$title',${if redirect then 1 else 0},0,0.5,'20260101000000',NULL,1,1," +
      "NULL,NULL)"

  private val Pages = Vector(
    page(101, 0, "Перший_атом"),
    page(102, 0, "Світло"),
    page(103, 0, "Лінза"),
    page(104, 0, "Призма"),
    page(105, 0, "Промінь"),
    page(106, 0, "Спектр"),
    page(107, 0, "Переспрямування", redirect = true),
    page(201, 1, "Перший_атом"),
    page(202, 1, "Світло"),
    page(203, 1, "Лінза"),
    page(204, 1, "Призма"),
    page(205, 1, "Промінь"),
    page(207, 1, "Переспрямування"),
    page(208, 1, "Нічого"),
    page(209, 11, "Спектр")
  ).mkString(",")

  /** The categories of each talk page. */
  private val Rated: Vector[(Long, String)] = Vector(
    201L -> "Статті_проєкту_Фізика_III_рівня",
    201L -> "Статті_проєкту_Фізика_високої_важливості",
    201L -> "Статті_проєкту_Фізика_III_рівня_високої_важливості",
    201L -> "Статті_проєкту_«Київ»_II_рівня",
    201L -> "Статті_проєкту_«Київ»_низької_важливості",
    202L -> "Добрі_статті_проєкту_Фізика",
    202L -> "Статті_проєкту_Фізика",
    203L -> "Статті_проєкту_Фізика_невідомого_рівня",
    204L -> "Статті_проєкту_Фізика_IV_рівня",
    204L -> "Статті_проєкту_Фізика_I_рівня",
    205L -> "Статті_проєкту_Фізика_V_рівня",
    205L -> "Оптика",
    207L -> "Статті_проєкту_Фізика_I_рівня",
    208L -> "Статті_проєкту_Фізика_I_рівня",
    209L -> "Статті_проєкту_Фізика_I_рівня",
    106L -> "Статті_проєкту_Фізика_I_рівня"
  )

  private val targets = Rated.map((_, name) => name).distinct.zipWithIndex.toMap

  private val PageJob = DumpSite.done("page", Pages)
  private val PropertiesJob = DumpSite.done("page_props", "")
  private val TargetsJob = DumpSite.done(
    "linktarget",
    targets.map((name, id) => s"(${id + 1},14,'$name')").mkString(",")
  )
  private val TodayJob = DumpSite.done(
    "categorylinks",
    Rated
      .map((from, to) => s"($from,'K','2026-01-01 00:00:00','','page',1,${targets(to) + 1})")
      .mkString(",")
  )
  private val OlderJob = DumpSite.written(
    "categorylinks",
    """CREATE TABLE `categorylinks` (
      |  `cl_from` int(8) unsigned NOT NULL DEFAULT 0,
      |  `cl_to` varbinary(255) NOT NULL DEFAULT '',
      |  `cl_type` enum('page','subcat','file') NOT NULL DEFAULT 'page'
      |) ENGINE=InnoDB DEFAULT CHARSET=binary;""".stripMargin,
    Rated.map((from, to) => s"($from,'$to','page')").mkString(",")
  )

  private def read(jobs: DumpSite.Job*): ArticleRatings =
    val run = DumpSite(Map("20261201" -> jobs.toVector)).dumps.run("xx.wikipedia", RunDay)
    ArticleRatings.read(run, CategoryGraph.read(run), Ukrainian.Names)

  private lazy val ratings = read(PageJob, TodayJob, PropertiesJob, TargetsJob)

  private def told(ratings: ArticleRatings, article: Long) =
    ratings
      .of(PageId(article))
      .map(one => (one.project, one.quality.map(_.word), one.importance.map(_.word)))

  /** All that the ratings tell. */
  private def contents(ratings: ArticleRatings): Vector[Any] =
    val articles = (100L to 210L).map(id => ratings.of(PageId(id))).toVector
    Vector(ratings.wiki, ratings.date, ratings.names, ratings.rated, ratings.projects) ++
      ratings.almost ++ articles

  "The ratings of an article" should "be those of every project, each put together" in {
    told(ratings, 101) shouldBe Vector(
      ("Київ", Some("II"), Some("низька")),
      ("Фізика", Some("III"), Some("висока"))
    )
    told(ratings, 102) shouldBe Vector(("Фізика", Some("Добра стаття"), None))
  }

  they should "tell an unknown one from none" in {
    ratings.of(PageId(103)) shouldBe Vector(Rating("Фізика", None, None))
    ratings.of(PageId(105)) shouldBe empty
    ratings.of(PageId(999)) shouldBe empty
  }

  they should "have the better one of two levels of one project" in {
    told(ratings, 104) shouldBe Vector(("Фізика", Some("I"), None))
  }

  they should "come of the article's own talk page alone" in {
    Vector(106, 107, 207, 208, 209).foreach(id => told(ratings, id) shouldBe empty)
  }

  "The ratings of a run" should "count and name what they have" in {
    ratings.wiki shouldBe "xx.wikipedia"
    ratings.date shouldBe RunDay
    ratings.rated shouldBe 4
    ratings.projects shouldBe Set("Київ", "Фізика")
    for project <- ratings.projects do
      ratings.ratedBy(project) shouldBe
        ratings.byArticle.valuesIterator.count(_.exists(_.project == project))
    ratings.ratedBy("Хімія") shouldBe 0
    ratings.almost shouldBe Vector(CategoryName("Статті проєкту Фізика V рівня"))
  }

  they should "be the same of an older run" in {
    contents(read(PageJob, OlderJob, PropertiesJob)) shouldBe contents(ratings)
  }

  private def inFile[A](test: Path => A): A = temporary: folder =>
    val file = folder.resolve("new").resolve("ratings.tsv.gz")
    ArticleRatings.save(ratings, file)
    test(file)

  "Kept ratings" should "be the same when they are read again" in inFile { file =>
    ArticleRatings.load(file).map(contents) shouldBe Some(contents(ratings))
    val bytes = Files.readAllBytes(file).toVector
    ArticleRatings.load(file).foreach(ArticleRatings.save(_, file))
    Files.readAllBytes(file).toVector shouldBe bytes
  }

  they should "be none of an empty, a cut or another file" in inFile { file =>
    val bytes = Files.readAllBytes(file)
    for length <- 0 until bytes.length do
      Files.write(file, bytes.take(length))
      withClue(length)(ArticleRatings.load(file) shouldBe None)
    Files.writeString(file, "ratings")
    ArticleRatings.load(file) shouldBe None
  }

  they should "be none of another version" in inFile { file =>
    def rewrite(version: String): Unit =
      val text = Using.resource(GZIPInputStream(Files.newInputStream(file)))(_.readAllBytes())
      val changed = String(text, UTF_8).replaceFirst("ratings\t\\d+", s"ratings\t$version")
      Using.resource(GZIPOutputStream(Files.newOutputStream(file)))(
        _.write(changed.getBytes(UTF_8))
      )
    rewrite("2")
    ArticleRatings.load(file) shouldBe None
    rewrite("1")
    ArticleRatings.load(file).map(contents) shouldBe Some(contents(ratings))
  }

  they should "be told as missing by the file's name" in temporary { folder =>
    a[NoSuchFileException] should be thrownBy ArticleRatings.load(folder.resolve("none"))
  }
