package ua.org.wikimedia.mediawiki4s.wikitext.tools

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.MarkupUse

class ModuleUseSpec extends AnyFlatSpec with Matchers:

  private val wiki = CountedWiki.read(MadeWiki.siteInfo)

  private def of(source: String): ModuleUse = ModuleUse.of(source, wiki)

  private def markup(use: MarkupUse): ModuleUse = ModuleUse(use, Set.empty)

  "A module" should "use the tags that it makes" in {
    val ref = markup(MarkupUse(tags = Set("ref")))
    of("frame:extensionTag('ref', x)") shouldBe ref
    of("""frame:extensionTag{ name = "ref", content = x }""") shouldBe ref
    of("frame:extensionTag 'ref'") shouldBe ref
    of("frame:extensionTag(name, x)") shouldBe ModuleUse.Empty
    of("frame:extensionTag('nosuch', x)") shouldBe ModuleUse.Empty
  }

  it should "use the functions that it calls" in {
    val tag = markup(MarkupUse(tags = Set("ref"), functions = Set("tag")))
    of("frame:callParserFunction('#tag:ref', x)") shouldBe tag
    of("frame:callParserFunction('#tag', 'ref', x)") shouldBe tag
    of("frame:callParserFunction('#tag', { 'ref', x })") shouldBe tag
    of("frame:callParserFunction{ name = '#tag', args = { 'ref', x } }") shouldBe tag
    of("""frame:callParserFunction("lc", x)""") shouldBe markup(MarkupUse(functions = Set("lc")))
    of("frame:callParserFunction(name, 'lc')") shouldBe ModuleUse.Empty
  }

  it should "use what the wikitext has that it expands" in {
    val time = markup(MarkupUse(functions = Set("time")))
    of("frame:preprocess('{{#time:Y}}')") shouldBe time
    of("frame:preprocess{ text = \"{{#time:Y}}\" }") shouldBe time
    of("frame:preprocess[==[{{#time:Y}}\n]==]") shouldBe time
  }

  it should "use the libraries that it names" in {
    of("local e = mw.wikibase.getEntity()").libraries shouldBe Set("mw.wikibase")
    of("mw.ext.data.get('A.tab') mw.smw.ask{}").libraries shouldBe Set("mw.ext.data", "mw.smw")
    of("require('mw.ext.data') xmw.wikibase.x() mw.title.new('A')") shouldBe ModuleUse.Empty
  }

  it should "use nothing by its comments" in {
    of("-- mw.wikibase.getEntity()\nreturn 1") shouldBe ModuleUse.Empty
    of("--[[ frame:extensionTag('ref')\n mw.smw.ask{} ]] return 1") shouldBe ModuleUse.Empty
    of("--[=[ ]] mw.smw.ask{} ]=] mw.wikibase.x()").libraries shouldBe Set("mw.wikibase")
    of("x = '--' .. mw.wikibase.x()").libraries shouldBe Set("mw.wikibase")
  }
