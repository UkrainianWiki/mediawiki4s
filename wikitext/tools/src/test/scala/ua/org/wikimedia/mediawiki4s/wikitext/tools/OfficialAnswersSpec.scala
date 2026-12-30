package ua.org.wikimedia.mediawiki4s.wikitext.tools

import java.nio.file.{Files, Path}

import scala.concurrent.duration.*
import scala.io.Source
import scala.jdk.CollectionConverters.*
import scala.sys.process.*
import scala.util.{Try, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class OfficialAnswersSpec extends AnyFlatSpec with Matchers:

  private val folder = Path.of("parser-features")

  private lazy val siteLine: ujson.Value =
    val file = folder.resolve("official/siteinfo.jsonl").toFile
    val site = ujson.read(Using.resource(Source.fromFile(file, "UTF-8"))(_.getLines().next()))
    site("limits") = ujson.Obj("expensive" -> 10)
    ujson.Obj("wiki" -> "a", "site" -> site, "entities" -> ujson.Arr())

  /** Lua has as long as a case: which limit ends a loop first goes by the computer. */
  private def lines(states: Path): Vector[String] =
    Files.readAllLines(states).asScala.toVector.map(_.replace("\tslow\t", "\tfailed\t"))

  private def line(id: String, text: String, module: String = ""): ujson.Value = ujson.Obj(
    "id" -> id,
    "site" -> "a",
    "title" -> "Zz",
    "text" -> text,
    "pages" -> ujson.Obj("Module:A" -> module)
  )

  private val Endless = "return { b = function() while true do end end }"

  "The answers to the official tests" should "be the expanded texts" in {
    OfficialAnswers.to(Vector(siteLine, line("a-1", "{{uc:b}}"))) shouldBe
      Vector(ujson.Obj("id" -> "a-1", "text" -> "B"))
  }

  it should "tell a case that takes too long, and go on" in {
    val answers = OfficialAnswers.to(
      Vector(siteLine, line("a-1", "{{#invoke:A|b}}", Endless), line("a-2", "b")),
      300.millis
    )
    answers.head("slow") shouldBe ujson.True
    answers.last("text") shouldBe ujson.Str("b")
  }

  // The suites are not in the repository: official.py makes the cases of them.
  it should "pass the tests that the table says" in {
    val made = Files.createTempDirectory("official")
    val (asked, answers) = (made.resolve("asked.jsonl"), made.resolve("answers.jsonl"))
    def python(arguments: String*): Int =
      (Vector("python3", "-I", folder.resolve("official.py").toString) ++ arguments).!
    try
      assume(Try(Vector("python3", "--version").!!).isSuccess, "there is no python3")
      python("asked", asked.toString) shouldBe 0
      Files.write(answers, Main.official(asked).asJava)
      val states = made.resolve("states.tsv")
      python("ours", answers.toString, states.toString) shouldBe 0
      withClue("write them again: parser-features/README.md\n"):
        val kept = lines(folder.resolve("results/official-mediawiki4s.tsv"))
        lines(states).diff(kept) shouldBe empty
        kept.size shouldBe lines(states).size
    finally
      Using.resource(Files.list(made))(_.iterator.asScala.foreach(Files.delete))
      Files.delete(made)
  }
