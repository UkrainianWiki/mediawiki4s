package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

import scala.jdk.CollectionConverters.*

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.Container
import ua.org.wikimedia.mediawiki4s.ContainerWiki
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime.given
import ua.org.wikimedia.mediawiki4s.cli.ExitStatus
import ua.org.wikimedia.mediawiki4s.cli.StopSignal
import ua.org.wikimedia.mediawiki4s.session.Credentials
import ua.org.wikimedia.mediawiki4s.testkit.TestWiki

/** The tool against the disposable wiki: the session, a read, and a write that is a dry run without
  * `--confirm` and is saved with it, read back anonymously. The credentials are the container's,
  * passed to the tool as its environment; nothing here prints or compares them.
  */
class MwxContainerSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private final class Streams extends Io:
    private val outLines = ConcurrentLinkedQueue[String]()
    private val errLines = ConcurrentLinkedQueue[String]()
    def out(line: String): Unit = outLines.add(line): Unit
    def err(line: String): Unit = errLines.add(line): Unit
    def stdin: Iterator[String] = Iterator.empty
    def terminal: Boolean = false
    def width: Int = Io.DefaultWidth
    def outText: Vector[String] = outLines.asScala.toVector
    def errText: Vector[String] = errLines.asScala.toVector

  private val homeFolderMade = AtomicBoolean(false)

  private lazy val homeFolder =
    homeFolderMade.set(true)
    Files.createTempDirectory("mwx-container-home")

  override def afterAll(): Unit = if homeFolderMade.get then TempFolders.delete(homeFolder)

  private val Text = "Written by mwx in the container spec."

  /** The tool's environment: the container's endpoint and bot password, an empty home. */
  private def environment: Map[String, String] =
    val bot = ContainerWiki.credentials
    Map(
      "MWX_WIKI" -> ContainerWiki.endpoint.toString,
      Credentials.BotUserVariable -> bot.user,
      Credentials.BotPasswordVariable -> bot.password,
      "MEDIAWIKI4S_USER_AGENT" -> TestWiki.userAgent.value,
      "HOME" -> homeFolder.toString
    )

  private def mwx(args: String*): (ExitStatus, Streams) =
    val streams = Streams()
    val backend = DefaultSyncBackend()
    try
      (Run.line(args.toVector, environment, streams, backend, Facts.default, StopSignal()), streams)
    finally backend.close()

  /** Checks that the endpoint is the container's wiki before the tool logs in or writes. */
  private def checked(): Unit = ContainerWiki.requireExampleWiki(ContainerWiki.wiki())

  "mwx" should "show the account of the session" taggedAs Container in {
    checked()
    val (status, streams) = mwx("whoami")
    withClue(streams.errText)(status shouldBe ExitStatus.Ok)
    streams.outText.mkString("\n") should include("name: ExampleAdmin")
  }

  it should "read a list as rows" taggedAs Container in {
    checked()
    val (status, streams) = mwx("query", "list=allpages", "-o", "jsonl")
    withClue(streams.errText)(status shouldBe ExitStatus.Ok)
    streams.outText should not be empty
    streams.outText.foreach(row => row should startWith("{"))
  }

  it should "send an edit only with --confirm, and the page reads back anonymously" taggedAs
    Container in {
      checked()
      val anonymous = ContainerWiki.wiki()
      val sandbox = ContainerWiki.uniqueTitle("MwxSandbox")
      anonymous.pages.text(sandbox) shouldBe None

      val (dry, dryStreams) = mwx("edit", s"title=$sandbox", s"text=$Text")
      withClue(dryStreams.errText)(dry shouldBe ExitStatus.Ok)
      dryStreams.errText.exists(_.startsWith(Run.DryRunPrefix)) shouldBe true
      anonymous.pages.text(sandbox) shouldBe None

      val (sent, sentStreams) = mwx("edit", s"title=$sandbox", s"text=$Text", "--confirm")
      withClue(sentStreams.errText)(sent shouldBe ExitStatus.Ok)
      anonymous.pages.text(sandbox).map(_.content) shouldBe Some(Text)
    }
