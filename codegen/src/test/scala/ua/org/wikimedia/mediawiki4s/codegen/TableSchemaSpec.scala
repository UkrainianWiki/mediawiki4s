package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.file.{Files, Path, Paths}

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class TableSchemaSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private val temp = TempDirs()
  override def afterAll(): Unit = temp.deleteAll()

  private val Schema =
    """[{"name": "ex_links", "comment": "Links", "columns": [
      |  {"name": "el_from", "type": "integer", "comment": "The page", "options": {"notnull": true}},
      |  {"name": "el_title", "type": "binary", "options": {"notnull": false, "length": 255}},
      |  {"name": "el_type", "type": "mwenum", "comment": "", "options": {"notnull": true,
      |    "PlatformOptions": {"enum_values": ["page", "file"]}}}
      |]}, {"name": "page", "columns": [
      |  {"name": "page_id", "type": "integer"}, {"name": "page_title", "type": "binary"}]}]""".stripMargin

  private val Created = create("el_from", "el_title", "el_type")
  private val Names = "ex_links\tExLinksTable"
  private val Columns =
    "ex_links.el_from\t-\t-\tpage.page_id\t-\t-\nex_links.el_title\t-\ttext\t-\t''\tMay be cut."

  private def create(columns: String*): String =
    columns
      .map(name => s"  `$name` int(8) NOT NULL DEFAULT 0,\n")
      .mkString("CREATE TABLE `ex_links` (\n", "", "  PRIMARY KEY (`el_from`)\n) ENGINE=InnoDB;\n")

  /** A recorded folder that publishes `ex_links`. */
  private def folder(schema: String, created: String): Path =
    val root = temp.create("tables")
    Files.createDirectory(root.resolve("schemas"))
    Files.createDirectory(root.resolve("created"))
    Files.writeString(
      root.resolve("published.tsv"),
      "ex_links\txxwiki\t20261201\texlinkstable\tcurrent\n"
    )
    Files.writeString(root.resolve("schemas/core.json"), schema)
    Files.writeString(root.resolve("created/ex_links.sql"), created)
    root

  private def check(notes: TableNotes, root: Path): Unit =
    notes.check(TableSchema.read(root), TableSchema.created(root), TableSchema.recorded(root))

  private def refusal(body: => Any): String = the[GenerationError].thrownBy(body).getMessage

  "TableSchema.read" should "give the published tables with their columns" in {
    TableSchema.read(folder(Schema, Created)) shouldBe Vector(
      SchemaTable(
        "ex_links",
        Some("Links"),
        Vector(
          SchemaColumn("el_from", "integer", false, Vector.empty, Some("The page")),
          SchemaColumn("el_title", "binary", true, Vector.empty, None),
          SchemaColumn("el_type", "mwenum", false, Vector("page", "file"), None)
        )
      )
    )
  }

  it should "refuse a published table that no schema file, or two of them, describe" in {
    refusal(TableSchema.read(folder("[]", Created))) should
      (include("ex_links") and include("snapshots/tables/sources.tsv") and include(
        "snapshotTables"
      ))

    val twice = folder(Schema, Created)
    Files.writeString(twice.resolve("schemas/extra.json"), Schema)
    refusal(TableSchema.read(twice)) should (include("ex_links") and include("extra.json"))
  }

  it should "refuse a file that is not a schema and an enumeration without values" in {
    refusal(TableSchema.read(folder("{", Created))) should include("core.json")
    val noValues = Schema.replace("enum_values", "other")
    refusal(TableSchema.read(folder(noValues, Created))) should
      (include("core.json") and include("ex_links.el_type"))
  }

  "TableSchema.created" should "give the columns of each statement in its order, without the keys" in {
    val statement = create("el_title", "el_from").replace(
      "  PRIMARY",
      "  `el_note` blob DEFAULT NULL COMMENT 'NOT NULL, it''s said',\n  PRIMARY"
    )
    TableSchema.created(folder(Schema, statement)) shouldBe Map(
      "ex_links" -> Vector(
        CreatedColumn("el_title", false),
        CreatedColumn("el_from", false),
        CreatedColumn("el_note", true)
      )
    )
  }

  it should "refuse a published table without its statement" in {
    val root = folder(Schema, Created)
    Files.delete(root.resolve("created/ex_links.sql"))
    refusal(TableSchema.created(root)) should include("ex_links.sql")
    refusal(TableSchema.created(folder(Schema, "\n"))) should include("ex_links.sql")
  }

  "Both" should "refuse a published.tsv that is missing or malformed" in {
    val missing = folder(Schema, Created)
    Files.delete(missing.resolve("published.tsv"))
    val malformed = folder(Schema, Created)
    Files.writeString(malformed.resolve("published.tsv"), "ex_links\txxwiki\n")
    for root <- Seq(missing, malformed) do
      refusal(TableSchema.read(root)) should include("published.tsv")
      refusal(TableSchema.created(root)) should include("published.tsv")
  }

  "TableSchema.recorded" should "give the columns of every table, unpublished ones included" in {
    TableSchema.recorded(folder(Schema, Created)) shouldBe Set(
      "ex_links.el_from",
      "ex_links.el_title",
      "ex_links.el_type",
      "page.page_id",
      "page.page_title"
    )
  }

  "TableNotes" should "give each table's names and each column's note" in {
    val notes = TableNotes.parse(Names, Columns, "")
    notes.className("ex_links") shouldBe "ExLinksTable"
    notes.column("ex_links", "el_from") shouldBe
      ColumnNote(None, None, Some("page.page_id"), None, None)
    notes.column("ex_links", "el_title") shouldBe
      ColumnNote(None, Some("text"), None, Some("''"), Some("May be cut."))
    notes.column("ex_links", "el_type") shouldBe ColumnNote(None, None, None, None, None)
    notes.differences shouldBe empty
    noException should be thrownBy check(notes, folder(Schema, Created))
  }

  it should "refuse a binary column that is neither text nor bytes" in {
    val notes = TableNotes.parse(Names, "", "")
    refusal(check(notes, folder(Schema, Created))) should
      (include("table-columns.tsv") and include("ex_links.el_title"))
  }

  it should "refuse a note on a column that does not exist" in {
    val notes = TableNotes.parse(Names, s"$Columns\nex_links.el_zone\t-\ttext\t-\t-\t-", "")
    refusal(check(notes, folder(Schema, Created))) should
      (include("table-columns.tsv") and include("ex_links.el_zone"))
  }

  it should "refuse a published table without a name line, and a name of another table" in {
    refusal(check(TableNotes.parse("", Columns, ""), folder(Schema, Created))) should
      (include("codegen/src/main/resources/table-names.tsv") and include("ex_links"))
    refusal(TableNotes.parse("", "", "").className("ex_links")) should include("ex_links")
    val other = TableNotes.parse(s"$Names\ngone\tGoneTable", Columns, "")
    refusal(check(other, folder(Schema, Created))) should
      (include("table-names.tsv") and include("gone"))
  }

  it should "refuse two tables whose class names are one file, whatever their case" in {
    for other <- Seq("ExLinksTable", "ExlinksTable") do
      val notes = TableNotes.parse(s"$Names\nexl_inks\t$other", Columns, "")
      refusal(check(notes, folder(Schema, Created))) should
        (include("table-names.tsv") and include("ex_links and exl_inks") and include(other))
  }

  it should "refuse a kind or a none value that does not suit the column's type" in {
    for line <- Seq(
        "ex_links.el_from\t-\ttext\t-\t-\t-",
        "ex_links.el_from\t-\tboolean\t-\t-\t-",
        "ex_links.el_from\t-\t-\t-\t''\t-",
        "ex_links.el_type\t-\tnamespace\t-\t-\t-"
      )
    do
      val rest = "ex_links.el_title\t-\ttext\t-\t-\t-"
      val notes = TableNotes.parse(Names, Vector(line, rest).sorted.mkString("\n"), "")
      refusal(check(notes, folder(Schema, Created))) should include(line.takeWhile(_ != '\t'))
  }

  it should "refuse a reference to a column no schema file has, and one of a column of text" in {
    val mistyped = TableNotes.parse(Names, Columns.replace("page.page_id", "page.page_di"), "")
    refusal(check(mistyped, folder(Schema, Created))) should
      (include("table-columns.tsv") and include("ex_links.el_from") and include("page.page_di"))
    val ofText = TableNotes.parse(Names, "ex_links.el_title\t-\ttext\tpage.page_id\t-\t-", "")
    refusal(check(ofText, folder(Schema, Created))) should
      (include("table-columns.tsv") and include("ex_links.el_title"))
  }

  it should "refuse a column that only production lets be null, unless it is listed" in {
    val nullable = Created.replace("`el_from` int(8) NOT NULL DEFAULT 0", "`el_from` int(8)")
    val unlisted = TableNotes.parse(Names, Columns, "")
    refusal(check(unlisted, folder(Schema, nullable))) should
      (include("table-differences.tsv") and include("ex_links.el_from"))

    val listed = TableNotes.parse(
      Names,
      Columns,
      "ex_links.el_from\tmay be null in production\tno null was seen"
    )
    noException should be thrownBy check(listed, folder(Schema, nullable))
    refusal(check(listed, folder(Schema, Created))) should
      (include("table-differences.tsv") and include("ex_links.el_from"))
  }

  it should "refuse a difference that is not listed" in {
    val notes = TableNotes.parse(Names, Columns, "")
    refusal(check(notes, folder(Schema, create("el_from", "el_title")))) should
      (include("codegen/src/main/resources/table-differences.tsv") and
        include("ex_links.el_type") and include("reason"))
    refusal(
      check(notes, folder(Schema, create("el_from", "el_title", "el_type", "el_old")))
    ) should (include("table-differences.tsv") and include("ex_links.el_old"))
  }

  it should "take a listed difference and refuse one that is gone or the other way round" in {
    val absent = "ex_links.el_type\tnot in production\tnot deployed yet"
    val notes = TableNotes.parse(Names, Columns, absent)
    noException should be thrownBy check(notes, folder(Schema, create("el_from", "el_title")))
    refusal(check(notes, folder(Schema, Created))) should
      (include("table-differences.tsv") and include("ex_links.el_type"))

    val extra = TableNotes.parse(Names, Columns, "ex_links.el_old\tonly in production\tan old one")
    val old = folder(Schema, create("el_from", "el_title", "el_type", "el_old"))
    noException should be thrownBy check(extra, old)

    val wrongWay = TableNotes.parse(Names, Columns, "ex_links.el_old\tnot in production\tno")
    refusal(check(wrongWay, old)) should include("ex_links.el_old")
  }

  it should "take a column in another order for no difference" in {
    val notes = TableNotes.parse(Names, Columns, "")
    noException should be thrownBy
      check(notes, folder(Schema, create("el_type", "el_title", "el_from")))
  }

  it should "refuse a line that is not an entry, naming the file and the line" in {
    def names(text: String) = refusal(TableNotes.parse(text, "", ""))
    def columns(text: String) = refusal(TableNotes.parse("", text, ""))
    def differences(text: String) = refusal(TableNotes.parse("", "", text))

    for bad <- Seq(
        "ex_links\texLinksTable",
        "ex_links\tOtherTable",
        "ex_links\tExLinksTable\texlinkstable",
        "ex_links"
      )
    do names(s"# c\n$bad") should (include("table-names.tsv") and include("line 2"))
    for bad <- Seq(
        "el_from\t-\t-\tpage.page_id\t-\t-",
        "ex_links.el_from\tFrom\t-\t-\t-\t-",
        "ex_links.el_from\t-\tnumber\t-\t-\t-",
        "ex_links.el_from\t-\t-\tpage\t-\t-",
        "ex_links.el_from\t-\t-\t-\tnone\t-",
        "ex_links.el_from\t-\t-\t-\t-\t-",
        "ex_links.el_from\t-\t-\tpage.page_id\t-",
        "ex_links.el_from\t-\t-\tpage.page_id\t-\tno sentence"
      )
    do columns(s"# c\n$bad") should (include("table-columns.tsv") and include("line 2"))
    differences("# c\nex_links.el_old\tgone\tan old one") should
      (include("table-differences.tsv") and include("line 2"))
  }

  it should "refuse two lines for one table or column" in {
    val twoNames = s"$Names\nex_links\tExLinksTable2"
    refusal(TableNotes.parse(twoNames, "", "")) should include("line 2")
    val twoColumns = "ex_links.el_title\t-\tbytes\t-\t-\t-\nex_links.el_title\t-\ttext\t-\t-\t-"
    refusal(TableNotes.parse("", twoColumns, "")) should include("line 2")
  }

  "The hand-kept files" should "agree with the recorded tables" in {
    val root = Paths.get(getClass.getResource("/tables/published.tsv").toURI).getParent
    TableSchema.read(root) should not be empty
    noException should be thrownBy check(TableNotes.load(), root)
  }
