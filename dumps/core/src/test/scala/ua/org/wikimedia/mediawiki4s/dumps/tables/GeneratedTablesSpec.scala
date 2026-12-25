package ua.org.wikimedia.mediawiki4s.dumps.tables

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant

import scala.io.Source
import scala.util.{Try, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.{
  DumpError,
  DumpTable,
  LinkTargetId,
  SqlScanner,
  TableFields,
  TableReader
}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.query.{Fields, RowOf}
import ua.org.wikimedia.mediawiki4s.title.{FileName, Namespace, TitleText}

/** The generated tables against the recorded `CREATE TABLE`s (`snapshots/tables`) and the files of
  * the generator, both on the test classpath.
  */
class GeneratedTablesSpec extends AnyFlatSpec with Matchers:

  private def lines(resource: String): Vector[String] =
    Using.resource(Source.fromInputStream(getClass.getResourceAsStream(resource), "UTF-8"))(
      _.getLines().toVector
    )

  /** The entries of a hand-kept or recorded list, each its fields. */
  private def entries(resource: String): Vector[Vector[String]] =
    lines(resource)
      .filterNot(line => line.isBlank || line.startsWith("#"))
      .map(_.split('\t').toVector)

  private type AnyColumn = TableFields[?, ?, ?]

  /** A published table with its object, the job that its recorded run names and the columns of its
    * `CREATE TABLE`, in its order.
    */
  private final case class Published(
      name: String,
      job: String,
      table: DumpTable,
      created: Vector[String]
  ):

    /** The columns the object has, by the name of the member. */
    val columns: Map[String, AnyColumn] =
      table.getClass.getMethods.toVector
        .filter(m => m.getParameterCount == 0 && m.getReturnType == classOf[TableFields[?, ?, ?]])
        .map(m => m.getName -> m.invoke(table).asInstanceOf[AnyColumn])
        .toMap

  private def createdColumns(table: String): Vector[String] =
    lines(s"/tables/created/$table.sql").collect { case s"  `$column` $_" => column }

  private val published: Vector[Published] =
    val jobs = entries("/tables/published.tsv").collect { case Vector(name, _, _, job, _) =>
      name -> job
    }.toMap
    val named = entries("/table-names.tsv").collect { case Vector(name, className) =>
      val companion = Class.forName(s"${getClass.getPackageName}.$className$$")
      Published(
        name,
        jobs(name),
        companion.getField("MODULE$").get(companion).asInstanceOf[DumpTable],
        createdColumns(name)
      )
    }
    named.map(_.name) should contain theSameElementsAs jobs.keys
    named

  /** The columns that a listed difference says are in one place only. */
  private def differences(kind: String): Set[String] =
    entries("/table-differences.tsv").collect { case Vector(column, `kind`, _) => column }.toSet

  private def sql(table: String, columns: Vector[String], values: Vector[String]): SqlScanner =
    val defined = columns.map(name => s"  `$name` varbinary(255)").mkString(",\n")
    val text = s"CREATE TABLE `$table` (\n$defined\n);\n" +
      s"INSERT INTO `$table` VALUES ${values.mkString("(", ",", ")")};\n"
    SqlScanner(ByteArrayInputStream(text.getBytes(UTF_8)), table, SqlScanner.BufferSize)

  private def read[T <: DumpTable, N <: Tuple, V <: Tuple](
      table: T,
      row: TableFields[T, N, V],
      cells: (String, String)*
  ): RowOf[N, V] =
    val (columns, values) = cells.toVector.unzip
    val scanner = sql(table.tableName, columns, values)
    val decode =
      row.reader(table.tableName, scanner.columns, TableReader.tableSource(table.tableName))
    scanner.next() shouldBe true
    decode(scanner)

  /** The only value of a row of one column, bytes as a vector, which compares by its content. */
  private def value(
      table: String,
      column: AnyColumn,
      columns: Vector[String],
      values: Vector[String]
  ): Any =
    def comparable(value: Any): Any = value match
      case bytes: Array[Byte] => bytes.toVector
      case Some(inner)        => Some(comparable(inner))
      case other              => other
    val scanner = sql(table, columns, values)
    val decode = column.reader(table, scanner.columns, TableReader.tableSource(table))
    scanner.next() shouldBe true
    comparable(decode(scanner).asInstanceOf[Product].productElement(0))

  "Every published table" should "have an object with its name and its job" in {
    published should not be empty
    for table <- published do
      table.table.tableName shouldBe table.name
      table.table.job shouldBe table.job
  }

  it should "have exactly the columns of its CREATE TABLE, but for the listed differences" in {
    val absent = differences("not in production")
    val extra = differences("only in production")
    for table <- published do
      withClue(table.name) {
        val listed = absent.filter(_.startsWith(s"${table.name}.")).map(_.dropWhile(_ != '.').tail)
        val expected = table.created.filterNot(c => extra(s"${table.name}.$c")) ++ listed
        table.columns.values.toVector
          .map(asked(table.name, _, Vector.empty)) should contain theSameElementsAs expected
      }
  }

  /** The column that `column` asks for and a table with the columns `created` lacks. */
  private def asked(table: String, column: AnyColumn, created: Vector[String]): String =
    intercept[DumpError.NoColumn](
      column.reader(table, created, TableReader.tableSource(table))
    ).column

  /** Checks that every column of `table` reads the same value whatever the order of the published
    * columns, and that one of the `absent` ones (`table.column`) is asked for in vain.
    */
  private def checkOrder(table: Published, absent: Set[String]): Unit =
    // a value that the column's type reads, another for each column
    def written(index: Int): Vector[String] =
      Vector(s"${index + 2}", "1", f"'202612010000$index%02d'")
    val values = table.created.zipWithIndex.map { (name, index) =>
      val column = table.columns.values.find { c =>
        Try(c.reader(table.name, Vector(name), TableReader.tableSource(table.name))).isSuccess
      }
      written(index)
        .find(v => column.forall(c => Try(value(table.name, c, Vector(name), Vector(v))).isSuccess))
        .getOrElse(fail(s"${table.name}.$name reads none of the values"))
    }
    for (label, column) <- table.columns do
      withClue(s"${table.name}: $label") {
        val name = asked(table.name, column, Vector.empty)
        if absent(s"${table.name}.$name") then
          asked(table.name, column, table.created) shouldBe name
        else
          value(table.name, column, table.created.reverse, values.reverse) shouldBe
            value(table.name, column, table.created, values)
      }

  it should "read the same row from its columns in the reverse order" in {
    val absent = differences("not in production")
    published.foreach(checkOrder(_, absent))
  }

  it should "fail with NoColumn for a column listed as not in production" in {
    // none is listed today, so a table is made to lack one
    val lacking = Published(
      "page",
      "pagetable",
      PageTable,
      createdColumns("page").filterNot(_ == "page_lang")
    )
    checkOrder(lacking, Set("page.page_lang"))
  }

  "The generator's reserved labels" should "be those of the selections" in {
    entries("/table-reserved-labels.tsv").flatten.toSet shouldBe Fields.Reserved
  }

  "PageTable" should "read a row" in {
    import PageTable.*
    val row = id ++ namespace ++ title ++ isRedirect ++ isNew ++ random ++ touched ++
      linksUpdated ++ latest ++ PageTable.length ++ contentModel ++ lang
    val page = read(
      PageTable,
      row,
      "page_id" -> "7",
      "page_namespace" -> "14",
      "page_title" -> "'Приклад_\\'а\\''",
      "page_is_redirect" -> "1",
      "page_is_new" -> "0",
      "page_random" -> "0.25",
      "page_touched" -> "'20261201010203'",
      "page_links_updated" -> "NULL",
      "page_latest" -> "0",
      "page_len" -> "3000000000",
      "page_content_model" -> "'wikitext'",
      "page_lang" -> "NULL"
    )
    page.id shouldBe PageId(7)
    page.namespace shouldBe Namespace.Category
    page.title shouldBe TitleText("Приклад 'а'")
    page.isRedirect shouldBe true
    page.isNew shouldBe false
    page.random shouldBe 0.25
    page.touched shouldBe Instant.parse("2026-12-01T01:02:03Z")
    page.linksUpdated shouldBe None
    page.latest shouldBe None
    page.length shouldBe 3000000000L
    page.contentModel shouldBe Some("wikitext")
    page.lang shouldBe None

    val saved = read(
      PageTable,
      latest ++ linksUpdated,
      "page_links_updated" -> "'20261201010203'",
      "page_latest" -> "70"
    )
    saved.latest shouldBe Some(RevisionId(70))
    saved.linksUpdated shouldBe Some(Instant.parse("2026-12-01T01:02:03Z"))
  }

  "CategoryLinksTable" should "read a row, its type known or not" in {
    import CategoryLinksTable.*
    def link(written: String) = read(
      CategoryLinksTable,
      from ++ `type` ++ sortkey ++ sortkeyPrefix ++ timestamp ++ collationId ++ targetId,
      "cl_from" -> "7",
      "cl_sortkey" -> "'\\0*\\n'",
      "cl_timestamp" -> "'2026-12-01 01:02:03'",
      "cl_sortkey_prefix" -> "''",
      "cl_type" -> written,
      "cl_collation_id" -> "3",
      "cl_target_id" -> "9"
    )
    val subcategory = link("'subcat'")
    subcategory.from shouldBe PageId(7)
    subcategory.`type` shouldBe Type.Subcat
    subcategory.sortkey shouldBe Array[Byte](0, '*', '\n')
    subcategory.sortkeyPrefix shouldBe ""
    subcategory.timestamp shouldBe Instant.parse("2026-12-01T01:02:03Z")
    subcategory.collationId shouldBe 3L
    subcategory.targetId shouldBe LinkTargetId(9)
    link("'newkind'").`type` shouldBe Type.Other("newkind")
    link("'newkind'").`type`.wire shouldBe "newkind"
  }

  "ImageTable" should "read a row with its values that mean none, and without them" in {
    import ImageTable.*
    val row = name ++ bytes ++ width ++ bits ++ metadata ++ mediaType ++ majorMime ++ timestamp
    def image(size: String, metadata: String, media: String, major: String) = read(
      ImageTable,
      row,
      "img_name" -> "'Example.svg'",
      "img_size" -> "1234",
      "img_width" -> size,
      "img_metadata" -> metadata,
      "img_bits" -> size,
      "img_media_type" -> media,
      "img_major_mime" -> major,
      "img_timestamp" -> "'20261201010203'"
    )
    val bare = image("0", "''", "NULL", "'unknown'")
    bare.name shouldBe FileName("Example.svg")
    bare.bytes shouldBe 1234L
    bare.width shouldBe None
    bare.bits shouldBe None
    bare.metadata shouldBe None
    bare.mediaType shouldBe None
    bare.majorMime shouldBe MajorMime.Unknown
    bare.timestamp shouldBe Instant.parse("2026-12-01T01:02:03Z")

    val full = image("640", "'{\\0}'", "'3D'", "'newkind'")
    full.width shouldBe Some(640L)
    full.metadata.map(_.toVector) shouldBe Some(Vector[Byte]('{', 0, '}'))
    full.mediaType shouldBe Some(MediaType.V3D)
    full.majorMime shouldBe MajorMime.Other("newkind")
  }

  "GlobalImageLinksTable" should "read a row whose page has no id, and one with it" in {
    import GlobalImageLinksTable.*
    def use(id: String, name: String) = read(
      GlobalImageLinksTable,
      wiki ++ page ++ pageNamespaceId ++ pageNamespaceName ++ pageTitle ++ to,
      "gil_wiki" -> "'examplewiki'",
      "gil_page" -> id,
      "gil_page_namespace_id" -> "-1",
      "gil_page_namespace" -> name,
      "gil_page_title" -> "'Example'",
      "gil_to" -> "'Example.svg'"
    )
    val without = use("0", "NULL")
    without.wiki shouldBe "examplewiki"
    without.page shouldBe None
    without.pageNamespaceId shouldBe Namespace.Special
    without.pageNamespaceName shouldBe None
    val withId = use("10", "''")
    withId.page shouldBe Some(PageId(10))
    withId.pageNamespaceName shouldBe Some("")
    withId.pageTitle shouldBe Some("Example")
    withId.to shouldBe Some("Example.svg")
  }
