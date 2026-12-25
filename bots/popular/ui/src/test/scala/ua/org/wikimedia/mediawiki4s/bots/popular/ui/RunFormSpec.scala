package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.nio.file.Path
import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.Cards

class RunFormSpec extends AnyFlatSpec with Matchers:

  private val today = LocalDate.of(2026, 12, 21)
  private val cache = Path.of("cache")

  /** The form as the page posts it, `changes` replacing or adding fields. */
  private def form(changes: (String, String)*): Vector[(String, String)] =
    val base = Vector(
      "language" -> "xx.wiki",
      "period" -> "year",
      "year" -> "2025",
      "from" -> "",
      "to" -> "",
      "selection" -> "top",
      "top" -> "10",
      "spare" -> "5",
      "min-views" -> "",
      "card-rows" -> "5",
      "bar-width" -> "",
      "flag-below" -> "5",
      "flag-above" -> "95",
      "connections" -> "3",
      "review" -> "t.tsv"
    )
    val names = changes.map((name, _) => name).toSet
    base.filterNot((name, _) => names.contains(name)) ++ changes

  private def refusals(fields: Vector[(String, String)]): Vector[(Field, String)] =
    RunForm.options(fields, today, cache).left.getOrElse(fail("the form was taken"))

  "options" should "give what the command line gives for the same settings" in {
    // --wiki xx.wiki --year 2025 --top 10 --spare 5 --card-rows 5 --review t.tsv, the cards'
    // folder left to Write and nothing written by the count.
    RunForm.options(form(), today, cache) shouldBe Right(
      (
        Options(
          "xx.wiki",
          LocalDate.of(2025, 1, 1),
          LocalDate.of(2025, 12, 31),
          Selection.Top(10),
          spare = 5,
          allTraffic = false,
          review = Some(Path.of("t.tsv")),
          reviewOut = None,
          MobileFlag.Default,
          Format.Text,
          out = None,
          cache,
          connections = 3,
          cards = Some(CardOptions(Path.of(""), None, 5)),
          publish = None
        ),
        Path.of("t.tsv")
      )
    )
  }

  it should "read two dates, the views' least, all traffic and a bar width" in {
    val fields = form(
      "period" -> "dates",
      "from" -> "2026-01-01",
      "to" -> "2026-02-01",
      "selection" -> "min-views",
      "min-views" -> "1000",
      "all-traffic" -> "on",
      "bar-width" -> "600"
    )
    RunForm.options(fields, today, cache) match
      case Left(refused)            => fail(s"refused: ${refused.toString}")
      case Right((options, review)) =>
        options.from shouldBe LocalDate.of(2026, 1, 1)
        options.to shouldBe LocalDate.of(2026, 2, 1)
        options.selection shouldBe Selection.AtLeast(1000)
        options.spare shouldBe 0
        options.allTraffic shouldBe true
        options.cards shouldBe Some(CardOptions(Path.of(""), Some(600), 5))
        review shouldBe Path.of("t.tsv")
  }

  it should "refuse a rule's breach under the page's labels" in {
    refusals(form("top" -> "0")) shouldBe Vector(Field.Top -> "Top is at least 1")
  }

  it should "refuse a year that is not four digits and a date that does not parse, by field" in {
    refusals(form("year" -> "202")) shouldBe
      Vector(Field.From -> "Year is a year of four digits")
    refusals(form("period" -> "dates", "from" -> "2026-13-01", "to" -> "2026-02-01")) shouldBe
      Vector(Field.From -> "From is a date, yyyy-mm-dd")
    refusals(form("period" -> "dates", "from" -> "2026-01-01", "to" -> "")) shouldBe
      Vector(Field.To -> "To is a date, yyyy-mm-dd")
  }

  it should "refuse a number that does not parse" in {
    refusals(form("spare" -> "many")) shouldBe Vector(
      Field.Spare -> "Extra articles is a whole number"
    )
  }

  it should "name the review table by its wiki when the field is empty" in {
    RunForm.options(form("review" -> " "), today, cache).map((_, review) => review) shouldBe
      Right(Path.of("review-xx.wiki.tsv").toAbsolutePath)
  }

  it should "join the language and the project, and take a whole address for both" in {
    def wiki(language: String, project: String) =
      RunForm
        .options(form("language" -> language, "project" -> project), today, cache)
        .map((options, _) => options.wiki)
    wiki("uk", "wiktionary") shouldBe Right("uk.wiktionary")
    for address <- Vector(
        " UK ",
        "uk.wikipedia",
        "uk.wikipedia.org",
        "https://uk.wikipedia.org/wiki/Example?action=edit",
        "uk.m.wikipedia.org/wiki/Example"
      )
    do wiki(address, "wikipedia") shouldBe Right("uk.wikipedia")
    wiki("uk.wikisource.org", "wikipedia") shouldBe Right("uk.wikisource")
  }

  it should "count the current year up to yesterday" in {
    def last(year: String, day: LocalDate) =
      RunForm.options(form("year" -> year), day, cache).map((options, _) => options.to)
    last("2026", today) shouldBe Right(LocalDate.of(2026, 12, 20))
    last("2025", today) shouldBe Right(LocalDate.of(2025, 12, 31))
    last("2026", LocalDate.of(2026, 1, 1)).isLeft shouldBe true
    last("2027", today).isLeft shouldBe true
  }

  it should "refuse what does not parse and what breaks a rule in one answer" in {
    val first =
      RunForm.defaults(today).map((name, value) => name -> (if name == "top" then "0" else value))
    refusals(first) shouldBe Vector(
      Field.Wiki -> "choose the wiki's language",
      Field.Top -> "Top is at least 1"
    )
    refusals(form("top" -> "many", "spare" -> "lots", "flag-below" -> "200")) shouldBe Vector(
      Field.Top -> "Top is a whole number",
      Field.Spare -> "Extra articles is a whole number",
      Field.FlagBelow -> "Flag mobile below is a whole percent, 0 to 100"
    )
    refusals(form("period" -> "dates", "from" -> "2010-01-01", "to" -> "")) shouldBe Vector(
      Field.To -> "To is a date, yyyy-mm-dd",
      Field.From -> "page views are counted from 2015-07-01"
    )
  }

  it should "refuse a review path that is not a path" in {
    refusals(form("review" -> "review\u0000.tsv")) shouldBe Vector(
      Field.ReviewIn -> "review\u0000.tsv is not a path"
    )
  }

  it should "trim the review path" in {
    RunForm.options(form("review" -> " t.tsv\t"), today, cache).map((_, review) => review) shouldBe
      Right(Path.of("t.tsv"))
  }

  it should "take a review path that a card would have in the working directory" in {
    // The cards' folder is chosen at Write, where the files' rule is read with it.
    val card = Cards.files(Path.of("")).head.toString
    RunForm.options(form("review" -> card), today, cache).map((_, review) => review) shouldBe
      Right(Path.of(card))
  }

  it should "ignore fields it does not know" in {
    RunForm.options(form("extra" -> "x"), today, cache).isRight shouldBe true
  }

  "label" should "name every setting in plain words" in {
    Field.values.map(RunForm.label).toVector shouldBe Vector(
      "Wiki",
      "From",
      "To",
      "Top",
      "Minimum views",
      "Extra articles",
      "Flag mobile below",
      "Flag mobile above",
      "Connections",
      "Card rows",
      "Bar width",
      "Review table",
      "Review table to write",
      "List file",
      "Cards folder",
      "List page",
      "Publish cards",
      "Card file prefix",
      "Card licence",
      "Card categories, with | between them"
    )
  }
