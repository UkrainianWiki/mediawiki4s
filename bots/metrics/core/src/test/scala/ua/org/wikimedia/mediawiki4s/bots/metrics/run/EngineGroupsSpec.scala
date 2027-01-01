package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import java.nio.file.Files
import java.util.concurrent.{CountDownLatch, Semaphore, TimeUnit}

import org.scalatest.concurrent.Eventually
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Seconds, Span}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.{AccountFacts, WikiReads, Wikis}
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.ReportData
import ua.org.wikimedia.mediawiki4s.bots.metrics.{
  ControlledRun,
  HeldReads,
  HistoryLines,
  SeveralWikis
}
import ua.org.wikimedia.mediawiki4s.dumps.history.*

/** Runs whose activities are in several groups, which share no wiki: each goes its own way through
  * its lists, the pass over the history files of its wikis and its counting. What one group waits
  * for is held by a gate, and the others are seen to go on.
  */
class EngineGroupsSpec extends AnyFlatSpec with Matchers with Eventually with SeveralWikis:

  import EngineGroupsSpec.*
  import RunEvent.*

  override implicit val patienceConfig: PatienceConfig =
    PatienceConfig(timeout = Span(LimitSeconds, Seconds))

  private val One = articles("one", Wikipedia)
  private val Two = articles("two", Wikipedia)
  private val Quoted = articles("quoted", Quotes)
  private val Meeting = typed("meeting")

  private def site: HistorySite = HistoryLines.site(Contents)

  /** Something that a run comes to, and goes on from once it is let. */
  private final class Gate:
    private val come = Semaphore(0)
    private val open = CountDownLatch(1)

    /** Waits here, unless it was let go. */
    def pass(): Unit =
      come.release()
      open.await()

    def isReached: Boolean = come.tryAcquire(LimitSeconds, TimeUnit.SECONDS)
    def letGo(): Unit = open.countDown()

  private def running(
      project: Project,
      reads: Wikis,
      site: HistorySite = site,
      options: Project => Options = _.options
  )(watch: PartialFunction[RunEvent, Unit]): ControlledRun =
    ControlledRun(project.dir, options(project), reads, site, () => Now)((_, event) =>
      watch.applyOrElse(event, _ => ())
    )

  /** What `gate` does as the pass comes to a file of `database`. */
  private def atFile(database: String, gate: Gate): PartialFunction[RunEvent, Unit] =
    case Reading(file) if file.contains(s".$database.") => gate.pass()

  private def isRead(run: ControlledRun, id: String): Boolean =
    run.events.exists {
      case ListsRead(`id`, _) => true
      case _                  => false
    }

  /** The report of the same run that nobody held or changed. */
  private def plain(register: Vector[String], options: Project => Options): Map[String, String] =
    val project = Project(register*)
    running(project, wikis, options = options)(PartialFunction.empty).ended shouldBe
      Right(Outcome.Done)
    project.files

  "An activity that is typed" should "be counted before the history files are chosen" in {
    val gate = Gate()
    val listing = HistorySite.page("""<a href="2026-11/">2026-11/</a>""")
    val slow = HistoryLines.site(
      Contents,
      Map(HistorySite.Root -> (() =>
        gate.pass()
        listing()
      ))
    )
    val reads = wikis
    val project = Project(One, Meeting, typed("training"))
    val run = running(project, reads, slow)(PartialFunction.empty)
    gate.isReached shouldBe true
    run.counted shouldBe Vector("meeting", "training")
    run.soFar.last.done shouldBe 2
    run.soFar.last.data(Set.empty).activities.map(_.id) shouldBe Vector("meeting", "training")
    reads.calls shouldBe empty
    gate.letGo()
    run.ended shouldBe Right(Outcome.Done)
    run.counted shouldBe Vector("meeting", "training", "one")
    project.files.keySet shouldBe
      plain(Vector(One, Meeting, typed("training")), _.options).keySet
    ReportData.read(project.files("report.json")).get.activities shouldBe
      run.soFar.last.data(Set.empty).activities
  }

  it should "be counted while a list is read, also without the history files" in {
    val reads = HeldReads(wikis, "one")
    val run = running(Project(One, Meeting), reads, options = _.withoutHistory) {
      PartialFunction.empty
    }
    reads.isAsked("one") shouldBe true
    run.counted shouldBe Vector("meeting")
    reads.open("one")
    run.ended shouldBe Right(Outcome.Done)
  }

  "A group" should "be counted from its files while the list of another is read" in {
    val reads = HeldReads(wikis, "one")
    val run = running(Project(One, Quoted), reads)(PartialFunction.empty)
    reads.isAsked("one") shouldBe true
    eventually(run.counted shouldBe Vector("quoted"))
    run.isOver shouldBe false
    reads.open("one")
    run.ended shouldBe Right(Outcome.Done)
    run.counted shouldBe Vector("quoted", "one")
  }

  it should "be read and counted while the files of another are" in {
    val gate = Gate()
    val run = running(
      Project(One, photos("photos"), ongoing("late", Quotes)),
      wikis
    )(atFile("ukwiki", gate))
    gate.isReached shouldBe true
    eventually(run.counted.toSet shouldBe Set("photos", "late"))
    gate.letGo()
    run.ended shouldBe Right(Outcome.Done)
  }

  it should "count what needs no files while those of its wiki are read" in {
    val gate = Gate()
    val run = running(Project(One, ongoing("late", Wikipedia)), wikis)(atFile("ukwiki", gate))
    gate.isReached shouldBe true
    eventually(run.counted shouldBe Vector("late"))
    gate.letGo()
    run.ended shouldBe Right(Outcome.Done)
    run.counted shouldBe Vector("late", "one")
  }

  /** The passes as they began and ended. */
  private def passes(run: ControlledRun): Vector[(String, Vector[String])] =
    run.events.collect {
      case PassBegun(wikis) => "begun" -> wikis
      case PassEnded(wikis) => "ended" -> wikis
    }

  "The passes over the files" should "be made one at a time, as the groups come to them" in {
    val gate = Gate()
    val reads = HeldReads(wikis, "one", "quoted")
    val run =
      running(Project(Vector(One, Quoted) ++ Proofread*), reads)(atFile("ukwikiquote", gate))
    reads.open("quoted")
    gate.isReached shouldBe true
    reads.open("one")
    eventually((isRead(run, "one"), isRead(run, "scans")) shouldBe (true, true))
    passes(run).filter((what, _) => what == "begun").last shouldBe ("begun", Vector(Quotes))
    gate.letGo()
    run.ended shouldBe Right(Outcome.Done)
    val all = passes(run)
    all.size shouldBe 6
    all.grouped(2).foreach { pair =>
      pair.map((what, _) => what) shouldBe Vector("begun", "ended")
      pair.map((_, wikis) => wikis).distinct.size shouldBe 1
    }
    val told = run.events.collectFirst { case Passes(all) => all }.get
    told.map(of => of.wikis -> of.units.map(_.activity)).toSet shouldBe Set(
      Vector(Wikipedia) -> Vector("one"),
      Vector(Quotes) -> Vector("quoted"),
      Vector(Scans) -> Vector("scans")
    )
    told.find(_.wikis == Vector(Quotes)).get.bytes shouldBe Contents(QuotesFile).length
    run.events.collect { case PassMeasured(Vector(Quotes), done, of) => done -> of }.last shouldBe
      (Contents(QuotesFile).length, Contents(QuotesFile).length)
  }

  they should "read each file once, for the lists and for the windows of every cohort" in {
    val cohorts = Vector(Old, articles("quoted", Quotes, cohort = "yes"), One, Two, Turn)
    val project = Project(cohorts*)
    val run = running(project, wikis, options = _.byDays)(PartialFunction.empty)
    run.ended shouldBe Right(Outcome.Done)
    val read = run.events.collect { case Reading(file) => file }
    read.sorted shouldBe (WikipediaYears :+ QuotesFile).map(_.fileName).sorted
    project.files shouldBe plain(cohorts, _.byDays)
    // Nobody is asked about later edits of whom the files tell.
    run.events.collect { case LaterEdits(id, _, _, _) => id } shouldBe empty
  }

  /** The site with a file of `Quotes` that is cut short. */
  private def damaged: HistorySite =
    HistoryLines.site(Contents.updated(QuotesFile, Contents(QuotesFile).dropRight(20)))

  "A file that cannot be read" should "end every group, whatever it waits for" in {
    val gate = Gate()
    val reads = HeldReads(wikis, "photos", "large")
    val project = Project(
      Vector(One, Quoted, photos("photos"), articles("large", Large)) ++ Proofread*
    )
    val run = running(project, reads, damaged)(atFile("ukwikiquote", gate))
    gate.isReached shouldBe true
    // One group is at a list, one was put off, and one waits for its pass or has had it.
    reads.isAsked("photos") shouldBe true
    reads.isAsked("large") shouldBe true
    run.control.later("large") shouldBe true
    eventually(isRead(run, "one") shouldBe true)
    run.waits(1)
    gate.letGo()
    run.ended should matchPattern { case Right(Outcome.NoHistory(_)) => }
    reads.isCut("photos") shouldBe true
    run.notCounted shouldBe empty
    run.events.last should matchPattern { case NoHistory(_) => }
    Files.exists(project.out) shouldBe false
  }

  it should "end the group also when its reads give the interrupt another name" in {
    val gate = Gate()
    val reads = HeldReads(wikis, Set("photos"))(error => throw IllegalStateException("x", error))
    val project = Project(Quoted, photos("photos"), photos("pictures"))
    val run = running(project, reads, damaged)(atFile("ukwikiquote", gate))
    gate.isReached shouldBe true
    reads.isAsked("photos") shouldBe true
    gate.letGo()
    run.ended should matchPattern { case Right(Outcome.NoHistory(_)) => }
    run.notCounted shouldBe empty
    run.counted shouldBe empty
  }

  "An activity put off" should "hold up its own group alone" in {
    val register = Vector(One, Two, Quoted, photos("photos"), Meeting)
    val reads = HeldReads(wikis, "one")
    val project = Project(register*)
    val run = running(project, reads)(PartialFunction.empty)
    reads.isAsked("one") shouldBe true
    run.control.later("one") shouldBe true
    run.waits(1)
    eventually(run.counted.toSet shouldBe Set("meeting", "quoted", "photos"))
    isRead(run, "two") shouldBe true
    // Its lists are read, so nobody can skip it, but it waits for the pass of its group.
    run.control.skip("two") shouldBe false
    run.control.resume("one") shouldBe true
    reads.open("one")
    run.ended shouldBe Right(Outcome.Done)
    project.files shouldBe plain(register, _.options)
  }

  it should "let those of its group that need no files be counted before it is continued" in {
    val register = Vector(One, Two, ongoing("late", Wikipedia))
    val reads = HeldReads(wikis, "one")
    val project = Project(register*)
    val run = running(project, reads)(PartialFunction.empty)
    reads.isAsked("one") shouldBe true
    run.control.later("one") shouldBe true
    eventually(run.counted shouldBe Vector("late"))
    run.waits(1)
    passes(run) shouldBe empty
    run.control.resume("one") shouldBe true
    reads.open("one")
    run.ended shouldBe Right(Outcome.Done)
    run.counted.toSet shouldBe Set("late", "one", "two")
    project.files shouldBe plain(register, _.options)
  }

  it should "be counted last when it needs no files and those of its wiki are read" in {
    val gate = Gate()
    val register = Vector(One, ongoing("late", Wikipedia))
    val reads = HeldReads(wikis, "late")
    val project = Project(register*)
    val run = running(project, reads)(atFile("ukwiki", gate))
    gate.isReached shouldBe true
    reads.isAsked("late") shouldBe true
    run.control.later("late") shouldBe true
    gate.letGo()
    eventually(run.counted shouldBe Vector("one"))
    run.waits(1)
    run.control.resume("late") shouldBe true
    reads.open("late")
    run.ended shouldBe Right(Outcome.Done)
    project.files shouldBe plain(register, _.options)
  }

  "A pass whose picks were kept" should "be told as such before it has its turn" in {
    val project = Project(One, Quoted)
    def kept(): Vector[Vector[String]] =
      val run = running(project, wikis)(PartialFunction.empty)
      run.ended shouldBe Right(Outcome.Done)
      run.events.collect { case PassKept(wikis) => wikis }
    kept() shouldBe empty
    kept().toSet shouldBe Set(Vector(Wikipedia), Vector(Quotes))
  }

  /** Where the group of "one" is while that of "two" reads its list. */
  private enum At:
    case List, Queue, Pass, Counting

  /** A run in which "one" is held at a place, and another group at its list, after `act`. */
  private def heldAt(at: At)(act: ControlledRun => Unit): (Project, ControlledRun) =
    val (ofWikipedia, ofQuotes) = (Gate(), Gate())
    val lists = HeldReads(wikis, "one", "photos")
    val project = Project(One, photos("photos"), Quoted)
    val accounts = Gate()
    val reads = if at == At.Counting then heldAccounts(lists, Wikipedia, accounts) else lists
    // The other pass is held where "one" is to wait for its own.
    val holdsPass: PartialFunction[RunEvent, Unit] = at match
      case At.Queue => atFile("ukwikiquote", ofQuotes)
      case At.Pass  => atFile("ukwiki", ofWikipedia)
      case _        => PartialFunction.empty
    val run = running(project, reads)(holdsPass)
    lists.isAsked("photos") shouldBe true
    if at != At.Queue then eventually(run.counted should contain("quoted"))
    at match
      case At.List  => lists.isAsked("one") shouldBe true
      case At.Queue =>
        ofQuotes.isReached shouldBe true
        lists.open("one")
        eventually(isRead(run, "one") shouldBe true)
      case At.Pass =>
        lists.open("one")
        ofWikipedia.isReached shouldBe true
      case At.Counting =>
        lists.open("one")
        accounts.isReached shouldBe true
    act(run)
    Vector(ofWikipedia, ofQuotes, accounts).foreach(_.letGo())
    (project, run)

  /** `under`, whose question about accounts of `wiki` waits at `gate`. */
  private def heldAccounts(under: Wikis, wiki: String, gate: Gate): Wikis =
    new Wikis:
      export under.{editedAnywhereBefore, hashtagTool, ready, registeredGlobally, source, timed}
      def apply(of: String): WikiReads =
        val inner = under(of)
        new WikiReads:
          export inner.{accounts as _, *}
          def accounts(names: Vector[String]): Map[String, AccountFacts] =
            if of == wiki then gate.pass()
            inner.accounts(names)

  "Finishing" should "end what is at its list in every group, wherever another is" in {
    for at <- At.values do
      withClue(s"$at: ") {
        val (project, run) = heldAt(at)(_.control.finish() shouldBe true)
        run.ended shouldBe Right(Outcome.Incomplete)
        val skipped = if at == At.List then Set("one", "photos") else Set("photos")
        run.notCounted.toMap shouldBe skipped.map(_ -> Failure.Skipped).toMap
        run.counted.toSet shouldBe Set("one", "photos", "quoted") -- skipped
        ReportData.read(project.files("report.json")).get.notCounted.map(_.id).toSet shouldBe
          skipped
      }
  }

  "A skip" should "hold until the lists are read, wherever another group is" in {
    for at <- At.values do
      withClue(s"$at: ") {
        val (_, run) = heldAt(at) { run =>
          run.control.skip("one") shouldBe (at == At.List)
          run.control.skip("photos") shouldBe true
        }
        run.ended shouldBe Right(Outcome.Incomplete)
        run.counted.contains("one") shouldBe at != At.List
        run.counted should contain("quoted")
      }
  }

  "A stop" should "end every group, wherever it is, and write nothing" in {
    for at <- At.values do
      withClue(s"$at: ") {
        val (project, run) = heldAt(at) { run =>
          run.thread.interrupt()
          run.ended.left.map(_.getClass) shouldBe Left(classOf[InterruptedException])
        }
        run.notCounted shouldBe empty
        Files.exists(project.out) shouldBe false
      }
  }

  "A run that is finished at once" should "read no files for nobody" in {
    val reads = HeldReads(wikis, "one")
    val run = running(
      Project(articles("one", Wikipedia, cohort = "yes"), Meeting),
      reads
    )(PartialFunction.empty)
    reads.isAsked("one") shouldBe true
    run.control.finish() shouldBe true
    run.ended shouldBe Right(Outcome.Incomplete)
    run.counted shouldBe Vector("meeting")
    run.events.collect { case Reading(file) => file } shouldBe empty
    passes(run) shouldBe Vector("ended" -> Vector(Wikipedia))
  }

private object EngineGroupsSpec:
  private val LimitSeconds = 20L
