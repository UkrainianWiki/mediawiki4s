package ua.org.wikimedia.mediawiki4s.wikitext.suites

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import Verdict.Kind

class VerdictsSpec extends AnyFlatSpec with Matchers:

  private def exception(name: String): Verdict =
    Verdict(name, Kind.Exception, "the suite closes it", "never closed")

  private def stage(name: String, stage: Int): Verdict =
    Verdict(name, Kind.Stage(stage), "a table", "")

  private val passes = Verdicts.Result("a", differs = false, stage = None)
  private val differs = passes.copy(differs = true)
  private val later = passes.copy(stage = Some(3))

  /** What is wrong with one case and the lines for it. */
  private def check(result: Verdicts.Result, table: Verdict*): Vector[String] =
    Verdicts.check(table.toVector, Vector(result))

  behavior of "Verdicts.check"

  it should "find nothing where each case passes or has the line it needs" in {
    check(passes) shouldBe empty
    check(differs, exception("a")) shouldBe empty
    check(later, stage("a", 3)) shouldBe empty
    check(later.copy(differs = true), exception("a")) shouldBe empty
  }

  it should "refuse a case that differs and has no line" in {
    check(differs) shouldBe Vector("a: differs from the suite and is no exception")
  }

  it should "refuse a stage for a case that differs in what is read already" in {
    val both = later.copy(differs = true)
    check(both, stage("a", 3)) shouldBe Vector("a: differs from the suite and is no exception")
    check(differs, stage("a", 3)) should contain("a: differs from the suite and is no exception")
  }

  it should "take a stage for such a case only with what MediaWiki does" in {
    val wrongUntil = stage("a", 3).copy(mediaWiki = "no link")
    check(later.copy(differs = true), wrongUntil) shouldBe empty
    check(later, wrongUntil) shouldBe Vector("a: passes, but its line says that it differs")
  }

  it should "refuse an exception for a case that passes" in {
    check(passes, exception("a")) shouldBe Vector("a: passes, but its line says that it differs")
    check(later, exception("a")) should contain("a: passes, but its line says that it differs")
  }

  it should "refuse a case with what a later stage reads and no line, or another stage's" in {
    val needed = "a: has what stage 3 reads and no line that says so"
    check(later) shouldBe Vector(needed)
    check(later, stage("a", 2)) shouldBe Vector(needed)
  }

  it should "refuse a stage that is not needed" in {
    check(passes, stage("a", 2)) shouldBe Vector("a: a line for stage 2, which it does not need")
  }

  it should "refuse a line for a case that the suite lacks" in {
    check(passes, exception("b")) shouldBe Vector("b: no such case in the suite")
  }

  it should "refuse a line without a reason, and an exception without MediaWiki's answer" in {
    check(differs, exception("a").copy(mediaWiki = "")) should
      contain("a: an exception without MediaWiki's answer")
    check(differs, exception("a").copy(reason = "")) shouldBe Vector("a: a line without a reason")
  }

  it should "refuse two lines for a case, and two cases of one name" in {
    check(differs, exception("a"), exception("a")) shouldBe Vector("a: more than one line")
    Verdicts.check(Vector.empty, Vector(passes, passes)) shouldBe
      Vector("a: more than one case of this name")
  }

  behavior of "Verdicts.read"

  it should "read a table by its columns" in {
    Verdicts.read(
      "case\tkind\treason\tmediawiki\n" +
        "x/a\texception\tnever closed\ta comment to the end\nx/b\tstage 2\ta web link\t\n"
    ) shouldBe Vector(
      Verdict("x/a", Kind.Exception, "never closed", "a comment to the end"),
      Verdict("x/b", Kind.Stage(2), "a web link", "")
    )
  }

  it should "refuse a line that it cannot read, and another header" in {
    val header = "case\tkind\treason\tmediawiki"
    an[IllegalArgumentException] should be thrownBy Verdicts.read(s"$header\na\texception\tb")
    an[IllegalArgumentException] should be thrownBy Verdicts.read(s"$header\na\tstage 1\tb\t")
    an[IllegalArgumentException] should be thrownBy Verdicts.read("a\texception\tb\tc")
  }
