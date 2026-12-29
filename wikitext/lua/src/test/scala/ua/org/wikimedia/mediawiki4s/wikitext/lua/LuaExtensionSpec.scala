package ua.org.wikimedia.mediawiki4s.wikitext.lua

import java.util.concurrent.atomic.AtomicLong

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaExtension.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.Php
import ua.org.wikimedia.mediawiki4s.wikitext.lua.value.LuaString
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.Chunk

class LuaExtensionSpec extends AnyFlatSpec with Matchers:
  import LuaExtensionSpec.*

  private val saved = SavedModules.answers

  private def expand(body: String, lua: LuaModules): Expansion =
    val module = s"local p = {} function p.f(frame) $body end return p"
    Expander(saved.site, PageSource.of(Map(PageTitle("Модуль:M") -> module)), Limits.Default, lua)
      .expand(Expanding.Page, "{{#invoke:M|f}}", saved.at)

  private def shown(body: String): String =
    val made = expand(body, LuaModules().having(Example))
    made.problems shouldBe empty
    made.text

  "A library of an extension" should "give and get values" in {
    shown("return mw.example.kinds('a', 1, true, {x = 1})") shouldBe "string number boolean table 4"
    shown("return mw.example.kinds()") shouldBe " 0"
    shown("local t = mw.example.list() return t[1] .. t[2] .. t[3] .. #t") shouldBe "abc3"
    shown("local a, b = mw.example.two() return tostring(a) .. b") shouldBe "nil2"
    shown("return mw.example.site") shouldBe "ukwiki"
  }

  it should "tell its errors to the module" in {
    val caught = "local ok, told = pcall(mw.example.fails) return tostring(ok) .. ' ' .. told"
    shown(caught) shouldBe "false it is so"
  }

  it should "stop a module with a notice that no module can catch" in {
    val stopped = shown("pcall(mw.example.stops) return 'went past'")
    stopped should include("scribunto-error")
    stopped should include("so it is")
    stopped should not include "went past"
    val both =
      expand("mw.example.count() return pcall(mw.example.stops)", LuaModules().having(Example))
    both.text should include("so it is")
  }

  it should "read JSON" in {
    shown("return mw.example.json('[5,6]')[1]") shouldBe "6"
    shown("return tostring(mw.example.json('[5'))") shouldBe "nil"
  }

  it should "be there on demand when it says so" in {
    shown("return tostring(mw.example.more)") shouldBe "nil"
    shown("return require('mw.example.more').word") shouldBe "more"
    shown("require('mw.example.more').word = 'x' return require('mw.example.more').word") shouldBe
      "x"
  }

  it should "begin anew with each page" in {
    val lua = LuaModules().having(Example)
    val counting = "mw.example.count() return mw.example.count()"
    expand(counting, lua).text shouldBe "2"
    expand(counting, lua).text shouldBe "2"
  }

  it should "count its work" in {
    val endless = expand("while true do mw.example.works() end", LuaModules().having(Example))
    endless.problems.map(_.kind) shouldBe Vector(Kind.OverLimit("luaWork"))
  }

  it should "leave other libraries as they are" in {
    expand("return tostring(mw.example)", LuaModules()).text shouldBe "nil"
    expand("return mw.wikibase.x", LuaModules().having(Example)).problems.map(_.kind) shouldBe
      Vector(Kind.NoLuaLibrary("mw.wikibase"))
  }

private object LuaExtensionSpec:

  private def chunk(text: String, name: String): Chunk =
    Chunk.read(LuaString.of(text), s"@$name.lua").fold(throw _, identity)

  private val Main = Library(
    "mw.example",
    chunk(
      """local php = mw_interface
        |mw_interface = nil
        |local example = {}
        |for name, f in pairs(php) do example[name] = f end
        |function example.setupInterface(options) example.site = options.site mw.example = example end
        |return example""".stripMargin,
      "mw.example"
    ),
    isLoaded = true
  )

  private val More = Library(
    "mw.example.more",
    chunk("return { word = 'more', setupInterface = function() end }", "mw.example.more"),
    isLoaded = false
  )

  private def text(value: String): Php = Php.Text(LuaString.of(value))

  private def json(calls: Calls)(all: Vector[Php]): Vector[Php] = all match
    case Vector(Php.Text(written)) => Vector(calls.json(written.utf8).getOrElse(Php.Null))
    case _                         => Vector.empty

  private def works(calls: Calls)(all: Vector[Php]): Vector[Php] =
    calls.steps(10_000_000)
    all

  private val Letters =
    Php.Entries(Vector("a", "b", "c").zipWithIndex.map((one, at) => (at + 1L) -> text(one)))

  private object Example extends LuaExtension:
    private[mediawiki4s] def libraries: Vector[Library] = Vector(Main, More)
    private[mediawiki4s] def begin(page: ScriptPage): OnPage = new OnPage:
      private val counted = AtomicLong()
      def functions(library: Library, calls: Calls): Functions =
        if library == More then Functions(Vector.empty, Php.Null)
        else
          Functions(
            Vector(
              "kinds" -> (all => Vector(text(s"${all.map(_.kind).mkString(" ")} ${all.size}"))),
              "list" -> (_ => Vector(Letters)),
              "two" -> (_ => Vector(Php.Null, Php.Whole(2))),
              "fails" -> (_ => calls.fail("it is so")),
              "stops" -> (_ => calls.stop("scribunto-lua-error", "so it is")),
              "json" -> json(calls),
              "count" -> (_ => Vector(Php.Whole(counted.incrementAndGet()))),
              "works" -> works(calls)
            ),
            Php.Entries(Vector(LuaString.of("site") -> text("ukwiki")))
          )
