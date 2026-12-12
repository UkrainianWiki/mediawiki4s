package ua.org.wikimedia.mediawiki4s.bots.oversight

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class MatcherSpec extends AnyFlatSpec with Matchers:

  private val street = Matcher(Seq("1 Example Street"))

  "Matcher" should "match across case, punctuation and spacing" in {
    street.matches("at 1, EXAMPLE   street.") shouldBe true
    street.matches("1-example-street") shouldBe true
    street.matches("11 Example Streets") shouldBe false
  }

  it should "fold look-alike Cyrillic letters and drop invisible characters" in {
    street.matches("1 Ехаmрlе Street") shouldBe true
    street.matches("1 Exam​ple Street") shouldBe true
    street.matches("1 Exam­ple‎ Street") shouldBe true
  }

  it should "give spans in the original text" in {
    val text = "see 1,  Example Street here"
    street.spans(text) shouldBe Vector((4, 22))
    street.redact(text) shouldBe "see [removed] here"
  }

  it should "keep original offsets when NFKC expands a character before the match" in {
    val text = "ﬁ see 1,  Example Street ﬁ"
    street.spans(text) shouldBe Vector((6, 24))
    text.substring(6, 24) shouldBe "1,  Example Street"
    Matcher(Seq("fire")).spans("a ﬁre") shouldBe Vector((2, 5))
    Matcher(Seq("fi")).spans("x ﬁ y") shouldBe Vector((2, 3))
  }

  it should "keep offsets after removed invisible characters" in {
    val text = "​​x 1 Exam​ple Street"
    val sp = street.spans(text)
    sp shouldBe Vector((4, text.length))
  }

  it should "match at the very start and end of the text" in {
    street.spans("1 Example Street") shouldBe Vector((0, 16))
    street.spans("1 Example Street, 1 Example Street") shouldBe Vector((0, 16), (18, 34))
    street.redact("1 Example Street") shouldBe "[removed]"
  }

  it should "merge overlapping and adjacent matches of several patterns" in {
    val m = Matcher(Seq("Example Street", "Street Name", "Name"))
    m.spans("at Example Street Name!") shouldBe Vector((3, 22))
    Matcher(Seq("aa", "bb")).spans("aa bb") shouldBe Vector((0, 2), (3, 5))
    Matcher(Seq("ab", "cd")).spans("ab-cd") shouldBe Vector((0, 2), (3, 5))
  }

  it should "redact several matches" in {
    val m = Matcher(Seq("Example Person", "1 Example Street"))
    m.redact("Example Person lives at 1 Example Street.", "X") shouldBe "X lives at X."
    m.redact("nothing here") shouldBe "nothing here"
  }

  it should "test diff lines conservatively" in {
    street.fragmentHit(Seq("the Street was")) shouldBe true
    street.fragmentHit(Seq("nothing here")) shouldBe false
    Matcher(Seq("1 a b")).fragmentHit(Seq("anything")) shouldBe true
  }

  it should "not show its patterns" in {
    street.toString shouldBe "Matcher(<redacted>)"
  }

  "Sensitive" should "add the name by level" in {
    val strings = Seq("1 Example Street")
    def of(level: NameLevel) = Sensitive(strings, "ExampleVandal", level)
    val none = of(NameLevel.NotSensitive)
    none.textMatcher.matches("ExampleVandal") shouldBe false
    none.metaMatcher.matches("ExampleVandal") shouldBe false
    val meta = of(NameLevel.Metadata)
    meta.textMatcher.matches("ExampleVandal") shouldBe false
    meta.metaMatcher.matches("ExampleVandal") shouldBe true
    val all = of(NameLevel.Everywhere)
    all.textMatcher.matches("ExampleVandal") shouldBe true
    all.metaMatcher.matches("ExampleVandal") shouldBe true
    all.textMatcher.matches("1 Example Street") shouldBe true
    none.metaMatcher.matches("1 Example Street") shouldBe true
  }

  it should "show neither the strings nor the name" in {
    val s = Sensitive(Seq("1 Example Street"), "ExampleVandal", NameLevel.Everywhere)
    s.toString should not include "Example"
    s.toString shouldBe "Sensitive(1 strings, Everywhere)"
  }

  it should "refuse no strings and a blank one without quoting them" in {
    val none =
      intercept[IllegalArgumentException](Sensitive(Nil, "ExampleVandal", NameLevel.Metadata))
    none.getMessage should not include "ExampleVandal"
    val blank = intercept[IllegalArgumentException](
      Sensitive(Seq("1 Example Street", " ​ "), "ExampleVandal", NameLevel.Metadata)
    )
    blank.getMessage should not include "Example"
    intercept[IllegalArgumentException](
      Sensitive(Seq("x"), " ", NameLevel.Metadata)
    ).getMessage should not include "x "
  }
