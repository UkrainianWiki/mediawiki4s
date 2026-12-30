package ua.org.wikimedia.mediawiki4s.wikitext.lua

import java.nio.charset.StandardCharsets.UTF_8

import scala.collection.immutable.VectorMap
import scala.io.Source
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.languagenames.AllLanguageNames
import ua.org.wikimedia.mediawiki4s.wikitext.suites.SuiteFiles

/** Runs Scribunto's own tests of its libraries, each on a page of its own. Those that do not pass
  * are in `suites/scribunto.tsv` with the reason.
  */
class ScribuntoSuiteSpec extends AnyFlatSpec with Matchers:
  import ScribuntoSuiteSpec.*

  Suites.foreach: suite =>
    s"Scribunto's own ${suite}Tests" should "pass" in {
      val failed = failures(suite)
      val known = Known.filter(_.suite == suite).map(_.test)
      withClue(failed.map((test, told) => s"$test\t$told").take(40).mkString("\n", "\n", "\n")):
        failed.map((test, _) => test).filterNot(known.contains) shouldBe empty
      withClue("no longer needed: "):
        known.filterNot(test => failed.exists((name, _) => name == test)) shouldBe empty
    }

  "The table" should "be about the suites that run" in {
    Known.map(_.suite).toSet.diff(Suites.toSet) shouldBe empty
  }

object ScribuntoSuiteSpec:

  private val Suites = Vector(
    "Common",
    "HashLibrary",
    "HtmlLibrary",
    "LanguageLibrary",
    "LibraryUtil",
    "MessageLibrary",
    "SiteLibrary",
    "SvgLibrary",
    "TextLibrary",
    "TitleLibrary",
    "UriLibrary",
    "UstringLibrary"
  )

  /** A test that does not pass. */
  private final case class KnownTest(suite: String, test: String, reason: String)

  private val Known: Vector[KnownTest] =
    Using.resource(getClass.getResourceAsStream("/suites/scribunto.tsv")): in =>
      String(in.readAllBytes, UTF_8).linesIterator
        .drop(1)
        .map: line =>
          line.split("\t") match
            case Array(suite, test, reason) => KnownTest(suite, test, reason)
            case _                          => sys.error(line)
        .toVector

  private lazy val files = SuiteFiles.load(SuiteFiles.Scribunto)

  /** Tells how many tests there are, and of one its name and, when it fails, what it gave. */
  private val Driver = """
    mw.makeProtectedEnvFuncsForTest = mw.makeProtectedEnvFuncs
    mw.title.testPageId = 1
    -- What only a wiki can tell: the tests of the rest of mw.site ask for it as they are read
    local function count() return 0 end
    mw.site.stats = { pages = 0, pagesInCategory = count, pagesInNamespace = count, usersInGroup = count }
    mw.site.interwikiMap = function() return {} end
    local p = {}
    function p.name(frame)
      local _, name = require('Module:' .. frame.args[1]).provide(tonumber(frame.args[2]))
      return name
    end
    function p.count(frame) return require('Module:' .. frame.args[1]).count end
    function p.run(frame)
      mw.text.stripTest = { nowiki = frame.args[3], general = frame.args[4], ppnowiki = frame.args[5] }
      if mw.html then mw.html.stripMarkers = { nowiki = frame.args[3] } end
      local tests, n = require('Module:' .. frame.args[1]), tonumber(frame.args[2])
      local _, name, expected = tests.provide(n)
      local got = tests.run(n)
      if got == expected then return name end
      return name .. '\t' .. expected .. '\t' .. got
    end
    return p"""

  /** What the tests of `mw.text` take out of a text. */
  private val Tags =
    "<nowiki>NoWiki</nowiki>|<ref>General</ref>|<nowiki>PP-NoWiki</nowiki>"

  /** The English wiki with a prefix and two namespaces that the tests of `mw.title` need. */
  private val saved =
    val line = Using.resource(getClass.getResourceAsStream("/expansions/mediawiki-1.47-en.jsonl")):
      in => Source.fromInputStream(in, UTF_8.name).getLines().next()
    val wiki = ujson.read(line)
    val query = wiki("query")
    query("interwikimap").arr +=
      ujson.Obj("prefix" -> "interwikiprefix", "url" -> "//test.wikipedia.org/wiki/$1")
    query("namespaces")("0")("subpages") = false
    for (id, name) <- Vector("100" -> "Test", "101" -> "Test talk") do
      val space = ujson.copy(query("namespaces")("10"))
      space("id") = id.toInt
      space("name") = name
      space("canonical") = name
      space("nonincludable") = true
      query("namespaces")(id) = space
    Answers.read(Iterator(wiki.render()))

  /** The addresses of the wiki that the tests are about. */
  private val site =
    val general = saved.site.general.copy(
      server = "//wiki.local",
      base = "http://wiki.local/wiki/Main_Page",
      scriptpath = "/w",
      articlepath = "/wiki/$1"
    )
    val messages = saved.site.messages + ("mainpage" -> "Main Page")
    saved.site.copy(general = general, messages = messages)

  private val Page = PageTitle("Main Page")

  private lazy val pages: PageSource =
    val modules = files
      .collect { case (Module(name), bytes) => s"Module:$name" -> String(bytes, UTF_8) }
    PageCase("", Page.value, "", Written ++ modules).source

  /** The first is the page number 1. */
  private val Written = VectorMap(
    "ScribuntoTestPage" ->
      "{{int:mainpage}}<includeonly>...</includeonly><noinclude>...</noinclude>",
    "Test:Restricted" -> "Some secret.",
    "ScribuntoTestRedirect" -> "#REDIRECT [[ScribuntoTestTarget]]",
    "ScribuntoTestNonRedirect" -> "Not a redirect.",
    "Category:ScribuntoTest HiddenCat" -> "Hidden Category. __HIDDENCAT__",
    "ScribuntoTestCat" ->
      "[[Category:ScribuntoTest_HiddenCat]] [[Category:ScribuntoTest NonExistCat]]",
    "Module:Driver" -> Driver,
    "Help:Foo" -> "help"
  )

  /** A `.json` file keeps its ending as a page's name. */
  private object Module:
    def unapply(file: String): Option[String] =
      Option
        .when(file.endsWith(".lua"))(file.stripSuffix(".lua"))
        .orElse(Option.when(file.endsWith(".json"))(file))

  private val MostExpensive = 10

  private def expanded(text: String): String =
    val limits = Limits.Default.copy(expensive = MostExpensive)
    val done =
      Expander(site, pages, limits, LuaModules().naming(AllLanguageNames))
        .expand(Page, text, saved.at)
    done.problems.headOption.fold(done.text)(problem => s"${problem.kind}: ${done.text}")

  /** The names of the tests of `suite` that fail, each with what it gave. */
  private def failures(suite: String): Vector[(String, String)] =
    val count = expanded(s"{{#invoke:Driver|count|${suite}Tests}}").toInt
    Vector
      .range(1, count + 1)
      .flatMap: number =>
        val told = expanded(s"{{#invoke:Driver|run|${suite}Tests|$number|$Tags}}")
        val name = expanded(s"{{#invoke:Driver|name|${suite}Tests|$number}}")
        Option.when(
          told.contains('\t') || told.contains("class=\"error\"") || told
            .contains("{{#invoke:Driver")
        )(
          name -> told
        )
