package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{LocalDate, YearMonth}

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.LinePair
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.Checked

/** Made-up rates, pairs and moves, and their files. */
class BudgetMoneySpec extends AnyFlatSpec with Matchers with EitherValues:

  import RatePeriod.*

  private val Day = LocalDate.of(2026, 3, 31)
  private val March = Month(YearMonth.of(2026, 3))

  private val OfYear = LocalRate("USD", "XYZ", Year(2026), BigDecimal("12.5"))
  private val OfMarch = LocalRate("USD", "XYZ", March, BigDecimal(10))

  private val Source1 = SourceId("s1")
  private val Main = Fund("main", "Example grant", "USD", LocalDate.of(2025, 1, 1), Day, true)
  private val Camp = Fund("camp", "Example camp", "EUR", Day, Day, false)

  private def line(fund: String, year: Option[Int], key: String): Line =
    Line(
      fund,
      year,
      keyOf(key),
      None,
      None,
      key,
      None,
      None,
      None,
      LineOf.Nothing,
      None,
      None,
      Origins(Source1, None, None, None)
    )

  private def keyOf(text: String): LineKey = LineKey.read(text).getOrElse(fail(text))

  private val Ours = Budget(
    Vector(Main, Camp),
    Vector(
      line("main", Some(2026), "prizes"),
      line("main", Some(2026), "rent"),
      line("main", Some(2026), "total"),
      line("main", Some(2025), "travel"),
      line("camp", None, "food"),
      line("camp", None, "rent")
    ),
    Vector.empty
  )

  private def bytes(lines: String*): Array[Byte] =
    lines.map(_.replace("|", "\t") + "\n").mkString.getBytes(UTF_8)

  private def problems(of: Checked[?]): Vector[(String, Long, String)] =
    of.left.value.map(why => (why.file, why.line.getOrElse(0L), why.column.getOrElse("")))

  private def usd(rates: LocalRate*)(amount: String, day: LocalDate): Option[BigDecimal] =
    Rates(rates.toVector).convert(BigDecimal(amount), "XYZ", "USD", day)

  "A rate" should "make 100 of 1250 at 12.5" in {
    usd(OfYear)("1250", Day) shouldBe Some(BigDecimal(100))
    usd(OfYear)("-1250", Day) shouldBe Some(BigDecimal(-100))
  }

  it should "be the month's before the year's, and none of another month or year" in {
    usd(OfYear, OfMarch)("1250", Day) shouldBe Some(BigDecimal(125))
    usd(OfYear, OfMarch)("1250", Day.plusDays(1)) shouldBe Some(BigDecimal(100))
    usd(OfMarch)("1250", Day.plusDays(1)) shouldBe None
    usd(OfYear)("1250", Day.plusYears(1)) shouldBe None
  }

  it should "work from its currency into the local one too" in {
    Rates(Vector(OfYear)).convert(BigDecimal(100), "USD", "XYZ", Day) shouldBe
      Some(BigDecimal(1250))
  }

  it should "not be needed in one currency, nor be made by way of a third" in {
    Rates.Empty.convert(BigDecimal(5), "USD", "USD", Day) shouldBe Some(BigDecimal(5))
    Rates(Vector(OfYear, OfYear.copy(currency = "EUR")))
      .convert(BigDecimal(5), "EUR", "USD", Day) shouldBe None
  }

  it should "leave a thousand thirds right to a cent" in {
    val third = usd(OfYear.copy(rate = BigDecimal(3)))("1", Day).getOrElse(fail("no rate"))
    val sum = Vector.fill(1000)(third).sum
    (sum * 3 - 1000).abs should be < BigDecimal("0.0000001")
  }

  "The rates' file" should "be written and read back the same" in {
    val rates =
      Rates(Vector(OfYear, OfMarch, LocalRate("EUR", "XYZ", March, BigDecimal("41.2345"))))
    Rates.read(Rates.write(rates).getBytes(UTF_8)).value shouldBe rates
    Rates.write(rates).linesIterator.take(3).toVector shouldBe Vector(
      "currency\tlocal\tperiod\trate",
      "USD\tXYZ\t2026\t12.5",
      "USD\tXYZ\t2026-03\t10"
    )
  }

  it should "tell every row that is no rate" in {
    val file = bytes(
      "currency|local|period|rate",
      "USD|XYZ|2026|12,5",
      "USD|XYZ|2026-01|0",
      "USD|XYZ|2026-02|-3",
      "USD|XYZ|2026-13|3",
      "USD|XYZ|March|3",
      "usd|XYZ|2026-03|3",
      "USD||2026-04|3",
      "USD|USD|2026-05|1",
      "USD|XYZ|2026-06|many",
      "USD|XYZ|2026|12.6",
      "XYZ|USD|2026|0.08"
    )
    problems(Rates.read(file)) shouldBe Vector(
      ("rates.tsv", 3L, "rate"),
      ("rates.tsv", 4L, "rate"),
      ("rates.tsv", 5L, "period"),
      ("rates.tsv", 6L, "period"),
      ("rates.tsv", 7L, "currency"),
      ("rates.tsv", 8L, "local"),
      ("rates.tsv", 9L, "local"),
      ("rates.tsv", 10L, "rate"),
      ("rates.tsv", 11L, "period"),
      ("rates.tsv", 12L, "period")
    )
  }

  "The pairs' file" should "be written and read back the same" in {
    val pairs = Vector(
      LinePair("main", Some(2026), "\"Example\" prizes", keyOf("prizes")),
      LinePair("main", Some(2026), "# 5", keyOf("rent")),
      LinePair("camp", None, "Prizes", keyOf("food"))
    )
    LinePair.read(LinePair.write(pairs).getBytes(UTF_8), Ours).value shouldBe pairs
    LinePair.write(pairs).linesIterator.next() shouldBe "fund\tyear\twritten\tkey"
  }

  it should "tell every row that is no pair, and keep one whose line is gone" in {
    val file = bytes(
      "fund|year|written|key",
      "main|2026|Prizes|prizes",
      "main|2026|prizes.|rent",
      "main|2025|Prizes|prizes",
      "other|2026|Gifts|prizes",
      "main||Gifts|prizes",
      "camp|2026|Gifts|food",
      "main|2026||prizes",
      "main|2026|-|prizes",
      "main|2026|Gifts|",
      "main|2026|Gifts|a b",
      "main|2026|All|total"
    )
    problems(LinePair.read(file, Ours)) shouldBe Vector(
      ("expense-lines.tsv", 3L, "written"),
      ("expense-lines.tsv", 5L, "fund"),
      ("expense-lines.tsv", 6L, "year"),
      ("expense-lines.tsv", 7L, "year"),
      ("expense-lines.tsv", 8L, "written"),
      ("expense-lines.tsv", 9L, "written"),
      ("expense-lines.tsv", 10L, "key"),
      ("expense-lines.tsv", 11L, "key"),
      ("expense-lines.tsv", 12L, "key")
    )
    val gone = bytes("fund|year|written|key", "main|2025|Prizes|prizes")
    LinePair.read(gone, Ours).value shouldBe
      Vector(LinePair("main", Some(2025), "Prizes", keyOf("prizes")))
  }

  "The moves' file" should "be written and read back the same" in {
    val moves = Vector(
      Move(Day, "main", Some(2026), keyOf("prizes"), keyOf("rent"), BigDecimal("500.5"), "a, b"),
      Move(Day, "camp", None, keyOf("food"), keyOf("rent"), BigDecimal(1), "")
    )
    Move.read(Move.write(moves).getBytes(UTF_8), Ours).value shouldBe moves
    Move.write(moves).linesIterator.next() shouldBe
      "date\tfund\tyear\tfrom\tto\tamount\treason"
  }

  it should "tell every row that is no move" in {
    val file = bytes(
      "date|fund|year|from|to|amount|reason",
      "2026-02-30|main|2026|prizes|rent|5|",
      "2026-03-01|other|2026|prizes|rent|5|",
      "2026-03-01|main|2024|prizes|rent|5|",
      "2026-03-01|main|2026|travel|rent|5|",
      "2026-03-01|main|2026|prizes|food|5|",
      "2026-03-01|main|2026|prizes|prizes|5|",
      "2026-03-01|main|2026|prizes|total|5|",
      "2026-03-01|main|2026|prizes|rent|0|",
      "2026-03-01|main|2026|prizes|rent|-5|",
      "2026-03-01|main|2026|prizes|rent|€5|",
      "2026-03-01|main|2026|prizes|rent|USD 5|",
      "2026-03-01|main|2026|prizes||5|"
    )
    problems(Move.read(file, Ours)) shouldBe Vector(
      ("moves.tsv", 2L, "date"),
      ("moves.tsv", 3L, "fund"),
      ("moves.tsv", 4L, "year"),
      ("moves.tsv", 5L, "from"),
      ("moves.tsv", 6L, "to"),
      ("moves.tsv", 7L, "to"),
      ("moves.tsv", 8L, "to"),
      ("moves.tsv", 9L, "amount"),
      ("moves.tsv", 10L, "amount"),
      ("moves.tsv", 11L, "amount"),
      ("moves.tsv", 13L, "to")
    )
  }

  "A problem of these files" should "quote no cell" in {
    val rates = Rates.read(bytes("currency|local|period|rate", "secret|secret|secret|secret"))
    val pairs = LinePair.read(bytes("fund|year|written|key", "secret|secret||se cret"), Ours)
    val moves = Move.read(
      bytes("date|fund|year|from|to|amount|reason", "secret|main|2026|secret|secret|secret|"),
      Ours
    )
    Vector[Checked[?]](rates, pairs, moves).foreach { read =>
      read.left.value should not be empty
      read.left.value.mkString should not include "secret"
    }
  }
