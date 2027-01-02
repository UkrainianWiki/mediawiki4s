package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, PageTitle}

/** Whole pages with scans are compared with MediaWiki's in `SavedHtmlSpec` of `wikitext-html`. */
class ScanTextSpec extends AnyFlatSpec with Matchers:

  private val quality = "<pagequality level=\"4\" user=\"ExampleUser\" />"

  "The text of a scan" should "be without what stands above and below it" in {
    ScanText.of(s"<noinclude>$quality{{rh|1}}</noinclude>a\nb<noinclude>\n</noinclude>") shouldBe
      ScanText(4, "a\nb")
  }

  it should "be all of a page without a header" in {
    ScanText.of("a<noinclude>b</noinclude>") shouldBe ScanText(1, "a<noinclude>b</noinclude>")
    ScanText.of("") shouldBe ScanText(1, "")
  }

  it should "be without the end of a box that the header opens" in {
    ScanText.of(s"<noinclude>$quality<div>\n</noinclude>a</div>\n") shouldBe ScanText(4, "a")
    ScanText.of(s"<noinclude>$quality</noinclude>a</div>") shouldBe ScanText(4, "a</div>")
  }

  it should "have a level as old pages write it" in {
    ScanText.of("<noinclude>{{PageQuality|3|ExampleUser}}</noinclude>a") shouldBe ScanText(3, "a")
  }

  it should "be read at once however often it opens a header" in {
    val long = "<noinclude>" * 100_000 + "</noinclude>"
    ScanText.of(long).body shouldBe empty
    ScanText
      .of(s"<noinclude>${"<pagequality level=\"1\" user=\"" * 50_000}</noinclude>")
      .level shouldBe 1
  }

  "The level of a scan" should "not be told of one that leads to another page" in {
    val syntax = Answers.saved.site.syntax
    ScanText.levelOf("#REDIRECT [[A]]", syntax) shouldBe None
    ScanText.levelOf(s"<noinclude>$quality</noinclude>a", syntax) shouldBe Some(4)
  }

  private def named(id: Int, name: String, canonical: Option[String]) =
    NamespaceInfo(Namespace(id), name, canonical, NamespaceInfo.Case.FirstLetter)

  "The namespaces of scans" should "be known by their English names" in {
    val french = Vector(named(104, "Page", Some("Page")), named(112, "Livre", Some("Index")))
    ScanNamespaces.of(french) shouldBe Some(ScanNamespaces(Namespace(104), Namespace(112)))
  }

  it should "be known by the numbers of the extension otherwise" in {
    val own = Vector(named(250, "Сторінка", None), named(252, "Індекс", None))
    ScanNamespaces.of(own) shouldBe Some(ScanNamespaces(Namespace(250), Namespace(252)))
  }

  it should "not be known of a wiki that has one of them only" in {
    ScanNamespaces.of(Vector(named(104, "Page", Some("Page")))) shouldBe None
    ScanNamespaces.of(Vector(named(250, "A", None), named(112, "B", Some("Index")))) shouldBe None
  }

  private def scans(titles: String*) = titles.toVector.map(one => Scan(PageTitle(one), "1"))

  "Scans" should "be the pages of a file when they are called so, in any digits" in {
    val index = PageTitle("Index:A/b.djvu")
    ScansOf.of(index, scans("Page:A/b.djvu/1", "Page:A/b.djvu/2")).isFile shouldBe true
    ScansOf.of(index, scans("Page:A/b.djvu/১", "Page:A/b.djvu/২")).isFile shouldBe true
    ScansOf.of(index, scans("Page:A/b.djvu/2", "Page:A/b.djvu/3")).isFile shouldBe false
    ScansOf.of(index, scans("Page:B.djvu/1")).isFile shouldBe false
    ScansOf.of(index, scans("Page:A/b.djvu")).isFile shouldBe false
    ScansOf.of(index, scans("Page:A/b.djvu/")).isFile shouldBe false
    ScansOf.of(index, Vector.empty).isFile shouldBe false
  }
