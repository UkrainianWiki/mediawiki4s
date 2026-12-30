package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{FileAlreadyExistsException, Files, Path}
import java.time.LocalDate
import java.util.zip.GZIPOutputStream

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.{bzip2, temporary}
import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, DumpFolder, TableReader}
import ua.org.wikimedia.mediawiki4s.item.{EntityAnswer, Summary}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

import MadeItems.*

class ItemExtractSpec extends AnyFlatSpec with Matchers:

  private val Day = LocalDate.of(2026, 1, 2)
  private val TablesDay = LocalDate.of(2025, 12, 20)
  private val Names = Vector("ukwiki", "crhwiki")
  private val Languages = Vector("uk", "en")

  /** The columns of each table that the extract reads. */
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
  private def run(root: Path, wiki: String, database: String, tables: Map[String, Vector[String]]) =
    val folder = Files.createDirectories(root.resolve(database).resolve("20251220"))
    for (table, rows) <- tables do
      val packed = ByteArrayOutputStream()
      Using.resource(GZIPOutputStream(packed))(_.write(sql(table, rows).getBytes(UTF_8)))
      Files.write(folder.resolve(s"$database-20251220-$table.sql.gz"), packed.toByteArray): Unit
    DumpFolder(root).run(wiki, TablesDay)

  private def using(entities: String*): Map[String, Vector[String]] =
    Map("wbc_entity_usage" -> entities.toVector.map(id => s"'$id'"))

  private val used = item("Q2", Map("uk" -> "Зразок"), Map("enwiki" -> "Example"))
  private val withPage = item("Q3", Map("en" -> "Example"), Map("crhwiki" -> "Bir"))
  private val strange = item(
    "Q4",
    pages = Map("xxwiki" -> "?"),
    more = """"P1":[{"mainsnak":{"snaktype":"value","property":"P1","datatype":"nobody-knows"}}]"""
  )
  private val nobodys = item("Q5", Map("uk" -> "Нічий"), Map("enwiki" -> "Nobody's"))
  private val target = item("Q6", Map("uk" -> "Ціль"))
  private val property5 = property("P5", "string", Map("uk" -> "властивість"))
  private val dump = MadeItems.dump(Vector(used, withPage, strange, nobodys, target, property5))

  /** Q50 was merged into Q2, Q51 into Q50, Q52 into Q6, which nobody uses but by that name, and P6
    * into P5. Q60 was there when the tables were made; of Q61 no row tells what it was merged into.
    * The talk page of Q70 is no item, nor is one with a title of the other kind (Q72, P8). Q80 and
    * P10 are the last, and were merged.
    */
  private val wikidata = Map(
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

  private def withParts[A](bytes: Array[Byte])(
      test: (Path, ItemDump, Vector[TableReader], TableReader) => A
  ): A =
    temporary: root =>
      val file = root.resolve("wikidata-20260102-all.json.bz2")
      Files.write(file, bytes): Unit
      test(
        root,
        ItemDump(file),
        Vector(
          run(root, "uk.wikipedia", "ukwiki", using("Q2", "Q2", "Q52", "Q99", "L7", "P5")),
          run(root, "crh.wikipedia", "crhwiki", using("Q4"))
        ),
        run(root, "www.wikidata", "wikidatawiki", wikidata)
      )

  "An extract" should "have what the wikis use, what has a page there and every property" in {
    withParts(bzip2(dump)): (root, dump, wikis, merged) =>
      val told = Vector.newBuilder[ItemExtract.Progress]
      val folder = root.resolve("store")
      val about =
        ItemExtract(dump, wikis, Names, Some(merged)).write(folder, Languages, 2, told += _)
      about shouldBe ItemStore.About(Day, Names, Languages, 6, 5, 2, true, true)

      Using.resource(ItemStore.open(folder)): store =>
        store.about shouldBe about
        val source = store.of("crhwiki")
        val kept = Map("Q2" -> used, "Q3" -> withPage, "Q4" -> strange, "Q6" -> target) +
          ("P5" -> property5)
        val gone = Map("Q50" -> "Q2", "Q51" -> "Q50", "Q52" -> "Q6", "P6" -> "P5") ++
          Map("Q80" -> "Q2", "P10" -> "P5")
        val missing = Vector("Q70", "Q71", "Q72", "Q79", "P8", "P9")
        // The dump has Q5, Q60 and Q61 are not settled, and the tables end before the others
        val left = Vector("Q5", "Q60", "Q61", "Q81", "Q99", "P11")
        val asked = kept.keys ++ gone.keys ++ missing ++ left
        source.entities(asked.toVector.map(id)) shouldBe
          kept.map((number, json) => id(number) -> EntityAnswer.Found(json)) ++
          gone.map((number, to) => id(number) -> EntityAnswer.Redirect(id(to))) ++
          missing.map(id(_) -> EntityAnswer.Missing)
        source
          .summaries((missing ++ left).map(id), Vector("uk"), Vector.empty)
          .keySet shouldBe missing.map(id).toSet
        source.itemsOf(Vector("Bir", "Example").map(PageTitle(_))) shouldBe
          Map(PageTitle("Bir") -> Some(id("Q3")), PageTitle("Example") -> None)
        source.summaries(Vector(id("Q52")), Vector("uk"), Vector.empty)(id("Q52")).labels shouldBe
          Map("uk" -> "Ціль")
        source.summaries(Vector(id("Q51")), Vector("uk"), Vector.empty) shouldBe
          Map(id("Q51") -> Summary.Missing.copy(mergedInto = Some(id("Q50"))))

      val size = Files.size(dump.file)
      told.result() shouldBe Vector(
        ItemExtract.Progress.Used("ukwiki", 4),
        ItemExtract.Progress.Used("crhwiki", 1),
        ItemExtract.Progress.Merged(7),
        ItemExtract.Progress.Reading(size, size, 5),
        ItemExtract.Progress.Linked("ukwiki", 0),
        ItemExtract.Progress.Linked("crhwiki", 1),
        // Q99, which is above Q80
        ItemExtract.Progress.Lacking(1, 1)
      )
  }

  it should "be of a part when the dump is one, and settle nothing then" in {
    val packed = bzip2(MadeItems.dump(Vector(used)))
    withParts(packed.dropRight(2)): (root, dump, wikis, merged) =>
      val folder = root.resolve("store")
      val about = ItemExtract(dump, wikis, Names, Some(merged)).write(folder, Languages, 2, _ => ())
      about.isWhole shouldBe false
      about.unsettled shouldBe 0
      Using.resource(ItemStore.open(folder)):
        _.of("ukwiki").entities(Vector("Q50", "Q60", "Q99").map(id)) shouldBe
          Map(id("Q50") -> EntityAnswer.Redirect(id("Q2")))
  }

  it should "know of no merged item without the tables" in {
    withParts(bzip2(dump)): (root, dump, wikis, _) =>
      val folder = root.resolve("store")
      ItemExtract(dump, wikis, Names, None).write(folder, Languages, 1, _ => ()) shouldBe
        ItemStore.About(Day, Names, Languages, 6, 4, 0, true, false)
      Using.resource(ItemStore.open(folder)):
        _.of("ukwiki").entities(Vector("Q50", "Q99").map(id)) shouldBe Map.empty
  }

  it should "know numbers up to the last of the tables, merged or not" in {
    withParts(bzip2(dump)): (root, dump, wikis, _) =>
      val tables = Map("page" -> Vector("1,0,'Q2',0", "2,0,'Q90',0"), "redirect" -> Vector.empty)
      val wikidata = run(root.resolve("others"), "www.wikidata", "wikidatawiki", tables)
      val folder = root.resolve("store")
      ItemExtract(dump, wikis, Names, Some(wikidata)).write(folder, Languages, 2, _ => ()): Unit
      Using.resource(ItemStore.open(folder)):
        _.of("ukwiki").entities(Vector("Q89", "Q90", "Q91", "P1").map(id)) shouldBe
          Map(id("Q89") -> EntityAnswer.Missing)
  }

  it should "count an entity once that the dump has twice" in {
    withParts(bzip2(MadeItems.dump(Vector(used, withPage, used)))): (root, dump, wikis, merged) =>
      val about = ItemExtract(dump, wikis, Names, Some(merged))
        .write(root.resolve("store"), Languages, 2, _ => ())
      about.entities shouldBe 2
      about.kept shouldBe 2
  }

  "The dump's file" should "be looked for before any table is read" in {
    withParts(bzip2(dump)): (root, _, wikis, merged) =>
      val file = root.resolve("wikidata-20260103-all.json.bz2")
      val before = listed(root)
      the[DumpError.NoFile] thrownBy
        ItemExtract(ItemDump(file), wikis, Names, Some(merged))
          .write(root.resolve("store"), Languages, 2, _ => fail("it reads")) shouldBe
        DumpError.NoFile(file.toString)
      listed(root) shouldBe before
  }

  it should "be told when a line of it is no JSON" in {
    withParts(bzip2(MadeItems.dump(Vector(withPage, """{"type":"item","id":"Q2",oh}""")))):
      (root, dump, wikis, _) =>
        (the[DumpError.Damaged] thrownBy
          ItemExtract(dump, wikis, Names, None)
            .write(
              root.resolve("store"),
              Languages,
              2,
              _ => ()
            )).what shouldBe "wikidata-20260102-all.json.bz2: Q2 is no entity in JSON"
  }

  "Tables of another wiki" should "be refused by the name of their run" in {
    withParts(bzip2(dump)): (_, dump, wikis, merged) =>
      for names <- Vector(Vector("ukwikki", "crhwiki"), Names.reverse) do
        an[IllegalArgumentException] should be thrownBy
          ItemExtract(dump, wikis, names, Some(merged))
      an[IllegalArgumentException] should be thrownBy
        ItemExtract(dump, wikis, Names, wikis.headOption)
  }

  they should "be refused before the dump is read when they have no entity" in {
    withParts(bzip2(dump)): (root, dump, wikis, _) =>
      val others = root.resolve("others")
      val tables = Map("page" -> Vector("1,0,'Example',0"), "redirect" -> Vector.empty)
      val told = Vector.newBuilder[ItemExtract.Progress]
      an[IllegalArgumentException] should be thrownBy
        ItemExtract(
          dump,
          wikis,
          Names,
          Some(run(others, "www.wikidata", "wikidatawiki", tables))
        ).write(root.resolve("store"), Languages, 2, told += _)
      told.result() should have size 2
      Files.exists(root.resolve("store")) shouldBe false
  }

  "The folder" should "have no store after a failure or an interrupt" in {
    val broken = MadeItems.dump(Vector(used, withPage) ++ Vector.fill(20000)("<no entity>"))
    withParts(broken): (root, dump, wikis, _) =>
      val before = listed(root)
      a[DumpError.Damaged] should be thrownBy
        ItemExtract(dump, wikis, Names, None).write(root.resolve("store"), Languages, 2, _ => ())
      listed(root) shouldBe before
    withParts(bzip2(dump)): (root, dump, wikis, _) =>
      val before = listed(root)
      an[InterruptedException] should be thrownBy
        ItemExtract(dump, wikis, Names, None).write(
          root.resolve("store"),
          Languages,
          2,
          _ => Thread.currentThread.interrupt()
        )
      Thread.interrupted(): Unit
      listed(root) shouldBe before
  }

  it should "not be written over, which is told before anything is read" in {
    withParts(bzip2(dump)): (root, dump, wikis, _) =>
      a[FileAlreadyExistsException] should be thrownBy
        ItemExtract(dump, wikis, Names, None)
          .write(root.resolve("ukwiki"), Languages, 2, _ => fail("it reads"))
  }

  private def listed(folder: Path): Set[String] =
    Using.resource(Files.list(folder))(_.iterator.asScala.map(_.getFileName.toString).toSet)

  "The names of the wikis" should "be one for each, all different" in {
    withParts(bzip2(dump)): (_, dump, wikis, _) =>
      for names <- Vector(Names.take(1), Vector("ukwiki", "ukwiki"), Names :+ "dewiki") do
        an[IllegalArgumentException] should be thrownBy ItemExtract(dump, wikis, names, None)
      an[IllegalArgumentException] should be thrownBy
        ItemExtract(dump, Vector.empty, Vector.empty, None)
  }
