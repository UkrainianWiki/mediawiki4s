package ua.org.wikimedia.mediawiki4s.examples

import java.nio.file.Files
import java.nio.file.Paths
import java.util.regex.Pattern

import scala.jdk.CollectionConverters.*

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime.given
import ua.org.wikimedia.mediawiki4s.cli.ExitStatus
import ua.org.wikimedia.mediawiki4s.cli.StopSignal
import ua.org.wikimedia.mediawiki4s.cli.mwx.CommandLine
import ua.org.wikimedia.mediawiki4s.cli.mwx.Facts
import ua.org.wikimedia.mediawiki4s.cli.mwx.Main
import ua.org.wikimedia.mediawiki4s.cli.mwx.RecordingIo
import ua.org.wikimedia.mediawiki4s.cli.mwx.Run
import ua.org.wikimedia.mediawiki4s.cli.mwx.TempFolders
import ua.org.wikimedia.mediawiki4s.testkit.ScriptedBackend

/** Every command of `mwx`'s README, written as a shell would pass it, is read by the tool's own
  * parser, and run offline on a backend that fails on any request: with `--check` (no wiki is
  * asked) for an action or a replay, as it stands for `examples`. `whoami` (it refuses `--check`),
  * the line that resumes a read from a token the README only names, and the confirmed write (it
  * needs credentials) are checked by reading only.
  */
class MwxReadmeSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private val Readme = Paths.get("api/cli/README.md")
  private val Program = "mwx "
  private val Quotes = Set('\'', '"')
  private val Pipe = " | "

  /** An empty home folder, so no aliases file of the machine's is read. */
  private val homeFolder = Files.createTempDirectory("mwx-readme-home")

  override def afterAll(): Unit = TempFolders.delete(homeFolder)

  private val env = Map("MWX_WIKI" -> "example.org", "HOME" -> homeFolder.toString)

  private def section: Vector[String] =
    Files.readAllLines(Readme).asScala.toVector

  /** The words of a shell line: whitespace separates, single and double quotes group (a quote
    * inside a word joins its parts, as `--resume='{token}'` does).
    */
  private def words(line: String): Vector[String] =
    val (done, current, _, started) =
      line.foldLeft((Vector.empty[String], new StringBuilder, Option.empty[Char], false)) {
        case ((done, word, None, began), c) if c.isWhitespace =>
          if began then (done :+ word.result(), new StringBuilder, None, false)
          else (done, word, None, false)
        case ((done, word, None, _), c) if Quotes(c)     => (done, word, Some(c), true)
        case ((done, word, Some(q), began), c) if c == q => (done, word, None, began)
        case ((done, word, quote, _), c)                 => (done, word.append(c), quote, true)
      }
    if started then done :+ current.result() else done

  /** The `mwx` commands of the README: each line that starts with one, and each part of a pipeline
    * (between ` | `) that does.
    */
  private val commands: Vector[String] =
    section
      .map(_.trim)
      .flatMap(_.split(Pattern.quote(Pipe)).toVector.map(_.trim))
      .filter(
        _.startsWith(Program)
      )

  private def argsOf(command: String): Vector[String] = words(command).tail

  private def readOnly(args: Vector[String]): Boolean =
    args.headOption.contains("whoami") || args.exists(_.startsWith("--resume")) ||
      args.contains("--confirm")

  private def offline(args: Vector[String]): (ExitStatus, Vector[String], Int) =
    val io = RecordingIo()
    val backend = ScriptedBackend.sync()
    // First, since an option after a chain's --then would be a step's.
    val checked = if args.headOption.contains("examples") then args else "--check" +: args
    val status = Run.line(checked, env, io, backend, Facts.default, StopSignal())
    (status, io.outText ++ io.errText, backend.sent.size)

  "mwx's README" should "hold commands" in {
    commands.length should be >= 8
  }

  it should "have every command read by the tool's parser" in {
    commands.foreach { command =>
      withClue(s"$command: ") {
        val parsed = CommandLine.parse(argsOf(command), env, Facts.default)
        withClue(parsed.left.map(_.render).left.getOrElse(""))(parsed.isRight shouldBe true)
      }
    }
  }

  it should "run every command that can run offline, sending nothing" in {
    commands.filterNot(command => readOnly(argsOf(command))).foreach { command =>
      val (status, lines, sent) = offline(argsOf(command))
      withClue(s"$command: ${lines.mkString(" / ")}: ") {
        status shouldBe ExitStatus.Ok
        sent shouldBe 0
      }
    }
  }

  it should "install an mwx launcher of the main class before completion install" in {
    val text = section.mkString("\n")
    val launcher = "cs bootstrap ua.org.wikimedia:mediawiki4s-cli_3:{version} -M " +
      Main.getClass.getName.stripSuffix("$") + " -o ~/.local/bin/mwx"
    text should include(launcher)
    text.indexOf(launcher) should be < text.indexOf("mwx completion install")
  }
