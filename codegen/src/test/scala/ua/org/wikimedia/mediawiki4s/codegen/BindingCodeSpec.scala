package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.file.{Files, Path}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import TestModules.{listModule, param, resource}

class BindingCodeSpec extends AnyFlatSpec with Matchers:

  import BindingCodeSpec.*

  /** Where core's tests have the golden files: they compile them and read made-up answers. */
  private def golden(name: String): String =
    Files.readString(
      Path.of(
        s"api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/example/$name.scala"
      )
    )

  /** The golden files are formatted, where the generator's text is not yet. */
  private def unspaced(text: String): String = unwrapped(text).replaceAll("\\s+", "")

  private def line(
      key: String,
      prop: String = "ids",
      tpe: String = "String",
      presence: String = "always",
      group: String = "",
      field: Option[String] = None
  ): BindingLine =
    BindingLine(
      key,
      Cell.Settled(group),
      field,
      Cell.Settled(prop),
      Cell.Settled(tpe),
      Cell.Settled(presence),
      None,
      Vector.empty,
      Some(Basis.Source),
      Some(Basis.Source),
      Some(Basis.Source),
      "What it is.",
      ""
    )

  /** What a file of these lines renders to, with the group `ids` as the default. */
  private def rendered(lines: BindingLine*): String =
    code(entries, file(lines*))

  private def file(lines: BindingLine*): BindingFile =
    BindingFile(
      "query+entries",
      "query.entries[]",
      true,
      None,
      Some(Vector("ids")),
      Vector.empty,
      Vector.empty,
      None,
      lines.toVector
    )

  private def refused(lines: BindingLine*): String = refusedFile(entries, file(lines*))

  private def refusedFile(module: SnapshotModule, file: BindingFile): String =
    (the[GenerationError] thrownBy code(module, file)).getMessage

  private val id = line("id", tpe = "PageId")

  "BindingCode" should "render every kind of line, as core's tests compile it" in {
    val made =
      BindingFile.parse("query+entries", resource("/bindings/golden/query+entries.tsv"))
    unspaced(render(entries, made)) shouldBe unspaced(golden("EntriesBinding"))
    unspaced(params(entries).source) shouldBe unspaced(golden("EntriesParams"))
  }

  it should "refuse each open cell, all in one message" in {
    val example = BindingFile.parse("query+entries", resource("/bindings/example.tsv"))
    refusedFile(entries, example) shouldBe "bindings of query+entries: " +
      "expiry: type is open; expiry: presence is open; restrictions: type is open; " +
      "restrictions.pages: presence is open; user: group is open; value: group is open; " +
      "value: prop is open"
  }

  it should "refuse a field that has no name in Scala, and take the one the file gives" in {
    refused(id, line("size"), line("new"), line("old-id"), line("wait")) shouldBe
      "bindings of query+entries: " + Vector(
        "size: `size` is a member of every named tuple",
        "new: `new` is a keyword of Scala",
        "old-id: `old-id` is not a name in Scala",
        "wait: `wait` is a member of every object"
      ).map(_ + "; give it another in the column `field`").mkString("; ")
    rendered(id, line("size", tpe = "Long", field = Some("bytes"))) should include(
      """Fields.required[Long]("bytes", Gate.anyOf("ids"), "size")"""
    )
  }

  it should "refuse a label that a group, an object or the default has twice" in {
    refused(id, line("other", field = Some("id"))) should include("the group ids has id twice")
    refused(
      id,
      line("o", tpe = "Json"),
      line("o.a"),
      line("o.b", field = Some("a"))
    ) should include("o has a twice")
    val both = file(id, line("other", "title", field = Some("id")))
      .copy(default = Some(Vector("ids", "title")))
    refusedFile(entries, both) should include("`default` has id twice")
  }

  it should "refuse a group without a name, or with one that is none" in {
    val several = "needs the name of its group"
    refused(id, line("a", "ids|title")) should include(several)
    refused(id, line("a", "always")) should include(several)
    refused(id, line("a", group = "type")) should include("`type` is a keyword of Scala")
    refused(id, line("a", group = "default")) should include("a group is not called `default`")
  }

  it should "refuse a module that is no list" in {
    refusedFile(entries.copy(group = Some("prop")), file(id)) should include(
      "only the binding of a list is generated"
    )
    refusedFile(entries.copy(deprecated = true), file(id)) should include("is deprecated")
  }

  it should "refuse a head that is not the module's" in {
    refusedFile(entries, file(id).copy(rows = "query.others[]")) should include(
      "its rows are not under query.entries, but at query.others[]"
    )
    refusedFile(entries, file(id).copy(generator = false)) should include(
      "`generator` is false, but true in the snapshot"
    )
  }

  it should "refuse a prop value that the snapshot lacks" in {
    refused(id, line("a", "ids|titel", group = "ids")) shouldBe
      "bindings of query+entries: a: titel is no value of the module's `prop`"
  }

  it should "take the groups that the default prop values bring whole, unless the file names them" in {
    val lines = Vector(
      id,
      line("a", "always", group = "base"),
      line("b", "title"),
      line("c", "user"),
      line("d", "ids", group = "mixed"),
      line("e", "comment", group = "mixed")
    )
    val own = file(lines*).copy(default = None)
    code(entries, own) should include("    base ++ ids ++ title ++ user\n")
    code(entries, own.copy(default = Some(Vector("title", "mixed")))) should include(
      "    title ++ mixed\n"
    )
    refusedFile(entries, own.copy(default = Some(Vector("titles")))) should include(
      "`default`: no group titles"
    )
    refusedFile(entries, file(id).copy(default = None)) should include(
      "the default prop value title brings no whole group"
    )
  }

  it should "refuse a nested key that its holder's line does not hold" in {
    refused(id, line("a.b")) should include("a.b: no line of the key a, which holds it")
    refused(id, line("a"), line("a.b")) should include(
      "a.b: a, which holds it, is a String, not Json"
    )
    refused(id, line("a", tpe = "Json"), line("a[].b")) should include("not Vector[Json]")
    refused(id, line("a", tpe = "Json"), line("a.b"), line("a{}.c")) should include(
      "a holds its objects in two ways"
    )
    refused(id, line("a", tpe = "Json"), line("a[][].b")) should include(
      "the objects at a[][] are read by hand"
    )
    refused(id, line("a", tpe = "Json"), line("a.b", group = "other")) should include(
      "a nested key has no group"
    )
  }

  it should "refuse an `always` in an object that other prop values bring too" in {
    val holder = line("a", "ids|title", "Json", group = "ids")
    refused(id, holder, line("a.b", "title")) should include(
      "a.b: always there, but not with every prop value of a"
    )
    rendered(id, holder, line("a.b", "title", presence = "optional")) should include(
      "b: Option[String]"
    )
  }

  it should "read `actor` from the key `user` alone" in {
    refused(id, line("a", tpe = "actor")) should include("is the type of a key `user`")
    refused(id, line("user", tpe = "Vector[actor]")) should include("no array is read as")
    rendered(id, line("user", tpe = "actor")) should include(
      """BindingSupport.requiredActorByFlags("user", Gate.anyOf("ids"))"""
    )
  }

  it should "leave out the forms without params where the module needs an argument" in {
    val asking =
      entries.copy(parameters = entries.parameters :+ param(9, "search").copy(required = true))
    val text = code(asking, file(id))
    text should not include "def apply()"
    text should not include "EntriesParams()"
    text should include("params: EntriesParams")
  }

  it should "send no limit, and be no generator, where the module has none" in {
    val module = entries.copy(
      generator = false,
      parameters = entries.parameters.filter(_.name != "limit")
    )
    val text = code(module, file(id).copy(generator = false))
    text should include("selectedList(EntriesParams.meta, fields, params.toParams)")
    text should not include "sized"
    text should not include "GeneratorModule"
  }

  it should "write the doc, the prop values and what none means, and never the note" in {
    def made(change: BindingLine => BindingLine) = rendered(id, change(line("a", "title")))
    val noted = made(_.copy(doc = "See @me and `x`.", note = "the place in the PHP"))
    noted should include("/** See &#64;me and &#96;x&#96;. `enprop=title`. */")
    noted should not include "the PHP"
    TestModules.commentProblems(noted) shouldBe empty
    val none = "None where the wiki has none or does not show it"
    made(identity) should not include none
    made(_.copy(presence = Cell.Settled("flag"), tpe = Cell.Settled("Boolean"))) should
      not include none
    unwrapped(made(_.copy(presence = Cell.Settled("optional")))) should include(
      s"/** What it is. `enprop=title`. $none. */"
    )
    unwrapped(made(_.copy(since = Some("1.41")))) should include(
      "/** What it is. `enprop=title`. None before MediaWiki 1.41. */"
    )
    unwrapped(
      made(_.copy(since = Some("1.41"), presence = Cell.Settled("optional")))
    ) should include(s"/** What it is. `enprop=title`. $none, and before MediaWiki 1.41. */")
  }

  it should "tell alternatives from what has to be asked for together" in {
    def brought(prop: String) =
      unwrapped(rendered(id, line("a", prop, "Boolean", "flag", group = "seen")))
        .split("What it is\\.")
        .last
        .takeWhile(_ != '*')
        .trim
    brought("ids|title") shouldBe "`enprop=ids` or `enprop=title`."
    brought("ids|title|user") shouldBe "`enprop=ids`, `enprop=title` or `enprop=user`."
    brought("ids&comment") shouldBe "`enprop=ids` and `enprop=comment`."
    brought("ids&comment&user") shouldBe "`enprop=ids`, `enprop=comment` and `enprop=user`."
    brought("ids|title&user|userid") shouldBe
      "`enprop=ids` or `enprop=title`, and `enprop=user` or `enprop=userid`."
    brought("comment&ids|title") shouldBe
      "`enprop=comment`, and `enprop=ids` or `enprop=title`."
  }

  it should "say of a flag that a later version added when it is none" in {
    def made(presence: String) = unwrapped(
      rendered(id, line("a", "title", "Boolean", presence).copy(since = Some("1.41")))
    )
    made("flag") should include("None where it is not set, and before MediaWiki 1.41. */")
    // it is sent as false, so a missing one is an older wiki's
    made("always") should include("`enprop=title`. None before MediaWiki 1.41. */")
  }

  it should "refuse a key that needs a parameter which its doc does not name" in {
    val one = line("a", "title", presence = "optional").copy(note = "why; needs: enactive, enall")
    refused(id, one) shouldBe "bindings of query+entries: " +
      "a: it needs the parameter enactive, which its `doc` does not name; " +
      "a: it needs the parameter enall, which its `doc` does not name"
    refused(id, one.copy(doc = "What it is, with `enactives` and `enall`.")) should include(
      "the parameter enactive,"
    )
    rendered(id, one.copy(doc = "What it is, with enactive and enall.")) should include("val title")
  }

  it should "escape what it quotes of the file" in {
    val odd = "a\u202eb"
    val escaped = "a\\u202eb"
    def both(message: String) =
      message should include(escaped)
      message should not include odd
    both(refused(id, line(odd).copy(doc = "")))
    both(refused(id, line(odd).copy(presence = Cell.Open(None))))
    both(refused(id, line("a", odd)))
    both(
      (the[GenerationError] thrownBy render(
        reports,
        fixed.copy(lines = Vector(line(odd)))
      )).getMessage
    )
    both((the[GenerationError] thrownBy render(entries, file(id).copy(rows = odd))).getMessage)
  }

  /** The text with each comment on one line. */
  private def unwrapped(text: String): String =
    text.replaceAll("""\n\s*(?:\* ?(?!/)|(?=\*/))""", " ")

  it should "refuse a field without a doc, a nested one too" in {
    refused(id, line("a", "title").copy(doc = "")) shouldBe
      "bindings of query+entries: a: no `doc`: it says what the value means"
    refused(id, line("o", "title", "Json"), line("o.b", "title").copy(doc = "")) should include(
      "o.b: no `doc`"
    )
  }

  it should "refuse a file whose groups were not checked, or have changed since" in {
    def refusedAs(checked: Option[Checked]) =
      (the[GenerationError] thrownBy render(entries, file(id).copy(checked = checked))).getMessage
    refusedAs(None) should include("no `# checked: …`: run scripts/binding-rows.sh check")
    refusedAs(Some(Checked.By("0123456789abcdef"))) should include(
      "the groups have changed since they were checked: run scripts/binding-rows.sh check"
    )
    val print = file(id).fingerprint
    render(entries, file(id).copy(checked = Some(Checked.By(print)))) should include("val ids")
    render(entries, file(id).copy(checked = Some(Checked.Unchecked("a pack's")))) should
      include("val ids")
  }

  it should "ask for one alternative of each part, and for none of a part that is always there" in {
    def gate(prop: String) =
      val made = rendered(id, line("a", prop, "Boolean", "flag", group = "seen"))
      made.linesIterator.find(_.contains("Fields.flag(\"a\"")).map(_.trim)
    gate("ids|title&user|userid") shouldBe
      Some("""Fields.flag("a", Gate.parts(Seq("ids", "title"), Seq("user", "userid")))""")
    gate("always&user|userid") shouldBe Some("""Fields.flag("a", Gate.anyOf("user", "userid"))""")
    gate("always") shouldBe Some("""Fields.flag("a", Gate.Always)""")
    refused(id, line("a", "ids&titel", group = "seen")) should include(
      "a: titel is no value of the module's `prop`"
    )
    // the default brings a group whole only with every part of it
    val two =
      file(id, line("a", "ids&comment", group = "seen"), line("b", "ids&title", group = "two"))
        .copy(default = None)
    val asked = entries.copy(parameters =
      entries.parameters.map(p =>
        if p.name == "prop" then p.copy(default = Some("ids|title")) else p
      )
    )
    code(asked, two) should include("    ids ++ two\n")
  }

  it should "read a boolean that is always sent as false where it is missing" in {
    rendered(id, line("a", "title", "Boolean")) should include("""Fields.flag("a", """)
    val since = rendered(id, line("a", "title", "Boolean").copy(since = Some("1.41")))
    since should include("""Fields.optional[Boolean]("a", """)
    rendered(id, line("a", "title", "Boolean", "flag").copy(since = Some("1.41"))) should
      include("""Fields.optional[Boolean]("a", """)
    rendered(id, line("a", "title").copy(since = Some("1.41"))) should
      include("""Fields.optional[String]("a", """)
  }

  it should "make an enum of a closed list, and take a shared type from its place" in {
    val list = ClosedList("Kind", Vector("edit", "new page"))
    val made = code(
      entries,
      file(id, line("a", "title", "one-of:Kind")).copy(lists = Vector(list))
    )
    made should include("enum Kind(val wire: String):")
    made should include("""case NewPage extends Kind("new page")""")
    made should include("""Fields.required[Kind]("a", """)
    refusedFile(
      entries,
      file(id, line("a", "title", "one-of:Kind"))
        .copy(lists = Vector(list.copy(values = Vector("new page", "new_page"))))
    ) should include("Kind: two values would be the case NewPage")
    refusedFile(
      entries,
      file(id, line("a", "title", "one-of:Entries"))
        .copy(lists = Vector(ClosedList("EntriesO", Vector("x")), list))
        .copy(lines = Vector(id, line("o", "title", "Json"), line("o.b", "title")))
    ) should include("two types would be called EntriesO")
    rendered(id, line("a", "title", "ChangeType")) should include(
      "import ua.org.wikimedia.mediawiki4s.modules.RecentChanges.ChangeType"
    )
    refused(id, line("a", "title", "OtherType")) should include(
      "a: bindings/shared.tsv has no type OtherType"
    )
  }

  /** A made-up list without a `prop` parameter, whose rows are not under its own name. */
  private val fixed =
    BindingFile.parse("query+reports", resource("/bindings/golden/query+reports.tsv"))

  it should "render a fixed row at a nested path, as core's tests compile it" in {
    unspaced(render(reports, fixed)) shouldBe unspaced(golden("ReportsBinding"))
    unspaced(params(reports).source) shouldBe unspaced(golden("ReportsParams"))
  }

  it should "refuse a fixed row without a name, with a group or a prop, and a name elsewhere" in {
    def refusedFixed(change: BindingFile => BindingFile) =
      (the[GenerationError] thrownBy render(reports, change(fixed))).getMessage
    refusedFixed(_.copy(model = None)) should include("name the case class in `# model`")
    refusedFixed(_.copy(default = Some(Vector("a")))) should include("there is no `# default`")
    refusedFixed(f =>
      f.copy(lines = f.lines.map(_.copy(group = Cell.Settled("one"))))
    ) should include("pageid: a fixed row has no groups")
    refusedFixed(f =>
      f.copy(lines = f.lines.map(_.copy(prop = Cell.Settled("ids"))))
    ) should include("pageid: the module has no parameter `prop`, so its prop is `always`")
    refusedFile(entries, file(id).copy(model = Some("Entry"))) should include(
      "`# model` is for a module without a parameter `prop`"
    )
  }

object BindingCodeSpec:

  /** A made-up list, `query+entries`, in a package of core's tests. */
  val entries: SnapshotModule =
    val props = Vector("ids", "title", "user", "userid", "time", "comment", "count", "expiry") ++
      Vector("extra", "flags", "labels", "parts", "raw", "target", "kind", "change")
    listModule(
      "entries",
      param(1, "limit", "limit").copy(default = Some("10")),
      param(2, "from"),
      param(3, "prop", "enum", props).copy(multi = true, default = Some("ids|title|user"))
    ).copy(prefix = "en", generator = true)

  private val config = SetConfig(
    name = "sample",
    source = "hand-made",
    mediawiki = None,
    moduleSources = Vector("MediaWiki"),
    pkg = "ua.org.wikimedia.mediawiki4s.modules.example",
    output = "out-main",
    testOutput = "out-test",
    registry = "SampleRegistry"
  )

  private val open = OpenEnums.parse("")

  def params(module: SnapshotModule): Rendered =
    Renderer.render(config.name, config.pkg, module, ModuleNames.parse(""), open)

  def render(module: SnapshotModule, file: BindingFile): String =
    BindingCode.render(config, ApiModel.module(module, open), file, params(module))

  /** The code of the file, as if its groups had been checked. */
  def code(module: SnapshotModule, file: BindingFile): String =
    render(module, file.copy(checked = Some(Checked.By(file.fingerprint))))

  val reports: SnapshotModule =
    listModule("reports", param(1, "limit", "limit").copy(default = Some("10")), param(2, "page"))
      .copy(prefix = "rp", generator = true)
