package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.nio.charset.StandardCharsets.UTF_8

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import MadeItems.*

class ItemLineSpec extends AnyFlatSpec with Matchers:

  /** The line of `text` in a larger text, as a dump gives it. */
  private def line(text: String): Option[ItemLine] =
    val before = "before\n"
    val bytes = s"$before$text\nafter".getBytes(UTF_8)
    ItemLine.of(bytes, before.length, bytes.length - "\nafter".length)

  private def textOf(line: ItemLine): String = String(line.json, UTF_8)

  "A line" should "tell the entity and its JSON without the comma" in {
    val made = Vector(
      item("Q31", Map("uk" -> "Зразок")),
      property("P31", "wikibase-item"),
      """{"type":"property","id":"P5","labels":{}}"""
    )
    for (text, number) <- made.zip(Vector("Q31", "P31", "P5")) do
      for end <- Vector("", ",") do
        val read = line(text + end).get
        read.id shouldBe id(number)
        textOf(read) shouldBe text
  }

  it should "not be told of what is no item or property" in {
    val others = Vector(
      """{"type":"lexeme","id":"L7","lemmas":{}}""",
      """{"type":"item","id":"Q007"}""",
      """{"type":"item","labels":{},"id":"Q7"}""",
      """{"type":"item","id":"Q7""",
      """{"type":"item","id":"Q7",""",
      """{"type":"property","datatype":"str""",
      "<html>",
      "[",
      ""
    )
    for text <- others do withClue(s"$text: ")(line(text) shouldBe None)
  }

  "hasPageOn" should "tell the wikis on which an item has a page" in {
    val read = line(item("Q2", pages = Map("ukwiki" -> "Зразок", "enwikiquote" -> "Example"))).get
    read.hasPageOn("ukwiki") shouldBe true
    read.hasPageOn("enwikiquote") shouldBe true
    read.hasPageOn("enwiki") shouldBe false
    read.hasPageOn("wiki") shouldBe false
    line(property("P2", "string")).get.hasPageOn("ukwiki") shouldBe false
  }

  it should "not be misled by a text that looks like one" in {
    val texts = Vector(
      """"ukwiki":{"site":"ukwiki","title":"x"}""",
      """"sitelinks":{"ukwiki":{"site":"ukwiki"}}""",
      """\"site":"ukwiki""""
    )
    for text <- texts do
      val named = Map("uk" -> text)
      line(item("Q2", named)).get.hasPageOn("ukwiki") shouldBe false
      line(item("Q2", named, Map("enwiki" -> text))).get.hasPageOn("ukwiki") shouldBe false
      line(item("Q2", named, Map("enwiki" -> text, "ukwiki" -> "x"))).get
        .hasPageOn("ukwiki") shouldBe true
  }

  it should "find the pages wherever they stand" in {
    val text =
      """{"type":"item","id":"Q2","sitelinks":{"ukwiki":{"site":"ukwiki","title":"x"}},""" +
        """"labels":{"uk":{"language":"uk","value":"x"}}}"""
    line(text).get.hasPageOn("ukwiki") shouldBe true
    line(text).get.hasPageOn("dewiki") shouldBe false
  }

  "The names of a line" should "be those of the whole JSON" in {
    val texts = Vector(
      """a "quoted" \\ text with { and } and [ ]""",
      """"labels":{"uk":{"language":"uk","value":"x"}}""",
      """"sitelinks":{"ukwiki":{"title":"x"}}""",
      "Кав'ярня 😀",
      "\\"
    )
    val made = texts.map: text =>
      item("Q2", Map("uk" -> text, "en" -> "x"), Map("ukwiki" -> text, "enwiki" -> "}"))
    val others = Vector(
      item("Q3"),
      property("P31", "wikibase-item", Map("uk" -> "це", "de" -> "ist")),
      // An empty object as PHP may write it, and what follows the pages in a dump
      """{"type":"item","id":"Q4","labels":[],"descriptions":[],"claims":[],"sitelinks":[]}""",
      """{"type":"item","id":"Q4","sitelinks":{"xwiki":{"title":"X"}},"pageid":7,"title":"Q4"}""",
      """{"type":"item","id":"Q5"}""",
      item("Q2", Map("uk" -> "HALF")).replace("HALF", "\\ud83d!")
    )
    for text <- made ++ others do
      withClue(s"$text: "):
        val whole = EntityNames.read(text.getBytes(UTF_8))
        for end <- Vector("", ",") do
          line(text + end).get.names shouldBe whole
          line(text + end).get.pagesOn shouldBe whole.pages
          line(text + end).get.alone.names shouldBe whole
          textOf(line(text + end).get.alone) shouldBe text
  }
