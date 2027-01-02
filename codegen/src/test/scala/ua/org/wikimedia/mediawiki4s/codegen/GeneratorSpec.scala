package ua.org.wikimedia.mediawiki4s.codegen

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import TestModules.{
  action,
  commentProblems,
  flat,
  golden,
  goldenWithoutHelp,
  module,
  param,
  sample,
  sampleIds,
  sampleSums,
  sampleTitles
}

class GeneratorSpec extends AnyFlatSpec with Matchers:

  private val open = OpenEnums.load()
  private val names = ModuleNames.parse("")
  private val g =
    Generator.generate(sample, names, open, sampleIds, sampleTitles, sampleSums, Map.empty)

  private def failure(set: SnapshotSet, names: ModuleNames = names): String =
    (the[GenerationError] thrownBy Generator.generate(
      set,
      names,
      open,
      sampleIds,
      sampleTitles,
      Map.empty
    )).getMessage

  "generate" should "render every module that is not internal and not a format" in {
    g.main.keySet shouldBe Set(
      "MainParams.scala",
      "QueryParams.scala",
      "OldlistParams.scala",
      "SamplesParams.scala",
      "SampleeditParams.scala",
      "SampleRegistry.scala"
    )
    g.test.keySet shouldBe Set("SampleRegistryExamples.scala")
  }

  it should "give each module file the text of the renderer" in {
    g.main("SamplesParams.scala") shouldBe golden("SamplesParams")
    g.main("SampleeditParams.scala") shouldBe golden("SampleeditParams")
    g.main("OldlistParams.scala") shouldBe golden("OldlistParams")
  }

  it should "produce the reviewed registry and examples" in {
    g.main("SampleRegistry.scala") shouldBe golden("SampleRegistry")
    g.test("SampleRegistryExamples.scala") shouldBe golden("SampleRegistryExamples")
    val registry = flat(g.main("SampleRegistry.scala"))
    registry should include("object SampleRegistry extends ModuleSet")
    registry should include(
      "MainParams.meta, QueryParams.meta, OldlistParams.meta, SamplesParams.meta, SampleeditParams.meta"
    )
  }

  it should "add a binding for each module that has a metadata file, and change nothing else" in {
    val set = sample.copy(config = sample.config.copy(pkg = "ua.org.wikimedia.mediawiki4s.sample"))
    def generated(bindings: BindingFile*) =
      Generator.generate(
        set,
        names,
        open,
        sampleIds,
        sampleTitles,
        sampleSums,
        IdKeys.Empty,
        bindings.toVector,
        Map.empty
      )
    val line = Vector(
      "id",
      "-",
      "-",
      "ids",
      "PageId",
      "always",
      "-",
      "-",
      "source/source/source",
      "The id.",
      "-"
    )
    val text = s"""# rows: query.samples[]
                  |# generator: true
                  |# default: ids
                  |# checked: no, made up
                  |key\tgroup\tfield\tprop\ttype\tpresence\tsince\tcolumn\tbasis\tdoc\tnote
                  |${line.mkString("\t")}
                  |""".stripMargin
    val file = BindingFile.parse("query+samples", text)
    val without = generated()
    without.main.keySet should not contain "SamplesBinding.scala"
    val bound = generated(file)
    bound.main - "SamplesBinding.scala" shouldBe without.main
    bound.copy(main = without.main) shouldBe without
    bound.main("SamplesBinding.scala") should include("object SamplesBinding:")
    (the[GenerationError] thrownBy generated(file.copy(path = "query+nothing"))).getMessage shouldBe
      "bindings/sample/query+nothing.tsv: the set generates no such module"
  }

  it should "put the module's description, URLs and examples in the class scaladoc" in {
    g.main("SamplesParams.scala") should include("/** Lists samples")
    g.main("SamplesParams.scala") should include(
      "@see [[https://www.mediawiki.org/wiki/API:Samples]]"
    )
  }

  it should "put a value's text on its enum case" in {
    g.main("SamplesParams.scala") should include regex "/\\*\\* Only the id\\. \\*/\\n\\s+case Ids"
  }

  it should "link a module of another set through the classes it is given, qualified" in {
    val help = sample.help("query+samples")
    val linking = help.copy(description =
      Some(HelpEntry("See [[Special:ApiHelp/query+elsewhere|elsewhere]].", Vector.empty))
    )
    val set = sample.copy(help = sample.help + ("query+samples" -> linking))
    Generator
      .generate(set, names, open, sampleIds, sampleTitles, Map.empty)
      .main("SamplesParams.scala") should
      include("/** See `query+elsewhere`.")
    val linked = Map("query+elsewhere" -> "example.core.ElsewhereParams")
    Generator
      .generate(set, names, open, sampleIds, sampleTitles, linked)
      .main("SamplesParams.scala") should
      include("/** See [[example.core.ElsewhereParams]].")
  }

  "links" should "name each generated module's class with the set's package" in {
    val links = Generator.links(sample, names, open)
    links("query+samples") shouldBe s"${sample.config.pkg}.SamplesParams"
    links.keySet should not contain "json"
  }

  it should "render a set without help exactly as before" in {
    // As before help was read, and before the sums: the files without help are of a set
    // generated without `sum-params.tsv`, whose examples the help does not change either.
    val bare = Generator.generate(
      sample.copy(help = Map.empty),
      names,
      open,
      sampleIds,
      sampleTitles,
      Map.empty
    )
    Vector("SamplesParams", "SampleeditParams", "OldlistParams").foreach { name =>
      withClue(name)(bare.main(s"$name.scala") shouldBe goldenWithoutHelp(name))
    }
    bare.main("SampleRegistry.scala") shouldBe golden("SampleRegistry")
    bare.test shouldBe Generator
      .generate(sample, names, open, sampleIds, sampleTitles, Map.empty)
      .test
    bare.main.keySet shouldBe g.main.keySet
  }

  it should "describe each required argument the help describes as a @param of apply" in {
    flat(g.main("SampleeditParams.scala")) should include(
      "/** The required parameters; the others are set by the methods of the class. * * " +
        "@param text The new text. * @param ids The ids of the samples to edit. */ " +
        "def apply(text: String, ids: Seq[RevisionId]): SampleeditParams"
    )
    g.main("SampleeditParams.scala") should not include "Each must exist."
  }

  it should "keep dangerous text inert" in {
    val edit = g.main("SampleeditParams.scala")
    edit should include("&#47;")
    edit should include("&#64;x &#36;y")
    edit should not include "@x"
  }

  it should "close every comment of every file once, with no opener or terminator inside" in {
    val bare = Generator.generate(
      sample.copy(help = Map.empty),
      names,
      open,
      sampleIds,
      sampleTitles,
      Map.empty
    )
    (g.main ++ g.test ++ bare.main.map((name, text) => s"bare $name" -> text)).foreach {
      (name, text) => withClue(name)(commentProblems(text) shouldBe empty)
    }
  }

  it should "link a module of the set to its class and write any other module as code" in {
    val samples = g.main("SamplesParams.scala")
    samples should include("[[SampleeditParams]]")
    samples should include("[[OldlistParams]]")
    val edit = g.main("SampleeditParams.scala")
    edit should include("`secretaction`")
    edit should include("`query+tokens`")
    edit should not include "[[Secret"
  }

  it should "list the modules only: the lookup comes from ModuleSet" in {
    g.main("SampleRegistry.scala") should not include "def get"
  }

  it should "name the manifest in both headers and no other path" in {
    val header =
      "// Generated by `sbt generateModules` from snapshots/sample/manifest.json.\n" +
        "// Do not edit: change the snapshot or the generator, then regenerate.\n" +
        "package example.generated\n"
    g.main("SampleRegistry.scala") should startWith(header)
    g.test("SampleRegistryExamples.scala") should startWith(header)
    (g.main.values ++ g.test.values).foreach(_ should startWith(Output.Header))
  }

  it should "silence the deprecation of a deprecated module in both objects" in {
    g.main("SampleRegistry.scala") should (include("import scala.annotation.nowarn\n") and
      include("@nowarn(\"cat=deprecation\")\nobject SampleRegistry extends ModuleSet"))
    g.test("SampleRegistryExamples.scala") should (include("import scala.annotation.nowarn\n") and
      include("@nowarn(\"cat=deprecation\")\nobject SampleRegistryExamples"))
  }

  it should "list the file parts of an upload module only" in {
    val examples = flat(g.test("SampleRegistryExamples.scala"))
    examples should include(".toFiles.map(_.name)")
    ".toFiles".r.findAllMatchIn(examples).size shouldBe 1
  }

  it should "give every example the wire values of its generated enums and its request" in {
    val examples = flat(g.test("SampleRegistryExamples.scala"))
    // a closed enum is read through `values`, an open one through `known`; templated names keep {var}
    examples should include("\"smtype\" -> SamplesParams.Type.values.toVector.map(_.wire)")
    examples should include("\"smcontentmodel\" -> SamplesParams.Contentmodel.known.map(_.wire)")
    examples should include("\"smtags\" -> SamplesParams.Tags.known.map(_.wire)")
    examples should include(
      "\"smcontentformat-{slot}\" -> SamplesParams.ContentformatSlot.known.map(_.wire)"
    )
    // an action has a request, a module of another group none
    examples should include("() => Some((SampleeditParams(")
    "\\(\\) => None".r.findAllMatchIn(examples).size shouldBe 3
    "\\(\\) => Some\\(".r.findAllMatchIn(examples).size shouldBe 2
  }

  it should "give byte-identical output whatever the order of the input" in {
    Generator.generate(
      sample.copy(modules = sample.modules.reverse),
      names,
      open,
      sampleIds,
      sampleTitles,
      sampleSums,
      Map.empty
    ) shouldBe g
    Generator.generate(
      sample,
      names,
      open,
      sampleIds,
      sampleTitles,
      sampleSums,
      Map.empty
    ) shouldBe g
  }

  it should "carry no timestamp, host, user or absolute path" in {
    val text = (g.main.values ++ g.test.values).mkString("\n")
    text should not include sys.props("user.dir")
    text should not include sys.props("user.name")
    text should not include sample.manifest.date.toString
  }

  it should "stop when two modules get one class name" in {
    val clash = module("query+samples").copy(path = "samples", group = Some("action"))
    val e = failure(sample.copy(modules = sample.modules :+ clash))
    e should include("query+samples")
    e should include("samples")
    e should include("module-names.tsv")
  }

  it should "stop when a module's class file is the registry file" in {
    val registry = sample.copy(config = sample.config.copy(registry = "SamplesParams"))
    failure(registry) should (include("SamplesParams") and include("query+samples"))
  }

  it should "stop when the registry is not an identifier" in {
    failure(sample.copy(config = sample.config.copy(registry = "Bad Name"))) should include(
      "Bad Name"
    )
  }

  it should "write nothing for a set with no generated module" in {
    val none = sample.copy(modules = sample.modules.filterNot(ApiModel.isGenerated))
    Generator.generate(none, names, open, sampleIds, sampleTitles, Map.empty) shouldBe
      Generated(Map.empty, Map.empty, Vector.empty, None)
  }

  it should "collect the warnings of the modules, each with its module path" in {
    val odd = action("oddaction", param(1, "x", typeName = "quantum"))
    val warnings =
      Generator
        .generate(
          sample.copy(modules = sample.modules :+ odd),
          names,
          open,
          sampleIds,
          sampleTitles,
          Map.empty
        )
        .warnings
    warnings.size shouldBe 1
    warnings.head should (startWith("oddaction: ") and include("quantum"))
    g.warnings shouldBe empty
  }

  it should "silence deprecation warnings only in a set that has something deprecated" in {
    def plain(p: SnapshotParam) = p.copy(deprecated = false, deprecatedValues = Set.empty)
    val current = sample.copy(modules =
      sample.modules
        .filterNot(_.deprecated)
        .map(m => m.copy(parameters = m.parameters.map(plain), templated = m.templated.map(plain)))
    )
    val out = Generator.generate(current, names, open, sampleIds, sampleTitles, Map.empty)
    // An unused @nowarn is itself a warning under -Wunused, fatal with -Werror.
    out.main("SampleRegistry.scala") should not include "nowarn"
    out.test("SampleRegistryExamples.scala") should not include "nowarn"
    g.main("SampleRegistry.scala") should include("nowarn")
    g.test("SampleRegistryExamples.scala") should include("nowarn")
  }

  it should "silence the examples only for something deprecated they call" in {
    def plain(p: SnapshotParam) = p.copy(deprecated = false, deprecatedValues = Set.empty)
    def withValues(deprecated: Set[String])(p: SnapshotParam) =
      if p.name == "format" then p.copy(deprecatedValues = deprecated) else plain(p)
    def examples(deprecated: Set[String]) =
      val set = sample.copy(modules =
        sample.modules
          .filterNot(_.deprecated)
          .map(m =>
            m.copy(
              parameters = m.parameters.map(withValues(deprecated)),
              templated = m.templated.map(plain)
            )
          )
      )
      Generator
        .generate(set, names, open, sampleIds, sampleTitles, Map.empty)
        .test("SampleRegistryExamples.scala")
    // The example of `format` calls its first value that is not deprecated: `old` stays unused.
    examples(Set("old")) should not include "nowarn"
    // With every value deprecated the example calls a deprecated one.
    examples(Set("", "0.10", "none", "old", "secret", "text/x-wiki", "vector")) should include(
      "@nowarn(\"cat=deprecation\")\nobject SampleRegistryExamples"
    )
  }
