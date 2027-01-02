package ua.org.wikimedia.mediawiki4s.container

import java.nio.file.Files
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.jdk.CollectionConverters.*
import ua.org.wikimedia.mediawiki4s.RepositoryRoot

/** Runs `docker/mediawiki/setup.sh` in its trace mode: no directory, file or PHP is touched, and
  * the script prints each action it would take.
  */
object SetupTrace:

  private val Script = "docker/mediawiki/setup.sh"

  def run(version: String, env: Map[String, String] = Map.empty): String =
    val builder = ProcessBuilder("bash", Script)
    builder.directory(RepositoryRoot.find().toFile)
    val vars = builder.environment()
    vars.put("MEDIAWIKI4S_SETUP_TRACE", "1")
    vars.put("MEDIAWIKI4S_SETUP_VERSION", version)
    vars.put("MEDIAWIKI4S_SERVER", "http://localhost:8080")
    vars.put("MEDIAWIKI4S_SITENAME", "ExampleWiki")
    vars.put("MEDIAWIKI4S_VARIABLE_SUFFIX", "")
    env.foreach((name, value) => vars.put(name, value))
    val errors = Files.createTempFile("setup-trace", ".err")
    try
      builder.redirectError(errors.toFile)
      val process = builder.start()
      val out = String(process.getInputStream.readAllBytes(), "UTF-8")
      val status = process.waitFor()
      val err = Files.readAllLines(errors).asScala.mkString("\n")
      if status != 0 then throw IllegalStateException(s"setup.sh exited $status: $err")
      out
    finally Files.deleteIfExists(errors)

class SetupTraceSpec extends AnyFlatSpec with Matchers with NeedsHostBash:

  "setup.sh on 1.47" should "trace exactly the golden actions" in {
    SetupTrace.run("1.47") shouldBe Files.readString(
      RepositoryRoot.find().resolve("api/core/src/test/resources/container/setup-1.47.trace")
    )
  }

  it should "print no generated password" in {
    SetupTrace.run("1.47") should not include regex("[0-9a-f]{32}")
  }

  /** The lines that give a bot password its grants: createBotPassword's `--grants`, or the
    * environment of the `eval` that makes it before 1.35.
    */
  private def grantLines(trace: String): Vector[String] =
    trace.linesIterator
      .filter(line => line.contains("--grants") || line.contains("MEDIAWIKI4S_BP_GRANTS="))
      .toVector

  "setup.sh" should "use run.php from 1.40 and the .php scripts before" in {
    SetupTrace.run("1.40") should include("run php maintenance/run.php install")
    SetupTrace.run("1.39") should include("run php maintenance/install.php")
    SetupTrace.run("1.39") should not include ("maintenance/run.php")
  }

  it should "make bot passwords by eval before 1.35" in {
    SetupTrace.run("1.34") should not include ("createBotPassword")
    SetupTrace.run("1.34") should include("run php maintenance/eval.php")
    SetupTrace.run("1.35") should include("createBotPassword")
  }

  it should "record each bot password made by eval" in {
    val trace = SetupTrace.run("1.34")
    Vector("ExampleAdmin", "ExampleVandal", "ExamplePatroller", "ExampleOracle").foreach {
      account =>
        trace should include(s"botpassword-made-by-eval\t$account\n")
    }
    SetupTrace.run("1.35") should not include ("botpassword-made-by-eval")
  }

  it should "configure the password factory by init before 1.32 and by its constructor from 1.32" in {
    SetupTrace.run("1.31") should include("->init(")
    SetupTrace.run("1.32") should not include ("->init(")
    SetupTrace.run("1.32") should include(
      "new PasswordFactory($wgPasswordConfig, $wgPasswordDefault)"
    )
  }

  it should "leave out the oversight grant before 1.33 and record it" in {
    val old = SetupTrace.run("1.32")
    grantLines(old) should not be empty
    grantLines(old).foreach(_ should not include ("oversight"))
    old should include("grant-missing\toversight")
    SetupTrace.run("1.33") should include(",oversight")
    SetupTrace.run("1.33") should not include ("grant-missing")
  }

  it should "skip the interwiki count before 1.31" in {
    SetupTrace.run("1.30") should include("check-skipped\tinterwiki-rows")
    SetupTrace.run("1.30") should not include ("--json")
    SetupTrace.run("1.31") should include("run php maintenance/sql.php --json")
  }

  it should "set the server in LocalSettings.php on 1.32 and 1.33, whose install.php refuses --server" in {
    Vector("1.32", "1.33").foreach { version =>
      val trace = SetupTrace.run(version)
      trace should not include ("--server")
      trace should include(
        "append LocalSettings.php\n$wgServer = 'http://localhost:8080';\nend\n"
      )
    }
    Vector("1.27", "1.31", "1.34", "1.43").foreach { version =>
      val trace = SetupTrace.run(version)
      trace should include("--server=http://localhost:8080")
      trace should not include ("$wgServer")
    }
  }

  it should "turn on APCu for the maintenance scripts of 1.33, whose account lock needs it" in {
    val trace = SetupTrace.run("1.33")
    val scripts = trace.linesIterator.filter(_.startsWith("run php ")).toVector
    scripts should not be empty
    scripts.foreach(_ should startWith("run php -d apc.enable_cli=1 maintenance/"))
    Vector("1.27", "1.32", "1.34", "1.43").foreach { version =>
      SetupTrace.run(version) should not include ("apc.enable_cli")
    }
  }

  it should "refuse a server that cannot go in a PHP string on 1.32" in {
    the[RuntimeException] thrownBy SetupTrace.run(
      "1.32",
      Map("MEDIAWIKI4S_SERVER" -> "http://x'y")
    ) should have message "setup.sh exited 1: setup: the server http://x'y cannot go in LocalSettings.php"
  }

  it should "write no findings file on 1.47" in {
    SetupTrace.run("1.47") should not include ("mediawiki4s.findings")
  }

  it should "write no findings file from 1.35 to 1.48" in {
    Vector("1.35", "1.39", "1.40", "1.47", "1.48").foreach { version =>
      SetupTrace.run(version) should not include ("mediawiki4s.findings")
    }
  }

  it should "write every finding of 1.27 once, before the environment file" in {
    val trace = SetupTrace.run("1.27")
    val accounts = Vector(
      "ExampleAdmin",
      "ExampleVandal",
      "ExamplePatroller",
      "ExampleOracle",
      "ExampleOracleBlocked",
      "ExampleOracleHidden",
      "ExampleOraclePartial"
    )
    val findings =
      ("grant-missing\toversight" +: accounts.map(a => s"botpassword-made-by-eval\t$a")) :+
        "check-skipped\tinterwiki-rows"
    trace should include(
      findings.mkString("write /var/www/data/mediawiki4s.findings\n", "\n", "\nend\n")
    )
    trace.indexOf("mediawiki4s.findings") should be < trace.indexOf("mediawiki4s.env")
  }

  it should "refuse a version outside 1.27 to 1.48" in {
    a[RuntimeException] should be thrownBy SetupTrace.run("1.26")
    Vector("1.26", "1.49", "../x", "1.4", "2.27").foreach { version =>
      the[RuntimeException] thrownBy SetupTrace.run(version) should have message
        s"setup.sh exited 1: setup: version $version is not in 1.27 to 1.48"
    }
  }

  it should "never put a password on the eval's command line" in {
    val evals = SetupTrace.run("1.27").linesIterator.filter(_.contains("eval")).toVector
    evals should not be empty
    evals.foreach(_ should not include ("{secret}"))
  }

  it should "print no generated password on any version" in {
    Vector("1.27", "1.31", "1.32", "1.34", "1.39").foreach { version =>
      SetupTrace.run(version) should not include regex("[0-9a-f]{32}")
    }
  }
