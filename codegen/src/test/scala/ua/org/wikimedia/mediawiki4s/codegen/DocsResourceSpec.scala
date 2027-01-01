package ua.org.wikimedia.mediawiki4s.codegen

import org.scalatest.LoneElement
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import TestModules.{golden, sample, sampleIds, sampleSums, sampleTitles}

class DocsResourceSpec extends AnyFlatSpec with Matchers with LoneElement:

  private val open = OpenEnums.load()
  private val names = ModuleNames.parse("")
  private val g = Generator.generate(sample, names, open, sampleIds, Map.empty)
  private val bare =
    Generator.generate(sample.copy(help = Map.empty), names, open, sampleIds, Map.empty)

  private def docs(generated: Generated): ujson.Value =
    ujson.read(generated.docs.getOrElse(fail("no docs resource")))

  private def moduleOf(json: ujson.Value, path: String): ujson.Value =
    json("modules").arr.find(_("path").str == path).getOrElse(fail(s"no module $path"))

  private def paramOf(module: ujson.Value, name: String): ujson.Value =
    module("parameters").arr.find(_("name").str == name).getOrElse(fail(s"no parameter $name"))

  /** The sample set with the `min` of `query+samples`' `limit` set to `min`. */
  private def withMin(min: Long): SnapshotSet =
    sample.copy(modules = sample.modules.map { m =>
      if m.path != "query+samples" then m
      else
        m.copy(parameters =
          m.parameters.map(p => if p.name == "limit" then p.copy(min = Some(min)) else p)
        )
    })

  "render" should "refuse a number a JSON reader cannot hold exactly, Long.MinValue included" in {
    val exact = 1L << 53
    Vector(Long.MinValue, -exact - 1, exact + 1, Long.MaxValue).foreach { n =>
      val e = the[GenerationError] thrownBy Generator.generate(
        withMin(n),
        names,
        open,
        sampleIds,
        Map.empty
      )
      withClue(n)(e.getMessage should (include("\"limit\"") and include(s"min $n")))
    }
    Vector(-exact, exact).foreach { n =>
      val limit = paramOf(
        moduleOf(
          docs(Generator.generate(withMin(n), names, open, sampleIds, Map.empty)),
          "query+samples"
        ),
        "limit"
      )
      limit("min").num shouldBe n.toDouble
    }
  }

  private val CaseLine = "    case ([A-Za-z0-9_`]+)".r

  /** The simple cases of the enum `enumType` in the golden file of `cls`, in their order. */
  private def casesOf(cls: String, enumType: String): Vector[String] =
    golden(cls).linesIterator
      .dropWhile(_ != s"  enum $enumType extends WireValue:")
      .drop(1)
      .takeWhile(_.startsWith("    "))
      .collect { case CaseLine(name) => name }
      .toVector

  /** The text of a `DocText` in the JSON contract, its inlines' texts joined. */
  private def plain(text: ujson.Value): String =
    def inline(part: ujson.Value): String =
      part.obj.get("e") match
        case Some(parts) => parts.arr.map(inline).mkString
        case None        =>
          part.obj.get("l").orElse(part.obj.get("t")).orElse(part.obj.get("c")).fold("")(_.str)
    text.arr
      .map(block => block.obj.values.flatMap(_.arr).map(inline).mkString)
      .mkString("\n")

  "DocsResource" should "write the contract for the sample set" in {
    val json = docs(g)
    json("generatedBy").str shouldBe "sbt generateModules from snapshots/sample/manifest.json"
    json("set").str shouldBe "sample"
    json("mediawiki").str shouldBe "1.43.0"
    json("package").str shouldBe "example.generated"
    val samples = moduleOf(json, "query+samples")
    samples("className").str shouldBe "SamplesParams"
    samples("name").str shouldBe "samples"
    samples("prefix").str shouldBe "sm"
    samples("group").str shouldBe "list"
    samples("generator").bool shouldBe true
    val prop = paramOf(samples, "prop")
    prop("setter").str shouldBe "prop"
    prop("wireName").str shouldBe "smprop"
    prop("enum")("type").str shouldBe "Prop"
    prop("enum")("open").bool shouldBe false
    prop("enum")("values").arr.map(_("case").str) shouldBe casesOf("SamplesParams", "Prop")
    prop("enum")("values").arr.map(_("wire").str) shouldBe Vector("ids", "title")
  }

  it should "list the modules the set generates, in path order, with their classes" in {
    val json = docs(g)
    json("modules").arr.map(m => m("path").str -> m("className").str).toVector shouldBe Vector(
      "main" -> "MainParams",
      "query" -> "QueryParams",
      "query+oldlist" -> "OldlistParams",
      "query+samples" -> "SamplesParams",
      "sampleedit" -> "SampleeditParams"
    )
    moduleOf(json, "main")("group").str shouldBe "main"
    moduleOf(json, "sampleedit")("group").str shouldBe "action"
  }

  it should "carry the module's text, licence, URLs and examples" in {
    val samples = moduleOf(docs(g), "query+samples")
    plain(samples("description")) should startWith("Lists samples of the wiki")
    samples("helpUrls").arr.map(_.str) shouldBe Vector("https://www.mediawiki.org/wiki/API:Samples")
    samples("licenseTag").str shouldBe "GPL-2.0-or-later"
    samples("licenseLink").str should startWith("https://")
    samples("examples").arr.map(_("query").str) shouldBe Vector(
      "action=query&list=samples&smlimit=10",
      "action=query&list=samples&smnamespace=0&smtitle=Example"
    )
    plain(samples("examples")(0)("description")) shouldBe "List ten samples."
    // the text is the DocText contract of HelpText.toJson
    samples("description") shouldBe HelpText.toJson(
      ApiModel
        .module(TestModules.module("query+samples"), open, sample.help.get("query+samples"))
        .description
        .getOrElse(fail("no description"))
    )
  }

  it should "carry a parameter's text, its notes by name and its values' texts" in {
    val prop = paramOf(moduleOf(docs(g), "query+samples"), "prop")
    plain(prop("description")) shouldBe "Which properties to get:"
    prop("info").arr.map(i => i("name").str -> plain(i("text"))).toVector shouldBe Vector(
      "singlepageonly" -> "May only be used with a single page."
    )
    prop("enum")("values").arr.map(v => v("wire").str -> plain(v("description"))).head shouldBe
      ("ids" -> "Only the id.")
  }

  it should "carry a value's text of two paragraphs as two blocks" in {
    val help = sample.help("query+samples")
    val twoParagraphs = help.copy(parameters = help.parameters.map { (name, p) =>
      name -> (if name != "prop" then p
               else
                 p.copy(values = p.values.map { (value, entry) =>
                   value -> (if value != "ids" then entry
                             else entry.copy(text = "Only the id.\n\nNever the title."))
                 }))
    })
    val generated =
      Generator.generate(
        sample.copy(help = sample.help + ("query+samples" -> twoParagraphs)),
        names,
        open
      )
    val prop = paramOf(moduleOf(docs(generated), "query+samples"), "prop")
    val ids = prop("enum")("values").arr.find(_("wire").str == "ids").get("description")
    ids.arr.map(_.obj.keys.toVector) shouldBe Vector(Vector("p"), Vector("p"))
    plain(ids) shouldBe "Only the id.\nNever the title."
  }

  it should "give each parameter its role, its members and its facts" in {
    val samples = moduleOf(docs(g), "query+samples")
    val limit = paramOf(samples, "limit")
    limit("kind").str shouldBe "limit"
    limit("role").str shouldBe "setter"
    limit("argumentPosition") shouldBe ujson.Null
    limit("maxSetter").str shouldBe "limitMax"
    limit("allSetter") shouldBe ujson.Null
    limit("max").num shouldBe 500
    limit("highMax").num shouldBe 5000
    limit("min").num shouldBe 1
    paramOf(samples, "title")("min") shouldBe ujson.Null
    val namespace = paramOf(samples, "namespace")
    namespace("kind").str shouldBe "namespace"
    namespace("multi").bool shouldBe true
    namespace("lowLimit").num shouldBe 50
    namespace("highLimit").num shouldBe 500
    namespace("enum") shouldBe ujson.Null
    namespace("idType") shouldBe ujson.Null
    paramOf(samples, "pageid")("idType").str shouldBe "PageId"
    paramOf(samples, "pageid")("kind").str shouldBe "integer"
    paramOf(samples, "user")("userTypes").arr.map(_.str).toVector shouldBe Vector("name", "ip")
    paramOf(samples, "pageid")("userTypes").arr shouldBe empty
    val edit = moduleOf(docs(g), "sampleedit")
    val arguments = edit("parameters").arr.filter(_("role").str == "argument")
    arguments.map(a => a("setter").str -> a("argumentPosition").num.toInt).toVector shouldBe
      Vector("text" -> 0, "ids" -> 1)
    edit("parameters").arr.map(_("role").str).toSet should contain("session")
  }

  it should "carry the size limits of a parameter, null when it has none" in {
    val samples = moduleOf(docs(g), "query+samples")
    val title = paramOf(samples, "title")
    title("maxBytes").num shouldBe 255
    title("maxChars") shouldBe ujson.Null
    paramOf(samples, "limit")("maxBytes") shouldBe ujson.Null
    val chars = TestModules
      .module("query+samples")
      .copy(
        parameters = TestModules
          .module("query+samples")
          .parameters
          .map(p => if p.name == "title" then p.copy(maxChars = Some(100)) else p)
      )
    val withChars =
      sample.copy(modules = sample.modules.map(m => if m.path == chars.path then chars else m))
    paramOf(
      moduleOf(
        docs(Generator.generate(withChars, names, open, sampleIds, Map.empty)),
        "query+samples"
      ),
      "title"
    )(
      "maxChars"
    ).num shouldBe 100
  }

  it should "carry each module's answer keys, and those of every answer at the top" in {
    val keys = IdKeys.parse("*\tpageid\tPageId\nquery+samples\ttitle\tPageTitle\n")
    val json = docs(
      Generator.generate(sample, names, open, sampleIds, sampleTitles, sampleSums, keys, Map.empty)
    )
    def pairs(v: ujson.Value) = v.arr.toVector.map(k => k("path").str -> k("kind").str)
    pairs(json("sharedAnswerKeys")) shouldBe Vector("pageid" -> "PageId")
    pairs(moduleOf(json, "query+samples")("answerKeys")) shouldBe Vector("title" -> "PageTitle")
    moduleOf(json, "sampleedit")("answerKeys").arr shouldBe empty
  }

  it should "say whether a module takes dynamic parameters" in {
    moduleOf(docs(g), "sampleedit")("dynamicParameters").bool shouldBe false
    val dynamic = sample.copy(modules = sample.modules.map { m =>
      if m.path == "sampleedit" then m.copy(dynamicParameters = true) else m
    })
    moduleOf(docs(Generator.generate(dynamic, names, open, sampleIds, Map.empty)), "sampleedit")(
      "dynamicParameters"
    ).bool shouldBe true
  }

  it should "say whether a parameter selects submodules, and their parameters' prefix" in {
    val json = docs(g)
    val action = paramOf(moduleOf(json, "main"), "action")
    action("submodules").bool shouldBe true
    action("submoduleParamPrefix") shouldBe ujson.Null
    paramOf(moduleOf(json, "query+samples"), "title")("submodules").bool shouldBe false
    val prefixed = sample.copy(modules = sample.modules.map { m =>
      if m.path == "query" then
        m.copy(parameters = m.parameters.map(_.copy(submoduleParamPrefix = Some("g"))))
      else m
    })
    paramOf(
      moduleOf(docs(Generator.generate(prefixed, names, open, sampleIds, Map.empty)), "query"),
      "list"
    )(
      "submoduleParamPrefix"
    ).str shouldBe "g"
  }

  it should "list an enumeration's internal values, which have no case" in {
    val json = docs(g)
    val action = paramOf(moduleOf(json, "main"), "action")("enum")
    action("internalValues").arr.map(_.str) shouldBe Vector("secretaction")
    action("values").arr.map(_("wire").str) should not contain "secretaction"
    val format = paramOf(moduleOf(json, "query+samples"), "format")("enum")
    format("internalValues").arr.map(_.str) shouldBe Vector("secret")
    format("values").arr.map(_("wire").str) should not contain "secret"
    paramOf(moduleOf(json, "query+samples"), "prop")("enum")("internalValues").arr shouldBe empty
  }

  it should "name each enum's type and cases as the generated class does" in {
    val samples = moduleOf(docs(g), "query+samples")
    val format = paramOf(samples, "format")
    format("enum")("type").str shouldBe "Format"
    format("enum")("values").arr.map(_("case").str) shouldBe casesOf("SamplesParams", "Format")
    val tags = paramOf(samples, "tags")
    tags("enum")("open").bool shouldBe true
    val templated = samples("parameters").arr.filter(_("templateVars").arr.nonEmpty)
    templated.map(_("setter").str) should contain("contentformatSlot")
  }

  it should "carry the facts of a parameter without help" in {
    val json = docs(bare)
    val samples = moduleOf(json, "query+samples")
    samples("description") shouldBe ujson.Null
    samples("examples").arr shouldBe empty
    samples("helpUrls").arr shouldBe empty
    samples("licenseTag") shouldBe ujson.Null
    samples("licenseLink") shouldBe ujson.Null
    samples("parameters").arr.foreach { p =>
      p("description") shouldBe ujson.Null
      p("info").arr shouldBe empty
      p.obj.get("enum").filter(_ != ujson.Null).foreach { e =>
        e("values").arr.foreach(_("description") shouldBe ujson.Null)
      }
    }
    val limit = paramOf(samples, "limit")
    (limit("max").num, limit("highMax").num) shouldBe (500, 5000)
    // the code names are the same with or without help
    def codeNames(value: ujson.Value) = value("modules").arr.map(m =>
      m("className").str +: m("parameters").arr.map(_("setter").str).toVector
    )
    codeNames(json) shouldBe codeNames(docs(g))
  }

  it should "write keys sorted, start with the generator's mark and end with a newline" in {
    val text = g.docs.getOrElse(fail("no docs resource"))
    text should startWith(DocsResource.Mark)
    text should endWith("}\n")
    def sortedEverywhere(value: ujson.Value): Boolean = value match
      case obj: ujson.Obj =>
        obj.value.keys.toVector == obj.value.keys.toVector.sorted &&
        obj.value.values.forall(sortedEverywhere)
      case arr: ujson.Arr => arr.value.forall(sortedEverywhere)
      case _              => true
    sortedEverywhere(ujson.read(text)) shouldBe true
    ujson.read(text)("modules")(0).obj.keys.toVector shouldBe
      ujson.read(text)("modules")(0).obj.keys.toVector.sorted
  }

  it should "be the same whatever the order of the input" in {
    Generator
      .generate(sample.copy(modules = sample.modules.reverse), names, open, sampleIds, Map.empty)
      .docs shouldBe
      g.docs
  }

  it should "carry no timestamp, host, user or absolute path" in {
    val text = g.docs.getOrElse(fail("no docs resource"))
    text should not include sys.props("user.dir")
    text should not include sys.props("user.name")
    text should not include sample.manifest.date.toString
  }

  it should "not be written for a set without docsOutput" in {
    val none = sample.copy(config = sample.config.copy(docsOutput = None))
    Generator.generate(none, names, open, sampleIds, Map.empty).docs shouldBe None
  }

  /** The modules of `TestModules.Sums` as a set of their own, with their recorded groups. */
  private lazy val sums: ujson.Value =
    val set = sample.copy(
      modules = TestModules.Sums.modules,
      help = Map.empty,
      groups = Some(
        GroupsFile(
          "1.43.0",
          TestModules.Sums.groups.toVector.map((path, gs) => ModuleGroups(path, gs, Vector.empty))
        )
      )
    )
    docs(
      Generator.generate(
        set,
        names,
        OpenEnums.parse(""),
        TestModules.Sums.ids,
        TestModules.Sums.titles,
        SumParams.parse(TestModules.Sums.table),
        Map.empty
      )
    )

  private def group(check: String, members: Vector[String], recorded: Boolean, sum: Option[Int]) =
    ujson.Obj(
      "check" -> check,
      "members" -> ujson.Arr.from(members.map(ujson.Str(_))),
      "recorded" -> recorded,
      "sum" -> sum.fold[ujson.Value](ujson.Null)(ujson.Num(_)),
      "trigger" -> ujson.Null
    )

  private def field(wire: String, name: String, kind: Option[String] = None) = ujson.Obj(
    "encoding" -> ujson.Null,
    "field" -> name,
    "kind" -> kind.fold[ujson.Value](ujson.Null)(ujson.Str(_)),
    "optional" -> false,
    "wire" -> wire
  )

  it should "write each group with its sum, and each member as a member" in {
    val samples = moduleOf(
      docs(Generator.generate(sample, names, open, sampleIds, sampleTitles, sampleSums, Map.empty)),
      "query+samples"
    )
    samples("groups") shouldBe ujson.Arr(group("max", Vector("smpageid", "smtitle"), true, Some(0)))
    samples("sums") shouldBe ujson.Arr(
      ujson.Obj(
        "argumentPosition" -> ujson.Null,
        "cases" -> ujson.Arr(
          ujson.Obj("name" -> "Title", "sends" -> ujson.Arr(field("smtitle", "title"))),
          ujson.Obj("name" -> "Id", "sends" -> ujson.Arr(field("smpageid", "id")))
        ),
        "setter" -> "page",
        "type" -> "PageRef"
      )
    )
    val title = paramOf(samples, "title")
    title("role").str shouldBe "member"
    title("setter") shouldBe ujson.Null
    title("argumentPosition") shouldBe ujson.Null
    title("groups") shouldBe ujson.Arr(0)
    paramOf(samples, "limit")("groups") shouldBe ujson.Arr()
    // without the table, the recorded group is written all the same, with no sum
    moduleOf(docs(g), "query+samples")("groups") shouldBe
      ujson.Arr(group("max", Vector("smpageid", "smtitle"), true, None))
    moduleOf(docs(g), "query+samples")("sums") shouldBe ujson.Arr()
  }

  it should "write a sum that folds several groups once, named by each group it covers" in {
    val block = moduleOf(sums, "sampleblock")
    block("groups").arr.map(g => (g("check").str, g("sum"))) shouldBe
      Vector(("only", ujson.Num(0)), ("max", ujson.Num(0)), ("conflict", ujson.Num(0)))
    block("groups")(2)("trigger").str shouldBe "id"
    val target = block("sums").arr.loneElement
    target("setter").str shouldBe "target"
    target("argumentPosition").num shouldBe 0
    target("type").str shouldBe "SampleblockParams.Target"
    target("cases")(0) shouldBe ujson.Obj(
      "name" -> "Again",
      "sends" -> ujson.Arr(field("user", "user"), ujson.Obj("flag" -> true, "wire" -> "reblock"))
    )
    paramOf(block, "userid")("groups") shouldBe ujson.Arr(0)
    paramOf(block, "reblock")("groups") shouldBe ujson.Arr(1, 2)
  }

  it should "write an alone group as not recorded, a php line as recorded, and every send" in {
    val delete = moduleOf(sums, "sampledelete")
    delete("groups") shouldBe ujson.Arr(
      group("only", Vector("type", "ids", "target"), false, Some(0))
    )
    delete("sums")(0)("cases")(0)("sends") shouldBe ujson.Arr(
      ujson.Obj("value" -> "archive", "wire" -> "type"),
      ujson.Obj(
        "encoding" -> "yyyyMMddHHmmss",
        "field" -> "ids",
        "kind" -> "Instant",
        "optional" -> false,
        "wire" -> "ids"
      ),
      field("target", "target")
    )
    delete("sums")(0)("cases")(2)("sends")(2)("optional").bool shouldBe true
    moduleOf(sums, "samplelanguage")("groups") shouldBe
      ujson.Arr(group("only", Vector("pageid", "title"), true, Some(0)))
    moduleOf(sums, "samplenotify")("sums")(0)("cases")(1)("sends") shouldBe ujson.Arr(
      ujson.Obj("members" -> ujson.Arr("title", "pageid"), "type" -> "PageRef")
    )
    val compare = moduleOf(sums, "samplecompare")
    compare("groups").arr.map(g => (g("check").str, g("recorded").bool, g("sum"))) shouldBe Vector(
      ("max", true, ujson.Null),
      ("least", true, ujson.Null),
      ("max", false, ujson.Num(0)),
      ("max", false, ujson.Num(1))
    )
    compare("sums").arr.map(_("type").str) shouldBe Vector("Compare.Side", "Compare.Side")
    val revisions = moduleOf(sums, "samplerevisions")
    revisions("sums")(0)("cases").arr.map(_("sends")(0)) shouldBe Vector(
      field("diffto", "id", Some("RevisionId")),
      ujson.Obj("value" -> "prev", "wire" -> "diffto"),
      ujson.Obj("value" -> "next", "wire" -> "diffto"),
      ujson.Obj("value" -> "cur", "wire" -> "diffto")
    )
  }
