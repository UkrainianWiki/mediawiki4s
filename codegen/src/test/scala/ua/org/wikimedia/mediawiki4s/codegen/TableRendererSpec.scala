package ua.org.wikimedia.mediawiki4s.codegen

import java.io.IOException
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import TestModules.{commentProblems, golden, resource}

class TableRendererSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private val temp = TempDirs()
  override def afterAll(): Unit = temp.deleteAll()

  private val Sample = "SampleTypesTable"

  private def folder(resource: String): Path =
    Path.of(getClass.getResource(resource).toURI).getParent

  private def notes: TableNotes =
    TableNotes.parse(
      resource("/golden/tables/names.tsv"),
      resource("/golden/tables/columns.tsv"),
      ""
    )

  private def sample: RenderedTables =
    TableRenderer.generate(folder("/golden/tables/published.tsv"), notes)

  /** The file of a table `ex` with these columns, each a name with its type. */
  private def render(columns: String): String = render(columns, "")

  private def render(columns: String, columnNotes: String): String =
    render(columns, columnNotes, "")

  private def render(columns: String, columnNotes: String, differences: String): String =
    val made = columns
      .split(' ')
      .toVector
      .map(_.split(':'))
      .collect { case Array(name, kind) =>
        val values = if kind == "mwenum" then Vector("page", "file") else Vector.empty
        SchemaColumn(name, kind, nullable = false, values, None)
      }
    val names = TableNotes.parse("ex\tExTable", columnNotes, differences)
    TableRenderer
      .render(SchemaTable("ex", None, made), names, recorded("ukwiki", kept = false))
      .source

  private def recorded(wiki: String, kept: Boolean): TableCrawl.Published =
    TableCrawl.Published("ex", wiki, "20261001", "exitemstable", kept)

  private def refusal(body: => Any): String = (the[GenerationError] thrownBy body).getMessage

  "The renderer" should "write the reviewed object for a table of every type" in {
    sample.files.keySet shouldBe Set(s"$Sample.scala")
    sample.files(s"$Sample.scala") shouldBe golden(Sample)
  }

  it should "leave a comment nothing to break the source or its documentation with" in {
    val source = sample.files(s"$Sample.scala")
    commentProblems(source) shouldBe empty
    for broken <- Seq("$wg", "[[", "{{{", "\\u0041", "@since", "`code`") do
      source should not include broken
    source should include("https://example.org/wiki/Some_page")
    source.linesIterator.filter(_.length > ScalaText.MaxColumn) shouldBe empty
  }

  it should "report the values of an enumeration that share one case" in {
    sample.warnings should have size 1
    sample.warnings.head should (include("sample_types") and include("st_type") and include("a-b"))
  }

  it should "name a column without its prefix, a column without one by its whole name" in {
    render("ex_from_namespace:integer count:integer") should
      (include("val fromNamespace: ") and include("val count: "))
  }

  it should "refuse a label that every named tuple or every table has" in {
    val reserved = TableRenderer.ReservedLabels.toVector.sorted
    reserved should contain allOf ("size", "toTuple")
    for label <- reserved ++ Seq("tableName", "job", "column") do
      withClue(label) {
        refusal(render(s"ex_$label:integer")) should
          (include(s"ex.ex_$label") and include("table-columns.tsv"))
        noException should be thrownBy render(
          s"ex_$label:integer",
          s"ex.ex_$label\tother\t-\t-\t-\t-"
        )
      }
  }

  it should "refuse a label that every object has, which a value of it cannot take" in {
    val members = Seq("clone", "wait", "notify", "toString", "hashCode", "getClass", "equals")
    for label <- members do
      withClue(label) {
        refusal(render("ex_a:integer", s"ex.ex_a\t$label\t-\t-\t-\t-")) should
          (include("ex.ex_a") and include(label) and include("table-columns.tsv"))
      }
    refusal(render("ex_wait:integer")) should include("ex.ex_wait")
  }

  it should "take the job from the recorded run" in {
    render("ex_a:integer") should include("""extends DumpTable("ex", "exitemstable")""")
  }

  it should "say of a table where it is, and of one kept from an earlier run which run" in {
    def doc(wiki: String, kept: Boolean): String =
      val table =
        SchemaTable("ex", None, Vector(SchemaColumn("ex_a", "integer", false, Vector.empty, None)))
      val notes = TableNotes.parse("ex\tExTable", "", "")
      TestModules.flat(TableRenderer.render(table, notes, recorded(wiki, kept)).source)
    doc("ukwiki", false) should include("/** The table `ex`. */")
    doc("wikidatawiki", false) should
      include("`ex`. It is in Wikidata's dumps; an ordinary wiki does not have it. */")
    doc("ukwiki", true) should
      include("`ex`. It was recorded from `ukwiki`'s run of `20261001`; later runs may lack it. */")
  }

  it should "say what a listed difference does to a read, unless a NULL reads as none" in {
    def doc(difference: String, note: String) =
      TestModules.flat(render("ex_a:integer", note, s"ex.ex_a\t$difference\ta reason"))
    doc("may be null in production", "") should
      include("The published table lets it be `NULL`; a `NULL` would fail the read. */")
    doc("may be null in production", "ex.ex_a\t-\t-\t-\t0\t-") should not include "would fail"
    doc("not in production", "") should
      include("The published table does not have it: selecting it fails with `NoColumn`. */")
    doc("may be null in production", "") should not include "a reason"
  }

  it should "refuse a given name that is reserved, and a name without a word" in {
    refusal(render("ex_a:integer", "ex.ex_a\tsize\t-\t-\t-\t-")) should include("ex.ex_a")
    refusal(render("ex_:integer")) should include("ex.ex_")
  }

  it should "refuse two columns with one label" in {
    refusal(render("ex_a:integer ey_a:integer")) should (include("ex_a") and include("ey_a"))
  }

  it should "refuse two enumerations with one name, and one named like what the object uses" in {
    refusal(render("ex_kind:mwenum ex_Kind:mwenum")) should
      (include("ex_kind") and include("ex_Kind"))
    for name <- Seq("page_id", "namespace", "column_type", "ex_table") do
      withClue(name)(refusal(render(s"ex_$name:mwenum")) should include(s"ex_$name"))
  }

  it should "read a title column as the title type its kind names, with its import" in {
    val notes = Vector(
      "ex.ex_cat\t-\tcategory-name\t-\t-\t-",
      "ex.ex_file\t-\tfile-name\t-\t-\t-",
      "ex.ex_link\t-\tpage-title\t-\t-\t-",
      "ex.ex_title\t-\ttitle-text\t-\t-\t-"
    ).mkString("\n")
    val source = render("ex_title:binary ex_cat:binary ex_file:binary ex_link:binary", notes)
    source should include(
      "import ua.org.wikimedia.mediawiki4s.title.{CategoryName, FileName, PageTitle, TitleText}"
    )
    source should include("ExTable.type, \"title\", TitleText]")
    source should include("column(\"title\", \"ex_title\", ColumnType.titleText)")
    source should include("column(\"cat\", \"ex_cat\", ColumnType.categoryName)")
    source should include("column(\"file\", \"ex_file\", ColumnType.fileName)")
    source should include("column(\"link\", \"ex_link\", ColumnType.pageTitle)")
  }

  it should "refuse a title kind on a column that holds no text" in {
    val columns = resource("/golden/tables/columns.tsv").replace(
      "sample_types.st_page\t-\t-\tpage.page_id\t-\t-",
      "sample_types.st_page\t-\ttitle-text\t-\t-\t-"
    )
    val wrong = TableNotes.parse(resource("/golden/tables/names.tsv"), columns, "")
    refusal(TableRenderer.generate(folder("/golden/tables/published.tsv"), wrong)) should
      (include("sample_types.st_page") and include("cannot be title-text"))
  }

  it should "refuse a type it does not know, and text not said to be text or bytes" in {
    refusal(render("ex_a:geometry")) should (include("ex.ex_a") and include("geometry"))
    refusal(render("ex_a:blob")) should (include("ex.ex_a") and include("blob"))
  }

  it should "compare the hand-kept files with the recorded tables before it renders" in {
    val other = TableNotes.parse("gone\tGoneTable", "", "")
    refusal(TableRenderer.generate(folder("/golden/tables/published.tsv"), other)) should
      include("table-names.tsv")
  }

  private def listing(directory: Path): Set[String] =
    Using.resource(Files.list(directory))(_.iterator.asScala.map(_.getFileName.toString).toSet)

  /** A repository that has the recorded tables and no set. */
  private def repository(): Path =
    val root = temp.create("tables-root")
    val from = folder("/tables/published.tsv")
    Using.resource(Files.walk(from))(_.iterator.asScala.toVector).foreach { path =>
      val target = root.resolve("snapshots/tables").resolve(from.relativize(path).toString)
      if Files.isDirectory(path) then Files.createDirectories(target)
      else Files.copy(path, target)
    }
    root

  "Main.generate" should "write a file for each published table and remove one of no table" in {
    val root = repository()
    Main.generate(root) shouldBe empty
    val written = root.resolve(TableRenderer.Folder)
    val published = TableSchema.read(root.resolve("snapshots/tables")).map(_.name)
    listing(written) shouldBe published.map(t => s"${TableNotes.load().className(t)}.scala").toSet

    val before = listing(written)
    Files.writeString(written.resolve("GoneTable.scala"), s"${Output.Header}x.\n")
    Main.generate(root) shouldBe empty
    listing(written) shouldBe before
  }

  it should "refuse the tables' folder below a symbolic link, but take a linked root" in {
    val root = repository()
    val outside = temp.create("tables-outside")
    Files.createDirectories(root.resolve("dumps/core"))
    linkTo(root.resolve("dumps/core/src"), outside)
    refusal(Main.generate(root)) should (include("dumps/core/src") and include("symbolic link"))
    listing(outside) shouldBe empty

    val linked = temp.create("tables-linked").resolve("root")
    linkTo(linked, repository())
    Main.generate(linked) shouldBe empty
    listing(linked.resolve(TableRenderer.Folder)) should contain("PageTable.scala")
  }

  private def linkTo(link: Path, target: Path): Unit =
    try Files.createSymbolicLink(link, target)
    catch case _: IOException | _: UnsupportedOperationException => cancel("no symbolic links")

  it should "write no table when one of the files cannot be written" in {
    val root = repository()
    val written = Files.createDirectories(root.resolve(TableRenderer.Folder))
    Files.writeString(written.resolve("Mine.scala"), "class Mine\n")
    refusal(Main.generate(root)) should include("Mine.scala")
    listing(written) shouldBe Set("Mine.scala")
  }
