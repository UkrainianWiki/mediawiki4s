package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.Register
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles

class TableFileSpec extends AnyFlatSpec with Matchers with InputFiles:

  private val ByteOrderMark = "\uFEFF"

  private val Header = "activity\tname\tprogramme\tstart\tend\twiki\tsource\tvalue\tcounts"
  private val Bad = "photos\tPhotos\tcontests\t2025-03-10\t2025-03-20\t\ttyped\tmany\tfiles"

  "TableFile" should "number its rows as the register's problems are, whatever comes before them" in {
    val lines =
      Vector(ByteOrderMark + "# the year's activities", "", Header, "# a comment", " ", Bad)
    val text = lines.map(_ + "\r\n").mkString
    val file = Files.writeString(folder().resolve("activities.tsv"), text, UTF_8)

    val told = Register.read(file).left.map(_.flatMap(_.line))
    val table = TableFile.read(text)

    told shouldBe Left(Vector(6L))
    table.columns shouldBe Header.split('\t').toVector
    table.rows shouldBe Vector(TableRow(6, Bad.split('\t').toVector))
  }

  it should "find the header behind a byte-order mark" in {
    TableFile.read(ByteOrderMark + "activity\tname\n").columns shouldBe Vector("activity", "name")
  }

  it should "give each row as many cells as there are columns" in {
    val table = TableFile.read("a\t b \tc\n1\n1\t\t3\t4\n 1 \t2\t3")
    table.columns shouldBe Vector("a", "b", "c")
    table.rows shouldBe Vector(
      TableRow(2, Vector("1", "", "")),
      TableRow(3, Vector("1", "", "3")),
      TableRow(4, Vector(" 1 ", "2", "3"))
    )
  }

  it should "open the table of a register that the engine refuses" in {
    val text = "activity\tactivity\tnotes\nphotos\tagain\tmine\n"
    val file = Files.writeString(folder().resolve("activities.tsv"), text, UTF_8)
    Register.read(file).isLeft shouldBe true

    val table = TableFile.read(text)
    table.columns shouldBe Vector("activity", "activity", "notes")
    table.rows shouldBe Vector(TableRow(2, Vector("photos", "again", "mine")))
  }

  it should "have no column and no row without a header" in {
    for text <- Vector("", "\n# only a comment\n") do
      val table = TableFile.read(text)
      table.columns shouldBe empty
      table.rows shouldBe empty
  }
