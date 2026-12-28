package ua.org.wikimedia.mediawiki4s.wikitext.lua

import java.nio.charset.StandardCharsets.UTF_8

import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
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
      withClue(failed.map((_, told) => told).take(40).mkString("\n", "\n", "\n")):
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
    "LibraryUtil",
    "SvgLibrary",
    "TextLibrary",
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
    local p = {}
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

  private val saved = Answers.savedInEnglish

  /** The addresses of the wiki that the tests are about. */
  private val site =
    val general = saved.site.general.copy(
      server = "//wiki.local",
      base = "http://wiki.local/wiki/Main_Page",
      scriptpath = "/w",
      articlepath = "/wiki/$1"
    )
    saved.site.copy(general = general)

  private lazy val pages: PageSource = PageSource.of(
    files
      .collect { case (Module(name), bytes) => PageTitle(s"Module:$name") -> bytes }
      .map((title, bytes) => title -> String(bytes, UTF_8)) ++
      Map(PageTitle("Module:Driver") -> Driver, PageTitle("Help:Foo") -> "help")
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
      Expander(site, pages, limits, LuaModules()).expand(Expanding.Page, text, saved.at)
    done.problems.headOption.fold(done.text)(problem => s"${problem.kind}: ${done.text}")

  /** The names of the tests of `suite` that fail, each with what it gave. */
  private def failures(suite: String): Vector[(String, String)] =
    val count = expanded(s"{{#invoke:Driver|count|${suite}Tests}}").toInt
    Vector
      .range(1, count + 1)
      .flatMap: number =>
        val told = expanded(s"{{#invoke:Driver|run|${suite}Tests|$number|$Tags}}")
        val name = told.takeWhile(_ != '\t')
        Option.when(told.contains('\t') || told.contains("class=\"error\"") || told.contains("{{"))(
          name -> told
        )
