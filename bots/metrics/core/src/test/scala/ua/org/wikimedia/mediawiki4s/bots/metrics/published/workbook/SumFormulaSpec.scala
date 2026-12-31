package ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook

import java.util.Locale

import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{PublishedSum, SumText}

class SumFormulaSpec extends AnyFlatSpec with Matchers:

  /** The formula's cells as text, those taken away after a `-`, then its coefficient and rounding.
    */
  private def read(formula: String): Option[(String, Option[BigDecimal], Option[Int])] =
    SumFormula.read(formula).map { sum =>
      val cells = sum.plus.map(_.text) ++ sum.minus.map(ref => s"-${ref.text}")
      (cells.mkString(" "), sum.times, sum.roundedTo)
    }

  private def column(name: String, from: Int, to: Int): String =
    (from to to).map(row => s"$name$row").mkString(" ")

  private def sum(cells: String) = Some((cells, None, None))

  "A sum" should "be the cells of its ranges" in {
    read("SUM(B4:B18)") shouldBe sum(column("B", 4, 18))
    read("SUM(C5:B4)") shouldBe sum("B4 C4 B5 C5")
    read("SUM($B$4:B$6)") shouldBe sum(column("B", 4, 6))
  }

  it should "tell what is taken away" in {
    read("SUM(G4:G17)-G14") shouldBe sum(s"${column("G", 4, 17)} -G14")
    read("SUM(B4,-(C4-D4))") shouldBe sum("B4 D4 -C4")
    read("-B4+C4") shouldBe sum("C4 -B4")
  }

  it should "be of cells one by one, with or without the function" in {
    read("SUM(B20+B32+B45)") shouldBe sum("B20 B32 B45")
    read("B4+C4") shouldBe sum("B4 C4")
    read("+B4+C4") shouldBe sum("B4 C4")
    read("G19") shouldBe sum("G19")
    read("B4+B4") shouldBe sum("B4 B4")
  }

  it should "be read in any case, with either separator and with spaces" in {
    read(" sum( b4:b5 ; C4, d4 ) ") shouldBe sum("B4 B5 C4 D4")
  }

  it should "be of the same cells whatever the computer's language" in {
    val saved = Locale.getDefault
    Locale.setDefault(Locale.forLanguageTag("tr-TR"))
    try read("i4+ai5") shouldBe sum("I4 AI5")
    finally Locale.setDefault(saved)
  }

  "A rounded sum" should "have its coefficient and the unit it is rounded to" in {
    read("ROUND(B19*0.9, -1)") shouldBe Some(("B19", Some(BigDecimal("0.9")), Some(10)))
    read("ROUND(T31*0.6;-1)") shouldBe Some(("T31", Some(BigDecimal("0.6")), Some(10)))
    read("Round(SUM(B4:B5)*0.9,0)") shouldBe Some(("B4 B5", Some(BigDecimal("0.9")), Some(1)))
    read("ROUND(B19*0.9, -1.0)") shouldBe Some(("B19", Some(BigDecimal("0.9")), Some(10)))
    read("ROUND(B19*0.8, -0.5)") shouldBe Some(("B19", Some(BigDecimal("0.8")), Some(1)))
    read("ROUND(B4+C4,-2)") shouldBe Some(("B4 C4", None, Some(100)))
    read("B19*0.9") shouldBe Some(("B19", Some(BigDecimal("0.9")), None))
    read("(B4+C4)*0.9") shouldBe Some(("B4 C4", Some(BigDecimal("0.9")), None))
    read("ROUND(-B4*0.9,-1)") shouldBe Some(("-B4", Some(BigDecimal("0.9")), Some(10)))
  }

  it should "be read within the bounds within which a table keeps it" in {
    for zeros <- 0 to 9 do
      val sum = SumFormula.read(s"ROUND(B4*0.9,-${zeros.toString})").get
      val kept = PublishedSum(Vector("Example"), Vector.empty, sum.times, sum.roundedTo)
      SumText.readScale(SumText.scale(kept)) shouldBe Some((sum.times, sum.roundedTo))
    SumText.readScale("0.9 to 9999999999") shouldBe None
    SumText.readScale("to 2147483648") shouldBe None
  }

  "The names of a sum" should "be read in one go, however long one is" in {
    val long = "x" * 400_000
    val began = System.nanoTime()
    SumText.readNames(s"$long; -a\\;b; \\-c;; d\\\\; e") shouldBe
      Some((Vector(long, "-c", "d\\", "e"), Vector("a;b")))
    (System.nanoTime() - began).nanos should be < 3.seconds
  }

  "Any other formula" should "not be known" in {
    Vector(
      "Round((16+18)/2-10,0)",
      "AVERAGE(B1:B2)",
      "Plan!B4",
      "SUM(Plan!B4:B6)",
      "'Example plan'!B4",
      "1269+147",
      "SUM(B4:B18)+5",
      "B4+C4*0.9",
      "SUM(B4+C4*0.9)",
      "ROUND(B4+C4*0.9,-1)",
      "B4*0.9+C4",
      "B4*C4",
      "B4/2",
      "B19*90%",
      "B4:B18",
      "SUM(B4:B18+C4:C18)",
      "SUM(B:B)",
      "SUM(B4 B5)",
      "SUM()",
      "SUM(B4,)",
      "SUM(B4:B18",
      "SUM(B4))",
      "ROUND(T31*0,6;-1)",
      "ROUND(B4,2)",
      "ROUND(B4,-10)",
      "ROUND(B4)",
      "ROUND(B4,-1)+C4",
      "ROUNDUP(B4,-1)",
      "SUM(ROUND(B4,-1))",
      "SUMIF(B4:B18,\">3\")",
      "SUM(#REF!)",
      "Rate",
      "XFE4",
      "\"B4\"",
      ""
    ).foreach(formula => withClue(s"$formula: ") { read(formula) shouldBe None })
  }

  "A formula made to exhaust the reader" should "not be known" in {
    read("SUM(A1:XFD1048576)") shouldBe None
    read(s"SUM(${Vector.fill(500)("A1:A9999").mkString(",")})") shouldBe None
    read("(" * 4000 + "B4" + ")" * 4000) shouldBe None
    read("(" * 1000000) shouldBe None
    read("B4" + "+B4" * 1000000) shouldBe None
  }
