package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.io.ByteArrayOutputStream
import java.net.ConnectException
import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}
import java.nio.file.attribute.PosixFilePermissions
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.zip.GZIPOutputStream

import scala.collection.mutable.ArrayBuffer
import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.client4.testing.{BackendStub, ResponseStub}

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Rulebook
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.*
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{Filed, FiledGraph, Typed}
import ua.org.wikimedia.mediawiki4s.bots.topics.prepare.*
import ua.org.wikimedia.mediawiki4s.bots.topics.project.*
import ua.org.wikimedia.mediawiki4s.bots.topics.{MadeLinks, MadeRun}
import ua.org.wikimedia.mediawiki4s.{HttpError, UserAgent}
import ua.org.wikimedia.mediawiki4s.cli.ExitStatus
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.categories.{
  ArticleRatings,
  CategoryGraph,
  ItemId,
  MadeRatings
}
import ua.org.wikimedia.mediawiki4s.dumps.{DumpSite, DumpSource, Http}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.record.{Importance, Quality, Rating}
import ua.org.wikimedia.mediawiki4s.replicas.{Access, AssessedPage, Page, ReplicaError}
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, Namespace, PageTitle, Title, TitleText}

class MainSpec extends AnyFlatSpec with Matchers:

  import MadeRun.Wiki

  private val Day = LocalDate.of(2026, 12, 1)
  private val Today = LocalDate.of(2026, 12, 24)
  private val Contact = Map("MEDIAWIKI4S_USER_AGENT" -> "Example/1.0 (https://example.org)")

  /** Physics holds a category that a rule follows, one that a link stops, and one undecided. */
  private val graph: CategoryGraph =
    val builder = CategoryGraph.Builder(Wiki, Day)
    val categories = Vector(
      "Physics" -> "Science",
      "Physics_of_light" -> "Physics",
      "Optics" -> "Physics",
      "Isaac_Newton" -> "Physics",
      "Science" -> "",
      "Lone" -> ""
    )
    categories.zipWithIndex.foreach { case ((title, parent), at) =>
      val id = PageId(10L + at)
      builder.category(id, CategoryName(title))
      if parent.nonEmpty then builder.member(id, CategoryName(parent))
    }
    val articles = Vector(
      "Atom" -> "Physics",
      "Light_ray" -> "Physics_of_light",
      "Lens" -> "Optics",
      "Apple" -> "Isaac_Newton",
      "Rock" -> "Lone",
      "Chess" -> "Physics",
      "Quantum_chess" -> "Lone"
    )
    articles.zipWithIndex.foreach { case ((title, parent), at) =>
      val id = PageId(101L + at)
      builder.article(id, PageTitle(title))
      builder.member(id, CategoryName(parent))
    }
    builder.item(PageId(106), ItemId(6))
    builder.item(PageId(107), ItemId(7))
    builder.result()

  private val book = Map(
    "wiki.tsv" ->
      s"wiki\t$Wiki\nprefix\tCategory\nroot\tCategory:Science\nreferences\tyy.wikipedia\n",
    "marks.tsv" -> ("lock\tCategory:Gone\tmade up\n" +
      "link\tstop\tCategory:Physics\tCategory:Isaac Newton\ta person\n"),
    "topics/physics.tsv" -> ("topic\tCategory:Physics\noutside\tP641\tQ1\ta game\n" +
      "inside\tP641\tQ2\ta game of physics\n"),
    "rules/name-follow.rq" ->
      """# follow
        |# reason: the name holds the name
        |?child mediawiki:isInCategory ?parent .
        |?parent rdfs:label ?p .
        |?child rdfs:label ?c .
        |FILTER(CONTAINS(?c, ?p))
        |""".stripMargin
  )

  private val Sport = Property.parse("P641").get
  private val Fetched =
    StatementSource.forRules(Wiki) ++ StatementSource.forJudging(Wiki)

  private def statements(date: LocalDate): Statements = statements(date, Fetched)

  private def statements(date: LocalDate, fetched: Vector[Wanted]): Statements =
    val builder = Statements.builder(Wiki, date, fetched)
    builder.add(Sport, ItemId(6), ItemId(1))
    builder.add(Sport, ItemId(7), ItemId(2))
    builder.result()

  /** A network that no spec may use. */
  private val noNetwork: UserAgent => Network = _ => fail("the network was used")

  /** The source by `env`, but never a folder that this machine has mounted. */
  private def source(env: Map[String, String]): DumpSource =
    env.get(Dumps).fold(DumpSource.site(env))(_ => DumpSource.fromEnv(env))

  private val Dumps = "MEDIAWIKI4S_DUMPS"

  private final class Fixture(val folder: Path, env: Map[String, String]):
    val stdout: StringBuilder = StringBuilder()
    val told: ArrayBuffer[String] = ArrayBuffer.empty
    val kept: Kept = Kept(folder.resolve("cache").resolve("mediawiki4s").resolve("topics"))
    val rules: Path = folder.resolve("rules")

    /** Whether nobody reads the standard output any more. */
    var closed: Boolean = false // scalafix:ok DisableSyntax.var

    /** What somebody else does once, after the entry was tried and before anything is written. */
    var meanwhile: Option[() => Unit] = None // scalafix:ok DisableSyntax.var

    private def day(): LocalDate =
      val run = meanwhile
      meanwhile = None
      run.foreach(_())
      Today

    def write(files: Map[String, String]): Unit = files.foreach { (name, text) =>
      val file = rules.resolve(Wiki).resolve(name)
      Files.createDirectories(file.getParent)
      Files.writeString(file, text)
    }

    /** Keeps the graph and the statements of the day `date`. */
    def keep(date: LocalDate): Unit =
      kept.keep(graph, Checking.Checked): Unit
      StatementsCopy.keep(statements(date), kept.statementsFile(Wiki, date))

    def run(network: UserAgent => Network, args: String*): ExitStatus =
      runOver((userAgent, _) => network(userAgent), args*)

    def runOver(network: (UserAgent, DumpSource) => Network, args: String*): ExitStatus =
      runReading(Map.empty)((userAgent, source, _) => network(userAgent, source), args*)

    /** Runs with `more` in the environment, on no machine of Toolforge. */
    def runReading(more: Map[String, String])(
        network: (UserAgent, DumpSource, Option[Access]) => Network,
        args: String*
    ): ExitStatus =
      stdout.clear()
      told.clear()
      Main.run(
        args.toVector,
        Main.Wiring(
          env ++ more ++ Map("XDG_CACHE_HOME" -> folder.resolve("cache").toString),
          "topics",
          rules,
          () => day(),
          source,
          Access.found(_, folder, folder.resolve("nothing")),
          network,
          text => if closed then throw OutputLost() else stdout ++= text,
          line => told += line
        )
      )

    def offline(command: String, args: String*): ExitStatus =
      run(noNetwork, (command +: "--wiki" +: Wiki +: args.toVector)*)

    def path(name: String): String = folder.resolve(name).toString

  private def fixture(test: Fixture => Unit): Unit = temporary { folder =>
    val fx = Fixture(folder, Contact)
    fx.write(book)
    fx.keep(Today)
    test(fx)
  }

  private def fresh(test: Fixture => Unit): Unit = temporary { folder =>
    val fx = Fixture(folder, Contact)
    fx.write(book)
    test(fx)
  }

  // prepare

  /** The made-up site, and a service that gives one row for each set and breaks its first one off.
    */
  private final class Online(days: String*):
    val site: DumpSite = DumpSite(days.map(_ -> MadeRun.whole).toMap)
    val asked: ArrayBuffer[String] = ArrayBuffer.empty
    val closed: ArrayBuffer[Unit] = ArrayBuffer.empty
    private val service = BackendStub.synchronous.whenAnyRequest.thenRespondF { request =>
      asked += request.uri.params.get("query").get
      val entity = "<http://www.wikidata.org/entity/Q"
      val text =
        if asked.last.contains("COUNT") then "?n\n1\n"
        else if asked.size == 2 then "?i\t?v\n"
        else s"?i\t?v\n${entity}1>\t${entity}2>\n"
      ResponseStub.adjust(text.getBytes(UTF_8))
    }
    def network(userAgent: UserAgent): Network = over(userAgent, Runs.site(site.dumps))
    def mounted(userAgent: UserAgent, source: DumpSource): Network =
      val refused = BackendStub.synchronous.whenAnyRequest.thenRespondF(_ => fail("it was asked"))
      over(userAgent, Runs.of(Http(refused, userAgent, _ => ()), source))

    /** What the project of another wiki has, by its name. */
    val theirs: Map[String, Vector[TheirArticle]] = Map(
      "Physics" -> Vector(
        TheirArticle(PageTitle("Atom"), None, Some("B"), Some("Top")),
        TheirArticle(PageTitle("Quantum chess"), Some(ItemId(7)), Some("FA"), Some("Low")),
        TheirArticle(PageTitle("Prism"), Some(ItemId(99)), None, None)
      )
    )

    /** The replicas have `answer` of a project, when they can be reached. */
    def reading(answer: ProjectName => Vector[AssessedPage])(
        userAgent: UserAgent,
        access: Option[Access]
    ): Network =
      over(userAgent, Runs.site(site.dumps), access.map(_ => ReplicaProjects(answer)).toVector)

    private def over(userAgent: UserAgent, of: Runs, first: Vector[ProjectSource] = Vector.empty) =
      new Network:
        val projects = first :+ new ProjectSource:
          val line = "the wiki's API"
          def articles(name: ProjectName) =
            theirs.getOrElse(name.project, throw HttpError(503, None, "a detail"))
        val runs = of
        val statements = StatementSource(
          Http(service, userAgent, _ => ()),
          uri"https://example.org/sparql",
          _ => ()
        )
        def close() = closed += ()

  "prepare" should "make the graph and the statements, telling a set's second attempt" in fresh {
    fx =>
      val online = Online("20261101", "20261201")
      fx.run(online.network, "prepare", "--wiki", Wiki) shouldBe ExitStatus.Ok
      fx.stdout.toString shouldBe empty
      fx.kept.graphs(Wiki) shouldBe Vector(Day)
      fx.kept.statements(Wiki) shouldBe Vector(Today)
      online.asked.count(_.contains("wdt:P641 ")) shouldBe 2
      fx.told should contain("P279, every item: fetching again (attempt 2)")
      fx.told.last should startWith("statements kept in ")
      online.closed should have size 1
      // The second time nothing is fetched or made.
      val asked = online.asked.size
      fx.run(online.network, "prepare", "--wiki", Wiki) shouldBe ExitStatus.Ok
      online.asked should have size asked
      fx.told(1) should startWith("graph of the run 20261201 kept already: ")
      fx.told.last should startWith("statements of today kept already: ")
      // A property that a topic's file names from now on.
      fx.write(Map("topics/science.tsv" -> "topic\tCategory:Science\ninside\tP17\tQ1\ta country\n"))
      fx.run(online.network, "prepare", "--wiki", Wiki) shouldBe ExitStatus.Ok
      fx.told should contain(
        "the kept statements lack P17, the wiki's pages: fetching all of them again"
      )
      online.asked.count(_.contains("wdt:P17 ")) shouldBe 2
  }

  it should "remove what rules selected from statements that are gone, and say so" in fixture {
    fx =>
      def selections = files(fx.kept.folder).keySet.count(_.contains("selection-"))
      fx.offline("status") shouldBe ExitStatus.Ok
      selections shouldBe 1
      Files.delete(fx.kept.statementsFile(Wiki, Today))
      MadeRun.write(fx.folder, "20261201", MadeRun.whole)
      fx.offline("prepare", "--folder", fx.folder.toString) shouldBe ExitStatus.Ok
      fx.told.last shouldBe "removed 1 kept selection of rules, 0.0 MB: the graph or the statements " +
        "they are of are not kept any more"
      selections shouldBe 0
  }

  private def besides(project: String): Map[String, String] =
    val physics = book("topics/physics.tsv")
    Map("topics/physics.tsv" -> s"${physics}project\tyy.wikipedia\t$project\n")

  it should "keep the projects of other wikis that the topics name" in fresh { fx =>
    fx.write(besides("Physics"))
    val online = Online("20261201")
    fx.run(online.network, "prepare", "--wiki", Wiki) shouldBe ExitStatus.Ok
    val file = fx.kept.projectFile(ProjectName("yy.wikipedia", "Physics"), Today)
    fx.told should contain(
      "project Physics of yy.wikipedia, read from the wiki's API: 3 articles, " +
        s"1 of them without an item, kept in ${file.toString}"
    )
    fx.kept.statements(Wiki) shouldBe Vector(Today)
  }

  it should "go on without a project that cannot be read, and tell why" in fresh { fx =>
    fx.write(besides("Chess"))
    fx.run(Online("20261201").network, "prepare", "--wiki", Wiki) shouldBe ExitStatus.Ok
    fx.told should contain("project Chess of yy.wikipedia is not read: HttpError(503)")
    fx.kept.statements(Wiki) shouldBe Vector(Today)
  }

  private val Tunnel = Map(
    "MEDIAWIKI4S_REPLICA_TUNNEL" -> "yywiki=3307",
    "TOOL_REPLICA_USER" -> "s-example",
    "TOOL_REPLICA_PASSWORD" -> "p-example"
  )
  private val InReplicas = Vector(
    AssessedPage(
      Page(
        PageId(101),
        Title(Namespace.Main, TitleText("Atom")),
        redirect = false,
        120,
        RevisionId(7001)
      ),
      Some("B"),
      Some("Top"),
      Some("Q101")
    )
  )

  /** What is told of the project Physics, when the replicas have `answer` of it. */
  private def toldOfPhysics(fx: Fixture, env: Map[String, String], options: String*)(
      answer: => Vector[AssessedPage]
  ): Vector[String] =
    fx.write(besides("Physics"))
    val online = Online("20261201")
    fx.runReading(env)(
      (userAgent, _, access) => online.reading(_ => answer)(userAgent, access),
      Vector("prepare", "--wiki", Wiki) ++ options*
    ) shouldBe ExitStatus.Ok
    for word <- Vector("s-example", "p-example") do
      withClue("the account is told")(fx.told.exists(_.contains(word)) shouldBe false)
    fx.told.toVector.filter(_.startsWith("project Physics"))

  it should "read the projects of other wikis from the replicas through a tunnel" in fresh { fx =>
    val told = toldOfPhysics(fx, Tunnel)(InReplicas)
    told.last should startWith(
      "project Physics of yy.wikipedia, read from the replicas: 1 article,"
    )
  }

  it should "ask the API without a tunnel, and with --no-replicas" in fresh { fx =>
    toldOfPhysics(fx, Map.empty)(fail("the replicas were asked")).last should
      startWith("project Physics of yy.wikipedia, read from the wiki's API: 3 articles")
    Files.delete(fx.kept.projectFile(ProjectName("yy.wikipedia", "Physics"), Today))
    val unread = Map("MEDIAWIKI4S_REPLICA_TUNNEL" -> "example")
    toldOfPhysics(fx, unread, "--no-replicas")(fail("the replicas were asked")).last should
      startWith("project Physics of yy.wikipedia, read from the wiki's API: 3 articles")
  }

  it should "tell why the replicas do not answer, and ask the API" in fresh { fx =>
    val told = toldOfPhysics(fx, Tunnel) {
      throw ReplicaError.NoPort("enwiki", "-L 3310:example.org:3306")
    }
    told.init shouldBe Vector(
      "project Physics of yy.wikipedia: reading it from the replicas",
      "project Physics of yy.wikipedia is not read from the replicas: no port for enwiki in the " +
        "tunnel: open one with ssh -L 3310:example.org:3306",
      "project Physics of yy.wikipedia: reading it from the wiki's API"
    )
    told.last should startWith("project Physics of yy.wikipedia, read from the wiki's API: 3 ")
  }

  it should "refuse a tunnel that does not read or has no account" in fresh { fx =>
    val unread = Tunnel + ("MEDIAWIKI4S_REPLICA_TUNNEL" -> "p-example")
    for (env, start) <- Vector(
        unread -> "MEDIAWIKI4S_REPLICA_TUNNEL does not read",
        Tunnel.filter((name, _) => name.startsWith("MEDIAWIKI4S")) -> "no account found"
      )
    do
      fx.runReading(env)(
        (_, _, _) => fail("the network was used"),
        "prepare",
        "--wiki",
        Wiki
      ) shouldBe
        ExitStatus.Usage
      fx.told.head should startWith(start)
      fx.told.head should endWith("run with --no-replicas to ask the wikis' API instead")
      fx.told.head should not include "p-example"
  }

  it should "ask for no project with a folder" in fresh { fx =>
    fx.write(besides("Physics"))
    MadeRun.write(fx.folder, "20261201", MadeRun.whole)
    fx.offline("prepare", "--folder", fx.folder.toString) shouldBe ExitStatus.Ok
    fx.told.last shouldBe "projects of other wikis left as they are too"
  }

  it should "ask for nothing with a folder, and leave the statements as they are" in fresh { fx =>
    MadeRun.write(fx.folder, "20261201", MadeRun.whole)
    fx.offline("prepare", "--folder", fx.folder.toString) shouldBe ExitStatus.Ok
    fx.kept.graphs(Wiki) shouldBe Vector(Day)
    fx.kept.statements(Wiki) shouldBe empty
    fx.told should contain(
      Unchecked
    )
    fx.told.last shouldBe "statements left as they are, since --folder asks nothing of the " +
      "network: none are kept, so run: topics prepare --wiki xx.wikipedia"
    fx.keep(LocalDate.of(2026, 1, 1))
    fx.offline("prepare", "--folder", fx.folder.toString) shouldBe ExitStatus.Ok
    fx.told should contain(
      "statements left as they are, since --folder asks nothing of the network: those of 20260101"
    )
    fx.told.last should include("the statements are 334 days from the run")
  }

  it should "make a graph alone, without a rulebook or statements" in temporary { folder =>
    val fx = Fixture(folder, Contact)
    val online = Online("20261101", "20261201")
    val command = Vector("prepare", "--graph-only", "--wiki", Wiki)
    fx.run(online.network, command*) shouldBe ExitStatus.Ok
    fx.kept.graphs(Wiki) shouldBe Vector(Day)
    fx.told.last should startWith("graph of ")
    fx.run(online.network, (command ++ Vector("--run", "20261101"))*) shouldBe ExitStatus.Ok
    fx.kept.graphs(Wiki) shouldBe Vector(Day, LocalDate.of(2026, 11, 1))
    online.asked shouldBe empty
    fx.kept.statements(Wiki) shouldBe empty
    // Without the option the rulebook is needed.
    fx.run(online.network, "prepare", "--wiki", Wiki) shouldBe ExitStatus.Usage
    fx.told.last should startWith("no rulebook in ")
  }

  it should "make a graph alone of a folder, and need a contact for the network" in temporary {
    folder =>
      val fx = Fixture(folder, Map("MEDIAWIKI4S_USER_AGENT" -> "Example/1.0"))
      fx.offline("prepare", "--graph-only") shouldBe ExitStatus.Usage
      fx.told.toVector shouldBe Vector("set MEDIAWIKI4S_USER_AGENT with an operator contact")
      fx.offline("prepare", "--graph-only", "--folder", folder.toString) shouldBe
        ExitStatus.Usage
      fx.told.last should endWith(s"run: topics prepare --wiki $Wiki --graph-only")
      MadeRun.write(folder, "20261201", MadeRun.whole)
      fx.offline("prepare", "--graph-only", "--folder", folder.toString) shouldBe ExitStatus.Ok
      fx.kept.graphs(Wiki) shouldBe Vector(Day)
      fx.told.last should startWith("graph of ")
  }

  it should "not look for the replicas for a graph alone" in temporary { folder =>
    val fx = Fixture(folder, Contact)
    val online = Online("20261201")
    val unread = Map("MEDIAWIKI4S_REPLICA_TUNNEL" -> "example")
    val command = Vector("prepare", "--wiki", Wiki, "--graph-only")
    fx.runReading(unread)(
      (userAgent, _, access) =>
        access shouldBe None
        online.network(userAgent)
      ,
      command*
    ) shouldBe ExitStatus.Ok
    fx.kept.graphs(Wiki) shouldBe Vector(Day)
  }

  /** A network whose dumps can be asked, but not Wikidata's service. */
  private def withoutService(online: Online): UserAgent => Network = userAgent =>
    val asked = online.network(userAgent)
    new Network:
      export asked.{close, projects, runs}
      def statements = fail("the service was asked")

  it should "take the statements from a folder of links, and ask the service nothing" in fresh {
    fx =>
      val links = MadeLinks.in(fx.folder).toString
      val online = withoutService(Online("20261201"))
      fx.run(online, "prepare", "--wiki", Wiki, "--wikidata", links) shouldBe ExitStatus.Ok
      fx.kept.statements(Wiki) shouldBe Vector(MadeLinks.Day)
      fx.told.last should startWith("statements kept in ")
      fx.run(online, "prepare", "--wiki", Wiki, "--wikidata", links) shouldBe ExitStatus.Ok
      fx.told.last should startWith("statements of the dump of 20261221 kept already: ")
      fx.offline("status") shouldBe ExitStatus.Ok
      fx.stdout.toString should include("statements  20261221, from a dump of Wikidata\n")
  }

  it should "take them with --folder too, and warn of a cut dump and of far days" in fresh { fx =>
    MadeRun.write(fx.folder, "20261001", MadeRun.whole)
    val links = MadeLinks.in(fx.folder, cut = true).toString
    fx.offline("prepare", "--folder", fx.folder.toString, "--wikidata", links) shouldBe
      ExitStatus.Ok
    fx.kept.statements(Wiki) shouldBe Vector(MadeLinks.Day)
    fx.told should contain(
      "warning: the links are of a dump that was cut short: statements after the cut are missing"
    )
    fx.told.last should include("the statements are 81 days from the run")
    fx.offline("status") shouldBe ExitStatus.Ok
    fx.stdout.toString should include(
      "statements  20261221, from a dump of Wikidata that was cut short\n"
    )
  }

  it should "say when the commands take newer statements than the dump's" in fresh { fx =>
    fx.keep(Today)
    val links = MadeLinks.in(fx.folder).toString
    fx.run(
      withoutService(Online("20261201")),
      "prepare",
      "--wiki",
      Wiki,
      "--wikidata",
      links
    ) shouldBe ExitStatus.Ok
    val file = fx.kept.statementsFile(Wiki, MadeLinks.Day).toString
    fx.told.last shouldBe "the other commands take the newer statements of 20261224; to have " +
      s"them take these, give each: --statements $file"
    fx.offline("status") shouldBe ExitStatus.Ok
    fx.stdout.toString should include("statements  20261224, from Wikidata's query service\n")
    fx.offline("status", "--statements", file) shouldBe ExitStatus.Ok
    fx.stdout.toString should include("statements  20261221, from a dump of Wikidata\n")
  }

  it should "take P361 when a rule names it" in fresh { fx =>
    val rule = """# follow
                 |# reason: a part of what its parent is about
                 |?child mediawiki:isInCategory ?parent .
                 |?parent schema:about ?whole .
                 |?child schema:about/wdt:P361 ?whole .
                 |""".stripMargin
    fx.write(Map("rules/part-follow.rq" -> rule))
    val links = MadeLinks.in(fx.folder).toString
    val online = withoutService(Online("20261201"))
    fx.run(online, "prepare", "--wiki", Wiki, "--wikidata", links) shouldBe ExitStatus.Ok
    val made = Statements.read(fx.kept.statementsFile(Wiki, MadeLinks.Day)).toOption.get
    made.size(Property.PartOf) shouldBe 2
    fx.offline("status") shouldBe ExitStatus.Ok
    fx.stdout.toString should not include "P361"
  }

  it should "fetch P361 once, for the judges, a rule and a topic's file" in fresh { fx =>
    val rule = """# follow
                 |# reason: a part of what its parent is about
                 |?child mediawiki:isInCategory ?parent .
                 |?parent schema:about ?whole .
                 |?child schema:about/wdt:P361 ?whole .
                 |""".stripMargin
    val topic = "topic\tCategory:Science\ninside\tP361\tQ2\ta part of it\n"
    fx.write(Map("rules/part-follow.rq" -> rule, "topics/science.tsv" -> topic))
    val online = Online("20261201")
    fx.run(online.network, "prepare", "--wiki", Wiki) shouldBe ExitStatus.Ok
    // Counted and then asked, of every item.
    val asked = online.asked.filter(_.contains("wdt:P361 ")).toVector
    asked should have size 2
    asked.filter(_.contains("isPartOf")) shouldBe empty
    val made = Statements.read(fx.kept.statementsFile(Wiki, Today)).toOption.get
    made.size(Property.PartOf) shouldBe 1
    fx.offline("status") shouldBe ExitStatus.Ok
    fx.stdout.toString should include("part-follow")
    fx.stdout.toString should not include "P361"
  }

  it should "refuse a folder of links that is not there" in fresh { fx =>
    fx.offline("prepare", "--wikidata", fx.path("none")) shouldBe ExitStatus.Usage
    fx.told.last should include("no such folder")
  }

  it should "make a graph again that was not checked, when it uses the network" in fixture { fx =>
    fx.kept.keep(graph, Checking.Unchecked)
    val online = Online("20261201")
    fx.run(online.network, "prepare", "--wiki", Wiki) shouldBe ExitStatus.Ok
    fx.told should contain("reading the run 20261201")
    fx.offline("status") shouldBe ExitStatus.Ok
    fx.told shouldBe empty
  }

  it should "tell which dumps it reads" in fresh { fx =>
    fx.run(Online("20261201").network, "prepare", "--wiki", Wiki) shouldBe ExitStatus.Ok
    fx.told.head shouldBe "looking for the run; source: the dumps' site; a table that is not " +
      "kept yet is downloaded"
  }

  private def onMount(test: (Fixture, Path) => Unit): Unit = temporary { folder =>
    val dumps = Files.createDirectory(folder.resolve("dumps"))
    val fx = Fixture(folder, Contact + (Dumps -> dumps.toString))
    fx.write(book)
    test(fx, dumps)
  }

  it should "read the mounted dumps once, telling with status alone that nobody checked them" in onMount {
    (fx, dumps) =>
      MadeRun.write(dumps, "20261201", MadeRun.whole)
      MadeRun.describe(dumps, "20261201")
      def prepare() = fx.runOver(Online().mounted, "prepare", "--wiki", Wiki)
      prepare() shouldBe ExitStatus.Ok
      fx.told.take(3).toVector shouldBe Vector(
        s"looking for the run; source: the dumps in $dumps",
        "reading the run 20261201",
        Unchecked
      )
      prepare() shouldBe ExitStatus.Ok
      fx.told(1) should startWith("graph of the run 20261201 kept already: ")
      fx.told(2) shouldBe Unchecked
      fx.offline("status") shouldBe ExitStatus.Ok
      fx.told should contain(Unchecked)
      val out = fx.path("f.tsv")
      fx.offline("list", "--topic", "Наука", "--out", out) shouldBe ExitStatus.Ok
      fx.told should not contain Unchecked
      Files.readString(Path.of(s"$out.about.txt")) should not include Unchecked
      fx.offline("explain", "--topic", "Наука", "--article", "Атом") shouldBe ExitStatus.Ok
      fx.told should not contain Unchecked
  }

  it should "refuse a variable that names no folder before anything else" in temporary { folder =>
    val gone = folder.resolve("gone")
    // Neither a rulebook nor a contact is there.
    val fx = Fixture(
      folder,
      Map(Dumps -> gone.toString, "MEDIAWIKI4S_USER_AGENT" -> "Example/1.0")
    )
    fx.offline("prepare") shouldBe ExitStatus.Usage
    fx.told.toVector shouldBe Vector(s"MEDIAWIKI4S_DUMPS names no folder: $gone")
    Files.exists(folder.resolve("cache")) shouldBe false
    // It is not looked at when --folder says what to read.
    fx.write(book)
    MadeRun.write(folder, "20261201", MadeRun.whole)
    fx.offline("prepare", "--folder", folder.toString) shouldBe ExitStatus.Ok
  }

  it should "name a mounted folder that has gone, or may not be read" in onMount { (fx, dumps) =>
    def permit(permissions: String): Unit =
      Files.setPosixFilePermissions(dumps, PosixFilePermissions.fromString(permissions)): Unit
    permit("---------")
    try
      assume(!Files.isReadable(dumps), "this account reads anything")
      fx.runOver(Online().mounted, "prepare", "--wiki", Wiki) shouldBe ExitStatus.Failed
      fx.told.last shouldBe
        s"a file could not be read or written: $dumps/xxwiki (AccessDeniedException)"
    finally permit("rwx------")
    val going: (UserAgent, DumpSource) => Network = (userAgent, source) =>
      Files.delete(dumps)
      Online().mounted(userAgent, source)
    fx.runOver(going, "prepare", "--wiki", Wiki) shouldBe ExitStatus.Failed
    fx.told.last should include(dumps.toString)
  }

  it should "go on with the kept graph of a run that the site no longer has" in fresh { fx =>
    fx.kept.keep(graph, Checking.Unchecked)
    val online = Online("20270101")
    fx.run(online.network, "prepare", "--wiki", Wiki, "--run", "20261201") shouldBe ExitStatus.Ok
    fx.told should contain(Unchecked)
    fx.kept.statements(Wiki) shouldBe Vector(Today)
  }

  it should "end with 2 when the wiki has no complete run" in fresh { fx =>
    fx.run(Online().network, "prepare", "--wiki", Wiki) shouldBe ExitStatus.Usage
    fx.told.last shouldBe s"$Wiki has no complete run"
  }

  it should "name the project's page to the network when no contact is set" in temporary { folder =>
    val fx = Fixture(folder, Map.empty)
    fx.write(book)
    val named = ArrayBuffer.empty[UserAgent]
    val online = Online("20261201")
    fx.run(
      agent =>
        named += agent
        online.network(agent)
      ,
      "prepare",
      "--wiki",
      Wiki
    ) shouldBe ExitStatus.Ok
    named.map(_.value).toVector shouldBe
      Vector("mediawiki4s-topics/0.1 (https://github.com/UkrainianWiki/mediawiki4s)")
  }

  it should "refuse a name without a contact for the network, and need none for a folder" in temporary {
    folder =>
      val fx = Fixture(folder, Map("MEDIAWIKI4S_USER_AGENT" -> "Example/1.0"))
      fx.write(book)
      fx.offline("prepare") shouldBe ExitStatus.Usage
      fx.told.toVector shouldBe Vector("set MEDIAWIKI4S_USER_AGENT with an operator contact")
      MadeRun.write(folder, "20261201", MadeRun.whole)
      fx.offline("prepare", "--folder", folder.toString) shouldBe ExitStatus.Ok
  }

  it should "stop at a missing run, naming the nearest ones" in fresh { fx =>
    val online = Online("20261101", "20261201")
    fx.run(online.network, "prepare", "--wiki", Wiki, "--run", "20261115") shouldBe
      ExitStatus.Usage
    fx.told.drop(1).toVector shouldBe Vector(
      "the run 20261115 of xx.wikipedia cannot be used: it is not there; complete runs nearest " +
        "to it: 20261101 before, 20261201 after"
    )
    online.asked shouldBe empty
    fx.offline("prepare", "--folder", fx.path("none")) shouldBe ExitStatus.Usage
    fx.told.toVector shouldBe Vector(s"no such folder: ${fx.path("none")}")
    fx.offline("status", "--folder", fx.path("none")) shouldBe ExitStatus.Usage
    fx.told.last shouldBe s"no such folder: ${fx.path("none")}"
  }

  it should "say which files a folder lacks, as status does" in fixture { fx =>
    val folder = Files.createDirectory(fx.folder.resolve("dumps"))
    val files = Vector("page", "categorylinks", "page_props", "linktarget")
      .map(table => s"xxwiki/{yyyymmdd}/xxwiki-{yyyymmdd}-$table.sql.gz")
      .mkString(", ")
    val needs =
      s"$files (the last one not for an older run, which --run names); without such a folder, run: " +
        s"topics prepare --wiki $Wiki"
    val none = s"no run of $Wiki in $folder has the files a graph is made of: $needs"
    Vector("prepare", "status").foreach { command =>
      fx.offline(command, "--folder", folder.toString) shouldBe ExitStatus.Usage
      fx.told.last shouldBe none
      fx.offline(command, "--folder", folder.toString, "--run", "20261201") shouldBe
        ExitStatus.Usage
      fx.told.last shouldBe s"the run 20261201 of $Wiki cannot be used: it is not there; " +
        "complete runs nearest to it: none before, none after; a graph is made of the files " +
        s"$needs --run 20261201"
    }
    MadeRun.write(folder, "20261201", MadeRun.started)
    fx.offline("prepare", "--folder", folder.toString) shouldBe ExitStatus.Usage
    fx.told.last shouldBe none
  }

  it should "end with 3 when Wikidata's service cannot be reached" in fresh { fx =>
    val site = DumpSite(Map("20261201" -> MadeRun.whole))
    val refused = BackendStub.synchronous.whenAnyRequest.thenRespondF { request =>
      throw SttpClientException.ConnectException(request, ConnectException("a detail"))
    }
    val network: UserAgent => Network = userAgent =>
      new Network:
        def projects = fail("a project was asked")
        val runs = Runs.site(site.dumps)
        val statements = StatementSource(
          Http(refused, userAgent, _ => ()),
          uri"https://example.org/sparql",
          _ => ()
        )
        def close() = ()
    fx.run(network, "prepare", "--wiki", Wiki) shouldBe ExitStatus.Transport
    fx.told.last shouldBe "P279: the connection failed (ConnectException)"
  }

  it should "name the file that cannot be written" in fresh { fx =>
    Files.writeString(fx.folder.resolve("cache"), "a file where a folder should be")
    fx.offline("prepare", "--folder", fx.folder.toString) shouldBe ExitStatus.Failed
    fx.told should have size 1
    fx.told.head should startWith("a file could not be read or written: ")
    fx.told.head should include(fx.path("cache"))
  }

  it should "end as a transport failure without a stack trace when there is no network" in fresh {
    fx =>
      val failing: UserAgent => Network = _ => throw RuntimeException("a detail")
      fx.run(failing, "prepare", "--wiki", Wiki) shouldBe ExitStatus.Transport
      fx.told.toVector shouldBe Vector("stopped: RuntimeException")
  }

  /** What is kept, asked as a judge of the rulebook's subjects: the judge, if there is one, and the
    * notes on the sets that it lacks.
    */
  private def judge(fx: Fixture): (Option[Typed], Vector[String]) =
    val prepared = Prepared.open(Wiki, None, None, None, fx.kept)
    val read = Rulebook.read(fx.rules.resolve(Wiki)).fold(e => fail(e.toString), identity)
    val (typed, notes) =
      Typed.of(Facts(prepared.graph, prepared.statements), prepared.decider(read).book)
    (typed, notes.map(_.text).filter(_.startsWith("wikidata: ")))

  private val Subjects = Map("subjects.tsv" -> "general\tCategory:Physics\n")

  "Statements kept without the sets for judging" should
    "do for the lists, and be told by the judge until prepare has fetched them" in fixture { fx =>
      fx.write(Subjects)
      val out = fx.path("f.tsv")
      def answers(): Vector[String] =
        Vector(
          Vector("status"),
          Vector("list", "--topic", "Physics", "--out", out),
          Vector("explain", "--topic", "Physics", "--article", "Chess")
        ).flatMap { args =>
          fx.offline(args.head, args.tail*) shouldBe ExitStatus.Ok
          // How many selections are kept is not of the answer.
          fx.stdout.toString.linesIterator.filterNot(_.startsWith("cache ")) ++ fx.told
        } :+ Files.readString(Path.of(out))
      // What the lists are with the judge's sets beside.
      val whole = answers()
      val file = fx.kept.statementsFile(Wiki, Today)
      val before = StatementSource.forRules(Wiki) ++ StatementSource.forTopics(Wiki, Set(Sport))
      StatementsCopy.keep(statements(Today, before), file)
      answers() shouldBe whole
      // P641, which a topic's file names, is there.
      val (none, lacking) = judge(fx)
      none shouldBe None
      lacking shouldBe Vector(
        "P101 statements of the wiki's pages",
        "P106 statements of the wiki's pages",
        "P136 statements of the wiki's pages",
        "P361 statements of every item",
        "P921 statements of the wiki's pages",
        "P1269 statements of every item",
        "P2579 statements of every item"
      ).map(set => s"wikidata: no $set: prepare fetches them")
      fx.run(Online("20261201").network, "prepare", "--wiki", Wiki) shouldBe ExitStatus.Ok
      fx.told should contain(
        "the kept statements lack P361, every item; P1269, every item; P2579, every item; " +
          "P106, the wiki's pages; P101, the wiki's pages; P136, the wiki's pages; " +
          "P921, the wiki's pages: fetching all of them again"
      )
      val (some, nothing) = judge(fx)
      some should not be None
      nothing shouldBe empty
    }

  "Statements of a cut dump" should "serve the judge with the warning that the dump is cut" in fixture {
    fx =>
      fx.write(Subjects)
      Files.delete(fx.kept.statementsFile(Wiki, Today))
      val links = MadeLinks.in(fx.folder, cut = true).toString
      val online = withoutService(Online("20261201"))
      fx.run(online, "prepare", "--wiki", Wiki, "--wikidata", links) shouldBe ExitStatus.Ok
      fx.told should contain(
        "warning: the links are of a dump that was cut short: statements after the cut are missing"
      )
      val (some, lacking) = judge(fx)
      some should not be None
      lacking shouldBe empty
      // One of the dump's two stands after the cut, which no set can tell.
      val made = Prepared.open(Wiki, None, None, None, fx.kept).statements
      made.size(Property.PartOf) shouldBe 1
      made.origin shouldBe StatementOrigin.Dump(isWhole = false)
      val cut = "statements  20261221, from a dump of Wikidata that was cut short\n"
      fx.offline("status") shouldBe ExitStatus.Ok
      fx.stdout.toString should include(cut)
      val out = fx.path("f.tsv")
      fx.offline("list", "--topic", "Physics", "--out", out) shouldBe ExitStatus.Ok
      Files.readString(Path.of(s"$out.about.txt")) should include(cut)
  }

  // The rulebook

  "Every command" should "print every error of the rulebook and do nothing else" in fixture { fx =>
    fx.write(Map("marks.tsv" -> "lock\nshade\tx\n"))
    commands(fx).foreach { args =>
      fx.offline(args.head, args.tail*) shouldBe ExitStatus.Usage
      fx.told.toVector shouldBe Vector(
        "marks.tsv:1: a line is: lock, category, reason",
        "marks.tsv:2: unknown word shade"
      )
      fx.stdout.toString shouldBe empty
    }
    Files.exists(fx.folder.resolve("f.tsv")) shouldBe false
  }

  it should "say that there is no rulebook, or that it is another wiki's" in fixture { fx =>
    commands(fx).foreach { args =>
      val none = fx.path("none")
      fx.offline(args.head, (args.tail ++ Vector("--rules", none))*) shouldBe ExitStatus.Usage
      fx.told.toVector shouldBe Vector(s"no rulebook in $none: name its folder with --rules")
    }
    val rules = fx.rules.resolve(Wiki).toString
    fx.run(noNetwork, "status", "--wiki", "yy.wikipedia", "--rules", rules) shouldBe
      ExitStatus.Usage
    fx.told.toVector shouldBe Vector(s"the rulebook in $rules is of $Wiki, not of yy.wikipedia")
  }

  it should "warn of statements over 45 days from the run" in fresh { fx =>
    fx.write(Subjects)
    fx.keep(LocalDate.of(2026, 10, 1))
    commands(fx).tail.foreach { args =>
      fx.offline(args.head, args.tail*) shouldBe ExitStatus.Ok
      fx.told should contain(Warning)
    }
    Files.readString(fx.folder.resolve("f.tsv.about.txt")) should include(Warning)
  }

  private val Warning = "warning: the statements are 61 days from the run (20261001, 20261201): " +
    "a rule may follow or stop a link by what Wikidata said at another time"

  it should "give the command that prepares what is missing" in fresh { fx =>
    commands(fx).tail.foreach { args =>
      fx.offline(args.head, args.tail*) shouldBe ExitStatus.Usage
      fx.told.toVector shouldBe Vector(
        s"no statements are kept for $Wiki; run: topics prepare --wiki $Wiki"
      )
    }
    Statements.write(statements(Today), fx.kept.statementsFile(Wiki, Today))
    val rules = fx.rules.resolve(Wiki).toString
    fx.offline("status", "--run", "20261201", "--rules", rules) shouldBe ExitStatus.Usage
    fx.told.toVector shouldBe Vector(
      s"no graph of the run 20261201 of $Wiki is kept; " +
        s"run: topics prepare --wiki $Wiki --run 20261201 --rules $rules"
    )
  }

  it should "work on a folder's run without the network" in fixture { fx =>
    MadeRun.write(fx.folder, "20261101", MadeRun.whole)
    fx.offline("status", "--folder", fx.folder.toString) shouldBe ExitStatus.Ok
    fx.stdout.toString should include("run         20261101")
    fx.told.take(2).toVector shouldBe Vector(
      s"reading the run in ${fx.folder}",
      "the run 20261101: its files are not known to have been checked"
    )
  }

  private val Unchecked = "the run 20261201: its files are not known to have been checked"

  it should "tell of a kept graph that its run was not checked" in fixture { fx =>
    fx.write(Subjects)
    fx.kept.keep(graph, Checking.Unchecked)
    commands(fx).tail.foreach { args =>
      fx.offline(args.head, args.tail*) shouldBe ExitStatus.Ok
      fx.told should contain(Unchecked)
    }
    Files.readString(fx.folder.resolve("f.tsv.about.txt")) should include(Unchecked)
  }

  it should "show the control and format characters of titles and reasons as escapes" in fixture {
    fx =>
      val builder = CategoryGraph.Builder(Wiki, Day)
      builder.category(PageId(10), CategoryName("Physics"))
      builder.category(PageId(11), CategoryName("Optics\u001b[2J\nforged"))
      builder.member(PageId(11), CategoryName("Physics"))
      builder.article(PageId(101), PageTitle("Lens\u202e\u0007"))
      builder.member(PageId(101), CategoryName("Optics\u001b[2J\nforged"))
      builder.item(PageId(101), ItemId(7))
      fx.kept.keep(builder.result(), Checking.Checked)
      fx.write(
        Map(
          "topics/physics.tsv" ->
            "topic\tCategory:Physics\ninside\tP641\tQ2\ta \u001b[31mred\u200b game\n",
          "marks.tsv" -> "lock\tCategory:Go\u009bne\tmade up\n"
        )
      )
      val out = fx.folder.resolve("f")
      fx.offline("list", "--topic", "Physics", "--out", out.toString) shouldBe ExitStatus.Ok
      val about = Files.readString(fx.folder.resolve("f.about.txt"))
      fx.told.mkString("", "\n", "\n") should include(about)
      about should include("no category Go\\u009bne\n")
      Files.readString(out) should include("Lens\u202e\u0007")
      fx.offline("explain", "--topic", "Physics", "--article", "Lens\u202e\u0007") shouldBe
        ExitStatus.Ok
      fx.stdout.toString should startWith(
        "Lens\\u202e\\u0007 is certain in Physics: taken in by inside P641 Q2 " +
          "(a \\u001b[31mred\\u200b game)\n"
      )
      fx.write(Map("topics/physics.tsv" -> "topic\tCategory:Physics\n"))
      fx.offline("explain", "--topic", "Physics", "--article", "Lens\u202e\u0007") shouldBe
        ExitStatus.Ok
      fx.stdout.toString should endWith("  Physics > Optics\\u001b[2J\\u000aforged: undecided\n")
      fx.offline("explain", "--topic", "Phy\u001bsics", "--article", "x") shouldBe ExitStatus.Usage
      fx.told.last should startWith("no category Phy\\u001bsics in the run")
  }

  /** One line of each command, all of which work on the fixture. */
  private def commands(fx: Fixture): Vector[Vector[String]] = Vector(
    Vector("prepare"),
    Vector("rules"),
    Vector("status"),
    Vector("list", "--topic", "Physics", "--out", fx.path("f.tsv")),
    Vector("explain", "--topic", "Physics", "--article", "Atom"),
    Vector("wrongs", "Physics"),
    Vector("leaks"),
    Vector("gaps"),
    Vector("overlaps"),
    Vector("cuts"),
    Vector("discuss")
  )

  private val Question = "is optics physics? https://example.org/talk"
  private val AskLine = s"link\tdiscuss\tCategory:Physics\tCategory:Optics\t$Question\n"

  /** Asks whether Optics, of which nothing is decided, is a part of Physics. */
  private def ask(fx: Fixture): Unit =
    fx.write(
      Map("marks.tsv" -> (book("marks.tsv") + AskLine), "subjects.tsv" -> "general\tPhysics\n")
    )

  // status

  "status" should "count the links by state and by entry, and give the notes" in fixture { fx =>
    fx.offline("status") shouldBe ExitStatus.Ok
    val text = fx.stdout.toString
    val version = "rulebook    ([0-9a-f]{12})".r.findFirstMatchIn(text).get.group(1)
    text shouldBe
      s"""wiki        xx.wikipedia
         |run         20261201: 6 categories, 7 articles, 4 links
         |statements  20261224, from Wikidata's query service
         |rulebook    $version
         |cache       1 kept selection of rules, 0.0 MB
         |
         |links                 count   share
         |--------------------  -----  ------
         |followed                  1  25.00%
         |stopped                   1  25.00%
         |  of them contested       0   0.00%
         |  of them to discuss      0   0.00%
         |undecided                 2  50.00%
         |
         |entry                             says    selects  decides
         |--------------------------------  ------  -------  -------
         |name-follow                       follow        1        1
         |link stop Physics > Isaac Newton  stop          1        1
         |
         |notes:
         |  marks.tsv:1: no category Gone
         |""".stripMargin
    fx.told shouldBe empty
  }

  it should "count the links to discuss" in fixture { fx =>
    ask(fx)
    fx.offline("status") shouldBe ExitStatus.Ok
    val lines = fx.stdout.toString.linesIterator.toVector
    lines should contain("stopped                   2  50.00%")
    lines should contain("  of them to discuss      1  25.00%")
    lines.filter(_.startsWith("link discuss")).map(_.split(" {2,}").toVector) shouldBe
      Vector(Vector("link discuss Physics > Optics", "discuss", "1", "1"))
  }

  it should "note what the topics' files ask for and the statements lack" in fixture { fx =>
    val bare = fx.folder.resolve("bare.tsv.gz")
    def write(sets: Vector[Wanted]) =
      Statements.write(Statements.builder(Wiki, Today, sets).result(), bare)
    write(StatementSource.forRules(Wiki))
    fx.offline("status", "--statements", bare.toString) shouldBe ExitStatus.Ok
    fx.stdout.toString should include("  topic Physics: no P641 statements: fetch them\n")
    write(Fetched)
    fx.offline("status", "--statements", bare.toString) shouldBe ExitStatus.Ok
    fx.stdout.toString should not include "fetch them"
    fx.offline("status", "--statements", fx.path("none")) shouldBe ExitStatus.Usage
    fx.told.toVector shouldBe Vector(s"no such file: ${fx.path("none")}")
  }

  it should "refuse another wiki's statements, and those that do not name their wiki" in fixture {
    fx =>
      val file = fx.folder.resolve("s.tsv.gz")
      val other = Statements.builder("yy.wikipedia", Today, Vector.empty).result()
      Statements.write(other, file)
      fx.offline("status", "--statements", file.toString) shouldBe ExitStatus.Usage
      fx.told.toVector shouldBe
        Vector(s"$file holds the statements for yy.wikipedia, not for $Wiki")
      Vector(file, fx.kept.statementsFile(Wiki, Today)).foreach { old =>
        Using.resource(GZIPOutputStream(Files.newOutputStream(old))) { out =>
          out.write("mediawiki4s-statements\t1\t2026-12-24\nend\t0\n".getBytes(UTF_8))
        }
      }
      val why = "a statements file of version 1, which does not name its wiki; " +
        s"run: topics prepare --wiki $Wiki"
      fx.offline("status", "--statements", file.toString) shouldBe ExitStatus.Usage
      fx.told.toVector shouldBe Vector(s"$file:1: $why")
      fx.offline("status") shouldBe ExitStatus.Usage
      fx.told.toVector shouldBe
        Vector(s"the kept statements of 20261224 cannot be read: $why")
  }

  "rules" should "set the rules beside each other, and name those that nothing needs" in fixture {
    fx =>
      val follow = book("rules/name-follow.rq")
      fx.write(Map("rules/again-follow.rq" -> follow, "rules/light-stop.rq" -> Rule))
      answered(fx, ExitStatus.Ok, "rules") shouldBe Vector(
        "rule          says    selects  decides  alone  alone in topics  contested alone",
        "------------  ------  -------  -------  -----  ---------------  ---------------",
        "again-follow  follow        1        0      0                0                0",
        "light-stop    stop          1        1      1                0                0",
        "name-follow   follow        1        0      0                0                0",
        "",
        "without one of these every link is as it is, and as contested, for the wiki, the " +
          "subjects and the topics with a file: again-follow, name-follow; of two that say the same take out one, then look again",
        "",
        "rule          other rule   both select  of the rule's  of the other's  they say",
        "------------  -----------  -----------  -------------  --------------  ------------",
        "again-follow  light-stop             1         100.0%          100.0%  the opposite",
        "again-follow  name-follow            1         100.0%          100.0%  follow",
        "light-stop    name-follow            1         100.0%          100.0%  the opposite",
        "",
        "0 pairs of rules with no link in common"
      )
  }

  it should "not call a rule needless whose statements are not fetched" in fresh { fx =>
    val rule = Rule.replace("FILTER", "?child schema:about/wdt:P31 wd:Q5 .\nFILTER")
    fx.write(Map("rules/class-stop.rq" -> rule))
    fx.kept.keep(graph, Checking.Checked): Unit
    StatementsCopy.keep(
      statements(Today, Vector.empty),
      fx.kept.statementsFile(Wiki, Today)
    )
    val lines = answered(fx, ExitStatus.Ok, "rules")
    lines should contain(
      "nothing is known of these, as not all the statements that they ask for are fetched: " +
        "class-stop"
    )
    lines.filter(_.startsWith("without one")).mkString should not include "class-stop"
    lines.mkString should not include "every rule decides"
  }

  it should "say so when there is no rule" in fixture { fx =>
    Files.delete(fx.rules.resolve(Wiki).resolve("rules/name-follow.rq"))
    answered(fx, ExitStatus.Ok, "rules") shouldBe Vector("the rulebook has no rule")
  }

  // list

  "list" should "write the certain articles, and about them" in fixture { fx =>
    val out = fx.folder.resolve("f.tsv")
    Files.writeString(out, "old")
    fx.offline("list", "--topic", "category:physics", "--out", out.toString) shouldBe ExitStatus.Ok
    Files.readString(out) shouldBe
      "page_id\ttitle\titem\tpart\tway\tentries\tquality\timportance\tratings\n" +
      "101\tAtom\t\tcertain\tPhysics\t\t\t\t\n" +
      "102\tLight ray\t\tcertain\tPhysics > Physics of light\tname-follow\t\t\t\n" +
      "107\tQuantum chess\tQ7\tcertain\t\tinside P641 Q2\t\t\t\n"
    fx.stdout.toString shouldBe empty
    val about = Files.readString(fx.folder.resolve("f.tsv.about.txt"))
    Vector(
      "topic       Physics\n",
      "run         20261201 of xx.wikipedia\n",
      "statements  20261224, from Wikidata's query service\n",
      "articles    3 certain, 1 undecided (0 of them contradictory), 1 left out by outside\n",
      "categories  2 over followed links, 3 over all that are not stopped\n",
      "links       1 followed, 1 stopped, 1 undecided, of those from these categories\n",
      "  1  Physics > Optics\n",
      "  marks.tsv:1: no category Gone\n"
    ).foreach(about should include(_))
    fx.told.mkString("", "\n", "\n") should include(about)
    fx.told.last shouldBe
      "the undecided articles are not written: --undecided FILE writes them, with their ways"
    // Nothing of the writing is left.
    names(fx.folder) shouldBe Vector("cache", "f.tsv", "f.tsv.about.txt", "rules")
  }

  it should "write the undecided articles to a file of their own" in fixture { fx =>
    val args = Vector("--topic", "Physics", "--out", fx.path("f"), "--undecided", fx.path("u"))
    fx.offline("list", args*) shouldBe ExitStatus.Ok
    Files.readString(fx.folder.resolve("u")) shouldBe
      "page_id\ttitle\titem\tpart\tway\tentries\tquality\timportance\tratings\n" +
      "103\tLens\t\tundecided\tPhysics > Optics\tundecided\t\t\t\n"
    fx.told.last should not include "--undecided"
  }

  /** Every file under `folder` with its text. */
  private def files(folder: Path): Map[String, String] =
    Using.resource(Files.walk(folder)) { all =>
      all.iterator.asScala
        .filter(file => Files.isRegularFile(file) && file.getFileName.toString != ".lock")
        .map(file =>
          folder.relativize(file).toString -> String(Files.readAllBytes(file), ISO_8859_1)
        )
        .toMap
    }

  it should "tell what is behind links to discuss apart, and look past them when asked" in
    fixture { fx =>
      ask(fx)
      val args = Vector("--topic", "Physics", "--out", fx.path("f"), "--undecided", fx.path("u"))
      fx.offline("list", args*) shouldBe ExitStatus.Ok
      val about = Files.readString(fx.folder.resolve("f.about.txt"))
      about should include(
        "articles    3 certain, 0 undecided (0 of them contradictory), 1 left out"
      )
      about should include(
        s"""to discuss  1 article behind links to discuss; only behind: 1; also undecided another way: 0
           |            followed, 1 would be certain and 0 undecided
           |""".stripMargin
      )
      about should include(
        s"""
           |behind links to discuss, which stop until the wiki has decided; an article may be behind several of these links:
           |  1  Physics > Optics (only behind: 1; also undecided another way: 0): $Question
           |""".stripMargin
      )
      Files.readString(fx.folder.resolve("f")) should not include "Lens"
      Files.readString(fx.folder.resolve("u")) should not include "Lens"
      val before = files(fx.rules)
      fx.offline("list", (args :+ "--past-discussed")*) shouldBe ExitStatus.Ok
      Files.readString(fx.folder.resolve("f")) should include(
        "103\tLens\t\tcertain\tPhysics > Optics\tlink discuss Physics > Optics\t\t\t\n"
      )
      val past = Files.readString(fx.folder.resolve("f.about.txt"))
      past should include("articles    4 certain")
      past should include("to discuss  1 link below this topic, followed in this list\n")
      past should not include "behind links"
      files(fx.rules) shouldBe before
      // The link is not below another topic.
      val lone = Vector("--topic", "Lone", "--out", fx.path("l"))
      fx.offline("list", lone*) shouldBe ExitStatus.Ok
      Files.readString(fx.folder.resolve("l.about.txt")) should not include "discuss"
      fx.offline("list", (lone :+ "--past-discussed")*) shouldBe ExitStatus.Ok
      Files.readString(fx.folder.resolve("l.about.txt")) should include(
        "to discuss  no link below this topic: --past-discussed changes nothing\n"
      )
      // Without such a link neither is spoken of.
      fx.write(book)
      fx.offline("list", args*) shouldBe ExitStatus.Ok
      Files.readString(fx.folder.resolve("f.about.txt")) should not include "discuss"
      fx.offline("list", (args :+ "--past-discussed")*) shouldBe ExitStatus.Ok
      Files.readString(fx.folder.resolve("f.about.txt")) should include(
        "to discuss  no link below this topic: --past-discussed changes nothing\n"
      )
    }

  private val Theirs = ProjectName("yy.wikipedia", "Physics")

  private def keepTheirs(fx: Fixture, day: LocalDate, articles: TheirArticle*): Unit =
    val project = TheirProject(Theirs, day, "the wiki's API", articles.toVector)
    TheirProject.save(project, fx.kept.projectFile(Theirs, day))

  private def their(title: String, item: Long, importance: Option[String]): TheirArticle =
    TheirArticle(PageTitle(title), Some(ItemId(item)), Some("B"), importance)

  private def listBeside(fx: Fixture): ExitStatus =
    val args = Vector("--topic", "Physics", "--out", fx.path("f"), "--beside", fx.path("b"))
    fx.offline("list", args*)

  it should "write the project of another wiki beside the topic, and count it" in fixture { fx =>
    fx.offline("list", "--topic", "Physics", "--out", fx.path("plain")) shouldBe ExitStatus.Ok
    fx.write(besides("Physics"))
    keepTheirs(fx, Today.minusDays(1), their("Old", 6, None))
    keepTheirs(
      fx,
      Today,
      their("Chess", 6, Some("Low")),
      their("Quantum chess", 7, Some("Top")),
      their("Prism", 99, None),
      TheirArticle(PageTitle("Atom"), None, None, None)
    )
    listBeside(fx) shouldBe ExitStatus.Ok
    Files.readString(fx.folder.resolve("b")) shouldBe
      "part\tpage_id\ttitle\titem\ttheir_title\ttheir_quality\ttheir_importance\tquality\timportance\n" +
      "certain\t107\tQuantum chess\tQ7\tQuantum chess\tB\tTop\t\t\n" +
      "elsewhere\t106\tChess\tQ6\tChess\tB\tLow\t\t\n" +
      "missing\t\t\tQ99\tPrism\tB\t\t\t\n"
    val lines =
      "beside      Physics of yy.wikipedia, 20261224: 4 articles, 1 of them without an item\n" +
        "  1 certain, 0 undecided, 0 contradictory, 1 elsewhere, 1 missing\n"
    Files.readString(fx.folder.resolve("f.about.txt")) should include(lines)
    fx.told.mkString("", "\n", "\n") should include(lines)
    fx.told.mkString should not include "gives no importance"
    Files.readString(fx.folder.resolve("f")) shouldBe Files.readString(fx.folder.resolve("plain"))
    names(fx.folder) shouldBe
      Vector("b", "cache", "f", "f.about.txt", "plain", "plain.about.txt", "rules")
  }

  it should "leave the project of another wiki alone without --beside" in fixture { fx =>
    fx.write(besides("Physics"))
    fx.offline("list", "--topic", "Physics", "--out", fx.path("f")) shouldBe ExitStatus.Ok
    fx.told.mkString should not include "beside "
    names(fx.folder) shouldBe Vector("cache", "f", "f.about.txt", "rules")
  }

  it should "tell of a project that gives no importance, and of one of another time" in fixture {
    fx =>
      fx.write(besides("Physics"))
      keepTheirs(fx, LocalDate.of(2026, 10, 1), their("Chess", 6, Some("Unknown")))
      listBeside(fx) shouldBe ExitStatus.Ok
      fx.told should contain("  their project gives no importance")
      fx.told should contain(
        "warning: the project Physics of yy.wikipedia is 61 days from the run (20261001, " +
          "20261201): an article made or rated between them stands wrongly"
      )
  }

  it should "refuse --beside without a project to compare, before any file is written" in fixture {
    fx =>
      listBeside(fx) shouldBe ExitStatus.Usage
      fx.told.toVector shouldBe Vector(
        "no project of another wiki to compare Physics with: its file in topics/ names it by a " +
          "line of three cells, such as project, en.wikipedia, Chess, with tabs between them"
      )
      fx.write(besides("Physics"))
      listBeside(fx) shouldBe ExitStatus.Usage
      fx.told.toVector shouldBe Vector(
        s"no project Physics of yy.wikipedia is kept; run: topics prepare --wiki $Wiki"
      )
      val ofRun =
        Vector("--run", "20261201", "--topic", "Physics", "--out", fx.path("f"), "--beside")
      fx.offline("list", (ofRun :+ fx.path("b"))*) shouldBe ExitStatus.Usage
      fx.told.last should endWith(s"run: topics prepare --wiki $Wiki --run 20261201")
      val file = fx.kept.projectFile(Theirs, Today)
      Files.writeString(file, "damaged")
      listBeside(fx) shouldBe ExitStatus.Usage
      fx.told.toVector shouldBe Vector(
        s"cannot read the project in ${file.toString}; run: topics prepare --wiki $Wiki"
      )
      names(fx.folder) shouldBe Vector("cache", "rules")
  }

  it should "refuse a topic that is not there, naming those that are near" in fixture { fx =>
    fx.offline("list", "--topic", "Phisics", "--out", fx.path("f")) shouldBe ExitStatus.Usage
    fx.told.toVector shouldBe Vector("no category Phisics in the run, did you mean Physics?")
    fx.offline("list", "--topic", "Weather", "--out", fx.path("f")) shouldBe ExitStatus.Usage
    fx.told.toVector shouldBe Vector("no category Weather in the run")
    names(fx.folder) shouldBe Vector("cache", "rules")
  }

  it should "refuse a file that cannot be written before any work" in fixture { fx =>
    val missing = Path.of(fx.path("no"), "f").toString
    fx.offline("list", "--topic", "Physics", "--out", missing) shouldBe ExitStatus.Usage
    fx.told.toVector shouldBe Vector(s"no such folder: ${fx.path("no")}")
    fx.offline("list", "--topic", "Physics", "--out", fx.path("rules")) shouldBe ExitStatus.Usage
    fx.told.toVector shouldBe Vector(s"a folder, not a file: ${fx.path("rules")}")
  }

  it should "refuse what names no file" in fixture { fx =>
    fx.offline("list", "--topic", "Physics", "--out", "/") shouldBe ExitStatus.Usage
    fx.told.mkString should include("--out is a file")
    val args = Vector("--topic", "Physics", "--out", fx.path("f"), "--undecided", "/")
    fx.offline("list", args*) shouldBe ExitStatus.Usage
    fx.told.mkString should include("--undecided is a file")
  }

  it should "look only at the inputs it needs, and name one that cannot be read" in fixture { fx =>
    val dumps = fx.folder.resolve("dumps")
    // The first two hold nothing that the tool reads.
    val closed =
      Vector(fx.rules.resolve(Wiki).resolve("other"), fx.kept.folder.resolve("other"), dumps)
    closed.foreach(Files.createDirectory(_))
    def permit(permissions: String): Unit =
      closed.foreach(Files.setPosixFilePermissions(_, PosixFilePermissions.fromString(permissions)))
    permit("---------")
    try
      assume(!Files.isReadable(dumps), "this account reads anything")
      val list = Vector("--topic", "Physics", "--out", fx.path("f"))
      fx.offline("list", list*) shouldBe ExitStatus.Ok
      fx.offline("list", (list ++ Vector("--folder", dumps.toString))*) shouldBe ExitStatus.Failed
      fx.told.toVector shouldBe
        Vector(s"a file could not be read or written: $dumps/xxwiki (AccessDeniedException)")
      // A wrong rulebook's folder is told as such, not walked.
      fx.offline("list", (list ++ Vector("--rules", fx.folder.toString))*) shouldBe
        ExitStatus.Usage
      fx.told.head should startWith("wiki.tsv")
    finally permit("rwx------")
  }

  it should "not look into a folder beside the runs of a wiki" in fixture { fx =>
    MadeRun.write(fx.folder, "20261201", MadeRun.whole)
    val other = Files.createDirectory(fx.folder.resolve("xxwiki").resolve("other"))
    def permit(permissions: String): Unit =
      Files.setPosixFilePermissions(other, PosixFilePermissions.fromString(permissions)): Unit
    permit("---------")
    try
      assume(!Files.isReadable(other), "this account reads anything")
      val list = Vector("--topic", "Фізика", "--out", fx.path("f"))
      fx.offline("list", (list ++ Vector("--folder", fx.folder.toString))*) shouldBe ExitStatus.Ok
    finally permit("rwx------")
  }

  it should "refuse a folder in the place of the file about the list" in fixture { fx =>
    Files.createDirectory(fx.folder.resolve("f.about.txt"))
    fx.offline("list", "--topic", "Physics", "--out", fx.path("f")) shouldBe ExitStatus.Usage
    fx.told.toVector shouldBe Vector(s"a folder, not a file: ${fx.path("f.about.txt")}")
    Files.exists(fx.folder.resolve("f")) shouldBe false
  }

  it should "refuse a folder that cannot be written to before any work" in fixture { fx =>
    val closed = Files.createDirectory(fx.folder.resolve("closed"))
    Files.setPosixFilePermissions(closed, PosixFilePermissions.fromString("r-xr-xr-x"))
    assume(!Files.isWritable(closed), "this account writes anywhere")
    val out = closed.resolve("f").toString
    fx.offline("list", "--topic", "Physics", "--out", out) shouldBe ExitStatus.Usage
    fx.told.toVector shouldBe Vector(s"cannot write to the folder: $closed")
  }

  it should "refuse to write over what it reads, links followed" in fixture { fx =>
    val statements = Files.copy(
      fx.kept.statementsFile(Wiki, Today),
      fx.folder.resolve("s.tsv.gz")
    )
    val before = Files.readAllBytes(statements)
    val link = Files.createSymbolicLink(fx.folder.resolve("link"), statements)
    val rules = Files.createSymbolicLink(fx.folder.resolve("book"), fx.rules.resolve(Wiki))
    MadeRun.write(fx.folder, "20261201", MadeRun.whole)
    val run = fx.folder.resolve("xxwiki").resolve("20261201")
    val table = run.resolve("xxwiki-20261201-page.sql.gz")
    val status = Files.writeString(run.resolve("dumpstatus.json"), """{"jobs": {}}""")
    val inputs = Vector(
      statements,
      link,
      fx.kept.graphFile(Wiki, Day),
      rules.resolve("marks.tsv"),
      // A new file there would be a part of the rulebook.
      rules.resolve("topics").resolve("new.tsv"),
      table,
      status
    )
    val asked = Vector("--topic", "Physics", "--statements", statements.toString) ++
      Vector("--folder", fx.folder.toString)
    inputs.foreach { input =>
      val written = Vector(
        Vector("--out", input.toString),
        Vector("--out", fx.path("f"), "--undecided", input.toString)
      )
      written.foreach { outputs =>
        fx.offline("list", (asked ++ outputs)*) shouldBe ExitStatus.Usage
        fx.told.toVector shouldBe Vector(s"the tool reads from there, so it is not written: $input")
      }
    }
    Files.readAllBytes(statements) shouldBe before
  }

  it should "refuse to write over the rulebook's files in folders that are links" in fixture { fx =>
    val rules = fx.rules.resolve(Wiki)
    Vector("rules", "topics").foreach { name =>
      val shared = fx.folder.resolve(s"shared-$name")
      Files.move(rules.resolve(name), shared)
      Files.createSymbolicLink(rules.resolve(name), shared)
      Vector("physics.tsv", "new.tsv").foreach { file =>
        val out = shared.resolve(file).toString
        fx.offline("list", "--topic", "Physics", "--out", out) shouldBe ExitStatus.Usage
        fx.told.toVector shouldBe Vector(s"the tool reads from there, so it is not written: $out")
      }
    }
    fx.offline("status") shouldBe ExitStatus.Ok
  }

  it should "refuse one file for both outputs, links followed" in fixture { fx =>
    val out = Files.writeString(fx.folder.resolve("f"), "old")
    val link = Files.createSymbolicLink(fx.folder.resolve("link"), out)
    val args = Vector("--topic", "Physics", "--out", out.toString, "--undecided", link.toString)
    fx.offline("list", args*) shouldBe ExitStatus.Usage
    fx.told.toVector shouldBe Vector(s"two outputs are one file: $link")
    Files.readString(out) shouldBe "old"
  }

  private def names(folder: Path): Vector[String] =
    val files = Files.list(folder)
    try files.iterator.asScala.map(_.getFileName.toString).toVector.sorted
    finally files.close()

  // explain

  private def explained(fx: Fixture, article: String): String =
    fx.offline("explain", "--topic", "Physics", "--article", article) shouldBe ExitStatus.Ok
    fx.stdout.toString

  private val RatingsFile = """project	проєкту
    |kind	-	Статті
    |level	III	III рівня
    |level	-	невідомого рівня
    |importance	висока	високої важливості
    |""".stripMargin

  private def withRatings(test: Fixture => Unit): Unit = fixture { fx =>
    fx.write(
      Map(
        "ratings.tsv" -> RatingsFile,
        "topics/physics.tsv" -> (book("topics/physics.tsv") + "project\tФізика\n")
      )
    )
    test(fx)
  }

  private def listed(fx: Fixture): Vector[String] =
    fx.offline("list", "--topic", "Physics", "--out", fx.path("f.tsv")) shouldBe ExitStatus.Ok
    Files.readAllLines(fx.folder.resolve("f.tsv")).asScala.toVector.drop(1)

  private def keepRatings(fx: Fixture, project: String): Unit =
    val names = Rulebook.read(fx.rules.resolve(Wiki)).toOption.get.ratings.get
    val fair = Rating(project, Some(Quality("III", 0)), Some(Importance("висока", 0)))
    val ratings = MadeRatings(Wiki, Day, names, Map(101L -> Vector(fair)))
    ArticleRatings.save(ratings, fx.kept.ratingsFile(Wiki, Day))

  "Ratings" should "be in the list and counted by status" in withRatings { fx =>
    keepRatings(fx, "Фізика")
    listed(fx).head should endWith("\tIII\tвисока\tФізика: III, висока")
    fx.told.filter(_.contains("ratings")) shouldBe empty
    fx.offline("status") shouldBe ExitStatus.Ok
    fx.stdout.toString should include("\nratings     1 article, by 1 project\n")
  }

  they should "be told when they are not kept or are of other names, with what to do" in
    withRatings { fx =>
      def told(why: String): Unit =
        val line = s"warning: quality and importance are left empty: $why; " +
          s"while the dumps have that run, this reads them: topics prepare --wiki $Wiki --run 20261201"
        listed(fx).head should endWith("\t\t\t")
        fx.told should contain(line)
        Files.readString(fx.folder.resolve("f.tsv.about.txt")) should include(line)
      told("no ratings of the run 20261201 are kept")
      fx.offline("status") shouldBe ExitStatus.Ok
      fx.stdout.toString should include(
        "\nratings     no ratings of the run 20261201 are kept\n"
      )
      keepRatings(fx, "Фізика")
      fx.write(Map("ratings.tsv" -> (RatingsFile + "level\tIV\tIV рівня\n")))
      told("ratings.tsv has changed since those of the run 20261201 were read")
      fx.offline("explain", "--topic", "Physics", "--article", "Atom") shouldBe ExitStatus.Ok
      fx.told.filter(_.contains("importance")) shouldBe empty
    }

  they should "say why importance is empty when the topic has no project" in withRatings { fx =>
    val line =
      "importance is left empty: the wiki has no project of the topic's name, and no file " +
        "of topics/ names another; Фізика may be it, which has rated 1 of these 3 articles, and 1 in all"
    keepRatings(fx, "Фізика")
    listed(fx): Unit
    fx.told should not contain line
    fx.told should contain("project     Фізика, as the topic's file says")
    fx.write(book)
    listed(fx).head should endWith("\tIII\t\tФізика: III, висока")
    fx.told should contain(line)
    Files.readString(fx.folder.resolve("f.tsv.about.txt")) should include(line)
  }

  they should "be the topic's own by its name, which is told, unless its file has a dash" in
    withRatings { fx =>
      keepRatings(fx, "Physics")
      fx.write(book)
      listed(fx).head should endWith("\tIII\tвисока\tPhysics: III, висока")
      fx.told should contain("project     Physics, by the topic's name")
      fx.told.filter(_.contains("importance")) shouldBe empty
      fx.write(Map("topics/physics.tsv" -> (book("topics/physics.tsv") + "project\t-\n")))
      listed(fx).head should endWith("\tIII\t\tPhysics: III, висока")
      fx.told.filter(line =>
        line.contains("importance") || line.startsWith("project")
      ) shouldBe empty
    }

  they should "tell a topic's project that has rated nothing" in withRatings { fx =>
    keepRatings(fx, "Київ")
    listed(fx).head should endWith("\tIII\t\tКиїв: III, висока")
    fx.told should contain("  topics/physics.tsv:4: no article is rated by the project Фізика")
    Files.delete(fx.rules.resolve(Wiki).resolve("ratings.tsv"))
    listed(fx).head should endWith("\t\t\t")
    fx.told should contain(
      "  topics/physics.tsv:4: the project Фізика is not looked at: the rulebook has no ratings.tsv"
    )
  }

  they should "be made by prepare, which tells the names that almost fit" in fresh { fx =>
    fx.write(Map("ratings.tsv" -> RatingsFile))
    val online = Online("20261201")
    fx.run(online.network, "prepare", "--wiki", Wiki) shouldBe ExitStatus.Ok
    fx.told should contain(
      s"ratings of 1 article by 1 project kept in ${fx.kept.ratingsFile(Wiki, Day)}"
    )
    fx.told should contain("1 category is almost named as those of ratings.tsv, and is not read:")
    fx.told should contain("  Статті проєкту Фізика V рівня")
    fx.run(online.network, "prepare", "--wiki", Wiki) shouldBe ExitStatus.Ok
    fx.told should contain(
      s"ratings of the run kept already: ${fx.kept.ratingsFile(Wiki, Day)}"
    )
    MadeRun.write(fx.folder, "20261201", MadeRun.whole)
    fx.offline("prepare", "--folder", fx.folder.toString) shouldBe ExitStatus.Ok
    fx.told.count(_.startsWith("ratings of 1 article")) shouldBe 1
  }

  they should "be left out by prepare, which goes on, when the run is gone" in fresh { fx =>
    fx.write(Map("ratings.tsv" -> RatingsFile))
    fx.kept.keep(graph, Checking.Checked)
    val online = Online("20270101")
    fx.run(online.network, "prepare", "--wiki", Wiki, "--run", "20261201") shouldBe ExitStatus.Ok
    fx.told should contain("no ratings of the run 20261201 are made: it is not there")
    fx.kept.statements(Wiki) shouldBe Vector(Today)
  }

  "Many names that almost fit" should "be told by the first ten" in {
    val names = (1 to 12).map(n => CategoryName(s"N$n")).toVector
    val told = PrepareText(Preparing.RatingsMade(Path.of("f"), 1200, 3, names))
    told.head shouldBe "ratings of 1,200 articles by 3 projects kept in f"
    told(1) shouldBe "12 categories are almost named as those of ratings.tsv, and are not read:"
    told.drop(2) shouldBe (1 to 10).map(n => s"  N$n") :+ "  and 2 more"
  }

  "explain" should "give the ways with the entry that decides each link" in fixture { fx =>
    explained(fx, "light_ray") shouldBe
      """Light ray is certain in Physics
        |
        |way 1, 1 link:
        |  Physics > Physics of light: followed by name-follow
        |""".stripMargin
    explained(fx, "Lens") shouldBe
      """Lens is undecided in Physics: every way to it has an undecided link
        |
        |way 1, 1 link:
        |  Physics > Optics: undecided
        |""".stripMargin
    explained(fx, "Atom") shouldBe
      """Atom is certain in Physics
        |
        |way 1: it is in the topic's own category
        |""".stripMargin
  }

  it should "say what keeps an article out" in fixture { fx =>
    explained(fx, "Apple") shouldBe
      """Apple is not in the list of Physics: every way to it is stopped; the shortest, 1 link:
        |  Physics > Isaac Newton: stopped by link stop Physics > Isaac Newton
        |""".stripMargin
    explained(fx, "Chess") should startWith(
      "Chess is not in the list of Physics: left out by outside P641 Q1 (a game)\n"
    )
    explained(fx, "Rock") shouldBe "Rock is not below Physics: no links lead to it from there\n"
    explained(fx, "Quantum chess") shouldBe
      "Quantum chess is certain in Physics: taken in by inside P641 Q2 (a game of physics)\n"
  }

  it should "say behind which link to discuss an article is, and what is asked" in fixture { fx =>
    ask(fx)
    explained(fx, "Lens") shouldBe
      s"""Lens is behind a link to discuss, and so in no part of the list of Physics until that is decided:
         |  Physics > Optics: $Question
         |
         |way 1, 1 link:
         |  Physics > Optics: stopped by link discuss Physics > Optics
         |""".stripMargin
    // A plain stop is told as before.
    explained(fx, "Apple") should startWith("Apple is not in the list of Physics")
    explained(fx, "Atom") should startWith("Atom is certain in Physics")
  }

  it should "tell the notes, those of the rulebook too" in fixture { fx =>
    fx.offline("explain", "--topic", "Physics", "--article", "Atom") shouldBe ExitStatus.Ok
    fx.told.toVector shouldBe Vector("notes:", "  marks.tsv:1: no category Gone")
  }

  it should "refuse an article that is not there" in fixture { fx =>
    fx.offline("explain", "--topic", "Physics", "--article", "None") shouldBe ExitStatus.Usage
    fx.told.toVector shouldBe
      Vector("no article None in the run (a redirect and a page of another namespace are none)")
  }

  // The finders

  "The finders" should "answer and write nothing" in fixture { fx =>
    fx.write(Subjects)
    val before = files(fx.rules)
    def answer(args: String*): String =
      fx.offline(args.head, args.tail*) shouldBe ExitStatus.Ok
      fx.stdout.toString
    answer("wrongs", "Physics") should startWith("Physics has no judge")
    answer("leaks") should startWith("the rulebook declares nothing foreign")
    answer("gaps") should include("A large gap is no advice")
    answer("overlaps") shouldBe "no two subjects share more than they may\n"
    answer("cuts") should include("without a judge, so nothing is said of them: Physics")
    fx.told.filter(_.startsWith("judges: ")) should not be empty
    files(fx.rules) shouldBe before
  }

  /** `wiki` with 120 articles of physics and 130 of sculpture, which is an art; where `astray` also
    * a part of physics.
    */
  private def twoSubjects(wiki: String, astray: Boolean): CategoryGraph =
    val builder = CategoryGraph.Builder(wiki, Day)
    Vector("Physics" -> Kinds, "Art" -> (Kinds + 1), "Sculpture" -> (Kinds + 2)).zipWithIndex
      .foreach { case ((title, item), at) =>
        builder.category(PageId(10L + at), CategoryName(title))
        builder.item(PageId(10L + at), ItemId(item))
      }
    builder.member(PageId(12), CategoryName("Art"))
    if astray then builder.member(PageId(12), CategoryName("Physics"))
    (OfPhysics.map(_ -> "Physics") ++ OfSculpture.map(_ -> "Sculpture")).foreach { (item, title) =>
      builder.article(PageId(item), PageTitle(s"$title ${item.toString}"))
      builder.item(PageId(item), ItemId(item))
      builder.member(PageId(item), CategoryName(title))
    }
    builder.result()

  private val Kinds = 11L
  private val OfPhysics = (1001L to 1120L).toVector
  private val OfSculpture = (2001L to 2130L).toVector

  /** What Wikidata says of these wikis, when `sets` were fetched. */
  private def saying(sets: Vector[Wanted]): Statements =
    val builder = Statements.builder(Wiki, Today, sets)
    builder.add(Property.MainTopic, ItemId(Kinds), ItemId(1))
    builder.add(Property.MainTopic, ItemId(Kinds + 1), ItemId(2))
    if sets.exists(_.property == Property.MainSubject) then
      OfPhysics.foreach(item => builder.add(Property.MainSubject, ItemId(item), ItemId(1)))
      OfSculpture.foreach(item => builder.add(Property.MainSubject, ItemId(item), ItemId(2)))
    builder.result()

  private def judges(fx: Fixture): Vector[String] =
    fx.told.toVector.filter(_.startsWith("judges: "))

  "A rulebook without concepts.tsv and foreign.tsv" should
    "be judged by what is there, and have the finders tell which judge is missing" in fixture {
      fx =>
        val references = Vector("yy.wikipedia", "zz.wikipedia")
        fx.write(
          Map(
            "subjects.tsv" -> "general\tCategory:Physics\ngeneral\tCategory:Art\n",
            "wiki.tsv" -> book("wiki.tsv").replace("yy.wikipedia", references.mkString("\t"))
          )
        )
        fx.kept.keep(twoSubjects(Wiki, astray = true), Checking.Checked)
        def keep(sets: Vector[Wanted]): Unit =
          StatementsCopy.keep(saying(sets), fx.kept.statementsFile(Wiki, Today))
        def answer(args: String*): String =
          fx.offline(args.head, args.tail*) shouldBe ExitStatus.Ok
          fx.stdout.toString
        val judging =
          Vector(Vector("wrongs", "Physics"), Vector("gaps"), Vector("cuts"), Vector("discuss"))
        def told(notes: Vector[String]): Unit =
          judging.foreach(args => withClue(args.head) { answer(args*); judges(fx) shouldBe notes })
          // These two ask no judge.
          Vector("leaks", "overlaps").foreach { command =>
            withClue(command) { answer(command); judges(fx) shouldBe empty }
          }
        val noWikidata = StatementSource
          .forJudging(Wiki)
          .sortBy(_.property)
          .map { set =>
            val of = if set.scope == Scope.Whole then "every item" else "the wiki's pages"
            s"judges: wikidata: no ${set.property.text} statements of $of: prepare fetches them"
          }
        val noVote = references.map { wiki =>
          s"judges: reference $wiki: no graph is kept; make one with: prepare --graph-only " +
            s"--wiki $wiki --run 20261201"
        } :+ ("judges: vote: there is no vote: graphs of 0 reference wikis are kept, and two are " +
          "needed")
        val found =
          "Physics: 130 articles of its list, the undecided ones too, are clearly wrong; " +
            "stopping the link below takes 130 (100.0%) of them away and leaves 0\n"

        // No judge: nobody says that nothing is wrong.
        keep(StatementSource.forRules(Wiki))
        told(noVote ++ noWikidata)
        answer("wrongs", "Physics") should startWith(
          "Physics has no judge, so nothing is said of it"
        )
        answer("cuts") shouldBe
          "no entry alone cuts an article that belongs off a topic that has a judge\n\n" +
          "without a judge, so nothing is said of them: Physics, Art\n"
        answer("gaps") should include("no judge")
        answer("leaks") should startWith(
          "the rulebook declares nothing foreign: foreign.tsv has no"
        )

        // Wikidata alone.
        keep(Fetched)
        told(noVote)
        answer("wrongs", "Physics") should startWith(found)
        answer("wrongs", "Physics") should include("1. Physics > Sculpture\n")

        // The other wikis alone, then both.
        keep(StatementSource.forRules(Wiki))
        references.foreach(wiki =>
          fx.kept.keep(twoSubjects(wiki, astray = false), Checking.Checked)
        )
        told(noWikidata)
        answer("wrongs", "Physics") should startWith(found)
        keep(Fetched)
        told(Vector.empty)
        answer("wrongs", "Physics") should startWith(found)
    }

  /** Articles of a made-up wiki, all in the categories `in`: how many Wikidata says to be of
    * physics, how many of art, and how many without an item, of which no judge speaks.
    */
  private final case class Made(physics: Int, art: Int, silent: Int, in: String*)

  /** Keeps a wiki of these links and articles, which Wikidata judges for Physics and for Art, and
    * writes `files` into the rulebook.
    */
  private def judged(fx: Fixture, links: (String, String)*)(articles: Made*)(
      files: (String, String)*
  ): Unit =
    val builder = CategoryGraph.Builder(Wiki, Day)
    val titles =
      (Vector("Physics", "Art") ++ links.flatMap(Vector(_, _)) ++ articles.flatMap(_.in)).distinct
    titles.zipWithIndex.foreach { (title, at) =>
      builder.category(PageId(10L + at), CategoryName(title))
      if at < 2 then builder.item(PageId(10L + at), ItemId(Kinds + at))
      links.collect { case (parent, `title`) => parent }.foreach { parent =>
        builder.member(PageId(10L + at), CategoryName(parent))
      }
    }
    val sets = Fetched
    val statements = Statements.builder(Wiki, Today, sets)
    statements.add(Property.MainTopic, ItemId(Kinds), ItemId(1))
    statements.add(Property.MainTopic, ItemId(Kinds + 1), ItemId(2))
    articles
      .flatMap { of =>
        Vector.fill(of.physics)(of.in -> Some(1L)) ++ Vector.fill(of.art)(of.in -> Some(2L)) ++
          Vector.fill(of.silent)(of.in -> None)
      }
      .zipWithIndex
      .foreach { case ((in, subject), at) =>
        val page = 1001L + at
        builder.article(PageId(page), PageTitle(s"Article ${page.toString}"))
        in.foreach(title => builder.member(PageId(page), CategoryName(title)))
        subject.foreach { subject =>
          builder.item(PageId(page), ItemId(page))
          statements.add(Property.MainSubject, ItemId(page), ItemId(subject))
        }
      }
    fx.kept.keep(builder.result(), Checking.Checked): Unit
    StatementsCopy.keep(statements.result(), fx.kept.statementsFile(Wiki, Today))
    fx.write(Map("subjects.tsv" -> "general\tPhysics\ngeneral\tArt\n", "marks.tsv" -> ""))
    fx.write(files.toMap)

  private def answer(fx: Fixture, args: String*): String =
    val status = fx.offline(args.head, args.tail*)
    withClue(fx.told.mkString("\n"))(status shouldBe ExitStatus.Ok)
    fx.stdout.toString

  /** The lines of `text` that are entries for a file, as they have to stand in it. */
  private def offered(text: String): Vector[String] =
    text.linesIterator.filter(_.contains('\t')).toVector

  "overlaps" should "say what a subject loses in all, and what of it is shared" in fixture { fx =>
    judged(fx, "Physics" -> "Hall", "Art" -> "Paintings")(
      Made(100, 0, 0, "Physics"),
      Made(0, 100, 0, "Art"),
      Made(20, 0, 0, "Hall", "Paintings"),
      Made(7, 0, 0, "Hall"),
      Made(0, 30, 0, "Paintings")
    )()
    val text = answer(fx, "overlaps")
    text should startWith("1 pair of subjects shares more articles than they may:\n")
    text should include("when it is stopped, Physics loses 27, of them 20 shared and 7 not\n")
    text should include("A line in marks.tsv holds for every topic")
    offered(text).head should startWith("link\tstop\tCategory:Physics\tCategory:Hall\t")
  }

  it should "count a link without those before it too, and say where a line stands" in fixture {
    fx =>
      judged(fx, "Physics" -> "Hall", "Physics" -> "Side")(
        Made(100, 0, 0, "Physics"),
        Made(20, 0, 0, "Hall", "Art"),
        Made(10, 0, 0, "Hall", "Side", "Art"),
        Made(5, 0, 0, "Side", "Art"),
        Made(2, 0, 0, "Side")
      )("marks.tsv" -> "link\tfollow\tCategory:Physics\tCategory:Side\ta person\n")
      val text = answer(fx, "overlaps")
      text should include("the links that bring them, each counted with those before it stopped:\n")
      text should include(
        "      Physics > Side: 15 shared\n" +
          "        when it is stopped, Physics loses 17, of them 15 shared and 2 not\n" +
          "        without stopping the links before it: 5 shared; Physics loses 7, of them 5 " +
          "shared and 2 not\n"
      )
      text should include(
        "a person's line stands in marks.tsv, line 1: link follow Physics > Side; it has to go " +
          "for this one:\nlink\tstop\tCategory:Physics\tCategory:Side\t"
      )
  }

  it should "say of which articles none are lost by a link that alone does nothing" in fixture {
    fx =>
      def text(files: (String, String)*): String =
        judged(fx, "Physics" -> "Hall", "Physics" -> "Side")(
          Made(100, 0, 0, "Physics"),
          Made(20, 0, 0, "Hall", "Side", "Art"),
          Made(5, 0, 0, "Hall", "Art")
        )(files*)
        answer(fx, "overlaps")
      def nothing(articles: String) =
        s"without stopping the links before it: 0 shared; neither loses $articles\n"
      val why =
        "no line is offered: alone it takes none of the shared ones away, only when links told"
      val undecided = text()
      undecided should include(nothing("an article"))
      undecided should include(why)
      val certain = text(
        "marks.tsv" -> Vector("Hall", "Side")
          .map(title => s"link\tfollow\tCategory:Physics\tCategory:$title\ta person\n")
          .mkString
      )
      certain should include(nothing("a certain article"))
      certain should include(why)
  }

  it should "say that what leaves the certain articles may stay undecided" in fixture { fx =>
    // The twenty are undecided by Side whatever is done to Hall.
    judged(fx, "Physics" -> "Hall", "Physics" -> "Side")(
      Made(100, 0, 0, "Physics"),
      Made(20, 0, 0, "Hall", "Side", "Art")
    )("marks.tsv" -> "link\tfollow\tCategory:Physics\tCategory:Hall\ta person\n")
    val text = answer(fx, "overlaps")
    text should include(
      "the links that bring them, each counted with those before it stopped; what leaves the " +
        "certain articles may stay as undecided:\n"
    )
    text should include(
      "when it is stopped, Physics loses 20 certain articles, of them 20 shared and 0 not\n"
    )
  }

  it should "name the local subjects, which it does not compare" in fixture { fx =>
    judged(fx)(Made(100, 0, 0, "Physics", "Art"))(
      "subjects.tsv" -> "general\tPhysics\nlocal\tArt\n"
    )
    answer(fx, "overlaps") shouldBe "no two general subjects share more than they may\n" +
      "local subjects of subjects.tsv are compared with none: Art\n"
  }

  private def stopLine(child: String): String =
    s"link\tstop\tCategory:Physics\tCategory:$child\ta person\n"

  "cuts" should "offer no line where more is wrong than belongs, and say where a line stands" in
    fixture { fx =>
      judged(fx, "Physics" -> "Good", "Physics" -> "Bad", "Physics" -> "Own")(
        Made(100, 0, 0, "Physics"),
        Made(30, 4, 2, "Good"),
        Made(20, 25, 0, "Bad"),
        Made(10, 0, 0, "Own")
      )(
        "marks.tsv" -> (stopLine("Good") + stopLine("Bad")),
        "topics/physics.tsv" -> s"topic\tCategory:Physics\n${stopLine("Own")}"
      )
      val text = answer(fx, "cuts")
      offered(text) shouldBe Vector(
        "link\tfollow\tCategory:Physics\tCategory:Good\tbrings to Physics: 30 belong, " +
          "4 clearly wrong, 0 differ, 2 not judged; was stopped by link stop Physics > Good",
        "link\tfollow\tCategory:Physics\tCategory:Own\tbrings to Physics: 10 belong, " +
          "0 clearly wrong, 0 differ, 0 not judged; was stopped by link stop Physics > Own"
      )
      text should include(
        "no line is offered: of what it brings to Physics more is clearly wrong than belongs"
      )
      text should include("a person's line stands in marks.tsv, line 1: link stop Physics > Good")
      text should include("for every topic (what others gain by it was not counted)")
      text should include(
        "a person's line stands in topics/physics.tsv, line 2: link stop Physics > Own, and " +
          "wins for Physics over marks.tsv; write this one in its place:"
      )
    }

  "gaps" should "give each link its own numbers, and a line only where they bear it" in fixture {
    fx =>
      judged(fx, "Physics" -> "Good sound", "Physics" -> "Bad sound", "Loose" -> "Echo")(
        Made(100, 0, 0, "Physics"),
        Made(0, 100, 0, "Art"),
        Made(9, 1, 0, "Good sound"),
        Made(2, 5, 0, "Bad sound"),
        Made(3, 0, 0, "Echo")
      )("subjects.tsv" -> "general\tPhysics\ngeneral\tArt\ngeneral\tLoose\n")
      val text = answer(fx, "gaps")
      offered(text) shouldBe Vector(
        "link\tfollow\tCategory:Physics\tCategory:Good sound\tsettles 10 articles: 9 belong, " +
          "1 clearly wrong, 0 differ, 0 not judged"
      )
      text should include("to follow it for every topic, in marks.tsv:")
      text should include("10  Physics > Good sound: 9 belong, 0 differ between the wikis, 1 clear")
      text should include("7  Physics > Bad sound: 2 belong, 0 differ between the wikis, 5 clear")
      text should include("no line is offered: of what it brings to Physics more is clearly wrong")
      text should include("no line is offered: no judge speaks of Loose")
  }

  "wrongs" should "offer the line for the topic's own file first, with what it takes away" in
    fixture { fx =>
      judged(fx, "Physics" -> "Bad", "Bad" -> "Об'єднання")(
        Made(100, 0, 0, "Physics"),
        Made(2, 20, 3, "Об'єднання")
      )("topics/physics.tsv" -> "topic\tCategory:Physics\n")
      val text = answer(fx, "wrongs", "Physics")
      text should include(
        "brings 20 clearly wrong articles; stopping it loses 2 that belong; with them go 0 that " +
          "differ between the wikis and 3 not judged\n"
      )
      text should include(
        "for Physics alone in topics/physics.tsv, or in marks.tsv for every topic (what others " +
          "lose by it was not counted):\n"
      )
      // As it stands in the file: nothing is quoted for a shell.
      offered(text) shouldBe Vector(
        "link\tstop\tCategory:Bad\tCategory:Об'єднання\tleads out of Physics"
      )
    }

  it should "offer no line where the topic loses more that belongs" in fixture { fx =>
    judged(fx, "Physics" -> "Bad", "Bad" -> "Good")(
      Made(100, 0, 0, "Physics"),
      Made(0, 20, 0, "Bad"),
      Made(50, 0, 0, "Good")
    )()
    val text = answer(fx, "wrongs", "Physics")
    text should include("1. Physics > Bad\n")
    offered(text) shouldBe empty
    text should include("no line is offered: more that belongs would leave than is clearly wrong")
  }

  /** Side alone brings no wrong article until Gate is stopped. */
  private def sharing(fx: Fixture, side: Made*): Unit =
    judged(fx, "Physics" -> "Gate", "Physics" -> "Side")(
      (Vector(
        Made(100, 0, 0, "Physics"),
        Made(0, 30, 0, "Gate"),
        Made(0, 10, 0, "Gate", "Side")
      ) ++ side)*
    )()

  it should "say what a link does without those before it, and offer no line that harms alone" in
    fixture { fx =>
      sharing(fx, Made(3, 0, 0, "Side"))
      val text = answer(fx, "wrongs", "Physics")
      text should include(
        "2. Physics > Side\n    brings 10 clearly wrong articles; stopping it loses 3 that belong; " +
          "with them go 0 that differ between the wikis and 0 not judged\n" +
          "    without stopping the links before it: brings 0 clearly wrong articles; stopping it " +
          "loses 3 that belong; with them go 0 that differ between the wikis and 0 not judged\n"
      )
      offered(text) should have size 1
      text should include("no line is offered: more that belongs would leave than is clearly wrong")
      // What does nothing alone is no line either.
      sharing(fx)
      val idle = answer(fx, "wrongs", "Physics")
      offered(idle) should have size 1
      idle should include(
        "no line is offered: alone it takes no clearly wrong article away, only when"
      )
    }

  it should "say of what the links below and the further ones are counted" in fixture { fx =>
    judged(fx, "Physics" -> "Gate", "Physics" -> "Side", "Side" -> "Low")(
      Made(100, 0, 0, "Physics"),
      Made(0, 30, 0, "Gate"),
      Made(0, 10, 0, "Side"),
      Made(0, 12, 0, "Low")
    )()
    answer(fx, "wrongs", "Physics") should include(
      "or cut lower, in its place, with the links before it stopped:\n"
    )
    answer(fx, "wrongs", "Physics", "--most", "1") should include(
      "and 1 further link would take clearly wrong articles away with finding 1 of the first list " +
        "stopped, not shown"
    )
  }

  "A line" should "come with a word when under a tenth of what it moves is judged" in fixture {
    fx =>
      val word = "only 9 of 109 are judged: the numbers say little\n"
      def articles(title: String, physics: Int, art: Int) =
        Vector(
          Made(100, 0, 0, "Physics"),
          Made(0, 100, 0, "Art"),
          Made(physics, art, 100, title)
        )
      def before(command: String*): Unit =
        val lines = answer(fx, command*).linesIterator.toVector
        val at = lines.indexWhere(_.trim == word.trim)
        withClue(s"${command.head}: ${lines.mkString("\n")}") {
          at should be > 0
          lines.drop(at).take(3).last should startWith("link\t")
        }
      judged(fx, "Physics" -> "Echo")(articles("Echo", 8, 1)*)("marks.tsv" -> stopLine("Echo"))
      before("cuts")
      judged(fx, "Physics" -> "Echo")(articles("Echo", 8, 1)*)()
      before("gaps")
      judged(fx, "Physics" -> "Echo")(articles("Echo", 1, 8)*)()
      before("wrongs", "Physics")
      judged(fx, "Physics" -> "Echo")(
        (articles("Echo", 1, 8).init :+ Made(1, 8, 81, "Echo"))*
      )()
      answer(fx, "wrongs", "Physics") should not include "say little"
  }

  "wrongs" should "tell where the wrong articles are that stay, and what was looked at" in fixture {
    fx =>
      judged(fx, "Physics" -> "Mixed", "Physics" -> "Small")(
        Made(100, 0, 0, "Physics"),
        Made(30, 6, 0, "Mixed"),
        Made(0, 3, 0, "Small")
      )()
      val text = answer(fx, "wrongs", "Physics")
      text should startWith(
        "Physics: 9 articles of its list, the undecided ones too, are clearly wrong; only links " +
          "where a way leaves the topic are looked at, and none is marked as one\n" +
          "Of the 9 left: 6 in categories of which as many articles belong as are clearly wrong, " +
          "or more; 3 only in categories of which fewer than 5 articles are judged as belonging " +
          "or clearly wrong. So no link is marked for them\n"
      )
      text should not include "no single link"
  }

  "The finders" should "tell which statements the rules lack" in fixture { fx =>
    judged(fx, "Physics" -> "Echo")(
      Made(100, 0, 0, "Physics"),
      Made(0, 100, 0, "Art"),
      Made(9, 1, 0, "Echo")
    )(
      "rules/part-stop.rq" -> ("# stop\n# reason: made up\n" +
        "?child mediawiki:isInCategory ?parent .\n?parent schema:about ?whole .\n" +
        "?child schema:about/wdt:P361 ?whole .\n")
    )
    val file = fx.kept.statementsFile(Wiki, Today)
    StatementsCopy.keep(statements(Today, StatementSource.forRules(Wiki)), file)
    Vector("leaks", "gaps", "overlaps", "cuts", "discuss")
      .map(Vector(_))
      .appended(
        Vector("wrongs", "Physics")
      )
      .foreach { command =>
        withClue(command.head) {
          answer(fx, command*): Unit
          fx.told should contain("  rules/part-stop.rq: no P361 statements: fetch them")
        }
      }
  }

  "A line with a character that is not seen" should "be withheld, with what stands there" in
    fixture { fx =>
      val hidden = "Ec\u200bho"
      val why =
        "the line is not printed: a category in it has a character that is not seen, shown here " +
          "as \\u200b, so a copy of the line would name another category; write it by hand"
      def withheld(before: String, command: String*): Unit = withClue(command.head) {
        val text = answer(fx, command*)
        offered(text).filter(_.contains("ho")) shouldBe empty
        text.replaceAll("\n +", "\n") should include(s"$before\n$why")
      }
      def articles(physics: Int, art: Int) = Vector(
        Made(100, 0, 0, "Physics"),
        Made(0, 100, 0, "Art"),
        Made(physics, art, 0, hidden)
      )
      judged(fx, "Physics" -> hidden)(articles(9, 1)*)()
      withheld("to follow it for every topic, in marks.tsv:", "gaps")
      judged(fx, "Physics" -> hidden)(articles(9, 1)*)(
        "marks.tsv" -> s"link\tstop\tCategory:Physics\tCategory:$hidden\ta person\n"
      )
      withheld("(what others gain by it was not counted):", "cuts")
      judged(fx, "Physics" -> hidden)(articles(1, 9)*)()
      withheld("(what others lose by it was not counted):", "wrongs", "Physics")
      judged(fx, "Physics" -> hidden)(
        Made(100, 0, 0, "Physics"),
        Made(20, 0, 0, hidden, "Art")
      )()
      withheld("", "overlaps")
      judged(fx, "Physics" -> hidden, "Art" -> hidden, hidden -> "Ranks")(
        Made(100, 0, 0, "Ranks")
      )("foreign.tsv" -> "Physics\tCategory:Ranks\nArt\tCategory:Ranks\n")
      withheld("", "leaks")
    }

  "gaps" should "say where its line would open what is stopped now" in fixture { fx =>
    judged(fx, "Physics" -> "Echo", "Art" -> "Physics")(
      Made(100, 0, 0, "Physics"),
      Made(0, 100, 0, "Art"),
      Made(9, 1, 0, "Echo")
    )(
      "marks.tsv" -> ("lock\tCategory:Physics\tmade up\n" +
        "link\tfollow\tCategory:Art\tCategory:Physics\tmade up\n")
    )
    val text = answer(fx, "gaps")
    text should include(
      "10  Physics > Echo: 9 belong, 0 differ between the wikis, 1 clearly wrong, 0 not judged\n" +
        "        its line would also open it where a lock or a rule stops it now:\n" +
        "          Art: 10: 1 belong, 0 differ between the wikis, 9 clearly wrong, 0 not judged\n" +
        "        no line is offered: of what it brings to Art more is clearly wrong than belongs\n"
    )
    offered(text) shouldBe empty
  }

  "leaks" should "tell the pairs apart that it could not look for" in fixture { fx =>
    judged(fx, "Physics" -> "Ranks")(Made(100, 0, 0, "Ranks"))(
      "foreign.tsv" -> "Physics\tCategory:Art\nPhysics\tCategory:Gone\n"
    )
    answer(fx, "leaks") shouldBe
      "none of the 1 foreign pair of foreign.tsv that was looked for is reached\n" +
      "1 further pair names a category that the run does not have, and was not looked for\n"
  }

  it should "say how many leaks a lock alone ends, and offer none that ends none" in fixture { fx =>
    // Both come to Ranks by Teams; Physics by Order too, and so do both after the second call.
    val links = Vector(
      "Physics" -> "Teams",
      "Art" -> "Teams",
      "Teams" -> "Ranks",
      "Physics" -> "Notions",
      "Notions" -> "Order",
      "Order" -> "Ranks"
    )
    val foreign = "foreign.tsv" -> "Physics\tCategory:Ranks\nArt\tCategory:Ranks\n"
    judged(fx, links*)(Made(100, 0, 0, "Ranks"))(foreign)
    val some = answer(fx, "leaks")
    some should include(
      "a lock on it alone ends 1 of these 2 leaks; for the other 1 the foreign category " +
        "can still be reached\n"
    )
    offered(some) shouldBe Vector(
      "lock\tCategory:Teams\t2 ways lead through it to categories foreign to 2 subjects"
    )
    judged(fx, (links :+ ("Art" -> "Notions"))*)(Made(100, 0, 0, "Ranks"))(foreign)
    val none = answer(fx, "leaks")
    offered(none) shouldBe empty
    none should include(
      "no lock is offered: alone it ends none of them: each foreign category can still be reached\n"
    )
    judged(fx, links.take(3)*)(Made(100, 0, 0, "Ranks"))(foreign)
    answer(fx, "leaks") should include("a lock on it alone ends all 2 of these leaks\n")
  }

  "discuss --wikitext" should "tell beside the table what it leaves out, and that there is none" in
    fixture { fx =>
      fx.offline("discuss", "--wikitext") shouldBe ExitStatus.Ok
      fx.stdout.toString shouldBe empty
      fx.told should contain("no link is to be discussed")
      judged(fx, "Physics" -> "Sound", "Art" -> "Physics")(
        Made(100, 0, 0, "Physics"),
        Made(9, 0, 0, "Sound")
      )("marks.tsv" -> s"link\tdiscuss\tCategory:Physics\tCategory:Sound\t$Question\n")
      fx.offline("discuss", "--wikitext", "--most", "1") shouldBe ExitStatus.Ok
      fx.stdout.toString should endWith("\n|}\n")
      fx.stdout.toString should not include "further"
      fx.told should contain(
        "the table leaves out 1 topic: --most N gives more"
      )
    }

  "discuss" should "list the links with the question and what is behind them" in fixture { fx =>
    ask(fx)
    val before = files(fx.rules)
    fx.offline("discuss") shouldBe ExitStatus.Ok
    val lines = fx.stdout.toString.linesIterator.toVector
    lines.head should startWith("1 link to discuss; it stops until the wiki has decided")
    lines should contain("An article may be behind several of these links.")
    lines.map(_.split(" {2,}").toVector) should contain allOf (
      Vector("topic", "link", "articles", "only behind", "also undecided another way") ++
        Vector("would be certain", "would be undecided", "belong", "differ", "wrong", "question"),
      Vector("Physics", "Physics > Optics", "1", "1", "0", "1", "0", "-", "-", "-", Question)
    )
    files(fx.rules) shouldBe before
  }

  private val Table =
    """{| class="wikitable sortable"
      ||+ An article may be behind several of these links
      |! Topic !! Category !! Subcategory !! Question !! Articles !! Only behind !! Also undecided another way !! Belong !! Differ !! Clearly wrong
      ||-
      |""".stripMargin
  private val Ends =
    "[[:Category:Physics|Physics]] || [[:Category:Optics|Optics]]"

  it should "write a wiki table with links and the address of the discussion" in fixture { fx =>
    ask(fx)
    fx.offline("discuss", "--wikitext") shouldBe ExitStatus.Ok
    fx.stdout.toString shouldBe Table +
      s"| [[:Category:Physics|Physics]] || $Ends || $Question || {{formatnum:1}} || " +
      "{{formatnum:1}} || {{formatnum:0}} ||  ||  ||\n|}\n"
  }

  it should "say that there is none, and of a link that nothing comes over" in fixture { fx =>
    fx.offline("discuss") shouldBe ExitStatus.Ok
    fx.stdout.toString shouldBe "no link is to be discussed\n"
    // No topic comes to Science.
    fx.write(
      Map("marks.tsv" -> s"link\tdiscuss\tCategory:Science\tCategory:Physics\t$Question\n")
    )
    fx.offline("discuss") shouldBe ExitStatus.Ok
    fx.stdout.toString.linesIterator.map(_.split(" {2,}").toVector).toVector.last.take(2) shouldBe
      Vector("nothing comes over it today", "Science > Physics")
    fx.offline("discuss", "--wikitext") shouldBe ExitStatus.Ok
    fx.stdout.toString shouldBe Table +
      "| nothing comes over it today || [[:Category:Science|Science]] || " +
      s"[[:Category:Physics|Physics]] || $Question ||  ||  ||  ||  ||  ||\n|}\n"
  }

  "wrongs" should "refuse a topic that is no subject, naming the subjects" in fixture { fx =>
    fx.write(Subjects)
    fx.offline("wrongs", "Optics") shouldBe ExitStatus.Usage
    fx.told.last shouldBe
      "Optics is no subject of subjects.tsv, and the judges judge only these: Physics"
  }

  // test, accept, reject

  private val Follow = "link | follow | Science | Physics | a field of it"
  private val FollowLine = "link\tfollow\tCategory:Science\tCategory:Physics\ta field of it\n"
  private val Idle = "lock | Lone | made up"
  private val Rule = """# stop
                       |# reason: light is another matter
                       |?child mediawiki:isInCategory ?parent .
                       |?child rdfs:label ?name .
                       |FILTER(CONTAINS(?name, "light"))
                       |""".stripMargin

  private def answered(fx: Fixture, status: ExitStatus, args: String*): Vector[String] =
    val ended = fx.offline(args.head, args.tail*)
    withClue(fx.told.mkString("\n"))(ended shouldBe status)
    fx.stdout.toString.linesIterator.toVector

  private def log(fx: Fixture): Vector[Vector[String]] =
    val file = fx.rules.resolve(Wiki).resolve("log.tsv")
    if !Files.exists(file) then Vector.empty
    else Files.readString(file).linesIterator.drop(1).map(_.split("\t", -1).toVector).toVector

  private def marks(fx: Fixture): String =
    Files.readString(fx.rules.resolve(Wiki).resolve("marks.tsv"))

  "test" should "answer first, and write nothing" in fixture { fx =>
    val before = files(fx.rules)
    val lines = answered(fx, ExitStatus.Ok, "test", Follow)
    lines.head should startWith("would be accepted: certain reach rises")
    lines should contain("entry       link follow Science > Physics")
    lines should contain("  Science > Physics: followed by link follow Science > Physics")
    files(fx.rules) shouldBe before
  }

  private val FewJudged =
    "of the certain articles that come or go only 0 of 3 are judged: the numbers say little"

  it should "say of how many articles that come or go a judge speaks" in fixture { fx =>
    fx.write(Map("subjects.tsv" -> "general\tCategory:Science\n"))
    val lines = answered(fx, ExitStatus.Ok, "test", Follow)
    lines should contain(FewJudged)
    lines should contain inOrder (
      "what the judges say of the articles that come or go, all subjects together:",
      "  certain, 3 come: 0 belong, 0 differ between the wikis, 0 clearly wrong, 3 not judged"
    )
    answered(fx, ExitStatus.Ok, "test", Follow, Idle) should
      contain(s"  link follow Science > Physics: $FewJudged")
    answered(fx, ExitStatus.Ok, "accept", Follow) should contain(FewJudged)
    log(fx).head.last should include(s"; $FewJudged | ")
  }

  private val Unknown =
    "nothing is known of it, as not all the statements that it asks for are fetched (no P31 " +
      "statements: fetch them); the numbers and links are without them"

  it should "say that nothing is known of a rule whose statements are not fetched" in fresh { fx =>
    fx.kept.keep(graph, Checking.Checked): Unit
    StatementsCopy.keep(statements(Today, Vector.empty), fx.kept.statementsFile(Wiki, Today))
    val rule = Files.writeString(
      fx.folder.resolve("class-stop.rq"),
      Rule.replace("FILTER", "?child schema:about/wdt:P31 wd:Q5 .\nFILTER")
    )
    answered(fx, ExitStatus.Ok, "test", rule.toString).head shouldBe s"no verdict: $Unknown"
    val table = answered(fx, ExitStatus.Ok, "test", rule.toString, Idle)
    row(table, "rules/class-stop.rq").slice(1, 2) shouldBe Vector("no verdict")
    table should contain(s"  rules/class-stop.rq: $Unknown")
    val before = files(fx.rules)
    answered(fx, ExitStatus.Usage, "accept", rule.toString).head shouldBe
      s"not accepted: $Unknown. To accept it all the same, say why with --reason"
    files(fx.rules).filterNot((name, _) => name.endsWith(".lock")) shouldBe before
    fx.told should contain("warning: rules/class-stop.rq: no P31 statements: fetch them")
    answered(fx, ExitStatus.Ok, "accept", rule.toString, "--reason", "so it is").head shouldBe
      s"accepted, without a verdict: $Unknown; your reason: so it is"
    log(fx).head.last should startWith(s"so it is | no verdict: $Unknown")
    answered(fx, ExitStatus.Ok, "reject", rule.toString, "--reason", "no") should
      contain(s"the numbers: no verdict: $Unknown")
  }

  it should "say that an entry gains nothing, and that it is there already" in fixture { fx =>
    answered(fx, ExitStatus.Ok, "test", Idle).head should startWith("would be left out: ")
    val held = "link | stop | Physics | Isaac Newton | other words"
    answered(fx, ExitStatus.Ok, "test", held) should
      contain("it is in marks.tsv already, with the reason: a person")
  }

  it should "show the same links each time" in fixture { fx =>
    val first = answered(fx, ExitStatus.Ok, "test", Follow)
    answered(fx, ExitStatus.Ok, "test", Follow) shouldBe first
  }

  it should "refuse what is no entry, or names what the run lacks" in fixture { fx =>
    def refused(entry: String): String =
      answered(fx, ExitStatus.Usage, "test", entry) shouldBe empty
      fx.told.last
    refused("lock") shouldBe "the entry cannot be read: a line is: lock, category, reason"
    refused("lock | Nowhere | made up") shouldBe "no category Nowhere in the run"
    refused(fx.path("none.rq")) shouldBe s"no such file: ${fx.path("none.rq")}"
    Files.writeString(fx.folder.resolve("bad.rq"), "# stop\n")
    refused(fx.path("bad.rq")) should startWith("bad.rq")
  }

  /** The cells of the table's row of the entry that is named `entry`. */
  private def row(lines: Vector[String], entry: String): Vector[String] =
    lines.find(_.startsWith(s"$entry  ")).toVector.flatMap(_.split(" {2,}"))

  it should "say in a table of several what it says of each alone, and write nothing" in fixture {
    fx =>
      fx.write(Subjects)
      Files.writeString(fx.folder.resolve("light-stop.rq"), Rule)
      val entries = Vector(
        Follow -> "link follow Science > Physics",
        fx.path("light-stop.rq") -> "rules/light-stop.rq",
        "link | follow | Physics | Isaac Newton | now it is" ->
          "link follow Physics > Isaac Newton"
      )
      val before = files(fx.rules)
      val alone = entries.map((typed, _) => answered(fx, ExitStatus.Ok, "test", typed))
      val lines = answered(fx, ExitStatus.Ok, "test" +: entries.map((typed, _) => typed)*)
      lines.head should startWith("3 entries, each tried alone against today's rulebook")
      val head = lines.indexWhere(_.startsWith("entry "))
      lines.slice(head + 2, head + 2 + entries.size).map(_.split(" {2,}").head) shouldBe
        entries.map((_, name) => name)
      entries.zip(alone).foreach { case ((_, name), one) =>
        val cells = row(lines, name)
        one.head shouldBe s"would be ${cells(1)}: ${cells(2)}"
      }
      lines should contain(
        "  link follow Physics > Isaac Newton: replaces: link stop Physics > Isaac Newton, with " +
          "the reason: a person"
      )
      files(fx.rules) shouldBe before
  }

  it should "tell two texts of one rule apart by the files they were typed as" in fixture { fx =>
    fx.write(Subjects)
    val wide = Rule.replace("light", "i")
    Vector("a" -> Rule, "b" -> wide).foreach { (name, text) =>
      Files.createDirectory(fx.folder.resolve(name))
      Files.writeString(fx.folder.resolve(name).resolve("light-stop.rq"), text)
    }
    val typed = Vector("a", "b").map(name => fx.path(s"$name/light-stop.rq"))
    val lines = answered(fx, ExitStatus.Ok, ("test" +: typed)*)
    typed.foreach(name => row(lines, name) should not be empty)
    row(lines, "rules/light-stop.rq") shouldBe empty
    // One file typed twice is one entry.
    val twice = answered(fx, ExitStatus.Ok, "test", typed.head, typed.head)
    row(twice, "rules/light-stop.rq") should not be empty
  }

  it should "try all entries of the rulebook in its order, and say what cannot be tried" in fixture {
    fx =>
      val before = files(fx.rules)
      val lines = answered(fx, ExitStatus.Ok, "test", "--all")
      lines.head should startWith("3 entries, each tried alone")
      row(lines, "rules/name-follow.rq").take(2).last should not be empty
      row(lines, "lock Gone").drop(1) shouldBe Vector("not tried", "no category Gone in the run")
      lines
        .filter(line => line.startsWith("rules/") || line.startsWith("l"))
        .map(_.take(9)) shouldBe
        Vector("rules/nam", "lock Gone", "link stop")
      files(fx.rules) shouldBe before
  }

  it should "say of several which the rulebook forbids, and name one that is wrong" in fixture {
    fx =>
      val avoid = "avoid\tP279\tleads astray\n"
      fx.write(Map("marks.tsv" -> s"${book("marks.tsv")}$avoid"))
      val rule = Rule.replace("FILTER", "?child schema:about/wdt:P301/wdt:P279 wd:Q1 .\nFILTER")
      Files.writeString(fx.folder.resolve("light-stop.rq"), rule)
      val lines = answered(fx, ExitStatus.Ok, "test", Idle, fx.path("light-stop.rq"))
      row(lines, "rules/light-stop.rq").slice(1, 3).mkString(": ") should
        startWith("refused: the rulebook's own lines forbid it: ")
      answered(fx, ExitStatus.Usage, "test", Idle, "lock | Nowhere | made up") shouldBe empty
      fx.told.last shouldBe "no category Nowhere in the run"
  }

  "accept" should "add a mark to its file and a line to the log" in fixture { fx =>
    fx.write(Map("subjects.tsv" -> "general\tCategory:Science\n"))
    val before = marks(fx)
    val lines = answered(fx, ExitStatus.Ok, "accept", Follow)
    lines.head should startWith("accepted: certain reach rises")
    lines should contain("written: marks.tsv, and a line in log.tsv")
    marks(fx) shouldBe before + FollowLine
    val row = log(fx).head
    row.take(5) should contain theSameElementsInOrderAs
      Vector("20261224", "20261201", row(2), "accepted", "link follow Science > Physics")
    row(2) should fullyMatch regex "[0-9a-f]{12}"
    row.last should endWith("| links: Science > Physics +3")
    // It is there now: only the log gets a line, and its first one stays.
    val again = answered(fx, ExitStatus.Ok, "accept", Follow)
    again should contain("it was in marks.tsv already: only a line in log.tsv is written")
    marks(fx) shouldBe before + FollowLine
    log(fx) should have size 2
    log(fx).head shouldBe row
  }

  it should "copy a rule to the rulebook, and log it by its name there" in fixture { fx =>
    Files.writeString(fx.folder.resolve("light-stop.rq"), Rule)
    val path = fx.path("light-stop.rq")
    answered(fx, ExitStatus.Ok, "accept", path, "--reason", "it is so")
    Files.readString(fx.rules.resolve(Wiki).resolve("rules/light-stop.rq")) shouldBe Rule
    log(fx).head(4) shouldBe "rules/light-stop.rq"
    log(fx).flatten.mkString should not include fx.folder.toString
  }

  it should "refuse what the numbers refuse, whatever the reason" in fixture { fx =>
    fx.write(Map("subjects.tsv" -> "general\tCategory:Physics\ngeneral\tCategory:Science\n"))
    val before = files(fx.rules)
    val args = Vector("accept", Follow, "--reason", "all the same")
    val lines = answered(fx, ExitStatus.Usage, args*)
    lines.head should startWith("not accepted: the numbers refuse it: Physics lies inside Science")
    fx.told.last shouldBe "nothing is written"
    files(fx.rules) shouldBe before
  }

  it should "refuse what the rulebook's own lines forbid" in fixture { fx =>
    fx.write(Map("marks.tsv" -> "avoid\tP31\tmade up\n"))
    Files.writeString(
      fx.folder.resolve("class-stop.rq"),
      "# stop\n# reason: made up\n?child mediawiki:isInCategory ?parent .\n" +
        "?child schema:about/wdt:P31 wd:Q5 .\n"
    )
    val before = files(fx.rules)
    val lines = answered(fx, ExitStatus.Usage, "accept", fx.path("class-stop.rq"))
    lines.head should startWith("not accepted: the rulebook's own lines forbid it: ")
    files(fx.rules) shouldBe before
    // Two rules that use what is avoided are one answer.
    val rule = Files.readString(fx.folder.resolve("class-stop.rq"))
    fx.write(
      Map("marks.tsv" -> "", "rules/class-stop.rq" -> rule, "rules/kind-stop.rq" -> rule)
    )
    answered(fx, ExitStatus.Usage, "accept", "avoid | P31 | made up").head should endWith(
      "forbid it: P31 is avoided: made up"
    )
  }

  it should "write neither file when one of them cannot be written" in fixture { fx =>
    val folder = fx.rules.resolve(Wiki)
    Files.createDirectory(folder.resolve("log.tsv"))
    val before = marks(fx)
    answered(fx, ExitStatus.Failed, "accept", Follow)
    marks(fx) shouldBe before
    Files.delete(folder.resolve("log.tsv"))
    // The rule's own folder takes files, the log's does not; the lock is there from an earlier run.
    Files.writeString(folder.resolve(".lock"), "")
    Files.writeString(fx.folder.resolve("light-stop.rq"), Rule)
    Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("r-xr-xr-x"))
    try
      assume(!Files.isWritable(folder), "this account writes anywhere")
      val path = fx.path("light-stop.rq")
      answered(fx, ExitStatus.Failed, "accept", path, "--reason", "it is so")
      fx.told.last should startWith("nothing is written: ")
      fx.told.last should endWith("the files are as they were")
    finally Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwx------"))
    names(folder.resolve("rules")) shouldBe Vector("name-follow.rq")
    log(fx) shouldBe empty
  }

  it should "leave a log that it cannot read alone" in fixture { fx =>
    fx.write(Map("log.tsv" -> "something else\n"))
    answered(fx, ExitStatus.Usage, "accept", Follow)
    fx.told.head should startWith("nothing is written: ")
    fx.told.last should startWith("log.tsv: the header has no date column")
    marks(fx) should not include "Science"
    // A test needs the log only for what was rejected before.
    answered(fx, ExitStatus.Ok, "test", Follow).head should startWith("would be accepted: ")
    fx.told.mkString("\n") should include("warning: log.tsv cannot be read")
    Files.write(bookOf(fx).resolve("log.tsv"), Array(0xff.toByte, 0xfe.toByte))
    answered(fx, ExitStatus.Failed, "accept", Follow)
    fx.told.last should startWith("nothing is written: log.tsv could not be read")
    answered(fx, ExitStatus.Ok, "test", Follow)
  }

  private def bookOf(fx: Fixture): Path = fx.rules.resolve(Wiki)

  private val Newton = "link | follow | Physics | Isaac Newton | he is physics"

  it should "tell the opposite mark it replaces, and take it only with a reason" in fixture { fx =>
    val old = "link stop Physics > Isaac Newton, with the reason: a person"
    val before = files(fx.rules)
    answered(fx, ExitStatus.Ok, "test", Newton) should contain(s"replaces: $old")
    val barred = answered(fx, ExitStatus.Usage, "accept", Newton)
    barred.head should startWith("not accepted: ")
    barred.head should include(s"it replaces $old")
    barred.head should include("--reason")
    files(fx.rules) shouldBe before
    val lines = answered(fx, ExitStatus.Ok, "accept", Newton, "--reason", "so it is")
    lines should contain(s"replaced: $old")
    lines.mkString("\n") should not include "replaces"
    lines should contain("no other entry says the opposite of one of its links")
    lines should contain(
      "it speaks of 1 link and decides 1 of them, 1 of which nothing else decides"
    )
    marks(fx) shouldBe "lock\tCategory:Gone\tmade up\n" +
      "link\tfollow\tCategory:Physics\tCategory:Isaac Newton\the is physics\n"
    log(fx).head.last should startWith(s"so it is | replaced: $old | ")
  }

  it should "tell the share with another ceiling that it replaces" in fixture { fx =>
    fx.write(
      Map(
        "subjects.tsv" -> "general\tCategory:Physics\ngeneral\tCategory:Lone\n",
        "marks.tsv" -> "share\tCategory:Physics\tCategory:Lone\t15%\tclose\n"
      )
    )
    val typed = "share | Lone | Physics | 20% | closer"
    answered(fx, ExitStatus.Usage, "accept", typed).head should
      include("it replaces share Lone, Physics 15%, with the reason: close")
    answered(fx, ExitStatus.Ok, "accept", typed, "--reason", "it is more")
    marks(fx) shouldBe "share\tCategory:Lone\tCategory:Physics\t20%\tcloser\n"
    log(fx).head(4) shouldBe "share Lone, Physics 20%"
    // The same pair in the other order is the same line.
    val turned = "share | Physics | Lone | 20% | closer"
    answered(fx, ExitStatus.Ok, "accept", turned) should
      contain("it was in marks.tsv already: only a line in log.tsv is written")
  }

  it should "tell the rule that it replaces, and not as if that still stood" in fixture { fx =>
    fx.write(Map("rules/light-stop.rq" -> Rule))
    val file = fx.folder.resolve("light-stop.rq")
    Files.writeString(file, Rule.replace("another matter", "no topic"))
    val old = "the text of rules/light-stop.rq, with the reason: light is another matter"
    answered(fx, ExitStatus.Ok, "test", file.toString) should contain(s"replaces: $old")
    answered(fx, ExitStatus.Usage, "accept", file.toString).head should include(old)
    val lines =
      answered(fx, ExitStatus.Ok, "accept", file.toString, "--reason", "better words")
    lines should contain(s"replaced: $old")
    lines.mkString("\n") should not include "has another text"
    log(fx).head.last should include(s"replaced: $old")
    Files.readString(bookOf(fx).resolve("rules/light-stop.rq")) shouldBe Files.readString(file)
  }

  private val Neither = "the numbers are of the rulebook without either text and with this one"

  it should "say that the numbers of a rule do not compare it with its other text" in fixture {
    fx =>
      fx.write(Map("rules/light-stop.rq" -> Rule))
      val file = fx.folder.resolve("light-stop.rq")
      Files.writeString(file, Rule.replace("another matter", "no topic"))
      val told = s"$Neither; to compare the two, use diff"
      answered(fx, ExitStatus.Ok, "test", file.toString) should contain(told)
      answered(fx, ExitStatus.Ok, "test", file.toString, Idle) should
        contain(s"  rules/light-stop.rq: $told")
      answered(fx, ExitStatus.Ok, "reject", file.toString, "--reason", "made up") should contain(
        told
      )
      log(fx).last.last should startWith(s"made up | $Neither | ")
      answered(fx, ExitStatus.Ok, "accept", file.toString, "--reason", "better") should contain(
        told
      )
      log(fx).last.last should include(s"; it is now rejected/light-stop.rq | $Neither | ")
  }

  it should "keep the text of a rule that it replaces, as reject keeps one" in fixture { fx =>
    fx.write(Map("rules/light-stop.rq" -> Rule))
    val file = fx.folder.resolve("light-stop.rq")
    def accepted(text: String): Vector[String] =
      Files.writeString(file, text)
      answered(fx, ExitStatus.Ok, "accept", file.toString, "--reason", "better words")
    val second = Rule.replace("another matter", "no topic")
    accepted(second) should contain(
      "written: rules/light-stop.rq, and a line in log.tsv; the text that was there is now " +
        "rejected/light-stop.rq, which no command reads"
    )
    log(fx).head.last should include("; it is now rejected/light-stop.rq | ")
    val kept = bookOf(fx).resolve("rejected")
    Files.readString(kept.resolve("light-stop.rq")) shouldBe Rule
    // What is there already is never written over.
    accepted(Rule)
    names(kept) shouldBe Vector("light-stop-20261224.rq", "light-stop.rq")
    Files.readString(kept.resolve("light-stop-20261224.rq")) shouldBe second
    // The same text again replaces nothing.
    accepted(Rule)
    names(kept) should have size 2
  }

  it should "need a reason for what the numbers would leave out" in fixture { fx =>
    val before = files(fx.rules)
    val barred = answered(fx, ExitStatus.Usage, "accept", Idle)
    barred.head should startWith("not accepted: the numbers would leave it out: ")
    barred.head should include("--reason")
    files(fx.rules) shouldBe before
    answered(fx, ExitStatus.Ok, "accept", Idle, "--reason", "it is no topic").head should
      startWith("accepted, though by the numbers it would be left out: ")
    log(fx).head.last should startWith("it is no topic | by the numbers it would be left out: ")
  }

  it should "take a category with a character that is not seen, as it is" in fixture { fx =>
    val hidden = "Ray\u200bs"
    val made = FiledGraph(
      Wiki,
      graph.date,
      Vector(Filed("Science", None), Filed(hidden, None)),
      Vector("Science" -> hidden),
      Vector.empty
    )
    fx.kept.keep(made.graph, Checking.Checked): Unit
    fx.write(Map("marks.tsv" -> "", "rules/name-follow.rq" -> Rule))
    val typed = s"lock | $hidden | made up"
    answered(fx, ExitStatus.Ok, "test", typed) should contain("entry       lock Ray\\u200bs")
    answered(fx, ExitStatus.Ok, "accept", typed, "--reason", "so it is")
    marks(fx) shouldBe s"lock\tCategory:$hidden\tmade up\n"
    // The escape that is shown names another category.
    answered(fx, ExitStatus.Usage, "test", "lock | Ray\\u200bs | made up") shouldBe empty
    fx.told.last shouldBe "no category Ray\\u200bs in the run"
    answered(fx, ExitStatus.Ok, "reject", typed, "--reason", "it is not")
    marks(fx) shouldBe empty
  }

  it should "take a title with an apostrophe, and refuse a tab or a bar in a reason" in fixture {
    fx =>
      val odd = "Newton's_\"$HOME\""
      val made = FiledGraph(
        Wiki,
        graph.date,
        Vector(Filed("Science", None), Filed(odd, None)),
        Vector("Science" -> odd),
        Vector.empty
      )
      fx.kept.keep(made.graph, Checking.Checked): Unit
      fx.write(Map("marks.tsv" -> "", "rules/name-follow.rq" -> Rule))
      val title = CategoryName(odd).value
      val why = Vector("--reason", "it isn't one of these")
      answered(fx, ExitStatus.Ok, Vector("accept", s"lock\t$title\tisn't physics") ++ why*)
      marks(fx) shouldBe s"lock\tCategory:$title\tisn't physics\n"
      log(fx).head(4) shouldBe s"lock $title"
      log(fx).head.last should startWith("it isn't one of these | ")
      answered(fx, ExitStatus.Usage, "accept", Idle, "--reason", "one\ttwo") shouldBe empty
    Vector("lock\tScience\tone\ttwo", "lock | Science | one | two").foreach { typed =>
      answered(fx, ExitStatus.Usage, "accept", typed) shouldBe empty
      fx.told.last shouldBe "the entry cannot be read: a line is: lock, category, reason"
    }
    answered(
      fx,
      ExitStatus.Usage,
      "accept",
      "lock | Science | one\nlock | Science | two"
    ) shouldBe
      empty
    log(fx) should have size 1
  }

  it should "take what the numbers cannot judge by its own reason" in fixture { fx =>
    val lines = answered(fx, ExitStatus.Ok, "accept", "avoid | P31 | too vague")
    lines.head should startWith("accepted, without a verdict, since it decides no link: ")
    val reason = log(fx).head.last
    reason should startWith("too vague | no verdict, since it decides no link: ")
    reason should not include "numbers"
  }

  it should "tell that a reason is not taken when the mark is there with another" in fixture { fx =>
    val held = "link | stop | Physics | Isaac Newton | other words"
    val told = "the mark keeps its reason, a person; the one typed is not taken: other words"
    answered(fx, ExitStatus.Ok, "test", held) should contain(told)
    answered(fx, ExitStatus.Ok, "accept", held, "--reason", "so it is") should contain(told)
  }

  it should "keep what others wrote into the log meanwhile" in fixture { fx =>
    // Another person's line, by a command that had the lock and gave it back.
    fx.meanwhile = Some { () =>
      answered(fx, ExitStatus.Ok, "reject", Idle, "--reason", "it is one"): Unit
    }
    answered(fx, ExitStatus.Ok, "accept", Follow)
    log(fx).map(_(3)) shouldBe Vector("rejected", "accepted")
    // A line taken away is a change that cannot be added to.
    fx.meanwhile = Some(() => Files.delete(bookOf(fx).resolve("log.tsv")))
    answered(fx, ExitStatus.Usage, "accept", Follow)
    fx.told.last should startWith("nothing is written: log.tsv was changed meanwhile")
    log(fx) shouldBe empty
  }

  it should "refuse a rulebook that another accept changed meanwhile" in fixture { fx =>
    fx.meanwhile = Some { () =>
      answered(fx, ExitStatus.Ok, "accept", Idle, "--reason", "it is no topic"): Unit
    }
    answered(fx, ExitStatus.Usage, "accept", Follow)
    fx.told.last should startWith("nothing is written: the rulebook was changed meanwhile")
    marks(fx) should include("lock\tCategory:Lone")
    marks(fx) should not include "Science"
    log(fx) should have size 1
  }

  it should "write no rule through a link to another file, nor does reject" in fixture { fx =>
    fx.write(Map("rules/other-stop.rq" -> Rule))
    val own = bookOf(fx).resolve("rules")
    Files.createSymbolicLink(own.resolve("light-stop.rq"), own.resolve("other-stop.rq"))
    val before = files(fx.rules)
    val typed = Files.writeString(fx.folder.resolve("light-stop.rq"), Rule + "# otherwise\n")
    def refused(command: String, file: Path): Unit =
      answered(fx, ExitStatus.Usage, command, file.toString, "--reason", "made up")
      fx.told.last shouldBe "nothing is written: rules/light-stop.rq is a link, and the file that " +
        "it leads to would be changed; put a file in its place first"
      files(fx.rules) shouldBe before
      Files.isSymbolicLink(own.resolve("light-stop.rq")) shouldBe true: Unit
    refused("accept", typed)
    refused("reject", own.resolve("light-stop.rq"))
  }

  it should "write no rule that another rule's file leads to" in fixture { fx =>
    fx.write(Map("rules/light-stop.rq" -> Rule))
    val own = bookOf(fx).resolve("rules")
    Files.createSymbolicLink(own.resolve("other-stop.rq"), own.resolve("light-stop.rq"))
    val before = files(fx.rules)
    val typed = Files.writeString(fx.folder.resolve("light-stop.rq"), Rule + "# otherwise\n")
    answered(fx, ExitStatus.Usage, "accept", typed.toString, "--reason", "made up")
    fx.told.last shouldBe
      "nothing is written: the rulebook would differ by more than the entry, or not by it"
    files(fx.rules) shouldBe before
  }

  it should "leave a read-only file alone, and keep the permissions of others" in fixture { fx =>
    val file = bookOf(fx).resolve("marks.tsv")
    val before = marks(fx)
    val read = PosixFilePermissions.fromString("r--r--r--")
    Files.setPosixFilePermissions(file, read)
    assume(!Files.isWritable(file), "this account writes anywhere")
    answered(fx, ExitStatus.Failed, "accept", Follow)
    fx.told.last should startWith("nothing is written: ")
    fx.told.last should include("read-only")
    (marks(fx), Files.getPosixFilePermissions(file)) shouldBe ((before, read))
    log(fx) shouldBe empty
    val shared = PosixFilePermissions.fromString("rw-rw----")
    Files.setPosixFilePermissions(file, shared)
    answered(fx, ExitStatus.Ok, "accept", Follow)
    Files.getPosixFilePermissions(file) shouldBe shared
  }

  private val Ask = s"link | discuss | Physics | Optics | $Question"

  "A link to discuss" should "be tried without a verdict, and show what comes behind it" in fixture {
    fx =>
      fx.write(Map("subjects.tsv" -> "general\tPhysics\n"))
      val before = files(fx.rules)
      val lines = answered(fx, ExitStatus.Ok, "test", Ask)
      lines.head shouldBe "no verdict: the numbers cannot judge a question of scope, so they " +
        "neither take it nor refuse it"
      lines should contain("what is behind it, by subject:")
      lines.map(_.trim.split(" {2,}").toVector) should contain(
        Vector("Physics", "1", "1", "0", "1", "0", "-", "-", "-")
      )
      files(fx.rules) shouldBe before
  }

  it should "be accepted with its question, and later be decided with a reason" in fixture { fx =>
    fx.write(Map("subjects.tsv" -> "general\tPhysics\n"))
    answered(fx, ExitStatus.Usage, "accept", "link | discuss | Physics | Optics |") shouldBe empty
    fx.told.last shouldBe "the entry cannot be read: no question to discuss"
    val lines = answered(fx, ExitStatus.Ok, "accept", Ask)
    lines.head should startWith("accepted as a question, without a verdict")
    marks(fx) should endWith(AskLine)
    log(fx).head(4) shouldBe "link discuss Physics > Optics"
    log(fx).head.last should startWith(s"$Question | no verdict: ")
    // The decision takes its place, and the log keeps both.
    val follow = "link | follow | Physics | Optics | decided: https://example.org/talk"
    answered(fx, ExitStatus.Usage, "accept", follow).head should
      include("it replaces link discuss Physics > Optics, with the reason: " + Question)
    val decided = answered(fx, ExitStatus.Ok, "accept", follow, "--reason", "it was discussed")
    decided should contain("articles behind links to discuss, not judged on either side: Physics 1")
    decided.mkString("\n") should include(
      "not to be compared with those of a rulebook without links to discuss"
    )
    decided should contain(
      "of those that come or go, behind links to discuss and so not judged: Physics 1"
    )
    marks(fx) should not include "discuss"
    log(fx).last.last should startWith(
      s"it was discussed | replaced: link discuss Physics > Optics, with the reason: $Question"
    )
  }

  "reject" should "take the entry out when it is there, whatever its reason" in fixture { fx =>
    val stop = "link | stop | Physics | Isaac Newton | other words"
    val lines = answered(fx, ExitStatus.Ok, "reject", stop, "--reason", "Newton is physics")
    lines.head shouldBe "rejected: Newton is physics"
    lines should contain("taken out of marks.tsv, and a line in log.tsv is written")
    marks(fx) shouldBe "lock\tCategory:Gone\tmade up\n"
    log(fx).head(3) shouldBe "rejected"
    log(fx).head.last should startWith(
      "Newton is physics | taken out: link stop Physics > Isaac Newton, with the reason: a person | "
    )
  }

  it should "keep the file of a rule in a folder that is not read" in fixture { fx =>
    val rules = bookOf(fx).resolve("rules")
    val own = rules.resolve("name-follow.rq")
    val text = Files.readString(own)
    def rejected(): Vector[String] =
      answered(fx, ExitStatus.Ok, "reject", own.toString, "--reason", "made up")
    rejected() should contain(
      "taken out: rules/name-follow.rq is now rejected/name-follow.rq, which no command reads, and " +
        "a line in log.tsv is written"
    )
    names(rules) shouldBe empty
    log(fx).head.last should include("| taken out: it is now rejected/name-follow.rq")
    // What is there already is never written over.
    Files.writeString(own, text + "# again\n")
    rejected()
    Files.writeString(own, text)
    rejected()
    val kept = bookOf(fx).resolve("rejected")
    names(kept) shouldBe Vector(
      "name-follow-20261224-2.rq",
      "name-follow-20261224.rq",
      "name-follow.rq"
    )
    Files.readString(kept.resolve("name-follow.rq")) shouldBe text
    Files.readString(kept.resolve("name-follow-20261224.rq")) should endWith("# again\n")
    // An own copy elsewhere is not touched.
    answered(fx, ExitStatus.Ok, "status").mkString should not include "rejected"
  }

  it should "take out a mark whose line has a CR inside" in fixture { fx =>
    fx.write(Map("marks.tsv" -> "# own\nlock\tCategory:Lone\tmade\r up\n"))
    val lines = answered(fx, ExitStatus.Ok, "reject", Idle, "--reason", "it is a topic")
    lines should contain("taken out of marks.tsv, and a line in log.tsv is written")
    marks(fx) shouldBe "# own\n"
  }

  it should "say that a rule selects no link" in fixture { fx =>
    val none = fx.folder.resolve("none-stop.rq")
    Files.writeString(none, Rule.replace("\"light\"", "\"nowhere\""))
    answered(fx, ExitStatus.Ok, "test", none.toString) should contain("it speaks of no link")
  }

  it should "leave the rulebook alone when the entry is not there" in fixture { fx =>
    val before = files(fx.rules)
    val lines = answered(fx, ExitStatus.Ok, "reject", Follow, "--reason", "too wide")
    lines should contain("it was not in the rulebook: only a line in log.tsv is written")
    files(fx.rules).filterNot((name, _) => name.endsWith("log.tsv")) shouldBe before
    // From now on a test begins with that.
    val tested = answered(fx, ExitStatus.Ok, "test", Follow)
    tested.head should startWith("rejected before, on 20261224, with the run 20261201: too wide")
    tested(1) should startWith("would be accepted: ")
  }

  it should "say that an entry was not tried when the run lacks what it names" in fixture { fx =>
    val gone = "lock | Gone | made up"
    val lines = answered(fx, ExitStatus.Ok, "reject", gone, "--reason", "it is gone")
    lines should contain("not tried: no category Gone in the run")
    lines.mkString("\n") should not include "the numbers"
    marks(fx) should not include "Gone"
    log(fx).head.last shouldBe "it is gone | taken out: lock Gone, with the reason: made up | " +
      "not tried: no category Gone in the run"
  }

  it should "log a rule that a killed command moved already, by its file there" in fixture { fx =>
    val rules = bookOf(fx).resolve("rules")
    val moved = Files.createDirectory(bookOf(fx).resolve("rejected")).resolve("name-follow.rq")
    Files.move(rules.resolve("name-follow.rq"), moved)
    answered(
      fx,
      ExitStatus.Usage,
      "reject",
      rules.resolve("name-follow.rq").toString,
      "--reason",
      "x"
    )
    val lines = answered(fx, ExitStatus.Ok, "reject", moved.toString, "--reason", "made up")
    lines should contain("it was not in the rulebook: only a line in log.tsv is written")
    log(fx).head.slice(3, 5) shouldBe Vector("rejected", "rules/name-follow.rq")
    names(bookOf(fx).resolve("rejected")) shouldBe Vector("name-follow.rq")
  }

  it should "write nothing, not for a moment, when an except line names the entry" in fixture {
    fx =>
      val lines = "topic\tCategory:Science\nexcept\tname-follow\tmade up\nexcept\tGone\tits own\n"
      fx.write(Map("topics/science.tsv" -> lines))
      val own = bookOf(fx)
      val before = files(fx.rules)
      def refused(entry: String, line: String): Unit =
        answered(fx, ExitStatus.Usage, "reject", entry, "--reason", "made up") shouldBe empty
        fx.told.takeRight(2).toVector shouldBe Vector(
          "nothing is written: an except line names the entry; take that line out first",
          line
        )
        files(fx.rules) shouldBe before
        names(own) should contain noneOf (".lock", "rejected")
      def both(): Unit =
        refused(
          own.resolve("rules/name-follow.rq").toString,
          "topics/science.tsv:2: except name-follow, made up"
        )
        refused("lock | Gone | made up", "topics/science.tsv:3: except Gone, its own")
      both()
      // Nothing is tried to be written: a folder that takes nothing gives the same answer.
      val folders = Vector(own, own.resolve("rules"))
      try
        folders.foreach(
          Files.setPosixFilePermissions(_, PosixFilePermissions.fromString("r-xr-xr-x"))
        )
        both()
      finally
        folders.foreach(
          Files.setPosixFilePermissions(_, PosixFilePermissions.fromString("rwx------"))
        )
  }

  // diff

  /** Two rule files, one for light and one for all of physics below it, outside the rulebook. */
  private def twoRules(fx: Fixture): Vector[String] =
    Files.writeString(fx.folder.resolve("light.rq"), Rule)
    Files.writeString(fx.folder.resolve("wide.rq"), Rule.replace("\"light\"", "\"t\""))
    Vector(fx.path("light.rq"), fx.path("wide.rq"))

  "diff" should "tell the links that only one of two rules selects, and write nothing" in fixture {
    fx =>
      val rules = twoRules(fx)
      val before = files(fx.rules)
      val lines = answered(fx, ExitStatus.Ok, "diff" +: rules*)
      lines.head shouldBe
        "A selects no link that B does not, and B selects 2 links that A does not; both select 1"
      lines should contain inOrder (s"A  ${rules.head}", s"B  ${rules.last}")
      lines should contain inOrder (
        "only in B, 2 links:",
        "  Physics > Optics: now undecided",
        "  Physics > Isaac Newton: now stopped by link stop Physics > Isaac Newton"
      )
      files(fx.rules) shouldBe before
  }

  it should "count what it leaves out" in fixture { fx =>
    val lines = answered(fx, ExitStatus.Ok, ("diff" +: twoRules(fx)) ++ Vector("--most", "1")*)
    lines should contain("only in B, 1 of 2 links, drawn at random and the same each time:")
  }

  it should "say so when there is no difference" in fixture { fx =>
    answered(fx, ExitStatus.Ok, "diff", "now", "now").head shouldBe
      "A and B say the same: every link, every list and every line"
    val rule = twoRules(fx).head
    answered(fx, ExitStatus.Ok, "diff", rule, rule).head shouldBe
      "A and B select the same links: 1 link"
  }

  it should "compare the rulebook with another, or with a rule in it" in fixture { fx =>
    val other = fx.folder.resolve("other")
    Files.createDirectories(other)
    Files.copy(fx.rules.resolve(Wiki).resolve("wiki.tsv"), other.resolve("wiki.tsv"))
    val lines = answered(fx, ExitStatus.Ok, "diff", "now", other.toString)
    // The rule and the link are gone, and the file of Physics with its two lines.
    lines.head shouldBe "A and B decide 2 links otherwise; the list of 1 subject differs; " +
      "6 lines are only in A"
    lines should contain("stopped in A and not in B, 1 link:")
    lines should contain(
      "  Physics > Isaac Newton: stopped by link stop Physics > Isaac Newton in A, undecided in B"
    )
    val ruled = answered(fx, ExitStatus.Ok, "diff", "now", twoRules(fx).last, "--blame")
    ruled.head shouldBe "A and B decide 2 links otherwise; the list of 1 subject differs; " +
      "1 line is only in B"
    ruled should contain("  rules/wide.rq, a rule: light is another matter")
    ruled should contain("stopped in B and not in A, 2 links:")
    ruled should contain("the links behind what comes and goes from A to B, all subjects together:")
  }

  /** The rulebook's copy with some files otherwise, compared with it. */
  private def against(fx: Fixture, files: Map[String, String], args: String*): Vector[String] =
    val other = fx.folder.resolve("other")
    (book ++ files).foreach { (name, text) =>
      val file = other.resolve(name)
      Files.createDirectories(file.getParent)
      Files.writeString(file, text)
    }
    answered(fx, ExitStatus.Ok, (Vector("diff", "now", other.toString) ++ args)*)

  it should "tell what the file of a topic changes that is no subject" in fixture { fx =>
    val topic = "topic\tCategory:Physics\nexcept\tname-follow\tnot so\n"
    val lines = against(fx, Map("topics/physics.tsv" -> topic))
    lines.head shouldBe "A and B decide no link otherwise, and 1 link for a single subject; the " +
      "list of 1 subject differs; 2 lines are only in A, and 1 only in B"
    lines should contain("for a single subject, 1 link:")
    lines should contain("  topic Physics: except name-follow, not so")
  }

  it should "tell the lists that a line changes and no link" in fixture { fx =>
    val topic = "topic\tCategory:Physics\ninside\tP641\tQ2\ta game of physics\n"
    val lines = against(fx, Map("topics/physics.tsv" -> topic), "--blame")
    lines.head shouldBe "A and B decide every link alike; the list of 1 subject differs; 1 line " +
      "is only in A"
    lines should contain inOrder ("only in A, 1 line:", "  topic Physics: outside P641 Q1, a game")
    // Atom, Light ray and Quantum chess, and in B also Chess.
    lines.filter(_.startsWith("Physics ")).map(_.split(" +").toVector) shouldBe
      Vector(Vector("Physics", "4", "+1", "0", "5", "+1", "0"))
    lines should contain("no link is behind it: lines of the topics' files are")
    lines.mkString("\n") should not include "no list"
  }

  it should "tell of each side what it names and the run lacks, unless the other does too" in fixture {
    fx =>
      val typed = "lock\tCategory:Nowhere\tmade up\n"
      against(fx, Map("marks.tsv" -> (book("marks.tsv") + typed)))
      val other = fx.path("other")
      fx.told.filter(_.contains("no category")) shouldBe
        Vector(s"warning: $other: marks.tsv:3: no category Nowhere in the run")
      answered(fx, ExitStatus.Ok, "diff", other, "now"): Unit
      fx.told.filter(_.contains("no category")) shouldBe
        Vector(s"warning: $other: marks.tsv:3: no category Nowhere in the run")
  }

  it should "name the lines that change neither a link nor a list" in fixture { fx =>
    val lines = against(
      fx,
      Map(
        "subjects.tsv" -> "general\tCategory:Physics\nlocal\tCategory:Lone\nmain\tCategory:Lone\n",
        "marks.tsv" -> (book("marks.tsv") + "share\tCategory:Physics\tCategory:Lone\t5%\tclose\n" +
          "nested\tCategory:Optics\tCategory:Physics\ta part\navoid\tP47\tnear\n"),
        "foreign.tsv" -> "Category:Physics\tCategory:Lone\n",
        "concepts.tsv" -> "lock\tQ5\tvague\ntopic\tCategory:Physics\tin\tQ7\tso it is\n",
        "wiki.tsv" -> book("wiki.tsv").replace("Category:Science", "Category:Lone")
      )
    )
    lines.head shouldBe "A and B decide every link alike; 1 line is only in A, and 10 only in B"
    lines should contain inOrder ("only in A, 1 line:", "  wiki.tsv: root Science")
    lines should contain inOrder (
      "only in B, 10 lines:",
      "  wiki.tsv: root Lone",
      "  share Lone, Physics 5%: close",
      "  nested Optics in Physics: a part",
      "  avoid P47: near",
      "  general subject Physics",
      "  local subject Lone",
      "  main subject Lone",
      "  foreign to Physics: Lone",
      "  concept lock Q5: vague",
      "  concept of Physics: in Q7: so it is"
    )
  }

  it should "refuse what is neither a rule, a rulebook nor now" in fixture { fx =>
    answered(fx, ExitStatus.Usage, "diff", "now", fx.path("none"))
    fx.told.last should startWith(s"no such folder: ${fx.path("none")}")
  }

  "An output that is closed" should "be told as such" in fixture { fx =>
    fx.closed = true
    fx.offline("status") shouldBe ExitStatus.Failed
    fx.told.toVector shouldBe Vector("the output was not written whole")
  }

  "The streams" should "write UTF-8 whatever the machine's encoding" in {
    val bytes = ByteArrayOutputStream()
    val out = Main.utf8(bytes)
    out.print("Фізика")
    out.flush()
    bytes.toByteArray shouldBe "Фізика".getBytes(UTF_8)
  }

  "The help" should "be told and end well, and a wrong line as a usage error" in fixture { fx =>
    fx.run(noNetwork, "--help") shouldBe ExitStatus.Ok
    fx.run(noNetwork, "status") shouldBe ExitStatus.Usage
    fx.told.mkString should include("--wiki")
  }
