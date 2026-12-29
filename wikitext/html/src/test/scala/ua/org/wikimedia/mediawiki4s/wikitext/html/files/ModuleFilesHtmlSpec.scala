package ua.org.wikimedia.mediawiki4s.wikitext.html.files

import java.util.concurrent.atomic.AtomicReference

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.record.FileFacts
import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

/** The files of a page whose modules ask about files too. */
class ModuleFilesHtmlSpec extends AnyFlatSpec with Matchers:

  private val wiki = HtmlCases.saved.wiki

  private val Module = """local p = {}
function p.f(frame)
  local width = mw.title.new('File:' .. frame.args[1]).file.width
  return frame.args[2] and '[[File:' .. frame.args[1] .. '|' .. width / 2 .. 'px]]' or width
end
return p"""

  /** Knows every file but `Missing.jpg`, and one more than that nobody knows. */
  private final class Files extends PageSource:
    val asked: AtomicReference[Vector[FileName]] = AtomicReference(Vector.empty)
    private val pages = PageSource.of(Map(PageTitle("Модуль:M") -> Module))
    export pages.{exist, pages}
    override def files(names: Vector[FileName]): Map[FileName, FileAnswer] =
      asked.updateAndGet(_ ++ names): Unit
      names
        .filterNot(_.value == "Unknown.jpg")
        .map: name =>
          name -> (if name.value == "Missing.jpg" then FileAnswer.Missing
                   else
                     FileAnswer.Found(
                       FileFacts(name, "local", 400, 300, "image/jpeg", 1000, 0, None, Set.empty)
                     ))
        .toMap

  private def render(source: PageSource, text: String): Rendered =
    HtmlRenderer(
      wiki.site,
      PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
      source,
      Limits.Default,
      LuaModules()
    ).render(PageTitle("Приклад"), text, wiki.at)

  "A file" should "be asked for once by the modules and the pictures of a page" in {
    val source = Files()
    val page = render(source, "{{#invoke:M|f|A.jpg|x}} [[Файл:A.jpg|міні]] [[Файл:B.jpg]]")
    source.asked.get.map(_.value) shouldBe Vector("A.jpg", "B.jpg")
    page.html should include("width=\"200\"")
    page.files.map(_.value) shouldBe Vector("A.jpg", "B.jpg")
    page.used.askedFor.map(_.value) shouldBe Set("Медіа:A.jpg", "Медіа:B.jpg")
  }

  it should "be the page's when only a module asked for it and it is there" in {
    val page = render(Files(), "{{#invoke:M|f|A.jpg}} {{#invoke:M|f|Missing.jpg}} [[Файл:B.jpg]]")
    page.files.map(_.value) shouldBe Vector("A.jpg", "B.jpg")
    page.used.askedFor.map(_.value) should contain("Медіа:Missing.jpg")
  }

  it should "stand as it is written where a module asked for what nobody knows" in {
    val page = render(Files(), "{{#invoke:M|f|Unknown.jpg|x}}")
    page.html should include("mw4s-unsupported")
    page.problems.map(_.kind) shouldBe
      Vector(Problem.Kind.PageNotKnown(PageTitle("Медіа:Unknown.jpg")))
    page.files shouldBe empty
  }
