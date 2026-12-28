package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{PageCase, Soon}

/** Pages that nobody writes but to make a reader of them slow, and what is not MediaWiki's. */
class PageRunSpec extends AnyFlatSpec with Matchers:

  private def run(text: String, pages: Map[String, String] = Map.empty): Rendered =
    HtmlCases.saved.ours(PageCase("", "Приклад", text, pages), hasMagicLinks = false)

  private val Many = 100_000

  for (what, text) <- Vector(
      "headings alike" -> "== a ==\n" * Many,
      "headings of its own names" -> (1 to Many).map(n => s"== a_$n ==\n").mkString,
      "headings that are not closed" -> "<h2>" * Many,
      "headings in headings" -> "<h2>\n== a ==\n" * Many,
      "tags in a heading" -> s"== ${"<b>" * Many} ==",
      "blocks around headings" -> ("<div class=\"mw-heading\">" + "\n== a ==\n" * Many),
      "blocks around a heading" -> ("<div class=\"mw-heading\">" * Many + "\n== a ==\n"),
      "contents boxes" -> "a __TOC__" * Many,
      "blanks of French" -> "« a » ? " * Many,
      "tags set aside" -> "<nowiki>a</nowiki><pre>b</pre>" * Many,
      "beginnings in a <pre>" -> s"<pre>${"<nowiki>" * Many}</pre>",
      "lines" -> "a\n\n* b\n" * Many
    )
  do
    s"A page of many $what" should "be made soon" in {
      Soon.within(20.seconds)(run(text).html.length) should be > 0
    }

  "A long text set aside that a template repeats" should "not be measured each time" in {
    val pages = Map("Шаблон:T" -> "{{{1}}}" * 60_000)
    val text = s"{{T|<nowiki>${"я" * 500_000}</nowiki>}}"
    Soon.within(20.seconds)(run(text, pages).html.length) should be > 0
  }

  "Two hundred headings alike" should "each have a name of its own" in {
    run("== a ==\n" * 200).headings.map(_.anchor).distinct.size shouldBe 200
  }

  "The tag of an extension" should "be shown as the page has it, as text" in {
    run("<gallery a=\"b\">'''a''' <b>c</b></gallery>").html shouldBe
      "<p><span class=\"mw4s-unsupported\">&lt;gallery a=\"b\"&gt;'''a''' " +
      "&lt;b&gt;c&lt;/b&gt;&lt;/gallery&gt;</span>\n</p>"
    run("a<gallery name=\"b\" />").html shouldBe
      "<p>a<span class=\"mw4s-unsupported\">&lt;gallery name=\"b\" /&gt;</span>\n</p>"
    run("{{#tag:ref|a<pre>b</pre><nowiki>c</nowiki>|name=d}}").html should not include "\u007f"
  }

  "Tags in one another" should "be put back only so deep" in {
    val deep = (1 to 30).foldLeft("a")((inside, _) => s"{{#tag:pre|$inside}}")
    run(deep).html should include("<span class=\"error\">")
  }
