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

  it should "know where each prop with an answer key holds it" in {
    val props = Facts.default.docs.modules.filter(m => m.group == "prop" && m.answerKeys.nonEmpty)
    def name(path: String) = path.stripPrefix("query+")
    val inPage = Set("info", "pageimages", "proofread")
    val inArray = Set(
      "categories",
      "globalusage",
      "imageinfo",
      "images",
      "langlinks",
      "links",
      "redirects",
      "revisions",
      "templates"
    )
    withClue(
      "a new prop is looked up in its source and added here, and to RowSource if in the page"
    )(
      props.map(m => name(m.path)).toSet shouldBe inPage ++ inArray
    )
    for prop <- props do
      withClue(prop.path) {
        val at = name(prop.path)
        val keys = prop.answerKeys.map(_.path)
        RowSource
          .of(query("prop" -> at, "titles" -> "A"), RowMode.Pages, Facts.default)
          .fields
          .filter(_.field.source == AnswerSource.Module(prop.path))
          .map(_.paths.map(_.toString)) shouldBe
          keys.map(key => Vector(if inPage(at) then key else s"$at[].$key"))
      }
  }
