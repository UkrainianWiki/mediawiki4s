package ua.org.wikimedia.mediawiki4s.bots.metrics.cli

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Labels, Options}
import ua.org.wikimedia.mediawiki4s.bots.{SafeError, Site}
import ua.org.wikimedia.mediawiki4s.cli.ExitStatus
import ua.org.wikimedia.mediawiki4s.session.Credentials
import ua.org.wikimedia.mediawiki4s.testkit.ScriptedBackend

class MainSpec extends AnyFlatSpec with Matchers:

  private val Contact =
    Map("MEDIAWIKI4S_USER_AGENT" -> "ExampleBot/1.0 (https://example.org/ExampleBot)")

  /** A register whose one activity names a wiki that is not Wikimedia's. */
  private def options(): Options =
    val dir = Files.createTempDirectory("metrics")
    val register = Files.writeString(
      dir.resolve("activities.tsv"),
      "activity\tname\tprogramme\tstart\tend\twiki\tsource\tvalue\n" +
        "a\tA\tp\t2025-01-01\t2025-01-02\txx.wikipeda\tcategory\tExample\n",
      UTF_8
    )
    Options(
      2025,
      register,
      None,
      None,
      None,
      Some(ZoneOffset.UTC),
      dir.resolve("report"),
      dir.resolve("cache"),
      keep = false,
      None,
      Labels.English
    )

  private def run(of: Options, env: Map[String, String]): (ExitStatus, Vector[String]) =
    val told = ConcurrentLinkedQueue[String]()
    val status = Main.run(of, env, () => ScriptedBackend.sync(), told.add(_): Unit)
    (status, told.asScala.toVector)

  "A run" should "send nothing to a host that is not Wikimedia's, and tell the activity" in {
    val asked = options()
    val (status, told) = run(asked, Contact)
    status shouldBe ExitStatus.Failed
    told should contain("a: not counted: NotAWikimediaWiki")
    Files.exists(asked.out.resolve("notes.txt")) shouldBe true
  }

  it should "log in to no address that is not https, whatever wiki it is" in {
    val open = Main.opening(
      Some(Credentials.BotPassword("ExampleBot@example", "example")),
      UserAgent.from(Contact),
      ScriptedBackend.sync(),
      _ => ()
    )
    for url <- Vector("http://xx.wikipedia.org", "//xx.wikipedia.org") do
      val refused = intercept[Exception](open(Site.wikimedia("xxwiki", url)))
      SafeError.describe(refused) shouldBe "NotHttps"
  }

  it should "be refused without an operator contact, writing nothing" in {
    val asked = options()
    val (status, told) = run(asked, Map.empty)
    status shouldBe ExitStatus.Usage
    told.mkString should include("MEDIAWIKI4S_USER_AGENT")
    Files.exists(asked.out) shouldBe false
  }

  it should "be refused when an input file has an error" in {
    val asked = options()
    val (status, _) = run(asked.copy(register = Path.of("no-such-file.tsv")), Contact)
    status shouldBe ExitStatus.Usage
    Files.exists(asked.out) shouldBe false
  }
