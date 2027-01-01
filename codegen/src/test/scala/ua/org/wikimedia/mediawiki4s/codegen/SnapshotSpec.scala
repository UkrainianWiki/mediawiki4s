package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.time.LocalDate

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import scala.jdk.CollectionConverters.*
import scala.util.Using

class SnapshotSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private val raw =
    """{"name":"samples","classname":"X","path":"query+samples","group":"list","prefix":"sm","source":"MediaWiki","sourcename":"MediaWiki","licensetag":"GPL-2.0-or-later","licenselink":"//localhost:8080/index.php/Special:Version/License/MediaWiki","readrights":true,"generator":true,"dynamicparameters":"Help text.","newmodulekey":1,"helpurls":["https://example.org/help"],"parameters":[{"index":2,"name":"limit","type":"limit","required":false,"default":10,"multi":false,"min":1,"max":500,"highmax":5000,"maxbytes":255,"maxchars":100},{"index":1,"name":"prop","type":["ids","title"],"required":false,"multi":true,"lowlimit":50,"highlimit":500,"limit":50,"info":[{"name":"x"}],"newparamkey":true}],"templatedparameters":[{"index":3,"name":"contentformat-{slot}","templatevars":{"slot":"slots"},"type":["text/x-wiki"],"required":false,"multi":false}]}"""

  private val config = SetConfig(
    name = "core",
    source = "stock-container",
    mediawiki = Some("1.43"),
    moduleSources = Vector("MediaWiki"),
    pkg = "example.generated",
    output = "out/main",
    testOutput = "out/test",
    registry = "ModuleRegistry"
  )

  private def other: ujson.Value =
    val module = ujson.read(raw)
    module("path") = "query+other"
    module("name") = "other"
    module("source") = "Example"
    module

  /** The two help replies of a module as a crawl reads them: a message and a text for the module
    * and each parameter, and one more of each for every value of an enumeration.
    */
  private def helpOf(module: ujson.Value): HelpReply =
    val path = module("path").str
    def message(key: String): ujson.Obj = ujson.Obj("key" -> key, "params" -> ujson.Arr(path))
    val raw = ujson.copy(module)
    val text = ujson.copy(module)
    raw("description") = ujson.Arr(message(s"apihelp-$path-summary"))
    text("description") = s"The module $path."
    for key <- Vector("parameters", "templatedparameters") if module.obj.contains(key) do
      raw(key).arr.zip(text(key).arr).foreach { (r, t) =>
        val name = r("name").str
        val values = r("type").arrOpt.map(_.map(_.str).toVector).getOrElse(Vector.empty)
        val valueMessages = values.map { v =>
          val m = message(s"apihelp-$path-paramvalue-$name-$v")
          m("forvalue") = v
          m
        }
        r("description") = ujson.Arr.from(message(s"apihelp-$path-param-$name") +: valueMessages)
        r.obj.remove("info"): Unit
        t.obj.remove("info"): Unit
        val block = values.map(v => s";<span dir=\"ltr\" lang=\"en\">$v</span>:Value $v.")
        t("description") =
          (s"Text of $name." +: Option.when(values.nonEmpty)(block.mkString("\n")).toVector)
            .mkString("\n\n")
      }
    HelpReply(raw, text)

  private def helpFor(modules: Seq[ujson.Value]): Map[String, HelpReply] =
    modules.map(m => m("path").str -> helpOf(m)).toMap

  /** `Snapshot.write` of the modules with the help of each. */
  private def written(
      dir: Path,
      config: SetConfig,
      mediawiki: String,
      modules: Seq[ujson.Value],
      today: LocalDate
  ): Boolean =
    Snapshot.write(dir, config, mediawiki, modules, helpFor(modules), today)

  private val temp = TempDirs()

  private def tempDir(): Path =
    // the directory sits in a private parent, so a test that lists the parent sees only its own
    val parent = temp.create("snapshot-spec")
    Files.createDirectory(parent.resolve("d"))

  override protected def afterAll(): Unit = temp.deleteAll()

  private def listing(dir: Path): Vector[String] =
    if !Files.exists(dir) then Vector.empty
    else
      Using
        .resource(Files.list(dir))(_.iterator().asScala.map(_.getFileName.toString).toVector)
        .sorted

  private def manifest(dir: Path): ujson.Value =
    ujson.read(Files.readString(dir.resolve("manifest.json"), StandardCharsets.UTF_8))

  "normalise" should "keep the listed keys, sorted, and drop help text and the session limit" in {
    val kept = Snapshot.normalise(ujson.read(raw)).kept
    kept.value.keys.toVector shouldBe Vector(
      "classname",
      "dynamicparameters",
      "generator",
      "group",
      "name",
      "parameters",
      "path",
      "prefix",
      "readrights",
      "source",
      "templatedparameters"
    )
    kept("dynamicparameters") shouldBe ujson.True
    kept("parameters")(1).obj.keys.toVector shouldBe Vector(
      "highlimit",
      "index",
      "lowlimit",
      "multi",
      "name",
      "required",
      "type"
    )
    Snapshot.render(kept) should not include "\"limit\":"
  }

  it should "report keys it does not know" in {
    val reported = Snapshot.normalise(ujson.read(raw)).reported
    reported shouldBe Vector("module:newmodulekey", "parameter:newparamkey")
  }

  it should "drop Wikibase's allowId parameter key without a report" in {
    val module = ujson.read(raw)
    module("parameters")(0)("allowId") = true
    val normalised = Snapshot.normalise(module)
    normalised.reported shouldBe Vector("module:newmodulekey", "parameter:newparamkey")
    Snapshot.render(normalised.kept) should not include "allowId"
  }

  "render" should "be stable, indented by two spaces, in UTF-8, with a final newline" in {
    Snapshot.render(ujson.read("""{"b":"é","a":[1]}""")) shouldBe
      "{\n  \"a\": [\n    1\n  ],\n  \"b\": \"é\"\n}\n"
  }

  it should "sort the keys of nested objects" in {
    Snapshot.render(ujson.read("""{"z":{"b":1,"a":2},"y":[{"d":1,"c":2}]}""")) shouldBe
      Snapshot.render(ujson.read("""{"y":[{"c":2,"d":1}],"z":{"a":2,"b":1}}"""))
  }

  "write" should "write one file per module of a listed source, and a manifest" in {
    val dir = tempDir()
    val changed = written(
      dir,
      config,
      "1.43.5",
      Seq(ujson.read(raw), other),
      LocalDate.parse("2026-11-30")
    )
    changed shouldBe true
    listing(dir.resolve("modules")) shouldBe Vector("query+samples.json")
    val m = manifest(dir)
    m("modules").arr.map(_.str) shouldBe Vector("query+samples")
    m("mediawiki").str shouldBe "1.43.5"
    m("source").str shouldBe "stock-container"
    m("date").str shouldBe "2026-11-30"
    m("droppedKeys").arr.map(_.str) shouldBe Vector("module:newmodulekey", "parameter:newparamkey")
  }

  it should "write every module of a lazy sequence, not only up to the first change" in {
    def named(name: String): ujson.Value =
      val module = ujson.read(raw)
      module("path") = s"query+$name"
      module("name") = name
      module
    val dir = tempDir()
    val modules = LazyList("one", "three", "two").map(named)
    written(dir, config, "1.43.5", modules, LocalDate.parse("2026-11-30")) shouldBe true
    listing(dir.resolve("modules")) shouldBe
      Vector("query+one.json", "query+three.json", "query+two.json")
  }

  it should "leave the tree untouched when nothing changed, whatever the date" in {
    val dir = tempDir()
    written(
      dir,
      config,
      "1.43.5",
      Seq(ujson.read(raw), other),
      LocalDate.parse("2026-11-30")
    )
    val again =
      written(
        dir,
        config,
        "1.43.5",
        Seq(ujson.read(raw), other),
        LocalDate.parse("2026-12-07")
      )
    again shouldBe false
    manifest(dir)("date").str shouldBe "2026-11-30"
  }

  it should "remove the file of a module the crawl no longer has" in {
    val dir = tempDir()
    written(dir, config, "1.43.5", Seq(ujson.read(raw)), LocalDate.parse("2026-11-30"))
    val removed = Snapshot.write(
      dir,
      config,
      "1.43.5",
      Seq(other),
      helpFor(Seq(other)),
      LocalDate.parse("2026-12-07")
    )
    removed shouldBe true
    listing(dir.resolve("modules")) shouldBe Vector.empty
    listing(dir.resolve("help")) shouldBe Vector.empty
    val m = manifest(dir)
    m("modules").arr shouldBe empty
    m("date").str shouldBe "2026-12-07"
  }

  it should "report unknown keys only of the modules it keeps" in {
    val dir = tempDir()
    val unlisted = other
    unlisted("unlistedkey") = 1
    written(dir, config, "1.43.5", Seq(unlisted), LocalDate.parse("2026-11-30"))
    manifest(dir)("droppedKeys").arr shouldBe empty
  }

  private def withPath(path: String): ujson.Value =
    val module = ujson.read(raw)
    module("path") = path
    module

  private def rejects(modules: Seq[ujson.Value], mention: String): Unit =
    val dir = tempDir()
    val parent = dir.getParent
    val before = listing(parent)
    val thrown = intercept[IllegalArgumentException] {
      written(dir, config, "1.43.5", modules, LocalDate.parse("2026-11-30"))
    }
    thrown.getMessage should include(mention)
    listing(dir) shouldBe Vector.empty
    listing(parent) shouldBe before

  it should "refuse a path that could leave modules/, before writing anything" in {
    rejects(Seq(ujson.read(raw), withPath("../x")), "../x")
    rejects(Seq(ujson.read(raw), withPath("a/b")), "a/b")
    rejects(Seq(ujson.read(raw), withPath("")), "path")
  }

  it should "refuse two kept modules with one path, before writing anything" in {
    rejects(Seq(ujson.read(raw), ujson.read(raw)), "query+samples")
  }

  it should "leave other entries of modules/ alone" in {
    val dir = tempDir()
    written(dir, config, "1.43.5", Seq(ujson.read(raw)), LocalDate.parse("2026-11-30"))
    val modules = dir.resolve("modules")
    Files.writeString(modules.resolve("keep.txt"), "keep")
    Files.createDirectories(modules.resolve("notes"))
    Files.writeString(modules.resolve("notes").resolve("a.json"), "{}")
    val again =
      written(dir, config, "1.43.5", Seq(ujson.read(raw)), LocalDate.parse("2026-12-07"))
    again shouldBe false
    listing(modules) shouldBe Vector("keep.txt", "notes", "query+samples.json")
    listing(modules.resolve("notes")) shouldBe Vector("a.json")
  }

  "read" should "fail on a number outside Int range, naming the module and the key" in {
    val dir = tempDir()
    val module = ujson.read(raw)
    module("parameters")(1)("lowlimit") = 3000000000L
    Files.createDirectories(dir.resolve("modules"))
    Files.writeString(dir.resolve("set.json"), setJson)
    Files.writeString(dir.resolve("modules").resolve("query+samples.json"), Snapshot.render(module))
    Files.writeString(
      dir.resolve("manifest.json"),
      """{"date":"2026-11-30","droppedKeys":[],"mediawiki":"1.43.5","modules":["query+samples"],"set":"x","source":"s"}"""
    )
    val thrown = intercept[IllegalArgumentException](Snapshot.read(dir))
    thrown.getMessage should (include("query+samples") and include("lowlimit"))
  }

  private val setJson =
    """{"moduleSources":["MediaWiki"],"output":"o","package":"p","registry":"R","source":"stock-container","testOutput":"t"}"""

  "read" should "give modules by path and parameters by index" in {
    val dir = tempDir()
    // set.json is hand-kept, so a crawl does not write it; read needs it beside the crawl's files
    Files.writeString(
      dir.resolve("set.json"),
      """{"moduleSources":["MediaWiki"],"output":"o","package":"p","registry":"R","source":"stock-container","testOutput":"t"}"""
    )
    written(
      dir,
      config,
      "1.43.5",
      Seq(ujson.read(raw), other),
      LocalDate.parse("2026-11-30")
    )
    val set = Snapshot.read(dir)
    set.config.mediawiki shouldBe None
    set.modules.map(_.path) shouldBe Vector("query+samples")
    val m = set.modules.head
    m.parameters.map(_.name) shouldBe Vector("prop", "limit")
    (
      m.parameters(0).typeName,
      m.parameters(0).values,
      m.parameters(0).lowLimit,
      m.parameters(0).highLimit
    ) shouldBe ("enum", Vector("ids", "title"), Some(50), Some(500))
    (m.parameters(1).max, m.parameters(1).highMax, m.parameters(1).default) shouldBe
      (Some(500L), Some(5000L), Some("10"))
    (m.parameters(1).maxBytes, m.parameters(1).maxChars) shouldBe (Some(255), Some(100))
    m.templated.head.templateVars shouldBe Vector("slot")
    (m.generator, m.dynamicParameters, m.internal) shouldBe (true, true, false)
    set.manifest.date shouldBe LocalDate.parse("2026-11-30")
    set.manifest.modules shouldBe Vector("query+samples")
  }

  it should "keep whether a parameter selects submodules, and their parameters' prefix" in {
    val dir = tempDir()
    Files.writeString(dir.resolve("set.json"), setJson)
    val module = ujson.read(raw)
    val prop = module("parameters").arr.find(_("name").str == "prop").get
    prop("submodules") = ujson.Obj("ids" -> "query+ids", "title" -> "query+title")
    prop("submoduleparamprefix") = "g"
    written(dir, config, "1.43.5", Seq(module), LocalDate.parse("2026-11-30"))
    Snapshot
      .read(dir)
      .modules
      .head
      .parameters
      .map(p => (p.name, p.selectsSubmodules, p.submoduleParamPrefix)) shouldBe
      Vector(("prop", true, Some("g")), ("limit", false, None))
  }

  /** The set directory of one module file, as a crawl leaves it, with `edit` applied to it. */
  private def setWith(templated: ujson.Value => Unit): Path =
    val dir = tempDir()
    val module = ujson.read(raw)
    templated(module)
    Files.createDirectories(dir.resolve("modules"))
    Files.writeString(dir.resolve("set.json"), setJson)
    Files.writeString(dir.resolve("modules").resolve("query+samples.json"), Snapshot.render(module))
    Files.writeString(
      dir.resolve("manifest.json"),
      """{"date":"2026-11-30","droppedKeys":[],"mediawiki":"1.43.5","modules":["query+samples"],"set":"x","source":"s"}"""
    )
    dir

  private def variablesOf(name: String, vars: String*): Vector[String] =
    val dir = setWith { m =>
      m("templatedparameters")(0)("name") = name
      m("templatedparameters")(0)("templatevars") =
        ujson.Obj.from(vars.map(_ -> (ujson.Str("slots"): ujson.Value)))
    }
    Snapshot.read(dir).modules.head.templated.head.templateVars

  "read" should "take the template variables from templatevars, in the order of their tokens" in {
    variablesOf("a-{y}-{x}", "x", "y") shouldBe Vector("y", "x")
    variablesOf("b{-{slot}", "slot") shouldBe Vector("slot")
    variablesOf("ba${x}b-{slot}", "slot") shouldBe Vector("slot")
  }

  it should "refuse a variable whose token is not in the name, or is there twice" in {
    val absent = intercept[IllegalArgumentException](variablesOf("body-{slot}", "other"))
    absent.getMessage should (include("query+samples") and include("body-{slot}") and
      include("other"))
    val twice = intercept[IllegalArgumentException](variablesOf("a-{x}-{x}", "x"))
    twice.getMessage should (include("query+samples") and include("a-{x}-{x}"))
  }

  it should "refuse a templated parameter without templatevars" in {
    val dir = setWith(m => m("templatedparameters")(0).obj.remove("templatevars"))
    val e = intercept[IllegalArgumentException](Snapshot.read(dir))
    e.getMessage should (include("query+samples") and include("contentformat-{slot}"))
  }

  it should "name the file that cannot be read" in {
    def broken(file: String, text: String): String =
      val dir = setWith(_ => ())
      Files.writeString(dir.resolve(file), text)
      intercept[IllegalArgumentException](Snapshot.read(dir)).getMessage
    for text <- Seq("", "{", "[]", "{}", """{"source":1}""") do
      val message = broken("set.json", text)
      message should include("set.json")
      message.linesIterator.size shouldBe 1
    broken("manifest.json", "{") should include("manifest.json")
    broken("manifest.json", "{}") should include("manifest.json")
    val bad = broken(
      "manifest.json",
      """{"date":"2026-11-30","droppedKeys":[],"mediawiki":"1.43.13\\n@example","modules":[],"set":"x","source":"s"}"""
    )
    bad should (include("manifest.json") and include("not a version"))
    bad should not include "@example"
    broken("modules/query+samples.json", "[") should include("modules/query+samples.json")
    broken("modules/query+samples.json", "{}") should include("modules/query+samples.json")
  }

  "readConfig" should "read set.json, taking the set's name from the directory" in {
    val dir = tempDir().resolve("demo")
    Files.createDirectories(dir)
    Files.writeString(
      dir.resolve("set.json"),
      """{"mediawiki":"1.43","moduleSources":["MediaWiki"],"output":"o","package":"p.q","registry":"R","source":"stock-container","testOutput":"t"}"""
    )
    Snapshot.readConfig(dir) shouldBe SetConfig(
      "demo",
      "stock-container",
      Some("1.43"),
      Vector("MediaWiki"),
      "p.q",
      "o",
      "t",
      "R"
    )
  }

  it should "read excludedExamples and default it to empty" in {
    val dir = tempDir().resolve("demo")
    Files.createDirectories(dir)
    Files.writeString(
      dir.resolve("set.json"),
      """{"excludedExamples":["query+users#0"],"moduleSources":["MediaWiki"],"output":"o","package":"p.q","registry":"R","source":"live","testOutput":"t"}"""
    )
    Snapshot.readConfig(dir).excludedExamples shouldBe Vector("query+users#0")
  }

  it should "read docsOutput and default it to none" in {
    val dir = tempDir().resolve("demo")
    Files.createDirectories(dir)
    Files.writeString(
      dir.resolve("set.json"),
      """{"docsOutput":"d/x","moduleSources":["MediaWiki"],"output":"o","package":"p.q","registry":"R","source":"live","testOutput":"t"}"""
    )
    Snapshot.readConfig(dir).docsOutput shouldBe Some("d/x")
    Files.writeString(
      dir.resolve("set.json"),
      """{"moduleSources":["MediaWiki"],"output":"o","package":"p.q","registry":"R","source":"live","testOutput":"t"}"""
    )
    Snapshot.readConfig(dir).docsOutput shouldBe None
  }

  it should "read enumsAsString and default it to empty" in {
    val dir = tempDir().resolve("demo")
    Files.createDirectories(dir)
    Files.writeString(
      dir.resolve("set.json"),
      """{"enumsAsString":["site","tags"],"moduleSources":["MediaWiki"],"output":"o","package":"p.q","registry":"R","source":"live","testOutput":"t"}"""
    )
    Snapshot.readConfig(dir).enumsAsString shouldBe Vector("site", "tags")
    val core = tempDir().resolve("core")
    Files.createDirectories(core)
    Files.copy(Path.of(getClass.getResource("/core/set.json").toURI), core.resolve("set.json"))
    Snapshot.readConfig(core).enumsAsString shouldBe Vector.empty
  }

  /** The set directory that `write` leaves for the sample module with these names as strings. */
  private def writtenWith(names: String*)(edit: ujson.Value => Unit = _ => ()): Path =
    val dir = tempDir()
    Files.writeString(dir.resolve("set.json"), setJson)
    val module = ujson.read(raw)
    edit(module)
    written(
      dir,
      config.copy(enumsAsString = names.toVector),
      "1.43.5",
      Seq(module),
      LocalDate.parse("2026-11-30")
    )
    dir

  private def storedModule(dir: Path): String =
    Files.readString(dir.resolve("modules").resolve("query+samples.json"), StandardCharsets.UTF_8)

  "write" should "record a listed enum as a string and keep the others" in {
    val dir = writtenWith("prop") { m =>
      m("parameters")(1)("deprecatedvalues") = ujson.Arr("ids")
      m("parameters")(1)("internalvalues") = ujson.Arr("title")
    }
    val m = Snapshot.read(dir).modules.head
    (m.parameters(0).name, m.parameters(0).typeName, m.parameters(0).values) shouldBe
      ("prop", "string", Vector.empty)
    m.parameters(0).multi shouldBe true
    m.templated.head.typeName shouldBe "enum"
    storedModule(dir) should not include "\"ids\""
    storedModule(dir) should not include "internalvalues"

    val templated = Snapshot.read(writtenWith("contentformat-{slot}")()).modules.head
    templated.templated.head.typeName shouldBe "string"
    templated.parameters(0).typeName shouldBe "enum"
  }

  it should "write no value text for a listed enum whose values have messages, and read it back" in {
    val dir = writtenWith("prop", "contentformat-{slot}")()
    val reply = helpOf(ujson.read(raw))
    reply
      .raw("parameters")
      .arr
      .find(_("name").str == "prop")
      .get("description")
      .arr
      .exists(
        _.obj.contains("forvalue")
      ) shouldBe true
    val help = Snapshot.read(dir).help("query+samples")
    val prop = help.parameters.toMap.apply("prop")
    prop.values shouldBe empty
    prop.description.map(_.text) shouldBe Some("Text of prop.")
    prop.description.toVector.flatMap(_.messages).map(_.key) shouldBe
      Vector("apihelp-query+samples-param-prop")
    help.parameters.toMap.apply("contentformat-{slot}").values shouldBe empty
    val file = Files.readString(helpFile(dir, "query+samples"), StandardCharsets.UTF_8)
    file should (not include "paramvalue" and not include "Value ids" and not include "text/x-wiki")
  }

  it should "ignore a listed name whose parameter is not an enum" in {
    storedModule(writtenWith("limit")()) shouldBe storedModule(writtenWith()())
  }

  "readConfig" should "read excludedValues and default it to empty" in {
    val dir = tempDir().resolve("demo")
    Files.createDirectories(dir)
    Files.writeString(
      dir.resolve("set.json"),
      """{"excludedValues":["oracle"],"moduleSources":["MediaWiki"],"output":"o","package":"p.q","registry":"R","source":"live","testOutput":"t"}"""
    )
    Snapshot.readConfig(dir).excludedValues shouldBe Vector("oracle")
    val plain = tempDir().resolve("plain")
    Files.createDirectories(plain)
    Files.writeString(plain.resolve("set.json"), setJson)
    Snapshot.readConfig(plain).excludedValues shouldBe Vector.empty
  }

  /** The sample module with a `group` enumeration of the wiki's groups, the test wiki's own among
    * them, as deprecated and internal values and as submodules too.
    */
  private def withGroups(module: ujson.Value): Unit =
    val prop = module("parameters").arr.find(_("name").str == "prop").get
    prop("type") = ujson.Arr("bot", "oracle", "sysop")
    prop("deprecatedvalues") = ujson.Arr("oracle")
    prop("internalvalues") = ujson.Arr("oracle", "bot")
    prop("submodules") =
      ujson.Obj("bot" -> "query+bot", "oracle" -> "query+oracle", "sysop" -> "query+sysop")

  /** The set directory that `write` leaves for the sample module with these values excluded. */
  private def writtenExcluding(values: String*)(edit: ujson.Value => Unit): Path =
    val dir = tempDir()
    Files.writeString(dir.resolve("set.json"), setJson)
    val module = ujson.read(raw)
    edit(module)
    written(
      dir,
      config.copy(excludedValues = values.toVector),
      "1.43.5",
      Seq(module),
      LocalDate.parse("2026-11-30")
    ): Unit
    dir

  "write" should "drop an excluded value from every enumeration, its lists and its help" in {
    val dir = writtenExcluding("oracle", "text/x-wiki", "absent")(withGroups)
    Files.writeString(
      dir.resolve("set.json"),
      """{"excludedValues":["oracle","text/x-wiki","absent"],"moduleSources":["MediaWiki"],"output":"o","package":"p","registry":"R","source":"stock-container","testOutput":"t"}"""
    )
    val set = Snapshot.read(dir)
    val prop = set.modules.head.parameters.find(_.name == "prop").get
    prop.values shouldBe Vector("bot", "sysop")
    prop.deprecatedValues shouldBe empty
    prop.internalValues shouldBe Set("bot")
    set.modules.head.templated.head.values shouldBe empty
    storedModule(dir) should (not include "oracle" and include("query+sysop"))
    set.help("query+samples").parameters.toMap.apply("prop").values.map((v, _) => v) shouldBe
      Vector("bot", "sysop")
    Files.readString(helpFile(dir, "query+samples"), StandardCharsets.UTF_8) should
      (not include "oracle" and not include "text/x-wiki")
    manifest(dir)("excludedValues").arr.map(_.str) shouldBe Vector(
      "query+samples:contentformat-{slot}=text/x-wiki",
      "query+samples:prop=oracle"
    )
    set.manifest.excludedValues shouldBe Vector(
      "query+samples:contentformat-{slot}=text/x-wiki",
      "query+samples:prop=oracle"
    )
  }

  it should "record no excludedValues when no excluded value was there, and keep a set as it is" in {
    val dir = writtenExcluding("absent")(withGroups)
    manifest(dir).obj.contains("excludedValues") shouldBe false
    Snapshot.read(dir).manifest.excludedValues shouldBe empty
    storedModule(dir) should include("oracle")

    val again = writtenExcluding("oracle")(withGroups)
    val module = ujson.read(raw)
    withGroups(module)
    written(
      again,
      config.copy(excludedValues = Vector("oracle")),
      "1.43.5",
      Seq(module),
      LocalDate.parse("2026-12-07")
    ) shouldBe false
    manifest(again)("date").str shouldBe "2026-11-30"
  }

  "read" should "refuse a module file that holds a value the set excludes" in {
    val dir = writtenExcluding()(withGroups)
    Files.writeString(
      dir.resolve("set.json"),
      """{"excludedValues":["oracle"],"moduleSources":["MediaWiki"],"output":"o","package":"p","registry":"R","source":"stock-container","testOutput":"t"}"""
    )
    val message = readFailure(dir)
    message should (include("modules/query+samples.json") and include("\"prop\"") and
      include("\"oracle\"") and include("excludedValues"))
  }

  "the recorded core set" should "read, with one file per listed module, named by its path" in {
    val dir = Path.of(getClass.getResource("/core/set.json").toURI).getParent
    val set = Snapshot.read(dir)
    val files = listing(dir.resolve("modules")).filter(_.endsWith(".json"))
    val paths = files.map(_.stripSuffix(".json")).sorted
    set.manifest.modules shouldBe paths
    set.modules.map(_.path) shouldBe paths
    files.foreach { file =>
      val module = ujson.read(Files.readString(dir.resolve("modules").resolve(file)))
      s"${module("path").str}.json" shouldBe file
    }
    set.manifest.modules should contain allOf (
      "main",
      "query",
      "edit",
      "upload",
      "query+categorymembers"
    )
  }

  "read" should "accept the golden set and find its files in their stable form" in {
    val dir = Path.of(getClass.getResource("/golden/snapshots/sample/set.json").toURI).getParent
    val set = Snapshot.read(dir)
    set.modules.map(_.path) shouldBe Vector(
      "json",
      "main",
      "query",
      "query+oldlist",
      "query+samples",
      "sampleedit",
      "secretaction"
    )
    set.config.registry shouldBe "SampleRegistry"
    listing(dir.resolve("modules")).filter(_.endsWith(".json")).foreach { file =>
      val text = Files.readString(dir.resolve("modules").resolve(file), StandardCharsets.UTF_8)
      Snapshot.render(Snapshot.normalise(ujson.read(text)).kept) shouldBe text
    }
  }

  private val SetJson =
    """{"moduleSources":["MediaWiki"],"output":"o","package":"p","registry":"R","source":"stock-container","testOutput":"t"}"""

  /** A written set of the two modules `query+samples` and `query+other`, with its set.json. */
  private def writtenSet(): Path =
    val dir = tempDir()
    Files.writeString(dir.resolve("set.json"), SetJson)
    val both = other
    both("source") = "MediaWiki"
    written(dir, config, "1.43.5", Seq(ujson.read(raw), both), LocalDate.parse("2026-11-30"))
    dir

  "read" should "accept a written set whose files and manifest agree" in {
    Snapshot.read(writtenSet()).modules.map(_.path) shouldBe Vector("query+other", "query+samples")
  }

  it should "refuse a module file whose path is not its file name, naming the file" in {
    val dir = writtenSet()
    val modules = dir.resolve("modules")
    Files.move(modules.resolve("query+other.json"), modules.resolve("renamed.json"))
    val e = intercept[IllegalArgumentException](Snapshot.read(dir))
    e.getMessage should (include("renamed.json") and include("query+other"))
  }

  it should "refuse a manifest that lists a module without a file, naming it escaped" in {
    val dir = writtenSet()
    val manifestFile = dir.resolve("manifest.json")
    val m = manifest(dir)
    m("modules") = ujson.Arr("query+other", "query+samples", "gone\n\u001b[0m‮")
    Files.writeString(manifestFile, Snapshot.render(m))
    val e = intercept[IllegalArgumentException](Snapshot.read(dir))
    e.getMessage should (include("gone") and include("\\u000a") and include("\\u001b") and
      include("\\u202e"))
    e.getMessage.exists(c => c.isControl || Character.getType(c) == Character.FORMAT) shouldBe false
  }

  it should "refuse a module file that the manifest does not list, naming it" in {
    val dir = writtenSet()
    val m = manifest(dir)
    m("modules") = ujson.Arr("query+samples")
    Files.writeString(dir.resolve("manifest.json"), Snapshot.render(m))
    intercept[IllegalArgumentException](Snapshot.read(dir)).getMessage should
      include("query+other")
  }

  "write" should "refuse two module paths that differ only in case, naming both" in {
    rejects(Seq(withPath("query+Samples"), withPath("query+samples")), "query+Samples")
    rejects(Seq(withPath("query+Samples"), withPath("query+samples")), "query+samples")
  }

  it should "refuse a manifest that lists a module twice" in {
    val dir = writtenSet()
    val m = manifest(dir)
    m("modules") = ujson.Arr("query+other", "query+samples", "query+samples")
    Files.writeString(dir.resolve("manifest.json"), Snapshot.render(m))
    intercept[IllegalArgumentException](Snapshot.read(dir)).getMessage should
      (include("query+samples") and include("more than once"))
  }

  it should "escape the name of a module file and what a reader says about it" in {
    val dir = writtenSet()
    val bad = dir.resolve("modules").resolve("a\u001b[31m\u202eb.json")
    Files.writeString(bad, "{")
    val message = intercept[IllegalArgumentException](Snapshot.read(dir)).getMessage
    message should (include("\\u001b") and include("\\u202e"))
    message.exists(c => c.isControl || Character.getType(c) == Character.FORMAT) shouldBe false

    Files.writeString(bad, """{"path":"x\u202e","name":"n"}""")
    val wrong = intercept[IllegalArgumentException](Snapshot.read(dir)).getMessage
    wrong.exists(c => c.isControl || Character.getType(c) == Character.FORMAT) shouldBe false
  }

  private def helpFile(dir: Path, path: String): Path = dir.resolve("help").resolve(s"$path.json")

  private def editHelp(dir: Path, path: String)(edit: ujson.Value => Unit): Unit =
    val file = helpFile(dir, path)
    val json = ujson.read(Files.readString(file, StandardCharsets.UTF_8))
    edit(json)
    Files.writeString(file, Snapshot.render(json))

  private def readFailure(dir: Path): String =
    intercept[IllegalArgumentException](Snapshot.read(dir)).getMessage

  "write" should "write a help file per module file and remove stale ones" in {
    val dir = writtenSet()
    listing(dir.resolve("help")) shouldBe Vector("query+other.json", "query+samples.json")
    val m = manifest(dir)
    m("help").bool shouldBe true
    m("unpairedHelp").arr shouldBe empty
    m("droppedExamples").arr shouldBe empty

    Files.writeString(helpFile(dir, "query+old"), "{}")
    Snapshot.write(
      dir,
      config,
      "1.43.5",
      Seq(ujson.read(raw), other),
      helpFor(Seq(ujson.read(raw), other)),
      LocalDate.parse("2026-12-07")
    ) shouldBe true
    listing(dir.resolve("help")) shouldBe Vector("query+samples.json")
    listing(dir.resolve("modules")) shouldBe Vector("query+samples.json")

    val set = Snapshot.read(dir)
    set.manifest.help shouldBe true
    val prop = set.help("query+samples").parameters.toMap.apply("prop")
    prop.values.map((value, _) => value) shouldBe Vector("ids", "title")
    prop.values.toMap.apply("title").text shouldBe "Value title."
    prop.description.map(_.text) shouldBe Some("Text of prop.")
  }

  it should "leave the help files untouched when nothing changed" in {
    val dir = writtenSet()
    val before = Files.readString(helpFile(dir, "query+samples"), StandardCharsets.UTF_8)
    val both = other
    both("source") = "MediaWiki"
    val modules = Seq(ujson.read(raw), both)
    Snapshot
      .write(dir, config, "1.43.5", modules, helpFor(modules), LocalDate.parse("2026-12-07"))
      .shouldBe(false)
    Files.readString(helpFile(dir, "query+samples"), StandardCharsets.UTF_8) shouldBe before
  }

  it should "list in the manifest the help texts it could not pair" in {
    val dir = tempDir()
    val reply = helpOf(ujson.read(raw))
    val prop = reply.wikitext("parameters").arr.find(_("name").str == "prop").get
    // A line of the value block that is not a value's: the parts cannot be told apart.
    prop("description") = prop("description").str + "\nOne more line."
    Snapshot.write(
      dir,
      config,
      "1.43.5",
      Seq(ujson.read(raw)),
      Map("query+samples" -> reply),
      LocalDate.parse("2026-11-30")
    )
    manifest(dir)("unpairedHelp").arr.map(_.str) shouldBe Vector("query+samples:prop")
  }

  it should "refuse an empty help map before writing anything" in {
    val dir = tempDir()
    val e = intercept[IllegalArgumentException] {
      Snapshot.write(
        dir,
        config,
        "1.43.5",
        Seq(ujson.read(raw)),
        Map.empty,
        LocalDate.parse("2026-11-30")
      )
    }
    e.getMessage should include("a recording needs help for every module")
    listing(dir) shouldBe Vector.empty
  }

  it should "refuse a kept module without help, naming it, before writing anything" in {
    val dir = tempDir()
    val e = intercept[IllegalArgumentException] {
      Snapshot.write(
        dir,
        config,
        "1.43.5",
        Seq(ujson.read(raw), other),
        helpFor(Seq(other)),
        LocalDate.parse("2026-11-30")
      )
    }
    e.getMessage should (include("help") and include("query+samples"))
    listing(dir) shouldBe Vector.empty
  }

  it should "refuse a help text that names an account, giving its file and place, not the name" in {
    val dir = tempDir()
    val reply = helpOf(ujson.read(raw))
    reply.wikitext("description") = "Read [[User:SomeRealName|the notes]] first."
    val e = intercept[IllegalArgumentException] {
      Snapshot.write(
        dir,
        config,
        "1.43.5",
        Seq(ujson.read(raw)),
        Map("query+samples" -> reply),
        LocalDate.parse("2026-11-30")
      )
    }
    e.getMessage should (include("help/query+samples.json") and include("/description/text"))
    e.getMessage should include("a user page, an account's special page or an account template")
    e.getMessage should not include "SomeRealName"
    listing(dir) shouldBe Vector.empty
  }

  it should "refuse help with a parameter the module as written lacks, before writing anything" in {
    // the help passes read a module that the module pass did not (a deploy between the passes)
    val dir = tempDir()
    val reply = helpOf(ujson.read(raw))
    for side <- Vector(reply.raw, reply.wikitext) do
      side("parameters").arr += ujson.Obj("index" -> 9, "name" -> "nosuch", "type" -> "string")
    val e = intercept[IllegalArgumentException] {
      Snapshot.write(
        dir,
        config,
        "1.43.5",
        Seq(ujson.read(raw)),
        Map("query+samples" -> reply),
        LocalDate.parse("2026-11-30")
      )
    }
    e.getMessage should (include("help/query+samples.json") and
      include("parameter \"nosuch\" is not in modules/query+samples.json"))
    listing(dir) shouldBe Vector.empty
  }

  /** The help replies of `raw` with one example: its query and its text in each reply. */
  private def helpWithExample(): Map[String, HelpReply] =
    val reply = helpOf(ujson.read(raw))
    val query = "action=query&list=samples"
    reply.raw("examples") = ujson.Arr(
      ujson.Obj(
        "query" -> query,
        "description" -> ujson.Arr(ujson.Obj("key" -> "apihelp-example", "params" -> ujson.Arr()))
      )
    )
    reply.wikitext("examples") = ujson.Arr(ujson.Obj("query" -> query, "description" -> "List."))
    Map("query+samples" -> reply)

  it should "refuse an excluded example that matches no example of the set, naming it" in {
    for entry <- Vector("query+samples#1", "query+nosuch#0", "query+samples", "query+samples#x")
    do
      val dir = tempDir()
      val e = intercept[IllegalArgumentException] {
        Snapshot.write(
          dir,
          config.copy(excludedExamples = Vector("query+samples#0", entry)),
          "1.43.5",
          Seq(ujson.read(raw)),
          helpWithExample(),
          LocalDate.parse("2026-11-30")
        )
      }
      e.getMessage should (include("excludedExamples") and include(s"\"$entry\""))
      listing(dir) shouldBe Vector.empty
  }

  it should "drop an excluded example that matches one" in {
    val dir = tempDir()
    Snapshot.write(
      dir,
      config.copy(excludedExamples = Vector("query+samples#0")),
      "1.43.5",
      Seq(ujson.read(raw)),
      helpWithExample(),
      LocalDate.parse("2026-11-30")
    ) shouldBe true
    manifest(dir)("droppedExamples").arr.map(_.str) shouldBe Vector("query+samples#0")
  }

  "read" should "fail when a help file has no module file" in {
    val dir = writtenSet()
    Files.copy(helpFile(dir, "query+samples"), helpFile(dir, "query+gone"))
    editHelp(dir, "query+gone")(_("path") = "query+gone")
    readFailure(dir) should include("help/query+gone.json: no module file")
  }

  it should "fail when a help file's path is not its file name" in {
    val dir = writtenSet()
    editHelp(dir, "query+samples")(_("path") = "query+other")
    readFailure(dir) should (include("help/query+samples.json") and include("query+other"))
  }

  it should "fail when a help file names a parameter the module file lacks" in {
    val dir = writtenSet()
    editHelp(dir, "query+samples") { json =>
      json("parameters").arr += ujson.Obj(
        "info" -> ujson.Arr(),
        "name" -> "nosuch",
        "values" -> ujson.Arr()
      )
    }
    readFailure(dir) should
      include("parameter \"nosuch\" is not in modules/query+samples.json")
  }

  it should "fail when a help file names a value the parameter lacks" in {
    val dir = writtenSet()
    editHelp(dir, "query+samples") { json =>
      json("parameters").arr.find(_("name").str == "prop").get("values")(0)("value") = "nosuch"
    }
    readFailure(dir) should include("value \"nosuch\" of \"prop\"")
  }

  it should "fail when a help file names a parameter twice" in {
    val dir = writtenSet()
    editHelp(dir, "query+samples") { json =>
      val prop = json("parameters").arr.find(_("name").str == "prop").get
      json("parameters").arr += ujson.copy(prop)
    }
    readFailure(dir) should
      (include("help/query+samples.json") and include("parameter \"prop\" more than once"))
  }

  it should "fail when a help file leaves out a parameter of the module file" in {
    val dir = writtenSet()
    editHelp(dir, "query+samples") { json =>
      json("parameters") = ujson.Arr.from(json("parameters").arr.filter(_("name").str != "prop"))
    }
    readFailure(dir) should (include("help/query+samples.json") and
      include("leaves out parameter \"prop\" of modules/query+samples.json"))
  }

  it should "read a help file that names no parameter, its text left out under its licence" in {
    val dir = writtenSet()
    editHelp(dir, "query+samples")(_("parameters") = ujson.Arr())
    Snapshot.read(dir).help("query+samples").parameters shouldBe empty
  }

  it should "fail when the manifest says help and a module has no help file" in {
    val dir = writtenSet()
    Files.delete(helpFile(dir, "query+other"))
    readFailure(dir) should (include("query+other") and include("no help file"))
  }

  it should "fail when help files are there and the manifest does not say help" in {
    val dir = writtenSet()
    val m = manifest(dir)
    m.obj.remove("help"): Unit
    Files.writeString(dir.resolve("manifest.json"), Snapshot.render(m))
    readFailure(dir) should (include("help/") and include("manifest"))
  }

  it should "escape a help file's wiki text in what it reports" in {
    val dir = writtenSet()
    editHelp(dir, "query+samples") { json =>
      json("parameters").arr.find(_("name").str == "prop").get("values")(0)("value") =
        "x\u001b[0m\u202e"
    }
    val message = readFailure(dir)
    message should (include("\\u001b") and include("\\u202e"))
    message.exists(c => c.isControl || Character.getType(c) == Character.FORMAT) shouldBe false
  }

  it should "read every recorded set of the repository, no help file naming an account" in {
    val sets =
      Vector("assessments", "core", "wikibase", "wikimedia", "wikisource").map(name =>
        Path.of("snapshots", name)
      )
    sets.foreach { dir =>
      val set = Snapshot.read(dir)
      set.help.values.foreach { help =>
        withClue(s"${dir.getFileName}/help/${help.path}.json")(
          HelpFilter.accountLink(help) shouldBe None
        )
      }
    }
  }

  it should "fail when a help file names an account, giving the place and not the name" in {
    val dir = writtenSet()
    editHelp(dir, "query+samples")(_("description")("text") = "See {{user|SomeRealName}}.")
    val message = readFailure(dir)
    message should (include("help/query+samples.json") and include("/description/text") and
      include("names an account"))
    message should not include "SomeRealName"
  }

  it should "fail when an example of a help file is one the recording drops, by its place" in {
    val dir = writtenSet()
    editHelp(dir, "query+samples")(
      _("examples") = ujson.Arr(
        ujson.Obj(
          "query" -> "action=query&list=samples&x=Some&spades;RealName",
          "description" -> ujson.Obj("text" -> "List.", "messages" -> ujson.Arr())
        )
      )
    )
    val message = readFailure(dir)
    message should (include("help/query+samples.json") and include("/examples/0") and
      include("names an account"))
    message should not include "RealName"
  }

  it should "read a set without help/ as a set without text" in {
    val old = setWith(_ => ())
    val set = Snapshot.read(old)
    set.help shouldBe empty
    (set.manifest.help, set.manifest.unpairedHelp, set.manifest.droppedExamples) shouldBe
      (false, Vector.empty, Vector.empty)
  }
