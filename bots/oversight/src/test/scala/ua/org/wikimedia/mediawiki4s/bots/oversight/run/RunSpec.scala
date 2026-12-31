package ua.org.wikimedia.mediawiki4s.bots.oversight.run

import ua.org.wikimedia.mediawiki4s.bots.oversight.{
  FakeCentral,
  FakeSite,
  FakeWrite,
  Forwarding,
  RunScene
}
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.{
  Central,
  CleanEdit,
  CleanResult,
  Hidden,
  ItemOutcome,
  Outcome,
  Part,
  SiteReader,
  SiteWriter,
  Suppression
}
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.{Matcher, NameLevel}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import scala.jdk.CollectionConverters.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.{ApiError, UserAgent, Wiki}
import ua.org.wikimedia.mediawiki4s.bots.{BotConfig, OpenSite, Site}
import ua.org.wikimedia.mediawiki4s.cli.{StopSignal, Terminal}
import ua.org.wikimedia.mediawiki4s.testkit.{ScriptedBackend, TestSession, TestWiki}
import ua.org.wikimedia.mediawiki4s.id.LogId
import ua.org.wikimedia.mediawiki4s.user.UserName

class RunSpec extends AnyFlatSpec with Matchers:
  import RunScene.*
  import RunSpec.*

  /** What the console bot exits with after `result`. */
  private def exitOf(result: RunResult): ExitCode = ExitCode.of(result)

  private val siteA = Site("a", uri"http://localhost/a/api.php")
  private val siteB = Site("b", uri"http://localhost/b/api.php")
  private val twoSites =
    Seq("--account", Vandal, "--site", s"a=${siteA.endpoint}", "--site", s"b=${siteB.endpoint}")

  /** A wiki that never sends: the fakes stand for every read and write. */
  private val idle = Wiki(TestWiki.config, ScriptedBackend.sync())

  private final class Harness(
      val scenes: Vector[RunScene],
      central: Option[Central] = None,
      readers: Map[String, SiteReader] = Map.empty,
      writers: Map[String, SiteWriter] = Map.empty,
      open: Site => OpenSite = site => OpenSite(site, idle, TestSession.user, Vector(idle))
  ):
    private def scene(id: String) = scenes.find(_.site.id == id).get
    def run(args: Seq[String], terminal: Terminal): ExitCode =
      exitOf(result(args, ConsoleOperator(terminal)))
    def result(args: Seq[String], operator: Operator): RunResult =
      val options = Options.parse(args).fold(e => fail(e), identity)
      Run(
        options,
        operator,
        open,
        site => scene(site.id).fake.reader(anonymous = true),
        central,
        o => Vector(readers.getOrElse(o.site.id, scene(o.site.id).fake.reader())),
        o => Vector(writers.getOrElse(o.site.id, scene(o.site.id).fake.writer)),
        StopSignal(),
        () => startedAt
      )

  private def scenes(level: NameLevel = NameLevel.Metadata) =
    Vector(RunScene(siteA, level), RunScene(siteB, level))

  "Run" should "apply nothing when the operator answers no" in {
    val h = Harness(scenes())
    val terminal = ScriptedTerminal(Vector(Street, Person), _ => "no")
    h.run(twoSites, terminal) shouldBe ExitCode.SomethingLeft
    h.scenes.foreach(_.fake.writes shouldBe empty)
    terminal.text should include("nothing applied")
    terminal.prompts.exists(_.startsWith("apply? (yes / no / per wiki)")) shouldBe true
  }

  it should "show no string on the terminal except masked" in {
    val h = Harness(scenes())
    val terminal = ScriptedTerminal(Vector(Street, Person), _ => "yes")
    h.run(twoSites, terminal)
    h.scenes.foreach(_.fake.writes should not be empty)
    val folded = terminal.text.toLowerCase(Locale.ROOT)
    Vector(Street, Person, Vandal).foreach(s =>
      folded should not include s.toLowerCase(Locale.ROOT)
    )
    terminal.text should include("█")
  }

  it should "print an echoing API error safely" in {
    val echoing = Throwing(
      RunScene(siteA).fake.reader(),
      ApiError("badvalue", s"Unrecognized value 1 Example Street for $Vandal")
    )
    val h = Harness(scenes(), readers = Map("a" -> echoing))
    val terminal = ScriptedTerminal(Vector(Street, Person), _ => "no")
    h.run(twoSites, terminal) shouldBe ExitCode.SomethingLeft
    terminal.text should include("wiki a: not searched: ApiError(badvalue)")
    terminal.text should not include "Unrecognized"
    terminal.text should not include "Example Street"
    terminal.text should include("wiki b: oversighters 1")
  }

  it should "exit 1 and say rerun when the account acted during the run" in {
    val h = Harness(Vector(RunScene(siteA)))
    val terminal = ScriptedTerminal(
      Vector(Street, Person),
      prompt =>
        if prompt.startsWith("apply?") then
          h.scenes.head.fake.edit("Article", Vandal, "again", "x", t(200))
        "yes"
    )
    h.run(
      Seq("--account", Vandal, "--site", s"a=${siteA.endpoint}"),
      terminal
    ) shouldBe ExitCode.SomethingLeft
    terminal.text should include("wiki a: rerun")
    terminal.text should include("something is left: rerun a")
  }

  it should "exit 0 when every wiki verified clean" in {
    val fake = FakeSite(siteA)
    fake.grant("block", "edit", "suppressrevision", "deletedtext")
    fake.register(Vandal, 3)
    fake.edit("Article", "ExampleUser", "intro", "start", t(1))
    fake.edit("Article", Vandal, s"intro\n$Street", "x", t(10))
    fake.edit("Article", Patroller, "intro", "rv", t(11))
    val terminal = ScriptedTerminal(Vector(Street), _ => "yes")
    val code = Run(
      Options
        .parse(
          Seq("--account", Vandal, "--name-level", "not-sensitive", "--site", "a=" + siteA.endpoint)
        )
        .toOption
        .get,
      ConsoleOperator(terminal),
      site => OpenSite(site, idle, TestSession.user, Vector(idle)),
      _ => fake.reader(anonymous = true),
      None,
      _ => Vector(fake.reader()),
      _ => Vector(fake.writer),
      StopSignal(),
      () => startedAt
    )
    terminal.text should include("wiki a: clean")
    terminal.text should include("every wiki verified clean")
    code shouldBe RunResult.Clean
  }

  it should "apply only the wikis the operator chooses one by one" in {
    val h = Harness(scenes())
    val terminal = ScriptedTerminal(
      Vector(Street, Person),
      {
        case p if p.startsWith("apply?")      => "per wiki"
        case p if p.startsWith("apply on a?") => "yes"
        case _                                => "no"
      }
    )
    h.run(twoSites, terminal) shouldBe ExitCode.SomethingLeft
    h.scenes(0).fake.writes should not be empty
    h.scenes(1).fake.writes shouldBe empty
    terminal.lines should contain("wiki b: not applied")
  }

  it should "refuse a text that matches a sensitive string before anything is sent" in {
    val h = Harness(scenes())
    val terminal = ScriptedTerminal(Vector(Street, Person), _ => "yes")
    h.run(twoSites ++ Seq("--summary", "about 1 Example Street"), terminal) shouldBe ExitCode.Usage
    h.scenes.foreach(_.fake.writes shouldBe empty)
    h.scenes.foreach(_.fake.reads("account") shouldBe 0)
    terminal.text should include("summary")
    terminal.text should not include "Example Street"
  }

  it should "give any operator typed events and a typed result, no text" in {
    val h = Harness(scenes())
    val operator = RecordingOperator(Vector(Street, Person), ApplyChoice.No)
    h.result(twoSites, operator) shouldBe a[RunResult.Unfinished]
    operator.events.result().collect { case RunEvent.LoggedIn(id, _) => id } shouldBe Vector(
      "a",
      "b"
    )
    operator.events.result().collectFirst { case RunEvent.PlanShown(plan) =>
      plan.sites.map(_.plan.site.id)
    } shouldBe
      Some(Vector("a", "b"))
    operator.events.result() should contain(RunEvent.NothingApplied)
    operator.results shouldBe Vector(operator.results.head)
    h.scenes.foreach(_.fake.writes shouldBe empty)
  }

  it should "give a refused text as a typed problem naming the field" in {
    val h = Harness(scenes())
    val operator = RecordingOperator(Vector(Street, Person), ApplyChoice.Yes)
    val result = h.result(twoSites ++ Seq("--summary", "about 1 Example Street"), operator)
    result shouldBe RunResult.Refused(UsageProblem.TextMatches("summary"))
    ExitCode.of(result) shouldBe ExitCode.Usage
    operator.results shouldBe Vector(result)
  }

  it should "refuse a Wikimedia host without an operator contact, naming the variable only" in {
    val wikimedia = Site("w", uri"https://xx.wikipedia.org/w/api.php")
    val h = Harness(
      scenes(),
      open = site =>
        BotConfig.forSite(site, UserAgent.Default, _ => ())
        OpenSite(site, idle, TestSession.user, Vector(idle))
    )
    val terminal = ScriptedTerminal(Vector(Street, Person), _ => "yes")
    h.run(
      Seq("--account", Vandal, "--site", s"a=${wikimedia.endpoint}"),
      terminal
    ) shouldBe ExitCode.Usage
    terminal.lines shouldBe Vector("set MEDIAWIKI4S_USER_AGENT with an operator contact")
    h.scenes.foreach(_.fake.writes shouldBe empty)
  }

  it should "lock globally before any wiki's write, and report an unplaced wiki as not searched" in {
    val events = ConcurrentLinkedQueue[String]()
    val fakeCentral = FakeCentral()
    fakeCentral.register(Vandal, 5, attached = Vector(siteA, siteB), unplaced = Vector("xxwiki"))
    fakeCentral.grant("centralauth-lock")
    val central = new Central:
      def account(name: UserName) = fakeCentral.account(name)
      def rights = fakeCentral.rights
      def lock(name: UserName, hide: Boolean, reason: String) =
        events.add("lock")
        fakeCentral.lock(name, hide, reason)
    val all = scenes()
    val recording = all.map(s => s.site.id -> Recording(s.fake.writer, events)).toMap
    val h = Harness(all, central = Some(central), writers = recording)
    val out = Files.createTempFile("oversight-plan", ".txt")
    try
      val terminal = ScriptedTerminal(Vector(Street, Person), _ => "yes")
      h.run(
        Seq("--account", Vandal, "--global", "--plan-out", out.toString),
        terminal
      ) shouldBe ExitCode.SomethingLeft
      fakeCentral.locks.map(_.hide) shouldBe Vector(false)
      events.asScala.toVector.head shouldBe "lock"
      events.asScala.count(_ == "write") should be > 0
      terminal.lines.count(_.startsWith("wiki xxwiki: not searched")) shouldBe 1
      val file = Files.readString(out, UTF_8)
      file.linesIterator.toVector should contain("unsearched xxwiki")
      terminal.text should include("something is left")
    finally Files.deleteIfExists(out)
  }

  it should "save a plan of ids, sites and parts, with each revision suppression's page" in {
    val h = Harness(scenes())
    val out = Files.createTempFile("oversight-plan", ".txt")
    try
      h.run(
        twoSites ++ Seq("--plan-out", out.toString),
        ScriptedTerminal(Vector(Street, Person), _ => "no")
      )
      val file = Files.readString(out, UTF_8)
      val folded = file.toLowerCase(Locale.ROOT)
      Vector(Street, Person, Vandal, "Article", "Other").foreach(s =>
        folded should not include s.toLowerCase(Locale.ROOT)
      )
      file should not include "█"
      val page = h.scenes.head.fake.pageId("Article")
      file.linesIterator.toVector.exists(
        _.startsWith(s"suppress a type=Revision page=$page ")
      ) shouldBe
        true
    finally Files.deleteIfExists(out)
  }

  it should "stop first when asked and confirmed, before the search, and not stop again" in {
    val h = Harness(Vector(RunScene(siteA)))
    val terminal = ScriptedTerminal(
      Vector(Street, Person),
      prompt =>
        if prompt.startsWith("stop first?") then
          h.scenes.head.fake.reads("contributions") shouldBe 0
        "yes"
    )
    h.run(Seq("--account", Vandal, "--site", s"a=${siteA.endpoint}", "--stop-first"), terminal)
    val writes = h.scenes.head.fake.writes
    writes.head shouldBe FakeWrite.Blocked(Vandal, false, false, "Abuse")
    writes.collect { case b: FakeWrite.Blocked => b } should have size 1
    writes.size should be > 1
    terminal.text should include("block (hide name no): done")
  }

  it should "keep the outcome of a block made first on a wiki whose search then failed" in {
    val all = Vector(RunScene(siteA))
    val failing = Throwing(all.head.fake.reader(), ApiError("badvalue", "x"))
    val h = Harness(all, readers = Map("a" -> failing))
    val terminal = ScriptedTerminal(Vector(Street, Person), _ => "yes")
    h.run(Seq("--account", Vandal, "--site", s"a=${siteA.endpoint}", "--stop-first"), terminal)
    val lines = terminal.lines
    val at = lines.indexOf("wiki a: not searched: ApiError(badvalue)")
    at should be >= 0
    lines(at + 1) shouldBe "  stop before the search: done"
  }

  it should "mask every string and the name in a preview or a title before cutting it" in {
    val fake = FakeSite(siteA)
    fake.grant("block", "edit", "suppressrevision", "deletedtext")
    fake.register(Vandal, 3)
    // The cut 24 characters after the street falls inside the name, and 5 characters into the
    // person.
    fake.edit("Notes", Patroller, "intro", "start", t(1))
    fake.edit("Notes", Vandal, s"intro\n$Street signed by: [[User:$Vandal]] end", "x", t(10))
    fake.edit("Other", Patroller, "one", "start", t(2))
    fake.edit("Other", Vandal, s"one\n$Street ${"x" * 17} $Person tail", "x", t(11))
    fake.edit(s"Notes on $Street", Patroller, "two", "start", t(3))
    fake.edit(s"Notes on $Street", Vandal, s"two\n$Street", "x", t(12))
    val terminal = ScriptedTerminal(Vector(Street, Person), _ => "yes")
    Run(
      Options.parse(Seq("--account", Vandal, "--site", s"a=${siteA.endpoint}")).toOption.get,
      ConsoleOperator(terminal),
      site => OpenSite(site, idle, TestSession.user, Vector(idle)),
      _ => fake.reader(anonymous = true),
      None,
      _ => Vector(fake.reader()),
      _ => Vector(fake.writer),
      StopSignal(),
      () => startedAt
    )
    val printed = terminal.text.toLowerCase(Locale.ROOT)
    terminal.lines.count(_.startsWith("  clean page ")) shouldBe 3
    for
      whole <- Vector(Vandal, "Example Street", Person)
      n <- 4 to whole.length
    do printed should not include whole.take(n).toLowerCase(Locale.ROOT)
    terminal.text should include("█")
  }

  /** Runs over bare fakes (by site id) with `central`. */
  private def runOn(
      fakes: Map[String, FakeSite],
      args: Seq[String],
      terminal: Terminal,
      central: Option[Central]
  ): ExitCode =
    exitOf(
      Run(
        Options.parse(args).fold(e => fail(e), identity),
        ConsoleOperator(terminal),
        site => OpenSite(site, idle, TestSession.user, Vector(idle)),
        site => fakes(site.id).reader(anonymous = true),
        central,
        o => Vector(fakes(o.site.id).reader()),
        o => Vector(fakes(o.site.id).writer),
        StopSignal(),
        () => startedAt
      )
    )

  /** A wiki whose only finding is the account's reverted edit of the street (no hand-off at
    * `NotSensitive`).
    */
  private def cleanWiki(site: Site): FakeSite =
    val fake = FakeSite(site)
    fake.grant("block", "edit", "suppressrevision", "deletedtext")
    fake.register(Vandal, 3)
    fake.edit("Article", "ExampleUser", "intro", "start", t(1))
    fake.edit("Article", Vandal, s"intro\n$Street", "x", t(10))
    fake.edit("Article", Patroller, "intro", "rv", t(11))
    fake

  it should "ask again before writing on a wiki the declined lock gave work, and leave it when refused" in {
    val quiet = FakeSite(siteB)
    quiet.grant("block", "edit", "suppressrevision", "deletedtext")
    quiet.register(Vandal, 0)
    val fakeCentral = FakeCentral()
    fakeCentral.register(Vandal, 5, attached = Vector(siteA, siteB))
    fakeCentral.grant("centralauth-lock", "centralauth-suppress")
    val scene = RunScene(siteA)
    val terminal = ScriptedTerminal(
      Vector(Street, Person),
      {
        case p if p.startsWith("apply?")      => "per wiki"
        case p if p.startsWith("apply on a?") => "yes"
        case _                                => "no"
      }
    )
    val code = runOn(
      Map("a" -> scene.fake, "b" -> quiet),
      Seq("--account", Vandal, "--global"),
      terminal,
      Some(fakeCentral)
    )
    code shouldBe ExitCode.SomethingLeft
    terminal.prompts.count(_.startsWith("apply on b?")) shouldBe 1
    val bLines = terminal.lines.filter(_.startsWith("wiki b: oversighters"))
    bLines.map(_.contains("stop: none")) shouldBe Vector(true, false)
    bLines.last should include("stop: block (hide name no)")
    quiet.writes shouldBe empty
    scene.fake.writes should not be empty
    terminal.lines should contain("wiki b: not applied (lock declined)")
    terminal.lines should contain("global lock: declined (not applied)")
    fakeCentral.locks shouldBe empty
  }

  it should "count a declined lock as left even when every wiki is then clean" in {
    val fakeCentral = FakeCentral()
    fakeCentral.register(Vandal, 3, attached = Vector(siteA))
    fakeCentral.grant("centralauth-lock")
    val terminal = ScriptedTerminal(
      Vector(Street),
      {
        case p if p.startsWith("apply?")      => "per wiki"
        case p if p.startsWith("apply on a?") => "yes"
        case _                                => "no"
      }
    )
    val fake = cleanWiki(siteA)
    val out = Files.createTempFile("oversight-plan", ".txt")
    try
      val code = runOn(
        Map("a" -> fake),
        Seq(
          "--account",
          Vandal,
          "--name-level",
          "not-sensitive",
          "--global",
          "--plan-out",
          out.toString
        ),
        terminal,
        Some(fakeCentral)
      )
      terminal.lines should contain("wiki a: clean")
      terminal.lines should contain("global lock: declined (not applied)")
      terminal.text should not include "every wiki verified clean"
      terminal.lines.last should include("declined global lock")
      Files.readString(out, UTF_8).linesIterator.toVector should
        contain("global lock hide=no declined=yes")
      code shouldBe ExitCode.SomethingLeft
    finally Files.deleteIfExists(out)
  }

  it should "show each wiki not searched with why before asking" in {
    val all = Vector(RunScene(siteA))
    val failing = Throwing(all.head.fake.reader(), ApiError("badvalue", "x"))
    val h = Harness(scenes(), readers = Map("a" -> failing))
    val terminal = ScriptedTerminal(Vector(Street, Person), _ => "no")
    h.run(twoSites, terminal)
    terminal.lines should contain("not searched: a (ApiError(badvalue))")
  }

  it should "lock a hand-made list of wikis with --lock, searching only those" in {
    val fakeCentral = FakeCentral()
    fakeCentral.register(Vandal, 5, attached = Vector(siteA, siteB))
    fakeCentral.grant("centralauth-lock")
    val h = Harness(Vector(RunScene(siteA)), central = Some(fakeCentral))
    val terminal = ScriptedTerminal(Vector(Street, Person), _ => "yes")
    h.run(Seq("--account", Vandal, "--site", s"a=${siteA.endpoint}", "--lock"), terminal)
    fakeCentral.locks.map(_.hide) shouldBe Vector(false)
    terminal.text should include("global lock (hide name no): done")
    terminal.text should not include "wiki b"
  }

  it should "plan the chosen wikis again without the lock when the operator declines it" in {
    val fakeCentral = FakeCentral()
    fakeCentral.register(Vandal, 5, attached = Vector(siteA, siteB))
    fakeCentral.grant("centralauth-lock", "centralauth-suppress")
    val h = Harness(scenes(), central = Some(fakeCentral))
    val terminal = ScriptedTerminal(
      Vector(Street, Person),
      {
        case p if p.startsWith("apply?")      => "per wiki"
        case p if p.startsWith("apply on a?") => "yes"
        case _                                => "no"
      }
    )
    h.run(Seq("--account", Vandal, "--global"), terminal) shouldBe ExitCode.SomethingLeft
    terminal.lines.filter(_.startsWith("plan:")) should have size 1
    terminal.lines.filter(_.contains("hide name yes")) should not be empty
    fakeCentral.locks shouldBe empty
    val writes = h.scenes(0).fake.writes
    writes should contain(FakeWrite.Blocked(Vandal, false, false, "Abuse"))
    writes
      .collect { case FakeWrite.Suppressed(s, _) => s.hide }
      .exists(_(Part.Author)) shouldBe true
    h.scenes(1).fake.writes shouldBe empty
    terminal.lines.count(_.startsWith("the global lock declined")) shouldBe 1
  }

  it should "leave no revision saved during the run that carries a string visible" in {
    // Two edits of the account, then someone else's: the clean edit undoes both, newest first,
    // and the first undo's revision still holds the older edit's string.
    val fake = FakeSite(siteA)
    fake.grant("block", "edit", "suppressrevision", "deletedtext")
    fake.register(Vandal, 2)
    fake.writesAfter(startedAt)
    fake.edit("Article", "ExampleUser", "intro\nend", "start", t(1))
    fake.edit("Article", Vandal, s"intro\n$Street\nend", "x", t(10))
    fake.edit("Article", Vandal, s"intro\n$Street\nend\nmore", "x", t(11))
    fake.edit("Article", Patroller, s"INTRO\n$Street\nend\nmore", "copyedit", t(12))
    val terminal = ScriptedTerminal(Vector(Street), _ => "yes")
    runOn(
      Map("a" -> fake),
      Seq("--account", Vandal, "--site", s"a=${siteA.endpoint}"),
      terminal,
      None
    )
    val saved = fake.savedSince(startedAt)
    saved.size should be >= 2
    fake.text("Article") shouldBe Some("INTRO\nend")
    val matcher = Matcher(Seq(Street))
    saved.collect { case (_, text, hidden) if matcher.matches(text) => hidden } should not be empty
    all(saved.collect { case (_, text, hidden) if matcher.matches(text) => hidden }) shouldBe
      Hidden(true, false, false, true)
    terminal.lines.find(_.startsWith("wiki a: ")).get should not include "check"
    terminal.text should include("revisions saved on the way that carry a string: 1, 1 hidden")
  }

  it should "ask about the global lock first, then show each wiki's new plan before asking" in {
    val fakeCentral = FakeCentral()
    fakeCentral.register(Vandal, 5, attached = Vector(siteA, siteB))
    fakeCentral.grant("centralauth-lock", "centralauth-suppress")
    val h = Harness(scenes(), central = Some(fakeCentral))
    val terminal = ScriptedTerminal(
      Vector(Street, Person),
      {
        case p if p.startsWith("apply?")      => "per wiki"
        case p if p.startsWith("apply on a?") => "yes"
        case _                                => "no"
      }
    )
    h.run(Seq("--account", Vandal, "--global"), terminal) shouldBe ExitCode.SomethingLeft
    val events = terminal.events
    val lockAsked = events.indexWhere(_.startsWith("prompt: apply the global lock?"))
    lockAsked should be >= 0
    lockAsked should be < events.indexWhere(_.startsWith("prompt: apply on"))
    // Wiki a was shown with the name hidden by the lock; it is asked about on its new plan,
    // shown first, with the local block and the authors hidden item by item.
    val askedA = events.indexWhere(_.startsWith("prompt: apply on a?"))
    val shownA = events.take(askedA).filter(_.startsWith("line: wiki a: oversighters"))
    shownA.head should include("stop: none")
    shownA.last should include("stop: block (hide name no)")
    terminal.lines should contain("wiki b: not applied (lock declined)")
  }

  it should "plan the wikis again and ask before writing when the global lock is not done" in {
    val fakeCentral = FakeCentral()
    fakeCentral.register(Vandal, 5, attached = Vector(siteA, siteB))
    fakeCentral.grant("centralauth-lock", "centralauth-suppress")
    fakeCentral.refuseLocks("internal_api_error")
    val h = Harness(scenes(), central = Some(fakeCentral))
    val terminal = ScriptedTerminal(
      Vector(Street, Person),
      {
        case p if p.startsWith("apply?")      => "yes"
        case p if p.startsWith("apply on a?") => "yes"
        case _                                => "no"
      }
    )
    h.run(Seq("--account", Vandal, "--global"), terminal) shouldBe ExitCode.SomethingLeft
    fakeCentral.locks.map(_.hide) shouldBe Vector(true)
    terminal.lines.count(_.startsWith("the global lock was not done")) shouldBe 1
    // Each wiki's new plan is shown and asked about before anything is written there.
    terminal.prompts.count(_.startsWith("apply on a?")) shouldBe 1
    terminal.prompts.count(_.startsWith("apply on b?")) shouldBe 1
    val writes = h.scenes(0).fake.writes
    writes should contain(FakeWrite.Blocked(Vandal, false, false, "Abuse"))
    writes
      .collect { case FakeWrite.Suppressed(s, _) => s.hide }
      .exists(_(Part.Author)) shouldBe true
    h.scenes(1).fake.writes shouldBe empty
    terminal.lines should contain("global lock (hide name yes): refused internal_api_error")
    terminal.lines should contain("wiki b: not applied (lock not done)")
  }

  it should "count a refused lock as left even when every wiki is then clean" in {
    val fakeCentral = FakeCentral()
    fakeCentral.register(Vandal, 3, attached = Vector(siteA))
    fakeCentral.grant("centralauth-lock")
    fakeCentral.refuseLocks("internal_api_error")
    val terminal = ScriptedTerminal(Vector(Street), _ => "yes")
    val code = runOn(
      Map("a" -> cleanWiki(siteA)),
      Seq("--account", Vandal, "--name-level", "not-sensitive", "--global"),
      terminal,
      Some(fakeCentral)
    )
    terminal.lines should contain("wiki a: clean")
    terminal.text should not include "every wiki verified clean"
    terminal.lines.last should include("refused internal_api_error global lock")
    code shouldBe ExitCode.SomethingLeft
  }

  it should "keep a refused hide of the stop first's log entry in the final report" in {
    val scene = RunScene(siteA)
    val noEntry = new SiteWriter:
      private val inner = scene.fake.writer
      def site: Site = inner.site
      def block(name: UserName, hideName: Boolean, reblock: Boolean, reason: String): Outcome =
        inner.block(name, hideName, reblock, reason)
      def blockEntry(name: UserName): Option[LogId] = None
      def suppress(s: Suppression[?], reason: String): Vector[ItemOutcome] =
        inner.suppress(s, reason)
      def clean(edit: CleanEdit, summary: String, matcher: Matcher): CleanResult =
        inner.clean(edit, summary, matcher)
    val h = Harness(Vector(scene), writers = Map("a" -> noEntry))
    val terminal = ScriptedTerminal(Vector(Street, Person), _ => "yes")
    h.run(Seq("--account", Vandal, "--site", s"a=${siteA.endpoint}", "--stop-first"), terminal)
    val stops = terminal.lines.filter(_.contains("its log entry hidden"))
    // Once when the stop first sends it, once in the final report.
    stops should have size 2
    all(stops) should include("its log entry hidden: refused noentry")
  }

  it should "fail the run, not the file, when the operator cannot take the strings' event" in {
    val h = Harness(scenes())
    val file = Files.createTempFile("oversight-strings", ".txt")
    try
      Files.writeString(file, s"$Street\n", UTF_8)
      val operator =
        Failing(RecordingOperator(Vector.empty, ApplyChoice.No), RunEvent.StringsReadFromFile)
      val result = h.result(twoSites ++ Seq("--strings-file", file.toString), operator)
      result shouldBe a[RunResult.Stopped]
    finally Files.deleteIfExists(file)
  }

  it should "not report a saved plan as unsaved when the operator cannot take the event" in {
    val h = Harness(scenes())
    val out = Files.createTempFile("oversight-plan", ".txt")
    try
      val recording = RecordingOperator(Vector(Street, Person), ApplyChoice.No)
      val operator = Failing(recording, RunEvent.PlanSaved)
      val result = h.result(twoSites ++ Seq("--plan-out", out.toString), operator)
      result shouldBe a[RunResult.Stopped]
      Files.readString(out, UTF_8) should not be empty
      recording.events.result().collect { case e: RunEvent.PlanNotSaved => e } shouldBe empty
    finally Files.deleteIfExists(out)
  }

  it should "say where the strings come from when they are read from a file, and never delete it" in {
    val h = Harness(scenes())
    val file = Files.createTempFile("oversight-strings", ".txt")
    try
      Files.writeString(file, s"$Street\n\n$Person\n", UTF_8)
      val terminal = ScriptedTerminal(Vector.empty, _ => "no")
      h.run(
        twoSites ++ Seq("--strings-file", file.toString),
        terminal
      ) shouldBe ExitCode.SomethingLeft
      terminal.prompts.exists(_.contains("string")) shouldBe false
      terminal.text should include("the bot does not delete it")
      Files.exists(file) shouldBe true
    finally Files.deleteIfExists(file)
  }

  it should "warn before the strings are asked for that they will reach the wikis' search" in {
    val warned = ScriptedTerminal(Vector(Street), _ => "no")
    Harness(scenes()).run(twoSites :+ "--search-strings", warned) shouldBe ExitCode.SomethingLeft
    val warning = warned.events.head
    warning shouldBe s"line: ${ConsoleOperator.SearchWarning}"
    ConsoleOperator.SearchWarning should include("search")
    ConsoleOperator.SearchWarning should include("logged")
    ConsoleOperator.SearchWarning should not include Street
    warned.events.indexWhere(_.startsWith("prompt: sensitive string 1")) should be > 0
    val quiet = ScriptedTerminal(Vector(Street), _ => "no")
    Harness(scenes()).run(twoSites, quiet) shouldBe ExitCode.SomethingLeft
    quiet.lines should not contain ConsoleOperator.SearchWarning
  }

object RunSpec:

  /** An operator that is no console: scripted answers, and the events and results it was given. */
  final class RecordingOperator(strings: Vector[String], apply: ApplyChoice) extends Operator:
    val events = Vector.newBuilder[RunEvent]
    private val told = Vector.newBuilder[RunResult]
    def results: Vector[RunResult] = told.result()
    def sensitiveStrings(): Vector[String] = strings
    def confirmStopFirst(): Boolean = false
    def chooseApply(): ApplyChoice = apply
    def confirmGlobalLock(): Boolean = false
    def confirmSite(siteId: String): Boolean = false
    def tell(event: RunEvent): Unit = events += event
    def finished(result: RunResult): Unit = told += result

  /** `inner`, except that it throws on taking `event`. */
  final class Failing(inner: Operator, event: RunEvent) extends Operator:
    def sensitiveStrings(): Vector[String] = inner.sensitiveStrings()
    def confirmStopFirst(): Boolean = inner.confirmStopFirst()
    def chooseApply(): ApplyChoice = inner.chooseApply()
    def confirmGlobalLock(): Boolean = inner.confirmGlobalLock()
    def confirmSite(siteId: String): Boolean = inner.confirmSite(siteId)
    def tell(told: RunEvent): Unit =
      if told == event then throw IllegalStateException("the operator is gone")
      inner.tell(told)
    def finished(result: RunResult): Unit = inner.finished(result)

  /** Gives `strings` to the hidden prompts, then an empty answer; `answer` to the other prompts.
    * Records the prompts and the lines.
    */
  final class ScriptedTerminal(strings: Vector[String], answer: String => String) extends Terminal:
    private val printed = ConcurrentLinkedQueue[String]()
    private val asked = ConcurrentLinkedQueue[String]()
    private val ordered = ConcurrentLinkedQueue[String]()
    private val left = ConcurrentLinkedQueue[String](strings.asJava)
    def readHidden(prompt: String): String =
      asked.add(prompt)
      ordered.add(s"prompt: $prompt")
      Option(left.poll()).getOrElse("")
    def readLine(prompt: String): String =
      asked.add(prompt)
      ordered.add(s"prompt: $prompt")
      answer(prompt)
    def println(line: String): Unit = // scalafix:ok DisableSyntax.println
      printed.add(line)
      ordered.add(s"line: $line")

    /** The prompts and the lines in the order they came. */
    def events: Vector[String] = ordered.asScala.toVector
    def lines: Vector[String] = printed.asScala.toVector
    def prompts: Vector[String] = asked.asScala.toVector
    def text: String = (prompts ++ lines).mkString("\n")

  /** `inner` whose contributions fail with `error`. */
  final class Throwing(inner: SiteReader, error: Throwable) extends Forwarding(inner):
    override def contributions(name: UserName) = throw error

  /** `inner`, adding `write` to `events` before each write. */
  final class Recording(inner: SiteWriter, events: ConcurrentLinkedQueue[String])
      extends SiteWriter:
    def site: Site = inner.site
    def block(n: UserName, h: Boolean, rb: Boolean, r: String): Outcome =
      events.add("write")
      inner.block(n, h, rb, r)
    def blockEntry(n: UserName): Option[LogId] = inner.blockEntry(n)
    def suppress(s: Suppression[?], r: String): Vector[ItemOutcome] =
      events.add("write")
      inner.suppress(s, r)
    def clean(e: CleanEdit, s: String, m: Matcher): CleanResult =
      events.add("write")
      inner.clean(e, s, m)
