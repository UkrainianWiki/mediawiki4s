package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow

import ua.org.wikimedia.mediawiki4s.title.{PageRef, PageTitle}
import ua.org.wikimedia.mediawiki4s.{Integration, Wiki}

@Slow
class ParseIntegrationSpec extends AnyFlatSpec with Matchers:

  private val wiki = Wiki("en.wikipedia.org")

  private val fields = Parse.langlinks ++ Parse.iwlinks ++ Parse.tocdata ++ Parse.sections ++
    Parse.showtoc ++ Parse.properties ++ Parse.indicators ++ Parse.modules ++
    Parse.jsconfigvars ++ Parse.encodedjsconfigvars ++ Parse.headhtml ++ Parse.categorieshtml ++
    Parse.subtitle ++ Parse.parsewarningshtml ++ Parse.limitreporthtml ++ Parse.parsetree ++
    Parse.parsedsummary

  "Parse" should "read every part of a live wiki's page" taggedAs Integration in {
    val page = wiki.call(
      Parse(
        fields,
        ParseParams()
          .source(ParseParams.Source.Page(PageRef.Title(PageTitle("Wikitext"))))
          .redirects()
      )
    )
    page.langlinks should not be empty
    page.tocdata should not be empty
    page.sections shouldBe page.tocdata
    page.properties should not be empty
    page.modules should not be empty
    page.headhtml should include("<title>")
    page.parsetree should startWith("<root>")
    page.parsedsummary shouldBe None
  }

  it should "read a text without headings and links" taggedAs Integration in {
    val page = wiki.call(Parse.fromWikitext("a", PageTitle("Wikitext"), fields))
    page.tocdata shouldBe page.sections
    page.sections shouldBe empty
    (page.langlinks, page.iwlinks, page.showtoc) shouldBe ((Vector.empty, Vector.empty, false))
    page.indicators shouldBe empty
  }
