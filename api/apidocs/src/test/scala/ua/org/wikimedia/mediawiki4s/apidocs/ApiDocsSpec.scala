package ua.org.wikimedia.mediawiki4s.apidocs

import java.io.IOException
import java.io.InputStream

import scala.io.Source

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class ApiDocsSpec extends AnyFlatSpec with Matchers:

  private lazy val docs = ApiDocs()
  private val Bare = "bare"
  private val CategoryMembers = "query+categorymembers"
  private val Package = "ua/org/wikimedia/mediawiki4s/apidocs"

  "ApiDocs" should "find a core module, its parameter and a value's case" in {
    val m = docs.module(CategoryMembers).get
    m.className shouldBe "CategoryMembersParams"
    m.parameter("cmtype").get.enumeration.get.values.map(_.caseName) should contain("Page")
    m.parameter("cmlimit").get.maxSetter shouldBe Some("limitMax")
  }

  it should "give text in plain form" in {
    docs.module("edit").get.description.get.plain should not include "<"
  }

  it should "find a pack module by path" in {
    docs.module("wbgetentities").map(_.set) shouldBe Some("wikibase")
    docs.module("sitematrix").map(_.set) shouldBe Some("wikimedia")
  }

  it should "read a module's own facts and the set's package" in {
    val m = docs.module(CategoryMembers).get
    m.set shouldBe "core"
    m.name shouldBe "categorymembers"
    m.prefix shouldBe "cm"
    m.group shouldBe "list"
    m.generator shouldBe true
    m.dynamicParameters shouldBe false
    m.packageName shouldBe "ua.org.wikimedia.mediawiki4s.modules.generated"
    m.licenseTag shouldBe Some("GPL-2.0-or-later")
    m.licenseLink shouldBe None
    m.helpUrls should not be empty
    m.examples.map(_.query) should contain(
      "action=query&list=categorymembers&cmtitle=Category:Physics"
    )
    m.examples.flatMap(_.description).map(_.plain) should contain(
      "Get first 10 pages in Category:Physics."
    )
    m.parameters.map(_.wireName) should contain allOf ("cmtitle", "cmtype", "cmlimit")
    m.parameter("nosuch") shouldBe None
  }

  it should "read a parameter's facts" in {
    val m = docs.module(CategoryMembers).get
    val limit = m.parameter("cmlimit").get
    limit.kind shouldBe ParamKind.Limit
    limit.name shouldBe "limit"
    limit.setter shouldBe Some("limit")
    limit.role shouldBe ParamRole.Setter
    limit.argumentPosition shouldBe None
    limit.default shouldBe Some("10")
    limit.min shouldBe Some(1L)
    limit.max shouldBe Some(500L)
    limit.highMax shouldBe Some(5000L)
    limit.enumeration shouldBe None
    val namespace = m.parameter("cmnamespace").get
    namespace.kind shouldBe ParamKind.Namespace
    namespace.multi shouldBe true
    namespace.allSetter shouldBe Some("namespaceAll")
    namespace.allSpecifier shouldBe Some("*")
    namespace.lowLimit shouldBe Some(50)
    namespace.highLimit shouldBe Some(500)
    namespace.description.get.markdown should include("`cmtype=subcat`")
    val tpe = m.parameter("cmtype").get
    tpe.kind shouldBe ParamKind.Enumeration
    val enumeration = tpe.enumeration.get
    enumeration.typeName shouldBe "Type"
    enumeration.open shouldBe false
    enumeration.values.map(_.wire) shouldBe Vector("file", "page", "subcat")
    m.parameter("cmtitle").get.kind shouldBe ParamKind.Text("string")
  }

  it should "read an argument's position" in {
    val m = docs.module("edit").get
    m.parameters.filter(_.role == ParamRole.Argument).map(_.argumentPosition) shouldBe
      m.parameters.filter(_.role == ParamRole.Argument).indices.map(Some(_)).toVector
    m.parameters.filter(_.role != ParamRole.Argument).flatMap(_.argumentPosition) shouldBe empty
  }

  it should "read every module of the five sets, with a known kind for every parameter" in {
    val modules = docs.modules
    modules.map(_.set).distinct shouldBe ApiDocs.Sets
    modules.groupBy(_.set).view.mapValues(_.size).toMap shouldBe
      Map("core" -> 115, "wikibase" -> 35, "wikimedia" -> 28, "wikisource" -> 4, "assessments" -> 3)
    modules.flatMap(_.parameters).map(_.kind).collect { case ParamKind.Unknown(name) =>
      name
    } shouldBe empty
    modules
      .flatMap(_.parameters)
      .filter(_.kind == ParamKind.Enumeration)
      .flatMap(
        _.enumeration
      ) should not be empty
    modules
      .flatMap(_.parameters)
      .filter(_.kind != ParamKind.Enumeration)
      .flatMap(
        _.enumeration
      ) shouldBe empty
  }

  it should "read named info entries" in {
    val infos = docs.modules.flatMap(_.parameters).flatMap(_.info)
    infos.map(_.name) should contain("singlepageonly")
    infos.foreach(info => info.text.plain should not be empty)
  }

  it should "answer None for text of a set without help" in {
    val m = ApiDocs(Vector(Bare)).module(CategoryMembers).get
    m.set shouldBe Bare
    m.description shouldBe None
    m.licenseTag shouldBe None
    m.helpUrls shouldBe empty
    m.dynamicParameters shouldBe true
    m.examples shouldBe Vector(
      ExampleDoc("action=query&list=categorymembers&cmtitle=Category:Example", None)
    )
    m.parameters.flatMap(_.description) shouldBe empty
    m.parameters.flatMap(_.info) shouldBe empty
    m.parameter("cmtype").get.enumeration.get.values.flatMap(_.description) shouldBe empty
  }

  it should "read the facts a test set gives" in {
    val m = ApiDocs(Vector(Bare)).module(CategoryMembers).get
    val title = m.parameter("cmtitle").get
    title.role shouldBe ParamRole.Argument
    title.argumentPosition shouldBe Some(0)
    title.required shouldBe true
    title.maxBytes shouldBe Some(255)
    title.maxChars shouldBe Some(128)
    val tpe = m.parameter("cmtype").get
    tpe.deprecated shouldBe true
    tpe.submodules shouldBe true
    tpe.submoduleParamPrefix shouldBe Some("g")
    tpe.enumeration shouldBe Some(
      EnumDoc(
        "Type",
        true,
        Vector(ValueDoc("page", "Page", false, None), ValueDoc("subcat", "Subcat", true, None)),
        Vector("hidden")
      )
    )
    val weight = m.parameter("cmweight").get
    weight.kind shouldBe ParamKind.Unknown("frobnicate")
    weight.sensitive shouldBe true
    weight.templateVars shouldBe Vector("slot")
    weight.min shouldBe Some(-9007199254740992L)
  }

  it should "take a module from the first set in the order given that has it" in {
    ApiDocs(Vector(Bare, "core")).module(CategoryMembers).map(_.set) shouldBe Some(Bare)
    ApiDocs(Vector("core", Bare)).module(CategoryMembers).map(_.set) shouldBe Some("core")
    ApiDocs(Vector(Bare, "core")).modules.map(_.set).distinct shouldBe Vector(Bare, "core")
  }

  it should "read nothing at construction and a set only when it is needed" in {
    val docs = ApiDocs(Vector(Bare, "nosuchset"))
    docs.module(CategoryMembers).map(_.set) shouldBe Some(Bare)
    val error = the[IllegalArgumentException] thrownBy docs.modules
    error.getMessage should include("nosuchset")
    (the[IllegalArgumentException] thrownBy docs.module("edit")).getMessage should include(
      "nosuchset"
    )
  }

  it should "refuse a resource that names another set" in {
    val error = the[IllegalArgumentException] thrownBy ApiDocs(Vector("mislabelled")).modules
    error.getMessage should include("mislabelled")
  }

  it should "read the session's role" in {
    docs.module("edit").flatMap(_.parameter("token")).map(_.role) shouldBe Some(ParamRole.Session)
  }

  it should "refuse a role of unknown name, naming it, the parameter and the module" in {
    val text = Source.fromResource(s"$Package/$Bare/docs.json", getClass.getClassLoader).mkString
    val json = ujson.read(text)
    val module = json("modules").arr.find(_("path").str == CategoryMembers).get
    module("parameters").arr.find(_("wireName").str == "cmtype").get("role") = "builder"
    val error = the[IllegalArgumentException] thrownBy DocsReader.resource(Bare, json)
    error.getMessage should include("builder")
    error.getMessage should include("cmtype")
    error.getMessage should include(CategoryMembers)
  }

  it should "read a parameter's id type, null as none, and refuse an unknown one naming it" in {
    val text = Source.fromResource(s"$Package/$Bare/docs.json", getClass.getClassLoader).mkString
    def withIdType(value: ujson.Value): ujson.Value =
      val json = ujson.read(text)
      val module = json("modules").arr.find(_("path").str == CategoryMembers).get
      module("parameters").arr.find(_("wireName").str == "cmweight").get("idType") = value
      json
    def idTypeOf(json: ujson.Value): Option[IdType] =
      DocsReader
        .resource(Bare, json)
        .find(_.path == CategoryMembers)
        .flatMap(_.parameters.find(_.wireName == "cmweight"))
        .flatMap(_.idType)
    idTypeOf(withIdType(ujson.Str("RevisionId"))) shouldBe Some(IdType.RevisionId)
    idTypeOf(withIdType(ujson.Str("BlockId"))) shouldBe Some(IdType.BlockId)
    idTypeOf(withIdType(ujson.Null)) shouldBe None
    val error = the[IllegalArgumentException] thrownBy DocsReader.resource(
      Bare,
      withIdType(ujson.Str("Rev"))
    )
    error.getMessage should include("Rev")
    error.getMessage should include("cmweight")
  }

  it should "read a parameter's user types, absent as none, and refuse an unknown one naming it" in {
    val text = Source.fromResource(s"$Package/$Bare/docs.json", getClass.getClassLoader).mkString
    def withUserTypes(value: Option[ujson.Value]): ujson.Value =
      val json = ujson.read(text)
      val module = json("modules").arr.find(_("path").str == CategoryMembers).get
      val param = module("parameters").arr.find(_("wireName").str == "cmweight").get.obj
      value.fold(param.remove("userTypes"))(v => param.put("userTypes", v))
      json
    def userTypesOf(json: ujson.Value): Option[Vector[UserType]] =
      DocsReader
        .resource(Bare, json)
        .find(_.path == CategoryMembers)
        .flatMap(_.parameters.find(_.wireName == "cmweight"))
        .map(_.userTypes)
    userTypesOf(withUserTypes(Some(ujson.Arr("name", "cidr", "id")))) shouldBe
      Some(Vector(UserType.Name, UserType.Cidr, UserType.Id))
    userTypesOf(withUserTypes(None)) shouldBe Some(Vector.empty)
    val error = the[IllegalArgumentException] thrownBy DocsReader.resource(
      Bare,
      withUserTypes(Some(ujson.Arr("name", "robot")))
    )
    error.getMessage should include("robot")
    error.getMessage should include("cmweight")
  }

  it should "read a parameter's title form, absent as none, and refuse an unknown one naming it" in {
    val text = Source.fromResource(s"$Package/$Bare/docs.json", getClass.getClassLoader).mkString
    def withTitleForm(value: Option[ujson.Value]): ujson.Value =
      val json = ujson.read(text)
      val module = json("modules").arr.find(_("path").str == CategoryMembers).get
      val param = module("parameters").arr.find(_("wireName").str == "cmweight").get.obj
      value.fold(param.remove("titleForm"))(v => param.put("titleForm", v))
      json
    def titleFormOf(json: ujson.Value): Option[TitleForm] =
      DocsReader
        .resource(Bare, json)
        .find(_.path == CategoryMembers)
        .flatMap(_.parameters.find(_.wireName == "cmweight"))
        .flatMap(_.titleForm)
    titleFormOf(withTitleForm(Some(ujson.Str("file-name")))) shouldBe Some(TitleForm.FileName)
    titleFormOf(withTitleForm(Some(ujson.Null))) shouldBe None
    titleFormOf(withTitleForm(None)) shouldBe None
    val error = the[IllegalArgumentException] thrownBy DocsReader.resource(
      Bare,
      withTitleForm(Some(ujson.Str("pages")))
    )
    error.getMessage should include("pages")
    error.getMessage should include("cmweight")
  }

  it should "read the title forms the generator gives the core set" in {
    docs
      .module("query+categorymembers")
      .flatMap(_.parameter("cmtitle"))
      .flatMap(_.titleForm) shouldBe
      Some(TitleForm.CategoryTitle)
    docs.module("query").flatMap(_.parameter("titles")).flatMap(_.titleForm) shouldBe
      Some(TitleForm.Page)
    docs.module("query+allpages").flatMap(_.parameter("apfrom")).flatMap(_.titleForm) shouldBe
      Some(TitleForm.Text)
    docs.module("query").flatMap(_.parameter("pageids")).flatMap(_.titleForm) shouldBe None
  }

  it should "read the user types the generator gives the core set" in {
    docs.module("query+blocks").flatMap(_.parameter("bkusers")).map(_.userTypes) shouldBe
      Some(Vector(UserType.Name, UserType.Ip, UserType.Temp, UserType.Cidr))
    docs.module("query").flatMap(_.parameter("titles")).map(_.userTypes) shouldBe
      Some(Vector.empty)
  }

  it should "read the id types the generator gives the core set" in {
    docs.module("query").flatMap(_.parameter("pageids")).flatMap(_.idType) shouldBe
      Some(IdType.PageId)
    docs.module("query+revisions").flatMap(_.parameter("rvstartid")).flatMap(_.idType) shouldBe
      Some(IdType.RevisionId)
    docs.module("query").flatMap(_.parameter("titles")).flatMap(_.idType) shouldBe None
  }

  it should "read a module's answer keys and the keys of every answer" in {
    val core = ApiDocs(Vector("core"))
    core.module("compare").get.answerKeys should contain allOf (
      AnswerKey("fromrevid", AnswerKind.Id(IdType.RevisionId)),
      AnswerKey("fromtitle", AnswerKind.PageTitle)
    )
    val shared = Vector("lastrevid", "logid", "ns", "pageid", "parentid", "revid", "userid")
    core.sharedAnswerKeys.map(_.path) shouldBe shared
    ApiDocs().sharedAnswerKeys.map(_.path) shouldBe shared
  }

  it should "read an account's name and whoever did something as kinds of their own" in {
    AnswerKind.of("UserName") shouldBe AnswerKind.UserName
    AnswerKind.of("Actor") shouldBe AnswerKind.Actor
    docs.module("query+users").get.answerKeys should contain(
      AnswerKey("name", AnswerKind.UserName)
    )
    docs.module("query+recentchanges").get.answerKeys should contain(
      AnswerKey("user", AnswerKind.Actor)
    )
  }

  it should "read a resource without answer keys as none" in {
    val text = Source.fromResource(s"$Package/$Bare/docs.json", getClass.getClassLoader).mkString
    val read = DocsReader.set(Bare, ujson.read(text))
    read.modules.flatMap(_.answerKeys) shouldBe empty
    read.sharedAnswerKeys shouldBe empty
  }

  it should "refuse an answer key of unknown kind, naming it" in {
    val text = Source.fromResource(s"$Package/$Bare/docs.json", getClass.getClassLoader).mkString
    val json = ujson.read(text)
    val module = json("modules").arr.find(_("path").str == CategoryMembers).get
    module("answerKeys") = ujson.Arr(ujson.Obj("kind" -> "Nonsense", "path" -> "x"))
    val error = the[IllegalArgumentException] thrownBy DocsReader.resource(Bare, json)
    error.getMessage should include("Nonsense")
    error.getMessage should include(CategoryMembers)
  }

  it should "refuse a resource whose stream fails, naming the set" in {
    val failing = new InputStream:
      override def read(): Int = throw IOException("the disk is gone")
    val error = the[IllegalArgumentException] thrownBy ApiDocs.read("broken", _ => Some(failing))
    error.getMessage should include("broken")
    error.getCause shouldBe an[IOException]
  }

  it should "answer None for a module no set has" in {
    docs.module("nosuchmodule") shouldBe None
  }

  it should "refuse a set name that is a path" in {
    val error = the[IllegalArgumentException] thrownBy ApiDocs(Vector("../apidocs/core")).modules
    error.getMessage should include("../apidocs/core")
  }

  /** The bare resource, with `cmtype` and `cmweight` of `query+categorymembers` the members of an
    * own sum `kind` and of a recorded group, changed by `change` before it is read.
    */
  private def withGroups(change: ujson.Obj => Unit): ujson.Value =
    val text = Source.fromResource(s"$Package/$Bare/docs.json", getClass.getClassLoader).mkString
    val json = ujson.read(text)
    val module = json("modules").arr.collectFirst {
      case found: ujson.Obj if found("path").str == CategoryMembers => found
    }.get
    module("groups") = ujson.Arr(
      ujson.Obj(
        "check" -> "max",
        "members" -> ujson.Arr("cmtype", "cmweight"),
        "recorded" -> true,
        "sum" -> 0,
        "trigger" -> ujson.Null
      ),
      ujson.Obj(
        "check" -> "conflict",
        "members" -> ujson.Arr("cmweight"),
        "recorded" -> false,
        "sum" -> ujson.Null,
        "trigger" -> "cmtitle"
      )
    )
    module("sums") = ujson.Arr(
      ujson.Obj(
        "argumentPosition" -> ujson.Null,
        "cases" -> ujson.Arr(
          ujson.Obj(
            "name" -> "Typed",
            "sends" -> ujson.Arr(
              ujson.Obj("value" -> "page", "wire" -> "cmtype"),
              ujson.Obj(
                "encoding" -> "yyyyMMddHHmmss",
                "field" -> "weight",
                "kind" -> "Instant",
                "optional" -> true,
                "wire" -> "cmweight"
              )
            )
          ),
          ujson.Obj(
            "name" -> "Heavy",
            "sends" -> ujson.Arr(ujson.Obj("flag" -> true, "wire" -> "cmweight"))
          ),
          ujson.Obj(
            "name" -> "Page",
            "sends" -> ujson.Arr(
              ujson.Obj("members" -> ujson.Arr("cmtype", "cmweight"), "type" -> "PageRef")
            )
          )
        ),
        "setter" -> "kind",
        "type" -> "CategorymembersParams.Kind"
      )
    )
    module("parameters").arr.filter(p => Set("cmtype", "cmweight")(p("wireName").str)).foreach {
      p =>
        p("role") = "member"
        p("setter") = ujson.Null
        p("groups") = if p("wireName").str == "cmtype" then ujson.Arr(0) else ujson.Arr(0, 1)
    }
    change(module)
    json

  private def categoryMembers(json: ujson.Value): ModuleDoc =
    DocsReader.resource(Bare, json).find(_.path == CategoryMembers).get

  "A module's groups" should "be read back with their sums" in {
    val m = categoryMembers(withGroups(_ => ()))
    m.groups shouldBe Vector(
      GroupDoc(GroupCheck.Max, Vector("cmtype", "cmweight"), None, recorded = true, Some(0)),
      GroupDoc(GroupCheck.Conflict, Vector("cmweight"), Some("cmtitle"), recorded = false, None)
    )
    m.sums shouldBe Vector(
      SumDoc(
        "kind",
        None,
        "CategorymembersParams.Kind",
        Vector(
          CaseDoc(
            "Typed",
            Vector(
              SendDoc.Fixed("cmtype", "page"),
              SendDoc.Field("cmweight", "weight", true, Some("Instant"), Some("yyyyMMddHHmmss"))
            )
          ),
          CaseDoc("Heavy", Vector(SendDoc.Flag("cmweight"))),
          CaseDoc("Page", Vector(SendDoc.Nested("PageRef", Vector("cmtype", "cmweight"))))
        )
      )
    )
    val weight = m.parameter("cmweight").get
    weight.role shouldBe ParamRole.Member
    weight.setter shouldBe None
    weight.groups shouldBe Vector(0, 1)
    m.parameter("cmtitle").get.setter shouldBe Some("title")
    m.parameter("cmtitle").get.groups shouldBe Vector.empty
  }

  they should "be none when the keys are absent" in {
    val m = categoryMembers(withGroups { module =>
      module.value.remove("groups")
      module.value.remove("sums")
      module("parameters").arr.foreach(_.obj.remove("groups"))
    })
    m.groups shouldBe Vector.empty
    m.sums shouldBe Vector.empty
    m.parameters.map(_.groups).distinct shouldBe Vector(Vector.empty)
  }

  they should "fail on an unknown check, role or send, naming the module and the name" in {
    def failure(change: ujson.Obj => Unit) =
      (the[IllegalArgumentException] thrownBy DocsReader.resource(
        Bare,
        withGroups(change)
      )).getMessage
    val check = failure(m => m("groups")(0)("check") = "most")
    check should include("most")
    check should include(CategoryMembers)
    val role = failure(m => m("parameters")(1)("role") = "part")
    role should include("part")
    role should include(CategoryMembers)
    val send = failure(m => m("sums")(0)("cases")(1)("sends")(0) = ujson.Obj("wire" -> "cmweight"))
    send should include("a send of unknown form")
    send should include(CategoryMembers)
    val sum = failure(m => m("groups")(0)("sum") = 3)
    sum should include("no sum 3")
  }

  "Owner" should "hash by the module's set and path, its prefix and selector, not its whole docs" in {
    val module = docs.module(CategoryMembers).get
    val shorn = module.copy(description = None, examples = Vector.empty, parameters = Vector.empty)
    val owner = Owner(module, "g", Some("generator"))
    Owner(shorn, "g", Some("generator")).hashCode shouldBe owner.hashCode
    Owner(shorn, "g", Some("generator")) should not equal owner
    Owner(module, "g", Some("generator")) shouldBe owner
    Vector(owner, Owner(module, "g", Some("generator"))).distinct shouldBe Vector(owner)
  }
