package ua.org.wikimedia.mediawiki4s.bots.metrics.cli

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.FakeReads
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.findings.Pairs
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedTable
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.Role
import ua.org.wikimedia.mediawiki4s.dumps.history.HistorySite

/** The guide's made-up year: the files parse, and the command line is one the bot takes. */
class ReadmeSpec extends AnyFlatSpec with Matchers:

  private val Readme = Path.of("bots/metrics/README.md")

  /** A fenced block that is a file has the file's name after its language. */
  private val FileBlock = """(?ms)^```[a-z]+ (\S+)\n(.*?)^```$""".r

  private val Command = """(?m)^java -jar \S+ (--(?:.*\\\n)*.*)$""".r
  private val PageCommand = """(?m)^java -jar \S+ (ui.*)$""".r

  private def text: String = Files.readString(Readme, UTF_8)

  /** An option at the start of a line of the table, and one of the help's list. */
  private val TableOption = """(?m)^\| `(--[a-z-]+)` \|""".r
  private val HelpOption = """(?m)^ {4}(--[a-z-]+)""".r

  "The guide's table of options" should "have exactly those of --help" in {
    val help = CommandLine.parse(Vector("--help"), Path.of("cache")).left.getOrElse(fail("no help"))
    val listed = HelpOption.findAllMatchIn(help.text).map(_.group(1)).toVector
    val table = TableOption.findAllMatchIn(text).map(_.group(1)).toVector
    listed should contain("--keep")
    table should contain theSameElementsAs listed
  }

  "The guide's first command" should "open the page of the folder it is given in" in {
    val words = PageCommand.findFirstMatchIn(text).map(_.group(1).split(" ").toVector).get
    CommandLine.parse(words, Path.of("cache")) shouldBe
      Right(Invocation.Ui(Path.of("."), browser = true))
  }

  "The guide's table of files" should "have the names that the page looks for" in {
    for role <- Role.values do text should include(s"`${role.file}`")
  }

  "The guide's published figures and names" should "be read" in {
    val dir = Files.createTempDirectory("published")
    val files = FileBlock.findAllMatchIn(text).map(of => of.group(1) -> of.group(2)).toMap
    def file(name: String) = Files.writeString(dir.resolve(name), files(name), UTF_8)
    PublishedTable.read(file("published-2025.tsv")).map(_.size) shouldBe Right(6)
    Pairs.read(file("published-names.tsv")).map(_.directions) shouldBe
      Right(Map("Example contests" -> Some("content"), "Example trips" -> None))
  }

  "The guide's year" should "be read and counted over wikis that have nothing" in {
    val dir = Files.createTempDirectory("metrics")
    val files = FileBlock.findAllMatchIn(text).map(found => found.group(1) -> found.group(2))
    val names = files.map { (name, content) =>
      Files.writeString(dir.resolve(name), content, UTF_8)
      name
    }.toVector
    names should contain allOf (
      "activities.tsv",
      "rules.tsv",
      "signed-up.txt",
      "not-people.txt",
      "programmes.tsv",
      "directions.tsv",
      "targets.tsv"
    )

    val command = Command.findFirstMatchIn(text).map(_.group(1)).get
    val args = command.replace("\\\n", " ").trim.split("\\s+").toVector
    val options = CommandLine
      .parse(args, dir.resolve("cache"))
      .fold(
        stop => fail(stop.text),
        {
          case Invocation.Count(options) => options
          case other                     => fail(s"not a count: $other")
        }
      )
    def inDir(path: Path) = dir.resolve(path)
    val moved = options.copy(
      register = inDir(options.register),
      rules = options.rules.map(inDir),
      notPeople = options.notPeople.map(inDir),
      affiliate = options.affiliate.map(files =>
        AffiliateFiles(
          inDir(files.programmes),
          inDir(files.directions),
          files.targets.map(of => of.copy(file = inDir(of.file)))
        )
      ),
      out = inDir(options.out),
      history = HistoryChoice.Off
    )
    val told = ConcurrentLinkedQueue[String]()
    val histories = HistorySite(Map.empty).files(dir.resolve("history"))
    val tell: RunEvent => Unit = _.line.foreach(told.add(_): Unit)
    val history = HistorySource(histories, tell)
    val later = Instant.parse("2027-01-01T00:00:00Z")
    val outcome = Engine(FakeReads(), history, tell, () => later).run(moved)
    withClue(told.asScala.mkString("\n"))(outcome shouldBe Outcome.Done)
    Files.exists(moved.out.resolve("report.wiki")) shouldBe true
    val notes = Files.readString(moved.out.resolve("notes.txt"), UTF_8)
    notes should include(
      "Pages proofread were not counted: only the edit history files tell of them, and they were " +
        "not read for this activity"
    )
    notes should include("only its days from 2025-01-01 to 2025-01-20 are counted here")
  }
