package ua.org.wikimedia.mediawiki4s.wikitext.html.styles

import java.lang.management.ManagementFactory

import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.html.StyleRules

/** Style sheets made to hold up the filter or to get something past it. */
class HostileStylesSpec extends AnyFlatSpec with Matchers:

  private val filter = StyleSheetFilter(StyleRules.Default)
  private val Most = 102400
  private val Patience = 5.seconds
  private val threads = ManagementFactory.getThreadMXBean

  private def filled(before: String, piece: String, after: String): String =
    before + piece * ((Most - before.length - after.length) / piece.length) + after

  /** The processor's time, which other suites that run beside this one do not make longer. */
  private def millis(css: String): Long =
    val start = threads.getCurrentThreadCpuTime
    filter.filtered(css, None)
    (threads.getCurrentThreadCpuTime - start).nanos.toMillis

  "The longest sheet" should "be read in time, whatever it is made of" in {
    filter.filtered("a{color:red}", None)
    val sheets = Vector(
      "round" -> filled("", "(", ""),
      "square" -> filled("", "[", ""),
      "curly" -> filled("", "a{", ""),
      "at rules" -> filled("", "@media a{", ""),
      "closed" -> filled("", ")", ""),
      "comments" -> filled("a{color:", "/**/", "red}"),
      "words of ||" -> filled("a{font:", "a ", "}"),
      "border" -> filled("a{border:", "red ", "}"),
      "background" -> filled("a{background:", "red,", "red}"),
      "background words" -> filled("a{background:", "top ", "}"),
      "animation" -> filled("a{animation:", "a 1s,", "a}"),
      "animation words" -> filled("a{animation:", "a ", "}"),
      "grid" -> filled("a{grid-template-columns:", "[a] 1fr ", "}"),
      "names of lines" -> filled("a{grid-template-columns:", "[a] ", "}"),
      "sums" -> filled("a{width:calc(1px", " + 1px", ")}"),
      "nested sums" -> filled("", s"a{width:calc${"(" * 90}1px${")" * 90}}", ""),
      "nested functions" -> filled("", s"a{width:${"min(1px," * 90}1px${")" * 90}}", ""),
      "fallbacks" -> filled("", s"a{color:${"var(--a," * 90}red${")" * 90}}", ""),
      "supports" -> filled("", s"@supports ${"(" * 90}a:b${")" * 90}{}", ""),
      "supports of and" -> filled("@supports (color:red)", " and (color:red)", "{}"),
      "selectors" -> filled("", "a,", "a{color:red}"),
      "descendants" -> filled("", "a ", "{color:red}"),
      "roots" -> filled("", "html ", "a{color:red}"),
      "classes" -> filled("", ".a", "{color:red}"),
      "media queries" -> filled("@media ", "a,", "a{}"),
      "filters" -> filled("a{filter:", "blur(1px) ", "}"),
      "shadows" -> filled("a{box-shadow:", "0 0 red,", "0 0 red}"),
      "declarations" -> filled("a{", "color:red;", "}"),
      "spaces" -> filled("a{color:", " ", "red}"),
      "quotes" -> filled("a{content:", "'a' ", "}"),
      "percent codes" -> filled("a{background:url(", "%41", ")}"),
      "dots" -> filled("a{background:url(", "/.", ")}")
    )
    val slow = sheets.map((name, css) => name -> millis(css)).filter(_(1) > Patience.toMillis)
    slow shouldBe empty
  }

  "A long wrapper before many selectors" should "make no sheet, rather than one that fills the memory" in {
    val css = filled("", "a,", "a{color:red}")
    val start = threads.getCurrentThreadCpuTime
    filter.filtered(css, filter.wrapper(".a" * 4000)) shouldBe FilteredStyle(None, Vector.empty)
    (threads.getCurrentThreadCpuTime - start).nanos should be < Patience
  }

  "Letters that are only like Latin ones" should "stand for none of them" in {
    val alike = Vector(
      "a{bacKground:red}",
      "a{color:blacK}",
      "a{transition:color 1ſ}",
      "@Keyframes a{}",
      "a{color:red !important}".replace("s", "ſ")
    )
    alike.map(filter.filtered(_, None).css.filter(_.exists(_ > ''))).flatten shouldBe empty
  }

  "A sheet" should "not end the element that holds it" in {
    val sheets = Vector(
      "a{content:'</style>'}",
      "a{content:'<!--'}",
      "a{content:'\\3c /style>'}",
      "@media screen{a[b='</STYLE>']{color:red}}",
      ".\\3c\\2fstyle{color:red}"
    )
    sheets.flatMap(filter.filtered(_, None).css).filter(_.toLowerCase.contains("</style")) shouldBe
      empty
  }

  it should "be about the text of a page only, or about what stands in its wrapper" in {
    filter.filtered("a,html b{color:red}", filter.wrapper(".c")).css shouldBe Some(
      ".mw-parser-output .c a,html .mw-parser-output .c b{color:red}"
    )
    filter.wrapper(".c,.d") shouldBe None
    filter.wrapper(".c{}") shouldBe None
    filter.wrapper(".c .d") shouldBe None
  }
