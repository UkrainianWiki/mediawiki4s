package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{ByteArrayInputStream, IOException, InputStream}
import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class SqlScannerSpec extends AnyFlatSpec with Matchers:

  private type Rows = Vector[Vector[Option[String]]]

  private val SmallBuffers = 1 to 64

  private val Redirect = create("redirect", "rd_from", "rd_title")

  private val Insert = "INSERT INTO `redirect` VALUES "

  /** A `CREATE TABLE` as the dumps write it, with keys and with types that hold commas. */
  private def create(table: String, columns: String*): String =
    val lines = columns.map(column => s"  `$column` varbinary(255) NOT NULL DEFAULT '',") ++ Seq(
      s"  PRIMARY KEY (`${columns.head}`),",
      s"  UNIQUE KEY `unique_name` (`${columns.head}`,`${columns.last}`),",
      s"  KEY `key_name` (`${columns.last}`)"
    )
    s"""-- MariaDB dump 10.19
       |DROP TABLE IF EXISTS `$table`;
       |CREATE TABLE `$table` (
       |${lines.mkString("\n")}
       |) ENGINE=InnoDB DEFAULT CHARSET=binary;
       |/*!40000 ALTER TABLE `$table` DISABLE KEYS */;
       |""".stripMargin

  private def input(text: String): InputStream = ByteArrayInputStream(text.getBytes(UTF_8))

  private def rowsOf(scanner: SqlScanner): Rows =
    Iterator
      .continually(scanner)
      .takeWhile(_.next())
      .map(row => Vector.tabulate(row.size)(i => Option.unless(row.isNull(i))(row.text(i))))
      .toVector

  private def scan(text: String, table: String, bufferSize: Int): (Vector[String], Rows) =
    val scanner = SqlScanner(input(text), table, bufferSize)
    (scanner.columns, rowsOf(scanner))

  private def rows(text: String): Rows =
    val (_, all) = scan(text, "redirect", SqlScanner.BufferSize)
    all

  private def ofBlock(text: String, startsInRows: Boolean): SqlScanner =
    val bytes = text.getBytes(UTF_8)
    val block = Blocks.Block(bytes, bytes.length, startsInRows)
    SqlScanner.ofRows(block, "redirect", Vector("rd_from", "rd_title"), "a file: redirect table")

  private def block(text: String, startsInRows: Boolean): Rows =
    rowsOf(ofBlock(text, startsInRows))

  private def values(texts: String*): Vector[Option[String]] = texts.map(Some(_)).toVector

  private def damage(read: => Any): String = intercept[DumpError.Damaged](read).getMessage

  /** A scanner at the first row of `text`. */
  private def atFirstRow(text: String): SqlScanner =
    val scanner = SqlScanner(input(text), "redirect", SqlScanner.BufferSize)
    scanner.next() shouldBe true
    scanner

  "SqlScanner.columns" should "name the columns of the CREATE TABLE, its keys left out" in {
    val scanner = SqlScanner(input(Redirect + Insert + "(1,'A');"), "redirect", 16)
    scanner.columns shouldBe Vector("rd_from", "rd_title")
    scanner.next() shouldBe true
    scanner.columns shouldBe Vector("rd_from", "rd_title")
    scanner.text(1) shouldBe "A"
  }

  it should "read types, defaults and comments that hold commas, parentheses and quotes" in {
    val text =
      """CREATE TABLE `redirect` (
        |  `kind` enum('a,b','c)') NOT NULL DEFAULT 'a,b',
        |  `size` decimal(10,2) DEFAULT NULL COMMENT 'it\'s `not`, (a) column',
        |  `made` timestamp NOT NULL DEFAULT current_timestamp(),
        |  CONSTRAINT `positive` CHECK (`size` > 0)
        |);
        |""".stripMargin
    scan(text, "redirect", 16) shouldBe (Vector("kind", "size", "made"), Vector.empty)
  }

  it should "take the columns of its own table only" in {
    val text = create("redirects", "x") + Redirect + create("page", "y")
    scan(text, "redirect", 16) shouldBe (Vector("rd_from", "rd_title"), Vector.empty)
  }

  it should "refuse a dump without the table's CREATE TABLE, with rows or without" in {
    Seq("", create("page", "page_id"), Insert + "(1,'A');", Insert + "(1,'A');\n" + Redirect)
      .foreach(text => damage(scan(text, "redirect", 16)) should include("no CREATE TABLE"))
    damage(rows(Insert + "(1,'A');")) shouldBe
      "damaged dump: redirect table: no CREATE TABLE before its rows"
  }

  "SqlScanner" should "read MySQL's escapes" in {
    rows(Redirect + Insert + """(1,'A\\B\"C\'D'),(2,'Line\nbreak\ttab\0end\Z'),(3,'\r\b\q\%\є');""")
      .shouldBe(
        Vector(
          values("1", "A\\B\"C'D"),
          values("2", "Line\nbreak\ttab\u0000end\u001a"),
          values("3", "\r\bq%є")
        )
      )
  }

  it should "tell NULL from a text that says so" in {
    rows(Redirect + Insert + "(NULL,'NULL'),(1,'');") shouldBe
      Vector(Vector(None, Some("NULL")), values("1", ""))
  }

  it should "keep a number's text" in {
    rows(Redirect + Insert + "(-1,0.87),(1.5e-7,-2.0E+3);") shouldBe
      Vector(values("-1", "0.87"), values("1.5e-7", "-2.0E+3"))
  }

  it should "read rows on one line, on several lines and over several statements" in {
    val text = Redirect + Insert + "(1,'A'),(2,'B');\nINSERT INTO `redirect` VALUES\n(3,'C'),\n" +
      "( 4 , 'D' ) ,\r\n\t(5,'E');\n-- Dump completed"
    rows(text) shouldBe Vector("A", "B", "C", "D", "E").zipWithIndex.map((title, i) =>
      values((i + 1).toString, title)
    )
  }

  it should "pass over other tables, comments and an opening inside a quoted text" in {
    val text = Redirect +
      """INSERT INTO `notes` VALUES ('INSERT INTO `redirect` VALUES (9,\'x\');');
        |INSERT INTO `notes` VALUES ("it\"s; INSERT INTO `redirect` VALUES (8,'B');");
        |/* INSERT INTO `redirect` VALUES (7,'C'); **/
        |-- it's INSERT INTO `redirect` VALUES (6,'D');
        |INSERT INTO `redirects` VALUES (5,'E');
        |INSERT INTO `redirect` VALUES (2,'INSERT INTO `redirect` VALUES (4,1);');
        |""".stripMargin
    rows(text) shouldBe Vector(values("2", "INSERT INTO `redirect` VALUES (4,1);"))
  }

  it should "give no rows for a table without an INSERT, however often it is asked" in {
    val scanner = SqlScanner(input(Redirect), "redirect", 16)
    scanner.next() shouldBe false
    scanner.next() shouldBe false
    scanner.size shouldBe 0
    scanner.columns shouldBe Vector("rd_from", "rd_title")
  }

  it should "read the same rows through a buffer of any size" in {
    val text = Redirect + "INSERT INTO `notes` VALUES ('it\\'s',1);\n" + Insert +
      """(1,'Довга_назва_\'є\'_\\'),(-20,NULL),
        |(300,'Line\nbreak');
        |INSERT INTO `redirect` VALUES (1.5e-7,'');
        |-- Dump completed""".stripMargin
    val expected = Vector(
      values("1", "Довга_назва_'є'_\\"),
      Vector(Some("-20"), None),
      values("300", "Line\nbreak"),
      values("1.5e-7", "")
    )
    SmallBuffers.foreach { bufferSize =>
      withClue(s"a buffer of $bufferSize: ") {
        scan(text, "redirect", bufferSize) shouldBe (Vector("rd_from", "rd_title"), expected)
      }
    }
  }

  it should "read the same rows from a stream that gives a few bytes at a time" in {
    val text = Redirect + Insert + """(1,'Довга_\'назва'),(-20,NULL),(300,'Line\nbreak');"""
    val slow = new InputStream:
      private val whole = input(text)
      private val lengths = Iterator.continually(1 to 3).flatten
      override def read(): Int = whole.read()
      override def read(into: Array[Byte], from: Int, length: Int): Int =
        whole.read(into, from, length.min(lengths.next()))
    rowsOf(SqlScanner(slow, "redirect", 100)) shouldBe
      Vector(values("1", "Довга_'назва"), Vector(Some("-20"), None), values("300", "Line\nbreak"))
  }

  it should "give bytes that are not UTF-8 unchanged, and as replacement characters in a text" in {
    val text = Redirect + Insert + "(1,'\u00dc\\0\u00ff'),(2,'\u00dc\u00ff');"
    SmallBuffers.foreach { bufferSize =>
      val in = ByteArrayInputStream(text.getBytes(ISO_8859_1))
      val scanner = SqlScanner(in, "redirect", bufferSize)
      scanner.next() shouldBe true
      scanner.bytes(1) shouldBe Array(0xdc, 0x00, 0xff).map(_.toByte)
      scanner.text(1) shouldBe "\ufffd\u0000\ufffd"
      scanner.next() shouldBe true
      scanner.bytes(1) shouldBe Array(0xdc, 0xff).map(_.toByte)
      scanner.text(1) shouldBe "\ufffd\ufffd"
    }
  }

  it should "read whole numbers, quoted ones too" in {
    val low = atFirstRow(Redirect + Insert + s"(${Long.MinValue},'20261201000000');")
    low.long(0) shouldBe Long.MinValue
    low.long(1) shouldBe 20261201000000L
    val high = atFirstRow(Redirect + Insert + s"(${Long.MaxValue},-0);")
    high.long(0) shouldBe Long.MaxValue
    high.long(1) shouldBe 0L
  }

  it should "refuse as a whole number what is none, without showing it" in {
    Seq("9223372036854775808", "-9223372036854775809", "0.87", "1e5", "-", "''", "'4x7'", "NULL")
      .foreach { value =>
        val row = atFirstRow(Redirect + Insert + s"(1,$value);")
        withClue(s"$value: ") {
          intercept[NumberFormatException](row.long(1)).getMessage shouldBe
            "value 1 of the row is not a whole number"
        }
      }
  }

  it should "refuse the text of a NULL and a value the row does not have" in {
    val row = atFirstRow(Redirect + Insert + "(1,NULL);")
    a[NoSuchElementException] should be thrownBy row.text(1)
    a[NoSuchElementException] should be thrownBy row.bytes(1)
    an[IndexOutOfBoundsException] should be thrownBy row.text(2)
    row.next() shouldBe false
    an[IndexOutOfBoundsException] should be thrownBy row.isNull(0)
  }

  it should "refuse a text cut anywhere before the end of its statement" in {
    val text = Redirect + Insert + """(1,'A\'b'),(2,NULL);"""
    val first = text.indexOf("CREATE")
    val statements = Seq(text.indexOf("/*"), text.indexOf("INSERT")).flatMap(at => at - 1 to at)
    val afterComment = text.indexOf("*/;") + 2
    (first until text.length).filterNot(at => (statements :+ afterComment).contains(at)).foreach {
      cut =>
        withClue(s"cut at $cut: ") {
          a[DumpError.Damaged] should be thrownBy rows(text.take(cut))
        }
    }
    rows(text) should have size 2
  }

  it should "refuse a row with a value too many or too few, naming the table and the counts" in {
    damage(rows(Redirect + Insert + "(1,'A'),(2,'Secret',3);")) shouldBe
      "damaged dump: redirect table: a row has 3 values, not 2"
    damage(rows(Redirect + Insert + "(1);")) shouldBe
      "damaged dump: redirect table: a row has 1 values, not 2"
  }

  it should "refuse what is not a row, a value or a separator" in {
    Seq("(x,'A');", "(1,'A' 'B');", "(1,'A') (2,'B');", "1,'A';", "(1,NONE);", "(1,);", "();")
      .foreach { text =>
        withClue(s"$text: ") {
          damage(rows(Redirect + Insert + text)) should startWith("damaged dump: redirect table: ")
        }
      }
  }

  it should "refuse the table's INSERT with a list of columns rather than pass over its rows" in {
    damage(rows(Redirect + "INSERT INTO `redirect` (`rd_title`,`rd_from`) VALUES ('A',1);"))
      .shouldBe("damaged dump: redirect table: an INSERT without VALUES after the table's name")
  }

  it should "pass a failed read on as it is" in {
    val broken = new InputStream:
      private val start = input(Redirect + Insert + "(1,'A'),(2,")
      override def read(): Int =
        val next = start.read()
        if next < 0 then throw IOException("cut") else next
      override def read(into: Array[Byte], from: Int, length: Int): Int =
        val count = start.read(into, from, length)
        if count < 0 then throw IOException("cut") else count
    val scanner = SqlScanner(broken, "redirect", 16)
    scanner.next() shouldBe true
    intercept[IOException](scanner.next()).getMessage shouldBe "cut"
  }

  "SqlScanner.ofRows" should "read a block that starts in rows or between statements" in {
    val both = Vector(values("1", "A"), values("2", "B"))
    block("(1,'A'),\n(2,'B');\n", true) shouldBe both
    block("(1,'A');\nINSERT INTO `redirect` VALUES\n(2,'B');\n", true) shouldBe both
    block("INSERT INTO `redirect` VALUES\n(1,'A'),\n(2,'B');\n", false) shouldBe both
    block("UNLOCK TABLES;\n-- Dump completed\n", false) shouldBe empty
    block("", false) shouldBe empty
  }

  it should "know its columns before it reads" in {
    ofBlock("", false).columns shouldBe Vector("rd_from", "rd_title")
  }

  it should "read no further than the block in its array" in {
    val bytes = "(1,'A');\n(2,'B');\n".getBytes(UTF_8)
    val first = Blocks.Block(bytes, bytes.length / 2, startsInRows = true)
    rowsOf(SqlScanner.ofRows(first, "redirect", Vector("a", "b"), "x")) shouldBe
      Vector(values("1", "A"))
  }

  it should "refuse a block that does not start as it says or ends too early, naming the file" in {
    val wrong = Seq(
      ("1,'A');\n", true, "a row does not start with ("),
      ("INSERT INTO `redirect` VALUES (1,'A');", true, "a row does not start with ("),
      ("", true, "the text ends inside a statement"),
      ("'A'),\n", false, "the text ends inside a statement"),
      ("(1,'A'),\n", true, "the text ends inside a statement"),
      ("(1,'A')", true, "the text ends inside a statement"),
      ("(1,'A;\n", true, "a string is not closed"),
      ("(1,'A',2);\n", true, "a row has 3 values, not 2")
    )
    wrong.foreach { (text, startsInRows, what) =>
      withClue(s"$text: ") {
        damage(block(text, startsInRows)) shouldBe
          s"damaged dump: a file: redirect table: $what"
      }
    }
  }

  "SqlScanner of a whole dump" should "give every row as Wikimedia's dumps write them" in {
    val five = Vector("rd_from", "rd_namespace", "rd_title", "rd_interwiki", "rd_fragment")
    val several = create("redirect", five*) + create("category", "a", "b", "c", "d", "e") +
      """INSERT INTO `category` VALUES (1,'NowCommons',0,0,0);
        |INSERT INTO `redirect` VALUES (2,0,'A','','');
        |INSERT INTO `redirects` VALUES (3,0,'B','','');
        |""".stripMargin
    val fixtures = Vector(
      (
        "redirect",
        create("redirect", five*) +
          """INSERT INTO `redirect` VALUES
            |(2,0,'Есперанто','',''),
            |(6077247,0,'Куш\'яр_ібн_Лаббан','','');
            |/*!40000 ALTER TABLE `redirect` ENABLE KEYS */;
            |-- Dump completed on 2026-12-02  0:54:31
            |""".stripMargin,
        Vector(
          values("2", "0", "Есперанто", "", ""),
          values("6077247", "0", "Куш'яр_ібн_Лаббан", "", "")
        )
      ),
      (
        "redirect",
        create("redirect", five*) +
          """INSERT INTO `redirect` VALUES (1,-1,'A\\B\"C','',NULL),(2,0,'Part, (one)','de','');
            |INSERT INTO `redirect` VALUES (3,0,'Line\nbreak\ttab\0end',NULL,'');
            |""".stripMargin,
        Vector(
          Vector(Some("1"), Some("-1"), Some("A\\B\"C"), Some(""), None),
          values("2", "0", "Part, (one)", "de", ""),
          Vector(Some("3"), Some("0"), Some("Line\nbreak\ttab\u0000end"), None, Some(""))
        )
      ),
      (
        "page",
        create("page", "a", "b", "c", "d", "e", "f", "g") +
          "INSERT INTO `page` VALUES (1,0,'A',0.874117632551,1.5e-7,-2.0E+3,'20261201000000');",
        Vector(values("1", "0", "A", "0.874117632551", "1.5e-7", "-2.0E+3", "20261201000000"))
      ),
      ("redirect", several, Vector(values("2", "0", "A", "", ""))),
      ("category", several, Vector(values("1", "NowCommons", "0", "0", "0"))),
      (
        "redirect",
        create("redirect", five*) +
          """INSERT INTO `notes` VALUES ('INSERT INTO `redirect` VALUES (9,0,7,NULL,NULL);');
            |INSERT INTO `notes` VALUES ("it\"s INSERT INTO `redirect` VALUES (8,0,'B','','');");
            |/* INSERT INTO `redirect` VALUES (7,0,'C','',''); */
            |-- INSERT INTO `redirect` VALUES (6,0,'D','','');
            |INSERT INTO `redirect` VALUES (2,0,'A','','');
            |""".stripMargin,
        Vector(values("2", "0", "A", "", ""))
      )
    )
    fixtures.foreach { (table, text, expected) =>
      withClue(s"$text: ") {
        val (_, scanned) = scan(text, table, SqlScanner.BufferSize)
        scanned shouldBe expected
      }
    }
    val none = create("redirect", five*)
    rows(none) shouldBe empty
    Seq("(1,0,'Unclosed", "(x,0,'A','','');", "(1,0,'A' 'B');").foreach { text =>
      damage(rows(none + Insert + text)) should startWith("damaged dump: redirect table: ")
    }
  }

  it should "give the rows of an INSERT after a statement that does not end" in {
    val rest = Insert + "(1,'A'),(2,'B');\n" + Insert + "(3,'C');"
    val unended = Redirect.replace("CHARSET=binary;", "CHARSET=binary")
    unended should not be Redirect
    Seq(
      Redirect + "stray text\n" + rest,
      Redirect + "INSERT INTO `notes` VALUES ('INSERT INTO `redirect` VALUES (9,1);')\n" + rest,
      unended + rest
    ).foreach { text =>
      SmallBuffers.foreach { bufferSize =>
        val (_, scanned) = scan(text, "redirect", bufferSize)
        scanned shouldBe Vector(values("1", "A"), values("2", "B"), values("3", "C"))
      }
    }
  }

  it should "refuse rows before the CREATE TABLE, also after a statement that does not end" in {
    damage(rows("stray text\n" + Insert + "(1,'A');\n" + Redirect)) should
      endWith("no CREATE TABLE before its rows")
  }
