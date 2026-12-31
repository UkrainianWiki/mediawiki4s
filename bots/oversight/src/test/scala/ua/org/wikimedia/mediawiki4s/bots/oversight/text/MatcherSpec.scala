package ua.org.wikimedia.mediawiki4s.bots.oversight.text

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.cli.Span
import ua.org.wikimedia.mediawiki4s.user.UserName

class MatcherSpec extends AnyFlatSpec with Matchers:

  private val street = Matcher(Seq("1 Example Street"))

  "Matcher" should "match across case, punctuation and spacing" in {
    street.matches("at 1, EXAMPLE   street.") shouldBe true
    street.matches("1-example-street") shouldBe true
    street.matches("11 Example Streets") shouldBe false
  }

  it should "fold look-alike Cyrillic letters and drop invisible characters" in {
    street.matches("1 \u0415\u0445\u0430m\u0440l\u0435 Street") shouldBe true
    street.matches("1 Exam\u200Bple Street") shouldBe true
    street.matches("1 Exam\u00ADple\u200E Street") shouldBe true
  }

  it should "give spans in the original text" in {
    val text = "see 1,  Example Street here"
    street.spans(text) shouldBe Vector(Span(4, 22))
    street.redact(text) shouldBe "see [removed] here"
  }

  it should "keep original offsets when NFKC expands a character before the match" in {
    val text = "\uFB01 see 1,  Example Street \uFB01"
    street.spans(text) shouldBe Vector(Span(6, 24))
    text.substring(6, 24) shouldBe "1,  Example Street"
    Matcher(Seq("fire")).spans("a \uFB01re") shouldBe Vector(Span(2, 5))
    Matcher(Seq("fi")).spans("x \uFB01 y") shouldBe Vector(Span(2, 3))
  }

  it should "keep offsets after removed invisible characters" in {
    val text = "\u200B\u200Bx 1 Exam\u200Bple Street"
    val sp = street.spans(text)
    sp shouldBe Vector(Span(4, text.length))
  }

  it should "match at the very start and end of the text" in {
    street.spans("1 Example Street") shouldBe Vector(Span(0, 16))
    street.spans("1 Example Street, 1 Example Street") shouldBe Vector(Span(0, 16), Span(18, 34))
    street.redact("1 Example Street") shouldBe "[removed]"
  }

  it should "merge overlapping and adjacent matches of several patterns" in {
    val m = Matcher(Seq("Example Street", "Street Name", "Name"))
    m.spans("at Example Street Name!") shouldBe Vector(Span(3, 22))
    Matcher(Seq("aa", "bb")).spans("aa bb") shouldBe Vector(Span(0, 2), Span(3, 5))
    Matcher(Seq("ab", "cd")).spans("ab-cd") shouldBe Vector(Span(0, 2), Span(3, 5))
  }

  it should "redact several matches" in {
    val m = Matcher(Seq("Example Person", "1 Example Street"))
    m.redact("Example Person lives at 1 Example Street.", "X") shouldBe "X lives at X."
    m.redact("nothing here") shouldBe "nothing here"
  }

  it should "test diff lines conservatively" in {
    street.fragmentHit(Seq("the Street was")) shouldBe true
    street.fragmentHit(Seq("nothing here")) shouldBe false
    street.fragmentHit(Seq("see 1 here")) shouldBe true
  }

  it should "find a match that straddles lines by a whole word of any length" in {
    val phone = Matcher(Seq("+380 12 345 6789"))
    phone.fragmentHit(Seq("+380 12")) shouldBe true
    phone.fragmentHit(Seq("3801 2")) shouldBe false
    phone.fragmentHit(Seq("nothing")) shouldBe false
  }

  it should "keep combining marks of other scripts and drop those of Latin, Cyrillic and Greek" in {
    Matcher(Seq("\u0915\u093F")).matches("\u0915\u093E") shouldBe false
    Matcher(Seq("\u0915\u093E")).matches("\u0915\u093F") shouldBe false
    Matcher(Seq("\u0915\u093E")).matches("x \u0915\u093E y") shouldBe true
    Matcher(Seq("\u0915")).matches("\u0915\u093E") shouldBe false
    Matcher(Seq("Example")).matches("Exa\u0333mple") shouldBe true
    Matcher(Seq("Exa\u0333mple")).matches("Example") shouldBe true
  }

  it should "put the trailing mark of a decomposed letter inside the span" in {
    Matcher(Seq("Exa")).spans("Exa\u0333 x") shouldBe Vector(Span(0, 4))
    Matcher(Seq("Example")).spans("Exa\u0333mple") shouldBe Vector(Span(0, 8))
  }

  it should "not show its patterns" in {
    street.toString shouldBe "Matcher(<redacted>)"
  }

  "Sensitive" should "add the name by level" in {
    val strings = Seq("1 Example Street")
    def of(level: NameLevel) = Sensitive(strings, UserName("ExampleVandal"), level)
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
    val s = Sensitive(Seq("1 Example Street"), UserName("ExampleVandal"), NameLevel.Everywhere)
    s.toString should not include "Example"
    s.toString shouldBe "Sensitive(1 strings, Everywhere)"
  }

  it should "refuse no strings and a blank one without quoting them" in {
    val none =
      intercept[IllegalArgumentException](
        Sensitive(Nil, UserName("ExampleVandal"), NameLevel.Metadata)
      )
    none.getMessage should not include "ExampleVandal"
    val blank = intercept[IllegalArgumentException](
      Sensitive(Seq("1 Example Street", " \u200B "), UserName("ExampleVandal"), NameLevel.Metadata)
    )
    blank.getMessage shouldBe "requirement failed: a sensitive string is blank"
    intercept[IllegalArgumentException](
      Sensitive(Seq("x"), UserName(" "), NameLevel.Metadata)
    ).getMessage shouldBe "requirement failed: the sensitive name is blank"
  }

  "nearMisses" should "count a string glued to letters or digits, which it does not match" in {
    street.nearMisses("x1 Example Street") shouldBe 1
    street.nearMisses("1 Example Streets, and 11 example street") shouldBe 2
    street.nearMisses("1 Example Street") shouldBe 0
    street.nearMisses("at 1 Example Street; x1 Example Street") shouldBe 1
    street.nearMisses("nothing here") shouldBe 0
    Matcher(Seq("ExampleVandal")).nearMisses("by ExampleVandal2") shouldBe 1
    // Within a whole match of a longer string: not a near miss.
    Matcher(Seq("Example", "1 Example Street")).nearMisses("1 Example Street") shouldBe 0
  }
