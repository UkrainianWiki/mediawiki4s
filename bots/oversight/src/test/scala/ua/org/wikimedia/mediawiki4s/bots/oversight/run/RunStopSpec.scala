package ua.org.wikimedia.mediawiki4s.bots.oversight.run

import ua.org.wikimedia.mediawiki4s.bots.oversight.{FakeCentral, FakeSite, RunScene}
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.{
  Central,
  CleanEdit,
  CleanResult,
  ItemOutcome,
  Outcome,
  SiteWriter,
  Suppression
}
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.Matcher
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import scala.jdk.CollectionConverters.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.bots.{OpenSite, Site}
import ua.org.wikimedia.mediawiki4s.cli.StopSignal
import ua.org.wikimedia.mediawiki4s.testkit.{ScriptedBackend, TestSession, TestWiki}
import ua.org.wikimedia.mediawiki4s.id.LogId
import ua.org.wikimedia.mediawiki4s.user.UserName

/** A run the operator stops (Ctrl-C inside a write window, [[StopSignal]]): the writes started end,
  * nothing more is read, asked or written, and the run ends with what is left.
  */
class RunStopSpec extends AnyFlatSpec with Matchers:
  import RunScene.*
  import RunStopSpec.*

  private val siteA = Site("a", uri"http://localhost/a/api.php")
  private val siteB = Site("b", uri"http://localhost/b/api.php")

  /** A wiki that never sends: the fakes stand for every read and write. */
  private val idle = Wiki(TestWiki.config, ScriptedBackend.sync())

  private def run(
      args: Seq[String],
      operator: Operator,
      stop: StopSignal,
      fakes: Map[String, FakeSite],
      writers: Map[String, SiteWriter] = Map.empty,
      central: Option[Central] = None
  ): RunResult =
    Run(
      Options.parse(Seq("--account", Vandal) ++ args).fold(e => fail(e), identity),
      operator,
      site => OpenSite(site, idle, TestSession.user, Vector(idle)),
      site => fakes(site.id).reader(anonymous = true),
      central,
      o => Vector(fakes(o.site.id).reader()),
      o => Vector(writers.getOrElse(o.site.id, fakes(o.site.id).writer)),
      stop,
      () => startedAt
    )

  /** A wiki where the account exists and did nothing: no work, so it is only verified. */
  private def quiet(site: Site): FakeSite =
    val fake = FakeSite(site)
    fake.grant("block", "edit", "suppressrevision", "deletedtext")
    fake.register(Vandal, 0)
    fake

  private def leftOf(result: RunResult): Map[String, String] = result match
    case RunResult.Unfinished(left, _) => left.map(l => l.what -> l.state).toMap
    case other                         => fail(s"not unfinished: $other")

  "Run" should "stop after the stop-first stage without searching" in {
    val stop = StopSignal()
    val a = RunScene(siteA)
    val b = RunScene(siteB)
    val count = AtomicInteger(0)
    val writers = Map(
      "a" -> StoppingWriter(a.fake.writer, stop, count, 1),
      "b" -> StoppingWriter(b.fake.writer, stop, count, 1)
    )
    val operator = Answering(stop, stopFirst = true)
    // One wiki at a time (in no set order): the first block is the first write, and the other
    // block is then never started.
    val result = run(
      Seq(
        "--site",
        s"a=${siteA.endpoint}",
        "--site",
        s"b=${siteB.endpoint}",
        "--stop-first",
        "--parallelism",
        "1"
      ),
      operator,
      stop,
      Map("a" -> a.fake, "b" -> b.fake),
      writers
    )
    result shouldBe RunResult.Unfinished(
      Vector(Leftover("a", "not searched"), Leftover("b", "not searched")),
      planSaved = false
    )
    val blocks = operator.told.collect { case RunEvent.StopFirstBlock(_, o, _) => o }
    blocks should contain theSameElementsAs Vector(Outcome.Done, Outcome.NotSent)
    Vector(a, b).foreach(_.fake.reads("contributions") shouldBe 0)
    operator.told.collect { case e: RunEvent.PlanShown => e } shouldBe empty
    operator.told.count(_ == RunEvent.RunStopped) shouldBe 1
    operator.asked shouldBe Vector("strings", "stop first")
  }

  it should "leave the global account's wikis without an address among the leftovers" in {
    val stop = StopSignal()
    val fakeCentral = FakeCentral()
    fakeCentral.register(Vandal, 5, attached = Vector(siteA), unplaced = Vector("xxwiki"))
    val a = RunScene(siteA)
    val writers = Map("a" -> StoppingWriter(a.fake.writer, stop, AtomicInteger(0), 1))
    val result = run(
      Seq("--global", "--stop-first"),
      Answering(stop, stopFirst = true),
      stop,
      Map("a" -> a.fake),
      writers,
      Some(fakeCentral)
    )
    leftOf(result) shouldBe Map("a" -> "not searched", "xxwiki" -> "not searched")
  }

  it should "leave a stop-first block whose log entry was not hidden among the leftovers" in {
    val stop = StopSignal()
    val a = RunScene(siteA)
    // The block is done, but its own log entry is not found, so it is not hidden.
    val noEntry = new SiteWriter:
      def site: Site = siteA
      def block(n: UserName, h: Boolean, rb: Boolean, r: String): Outcome =
        a.fake.writer.block(n, h, rb, r)
      def blockEntry(n: UserName): Option[LogId] = None
      def suppress(s: Suppression[?], r: String): Vector[ItemOutcome] = a.fake.writer.suppress(s, r)
      def clean(e: CleanEdit, s: String, m: Matcher): CleanResult = a.fake.writer.clean(e, s, m)
    val result = run(
      Seq("--site", s"a=${siteA.endpoint}", "--stop-first"),
      Answering(stop, stopFirst = true),
      stop,
      Map("a" -> a.fake),
      Map("a" -> StoppingWriter(noEntry, stop, AtomicInteger(0), 1))
    )
    leftOf(result) shouldBe Map("a" -> "not searched; block log entry not hidden")
  }

  it should "skip the remaining prompts and the apply after a stop during the lock from confirm" in {
    val stop = StopSignal()
    val fakeCentral = FakeCentral()
    fakeCentral.register(Vandal, 5, attached = Vector(siteA, siteB))
    fakeCentral.grant("centralauth-lock")
    val central = new Central:
      def account(name: UserName) = fakeCentral.account(name)
      def rights = fakeCentral.rights
      def lock(name: UserName, hide: Boolean, reason: String) =
        stop.requestStop()
        fakeCentral.lock(name, hide, reason)
    val a = RunScene(siteA)
    val b = RunScene(siteB)
    val operator = Answering(stop, apply = ApplyChoice.PerWiki)
    val result =
      run(
        Seq("--global"),
        operator,
        stop,
        Map("a" -> a.fake, "b" -> b.fake),
        central = Some(central)
      )
    fakeCentral.locks should have size 1
    operator.asked shouldBe Vector("strings", "apply", "global lock")
    Vector(a, b).foreach(_.fake.writes shouldBe empty)
    leftOf(result) shouldBe Map("a" -> Report.NotApplied, "b" -> Report.NotApplied)
    operator.told.count(_ == RunEvent.RunStopped) shouldBe 1
    operator.told.collect { case RunEvent.Reported(r) => r.checks } shouldBe Vector(Vector.empty)
  }

  it should "stop the apply and skip the verification" in {
    val stop = StopSignal()
    val a = RunScene(siteA)
    val b = quiet(siteB)
    // Every wiki is applied at once: b's block, its only unit, goes out before a's third write
    // stops the run, so b is applied (and then not verified) whatever the threads' order.
    val bBlocked = CountDownLatch(1)
    val writers = Map(
      "a" -> StoppingWriter(a.fake.writer, stop, AtomicInteger(0), 3, bBlocked),
      "b" -> Signalling(b.writer, bBlocked)
    )
    val operator = Answering(stop)
    val result = run(
      Seq("--site", s"a=${siteA.endpoint}", "--site", s"b=${siteB.endpoint}"),
      operator,
      stop,
      Map("a" -> a.fake, "b" -> b),
      writers
    )
    // The block and the hiding of its own entry, then the clean edit that was starting when the
    // stop came.
    a.fake.writes.map(_.getClass.getSimpleName.takeWhile(_ != '(')) shouldBe
      Vector("Blocked", "Suppressed", "Cleaned")
    val reports = operator.told.collect { case RunEvent.Reported(r) => r }
    reports should have size 1
    reports.head.checks shouldBe empty
    val outA = reports.head.outcomes.find(_.site.id == "a").get
    outA.stop shouldBe Some(Outcome.Done)
    outA.entry shouldBe Some(Outcome.Done)
    outA.clean.head.outcome shouldBe Outcome.Done
    outA.items.map(_.outcome).distinct shouldBe Vector(Outcome.NotSent)
    bBlocked.getCount shouldBe 0
    b.writes.map(_.getClass.getSimpleName.takeWhile(_ != '(')) should contain("Blocked")
    leftOf(result) shouldBe Map("a" -> Report.NotApplied, "b" -> "not verified")
    ExitCode.of(result) shouldBe ExitCode.SomethingLeft
    operator.told.collect { case e: RunEvent.NotVerified => e } shouldBe empty
    operator.told.count(_ == RunEvent.RunStopped) shouldBe 1
  }

  it should "keep every prompt outside the write windows" in {
    val stop = StopSignal()
    val fakeCentral = FakeCentral()
    fakeCentral.register(Vandal, 5, attached = Vector(siteA, siteB))
    fakeCentral.grant("centralauth-lock")
    val a = RunScene(siteA)
    val b = RunScene(siteB)
    val operator = Answering(stop, stopFirst = true, apply = ApplyChoice.PerWiki)
    run(
      Seq("--global", "--stop-first"),
      operator,
      stop,
      Map("a" -> a.fake, "b" -> b.fake),
      central = Some(fakeCentral)
    )
    operator.asked should contain allOf ("stop first", "apply", "site a", "site b")
    operator.inWindow.distinct shouldBe Vector(false)
    stop.requested shouldBe false
    operator.told.count(_ == RunEvent.RunStopped) shouldBe 0
  }

  "The console" should "say that the run stopped" in {
    val terminal = RunSpec.ScriptedTerminal(Vector.empty, _ => "")
    ConsoleOperator(terminal).tell(RunEvent.RunStopped)
    terminal.lines shouldBe Vector("stopped: the writes in flight have ended; nothing more is sent")
  }

object RunStopSpec:

  /** Fixed answers; records the questions, whether a write window was open at each, and the events.
    */
  final class Answering(
      stop: StopSignal,
      stopFirst: Boolean = false,
      apply: ApplyChoice = ApplyChoice.Yes
  ) extends Operator:
    private val questions = ConcurrentLinkedQueue[String]()
    private val windows = ConcurrentLinkedQueue[Boolean]()
    private val events = ConcurrentLinkedQueue[RunEvent]()
    def asked: Vector[String] = questions.asScala.toVector
    def inWindow: Vector[Boolean] = windows.asScala.toVector
    def told: Vector[RunEvent] = events.asScala.toVector
    private def ask[A](question: String)(answer: A): A =
      questions.add(question)
      windows.add(stop.inWriteWindow)
      answer
    def sensitiveStrings(): Vector[String] =
      ask("strings")(Vector(RunScene.Street, RunScene.Person))
    def confirmStopFirst(): Boolean = ask("stop first")(stopFirst)
    def chooseApply(): ApplyChoice = ask("apply")(apply)
    def confirmGlobalLock(): Boolean = ask("global lock")(true)
    def confirmSite(siteId: String): Boolean = ask(s"site $siteId")(true)
    def tell(event: RunEvent): Unit = events.add(event)
    def finished(result: RunResult): Unit = ()

  /** How long a gated stop waits for the writes that must come first. */
  private val Patience = 10L

  /** `inner`, requesting the stop as the `n`-th write counted on `count` starts, once `after` is
    * open (the writes the test needs sent first; another wiki's, applied at the same time).
    */
  final class StoppingWriter(
      inner: SiteWriter,
      stop: StopSignal,
      count: AtomicInteger,
      n: Int,
      after: CountDownLatch
  ) extends SiteWriter:
    def this(inner: SiteWriter, stop: StopSignal, count: AtomicInteger, n: Int) =
      this(inner, stop, count, n, CountDownLatch(0))
    private def write(): Unit =
      if count.incrementAndGet() == n then
        // Not opened in time: the test's assertion on the gate reports it.
        val _ = after.await(Patience, TimeUnit.SECONDS)
        stop.requestStop()
    def site: Site = inner.site
    def block(name: UserName, hide: Boolean, reblock: Boolean, reason: String): Outcome =
      write()
      inner.block(name, hide, reblock, reason)
    def blockEntry(name: UserName): Option[LogId] = inner.blockEntry(name)
    def suppress(s: Suppression[?], reason: String): Vector[ItemOutcome] =
      write()
      inner.suppress(s, reason)
    def clean(e: CleanEdit, summary: String, matcher: Matcher): CleanResult =
      write()
      inner.clean(e, summary, matcher)

  /** `inner`, opening `blocked` once its block has been sent. */
  final class Signalling(inner: SiteWriter, blocked: CountDownLatch) extends SiteWriter:
    def site: Site = inner.site
    def block(name: UserName, hide: Boolean, reblock: Boolean, reason: String): Outcome =
      val outcome = inner.block(name, hide, reblock, reason)
      blocked.countDown()
      outcome
    def blockEntry(name: UserName): Option[LogId] = inner.blockEntry(name)
    def suppress(s: Suppression[?], reason: String): Vector[ItemOutcome] = inner.suppress(s, reason)
    def clean(e: CleanEdit, summary: String, matcher: Matcher): CleanResult =
      inner.clean(e, summary, matcher)
