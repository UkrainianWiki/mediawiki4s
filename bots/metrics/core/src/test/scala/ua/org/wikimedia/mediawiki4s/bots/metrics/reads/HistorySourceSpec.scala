package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.io.{IOException, UncheckedIOException}
import java.nio.channels.ClosedByInterruptException
import java.nio.file.attribute.PosixFilePermissions
import java.nio.file.{AccessDeniedException, Files, Path}
import java.time.temporal.ChronoUnit
import java.time.{Duration, Instant, YearMonth}
import java.util.Collections
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReference

import scala.jdk.CollectionConverters.*
import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.Response
import sttp.client4.testing.StubBody
import sttp.model.StatusCode
import ua.org.wikimedia.mediawiki4s.bots.metrics.HistoryLines
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Hashtag, Period}
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{RunEvent, RunStage}
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.history.*
import ua.org.wikimedia.mediawiki4s.id.{PageId, UserId}
import ua.org.wikimedia.mediawiki4s.title.Namespace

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
  private final class Fixture(val folder: Path, site: HistorySite):
    private val lines = ConcurrentLinkedQueue[String]()
    private val files = site.files(folder)
    val source: HistorySource =
      HistorySource(files, _.line.foreach(lines.add(_): Unit))

    def requests: Vector[String] = site.requests
    def told: Vector[String] = lines.asScala.toVector
    def downloads: Vector[String] = requests.filter(_.endsWith(".bz2"))

    def plan(choice: HistoryChoice, needs: (String, Period)*): Option[HistoryPlan] =
      planOf(choice, needs*)(needs.map((wiki, _) => wiki).toSet)

    /** The plan when only the edits of the wikis `counted` are counted. */
    def planOf(choice: HistoryChoice, needs: (String, Period)*)(
        counted: Set[String],
        proofread: Set[String] = Set.empty
    ): Option[HistoryPlan] =
      val asked = needs.toVector.groupMap((wiki, _) => wiki)((_, of) => of)
      source.plan(choice, asked, counted, proofread, Vector.empty)

    /** The folder where the picked edits are kept. */
    val cache: Path = folder.resolve("cache")

    def read(plan: HistoryPlan, wanted: Map[String, Wanted]*): Map[String, EditIndex] =
      source.read(plan, wanted.toVector, cache, (_, _) => ())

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
        of.source.plan(
          choice,
          Map(Wikipedia -> Vector.empty),
          Set.empty,
          Set.empty,
          Vector.empty
        ) shouldBe None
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

  it should "be taken though it lacks a file that only a window needs, which is told" in
    over(Seq(year(2025), year(2025, October), year(2026, October))) { of =>
      def planned(windows: Period*) =
        of.source.plan(
          Newest,
          Map(Wikipedia -> Vector(March)),
          Set(Wikipedia),
          Set.empty,
          windows.toVector
        )
      planned(March, Autumn, Winter).map(plan => plan.version -> plan.windows) shouldBe
        Some(November -> Map(Wikipedia -> Vector(March)))
      val said = "has no file for some of the days after an activity"
      of.told.filter(_.contains(said)) should have size 1
      withClue("one that the version does not cover lacks no file: ") {
        planned(Winter).map(_.windows) shouldBe Some(Map(Wikipedia -> Vector.empty))
        of.told.filter(_.contains(said)) should have size 1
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

  it should "not say that edits are asked where only editors named needed the files" in {
    val NotChecked = "whether those named as editors edited is not checked"
    over(Seq(year(2025))) { of =>
      of.planOf(Newest, Wikipedia -> Winter)(Set.empty) shouldBe None
      of.told shouldBe Vector(
        s"no activity was over by the end of the history files of version 2026-11: $NotChecked"
      )
    }
    over(Seq(month(3))) { of =>
      of.planOf(Newest, Wikipedia -> March)(Set(Quotes)) shouldBe None
      of.told shouldBe
        Vector(s"uk.wikipedia: its history files are split by month, so $NotChecked")
    }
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
      of.told shouldBe Vector(
        "the history files are those of the dumps' site",
        "edits are read from the history files of version 2026-11"
      )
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

  /** What is told of how much is done, over a clock that goes a minute on at each look. */
  private def measuring(folder: Path, site: HistorySite): (HistorySource, () => Vector[RunEvent]) =
    val told = ConcurrentLinkedQueue[RunEvent]()
    val clock = AtomicReference(Instant.parse("2026-12-05T12:00:00Z"))
    val files = site.files(folder)
    val source = HistorySource(
      files,
      told.add(_): Unit,
      () => clock.getAndUpdate(_.plusSeconds(60))
    )
    (source, () => told.asScala.toVector)

  /** What a read by `source` of what is [[Asked]] of each wiki of `plan` gives as measured. */
  private def measuredBy(source: HistorySource, plan: HistoryPlan, folder: Path) =
    val measured = ConcurrentLinkedQueue[(Long, Long)]()
    val wanted = Vector(plan.parts.map((wiki, _) => wiki -> Asked))
    source.read(
      plan,
      wanted,
      folder.resolve("cache"),
      (done, of) => measured.add(done -> of): Unit
    ): Unit
    measured.asScala.toVector

  it should "tell before it whether there is any, and how much has come of all the files" in
    temporary { folder =>
      val rows = Vector.tabulate(3000)(n =>
        HistoryLines.edit(
          1,
          InMarch.plusSeconds(n),
          "summary" -> Random(n).alphanumeric.take(20).mkString
        )
      )
      val large = HistoryLines.packed(rows*)
      val small = HistoryLines.packed()
      val files = Map(year(2025) -> large, quotes() -> small)
      val needs = Map(Wikipedia -> Vector(March), Quotes -> Vector(March))
      val both = Set(Wikipedia, Quotes)
      for again <- Vector(false, true) do
        val (source, told) = measuring(folder, HistoryLines.site(files))
        val before = AtomicReference(Vector.empty[(Boolean, Int)])
        source.plan(
          Newest,
          needs,
          both,
          Set.empty,
          Vector.empty,
          any =>
            before.updateAndGet(
              _ :+ (any -> told().count(_.isInstanceOf[RunEvent.Downloading]))
            ): Unit
        ): Unit
        before.get shouldBe Vector(!again -> 0)
        val come =
          told().collect { case RunEvent.Measured(RunStage.Download, done, of) => done -> of }
        if again then come shouldBe empty
        else
          val all = (large.length + small.length).toLong
          come.map((_, of) => of).distinct shouldBe Vector(all)
          val done = come.map((done, _) => done)
          done shouldBe done.sorted
          done.size should be > 3
          done.last shouldBe all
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
    // A file where the wiki's folder should be.
    val wiki = HistorySite.placeOf(folder, November.text, "ukwiki")
    Files.createDirectories(wiki.getParent)
    Files.writeString(wiki, "")
    val site = HistoryLines.site(Map(year(2025) -> HistoryLines.packed()))
    Fixture(folder, site).refused(Newest, Wikipedia -> March) shouldBe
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
  private def wants(wiki: String) = Map(wiki -> Wanted(March, Set(Page), Set.empty, Set.empty))

  "A read" should "be told, once for each file, and pass over a wiki that nothing wants" in
    over(Nil, kept = Seq(year(2025), quotes())) { of =>
      val plan = of.plan(Given, Wikipedia -> March, Quotes -> March).get
      val before = of.told
      val read = of.read(plan, wants(Wikipedia), wants(Wikipedia), Map.empty)
      read.keySet shouldBe Set(Wikipedia)
      of.told.drop(before.size) shouldBe Vector(
        "reading 2026-11.ukwiki.2025.tsv.bz2: a year of a large wiki takes a minute or more"
      )
    }

  it should "end as an interrupt when it is interrupted" in temporary { folder =>
    HistoryLines.part(folder, year(2025))(): Unit
    val files = HistoryLines.site(Map.empty).files(folder)
    def interrupt() = Thread.currentThread.interrupt()
    val source = HistorySource(
      files,
      event => if event.line.exists(_.startsWith("reading ")) then interrupt()
    )
    val plan = source
      .plan(Given, Map(Wikipedia -> Vector(March)), Set(Wikipedia), Set.empty, Vector.empty)
      .get
    try
      an[InterruptedException] should be thrownBy source.read(
        plan,
        Vector(wants(Wikipedia)),
        folder.resolve("cache"),
        (_, _) => ()
      )
      withClue("the channel of the file is closed by it: ") {
        a[ClosedByInterruptException] should be thrownBy
          source.readOne(year(2025), () => throw ClosedByInterruptException())
      }
    finally Thread.interrupted(): Unit
  }

  /** The refusal of a read of the file after `spoil` was done to it, the file's place as `{file}`.
    */
  private def readRefused(spoil: Path => Any): String =
    temporary { folder =>
      HistoryLines.part(folder, year(2025))(): Unit
      val of = Fixture(folder, HistoryLines.site(Map.empty))
      val plan = of.plan(Given, Wikipedia -> March).get
      val file = HistorySite.place(folder, year(2025))
      spoil(file): Unit
      intercept[HistoryRefused](of.read(plan, wants(Wikipedia))).line
        .replace(file.toString, "{file}")
    }

  it should "say of a damaged file to delete it" in {
    readRefused(Files.writeString(_, "no bzip2")) shouldBe
      "damaged dump: {file}: cut short or corrupt: delete the file from the " +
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

  private val Article = PageId(1)
  private val Other = PageId(2)
  private val User = UserId(1001)
  private val Tag = Hashtag.of("#ExampleWeek").get
  private val OtherTag = Hashtag.of("#OtherWeek").get
  private val InMarch = Instant.parse("2025-03-15T12:00:00Z")
  private def ofWorks(ns: Int, all: Boolean, titles: String*) =
    Some(WantedWorks(WorksRead(Namespace(ns), titles.toSet), all))

  private val Asked = Wanted(March, Set(Article), Set(Tag), Set(User), ofWorks(250, false, "A"))

  /** A folder with the file of 2025, whose one edit is of [[Article]]. */
  private def withFile(test: Fixture => Any): Unit = temporary { folder =>
    HistoryLines.part(folder, year(2025))(HistoryLines.edit(1, InMarch)): Unit
    test(Fixture(folder, HistoryLines.site(Map.empty))): Unit
  }

  /** The edits of [[Article]], read as `asked`, and what was told meanwhile. */
  private def readAs(
      of: Fixture,
      asked: Wanted*
  )(planned: HistoryPlan => HistoryPlan = identity): (Int, Vector[String]) =
    val before = of.told.size
    val plan = planned(
      of.source.plan(Given, Map(Wikipedia -> Vector(March)), Set.empty, Set.empty, Vector.empty).get
    )
    val read = of.read(plan, asked.map(one => Map(Wikipedia -> one))*)
    read(Wikipedia).ofPages(Set(Article), March)(Article).size ->
      of.told.drop(before).filterNot(line => Planned.exists(line.startsWith))

  /** How the lines that a plan tells begin. */
  private val Planned = Vector("the history files are", "edits are read")

  private val Pass =
    "reading 2026-11.ukwiki.2025.tsv.bz2: a year of a large wiki takes a minute or more"
  private val Used =
    "uk.wikipedia: the edits that an earlier run picked from the history files are used"

  it should "tell how much is read of all the files, the whole of it at its end" in
    temporary { folder =>
      // Of the first file only the beginning is read, as the period ends there.
      val later = Vector.tabulate(3000)(n =>
        HistoryLines.edit(
          1,
          March.until.plusSeconds(n),
          "summary" -> Random(n).alphanumeric.take(20).mkString
        )
      )
      HistoryLines.part(folder, year(2025))(HistoryLines.edit(1, InMarch) +: later*): Unit
      HistoryLines.part(folder, quotes())(): Unit
      val needs = Map(Wikipedia -> Vector(March), Quotes -> Vector(March))
      // March 20, 22:00, is 78 days and 22 hours after the year began.
      val share = (78 * 24 + 22) / (365 * 24.0)
      val sizes = Vector(year(2025) -> share, quotes() -> 1.0).map((name, share) =>
        math.round(Files.size(HistorySite.place(folder, name)) * share)
      )
      for kept <- Vector(false, true) do
        val (source, _) = measuring(folder, HistoryLines.site(Map.empty))
        val plan = source.plan(Given, needs, Set.empty, Set.empty, Vector.empty).get
        source.bytes(plan, Vector(Wikipedia, Quotes)) shouldBe sizes.sum
        source.bytes(plan, Vector(Quotes)) shouldBe sizes.last
        val read = measuredBy(source, plan, folder)
        withClue(s"kept: ${kept.toString}: ") {
          read.map((_, of) => of).distinct shouldBe Vector(sizes.sum)
          val done = read.map((done, _) => done)
          done shouldBe done.sorted
          done.last shouldBe sizes.sum
          done should contain(sizes.head)
          // Only an edit after the period ends the read: before that, not all of the part is told.
          val ofFirst = done.takeWhile(_ < sizes.head)
          ofFirst.isEmpty shouldBe kept
          all(ofFirst) should be <= sizes.head - sizes.head / 100
        }
    }

  it should "count of a year's file only what lies before the end of what is asked" in
    temporary { folder =>
      val rows = 8000
      def written(name: PartName, from: String, until: String): Long =
        val first = Instant.parse(from)
        val step = Duration.between(first, Instant.parse(until)).dividedBy(rows)
        val edits = Vector.tabulate(rows)(n =>
          HistoryLines.edit(
            1,
            first.plus(step.multipliedBy(n)).truncatedTo(ChronoUnit.SECONDS),
            "summary" -> Random(n).alphanumeric.take(40).mkString
          )
        )
        HistoryLines.part(folder, name)(edits*): Unit
        Files.size(HistorySite.place(folder, name))
      val whole = written(year(2025), "2025-01-01T00:00:00Z", "2026-01-01T00:00:00Z")
      // The version ends with November, 334 days after the year began.
      val begun = written(year(2026), "2026-01-01T00:00:00Z", "2026-12-01T00:00:00Z")
      val asked = period("2025-01-01T00:00:00Z", "2026-02-01T00:00:00Z")
      val all = whole + math.round(begun * 31 / 334.0)
      val (source, _) = measuring(folder, HistoryLines.site(Map.empty))
      val plan =
        source.plan(Given, Map(Wikipedia -> Vector(asked)), Set.empty, Set.empty, Vector.empty).get
      source.bytes(plan, Vector(Wikipedia)) shouldBe all
      val measured = ConcurrentLinkedQueue[(Long, Long)]()
      source.read(
        plan,
        Vector(Map(Wikipedia -> Asked.copy(period = asked))),
        folder.resolve("cache"),
        (done, of) => measured.add(done -> of): Unit
      ): Unit
      val read = measured.asScala.toVector
      read.map((_, of) => of).distinct shouldBe Vector(all)
      val done = 0L +: read.map((done, _) => done)
      done.last shouldBe all
      withClue("evenly, a piece of the file at a time: ")(
        done.zip(done.tail).map((before, now) => now - before).max should be <= 65536L
      )
    }

  it should "tell nothing twice within a second" in temporary { folder =>
    HistoryLines.part(folder, year(2025))(HistoryLines.edit(1, InMarch)): Unit
    val files = HistoryLines.site(Map.empty).files(folder)
    val source =
      HistorySource(
        files,
        _ => (),
        () => InMarch
      )
    val plan =
      source.plan(Given, Map(Wikipedia -> Vector(March)), Set.empty, Set.empty, Vector.empty).get
    // Its first piece, and that the file is done.
    measuredBy(source, plan, folder) should have size 2
  }

  "What a read picked" should "be used by the next one of the same question, and told" in withFile {
    of =>
      readAs(of, Asked)() shouldBe (1, Vector(Pass))
      val file = HistorySite.place(of.folder, year(2025))
      Files.write(file, Array.fill(Files.size(file).toInt)('x'.toByte)): Unit
      withClue("the file, now no bzip2, is not opened: ")(
        readAs(of, Asked)() shouldBe (1, Vector(Used))
      )
  }

  it should "be used whatever the order of what is wanted, and however often" in withFile { of =>
    val more = Asked.copy(pages = (1 to 9).map(PageId(_)).toSet, tags = Set(Tag, OtherTag))
    readAs(of, Asked, more)()
    val turned = more.copy(pages = (1 to 9).reverse.map(PageId(_)).toSet, tags = Set(OtherTag, Tag))
    readAs(of, turned, Asked, turned)() shouldBe (1, Vector(Used))
  }

  it should "not be used for any other question" in {
    val others = Vector(
      "page" -> Asked.copy(pages = Set(Article, Other)),
      "tag" -> Asked.copy(tags = Set(OtherTag)),
      "account" -> Asked.copy(accounts = Set(UserId(1002))),
      "beginning" -> Asked.copy(period = March.copy(from = March.from.minusSeconds(1))),
      "end" -> Asked.copy(period = March.copy(until = March.until.plusSeconds(1))),
      "no works" -> Asked.copy(works = None),
      "works" -> Asked.copy(works = ofWorks(250, false, "A", "B")),
      "all works" -> Asked.copy(works = ofWorks(250, true, "A")),
      "namespace" -> Asked.copy(works = ofWorks(252, false, "A"))
    )
    for (what, other) <- others do
      withFile { of =>
        readAs(of, Asked)()
        withClue(s"$what: ")(readAs(of, other)() shouldBe (1, Vector(Pass)))
        withClue(s"$what, one more activity: ")(
          readAs(of, Asked, other)() shouldBe (1, Vector(Pass))
        )
        withClue("both are kept: ")(readAs(of, Asked)() shouldBe (1, Vector(Used)))
      }
  }

  it should "not be used for a file of another size, name or version, nor for one file more" in {
    def also(name: PartName)(plan: HistoryPlan)(folder: Path): HistoryPlan =
      val part = HistoryLines.part(folder, name)()
      plan.copy(parts = plan.parts.view.mapValues(_ :+ part).toMap)
    withFile { of =>
      readAs(of, Asked)()
      readAs(of, Asked)(also(year(2024))(_)(of.folder)) shouldBe
        (1, Vector(Pass.replace("2025", "2024"), Pass))
      withClue("another size: ") {
        val edit = HistoryLines.edit(1, InMarch)
        HistoryLines.part(of.folder, year(2025))(edit, edit, edit, edit): Unit
        readAs(of, Asked)() shouldBe (4, Vector(Pass))
      }
      withClue("another name: ") {
        val whole = PartName(November, "ukwiki", PartSpan.AllTime)
        val other = HistoryLines.part(of.folder, whole)(HistoryLines.edit(1, InMarch))
        readAs(of, Asked)(_.copy(parts = Map(Wikipedia -> Vector(other)))) shouldBe
          (1, Vector(Pass.replace("2025", "all-time")))
      }
      withClue("another version: ") {
        val other = HistoryLines.part(of.folder, year(2025, October))(HistoryLines.edit(1, InMarch))
        readAs(of, Asked)(_ => HistoryPlan(October, Map(Wikipedia -> Vector(other)))) shouldBe
          (1, Vector(Pass.replace("2026-11", "2026-10")))
      }
    }
  }

  it should "not be kept of a file that was replaced during the read, and told so" in temporary {
    folder =>
      val told = ConcurrentLinkedQueue[String]()
      val edit = HistoryLines.edit(1, InMarch)
      HistoryLines.part(folder, year(2025))(edit): Unit
      val files = HistoryLines.site(Map.empty).files(folder)
      val source = HistorySource(
        files,
        _.line.foreach { line =>
          told.add(line): Unit
          if line.startsWith("reading ") then
            HistoryLines.part(folder, year(2025))(edit, edit, edit, edit): Unit
        }
      )
      val plan =
        source.plan(Given, Map(Wikipedia -> Vector(March)), Set.empty, Set.empty, Vector.empty).get
      val cache = folder.resolve("cache")
      source
        .read(plan, Vector(Map(Wikipedia -> Asked)), cache, (_, _) => ())(Wikipedia)
        .size shouldBe 4
      Files.exists(cache) shouldBe false
      told.asScala.toVector.last shouldBe
        "uk.wikipedia: a history file changed while the files were read, so the edits picked from " +
        "them are not kept: the next run reads the files again"
  }

  it should "not be kept when a file is gone after the read, and told so" in temporary { folder =>
    val told = ConcurrentLinkedQueue[String]()
    val names = Vector(2024, 2025).map(year(_))
    val parts = names.map(HistoryLines.part(folder, _)(HistoryLines.edit(1, InMarch)))
    val files = HistoryLines.site(Map.empty).files(folder)
    val source = HistorySource(
      files,
      _.line.foreach { line =>
        told.add(line): Unit
        if line.startsWith(s"reading ${names.last.fileName}") then
          Files.deleteIfExists(HistorySite.place(folder, names.head)): Unit
      }
    )
    val plan = HistoryPlan(November, Map(Wikipedia -> parts))
    val cache = folder.resolve("cache")
    source
      .read(plan, Vector(Map(Wikipedia -> Asked)), cache, (_, _) => ())(Wikipedia)
      .size shouldBe 2
    Files.exists(cache) shouldBe false
    told.asScala.toVector.last shouldBe
      "uk.wikipedia: a history file is gone or cannot be looked at since the files were read, so " +
      "the edits picked from them are not kept: the next run needs all the files again"
  }

  it should "be told when it cannot be kept, and fail nothing" in withFile { of =>
    Files.writeString(of.cache, "no folder"): Unit
    for _ <- 1 to 2 do
      readAs(of, Asked)() shouldBe (
        1,
        Vector(
          Pass,
          "uk.wikipedia: the edits picked from the history files cannot be kept: " +
            "FileAlreadyExistsException: the next run reads the files again"
        )
      )
  }

  it should "not be kept of a read that fails" in withFile { of =>
    Files.writeString(HistorySite.place(of.folder, year(2025)), "no bzip2"): Unit
    a[HistoryRefused] should be thrownBy readAs(of, Asked)()
    Files.exists(of.cache) shouldBe false
  }

  it should "be kept for each wiki by itself" in withFile { of =>
    HistoryLines.part(of.folder, quotes())(): Unit
    val needs = Map(Wikipedia -> Vector(March), Quotes -> Vector(March))
    val plan = of.source.plan(Given, needs, Set.empty, Set.empty, Vector.empty).get
    def read() = of.read(plan, Map(Wikipedia -> Asked, Quotes -> Asked))
    read()
    val before = of.told.size
    read().map((wiki, index) => wiki -> index.size) shouldBe Map(Wikipedia -> 1, Quotes -> 0)
    of.told.drop(before) shouldBe Vector(Used, Used.replace(Wikipedia, Quotes))
  }
