package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.io.{IOException, UncheckedIOException}
import java.nio.channels.ClosedByInterruptException
import java.nio.file.attribute.PosixFilePermissions
import java.nio.file.{AccessDeniedException, Files, Path}
import java.time.{Instant, YearMonth}
import java.util.Collections
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.Response
import sttp.client4.testing.StubBody
import sttp.model.StatusCode
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.history.*
import ua.org.wikimedia.mediawiki4s.id.PageId

class HistorySourceSpec extends AnyFlatSpec with Matchers:
  import HistorySite.{November, October}

  private val Wikipedia = "uk.wikipedia"
  private val Quotes = "uk.wikiquote"

  private val March = period("2025-03-09T22:00:00Z", "2025-03-20T22:00:00Z")

  /** Over by the end of November and not by that of October. */
  private val Autumn = period("2026-11-01T00:00:00Z", "2026-11-11T00:00:00Z")
  private val Winter = period("2026-12-01T00:00:00Z", "2026-12-04T00:00:00Z")

  private def period(from: String, until: String) =
    Period(Instant.parse(from), Instant.parse(until))

  private def year(of: Int, version: HistoryVersion = November) =
    PartName(version, "ukwiki", PartSpan.OfYear(of))
  private def quotes(version: HistoryVersion = November) =
    PartName(version, "ukwikiquote", PartSpan.AllTime)
  private def month(of: Int, wiki: String = "ukwiki") =
    PartName(November, wiki, PartSpan.OfMonth(YearMonth.of(2025, of)))

  /** A folder, what the site was asked and what was told. */
  private final class Fixture(folder: Path, site: HistorySite):
    private val lines = ConcurrentLinkedQueue[String]()
    private val store = HistoryStore(folder)
    val source: HistorySource =
      HistorySource(HistoryFiles(site.http, store), store, lines.add(_): Unit)

    def requests: Vector[String] = site.requests
    def told: Vector[String] = lines.asScala.toVector
    def downloads: Vector[String] = requests.filter(_.endsWith(".bz2"))

    def plan(choice: HistoryChoice, needs: (String, Period)*): Option[HistoryPlan] =
      source.plan(choice, needs.toVector.groupMap((wiki, _) => wiki)((_, of) => of))

    def refused(choice: HistoryChoice, needs: (String, Period)*): String =
      the[HistoryRefused] thrownBy plan(choice, needs*) match
        case refusal => refusal.line

  /** `test` over a folder that has `kept` and a site that has `listed`, each file without rows. */
  private def over(
      listed: Seq[PartName],
      kept: Seq[PartName] = Nil,
      instead: Map[String, () => Response[StubBody]] = Map.empty
  )(test: Fixture => Any): Unit =
    temporary { folder =>
      kept.foreach(name => HistoryLines.part(folder, name)())
      val site = HistoryLines.site(listed.map(_ -> HistoryLines.packed()).toMap, instead)
      test(Fixture(folder, site)): Unit
    }

  private def names(plan: Option[HistoryPlan]): Map[String, Vector[PartName]] =
    plan.get.parts.map((wiki, parts) => wiki -> parts.map(_.name))

  private val Newest = HistoryChoice.Newest
  private val Given = HistoryChoice.Of(November)

  "Without a need" should "nothing be asked" in
    over(Seq(year(2025))) { of =>
      for choice <- Vector(Newest, Given) do
        of.plan(choice) shouldBe None
        of.source.plan(choice, Map(Wikipedia -> Vector.empty)) shouldBe None
      of.plan(HistoryChoice.Off, Wikipedia -> March) shouldBe None
      of.requests shouldBe empty
      of.told shouldBe empty
    }

  "The newest version" should "be taken, and no older one asked about" in
    over(Seq(year(2025), year(2025, October))) { of =>
      val plan = of.plan(Newest, Wikipedia -> March)
      plan.map(_.version) shouldBe Some(November)
      names(plan) shouldBe Map(Wikipedia -> Vector(year(2025)))
      of.requests.filter(_.contains("2026-10")) shouldBe empty
    }

  it should "give way for all wikis to the one before when it lacks one of them" in {
    val lacking = Seq(year(2025), year(2025, October), quotes(October))
    over(lacking) { of =>
      val plan = of.plan(Newest, Wikipedia -> March, Quotes -> March)
      plan.map(_.version) shouldBe Some(October)
      names(plan) shouldBe
        Map(Wikipedia -> Vector(year(2025, October)), Quotes -> Vector(quotes(October)))
    }
    withClue("a year that a period touches is lacking: ") {
      over(Seq(year(2026), year(2025, October))) { of =>
        of.plan(Newest, Wikipedia -> March).map(_.version) shouldBe Some(October)
      }
    }
  }

  it should "be taken whatever an activity needs that is not over by its end" in
    over(Seq(year(2025), quotes(October))) { of =>
      val plan = of.plan(Newest, Wikipedia -> March, Wikipedia -> Winter, Quotes -> Winter)
      names(plan) shouldBe Map(Wikipedia -> Vector(year(2025)))
    }

  it should "be refused, and no older one taken that covers nothing" in
    over(Seq(year(2025), year(2026, October))) { of =>
      of.refused(Newest, Wikipedia -> Autumn) shouldBe
        "no history files of uk.wikipedia at version 2026-11: " +
        "run with --no-history to ask the wikis instead"
    }

  it should "need no file when nothing was over by its end, and say so" in
    over(Seq(year(2025))) { of =>
      of.plan(Newest, Wikipedia -> Winter) shouldBe None
      of.told shouldBe Vector(
        "no activity was over by the end of the history files of version 2026-11: " +
          "the edits are asked of the wikis"
      )
    }

  it should "be refused when the site lists none" in {
    val line = "the site lists no history files: run with --no-history to ask the wikis instead"
    over(Nil)(_.refused(Newest, Wikipedia -> March) shouldBe line)
    val gone = Map(HistorySite.Root -> (() => HistorySite.failing(StatusCode.NotFound)))
    over(Nil, instead = gone)(_.refused(Newest, Wikipedia -> March) shouldBe line)
  }

  "A given version" should "come from the folder without a request" in
    over(Nil, kept = Seq(year(2025), quotes())) { of =>
      names(of.plan(Given, Wikipedia -> March, Quotes -> March)) shouldBe
        Map(Wikipedia -> Vector(year(2025)), Quotes -> Vector(quotes()))
      of.requests shouldBe empty
      of.told shouldBe Vector("edits are read from the history files of version 2026-11")
    }

  it should "be asked of the site only for what the folder lacks" in
    over(Seq(year(2024), year(2025), quotes()), kept = Seq(year(2025), quotes())) { of =>
      val winter = period("2024-12-31T22:00:00Z", "2025-01-05T22:00:00Z")
      names(of.plan(Given, Wikipedia -> winter, Quotes -> March)) shouldBe
        Map(Wikipedia -> Vector(year(2024), year(2025)), Quotes -> Vector(quotes()))
      of.requests.filter(_.contains("quote")) shouldBe empty
      of.downloads shouldBe Vector(HistoryLines.address(year(2024)))
    }

  it should "be refused when it is not to be had" in
    over(Seq(year(2025))) { of =>
      of.refused(HistoryChoice.Of(October), Wikipedia -> March) shouldBe
        "no history files of uk.wikipedia at version 2026-10: " +
        "run with --no-history to ask the wikis instead"
      of.downloads shouldBe empty
    }

  "A wiki split by month" should "be left out, also with no other wiki left" in
    over(Seq(month(3), quotes())) { of =>
      val plan = of.plan(Newest, Wikipedia -> March, Quotes -> March)
      names(plan) shouldBe Map(Quotes -> Vector(quotes()))
      of.told.head shouldBe
        "uk.wikipedia: its history files are split by month, so its edits are asked of the wiki"
      of.plan(Newest, Wikipedia -> March) shouldBe None
    }

  it should "be Wikidata too, by the id that the register has for it" in
    over(Seq(month(3, "wikidatawiki"), year(2025))) { of =>
      names(of.plan(Newest, "www.wikidata" -> March, Wikipedia -> March)).keySet shouldBe
        Set(Wikipedia)
    }

  it should "be left out of a version that the site has no more" in
    over(Seq(month(3)), kept = Seq(quotes(October))) { of =>
      val old = HistoryChoice.Of(October)
      names(of.plan(old, Wikipedia -> March, Quotes -> March)) shouldBe
        Map(Quotes -> Vector(quotes(October)))
    }

  "The parts" should "be of each year that a period touches in UTC, and no other" in
    over((2023 to 2026).map(year(_))) { of =>
      val both = period("2024-12-31T22:00:00Z", "2025-01-05T22:00:00Z")
      names(of.plan(Newest, Wikipedia -> both)) shouldBe
        Map(Wikipedia -> Vector(year(2024), year(2025)))
      val whole = period("2025-01-01T00:00:00Z", "2026-01-01T00:00:00Z")
      names(of.plan(Newest, Wikipedia -> whole)) shouldBe Map(Wikipedia -> Vector(year(2025)))
    }

  they should "never share time, whatever a folder holds" in {
    val all = PartName(November, "ukwiki", PartSpan.AllTime)
    over(Nil, kept = Seq(year(2025), month(3), month(4))) { of =>
      names(of.plan(Given, Wikipedia -> March)) shouldBe Map(Wikipedia -> Vector(year(2025)))
    }
    over(Nil, kept = Seq(year(2025), month(3), all)) { of =>
      names(of.plan(Given, Wikipedia -> March)) shouldBe Map(Wikipedia -> Vector(all))
    }
  }

  "A download" should "be told with its size, and only when there is one" in
    over(Seq(year(2025))) { of =>
      of.plan(Newest, Wikipedia -> March): Unit
      of.plan(Newest, Wikipedia -> March): Unit
      of.told.filter(_.startsWith("downloading")) shouldBe
        Vector("downloading 2026-11.ukwiki.2025.tsv.bz2, 1 MB")
      of.downloads should have size 1
    }

  it should "be told without a size that the site does not list, and for a file that changed" in {
    val name = year(2025).fileName
    def listing(line: String) =
      Map(s"${HistorySite.Root}2026-11/ukwiki/" -> HistorySite.page(line))
    over(Seq(year(2025)), instead = listing(s"""<a href="$name">$name</a>""")) { of =>
      of.plan(Newest, Wikipedia -> March): Unit
      of.told.last shouldBe s"downloading $name"
    }
    val large = listing(HistorySite.line(name, 239984935L))
    over(Seq(year(2025)), kept = Seq(year(2025)), instead = large) { of =>
      of.refused(Newest, Wikipedia -> March) should startWith(s"$name is not the file")
      of.told.last shouldBe s"downloading $name, 240 MB"
    }
  }

  it should "stop the run when it fails, naming the file and what to do" in {
    val refusing =
      Map(HistoryLines.address(year(2025)) -> (() => HistorySite.failing(StatusCode.Forbidden)))
    over(Seq(year(2025)), instead = refusing)(
      _.refused(Newest, Wikipedia -> March) shouldBe
        "2026-11.ukwiki.2025.tsv.bz2: HTTP 403: run again, or " +
        "run with --no-history to ask the wikis instead"
    )
    val failing = Map(HistorySite.Root -> (() => HistorySite.failing(StatusCode.Forbidden)))
    over(Nil, instead = failing)(
      _.refused(Newest, Wikipedia -> March) shouldBe
        "the list of the history files' versions: HTTP 403: run again, or " +
        "run with --no-history to ask the wikis instead"
    )
  }

  it should "stop the run when the folder cannot be written" in temporary { folder =>
    val file = Files.writeString(folder.resolve("a file"), "")
    val site = HistoryLines.site(Map(year(2025) -> HistoryLines.packed()))
    Fixture(file, site).refused(Newest, Wikipedia -> March) shouldBe
      unwritten("FileAlreadyExistsException")
  }

  it should "say of a folder without the right to write to check its rights and space" in
    temporary { folder =>
      val closed = Files.createDirectory(folder.resolve("history"))
      val open = Files.getPosixFilePermissions(closed)
      Files.setPosixFilePermissions(closed, PosixFilePermissions.fromString("r-xr-xr-x"))
      try
        assume(!Files.isWritable(closed), "this account may write in every folder")
        val site = HistoryLines.site(Map(year(2025) -> HistoryLines.packed()))
        Fixture(closed, site).refused(Newest, Wikipedia -> March) shouldBe
          unwritten("AccessDeniedException")
      finally Files.setPosixFilePermissions(closed, open): Unit
    }

  private def unwritten(why: String) =
    s"2026-11.ukwiki.2025.tsv.bz2: the download cannot be written: $why: check the rights and the " +
      "free space of the folder of the history files and run again, or " +
      "run with --no-history to ask the wikis instead"

  "A folder that cannot be read" should "stop the run, saying what to do" in temporary { folder =>
    val closed = Files.createDirectory(folder.resolve("history"))
    val open = Files.getPosixFilePermissions(closed)
    Files.setPosixFilePermissions(closed, Collections.emptySet)
    try
      assume(!Files.isReadable(closed), "this account may read every folder")
      Fixture(closed, HistoryLines.site(Map.empty)).refused(Given, Wikipedia -> March) shouldBe
        folderRefused("AccessDeniedException")
    finally Files.setPosixFilePermissions(closed, open): Unit
  }

  it should "stop it also when it fails in the middle of its list" in {
    val broken = UncheckedIOException(AccessDeniedException("a folder"))
    the[HistoryRefused] thrownBy HistorySource.ofFolder(throw broken) should have message
      folderRefused("AccessDeniedException")
    val stopped = UncheckedIOException(IOException(InterruptedException()))
    the[UncheckedIOException] thrownBy HistorySource.ofFolder(throw stopped) shouldBe stopped
  }

  private def folderRefused(why: String) =
    s"the folder of the history files cannot be read: $why: make it readable and run again, or " +
      "run with --no-history to ask the wikis instead"

  "An interrupt" should "stay one" in {
    for stop <- Vector(InterruptedException(), IOException(InterruptedException())) do
      over(Nil, instead = Map(HistorySite.Root -> (() => throw stop))) { of =>
        val thrown = intercept[Throwable](of.plan(Newest, Wikipedia -> March))
        thrown should not be a[HistoryRefused]
      }
  }

  private val Page = PageId(101)
  private def wants(wiki: String) = Map(wiki -> Wanted(March, Set(Page), Set.empty))

  "A read" should "be told, once for each file, and pass over a wiki that nothing wants" in
    over(Nil, kept = Seq(year(2025), quotes())) { of =>
      val plan = of.plan(Given, Wikipedia -> March, Quotes -> March).get
      val before = of.told
      val read = of.source.read(plan, Vector(wants(Wikipedia), wants(Wikipedia), Map.empty))
      read.keySet shouldBe Set(Wikipedia)
      of.told.drop(before.size) shouldBe Vector(
        "reading 2026-11.ukwiki.2025.tsv.bz2: a year of a large wiki takes a minute or more"
      )
    }

  it should "end as an interrupt when it is interrupted" in temporary { folder =>
    HistoryLines.part(folder, year(2025))(): Unit
    val store = HistoryStore(folder)
    def interrupt() = Thread.currentThread.interrupt()
    val source = HistorySource(
      HistoryFiles(HistoryLines.site(Map.empty).http, store),
      store,
      line => if line.startsWith("reading ") then interrupt()
    )
    val plan = source.plan(Given, Map(Wikipedia -> Vector(March))).get
    try
      an[InterruptedException] should be thrownBy source.read(plan, Vector(wants(Wikipedia)))
      withClue("the channel of the file is closed by it: ") {
        a[ClosedByInterruptException] should be thrownBy
          source.readOne(year(2025), () => throw ClosedByInterruptException())
      }
    finally Thread.interrupted(): Unit
  }

  /** The refusal of a read of the file after `spoil` was done to it. */
  private def readRefused(spoil: Path => Any): String =
    temporary { folder =>
      HistoryLines.part(folder, year(2025))(): Unit
      val of = Fixture(folder, HistoryLines.site(Map.empty))
      val plan = of.plan(Given, Wikipedia -> March).get
      spoil(folder.resolve(year(2025).fileName)): Unit
      intercept[HistoryRefused](of.source.read(plan, Vector(wants(Wikipedia)))).line
    }

  it should "say of a damaged file to delete it" in {
    readRefused(Files.writeString(_, "no bzip2")) shouldBe
      "damaged dump: 2026-11.ukwiki.2025.tsv.bz2: cut short or corrupt: delete the file from the " +
      "folder of the history files and run again, or run with --no-history to ask the wikis instead"
  }

  it should "say so of a file that is gone, and name one that cannot be read" in {
    readRefused(Files.delete(_)) shouldBe
      "2026-11.ukwiki.2025.tsv.bz2: there is no such file: run again, or " +
      "run with --no-history to ask the wikis instead"
    readRefused { file =>
      Files.delete(file)
      Files.createDirectory(file)
    } shouldBe "2026-11.ukwiki.2025.tsv.bz2: IOException: run again, or " +
      "run with --no-history to ask the wikis instead"
  }
