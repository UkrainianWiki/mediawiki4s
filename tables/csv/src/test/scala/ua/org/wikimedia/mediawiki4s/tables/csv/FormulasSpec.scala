package ua.org.wikimedia.mediawiki4s.tables.csv

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class FormulasSpec extends AnyFlatSpec with Matchers:

  "Formulas.neutralised" should "quote a formula's start and pass numbers" in {
    Formulas.neutralised("=1+1") shouldBe "'=1+1"
    Formulas.neutralised("  =x") shouldBe "'  =x"
    Formulas.neutralised("\tx") shouldBe "'\tx"
    Formulas.neutralised("-x") shouldBe "'-x"
    Formulas.neutralised("@x") shouldBe "'@x"
    Formulas.neutralised("-5") shouldBe "-5"
    Formulas.neutralised("3.25") shouldBe "3.25"
    Formulas.neutralised("'=x") shouldBe "'=x"
    Formulas.neutralised("") shouldBe ""
    Formulas.neutralised("Example Page") shouldBe "Example Page"
  }
