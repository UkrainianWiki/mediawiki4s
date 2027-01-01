package ua.org.wikimedia.mediawiki4s.examples

import java.nio.file.{Files, Path, Paths}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.annotation.tailrec
import scala.jdk.CollectionConverters.*
import scala.util.matching.Regex

/** Every block of Scala, Java and Kotlin in the root's README, in the modules' and in the migration
  * guide is compiled example code: its lines, trailing spaces removed and common indentation
  * dropped, occur as consecutive lines in one file of its [[Language]]. Reads files only; nothing
  * here touches a wiki.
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

  /** A language of the blocks, by the word after their fence, and the folder of its compiled code:
    * that of Kotlin is compiled by Gradle, in CI's `smoke` job.
    */
  private enum Language(val fence: String, val sources: String, val extension: String):
    case Scala extends Language("```scala", "examples/src/main/scala", ".scala")
    case Java extends Language("```java", "examples/src/main/java", ".java")
    case Kotlin extends Language("```kotlin", "smoke/java/src/main/kotlin", ".kt")

    /** The lines of each file of its code. */
    lazy val files: Vector[Vector[String]] =
      Files
        .walk(Paths.get(sources))
        .iterator()
        .asScala
        .filter(p => p.toString.endsWith(extension))
        .map(p => lines(p).map(_.replaceAll("\\s+$", "")).toVector)
        .toVector

  private def lines(path: Path): Vector[String] = Files.readAllLines(path).asScala.toVector

  private def normalised(block: Seq[String]): Vector[String] =
    val trimmed = block.map(_.replaceAll("\\s+$", "")).toVector
    val indent = trimmed.filter(_.nonEmpty).map(_.takeWhile(_ == ' ').length).minOption.getOrElse(0)
    trimmed.map(_.drop(indent))

  /** The text between the line that begins a block of `language` and the next "```", for each. */
  private def blocks(path: Path, language: Language = Language.Scala): Vector[Vector[String]] =
    val all = lines(path)
    @tailrec def from(i: Int, found: Vector[Vector[String]]): Vector[Vector[String]] =
      if i >= all.length then found
      else if all(i).trim != language.fence then from(i + 1, found)
      else
        val body = all.drop(i + 1).takeWhile(_.trim != "```")
        if i + 1 + body.length >= all.length then
          fail(s"$path: unclosed fence at line ${i + 1}: ${all(i + 1 min (all.length - 1))}")
        // On past the closing fence.
        from(i + body.length + 2, found :+ normalised(body))
    from(0, Vector.empty)

  private def covered(block: Vector[String], language: Language): Boolean =
    block.exists(_.nonEmpty) && occurs(block, language)

  private def occurs(block: Vector[String], language: Language): Boolean =
    // a block is compared as it is; the file's lines are compared with their own indentation dropped
    // by the block's indentation, so the file's lines are matched by their stripped form
    val wanted = block.map(_.trim)
    language.files.exists { file =>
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
    Language.values.toVector
      .flatMap(language => blocks(path, language).filterNot(covered(_, language)))
      .headOption
      .map(_.headOption.getOrElse("(empty block)"))

  "README.md" should "have its sections in order" in {
    val headings = lines(Readme).filter(_.startsWith("## ")).map(_.drop(3).trim)
    headings shouldBe Vector(
      "Install",
      "Quick start",
      "Bots and apps",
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
      "twenty-nine",
      "thirty",
      "thirty-one",
      "thirty-two"
    )
    val rows = all.count(_.matches("""^\| \[`mediawiki4s-[a-z-]+`\]\([a-z0-9/-]+\) \|.*"""))
    stated.map(word => Words.indexOf(word) + 1) shouldBe Some(rows)
  }

  "every block of README.md" should "be compiled example code" in {
    blocks(Readme) should not be empty
    withClue("first uncovered block starts with: ") {
      firstUncovered(Readme) shouldBe None
    }
  }

  "every block of a module's README.md" should "be compiled example code" in {
    moduleReadmes should not be empty
    val inJava = moduleReadmes.flatMap(blocks(_, Language.Java))
    inJava.size should be >= 3
    moduleReadmes.flatMap(blocks(_, Language.Kotlin)) should not be empty
    moduleReadmes.foreach { path =>
      withClue(s"$path, first uncovered block starts with: ") {
        firstUncovered(path) shouldBe None
      }
    }
  }

  "every block of the migration guide" should "be compiled example code" in {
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
