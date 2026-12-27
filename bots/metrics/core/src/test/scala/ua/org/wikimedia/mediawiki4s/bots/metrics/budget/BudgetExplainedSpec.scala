package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.nio.charset.StandardCharsets.UTF_8

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class BudgetExplainedSpec extends AnyFlatSpec with Matchers with EitherValues:

  private val Finding = BudgetFinding(
    BudgetCheck.PartsDiffer,
    "main",
    Some(2026),
    LineKey.read("prizes"),
    Fills.Granted,
    BigDecimal("400.50"),
    BigDecimal(390),
    isAtLeast = false
  )
  private val Rounded = BudgetExplained.of(Finding, "rounded by hand")
  private val Header = "year\tfinding\tsum\tother\treason\n"

  private def read(text: String) = BudgetExplained.read(text.getBytes(UTF_8))

  private def problems(rows: String): Vector[(Option[Long], Option[String])] =
    read(Header + rows).left.value.map { of =>
      of.file shouldBe "explained.tsv"
      (of.line, of.column)
    }

  "The explained findings of a budget" should "read as they were written" in {
    val all = Vector(
      Rounded,
      BudgetExplained(None, "total-differs|camp|||granted", 1, 2, "\"quoted\" # at first")
    )
    read(BudgetExplained.write(all)).value shouldBe all
    BudgetExplained.write(Vector(Rounded.copy(reason = " two\nlines\there "))) shouldBe
      s"${Header}2026\t${Finding.key}\t400.50\t390\ttwo lines here\n"
    BudgetExplained.Header.mkString("", "\t", "\n") shouldBe Header
  }

  it should "be told by their lines when they do not read" in {
    problems("26\tkey\t1\t2\twhy") shouldBe Vector(Some(2L) -> Some("year"))
    problems("2026\t\t1\t2\twhy") shouldBe Vector(Some(2L) -> Some("finding"))
    problems("2026\tkey\tone\t\twhy") shouldBe
      Vector(Some(2L) -> Some("sum"), Some(2L) -> Some("other"))
    problems("2026\tkey\t1\t2\t ") shouldBe Vector(Some(2L) -> Some("reason"))
    problems("2026\tkey\t1\t2\twhy\n2026\tkey\t1.0\t2\tother") shouldBe
      Vector(Some(3L) -> Some("finding"))
  }

  "An explanation" should "hold for the same finding with the same two sums" in {
    Rounded.isOf(Finding.copy(sum = BigDecimal("400.5"))) shouldBe true
    Rounded.isOf(Finding.copy(sum = BigDecimal(401))) shouldBe false
    Rounded.isOf(Finding.copy(other = BigDecimal(391))) shouldBe false
    Rounded.isOf(Finding.copy(column = Fills.Reported)) shouldBe false
  }

  it should "take the place of the one before, and be taken back when it is empty" in {
    val other = Rounded.copy(other = BigDecimal(391))
    BudgetExplained.having(Vector(other), Rounded) shouldBe Vector(other, Rounded)
    val changed = Rounded.copy(reason = "another")
    BudgetExplained.having(Vector(Rounded, other), changed) shouldBe Vector(changed, other)
    BudgetExplained.having(Vector(Rounded, other), Rounded.copy(reason = " \n")) shouldBe
      Vector(other)
    // Nothing would be read back of these.
    for reason <- Vector("\u0000", "\u0001\t\u0000", "\u001f") do
      BudgetExplained.having(Vector(Rounded, other), Rounded.copy(reason = reason)) shouldBe
        Vector(other)
  }
