package ua.org.wikimedia.mediawiki4s.codegen

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** The command `record-binding` on a root of its own. */
class MainSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private val temp = TempDirs()
  override def afterAll(): Unit = temp.deleteAll()

  private val Module = "query+samples"

  private def write(file: Path, text: String): Unit =
    Files.createDirectories(file.getParent)
    Files.writeString(file, text): Unit

  /** A root with the golden set `sample` and, unless empty, a recording of its `query+samples`. */
  private def root(recorded: String): Path =
    val root = temp.create("record-binding")
    val modules = Path.of(getClass.getResource("/golden/snapshots/sample/modules").toURI)
    write(
      root.resolve(s"snapshots/sample/modules/$Module.json"),
      Files.readString(modules.resolve(s"$Module.json"))
    )
    if recorded.nonEmpty then write(recordingOf(root), recorded)
    root

  private def recordingOf(root: Path): Path =
    root.resolve("target/response-oracle").resolve(s"$Module.json")

  private def fileOf(root: Path): Path =
    root.resolve(s"codegen/src/main/resources/bindings/sample/$Module.tsv")

  private def run(root: Path, args: String*): (Int, String) =
    val err = ByteArrayOutputStream()
    val status = Main.execute("record-binding" +: args.toList, root, PrintStream(err))
    status -> err.toString(StandardCharsets.UTF_8)

  private def rowsOf(root: Path): Path =
    root.resolve("target/binding-rows").resolve(s"$Module.json")

  private val rows = TestModules.resource(s"/rows/$Module.json")
  private val recorded = TestModules.resource(s"/recordings/$Module.json")

  "record-binding" should "write a new file and say what is open" in {
    val r = root(recorded)
    val (status, said) = run(r, "sample", Module)
    status shouldBe 0
    val file = BindingFile.parse(Module, Files.readString(fileOf(r)))
    file.lines.map(_.key) shouldBe Vector("pageid", "size")
    said should include(s"$Module: 2 keys")
    said should include("query.total: outside the rows")
    file.lines
      .filter(_.open.nonEmpty)
      .foreach(line => said should include(s"${line.key}: ${line.open.mkString(", ")}"))
  }

  it should "leave the file as it is on the same recording, and give status 1 on a contradiction" in {
    val r = root(recorded)
    run(r, "sample", Module) match
      case (status, _) => status shouldBe 0
    val first = Files.readString(fileOf(r))
    run(r, "sample", Module) match
      case (status, _) => status shouldBe 0
    Files.readString(fileOf(r)) shouldBe first

    val settled = first.replace(
      "\t?always\t-\t-\trecorded/recorded/-",
      "\talways\t-\t-\trecorded/recorded/source"
    )
    settled should not be first
    Files.writeString(fileOf(r), settled)
    val changed = ujson.read(recorded)
    changed("keys").arr.foreach { key =>
      if key("path").str.endsWith(".size") then
        key("absentIn") = ujson.Arr(ujson.Obj("state" -> "other state", "reader" -> "Sysop"))
    }
    Files.writeString(recordingOf(r), ujson.write(changed))
    val (status, said) = run(r, "sample", Module)
    status shouldBe 1
    said should include("size: `always`, but missing in other state for Sysop")
    Files.readString(fileOf(r)) shouldBe settled
  }

  it should "write nothing without a kept row, a recording, or a module of the set" in {
    val noRows = ujson.read(recorded)
    noRows("keptRows") = 0
    val cases = Vector(
      root(ujson.write(noRows)) -> Module,
      root("") -> Module,
      root(recorded) -> "query+others",
      root(recorded) -> "../samples"
    )
    cases.foreach { (r, module) =>
      val (status, said) = run(r, "sample", module)
      status shouldBe 1
      said should not be empty
      Files.exists(r.resolve("codegen")) shouldBe false
    }
  }

  it should "merge the facts of the rows, the recording or both" in {
    val alone = root("")
    write(rowsOf(alone), rows)
    run(alone, "sample", Module) match
      case (status, said) =>
        status shouldBe 0
        said should include(s"$Module: 2 keys")
        said should include("no target/response-oracle/")
    def presences(root: Path) =
      BindingFile
        .parse(Module, Files.readString(fileOf(root)))
        .lines
        .map(l => (l.key, l.tpe.text, l.presence.text, l.presenceBasis))
    val byRows = Some(Basis.Rows)
    presences(alone) shouldBe Vector(
      ("pageid", "PageId", "always", byRows),
      ("size", "?Long", "always", byRows)
    )
    val both = root(recorded)
    write(rowsOf(both), rows)
    val (status, said) = run(both, "sample", Module)
    // the recording had rows without the key that the rows always have
    status shouldBe 1
    said should include("pageid: `always` by the rows, but missing in example state")
    val first = Files.readString(fileOf(both))
    run(both, "sample", Module) match
      case (status, _) => status shouldBe 1
    Files.readString(fileOf(both)) shouldBe first
  }

  it should "settle by the rows, in the same run, what hangs on a type that the recording settled" in {
    val facts = ujson.read(rows)
    facts("keys")(1)("zero") = true
    val seen = ujson.read(recorded)
    seen("keys").arr.foreach(_("absentIn") = ujson.Arr())
    def size(root: Path) =
      write(rowsOf(root), ujson.write(facts))
      run(root, "sample", Module) match
        case (status, _) => status shouldBe 0
      BindingFile
        .parse(Module, Files.readString(fileOf(root)))
        .lines
        .filter(_.key == "size")
        .map(l => (l.tpe.text, l.presence.text, l.presenceBasis))
    size(root("")) shouldBe Vector(("?Long", "?always", None))
    size(root(ujson.write(seen))) shouldBe Vector(("Long", "always", Some(Basis.Rows)))
  }

  it should "name each key that gets no line, and why" in {
    val facts = ujson.read(rows)
    def add(path: String, json: String) =
      val one = ujson.copy(facts("keys")(1))
      one("path") = path
      one("types") = ujson.Arr(json)
      facts("keys").arr += one
    add("anon", "boolean")
    add("temp", "boolean")
    add("user", "string")
    add("userhidden", "boolean")
    add("data", "object")
    add("tags", "array")
    add("tags[]", "string")
    add("names", "object")
    add("names{}", "string")
    val seen = ujson.read(recorded)
    def see(path: String, json: String, own: Boolean = true) =
      val one = ujson.copy(seen("keys")(3))
      one("path") = s"query.samples[].$path"
      one("types") = ujson.Arr(json)
      seen("keys").arr += one
      if own then seen("own").arr += one("path")
    see("data", "object")
    see("data.kind", "string")
    see("other", "string", own = false)
    val r = root(ujson.write(seen))
    write(rowsOf(r), ujson.write(facts))
    run(r, "sample", Module) match
      case (_, said) =>
        said should include("without a line: anon, temp (read with user)")
        said should include("without a line: tags[] (in the line of tags)")
        said should include("without a line: names{} (in the line of names)")
        said should include("without a line: data.kind (inside data, which is JSON of any shape)")
        said should include("without a line: baseline, other (not of this module)")
    BindingFile.parse(Module, Files.readString(fileOf(r))).lines.map(_.key) should
      contain("userhidden")
  }

  it should "say how many cells each source settled" in {
    val r = root("")
    write(rowsOf(r), rows)
    run(r, "sample", Module) match
      case (_, said) => said should include("settled: rows 5")
  }

  it should "refuse rows of another module" in {
    val r = root("")
    val other = ujson.read(rows)
    other("path") = "query+others"
    write(rowsOf(r), ujson.write(other))
    run(r, "sample", Module) match
      case (status, said) =>
        status shouldBe 1
        said should include(s"target/binding-rows/$Module.json is of query+others")
    Files.exists(fileOf(r)) shouldBe false
  }

  it should "name a file that is not UTF-8" in {
    val r = root(recorded)
    Files.write(recordingOf(r), Array(0xc3.toByte, 0x28.toByte))
    run(r, "sample", Module) match
      case (status, said) =>
        status shouldBe 1
        said should include(s"target/response-oracle/$Module.json")
  }

  it should "refuse a recording of another module" in {
    val other = ujson.read(recorded)
    other("module") = "query+others"
    val r = root(ujson.write(other))
    run(r, "sample", Module) match
      case (status, _) => status shouldBe 1
    Files.exists(fileOf(r)) shouldBe false
  }
