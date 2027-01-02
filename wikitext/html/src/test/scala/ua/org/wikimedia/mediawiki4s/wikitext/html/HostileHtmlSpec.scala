package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.concurrent.duration.*
import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{PageCase, Soon}
import ua.org.wikimedia.mediawiki4s.wikitext.html.math.FormulaLinksSpec

import FormulaLinksSpec.{item, render, thing, Items}

/** Pages that want to get into a reader's browser what no page may have, or to take for ever. */
class HostileHtmlSpec extends AnyFlatSpec with Matchers:

  private def html(text: String): String =
    HtmlCases.saved
      .ours(PageCase("", "Приклад", text, HostilePages.Sheets), hasMagicLinks = true)
      .html

  /** Names, pages and signs that would like to be more than text. */
  private val Hostile = Vector(
    "\" onclick=\"alert(1)",
    "' onclick='alert(1)",
    "<script>alert(1)</script>",
    "</mrow></math><b>",
    "javascript:alert(1)",
    "&quot; onclick=&quot;a",
    "&#34;&#60;",
    "//a.example/",
    "?>",
    "<?xml version=\"1.0\"?>",
    "]]>",
    "\u007f'\"`UNIQ-a-1-QINU`\"'\u007f",
    "\u0000",
    "\ud83d",
    "\n\t\r",
    "%22%3E",
    "[[a]]{{b}}",
    "Ж"
  )

  "The check" should "find what must not be there" in {
    for bad <- Vector(
        "<script>a</script>",
        "<b onclick=\"a\">b</b>",
        "<a href=\"javascript:a\">b</a>",
        "<a href=\" JavaScript:a\">b</a>",
        "<a href=\"data:text/html,a\">b</a>",
        "<img srcset=\"https://a.b/c 1x, javascript:alert(1) 2x\" />",
        "<b style=\"background:url(a)\">b</b>",
        "<b style=\"width:expression(a)\">b</b>",
        "<b style=\"background:\\75rl(a)\">b</b>",
        "<b style=\"background:\\000075 rl(a)\">b</b>",
        "<b style=\"background:u\\rl(a)\">b</b>",
        "<b a=b>c</b>",
        "a < b",
        "<style>a{}</style>",
        "<style data-mw-deduplicate=\"TemplateStyles:r1\">a{}</script></style>",
        "<style data-mw-deduplicate=\"TemplateStyles:r1\">a{background:url(\"//a.b\")}</style>",
        "<link rel=\"stylesheet\" href=\"mw-data:TemplateStyles:r1\" />",
        "<b title=\"a\"b\">c</b>",
        "<b>a",
        "<b><i>a</b></i>",
        "\u007fa",
        "<?xml version=\"1.0\"?>",
        "<?xml version=\"1.0\"?><b>a</b>",
        "<?xml version=\"1.0\" encoding=\"a\"?>\n<math>a</math>",
        "<?php a ?>\n<math>a</math>"
      )
    do withClue(bad)(HtmlCheck.faults(bad) should not be empty)
    HtmlCheck.faults("<p class=\"a\">b<br /><a href=\"//a.b/c?d\">&lt;</a></p>") shouldBe empty
    HtmlCheck.faults("<?xml version=\"1.0\"?>\n<math xmlns=\"a\">a</math>") shouldBe empty
  }

  "No page" should "have a tag, an attribute or an address that the filter does not allow" in {
    val files = RandomPages.pictures(seed = 1L, count = 1).head.files
    for text <- HostilePages.texts(seed = 9L, count = 10_000) do
      val page = PageCase("", "Приклад", text, HostilePages.Sheets, files)
      withClue(s"$text\n"):
        HtmlCheck.faults(html(text)) shouldBe empty
        val made = HtmlCases.imageMaps.ours(page, hasMagicLinks = true)
        HtmlCheck.faults(made.html) shouldBe empty
  }

  "No page of styles, footnotes and pictures" should "have one either" in {
    // MediaWiki does not close a heading of wikitext in one of HTML rightly, and ours is the same.
    val pages = RandomPages.styles(seed = 11L, count = 2_000)
    for page <- pages if !page.text.contains("<h") do
      withClue(s"${page.text}\n"):
        val made = HtmlCases.styles.ours(page, hasMagicLinks = true).html
        HtmlCheck.faults(made) shouldBe empty
  }

  "No page of maps, footnotes and pictures" should "have one either" in {
    for page <- RandomPages.maps(seed = 13L, count = 2_000) if !page.text.contains("<h") do
      withClue(s"${page.text}\n"):
        val made = HtmlCases.maps
          .ours(
            page,
            hasMagicLinks = true,
            ReferenceRules.Default,
            StyleRules.Default,
            Some(HtmlCases.Maps),
            None
          )
          .html
        HtmlCheck.faults(made) shouldBe empty
  }

  "No image map" should "have one either" in {
    for page <- RandomPages.imageMaps(seed = 19L, count = 2_000) if !page.text.contains("<h") do
      withClue(s"${page.text}\n"):
        val made = HtmlCases.imageMaps.ours(page, hasMagicLinks = true)
        HtmlCheck.faults(made.html) shouldBe empty
  }

  "No poem" should "have one either" in {
    for page <- RandomPages.poems(seed = 23L, count = 2_000) if !page.text.contains("<h") do
      withClue(s"${page.text}\n"):
        val made = HtmlCases.poems.ours(page, hasMagicLinks = true)
        HtmlCheck.faults(made.html) shouldBe empty
  }

  "No highlighted code" should "have one either" in {
    for page <- RandomPages.highlight(seed = 37L, count = 2_000) if !page.text.contains("<h") do
      withClue(s"${page.text}\n"):
        val made = HtmlCases.poems.ours(page, hasMagicLinks = true)
        HtmlCheck.faults(made.html) shouldBe empty
  }

  "No timeline and no formula" should "have one either" in {
    val pages =
      RandomPages.timelines(seed = 29L, count = 1_000) ++ RandomPages.formulas(31L, count = 1_000)
    for page <- pages if !page.text.contains("<h") do
      withClue(s"${page.text}\n"):
        val made = HtmlCases.formulas.ours(page, hasMagicLinks = true)
        HtmlCheck.faults(made.html) shouldBe empty
  }

  "No indicator" should "have one either" in {
    for page <- RandomPages.indicators(seed = 17L, count = 2_000) if !page.text.contains("<h") do
      withClue(s"${page.text}\n"):
        val made = HtmlCases.indicators.ours(page, hasMagicLinks = true)
        (made.html +: made.indicators.map(_.html)).flatMap(HtmlCheck.faults) shouldBe empty
  }

  "No item of a formula" should "bring one in" in {
    val random = Random(29L)
    def hostile() =
      Vector.fill(1 + random.nextInt(3))(Hostile(random.nextInt(Hostile.size))).mkString
    val signs = Vector("a", "+", "<", "&", "\"", "x y")
    for _ <- 1 to 2_000 do
      val things = signs.zipWithIndex.map((sign, at) => sign -> s"Q${at + 2}")
      val known = item("Q1", (things :+ (hostile() -> "Q2") :+ ("b" -> hostile()))*)
      val pages = things.map((_, id) => thing(id, hostile()))
      val broken = known.copy(_2 = known(1).take(random.nextInt(known(1).length)))
      val source = Items((if random.nextInt(9) == 0 then broken else known) +: pages*)
      val qid = if random.nextInt(9) == 0 then hostile().replace("\"", "&quot;") else "Q1"
      val text = s"<math qid=\"$qid\">a+b\\text{<}\\text{&}\\text{\"}\\text{x y}</math>"
      val made = render(s"$text <span title=\"$text\">a</span>", source)
      withClue(s"$known $pages $qid\n")(HtmlCheck.faults(made.html) shouldBe empty)
  }

  "The name of an attribute of #tag" should "be a name, whatever stands in it" in {
    def pre(name: String) = html(s"{{#tag:pre|x|$name=1}}")
    pre("data-<nowiki> onmouseover=alert(1) x</nowiki>") shouldBe "<pre>x</pre>"
    pre("xmlns:<nowiki> onclick=a </nowiki>") shouldBe "<pre>x</pre>"
    pre("data-a\"b") shouldBe "<pre>x</pre>"
    pre("data-A") shouldBe "<pre data-a=\"1\">x</pre>"
  }

  private val manyFormats = (1 to 40_000).map(at => s"<b id=$at>").mkString

  for (name, text) <- Vector(
      "tags that begin again after each block" ->
        ("<b>" * 66_667 + "<div></div>a" * 150_000),
      "tags that would begin again in each paragraph" -> (manyFormats + "\n\na" * 400_000),
      "tags cut off in the text of a file" ->
        ("<p>" + manyFormats + "</p><figure typeof=\"mw:File\">" + "a<br>" * 250_000),
      "a figure with a long type" ->
        (s"<p><b></p><figure typeof=\"${"mw:Filea " * 100_000}\">" + "a<br>" * 200_000)
    )
  do
    s"A page of 2 MB of $name" should "end within a minute" in {
      Soon.within(60.seconds)(html(text).length) should be >= 0
    }

  for part <- Vector(
      "<b>",
      "[[",
      "'",
      "*",
      "{|\n|",
      "[http://",
      "<div style=\"",
      "__",
      ";a:",
      "&",
      "{{",
      "<ref>",
      "== a ==\n",
      "<li>",
      "<table><b>",
      "[[a|'''",
      "\n:*#;",
      "<!--",
      "]]",
      "-{"
    )
  do
    s"A page of 2 MB of $part".replace("\n", "\\n") should "end within a minute" in {
      Soon.within(60.seconds)(html(part * (2_000_000 / part.length)).length) should be >= 0
    }

  private def picture(options: String): String =
    val files = RandomPages.pictures(seed = 1L, count = 1).head.files
    val page = PageCase("", "Приклад", s"[[Файл:Example.jpg|$options]]", Map.empty, files)
    HtmlCases.pictures.ours(page, hasMagicLinks = true).html

  "No option of a picture" should "leave its attribute" in {
    val values = Vector(
      "\" onerror=\"alert(1)",
      "' onerror='alert(1)",
      "<nowiki>\" onerror=\"alert(1)</nowiki>",
      "<nowiki><script>alert(1)</script></nowiki>",
      "&quot; onerror=alert(1)",
      "&lt;script&gt;alert(1)&lt;/script&gt;",
      "javascript:alert(1)",
      "JavaScript&#58;alert(1)",
      "data:text/html,<script>alert(1)</script>",
      "https://a.example/\"onclick=\"b",
      "<pre>\" a=\"</pre>",
      "a<ref>\" b=\"</ref>",
      "\u007f'\"`UNIQ-a-1-QINU`\"'\u007f",
      "[[a|\" b=\"]]",
      "[https://a.example \" b=\"]",
      "<!--LINK'\" 0-->"
    )
    val names =
      Vector("", "alt=", "link=", "class=", "upright=", "lang=", "thumb=", "thumb|", "frame|alt=")
    for (name, value) <- names.flatMap(name => values.map(name -> _)) do
      withClue(s"$name$value\n")(HtmlCheck.faults(picture(s"$name$value")) shouldBe empty)
  }
