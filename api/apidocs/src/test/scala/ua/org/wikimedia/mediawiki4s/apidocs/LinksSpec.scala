package ua.org.wikimedia.mediawiki4s.apidocs

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class LinksSpec extends AnyFlatSpec with Matchers:

  private lazy val links = Links(ApiDocs())

  private def targets(found: Vector[Link]): Vector[(String, String)] =
    found.map(link => (link.to.module, link.to.wireName))

  private def to(found: Vector[Link], module: String, wire: String): Vector[Link] =
    found.filter(link => link.to.module == module && link.to.wireName == wire)

  "A revision id" should "feed the parameters that take one, in a sum's case too" in {
    val found = links.feeds("query+revisions", "parentid")
    targets(found) should contain allOf (
      ("query", "revids"),
      ("compare", "fromrev"),
      ("compare", "torev")
    )
    to(found, "revisiondelete", "ids").map(_.to.inCase) shouldBe
      Vector(Some(CaseRef("items", "Revisions", Vector("type" -> "revision"))))
    to(found, "query", "revids").map(_.to.inCase) shouldBe Vector(None)
  }

  "A log id" should "feed revisiondelete's ids only in its Logging case, and not an abuse log's logid" in {
    val found = links.feeds("query+logevents", "logid")
    to(found, "revisiondelete", "ids").map(_.to.inCase) shouldBe
      Vector(Some(CaseRef("items", "Logging", Vector("type" -> "logging"))))
    targets(found) should contain(("tag", "logid"))
    targets(found) should not contain (("abusefiltercheckmatch", "logid"))
  }

  "A title" should "feed page parameters, and a category's only in the Category namespace" in {
    val found = links.feeds("compare", "fromtitle")
    to(found, "query", "titles").map(_.condition) shouldBe Vector(None)
    to(found, "query+categorymembers", "cmtitle").map(_.condition) shouldBe
      Vector(Some(LinkCondition.CategoryNamespace))
  }

  it should "feed no parameter of a title's text" in {
    val textual = ApiDocs().modules.flatMap(m =>
      m.parameters.filter(_.titleForm.contains(TitleForm.Text)).map(p => (m.path, p.wireName))
    )
    targets(links.feeds("compare", "fromtitle")).filter(textual.contains) shouldBe empty
  }

  "A global user id" should "be the one link across wikis" in {
    val found = links.feeds("query+globaluserinfo", "id")
    found should not be empty
    all(found.map(_.acrossWikis)) shouldBe true
    targets(found) should contain(("query+globalusers", "guscentralids"))
    links.all.filter(_.acrossWikis).map(_.from.key.kind).distinct shouldBe
      Vector(AnswerKind.Id(IdType.GlobalUserId))
  }

  "A field" should "give each target once, though every set has the shared keys" in {
    links.all.groupBy(_.from).foreach { (from, found) =>
      withClue(from) { targets(found).distinct shouldBe targets(found) }
    }
  }

  "fedBy" should "give the fields that feed a parameter" in {
    val found = links.fedBy("query", "revids")
    found.map(_.from.key.path) should contain allOf ("revid", "parentid", "lastrevid")
    found.map(_.from.source) should contain(AnswerSource.Module("compare"))
    all(targets(found)) shouldBe (("query", "revids"))
  }

  "A namespace" should "feed the namespace parameters" in {
    targets(links.feeds("compare", "fromns")) should contain(("query+allpages", "apnamespace"))
  }

  "feeds" should "give nothing for a key the module's answer lacks" in {
    links.feeds("compare", "nosuchkey") shouldBe empty
  }
