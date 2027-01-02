package ua.org.wikimedia.mediawiki4s.wikitext.lua

import java.util.concurrent.atomic.AtomicInteger

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.record.FileFacts
import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind

/** What modules are told of a file: `mw.title.new('File:…').file`. */
class ModuleFilesSpec extends AnyFlatSpec with Matchers:

  private lazy val saved = Answers.savedIn("/modules/files.jsonl")

  private val Example = FileName("Example.jpg")
  private val facts =
    FileFacts(Example, "local", 400, 300, "image/jpeg", 1000, 0, None, Set.empty)

  /** A wiki that tells `answer` of each file, and `exists` whether there is one. */
  private final class Files(
      body: String,
      answer: Option[FileAnswer] = None,
      exists: Option[Boolean] = None
  ) extends PageSource:
    val asked: AtomicInteger = AtomicInteger()
    val askedWhether: AtomicInteger = AtomicInteger()
    private val pages = PageSource.of(
      Map(
        PageTitle("Модуль:M") -> s"local p = {} function p.f() return tostring($body) end return p"
      )
    )
    export pages.{exist, pages}
    override def files(names: Vector[FileName]): Map[FileName, FileAnswer] =
      asked.incrementAndGet()
      answer.fold(Map.empty)(answer => names.map(_ -> answer).toMap)
    override def filesExist(names: Vector[FileName]): Map[FileName, Boolean] =
      askedWhether.incrementAndGet()
      exists.fold(Map.empty)(exists => names.map(_ -> exists).toMap)

  private def expand(source: PageSource, text: String = "{{#invoke:M|f}}"): Expansion =
    Expander(saved.site, source, Limits.Default, LuaModules())
      .expand(PageTitle("A"), text, saved.at)

  private val File = "mw.title.new('File:Example.jpg').file"
  private val Media = PageTitle("Медіа:Example.jpg")
  private val Found = Some(FileAnswer.Found(facts))

  "Modules that ask of files" should "get what MediaWiki tells them" in {
    val wrong = saved.pages.flatMap(SavedModules.difference(_, saved))
    withClue(wrong.take(5).mkString("\n", "\n", "\n"))(wrong shouldBe empty)
    saved.pages should not be empty
  }

  "A file" should "be a problem when the source does not know about it" in {
    for exists <- Vector(None, Some(true)) do
      val done = expand(Files(s"$File.width", exists = exists))
      done.text shouldBe "{{#invoke:M|f}}"
      done.problems.map(_.kind) shouldBe Vector(Kind.PageNotKnown(Media))
      done.used.notKnown shouldBe Set(Media)
  }

  it should "be missing when the source tells only that" in {
    val source = Files(s"$File.exists) .. tostring($File.width", exists = Some(false))
    expand(source).text shouldBe "falsenil"
  }

  private val book = FileAnswer.Found(facts.copy(mime = "application/pdf", pageCount = Some(3)))

  it should "have the size of its first page when it has pages" in {
    expand(Files(s"$File.width", Some(book))).text shouldBe "400"
    expand(Files(s"#$File.pages", Some(book))).text shouldBe "3"
    expand(Files(s"$File.pages[1].height", Some(book))).text shouldBe "300"
  }

  it should "stop the module that asks for the size of another page, which nobody tells" in {
    for body <- Vector(s"$File.pages[2].width", s"$File.pages[3].other") do
      val done = expand(Files(body, Some(book)))
      done.text shouldBe "{{#invoke:M|f}}"
      done.problems.map(_.kind) shouldBe Vector(Kind.NoLuaFunction("mw.title.file.pages"))
  }

  it should "stop the module that asks for its metadata or its languages" in {
    for field <- Vector("metadata", "languages") do
      expand(Files(s"$File.$field", Found)).problems.map(_.kind) shouldBe
        Vector(Kind.NoLuaFunction(s"mw.title.file.$field"))
  }

  it should "be asked for once a page, by modules and #ifexist together" in {
    val source = Files(s"$File.width", Found)
    val done = expand(
      source,
      "{{#invoke:M|f}}{{#ifexist:Media:Example.jpg|a|b}}{{#invoke:M|f}}"
    )
    done.text shouldBe "400a400"
    source.asked.get shouldBe 1
    source.askedWhether.get shouldBe 0
    done.used.askedFor shouldBe Set(Media)
  }

  it should "not be asked for when #ifexist found it missing" in {
    val source = Files(s"$File.exists", exists = Some(false))
    expand(source, "{{#ifexist:Media:Example.jpg|a|b}}{{#invoke:M|f}}").text shouldBe "bfalse"
    source.asked.get shouldBe 0
    source.askedWhether.get shouldBe 1
  }
