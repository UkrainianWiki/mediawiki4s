package ua.org.wikimedia.mediawiki4s.bots.metrics.count

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}

/** The page as wlx writes it, with made-up regions and numbers. */
class ContestPageSpec extends AnyFlatSpec with Matchers:

  import ContestGap.*

  private val Page =
    """== Statistics ==
      |{| class='wikitable sortable'
      ||+ Objects pictured
      |! Region !! Objects in lists !! 3 years total !! 3 years percentage !! 2025 Objects !! 2025 Pictures !! 2025 newly pictured !! 2024 Objects !! 2024 Pictures
      ||-
      || [[Commons:Example/North|North (01)]] || 400 || 120 || 30 || [[Commons:Example/North 2025|40]] || 90 || [[Commons:Example/North new|6]] || 35 || 70
      ||-
      || [[Commons:Example/South|South (02)]] || 600 || 80 || 13 || 20 || 45 || 5 || 30 || 60
      ||-
      || Total || 1000 || 200 || 20 || 61 || 135 || 11 || 65 || 130
      ||}
      |{| class='wikitable sortable'
      ||+ Authors contributed
      |! Region !! 3 years total !! 2025 !! 2024
      ||-
      || North (01) || 12 || 7 || 6
      ||-
      || Total || 21 || 13 || 9
      ||}
      |""".stripMargin

  private val Newly = "2025 newly pictured"

  private def total(text: String, year: Int = 2025) = ContestPage.total(text, year)

  "The total of a contest" should "be read by the names of the columns, never added up" in {
    total(Page) shouldBe Right(ContestTotal(61, Right(11)))
  }

  it should "lack the first ones of an older year, which has no column of them" in {
    total(Page, 2024) shouldBe Right(ContestTotal(65, Left(NoColumn("2024 newly pictured"))))
  }

  it should "not depend on where the columns or the tables stand" in {
    total(
      """{| class="wikitable"
        |! Region !! 2025
        ||-
        || Total || 5
        ||}
        |{| class="wikitable"
        |! 2025 newly pictured
        |! 2025 Pictures
        |! 2025 Objects
        |! Region
        ||-
        || Total || 1 || 2 || 3
        ||}""".stripMargin
    ) shouldBe Right(ContestTotal(2, Left(NotNumber(Newly))))
    total(
      """{|
        |! Region !! 2025 newly pictured !! 2024 Objects !! 2025 Objects
        ||-
        || Total
        || 1 || 2
        || [[Commons:Example|3]]
        ||}""".stripMargin
    ) shouldBe Right(ContestTotal(3, Right(1)))
  }

  it should "be 0 where the page says so" in {
    total(Page.replace("|| 61 ||", "|| 0 ||").replace("|| 11 ||", "|| 0 ||")) shouldBe
      Right(ContestTotal(0, Right(0)))
  }

  it should "not be known without a column of the year" in {
    total(Page, 2026) shouldBe Left(NoColumn("2026 Objects"))
    total("") shouldBe Left(NoColumn("2025 Objects"))
    // Words of a page, and a table that is commented out, are no table.
    total("2025 Objects\n| Total || 5") shouldBe Left(NoColumn("2025 Objects"))
    total(s"<!--$Page-->") shouldBe Left(NoColumn("2025 Objects"))
  }

  it should "not be chosen from two tables or two columns of one name" in {
    total(Page + Page) shouldBe Left(SeveralColumns("2025 Objects"))
    total(Page.replace("2024 Objects", "2025 Objects")) shouldBe
      Left(SeveralColumns("2025 Objects"))
    total(Page.replace("2024 Objects", Newly)) shouldBe
      Right(ContestTotal(61, Left(SeveralColumns(Newly))))
  }

  it should "not be known without exactly one row of totals" in {
    total(Page.replace("| Total || 1000", "| All || 1000")) shouldBe Left(NoTotal)
    total(Page.replace("| [[Commons:Example/South|South (02)]] ||", "| Total ||")) shouldBe
      Left(SeveralTotals)
  }

  it should "not be known where the cells are not as many as the columns" in {
    total(Page.replace("|| 65 || 130", "|| 65")) shouldBe Left(CellsDiffer)
    total(Page.replace("|| 65 || 130", "|| 65 || 130 || 1")) shouldBe Left(CellsDiffer)
  }

  it should "not be known where the cell is no whole number" in {
    for cell <- Vector("", "-", "-61", "+61", "61.5", "1,061", "1 061", "about 61", "{{n|61}}") do
      withClue(cell) {
        total(Page.replace("|| 61 ||", s"|| $cell ||")) shouldBe Left(NotNumber("2025 Objects"))
        total(Page.replace("|| 11 ||", s"|| $cell ||")) shouldBe
          Right(ContestTotal(61, Left(NotNumber(Newly))))
      }
    // The text goes on in the cell above it.
    total(Page.replace("|| 65 || 130\n", "|| 65 || 130\nand more\n"), 2024).map(_.objects) shouldBe
      Right(65)
    total(Page.replace("|| 61 || 135", "|| 61\n and more\n| 135")) shouldBe
      Left(NotNumber("2025 Objects"))
  }

  "The numbers of contests" should "be added over the pages, each by its newest revision" in {
    def number(page: Long, revision: Long, n: Long) =
      ContestNumber(ContestKey("commons.wikimedia", PageId(page), 2025), RevisionId(revision), n)
    ContestNumber.sum(Set.empty) shouldBe 0
    ContestNumber.sum(Set(number(1, 10, 5), number(1, 11, 4), number(2, 9, 4))) shouldBe 8
  }
