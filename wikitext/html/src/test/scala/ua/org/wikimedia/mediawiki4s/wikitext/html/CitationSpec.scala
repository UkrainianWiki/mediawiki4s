package ua.org.wikimedia.mediawiki4s.wikitext.html

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.{PageTitle, TitleText}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

/** A footnote with a citation by a module that asks what `Module:Citation/CS1` of Wikimedia's wikis
  * asks: whether the page is saved, the prefixes of other wikis in its data, and a table of Commons
  * with limits of numbers.
  */
class CitationSpec extends AnyFlatSpec with Matchers:

  private val wiki = HtmlCases.saved.wiki

  /** As on Wikimedia's wikis, where an article is told only that it is saved. */
  private val site =
    wiki.site.copy(general = wiki.site.general.copy(miserMode = true))

  private val Data = """local languages = {}
for prefix, about in pairs(mw.site.interwikiMap('local')) do
  if mw.language.isKnownLanguageTag(prefix) then languages[prefix] = about.url end
end
local limits = { PMID = 1 }
local told = mw.ext.data.get('CS1/Identifier limits.tab')
if told ~= false then
  for _, row in ipairs(told.data) do limits[row[1]] = row[2] end
end
return { languages = languages, limits = limits }"""

  private val Citation = """local data = mw.loadData('Модуль:Citation/Data')
local p = {}
function p.citation(frame)
  local args = frame:getParent().args
  local isPreview = frame:preprocess('{{REVISIONID}}') == ''
  local out = '<cite class="citation web">[' .. args.url .. ' ' .. args.title .. ']'
  if data.languages[args.language] then out = out .. ' (' .. args.language .. ')' end
  if tonumber(args.pmid) > data.limits.PMID then out = out .. ' wrong pmid' end
  if isPreview then out = out .. ' preview' end
  return out .. '</cite>'
end
return p"""

  private object Source extends PageSource:
    private val pages = PageSource.of(
      Map(
        PageTitle("Шаблон:Cite web") -> "{{#invoke:Citation|citation}}",
        PageTitle("Модуль:Citation") -> Citation,
        PageTitle("Модуль:Citation/Data") -> Data
      )
    )
    export pages.{exist, pages}
    override def data(titles: Vector[TitleText]): Map[TitleText, PageAnswer] =
      titles
        .map(
          _ -> PageAnswer.Found(
            """{"license": "CC0-1.0", "schema": {"fields": [
              |{"name": "identifier", "type": "string"}, {"name": "limit", "type": "number"}]},
              |"data": [["PMC", 15000000], ["PMID", 43400000]]}""".stripMargin,
            None
          )
        )
        .toMap

  private def render(number: String, state: PageState): Rendered =
    val renderer = HtmlRenderer(
      site,
      PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
      Source,
      Limits.Default,
      LuaModules()
    )
    val text = "a<ref>{{Cite web|url=https://example.org/a|title=Example|language=de" +
      s"|pmid=$number}}</ref>\n<references />"
    renderer.render(PageTitle("Приклад"), text, wiki.at, state)

  private val Shown = """<cite class="citation web"><a rel="nofollow" class="external text" """ +
    """href="https://example.org/a">Example</a> (de)"""

  "A citation" should "stand in its footnote" in {
    val page = render("43000000", PageState.Saved(RevisionId(1)))
    page.html should include(s"$Shown</cite>")
    page.problems shouldBe empty
    page.webLinks shouldBe Vector("https://example.org/a")
    page.used.pages.keySet should contain(PageTitle("Data:CS1/Identifier limits.tab"))
  }

  it should "go by the table of Commons" in {
    render("43500000", PageState.Saved(RevisionId(1))).html should
      include(s"$Shown wrong pmid</cite>")
  }

  it should "know a page that is not saved" in {
    render("1", PageState.Unsaved).html should include(s"$Shown preview</cite>")
  }
