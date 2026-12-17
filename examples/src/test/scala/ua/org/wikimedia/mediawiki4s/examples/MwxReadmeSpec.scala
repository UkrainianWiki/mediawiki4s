package ua.org.wikimedia.mediawiki4s.examples

import java.nio.file.Files
import java.nio.file.Paths

import scala.jdk.CollectionConverters.*

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.cli.mwx.CommandLine
import ua.org.wikimedia.mediawiki4s.cli.mwx.Facts

/** Every command of the README's `mwx` section, written as a shell would pass it, is read by the
  * tool's own parser without an error.
  */
class MwxReadmeSpec extends AnyFlatSpec with Matchers with EitherValues:

  private val Heading = "## mwx, the command line"
  private val Program = "mwx "
  private val Quotes = Set('\'', '"')

  private val env = Map("MWX_WIKI" -> "example.org")

  private def section: Vector[String] =
    val all = Files.readAllLines(Paths.get("README.md")).asScala.toVector
    all.dropWhile(_.trim != Heading).drop(1).takeWhile(!_.startsWith("## "))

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

  private val commands: Vector[String] = section.map(_.trim).filter(_.startsWith(Program))

  "the README's mwx section" should "hold commands" in {
    commands.length should be >= 8
  }

  it should "have every command read by the tool's parser" in {
    commands.foreach { command =>
      withClue(s"$command: ") {
        CommandLine.parse(words(command).tail, env, Facts.default).isRight shouldBe true
      }
    }
  }
