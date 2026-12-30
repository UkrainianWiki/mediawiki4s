package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.collection.immutable.VectorMap
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules
import ua.org.wikimedia.mediawiki4s.wikitext.suites.SuiteFiles

/** Runs Wikibase's own tests of its Lua files, each on a page of its own. Those that do not pass
  * are in `suites/wikibase.tsv` with the reason.
  */
class WikibaseSuiteSpec extends AnyFlatSpec with Matchers:
  import WikibaseSuiteSpec.*

  Suites.foreach: suite =>
    s"Wikibase's own ${suite.name}Tests" should "pass" in {
      val failed = failures(suite)
      val known = Known.filter(_.suite == suite.name).map(_.test)
      withClue(failed.map((test, told) => s"$test\t$told").mkString("\n", "\n", "\n")):
        failed.map((test, _) => test).filterNot(known.contains) shouldBe empty
      withClue("no longer needed: "):
        known.filterNot(test => failed.exists((name, _) => name == test)) shouldBe empty
    }

  "The table" should "be about the suites that run" in {
    Known.map(_.suite).toSet.diff(Suites.map(_.name).toSet) shouldBe empty
  }

object WikibaseSuiteSpec:

  /** The tests of a file, run on `page` where so many entities may be read. */
  private final case class SuiteOf(name: String, entities: Int, page: PageTitle)

  private val Linked = PageTitle("WikibaseClientDataAccessTest")

  /** Not those of a wiki whose modules may read the item of their page alone, nor of the counting
    * of calls, which are not here.
    */
  private val Suites = Vector(
    SuiteOf("WikibaseLibrary", 2, Linked),
    SuiteOf("WikibaseEntityLibrary", Int.MaxValue, Linked),
    SuiteOf("WikibaseLibraryNoLinkedEntity", Int.MaxValue, PageTitle("Not linked")),
    SuiteOf("WikibaseLibraryInProcessEntityCache", 20, Linked)
  )

  /** A test that does not pass. */
  private final case class KnownTest(suite: String, test: String, reason: String)

  private val Known: Vector[KnownTest] =
    Using.resource(getClass.getResourceAsStream("/suites/wikibase.tsv")): in =>
      String(in.readAllBytes, UTF_8).linesIterator
        .drop(1)
        .map: line =>
          line.split("\t") match
            case Array(suite, test, reason) => KnownTest(suite, test, reason)
            case _                          => sys.error(line)
        .toVector

  private val Driver = """
    local p = {}
    function p.count(frame) return require('Module:' .. frame.args[1]).count end
    function p.name(frame)
      local _, name = require('Module:' .. frame.args[1]).provide(tonumber(frame.args[2]))
      return name
    end
    function p.run(frame)
      local tests, n = require('Module:' .. frame.args[1]), tonumber(frame.args[2])
      local _, _, expected = tests.provide(n)
      local got = tests.run(n)
      if got == expected then return 'passed' end
      return 'expected ' .. expected .. ', got ' .. got
    end
    return p"""

  private val Site = "dewiki"

  /** The items of WikibaseDataAccessTestItemSetUpHelper.php, which every parser of
    * `parser-features/` gets.
    */
  private val source =
    val items =
      ujson.read(Files.readString(Path.of("parser-features/official/wikibase-items.json")))
    EntityTexts.of(items("entities").arr.map(ujson.write(_)).toVector, Site)

  private val site =
    val saved = SavedWikidata.answers.site
    val words = saved.syntax.words
    val withMaps = words.copy(extensionTags = words.extensionTags + "maplink")
    saved.copy(
      general = saved.general.copy(lang = "de"),
      syntax = WikiSyntax.of(saved.syntax.titles, withMaps)
    )

  private lazy val pages: PageSource =
    val modules = (SuiteFiles.load(SuiteFiles.Wikibase) ++ SuiteFiles.load(SuiteFiles.Scribunto))
      .collect:
        case (file, bytes) if file.endsWith(".lua") =>
          s"Модуль:${file.stripSuffix(".lua")}" -> String(bytes, UTF_8)
    val own = VectorMap(
      "Модуль:Driver" -> Driver,
      "MediaWiki:Wikibase-SortedProperties" -> "* P1\n* P22\n* P11"
    )
    PageCase("", Linked.value, "", own ++ modules).source

  private def expanded(suite: SuiteOf, call: String): String =
    val settings =
      WikidataSettings(Site, suite.entities, "https://wiki.example.org", "Example", hasMaps = true)
    val lua = LuaModules().having(Wikidata(source, settings))
    val done = Expander(site, pages, Limits.Default, lua)
      .expand(suite.page, s"{{#invoke:Driver|$call}}", SavedWikidata.answers.at)
    done.problems.headOption.fold(done.text)(problem => s"${problem.kind}: ${done.text}")

  /** The names of the tests that fail, each with what it gave. */
  private def failures(suite: SuiteOf): Vector[(String, String)] =
    val module = s"${suite.name}Tests"
    val count = expanded(suite, s"count|$module").toInt
    Vector
      .range(1, count + 1)
      .map: number =>
        expanded(suite, s"name|$module|$number") -> expanded(suite, s"run|$module|$number")
      .filter((_, told) => told != "passed")
