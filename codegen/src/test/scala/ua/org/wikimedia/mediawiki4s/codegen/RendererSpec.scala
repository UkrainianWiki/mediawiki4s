package ua.org.wikimedia.mediawiki4s.codegen

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import TestModules.{
  action,
  flat,
  golden,
  goldenWithoutHelp,
  listModule,
  module,
  param,
  sample,
  sampleIds,
  sampleTitles
}

class RendererSpec extends AnyFlatSpec with Matchers:

  private val open = OpenEnums.load()
  private val names = ModuleNames.parse("")

  private def render(m: SnapshotModule): Rendered =
    Renderer.render("sample", "example.generated", m, names, open)

  private def render(m: SnapshotModule, ids: IdParams): Rendered =
    Renderer.render("sample", "example.generated", m, names, open, ids)

  "An id parameter" should "take its type, send its number and import the type" in {
    val m = listModule("x", param(1, "ids", "integer").copy(multi = true))
    val out = render(m, IdParams.parse("query+x\tids\tPageId\n"))
    out.source should include("def ids(values: PageId*): XParams")
    out.source should include(
      "withParam(\"xxids\", ParamValue.Multi(values.map(_.value.toString)))"
    )
    out.source should include("import ua.org.wikimedia.mediawiki4s.id.PageId")
    out.example should include(".ids(PageId(7))")
  }

  it should "import two id types in one line, in its sorted place" in {
    val m = listModule("x", param(1, "pageid", "integer"), param(2, "revid", "integer"))
    val out =
      render(m, IdParams.parse("query+x\tpageid\tPageId\nquery+x\trevid\tRevisionId\n")).source
    out should include("def pageid(value: PageId): XParams")
    out should include("def revid(value: RevisionId): XParams")
    val ids = out.indexOf("import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}\n")
    ids should be > out.indexOf("import ua.org.wikimedia.mediawiki4s.api.")
    ids should be < out.indexOf("import ua.org.wikimedia.mediawiki4s.modules.")
  }

  it should "stay a Long when no line names it" in {
    val out = render(listModule("x", param(1, "ids", "integer")), IdParams.Empty).source
    out should include("def ids(value: Long): XParams")
    out should not include "mediawiki4s.id."
  }

  private def render(m: SnapshotModule, titles: TitleParams): Rendered =
    render(m, IdParams.Empty, titles)

  private def render(m: SnapshotModule, ids: IdParams, titles: TitleParams): Rendered =
    Renderer.render("sample", "example.generated", m, names, open, ids, titles)

  "A title parameter" should "take a file in either form and send its name, for file-name" in {
    val m = listModule("x", param(1, "filename"))
    val out = render(m, TitleParams.parse("query+x\tfilename\tfile-name\n"))
    flat(out.source) should include(
      "def filename[A](value: A)(using form: FileForm[A]): XParams = " +
        "withParam(\"xxfilename\", ParamValue.Single(form.name(value).value))"
    )
    out.source should include("import ua.org.wikimedia.mediawiki4s.title.FileForm\n")
    out.example should include(".filename(FileName(\"x\"))")
    out.exampleImports should contain("ua.org.wikimedia.mediawiki4s.title.FileName")
  }

  it should "send the prefixed title for file-title and category-title" in {
    val m = listModule("x", param(1, "file"), param(2, "category"))
    val titles = TitleParams.parse("query+x\tcategory\tcategory-title\nquery+x\tfile\tfile-title\n")
    val out = render(m, titles)
    flat(out.source) should include(
      "def file[A](value: A)(using form: FileForm[A]): XParams = " +
        "withParam(\"xxfile\", ParamValue.Single(form.title(value).value))"
    )
    flat(out.source) should include(
      "def category[A](value: A)(using form: CategoryForm[A]): XParams = " +
        "withParam(\"xxcategory\", ParamValue.Single(form.title(value).value))"
    )
    out.source should include("import ua.org.wikimedia.mediawiki4s.title.{CategoryForm, FileForm}")
    out.example should include(".category(CategoryName(\"x\"))")
  }

  it should "take varargs of any page form without @varargs when it is multi-valued" in {
    val m = listModule("x", param(1, "titles").copy(multi = true))
    val out = render(m, TitleParams.parse("query+x\ttitles\tpage\n"))
    flat(out.source) should include(
      "def titles[A](values: A*)(using form: PageForm[A]): XParams = " +
        "withParam(\"xxtitles\", ParamValue.Multi(values.map(v => form.title(v).value)))"
    )
    out.source should not include "varargs"
    out.example should include(".titles(PageTitle(\"x\"))")
  }

  it should "take a TitleText and send its text for text" in {
    val m = listModule("x", param(1, "from"))
    val out = render(m, TitleParams.parse("query+x\tfrom\ttext\n"))
    flat(out.source) should include(
      "def from(value: TitleText): XParams = " +
        "withParam(\"xxfrom\", ParamValue.Single(value.value))"
    )
    out.source should include("import ua.org.wikimedia.mediawiki4s.title.TitleText\n")
    out.example should include(".from(TitleText(\"x\"))")
  }

  it should "give a required argument of apply a type parameter of its own" in {
    val m = action("move", param(1, "to").copy(required = true))
    val out = flat(render(m, TitleParams.parse("move\tto\tpage\n")).source)
    out should include("def apply[A](to: A)(using toForm: PageForm[A]): MoveParams =")
    out should include("\"to\" -> ParamValue.Single(toForm.title(to).value)")
    val two = action(
      "wblinktitles",
      param(1, "fromtitle").copy(required = true),
      param(2, "totitle").copy(required = true)
    )
    val both = TitleParams.parse("wblinktitles\tfromtitle\tpage\nwblinktitles\ttotitle\tpage\n")
    flat(render(two, both).source) should include(
      "def apply[A, B](fromtitle: A, totitle: B)(using fromtitleForm: PageForm[A], " +
        "totitleForm: PageForm[B]): WblinktitlesParams ="
    )
  }

  it should "stay a String when no line names it" in {
    val out = render(listModule("x", param(1, "title")), TitleParams.Empty).source
    out should include("def title(value: String): XParams")
    out should not include "mediawiki4s.title."
  }

  private def userParam(subtypes: String*) =
    param(1, "user", "user").copy(subtypes = subtypes.toVector)

  "A user parameter" should "take the actor whole when its subtypes allow the four actor forms" in {
    val out = render(listModule("x", userParam("name", "ip", "temp", "interwiki")))
    flat(out.source) should include(
      "def user(value: UserName | UserTarget.Actor): XParams = withParam(\"xxuser\", " +
        "ParamValue.Single(UserTarget.wire(value)))"
    )
    out.source should include("import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}")
    out.example should include(".user(UserName(\"x\"))")
  }

  it should "take a bare name beside the cases its subtypes allow" in {
    flat(render(listModule("x", userParam("name", "id"))).source) should include(
      "def user(value: UserName | UserTarget.Name | UserTarget.Id): XParams"
    )
  }

  it should "take the whole target when its subtypes allow all six forms" in {
    val all = userParam("name", "ip", "temp", "cidr", "interwiki", "id")
    flat(render(listModule("x", all)).source) should include(
      "def user(value: UserName | UserTarget): XParams"
    )
  }

  it should "take varargs of its union when it is multi-valued" in {
    val users = param(1, "users", "user")
      .copy(subtypes = Vector("name", "ip", "temp", "cidr"), multi = true)
    val out = flat(render(listModule("x", users)).source)
    out should include(
      "@varargs def users(values: (UserName | UserTarget.Name | UserTarget.Ip | UserTarget.Temp | " +
        "UserTarget.Range)*): XParams"
    )
    out should include("ParamValue.Multi(values.map(UserTarget.wire))")
  }

  it should "refuse a template variable named as the target its body refers to" in {
    val templated = param(1, "user-{UserTarget}", "user").copy(subtypes = Vector("name", "ip"))
    failure(listModule("x", templated)) should
      (include("query+x") and include("`UserTarget` is a name the setter uses"))
  }

  it should "import only the target for subtypes without a name, and stay a String without any" in {
    val ip = render(listModule("x", userParam("ip", "cidr")))
    flat(ip.source) should include("def user(value: UserTarget.Ip | UserTarget.Range): XParams")
    ip.source should include("import ua.org.wikimedia.mediawiki4s.user.UserTarget\n")
    ip.example should include(".user(UserTarget.Ip(\"192.0.2.1\"))")
    val plain = render(listModule("x", param(1, "user", "user"))).source
    plain should include("def user(value: String): XParams")
    plain should not include "mediawiki4s.user."
  }

  /** The classes of the golden set's generated modules, by path, as the generator gives them. */
  private val classes =
    Generator.classNames(
      sample.modules.filter(ApiModel.isGenerated).map(ApiModel.module(_, open)),
      names
    )

  /** A module of the golden set rendered with its help, as the generator renders it. */
  private def out(path: String): Rendered =
    val model = ApiModel.module(module(path), open, sampleIds, sampleTitles, sample.help.get(path))
    Renderer.render("sample", "example.generated", model, names, classes.get)

  /** As [[out]], with the golden set's groups and sums, as the generator renders it. */
  private def generated(path: String): Rendered =
    val model = ApiModel
      .module(module(path), open, sampleIds, sampleTitles, sample.help.get(path))
      .copy(groups = sample.groups.flatMap(_.modules.find(_.path == path)))
    Renderer.render(
      "sample",
      "example.generated",
      model,
      names,
      classes.get,
      Sums.resolve(model, TestModules.sampleSums)
    )

  private def failure(m: SnapshotModule): String =
    (the[GenerationError] thrownBy render(m)).getMessage

  /** From the first `from` to the next `until` after it, or to the end. */
  private def section(text: String, from: String, until: String): String =
    val start = text.indexOf(from)
    withClue(s"no '$from': ") { start should be >= 0 }
    val end = text.indexOf(until, start + from.length)
    text.substring(start, if end < 0 then text.length else end)

  /** The scaladoc right before the first `marker`. */
  private def docOf(text: String, marker: String): String =
    val at = text.indexOf(marker)
    withClue(s"no '$marker': ") { at should be >= 0 }
    text.substring(text.lastIndexOf("/**", at), at)

  private def cases(enumText: String): Vector[String] =
    "(?m)^\\s*case (\\w+)(?:\\(|$)".r.findAllMatchIn(enumText).map(_.group(1)).toVector

  "render" should "produce the reviewed text for each sample module" in {
    generated("query+samples").source shouldBe golden("SamplesParams")
    generated("sampleedit").source shouldBe golden("SampleeditParams")
    generated("query+oldlist").source shouldBe golden("OldlistParams")
  }

  it should "render a module without help as it did before help was read" in {
    render(module("query+samples"), sampleIds, sampleTitles).source shouldBe goldenWithoutHelp(
      "SamplesParams"
    )
    render(module("sampleedit"), sampleIds, sampleTitles).source shouldBe goldenWithoutHelp(
      "SampleeditParams"
    )
  }

  it should "write the class scaladoc: description, parameters line, examples, then the URLs" in {
    val doc = docOf(out("query+samples").source, "final class SamplesParams")
    doc should startWith("/** Lists samples of the wiki, in the order of their titles.\n  *\n")
    doc should include("\n  * - by its *title*,\n  * - by its `pageid`, or\n")
    doc should include(
      "\n  *\n  * Parameters of `query+samples` (prefix `sm`).\n  *\n  * Examples:\n" +
        "  * - `action=query&list=samples&smlimit=10`\n" +
        "  * - `action=query&list=samples&smnamespace=0&smtitle=Example`\n  *\n" +
        "  * @see [[https://www.mediawiki.org/wiki/API:Samples]]\n  */\n"
    )
  }

  it should "leave out a help URL that is not http or https" in {
    val edit = out("sampleedit").source
    edit should not include "ftp"
    edit should not include "@see"
  }

  it should "write a setter's description, then its type line, then each info note" in {
    docOf(out("query+samples").source, "@varargs\n  def prop(") shouldBe
      "/** Which properties to get.\n    *\n" +
      "    * `smprop`: enum, multi-value; at most 50 values (500 with `apihighlimits`); default\n" +
      "    * `ids|title`.\n    *\n    * May only be used with a single page.\n    */\n  "
    docOf(out("sampleedit").source, "def expiry(value: String)") shouldBe
      "/** When the change expires.\n    *\n    * `expiry`: expiry.\n    *\n" +
      "    * A first note.\n    *\n    * A second note.\n    */\n  "
  }

  it should "put a description on the main setter only, never on x(on) or xAll()" in {
    val samples = out("query+samples").source
    docOf(samples, "def `export`()") shouldBe
      "/** Export the listed samples as well.\n    *\n    * `smexport`: boolean.\n    */\n  "
    docOf(
      samples,
      "def `export`(on: Boolean)"
    ) shouldBe "/** `smexport` when `on`, else left out. */\n  "
    docOf(samples, "@varargs\n  def namespace(") should startWith(
      "/** Only list samples in these namespaces.\n    *\n    * `smnamespace`: namespace"
    )
    docOf(samples, "def namespaceAll()") shouldBe "/** `smnamespace` = `*`: every value. */\n  "
  }

  it should "keep the doc of apply as it was when no argument has help" in {
    val doc =
      "  /** The required parameters; the others are set by the methods of the class. */\n" +
        "  def apply(text: String, ids: Seq[Long]): SampleeditParams ="
    render(module("sampleedit")).source should include(doc)
  }

  it should "write a value's text on its case, on several lines when it is long" in {
    val samples = out("query+samples").source
    docOf(samples, "case Ids") shouldBe "/** Only the id. */\n    "
    val title = docOf(samples, "case Title")
    title should startWith("/** The title and the namespace of the page,")
    title should include("\n      * ")
    title should endWith("\n      */\n    ")
  }

  /** A help with one description per parameter (`""` for none) and the given value texts. */
  private def helpOf(
      path: String,
      descriptions: Vector[(String, String)],
      values: Map[String, Vector[(String, String)]]
  ): ModuleHelp =
    ModuleHelp(
      path = path,
      licenseTag = Some("GPL-2.0-or-later"),
      licenseLink = None,
      helpUrls = Vector.empty,
      description = None,
      examples = Vector.empty,
      parameters = descriptions.map { (name, text) =>
        name -> ParamHelp(
          description = Option.when(text.nonEmpty)(HelpEntry(text, Vector.empty)),
          info = Vector.empty,
          values =
            values.getOrElse(name, Vector.empty).map((v, t) => v -> HelpEntry(t, Vector.empty))
        )
      }
    )

  it should "put the text of a value left out of an open enum's cases on the setter" in {
    val pick = param(0, "pick", "enum", Vector("foo", "Foo", "bar")).copy(selectsSubmodules = true)
    val m = action("picker", pick)
    val help = helpOf(
      "picker",
      Vector("pick" -> "Which one."),
      Map("pick" -> Vector("foo" -> "The lower one.", "Foo" -> "The upper one.", "bar" -> "Bar."))
    )
    val source = Renderer
      .render("sample", "example.generated", ApiModel.module(m, open, Some(help)), names)
      .source
    val setter = docOf(source, "def pick(value:")
    setter should include("`foo`, through `Other`: The lower one.")
    setter should include("`Foo`, through `Other`: The upper one.")
    setter should not include "Bar."
    docOf(source, "case Bar") shouldBe "/** Bar. */\n    "
  }

  it should "write a value's text of two paragraphs on its case as two paragraphs" in {
    val prop = param(0, "prop", "enum", Vector("extmetadata", "url"))
    val m = action("info", prop)
    val help = helpOf(
      "info",
      Vector("prop" -> "Which information to get:"),
      Map(
        "prop" -> Vector(
          "extmetadata" -> "Lists formatted metadata.\n\n<strong>Note:</strong> Expensive.",
          "url" -> "Gives the URL."
        )
      )
    )
    val source = Renderer
      .render("sample", "example.generated", ApiModel.module(m, open, Some(help)), names)
      .source
    docOf(source, "case Extmetadata") shouldBe
      "/** Lists formatted metadata.\n      *\n      * Note: Expensive.\n      */\n    "
    docOf(source, "case Url") shouldBe "/** Gives the URL. */\n    "
    val setter = docOf(source, "def prop(value:")
    setter should include("Which information to get.")
    setter should not include "Expensive"
  }

  it should "write an argument's @param without a list marker when its text starts with an item" in {
    val target = param(0, "target").copy(required = true)
    val m = action("doit", target)
    val help = helpOf("doit", Vector("target" -> "* first\n* second"), Map.empty)
    val source = Renderer
      .render("sample", "example.generated", ApiModel.module(m, open, Some(help)), names)
      .source
    source should include("@param target first")
    source should not include "@param target -"
  }

  it should "decode the entities of an example's query in its code span" in {
    val model = ApiModel
      .module(module("query+samples"), open, sample.help.get("query+samples"))
      .copy(examples = Vector(ApiExample("action=query&amp;list=samples", None)))
    val source = Renderer.render("sample", "example.generated", model, names, classes.get).source
    source should include("- `action=query&list=samples`")
    source should not include "&amp;"
  }

  it should "start with the header that names the snapshot file" in {
    out("query+samples").source should startWith(
      "// Generated by `sbt generateModules` from snapshots/sample/modules/query+samples.json.\n" +
        "// Do not edit: change the snapshot or the generator, then regenerate.\n" +
        "package example.generated\n"
    )
    out("query+samples").className shouldBe "SamplesParams"
  }

  it should "give the hand-written shape" in {
    val text = flat(out("query+samples").source)
    Seq(
      "final class SamplesParams private (",
      "def title[A](value: A)(using form: PageForm[A]): SamplesParams",
      "def pageid(value: PageId): SamplesParams",
      "def namespace(values: Namespace*): SamplesParams",
      "def namespaceAll(): SamplesParams",
      "def limit(n: Int): SamplesParams",
      "def limitMax(): SamplesParams",
      "def start(value: Instant): SamplesParams",
      "def user(values: (UserName | UserTarget.Name | UserTarget.Ip)*): SamplesParams",
      "def param(wireName: String, value: ParamValue): SamplesParams",
      "def toParams: Vector[(String, ParamValue)]",
      "def toGeneratorParams: Vector[(String, ParamValue)]",
      "def apply(): SamplesParams"
    ).foreach(s => text should include(s))
    text should not include "def toRequest"
    text should not include "def toFiles"
  }

  it should "give every class the lookups by wire name next to toParams" in {
    for path <- Seq("query+samples", "sampleedit", "query+oldlist", "main") do
      val source = out(path).source
      withClue(s"$path: ") {
        source should include(
          "  /** The value set for this wire name, if any. */\n" +
            "  def get(wireName: String): Option[ParamValue] =\n" +
            "    underlying.collectFirst { case (name, value) if name == wireName => value }"
        )
        source should include(
          "  /** Whether a value is set for this wire name. */\n" +
            "  def contains(wireName: String): Boolean = underlying.exists((name, _) => name == wireName)"
        )
        source.indexOf("def toParams") should be < source.indexOf("def get(")
        source.indexOf("def get(") should be < source.indexOf("def contains(")
      }
    val bare = render(action("bare")).source
    bare should include("def get(wireName: String): Option[ParamValue]")
    bare should include("def contains(wireName: String): Boolean")
  }

  it should "rename a parameter called get or contains, which the lookups own" in {
    val text = flat(render(listModule("x", param(1, "get"), param(2, "contains"))).source)
    text should include("def getParam(value: String): XParams = withParam(\"xxget\", ")
    text should include("def containsParam(value: String): XParams = withParam(\"xxcontains\", ")
    text should include("def get(wireName: String): Option[ParamValue]")
    text should include("def contains(wireName: String): Boolean")
  }

  it should "escape keywords, separators and members of the class" in {
    val text = flat(out("query+samples").source)
    Seq(
      "def `type`(values: SamplesParams.Type*): SamplesParams",
      "def `export`(): SamplesParams",
      "def `export`(on: Boolean): SamplesParams",
      "def offsetDir(value: SamplesParams.OffsetDir): SamplesParams",
      "def waitParam(value: String): SamplesParams",
      "\"smoffset-dir\"",
      "\"smwait\""
    ).foreach(s => text should include(s))
  }

  it should "write java, scala and the rest as import blocks of their own, as OrganizeImports (blankLines = Auto) keeps them" in {
    def group(line: String) =
      if line.matches("import javax?\\..*") then 0
      else if line.startsWith("import scala.") then 1
      else 2
    for path <- Seq("query+samples", "sampleedit", "query+oldlist") do
      val lines = out(path).source.linesIterator.toVector
      val first = lines.indexWhere(_.startsWith("import "))
      val last = lines.lastIndexWhere(_.startsWith("import "))
      val block = lines.slice(first, last + 1)
      withClue(s"$path: ") {
        // A blank line exactly where the group changes, and nowhere else.
        block.zip(block.drop(1)).foreach { (a, b) =>
          if a.isEmpty || b.isEmpty then (a.isEmpty && b.isEmpty) shouldBe false
          else group(a) shouldBe group(b)
        }
        block.sliding(3).foreach {
          case Vector(a, "", b) => group(a) should be < group(b)
          case _                => succeed
        }
      }
    out("query+samples").source should include(
      "import java.time.Instant\n\nimport scala.annotation.varargs\n\nimport ua."
    )
  }

  it should "make a boolean setter two overloads and annotate every variadic setter" in {
    val text = flat(out("query+samples").source)
    // a default argument, not the result type of `contains`
    "Boolean = (true|false)".r.findFirstIn(text) shouldBe None
    Seq(
      "@varargs def namespace(values: Namespace*)",
      "@varargs def `type`(values: SamplesParams.Type*)",
      "@varargs def tags(values: (String | SamplesParams.Tags)*)",
      "@varargs def user(values: (UserName | UserTarget.Name | UserTarget.Ip)*)",
      "@varargs def show(values: SamplesParams.Show*)",
      "import scala.annotation.varargs"
    ).foreach(s => text should include(s))
    "\\*\\)".r.findAllMatchIn(text).size shouldBe "@varargs def".r.findAllMatchIn(text).size
    out("query+oldlist").source should not include "varargs"
  }

  it should "give no generated method or constructor a default argument" in {
    val signature = "(def [^(:=]+|class \\w+ private )\\(".r
    for path <- Seq("query+samples", "sampleedit", "query+oldlist") do
      val text = out(path).source
      for m <- signature.findAllMatchIn(text) do
        // The parameter list: from its `(` to the `)` that closes it.
        val depths = text.drop(m.end - 1).scanLeft(0) { (depth, c) =>
          if c == '(' then depth + 1 else if c == ')' then depth - 1 else depth
        }
        val list = text.slice(m.end - 1, m.end - 1 + depths.indexWhere(_ == 0, 1))
        withClue(s"$path: ${m.matched}${list.drop(1)}: ") {
          list should (startWith("(") and endWith(")"))
          "[^=!<>]=[^=>]".r.findFirstIn(list) shouldBe None
        }
  }

  it should "render a templated parameter with its variable" in {
    val text = flat(out("query+samples").source)
    text should include(
      "def contentformatSlot(slot: String, value: String | SamplesParams.ContentformatSlot): " +
        "SamplesParams"
    )
    text should include("withParam(\"smcontentformat-\" + slot, ")
  }

  it should "name enum cases, keep their wire values and leave internal values out" in {
    val source = out("query+samples").source
    val format = section(source, "enum Format", "enum ")
    cases(format) shouldBe Vector("Empty", "V0_10", "None", "Old", "TextXWiki", "Vector")
    flat(format) should include("\"\", \"0.10\", \"none\", \"old\", \"text/x-wiki\", \"vector\"")
    format should not include "Secret"
    format should not include "\"secret\""
    flat(format) should include("@deprecated(\"Deprecated in the MediaWiki API.\", \"\") case Old")
    cases(section(source, "enum Show", "enum ")) shouldBe Vector("NotMinor", "Minor")
  }

  /** The enum of one parameter `mode` (closed) or `tags` (open) of a module `query+x`. */
  private def enumText(open: Boolean, values: String*): String =
    val name = if open then "tags" else "mode"
    val m = listModule("x", param(1, name, "enum", values.toVector))
    section(render(m).source, if open then "enum Tags" else "enum Mode", "enum ")

  private val Qualified = Map(
    "String" -> "_root_.java.lang.",
    "Array" -> "_root_.scala.",
    "Vector" -> "_root_.scala.collection.immutable."
  )

  /** Whether the enum mentions `name` as an outside name (not its case line, not the list of cases
    * in `known`), and whether every such mention is qualified.
    */
  private def mentions(enumText: String, name: String): (Boolean, Boolean) =
    val lines = enumText.linesIterator.toVector
    val caseList = lines.indices.filter(i => i > 0 && lines(i - 1).contains("val known")).toSet
    val text = lines.indices
      .filterNot(i => caseList(i) || lines(i).trim == s"case $name")
      .map(lines)
      .mkString("\n")
    val all = s"\\b$name\\b".r.findAllMatchIn(text).size
    val qualified = (Qualified(name) + name).r.findAllMatchIn(text).size
    (all > 0, all == qualified)

  it should "write outside names plainly in an enum unless one of its cases has the name" in {
    val plain = enumText(open = false, "a", "b")
    plain should include("def wire: String")
    plain should include("Array(")
    plain should not include "_root_"

    val string = enumText(open = false, "string", "b")
    cases(string) shouldBe Vector("String", "B")
    mentions(string, "String") shouldBe (true, true)
    mentions(string, "Array") shouldBe (true, false)
    string should include("def wire: _root_.java.lang.String")
    string should include("private val wires: Array[_root_.java.lang.String] =")

    val array = enumText(open = false, "array", "b")
    cases(array) shouldBe Vector("Array", "B")
    mentions(array, "Array") shouldBe (true, true)
    mentions(array, "String") shouldBe (true, false)
    array should include("_root_.scala.Array[String] =")
    array should include("_root_.scala.Array(\"array\", \"b\")")

    val both = enumText(open = false, "string", "array")
    mentions(both, "String") shouldBe (true, true)
    mentions(both, "Array") shouldBe (true, true)
  }

  it should "qualify a name in an enum exactly when its text uses a name a case has" in {
    val standard = Seq("none", "some", "option", "vector", "seq", "int", "boolean")
    val closed = enumText(open = false, standard*)
    cases(closed) shouldBe Vector("None", "Some", "Option", "Vector", "Seq", "Int", "Boolean")
    closed should not include "_root_"

    val opened = enumText(open = true, standard*)
    "_root_\\.[\\w.]+".r.findAllIn(opened).toSet shouldBe
      Set("_root_.scala.collection.immutable.Vector")
    mentions(opened, "Vector") shouldBe (true, true)
    mentions(opened, "String") shouldBe (true, false)
    mentions(opened, "Array") shouldBe (true, false)

    val other = enumText(open = true, "other", "string")
    cases(other) shouldBe Vector("OtherValue", "String", "Other")
    other should include("case Other(value: _root_.java.lang.String)")
    mentions(other, "String") shouldBe (true, true)
    mentions(other, "Vector") shouldBe (true, false)
    mentions(other, "Array") shouldBe (true, false)

    val source = out("query+samples").source
    val format = section(source, "enum Format", "enum ")
    cases(format) should contain allOf ("None", "Vector")
    format should not include "_root_"
    format should include("def wire: String = SamplesParams.Format.wires(ordinal)")
    format should include("private val wires: Array[String] =")
    section(source, "enum Contentmodel", "enum ") should not include "_root_"
    section(source, "enum Contentmodel", "enum ") should include("val known: Vector[Contentmodel]")
  }

  it should "open an enum by the list, by submodule selection and when it has no values" in {
    val source = out("query+samples").source
    val contentmodel = section(source, "enum Contentmodel", "enum ")
    cases(contentmodel) shouldBe Vector("OtherValue", "Wikitext", "Other")
    contentmodel should include("case Other(value: String)")
    contentmodel should include("val known")
    contentmodel should include("def of")
    cases(section(source, "enum Tags", "enum ")) shouldBe Vector("Other")
    section(source, "enum Type", "enum ") should not include "Other"
    section(out("query").source, "enum List", "enum ") should include("case Other(")

    val text = flat(source)
    text should include(
      "def contentmodel(value: String | SamplesParams.Contentmodel): SamplesParams"
    )
    text should include("def tags(values: (String | SamplesParams.Tags)*): SamplesParams")
    text should include("def `type`(values: SamplesParams.Type*)")
    text should include("def format(value: SamplesParams.Format)")
  }

  it should "reach an enum's companion through the class, as a case may have the enum's name" in {
    val own = render(listModule("x", param(1, "prop", "enum", Vector("prop", "a"))))
    cases(section(own.source, "enum Prop", "enum ")) shouldBe Vector("Prop", "A")
    flat(own.source) should include(
      "def wire: String = XParams.Prop.wires(ordinal)"
    )
    val opened = render(listModule("x", param(1, "tags", "enum", Vector("tags"))))
    flat(opened.source) should include("case XParams.Tags.Other(value) => value")
    flat(opened.source) should include("case _ => XParams.Tags.wires(ordinal)")
  }

  it should "mark deprecated parameters, values and modules" in {
    val deprecated = "@deprecated(\"Deprecated in the MediaWiki API.\", \"\")"
    flat(out("query+samples").source) should include(s"$deprecated def oldkey")
    val old = flat(out("query+oldlist").source)
    old should include(s"$deprecated final class OldlistParams")
    old should include(s"$deprecated object OldlistParams")
    flat(out("query+samples").source) should not include s"$deprecated final class"
  }

  it should "put required parameters in apply and never the token" in {
    val text = flat(out("sampleedit").source)
    Seq(
      "def apply(text: String, ids: Seq[RevisionId]): SampleeditParams",
      "def token(value: String): SampleeditParams",
      "def file(fileName: String, contentType: String, bytes: Array[Byte]): SampleeditParams",
      "def expiry(value: String): SampleeditParams",
      "def expiry(at: Instant): SampleeditParams",
      "def toFiles: Vector[FilePart]",
      "def toRequest: ApiRequest",
      "Some(\"csrf\")"
    ).foreach(s => text should include(s))
    Seq("def text(", "def ids(", "def toGeneratorParams").foreach(s => text should not include s)
  }

  it should "write using in backticks as an argument and a template variable, not as a method" in {
    val text = flat(
      render(
        action(
          "probe",
          param(1, "using").copy(required = true),
          param(2, "body-{using}"),
          param(3, "x")
        )
      ).source
    )
    text should include("def apply(`using`: String): ProbeParams")
    text should include("\"using\" -> ParamValue.Single(`using`)")
    text should include("def bodyUsing(`using`: String, value: String): ProbeParams")
    text should include("\"body-\" + `using`")
    val method = flat(render(action("probe", param(1, "using"))).source)
    method should include("def using(value: String): ProbeParams")
  }

  it should "give a session action's token no session-filled shape or scaladoc" in {
    def logout(required: Boolean) = flat(
      render(
        action(
          "logout",
          param(1, "token").copy(required = required, sensitive = true, tokenType = Some("csrf"))
        ).copy(mustBePosted = true, writeRights = true)
      ).source
    )
    val required = logout(required = true)
    required should include("def apply(token: String): LogoutParams")
    required should not include "def token("
    required should not include "the session supplies it"
    required should include("tokenType = Some(\"csrf\")")
    val optional = logout(required = false)
    optional should include("def apply(): LogoutParams")
    optional should include(
      "/** `token`: string; sensitive. */ def token(value: String): LogoutParams"
    )
    optional should not include "the session supplies it"
  }

  it should "make a required token without a token type an argument of apply" in {
    val m = action(
      "checktoken",
      param(1, "type", "enum", Vector("csrf", "watch")).copy(required = true),
      param(2, "token").copy(required = true, sensitive = true)
    )
    val text =
      flat(Renderer.render("sample", "example.generated", m, ModuleNames.load(), open).source)
    text should include(
      "def apply(`type`: String | CheckTokenParams.Type, token: String): CheckTokenParams"
    )
    text should not include "def token("
    text should include("tokenType = None")
  }

  it should "make a token-typed parameter of another name an ordinary parameter" in {
    val m = action(
      "createaccount",
      param(1, "username").copy(required = true),
      param(2, "createtoken").copy(required = true, sensitive = true, tokenType = Some("account"))
    )
    val text =
      flat(Renderer.render("sample", "example.generated", m, ModuleNames.load(), open).source)
    text should include("def apply(username: String, createtoken: String): CreateAccountParams")
    text should not include "def createtoken("
    text should include("tokenType = Some(\"account\")")
  }

  it should "describe every parameter in meta" in {
    val edit = flat(out("sampleedit").source)
    edit should include("ParamMeta(\"text\", \"text\", \"text\", required = true)")
    edit should include("ParamMeta(\"ids\", \"ids\", \"integer\", required = true, multi = true)")
    edit should include(
      "ParamMeta(\"token\", \"token\", \"string\", required = true, sensitive = true)"
    )
    edit should include("ParamMeta(\"password\", \"password\", \"password\", sensitive = true)")
    edit should include("mustBePosted = true")
    edit should include("writeRights = true")
    val samples = flat(out("query+samples").source)
    samples should include(
      "ParamMeta(\"contentformat-{slot}\", \"smcontentformat-{slot}\", \"enum\", templated = true"
    )
    samples should include("ModuleGroup.List")
    samples should include("ParamMeta(\"oldkey\", \"smoldkey\", \"string\", deprecated = true)")
    "ParamMeta\\(".r.findAllMatchIn(samples).size shouldBe 17
    flat(out("main").source) should include("ModuleGroup.Main")
    flat(render(module("query+samples").copy(group = Some("submodule"))).source) should include(
      "ModuleGroup.Other(\"submodule\")"
    )
  }

  it should "keep the values and the openness of an enumeration in meta, as named arguments" in {
    val samples = flat(out("query+samples").source)
    samples should include(
      "ParamMeta(\"type\", \"smtype\", \"enum\", multi = true, values = Vector(\"file\", \"page\"))"
    )
    // internal values are left out, the others stay in the server's order
    samples should include(
      "ParamMeta(\"format\", \"smformat\", \"enum\", values = Vector(\"\", \"0.10\", \"none\", " +
        "\"old\", \"text/x-wiki\", \"vector\"))"
    )
    samples should not include "\"secret\""
    samples should include(
      "ParamMeta(\"contentmodel\", \"smcontentmodel\", \"enum\", values = Vector(\"other\", " +
        "\"wikitext\"), open = true)"
    )
    // an open enumeration with no value left names no values
    samples should include(
      "ParamMeta(\"tags\", \"smtags\", \"enum\", multi = true, open = true)"
    )
    samples should include(
      "ParamMeta(\"contentformat-{slot}\", \"smcontentformat-{slot}\", \"enum\", templated = true, " +
        "values = Vector(\"text/x-wiki\"), open = true)"
    )
    // a parameter that is not an enumeration has neither
    samples should include("ParamMeta(\"title\", \"smtitle\", \"string\")")
  }

  it should "read limits from lowlimit, highlimit, max and highmax" in {
    val source = out("query+samples").source
    docOf(source, "def limit(") should (include("500") and include("5000"))
    docOf(source, "def namespace(") should (include("50") and include("500"))
  }

  it should "drop the method of a parameter the snapshot no longer has, and nothing else" in {
    val full = module("query+samples")
    val less = full.copy(parameters = full.parameters.filterNot(_.name == "start"))
    def defs(text: String) = text.linesIterator.map(_.trim).filter(_.startsWith("def ")).toSet
    val without = render(less, sampleIds, sampleTitles).source
    without should not include "def start("
    defs(without) shouldBe defs(out("query+samples").source).filterNot(_.startsWith("def start("))
  }

  it should "stop when two members get one name" in {
    val dash = failure(listModule("x", param(1, "offset-dir"), param(2, "offset_dir")))
    dash should (include("query+x") and include("offset-dir") and include("offset_dir"))
    val max = failure(listModule("x", param(1, "limit", "limit"), param(2, "limitMax")))
    max should (include("query+x") and include("\"limit\"") and include("limitMax"))
  }

  it should "stop on any two members, types or arguments with one name" in {
    val camel = failure(listModule("x", param(1, "a-b"), param(2, "aB")))
    camel should (include("\"a-b\"") and include("\"aB\""))
    val overloads = failure(listModule("x", param(1, "expiry", "expiry"), param(2, "expiry_")))
    overloads should (include("\"expiry\"") and include("\"expiry_\""))
    val flags =
      failure(listModule("x", param(1, "minor", "boolean"), param(2, "minor_", "boolean")))
    flags should (include("\"minor\"") and include("\"minor_\""))
    val all = failure(
      listModule(
        "x",
        param(1, "ns", "namespace").copy(multi = true, allSpecifier = Some("*")),
        param(2, "nsAll")
      )
    )
    all should (include("\"ns\"") and include("\"nsAll\""))
    val args = failure(
      action("y", param(1, "a-b").copy(required = true), param(2, "a_b").copy(required = true))
    )
    args should (include("\"a-b\"") and include("\"a_b\""))
    val types = failure(
      listModule("x", param(1, "aB", "enum", Vector("p")), param(2, "AB", "enum", Vector("q")))
    )
    types should (include("query+x") and include("\"aB\"") and include("\"AB\"") and include("AB"))
    val own = failure(listModule("x", param(1, "x-params", "enum", Vector("p"))))
    own should (include("XParams") and include("\"x-params\""))
    val caseOfClass = failure(listModule("x", param(1, "mode", "enum", Vector("x-params"))))
    caseOfClass should (include("\"mode\"") and include("\"x-params\"") and include("XParams"))
    val used = failure(listModule("x", param(1, "ParamsSupport")))
    used should (include("ParamsSupport") and include("query+x"))
    val variable = failure(listModule("x", param(1, "text-{value}")))
    variable should (include("\"text-{value}\"") and include("value"))
  }

  it should "stop on colliding cases of a closed enum and leave them out of an open one" in {
    val closed = failure(listModule("x", param(1, "mode", "enum", Vector("a-b", "a_b", "c"))))
    closed should (include("query+x") and include("open-enums.tsv") and include("\"a-b\"") and
      include("\"a_b\""))

    val opened = render(listModule("x", param(1, "tags", "enum", Vector("a-b", "a_b", "c"))))
    val tags = section(opened.source, "enum Tags", "enum ")
    cases(tags) shouldBe Vector("C", "Other")
    tags should include("// ")
    tags should (include("a-b") and include("a_b"))
    flat(tags) should include("Array(\"c\")")
    opened.warnings should have size 1
    opened.warnings.head should (include("query+x") and include("a-b") and include("a_b"))
  }

  it should "turn a naming failure into a GenerationError that names the module and the input" in {
    val noWord = failure(listModule("x", param(1, "--")))
    noWord should (include("query+x") and include("\"--\""))
    val noVariable = failure(listModule("x", param(1, "text-{ }")))
    noVariable should (include("query+x") and include("text-{ }"))
    val className = failure(action("2fa", param(1, "x")))
    className should include("2fa")
    val pkg = the[GenerationError] thrownBy
      Renderer.render("sample", "example.class", module("query+samples"), names, open)
    pkg.getMessage should include("example.class")
  }

  it should "turn any naming exception of the module into a GenerationError that names it" in {
    // the whole-module guard `render` wraps around everything that is not guarded more closely
    val e = the[GenerationError] thrownBy
      Renderer.guarded("query+x", "the module")(throw IllegalArgumentException("boom"))
    e.getMessage shouldBe "query+x: the module: boom"
    e.getCause shouldBe a[IllegalArgumentException]
  }

  it should "report an unknown type and render it as a string" in {
    val odd = render(listModule("odd", param(1, "shape", "polygon")))
    flat(odd.source) should include("def shape(value: String): OddParams")
    odd.warnings.exists(w => w.contains("shape") && w.contains("polygon")) shouldBe true
  }

  it should "write an unknown type name in the scaladoc as an inert code span" in {
    val hostile = "poly*/gon @see `x` $y"
    val doc = docOf(render(listModule("odd", param(1, "shape", hostile))).source, "def shape(")
    flat(doc) should include("`xxshape`: `poly*&#47;gon &#64;see &#96;x&#96; &#36;y`.")
    flat(render(listModule("odd", param(1, "shape"))).source) should include(
      "`xxshape`: string."
    )
  }

  it should "write every snapshot string as a literal and make comment text inert" in {
    val hostile = "a\"b\\c*/d/*e`f@g$h\ni\\u0041j‮k l"
    val m = listModule(
      "x",
      param(1, "title").copy(default = Some(hostile), subtypes = Vector("x*/y")),
      param(2, "mode", "enum", Vector(hostile, "plain")),
      param(3, "body-{slot}")
    ).copy(prefix = "p\"$q")
    val source = render(m).source
    source should include(Naming.stringLiteral("p\"$qtitle"))
    source should include(Naming.stringLiteral(hostile))
    source should include("\"p\\\"$qbody-\" + slot")
    val doc = docOf(source, "def title(").trim
    doc.linesIterator.drop(1).foreach(line => line.trim should startWith("*"))
    doc.count(_ == '`') % 2 shouldBe 0
    doc should include("*&#47;")
    doc should include("&#47;*")
    doc.indexOf("*/") shouldBe doc.length - 2
    doc should not include "/*e"
    Seq("@", "$", "\\", "‮", " ").foreach(s => doc should not include s)
    ScalaText.comment(hostile) shouldBe
      "a\"b&#92;c*&#47;d&#47;*e&#96;f&#64;g&#36;h&#x0A;i&#92;u0041j&#x202E;k&#x2028;l"
  }

  it should "keep a module path inside the header comment" in {
    val m = listModule("x", param(1, "title")).copy(path = "query+x\nobject Evil */")
    val lines = render(m).source.linesIterator.toVector
    lines.take(2).foreach(_ should startWith("// "))
    lines(2) shouldBe "package example.generated"
    lines.head should include("query+x&#x0A;object Evil *&#47;.json.")
  }

  it should "take templates from the model and never re-read a prefix" in {
    def templatedIn(prefix: String, name: String) =
      val m = listModule("x", param(1, name)).copy(prefix = prefix)
      flat(render(m).source)
    templatedIn("a${x}b", "body-{slot}") should include(
      "def bodySlot(slot: String, value: String): XParams = withParam(\"a${x}bbody-\" + slot, "
    )
    templatedIn("{", "body-{slot}") should include("withParam(\"{body-\" + slot, ")
    templatedIn("{z}", "body-{slot}") should include("withParam(\"{z}body-\" + slot, ")

    val plainParams = Vector(param(1, "a${x}b"), param(2, "{z}"))
    val plain = flat(render(listModule("x").copy(parameters = plainParams)).source)
    plain should include(
      "def aXB(value: String): XParams = withParam(\"xxa${x}b\", ParamValue.Single(value))"
    )
    plain should include(
      "def z(value: String): XParams = withParam(\"xx{z}\", ParamValue.Single(value))"
    )
    plain should include("ParamMeta(\"a${x}b\", \"xxa${x}b\", \"string\")")
    plain should not include "x: String"
  }

  it should "stop when the model's variables are not tokens of the name" in {
    val model = ApiModel.module(listModule("x", param(1, "body-{slot}")), open)
    def with_(vars: Vector[String]) =
      model.copy(templated = model.templated.map(_.copy(templateVars = vars)))
    def failureOf(vars: Vector[String]) =
      (the[GenerationError] thrownBy Renderer
        .render("sample", "example.generated", with_(vars), names)).getMessage
    // the wrong count, the right count with another name, and none at all
    failureOf(Vector("a", "b")) should (include("query+x") and include("\"body-{slot}\""))
    failureOf(Vector("other")) should (include("query+x") and include("\"body-{slot}\""))
    failureOf(Vector.empty) should include("\"body-{slot}\"")
  }

  it should "treat a brace that is not a declared variable as text" in {
    def wire(name: String, vars: String*) =
      val m = listModule("x", param(1, name)).copy(prefix = "xx")
      val model = ApiModel.module(m, open)
      val set = model.copy(templated = model.templated.map(_.copy(templateVars = vars.toVector)))
      flat(Renderer.render("sample", "example.generated", set, names).source)
    wire("b{-{slot}", "slot") should include("\"xxb{-\" + slot")
    wire("ba${x}b-{slot}", "slot") should (include("\"xxba${x}b-\" + slot") and
      not include "def baXB(x:")
  }

  it should "write a templated wire name as literals and variables, whatever the text holds" in {
    def wire(prefix: String, name: String) =
      val m = listModule("x", param(1, name)).copy(prefix = prefix)
      val setter = "= withParam\\((.+?), ParamValue\\.Single\\(value\\)\\)".r
      setter.findFirstMatchIn(flat(render(m).source)).map(_.group(1)).getOrElse(fail("no setter"))
    wire("p$q", "body-{slot}") shouldBe "\"p$qbody-\" + slot"
    wire("p\\q", "body-{slot}") shouldBe "\"p\\\\qbody-\" + slot"
    wire("sm", "x$underlying-{slot}") shouldBe "\"smx$underlying-\" + slot"
    wire("sm", "x\\y-{slot}") shouldBe "\"smx\\\\y-\" + slot"
    wire("", "{slot}-x") shouldBe "slot + \"-x\""
    wire("sm", "a-{one}-b-{two}") shouldBe "\"sma-\" + one + \"-b-\" + two"
    wire("", "{one}{two}") shouldBe "one + two"
  }

  it should "import only what the class uses" in {
    val bare = render(action("bare")).source
    bare should not include "ParamMeta"
    bare should include("parameters = Vector.empty")
    // One line a package, as OrganizeImports (groupedImports = Merge) has them.
    bare should include(
      "import ua.org.wikimedia.mediawiki4s.modules.{ModuleGroup, ModuleMeta, ParamsSupport}\n"
    )
    out("query+oldlist").source should include(
      "import ua.org.wikimedia.mediawiki4s.modules.{ModuleGroup, ModuleMeta, ParamMeta, " +
        "ParamsSupport}\n"
    )
  }

  it should "import one name plainly, several in braces and more than five as a wildcard" in {
    val pkg = "ua.org.wikimedia.mediawiki4s.api"
    Renderer.importOf(pkg, Vector.empty) shouldBe None
    Renderer.importOf(pkg, Vector("ApiRequest")) shouldBe Some(s"import $pkg.ApiRequest")
    Renderer.importOf(pkg, Vector("A", "B", "C", "D", "E")) shouldBe
      Some(s"import $pkg.{A, B, C, D, E}")
    Renderer.importOf(pkg, Vector("A", "B", "C", "D", "E", "F")) shouldBe Some(s"import $pkg.*")
  }

  it should "sample every setter once in the example" in {
    flat(out("sampleedit").example) shouldBe
      "SampleeditParams(\"x\", Seq(RevisionId(7))).file(\"example.bin\", \"application/octet-stream\", " +
      "Array[Byte](1)).password(\"x\").expiry(\"x\").token(\"x\")"
    val samples = out("query+samples").example
    Seq(
      ".limit(7)",
      ".`export`()",
      ".contentformatSlot(\"main\", SamplesParams.ContentformatSlot.TextXWiki)",
      ".format(SamplesParams.Format.Empty)",
      ".start(Instant.parse(\"2026-01-02T03:04:05Z\"))",
      ".namespace(Namespace.Main)",
      ".pageid(PageId(7))"
    ).foreach(s => samples should include(s))
    samples should startWith("SamplesParams().title(PageTitle(\"x\"))")
    Seq(".tags(", "Max", "All").foreach(s => samples should not include s)
  }

  it should "write a single-valued namespace setter taking a Namespace, and import it" in {
    val text = flat(render(listModule("x", param(1, "ns", "namespace"))).source)
    text should include("def ns(value: Namespace): XParams =")
    text should include("withParam(\"xxns\", ParamValue.Single(value.value.toString))")
    text should include("import ua.org.wikimedia.mediawiki4s.title.Namespace")
  }

  it should "not import Namespace into a class without a namespace parameter" in {
    render(listModule("x", param(1, "name"))).source should not include "title.Namespace"
  }

  "doc" should "keep a one-line text on one line and fill a long one as before" in {
    ScalaText.doc("  ", "Short.") shouldBe "  /** Short. */"
    val long = ScalaText.doc("  ", ("word " * 30).trim)
    long should startWith("  /** word word")
    long.linesIterator.drop(1).toVector.init.foreach(_ should startWith("    * "))
    long should endWith("\n    */")
  }

  it should "give every line of a text of several lines its asterisk" in {
    ScalaText.doc("  ", "One.\n\nTwo.\n- three\n- four") shouldBe
      "  /** One.\n    *\n    * Two.\n    * - three\n    * - four\n    */"
  }

  it should "indent the continuation of a long list item under its text" in {
    val item = ScalaText.doc("", "Head.\n- " + ("word " * 30).trim)
    item should include("\n  * - word word")
    item should include("\n  *   word")
    item.linesIterator.forall(_.length <= ScalaText.MaxColumn) shouldBe true
  }

  it should "break a comment terminator or opener that two safe pieces form when joined" in {
    val joined = ScalaText.doc("  ", "ends in *" + "/ and starts with /" + "* here")
    joined should include("*&#47;")
    joined should include("&#47;*")
    joined
      .drop("  /**".length)
      .dropRight("*/".length) should (not include "*/" and not include "/*")
  }
