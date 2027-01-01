package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.concurrent.TimeLimits.failAfter
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.SpanSugar.convertIntToGrainOfTime

import FormattedDates.Months

class FormattedDatesSpec extends AnyFlatSpec with Matchers:

  /** With a name that holds a point, one with a capital letter that has two small ones, one that is
    * the start of another, and a short name that two months have.
    */
  private val months = Months(
    Vector("jan.", "İkinci", "mar", "mart", "e", "f", "g", "h", "i", "j", "k", "l"),
    Vector("x", "x", "c", "d", "e", "f", "g", "h", "i", "j", "k", "l")
  )

  private def date(text: String, form: String = "") = FormattedDates.written(text, form, months)

  private def span(iso: String, text: String) =
    s"""<span class="mw-formatted-date" title="$iso">$text</span>"""

  "A date in another order" should "have names with any characters in them" in {
    date("1 JAN. 2001", "mdy") shouldBe span("2001-01-01", "jan. 1, 2001")
    date("1 janx 2001") shouldBe "1 janx 2001"
    date("1 İkinci 2001") shouldBe span("2001-02-01", "1 İkinci 2001")
    date("1 mart 2001") shouldBe span("2001-04-01", "1 mart 2001")
  }

  it should "be of the later month when two are called so" in {
    date("1 x 2001") shouldBe span("2001-02-01", "1 İkinci 2001")
  }

  it should "be looked for in no time in a text of a million characters" in {
    val many = 1_000_000
    val texts = Vector(
      "1" * many,
      "1 mart" + " " * many + "x",
      "1 mart " + "2" * many,
      "2001" + " " * many + "," + " " * many + "x",
      "-" * many,
      "1 " + "mart" * many
    )
    failAfter(1.second)(for text <- texts do date(text, "mdy") shouldBe text)
  }

  it should "be written ten thousand times on a page" in {
    val times = 10_000
    val text = "{{#formatdate:1 січень 2001|mdy}}" * times
    val done = Expander(Answers.savedDateForms.site, Expanding.templates())
      .expand(Expanding.Page, text, Answers.saved.at)
    done.problems shouldBe empty
    done.text shouldBe span("2001-01-01", "січень 1, 2001") * times
  }
