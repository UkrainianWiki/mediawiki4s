package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.zip.GZIPOutputStream

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.dumps.{DumpFolder, TableReader}

/** Made-up tables of a wiki's dump. */
object MadeTables:

  private val TablesDay = LocalDate.of(2025, 12, 20)

  /** The columns of each table that the module reads. */
  private val Columns = Map(
    "wbc_entity_usage" -> Vector("eu_entity_id varbinary"),
    "page" -> Vector(
      "page_id int",
      "page_namespace int",
      "page_title varbinary",
      "page_is_redirect tinyint"
    ),
    "redirect" -> Vector(
      "rd_from int",
      "rd_namespace int",
      "rd_title varbinary",
      "rd_interwiki varbinary"
    )
  )

  private def sql(table: String, rows: Vector[String]): String =
    val columns = Columns(table).map: column =>
      s"  `${column.replace(" ", "` ")}(255) NOT NULL"
    val insert =
      if rows.isEmpty then ""
      else s"INSERT INTO `$table` VALUES ${rows.mkString("(", "),(", ")")};\n"
    s"CREATE TABLE `$table` (\n${columns.mkString(",\n")}\n) ENGINE=InnoDB;\n$insert"

  /** A run of a wiki with these tables, in a folder under `root`. */
  def madeRun(
      root: Path,
      wiki: String,
      database: String,
      tables: Map[String, Vector[String]]
  ): TableReader =
    val folder = Files.createDirectories(root.resolve(database).resolve("20251220"))
    for (table, rows) <- tables do
      val packed = ByteArrayOutputStream()
      Using.resource(GZIPOutputStream(packed))(_.write(sql(table, rows).getBytes(UTF_8)))
      Files.write(folder.resolve(s"$database-20251220-$table.sql.gz"), packed.toByteArray): Unit
    DumpFolder(root).run(wiki, TablesDay)

  /** Those of Wikidata. Q50 was merged into Q2, Q51 into Q50, Q52 into Q6, which nobody uses but by
    * that name, and P6 into P5. Q60 was there when the tables were made; of Q61 no row tells what
    * it was merged into. The talk page of Q70 is no item, nor is one with a title of the other kind
    * (Q72, P8). Q80 and P10 are the last, and were merged.
    */
  val wikidata: Map[String, Vector[String]] = Map(
    "page" -> Vector(
      "1,0,'Q2',0",
      "2,0,'Q50',1",
      "3,0,'Q51',1",
      "4,0,'Q52',1",
      "5,120,'P6',1",
      "6,0,'Q60',0",
      "7,0,'Q61',1",
      "8,1,'Q70',1",
      "9,4,'Q71',0",
      "10,120,'P5',0",
      "11,0,'Q5',1",
      "12,0,'Q80',1",
      "13,120,'P10',1",
      "14,120,'Q72',0",
      "15,0,'P8',0"
    ),
    "redirect" -> Vector(
      "2,0,'Q2',''",
      "3,0,'Q50',''",
      "4,0,'Q6',''",
      "5,120,'P5',''",
      "8,0,'Q2',''",
      "11,0,'Q2',''",
      "12,0,'Q2',''",
      "13,120,'P5',''"
    )
  )
