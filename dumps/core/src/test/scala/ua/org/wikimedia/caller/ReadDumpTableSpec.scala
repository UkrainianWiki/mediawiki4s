package ua.org.wikimedia.caller

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.dumps.tables.PageTable
import ua.org.wikimedia.mediawiki4s.dumps.{TableFile, TableReader}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.TitleText

/** A caller of the library reads a dump's table by its columns. This spec's package is outside
  * `mediawiki4s`, so it sees only what a user of the library sees: it compiles only while
  * `TableFile`, a selection of columns, `foreach` and `fold` can be used from there.
  */
class ReadDumpTableSpec extends AnyFlatSpec with Matchers:

  private val Sql =
    """CREATE TABLE `page` (
      |  `page_id` int(8) unsigned NOT NULL AUTO_INCREMENT,
      |  `page_title` varbinary(255) NOT NULL DEFAULT '',
      |  `page_len` int(8) unsigned NOT NULL DEFAULT 0,
      |  PRIMARY KEY (`page_id`)
      |) ENGINE=InnoDB;
      |INSERT INTO `page` VALUES (101,'Example_page',20),(102,'It\'s',5);
      |INSERT INTO `page` VALUES (103,'Another_page',7);
      |""".stripMargin

  private val dump: TableReader = TableFile(() => ByteArrayInputStream(Sql.getBytes(UTF_8)))

  private val fields = PageTable.id ++ PageTable.title ++ PageTable.length

  /** The caller's own accumulator. */
  private final case class Lengths(pages: Int, total: Long, longest: Option[PageId], most: Long):

    def add(id: PageId, length: Long): Lengths = join(Lengths(1, length, Some(id), length))

    def join(other: Lengths): Lengths =
      val longer = if other.most > most then other else this
      Lengths(pages + other.pages, total + other.total, longer.longest, longer.most)

  private val NoPages = Lengths(0, 0L, None, 0L)

  "foreach" should "give a caller the selected columns of every row" in {
    val rows = Vector.newBuilder[(PageId, TitleText, Long)]
    val count =
      dump.foreach(PageTable)(fields)(page => rows += ((page.id, page.title, page.length)))
    count shouldBe 3L
    rows.result() shouldBe Vector(
      (PageId(101), TitleText("Example page"), 20L),
      (PageId(102), TitleText("It's"), 5L),
      (PageId(103), TitleText("Another page"), 7L)
    )
  }

  "fold" should "put the rows into a caller's own accumulator" in {
    val expected = Lengths(3, 32L, Some(PageId(101)), 20L)
    dump.fold(PageTable)(fields)(NoPages)(
      (sum, page) => sum.add(page.id, page.length),
      _.join(_)
    ) shouldBe expected
    dump.fold(PageTable, 1)(fields)(NoPages)(
      (sum, page) => sum.add(page.id, page.length),
      _.join(_)
    ) shouldBe expected
  }
