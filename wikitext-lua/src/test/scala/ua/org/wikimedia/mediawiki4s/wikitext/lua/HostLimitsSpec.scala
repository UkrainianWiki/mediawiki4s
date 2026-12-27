package ua.org.wikimedia.mediawiki4s.wikitext.lua

import java.time.Duration

import scala.util.Try

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.RunLua

/** What modules ask of the host counts as their own work and memory. */
class HostLimitsSpec extends AnyFlatSpec with Matchers:

  private val saved = SavedModules.answers

  private def problems(body: String, limits: LuaLimits): Vector[Kind] =
    val module = s"""local p = {}
                    |function p.f(frame)
                    |  local s, u, t, n = ('ab cd ї '):rep(2e5), ('ї bc,\\n'):rep(2e5), {}, 0
                    |  for i = 1, 20000 do t['k' .. i] = i end
                    |  local marks = frame:preprocess('<nowiki>a<b</nowiki>'):rep(20000)
                    |  $body
                    |end
                    |return p""".stripMargin
    val pages = PageSource.of(Map(PageTitle("Модуль:M") -> module, PageTitle("Шаблон:A") -> "a"))
    Expander(saved.site, pages, Limits.Default, LuaModules(limits))
      .expand(Expanding.Page, "{{#invoke:M|f}}", saved.at)
      .problems
      .map(_.kind)

  /** Far more than any needs, and far less than one that is not stopped. */
  private val Most = Duration.ofSeconds(15)

  private val few = LuaLimits.Default.copy(work = LuaLimits.Default.work / 50)

  /** What an error alone gives is no problem, once it has come. */
  private def isStopped(body: String): Boolean =
    val ended = Try(RunLua.onDeepStack(Most)(problems(body, few)))
    ended.isSuccess && (!body.startsWith("while") || ended.toOption.exists(_.nonEmpty))

  "A module that has the host work without end" should "be stopped" in {
    HostileModules.Endless.filterNot(isStopped) shouldBe Vector.empty
  }

  "A module that fills the memory of the host" should "be stopped" in {
    val told = Set[Kind](Kind.OverLimit("luaMemory"), Kind.OverLimit("luaDepth"))
    HostileModules.Large
      .filterNot: body =>
        Try(problems(body, LuaLimits.Default)).toOption.exists(_.exists(told))
      .shouldBe(Vector.empty)
  }

  private val less = LuaLimits.Default.copy(bytes = LuaLimits.Default.bytes / 2)

  "What the host keeps for later calls" should "count" in {
    val searches = "for i = 1, 100 do mw.ustring.find('a', ('x'):rep(9900) .. i) end "
    val more = "for i = 1, 40 do local x = ('y'):rep(1e6) .. i end"
    problems(more, less) shouldBe Vector.empty
    problems(searches + more, less) shouldBe Vector(Kind.OverLimit("luaMemory"))
  }

  "A copy of tables that is not whole yet" should "count" in {
    val tables = "local all = {} for i = 1, 400000 do all[i] = {} end "
    problems(tables, LuaLimits.Default) shouldBe Vector.empty
    problems(tables + "mw.clone(all)", LuaLimits.Default) shouldBe
      Vector(Kind.OverLimit("luaMemory"))
  }

  /** Runs `body` where there is a long page of data and a long module. */
  private def withLongPages(body: String): Vector[Kind] =
    val pages = Map(
      "Модуль:M" -> s"local p = {} function p.f(frame) $body end return p",
      "Модуль:D.json" -> (" " * 2_000_000 + "{}"),
      "Модуль:Long" -> s"--${"x" * 2_000_000}\nreturn {}"
    ).map((name, text) => PageTitle(name) -> text)
    Expander(saved.site, PageSource.of(pages), Limits.Default, LuaModules(few))
      .expand(Expanding.Page, "{{#invoke:M|f}}", saved.at)
      .problems
      .map(_.kind)

  "A page that the host reads" should "count by its length" in {
    withLongPages("return 1") shouldBe Vector.empty
    withLongPages("mw.loadJsonData('Модуль:D.json')") shouldBe Vector(Kind.OverLimit("luaWork"))
    withLongPages("require('Модуль:Long')") shouldBe Vector(Kind.OverLimit("luaWork"))
  }

  "Limits that not even the libraries keep to" should "be told" in {
    problems("return 1", LuaLimits.Default.copy(bytes = 1000)) shouldBe
      Vector(Kind.OverLimit("luaMemory"))
    problems("return 1", LuaLimits.Default.copy(work = 1000)) shouldBe
      Vector(Kind.OverLimit("luaWork"))
  }

  "Odd arguments" should "never end the expansion" in {
    val body = """
      local odd = {0 / 0, 1 / 0, -1 / 0, 1e300, -0.5, 0.5, 0, 3, '', '\208', '%', '[[', 'a', {}, true, print or type}
      local function try(f)
        pcall(f)
        for i = 1, #odd do
          pcall(f, odd[i])
          for j = 1, #odd do
            pcall(f, odd[i], odd[j])
            pcall(f, 'їab', odd[i], odd[j])
            pcall(f, '', odd[i], odd[j])
          end
        end
      end
      for _, name in ipairs{'ustring', 'text', 'uri', 'hash', 'svg', 'html'} do
        for _, f in pairs(mw[name]) do if type(f) == 'function' then try(f) end end
      end
      for _, name in ipairs{'preprocess', 'expandTemplate', 'callParserFunction', 'newChild', 'extensionTag'} do
        try(function(...) return frame[name](frame, ...) end)
      end
      return 1"""
    problems(body, LuaLimits.Default) shouldBe Vector.empty
  }
