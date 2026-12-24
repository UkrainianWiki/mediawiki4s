package ua.org.wikimedia.mediawiki4s.bots.popular

import java.nio.file.Path
import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.popular.publish.CardFiles

class OptionsChecksSpec extends AnyFlatSpec with Matchers:

  private val today = LocalDate.of(2026, 12, 21)

  private val valid = Options(
    "xx.wikipedia",
    LocalDate.of(2025, 1, 1),
    LocalDate.of(2025, 12, 31),
    Selection.Top(50),
    spare = 50,
    allTraffic = false,
    review = None,
    reviewOut = None,
    MobileFlag.Default,
    Format.Text,
    out = None,
    Path.of("cache"),
    connections = 3,
    cards = None,
    publish = None
  )

  private val card = CardOptions(Path.of("cards"), None, 10)

  /** Each problem as its fields and its text under the fields' own names. */
  private def problems(options: Options): Vector[(Vector[Field], String)] =
    Options.problems(options, today).map(p => (p.fields, p.text(_.toString)))

  private val cardPublish =
    CardPublish(None, CardPublish.DefaultLicence, Vector.empty, replace = false)

  /** [[cardPublish]] with the files named after `prefix`. */
  private def prefixed(prefix: String): CardPublish =
    CardPublish(Some(prefix), CardPublish.DefaultLicence, Vector.empty, replace = false)

  private def publishing(listPage: Option[String], cards: Option[CardPublish] = None): Options =
    valid.copy(publish = Some(Publish(listPage, cards, confirm = false)))

  /** A wiki whose default card prefix is too long for a file name. */
  private val longWiki = "x" * 300 + ".wikipedia"

  private def one(fields: Field*)(text: String): Vector[(Vector[Field], String)] =
    Vector((fields.toVector, text))

  "problems" should "find none in a valid value" in {
    problems(valid) shouldBe Vector.empty
    problems(valid.copy(cards = Some(card), selection = Selection.Top(10))) shouldBe Vector.empty
    problems(valid.copy(selection = Selection.AtLeast(1), spare = 0)) shouldBe Vector.empty
  }

  it should "refuse a wiki that is not a language and a project" in {
    problems(valid.copy(wiki = "https://x")) shouldBe
      one(Field.Wiki)("Wiki is a language code and a project, {language}.{project}")
  }

  it should "refuse a first day before the counted views" in {
    problems(valid.copy(from = LocalDate.of(2015, 6, 30))) shouldBe
      one(Field.From)("page views are counted from 2015-07-01")
  }

  it should "refuse a last day before the first" in {
    problems(valid.copy(to = LocalDate.of(2024, 12, 31))) shouldBe
      one(Field.From, Field.To)("the last day is before the first")
  }

  it should "refuse a period that has not ended" in {
    problems(valid.copy(to = today)) shouldBe one(Field.From, Field.To)(
      "the period must end before today, 2026-12-21 (UTC); give From and To"
    )
  }

  it should "refuse a top below 1" in {
    problems(valid.copy(selection = Selection.Top(0))) shouldBe
      one(Field.Top)("Top is at least 1")
  }

  it should "refuse least views below 1" in {
    problems(valid.copy(selection = Selection.AtLeast(0), spare = 0)) shouldBe
      one(Field.MinViews)("MinViews is at least 1")
  }

  it should "refuse spare articles below 0" in {
    problems(valid.copy(spare = -1)) shouldBe one(Field.Spare)("Spare is at least 0")
  }

  it should "refuse more articles than the largest whole number" in {
    problems(valid.copy(selection = Selection.Top(1), spare = Int.MaxValue)) shouldBe
      one(Field.Top, Field.Spare)("Top and Spare together are too many articles")
  }

  it should "refuse a mobile cut-off that is no percent" in {
    problems(valid.copy(flag = MobileFlag(-1, 95))) shouldBe
      one(Field.FlagBelow)("FlagBelow is a whole percent, 0 to 100")
    problems(valid.copy(flag = MobileFlag(5, 101))) shouldBe
      one(Field.FlagAbove)("FlagAbove is a whole percent, 0 to 100")
  }

  it should "refuse mobile cut-offs out of order" in {
    problems(valid.copy(flag = MobileFlag(50, 50))) shouldBe
      one(Field.FlagBelow, Field.FlagAbove)("FlagBelow is less than FlagAbove")
  }

  it should "read the cut-offs' order only when both are percents" in {
    problems(valid.copy(flag = MobileFlag(101, 50))) shouldBe
      one(Field.FlagBelow)("FlagBelow is a whole percent, 0 to 100")
    // Out of order too: only the guard on the upper cut-off keeps the order's refusal out.
    problems(valid.copy(flag = MobileFlag(5, -1))) shouldBe
      one(Field.FlagAbove)("FlagAbove is a whole percent, 0 to 100")
  }

  it should "refuse connections beyond the site's cap" in {
    val text = "Connections is 1 to 3: the dumps' site blocks more"
    problems(valid.copy(connections = 0)) shouldBe one(Field.Connections)(text)
    problems(valid.copy(connections = 4)) shouldBe one(Field.Connections)(text)
  }

  it should "refuse a card's rows out of range" in {
    val text = "CardRows is 1 to 13: more would set the names too small"
    problems(valid.copy(cards = Some(card.copy(rows = 0)))) shouldBe one(Field.CardRows)(text)
    problems(valid.copy(cards = Some(card.copy(rows = 14)))) shouldBe one(Field.CardRows)(text)
  }

  it should "refuse a card with more rows than the list" in {
    problems(valid.copy(selection = Selection.Top(4), cards = Some(card))) shouldBe
      one(Field.CardRows, Field.Top)("CardRows is at most Top")
  }

  it should "compare a card's rows with the top only when both are in range" in {
    problems(valid.copy(selection = Selection.Top(4), cards = Some(card.copy(rows = 14)))) shouldBe
      one(Field.CardRows)("CardRows is 1 to 13: more would set the names too small")
    problems(valid.copy(selection = Selection.Top(0), cards = Some(card))) shouldBe
      one(Field.Top)("Top is at least 1")
  }

  it should "refuse a bar width below 1" in {
    problems(valid.copy(cards = Some(card.copy(barWidth = Some(0))))) shouldBe
      one(Field.BarWidth)("BarWidth is at least 1")
  }

  it should "refuse two files in one place" in {
    val same = Some(Path.of("t.tsv"))
    problems(valid.copy(out = same, reviewOut = same)) shouldBe
      one(Field.Out, Field.ReviewOut, Field.ReviewIn, Field.Cards)(
        "Out, ReviewOut and Cards are all different, and ReviewIn is none of them but " +
          "ReviewOut: give each its place"
      )
  }

  it should "find none in a publication with a page's title and a file prefix" in {
    problems(publishing(Some("Project:Popular (2025)/list"))) shouldBe Vector.empty
    problems(publishing(None, Some(cardPublish))) shouldBe Vector.empty
    problems(publishing(None, Some(prefixed("Example cards")))) shouldBe
      Vector.empty
  }

  it should "refuse a blank list page" in {
    for blank <- Vector("", "  ") do
      problems(publishing(Some(blank))) shouldBe
        one(Field.PublishList)("PublishList is a page's title, not a blank")
  }

  it should "refuse a list page with a character a title cannot have" in {
    for forbidden <- Vector("#", "<", ">", "[", "]", "|", "{", "}") do
      withClue(s"$forbidden: ") {
        problems(publishing(Some(s"a${forbidden}b"))) shouldBe one(Field.PublishList)(
          s"PublishList: a page's title cannot have the character '$forbidden'"
        )
      }
  }

  it should "refuse a list page that MediaWiki refuses or reads as another title" in {
    val refusals = Vector(
      "a%41b" -> "a page's title cannot have a percent escape, such as '%41'",
      "a&amp;b" -> "a page's title cannot have an HTML entity, such as '&amp;'",
      "a&\u20ac;b" -> "a page's title cannot have an HTML entity, such as '&\u20ac;'",
      "a~~~b" -> "a page's title cannot have '~~~'",
      "a\tb" -> "a page's title cannot have the character U+0009"
    )
    for (page, reason) <- refusals do
      withClue(s"$page: ") {
        problems(publishing(Some(page))) shouldBe one(Field.PublishList)(s"PublishList: $reason")
      }
  }

  private def cards(licence: String, categories: String*): Options =
    publishing(None, Some(CardPublish(None, licence, categories.toVector, replace = false)))

  it should "take a licence by its name or as a template, and categories by their names" in {
    problems(cards("Cc-zero", "Example cards", "Example statistics")) shouldBe Vector.empty
    problems(cards("{{Cc-zero}}")) shouldBe Vector.empty
  }

  it should "refuse a blank licence, or one that would break the description" in {
    for blank <- Vector("", " ", "{{}}", " {{ }} ") do
      withClue(s"'$blank': ") {
        problems(cards(blank)) shouldBe
          one(Field.CardLicence)("CardLicence is a licence template's name, not a blank")
      }
    for forbidden <- Vector("[", "]", "{", "}", "|") do
      withClue(s"$forbidden: ") {
        problems(cards(s"Cc${forbidden}zero")) shouldBe one(Field.CardLicence)(
          s"CardLicence: a template's name cannot have the character '$forbidden'"
        )
      }
  }

  it should "refuse a blank category, or one that would break the description" in {
    for blank <- Vector("", " ") do
      withClue(s"'$blank': ") {
        problems(cards("Cc-zero", "Example", blank)) shouldBe
          one(Field.CardCategory)("CardCategory is a category's name, not a blank")
      }
    for forbidden <- Vector("[", "]", "{", "}", "|") do
      withClue(s"$forbidden: ") {
        problems(cards("Cc-zero", s"a${forbidden}b")) shouldBe one(Field.CardCategory)(
          s"CardCategory: a category's name cannot have the character '$forbidden'"
        )
      }
  }

  it should "keep a category by its name, and refuse one with a leading colon" in {
    CardPublish(
      None,
      "Cc-zero",
      Vector(" Category:Example cards "),
      replace = false
    ).categories shouldBe
      Vector("Example cards")
    for colon <- Vector(":Example", "Category::Example") do
      withClue(s"$colon: ") {
        problems(cards("Cc-zero", colon)) shouldBe one(Field.CardCategory)(
          "CardCategory is a category's name, without a leading ':'"
        )
      }
  }

  it should "refuse a card prefix that cannot name files, with the reason" in {
    problems(publishing(None, Some(prefixed("a/b")))) shouldBe
      one(Field.CardPrefix)("CardPrefix: a file name cannot have the character '/'")
  }

  it should "check the default card prefix of the wiki and period when none is given" in {
    val long = publishing(None, Some(cardPublish)).copy(wiki = longWiki)
    val reason =
      CardFiles.nameProblem(CardFiles.defaultPrefix(longWiki, long.from, long.to)).getOrElse("")
    reason should include("bytes long")
    problems(long) shouldBe one(Field.PublishCards, Field.CardPrefix)(
      s"PublishCards names the files after the wiki: $reason; give CardPrefix"
    )
    val short = prefixed("Short")
    problems(long.copy(publish = Some(Publish(None, Some(short), confirm = false)))) shouldBe
      Vector.empty
  }

  it should "check no publication's rule without one" in {
    problems(valid.copy(wiki = longWiki)) shouldBe Vector.empty
    problems(publishing(Some("Page")).copy(wiki = longWiki)) shouldBe Vector.empty
  }

  it should "give every broken rule, in order" in {
    problems(valid.copy(wiki = "x", connections = 4)).map((fields, _) => fields) shouldBe
      Vector(Vector(Field.Wiki), Vector(Field.Connections))
  }

  "CardPublish.category" should "take off the canonical prefix, in any case" in {
    CardPublish.category("Example cards") shouldBe "Example cards"
    CardPublish.category("Category:Example cards") shouldBe "Example cards"
    CardPublish.category(" category: Example cards ") shouldBe "Example cards"
    CardPublish.category("CATEGORY:Example") shouldBe "Example"
    CardPublish.category("Category:") shouldBe ""
    CardPublish.category("Kategorie:Example") shouldBe "Kategorie:Example"
  }
