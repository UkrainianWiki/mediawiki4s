package ua.org.wikimedia.mediawiki4s.wikitext.lua

import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.{CountDownLatch, FutureTask}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind

/** What MediaWiki does not tell: what is missing here, the limits and what a page has used. */
class InvokeSpec extends AnyFlatSpec with Matchers:

  private val saved = SavedModules.answers

  private def source(modules: Map[String, String]): PageSource =
    PageSource.of(modules.map((name, text) => PageTitle(s"Модуль:$name") -> text))

  private def expand(text: String, modules: Map[String, String], lua: LuaModules): Expansion =
    Expander(saved.site, source(modules), Limits.Default, lua)
      .expand(Expanding.Page, text, saved.at)

  private def expand(text: String, module: String): Expansion = expand(text, module, Set.empty)

  private def expand(text: String, module: String, without: Set[String]): Expansion =
    expand(text, Map("M" -> module), LuaModules().without(without))

  private def within(limits: LuaLimits)(text: String, module: String): Expansion =
    expand(text, Map("M" -> module), LuaModules(limits))

  private def kinds(expansion: Expansion): Vector[Kind] = expansion.problems.map(_.kind)

  /** A module whose function `f` does `body`. */
  private def f(body: String): String = s"local p = {} function p.f(frame) $body end return p"

  "A call without modules" should "stay as it is" in {
    val expansion = Expander(saved.site, source(Map("M" -> f("return 1"))))
      .expand(Expanding.Page, "{{#invoke:M|f}}", saved.at)
    expansion.text shouldBe "{{#invoke:M|f}}"
    kinds(expansion) shouldBe Vector(Kind.NoFunction("invoke"))
  }

  private val branch = f("return mw.wikibase and 'a' or 'b'")
  private val hidden =
    f("local ok = pcall(function() return mw.title.new('A').categories end) return tostring(ok)")

  "What is missing here" should "not be hidden by a module" in {
    kinds(expand("{{#invoke:M|f}}", branch)) shouldBe Vector(Kind.NoLuaLibrary("mw.wikibase"))
    expand("{{#invoke:M|f}}", hidden).text shouldBe "{{#invoke:M|f}}"
    expand("{{#invoke:M|f}}", branch, without = Set("mw.wikibase")).text shouldBe "b"
  }

  it should "be a problem by each way to it" in {
    def kind(body: String) = kinds(expand("{{#invoke:M|f}}", f(body)))
    kind("return require('mw.wikibase')") shouldBe Vector(Kind.NoLuaLibrary("mw.wikibase"))
    kind("return mw.ext.other and 1") shouldBe Vector(Kind.NoLuaLibrary("mw.ext.other"))
    kind("return tostring(mw.other)") shouldBe empty
  }

  it should "leave the calls after it as they would be" in {
    val module = f("if frame.args[1] then return mw.wikibase end return 'x'")
    expand("{{#invoke:M|f}}{{#invoke:M|f|1}}{{#invoke:M|f}}", module).text shouldBe
      "x{{#invoke:M|f|1}}x"
  }

  "What a wiki tells and is not known here" should "be a problem, and never nil" in {
    val general = saved.site.general
    val portal =
      NamespaceInfo(Namespace(100), "Портал", Some("Portal"), general.caseRule, true, true)
    val spaces = saved.site.syntax.titles.namespaces :+ portal
    val titles =
      TitleCodec(SiteInfo(general, spaces, Vector.empty, Vector.empty, Vector.empty))
    val site = saved.site.copy(syntax = WikiSyntax.wikimedia(titles))
    def told(what: String) =
      val modules = source(Map("M" -> f(s"return tostring($what)")))
      kinds(
        Expander(site, modules, Limits.Default, LuaModules())
          .expand(Expanding.Page, "{{#invoke:M|f}}", saved.at)
      )
    told("mw.site.namespaces[100].defaultContentModel") shouldBe
      Vector(Kind.NoLuaFunction("mw.site.defaultContentModel"))
    told("mw.site.namespaces[828].defaultContentModel") shouldBe Vector.empty
    told("mw.site.namespaces[10].other") shouldBe Vector.empty
    told("mw.message.new('parentheses', 'a'):useDatabase(false):plain()") shouldBe
      Vector(Kind.MessageNotKnown("parentheses"))
    told("mw.message.newRawMessage('$1', 'a'):useDatabase(false):plain()") shouldBe Vector.empty
  }

  "The library of styles" should "be a problem without a name, for which MediaWiki shows no page" in {
    for call <- Vector("link()", "link(nil)", "link({})") do
      val module = f(s"return tostring(pcall(function() mw.ext.TemplateStyles.$call end))")
      kinds(expand("{{#invoke:M|f}}", module)) shouldBe
        Vector(Kind.NoLuaFunction("mw.ext.TemplateStyles.link"))
  }

  it should "not be there on a wiki without the tag" in {
    val syntax = saved.site.syntax
    val words = syntax.words.copy(extensionTags = syntax.words.extensionTags - "templatestyles")
    val without = saved.site.copy(syntax = WikiSyntax.of(syntax.titles, words))
    val asked = f("return tostring(mw.ext.TemplateStyles)")
    val required = f("return tostring(select(2, pcall(require, 'mw.ext.TemplateStyles')))")
    for module <- Vector(asked, required) do
      kinds(
        Expander(without, source(Map("M" -> module)), Limits.Default, LuaModules())
          .expand(Expanding.Page, "{{#invoke:M|f}}", saved.at)
      ) shouldBe Vector(Kind.NoLuaLibrary("mw.ext.TemplateStyles"))
    for library <- Vector("mw.ext", "mw.ext.TemplateStyles") do
      expand("{{#invoke:M|f}}", asked, without = Set(library)).text shouldBe "nil"
      expand("{{#invoke:M|f}}", required, without = Set(library)).text should
        include("module 'mw.ext.TemplateStyles' not found")
  }

  it should "be the same one by its name" in {
    val module = f("return tostring(require('mw.ext.TemplateStyles') == mw.ext.TemplateStyles)")
    expand("{{#invoke:M|f}}", module).text shouldBe "true"
  }

  "The members of a group" should "be none of the group of all accounts" in {
    val module = f(
      "local s = mw.site.stats return s.usersInGroup('bot') .. ' ' .. s.usersInGroup('user')"
    )
    val texts = source(Map("M" -> module))
    val counting = new PageSource:
      export texts.{exist, pages}
      override def numbers: Option[SiteInfo.Numbers] =
        Some(SiteInfo.Numbers(1, 2, 3, 4, 5, 6, 7, Map("user" -> 5L, "bot" -> 8L)))
    Expander(saved.site, counting, Limits.Default, LuaModules())
      .expand(Expanding.Page, "{{#invoke:M|f}}", saved.at)
      .text shouldBe "8 0"
  }

  /** Runs `body` with a source that knows the wiki's numbers and, when `size` is given, that of
    * each category; gives what it was asked too.
    */
  private def withCategories(
      body: String,
      size: Option[CategorySize],
      limits: Limits = Limits.Default
  ) =
    val texts = source(Map("M" -> f(body)))
    val asked = Vector.newBuilder[PageTitle]
    val counting = new PageSource:
      export texts.{exist, pages}
      override def numbers: Option[SiteInfo.Numbers] =
        Some(SiteInfo.Numbers(1, 2, 3, 4, 5, 6, 7, Map.empty))
      override def categorySizes(titles: Vector[PageTitle]): Map[PageTitle, CategorySize] =
        asked ++= titles
        size.fold(Map.empty)(one => titles.map(_ -> one).toMap)
    val done = Expander(saved.site, counting, limits, LuaModules())
      .expand(Expanding.Page, "{{#invoke:M|f}}{{#invoke:M|f}}", saved.at)
    (done, asked.result())

  "The size of a category" should "be asked for once a page" in {
    val (done, asked) = withCategories(
      "local of = mw.site.stats.pagesInCategory return of('A') .. of('a', 'pages') .. of('A[b')",
      Some(CategorySize(12, 3, 4))
    )
    done.text shouldBe "12501250"
    done.used.categories shouldBe Set(PageTitle("Категорія:A"))
    asked shouldBe Vector(PageTitle("Категорія:A"))
  }

  it should "be a problem when the source does not know it" in {
    val (done, _) = withCategories(
      "return mw.site.stats.pagesInCategory('A')",
      None,
      Limits.Default.copy(expensive = 1)
    )
    done.text shouldBe "{{#invoke:M|f}}{{#invoke:M|f}}"
    kinds(done).distinct shouldBe Vector(Kind.NoLuaFunction("mw.site.stats.pagesInCategory"))
  }

  it should "leave that of a namespace a problem" in {
    val (done, _) = withCategories("return mw.site.stats.pagesInNamespace(0)", None)
    kinds(done).distinct shouldBe Vector(Kind.NoLuaFunction("mw.site.stats.pagesInNamespace"))
  }

  "Numbers of a language" should "not be written as the page's language has them" in {
    val module = f("return mw.language.new('uk'):formatNum(1234567.5)")
    def on(page: String) =
      Expander(saved.site, source(Map("M" -> module)), Limits.Default, LuaModules())
        .expand(PageTitle(page), "{{#invoke:M|f}}", saved.at)
        .text
    on("MediaWiki:Example/en") shouldBe on("Example")
  }

  "An image that a module makes" should "stay itself after a call that was given up" in {
    val module = f("""
      local function image(title)
        return mw.svg.new():setImgAttribute('title', title):toImage()
      end
      if frame.args[1] == 'x' then
        return frame:preprocess('<nowiki>a</nowiki>') .. image('x') .. tostring(mw.wikibase)
      end
      return image(frame.args[1]) .. image(frame.args[2])""")
    val text = expand("{{#invoke:M|f|x}}{{#invoke:M|f|a|b}}", module).text
    "title=\"(.)\"".r.findAllMatchIn(text).map(_.group(1)).toVector shouldBe Vector("a", "b")
  }

  it should "not have a style that takes long to look at" in {
    val module = f("""
      return mw.svg.new():setImgAttribute('style', ('attr('):rep(100000)):toImage()""")
    kinds(expand("{{#invoke:M|f}}", module)) shouldBe Vector(Kind.NoLuaFunction("mw.svg"))
  }

  "A call that was given up" should "leave the random numbers of the others" in {
    val module = f("""
      if frame.args[1] then return tostring(mw.wikibase) end
      return math.random(1000) .. ' ' .. math.random(1000)""")
    val call = "{{#invoke:M|f}}"
    val alone = expand(call, module).text
    expand(s"$call;$call;{{#invoke:M|f|1}};$call;$call", module).text shouldBe
      s"$alone;$alone;{{#invoke:M|f|1}};$alone;$alone"
  }

  it should "leave no data whose tags are gone" in {
    val module = f("""
      local data = mw.loadData('Module:D')
      if frame.args[1] then return data.text .. tostring(mw.wikibase) end
      return data.text""")
    val data = "return {text = mw.getCurrentFrame():preprocess('<ref>from data</ref>')}"
    def text(first: String) = expand(
      s"$first;<ref>right</ref>;{{#invoke:M|f}}",
      Map("M" -> module, "D" -> data),
      LuaModules()
    ).text
    text("{{#invoke:M|f|1}}") shouldBe "{{#invoke:M|f|1}};<ref>right</ref>;<ref>from data</ref>"
    // Not only the module's own call may be given up
    text("{{#if:x|{{#invoke:M|f}}{{NUMBEROFARTICLES}}}}") should
      endWith(";<ref>right</ref>;<ref>from data</ref>")
  }

  "Data that is not in order" should "be refused in Scribunto's words, and other data not" in {
    val module = f("""
      local told = {}
      for _, name in ipairs{'Function', 'Key', 'Function', 'Deep', 'Metatable', 'Good'} do
        local ok, data = pcall(mw.loadData, 'Module:' .. name)
        told[#told + 1] = ok and 'good' or data
      end
      return table.concat(told, '; ')""")
    val text = expand(
      "{{#invoke:M|f}}",
      Map(
        "M" -> module,
        "Function" -> "return {{{tostring}}}",
        "Key" -> "return {1, {[{}] = 2}}",
        "Deep" -> "local t = {} for i = 1, 150 do t = {t} end return t",
        "Metatable" -> "return {setmetatable({}, {})}",
        "Good" -> "local t = {a = 1, b = {true, 'x'}} t.b.a = t return t"
      ),
      LuaModules()
    ).text
    text shouldBe Vector(
      "data for mw.loadData contains unsupported data type 'function'",
      "data for mw.loadData contains a table as a key",
      "data for mw.loadData contains unsupported data type 'function'",
      "good",
      "data for mw.loadData contains a table with a metatable",
      "good"
    ).mkString("; ")
  }

  "A part of a library that is missing" should "be a problem as the library is" in {
    val module = f("return tostring(pcall(require, 'mw.wikibase.entity'))")
    kinds(expand("{{#invoke:M|f}}", module)) shouldBe Vector(
      Kind.NoLuaLibrary("mw.wikibase.entity")
    )
    expand("{{#invoke:M|f}}", module, without = Set("mw.wikibase")).text shouldBe "false"
  }

  "A module that calls itself through the page" should "end" in {
    val loop = f("return frame:preprocess('{{#invoke:M|f}}')")
    expand("{{#invoke:M|f}}", loop).text should include("error")
  }

  it should "end by way of templates too" in {
    val pages = PageSource.of(
      Map(
        PageTitle("Модуль:M") -> f("return frame:expandTemplate{title = 'A' .. frame.args[1]}"),
        PageTitle("Шаблон:A1") -> "{{#invoke:M|f|2}}",
        PageTitle("Шаблон:A2") -> "{{#invoke:M|f|1}}"
      )
    )
    Expander(saved.site, pages, Limits.Default, LuaModules())
      .expand(Expanding.Page, "{{#invoke:M|f|1}}", saved.at)
      .text should include("error")
  }

  private val endless = "while true do end"

  "Too much work" should "stop the module and those after it" in {
    val module = f(s"if frame.args[1] then $endless end return 'x'")
    val expansion = within(LuaLimits(work = 10_000_000, bytes = 50_000_000))(
      "{{#invoke:M|f}}{{#invoke:M|f|1}}{{#invoke:M|f}}",
      module
    )
    expansion.text should startWith("x<strong class=\"error\">")
    "</strong>".r.findAllIn(expansion.text).size shouldBe 2
    kinds(expansion) shouldBe Vector.fill(2)(Kind.OverLimit("luaWork"))
  }

  it should "not be hidden by a module" in {
    val expansion = within(LuaLimits(work = 10_000_000, bytes = 50_000_000))(
      "{{#invoke:M|f}}",
      f(s"pcall(function() $endless end) return 'x'")
    )
    kinds(expansion) shouldBe Vector(Kind.OverLimit("luaWork"))
  }

  "Too much memory" should "be MediaWiki's notice and a problem" in {
    val expansion = expand("{{#invoke:M|f}}", f("return #('x'):rep(1e8)"))
    expansion.text should include("not enough memory")
    kinds(expansion) shouldBe Vector(Kind.OverLimit("luaMemory"))
  }

  "The modules of a page" should "be told as used" in {
    val modules = Map(
      "M" -> f("return require('Модуль:N') .. mw.loadData('Модуль:D').a"),
      "N" -> "return 'n'",
      "D" -> "return {a = 'd'}"
    )
    val expansion = expand("{{#invoke:M|f}}{{#invoke:Нема|f}}", modules, LuaModules())
    expansion.text should startWith("nd")
    expansion.used.pages.keySet shouldBe Set("M", "N", "D").map(name => PageTitle(s"Модуль:$name"))
    expansion.used.missing shouldBe Set(PageTitle("Модуль:Нема"))
    expansion.used.readsTime shouldBe false
  }

  it should "not hold the page itself when a module reads its text" in {
    val source = PageSource.of(
      Map(
        Expanding.Page -> "own",
        PageTitle("Модуль:M") -> f("return mw.title.getCurrentTitle():getContent() or 'none'")
      )
    )
    def expanded(text: String, source: PageSource) =
      Expander(saved.site, source, Limits.Default, LuaModules())
        .expand(Expanding.Page, text, saved.at)
    val read = expanded("{{#invoke:M|f}}", source)
    read.text shouldBe "own"
    read.used.pages.keySet shouldBe Set(PageTitle("Модуль:M"))
    read.used.readsItself shouldBe true
    val called = expanded(s"{{#invoke:M|f}}{{:${Expanding.Page}}}", source)
    called.used.pages.keySet shouldBe Set(PageTitle("Модуль:M"), Expanding.Page)
    expanded("{{#invoke:N|f}}", source).used.readsItself shouldBe false
  }

  it should "hold a module that its own page calls" in {
    val module = PageTitle("Модуль:M")
    val source = PageSource.of(Map(module -> f("return 'a'")))
    val expansion = Expander(saved.site, source, Limits.Default, LuaModules())
      .expand(module, "{{#invoke:M|f}}", saved.at)
    expansion.used.pages.keySet shouldBe Set(module)
    expansion.used.readsItself shouldBe false
  }

  "A page whose text a module has read" should "be known to be there" in {
    val code = "local t = mw.title.getCurrentTitle() return t:getContent() .. tostring(t.exists)"
    val texts = PageSource.of(Map(Expanding.Page -> "own", PageTitle("Модуль:M") -> f(code)))
    val source = new PageSource:
      export texts.pages
      def exist(titles: Vector[PageTitle]) = Map.empty[PageTitle, Boolean]
    Expander(saved.site, source, Limits.Default, LuaModules())
      .expand(Expanding.Page, "{{#invoke:M|f}}", saved.at)
      .text shouldBe "owntrue"
  }

  "A module that asks for the time" should "make the page one that does" in {
    val expansion = expand("{{#invoke:M|f}}", f("return os.time()"))
    expansion.text shouldBe saved.at.getEpochSecond.toString
    expansion.used.readsTime shouldBe true
  }

  "An error in an error" should "not be handled by the page outside" in {
    val modules = Map(
      "M" -> f(
        "return xpcall(function() return frame:preprocess('{{#invoke:N|f}}') end, " +
          "function() return 'handled' end)"
      ),
      "N" -> f("error('inside')")
    )
    val text = expand("{{#invoke:M|f}}", modules, LuaModules()).text
    text should (startWith("true") and include("inside") and not include "handled")
  }

  "What the source throws" should "pass through" in {
    final class Lost extends RuntimeException
    val lost = new PageSource:
      def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] = throw Lost()
      def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = throw Lost()
    a[Lost] shouldBe thrownBy:
      Expander(saved.site, lost, Limits.Default, LuaModules())
        .expand(Expanding.Page, "{{#invoke:M|f}}", saved.at)
  }

  "An interrupt of the caller" should "reach the source, and stay" in {
    val asked = CountDownLatch(1)
    val seen = AtomicReference("nothing")
    val waiting = new PageSource:
      def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
        asked.countDown()
        try CountDownLatch(1).await()
        catch case _: InterruptedException => seen.set("the interrupt")
        titles.map(_ -> PageAnswer.Missing).toMap
      def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = Map.empty
    val task = FutureTask: () =>
      val text = Expander(saved.site, waiting, Limits.Default, LuaModules())
        .expand(Expanding.Page, "{{#invoke:M|f}}", saved.at)
        .text
      text.contains("scribunto-error") -> Thread.currentThread.isInterrupted
    val caller = Thread(task)
    caller.start()
    asked.await()
    caller.interrupt()
    task.get() shouldBe (true, true)
    seen.get shouldBe "the interrupt"
  }

  it should "stay when the source fails" in {
    val asked = CountDownLatch(1)
    val failing = new PageSource:
      def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
        asked.countDown()
        CountDownLatch(1).await()
        Map.empty
      def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = Map.empty
    val task = FutureTask: () =>
      intercept[InterruptedException]:
        Expander(saved.site, failing, Limits.Default, LuaModules())
          .expand(Expanding.Page, "{{#invoke:M|f}}", saved.at)
      Thread.currentThread.isInterrupted
    val caller = Thread(task)
    caller.start()
    asked.await()
    caller.interrupt()
    task.get() shouldBe true
  }
