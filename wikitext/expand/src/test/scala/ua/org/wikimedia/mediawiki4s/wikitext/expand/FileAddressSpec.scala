package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.record.FileFacts
import ua.org.wikimedia.mediawiki4s.title.{FileName, FileRepository, PageTitle}

import Problem.Kind

class FileAddressSpec extends AnyFlatSpec with Matchers:

  private val site = Answers.savedFileAddresses.site

  /** Has the photos `names`, and keeps the questions about files. */
  private final class Photos(names: String*) extends PageSource:
    val asked: mutable.ArrayBuffer[Vector[FileName]] = mutable.ArrayBuffer.empty
    private val pages = Expanding.templates("T" -> "{{filepath:C.jpg}}")
    export pages.{exist, pages}
    override def files(asked: Vector[FileName]): Map[FileName, FileAnswer] =
      this.asked += asked
      asked
        .map(name => name -> names.contains(name.value))
        .map:
          case (name, true) =>
            name -> FileAnswer.Found(
              FileFacts(name, "local", 400, 300, "image/jpeg", 1000, 0, None, Set.empty)
            )
          case (name, false) => name -> FileAnswer.Missing
        .toMap

  private def expand(text: String, source: PageSource, on: ExpansionSite = site): Expansion =
    Expander(on, source).expand(Expanding.Page, text, Answers.saved.at)

  "The address of a file" should "be a problem on a wiki whose places of files are not known" in {
    val done = expand("{{filepath:A.jpg}}", Photos("A.jpg"), site.copy(files = None))
    done.text shouldBe "{{filepath:A.jpg}}"
    done.problems.map(_.kind) shouldBe Vector(Kind.NoFunction("filepath"))
  }

  it should "be a problem in a size that the wiki's extensions decide" in {
    val pages = Answers.savedFileAddresses.pages.filter(_.page.id.startsWith("not-yet-"))
    pages should not be empty
    for answer <- pages do
      val done = Compared.of(answer, Answers.savedFileAddresses).ours
      done.text shouldBe answer.page.text
      done.problems.map(_.kind) should matchPattern { case Vector(Kind.NoFile(_)) => }
  }

  it should "be a problem for a file that the source does not know about" in {
    val done = expand("{{filepath:A.jpg}}", Expanding.templates())
    done.text shouldBe "{{filepath:A.jpg}}"
    done.problems.map(_.kind) shouldBe Vector(Kind.PageNotKnown(PageTitle("Медіа:A.jpg")))
  }

  it should "be asked for together with the others that the page names" in {
    val source = Photos("A.jpg", "C.jpg")
    val done = expand(
      "{{filepath:A.jpg}}{{filepath:b.jpg|50}}{{#if:|{{filepath:D.jpg}}}}{{T}}{{filepath:A.jpg}}",
      source
    )
    done.problems shouldBe empty
    source.asked.map(_.map(_.value)) shouldBe
      Vector(Vector("A.jpg", "B.jpg", "D.jpg"), Vector("C.jpg"))
    done.used.askedFor shouldBe Set("A.jpg", "B.jpg", "C.jpg").map(name =>
      PageTitle(s"Медіа:$name")
    )
  }

  it should "ask nothing for a page that never needs it" in {
    val source = Photos("A.jpg")
    expand("{{#if:|{{filepath:A.jpg}}}}", source).text shouldBe ""
    source.asked shouldBe empty
  }

  it should "name the server of a wiki that has its files there" in {
    val rules = Answers.Files.copy(repositories = Map("local" -> FileRepository("/w/i", "/w/i/t")))
    val here = site.copy(files = Some(rules))
    expand("{{filepath:A.jpg}}", Photos("A.jpg"), here).text shouldBe
      "https://wiki.example.org/w/i/6/67/A.jpg"
    val relative =
      rules.copy(repositories = Map("local" -> FileRepository("//a.org/i", "//a.org/t")))
    expand(
      "{{filepath:A.jpg|50}}",
      Photos("A.jpg"),
      site.copy(files = Some(relative))
    ).text shouldBe
      "//a.org/t/6/67/A.jpg/50px-A.jpg"
  }

  it should "be read in no time from a size of a million characters" in {
    for size <- Vector("0" * 1_000_000 + "9x", "9" * 1_000_000, "9" + " " * 1_000_000 + "x") do
      expand(s"{{filepath:A.jpg|$size}}", Photos("A.jpg")).problems shouldBe empty
  }
