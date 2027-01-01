package ua.org.wikimedia.mediawiki4s.wikitext.lua

import java.util.concurrent.atomic.AtomicInteger

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{PageTitle, TitleText}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind

/** What a module gets of other wikis, their prefixes and the tables of Commons, where MediaWiki's
  * saved answers do not tell it: what the caller did not give, and how often a table is asked for.
  */
class TablesSpec extends AnyFlatSpec with Matchers:

  private val saved = SavedModules.answers

  private val Numbers = """{"license": "CC0-1.0",
    "schema": {"fields": [{"name": "n", "type": "number"}]}, "data": [[1], [2]]}"""

  /** Knows `tables` and that there is no `Missing.tab`. */
  private final class Tables(
      module: String,
      tables: Map[String, String],
      data: String = "nil",
      more: Map[String, String] = Map.empty
  ) extends PageSource:
    val asked: AtomicInteger = AtomicInteger()
    private val pages = PageSource.of(
      (more + ("Модуль:M" -> module) + ("Модуль:D" -> s"return $data")).map((name, text) =>
        PageTitle(name) -> text
      )
    )
    export pages.{exist, pages}
    override def data(titles: Vector[TitleText]): Map[TitleText, PageAnswer] =
      asked.addAndGet(titles.size): Unit
      titles
        .flatMap: title =>
          tables
            .get(title.value)
            .map(PageAnswer.Found(_, None))
            .orElse(Option.when(title.value == "Missing.tab")(PageAnswer.Missing))
            .map(title -> _)
        .toMap

  private def f(body: String): String = s"local p = {} function p.f(frame) $body end return p"

  private def expand(
      source: PageSource,
      text: String = "{{#invoke:M|f}}",
      site: ExpansionSite = saved.site,
      limits: Limits = Limits.Default,
      lua: LuaModules = LuaModules()
  ): Expansion =
    Expander(site, source, limits, lua).expand(Expanding.Page, text, saved.at)

  private def kinds(body: String): Vector[Kind] =
    expand(Tables(f(body), Map("Numbers.tab" -> Numbers))).problems.map(_.kind)

  "A table" should "be asked for once a page, and told among what was used" in {
    val source =
      Tables(f("return #mw.ext.data.get('numbers.tab').data"), Map("Numbers.tab" -> Numbers))
    val done = expand(source, "{{#invoke:M|f}}{{#invoke:M|f}}")
    done.text shouldBe "22"
    source.asked.get shouldBe 1
    done.used.tables shouldBe Map(TitleText("Numbers.tab") -> None)
  }

  it should "be asked for by the title that Commons gives it" in {
    val body = f("mw.ext.data.get('ßx.tab') return ''")
    expand(Tables(body, Map("ßx.tab" -> Numbers))).used.tables shouldBe
      Map(TitleText("ßx.tab") -> None)
  }

  it should "be a problem when the source does not know about it" in {
    kinds("return tostring(mw.ext.data.get('Other.tab'))") shouldBe
      Vector(Kind.PageNotKnown(PageTitle("Data:Other.tab")))
    kinds("return tostring(mw.ext.data.get('Missing.tab'))") shouldBe empty
  }

  it should "count as a question that costs much, once" in {
    val module = f("return tostring(mw.ext.data.get(frame.args[1]) ~= nil)")
    val source = Tables(module, Map("A.tab" -> Numbers, "B.tab" -> Numbers))
    val once = "{{#invoke:M|f|A.tab}}"
    val limits = Limits.Default.copy(expensive = 1)
    expand(source, once + once, limits = limits).text shouldBe "truetrue"
    expand(source, once + "{{#invoke:M|f|B.tab}}", limits = limits).text should
      include("too many expensive function calls")
  }

  it should "tell its licence, or stop the module that reads what is not known of it" in {
    kinds("return mw.ext.data.get('Numbers.tab').license.text") shouldBe empty
    val inEnglish = "mw.ext.data.get('Numbers.tab', 'en').license"
    kinds(s"return $inEnglish.code") shouldBe empty
    kinds(s"return $inEnglish.url") shouldBe
      Vector(Kind.MessageNotKnown("jsonconfig-license-url-CC0-1.0"))
  }

  it should "tell its licence by the messages that the source knows" in {
    val module = f(
      "local l = mw.ext.data.get('Numbers.tab').license return tostring(l.text) .. '|' .. l.url"
    )
    val name = "jsonconfig-license-name-CC0-1.0"
    val address = "jsonconfig-license-url-CC0-1.0"
    val site = saved.site.copy(messages = saved.site.messages - name - address)
    val source = Tables(module, Map("Numbers.tab" -> Numbers))
    val told = new PageSource:
      export source.{exist, pages}
      override def data(titles: Vector[TitleText]): Map[TitleText, PageAnswer] = source.data(titles)
      override def messages(keys: Vector[String]): Map[String, MessageAnswer] =
        Map(name -> MessageAnswer.Found("Free"), address -> MessageAnswer.Missing)
    Expander(site, told, Limits.Default, LuaModules())
      .expand(Expanding.Page, "{{#invoke:M|f}}", saved.at)
      .text shouldBe s"Free|⧼$address⧽"
  }

  it should "be data for mw.loadData, though its licence is not known whole" in {
    def read(of: String) =
      val module = f(s"return mw.loadData('Модуль:D').$of")
      val pages =
        Tables(module, Map("Numbers.tab" -> Numbers), "mw.ext.data.get('Numbers.tab', 'en')")
      expand(pages)
    read("data[2][1]").text shouldBe "2"
    read("license.url").problems.map(_.kind) shouldBe
      Vector(Kind.MessageNotKnown("jsonconfig-license-url-CC0-1.0"))
  }

  it should "say nothing of a page of the wiki by the same name" in {
    val asks = "tostring(mw.title.new('Data:Numbers.tab').exists)"
    val module = f(s"local t = mw.ext.data.get('Numbers.tab') return $asks")
    val done = expand(
      Tables(module, Map("Numbers.tab" -> Numbers)),
      "{{#invoke:M|f}}{{#ifexist:Data:Numbers.tab|yes|no}}"
    )
    done.text shouldBe "falseno"
    done.used.tables.keySet shouldBe Set(TitleText("Numbers.tab"))
    done.used.pages.keySet should not contain PageTitle("Data:Numbers.tab")
    val here = Tables(
      f("return tostring(mw.ext.data.get('Missing.tab'))"),
      Map.empty,
      more = Map("Data:Missing.tab" -> "a")
    )
    val without = expand(here, "{{#invoke:M|f}}{{#ifexist:Data:Missing.tab|yes|no}}")
    without.text shouldBe "falseyes"
    without.used.missingTables shouldBe Set(TitleText("Missing.tab"))
    without.used.missing shouldBe empty
  }

  it should "not be there for a wiki without them" in {
    val lua = LuaModules().without(Set("mw.ext.data"))
    val source = Tables(f("return tostring(mw.ext.data)"), Map.empty)
    expand(source, lua = lua).text shouldBe "nil"
  }

  "A map or a chart of Commons" should "be a problem" in {
    for name <- Vector("A.map", "B/c.chart") do
      kinds(s"return tostring(mw.ext.data.get('$name'))") shouldBe
        Vector(Kind.NoLuaFunction("mw.ext.data.get"))
  }

  "The prefixes of other wikis" should "be a problem when the caller did not give them" in {
    val source = Tables(f("return tostring(mw.site.interwikiMap('local'))"), Map.empty)
    expand(source, site = saved.site.copy(interwiki = None)).problems.map(_.kind) shouldBe
      Vector(Kind.NoLuaFunction("mw.site.interwikiMap"))
  }
