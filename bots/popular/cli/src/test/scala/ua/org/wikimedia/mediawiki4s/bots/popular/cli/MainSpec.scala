package ua.org.wikimedia.mediawiki4s.bots.popular.cli

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.io.{ByteArrayOutputStream, IOException, OutputStream, PrintStream}
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.{Comparator, UUID}

import scala.collection.mutable.ArrayBuffer
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.prop.TableDrivenPropertyChecks
import sttp.capabilities.Effect
import sttp.client4.{Backend, GenericRequest, Response}
import sttp.monad.MonadError
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.EditTesting
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.bots.popular.publish.ListPage
import ua.org.wikimedia.mediawiki4s.bots.popular.review.Review
import ua.org.wikimedia.mediawiki4s.bots.popular.{
  FakeSources,
  Format,
  Labels,
  MobileFlag,
  Options,
  Outcome,
  Publish,
  Render,
  Selection
}
import ua.org.wikimedia.mediawiki4s.cli.{CtrlC, ExitStatus, StopSignal}
import ua.org.wikimedia.mediawiki4s.dumps.DumpSource
import ua.org.wikimedia.mediawiki4s.session.Credentials
import ua.org.wikimedia.mediawiki4s.testkit.*

class MainSpec extends AnyFlatSpec with Matchers with TableDrivenPropertyChecks:

  private given ApiRuntime[Identity] = VirtualTime[Identity]

  "write" should "fail when the output does" in {
    val full = new OutputStream:
      def write(byte: Int): Unit = throw IOException("no space left")
    an[IOException] should be thrownBy Main.write(PrintStream(full), "list")
    val bytes = ByteArrayOutputStream()
    Main.write(PrintStream(bytes), "list")
    bytes.toString shouldBe "list"
  }

  "status" should "give each outcome its exit status, telling only why a table is unreadable" in {
    val outcomes = Table(
      ("outcome", "status", "told"),
      (Outcome.Done, ExitStatus.Ok, Vector.empty[String]),
      (
        Outcome.Unreadable("t.tsv: the review table cannot be read"),
        ExitStatus.Usage,
        Vector("t.tsv: the review table cannot be read")
      ),
      // The engine has told the conflicts and how short the list is as it ran.
      (Outcome.Conflicts(Vector(PageTitle("One"))), ExitStatus.Usage, Vector.empty[String]),
      (Outcome.Short(2), ExitStatus.Failed, Vector.empty[String]),
      (Outcome.Incomplete, ExitStatus.Failed, Vector.empty[String])
    )
    forAll(outcomes) { (outcome, status, told) =>
      val lines = Vector.newBuilder[String]
      Main.status(outcome, line => (lines += line): Unit) shouldBe status
      lines.result() shouldBe told
    }
  }

  /** The list's page of the publishing cases. */
  private val page = "Sandbox"

  /** The `maxlag` every request of a bot's wiki carries: `WikiConfig`'s default. */
  private val MaxLag = "5"

  /** Commons' configuration is made whatever is published, and it needs a contact. */
  private val withContact = Map("MEDIAWIKI4S_USER_AGENT" -> TestWiki.userAgent.value)

  private val withCredentials = withContact ++ Map(
    Credentials.BotUserVariable -> TestSession.BotUser,
    Credentials.BotPasswordVariable -> TestSession.Password
  )

  /** `step` as a bot's wiki sends it, with `maxlag`; the session's own requests (the login, the
    * tokens, the logout) carry none.
    */
  private def lagged(step: Step): Step = step.copy(expected = step.expected + ("maxlag" -> MaxLag))

  /** A backend over `scripted` that runs the hooks given to [[whenEditing]] while an edit is in
    * flight.
    */
  private final class Pressing(scripted: ScriptedBackend[Identity]) extends Backend[Identity]:
    private val hooks = ArrayBuffer.empty[() => Unit]
    val monad: MonadError[Identity] = scripted.monad
    def whenEditing(hook: () => Unit): Unit = hooks += hook
    def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
      val response = scripted.send(request)
      if scripted.sent.lastOption.flatMap(_.params.get("action")).contains("edit") then
        hooks.foreach(_())
      response
    def close(): Unit = ()

  /** A count of the fake sources on a scripted backend, publishing as `publish` asks, with `env`.
    */
  private final class Fixture(publish: Option[Publish], env: Map[String, String], steps: Step*):
    /** Made by [[run]] and deleted after it, so a fixture that never runs leaves nothing. */
    private val folder = Path.of(System.getProperty("java.io.tmpdir"), s"main-${UUID.randomUUID}")
    val options: Options = Options(
      "xx.wiki",
      LocalDate.of(2026, 1, 1),
      LocalDate.of(2026, 2, 1),
      Selection.Top(1),
      spare = 1,
      allTraffic = false,
      review = None,
      reviewOut = None,
      MobileFlag.Default,
      Format.Text,
      out = Some(folder.resolve("list.txt")),
      folder.resolve("cache"),
      connections = 3,
      cards = None,
      publish = publish
    )
    val scripted: ScriptedBackend[Identity] = ScriptedBackend.sync(steps*)
    val backend: Pressing = Pressing(scripted)
    val sources: FakeSources = FakeSources(Map.empty)
    val installed: ArrayBuffer[StopSignal] = ArrayBuffer.empty
    val told: ArrayBuffer[String] = ArrayBuffer.empty

    /** Runs the count once in the fixture's folder, then deletes the folder; `dumps` chooses the
      * source of the dumps.
      */
    def run(dumps: Map[String, String] => DumpSource = DumpSource.site): ExitStatus =
      val wiring =
        Main.Wiring(env, backend, dumps, (_, _, _) => sources, installed += _, _ => (), told += _)
      Files.createDirectories(folder)
      try Main.count(options, wiring)
      finally deleteTree(folder)

    /** The list as the engine saves it on the page. */
    def list: String =
      val ranked = sources.count(options, _ => ()).ranking.rows
      val reviewed = Review(ranked, Vector.empty, options.selection)
      Render.list(reviewed.list, Format.Wiki, Labels.forWiki(options.wiki), options.flag)

  /** Deletes `folder` and everything under it, the deepest first. */
  private def deleteTree(folder: Path): Unit =
    Using.resource(Files.walk(folder))(_.sorted(Comparator.reverseOrder()).forEach(Files.delete))

  private def listPage(confirm: Boolean) = Some(Publish(Some(page), None, confirm))

  /** The text of the list's page before the run. */
  private val current = s"Intro\n${ListPage.Open}\nold\n${ListPage.Close}\nOutro\n"

  "count" should "open the publication before counting, so a refusal there costs no download" in {
    val fx = Fixture(listPage(confirm = true), withContact)
    fx.run() shouldBe ExitStatus.Usage
    fx.told.last should include("--confirm")
    fx.sources.calls shouldBe empty
    fx.scripted.sent shouldBe empty
    fx.installed shouldBe empty
  }

  it should "choose the dumps once, before the login of a publication" in {
    val wrong = "MEDIAWIKI4S_DUMPS names no folder: /nowhere"
    val fx = Fixture(listPage(confirm = true), withCredentials)
    fx.run(_ => throw IllegalArgumentException(wrong)) shouldBe ExitStatus.Usage
    fx.told shouldBe Vector(wrong)
    fx.scripted.sent shouldBe empty
    fx.sources.calls shouldBe empty
    val chosen = ArrayBuffer.empty[DumpSource]
    val counted = Fixture(None, Map.empty)
    counted.run { env =>
      chosen += DumpSource.site(env)
      chosen.last
    } shouldBe ExitStatus.Ok
    chosen should have size 1
  }

  it should "need no contact, and refuse a User-Agent set without one" in {
    val unset = Fixture(
      listPage(confirm = false),
      Map.empty,
      lagged(EditTesting.read(10, current).anonymous)
    )
    unset.run() shouldBe ExitStatus.Ok
    unset.scripted.assertExhausted()
    val nameless =
      Fixture(listPage(confirm = false), Map("MEDIAWIKI4S_USER_AGENT" -> "Example/1.0"))
    nameless.run() shouldBe ExitStatus.Usage
    nameless.told.last shouldBe "set MEDIAWIKI4S_USER_AGENT with an operator contact"
    nameless.sources.calls shouldBe empty
  }

  it should "install the Ctrl-C handler only when it confirms writes" in {
    val reads = Fixture(None, Map.empty)
    reads.run() shouldBe ExitStatus.Ok
    reads.sources.calls should contain("count")
    reads.installed shouldBe empty
    val dryRun =
      Fixture(
        listPage(confirm = false),
        withContact,
        lagged(EditTesting.read(10, current).anonymous)
      )
    dryRun.run() shouldBe ExitStatus.Ok
    dryRun.told should contain(s"page $page:")
    dryRun.installed shouldBe empty
    dryRun.scripted.assertExhausted()
  }

  it should "end with the signal's status when a stop is pressed during a write" in {
    val signals = Table("status", ExitStatus.Interrupted, ExitStatus.Terminated)
    forAll(signals) { status =>
      val probe = Fixture(listPage(confirm = true), withCredentials)
      val text = ListPage.replaced(current, probe.list).toOption.get
      val summary = ListPage.summary(probe.options.wiki, probe.options.from, probe.options.to)
      val found =
        """{"batchcomplete":true,"query":{"pages":[{"pageid":7,"ns":0,"title":"Sandbox"}]}}"""
      val edit = Step.write(
        "action" -> "edit",
        "title" -> page,
        "text" -> text,
        "summary" -> summary,
        "baserevid" -> "10",
        "starttimestamp" -> EditTesting.T,
        "nocreate" -> ""
      )(EditTesting.saved)
      val logout =
        Step.api("action" -> "logout", "token" -> TestSession.CsrfToken)(Reply.json("{}"))
      val steps = TestSession.login() ++
        Seq(lagged(Step.user("action" -> "query", "titles" -> page)(Reply.json(found)))) ++
        Seq(lagged(EditTesting.read(10, current)), TestSession.csrf(), lagged(edit), logout)
      val fx = Fixture(listPage(confirm = true), withCredentials, steps*)
      fx.backend.whenEditing(() =>
        CtrlC.handler(fx.installed.head, () => (), code => fail(s"quit with $code"), status)()
      )
      val ended = fx.run()
      withClue(s"${status.code}: ${fx.told.mkString(" | ")}: ") {
        ended shouldBe status
        fx.told should contain(s"saved $page")
        fx.installed.size shouldBe 1
        fx.scripted.assertExhausted()
      }
    }
  }

  it should "keep the signal's status when the write in flight fails with an unknown outcome" in {
    val signals = Table("status", ExitStatus.Interrupted, ExitStatus.Terminated)
    forAll(signals) { status =>
      val probe = Fixture(listPage(confirm = true), withCredentials)
      val text = ListPage.replaced(current, probe.list).toOption.get
      val summary = ListPage.summary(probe.options.wiki, probe.options.from, probe.options.to)
      val found =
        """{"batchcomplete":true,"query":{"pages":[{"pageid":7,"ns":0,"title":"Sandbox"}]}}"""
      val internal = Reply.json(
        """{"errors":[{"code":"internal_api_error_DBQueryError","text":"Failed.","module":"main"}]}"""
      )
      val edit = Step.write(
        "action" -> "edit",
        "title" -> page,
        "text" -> text,
        "summary" -> summary,
        "baserevid" -> "10",
        "starttimestamp" -> EditTesting.T,
        "nocreate" -> ""
      )(internal)
      val logout =
        Step.api("action" -> "logout", "token" -> TestSession.CsrfToken)(Reply.json("{}"))
      val steps = TestSession.login() ++
        Seq(lagged(Step.user("action" -> "query", "titles" -> page)(Reply.json(found)))) ++
        Seq(lagged(EditTesting.read(10, current)), TestSession.csrf(), lagged(edit), logout)
      val fx = Fixture(listPage(confirm = true), withCredentials, steps*)
      fx.backend.whenEditing(() =>
        CtrlC.handler(fx.installed.head, () => (), code => fail(s"quit with $code"), status)()
      )
      val ended = fx.run()
      withClue(s"${status.code}: ${fx.told.mkString(" | ")}: ") {
        ended shouldBe status
        fx.told.exists(_.contains("internal_api_error_DBQueryError")) shouldBe true
        fx.scripted.assertExhausted()
      }
    }
  }
