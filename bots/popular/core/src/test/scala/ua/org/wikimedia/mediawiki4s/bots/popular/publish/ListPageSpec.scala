package ua.org.wikimedia.mediawiki4s.bots.popular.publish

import java.time.LocalDate

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class ListPageSpec extends AnyFlatSpec with Matchers with EitherValues:

  private val Open = "<!-- mediawiki4s-popular -->"
  private val Close = "<!-- /mediawiki4s-popular -->"
  private val list = "{| class=\"wikitable\"\n|-\n| 1\n|}\n"
  private val from = LocalDate.of(2026, 1, 1)
  private val to = LocalDate.of(2026, 12, 19)

  "the markers" should "be HTML comments naming the bot" in {
    ListPage.Open shouldBe Open
    ListPage.Close shouldBe Close
  }

  "created" should "put the list between the markers" in {
    ListPage.created(list) shouldBe Open + "\n" + list + Close + "\n"
  }

  "replaced" should "replace only what is between the markers" in {
    ListPage.replaced(s"intro\n$Open\nold\n$Close\noutro", list) shouldBe
      Right(s"intro\n$Open\n$list$Close\noutro")
  }

  it should "give back the text outside the markers byte for byte" in {
    ListPage.replaced(s"intro\r\n\r\n$Open\r\nold\r\n$Close\r\noutro\r\n", list) shouldBe
      Right(s"intro\r\n\r\n$Open\n$list$Close\r\noutro\r\n")
    ListPage.replaced(s"a $Open$Close", list) shouldBe Right(s"a $Open\n$list$Close")
  }

  it should "refuse a page without exactly one pair of markers in order" in {
    val pages = Vector(
      "no markers",
      s"intro\n$Open\nold",
      s"old\n$Close\noutro",
      s"$Close\nold\n$Open",
      s"$Open\n$Open\nold\n$Close",
      s"$Open\nold\n$Close\n$Open\nold\n$Close"
    )
    for page <- pages do
      withClue(s"$page: ") {
        ListPage.replaced(page, list).left.value should (include(Open) and include(Close))
      }
  }

  "summary" should "say the period in the wiki's language" in {
    val summary = ListPage.summary("uk.wikipedia", from, to)
    summary should (include("2026-01-01") and include("2026-12-19") and include("статті"))
    summary should not include "{"
  }

  it should "be English for a language the bot has no text for" in {
    ListPage.summary("de.wikipedia", from, to) shouldBe
      "Most read articles, 2026-01-01 to 2026-12-19 (mediawiki4s popular bot)"
  }
