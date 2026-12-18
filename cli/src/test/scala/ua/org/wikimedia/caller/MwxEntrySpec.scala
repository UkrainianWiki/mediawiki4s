package ua.org.wikimedia.caller

import java.nio.charset.StandardCharsets
import java.nio.file.Files

import scala.collection.mutable.ArrayBuffer

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.cli.ExitStatus
import ua.org.wikimedia.mediawiki4s.cli.mwx.Main
import ua.org.wikimedia.mediawiki4s.cli.mwx.Mwx
import ua.org.wikimedia.mediawiki4s.cli.mwx.TempFolders
import ua.org.wikimedia.mediawiki4s.testkit.Reply
import ua.org.wikimedia.mediawiki4s.testkit.ScriptedBackend
import ua.org.wikimedia.mediawiki4s.testkit.Step

/** `mwx` from outside the library's packages: `Mwx.run` and `Main` are public, the rest of
  * `cli.mwx` is not.
  */
class MwxEntrySpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  /** A home of the suite's own, so no aliases file of the machine is read. */
  private val homeFolder = Files.createTempDirectory("mwx-entry-home")

  override def afterAll(): Unit = TempFolders.delete(homeFolder)

  private val env = Map("MWX_WIKI" -> "example.org", "HOME" -> homeFolder.toString)

  private def run(
      backend: ScriptedBackend[Identity],
      args: String*
  ): (ExitStatus, Vector[String], Vector[String]) =
    val out = ArrayBuffer.empty[String]
    val err = ArrayBuffer.empty[String]
    val status = Mwx.run(args, env, backend, line => out += line: Unit, line => err += line: Unit)
    (status, out.toVector, err.toVector)

  "Mwx.run" should "print the help on stdout and exit 0, sending nothing" in {
    val backend = ScriptedBackend.sync()
    val (status, out, err) = run(backend, "--help")
    status shouldBe ExitStatus.Ok
    out.exists(_.startsWith("usage: mwx")) shouldBe true
    err shouldBe empty
    backend.sent shouldBe empty
  }

  it should "send a read and print its rows as JSON lines, the count on stderr" in {
    val backend = ScriptedBackend.sync(
      Step.api("action" -> "query", "list" -> "allpages", "maxlag" -> "5")(
        Reply.json(
          """{"batchcomplete":true,"query":{"allpages":[{"pageid":1,"ns":0,"title":"A"}]}}"""
        )
      )
    )
    val (status, out, err) = run(backend, "query", "list=allpages")
    backend.assertExhausted()
    status shouldBe ExitStatus.Ok
    out shouldBe Vector("""{"pageid":1,"ns":0,"title":"A"}""")
    err shouldBe Vector("1 row")
  }

  it should "read the aliases file of the home folder it is given" in {
    val file = homeFolder.resolve(".config").resolve("mwx").resolve("wikis")
    Files.createDirectories(file.getParent)
    Files.writeString(file, "ex = https://example.org/w/api.php\n", StandardCharsets.UTF_8)
    val backend = ScriptedBackend.sync(
      Step.api("action" -> "query", "list" -> "allpages", "maxlag" -> "5")(
        Reply.json("""{"batchcomplete":true,"query":{"allpages":[]}}""")
      )
    )
    val (status, _, err) = run(backend, "--wiki", "ex", "query", "list=allpages")
    backend.assertExhausted()
    status shouldBe ExitStatus.Ok
    err shouldBe Vector("0 rows")
  }

  it should "exit 2 with a usage error" in {
    val (status, out, err) = run(ScriptedBackend.sync(), "qurey")
    status shouldBe ExitStatus.Usage
    out shouldBe empty
    err.head should startWith("mwx: ")
  }

  "the package" should "keep its implementation out of reach" in {
    assertDoesNotCompile("ua.org.wikimedia.mediawiki4s.cli.mwx.Facts.default")
    assertDoesNotCompile("ua.org.wikimedia.mediawiki4s.cli.mwx.Run")
    // The manifest's main class, which `cs launch` starts: public, not called here (it exits).
    val entry: Array[String] => Unit = Main.main
    Option(entry) shouldBe defined
  }
