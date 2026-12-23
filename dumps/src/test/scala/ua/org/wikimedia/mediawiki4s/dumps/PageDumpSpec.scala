package ua.org.wikimedia.mediawiki4s.dumps

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.Namespace

class PageDumpSpec extends AnyFlatSpec with Matchers:

  private val Header =
    """-- MariaDB dump 10.19
      |CREATE TABLE `page` (
      |  `page_id` int(8) unsigned NOT NULL AUTO_INCREMENT
      |) ENGINE=InnoDB DEFAULT CHARSET=binary;
      |""".stripMargin

  private def rows(text: String): Vector[PageRow] =
    val kept = Vector.newBuilder[PageRow]
    val count = PageDump.read(ByteArrayInputStream(text.getBytes(UTF_8)))(kept.addOne(_): Unit)
    val all = kept.result()
    count shouldBe all.size
    all

  "PageDump.read" should "give each page's id, namespace, title and whether it is a redirect" in {
    rows(
      Header +
        """INSERT INTO `page` VALUES
          |(1,0,'Головна_сторінка',0,0,0.123456789012,'20261130120000','20261130120000',101,2048,'wikitext',NULL),
          |(7,4,'Rules',1,1,4.5e-05,'20261130120000',NULL,102,30,'wikitext',NULL);
          |""".stripMargin
    ) shouldBe Vector(
      PageRow(PageId(1), Namespace.Main, "Головна_сторінка", redirect = false),
      PageRow(PageId(7), Namespace.Project, "Rules", redirect = true)
    )
  }

  it should "read the four columns whatever follows them" in {
    rows(Header + "INSERT INTO `page` VALUES (3,0,'A',0);") shouldBe
      Vector(PageRow(PageId(3), Namespace.Main, "A", redirect = false))
  }

  it should "refuse a row that is not the page table's" in {
    a[DumpError.Damaged] should be thrownBy rows(
      Header + "INSERT INTO `page` VALUES (1,0,'A');"
    )
    a[DumpError.Damaged] should be thrownBy rows(
      Header + "INSERT INTO `page` VALUES (1,'main','A',0);"
    )
    a[DumpError.Damaged] should be thrownBy rows(
      Header + "INSERT INTO `page` VALUES (1,0,'A',2);"
    )
    a[DumpError.Damaged] should be thrownBy rows(
      Header + "INSERT INTO `page` VALUES (1,0,NULL,0);"
    )
  }
