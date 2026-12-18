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

class SetupTraceSpec extends AnyFlatSpec with Matchers:

  "setup.sh on 1.43" should "trace exactly the golden actions" in {
    SetupTrace.run("1.43") shouldBe Files.readString(
      RepositoryRoot.find().resolve("core/src/test/resources/container/setup-1.43.trace")
    )
  }

  it should "print no generated password" in {
    SetupTrace.run("1.43") should not include regex("[0-9a-f]{32}")
  }
