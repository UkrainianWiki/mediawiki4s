package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.time.Instant

import org.scalatest.OptionValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund.{PublishedMoney, PublishedSpent}
import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

class ReadingFileSpec extends AnyFlatSpec with Matchers with OptionValues:

  private val Page = PageAddress("meta.wikimedia", PageTitle("Example & Co/Report 1+1? (2025)"))
  private val Read = ReadingFile(
    2025,
    Instant.parse("2026-02-03T04:05:06Z"),
    "part\tfigure\nresult\t\"5\"\n",
    Some("example.xlsx"),
    Vector(
      SourceRead.Page(Page, RevisionId(7001), Instant.parse("2026-01-02T03:04:05Z"), "Fund"),
      SourceRead.Tab("2025 Results", Some(SheetAddress("Example_Sheet-1", Some(11))), "Sheet"),
      SourceRead.Tab("2025 Plan", None, "Sheet")
    ),
    Some(
      Vector(
        NotRead("2025 Results!B4", Reason.NotWhole),
        NotRead("2025 Results", Reason.ByOrder, Vector("direction 1, direction 2"))
      )
    ),
    None
  )
  private val Money = PublishedMoney(
    2025,
    Some("USD"),
    Vector(
      PublishedSpent("Example rooms", Some(BigDecimal("1234.50"))),
      PublishedSpent("Example travel", None)
    ),
    Some(BigDecimal("0.10")),
    Vector(NotRead("Budget overview: Example travel", Reason.NotAmount))
  )

  private def changed(change: ujson.Value => Unit): Option[ReadingFile] =
    val json = ujson.read(ReadingFile.write(Read))
    change(json)
    ReadingFile.read(ujson.write(json))

  "What is kept beside the figures" should "read as it was written" in {
    ReadingFile.read(ReadingFile.write(Read)).value shouldBe Read
    val unknown = Read.copy(workbook = None, notRead = None)
    ReadingFile.read(ReadingFile.write(unknown)).value shouldBe unknown
  }

  it should "know nothing of what was not read when one reason is not known" in {
    changed(_("notRead")(0)("reason") = "of-a-later-bot").value shouldBe Read.copy(notRead = None)
    changed(_("notRead")(1)("values") = "x").value shouldBe Read.copy(notRead = None)
  }

  it should "have the money of the page, exactly, and none in a file from before it was kept" in {
    val having = Read.copy(money = Some(Money))
    ReadingFile.read(ReadingFile.write(having)).value shouldBe having
    val bare = Read.copy(money = Some(PublishedMoney(2025, None, Vector.empty, None, Vector.empty)))
    ReadingFile.read(ReadingFile.write(bare)).value shouldBe bare
    ReadingFile.write(Read) should not include "money"
  }

  it should "know nothing of the money when something of it does not read" in {
    val json = ujson.read(ReadingFile.write(Read.copy(money = Some(Money))))
    json("money")("notRead")(0)("reason") = "of-a-later-bot"
    ReadingFile.read(ujson.write(json)).value shouldBe Read
  }

  it should "know nothing of the money when a sum has no end that anybody could write" in {
    val json = ujson.read(ReadingFile.write(Read.copy(money = Some(Money))))
    for sum <- Vector("1e999999999", "1e-999999999", "9" * 41) do
      json("money")("total") = sum
      withClue(sum)(ReadingFile.read(ujson.write(json)).value shouldBe Read)
  }

  it should "not read in another form, or broken" in {
    changed(_("form") = 2) shouldBe None
    changed(_.obj.remove("readAt"): Unit) shouldBe None
    ReadingFile.read("{") shouldBe None
    ReadingFile.read("[]") shouldBe None
  }

  "A document" should "have the address that a browser shows it at" in {
    Page.url shouldBe
      "https://meta.wikimedia.org/wiki/Example_%26_Co/Report_1%2B1%3F_%282025%29"
    PageAddress.of(Page.url).value shouldBe Page
    SheetAddress("Example_Sheet-1", Some(11)).url shouldBe
      "https://docs.google.com/spreadsheets/d/Example_Sheet-1/edit?gid=11#gid=11"
    SheetAddress("Example_Sheet-1", None).url shouldBe
      "https://docs.google.com/spreadsheets/d/Example_Sheet-1/edit"
  }
