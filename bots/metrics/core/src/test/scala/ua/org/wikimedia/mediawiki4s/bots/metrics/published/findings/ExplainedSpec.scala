package ua.org.wikimedia.mediawiki4s.bots.metrics.published.findings

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles

class ExplainedSpec extends AnyFlatSpec with Matchers with EitherValues with InputFiles:

  private val Key = "sum-differs|result|year|||files|"
  private val Rounded = Explained(2025, Key, Some(400), Some(900), "rounded by hand")

  private def file(text: String): Path =
    Files.writeString(folder().resolve("published-explained.tsv"), text, UTF_8)

  private def problems(row: String): Vector[(Option[Long], Option[String])] =
    val text = s"year\tfinding\tpublished\tcounted\treason\n$row\n"
    Explained.read(file(text)).left.value.map(of => (of.line, of.column))

  "The explained findings" should "read as they were written" in {
    val all = Vector(
      Rounded,
      Explained(2024, "only-published|x", None, None, "\"quoted\" # at first"),
      Explained(2025, Key, Some(400), Some(-1), "again")
    )
    Explained.read(file(Explained.write(all))).value shouldBe all
    Explained.write(Vector(Rounded.copy(reason = " two\nlines\there "))) shouldBe
      s"year\tfinding\tpublished\tcounted\treason\n2025\t$Key\t400\t900\ttwo lines here\n"
  }

  it should "be told by their lines when they do not read" in {
    problems(s"25\t$Key\t1\t2\twhy") shouldBe Vector(Some(2L) -> Some("year"))
    problems("2025\t\t1\t2\twhy") shouldBe Vector(Some(2L) -> Some("finding"))
    problems(s"2025\t$Key\tone\t2.5\twhy") shouldBe
      Vector(Some(2L) -> Some("published"), Some(2L) -> Some("counted"))
    problems(s"2025\t$Key\t1\t2\t ") shouldBe Vector(Some(2L) -> Some("reason"))
    problems(s"2025\t$Key\t1\t2\twhy\n2025\t$Key\t1\t2\tother") shouldBe
      Vector(Some(3L) -> Some("finding"))
  }

  "A reason" should "be given to a finding with its figures, and taken back when it is empty" in {
    val other = Rounded.copy(counted = Some(901))
    Explained.having(Vector(other), Rounded) shouldBe Vector(other, Rounded)
    val changed = Rounded.copy(reason = "another")
    Explained.having(Vector(Rounded, other), changed) shouldBe Vector(changed, other)
    Explained.having(Vector(Rounded, other), Rounded.copy(reason = " \n")) shouldBe Vector(other)
  }

  it should "be taken back by one that would leave nothing in the file" in {
    for reason <- Vector("\u0000", "\u0001\t\u0000", "\u001f") do
      Explained.having(Vector(Rounded), Rounded.copy(reason = reason)) shouldBe Vector.empty
  }
