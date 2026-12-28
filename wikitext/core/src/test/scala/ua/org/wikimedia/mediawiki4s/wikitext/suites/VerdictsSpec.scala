package ua.org.wikimedia.mediawiki4s.wikitext.suites

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import Verdict.Kind

class VerdictsSpec extends AnyFlatSpec with Matchers:

  private val oneLink = Map("links" -> 1)

  private def exception(name: String): Verdict =
    Verdict(name, Kind.Exception, oneLink, "the suite closes it", "never closed")

  private def stage(name: String, stage: Int): Verdict =
    Verdict(name, Kind.Stage(stage), Map.empty, "a table", "")

  private val passes = Verdicts.Result("a", differs = Map.empty, stage = None)
  private val differs = passes.copy(differs = oneLink)
  private val later = passes.copy(stage = Some(3))

  /** What is wrong with one case and the lines for it. */
  private def check(result: Verdicts.Result, table: Verdict*): Vector[String] =
    Verdicts.check(table.toVector, Vector(result))

  behavior of "Verdicts.check"

  it should "find nothing where each case passes or has the line it needs" in {
    check(passes) shouldBe empty
    check(differs, exception("a")) shouldBe empty
    check(later, stage("a", 3)) shouldBe empty
    check(later.copy(differs = oneLink), exception("a")) shouldBe empty
  }

  it should "refuse a case that differs and has no line" in {
    check(differs) shouldBe Vector("a: differs in links:1, and its line tells nothing")
  }

  it should "refuse another difference than the line's, of its kind or another" in {
    def differing(differences: (String, Int)*) =
      check(passes.copy(differs = differences.toMap), exception("a"))
    differing("links" -> 2) shouldBe
      Vector("a: differs in links:2, and its line tells links:1")
    differing("links" -> 1, "headings" -> 1) shouldBe
      Vector("a: differs in headings:1 links:1, and its line tells links:1")
    differing("tags" -> 1) shouldBe Vector("a: differs in tags:1, and its line tells links:1")
  }

  it should "refuse a stage for a case that differs in what is read already" in {
    check(later.copy(differs = oneLink), stage("a", 3)) shouldBe
      Vector("a: differs in links:1, and its line tells nothing")
  }

  it should "take a stage for such a case only with the difference and what MediaWiki does" in {
    val wrongUntil = stage("a", 3).copy(differs = oneLink, mediaWiki = "no link")
    val together = "a: a difference and MediaWiki's answer go together"
    check(later.copy(differs = oneLink), wrongUntil) shouldBe empty
    check(later.copy(differs = oneLink), wrongUntil.copy(mediaWiki = "")) shouldBe Vector(together)
    check(later, wrongUntil.copy(differs = Map.empty)) shouldBe Vector(together)
    check(differs, wrongUntil) shouldBe Vector("a: a line for stage 3, which it does not need")
  }

  it should "refuse an exception for a case that passes" in {
    check(passes, exception("a")) shouldBe
      Vector("a: differs in nothing, and its line tells links:1")
    check(passes, exception("a").copy(differs = Map.empty)) shouldBe
      Vector("a: an exception that tells no difference")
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
      contain("a: a difference and MediaWiki's answer go together")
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
      "case\tkind\tdiffers\treason\tmediawiki\n" +
        "x/a\texception\tcomments:1 links:12\tnever closed\ta comment to the end\n" +
        "x/b\tstage 2\t\ta web link\t\n"
    ) shouldBe Vector(
      Verdict(
        "x/a",
        Kind.Exception,
        Map("comments" -> 1, "links" -> 12),
        "never closed",
        "a comment to the end"
      ),
      Verdict("x/b", Kind.Stage(2), Map.empty, "a web link", "")
    )
  }

  it should "refuse a line that it cannot read, and another header" in {
    val header = "case\tkind\tdiffers\treason\tmediawiki"
    Vector(
      s"$header\na\texception\tlinks:1\tb",
      s"$header\na\tstage 1\t\tb\t",
      s"$header\na\texception\tlinks\tb\tc",
      "a\texception\tlinks:1\tb\tc"
    ).foreach: table =>
      an[IllegalArgumentException] should be thrownBy Verdicts.read(table)
  }
