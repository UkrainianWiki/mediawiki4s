package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.lang.management.ManagementFactory

import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import Expanding.*
import Problem.Kind

/** Pages made to take much time, memory or stack. */
class HostileExpansionSpec extends AnyFlatSpec with Matchers:

  private val Now = Answers.saved.at

  /** Templates that each call the next twice, a page with much work of every kind. */
  private val doubling: Vector[(String, String)] =
    (0 until 40).map(n => s"T$n" -> s"{{T${n + 1}|a}}{{T${n + 1}|b}}").toVector

  /** Expands until the code is compiled: in a new JVM the first page takes three times as much of
    * the processor's time as the third, and more on a busy computer.
    */
  private lazy val warm: Unit =
    for _ <- 1 to 2 do Soon.within(Soon.Patience)(expand("{{T0}}", templates(doubling*)))

  private def soon(page: String, texts: (String, String)*): Expansion =
    warm
    Soon.within(5.seconds)(expand(page, templates(texts*)))

  private def limitsOf(expansion: Expansion): Set[String] =
    expansion.problems.map(_.kind).collect { case Kind.OverLimit(limit) => limit }.toSet

  /** How much more the heap holds after `body` than before it, in megabytes. */
  private def heapFor(body: => Unit): Long =
    val memory = ManagementFactory.getMemoryMXBean
    System.gc()
    val before = memory.getHeapMemoryUsage.getUsed
    body
    System.gc()
    (memory.getHeapMemoryUsage.getUsed - before) >> 20

  "Templates that each call the next twice" should "end at a limit" in {
    limitsOf(soon("{{T0}}", doubling*)) should contain("nodes")
  }

  "A template that repeats its parameter" should "end at a limit" in {
    val expansion = soon("{{X|{{X|{{X|aaaaaaaaaa}}}}}}", "X" -> "{{{1}}}" * 1000)
    limitsOf(expansion) shouldBe Set("includeBytes")
  }

  "Parameters in one another" should "be read as deep as MediaWiki reads them" in {
    def nested(depth: Int) = "{{{1|" * depth + "a" + "}}}" * depth
    soon(nested(4999)).text shouldBe "a"
    soon(nested(6000)).text shouldBe nested(1001)
    soon(nested(100_000)).text shouldBe nested(95_001)
  }

  "Conditions in one another" should "end at a limit" in {
    limitsOf(soon("{{#if:" * 100_000 + "a" + "|b}}" * 100_000)) should contain("expandDepth")
    limitsOf(soon("{{#if:a|" * 100_000 + "b" + "}}" * 100_000)) should contain("expandDepth")
  }

  /** The page with the one message `text`. */
  private def withMessage(page: String, text: String): Expansion =
    warm
    Soon.within(5.seconds)(expand(page, MessagesSpec.Told(Map("one" -> Some(text)))))

  "A long message" should "be read once for all its calls" in {
    val markup = "''a'' {{!}} [[b]] <!-- c -->\n" * 4_000
    for (text, times) <- Vector("x" * 100_000 -> 4_000, markup -> 500) do
      limitsOf(withMessage("{{int:one}}" * times, text)) should contain("includeBytes")
      limitsOf(withMessage("{{int:one|a}}" * times, text)) should contain("includeBytes")
  }

  it should "not be filled in again when it has no room" in {
    val text = "x" * 100_000 + "$1"
    limitsOf(withMessage("{{int:one|a}}" * 20_000, text)) shouldBe Set("includeBytes")
  }

  it should "not be read again and again with other markup in it" in {
    val text = "''a'' [[b]] c, d <!-- $1 -->\n" * 4_000
    val done = withMessage("{{int:one|a}}" * 4_000, text)
    limitsOf(done) shouldBe Set("includeBytes")
    done.text should endWith("{{int:one|a}}")
  }

  it should "not grow without a bound by what it is given" in {
    val long = "y" * 1_000_000
    for (times, value) <- Vector(100_000 -> "y" * 100_000, 1_000 -> long, 1_000 -> s"$long<!---->=")
    do
      val done = withMessage(s"{{int:one|$value}}", "$1" * times)
      limitsOf(done) shouldBe Set("includeBytes")
    val left = withMessage(s"{{int:one|1=$long}}", "$1{{!}}" * 1_000)
    left.text should startWith("{{int:one|1=")
    limitsOf(left) shouldBe Set("includeBytes")
  }

  "A notice that the wiki has changed" should "not grow without a bound either" in {
    val key = "duplicate-defaultsort"
    val changed = site.copy(messages = site.messages + (key -> "$1" * 1_000))
    val page = s"{{DEFAULTSORT:${"y" * 1_000_000}}}{{DEFAULTSORT:b}}"
    val done = Soon.within(5.seconds)(Expander(changed, templates()).expand(Page, page, Now))
    limitsOf(done) shouldBe Set("includeBytes")
    done.text should endWith("{{DEFAULTSORT:b}}")
  }

  "Ten thousand calls of a template" should "be expanded" in {
    soon("{{A|x}}{{A}}" * 5000, "A" -> "[{{{1|}}}]").text shouldBe "[x][]" * 5000
  }

  "A long #switch" should "be read to its end" in {
    val cases = (0 until 100_000).map(n => s"|c$n=$n").mkString
    soon(s"{{#switch:c99999$cases}}").text shouldBe "99999"
  }

  "Templates in a circle" should "end where they meet" in {
    val circle = (0 until 50).map(n => s"C$n" -> s"$n {{C${(n + 1) % 50}|{{{1}}}}}")
    val text = soon("{{C0|a}}", circle*).text
    text should endWith("[[:Шаблон:C0]]</span>")
    text should startWith("0 1 2 ")
  }

  "Pieces of marks" should "stay text" in {
    val pieces = "\u007f'\"`UNIQ--ref-0000000" * 20_000 + "\u007f" * 20_000
    val expansion = soon(s"$pieces<ref>a</ref>{{lc:$pieces}}")
    expansion.tags should have size 1
    expansion.text.count(_ == '\u007f') shouldBe 0
  }

  "Padding in padding" should "be bounded" in {
    val nested = "{{padleft:|500|" * 90 + "ab" + "}}" * 90
    soon(nested).text should have length 500
  }

  "Arguments that double" should "end at a limit" in {
    val doubling = (0 until 40).map(n => s"T$n" -> s"{{T${n + 1}|{{{1}}}{{{1}}}}}")
    limitsOf(soon("{{T0|a}}", doubling :+ ("T40" -> "{{{1}}}")*)) should contain("includeBytes")
  }

  "An expression" should "end whatever it has" in {
    soon("{{#expr:" + "(" * 100_000 + "}}").text should include("error")
    soon("{{#expr:" + "1+" * 100_000 + "1}}").text shouldBe "100001"
    soon("{{#expr:9^9^9^9^9 mod 7}}").text should not be empty
  }

  "A length far below nothing" should "pad nothing" in {
    soon("{{padleft:x|-3000000000}}{{padright:x|-2147483649|ab}}").text shouldBe "xx"
  }

  "Openings that nothing closes" should "be read once" in {
    val openings = Vector("<", "<a", "[http://", "[http://a ", "[http://a", "[[a|", "[//a b")
    for opening <- openings do
      withClue(opening):
        soon(s"{{anchorencode:${opening * 60_000}}}").text should not be empty
  }

  "A long name like an address" should "be read once" in {
    val name = s"User:::${":" * 60_000}g"
    soon(s"{{PAGENAME:$name}}{{fullurl:$name}}{{#ifexist:$name|y|n}}{{$name}}").text should
      startWith(s"{{fullurl:$name}}n")
  }

  "Many short calls" should "not prepare the same patterns again" in {
    val expansion = Soon.within(2.seconds)(expand("{{anchorencode:a}}{{FULLPAGENAME}}" * 20_000))
    expansion.problems shouldBe empty
    expansion.text should startWith("aExampleWiki:Зразок")
  }

  "Many texts for each way of writing" should "be found in one pass" in {
    val chinese = Expanding.site.copy(general = Expanding.site.general.copy(lang = "zh"))
    val expansion = Soon.within(5.seconds):
      Expander(chinese, templates())
        .expand(Expanding.Page, "-{a}-{{lc:A}}" * 40_000, Answers.saved.at)
    expansion.problems.map(_.kind).distinct shouldBe Vector(Kind.ScriptConversion)
    expansion.problems should have size 40_000
  }

  "Large tags of a small page" should "not be held without a bound" in {
    val large = "<ref>" + "a" * 1_000_000 + "</ref>"
    val held = soon("{{A|x}}" * 20_000, "A" -> large)
    limitsOf(held) should contain("includeBytes")
    held.tags.size should be <= 41
    limitsOf(soon("{{A}}" * 20_000, "A" -> large)) shouldBe Set("unstripBytes")
  }

  "Large texts in <nowiki>" should "not be put together without a bound" in {
    val large = "<nowiki>" + "a" * 1_000_000 + "</nowiki>"
    val page = "{{#tag:syntaxhighlight|{{B}}}}"
    val expansion = soon(page, "A" -> large, "B" -> "{{A}}" * 10_000)
    expansion.text shouldBe page
    limitsOf(expansion) shouldBe Set("includeBytes")
  }

  "A template that is too long already" should "not be made longer" in {
    val times = 250_000
    val latin = soon(s"{{X|${"a" * 1_000_000}}}", "X" -> "{{{1}}}" * times)
    limitsOf(latin) shouldBe Set("includeBytes")
    val twoBytes = soon(s"{{X|${"я" * 1_100_000}}}", "X" -> "{{{1}}}" * times)
    limitsOf(twoBytes) shouldBe Set("includeBytes")
    val calls = soon("{{A}}" * 20_000, "A" -> "я" * 1_100_000)
    limitsOf(calls) shouldBe Set("includeBytes")
  }

  "Long texts in the functions of the language" should "be read once" in {
    val digits = "1" * 1_000_000
    soon(s"{{formatnum:$digits}}").text shouldBe "∞"
    soon(s"{{formatnum:0.$digits}}").text should have length 1_000_002
    soon(s"{{formatnum:12345.$digits}}").text should startWith("12\u00a0345,1")
    soon(s"{{formatnum:${"1." * 500_000}}}").text should have length 1_000_000
    soon(s"{{formatnum:${"-" * 1_000_000}}}").text shouldBe "-" * 1_000_000
    soon(s"{{formatnum:12345e$digits}}").text shouldBe "∞"
    soon(s"{{plural:$digits|a|b|c}}").text shouldBe "c"
    soon(s"{{plural:1|$digits|b}}").text shouldBe digits
    soon(s"{{plural:1${"|1" * 300_000}}}").text shouldBe "1"
    soon(s"{{grammar:genitive|${"а" * 900_000}ія}}").text should endWith("аії")
    soon(s"{{grammar:genitive|${"\n" * 900_000}а}}").text should endWith("а")
    soon(s"{{grammar:genitive|${"а" * 900_000}}}").text should endWith("а")
  }

  "Long words" should "be read once by the rules of each language" in {
    val words = Vector("а", "ı", "s", "aь", "ıb", "s</a", "\n", " ", "ა ", "1").map(_ * 200_000)
    for
      code <- RulesTable.codes
      row <- RulesTable.of(code)
      language <- LanguageRules.of(code)
      name <- row.texts("cases").grouped(3).map(_.head).distinct
      word <- words
    do
      withClue(s"$code $name ${word.take(4)}: "):
        Soon.within(3.seconds)(language.cases.inCase(word, name))
  }

  "Many times and long ones" should "be read once" in {
    val pieces = Vector(" ", "1", "+", "-", "1 day ", "may ", "\u00a0", "now ", ". ")
    for piece <- pieces do
      withClue(piece):
        val date = piece * (1_000_000 / piece.length)
        soon(s"{{#time:Y|2020$date|en}}").text should not startWith "{{"
        soon(s"{{#time:Y|2020$date?}}").text should include("error")
    soon("{{#time:Y|+999999999999999999 years}}").text should include("error")
    soon("{{#time:Y|2020-1-1}}" * 100_000).text shouldBe "2020" * 100_000
    soon("{{#time:Y|+{{{1|1}}} foo?}}" * 100_000).text should include("error")
    soon(s"{{#time:${"\"" * 1_000_000}|2020}}").text should include("error")
    soon(s"{{#time:${"Y" * 6000}|2020}}").text shouldBe "2020" * 6000
  }

  "What an expander keeps" should "be small" in {
    heapFor(soon("{{X|{{X|{{X|aaaaaaaaaa}}}}}}", "X" -> "{{{1}}}" * 1000)) should be < 256L
  }

  /** No page is longer with what is put into it. */
  private val Most = Limits.Default.includeBytes.toInt

  /** The page in a wiki with parts of pages, where `П` has `text`. */
  private def withParts(page: String, text: String): Expansion =
    warm
    val parts = Expander(Answers.savedSections.site, templates("П" -> text))
    Soon.within(5.seconds)(parts.expand(Page, page, Now))

  private def calls(function: String, count: Int): String =
    (0 until count).map(n => s"{{$function:Шаблон:П|n$n}}").mkString

  "A page with very many parts" should "be gone through once for each" in {
    def parts(count: Int) =
      (0 until count).map(n => s"<section begin=n$n/>$n <section end=n$n/>").mkString
    withParts("{{#lst:Шаблон:П|n9999}}", parts(10_000)).text shouldBe "9999 "
    withParts("{{#lst:Шаблон:П|n0|}}", parts(50_000)).problems shouldBe empty
    limitsOf(withParts(calls("#lst", 5_000), parts(5_000))) should not be empty
    limitsOf(withParts(calls("#lstx", 5_000), parts(5_000))) should not be empty
  }

  "Long markup in a page that many calls take a part of" should "end at a limit" in {
    val attributes = s"<section${" begin='" * 130_000}/>"
    val blanks = s"<section begin${" " * 1_000_000}/><section begin=${" " * 1_000_000}x/>"
    val comments = "a<!---->" * 120_000
    val inside = s"<section>${"{{a" * 300_000}</section>"
    withParts(calls("#lst", 20_000), comments).problems shouldBe empty
    limitsOf(withParts(calls("#lstx", 20_000), comments)) should contain("nodes")
    for text <- Vector(attributes, blanks) do
      withClue(text.take(20)):
        limitsOf(withParts(calls("#lst", 20_000), text)) should contain("includeBytes")
        withParts(calls("#lstx", 20_000), text).problems should not be empty
    limitsOf(withParts(calls("#lstx", 20_000), inside)) should contain("includeBytes")
  }

  "A long tag that many calls pass over" should "not be read again for each" in {
    for tag <- Vector(s"<ref name='${"a" * 2_000_000}'/>", s"<ref>${"a" * 2_000_000}</ref>") do
      withClue(tag.take(10)):
        withParts("{{#lst:Шаблон:П|n}}" * 20_000, tag).problems shouldBe empty
        limitsOf(withParts("{{#lstx:Шаблон:П|n}}" * 20_000, tag)) should contain("includeBytes")
  }

  "A long text that many calls put in" should "end at a limit" in {
    val text = "a" * 2_000_000
    for call <- Vector("{{#lst:Шаблон:П|n}}", "{{#lstx:Шаблон:П|m}}") do
      withClue(call):
        val page = withParts(call * 20_000, s"<section begin=n/>$text")
        limitsOf(page) should contain("includeBytes")
  }

  "Very many tags that many calls pass over" should "end at the limit of nodes" in {
    for tag <- Vector("<ref/>", "<section/>", "<section begin=m/>") do
      withClue(tag):
        val page = tag * (2_000_000 / tag.length)
        limitsOf(withParts("{{#lst:Шаблон:П|n}}" * 20_000, page)) should contain("nodes")
        limitsOf(withParts("{{#lstx:Шаблон:П|n}}" * 20_000, page)) should contain("nodes")
  }

  "A long page with very many headings" should "be gone through once for each" in {
    def headings(line: String) = (line + "x" * (98 - line.length) + "\n") * 20_000
    for line <- Vector("=", "======", "== a ", "= = = = ", "=======") do
      withClue(line):
        val page = headings(line)
        withParts("{{#lsth:Шаблон:П|a}}", page).text shouldBe ""
        withParts("{{#lsth:Шаблон:П||=}}", page).text.length should be <= Most
        withParts(calls("#lsth", 20_000), page).text.length should be <= Most
    val signs = "=\n" * 1_000_000
    withParts(s"{{#lsth:Шаблон:П|${"=\n" * 5_000}a}}", signs).text.length should be <= Most
    withParts(calls("#lsth", 20_000), signs).problems should not be empty
    withParts(calls("#lsth", 20_000), "=" * 2_000_000).problems shouldBe empty
  }

  "Blanks in a heading" should "be read once" in {
    val blanks = " \n" * 1_000_000
    for text <- Vector(
        s"=$blanks",
        s"= a$blanks",
        s"= n1 =${blanks}x",
        s"= n1$blanks=$blanks",
        s"= n1${blanks}x"
      )
    do
      withClue(text.take(8)):
        withParts(calls("#lsth", 20_000), text).text.length should be <= Most
        withParts("{{#lsth:Шаблон:П|n1}}" * 20_000, text).text.length should be <= Most
  }

  "A long part under a heading" should "not be read again and again" in {
    val comment = s"= n =\n<!--${"a" * 1_000_000}-->"
    val many = withParts("{{#lsth:Шаблон:П|n}}" * 20_000, comment)
    limitsOf(many) should contain("includeBytes")
    val twice = withParts("{{#lsth:Шаблон:П|n}}", "= n =\n" + "{{#lsth:Шаблон:П|n}}" * 2)
    limitsOf(twice) should not be empty
  }

  "A title of its own" should "not take long with many tags, closed badly or not at all" in {
    val formats = (1 to 5_000).map(n => s"<b id=$n>").mkString
    for title <- Vector(
        "<b>" * 100_000,
        formats + "<dt>a" * 5_000,
        "<b><dt>" * 5_000 + "</b>" * 5_000
      )
    do soon(s"{{DISPLAYTITLE:$title}}").displayTitle shouldBe None
  }

  "Formatting that begins again too often in a title" should "be told" in {
    val formats = (1 to 5_000).map(n => s"<b id=$n>").mkString
    def title(spans: Int) =
      val (first, rest) = Page.value.splitAt(spans)
      "<span>" * spans + formats + first.map(char => s"$char</span>").mkString + rest
    limitsOf(soon(s"{{DISPLAYTITLE:${title(1)}}}")) shouldBe empty
    val over = soon(s"{{DISPLAYTITLE:${title(3)}}}")
    over.displayTitle should not be empty
    limitsOf(over) shouldBe Set("formatting")
  }
