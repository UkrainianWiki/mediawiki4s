package ua.org.wikimedia.mediawiki4s.wikitext.math

import java.util.concurrent.FutureTask

import scala.annotation.tailrec
import scala.concurrent.duration.DurationInt
import scala.concurrent.duration.DurationLong

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Formulas that are made to take a reader's time, its stack or its memory. */
class HostileFormulasSpec extends AnyFlatSpec with Matchers:

  private val Many = 100_000
  private val Longest = FormulaLimits.Default.length - "{\\displaystyle }".length

  /** What a formula comes to, which must come within ten seconds. It takes one at most on a
    * computer that does nothing else; the first tries take longer, since the JVM has not compiled
    * the code yet.
    */
  @tailrec private def within(tex: String, tries: Int = 3): Either[FormulaError, String] =
    val start = System.nanoTime
    val written = Formula.mathMl(tex, Formula.Options(isChemistry = true))
    val time = (System.nanoTime - start).nanos
    if time < 10.seconds then written
    else if tries > 1 then within(tex, tries - 1)
    else fail(s"it took $time")

  private def filled(part: String): String = part.repeat(Longest / part.length)

  "A formula over the length" should "be refused before it is read" in:
    within("x".repeat(1_000_000)) shouldBe Left(FormulaError.OverLimit("length"))
    within("{".repeat(Many)) shouldBe Left(FormulaError.OverLimit("length"))
    within("^".repeat(Many)) shouldBe Left(FormulaError.OverLimit("length"))
    val row = "a&".repeat(999) + "a\\\\"
    within("\\begin{matrix}" + row.repeat(1000) + "\\end{matrix}") shouldBe
      Left(FormulaError.OverLimit("length"))

  "Parts within parts" should "end at the limit of the depth" in:
    val openings = Vector(
      "{",
      "a^{",
      "\\frac{",
      "\\sqrt[",
      "\\left(",
      "\\begin{matrix}",
      "\\mathrm{",
      "\\displaystyle ",
      "\\sqrt",
      "\\hat",
      "\\bf ",
      "\\left(\\begin{array}{c}"
    )
    openings.foreach: opening =>
      withClue(opening)(within(filled(opening)) shouldBe Left(FormulaError.OverLimit("depth")))

  it should "be written when they are closed, down to the limit, with a stack of 512 KB" in:
    def nested(opening: String, closing: String, depth: Int) =
      opening.repeat(depth) + "x" + closing.repeat(depth)
    val shapes = Vector(
      "{" -> "}",
      "a^{" -> "}",
      "\\frac{" -> "}y",
      "{a\\over " -> "}",
      "\\left(" -> "\\right)",
      "\\begin{matrix}" -> "\\end{matrix}",
      "\\left(\\begin{array}{c}" -> "\\end{array}\\right)",
      "\\sqrt[" -> "]y",
      "\\xrightarrow[" -> "]y",
      "\\sideset{" -> "}{}x",
      "\\overset{" -> "}y",
      "\\mathchoice{" -> "}yyy",
      "\\mathrm{" -> "}",
      "\\operatorname{" -> "}",
      "\\color{red}{" -> "}",
      "\\bf " -> "",
      "\\sqrt " -> "",
      "\\hat " -> "",
      "\\ce{" -> "}",
      "\\ce{\\frac{" -> "}{b}}",
      "\\ce{A ->[" -> "] B}",
      "\\ce{$\\ce{" -> "}$}",
      "\\mathrm{\\ce{A_{" -> "}}}",
      "\\ce{\\sqrt{" -> "}}"
    )
    val limit = FormulaLimits.Default.depth
    val options = Formula.Options(isChemistry = true)
    shapes.foreach: (opening, closing) =>
      withClue(opening):
        val (written, tex) = withStack(512):
          val whole = (1 to limit).reverseIterator
            .map(nested(opening, closing, _))
            .find(Formula.mathMl(_, options) != Left(FormulaError.OverLimit("depth")))
            .getOrElse("")
          Formula.mathMl(whole, options) -> Formula.tex(whole, options)
        written.map(_.contains("</math>")) shouldBe Right(true)
        tex.map(_.contains("x")) shouldBe Right(true)

  /** What `made` gives in a thread with a stack of so many kilobytes. */
  private def withStack[A](kilobytes: Long)(made: => A): A =
    val task = FutureTask(() => made)
    val thread = Thread(Thread.currentThread.getThreadGroup, task, "small", kilobytes * 1024)
    thread.start()
    task.get

  "Many parts side by side" should "end within ten seconds" in:
    Vector(
      "^",
      "_",
      "'",
      "&",
      "\\\\",
      "}",
      "]",
      "\\",
      "a_",
      "a^b",
      "\\not",
      "\\sideset",
      "\\dots",
      "\\color{red}",
      "\\limits",
      "\\frac12",
      "\\quad",
      "x",
      "1",
      "\\foo",
      "\\hskip1em",
      "\\ ",
      "\\left)",
      "\\right)",
      "\\text{a}",
      "\\operatorname{a}",
      "3{,}",
      "{}",
      " ",
      "\u0456",
      "%"
    )
      .foreach(part => withClue(part)(within(filled(part))))

  "What stands on every part" should "not make a formula too large" in:
    val name = "a" * (Many / 5)
    val signs = "x" * (Many / 5)
    val large = Vector(
      s"\\color{$name}$signs",
      s"\\color{$name}{$signs}",
      s"\\color[gray]{0.${"1" * (Many / 5)}}$signs",
      s"\\definecolor{b}{rgb}{0,0,0.${"1" * (Many / 5)}}\\color{b}$signs",
      s"{\\color{${"a" * (Many / 20)}}" * 4 + signs + "}" * 4
    )
    large.foreach: tex =>
      withClue(tex.take(20)):
        within(tex) match
          case Left(error) => error shouldBe FormulaError.OverLimit("output")
          case Right(html) => html.length should be <= FormulaLimits.Default.output
    within(large.head) shouldBe Left(FormulaError.OverLimit("output"))

  "Chemistry" should "end within ten seconds, whatever is repeated in it" in:
    val parts =
      Vector("H2O", "(", "a-", "1 ", "/", " /", "//", "->[", "^", "_a", "A^2_3", "$x$", "ж") ++
        Vector(
          " ",
          "\t",
          "\u00a0",
          "\\bond{-}",
          "\\frac{a}{b}",
          "\\ce{a}",
          "1(2)",
          "{a}//{b}",
          "\\ca "
        )
    for
      command <- Vector("\\ce", "\\pu")
      part <- parts
    do
      val inside = part.repeat((Longest - "\\ce{}".length) / part.length)
      withClue(s"$command $part")(within(s"$command{$inside}"))

  it should "end at the limit of the depth, which its own parts count towards" in:
    Vector("\\ce{" -> "}", "\\ce{\\frac{" -> "}{b}}", "\\ce{A ->[" -> "] B}", "\\pu{{" -> "}/b}")
      .foreach: (opening, closing) =>
        withClue(opening):
          within(opening.repeat(80) + "a" + closing.repeat(80)) shouldBe
            Left(FormulaError.OverLimit("depth"))

  it should "end at the limit of the length when its TeX is too long" in:
    // Each fraction stands four times in the TeX of the one around it.
    within("\\pu{" + "a//".repeat(12) + "b}") shouldBe Left(FormulaError.OverLimit("length"))

  "The formulas of a page" should "have a limit of steps together" in:
    val page = StepsOfPage(100)
    val written = Vector.fill(20)(Formula.mathMl("x+y", Formula.Options(), page))
    written.head.isRight shouldBe true
    written.last shouldBe Left(FormulaError.OverLimit("steps"))

  "The size of what is written" should "be counted while it is written" in:
    val limits = FormulaLimits.Default.copy(output = 1000)
    def written(count: Int) = Formula.mathMl("x" * count, Formula.Options(), limits)
    written(50).map(_.length < 1000) shouldBe Right(true)
    written(100) shouldBe Left(FormulaError.OverLimit("output"))
    // One text or one value is not written in part.
    Formula.mathMl(s"\\text{${"a" * 1000}}", Formula.Options(), limits) shouldBe
      Left(FormulaError.OverLimit("output"))

  "A large matrix" should "be written within ten seconds" in:
    val row = "a&".repeat(99) + "a\\\\"
    within("\\begin{matrix}" + row.repeat(200) + "\\end{matrix}").isRight shouldBe true

  "\\left without \\right" should "be a syntax error" in:
    within("\\left( a") shouldBe Left(FormulaError.Syntax)

  "Values of colours and lengths" should "stay text of an attribute" in:
    val quoted = within("""\color{"><b>} x""")
    quoted.fold(_ => "", identity) should not include "<b>"
    within("\\lower{" + "1".repeat(Many / 2) + "em}{x}").isRight shouldBe true
    within("\\definecolor{" + "a".repeat(Many / 2) + "}{rgb}{1,1,1}").isRight shouldBe true
