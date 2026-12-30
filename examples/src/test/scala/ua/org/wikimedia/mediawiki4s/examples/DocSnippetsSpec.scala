package ua.org.wikimedia.mediawiki4s.examples

import java.nio.file.{Files, Path, Paths}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.annotation.tailrec
import scala.jdk.CollectionConverters.*
import scala.util.matching.Regex

/** Every Scala block of the root's README, of the modules' and of the migration guide is compiled
  * example code: its lines, trailing spaces removed and common indentation dropped, occur as
  * consecutive lines in one file under `examples/src/main/scala`. Reads files only; nothing here
  * touches a wiki.
  */
class DocSnippetsSpec extends AnyFlatSpec with Matchers:

  private val Readme = Paths.get("README.md")

  /** The folders of the published modules. */
  private val Published = Vector("api", "database", "dumps", "model", "tables", "wikitext")
  private lazy val moduleReadmes: Vector[Path] =
    Documents.markdown.filter(p =>
      p.getFileName == Readme && Published.exists(folder => p.startsWith(folder))
    )
  private val Guide = Paths.get("docs/migration-from-legacy.md")
  private val Sources = Paths.get("examples/src/main/scala")

  private def lines(path: Path): Vector[String] = Files.readAllLines(path).asScala.toVector

  private def normalised(block: Seq[String]): Vector[String] =
    val trimmed = block.map(_.replaceAll("\\s+$", "")).toVector
    val indent = trimmed.filter(_.nonEmpty).map(_.takeWhile(_ == ' ').length).minOption.getOrElse(0)
    trimmed.map(_.drop(indent))

  /** The text between a line "```scala" and the next "```", for each block. */
  private def blocks(path: Path): Vector[Vector[String]] =
    val all = lines(path)
    @tailrec def from(i: Int, found: Vector[Vector[String]]): Vector[Vector[String]] =
      if i >= all.length then found
      else if all(i).trim != "```scala" then from(i + 1, found)
      else
        val body = all.drop(i + 1).takeWhile(_.trim != "```")
        if i + 1 + body.length >= all.length then
          fail(s"$path: unclosed fence at line ${i + 1}: ${all(i + 1 min (all.length - 1))}")
        // On past the closing fence.
        from(i + body.length + 2, found :+ normalised(body))
    from(0, Vector.empty)

  private lazy val sources: Vector[Vector[String]] =
    Files
      .walk(Sources)
      .iterator()
      .asScala
      .filter(p => p.toString.endsWith(".scala"))
      .map(p => lines(p).map(_.replaceAll("\\s+$", "")).toVector)
      .toVector

  private def covered(block: Vector[String]): Boolean =
    block.exists(_.nonEmpty) && occurs(block)

  private def occurs(block: Vector[String]): Boolean =
    // a block is compared as it is; the file's lines are compared with their own indentation dropped
    // by the block's indentation, so the file's lines are matched by their stripped form
    val wanted = block.map(_.trim)
    sources.exists { file =>
      val stripped = file.map(_.trim)
      stripped.indexOfSlice(wanted) >= 0 && sameIndentation(file, stripped, block)
    }

  /** The block's relative indentation equals the file's: each line's indentation differs from the
    * file line's by one constant.
    */
  private def sameIndentation(
      file: Vector[String],
      stripped: Vector[String],
      block: Vector[String]
  ) =
    val wanted = block.map(_.trim)
    Iterator
      .from(0)
      .take(file.length)
      .filter(start => stripped.slice(start, start + wanted.length) == wanted)
      .exists { start =>
        val window = normalised(file.slice(start, start + wanted.length))
        window == block
      }

  private def firstUncovered(path: Path): Option[String] =
    blocks(path).find(!covered(_)).map(_.headOption.getOrElse("(empty block)"))

  "README.md" should "have its sections in order" in {
    val headings = lines(Readme).filter(_.startsWith("## ")).map(_.drop(3).trim)
    headings shouldBe Vector(
      "Install",
      "Quick start",
      "Streaming",
      "Logging in and editing",
      "Three response tiers",
      "Extension packs",
      "Keeping answers",
      "Reading wikitext",
      "Expanding templates",
      "Rendering pages",
      "Answering as the API",
      "Page views",
      "Database dumps",
      "The wiki replicas",
      "API help and request checks",
      "mwx, the command line",
      "Etiquette defaults",
      "Compatibility",
      "Not in scope",
      "Licence"
    )
  }

  it should "have a quick start of at most 20 lines" in {
    val all = lines(Readme)
    val start = all.indexWhere(_.trim == "## Quick start")
    val block =
      all.drop(start + 1).dropWhile(_.trim != "```scala").drop(1).takeWhile(_.trim != "```")
    block should not be empty
    block.length should be <= 20
  }

  it should "state as many artifacts as its install table lists" in {
    val all = lines(Readme)
    val Count = """^([\w-]+) artifacts, .*""".r
    val stated = all.collectFirst { case Count(word) => word.toLowerCase }
    val Words = Vector(
      "one",
      "two",
      "three",
      "four",
      "five",
      "six",
      "seven",
      "eight",
      "nine",
      "ten",
      "eleven",
      "twelve",
      "thirteen",
      "fourteen",
      "fifteen",
      "sixteen",
      "seventeen",
      "eighteen",
      "nineteen",
      "twenty",
      "twenty-one",
      "twenty-two",
      "twenty-three",
      "twenty-four",
      "twenty-five",
      "twenty-six",
      "twenty-seven",
      "twenty-eight",
      "twenty-nine"
    )
    val rows = all.count(_.matches("""^\| `mediawiki4s-[a-z-]+` \|.*"""))
    stated.map(word => Words.indexOf(word) + 1) shouldBe Some(rows)
  }

  "every Scala block of README.md" should "be compiled example code" in {
    blocks(Readme) should not be empty
    withClue("first uncovered block starts with: ") {
      firstUncovered(Readme) shouldBe None
    }
  }

  "every Scala block of a module's README.md" should "be compiled example code" in {
    moduleReadmes should not be empty
    moduleReadmes.foreach { path =>
      withClue(s"$path, first uncovered block starts with: ") {
        firstUncovered(path) shouldBe None
      }
    }
  }

  "every Scala block of the migration guide" should "be compiled example code" in {
    blocks(Guide).length should be >= 17
    withClue("first uncovered block starts with: ") {
      firstUncovered(Guide) shouldBe None
    }
  }

  "the documents" should "name no secret and no real contact" in {
    val secret = """(?i)password\s*=\s*"[^"]""".r
    val address: Regex = """[\w.+-]+@[\w-]+\.[\w.]+""".r
    val others = Seq(Readme, Guide, Paths.get("docs/mediawiki-client-code-entry.md"))
    (others ++ moduleReadmes).foreach { path =>
      val text = lines(path).mkString("\n")
      withClue(s"$path: ") {
        secret.findFirstIn(text) shouldBe None
        address.findAllIn(text).filterNot(_.endsWith("@example.org")).toList shouldBe Nil
      }
    }
  }
