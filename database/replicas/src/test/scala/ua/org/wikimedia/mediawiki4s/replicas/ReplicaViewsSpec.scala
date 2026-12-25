package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.nio.file.Files

import scala.sys.process.{Process, ProcessLogger}
import scala.util.Try

import ua.org.wikimedia.mediawiki4s.RepositoryRoot

/** What the local servers of the Container tests are made of. It starts none. */
class ReplicaViewsSpec extends AnyFlatSpec with Matchers:

  private val Root = RepositoryRoot.find()
  private val Script = "scripts/replica-views.py"

  private def file(path: String): String = Files.readString(Root.resolve(path))

  /** The output of `scripts/replica-views.py`, which has to succeed. */
  private def script(arguments: String*): String =
    val hasPython = Try(Process(Seq("python3", "--version")).!(ProcessLogger(_ => ()))).toOption
    assume(hasPython.contains(0), "python3 is not on the PATH")
    Process(Seq("python3", Script) ++ arguments, Root.toFile).!!

  "the views of the local replicas" should "be those that the recorded files give" in:
    script() shouldBe file("docker/replicas/views.sql")

  "the script that writes them" should "pass its own test" in:
    script("--self-test") shouldBe ""

  "the links server" should "have the tables that the module asks it for" in:
    val names = """(?m)^LINKS_TABLES="([^"]*)"$""".r
      .findFirstMatchIn(file("docker/replicas/setup.sh"))
      .map(_.group(1).split(" ").toSet)

    names shouldBe Some(Host.LinksTables)
