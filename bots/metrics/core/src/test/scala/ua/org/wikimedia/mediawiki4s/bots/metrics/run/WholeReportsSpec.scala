package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.{HistorySource, Wikis}
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Example, HeldReads, HistoryLines, SeveralWikis}
import ua.org.wikimedia.mediawiki4s.dumps.history.*

/** Whole reports, each file of them byte for byte, as they were when a run still read all lists,
  * then all history files, and then counted. How a run goes about its work must not show in them,
  * so the files under `whole-reports` change only with what a report says:
  * `METRICS_REPORTS_WRITE=1` writes them.
  */
class WholeReportsSpec extends AnyFlatSpec with Matchers with SeveralWikis:

  import Example.Commons

  private val Write = sys.env.get("METRICS_REPORTS_WRITE").contains("1")

  private val Mixed = Vector(
    typed("meeting"),
    articles("one", Wikipedia),
    articles("quoted", Quotes, cohort = "yes"),
    photos("photos"),
    Tagged,
    typed("training"),
    ongoing("late", Quotes),
    Part
  ) ++ Proofread

  private final case class Whole(
      name: String,
      register: Vector[String],
      options: Project => Options = _.options,
      broken: Option[String] = None
  )

  private val Reports = Vector(
    Whole(
      "one-group",
      Vector(
        articles("one", Wikipedia),
        // Joins the two wikis.
        articles("two", Wikipedia),
        articles("two", Quotes),
        articles("quoted", Quotes),
        ongoing("late", Wikipedia),
        typed("meeting")
      )
    ),
    Whole("several-groups", Mixed),
    Whole(
      "cohorts",
      Vector(
        Old,
        articles("one", Wikipedia, cohort = "yes"),
        articles("quoted", Quotes, cohort = "yes"),
        typed("meeting"),
        photos("photos")
      )
    ),
    Whole("days", Vector(Turn, articles("quoted", Quotes), Old, typed("meeting")), _.byDays),
    Whole("no-history", Mixed, _.withoutHistory),
    Whole(
      "by-month",
      Vector(articles("large", Large, cohort = "yes"), articles("one", Wikipedia), typed("meeting"))
    ),
    Whole("a-wiki-down", Mixed, broken = Some(Commons))
  )

  /** The report of a run, all its files in one text, after the names of the files in which what was
    * picked of the history is kept: a name has the digest of all that was asked.
    */
  private def reportOf(of: Whole, control: Option[RunControl]): String =
    reportOf(of, control, wikis(of.broken), _ => ())

  private def reportOf(
      of: Whole,
      control: Option[RunControl],
      reads: Wikis,
      tell: RunEvent => Unit
  ): String =
    val project = Project(of.register*)
    val history =
      HistorySource(HistoryLines.site(Contents).files(project.dir.resolve("history")), tell)
    val engine =
      Engine(reads, history, tell, () => Now, Some(Engine.SizesPatience), control)
    engine.run(of.options(project)) shouldBe
      (if of.broken.isEmpty then Outcome.Done else Outcome.Incomplete)
    val files = project.files.toVector
      .sortBy((name, _) => name)
      .map((name, text) => s"==== $name\n$text")
    (HistorySite.names(project.options.cache).filter(_.endsWith(".jsonl.gz")).sorted ++ files)
      .mkString("\n")

  private def kept(name: String): String =
    Using.resource(getClass.getResourceAsStream(s"whole-reports/$name.txt"))(in =>
      String(in.readAllBytes(), UTF_8)
    )

  "A report" should "be the same byte for byte, with a page and without" in {
    for of <- Reports do
      withClue(s"${of.name}: ") {
        val report = reportOf(of, None)
        if Write then
          val folder = Path.of(
            "bots/metrics/core/src/test/resources/ua/org/wikimedia/mediawiki4s/bots/metrics/run",
            "whole-reports"
          )
          Files.createDirectories(folder): Unit
          Files.writeString(folder.resolve(s"${of.name}.txt"), report, UTF_8): Unit
        else
          report shouldBe kept(of.name)
          reportOf(of, Some(RunControl())) shouldBe kept(of.name)
      }
  }

  it should "be the same in whichever order the groups end" in {
    val groups = Vector("one", "quoted")
    for
      of <- Reports.filter(of => Set("several-groups", "cohorts")(of.name))
      order <- Vector(groups, groups.reverse)
    do
      withClue(s"${of.name}, ${order.mkString(" before ")}: ") {
        val reads = HeldReads(wikis(None), groups*)
        val counted = ConcurrentLinkedQueue[String]()
        reads.open(order.head)
        // The other list is let go once the first group is counted.
        val report = reportOf(
          of,
          None,
          reads,
          {
            case RunEvent.Counted(id, _, _) =>
              counted.add(id): Unit
              if id == order.head then reads.open(order.last)
            case _ => ()
          }
        )
        report shouldBe kept(of.name)
        counted.asScala.toVector.filter(groups.contains) shouldBe order
      }
  }
