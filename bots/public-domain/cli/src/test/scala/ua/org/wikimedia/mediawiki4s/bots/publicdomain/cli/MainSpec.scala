package ua.org.wikimedia.mediawiki4s.bots.publicdomain.cli

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.Comparator

import scala.collection.mutable.ArrayBuffer
import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.BackendStub
import sttp.client4.{Backend, UriContext}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.bots.publicdomain.*
import ua.org.wikimedia.mediawiki4s.cli.ExitStatus
import ua.org.wikimedia.mediawiki4s.dumps.Http
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.pageviews.PageviewsApi
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.item.TimePrecision
import ua.org.wikimedia.mediawiki4s.{UserAgent, Wiki}

/** The command line run without the network, over made-up runs of the list of 2027. */
class MainSpec extends AnyFlatSpec with Matchers:

  private val Contact = "Example/1.0 (https://example.org)"
  private val Made = Instant.parse("2027-01-02T03:04:05Z")
  private val Files6 =
    Vector("commons.tsv", "list.wiki", "press.md", "review.tsv", "review.wiki", "wikisource.tsv")

  private def item(number: Int): EntityId = EntityId.parse(s"Q$number").get

  private val Author = Person(
    item = item(101),
    labels = Map("uk" -> "Приклад Перший"),
    description = None,
    names = Vector("Приклад Перший"),
    article = Some(PageTitle("Приклад Перший")),
    wikisource = None,
    born = Some(1901),
    died = Vector(DeathDate(1956, TimePrecision.Day)),
    occupations = Vector.empty,
    works = Vector.empty,
    commonsCategory = None,
    commonsCreator = None,
    esu = None,
    vue = None,
    sitelinks = 3,
    views = 12345L,
    sources = Vector(Source.DiedCategory(1956))
  )

  private val Run = Prepared(
    year = 2027,
    made = Made,
    people = Vector(Author),
    withoutItem = Vector.empty,
    unconfirmed = Vector.empty,
    missing = Vector(item(105)),
    leads = Vector.empty,
    unread = Vector.empty
  )

  /** A network that no spec may use. */
  private val noNetwork: UserAgent => Wikis = _ => fail("the network was used")

  private final class Fixture(val folder: Path):
    val stdout: StringBuilder = StringBuilder()
    val told: ArrayBuffer[String] = ArrayBuffer.empty
    val cache: Path = folder.resolve("cache")
    val out: Path = folder.resolve("made")

    def keep(): Unit = Prepared.save(Run, Prepared.file(cache, Run.year))

    def decisions(lines: String*): String =
      val file = folder.resolve("decisions.tsv")
      Files.writeString(file, ("item\tkind\tvalue\tsource" +: lines).mkString("\n"), UTF_8)
      file.toString

    def run(
        args: Seq[String],
        network: UserAgent => Wikis = noNetwork,
        env: Map[String, String] = Map("MEDIAWIKI4S_USER_AGENT" -> Contact)
    ): ExitStatus =
      stdout.clear()
      told.clear()
      Main.run(
        args.toVector,
        Main.Wiring(
          env + ("XDG_CACHE_HOME" -> cache.toString),
          "public-domain",
          () => Made,
          network,
          text => stdout ++= text,
          line => told += line
        )
      )

    def list(args: String*): ExitStatus =
      run(Vector("list", "--year", "2027", "--out", out.toString) ++ args)

  private def fixture(test: Fixture => Unit): Unit =
    val folder = Files.createTempDirectory("public-domain-cli")
    try test(Fixture(folder))
    finally
      Using.resource(Files.walk(folder)) { paths =>
        paths.sorted(Comparator.reverseOrder[Path]).forEach(Files.delete(_))
      }

  private def names(folder: Path): Vector[String] =
    Using.resource(Files.list(folder)) { files =>
      files.iterator.asScala.map(_.getFileName.toString).toVector.sorted
    }

  "prepare" should "refuse prepare without a contact" in fixture { fx =>
    Vector(Map.empty[String, String], Map("MEDIAWIKI4S_USER_AGENT" -> "Example/1.0")).foreach {
      env =>
        fx.run(Vector("prepare", "--year", "2027"), env = env) shouldBe ExitStatus.Usage
        fx.told.toVector shouldBe
          Vector("set MEDIAWIKI4S_USER_AGENT with an operator contact")
    }
    Files.exists(fx.cache) shouldBe false
  }

  it should "keep what it read in the cache" in fixture { fx =>
    fx.run(Vector("prepare", "--year", "2027"), _ => nothingFound) shouldBe ExitStatus.Ok
    val file = Prepared.file(fx.cache, 2027)
    Prepared.load(file, 2027).map(_.made) shouldBe Right(Made)
    fx.stdout.toString should include(file.toString)
    fx.told.toVector should contain("Commons: 0 leads, 0 requests unread")
  }

  it should "ask nothing when the decisions do not read" in fixture { fx =>
    val bad = fx.decisions("Q101\tborn\t1901\thttps://example.org/101")
    fx.run(Vector("prepare", "--year", "2027", "--decisions", bad)) shouldBe ExitStatus.Usage
    fx.told.toVector shouldBe Vector(s"$bad, line 2: unknown kind 'born'")
  }

  it should "refuse a folder of Wikidata that is not there or cannot be read" in fixture { fx =>
    val gone = fx.folder.resolve("gone").toString
    fx.run(Vector("prepare", "--year", "2027", "--wikidata", gone)) shouldBe ExitStatus.Usage
    fx.told.toVector shouldBe Vector(s"no such folder: $gone")
    val empty = Files.createDirectory(fx.folder.resolve("empty"))
    Files.writeString(empty.resolve("links.bin"), "not ours"): Unit
    fx.run(Vector("prepare", "--year", "2027", "--wikidata", empty.toString)) shouldBe
      ExitStatus.Failed
    fx.told.mkString should include("links.bin")
  }

  "list" should "write the six files from a kept run" in fixture { fx =>
    fx.keep()
    fx.list() shouldBe ExitStatus.Ok
    names(fx.out) shouldBe Files6
    Files.readString(fx.out.resolve("list.wiki"), UTF_8) should include("Приклад Перший")
    Files.readString(fx.out.resolve("press.md"), UTF_8) should include("Приклад Перший")
    fx.stdout.toString should include("1 listed of 1 candidates")
  }

  it should "apply the decisions" in fixture { fx =>
    fx.keep()
    val excluded = fx.decisions("Q101\texclude\tmade up\t")
    fx.list("--decisions", excluded) shouldBe ExitStatus.Ok
    fx.stdout.toString should include("0 listed of 1 candidates")
  }

  it should "say to prepare when there is no kept run" in fixture { fx =>
    fx.list() shouldBe ExitStatus.Usage
    fx.told.mkString should include("no prepared run at")
    fx.told.mkString should include("run prepare --year 2027")
    Files.exists(fx.out) shouldBe false
  }

  it should "say to prepare when the kept run cannot be read" in fixture { fx =>
    fx.keep()
    Files.writeString(Prepared.file(fx.cache, 2027), "{", UTF_8)
    fx.list() shouldBe ExitStatus.Usage
    fx.told.mkString should include("cannot be read")
    fx.told.mkString should include("run prepare --year 2027")
    Files.exists(fx.out) shouldBe false
  }

  it should "write nothing when the decisions do not read" in fixture { fx =>
    fx.keep()
    val bad = fx.decisions(
      "Q101\tborn\t1901\thttps://example.org/101",
      "Q101\tdied\tsoon\thttps://example.org/101"
    )
    fx.list("--decisions", bad) shouldBe ExitStatus.Usage
    fx.told.toVector shouldBe Vector(
      s"$bad, line 2: unknown kind 'born'",
      s"$bad, line 3: 'soon' is not a year"
    )
    Files.exists(fx.out) shouldBe false
  }

  it should "refuse a decision about an item the run does not know" in fixture { fx =>
    fx.keep()
    val unknown = fx.decisions(
      "Q101\tnote\tmade up\t",
      "Q999\texclude\tmade up\t"
    )
    fx.list("--decisions", unknown) shouldBe ExitStatus.Usage
    fx.told.toVector shouldBe Vector(s"$unknown, line 3: Q999 is not a candidate")
    Files.exists(fx.out) shouldBe false
  }

  it should "refuse an include that the kept run was not prepared with" in fixture { fx =>
    fx.keep()
    // Q105 was asked for and not read, which the review table says.
    val later = fx.decisions(
      "Q105\tinclude\t\thttps://example.org/105",
      "Q104\tinclude\t\thttps://example.org/104"
    )
    fx.list("--decisions", later) shouldBe ExitStatus.Usage
    fx.told.toVector shouldBe Vector(
      s"$later, line 3: Q104 is not in the prepared run: run prepare again with these decisions, " +
        "or, if the item was merged, give its new id"
    )
    Files.exists(fx.out) shouldBe false
  }

  /** Sources that name nobody. */
  private def nothingFound: Wikis =
    def empty(list: String, params: (String, String)*): Step =
      Step.api(params*)(Reply.json(s"""{"batchcomplete":true,"query":{"$list":[]}}"""))
    def members(category: String, namespaces: String): Step = empty(
      "categorymembers",
      "action" -> "query",
      "list" -> "categorymembers",
      "cmtitle" -> category,
      "cmnamespace" -> namespaces,
      "cmlimit" -> "max"
    )
    def wiki(steps: Step*): Wiki[Identity] =
      Wiki(TestWiki.config, ScriptedBackend.sync(steps*))
    new Wikis:
      val wikipedia: Wiki[Identity] = wiki(
        members("Category:Померли 1956", "0"),
        members("Category:Посмертно реабілітовані", "0")
      )
      val wikisource: Wiki[Identity] = wiki(
        empty(
          "search",
          "action" -> "query",
          "list" -> "search",
          "srsearch" -> "insource:\"реабілітація 1956\"",
          "srnamespace" -> "102",
          "srinfo" -> "totalhits",
          "srprop" -> "",
          "srlimit" -> "max"
        )
      )
      val wikidata: Wiki[Identity] = wiki()
      val commons: Wiki[Identity] = wiki(
        members("Category:Undelete in 2027", "4|14"),
        members("Category:Ukrainian FOP cases/deleted", "4|14")
      )
      val views: PageviewsApi =
        val backend: Backend[Identity] = BackendStub.synchronous
        val http = Http(backend, UserAgent(Contact), _ => ())
        PageviewsApi(http, uri"https://example.org/pageviews")
