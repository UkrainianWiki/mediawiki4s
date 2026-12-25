package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.attribute.PosixFilePermissions
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

import ua.org.wikimedia.mediawiki4s.RepositoryRoot
import ua.org.wikimedia.mediawiki4s.container.NeedsHostBash

/** Runs `scripts/replica-container.sh` with a stand-in for `docker` on the `PATH`, so nothing is
  * started.
  */
class ReplicaScriptSpec extends AnyFlatSpec with Matchers with NeedsHostBash:

  private final case class Ended(exit: Int, out: String, err: String)

  /** Answers as compose does with both servers up; for the port of `links` it runs `links`, and the
    * server `unready` has no password file, since its set-up did not finish.
    */
  private def docker(links: String, unready: String): String =
    s"""#!/usr/bin/env bash
       |case "$$*" in
       |  *" port main 3306") echo 127.0.0.1:13306 ;;
       |  *" port links 3306") $links ;;
       |  *" $unready cat /root/replica.password") exit 1 ;;
       |  *" cat /root/replica.password") echo example ;;
       |esac
       |""".stripMargin

  private def run(command: String, links: String): Ended = run(command, links, "none")

  private def run(command: String, links: String, unready: String): Ended =
    val folder = Files.createTempDirectory("replica-script")
    val stub = folder.resolve("docker")
    val errors = folder.resolve("errors")
    try
      Files.writeString(stub, docker(links, unready))
      Files.setPosixFilePermissions(stub, PosixFilePermissions.fromString("rwx------"))
      val builder = ProcessBuilder("bash", "scripts/replica-container.sh", command)
      builder.directory(RepositoryRoot.find().toFile)
      builder.environment.asScala.updateWith("PATH")(_.map(path => s"$folder:$path"))
      builder.redirectError(errors.toFile)
      val process = builder.start()
      val out = String(process.getInputStream.readAllBytes(), UTF_8)
      Ended(process.waitFor(), out, Files.readString(errors))
    finally Vector(stub, errors, folder).foreach((path: Path) => Files.deleteIfExists(path))

  private val Up = "echo 127.0.0.1:13307"

  /** What compose may do for a server that is not up: fail, print nothing or no port. */
  private val Down = Vector("exit 1", ":", "echo :0", "echo 127.0.0.1:")

  "env" should "print the variables of both servers" in:
    val ended = run("env", Up)

    ended.exit shouldBe 0
    ended.out.linesIterator.toVector shouldBe Vector(
      "export MEDIAWIKI4S_CONTAINER=1",
      "export MEDIAWIKI4S_REPLICA_MAIN_PORT=13306",
      "export MEDIAWIKI4S_REPLICA_LINKS_PORT=13307",
      "export MEDIAWIKI4S_REPLICA_USER=replica",
      "export MEDIAWIKI4S_REPLICA_PASSWORD=example"
    )

  it should "fail and print none when a server has no port" in:
    for links <- Down do
      val ended = run("env", links)
      withClue(links)((ended.exit, ended.out) shouldBe (1, ""))
      ended.err should include("the servers are not running")

  it should "fail and print none when the set-up of a server did not finish" in:
    for server <- Vector("main", "links") do
      val ended = run("env", Up, server)
      withClue(server)((ended.exit, ended.out) shouldBe (1, ""))
      ended.err should include("not set up")

  "up" should "print where both servers are" in:
    val ended = run("up", Up)

    ended.exit shouldBe 0
    ended.out shouldBe "main: 127.0.0.1:13306\nlinks: 127.0.0.1:13307\n"

  it should "fail and print no address when a server has no port" in:
    for links <- Down do
      val ended = run("up", links)
      withClue(links)((ended.exit, ended.out) shouldBe (1, ""))
      ended.err should include("run scripts/replica-container.sh down")
