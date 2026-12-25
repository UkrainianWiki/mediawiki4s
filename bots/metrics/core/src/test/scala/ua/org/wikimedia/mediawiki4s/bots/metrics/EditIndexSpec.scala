package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.nio.file.Files
import java.time.{Instant, YearMonth}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.history.{HistoryVersion, PartName, PartSpan}
import ua.org.wikimedia.mediawiki4s.id.{PageId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, TitleText}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

class EditIndexSpec extends AnyFlatSpec with Matchers:

  private val Tag = Hashtag.of("#ExampleWeek").get
  private val OtherTag = Hashtag.of("#OtherWeek").get

  private val Page = PageId(101)
  private val OtherPage = PageId(102)

  private def day(month: Int, day: Int, hour: Int = 0): Instant =
    Instant.parse(f"2025-$month%02d-$day%02dT$hour%02d:00:00Z")

  private val March = Period(day(3, 1), day(4, 1))
  private val MidMarch = Period(day(3, 10), day(3, 20))
  private val May = Period(day(5, 1), day(6, 1))
  private val Year = Period(day(1, 1), Instant.parse("2026-01-01T00:00:00Z"))

  private def pages(period: Period, pages: PageId*): Wanted = Wanted(period, pages.toSet, Set.empty)
  private def tags(period: Period, tags: Hashtag*): Wanted = Wanted(period, Set.empty, tags.toSet)

  /** An edit of `page` at `at` with the tag in its summary. */
  private def withTag(page: PageId, at: Instant, changes: (String, String)*): Array[Byte] =
    edit(page, at, ("summary" -> "an example #ExampleWeek") +: changes*)

  private def edit(page: PageId, at: Instant, changes: (String, String)*): Array[Byte] =
    HistoryLines.edit(page.value, at, changes*)

  /** What an index of one file of 2025 with `lines` keeps for `wanted`. */
  private def index(wanted: Wanted*)(lines: Array[Byte]*): EditIndex =
    temporary { folder =>
      EditIndex.read(Vector(HistoryLines.part(folder, 2025)(lines*)), wanted.toVector)
    }

  private def times(index: EditIndex, page: PageId, period: Period): Vector[Instant] =
    index.ofPages(Set(page), period)(page).map(_.at)

  private def taggedAt(index: EditIndex, period: Period, tag: Hashtag = Tag): Vector[Instant] =
    index.tagged(tag, period).map(_.edit.at)

  private def refusal(ask: => Any): String =
    intercept[IllegalArgumentException](ask).getMessage

  "The edits of a page" should "be those of the period, oldest first, and of no other page" in {
    val read = index(pages(March, Page))(
      edit(Page, March.from.minusSeconds(1)),
      edit(Page, March.from),
      edit(OtherPage, day(3, 5)),
      edit(Page, day(3, 6)),
      edit(Page, March.until.minusSeconds(1)),
      edit(Page, March.until)
    )
    times(read, Page, March) shouldBe
      Vector(March.from, day(3, 6), March.until.minusSeconds(1))
    read.size shouldBe 3
  }

  it should "be kept once when two activities want them" in {
    val read = index(pages(March, Page), Wanted(MidMarch, Set(Page), Set(Tag)))(
      edit(Page, day(3, 5)),
      withTag(Page, day(3, 12)),
      edit(Page, day(3, 25))
    )
    read.size shouldBe 3
    times(read, Page, March) shouldBe Vector(day(3, 5), day(3, 12), day(3, 25))
    times(read, Page, MidMarch) shouldBe Vector(day(3, 12))
    taggedAt(read, MidMarch) shouldBe Vector(day(3, 12))
  }

  it should "not be kept between two periods" in {
    val read = index(pages(March, Page), pages(May, Page))(
      edit(Page, day(3, 5)),
      edit(Page, day(4, 5)),
      edit(Page, day(5, 5))
    )
    read.size shouldBe 2
    times(read, Page, March) shouldBe Vector(day(3, 5))
    times(read, Page, May) shouldBe Vector(day(5, 5))
  }

  it should "not be kept in the period of an activity that does not want the page" in {
    val read = index(pages(March, Page), pages(May, OtherPage))(
      edit(Page, day(3, 5)),
      edit(OtherPage, day(3, 6)),
      edit(Page, day(5, 5)),
      edit(OtherPage, day(5, 6))
    )
    read.size shouldBe 2
    times(read, Page, March) shouldBe Vector(day(3, 5))
    times(read, OtherPage, May) shouldBe Vector(day(5, 6))
  }

  it should "be all of the period's, whatever tags another activity wants" in {
    val lines = Vector(
      withTag(Page, day(2, 5)),
      edit(Page, day(3, 5)),
      withTag(Page, day(3, 6)),
      withTag(Page, day(4, 5))
    )
    val alone = index(pages(March, Page))(lines*)
    val beside = index(pages(March, Page), tags(Year, Tag))(lines*)
    times(alone, Page, March) shouldBe Vector(day(3, 5), day(3, 6))
    beside.ofPages(Set(Page), March) shouldBe alone.ofPages(Set(Page), March)
    // The index has only the tagged ones of the rest of the year.
    refusal(beside.ofPages(Set(Page), Year)) should include(Page.value.toString)
  }

  it should "be none for a wanted page without an edit in the period" in {
    val read = index(pages(March, Page))(edit(OtherPage, day(3, 5)))
    read.ofPages(Set(Page), March) shouldBe Map(Page -> Vector.empty)
    read.begun(Set(Page), March) shouldBe empty
  }

  it should "be refused for a page or a period that was not wanted" in {
    val read = index(pages(MidMarch, Page), pages(May, OtherPage))(edit(Page, day(3, 12)))
    refusal(read.ofPages(Set(Page, OtherPage), MidMarch)) should include(OtherPage.value.toString)
    refusal(read.ofPages(Set(Page), March)) should include(Page.value.toString)
    refusal(read.begun(Set(OtherPage), MidMarch)) should include(OtherPage.value.toString)
    refusal(read.begun(Set(Page), March)) should include(Page.value.toString)
  }

  it should "come in the order of time from files given in another order" in temporary { folder =>
    val from = Instant.parse("2024-12-01T00:00:00Z")
    val period = Period(from, day(2, 1))
    val newer = HistoryLines.part(folder, 2025)(withTag(Page, day(1, 5)))
    val older = HistoryLines.part(folder, 2024)(withTag(Page, from.plusSeconds(1)))
    val read = EditIndex.read(Vector(newer, older), Vector(Wanted(period, Set(Page), Set(Tag))))
    times(read, Page, period) shouldBe Vector(from.plusSeconds(1), day(1, 5))
    taggedAt(read, period) shouldBe Vector(from.plusSeconds(1), day(1, 5))
  }

  it should "be read without opening a file of another time" in temporary { folder =>
    val older = HistoryLines.part(folder, 2024)(edit(Page, day(3, 5)))
    Files.delete(folder.resolve(older.name.fileName))
    val part = HistoryLines.part(folder, 2025)(edit(Page, day(3, 5)))
    val read = EditIndex.read(Vector(older, part), Vector(pages(March, Page)))
    times(read, Page, March) shouldBe Vector(day(3, 5))
  }

  "An index of nothing wanted" should "read no file and keep nothing" in temporary { folder =>
    val part = HistoryLines.part(folder, 2025)(edit(Page, day(3, 5)))
    Files.delete(folder.resolve(part.name.fileName))
    EditIndex.read(Vector(part), Vector.empty).size shouldBe 0
  }

  /** What the refusal of files with the names `parts` says; none of them is there to be opened. */
  private def refusalOf(parts: PartName*): String = temporary { folder =>
    val gone = parts.toVector.map { name =>
      val part = HistoryLines.part(folder, name)()
      Files.delete(folder.resolve(name.fileName))
      part
    }
    refusal(EditIndex.read(gone, Vector(pages(March, Page))))
  }

  private val Year2025 = HistoryLines.name(PartSpan.OfYear(2025))

  "Files that share time" should "be refused by their names before one is opened" in {
    val month = HistoryLines.name(PartSpan.OfMonth(YearMonth.of(2025, 3)))
    val whole = HistoryLines.name(PartSpan.AllTime)
    for (one, other) <- Vector(Year2025 -> Year2025, month -> Year2025, whole -> Year2025) do
      val told = refusalOf(one, other)
      told should include(one.fileName)
      told should include(other.fileName)
      refusalOf(other, one) should include(one.fileName)
    // Only those that do are named.
    val year2023 = HistoryLines.name(PartSpan.OfYear(2023))
    (refusalOf(month, year2023, Year2025) should not).include(year2023.fileName)
  }

  "Files of two wikis or two versions" should "be refused by their names" in {
    val year2024 = HistoryLines.name(PartSpan.OfYear(2024))
    val others = Vector(
      year2024.copy(database = "xxwiki"),
      year2024.copy(version = HistoryVersion(YearMonth.of(2026, 10)))
    )
    for other <- others do
      val told = refusalOf(Year2025, other)
      told should include(Year2025.fileName)
      told should include(other.fileName)
  }

  "A month and another year" should "be read together" in temporary { folder =>
    val month = HistoryLines.name(PartSpan.OfMonth(YearMonth.of(2025, 3)))
    val parts = Vector(
      HistoryLines.part(folder, month)(edit(Page, day(3, 5))),
      HistoryLines.part(folder, 2024)()
    )
    times(EditIndex.read(parts, Vector(pages(March, Page))), Page, March) shouldBe
      Vector(day(3, 5))
  }

  "An edit" should "have its author, its change in size and what the wiki's tags say of it" in {
    val read = index(pages(March, Page))(
      edit(Page, day(3, 1), "delta" -> "70"),
      edit(Page, day(3, 2), "tags" -> "visualeditor,mw-reverted", "delta" -> "-20"),
      edit(Page, day(3, 3), "tags" -> "mw-undo"),
      edit(Page, day(3, 4), "tags" -> "mw-rollback"),
      edit(Page, day(3, 5), "tags" -> "mw-manual-revert"),
      edit(Page, day(3, 6), "hidden" -> "user", "delta" -> ""),
      edit(Page, day(3, 7), "user" -> "192.0.2.1", "userId" -> "", "anonymous" -> "true")
    )
    val edits = read.ofPages(Set(Page), March)(Page)
    edits.head shouldBe IndexedEdit(
      Some(UserTarget.Name(UserName("ExampleUser"))),
      Some(UserId(1001)),
      day(3, 1),
      Some(70),
      reverted = false,
      restores = false
    )
    edits(1).delta shouldBe Some(-20)
    edits.map(_.reverted) shouldBe Vector(false, true, false, false, false, false, false)
    edits.map(_.restores) shouldBe Vector(false, false, true, true, true, false, false)
    edits(5) shouldBe
      IndexedEdit(None, None, day(3, 6), None, reverted = false, restores = false)
    edits(6).user shouldBe Some(UserTarget.Ip("192.0.2.1"))
    edits(6).userId shouldBe None
  }

  "The beginning of a page" should "be the file's time for one begun before the period" in {
    val begun = Instant.parse("2020-02-03T04:05:06Z")
    val read = index(pages(March, Page))(
      edit(Page, day(3, 5), "pageBegun" -> HistoryLines.time(begun)),
      edit(Page, day(3, 6), "pageBegun" -> HistoryLines.time(begun))
    )
    read.begun(Set(Page), March) shouldBe Map(Page -> IndexedBegun(begun, None))
  }

  it should "come with the first edit of one begun inside it" in {
    val begun = "pageBegun" -> HistoryLines.time(day(3, 5))
    val read = index(pages(March, Page))(
      edit(Page, day(3, 5), begun, "parent" -> "", "user" -> "Founder"),
      edit(Page, day(3, 5), begun),
      edit(Page, day(3, 6), begun)
    )
    val first = read.ofPages(Set(Page), March)(Page).head
    first.user shouldBe Some(UserTarget.Name(UserName("Founder")))
    read.begun(Set(Page), March) shouldBe Map(Page -> IndexedBegun(day(3, 5), Some(first)))
  }

  it should "come without a first edit when the one without a parent is later, as an import's" in {
    val begun = "pageBegun" -> HistoryLines.time(day(3, 5))
    val read = index(pages(March, Page))(edit(Page, day(3, 6), begun, "parent" -> ""))
    read.begun(Set(Page), March) shouldBe Map(Page -> IndexedBegun(day(3, 5), None))
  }

  it should "come without a first edit when the oldest has a parent, as on a restored page" in {
    val begun = "pageBegun" -> HistoryLines.time(day(3, 5))
    val read = index(pages(March, Page))(edit(Page, day(3, 5), begun, "parent" -> "7001"))
    read.begun(Set(Page), March) shouldBe Map(Page -> IndexedBegun(day(3, 5), None))
  }

  it should "not be known when the file does not give it" in {
    val read = index(pages(March, Page))(edit(Page, day(3, 5), "pageBegun" -> ""))
    read.begun(Set(Page), March) shouldBe empty
  }

  it should "be told of a page with a tagged edit, with its first edit only when that is kept" in {
    val begun = "pageBegun" -> HistoryLines.time(day(3, 5))
    val read = index(tags(March, Tag))(
      edit(Page, day(3, 5), begun, "parent" -> ""),
      withTag(OtherPage, day(3, 5), begun, "parent" -> ""),
      // Saved in the second the page was begun in, and not its first.
      withTag(Page, day(3, 5), begun),
      withTag(Page, day(3, 6), begun)
    )
    read.size shouldBe 3
    val found = read.begun(Set(Page, OtherPage), March)
    found(Page) shouldBe IndexedBegun(day(3, 5), None)
    found(OtherPage).at shouldBe day(3, 5)
    found(OtherPage).first.map(_.at) shouldBe Some(day(3, 5))
    refusal(read.begun(Set(Page), MidMarch)) should include(Page.value.toString)
    refusal(read.ofPages(Set(Page), March)) should include(Page.value.toString)
  }

  "A tag" should "be found in any case, not in a longer one nor in a section's heading" in {
    val read = index(tags(March, Tag))(
      edit(Page, day(3, 1), "summary" -> "an example #exampleWEEK, more"),
      edit(Page, day(3, 2), "summary" -> "an example #ExampleWeek2025"),
      edit(Page, day(3, 3), "summary" -> "/* About #ExampleWeek */ an example"),
      edit(Page, day(3, 4), "summary" -> "an example ExampleWeek"),
      edit(Page, day(3, 5), "summary" -> "/* About */ #ExampleWeek"),
      edit(Page, day(3, 6), "summary" -> "")
    )
    taggedAt(read, March) shouldBe Vector(day(3, 1), day(3, 5))
    read.size shouldBe 2
  }

  it should "not be found in a hidden summary" in {
    val read = index(tags(March, Tag))(withTag(Page, day(3, 1), "hidden" -> "comment"))
    read.tagged(Tag, March) shouldBe empty
  }

  it should "give the page as the file has it, and its id alone when the file has no title" in {
    val read = index(tags(March, Tag))(
      withTag(Page, day(3, 1), "title" -> "Example_page", "namespace" -> "1"),
      withTag(OtherPage, day(3, 2), "title" -> "", "namespace" -> "")
    )
    read.tagged(Tag, March).map(tagged => (tagged.page, tagged.ns, tagged.title)) shouldBe Vector(
      (Page, Some(Namespace.Talk), Some(TitleText("Example page"))),
      (OtherPage, None, None)
    )
  }

  it should "be told apart from the tag of another activity" in {
    val read = index(tags(March, Tag), tags(Year, OtherTag))(
      edit(Page, day(3, 1), "summary" -> "#ExampleWeek #OtherWeek"),
      edit(Page, day(3, 2), "summary" -> "#OtherWeek"),
      edit(Page, day(5, 1), "summary" -> "#ExampleWeek"),
      edit(Page, day(5, 2), "summary" -> "#ExampleWeek #OtherWeek")
    )
    read.size shouldBe 3
    taggedAt(read, March) shouldBe Vector(day(3, 1))
    taggedAt(read, MidMarch) shouldBe empty
    taggedAt(read, Year, OtherTag) shouldBe Vector(day(3, 1), day(3, 2), day(5, 2))
  }

  it should "be found on a page that another activity lists" in {
    val read = index(pages(March, Page), tags(Year, Tag))(
      edit(Page, day(3, 1)),
      withTag(Page, day(3, 2)),
      withTag(Page, day(5, 2))
    )
    read.size shouldBe 3
    taggedAt(read, Year) shouldBe Vector(day(3, 2), day(5, 2))
  }

  it should "be refused when it was not wanted for the period" in {
    val read = index(tags(MidMarch, Tag), tags(May, OtherTag))(withTag(Page, day(3, 12)))
    refusal(read.tagged(OtherTag, MidMarch)) should include(OtherTag.text)
    refusal(read.tagged(Tag, March)) should include(Tag.text)
  }
