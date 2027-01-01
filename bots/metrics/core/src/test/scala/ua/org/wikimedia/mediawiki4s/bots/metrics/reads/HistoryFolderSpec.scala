package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.nio.file.attribute.PosixFilePermissions
import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.HistoryLines
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.Period
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.RunEvent
import ua.org.wikimedia.mediawiki4s.dumps.DumpSource
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.history.*
import ua.org.wikimedia.mediawiki4s.id.PageId

/** The history files in a folder of dumps, such as the one that Toolforge has mounted. */
class HistoryFolderSpec extends AnyFlatSpec with Matchers:
  import HistorySite.{November, October}

  private val Wikipedia = "uk.wikipedia"
  private val Quotes = "uk.wikiquote"
  private val Instead = "run with --no-history to ask the wikis instead"

  private val March =
    Period(Instant.parse("2025-03-09T22:00:00Z"), Instant.parse("2025-03-20T22:00:00Z"))
  private val Winter =
    Period(Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-04T00:00:00Z"))

  private val Newest = HistoryChoice.Newest
  private val Given = HistoryChoice.Of(November)

  private def year(of: Int, version: HistoryVersion = November) =
    PartName(version, "ukwiki", PartSpan.OfYear(of))

  /** The files of `years` in `version`. */
  private def years(version: HistoryVersion, years: Int*) = years.map(year(_, version))

  private final class Fixture(val folder: Path):
    private val site = HistorySite(Map.empty)
    private val events = ConcurrentLinkedQueue[RunEvent]()

    /** What a spec does as an event is told. */
    var meanwhile: RunEvent => Unit = _ => () // scalafix:ok DisableSyntax.var

    val source: HistorySource = HistorySource(
      HistoryFiles(site.http, DumpSource.folder(folder)),
      event =>
        events.add(event): Unit
        meanwhile(event)
    )

    /** What the site was asked: a folder never asks it anything. */
    def requests: Vector[String] = site.requests
    def told: Vector[RunEvent] = events.asScala.toVector
    def lines: Vector[String] = told.flatMap(_.line)

    def plan(choice: HistoryChoice, needs: (String, Period)*): Option[HistoryPlan] =
      val asked = needs.toVector.groupMap((wiki, _) => wiki)((_, of) => of)
      source.plan(choice, asked, asked.keySet, Set.empty, Vector.empty)

    def refused(choice: HistoryChoice, needs: (String, Period)*): String =
      intercept[HistoryRefused](plan(choice, needs*)).line

    /** Reads the planned files with the picks kept in `cache`. */
    def read(cache: Path): Map[String, EditIndex] =
      val wanted = Wanted(March, Set(PageId(101)), Set.empty, Set.empty)
      source.read(
        plan(Newest, Wikipedia -> March).get,
        Vector(Map(Wikipedia -> wanted)),
        cache,
        (_, _) => ()
      )

  /** `test` over a folder of dumps that has `files`, each without rows. */
  private def over(files: Seq[PartName])(test: Fixture => Any): Unit = temporary { folder =>
    files.foreach(name => HistoryLines.part(folder, name)())
    val of = Fixture(folder)
    test(of): Unit
    of.requests shouldBe empty
  }

  "The files of a folder" should "be told as its own, and none downloaded" in
    over(years(November, 2024, 2025, 2026)) { of =>
      for choice <- Vector(Newest, Given) do
        val plan = of.plan(choice, Wikipedia -> March).get
        plan.version shouldBe November
        plan.parts(Wikipedia).map(_.name) shouldBe Vector(year(2025))
      of.lines.distinct shouldBe Vector(
        s"the history files are those of the dumps in ${of.folder}",
        "edits are read from the history files of version 2026-11"
      )
    }

  they should "be measured as read alone, also when one was replaced since the look at the folder" in
    over(years(November, 2024, 2025, 2026)) { of =>
      val name = year(2025)
      of.meanwhile = {
        case RunEvent.HistoryUsed(_) =>
          val edit = HistoryLines.edit(1, Instant.parse("2025-03-15T12:00:00Z"))
          HistoryLines.part(of.folder, name)(edit, edit): Unit
        case _ => ()
      }
      val toDownload = ConcurrentLinkedQueue[Boolean]()
      val plan = of.source
        .plan(
          Newest,
          Map(Wikipedia -> Vector(March)),
          Set(Wikipedia),
          Set.empty,
          Vector.empty,
          toDownload.add(_): Unit
        )
        .get
      toDownload.asScala.toVector shouldBe Vector(false)
      val measured = ConcurrentLinkedQueue[(Long, Long)]()
      val wanted = Wanted(March, Set(PageId(101)), Set.empty, Set.empty)
      of.source.read(
        plan,
        Vector(Map(Wikipedia -> wanted)),
        of.folder.resolve("cache"),
        (done, all) => measured.add(done -> all): Unit
      ): Unit
      val all = of.source.bytes(plan, Vector(Wikipedia))
      all should be > 0L
      measured.asScala.toVector.last shouldBe (all, all)
      of.told.filter {
        case RunEvent.Downloading(_, _) | RunEvent.Measured(_, _, _) => true
        case _                                                       => false
      } shouldBe empty
    }

  they should "not be told as used when none is" in over(years(November, 2025, 2026)) { of =>
    of.plan(Newest, Wikipedia -> Winter) shouldBe None
    of.lines shouldBe Vector(
      "no activity was over by the end of the history files of version 2026-11: " +
        "the edits are asked of the wikis"
    )
  }

  they should "be of the newest version without a year that is seen to be missing" in {
    val older = years(October, 2024, 2025, 2026)
    for (what, newer) <- Vector(
        "a year between others" -> years(November, 2023, 2025, 2026),
        "the last ones, not copied yet" -> years(November, 2024, 2025),
        "the one needed" -> years(November, 2024, 2026)
      )
    do
      withClue(s"$what: ") {
        over(older ++ newer)(
          _.plan(Newest, Wikipedia -> March).map(_.version) shouldBe Some(October)
        )
      }
    withClue("nothing is missing: ") {
      over(older ++ years(November, 2025, 2026))(
        _.plan(Newest, Wikipedia -> March).map(_.version) shouldBe Some(November)
      )
    }
    withClue("a version that is asked for: ") {
      over(older ++ years(November, 2023, 2025))(
        _.plan(Given, Wikipedia -> March).map(_.version) shouldBe Some(November)
      )
    }
  }

  they should "tell each newer version that was passed over, and nothing of one asked for" in {
    val older = years(October, 2024, 2025, 2026)
    val passed = RunEvent.HistoryPassedOver(November.text, Wikipedia)
    def told(files: Seq[PartName], choice: HistoryChoice) =
      var events = Vector.empty[RunEvent] // scalafix:ok DisableSyntax.var
      over(files) { of =>
        of.plan(choice, Wikipedia -> March)
        events = of.told
      }
      events.collect { case event: RunEvent.HistoryPassedOver => event }
    told(older ++ years(November, 2024, 2025), Newest) shouldBe Vector(passed)
    told(older ++ years(November, 2024, 2026), Newest) shouldBe Vector(passed)
    told(older ++ years(November, 2025, 2026), Newest) shouldBe empty
    told(older ++ years(November, 2024, 2025), Given) shouldBe empty
  }

  they should "be of a version that lacks other years when no version is whole" in
    over(years(November, 2023, 2025) ++ years(October, 2025)) { of =>
      of.plan(Newest, Wikipedia -> March).map(_.version) shouldBe Some(November)
      of.lines.mkString should not include "passed over"
    }

  "A folder that lacks a wiki or a version" should "refuse the run, naming itself" in
    over(years(November, 2025, 2026)) { of =>
      def lacks(wiki: String, version: String) =
        s"no history files of $wiki at version $version in the dumps in ${of.folder}: $Instead"
      of.refused(Newest, Quotes -> March) shouldBe lacks(Quotes, "2026-11")
      of.refused(Given, Quotes -> March) shouldBe lacks(Quotes, "2026-11")
      of.refused(HistoryChoice.Of(October), Wikipedia -> March) shouldBe
        lacks(Wikipedia, "2026-10")
    }

  "A missing folder" should "be told as that, whatever version is asked for" in temporary { root =>
    val gone = root.resolve("gone")
    val history = root.resolve("other").resolve("mediawiki_history")
    for choice <- Vector(Newest, Given) do
      Fixture(gone).refused(choice, Wikipedia -> March) shouldBe s"$gone is not there: $Instead"
      Fixture(root).refused(choice, Wikipedia -> March) shouldBe s"$history is not there: $Instead"
  }

  "A folder of the history without a file" should "be told as such" in temporary { root =>
    Files.createDirectories(root.resolve("other").resolve("mediawiki_history"))
    Fixture(root).refused(Newest, Wikipedia -> March) shouldBe
      s"the dumps in $root have no history files: $Instead"
  }

  "What may not be read" should "be named" in over(years(November, 2025, 2026)) { of =>
    val file = HistorySite.place(of.folder, year(2025))
    for closed <- Vector(file.getParent, of.folder.resolve("other")) do
      val open = Files.getPosixFilePermissions(closed)
      Files.setPosixFilePermissions(closed, PosixFilePermissions.fromString("---------"))
      try
        assume(!Files.isReadable(closed), "this account reads anything")
        for choice <- Vector(Newest, Given) do
          val line = of.refused(choice, Wikipedia -> March)
          line should startWith(closed.toString)
          line should endWith(s" cannot be read: AccessDeniedException: $Instead")
      finally Files.setPosixFilePermissions(closed, open): Unit
  }

  /** The refusal of a read of the file of 2025 after `spoil` was done to it. */
  private def readRefused(spoil: Path => Any)(expected: Path => String): Unit =
    over(years(November, 2025, 2026)) { of =>
      val file = HistorySite.place(of.folder, year(2025))
      of.meanwhile = {
        case RunEvent.Reading(_) => spoil(file): Unit
        case _                   => ()
      }
      val refused = intercept[HistoryRefused](of.read(of.folder.resolve("cache")))
      refused.line shouldBe expected(file)
    }

  "A damaged file" should "not be told to be deleted" in
    readRefused(Files.writeString(_, "no bzip2"))(file =>
      s"damaged dump: $file: cut short or corrupt: it may still be being copied: run again " +
        s"later, or $Instead"
    )

  "A file that is gone or cannot be read" should "be told by its place" in {
    readRefused(Files.delete(_))(file => s"$file is not there: $Instead")
    readRefused { file =>
      Files.delete(file)
      Files.createDirectory(file)
    }(file => s"$file cannot be read: IOException: $Instead")
  }

  "The same files in another folder" should "not be read again" in temporary { root =>
    val folders = Vector("one", "two").map(root.resolve(_))
    val cache = root.resolve("cache")
    val fixtures = folders.map { folder =>
      years(November, 2025, 2026).foreach(HistoryLines.part(folder, _)())
      Fixture(folder)
    }
    fixtures.foreach(_.read(cache))
    val told = fixtures.map(_.told.exists(_ == RunEvent.PickedUsed(Wikipedia)))
    told shouldBe Vector(false, true)
  }

  "A kept file of the site that is replaced or removed as the run starts" should
    "be taken or downloaded, not told as a mismatch" in temporary { folder =>
      val name = year(2025)
      val edit = HistoryLines.edit(1, Instant.parse("2025-03-15T12:00:00Z"))
      val place = HistorySite.place(folder, name)
      for change <- Vector(
          () => HistoryLines.part(folder, name)(edit, edit): Unit,
          () => Files.delete(place)
        )
      do
        HistoryLines.part(folder, name)(): Unit
        val site = HistoryLines.site(Map(name -> HistoryLines.packed(edit)))
        val source = HistorySource(
          site.files(folder),
          // Told between the look at the folder and the opening of its files.
          { case RunEvent.HistoryUsed(_) => change(); case _ => () }
        )
        val plan = source.plan(
          Given,
          Map(Wikipedia -> Vector(March)),
          Set(Wikipedia),
          Set.empty,
          Vector.empty
        )
        plan.get.parts(Wikipedia).map(_.name) shouldBe Vector(name)
    }
