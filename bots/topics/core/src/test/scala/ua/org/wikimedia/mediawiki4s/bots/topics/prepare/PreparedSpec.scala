package ua.org.wikimedia.mediawiki4s.bots.topics.prepare

import java.nio.charset.StandardCharsets.UTF_8
import java.net.ConnectException
import java.nio.file.{AccessDeniedException, Files, Path}
import java.time.LocalDate

import scala.collection.mutable.ArrayBuffer

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.client4.testing.BackendStub

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{
  DumpStatements,
  Property,
  Scope,
  StatementOrigin,
  StatementSource,
  Statements,
  Wanted
}
import ua.org.wikimedia.mediawiki4s.bots.topics.project.{
  ProjectName,
  ProjectSource,
  TheirArticle,
  TheirProject
}
import ua.org.wikimedia.mediawiki4s.bots.topics.{MadeLinks, MadeRun}
import ua.org.wikimedia.mediawiki4s.modules.ModuleUnavailable
import ua.org.wikimedia.mediawiki4s.{HttpError, UserAgent}
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.{sha1, temporary}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{
  ArticleRatings,
  CategoryGraph,
  ItemId,
  Ukrainian
}
import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, DumpSite, DumpSource, Http}
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.ItemLinks
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.replicas.ReplicaError
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, PageTitle}

class PreparedSpec extends AnyFlatSpec with Matchers:

  import Checking.{Checked, Mounted, Unchecked}
  import MadeRun.Wiki

  private val Day = LocalDate.of(2026, 12, 1)
  private val Today = LocalDate.of(2026, 12, 24)
  private val Country = Property.parse("P17").get
  private val Always = StatementSource.forRules(Wiki) ++ StatementSource.forJudging(Wiki)

  /** Runs that no spec may ask for. */
  private val noRuns: Runs = new Runs:
    def dates(wiki: String) = fail("the runs were asked")
    def open(wiki: String, date: LocalDate) = fail("a run was opened")
    def newest(wiki: String) = fail("the newest run was asked")
    val remade = false
    val mounted = false

  private def siteOf(runs: (String, Vector[DumpSite.Job])*): Runs =
    Runs.site(DumpSite(runs.toMap).dumps)

  /** A service that gives each set one row, and counts what it is asked. */
  private final class Service:
    val asked: ArrayBuffer[String] = ArrayBuffer.empty
    private val entity = "<http://www.wikidata.org/entity/Q"
    private val backend = BackendStub.synchronous.whenAnyRequest.thenRespondF { request =>
      val query = request.uri.params.get("query").get
      asked += query
      val text =
        if query.contains("COUNT") then "?n\n1\n" else s"?i\t?v\n${entity}1>\t${entity}2>\n"
      testing.ResponseStub.adjust(text.getBytes(UTF_8))
    }
    val source: StatementSource = StatementSource(
      Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ()),
      uri"https://example.org/sparql",
      _ => ()
    )

  private final class Fixture(folder: Path):
    val kept: Kept = Kept(folder.resolve("kept"))
    val told: ArrayBuffer[Preparing] = ArrayBuffer.empty
    val preparation: Preparation = Preparation(kept, step => told += step)

    /** Keeps statements of `date` that hold a P31 of `sets`. */
    def keepSets(date: LocalDate, wiki: String, sets: Vector[Wanted]): Path =
      val builder = Statements.builder(wiki, date, sets)
      builder.add(Property.InstanceOf, ItemId(1), ItemId(2))
      val file = kept.statementsFile(Wiki, date)
      Statements.write(builder.result(), file)
      file

    def keepStatements(date: LocalDate): Path =
      keepSets(date, Wiki, Always)

  private def prepared(test: Fixture => Unit): Unit = temporary(folder => test(Fixture(folder)))

  "The kept files" should "be named by the wiki and the day, and found by them" in temporary {
    folder =>
      val kept = Kept(folder)
      kept.graphFile(Wiki, Day) shouldBe folder.resolve("graph-xx.wikipedia-20261201.bin")
      kept.statementsFile(Wiki, Day) shouldBe
        folder.resolve("statements-xx.wikipedia-20261201.tsv.gz")
      Vector(
        "graph-xx.wikipedia-20261101.bin",
        "graph-xx.wikipedia-20261201.bin",
        "graph-xx.wikipedia-20269901.bin",
        "graph-xxx.wikipedia-20261202.bin",
        "graph-xxxwikipedia-20261203.bin",
        "statements-xx.wikipedia-20261224.tsv.gz"
      ).foreach(name => Files.createFile(folder.resolve(name)))
      kept.graphs(Wiki) shouldBe Vector(Day, LocalDate.of(2026, 11, 1))
      kept.statements(Wiki) shouldBe Vector(Today)
      Kept(folder.resolve("none")).graphs(Wiki) shouldBe empty
      Kept.folder(Map("XDG_CACHE_HOME" -> folder.toString)) shouldBe
        folder.resolve("mediawiki4s").resolve("topics")
  }

  "The graph" should "be made of the newest finished run and kept" in prepared { fx =>
    val runs = siteOf("20261101" -> MadeRun.whole, "20261201" -> MadeRun.started)
    val day = LocalDate.of(2026, 11, 1)
    fx.preparation.graph(Wiki, None, runs) shouldBe day
    CategoryGraph.load(fx.kept.graphFile(Wiki, day)).get.links shouldBe 1
    fx.told.toVector shouldBe Vector(
      Preparing.Reading(day, Checked),
      Preparing.GraphMade(fx.kept.graphFile(Wiki, day), 2, 1, 1)
    )
  }

  it should "not be made again when it is kept whole, and be when the file is damaged" in prepared {
    fx =>
      val runs = siteOf("20261201" -> MadeRun.whole)
      val file = fx.kept.graphFile(Wiki, Day)
      fx.preparation.graph(Wiki, None, runs)
      fx.told.clear()
      fx.preparation.graph(Wiki, None, runs) shouldBe Day
      // A run asked for that is kept needs no look at the site.
      fx.preparation.graph(Wiki, Some(Day), noRuns) shouldBe Day
      fx.told.toVector shouldBe Vector.fill(2)(Preparing.GraphKept(Day, file, Checked))
      Files.write(file, Array[Byte](1, 2, 3))
      fx.preparation.graph(Wiki, None, runs)
      CategoryGraph.load(file).get.links shouldBe 1
  }

  it should "name the nearest complete runs around one that is missing or not finished" in prepared {
    fx =>
      val runs = siteOf(
        "20260901" -> MadeRun.whole,
        "20261001" -> MadeRun.whole,
        "20261101" -> MadeRun.started,
        "20261201" -> MadeRun.whole,
        "20261220" -> MadeRun.whole
      )
      Vector(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 15)).foreach { asked =>
        val refused =
          the[PrepareError.NoRun] thrownBy fx.preparation.graph(Wiki, Some(asked), runs)
        refused.before shouldBe Some(LocalDate.of(2026, 10, 1))
        refused.after shouldBe Some(Day)
        refused.getMessage should include("complete runs nearest to it: 20261001 before, 20261201")
      }
      val early = LocalDate.of(2026, 1, 1)
      val first = the[PrepareError.NoRun] thrownBy fx.preparation.graph(Wiki, Some(early), runs)
      first.getMessage should include("none before, 20260901 after")
      fx.kept.graphs(Wiki) shouldBe empty
  }

  it should "stop at a run that lacks a table only its reading asks for" in prepared { fx =>
    val runs = siteOf("20261101" -> MadeRun.whole, "20261201" -> MadeRun.withoutTargets)
    val refused = the[PrepareError.NoRun] thrownBy fx.preparation.graph(Wiki, Some(Day), runs)
    refused.getMessage should include("no table linktarget")
    refused.getMessage should include("20261101 before, none after")
  }

  it should "be the kept one when the site no longer has the run" in prepared { fx =>
    val old = LocalDate.of(2026, 6, 1)
    val gone = siteOf("20261201" -> MadeRun.whole)
    val file = fx.kept.keep(CategoryGraph.Builder(Wiki, old).result(), Unchecked)
    fx.preparation.graph(Wiki, Some(old), gone) shouldBe old
    fx.told.toVector shouldBe Vector(Preparing.GraphKept(old, file, Unchecked))
    fx.kept.checking(Wiki, old) shouldBe Unchecked
    // One that cannot be read is of no use, nor is one whose run the site has and has not finished.
    val started = siteOf("20260601" -> MadeRun.started)
    a[PrepareError.NoRun] should be thrownBy fx.preparation.graph(Wiki, Some(old), started)
    Files.write(file, Array[Byte](1, 2, 3))
    a[PrepareError.NoRun] should be thrownBy fx.preparation.graph(Wiki, Some(old), gone)
  }

  it should "pass over a folder's newest run without the link targets" in temporary { folder =>
    val fx = Fixture(folder)
    MadeRun.write(folder, "20261101", MadeRun.whole)
    MadeRun.write(folder, "20261201", MadeRun.withoutTargets)
    fx.preparation.graph(Wiki, None, Runs.in(folder)) shouldBe LocalDate.of(2026, 11, 1)
    val refused = the[PrepareError.NoRun] thrownBy
      fx.preparation.graph(Wiki, Some(Day), Runs.in(folder))
    refused.getMessage should include("no table linktarget")
    refused.getMessage should include("20261101 before, none after")
  }

  it should "say that a wiki has no finished run" in prepared { fx =>
    val runs = siteOf("20261201" -> MadeRun.started)
    val refused = the[PrepareError.NoRuns] thrownBy fx.preparation.graph(Wiki, None, runs)
    refused.getMessage shouldBe "xx.wikipedia has no complete run"
  }

  it should "tell a folder that has gone, not a run that is missing" in temporary { root =>
    val gone = root.resolve("gone")
    Vector(None, Some(Day)).foreach { asked =>
      (the[DumpError.NoFile] thrownBy
        Fixture(root).preparation.graph(Wiki, asked, Runs.in(gone))) shouldBe
        DumpError.NoFile(gone.toString)
    }
  }

  it should "be made of a folder's run, telling that nothing was checked" in temporary { folder =>
    val fx = Fixture(folder)
    MadeRun.write(folder, "20261101", MadeRun.whole)
    MadeRun.write(folder, "20261201", MadeRun.whole)
    fx.preparation.graph(Wiki, None, Runs.in(folder)) shouldBe Day
    fx.told.head shouldBe Preparing.Reading(Day, Unchecked)
    val older = LocalDate.of(2026, 11, 1)
    fx.preparation.graph(Wiki, Some(older), Runs.in(folder)) shouldBe older
    fx.kept.graphs(Wiki) shouldBe Vector(Day, older)
  }

  it should "be remembered as not checked, and be made again of a checked run" in temporary {
    folder =>
      val fx = Fixture(folder)
      def checking = Prepared.open(Wiki, None, None, None, fx.kept).checking
      fx.keepStatements(Today)
      MadeRun.write(folder, "20261201", MadeRun.whole)
      fx.preparation.graph(Wiki, None, Runs.in(folder))
      checking shouldBe Unchecked
      val runs = siteOf("20261201" -> MadeRun.whole)
      fx.told.clear()
      fx.preparation.graph(Wiki, Some(Day), runs)
      fx.told.head shouldBe Preparing.Reading(Day, Checked)
      checking shouldBe Checked
      fx.preparation.graph(Wiki, None, runs)
      fx.told.last shouldBe Preparing.GraphKept(Day, fx.kept.graphFile(Wiki, Day), Checked)
      // A graph of a folder in the place of a checked one is not checked, also once it was removed.
      fx.preparation.graph(Wiki, None, Runs.in(folder))
      checking shouldBe Unchecked
      fx.preparation.graph(Wiki, None, runs)
      Files.delete(fx.kept.graphFile(Wiki, Day))
      fx.preparation.graph(Wiki, None, Runs.in(folder))
      checking shouldBe Unchecked
      fx.kept.graphs(Wiki) shouldBe Vector(Day)
  }

  it should "not be made of a folder's file with another SHA-1 than its status gives" in
    temporary { folder =>
      val fx = Fixture(folder)
      MadeRun.write(folder, "20261201", MadeRun.whole)
      val run = folder.resolve("xxwiki").resolve("20261201")
      def described(table: String, sum: Array[Byte] => String): String =
        val name = s"xxwiki-20261201-$table.sql.gz"
        val bytes = Files.readAllBytes(run.resolve(name))
        s""""$table": {"status": "done", "files":
           | {"$name": {"size": ${bytes.length}, "sha1": "${sum(bytes)}"}}}""".stripMargin
      def describe(ofPages: Array[Byte] => String): Unit =
        val others = Vector("categorylinks", "linktarget", "page_props").map(described(_, sha1))
        val jobs = (described("page", ofPages) +: others).mkString(",")
        Files.writeString(run.resolve("dumpstatus.json"), s"""{"jobs": {$jobs}}"""): Unit
      describe(_ => "ab01" * 10)
      a[PrepareError.NoRun] should be thrownBy
        fx.preparation.graph(Wiki, Some(Day), Runs.in(folder))
      describe(sha1)
      fx.preparation.graph(Wiki, Some(Day), Runs.in(folder)) shouldBe Day
      fx.kept.checking(Wiki, Day) shouldBe Checked
    }

  it should "be made again of a folder though one of that day is kept" in temporary { folder =>
    val fx = Fixture(folder)
    MadeRun.write(folder, "20261201", MadeRun.whole)
    fx.preparation.graph(Wiki, None, Runs.in(folder))
    fx.preparation.graph(Wiki, None, Runs.in(folder))
    fx.told.count { case _: Preparing.GraphMade => true; case _ => false } shouldBe 2
  }

  /** The runs under `folder` as on a server that has the dumps mounted; no spec may ask the
    * network.
    */
  private def mountedIn(folder: Path): Runs =
    val backend = BackendStub.synchronous.whenAnyRequest.thenRespondF(_ => fail("it was asked"))
    val http = Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ())
    Runs.of(http, DumpSource.folder(folder))

  it should "be made once of a mounted run, whose files nobody checked" in temporary { folder =>
    val fx = Fixture(folder)
    MadeRun.write(folder, "20261201", MadeRun.whole)
    MadeRun.describe(folder, "20261201")
    val file = fx.kept.graphFile(Wiki, Day)
    fx.preparation.graph(Wiki, None, mountedIn(folder)) shouldBe Day
    fx.told.head shouldBe Preparing.Reading(Day, Mounted)
    fx.keepStatements(Today)
    Prepared.open(Wiki, None, None, None, fx.kept).checking shouldBe Mounted
    fx.told.clear()
    Vector(None, Some(Day)).foreach { asked =>
      fx.preparation.graph(Wiki, asked, mountedIn(folder)) shouldBe Day
    }
    fx.told.toVector shouldBe Vector.fill(2)(Preparing.GraphKept(Day, file, Mounted))
    // Where the site is read it is made again, as every graph of files that nobody checked.
    fx.preparation.graph(Wiki, None, siteOf("20261201" -> MadeRun.whole))
    fx.kept.checking(Wiki, Day) shouldBe Checked
    fx.preparation.graph(Wiki, None, mountedIn(folder))
    fx.told.last shouldBe Preparing.GraphKept(Day, file, Checked)
  }

  it should "be made again of a mounted run when it was made of files without a status" in temporary {
    root =>
      val fx = Fixture(root)
      val (own, copy) = (root.resolve("own"), root.resolve("mounted"))
      Vector(own, copy).foreach(MadeRun.write(_, "20261201", MadeRun.whole))
      MadeRun.describe(copy, "20261201")
      Vector(None, Some(Day)).foreach { asked =>
        fx.preparation.graph(Wiki, None, Runs.in(own))
        fx.kept.checking(Wiki, Day) shouldBe Unchecked
        fx.told.clear()
        fx.preparation.graph(Wiki, asked, mountedIn(copy)) shouldBe Day
        fx.told.head shouldBe Preparing.Reading(Day, Mounted)
        fx.kept.checking(Wiki, Day) shouldBe Mounted
      }
  }

  it should "be made each time of a mounted run without a status, of whose files nothing is known" in
    temporary { folder =>
      val fx = Fixture(folder)
      MadeRun.write(folder, "20261201", MadeRun.whole)
      (1 to 2).foreach { _ =>
        fx.told.clear()
        fx.preparation.graph(Wiki, Some(Day), mountedIn(folder)) shouldBe Day
        fx.told.head shouldBe Preparing.Reading(Day, Unchecked)
        fx.kept.checking(Wiki, Day) shouldBe Unchecked
      }
    }

  it should "stay as it is when the mounted folder has its run no more" in temporary { root =>
    val fx = Fixture(root)
    val own = root.resolve("own")
    MadeRun.write(own, "20261201", MadeRun.whole)
    fx.preparation.graph(Wiki, None, Runs.in(own))
    val mounted = Files.createDirectory(root.resolve("mounted"))
    fx.preparation.graph(Wiki, Some(Day), mountedIn(mounted)) shouldBe Day
    fx.told.last shouldBe Preparing.GraphKept(Day, fx.kept.graphFile(Wiki, Day), Unchecked)
  }

  it should "tell a mounted folder that has gone by its name" in temporary { root =>
    val gone = root.resolve("gone")
    Vector(None, Some(Day)).foreach { asked =>
      (the[DumpError.NoFile] thrownBy
        Fixture(root).preparation.graph(Wiki, asked, mountedIn(gone))) shouldBe
        DumpError.NoFile(gone.toString)
    }
  }

  private val Physics = ProjectName("yy.wikipedia", "Physics")
  private val Rated = Vector(TheirArticle(PageTitle("Atom"), None, Some("B"), None))

  /** A source of projects that counts what it is asked. */
  private final class Theirs(
      answer: ProjectName => Vector[TheirArticle],
      val line: String = "a made-up source"
  ) extends ProjectSource:
    val asked: ArrayBuffer[ProjectName] = ArrayBuffer.empty
    def articles(name: ProjectName) =
      asked += name
      answer(name)

  "The projects of other wikis" should "be read once a day each" in prepared { fx =>
    val source = Theirs(_ => Rated)
    val file = fx.kept.projectFile(Physics, Today)
    val made = TheirProject(Physics, Today, source.line, Rated)
    fx.preparation.projects(Vector(Physics, Physics), Vector(source), Today)
    fx.preparation.projects(Vector(Physics), fail("the source was opened"), Today)
    source.asked.toVector shouldBe Vector(Physics)
    TheirProject.load(file) shouldBe Some(made)
    fx.told.toVector shouldBe Vector(
      Preparing.ProjectReading(Physics, source.line),
      Preparing.ProjectMade(file, made),
      Preparing.ProjectKept(Physics, file)
    )
    fx.preparation.projects(Vector(Physics), Vector(source), Today.plusDays(1))
    source.asked should have size 2
  }

  they should "be asked of the next source when one does not give them" in prepared { fx =>
    val first = Theirs(_ => throw ReplicaError.Unreachable("example.org"), "the first source")
    val empty = Theirs(_ => Vector.empty, "an empty source")
    val last = Theirs(_ => Rated)
    val unused = Theirs(_ => fail("it was asked"))
    fx.preparation.projects(Vector(Physics), Vector(first, empty, last, unused), Today)
    val made = TheirProject(Physics, Today, last.line, Rated)
    fx.told.toVector shouldBe Vector(
      Preparing.ProjectReading(Physics, first.line),
      Preparing.ProjectElsewhere(Physics, first.line, "cannot reach example.org"),
      Preparing.ProjectReading(Physics, empty.line),
      Preparing.ProjectElsewhere(
        Physics,
        empty.line,
        "it has no articles there: is its name as that wiki writes it, capitals too?"
      ),
      Preparing.ProjectReading(Physics, last.line),
      Preparing.ProjectMade(fx.kept.projectFile(Physics, Today), made)
    )
  }

  they should "be told as not read, stop nothing and leave the older file" in prepared { fx =>
    val yesterday = Today.minusDays(1)
    val chess = ProjectName("yy.wikipedia", "Chess")
    fx.preparation.projects(Vector(Physics), Vector(Theirs(_ => Rated)), yesterday)
    def why(answer: => Vector[TheirArticle]): String =
      fx.told.clear()
      fx.preparation.projects(
        Vector(Physics, chess),
        Vector(Theirs {
          case Physics => answer
          case _       => Rated
        }),
        Today
      )
      fx.kept.projects(Physics) shouldBe Vector(yesterday)
      fx.kept.projects(chess) shouldBe Vector(Today)
      fx.told.collect { case Preparing.ProjectNotMade(Physics, told) => told }.head
    why(Vector.empty) should startWith("it has no articles there")
    why(throw HttpError(503, None, "a detail")) shouldBe "HttpError(503)"
    why(throw ModuleUnavailable("query+projectpages")) shouldBe
      "that wiki has no ratings of its projects"
    val request = basicRequest.get(uri"https://example.org")
    why(
      throw SttpClientException.ConnectException(request, ConnectException("a detail"))
    ) shouldBe "ConnectException"
    // What the JDK throws for a host such as `en-.wikipedia.org`.
    why(throw IllegalArgumentException("a detail")) shouldBe "IllegalArgumentException"
  }

  private val Names = Ukrainian.Names
  private val OtherNames = Names.copy(levels = Names.levels.drop(1))
  private val AlmostRated = Vector(CategoryName("Статті проєкту Фізика V рівня"))

  private def ratings(fx: Fixture): Either[NoRatings, ArticleRatings] =
    val graph = CategoryGraph.load(fx.kept.graphFile(Wiki, Day)).get
    Prepared.ratings(graph, Some(Names), None, fx.kept)

  "The ratings" should "be made once of the run of the graph, and again for other names" in prepared {
    fx =>
      val runs = siteOf("20261201" -> MadeRun.whole)
      val file = fx.kept.ratingsFile(Wiki, Day)
      file.getFileName.toString shouldBe "ratings-xx.wikipedia-20261201.tsv.gz"
      fx.preparation.graph(Wiki, None, runs)
      ratings(fx).left.toOption shouldBe Some(NoRatings.NotKept)
      fx.told.clear()
      fx.preparation.ratings(Wiki, Day, runs, OtherNames)
      ratings(fx).left.toOption shouldBe Some(NoRatings.OtherNames)
      fx.preparation.ratings(Wiki, Day, runs, Names)
      fx.preparation.ratings(Wiki, Day, noRuns, Names)
      ratings(fx).map(_.of(PageId(101)).map(_.project)) shouldBe Right(Vector("Фізика"))
      fx.told.toVector shouldBe Vector(
        Preparing.RatingsMade(file, 1, 1, AlmostRated),
        Preparing.RatingsMade(file, 1, 1, AlmostRated),
        Preparing.RatingsKept(file)
      )
      Files.write(file, Array[Byte](1, 2, 3))
      ratings(fx).left.toOption shouldBe Some(NoRatings.NotKept)
      fx.preparation.ratings(Wiki, Day, runs, Names)
      ratings(fx).isRight shouldBe true
  }

  they should "not outlive the graph that they were read for" in prepared { fx =>
    val runs = siteOf("20261201" -> MadeRun.whole)
    fx.preparation.graph(Wiki, None, runs)
    fx.preparation.ratings(Wiki, Day, runs, Names)
    fx.kept.keep(CategoryGraph.load(fx.kept.graphFile(Wiki, Day)).get, Checked)
    ratings(fx).left.toOption shouldBe Some(NoRatings.NotKept)
  }

  they should "be told as not made of a run that is gone or lacks a table" in prepared { fx =>
    fx.preparation.graph(Wiki, None, siteOf("20261201" -> MadeRun.whole))
    fx.told.clear()
    fx.preparation.ratings(Wiki, Day, siteOf("20270101" -> MadeRun.whole), Names)
    fx.preparation.ratings(Wiki, Day, siteOf("20261201" -> MadeRun.withoutTargets), Names)
    fx.told.toVector match
      case Vector(gone, broken) =>
        gone shouldBe Preparing.RatingsNotMade(Day, "it is not there")
        broken match
          case Preparing.RatingsNotMade(Day, why) => why should include("linktarget")
          case other                              => fail(other.toString)
      case other => fail(other.toString)
    ratings(fx).left.toOption shouldBe Some(NoRatings.NotKept)
  }

  they should "be told as not made, and stop nothing, when the site or a file fails" in prepared {
    fx =>
      val whole = siteOf("20261201" -> MadeRun.whole)
      fx.preparation.graph(Wiki, None, whole)
      def failing(error: => Exception): Runs = new Runs:
        def dates(wiki: String) = whole.dates(wiki)
        def open(wiki: String, date: LocalDate) = throw error
        def newest(wiki: String) = whole.newest(wiki)
        val remade = false
        val mounted = false
      val request = basicRequest.get(uri"https://example.org")
      val broken = MadeRun.whole.map: job =>
        if job.table == "linktarget" then
          job.copy(body = Some(() => throw AccessDeniedException("/dumps/linktarget")))
        else job
      def why(runs: Runs): String =
        fx.told.clear()
        fx.preparation.ratings(Wiki, Day, runs, Names)
        fx.told.toVector match
          case Vector(Preparing.RatingsNotMade(Day, told)) => told
          case other                                       => fail(other.toString)
      why(failing(DumpError.Http(503, "https://example.org"))) shouldBe
        "HTTP 503 from https://example.org"
      why(
        failing(SttpClientException.ConnectException(request, ConnectException("a detail")))
      ) should
        include("ConnectException")
      why(siteOf("20261201" -> broken)) should not be empty
      an[InterruptedException] should be thrownBy
        fx.preparation.ratings(Wiki, Day, failing(InterruptedException()), Names)
  }

  they should "be read from a folder's run, and be none without names" in temporary { folder =>
    val fx = Fixture(folder)
    MadeRun.write(folder, "20261201", MadeRun.whole)
    fx.preparation.graph(Wiki, None, Runs.in(folder))
    val graph = CategoryGraph.load(fx.kept.graphFile(Wiki, Day)).get
    Prepared.ratings(graph, Some(Names), Some(folder), fx.kept).map(_.rated) shouldBe Right(1)
    Prepared.ratings(graph, None, Some(folder), fx.kept).left.toOption shouldBe
      Some(NoRatings.NotForWiki)
  }

  "The statements" should "be fetched for the rules, the judge and the topics, and kept" in prepared {
    fx =>
      val service = Service()
      fx.preparation.statements(Wiki, Set(Country), service.source, Today)
      val file = fx.kept.statementsFile(Wiki, Today)
      val read = Statements.read(file).toOption.get
      (Property.Rules ++ Property.Judging + Country).foreach(property =>
        read.size(property) shouldBe 1
      )
      // Seven sets of the rules, eight of the judge and one of the topics, each counted and then
      // asked.
      service.asked should have size 32
      fx.told.last shouldBe Preparing.StatementsMade(file)
      fx.told.count { case _: Preparing.Fetching => true; case _ => false } shouldBe 32
  }

  it should "not be fetched again on the same day" in prepared { fx =>
    val file = fx.keepStatements(Today)
    val service = Service()
    fx.preparation.statements(Wiki, Set(Property.InstanceOf), service.source, Today)
    service.asked shouldBe empty
    fx.told.toVector shouldBe Vector(
      Preparing.StatementsKept(file, StatementOrigin.Service, Today)
    )
  }

  it should "be fetched again when today's file lacks a set, with what it has beside" in prepared {
    fx =>
      val other = Wanted(Property.parse("P276").get, Scope.PagesOf(Wiki))
      val file = fx.keepSets(Today, Wiki, Always :+ other)
      val service = Service()
      fx.preparation.statements(Wiki, Set(Country), service.source, Today)
      val country = Wanted(Country, Scope.PagesOf(Wiki))
      fx.told.head shouldBe Preparing.StatementsLack(file, Vector(country))
      Statements.read(file).toOption.get.fetched shouldBe Always :+ country :+ other
      service.asked should have size 34
  }

  it should "be kept when they have a set of every item and that of the pages is wanted" in prepared {
    fx =>
      val whole = Wanted(Property.PartOf, Scope.Whole)
      val file = fx.keepSets(Today, Wiki, Always)
      val service = Service()
      fx.preparation.statements(Wiki, Set(Property.PartOf), service.source, Today)
      service.asked shouldBe empty
      fx.told.last shouldBe Preparing.StatementsKept(file, StatementOrigin.Service, Today)
      // Fetched again for another property, P361 is asked once, of every item.
      fx.preparation.statements(Wiki, Set(Property.PartOf, Country), service.source, Today)
      service.asked.count(_.contains("wdt:P361 ")) shouldBe 2
      Statements.read(file).toOption.get.fetched.filter(_.property == Property.PartOf) shouldBe
        Vector(whole)
  }

  it should "be fetched again when today's file is another wiki's" in prepared { fx =>
    val other = "yy.wikipedia"
    val file = fx.keepSets(Today, other, StatementSource.forRules(other))
    fx.preparation.statements(Wiki, Set.empty, Service().source, Today)
    Statements.read(file).toOption.get.wiki shouldBe Wiki
  }

  it should "be fetched again when the kept file is of another day, or damaged" in prepared { fx =>
    fx.keepStatements(Day)
    Files.write(fx.kept.statementsFile(Wiki, Today), Array[Byte](1, 2))
    val service = Service()
    fx.preparation.statements(Wiki, Set.empty, service.source, Today)
    service.asked should have size 30
    fx.kept.statements(Wiki) shouldBe Vector(Today, Day)
  }

  "The statements of a dump" should "be kept by its day, and those of the service stay" in
    temporary { folder =>
      val fx = Fixture(folder)
      val dump = DumpStatements(ItemLinks.open(MadeLinks.in(folder)))
      def prepare(): Unit =
        fx.told.clear()
        fx.preparation.statements(Wiki, Set(Country), dump, Today)
      // The service's of the dump's own day, which nobody can fetch again
      val file = fx.keepSets(MadeLinks.Day, Wiki, StatementSource.forRules(Wiki))
      val service = Files.readAllBytes(file)
      prepare()
      Statements.read(file).toOption.get.origin shouldBe StatementOrigin.Dump(isWhole = true)
      val aside = fx.kept.folder.resolve("statements-xx.wikipedia-20261221.service.tsv.gz")
      Files.readAllBytes(aside) shouldBe service
      fx.told should contain(Preparing.StatementsAside(aside))
      fx.told.last shouldBe Preparing.StatementsMade(file)
      fx.kept.statements(Wiki) shouldBe Vector(MadeLinks.Day)
      // Its own are taken as kept
      prepare()
      fx.told.toVector shouldBe
        Vector(Preparing.StatementsKept(file, StatementOrigin.Dump(isWhole = true), MadeLinks.Day))
    }

  they should "leave the day a file at every step" in temporary { folder =>
    val kept = Kept(folder.resolve("kept"))
    val file = kept.statementsFile(Wiki, MadeLinks.Day)
    val seen = ArrayBuffer.empty[StatementOrigin]
    val preparation = Preparation(
      kept,
      {
        case Preparing.StatementsAside(_) => seen += Statements.read(file).toOption.get.origin
        case _                            => ()
      }
    )
    Fixture(folder).keepSets(MadeLinks.Day, Wiki, StatementSource.forRules(Wiki))
    val dump = DumpStatements(ItemLinks.open(MadeLinks.in(folder)))
    preparation.statements(Wiki, Set.empty, dump, Today)
    seen.toVector shouldBe Vector(StatementOrigin.Service)
  }

  they should "never take the place of others that were put aside before" in temporary { folder =>
    val fx = Fixture(folder)
    val dump = DumpStatements(ItemLinks.open(MadeLinks.in(folder)))
    def service(sets: Vector[Wanted]): Vector[Byte] =
      Files.readAllBytes(fx.keepSets(MadeLinks.Day, Wiki, sets)).toVector
    val rules = StatementSource.forRules(Wiki)
    val made = Vector(rules, rules.reverse, rules).map { sets =>
      val bytes = service(sets)
      fx.preparation.statements(Wiki, Set.empty, dump, Today)
      bytes
    }
    def aside(name: String): Vector[Byte] = Files
      .readAllBytes(fx.kept.folder.resolve(s"statements-xx.wikipedia-20261221.$name.tsv.gz"))
      .toVector
    aside("service") shouldBe made(0)
    aside("service-2") shouldBe made(1)
    // The third is the first again
    Files.exists(
      fx.kept.folder.resolve("statements-xx.wikipedia-20261221.service-3.tsv.gz")
    ) shouldBe false
  }

  they should "be made again when those of a cut dump are kept" in temporary { folder =>
    val fx = Fixture(folder)
    val cut = DumpStatements(ItemLinks.open(MadeLinks.in(folder, cut = true)))
    val whole = DumpStatements(ItemLinks.open(MadeLinks.in(folder)))
    val file = fx.kept.statementsFile(Wiki, MadeLinks.Day)
    def size: Int = Statements.read(file).toOption.get.size(Property.InstanceOf)
    fx.preparation.statements(Wiki, Set(Property.PartOf), cut, Today)
    val less = size
    fx.preparation.statements(Wiki, Set.empty, whole, Today)
    size should be > less
    val made = Statements.read(file).toOption.get
    made.origin shouldBe StatementOrigin.Dump(isWhole = true)
    // What it had beside is kept, and nothing of a cut dump put aside
    made.isFetched(Property.PartOf) shouldBe true
    fx.told.collect { case step: Preparing.StatementsAside => step } shouldBe empty
    // Those of the whole one stay when only the cut one is there
    fx.told.clear()
    fx.preparation.statements(Wiki, Set.empty, cut, Today)
    fx.told.toVector shouldBe
      Vector(Preparing.StatementsKept(file, StatementOrigin.Dump(isWhole = true), MadeLinks.Day))
  }

  they should "have what else a rule names" in temporary { folder =>
    val fx = Fixture(folder)
    val dump = DumpStatements(ItemLinks.open(MadeLinks.in(folder)))
    fx.preparation.statements(Wiki, Set(Property.PartOf), dump, Today)
    val made = Statements.read(fx.kept.statementsFile(Wiki, MadeLinks.Day)).toOption.get
    made.values(Property.PartOf, ItemId(1)).toVector shouldBe Vector(ItemId(2))
  }

  they should "give way to newer ones of the service, and say so" in temporary { folder =>
    val fx = Fixture(folder)
    MadeRun.write(folder, "20261201", MadeRun.whole)
    fx.preparation.graph(Wiki, None, Runs.in(folder))
    fx.keepStatements(Today)
    val dump = DumpStatements(ItemLinks.open(MadeLinks.in(folder)))
    fx.preparation.statements(Wiki, Set.empty, dump, Today)
    val file = fx.kept.statementsFile(Wiki, MadeLinks.Day)
    fx.told.takeRight(2).toVector shouldBe
      Vector(Preparing.StatementsMade(file), Preparing.StatementsNewer(file, Today))
    Prepared.open(Wiki, None, None, None, fx.kept).statements.origin shouldBe
      StatementOrigin.Service
    Prepared.open(Wiki, None, None, Some(file), fx.kept).statements.origin shouldBe
      StatementOrigin.Dump(isWhole = true)
  }

  "What is prepared" should "be the newest that is kept, or the run and the file asked for" in
    temporary { folder =>
      val fx = Fixture(folder)
      MadeRun.write(folder, "20261101", MadeRun.whole)
      MadeRun.write(folder, "20261201", MadeRun.whole)
      val older = LocalDate.of(2026, 11, 1)
      Vector(older, Day).foreach(day => fx.preparation.graph(Wiki, Some(day), Runs.in(folder)))
      val first = fx.keepStatements(older)
      fx.keepStatements(Today)
      val newest = Prepared.open(Wiki, None, None, None, fx.kept)
      newest.graph.date shouldBe Day
      newest.statements.date shouldBe Today
      newest.apart shouldBe None
      newest.checking shouldBe Unchecked
      val asked = Prepared.open(Wiki, Some(older), None, Some(first), fx.kept)
      asked.graph.date shouldBe older
      asked.statements.date shouldBe older
      // 1 November to 24 December
      Prepared.open(Wiki, Some(older), None, None, fx.kept).apart shouldBe Some(53)
      val own = Prepared.open(Wiki, None, Some(folder), None, fx.kept)
      own.graph.date shouldBe Day
      own.checking shouldBe Unchecked
    }

  it should "be a graph alone for a wiki without statements" in temporary { folder =>
    val fx = Fixture(folder)
    MadeRun.write(folder, "20261201", MadeRun.whole)
    the[PrepareError.NoGraph] thrownBy Prepared.graph(Wiki, None, fx.kept) should have message
      "no graph of xx.wikipedia is kept"
    fx.preparation.graph(Wiki, None, Runs.in(folder)): Unit
    Prepared.graph(Wiki, None, fx.kept).date shouldBe Day
    Prepared.graph(Wiki, Some(Day), fx.kept).wiki shouldBe Wiki
    val other = Some(LocalDate.of(2026, 11, 1))
    a[PrepareError.NoGraph] should be thrownBy Prepared.graph(Wiki, other, fx.kept)
  }

  it should "tell of missing statements before the graph is loaded" in temporary { folder =>
    val fx = Fixture(folder)
    MadeRun.write(folder, "20261201", MadeRun.whole)
    fx.preparation.graph(Wiki, None, Runs.in(folder)): Unit
    // What is loaded at once is loaded by other threads, whose errors do not come from here.
    def here(error: PrepareError) = error.getStackTrace.map(_.getClassName) should
      contain(classOf[PreparedSpec].getName)
    val none =
      the[PrepareError.NoStatements] thrownBy Prepared.open(Wiki, None, None, None, fx.kept)
    none should have message "no statements are kept for xx.wikipedia"
    here(none)
    val no = folder.resolve("no")
    val file = the[PrepareError.NoFile] thrownBy
      Prepared.open(Wiki, None, None, Some(no), fx.kept)
    file should have message s"no such file: $no"
    here(file)
  }

  it should "tell what is not kept" in temporary { folder =>
    val fx = Fixture(folder)
    def open(run: Option[LocalDate]) = Prepared.open(Wiki, run, None, None, fx.kept)
    // The graph is not there either, and the statements are told first.
    a[PrepareError.NoStatements] should be thrownBy open(None)
    a[PrepareError.NoFile] should be thrownBy
      Prepared.open(Wiki, None, None, Some(folder.resolve("no")), fx.kept)
    val file = fx.keepStatements(Today)
    the[PrepareError.NoGraph] thrownBy open(None) should have message
      "no graph of xx.wikipedia is kept"
    the[PrepareError.NoGraph] thrownBy open(Some(Day)) should have message
      "no graph of the run 20261201 of xx.wikipedia is kept"
    Files.write(fx.kept.graphFile(Wiki, Day), Array[Byte](1))
    the[PrepareError.NoGraph] thrownBy open(None) should have message
      "the kept graph of the run 20261201 of xx.wikipedia cannot be read"
    Files.write(file, Array[Byte](1))
    (the[PrepareError.NoStatements] thrownBy open(None)).getMessage should
      include("the kept statements of 20261224 cannot be read")
    the[PrepareError.Unreadable] thrownBy
      Prepared.open(Wiki, None, None, Some(file), fx.kept) should have message
      s"$file: the file is cut or corrupt"
    the[PrepareError.NoFile] thrownBy
      Prepared.open(Wiki, None, None, Some(folder.resolve("no")), fx.kept) should have message
      s"no such file: ${folder.resolve("no")}"
    val other = "yy.wikipedia"
    fx.keepSets(Today, other, StatementSource.forRules(other))
    the[PrepareError.OtherWiki] thrownBy
      Prepared.open(Wiki, None, None, Some(file), fx.kept) should have message
      s"$file holds the statements for yy.wikipedia, not for xx.wikipedia"
    the[PrepareError.NoStatements] thrownBy open(None) should have message
      "the kept statements of 20261224 are for yy.wikipedia, not for xx.wikipedia"
  }
