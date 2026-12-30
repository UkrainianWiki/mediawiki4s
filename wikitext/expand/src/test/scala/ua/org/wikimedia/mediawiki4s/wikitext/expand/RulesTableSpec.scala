package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.util.zip.GZIPOutputStream

import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class RulesTableSpec extends AnyFlatSpec with Matchers:

  private def row(code: String): RulesTable.Row = RulesTable.of(code).get

  private def words(text: String): Vector[String] = text.split(' ').toVector

  "The table of languages" should "have what each language needs in every line" in {
    RulesTable.codes.size should be > 500
    RulesTable.codes.distinct shouldBe RulesTable.codes
    for code <- RulesTable.codes do
      withClue(code):
        val language = row(code)
        for months <- Vector("months", "monthsOf", "shortMonths") do
          language.texts(months) should have size 12
        for days <- Vector("days", "shortDays") do language.texts(days) should have size 7
        for format <- Vector("time", "date", "both", "pretty") do
          language.text(format) should not be empty
        language.text("decimal") should not be empty
        language.text("nan") should not be empty
        LanguageRules.of(code) should not be empty
        language.text("from").toIntOption should not be empty
        for digits <- Vector("digits", "grouped") do
          val found = language.text(digits)
          Set(0, 10) should contain(found.codePointCount(0, found.length))
  }

  it should "have Ukrainian as it was written by hand" in {
    val uk = row("uk")
    uk.text("decimal") shouldBe ","
    uk.text("group") shouldBe "\u00a0"
    uk.text("sizes") shouldBe "3"
    uk.text("from") shouldBe "5"
    uk.text("nan") shouldBe "Не число"
    uk.text("digits") shouldBe ""
    uk.texts("months") shouldBe words(
      "січень лютий березень квітень травень червень липень серпень вересень жовтень листопад грудень"
    )
    uk.texts("monthsOf") shouldBe words(
      "січня лютого березня квітня травня червня липня серпня вересня жовтня листопада грудня"
    )
    uk.texts("shortMonths") shouldBe
      words("січ лют бер кві трав чер лип сер вер жов лис груд")
    uk.texts("days") shouldBe words("неділя понеділок вівторок середа четвер п'ятниця субота")
    uk.texts("shortDays") shouldBe words("Нд Пн Вт Ср Чт Пт Сб")
    Vector("time", "date", "both", "pretty").map(uk.text) shouldBe
      Vector("H:i", "j xg Y", "H:i, j xg Y", "j F")
    uk.texts("cases").take(3) shouldBe Vector("genitive", "(.+)ія$", "$1ії")
  }

  it should "have English as it was written by hand" in {
    val en = row("en")
    en.text("decimal") shouldBe "."
    en.text("group") shouldBe ","
    en.text("from") shouldBe "0"
    en.texts("months") shouldBe DateWords.Months.map(_.capitalize)
    en.texts("monthsOf") shouldBe en.texts("months")
    en.texts("shortMonths") shouldBe en.texts("months").map(_.take(3))
    en.texts("days") shouldBe DateWords.Days.map(_.capitalize)
    en.texts("shortDays") shouldBe en.texts("days").map(_.take(3))
    Vector("time", "date", "both", "pretty").map(en.text) shouldBe
      Vector("H:i", "j F Y", "H:i, j F Y", "j F")
    en.texts("cases") shouldBe empty
  }

  it should "lead from a code to the one that took its place" in {
    row("no").code shouldBe "nb"
    row("simple").code shouldBe "en"
    RulesTable.of("xyz") shouldBe None
    RulesTable.of("") shouldBe None
  }

  it should "read back the signs that its form needs" in {
    row("bgn").texts("monthsOf").last shouldBe "ڈ\tسمبر"
    row("ku").texts("cases") should contain("(11|[02-9])$")
    row("ku").texts("cases") should contain("(\\w)$")
  }

  it should "lie in the jar with the licence that its notice names" in {
    def text(name: String) =
      Using.resource(RulesTable.getClass.getResourceAsStream(s"languages/$name")): in =>
        String(in.readAllBytes, UTF_8)
    text("NOTICE.md") should include("(`LICENSE`)")
    text("LICENSE") should include("UNICODE LICENSE V3")
  }

  it should "be of the size that a jar may grow by" in {
    val in = RulesTable.getClass.getResourceAsStream("languages/rules.tsv")
    val out = ByteArrayOutputStream()
    val packed = GZIPOutputStream(out)
    try in.transferTo(packed)
    finally
      in.close()
      packed.close()
    out.size should be < 1_000_000
  }
