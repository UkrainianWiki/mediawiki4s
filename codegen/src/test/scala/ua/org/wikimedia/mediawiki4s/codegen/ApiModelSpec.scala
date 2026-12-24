package ua.org.wikimedia.mediawiki4s.codegen

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import TestModules.{action, listModule, module, param, sample}

class ApiModelSpec extends AnyFlatSpec with Matchers:

  private val open = OpenEnums.load()

  private def model(path: String): ApiModule = ApiModel.module(module(path), open)

  "An id parameter" should "carry the kind id-params.tsv gives it, the others none" in {
    val ids = IdParams.parse("query+samples\tpageid\tPageId\n")
    val typed = ApiModel.module(module("query+samples"), open, ids, None).parameters
    typed.find(_.name == "pageid").flatMap(_.idKind) shouldBe Some(IdKind.Page)
    typed.filter(_.name != "pageid").flatMap(_.idKind) shouldBe empty
    model("query+samples").parameters.flatMap(_.idKind) shouldBe empty
  }

  "A title parameter" should "carry the form title-params.tsv gives it, the others none" in {
    val titles = TitleParams.parse("query+samples\ttitle\tcategory-title\n")
    val typed = ApiModel.module(module("query+samples"), open, IdParams.Empty, titles, None)
    typed.parameters.find(_.name == "title").flatMap(_.titleForm) shouldBe
      Some(TitleForm.CategoryTitle)
    typed.parameters.filter(_.name != "title").flatMap(_.titleForm) shouldBe empty
  }

  it should "refuse a line on a parameter that is not a string or a title" in {
    val titles = TitleParams.parse("query+samples\tpageid\tpage\n")
    val e = the[GenerationError] thrownBy
      ApiModel.module(module("query+samples"), open, IdParams.Empty, titles, None)
    e.getMessage should (include("query+samples") and include("pageid") and include("integer"))
  }

  "A user parameter" should "carry the forms its subtypes name, and the others none" in {
    val samples = model("query+samples")
    samples.parameters.find(_.name == "user").map(_.userForms) shouldBe
      Some(Vector(UserForm.Name, UserForm.Ip))
    samples.parameters.filter(_.name != "user").flatMap(_.userForms) shouldBe empty
  }

  it should "refuse a subtype the generator does not know, naming the module and the parameter" in {
    val robot = param(1, "user", "user").copy(subtypes = Vector("name", "robot"))
    val e = intercept[GenerationError](ApiModel.module(listModule("x", robot), open))
    e.getMessage should (include("query+x") and include("\"user\"") and include("\"robot\""))
  }

  private def p(m: ApiModule, name: String): ApiParam =
    m.allParameters.find(_.name == name).getOrElse(fail(s"no parameter $name"))

  private def values(wires: String*): Vector[ApiValue] = wires.toVector.map(ApiValue(_, false))

  "module" should "carry the module's identity and flags" in {
    val samples = model("query+samples")
    samples.path shouldBe "query+samples"
    samples.name shouldBe "samples"
    samples.prefix shouldBe "sm"
    samples.group shouldBe ApiGroup.List
    samples.source shouldBe Some("MediaWiki")
    samples.generator shouldBe true
    samples.mustBePosted shouldBe false
    samples.readRights shouldBe true
    samples.writeRights shouldBe false
    samples.deprecated shouldBe false
    samples.dynamicParameters shouldBe false
    samples.tokenType shouldBe None
    samples.warnings shouldBe empty

    val edit = model("sampleedit")
    edit.group shouldBe ApiGroup.Action
    edit.mustBePosted shouldBe true
    edit.writeRights shouldBe true
    edit.tokenType shouldBe Some("csrf")

    model("query+oldlist").deprecated shouldBe true
    model("query").group shouldBe ApiGroup.Action
    model("main").group shouldBe ApiGroup.Main
    ApiModel.module(module("json"), open).group shouldBe ApiGroup.Other("format")
  }

  it should "read the module's help into the model when it is given" in {
    val samples = ApiModel.module(module("query+samples"), open, sample.help.get("query+samples"))
    samples.description.map(_.blocks.size) shouldBe Some(5)
    samples.helpUrls shouldBe Vector("https://www.mediawiki.org/wiki/API:Samples")
    samples.examples shouldBe Vector(
      ApiExample("action=query&list=samples&smlimit=10", Some(HelpText.parse("List ten samples."))),
      ApiExample(
        "action=query&list=samples&smnamespace=0&smtitle=Example",
        Some(HelpText.parse("List the samples of the main namespace from a title."))
      )
    )
    samples.licenseTag shouldBe Some("GPL-2.0-or-later")
    samples.licenseLink shouldBe
      Some("https://www.mediawiki.org/wiki/Special:Version/License/MediaWiki")
    val prop = p(samples, "prop")
    prop.description shouldBe Some(HelpText.parse("Which properties to get:"))
    prop.info shouldBe
      Vector(ApiInfo("singlepageonly", HelpText.parse("May only be used with a single page.")))
    prop.valueText.keySet shouldBe Set("ids", "title")
    prop.valueText("ids") shouldBe HelpText.parse("Only the id.")
    p(samples, "pageid").description shouldBe None
    val edit = ApiModel.module(module("sampleedit"), open, sample.help.get("sampleedit"))
    p(edit, "expiry").info.map(_.text) shouldBe Vector(
      HelpText.parse("A first note."),
      HelpText.parse("A second note.")
    )
  }

  it should "refuse help that names a parameter twice or leaves one out, naming its file" in {
    val help = sample.help("query+samples")
    val prop = help.parameters.find((name, _) => name == "prop").get
    val twice = intercept[GenerationError] {
      ApiModel.module(
        module("query+samples"),
        open,
        Some(help.copy(parameters = help.parameters :+ prop))
      )
    }
    twice.getMessage should (include("help/query+samples.json") and
      include("parameter \"prop\" more than once"))
    val without = help.copy(parameters = help.parameters.filter((name, _) => name != "prop"))
    val left = intercept[GenerationError] {
      ApiModel.module(module("query+samples"), open, Some(without))
    }
    left.getMessage should (include("help/query+samples.json") and
      include("leaves out parameter \"prop\""))
  }

  it should "give a module without help no text" in {
    val samples = model("query+samples")
    (samples.description, samples.helpUrls, samples.examples) shouldBe
      (None, Vector.empty, Vector.empty)
    (samples.licenseTag, samples.licenseLink) shouldBe (None, None)
    samples.allParameters.foreach { param =>
      (param.description, param.info, param.valueText) shouldBe (None, Vector.empty, Map.empty)
    }
    ApiModel.module(module("query+samples"), open, None) shouldBe samples
  }

  it should "keep parameters in index order, plain ones apart from templated ones" in {
    val samples = model("query+samples")
    samples.parameters.map(_.name) shouldBe Vector(
      "title",
      "pageid",
      "namespace",
      "type",
      "limit",
      "start",
      "export",
      "show",
      "format",
      "contentmodel",
      "tags",
      "offset-dir",
      "wait",
      "user",
      "oldkey",
      "prop"
    )
    samples.templated.map(_.name) shouldBe Vector("contentformat-{slot}")
    samples.allParameters.map(_.index) shouldBe (1 to 17).toVector
  }

  it should "give each parameter its kind and its wire name" in {
    val samples = model("query+samples")
    p(samples, "title").kind shouldBe ParamKind.Text("string")
    p(samples, "title").wireName shouldBe "smtitle"
    p(samples, "pageid").kind shouldBe ParamKind.Integer
    p(samples, "namespace").kind shouldBe ParamKind.Namespace
    p(samples, "limit").kind shouldBe ParamKind.Limit
    p(samples, "start").kind shouldBe ParamKind.Timestamp
    p(samples, "export").kind shouldBe ParamKind.Bool
    p(samples, "wait").kind shouldBe ParamKind.Text("string")
    p(samples, "user").kind shouldBe ParamKind.Text("user")
    p(samples, "offset-dir").wireName shouldBe "smoffset-dir"

    val edit = model("sampleedit")
    p(edit, "text").kind shouldBe ParamKind.Text("text")
    p(edit, "ids").kind shouldBe ParamKind.Integer
    p(edit, "file").kind shouldBe ParamKind.Upload
    p(edit, "password").kind shouldBe ParamKind.Text("password")
    p(edit, "expiry").kind shouldBe ParamKind.Expiry
    p(edit, "token").kind shouldBe ParamKind.Text("string")
    p(edit, "token").wireName shouldBe "token"
  }

  it should "name the paraminfo type of every kind" in {
    val samples = model("query+samples")
    samples.allParameters.map(x => x.name -> x.typeName).toMap should contain allOf (
      "title" -> "string",
      "pageid" -> "integer",
      "namespace" -> "namespace",
      "type" -> "enum",
      "limit" -> "limit",
      "start" -> "timestamp",
      "export" -> "boolean",
      "user" -> "user",
      "contentformat-{slot}" -> "enum"
    )
    p(model("sampleedit"), "file").typeName shouldBe "upload"
    p(model("sampleedit"), "expiry").typeName shouldBe "expiry"
  }

  it should "list enumeration values in the server's order without internal values" in {
    val samples = model("query+samples")
    p(samples, "format").kind shouldBe ParamKind.Enumeration(
      Vector(
        ApiValue("", false),
        ApiValue("0.10", false),
        ApiValue("none", false),
        ApiValue("old", true),
        ApiValue("text/x-wiki", false),
        ApiValue("vector", false)
      ),
      Openness.Closed
    )
    p(samples, "show").kind shouldBe ParamKind.Enumeration(
      values("!minor", "minor"),
      Openness.Closed
    )
    p(samples, "type").kind shouldBe ParamKind.Enumeration(values("file", "page"), Openness.Closed)
    p(samples, "offset-dir").kind shouldBe
      ParamKind.Enumeration(values("fwd", "rev"), Openness.Closed)

    val main = model("main")
    p(main, "action").kind shouldBe
      ParamKind.Enumeration(values("query", "sampleedit"), Openness.BySubmodules)
    p(main, "assert").kind shouldBe
      ParamKind.Enumeration(values("anon", "bot", "user"), Openness.Closed)
  }

  it should "open an enumeration by the list, by submodule selection and when no value is left" in {
    val samples = model("query+samples")
    p(samples, "contentmodel").kind shouldBe
      ParamKind.Enumeration(values("other", "wikitext"), Openness.ByList)
    p(samples, "contentformat-{slot}").kind shouldBe
      ParamKind.Enumeration(values("text/x-wiki"), Openness.ByList)
    p(samples, "tags").kind shouldBe ParamKind.Enumeration(Vector.empty, Openness.ByList)
    p(model("query"), "list").kind shouldBe ParamKind.Enumeration(
      Vector(ApiValue("oldlist", true), ApiValue("samples", false)),
      Openness.BySubmodules
    )

    val bare = ApiModel.module(
      action("bare", param(1, "kind", "enum", Vector("x")).copy(internalValues = Set("x"))),
      open
    )
    p(bare, "kind").kind shouldBe ParamKind.Enumeration(Vector.empty, Openness.WithoutValues)
    Openness.Closed.isOpen shouldBe false
    Seq(Openness.ByList, Openness.BySubmodules, Openness.WithoutValues).forall(_.isOpen) shouldBe
      true
  }

  it should "carry limits, sizes, subtypes, the all specifier, defaults and flags" in {
    val samples = model("query+samples")
    val limit = p(samples, "limit")
    (limit.min, limit.max, limit.highMax, limit.default) shouldBe
      (Some(1L), Some(500L), Some(5000L), Some("10"))
    val namespace = p(samples, "namespace")
    (namespace.lowLimit, namespace.highLimit, namespace.allSpecifier, namespace.multi) shouldBe
      (Some(50), Some(500), Some("*"), true)
    p(samples, "title").maxBytes shouldBe Some(255)
    p(samples, "title").maxChars shouldBe None
    p(samples, "user").subtypes shouldBe Vector("name", "ip")
    p(samples, "type").default shouldBe Some("page|file")
    p(samples, "oldkey").deprecated shouldBe true
    p(samples, "title").deprecated shouldBe false
    p(model("main"), "action").selectsSubmodules shouldBe true

    val templated = p(samples, "contentformat-{slot}")
    templated.templated shouldBe true
    templated.templateVars shouldBe Vector("slot")
    templated.wireName shouldBe "smcontentformat-{slot}"
    p(samples, "title").templated shouldBe false

    val edit = model("sampleedit")
    p(edit, "password").sensitive shouldBe true
    p(edit, "token").sensitive shouldBe true
    p(edit, "token").tokenType shouldBe Some("csrf")
    p(edit, "text").sensitive shouldBe false
    p(edit, "ids").multi shouldBe true
    p(edit, "text").required shouldBe true
  }

  it should "split required arguments, optional setters and the token the session fills" in {
    val edit = model("sampleedit")
    edit.allParameters.map(x => x.name -> x.role) shouldBe Vector(
      "text" -> ParamRole.RequiredArgument,
      "ids" -> ParamRole.RequiredArgument,
      "file" -> ParamRole.OptionalSetter,
      "password" -> ParamRole.OptionalSetter,
      "expiry" -> ParamRole.OptionalSetter,
      "token" -> ParamRole.FilledBySession
    )
    model("query+samples").allParameters.map(_.role).distinct shouldBe
      Vector(ParamRole.OptionalSetter)
  }

  it should "keep a required flag, limit, upload and templated parameter optional" in {
    val m = ApiModel.module(
      action(
        "strict",
        param(1, "flag", "boolean").copy(required = true),
        param(2, "limit", "limit").copy(required = true),
        param(3, "file", "upload").copy(required = true),
        param(4, "text-{slot}", "text").copy(required = true),
        param(5, "summary", "string").copy(required = true)
      ),
      open
    )
    m.allParameters.map(x => x.name -> x.role) shouldBe Vector(
      "flag" -> ParamRole.OptionalSetter,
      "limit" -> ParamRole.OptionalSetter,
      "file" -> ParamRole.OptionalSetter,
      "summary" -> ParamRole.RequiredArgument,
      "text-{slot}" -> ParamRole.OptionalSetter
    )
  }

  it should "leave a required token without a token type to the caller" in {
    val check = ApiModel.module(
      action(
        "checktoken",
        param(1, "type", "enum", Vector("csrf", "watch")).copy(required = true),
        param(2, "token").copy(required = true, sensitive = true),
        param(3, "maxtokenage", "integer")
      ),
      open
    )
    p(check, "token").role shouldBe ParamRole.RequiredArgument
    p(check, "type").role shouldBe ParamRole.RequiredArgument
    check.tokenType shouldBe None
  }

  it should "treat a token-typed parameter of another name as an ordinary parameter" in {
    val create = ApiModel.module(
      action(
        "createaccount",
        param(1, "username").copy(required = true),
        param(2, "createtoken")
          .copy(required = true, sensitive = true)
          .copy(tokenType = Some("createaccount")),
        param(3, "returnurl")
      ),
      open
    )
    p(create, "createtoken").role shouldBe ParamRole.RequiredArgument
    create.tokenType shouldBe Some("createaccount")

    val optional = ApiModel.module(
      action("login", param(1, "lgtoken").copy(sensitive = true, tokenType = Some("login"))),
      open
    )
    p(optional, "lgtoken").role shouldBe ParamRole.OptionalSetter
    optional.tokenType shouldBe Some("login")
  }

  it should "take the token type of the parameter named token before any other" in {
    val m = ApiModel.module(
      action(
        "both",
        param(1, "othertoken").copy(tokenType = Some("login")),
        param(2, "token").copy(required = true, tokenType = Some("csrf"))
      ),
      open
    )
    m.tokenType shouldBe Some("csrf")
    p(m, "token").role shouldBe ParamRole.FilledBySession
    p(m, "othertoken").role shouldBe ParamRole.OptionalSetter

    val prefixed = ApiModel.module(
      listModule("x", param(1, "token").copy(required = true, tokenType = Some("csrf"))),
      open
    )
    p(prefixed, "token").wireName shouldBe "xxtoken"
    p(prefixed, "token").role shouldBe ParamRole.RequiredArgument
  }

  it should "leave the token of a session action to the caller, as the session fills none there" in {
    ApiModel.SessionActions shouldBe Set("login", "clientlogin", "logout")
    def logout(required: Boolean) = ApiModel.module(
      action(
        "logout",
        param(1, "token").copy(required = required, sensitive = true, tokenType = Some("csrf"))
      ).copy(mustBePosted = true, writeRights = true),
      open
    )
    p(logout(required = true), "token").role shouldBe ParamRole.RequiredArgument
    p(logout(required = false), "token").role shouldBe ParamRole.OptionalSetter
    logout(required = true).tokenType shouldBe Some("csrf")
    val notAction = ApiModel.module(
      action("logout", param(1, "token").copy(tokenType = Some("csrf")))
        .copy(group = Some("other")),
      open
    )
    p(notAction, "token").role shouldBe ParamRole.FilledBySession
  }

  it should "give variables only to a templated parameter" in {
    val plain = action("plain", param(1, "{z}"), param(2, "a${x}b"))
      .copy(parameters = Vector(param(1, "{z}"), param(2, "a${x}b")), templated = Vector.empty)
    val m = ApiModel.module(plain, open)
    m.allParameters.map(x => (x.name, x.templated, x.templateVars)) shouldBe Vector(
      ("{z}", false, Vector.empty),
      ("a${x}b", false, Vector.empty)
    )
  }

  it should "record an unknown type name as a warning" in {
    val m = ApiModel.module(listModule("odd", param(1, "shape", "polygon")), open)
    p(m, "shape").kind shouldBe ParamKind.Unknown("polygon")
    p(m, "shape").typeName shouldBe "polygon"
    m.warnings should have size 1
    m.warnings.head should (include("query+odd") and include("shape") and include("polygon"))
  }

  "isGenerated" should "leave out internal modules and output formats" in {
    TestModules.sample.modules.filter(ApiModel.isGenerated).map(_.path) shouldBe Vector(
      "main",
      "query",
      "query+oldlist",
      "query+samples",
      "sampleedit"
    )
  }
