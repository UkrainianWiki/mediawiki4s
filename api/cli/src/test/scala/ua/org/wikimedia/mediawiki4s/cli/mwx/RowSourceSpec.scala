package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}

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
