package ua.org.wikimedia.mediawiki4s.codegen

import java.io.IOException

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.charset.StandardCharsets
import java.nio.file.attribute.FileTime
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class OutputSpec extends AnyFlatSpec with Matchers:

  private val Content = Output.Header + "x.\nclass A\n"
  private val files = Map("AParams.scala" -> Content)

  /** A fresh directory that is the only child of a fresh parent, so the parent can be compared. */
  private def temp(): Path =
    Files.createDirectory(Files.createTempDirectory("output-spec").resolve("d"))

  private def text(path: Path) = Files.readString(path, StandardCharsets.UTF_8)

  /** Every path under `root` with its kind, bytes and modification time. */
  private def state(root: Path): Vector[String] =
    if !Files.exists(root) then Vector("absent")
    else
      Using
        .resource(Files.walk(root))(_.iterator().asScala.toVector)
        .sorted
        .map { p =>
          val kind =
            if Files.isSymbolicLink(p) then "link " + Files.readSymbolicLink(p)
            else if Files.isDirectory(p) then "dir"
            else text(p) + "@" + Files.getLastModifiedTime(p).toMillis
          s"${root.relativize(p)}: $kind"
        }

  private def listing(dir: Path): Set[String] =
    Using.resource(Files.list(dir))(_.iterator().asScala.map(_.getFileName.toString).toSet)

  private def refused(dir: Path, requested: Map[String, String], mentions: String*): Unit =
    val before = state(dir.getParent)
    val e = the[GenerationError] thrownBy Output.write(dir, requested)
    mentions.foreach(m => e.getMessage should include(m))
    state(dir.getParent) shouldBe before

  "write" should "write the files" in {
    val dir = temp()
    Output.write(dir, files)
    listing(dir) shouldBe Set("AParams.scala")
    text(dir.resolve("AParams.scala")) shouldBe Content
  }

  it should "create the directory and its parents" in {
    val dir = temp().resolve("a").resolve("b")
    Output.write(dir, files)
    text(dir.resolve("AParams.scala")) shouldBe Content
  }

  it should "restore a hand-edited file and remove a stale one" in {
    val dir = temp()
    Output.write(dir, files)
    Files.writeString(dir.resolve("AParams.scala"), Output.Header + "class Edited\n")
    Files.writeString(dir.resolve("Stale.scala"), Output.Header + "class Stale\n")
    Output.write(dir, files)
    listing(dir) shouldBe Set("AParams.scala")
    text(dir.resolve("AParams.scala")) shouldBe Content
  }

  it should "not rewrite a file that already holds the content" in {
    val dir = temp()
    Output.write(dir, files)
    val file = dir.resolve("AParams.scala")
    Files.setLastModifiedTime(file, FileTime.fromMillis(1000))
    Output.write(dir, files)
    Files.getLastModifiedTime(file).toMillis shouldBe 1000
  }

  it should "write UTF-8" in {
    val dir = temp()
    Output.write(dir, Map("U.scala" -> (Output.Header + "// é\n")))
    Files.readAllBytes(dir.resolve("U.scala")) shouldBe
      (Output.Header + "// é\n").getBytes(StandardCharsets.UTF_8)
  }

  it should "refuse a Scala file it did not write and leave everything as it was" in {
    val dir = temp()
    Files.writeString(dir.resolve("Mine.scala"), "class Mine\n")
    Files.writeString(dir.resolve("Old.scala"), Output.Header + "class Old\n")
    refused(dir, files, "Mine.scala")
    text(dir.resolve("Mine.scala")) shouldBe "class Mine\n"
    listing(dir) shouldBe Set("Mine.scala", "Old.scala")
  }

  it should "refuse a hand-written file with the name of a requested one" in {
    val dir = temp()
    Files.writeString(dir.resolve("AParams.scala"), "class Mine\n")
    refused(dir, files, "AParams.scala")
  }

  it should "leave sub-directories and other files alone and not fail on them" in {
    val dir = temp()
    Files.createDirectories(dir.resolve("sub"))
    Files.writeString(dir.resolve("sub").resolve("Hand.scala"), "class Hand\n")
    Files.writeString(dir.resolve("notes.txt"), "hand\n")
    Files.writeString(dir.resolve("Hand.java"), "class Hand {}\n")
    Files.writeString(dir.resolve("Old.scala"), Output.Header + "class Old\n")
    Output.write(dir, files)
    listing(dir) shouldBe Set("sub", "notes.txt", "Hand.java", "AParams.scala")
    text(dir.resolve("sub").resolve("Hand.scala")) shouldBe "class Hand\n"
  }

  it should "refuse a requested file name that is not an identifier with .scala" in {
    val bad = Seq(
      "../Evil.scala",
      "a/B.scala",
      ".Hidden.scala",
      "A.txt",
      "A B.scala",
      "A.scala.x",
      ".scala",
      ""
    )
    for name <- bad do
      val dir = temp()
      refused(dir, Map(name -> Content), name)
    val dir = temp()
    refused(dir, Map(("A" * 195 + ".scala") -> Content), "AAAA")
  }

  it should "refuse content that does not start with the header, naming the file" in {
    val dir = temp()
    refused(dir, files ++ Map("BParams.scala" -> "class B\n"), "BParams.scala")
  }

  it should "refuse two requested names that differ only in case" in {
    val dir = temp()
    refused(dir, Map("A.scala" -> Content, "a.scala" -> Content), "A.scala")
  }

  it should "refuse a symbolic link among the files and leave everything as it was" in {
    val dir = temp()
    val target = Files.writeString(temp().resolve("T.scala"), Output.Header + "class T\n")
    Files.createSymbolicLink(dir.resolve("Link.scala"), target)
    Files.writeString(dir.resolve("Old.scala"), Output.Header + "class Old\n")
    refused(dir, files, "Link.scala")
    listing(dir) shouldBe Set("Link.scala", "Old.scala")
  }

  it should "refuse a symbolic link in the place of a requested file" in {
    val dir = temp()
    val target = Files.writeString(temp().resolve("T.scala"), "class T\n")
    Files.createSymbolicLink(dir.resolve("AParams.scala"), target)
    refused(dir, files, "AParams.scala")
    text(target) shouldBe "class T\n"
  }

  it should "refuse a directory named like a requested file" in {
    val dir = temp()
    Files.createDirectories(dir.resolve("AParams.scala"))
    refused(dir, files, "AParams.scala")
  }

  it should "refuse a directory that is a file, and one below a file" in {
    val parent = temp()
    val file = Files.writeString(parent.resolve("f"), "x")
    refused(file, files, "f")
    val below = parent.resolve("f").resolve("d")
    val e = the[GenerationError] thrownBy Output.write(below, files)
    e.getMessage should include("f")
    text(file) shouldBe "x"
  }

  private def linkTo(link: Path, target: Path): Unit =
    try Files.createSymbolicLink(link, target)
    catch case _: IOException | _: UnsupportedOperationException => cancel("no symbolic links")

  it should "refuse a directory that is a symbolic link, writing nothing into its target" in {
    val parent = temp().getParent
    val target = Files.createDirectory(parent.resolve("target"))
    linkTo(parent.resolve("link"), target)
    refused(parent.resolve("link"), files, "link")
    listing(target) shouldBe empty
  }

  it should "refuse a stale file whose name differs from a requested one only in case" in {
    val dir = temp()
    Files.writeString(dir.resolve("aparams.scala"), Output.Header + "class Old\n")
    refused(dir, files, "aparams.scala", "AParams.scala")
    listing(dir) shouldBe Set("aparams.scala")
  }

  private val Resource = DocsResource.Mark + "\"x\"}\n"

  private def refusedResource(file: Path, content: String, mentions: String*): Unit =
    val before = state(file.getParent.getParent)
    val e = the[GenerationError] thrownBy Output.apply(Output.planResource(file, content))
    mentions.foreach(m => e.getMessage should include(m))
    state(file.getParent.getParent) shouldBe before

  "planResource" should "write the file, creating its directory, and not rewrite the same bytes" in {
    val file = temp().resolve("a").resolve("docs.json")
    Output.apply(Output.planResource(file, Resource))
    text(file) shouldBe Resource
    Files.setLastModifiedTime(file, FileTime.fromMillis(1000))
    Output.apply(Output.planResource(file, Resource))
    Files.getLastModifiedTime(file).toMillis shouldBe 1000
    Output.apply(Output.planResource(file, DocsResource.Mark + "\"y\"}\n"))
    text(file) shouldBe DocsResource.Mark + "\"y\"}\n"
  }

  it should "refuse content without the generator's mark" in {
    val file = temp().resolve("docs.json")
    refusedResource(file, "{\"x\": 1}\n", "docs.json")
    refusedResource(file, " " + Resource, "docs.json")
  }

  it should "refuse a file it did not write" in {
    val file = Files.writeString(temp().resolve("docs.json"), "{\"mine\": true}\n")
    refusedResource(file, Resource, "docs.json")
    text(file) shouldBe "{\"mine\": true}\n"
  }

  it should "refuse a symbolic link in the place of the file, or as its directory" in {
    val dir = temp()
    val target = Files.writeString(temp().resolve("t.json"), Resource)
    linkTo(dir.resolve("docs.json"), target)
    refusedResource(dir.resolve("docs.json"), Resource, "docs.json")
    val parent = temp().getParent
    val outside = Files.createDirectory(parent.resolve("outside"))
    linkTo(parent.resolve("link"), outside)
    val e =
      the[GenerationError] thrownBy Output.planResource(parent.resolve("link/docs.json"), Resource)
    e.getMessage should include("link")
    listing(outside) shouldBe empty
  }

  it should "refuse a directory in the place of the file, and a file in the place of its directory" in {
    val dir = temp()
    Files.createDirectories(dir.resolve("docs.json"))
    refusedResource(dir.resolve("docs.json"), Resource, "docs.json")
    val file = Files.writeString(temp().resolve("f"), "x")
    the[GenerationError] thrownBy Output.planResource(file.resolve("docs.json"), Resource)
    the[GenerationError] thrownBy Output.planResource(file.resolve("d/docs.json"), Resource)
    text(file) shouldBe "x"
  }

  "Main.generate" should "write each set to its output and its test output" in {
    val root = sampleRoot()
    val warnings = Main.generate(root)
    warnings shouldBe empty
    Files.isRegularFile(root.resolve("out-main/SamplesParams.scala")) shouldBe true
    Files.isRegularFile(root.resolve("out-test/SampleRegistryExamples.scala")) shouldBe true
    text(root.resolve("out-docs/docs.json")) should startWith(DocsResource.Mark)
    listing(root.resolve("out-main")) should contain("SampleRegistry.scala")
    val before = state(root)
    Main.generate(root)
    state(root) shouldBe before
  }

  it should "restore and remove files in the output directories" in {
    val root = sampleRoot()
    Main.generate(root)
    val samples = root.resolve("out-main/SamplesParams.scala")
    val original = text(samples)
    Files.writeString(samples, Output.Header + "class Edited\n")
    Files.writeString(root.resolve("out-main/Stale.scala"), Output.Header + "class Stale\n")
    Main.generate(root)
    text(samples) shouldBe original
    Files.exists(root.resolve("out-main/Stale.scala")) shouldBe false
  }

  it should "generate nothing when there is no snapshots directory" in {
    val root = temp()
    Main.generate(root) shouldBe empty
    listing(root) shouldBe empty
  }

  it should "refuse an output that leaves the root, before writing anything" in {
    for out <- Seq("../outside", "/abs/out", "a/../../outside", "", ".", "a/../") do
      val root = sampleRoot(output = out)
      val before = state(root.getParent)
      val e = the[GenerationError] thrownBy Main.generate(root)
      e.getMessage should include("output")
      state(root.getParent) shouldBe before
  }

  it should "refuse a test output that leaves the root" in {
    val root = sampleRoot(testOutput = "../outside")
    val e = the[GenerationError] thrownBy Main.generate(root)
    e.getMessage should include("testOutput")
    Files.exists(root.resolve("out-main")) shouldBe false
  }

  it should "refuse a set directory whose name is not a set name" in {
    val root = sampleRoot()
    Files.move(root.resolve("snapshots/sample"), root.resolve("snapshots/bad name"))
    the[GenerationError] thrownBy Main.generate(root)
    Files.exists(root.resolve("out-main")) shouldBe false
  }

  it should "refuse two outputs that are one directory" in {
    val root = sampleRoot(testOutput = "out-main")
    the[GenerationError] thrownBy Main.generate(root)
    Files.exists(root.resolve("out-main")) shouldBe false
  }

  it should "write nothing at all when a later set fails to generate" in {
    val root = sampleRoot()
    copyTree(root.resolve("snapshots/sample"), root.resolve("snapshots/zzz"))
    val config = root.resolve("snapshots/zzz/set.json")
    Files.writeString(
      config,
      text(config)
        .replace("out-main", "z-main")
        .replace("out-test", "z-test")
        .replace("out-docs", "z-docs")
    )
    // a second module whose class name clashes with another one of the same set
    val modules = root.resolve("snapshots/zzz/modules")
    val clash = text(modules.resolve("query+samples.json"))
      .replace("\"path\": \"query+samples\"", "\"path\": \"samples\"")
    Files.writeString(modules.resolve("samples.json"), clash)
    // the golden set has help, so the new module needs a help file of its own
    val help = root.resolve("snapshots/zzz/help")
    val clashHelp = text(help.resolve("query+samples.json"))
      .replace("\"path\": \"query+samples\"", "\"path\": \"samples\"")
    Files.writeString(help.resolve("samples.json"), clashHelp)
    val manifestFile = root.resolve("snapshots/zzz/manifest.json")
    val listed = ujson.read(text(manifestFile))
    listed("modules").arr += ujson.Str("samples")
    Files.writeString(manifestFile, Snapshot.render(listed))
    val e = the[GenerationError] thrownBy Main.generate(root)
    e.getMessage should include("samples")
    Files.exists(root.resolve("out-main")) shouldBe false
    Files.exists(root.resolve("z-main")) shouldBe false
  }

  it should "write a binding from a metadata file, and nothing at all when one is refused" in {
    val root = sampleRoot()
    val bindings = root.resolve("codegen/src/main/resources/bindings")
    def metadata(name: String, presence: String, basis: String): Unit =
      val file = bindings.resolve(name)
      Files.createDirectories(file.getParent)
      val line =
        Vector(
          "id",
          "-",
          "-",
          "ids",
          "PageId",
          presence,
          "-",
          "-",
          s"source/source/$basis",
          "The id.",
          "-"
        ).mkString("\t")
      Files.writeString(
        file,
        s"""# rows: query.samples[]
           |# generator: true
           |# default: ids
           |# checked: no, made up
           |key\tgroup\tfield\tprop\ttype\tpresence\tsince\tcolumn\tbasis\tdoc\tnote
           |$line
           |""".stripMargin
      ): Unit
    def refused(): String = (the[GenerationError] thrownBy Main.generate(root)).getMessage
    metadata("sample/query+samples.tsv", "?always", "-")
    refused() shouldBe "bindings of query+samples: id: presence is open"
    Files.exists(root.resolve("out-main")) shouldBe false
    metadata("sample/query+samples.tsv", "always", "source")
    Main.generate(root)
    text(root.resolve("out-main/SamplesBinding.scala")) should include("object SamplesBinding:")
    metadata("sample/notes.txt", "always", "source")
    refused() shouldBe "bindings/sample/notes.txt is no metadata of a module"
    Files.delete(bindings.resolve("sample/notes.txt"))
    metadata("others/query+samples.tsv", "always", "source")
    refused() shouldBe "bindings/others: there is no set others"
  }

  it should "write nothing at all when a later output directory is refused" in {
    val root = sampleRoot()
    copyTree(root.resolve("snapshots/sample"), root.resolve("snapshots/zzz"))
    val config = root.resolve("snapshots/zzz/set.json")
    Files.writeString(
      config,
      text(config)
        .replace("out-main", "z-main")
        .replace("out-test", "z-test")
        .replace("out-docs", "z-docs")
    )
    Files.createDirectories(root.resolve("z-main"))
    Files.writeString(root.resolve("z-main/Mine.scala"), "class Mine\n")
    the[GenerationError] thrownBy Main.generate(root)
    Files.exists(root.resolve("out-main")) shouldBe false
    Files.exists(root.resolve("out-test")) shouldBe false
  }

  it should "leave the sets' files for a bad table, and the tables' for a bad set" in {
    val root = sampleRoot()
    val tables = root.resolve("snapshots/tables")
    copyTree(Path.of(getClass.getResource("/tables/published.tsv").toURI).getParent, tables)
    Main.generate(root)
    // a file missing from each output, which a generation that got so far would write again
    Files.delete(root.resolve("out-main/SamplesParams.scala"))
    Files.delete(root.resolve(TableRenderer.Folder).resolve("PageTable.scala"))
    val set = root.resolve("snapshots/sample/modules/query+samples.json")
    // a column that the schema lacks, and a module that is not the one its file names
    val breaks = Seq(
      (tables.resolve("created/page.sql"), "`page_id` ", "`page_other` ", "page.page_other"),
      (set, "\"path\": \"query+samples\"", "\"path\": \"query+other\"", "query+other")
    )
    for (broken, right, wrong, mentioned) <- breaks do
      withClue(broken) {
        val original = text(broken)
        Files.writeString(broken, original.replace(right, wrong))
        val before = state(root)
        // a bad table is a GenerationError, a bad module file an IllegalArgumentException
        val refusal = the[Exception] thrownBy Main.generate(root)
        refusal.getMessage should include(mentioned)
        state(root) shouldBe before
        Files.writeString(broken, original)
      }
    Main.generate(root)
    listing(root.resolve("out-main")) should contain("SamplesParams.scala")
    listing(root.resolve(TableRenderer.Folder)) should contain("PageTable.scala")
  }

  it should "refuse an output below a symbolic link, writing nothing" in {
    val root = sampleRoot(output = "link/out")
    val outside = Files.createDirectory(root.getParent.resolve("outside"))
    linkTo(root.resolve("link"), outside)
    val e = the[GenerationError] thrownBy Main.generate(root)
    e.getMessage should (include("output") and include("link"))
    listing(outside) shouldBe empty
    Files.exists(root.resolve("out-test")) shouldBe false
  }

  it should "refuse an output that is itself a symbolic link" in {
    val root = sampleRoot(output = "out-main")
    val outside = Files.createDirectory(root.getParent.resolve("outside"))
    linkTo(root.resolve("out-main"), outside)
    the[GenerationError] thrownBy Main.generate(root)
    listing(outside) shouldBe empty
  }

  it should "refuse a docsOutput outside the repository or through a link, writing nothing" in {
    for out <- Seq("../outside", "/abs/out", "a/../../outside", "", ".") do
      val root = sampleRoot(docsOutput = out)
      val before = state(root.getParent)
      val e = the[GenerationError] thrownBy Main.generate(root)
      e.getMessage should include("docsOutput")
      state(root.getParent) shouldBe before
    val root = sampleRoot(docsOutput = "link/docs")
    val outside = Files.createDirectory(root.getParent.resolve("outside"))
    linkTo(root.resolve("link"), outside)
    val e = the[GenerationError] thrownBy Main.generate(root)
    e.getMessage should (include("docsOutput") and include("link"))
    listing(outside) shouldBe empty
    Files.exists(root.resolve("out-main")) shouldBe false
  }

  it should "leave every file as it was when the resource cannot be written" in {
    val root = sampleRoot()
    Main.generate(root)
    val samples = root.resolve("out-main/SamplesParams.scala")
    Files.writeString(samples, Output.Header + "class Edited\n")
    Files.writeString(root.resolve("out-docs/docs.json"), "{\"mine\": true}\n")
    val before = state(root)
    val e = the[GenerationError] thrownBy Main.generate(root)
    e.getMessage should include("docs.json")
    state(root) shouldBe before
    val fresh = sampleRoot()
    Files.writeString(fresh.resolve("out-docs"), "a file\n")
    the[GenerationError] thrownBy Main.generate(fresh)
    Files.exists(fresh.resolve("out-main")) shouldBe false
    Files.exists(fresh.resolve("out-test")) shouldBe false
  }

  it should "refuse a docsOutput that is the output of another set or kind of file" in {
    val root = sampleRoot(docsOutput = "out-main")
    the[GenerationError] thrownBy Main.generate(root)
    Files.exists(root.resolve("out-main")) shouldBe false
  }

  it should "write no resource for a set without docsOutput" in {
    val root = sampleRoot()
    val config = root.resolve("snapshots/sample/set.json")
    val json = ujson.read(text(config))
    json.obj.remove("docsOutput")
    Files.writeString(config, Snapshot.render(json))
    Main.generate(root)
    Files.exists(root.resolve("out-docs")) shouldBe false
    Files.isRegularFile(root.resolve("out-main/SamplesParams.scala")) shouldBe true
  }

  it should "work when the root itself is reached through a symbolic link" in {
    val root = sampleRoot()
    val alias = root.getParent.resolve("alias")
    linkTo(alias, root)
    Main.generate(alias)
    Files.isRegularFile(root.resolve("out-main/SamplesParams.scala")) shouldBe true
  }

  private def breakFile(file: String, text: String): (Path, (Int, String)) =
    val root = sampleRoot()
    Files.writeString(root.resolve("snapshots/sample").resolve(file), text)
    (root, execute(root, "generate"))

  it should "name the unreadable set file, in one line, and write nothing" in {
    val inputs = for
      (file, texts) <- Seq(
        "set.json" -> Seq("", "{", "[]", "{}", """{"name":1}"""),
        "manifest.json" -> Seq("", "{", "[]", "{}"),
        "modules/main.json" -> Seq("", "{", "[]", "{}")
      )
      text <- texts
    yield (file, text)
    for (file, text) <- inputs do
      val (root, (status, err)) = breakFile(file, text)
      withClue(s"$file <- '$text': ") {
        status shouldBe 1
        err.linesIterator.size shouldBe 1
        err should include(file)
        err should not include "\tat "
        Files.exists(root.resolve("out-main")) shouldBe false
        Files.exists(root.resolve("out-test")) shouldBe false
      }
  }

  it should "name a broken set.json for the snapshot command too" in {
    val root = sampleRoot()
    Files.writeString(root.resolve("snapshots/sample/set.json"), "{")
    val (status, err) = execute(root, "snapshot", "sample")
    status shouldBe 1
    err.linesIterator.size shouldBe 1
    err should include("set.json")
  }

  "Main.execute" should "print one line and give status 1 for a failure" in {
    val root = sampleRoot(output = "../outside")
    val (status, err) = execute(root, "generate")
    status shouldBe 1
    err.linesIterator.size shouldBe 1
    err should include("output")
    err should not include "\tat "
  }

  it should "print one line and give status 1 for a set that is not there" in {
    val (status, err) = execute(temp(), "snapshot", "nosuchset")
    status shouldBe 1
    err.linesIterator.size shouldBe 1
  }

  it should "print one line and give status 1 for any unexpected exception" in {
    val bytes = ByteArrayOutputStream()
    val status = Main.execute(
      List("generate"),
      temp(),
      PrintStream(bytes, true, "UTF-8"),
      _ => throw new NoSuchElementException("example\nsecond line")
    )
    status shouldBe 1
    val err = bytes.toString("UTF-8")
    err.linesIterator.size shouldBe 1
    err should include("example")
  }

  it should "say that a file which is not JSON is not valid JSON, naming the file first" in {
    for file <- Seq("set.json", "manifest.json", "modules/main.json") do
      val (_, (status, err)) = breakFile(file, "{")
      withClue(file) {
        status shouldBe 1
        err.linesIterator.size shouldBe 1
        err should include(s"$file: not valid JSON")
        err should not include "$"
      }
  }

  it should "print the usage and give status 2 for an unknown command" in {
    for args <- Seq(Seq("frobnicate"), Seq(), Seq("generate", "extra")) do
      val (status, err) = execute(temp(), args*)
      status shouldBe 2
      err should include("usage")
  }

  it should "give status 0 for a generate that works" in {
    val (status, err) = execute(sampleRoot(), "generate")
    status shouldBe 0
    err shouldBe empty
  }

  private def execute(root: Path, args: String*): (Int, String) =
    val bytes = ByteArrayOutputStream()
    val status = Main.execute(args.toList, root, PrintStream(bytes, true, "UTF-8"))
    (status, bytes.toString("UTF-8"))

  private def copyTree(from: Path, to: Path): Unit =
    Using.resource(Files.walk(from))(_.iterator().asScala.toVector).foreach { p =>
      val target = to.resolve(from.relativize(p).toString)
      if Files.isDirectory(p) then Files.createDirectories(target)
      else Files.copy(p, target)
    }

  /** A temporary root holding a copy of the golden set, as `snapshots/sample`. */
  private def sampleRoot(
      output: String = "out-main",
      testOutput: String = "out-test",
      docsOutput: String = "out-docs"
  ): Path =
    val parent = temp()
    val root = Files.createDirectories(parent.resolve("root"))
    val golden =
      Path.of(getClass.getResource("/golden/snapshots/sample/set.json").toURI).getParent
    val target = root.resolve("snapshots/sample")
    copyTree(golden, target)
    val config = target.resolve("set.json")
    Files.writeString(
      config,
      text(config)
        .replace("out-main", output)
        .replace("out-test", testOutput)
        .replace("out-docs", docsOutput)
    )
    root
