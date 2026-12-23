package ua.org.wikimedia.mediawiki4s.dumps

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class SqlDumpSpec extends AnyFlatSpec with Matchers:

  private val Header =
    """-- MariaDB dump 10.19
      |CREATE TABLE `redirect` (
      |  `rd_from` int(8) unsigned NOT NULL DEFAULT 0
      |) ENGINE=InnoDB DEFAULT CHARSET=binary;
      |/*!40000 ALTER TABLE `redirect` DISABLE KEYS */;
      |""".stripMargin

  private def rows(text: String, table: String): Vector[Vector[Option[String]]] =
    val kept = Vector.newBuilder[Vector[Option[String]]]
    val count =
      SqlDump.rows(ByteArrayInputStream(text.getBytes(UTF_8)), table)(kept.addOne(_): Unit)
    val all = kept.result()
    count shouldBe all.size
    all

  private def values(texts: String*): Vector[Option[String]] = texts.map(Some(_)).toVector

  "SqlDump.rows" should "give every row, one to a line as the dump writes them" in {
    rows(
      Header +
        """INSERT INTO `redirect` VALUES
          |(2,0,'Есперанто','',''),
          |(6077247,0,'Куш\'яр_ібн_Лаббан','','');
          |/*!40000 ALTER TABLE `redirect` ENABLE KEYS */;
          |-- Dump completed on 2026-12-02  0:54:31
          |""".stripMargin,
      "redirect"
    ) shouldBe Vector(
      values("2", "0", "Есперанто", "", ""),
      values("6077247", "0", "Куш'яр_ібн_Лаббан", "", "")
    )
  }

  it should "read rows on one line, several statements, escapes, NULL and negative numbers" in {
    rows(
      Header +
        """INSERT INTO `redirect` VALUES (1,-1,'A\\B\"C','',NULL),(2,0,'Part, (one)','de','');
          |INSERT INTO `redirect` VALUES (3,0,'Line\nbreak\ttab\0end',NULL,'');
          |""".stripMargin,
      "redirect"
    ) shouldBe Vector(
      Vector(Some("1"), Some("-1"), Some("A\\B\"C"), Some(""), None),
      values("2", "0", "Part, (one)", "de", ""),
      Vector(Some("3"), Some("0"), Some("Line\nbreak\ttab\u0000end"), None, Some(""))
    )
  }

  it should "read decimal numbers and numbers with an exponent as the dump writes them" in {
    rows(
      "INSERT INTO `page` VALUES (1,0,'A',0.874117632551,1.5e-7,-2.0E+3,'20261201000000');",
      "page"
    ) shouldBe Vector(
      values("1", "0", "A", "0.874117632551", "1.5e-7", "-2.0E+3", "20261201000000")
    )
  }

  it should "skip the statements of another table" in {
    val text =
      """INSERT INTO `category` VALUES (1,'NowCommons',0,0,0);
        |INSERT INTO `redirect` VALUES (2,0,'A','','');
        |INSERT INTO `redirects` VALUES (3,0,'B','','');
        |""".stripMargin
    rows(text, "redirect") shouldBe Vector(values("2", "0", "A", "", ""))
    rows(text, "category") shouldBe Vector(values("1", "NowCommons", "0", "0", "0"))
  }

  it should "not take a statement's opening inside a quoted text or a comment for one" in {
    val text =
      """INSERT INTO `notes` VALUES ('INSERT INTO `redirect` VALUES (9,0,7,NULL,NULL);');
        |INSERT INTO `notes` VALUES ("it\"s INSERT INTO `redirect` VALUES (8,0,'B','','');");
        |/* INSERT INTO `redirect` VALUES (7,0,'C','',''); */
        |-- INSERT INTO `redirect` VALUES (6,0,'D','','');
        |INSERT INTO `redirect` VALUES (2,0,'A','','');
        |""".stripMargin
    rows(text, "redirect") shouldBe Vector(values("2", "0", "A", "", ""))
  }

  it should "give nothing for a dump without rows" in {
    rows(Header, "redirect") shouldBe empty
  }

  it should "refuse a row it cannot read, naming the table" in {
    val unclosed = intercept[DumpError.Damaged](
      rows(Header + "INSERT INTO `redirect` VALUES (1,0,'Unclosed", "redirect")
    )
    unclosed.getMessage should include("redirect")
    a[DumpError.Damaged] should be thrownBy rows(
      Header + "INSERT INTO `redirect` VALUES (x,0,'A','','');",
      "redirect"
    )
    a[DumpError.Damaged] should be thrownBy rows(
      Header + "INSERT INTO `redirect` VALUES (1,0,'A' 'B');",
      "redirect"
    )
  }
