package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.{
  ConcurrentLinkedQueue,
  CountDownLatch,
  CyclicBarrier,
  Semaphore,
  TimeUnit
}
import java.util.zip.GZIPInputStream

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.concurrent.Eventually
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Seconds, Span}
import sttp.client4.testing.{BackendStub, ResponseStub}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.{
  Completeness,
  Labels,
  Mark,
  NotCountedData,
  Report,
  ReportData
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.{
  ControlledRun,
  Example,
  FakeReads,
  FakeTables,
  HeldReads,
  HeldTables,
  HistoryLines,
  InputFiles
}
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.bots.Sites
import ua.org.wikimedia.mediawiki4s.cache.{AnswerCache, JsonAnswers}
import ua.org.wikimedia.mediawiki4s.dumps.Http
import ua.org.wikimedia.mediawiki4s.dumps.history.*
import ua.org.wikimedia.mediawiki4s.testkit.{Fixtures, TestWiki}
import ua.org.wikimedia.mediawiki4s.title.{PageRef as _, *}

/** Runs in which a person skips activities, puts them off or finishes early. */
class EngineControlSpec extends AnyFlatSpec with Matchers with Eventually with InputFiles:

  import EngineControlSpec.*
  import HistorySite.November

  private val LimitSeconds = 20L

  override implicit val patienceConfig: PatienceConfig =
    PatienceConfig(timeout = Span(LimitSeconds, Seconds))

  private val Wikipedia = "uk.wikipedia"
  private val Quotes = "uk.wikiquote"
  private val Now = Instant.parse("2026-12-05T12:00:00Z")
  private val Inside = Instant.parse("2026-03-15T12:00:00Z")

  private val Header =
    "activity\tname\tprogramme\tstart\tend\twiki\tsource\tvalue\tcounts\tcohort\twithin"

  /** An activity that lists the category of its own id. */
  private def lists(
      id: String,
      wiki: String,
      cohort: String = "",
      within: String = "",
      start: String = "2026-03-10",
      end: String = "2026-03-20"
  ): String =
    s"$id\t$id name\tcontests\t$start\t$end\t$wiki\tcategory\t$id\t\t$cohort\t$within"

  private val One = lists("one", Wikipedia)
  private val Two = lists("two", Wikipedia)
  private val Three = lists("three", Wikipedia)
  private val Quoted = lists("quoted", Quotes)

  private val Ids = Vector("one", "two", "three", "quoted", "late", "turn", "old")

  /** Who edited the article, and when: in the days of each activity. */
  private val Edited = Vector(
    "ExampleSpring" -> Instant.parse("2025-03-15T12:00:00Z"),
    "ExampleAutumn" -> Instant.parse("2025-12-25T12:00:00Z"),
    "ExampleWinter" -> Instant.parse("2026-01-05T12:00:00Z"),
    "ExampleLive" -> Inside
  )

  /** The same edits in the history files of both wikis. */
  private def across: HistorySite =
    def lines(database: String, year: Int) =
      Edited
        .filter((_, at) => at.toString.startsWith(year.toString))
        .map((name, at) =>
          HistoryLines.edit(
            1,
            at,
            "wiki" -> database,
            "user" -> name,
            "userId" -> Example.account(name, None).id.value.toString,
            "delta" -> "2000",
            "pageBegun" -> HistoryLines.time(Example.Before)
          )
        )
    val files = for
      database <- Vector("ukwiki", "ukwikiquote")
      year <- Vector(2025, 2026)
    yield PartName(November, database, PartSpan.OfYear(year)) ->
      HistoryLines.packed(lines(database, year)*)
    HistoryLines.site(files.toMap)

  /** The wikis with the edits of [[Edited]]. */
  private def edited: FakeReads = reads(Edited)

  private def wikis: FakeReads = reads(Vector("ExampleLive" -> Inside))

  private def reads(edits: Vector[(String, Instant)]): FakeReads =
    val article = Example.facts(1, "Old", "ExampleFounder", Example.Before)
    val listed = CategoryRead(Vector(PageRef(Namespace.Main, PageTitle("Old"))), 0)
    val both = Vector(Wikipedia, Quotes)
    FakeReads(
      categories = (for
        wiki <- both
        id <- Ids
      yield (wiki, id) -> listed).toMap,
      pages = both.map(wiki => (wiki, article.page.title) -> article).toMap,
      history = both
        .map(wiki =>
          (wiki, article.page.title) -> edits.map((by, at) => Example.edit(by, 2000, at))
        )
        .toMap,
      users = (for
        wiki <- both
        (name, _) <- edits
      yield (wiki, name) -> Example.account(name, Some(Example.Before))).toMap,
      userPrefixes = Map(Wikipedia -> Vector("Benutzer"))
    )

  /** The folder of a register. */
  private final class Project(register: String*):
    val dir: Path = folder()
    val out: Path = dir.resolve("report")
    private def file(name: String, rows: String*): Path = write(dir.resolve(name), rows)

    val options: Options = Options(
      2026,
      write(dir.resolve("activities.tsv"), Header +: register),
      None,
      None,
      None,
      None,
      out,
      dir.resolve("cache"),
      keep = false,
      Some(
        AffiliateFiles(
          file("p.tsv", "programme\tname\tdirection\toverlap", "contests\tC\tc\t"),
          file(
            "d.tsv",
            "direction\tname\tpeople\torganisers\tpartnerships\tpartnerships_to",
            "c\tC\t\t\t\t"
          ),
          None
        )
      ),
      Labels.English,
      HistoryChoice.Off,
      replicas = true
    )

    /** With the days of an activity in each year that has them, and small groups shown. */
    def byDays(options: Options): Options =
      options.copy(rules = Some(file("rules.tsv", "rule\tvalue", "year\tdays", "small-group\t1")))

    def data: ReportData = ReportData.read(Files.readString(out.resolve("report.json"))).get

    /** What the report's folder holds, by the files' names. */
    def files: Map[String, String] =
      Using.resource(Files.walk(out))(
        _.iterator.asScala
          .filter(Files.isRegularFile(_))
          .map(file => out.relativize(file).toString -> Files.readString(file, UTF_8))
          .toMap
      )

  /** A run of `project` over `reads` that a person can say something of. Each event is given to
    * `watch` as it is told.
    */
  private def Running(
      project: Project,
      reads: Wikis,
      site: HistorySite = HistorySite(Map.empty),
      options: Options => Options = identity,
      watch: (RunControl, RunEvent) => Unit = (_, _) => ()
  ): ControlledRun =
    ControlledRun(project.dir, options(project.options), reads, site, () => Now)(watch)

  private def skipped(id: String): NotCountedData =
    NotCountedData(
      id,
      s"$id name",
      Some("skipped"),
      Some(FailureKind.Skipped),
      programme = Some("contests")
    )

  "A skip" should "end the list that is being read, and let the wiki's next activity go on" in {
    val project = Project(One, Two)
    val reads = HeldReads(wikis, "one", "two")
    val run = Running(project, reads)
    reads.isAsked("one") shouldBe true
    run.control.skip("one") shouldBe true
    reads.isCut("one") shouldBe true
    reads.isAsked("two") shouldBe true
    reads.open("two")
    run.ended shouldBe Right(Outcome.Incomplete)
    run.counted shouldBe Vector("two")
    run.notCounted shouldBe Vector("one" -> Failure.Skipped)
    val data = project.data
    data.notCounted shouldBe Vector(skipped("one"))
    data.activities.map(_.id) shouldBe Vector("two")
    data.completeness should not be Completeness.Complete
    data.whole.get.marks should contain(Mark.Incomplete)
    data.whole.get.people.flatMap(_.exact.marks) should contain(Mark.Incomplete)
    data.whole.get.people.flatMap(_.method.marks) should contain(Mark.Incomplete)
    project.files("report.wiki") should include(
      "* “incomplete”: the total lacks 1 activity that was left out of this count on purpose: " +
        "“one name”."
    )
    project.files("notes.txt") should include("one: one name\n- Not counted: skipped\n")
  }

  it should "leave the reading of another wiki alone" in {
    val reads = HeldReads(wikis, "one", "quoted")
    val run = Running(Project(One, Quoted), reads)
    reads.isAsked("one") shouldBe true
    reads.isAsked("quoted") shouldBe true
    run.control.skip("one") shouldBe true
    reads.isCut("one") shouldBe true
    reads.open("quoted")
    run.ended shouldBe Right(Outcome.Incomplete)
    reads.left("quoted") shouldBe (0, 0)
    run.counted shouldBe Vector("quoted")
  }

  it should "keep an activity that waits from being read at all" in {
    val reads = HeldReads(wikis, "one", "two")
    val run = Running(Project(One, Two), reads)
    reads.isAsked("one") shouldBe true
    run.control.skip("two") shouldBe true
    run.control.skip("two") shouldBe true
    reads.open("one")
    run.ended shouldBe Right(Outcome.Incomplete)
    reads.left("one") shouldBe (0, 0)
    reads.left("two") shouldBe (0, 0)
    run.notCounted shouldBe Vector("two" -> Failure.Skipped)
  }

  it should "change nothing once the activity is counted, nor for one that is not there" in {
    val answers = AtomicReference(Vector.empty[Boolean])
    val reads = HeldReads(wikis, "two")
    val run = Running(Project(One, Two), reads)
    reads.isAsked("two") shouldBe true
    answers.set(
      Vector(
        run.control.skip("one"),
        run.control.later("one"),
        run.control.resume("one"),
        run.control.resume("two"),
        run.control.skip("absent")
      )
    )
    reads.open("two")
    run.ended shouldBe Right(Outcome.Done)
    answers.get.distinct shouldBe Vector(false)
    run.control.skip("two") shouldBe false
    run.control.finish() shouldBe false
  }

  it should "either have come before the count or not, never both and never neither" in {
    for _ <- 1 to Races do
      val project = Project(One, Quoted)
      val reads = HeldReads(wikis, "one")
      val run = Running(project, reads)
      reads.isAsked("one") shouldBe true
      val both = CyclicBarrier(2)
      val opener = Thread.ofVirtual.start { () =>
        both.await(): Unit
        reads.open("one")
      }
      both.await(): Unit
      val isSkipped = run.control.skip("one")
      opener.join()
      run.ended shouldBe Right(if isSkipped then Outcome.Incomplete else Outcome.Done)
      run.counted.count(_ == "one") shouldBe (if isSkipped then 0 else 1)
      run.notCounted.size shouldBe (if isSkipped then 1 else 0)
      project.data.notCounted.size shouldBe (if isSkipped then 1 else 0)
  }

  it should "find the activity counted when it comes as that is told" in {
    val answer = AtomicReference(Option.empty[Boolean])
    val run = Running(
      Project(One),
      wikis,
      watch = (control, event) =>
        event match
          case RunEvent.Counted(id, _, _) => answer.set(Some(control.skip(id)))
          case _                          => ()
    )
    run.ended shouldBe Right(Outcome.Done)
    answer.get shouldBe Some(false)
  }

  it should "be told as a skip, and not as the failure that its interrupt makes" in {
    val reads =
      HeldReads(wikis, Set("one"))(error => throw IllegalStateException("example", error))
    val run = Running(Project(One, Two), reads)
    reads.isAsked("one") shouldBe true
    run.control.skip("one") shouldBe true
    run.ended shouldBe Right(Outcome.Incomplete)
    run.notCounted shouldBe Vector("one" -> Failure.Skipped)
  }

  it should "end also a reading that swallows the interrupt" in {
    val reads = HeldReads(wikis, Set("one"))(_ => ())
    val run = Running(Project(One, Two), reads)
    reads.isAsked("one") shouldBe true
    run.control.skip("one") shouldBe true
    run.ended shouldBe Right(Outcome.Incomplete)
    run.counted shouldBe Vector("two")
    run.notCounted shouldBe Vector("one" -> Failure.Skipped)
  }

  /** The wikis with their replicas, all of which are `tables`. */
  /** The wikis, with `tables` as the replica of each. */
  private def overReplicas(tables: WikiTables): ReplicaReads =
    val codec = TitleCodec(
      Vector(
        NamespaceInfo(Namespace.Main, "", None, NamespaceInfo.Case.FirstLetter),
        NamespaceInfo(
          Namespace.Category,
          "Category",
          Some("Category"),
          NamespaceInfo.Case.FirstLetter
        )
      )
    )
    new ReplicaReads(wikis, _ => tables, _ => codec, (_, _, _) => Map.empty, () => Now)

  /** Replicas with the category of each activity, all of the one article. */
  private def replicated: FakeTables =
    val listed = Vector(FakeTables.page(1, Namespace.Main, "Old"))
    FakeTables(categories = Ids.map(id => CategoryName(id.capitalize) -> listed).toMap)

  it should "end a question to a replica, and leave the replicas to the others" in {
    val project = Project(One, Two)
    val tables = HeldTables(replicated, held = "One")
    val run = Running(project, overReplicas(tables))
    tables.isAsked shouldBe true
    run.control.skip("one") shouldBe true
    tables.isCut shouldBe true
    run.ended shouldBe Right(Outcome.Incomplete)
    run.counted shouldBe Vector("two")
    run.notCounted shouldBe Vector("one" -> Failure.Skipped)
  }

  "A replica that fails" should "end the run, also while another group is being read" in {
    val project = Project(One, Quoted)
    val tables = HeldTables(replicated, held = "Quoted", failing = Some("One"))
    val run = Running(project, overReplicas(tables))
    run.ended should matchPattern { case Right(Outcome.NoReplicas(_)) => }
    run.notCounted shouldBe empty
    Files.exists(project.out) shouldBe false
  }

  "A count over the replicas" should "tell the lists as read, and none of them as kept from before" in {
    val run = Running(Project(One, Two), overReplicas(replicated))
    run.ended shouldBe Right(Outcome.Done)
    val last = run.events.collect { case RunEvent.ActivitySteps(unit, steps) =>
      unit.activity -> steps
    }.toMap
    last.keySet shouldBe Set("one", "two")
    val lists = last.values.flatten.filter(_.step == ActivityStep.Lists)
    lists.map(of => (of.done, of.of, of.kept, of.state)).toSet shouldBe
      Set((1, Some(1), 0, StepState.Done))
    val articles = Set(ActivityStep.Beginnings, ActivityStep.Edits)
    // The other has the same article, whose answers are then kept.
    last("one")
      .filter(of => articles(of.step))
      .map(of => (of.step, of.done, of.of, of.kept))
      .toSet shouldBe articles.map((_, 1, Some(1), 0))
  }

  "A skip" should "leave the parts of a whole as they count when the whole fails" in {
    val whole = lists("one", Quotes)
    val part = lists("two", Wikipedia, within = "one")
    def of(data: ReportData) =
      (data.activities, data.whole.get.copy(notes = Vector.empty), data.completeness)
    val (failing, skipping) = (Project(whole, part), Project(whole, part))
    val inner = wikis
    val broken = new Wikis:
      export inner.{editedAnywhereBefore, hashtagTool, ready, registeredGlobally, source, timed}
      def apply(wiki: String): WikiReads =
        if wiki == Quotes then throw IllegalStateException("example") else inner(wiki)
    Running(failing, broken).ended shouldBe Right(Outcome.Incomplete)
    val reads = HeldReads(wikis, "one")
    val run = Running(skipping, reads)
    reads.isAsked("one") shouldBe true
    run.control.skip("one") shouldBe true
    run.ended shouldBe Right(Outcome.Incomplete)
    of(skipping.data) shouldBe of(failing.data)
  }

  it should "tell that the editors of an activity of a cohort are not followed" in {
    val project = Project(lists("one", Wikipedia, cohort = "yes"), Two)
    val reads = HeldReads(wikis, "one")
    val run = Running(project, reads)
    reads.isAsked("one") shouldBe true
    run.control.skip("one") shouldBe true
    run.ended shouldBe Right(Outcome.Incomplete)
    project.data.notFollowed shouldBe Vector(skipped("one").copy(programme = None))
  }

  "An activity put off" should "be read again from its start once it is continued" in {
    val project = Project(One, Two)
    val reads = HeldReads(wikis, "one", "two")
    val run = Running(project, reads)
    reads.isAsked("one") shouldBe true
    run.control.later("one") shouldBe true
    reads.isCut("one") shouldBe true
    reads.isAsked("two") shouldBe true
    reads.open("two")
    run.waits(1)
    run.isOver shouldBe false
    reads.left("one") shouldBe (0, 0)
    run.counted shouldBe Vector("two")
    run.control.resume("one") shouldBe true
    reads.isAsked("one") shouldBe true
    reads.open("one")
    run.ended shouldBe Right(Outcome.Done)
    run.counted shouldBe Vector("two", "one")
    run.notCounted shouldBe empty
    run.events.collect {
      case RunEvent.PutOff(of)  => s"${of.activity} later"
      case RunEvent.Resumed(of) => s"${of.activity} again"
    } shouldBe Vector("one later", "one again")
    // The report has the order of the register.
    project.data.activities.map(_.id) shouldBe Vector("one", "two")
    project.data.completeness shouldBe Completeness.Complete
  }

  it should "come first in its wiki's queue once it is continued" in {
    val reads = HeldReads(wikis, "one", "two", "three")
    Vector("one", "two", "three").foreach(reads.open)
    val held = HeldReads(reads, "two")
    val run = Running(Project(One, Two, Three), held)
    // The first two were let go already, so the second is held at its own gate.
    held.isAsked("two") shouldBe true
    run.control.later("three") shouldBe true
    run.control.later("two") shouldBe true
    held.isCut("two") shouldBe true
    run.waits(1)
    run.control.resume("three") shouldBe true
    eventually(run.counted shouldBe Vector("one", "three"))
    run.control.resume("two") shouldBe true
    held.isAsked("two") shouldBe true
    held.open("two")
    run.ended shouldBe Right(Outcome.Done)
    run.counted shouldBe Vector("one", "three", "two")
  }

  it should "go before those that wait" in {
    val reads = HeldReads(wikis, "one", "two")
    val run = Running(Project(One, Two, Three), reads)
    reads.isAsked("one") shouldBe true
    run.control.later("one") shouldBe true
    reads.isAsked("two") shouldBe true
    run.control.resume("one") shouldBe true
    reads.open("two")
    reads.isAsked("one") shouldBe true
    reads.open("one")
    run.ended shouldBe Right(Outcome.Done)
    run.counted shouldBe Vector("two", "one", "three")
  }

  it should "be counted once, whether that or the end of its reading came first" in {
    for _ <- 1 to Races do
      val reads = HeldReads(wikis, "one")
      val run = Running(Project(One, Quoted), reads)
      reads.isAsked("one") shouldBe true
      val both = CyclicBarrier(2)
      val opener = Thread.ofVirtual.start { () =>
        both.await(): Unit
        reads.open("one")
      }
      both.await(): Unit
      val isPutOff = run.control.later("one")
      opener.join()
      if isPutOff then
        run.waits(1)
        run.counted should not contain "one"
        run.control.resume("one") shouldBe true
        // One that was cut before it took its turn leaves that to the second reading.
        reads.open("one")
      run.ended shouldBe Right(Outcome.Done)
      run.counted.count(_ == "one") shouldBe 1
  }

  it should "let the run end once it is skipped" in {
    val reads = HeldReads(wikis, "one")
    val run = Running(Project(One, Two), reads)
    reads.isAsked("one") shouldBe true
    run.control.later("one") shouldBe true
    run.waits(1)
    run.control.skip("one") shouldBe true
    run.ended shouldBe Right(Outcome.Incomplete)
    run.counted shouldBe Vector("two")
  }

  it should "not keep the other wikis waiting" in {
    val reads = HeldReads(wikis, "one", "quoted")
    val run = Running(Project(One, Quoted), reads)
    reads.isAsked("one") shouldBe true
    run.control.later("one") shouldBe true
    run.waits(1)
    reads.isAsked("quoted") shouldBe true
    reads.open("quoted")
    eventually(run.counted shouldBe Vector("quoted"))
    run.isOver shouldBe false
    run.control.finish() shouldBe true
    run.ended shouldBe Right(Outcome.Incomplete)
    run.notCounted shouldBe Vector("one" -> Failure.Skipped)
  }

  it should "not keep a stop from ending the run" in {
    val project = Project(One, Two)
    val reads = HeldReads(wikis, "one")
    val run = Running(project, reads)
    reads.isAsked("one") shouldBe true
    run.control.later("one") shouldBe true
    run.waits(1)
    run.thread.interrupt()
    run.ended.left.map(_.getClass) shouldBe Left(classOf[InterruptedException])
    Files.exists(project.out) shouldBe false
  }

  "A stop" should "end the reading of an activity, and wait for its end" in {
    val project = Project(One)
    val reads = HeldReads(wikis, "one")
    val run = Running(project, reads)
    reads.isAsked("one") shouldBe true
    run.thread.interrupt()
    run.ended.left.map(_.getClass) shouldBe Left(classOf[InterruptedException])
    reads.left("one") shouldBe (0, 1)
    run.notCounted shouldBe empty
    Files.exists(project.out) shouldBe false
  }

  // The wikis' own answers, kept under those of the reads

  /** Runs over the real reads of wikis that have nothing, whose listings of the categories `ids`
    * wait to be let go. The wikis' answers are kept in the project's folder.
    */
  private final class Asked(project: Project, swallows: Boolean, ids: String*):
    private val asked = ids.map(id => titleOf(id) -> Semaphore(0)).toMap
    private val open = ids.map(id => titleOf(id) -> Semaphore(0)).toMap
    private val requests = ConcurrentLinkedQueue[String]()
    private val answers = AnswerCache(project.options.cache, None, () => Now)

    private val wiki = BackendStub.synchronous.whenAnyRequest.thenRespondF { request =>
      val params = request.uri.params.toMap
      requests.add(params.getOrElse("cmtitle", params.getOrElse("meta", "other"))): Unit
      for title <- params.get("cmtitle").filter(asked.contains) do
        asked(title).release()
        try open(title).acquire()
        // The answer comes all the same, just as the reader is told to end.
        catch case _: InterruptedException if swallows => Thread.currentThread.interrupt()
      val body =
        if params.get("meta").contains("siteinfo") then Fixtures.load("/siteinfo", "site")
        else """{"batchcomplete":true,"query":{"categorymembers":[],"pages":[]}}"""
      ResponseStub.adjust(body)
    }

    private val tool =
      HashtagTool(Http(wiki, UserAgent("Example/1.0 (https://example.org)"), _ => ()))

    val run: ControlledRun = Running(
      project,
      LiveReads(
        site =>
          Sites.reader(
            None,
            TestWiki.config.copy(endpoint = site.endpoint),
            answers.over(JsonAnswers(wiki))
          ),
        tool,
        Some(answers)
      )
    )

    private def titleOf(id: String): String = s"Category:$id"
    def isAsked(id: String): Boolean =
      asked(titleOf(id)).tryAcquire(LimitSeconds, TimeUnit.SECONDS)
    def letGo(id: String): Unit = open(titleOf(id)).release()
    def listings(id: String): Int = requests.asScala.count(_ == titleOf(id))

  /** The kept files, each read to its end, so that half a one fails. */
  private def keptIn(project: Project): Vector[String] =
    Using.resource(Files.list(project.options.cache))(_.iterator.asScala.toVector).map { file =>
      Using.resource(GZIPInputStream(Files.newInputStream(file)))(_.readAllBytes()): Unit
      file.getFileName.toString
    }

  /** Ends the listing of "one" by `act` in both ways an interrupt may end it, which `ended` then
    * looks at, and counts anew.
    */
  private def cutThenCounted(act: ControlledRun => Unit)(
      ended: (Project, ControlledRun) => Unit
  ): Unit =
    for swallows <- Vector(false, true) do
      withClue(s"swallows: ${swallows.toString}: ") {
        val project = Project(One)
        val first = Asked(project, swallows, "one")
        first.isAsked("one") shouldBe true
        act(first.run)
        ended(project, first.run)
        every(keptIn(project)) should not endWith ".part"
        val again = Asked(project, swallows = false, "one")
        // An answer that came whole before the end is kept, and is not asked for again.
        if !swallows then again.isAsked("one") shouldBe true
        again.letGo("one")
        again.run.ended shouldBe Right(Outcome.Done)
        again.run.counted shouldBe Vector("one")
      }

  "A question to a wiki whose answers are kept" should "end when its activity is skipped" in
    cutThenCounted(_.control.skip("one") shouldBe true) { (_, run) =>
      run.ended shouldBe Right(Outcome.NothingCounted)
      run.counted shouldBe empty
    }

  it should "end when the count is stopped, which writes no report" in
    cutThenCounted(_.thread.interrupt()) { (project, run) =>
      run.ended.left.map(_.getClass) shouldBe Left(classOf[InterruptedException])
      Files.exists(project.out) shouldBe false
    }

  it should "be asked again when its activity was put off" in {
    val project = Project(One)
    val asked = Asked(project, swallows = false, "one")
    asked.isAsked("one") shouldBe true
    asked.run.control.later("one") shouldBe true
    asked.run.waits(1)
    every(keptIn(project)) should not endWith ".part"
    asked.run.control.resume("one") shouldBe true
    asked.isAsked("one") shouldBe true
    asked.letGo("one")
    asked.run.ended shouldBe Right(Outcome.Done)
    asked.listings("one") shouldBe 2
  }

  it should "leave the question of another activity as it is when its own is cut" in {
    for swallows <- Vector(false, true) do
      withClue(s"swallows: ${swallows.toString}: ") {
        val project = Project(One, Quoted)
        val asked = Asked(project, swallows, "one", "quoted")
        asked.isAsked("one") shouldBe true
        asked.isAsked("quoted") shouldBe true
        // Both are inside a question; only that of "one" ends.
        asked.run.control.skip("one") shouldBe true
        asked.letGo("quoted")
        asked.run.ended shouldBe Right(Outcome.Incomplete)
        asked.run.counted shouldBe Vector("quoted")
        asked.run.notCounted shouldBe Vector("one" -> Failure.Skipped)
        asked.listings("quoted") shouldBe 1
        every(keptIn(project)) should not endWith ".part"
        // What the other was answered is kept whole.
        val again = Asked(project, swallows = false)
        again.run.ended shouldBe Right(Outcome.Done)
        again.listings("quoted") shouldBe 0
        if !swallows then again.listings("one") shouldBe 1
      }
  }

  "What the wikis are asked before the activities are known" should "end when the count is stopped" in {
    val project = Project(
      One,
      s"named\tNamed\tcontests\t2026-03-10\t2026-03-20\t$Wikipedia\taccounts\tpeople.txt\t\t\t"
    )
    write(project.dir.resolve("people.txt"), Vector("Benutzer:ExampleUser")): Unit
    val (asked, open) = (CountDownLatch(1), CountDownLatch(1))
    val inner = wikis
    val reads = new Wikis:
      export inner.{editedAnywhereBefore, hashtagTool, ready, registeredGlobally, source, timed}
      def apply(wiki: String): WikiReads =
        val under = inner(wiki)
        new WikiReads:
          export under.{userPages as _, *}
          def userPages: Vector[String] =
            asked.countDown()
            open.await()
            under.userPages
    val run = Running(project, reads)
    asked.await(LimitSeconds, TimeUnit.SECONDS) shouldBe true
    run.events shouldBe Vector(RunEvent.AskingUserPages)
    // There is nothing to skip or to finish with yet.
    (run.control.skip("one"), run.control.finish()) shouldBe (false, false)
    run.thread.interrupt()
    run.ended.left.map(_.getClass) shouldBe Left(classOf[InterruptedException])
    Files.exists(project.out) shouldBe false
  }

  "Finishing" should "skip the rest and count those whose lists are read, from the files" in {
    val line = HistoryLines.edit(
      1,
      Inside,
      "user" -> "ExampleFiled",
      "userId" -> "7001",
      "delta" -> "2000",
      "pageBegun" -> HistoryLines.time(Example.Before)
    )
    val file = PartName(November, "ukwiki", PartSpan.OfYear(2026))
    val site = HistoryLines.site(Map(file -> HistoryLines.packed(line)))
    val project = Project(One, Two, Three)
    val reads = HeldReads(wikis, "two")
    val run = Running(project, reads, site, _.copy(history = HistoryChoice.Newest))
    reads.isAsked("two") shouldBe true
    // Its lists are read: it is counted without a question to a person.
    run.control.skip("one") shouldBe false
    run.control.later("one") shouldBe false
    run.control.finish() shouldBe true
    reads.isCut("two") shouldBe true
    run.ended shouldBe Right(Outcome.Incomplete)
    run.counted shouldBe Vector("one")
    run.notCounted shouldBe Vector("two" -> Failure.Skipped, "three" -> Failure.Skipped)
    project.files("local/people.tsv") should include("one\tExampleFiled")
    project.data.notCounted shouldBe Vector(skipped("two"), skipped("three"))
  }

  it should "count a list that ends at the same time, or skip it" in {
    for _ <- 1 to Races do
      val project = Project(One, Quoted)
      val reads = HeldReads(wikis, "one")
      val run = Running(project, reads)
      reads.isAsked("one") shouldBe true
      eventually(run.counted shouldBe Vector("quoted"))
      val both = CyclicBarrier(2)
      val opener = Thread.ofVirtual.start { () =>
        both.await(): Unit
        reads.open("one")
      }
      both.await(): Unit
      val hasSkipped = run.control.finish()
      opener.join()
      run.ended shouldBe Right(if hasSkipped then Outcome.Incomplete else Outcome.Done)
      run.counted.contains("one") shouldBe !hasSkipped
      project.data.notCounted.map(_.id) shouldBe (if hasSkipped then Vector("one")
                                                  else Vector.empty)
  }

  it should "make no report when nothing is counted" in {
    val project = Project(One, Two)
    val reads = HeldReads(wikis, "one")
    val run = Running(project, reads)
    reads.isAsked("one") shouldBe true
    run.control.finish() shouldBe true
    run.ended shouldBe Right(Outcome.NothingCounted)
    run.events should not contain RunEvent.Writing
    Files.exists(project.out) shouldBe false
  }

  it should "make no report when all fail but one whose cohort alone was left out" in {
    val old = lists("old", Quotes, cohort = "yes", start = "2025-03-10", end = "2025-03-20")
    val project = Project(One, old)
    val under = wikis
    val broken = new Wikis:
      export under.{editedAnywhereBefore, hashtagTool, ready, registeredGlobally, source, timed}
      def apply(wiki: String): WikiReads =
        if wiki == Wikipedia then throw IOException("no wiki") else under(wiki)
    val reads = HeldReads(broken, "old")
    val run = Running(project, reads)
    reads.isAsked("old") shouldBe true
    run.control.finish() shouldBe true
    run.ended shouldBe Right(Outcome.NothingCounted)
    run.events should contain(RunEvent.CohortNotCounted("old", "skipped"))
    Files.exists(project.out) shouldBe false
  }

  /** An activity whose days are not all in the files yet, so it is read from the wiki alone. */
  private val Late = lists("late", Quotes, start = "2026-12-01", end = "2026-12-03")

  /** A run with the files of `Wikipedia`, in which `One` is read from them and `Late` is not. */
  private def withFiles(reads: Wikis, watch: (RunControl, RunEvent) => Unit): ControlledRun =
    Running(Project(One, Late), reads, across, _.copy(history = HistoryChoice.Newest), watch)

  it should "skip what still waits while the history is read, and leave the rest" in {
    val answer = AtomicReference(Vector.empty[Boolean])
    val reads = HeldReads(wikis, "late")
    val run = withFiles(
      reads,
      (control, event) =>
        event match
          case RunEvent.Reading(_) =>
            reads.isAsked("late") shouldBe true
            answer.updateAndGet(_ :+ control.finish()): Unit
          case _ => ()
    )
    run.ended shouldBe Right(Outcome.Incomplete)
    answer.get.headOption shouldBe Some(true)
    answer.get.drop(1).distinct should (be(empty) or be(Vector(false)))
    run.counted shouldBe Vector("one")
    run.notCounted shouldBe Vector("late" -> Failure.Skipped)
  }

  "One read from the wikis alone" should "be skipped while the others are counted by files" in {
    val reads = HeldReads(wikis, "late")
    val run = withFiles(reads, (_, _) => ())
    reads.isAsked("late") shouldBe true
    eventually(run.counted shouldBe Vector("one"))
    run.control.skip("one") shouldBe false
    run.control.skip("late") shouldBe true
    reads.isCut("late") shouldBe true
    run.ended shouldBe Right(Outcome.Incomplete)
    run.notCounted shouldBe Vector("late" -> Failure.Skipped)
  }

  private def held(outcome: Either[Throwable, Outcome]): HeldReport = outcome match
    case Right(Outcome.Held(report)) => report
    case other                       => fail(s"not held: $other")

  /** A project with a whole report, and a run of it again in which `one` is skipped. */
  private def partialOver(project: Project): HeldReport =
    Running(project, wikis).ended shouldBe Right(Outcome.Done)
    val reads = HeldReads(wikis, "one")
    // Without the saved answers, so that the list is asked for.
    val run = Running(project, reads, options = _.copy(cache = folder()))
    reads.isAsked("one") shouldBe true
    run.control.skip("one") shouldBe true
    held(run.ended)

  "A partial report" should "be held while the year has a report, and written when asked" in {
    val project = Project(One, Two)
    val report = partialOver(project)
    val before = project.files
    project.data.notCounted shouldBe empty
    report.data.notCounted shouldBe Vector(skipped("one"))
    report.data.activities.map(_.id) shouldBe Vector("two")
    project.files shouldBe before
    val told = ConcurrentLinkedQueue[RunEvent]()
    report.save(told.add(_): Unit) shouldBe Outcome.Incomplete
    told.asScala.toVector should contain(RunEvent.Written)
    project.data shouldBe report.data
  }

  it should "not write over differences that a person changed since" in {
    val project = Project(One, Two)
    val report = partialOver(project)
    val differences = project.out.resolve("local/differences.tsv")
    val changed = Files.readString(differences) + "# looked at\n"
    Files.writeString(differences, changed)
    report.save(_ => ()) shouldBe Outcome.Incomplete
    Files.readString(differences) shouldBe changed
    project.files.keySet should contain("local/differences-new.tsv")
  }

  it should "be held as counted from the decisions as they are on disk" in {
    val project = Project(One, Two)
    Running(project, wikis).ended shouldBe Right(Outcome.Done)
    val differences = project.out.resolve("local/differences.tsv")
    write(
      differences,
      Vector(
        "activity\trule\taccount\tdecision\treason",
        "two\tnew\tBenutzer:ExampleLive\tleave-out\t"
      )
    ): Unit
    def withDecisions(options: Options) = options.copy(decisions = Some(differences))
    def changed(data: ReportData) = Fingerprint.changedSince(data, withDecisions(project.options))
    val reads = HeldReads(wikis, "one")
    val run =
      Running(project, reads, options = withDecisions(_).copy(cache = folder()))
    reads.isAsked("one") shouldBe true
    run.control.skip("one") shouldBe true
    val report = held(run.ended)
    changed(report.data) shouldBe empty
    every(run.soFar.map(of => changed(of.data(Set.empty)))) shouldBe empty
    // The file is then written with the names as they were read.
    report.save(_ => ()) shouldBe Outcome.Incomplete
    Files.readString(differences) should include("two\tnew\tExampleLive\t")
    changed(project.data) shouldBe empty
  }

  /** One across the new year whose editors are followed: its days of a year are counted for that,
    * and all of them once more for its cohort.
    */
  private val Turn =
    lists("turn", Wikipedia, cohort = "yes", start = "2025-12-20", end = "2026-01-10")

  "An activity counted for its year and for its cohort" should "be skipped for both" in {
    val project = Project(Turn, Two)
    val reads = HeldReads(edited, "turn")
    val run = Running(project, reads, options = project.byDays)
    reads.isAsked("turn") shouldBe true
    run.control.skip("turn") shouldBe true
    run.control.skip("turn") shouldBe true
    run.ended shouldBe Right(Outcome.Incomplete)
    reads.left("turn") shouldBe (0, 1)
    run.counted shouldBe Vector("two")
    run.notCounted shouldBe Vector("turn" -> Failure.Skipped)
    run.events should contain(RunEvent.CohortNotCounted("turn", "skipped"))
    project.data.notCounted shouldBe Vector(skipped("turn"))
    project.data.notFollowed shouldBe Vector(skipped("turn").copy(programme = None))
  }

  it should "be put off for both, and count as ever once it is continued" in {
    val (project, plain) = (Project(Turn, Two), Project(Turn, Two))
    val reads = HeldReads(edited, "turn")
    val run = Running(project, reads, options = project.byDays)
    reads.isAsked("turn") shouldBe true
    run.control.later("turn") shouldBe true
    run.control.later("turn") shouldBe true
    run.waits(1)
    run.counted shouldBe Vector("two")
    run.events should not contain RunEvent.CohortCounted("turn")
    run.control.resume("turn") shouldBe true
    run.control.resume("turn") shouldBe false
    reads.open("turn")
    run.ended shouldBe Right(Outcome.Done)
    run.counted shouldBe Vector("two", "turn")
    run.events should contain(RunEvent.CohortCounted("turn"))
    without(plain, edited, HistorySite(Map.empty), plain.byDays): Unit
    project.files shouldBe plain.files
  }

  it should "be left as it is once its year is counted" in {
    val answers = AtomicReference(Vector.empty[Boolean])
    val project = Project(Turn)
    val run = Running(
      project,
      edited,
      options = project.byDays,
      watch = (control, event) =>
        event match
          case RunEvent.Counted(id, _, _) =>
            answers.set(Vector(control.skip(id), control.later(id), control.resume(id)))
          case _ => ()
    )
    run.ended shouldBe Right(Outcome.Done)
    answers.get shouldBe Vector(false, false, false)
    project.data.notFollowed shouldBe empty
  }

  /** The events and the outcome of a run of `project` without a control, as the command line's. */
  private def without(
      project: Project,
      reads: Wikis,
      site: HistorySite,
      options: Options => Options
  ): (Outcome, Vector[RunEvent]) =
    val heard = ConcurrentLinkedQueue[RunEvent]()
    val files = site.files(project.dir.resolve("history"))
    val history = HistorySource(files, heard.add(_): Unit)
    val outcome =
      Engine(reads, history, heard.add(_): Unit, () => Now).run(options(project.options))
    (outcome, heard.asScala.toVector)

  private val WithoutUse = Vector(
    "days of two years, counted for the cohort too" -> Vector(Turn, Two),
    "parts and wholes" -> Vector(
      One,
      lists("two", Wikipedia, within = "one"),
      lists("quoted", Quotes, within = "one")
    ),
    "two groups that share a wiki each" -> Vector(
      One,
      Quoted,
      Two,
      lists("three", Quotes, cohort = "yes")
    ),
    "a cohort of the year before" -> Vector(
      One,
      lists("old", Wikipedia, cohort = "yes", start = "2025-03-10", end = "2025-03-20")
    )
  )

  "A control that nobody uses" should "write the same report, file for file" in {
    for
      (name, register) <- WithoutUse
      choice <- Vector(HistoryChoice.Off, HistoryChoice.Newest)
    do
      withClue(s"$name, $choice: ") {
        val (used, plain) = (Project(register*), Project(register*))
        def of(project: Project)(options: Options) =
          project.byDays(options).copy(history = choice)
        val run = Running(used, edited, across, of(used))
        val (outcome, events) = without(plain, edited, across, of(plain))
        outcome shouldBe Outcome.Done
        run.ended shouldBe Right(outcome)
        // The groups go on at once, so their events have no order of their own.
        run.events should contain theSameElementsAs events
        used.files shouldBe plain.files
        // Not only a header, so that people of other days would be seen.
        used.files("local/people.tsv").linesIterator.size should be > 1
      }
  }

  it should "count of a year only the days that are in it" in {
    val project = Project(Turn, Two)
    Running(project, edited, options = project.byDays).ended shouldBe Right(Outcome.Done)
    project.files("local/people.tsv") should include("turn\tExampleWinter")
    project.files("local/people.tsv") should not include "ExampleAutumn"
  }

  it should "change neither what is told nor what is written" in {
    val (with_, without) = (Project(One, Two, Three), Project(One, Two, Three))
    val run = Running(with_, wikis)
    run.ended shouldBe Right(Outcome.Done)
    val heard = ConcurrentLinkedQueue[RunEvent]()
    val files = HistorySite(Map.empty).files(without.dir.resolve("history"))
    val history =
      HistorySource(files, heard.add(_): Unit)
    Engine(wikis, history, heard.add(_): Unit, () => Now).run(without.options) shouldBe Outcome.Done
    run.events shouldBe heard.asScala.toVector
    with_.files shouldBe without.files
  }

  /** The same run, compared with a target for the year and one for the programme. */
  private def withTargets(project: Project)(options: Options): Options =
    val rows = Vector("2026\teditors\t\t10\t", "2026\teditors\tcontests\t1\t")
    val file = write(
      project.dir.resolve("targets.tsv"),
      "year\tmetric\tprogramme\ttarget\tbasis" +: rows
    )
    options.copy(affiliate = options.affiliate.map(_.copy(targets = Some(TargetsFile(file, None)))))

  private def waiting(id: String): NotCountedData =
    NotCountedData(
      id,
      s"$id name",
      Some("not counted yet"),
      Some(FailureKind.Waiting),
      programme = Some("contests")
    )

  private val Reading = Vector(HistoryChoice.Off, HistoryChoice.Newest)

  "What is counted so far" should "be told with the targets before anything is read" in {
    for choice <- Reading do
      val project = Project(One, Two)
      val reads = HeldReads(wikis, "one", "two")
      val run = Running(
        project,
        reads,
        across,
        options => withTargets(project)(options).copy(history = choice)
      )
      reads.isAsked("one") shouldBe true
      val data = run.soFar.head.data(Set.empty)
      run.soFar.map(_.done) shouldBe Vector(0)
      data.activities shouldBe empty
      data.notCounted shouldBe Vector(waiting("one"), waiting("two"))
      data.whole.get.targets.map(of => (of.programme, of.target, of.reached.value)) shouldBe
        Vector((None, 10, None), (Some("contests"), 1, None))
      data.whole.get.targets.flatMap(_.reached.marks).distinct shouldBe
        Vector(Mark.Incomplete, Mark.Waiting)
      Vector("one", "two").foreach(reads.open)
      run.ended shouldBe Right(Outcome.Done)
  }

  it should "be the finished report once all is counted, and hold what each lacks before" in {
    for choice <- Reading do
      val project = Project(One, Quoted, lists("two", Wikipedia, within = "one"))
      val run = Running(
        project,
        edited,
        across,
        options => withTargets(project)(options).copy(history = choice)
      )
      run.ended shouldBe Right(Outcome.Done)
      run.soFar.map(_.done) shouldBe Vector(0, 1, 2, 3)
      run.soFar.last.data(Set.empty) shouldBe project.data
      for of <- run.soFar do
        val data = of.data(Set.empty)
        data.activities should have size of.done.toLong
        data.notCounted.map(_.failure).distinct shouldBe
          Option.when(of.done < 3)(Some(FailureKind.Waiting)).toVector
        val (counted, others) = (data.activities.map(_.id), data.notCounted.map(_.id))
        counted ++ others should contain theSameElementsAs Vector("one", "quoted", "two")
        // By the register's order, whichever came first.
        counted shouldBe Vector("one", "quoted", "two").filter(counted.contains)
  }

  it should "have what a person skipped as skipped, and the rest as waiting" in {
    val reads = HeldReads(wikis, "one", "two", "three")
    val run = Running(Project(One, Two, Three), reads)
    reads.isAsked("one") shouldBe true
    reads.open("one")
    reads.isAsked("two") shouldBe true
    run.control.skip("two") shouldBe true
    reads.isAsked("three") shouldBe true
    run.soFar.map(_.done) shouldBe Vector(0, 1)
    val data = run.soFar.last.data(Set("two"))
    data.activities.map(_.id) shouldBe Vector("one")
    data.notCounted shouldBe Vector(skipped("two"), waiting("three"))
    reads.open("three")
    run.ended shouldBe Right(Outcome.Incomplete)
    // What is counted stays so, whatever is said to be skipped.
    run.soFar.last.data(Set("two", "one")) shouldBe run.soFar.last.data(Set("two"))
  }

  it should "have an activity that could not be counted, with why" in {
    val lost = lists("lost", Quotes)
    val inner = wikis
    val reads = new Wikis:
      export inner.{editedAnywhereBefore, hashtagTool, ready, registeredGlobally, source, timed}
      def apply(wiki: String): WikiReads =
        if wiki == Quotes then throw IllegalStateException("example") else inner(wiki)
    val run = Running(Project(One, lost), reads)
    run.ended shouldBe Right(Outcome.Incomplete)
    run.soFar.map(_.done) shouldBe Vector(0, 1, 2)
    val why = run.notCounted.toMap.apply("lost")
    run.soFar.last.data(Set.empty).notCounted shouldBe
      Vector(NotCountedData("lost", "lost name", Some(why.why), Some(why.kind)))
  }

  it should "leave out what is counted for a cohort alone, and who edited later" in {
    val old = lists("old", Wikipedia, cohort = "yes", start = "2025-03-10", end = "2025-03-20")
    val run = Running(Project(One, old), edited)
    run.ended shouldBe Right(Outcome.Done)
    run.soFar.map(_.done) shouldBe Vector(0, 1)
    run.soFar.last.data(Set.empty).activities.map(_.id) shouldBe Vector("one")
  }

  it should "give an activity's people from memory, and name nobody otherwise" in {
    val project = Project(One, Quoted)
    val run = Running(project, wikis)
    run.ended shouldBe Right(Outcome.Done)
    val last = run.soFar.last
    last.people("one").get.map(_.account) shouldBe Vector("ExampleLive")
    last.people("one") shouldBe
      Report.readPeople(project.out.resolve("local/people.tsv")).map(_.filter(_.activity == "one"))
    last.people("absent") shouldBe None
    run.soFar.head.people("one") shouldBe None
    s"$last ${last.data(Set.empty)}" should not include "ExampleLive"
  }

private object EngineControlSpec:
  private val Races = 100
