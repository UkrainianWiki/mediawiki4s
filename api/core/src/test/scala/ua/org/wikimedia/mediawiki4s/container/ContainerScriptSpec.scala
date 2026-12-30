package ua.org.wikimedia.mediawiki4s.container

import java.nio.file.Files
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.jdk.CollectionConverters.*
import ua.org.wikimedia.mediawiki4s.RepositoryRoot

/** Runs `scripts/mediawiki-container.sh` in its trace mode: no docker, curl or sleep is run, and
  * the script prints each command it would run.
  */
object ContainerScript:

  private val Script = "scripts/mediawiki-container.sh"

  /** The prefixes of the variables the script or compose read, cleared so that a developer's own
    * settings do not reach the trace.
    */
  private val Cleared = Vector("MEDIAWIKI4S_", "COMPOSE_")

  final case class Traced(exit: Int, stdout: String, stderr: String)

  /** The trace of a run that must succeed. */
  def trace(args: String*): String =
    val result = traceWith(Map.empty, args*)
    if result.exit != 0 then
      throw IllegalStateException(s"mediawiki-container.sh exited ${result.exit}: ${result.stderr}")
    result.stdout

  def traceWith(env: Map[String, String], args: String*): Traced =
    val builder = ProcessBuilder(("bash" +: Script +: args).asJava)
    builder.directory(RepositoryRoot.find().toFile)
    val vars = builder.environment()
    vars.keySet.removeIf(name => Cleared.exists(name.startsWith))
    vars.put("MEDIAWIKI4S_CONTAINER_TRACE", "1")
    env.foreach((name, value) => vars.put(name, value))
    val errors = Files.createTempFile("container-trace", ".err")
    try
      builder.redirectError(errors.toFile)
      val process = builder.start()
      val out = String(process.getInputStream.readAllBytes(), "UTF-8")
      val status = process.waitFor()
      Traced(status, out, Files.readString(errors))
    finally Files.deleteIfExists(errors)

class ContainerScriptSpec extends AnyFlatSpec with Matchers with NeedsHostBash:

  import ContainerScript.{trace, traceWith}

  private val Usage = 2
  private val Refused = 1

  /** The status of an up refused before compose's up ran: nothing was started. */
  private val NotStarted = 3
  private val DevCompose =
    "docker compose -p mediawiki4s-mediawiki -f docker/mediawiki/compose.yml --profile more"
  private val ScanCompose =
    "docker compose -p mediawiki4s-version-scan -f docker/mediawiki/compose.yml --profile more"

  private def golden(command: String): String =
    Files.readString(
      RepositoryRoot.find().resolve(s"api/core/src/test/resources/container/$command.trace")
    )

  "mediawiki-container.sh without options" should "trace the golden commands" in {
    Seq("up", "env", "down", "url").foreach(cmd => trace(cmd) shouldBe golden(cmd))
  }

  it should "tell a failed install to run down, then up" in {
    val result = traceWith(Map("MEDIAWIKI4S_CONTAINER_TRACE_FAIL" -> "/setup.sh"), "up")
    result.exit shouldBe Refused
    result.stderr should include(
      "the install is incomplete: run scripts/mediawiki-container.sh down, then up, to start clean"
    )
  }

  "--scan" should "use its own project, port 8090 and one wiki" in {
    val up = trace("--scan", "up", "--version", "1.35")
    up should include("docker compose -p mediawiki4s-version-scan")
    up should not include ("-p mediawiki4s-mediawiki ")
    up should include("MEDIAWIKI4S_SERVER=http://localhost:8090")
    up should include("MEDIAWIKI4S_SITENAME=ExampleWiki ")
    up should include("run curl -fsS http://localhost:8090/api.php?")
    up should endWith("\nhttp://localhost:8090/api.php\n")
    trace("--scan", "url") shouldBe "http://localhost:8090/api.php\n"
  }

  it should "publish the scan's port to compose's up" in {
    trace("--scan", "up", "--version", "1.35") should include(
      s"run env MEDIAWIKI4S_CONTAINER_IMAGE=mediawiki:1.35 MEDIAWIKI4S_CONTAINER_PORT=8090 $ScanCompose up -d mediawiki\n"
    )
    trace("--scan", "up") should include(
      s"run env MEDIAWIKI4S_CONTAINER_PORT=8090 $ScanCompose up -d mediawiki\n"
    )
  }

  it should "take its port from MEDIAWIKI4S_SCAN_PORT, never from the developer's" in {
    val up = traceWith(
      Map("MEDIAWIKI4S_SCAN_PORT" -> "8091", "MEDIAWIKI4S_CONTAINER_PORT" -> "8085"),
      "--scan",
      "up"
    )
    up.exit shouldBe 0
    up.stdout should include("MEDIAWIKI4S_CONTAINER_PORT=8091 ")
    up.stdout should include("MEDIAWIKI4S_SERVER=http://localhost:8091")
    up.stdout should not include ("8085")
  }

  it should "remove only its own project" in {
    trace("--scan", "down") shouldBe
      s"run $ScanCompose down --volumes\n"
  }

  it should "read only its own project's environment" in {
    trace("--scan", "env") shouldBe
      s"run $ScanCompose ps --services --status running\n" +
      s"run $ScanCompose exec -T mediawiki cat /var/www/data/mediawiki4s.env\n" +
      "export MEDIAWIKI4S_CONTAINER=1\n"
  }

  it should "refuse to start over a leftover scan project" in {
    val result = traceWith(
      Map("MEDIAWIKI4S_CONTAINER_TRACE_LEFTOVER" -> "1"),
      "--scan",
      "up",
      "--version",
      "1.35"
    )
    result.exit shouldBe NotStarted
    result.stderr shouldBe "mediawiki-container: a scan container is left from an earlier " +
      "run: run scripts/mediawiki-container.sh --scan down\n"
    result.stdout should not include ("down")
    result.stdout should not include (" up -d")
  }

  it should "refuse to start when it cannot list the scan project" in {
    val result = traceWith(
      Map("MEDIAWIKI4S_CONTAINER_TRACE_FAIL" -> "ps -a -q"),
      "--scan",
      "up",
      "--version",
      "1.35"
    )
    result.exit shouldBe NotStarted
    result.stderr shouldBe "mediawiki-container: cannot list the containers of the scan " +
      "project mediawiki4s-version-scan\n"
    result.stdout should not include (" up -d")
  }

  it should "start one wiki only, whatever MEDIAWIKI4S_CONTAINER_WIKIS says" in {
    Vector("1", "2", "3", "x").foreach { wikis =>
      traceWith(Map("MEDIAWIKI4S_CONTAINER_WIKIS" -> wikis), "--scan", "up") shouldBe
        traceWith(Map.empty, "--scan", "up")
    }
  }

  it should "take down, read and describe its wiki whatever MEDIAWIKI4S_CONTAINER_WIKIS says" in {
    Vector(Vector("down"), Vector("env"), Vector("url"), Vector("findings")).foreach { command =>
      val result = traceWith(Map("MEDIAWIKI4S_CONTAINER_WIKIS" -> "3"), ("--scan" +: command)*)
      result.exit shouldBe 0
      result.stdout shouldBe trace(("--scan" +: command)*)
    }
  }

  it should "tell a failed install to run --scan down" in {
    val result =
      traceWith(Map("MEDIAWIKI4S_CONTAINER_TRACE_FAIL" -> "/setup.sh"), "--scan", "up")
    result.exit shouldBe Refused
    result.stderr should include(
      "run scripts/mediawiki-container.sh --scan down, then --scan up, to start clean"
    )
  }

  it should "print the findings file of its own wiki, nothing when there is none" in {
    trace("--scan", "findings") shouldBe
      s"run $ScanCompose ps --services --status running\n" +
      s"run $ScanCompose exec -T mediawiki sh -c [ ! -e \"$$1\" ] || cat \"$$1\" " +
      "findings /var/www/data/mediawiki4s.findings\n"
  }

  "--version" should "pick the official image to 1.47 and the local one for 1.48" in {
    Vector("1.27", "1.39", "1.47").foreach { version =>
      val up = trace("--scan", "up", "--version", version)
      up should include(s"run env MEDIAWIKI4S_CONTAINER_IMAGE=mediawiki:$version ")
      up should not include ("image inspect")
    }
    val local = trace("--scan", "up", "--version", "1.48")
    local should include("run docker image inspect mediawiki4s-scan/mediawiki:1.48\n")
    local should include("run env MEDIAWIKI4S_CONTAINER_IMAGE=mediawiki4s-scan/mediawiki:1.48 ")
    local.indexOf("image inspect") should be < local.indexOf(" up -d ")
  }

  it should "take the options in any order, and without --scan" in {
    trace("--scan", "--version", "1.39", "up") shouldBe trace("--scan", "up", "--version", "1.39")
    trace("up", "--version", "1.39") should include(
      "run env MEDIAWIKI4S_CONTAINER_IMAGE=mediawiki:1.39 docker compose -p mediawiki4s-mediawiki "
    )
  }

  it should "refuse, without --scan, to replace the everyday wiki while it has a container" in {
    val up = trace("up", "--version", "1.39")
    up should startWith(s"run $DevCompose ps -a -q\n")
    up.indexOf("ps -a -q") should be < up.indexOf(" up -d ")
    val result = traceWith(
      Map("MEDIAWIKI4S_CONTAINER_TRACE_LEFTOVER" -> "1"),
      "up",
      "--version",
      "1.39"
    )
    result.exit shouldBe NotStarted
    result.stderr shouldBe "mediawiki-container: --version would replace the wiki of the " +
      "project mediawiki4s-mediawiki, which has a container: run scripts/mediawiki-container.sh " +
      "down first\n"
    result.stdout should not include (" up -d")
    result.stdout should not include ("down")
  }

  it should "refuse --version without --scan when it cannot list the everyday project" in {
    val result =
      traceWith(Map("MEDIAWIKI4S_CONTAINER_TRACE_FAIL" -> "ps -a -q"), "up", "--version", "1.39")
    result.exit shouldBe NotStarted
    result.stderr shouldBe "mediawiki-container: cannot list the containers of the project " +
      "mediawiki4s-mediawiki\n"
    result.stdout should not include (" up -d")
  }

  "up" should "never give the status 3 once compose's up has run" in {
    Vector("1", "2", "3").foreach { status =>
      Vector(Vector("up"), Vector("--scan", "up", "--version", "1.35")).foreach { args =>
        val result = traceWith(
          Map(
            "MEDIAWIKI4S_CONTAINER_TRACE_FAIL" -> " up -d ",
            "MEDIAWIKI4S_CONTAINER_TRACE_FAIL_STATUS" -> status
          ),
          args*
        )
        result.exit shouldBe Refused
        result.stdout should not include (" exec ")
      }
    }
  }

  it should "leave the image unset without --version" in {
    traceWith(Map("MEDIAWIKI4S_CONTAINER_IMAGE" -> "mediawiki:1.40"), "up").stdout shouldBe
      golden("up")
    trace("--scan", "up") should not include ("MEDIAWIKI4S_CONTAINER_IMAGE")
  }

  it should "refuse 1.48 when its image has not been built" in {
    val result = traceWith(
      Map("MEDIAWIKI4S_CONTAINER_TRACE_FAIL" -> "image inspect"),
      "--scan",
      "up",
      "--version",
      "1.48"
    )
    result.exit shouldBe NotStarted
    result.stderr should include("build it with scripts/version-scan.sh image")
    result.stdout should not include (" up -d")
  }

  it should "refuse a version outside 1.27 to 1.48" in {
    Vector("1.26", "1.49", "../x", "1.4", "2.27", "").foreach { version =>
      val result = traceWith(Map.empty, "--scan", "up", "--version", version)
      result.exit shouldBe Usage
      result.stdout shouldBe ""
      result.stderr should include("1.27 to 1.48")
    }
  }

  it should "refuse a command other than up" in {
    Vector("down", "url", "env", "findings").foreach { command =>
      val result = traceWith(Map.empty, "--scan", command, "--version", "1.39")
      result.exit shouldBe Usage
      result.stdout shouldBe ""
    }
  }

  "the script" should "refuse an unknown option or a second command" in {
    Vector(Vector("--scna", "up"), Vector("up", "down"), Vector("--version")).foreach { args =>
      val result = traceWith(Map.empty, args*)
      result.exit shouldBe Usage
      result.stdout shouldBe ""
    }
  }

  it should "never stop or remove a container by name" in {
    val text = Files.readString(RepositoryRoot.find().resolve("scripts/mediawiki-container.sh"))
    text should not include regex("docker (rm|stop|kill|system prune)")
  }

  "compose.yml" should "take every service's image from MEDIAWIKI4S_CONTAINER_IMAGE, 1.47 by default" in {
    val images = Files
      .readAllLines(RepositoryRoot.find().resolve("docker/mediawiki/compose.yml"))
      .asScala
      .map(_.trim)
      .filter(_.startsWith("image:"))
    images shouldBe Seq.fill(3)("image: ${MEDIAWIKI4S_CONTAINER_IMAGE:-mediawiki:1.47}")
  }

  "version-scan.sh" should "unset MEDIAWIKI4S_CONTAINER_WIKIS and check the status of every eval" in {
    val lines = Files
      .readAllLines(RepositoryRoot.find().resolve("scripts/version-scan.sh"))
      .asScala
      .map(_.trim)
      .toVector
    lines should contain("unset MEDIAWIKI4S_CONTAINER_WIKIS")
    val evals = lines.filter(_.startsWith("eval "))
    evals should not be empty
    all(evals) should endWith("|| exit 1")
  }

  it should "add 1.47, the control, to all's versions, and run 1.43 as an ordinary version" in {
    val script = RepositoryRoot.find().resolve("scripts/version-scan.sh")
    val lines = Files.readAllLines(script).asScala.toVector
    def block(start: String, end: String => Boolean): Vector[String] =
      val from = lines.indexWhere(_.startsWith(start))
      from should be >= 0
      lines.slice(from, lines.indexWhere(end, from) + 1)
    // the script's own arrays and functions; its layers are a stub that prints its arguments
    val driver = Vector(
      block("ALL_VERSIONS=(", _.endsWith(")")),
      block("RESPONSE_VERSIONS=(", _.endsWith(")")),
      block("one_of() {", _ == "}"),
      block("all() {", _ == "}"),
      Vector("ROOT=\"$1\"", "shift", "all \"$@\"")
    ).flatten.mkString("\n")
    val root = Files.createTempDirectory("version-scan-all")
    val stub = root.resolve("scripts/version-scan.sh")
    try
      Files.createDirectories(stub.getParent)
      Files.writeString(stub, "#!/usr/bin/env bash\necho \"$*\"\n")
      stub.toFile.setExecutable(true) shouldBe true
      def layers(versions: String*): Vector[String] =
        val builder = ProcessBuilder(
          (Vector("bash", "-c", driver, "version-scan", root.toString) ++ versions).asJava
        )
        builder.redirectErrorStream(true)
        val process = builder.start()
        val output = String(process.getInputStream.readAllBytes(), "UTF-8")
        withClue(output)(process.waitFor() shouldBe 0)
        output.linesIterator.toVector

      layers("1.35") shouldBe Vector("request 1.35 1.47", "response 1.35 1.47", "report", "shapes")
      layers("1.43", "1.47") shouldBe
        Vector("request 1.43 1.47", "response 1.43 1.47", "report", "shapes")
      val everything = layers()
      everything.head.split(' ').toVector should contain allOf ("1.43", "1.47")
      everything(1) shouldBe "response 1.27 1.31 1.35 1.39 1.43 1.47 1.48"
    finally
      Files.deleteIfExists(stub)
      Files.deleteIfExists(stub.getParent)
      Files.deleteIfExists(root)
  }

  it should "crawl a response version without its paraminfo, and offer shapes" in {
    val script = RepositoryRoot.find().resolve("scripts/version-scan.sh")
    val lines = Files.readAllLines(script).asScala.map(_.trim).toVector
    val text = lines.mkString("\n")
    text should include("paraminfo/scan.json")
    val start = lines.indexWhere(_.startsWith("response_version()"))
    val end = lines.indexWhere(_ == "}", start)
    lines.slice(start, end).exists(_.contains("scan-crawl")) shouldBe true
    lines should contain("sbt \"codegen/run scan-shapes\"")
    lines.indexOf("\"$self\" shapes || status=1") should be > lines.indexOf(
      "\"$self\" report || status=1"
    )
    val builder = ProcessBuilder("bash", "-n", script.toString)
    builder.redirectErrorStream(true)
    val process = builder.start()
    val output = String(process.getInputStream.readAllBytes(), "UTF-8")
    withClue(output)(process.waitFor() shouldBe 0)
  }
