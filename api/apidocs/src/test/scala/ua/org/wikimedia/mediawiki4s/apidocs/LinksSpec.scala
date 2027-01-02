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

  "A field of another wiki" should "feed nothing" in {
    links.feeds("query+globaluserinfo", "merged[].id") shouldBe empty
    links.feeds("query+langlinks", "title") shouldBe empty
    links.feeds("query+globalusage", "title") shouldBe empty
    links.feeds("query+globaluserinfo", "id") should not be empty
  }

  it should "be a parsed text's link to another wiki too" in {
    for key <- Vector("langlinks[].title", "iwlinks[].title") do
      withClue(key) {
        links.feeds("parse", key) shouldBe empty
        links.otherWiki("parse", key) shouldBe true
      }
  }

  it should "each name a key of the docs" in {
    val keys = ApiDocs().modules.flatMap(m => m.answerKeys.map(key => m.path -> key.path)).toSet
    Links.OtherWiki.filterNot(keys) shouldBe empty
  }

  /** The links of one answer's key to one parameter. */
  private def between(source: String, key: String, module: String, wire: String): Vector[Link] =
    links
      .fedBy(module, wire)
      .filter(l => l.from.source == AnswerSource.Module(source) && l.from.key.path == key)

  "A user" should "feed a parameter that takes every form without a condition" in {
    between("query+recentchanges", "user", "query+usercontribs", "ucuser")
      .map(_.condition) shouldBe Vector(None)
    between("query+users", "name", "query+usercontribs", "ucuser")
      .map(_.condition) shouldBe Vector(None)
  }

  it should "feed one that takes some forms on that condition, an account's name always" in {
    import UserType.{Ip, Name, Temp}
    def condition(source: String, key: String, module: String, wire: String) =
      between(source, key, module, wire).map(_.condition)
    val changes = "query+recentchanges"
    condition(changes, "user", "userrights", "user") shouldBe
      Vector(Some(LinkCondition.UserForms(Set(Name))))
    condition("query+users", "name", "userrights", "user") shouldBe Vector(None)
    condition(changes, "user", "query+users", "ususers") shouldBe
      Vector(Some(LinkCondition.UserForms(Set(Name, Temp))))
    condition(changes, "user", "query+abuselog", "afluser") shouldBe
      Vector(Some(LinkCondition.ValidUserForms(Set(Name, Temp, Ip))))
    withClue("an account's name may be one that the filter is left out for")(
      condition("query+allusers", "name", "query+abuselog", "afluser") shouldBe
        Vector(Some(LinkCondition.ValidUserForms(Set(Name, Temp, Ip))))
    )
    withClue("a range is no actor's form")(
      condition(changes, "user", "query+blocks", "bkusers") shouldBe
        Vector(Some(LinkCondition.UserForms(Set(Name, Ip, Temp))))
    )
  }

  it should "feed no title and no id, nor they a user" in {
    val users = Set(AnswerKind.UserName, AnswerKind.Actor)
    val parameters =
      ApiDocs().modules.flatMap(m => m.parameters.map(p => (m.path, p.wireName) -> p)).toMap
    def takesUser(link: Link) =
      val at = (link.to.module, link.to.wireName)
      parameters(at).userTypes.nonEmpty || Links.UserStrings.contains(at)
    links.all.filter(link => users(link.from.key.kind) != takesUser(link)) shouldBe empty
    links.all.count(takesUser) should be > 0
  }

  it should "feed every parameter of the docs that takes a user" in {
    val typed = ApiDocs().modules.flatMap(m =>
      m.parameters.filter(_.userTypes.nonEmpty).map(p => (m.path, p.wireName))
    )
    val fed = targets(links.feeds("query+recentchanges", "user")).toSet
    (typed ++ Links.UserStrings.keys).filterNot(fed) shouldBe empty
  }

  "The strings that take a user" should "be parameters of the docs of type string" in {
    val docs = ApiDocs()
    for (module, wire) <- Links.UserStrings.keys do
      withClue(s"$module $wire") {
        docs.module(module).flatMap(_.parameter(wire)).map(p => (p.kind, p.userTypes)) shouldBe
          Some((ParamKind.Text("string"), Vector.empty))
      }
  }

  "A file's name" should "feed no page's title, and a file's title only with its prefix added" in {
    val found = links.feeds("query+pageimages", "pageimage")
    targets(found) should not contain (("delete", "title"))
    to(found, "query+images", "imimages").map(_.condition) shouldBe
      Vector(Some(LinkCondition.WithPrefix))
    to(found, "upload", "filename").map(_.condition) shouldBe Vector(None)
  }

  "A file's title" should "feed a file's name only without its prefix" in {
    to(links.feeds("query+imageinfo", "canonicaltitle"), "upload", "filename").map(
      _.condition
    ) shouldBe Vector(Some(LinkCondition.WithoutPrefix))
  }

  "A page's title" should "feed a file's name only in the File namespace, without the prefix" in {
    to(links.feeds("compare", "fromtitle"), "upload", "filename").map(_.condition) shouldBe
      Vector(Some(LinkCondition.FileNamespaceWithoutPrefix))
  }

  /** A module of hand-made docs, over the facts of a real one. */
  private lazy val base = ApiDocs(Vector("core")).module("tag").get
  private lazy val integer = base.parameter("rcid").get.copy(idType = None, titleForm = None)

  private def sample(
      path: String,
      parameters: Vector[ParamDoc] = Vector.empty,
      sums: Vector[SumDoc] = Vector.empty,
      keys: Vector[AnswerKey] = Vector.empty
  ): ModuleDoc =
    base.copy(
      path = path,
      parameters = parameters,
      groups = Vector.empty,
      sums = sums,
      answerKeys = keys
    )

  private def revisions(name: String, value: String) = CaseDoc(
    name,
    Vector(
      SendDoc.Fixed("type", value),
      SendDoc.Field("ids", "ids", false, Some("RevisionId"), None)
    )
  )

  "A parameter a sum's cases send" should "be named once with each case, not on its own too" in {
    val target = sample(
      "target",
      parameters = Vector(integer.copy(wireName = "ids", idType = Some(IdType.RevisionId))),
      sums = Vector(SumDoc("items", None, "T", Vector(revisions("A", "a"), revisions("B", "b"))))
    )
    val source =
      sample("source", keys = Vector(AnswerKey("revid", AnswerKind.Id(IdType.RevisionId))))
    new Links(Vector(source, target), Vector.empty)
      .feeds("source", "revid")
      .map(_.to.inCase) shouldBe
      Vector(
        Some(CaseRef("items", "A", Vector("type" -> "a"))),
        Some(CaseRef("items", "B", Vector("type" -> "b")))
      )
  }

  "A title's text" should "feed a parameter of a title's text in the namespace the request names" in {
    val target = sample(
      "target",
      parameters = Vector(
        integer.copy(wireName = "from", titleForm = Some(TitleForm.Text)),
        integer.copy(wireName = "title", titleForm = Some(TitleForm.Page))
      )
    )
    val source = sample("source", keys = Vector(AnswerKey("text", AnswerKind.TitleText)))
    val found = new Links(Vector(source, target), Vector.empty).feeds("source", "text")
    found.map(link => (link.to.wireName, link.condition)) shouldBe
      Vector("from" -> Some(LinkCondition.RequestNamespace))
  }

  it should "link the titles of the common first steps to the page set's titles" in {
    for module <- Vector(
        "query+allpages",
        "query+categorymembers",
        "query+embeddedin",
        "query+allimages"
      )
    do
      links.feeds(module, "title").map(link => (link.to.module, link.to.wireName)) should
        contain("query" -> "titles")
  }

  it should "link the titles of a page's links to the page set's titles" in {
    targets(links.feeds("query+links", "title")) should contain(("query", "titles"))
  }

  it should "link querypage's titles to the page set's titles" in {
    targets(links.feeds("query+querypage", "results[].title")) should contain(("query", "titles"))
  }

  it should "say which fields name a thing of another wiki" in {
    links.otherWiki("query+globaluserinfo", "merged[].id") shouldBe true
    links.otherWiki("query+recentchanges", "revid") shouldBe false
  }
