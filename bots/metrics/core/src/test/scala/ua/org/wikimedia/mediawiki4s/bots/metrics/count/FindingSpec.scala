package ua.org.wikimedia.mediawiki4s.bots.metrics.count

import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.RuleName

class FindingSpec extends AnyFlatSpec with Matchers:

  import Finding.*

  private val Day = LocalDate.of(2025, 3, 10)

  /** Each form of what is found of a new editor, with its text. */
  private val OfNew = Vector(
    Registered(Some(Day), undated = false) -> "registered 2025-03-10",
    Registered(None, undated = false) -> "registered on an unknown date",
    Registered(None, undated = true) -> "registered on an unknown date, so long ago",
    Registered(Some(Day), undated = true) ->
      "registered 2025-03-10, on an unknown date, so long ago",
    Unified(Some(Day)) -> "unified account registered 2025-03-10",
    Unified(None) -> "unified account registered on an unknown date",
    Edited(Day, Some(true)) -> "edited before 2025-03-10",
    Edited(Day, Some(false)) -> "no edit before 2025-03-10",
    Edited(Day, None) -> "not known whether edited before 2025-03-10"
  )

  "What is found of a new editor" should "be read back from its text, alone and with another" in {
    for (finding, text) <- OfNew do
      withClue(text) {
        Finding.text(Vector(finding)) shouldBe text
        Finding.read(RuleName.New, text) shouldBe Vector(finding)
      }
    val both = Vector(OfNew(3), OfNew(8)).map((finding, _) => finding)
    Finding.read(RuleName.New, Finding.text(both)) shouldBe both
  }

  it should "not be read from another text, not even in part" in {
    for text <- Vector(
        "",
        "registered",
        "registered 2025-13-10",
        "registered 2025-03-10; a word",
        "edited before 2025-03-10 or so",
        "no edit on uk.wikipedia"
      )
    do withClue(text)(Finding.read(RuleName.New, text) shouldBe empty)
  }

  "The works found" should "be read back with how many more there are" in {
    val some = Vector.tabulate(3)(at => s"Example $at")
    val many = Vector.tabulate(13)(at => s"Example $at")
    for rule <- Vector(RuleName.PhotoPerson, RuleName.Improved, RuleName.Tagged) do
      Finding.read(rule, Finding.works(some).text) shouldBe
        Vector(Works("Example 0; Example 1; Example 2", 0))
      Finding.read(rule, Finding.works(many).text) shouldBe
        Vector(Works(many.take(10).mkString("; "), 3))
      Finding.read(rule, "") shouldBe empty
  }

  it should "not take the end of a title for a number, where the bot writes none" in {
    val title = "Example; and 2 more"
    for rule <- Vector(RuleName.PhotoPerson, RuleName.Improved, RuleName.Tagged) do
      for before <- Vector(Vector.empty, Vector("Other"), Vector.tabulate(8)(at => s"Other $at")) do
        val works = Finding.works(before :+ title)
        withClue(works.text)(Finding.read(rule, works.text) shouldBe Vector(works))
      val many = Finding.works(Vector.fill(10)(title) :+ "Another")
      Finding.read(rule, many.text) shouldBe Vector(many)
  }

  "What is said of a named editor" should "be left as the bot's text" in {
    Finding.read(RuleName.Named, "no edit on uk.wikipedia") shouldBe empty
  }
