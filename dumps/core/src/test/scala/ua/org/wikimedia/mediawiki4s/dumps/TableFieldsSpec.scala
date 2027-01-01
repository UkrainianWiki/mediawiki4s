package ua.org.wikimedia.mediawiki4s.dumps

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.{US_ASCII, UTF_8}
import java.time.Instant

import scala.compiletime.testing.typeCheckErrors

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.{LogId, PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.query.{Fields, RowOf}
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, FileName, Namespace, PageTitle, TitleText}

class TableFieldsSpec extends AnyFlatSpec with Matchers:

  private object SampleTable extends DumpTable("sample", "sampletable"):
    val id: DumpTable.Column[SampleTable.type, "id", PageId] =
      column("id", "s_id", ColumnType.pageId)
    val title: DumpTable.Column[SampleTable.type, "title", String] =
      column("title", "s_title", ColumnType.text)
    val lang: DumpTable.Column[SampleTable.type, "lang", Option[String]] =
      column("lang", "s_lang", ColumnType.noneWhen("", ColumnType.text))
    val touched: DumpTable.Column[SampleTable.type, "touched", Instant] =
      column("touched", "s_touched", ColumnType.instant)

  private object OtherTable extends DumpTable("other", "othertable"):
    val id: DumpTable.Column[OtherTable.type, "id", PageId] =
      column("id", "o_id", ColumnType.pageId)

  /** A table of one column, `v_cell`, read as the type under test. */
  private object ValueTable extends DumpTable("values", "valuestable"):
    def cell[A](of: ColumnType[A]): DumpTable.Column[ValueTable.type, "cell", A] =
      column("cell", "v_cell", of)
    def labelled(label: String & Singleton): Any = column(label, "v_cell", ColumnType.text)

  private val SampleColumns = Vector("s_id", "s_title", "s_lang", "s_touched")

  private val Line = "(7,'Example','','20261201000000')"

  private def readFrom[T <: DumpTable, N <: Tuple, V <: Tuple](
      table: String,
      columns: Vector[String],
      line: String,
      row: TableFields[T, N, V]
  ): RowOf[N, V] =
    val defined = columns.map(name => s"  `$name` varbinary(255)").mkString(",\n")
    val text = s"CREATE TABLE `$table` (\n$defined\n);\nINSERT INTO `$table` VALUES $line;\n"
    val scanner =
      SqlScanner(ByteArrayInputStream(text.getBytes(UTF_8)), table, SqlScanner.BufferSize)
    val decode = row.reader(table, scanner.columns, TableReader.tableSource(table))
    scanner.next() shouldBe true
    decode(scanner)

  private def read[N <: Tuple, V <: Tuple](
      line: String,
      row: TableFields[SampleTable.type, N, V]
  ): RowOf[N, V] = readFrom("sample", SampleColumns, line, row)

  private def cell[A](of: ColumnType[A], value: String): A =
    readFrom("values", Vector("v_cell"), s"($value)", ValueTable.cell(of)).cell

  private def damage(of: ColumnType[?], value: String): String =
    intercept[DumpError.Damaged](cell(of, value)).getMessage

  "A selection" should "read its columns by name, in whatever order the dump has them" in {
    val row = SampleTable.title ++ SampleTable.id
    val read7 = read(Line, row)
    read7.title shouldBe "Example"
    read7.id shouldBe PageId(7)
    val swapped = readFrom("sample", Vector("s_title", "s_new", "s_id"), "('B',NULL,8)", row)
    swapped.title shouldBe "B"
    swapped.id shouldBe PageId(8)
  }

  it should "read all of a table's columns, joined from two selections" in {
    val row = (SampleTable.touched ++ SampleTable.lang) ++ (SampleTable.id ++ SampleTable.title)
    val all = read("(7,'Example','uk','20261201000000')", row)
    all.touched shouldBe Instant.parse("2026-12-01T00:00:00Z")
    all.lang shouldBe Some("uk")
    all.id shouldBe PageId(7)
    all.title shouldBe "Example"
  }

  it should "give rows that stay as they are when the next one is read" in {
    val text = "CREATE TABLE `sample` (`s_id` int);INSERT INTO `sample` VALUES (1),(2);"
    val scanner = SqlScanner(ByteArrayInputStream(text.getBytes(UTF_8)), "sample", 16)
    val decode = SampleTable.id.reader("sample", scanner.columns, "sample table")
    val rows = Iterator.continually(scanner).takeWhile(_.next()).map(decode).toVector
    rows.map(_.id) shouldBe Vector(PageId(1), PageId(2))
  }

  it should "decode only the columns it selects" in {
    read("(7,'Example',NULL,'not a time')", SampleTable.title).title shouldBe "Example"
  }

  it should "name the first of its columns that the table lacks" in {
    val row = SampleTable.id ++ SampleTable.lang ++ SampleTable.title
    val missing =
      intercept[DumpError.NoColumn](row.reader("sample", Vector("s_id"), "sample table"))
    missing shouldBe DumpError.NoColumn("sample", "s_lang")
    missing.getMessage shouldBe "the sample table has no column s_lang"
  }

  it should "name its columns as the database does, in its order" in {
    (SampleTable.title ++ SampleTable.id).columns shouldBe Vector("s_title", "s_id")
  }

  it should "give a value that does not read the failure the reader was told" in {
    val text = "CREATE TABLE `sample` (`s_id` int);INSERT INTO `sample` VALUES ('x'),(NULL);"
    val scanner = SqlScanner(ByteArrayInputStream(text.getBytes(UTF_8)), "sample", 16)
    val decode = SampleTable.id.reader(
      "sample",
      scanner.columns,
      (column, isNull, cause) =>
        IllegalStateException(s"$column ${isNull()} ${cause.getClass.getSimpleName}")
    )
    for expected <- Vector("s_id false NumberFormatException", "s_id true NumberFormatException") do
      scanner.next() shouldBe true
      intercept[IllegalStateException](decode(scanner)).getMessage shouldBe expected
  }

  it should "not compile for a column not selected, selected twice or of another table" in {
    typeCheckErrors("read(Line, SampleTable.title).title") shouldBe empty
    typeCheckErrors("read(Line, SampleTable.title).id") should not be empty
    typeCheckErrors("SampleTable.id ++ SampleTable.id").map(_.message).mkString should
      include("selected twice: id")
    typeCheckErrors("SampleTable.id ++ SampleTable.title") shouldBe empty
    typeCheckErrors("SampleTable.title ++ OtherTable.id") should not be empty
  }

  "A column" should "be refused a label that every named tuple has" in {
    Fields.Reserved.foreach { label =>
      intercept[IllegalArgumentException](ValueTable.labelled(label)).getMessage should
        include(label)
    }
  }

  "ColumnType" should "read whole numbers" in {
    cell(ColumnType.long, "-9223372036854775808") shouldBe Long.MinValue
    cell(ColumnType.int, "2147483647") shouldBe Int.MaxValue
    cell(ColumnType.int, "-2") shouldBe -2
  }

  it should "read numbers with a fraction" in {
    cell(ColumnType.double, "1.5e-7") shouldBe 1.5e-7
    cell(ColumnType.decimal, "12345678901234567890123456789012345.678901") shouldBe
      BigDecimal.exact("12345678901234567890123456789012345.678901")
  }

  it should "read booleans, text and bytes" in {
    cell(ColumnType.boolean, "0") shouldBe false
    cell(ColumnType.boolean, "1") shouldBe true
    cell(ColumnType.text, "'It\\'s'") shouldBe "It's"
    cell(ColumnType.bytes, "'\\0a'") shouldBe Array[Byte](0, 'a')
    cell(ColumnType.expiry, "'infinity'") shouldBe "infinity"
  }

  it should "read a title's text, a file's and a category's name and a page's title, _ as a space" in {
    cell(ColumnType.titleText, "'Main_Page'") shouldBe TitleText("Main Page")
    cell(ColumnType.fileName, "'Example_file.jpg'") shouldBe FileName("Example file.jpg")
    cell(ColumnType.categoryName, "'Example_files'") shouldBe CategoryName("Example files")
    cell(ColumnType.pageTitle, "'Help:Example_page'") shouldBe PageTitle("Help:Example page")
  }

  it should "give a page row's title as its text without the namespace" in {
    val row = readFrom(
      "page",
      Vector("page_id", "page_namespace", "page_title"),
      "(101,0,'Main_Page')",
      tables.PageTable.id ++ tables.PageTable.namespace ++ tables.PageTable.title
    )
    row.title shouldBe TitleText("Main Page")
    row.namespace shouldBe Namespace.Main
  }

  it should "read namespaces and ids" in {
    cell(ColumnType.namespace, "14") shouldBe Namespace.Category
    cell(ColumnType.pageId, "1") shouldBe PageId(1)
    cell(ColumnType.revisionId, "2") shouldBe RevisionId(2)
    cell(ColumnType.userId, "3") shouldBe UserId(3)
    cell(ColumnType.logId, "4") shouldBe LogId(4)
    cell(ColumnType.linkTargetId, "5") shouldBe LinkTargetId(5)
  }

  it should "read both written forms of a time as the same instant" in {
    cell(ColumnType.instant, "'20261201000000'") shouldBe Instant.parse("2026-12-01T00:00:00Z")
    cell(ColumnType.instant, "'2026-12-01 00:00:00'") shouldBe
      Instant.parse("2026-12-01T00:00:00Z")
    cell(ColumnType.instant, "'20240229134556'") shouldBe Instant.parse("2024-02-29T13:45:56Z")
    cell(ColumnType.instant, "'2024-02-29 13:45:56'") shouldBe
      Instant.parse("2024-02-29T13:45:56Z")
  }

  it should "refuse a time that is neither form or no real time" in {
    val wrong = Seq(
      "0000-00-00 00:00:00",
      "00000000000000",
      "20260230000000",
      "20261201240000",
      "2026-12-01T00:00:00",
      "2026-12-01 00:00:0x",
      "2026-12-01 00:00",
      "2026120100000",
      "202612010000000",
      "+0261201000000",
      ""
    )
    wrong.foreach { time =>
      withClue(time)(damage(ColumnType.instant, s"'$time'") shouldBe Unread)
    }
  }

  it should "read an enumeration by its text" in {
    cell(ColumnType.enumeration(_.length), "'page'") shouldBe 4
  }

  it should "read NULL as None only where a column may hold it" in {
    cell(ColumnType.nullable(ColumnType.long), "NULL") shouldBe None
    cell(ColumnType.nullable(ColumnType.long), "0") shouldBe Some(0L)
    cell(ColumnType.nullable(ColumnType.text), "''") shouldBe Some("")
  }

  it should "read the value that means none, and NULL, as None" in {
    val lang = ColumnType.noneWhen("", ColumnType.text)
    cell(lang, "''") shouldBe None
    cell(lang, "NULL") shouldBe None
    cell(lang, "'uk'") shouldBe Some("uk")
    val user = ColumnType.noneWhen("0", ColumnType.userId)
    cell(user, "0") shouldBe None
    cell(user, "10") shouldBe Some(UserId(10))
  }

  it should "compare the value that means none as bytes, which it does not decode" in {
    // The byte that is no UTF-8 reads as text like the value that means none, but is another.
    val text = ascii("CREATE TABLE `values` (`v_cell` blob);INSERT INTO `values` VALUES ('") ++
      Array(NotUtf8) ++ ascii("'),(''),('\\0\\'a'),(NULL);")
    val scanner = SqlScanner(ByteArrayInputStream(text), "values", SqlScanner.BufferSize)
    val undecoded = new RowView:
      export scanner.{text as _, *}
      def text(index: Int): String = fail("the value was read as text")
    def values(none: String) =
      scanner.next() shouldBe true
      ColumnType.noneWhen(none, ColumnType.bytes).read(undecoded, 0).map(_.toVector)
    values(String(Array(NotUtf8), UTF_8)) shouldBe Some(Vector(NotUtf8))
    values("") shouldBe None
    values("\u0000'") shouldBe Some(Vector[Byte](0, '\'', 'a'))
    values("") shouldBe None
  }

  it should "find the value that means none also when it is written with escapes" in {
    cell(ColumnType.noneWhen("a'b", ColumnType.text), "'a\\'b'") shouldBe None
    cell(ColumnType.noneWhen("a'b", ColumnType.text), "'a\\'c'") shouldBe Some("a'c")
    cell(ColumnType.noneWhen("a'b", ColumnType.text), "'a\\''") shouldBe Some("a'")
    cell(ColumnType.noneWhen("a'b", ColumnType.text), "'a\\'bc'") shouldBe Some("a'bc")
  }

  private val NotUtf8: Byte = -1

  private def ascii(text: String): Array[Byte] = text.getBytes(US_ASCII)

  private val Unread = "damaged dump: values table: a value of the column v_cell does not read"

  it should "fail for a value that does not read, naming the table and the column only" in {
    damage(ColumnType.boolean, "2") shouldBe Unread
    damage(ColumnType.long, "'x'") shouldBe Unread
    damage(ColumnType.long, "9223372036854775808") shouldBe Unread
    damage(ColumnType.int, "2147483648") shouldBe Unread
    damage(ColumnType.namespace, "2147483648") shouldBe Unread
    damage(ColumnType.double, "'x'") shouldBe Unread
    damage(ColumnType.decimal, "'x'") shouldBe Unread
    damage(ColumnType.pageId, "'x'") shouldBe Unread
    damage(ColumnType.nullable(ColumnType.long), "'x'") shouldBe Unread
    damage(ColumnType.noneWhen("", ColumnType.long), "'x'") shouldBe Unread
  }

  it should "refuse a double out of range, and text that only Java reads as a number" in {
    val wrong =
      Seq("1e999", "-1e999", "'NaN'", "'Infinity'", "'1d'", "'1f'", "'0x1p3'", "' 1'", "''")
    wrong.foreach(value => withClue(value)(damage(ColumnType.double, value) shouldBe Unread))
    cell(ColumnType.double, "-1.5E+7") shouldBe -1.5e7
    cell(ColumnType.double, "1e-999") shouldBe 0.0
  }

  it should "keep the value out of the failure's cause too" in {
    val failure = intercept[DumpError.Damaged](cell(ColumnType.double, "'x'"))
    Option(failure.getCause) shouldBe None
  }

  it should "fail for NULL in a column of any type that may not hold it" in {
    import ColumnType.*
    val types = Seq[ColumnType[?]](
      long,
      int,
      boolean,
      double,
      decimal,
      text,
      bytes,
      instant,
      expiry,
      namespace,
      pageId,
      revisionId,
      userId,
      logId,
      linkTargetId,
      enumeration(identity)
    )
    types.foreach(of =>
      damage(of, "NULL") shouldBe "damaged dump: values table: the column v_cell holds NULL"
    )
  }

  "LinkTargetId" should "hold its number and compare with its own kind only" in {
    LinkTargetId(1).value shouldBe 1L
    Vector(LinkTargetId(3)).collect { case LinkTargetId(number) => number } shouldBe Vector(3L)
    Vector(LinkTargetId(2), LinkTargetId(1)).sorted shouldBe Vector(
      LinkTargetId(1),
      LinkTargetId(2)
    )
    typeCheckErrors("LinkTargetId(1) == LinkTargetId(1)") shouldBe empty
    typeCheckErrors("LinkTargetId(1) == PageId(1)") should not be empty
    typeCheckErrors("LinkTargetId(1) == 1L") should not be empty
  }

  "DumpError" should "name the table and the run, or the file" in {
    DumpError.NoTable("pagelinks", "20261201").getMessage shouldBe
      "no table pagelinks in the run 20261201"
    DumpError.Mismatch("examplewiki-20261201-page.sql.gz").getMessage shouldBe
      "examplewiki-20261201-page.sql.gz is not the file the site describes: " +
      "another size or checksum"
  }
