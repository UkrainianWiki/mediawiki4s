package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}
import ua.org.wikimedia.mediawiki4s.apidocs.AnswerSource

class RowSourceSpec extends AnyFlatSpec with Matchers:

  private def query(params: (String, String)*): ApiRequest =
    ApiRequest("query", params.toVector.map((name, value) => name -> ParamValue.Single(value)))

  private val recentChanges = query("list" -> "recentchanges")
  private val revisionsOfTitles = query("prop" -> "revisions", "titles" -> "A")

  "RowSource.of" should "give a list's own keys and the shared keys" in {
    RowSource
      .of(recentChanges, RowMode.ListItems("recentchanges"), Facts.default)
      .fields
      .map(_.field.key.path) should contain allOf ("old_revid", "revid", "title")
  }

  it should "find a page's shared keys at the page and in each prop's elements" in {
    RowSource
      .of(revisionsOfTitles, RowMode.Pages, Facts.default)
      .fields
      .find(_.field.key.path == "revid")
      .map(_.paths.map(_.toString)) shouldBe Some(Vector("revid", "revisions[].revid"))
  }

  it should "give a page's title, and a prop's title only in its elements" in {
    val fields = RowSource
      .of(query("prop" -> "categories", "titles" -> "A"), RowMode.Pages, Facts.default)
      .fields
    fields.flatMap(_.paths.map(_.toString)) should contain allOf ("title", "categories[].title")
    fields.filter(_.paths.map(_.toString).contains("title")) should have size 1
  }

  it should "tell a page's own title from the title of a page it links to" in {
    val fields = RowSource
      .of(query("prop" -> "links", "titles" -> "A"), RowMode.Pages, Facts.default)
      .fields
    def sourceOf(path: String) =
      fields.filter(_.paths.map(_.toString).contains(path)).map(_.field.source)
    sourceOf("title") shouldBe Vector(AnswerSource.Shared)
    sourceOf("links[].title") shouldBe Vector(AnswerSource.Module("query+links"))
  }

  it should "find the shared keys in the revisions of a list's pages" in {
    RowSource
      .of(query("list" -> "allrevisions"), RowMode.ListItems("allrevisions"), Facts.default)
      .fields
      .find(_.field.key.path == "revid")
      .map(_.paths.map(_.toString)) shouldBe Some(Vector("revid", "revisions[].revid"))
  }

  it should "know nothing of whole responses" in {
    RowSource.of(query("meta" -> "siteinfo"), RowMode.Responses, Facts.default) shouldBe
      RowSource.Unknown
  }
