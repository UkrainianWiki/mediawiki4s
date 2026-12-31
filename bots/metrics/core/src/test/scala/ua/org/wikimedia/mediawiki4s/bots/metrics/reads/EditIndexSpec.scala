package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.nio.file.Files
import java.time.{Instant, YearMonth}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.HistoryLines
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Hashtag, Period}
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.history.{
  HistoryPart,
  HistorySite,
  HistoryVersion,
  PartName,
  PartSpan
}
import ua.org.wikimedia.mediawiki4s.id.{PageId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, TitleText}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** What an index answers, however `picked` comes by it. */
abstract class EditIndexBehaviours extends AnyFlatSpec with Matchers:

  /** The index of what `parts` have of `wanted`. */
  private[metrics] def picked(parts: Vector[HistoryPart], wanted: Vector[Wanted]): EditIndex

  private val Tag = Hashtag.of("#ExampleWeek").get
  private val OtherTag = Hashtag.of("#OtherWeek").get

  private val Page = PageId(101)
  private val OtherPage = PageId(102)

  /** The changes that make an edit one deleted with its page since. */
  private val Gone = Vector("pageDeleted" -> "true", "deletedWithPage" -> "true")

  /** The changes that leave a page without a title of the files' version. */
  private val Untitled = Vector("title" -> "", "namespace" -> "")

  private def day(month: Int, day: Int, hour: Int = 0): Instant =
    Instant.parse(f"2025-$month%02d-$day%02dT$hour%02d:00:00Z")

  private val March = Period(day(3, 1), day(4, 1))
  private val MidMarch = Period(day(3, 10), day(3, 20))
  private val May = Period(day(5, 1), day(6, 1))
  private val Year = Period(day(1, 1), Instant.parse("2026-01-01T00:00:00Z"))

  private def pages(period: Period, pages: PageId*): Wanted =
    Wanted(period, pages.toSet, Set.empty, Set.empty)
  private def tags(period: Period, tags: Hashtag*): Wanted =
    Wanted(period, Set.empty, tags.toSet, Set.empty)

  /** An edit of `page` at `at` with the tag in its summary. */
  private def withTag(page: PageId, at: Instant, changes: (String, String)*): Array[Byte] =
    edit(page, at, ("summary" -> "an example #ExampleWeek") +: changes*)

  private def edit(page: PageId, at: Instant, changes: (String, String)*): Array[Byte] =
    HistoryLines.edit(page.value, at, changes*)

  /** What an index of one file of 2025 with `lines` keeps for `wanted`. */
  private def index(wanted: Wanted*)(lines: Array[Byte]*): EditIndex =
    temporary { folder =>
      picked(Vector(HistoryLines.part(folder, 2025)(lines*)), wanted.toVector)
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
    val read = index(pages(March, Page), Wanted(MidMarch, Set(Page), Set(Tag), Set.empty))(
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
    val read =
      picked(Vector(newer, older), Vector(Wanted(period, Set(Page), Set(Tag), Set.empty)))
    times(read, Page, period) shouldBe Vector(from.plusSeconds(1), day(1, 5))
    taggedAt(read, period) shouldBe Vector(from.plusSeconds(1), day(1, 5))
  }

  it should "be read without opening a file of another time" in temporary { folder =>
    val older = HistoryLines.part(folder, 2024)(edit(Page, day(3, 5)))
    Files.delete(HistorySite.place(folder, older.name))
    val part = HistoryLines.part(folder, 2025)(edit(Page, day(3, 5)))
    val read = picked(Vector(older, part), Vector(pages(March, Page)))
    times(read, Page, March) shouldBe Vector(day(3, 5))
  }

  "An index of nothing wanted" should "read no file and keep nothing" in temporary { folder =>
    val part = HistoryLines.part(folder, 2025)(edit(Page, day(3, 5)))
    Files.delete(HistorySite.place(folder, part.name))
    picked(Vector(part), Vector.empty).size shouldBe 0
  }

  /** What the refusal of files with the names `parts` says; none of them is there to be opened. */
  private def refusalOf(parts: PartName*): String = temporary { folder =>
    val gone = parts.toVector.map { name =>
      val part = HistoryLines.part(folder, name)()
      Files.delete(HistorySite.place(folder, name))
      part
    }
    refusal(picked(gone, Vector(pages(March, Page))))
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
    times(picked(parts, Vector(pages(March, Page))), Page, March) shouldBe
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

  private val User = UserId(1001)
  private val OtherUser = UserId(1002)

  private def accounts(period: Period, accounts: UserId*): Wanted =
    Wanted(period, Set.empty, Set.empty, accounts.toSet)

  private def by(user: UserId) = "userId" -> user.value.toString

  private val Scans = Namespace(250)
  private val Work = "Example.djvu"
  private def works(titles: String*) = WantedWorks(WorksRead(Scans, titles.toSet), all = false)
  private val AllWorks = WantedWorks(WorksRead(Scans, Set.empty), all = true)

  private def scanned(period: Period, of: WantedWorks, users: UserId*): Wanted =
    accounts(period, users*).copy(works = Some(of))

  /** An edit by `user` that leaves a scanned page at `level`. */
  private def leveled(
      page: PageId,
      at: Instant,
      user: UserId,
      level: Int,
      more: (String, String)*
  ) =
    val tags = "tags" -> s"proofreadpage-quality$level,visualeditor"
    scan(page, at, user, (tags +: more)*)

  private def scan(page: PageId, at: Instant, user: UserId, more: (String, String)*) =
    val on = Seq("namespace" -> "250", "title" -> s"$Work/${page.value.toString}", by(user))
    edit(page, at, (on ++ more)*)

  /** The first edit of a page. */
  private val First = "parent" -> ""

  private def raised(read: EditIndex, period: Period, users: UserId*): ProofreadRead =
    read.proofread(works(Work), users.toSet, period)

  "The pages proofread" should "each count once, however often the page is raised" in {
    val read = index(scanned(March, works(Work)))(
      leveled(Page, day(3, 2), User, 3, First),
      leveled(Page, day(3, 3), User, 1),
      leveled(Page, day(3, 4), User, 3),
      leveled(OtherPage, day(3, 5), User, 1, First),
      leveled(OtherPage, day(3, 6), OtherUser, 3)
    )
    raised(read, March, User) shouldBe ProofreadRead(Set(Page), Set.empty, 0, Set.empty, Set.empty)
    raised(read, March, User, OtherUser).proofread shouldBe Set(Page, OtherPage)
    raised(read, March) shouldBe ProofreadRead(Set.empty, Set.empty, 0, Set.empty, Set.empty)
  }

  it should "be those of whoever raised them, also after another and lowered in between" in {
    val read = index(scanned(March, works(Work)))(
      leveled(Page, day(3, 2), OtherUser, 3, First),
      leveled(Page, day(3, 3), OtherUser, 1),
      leveled(Page, day(3, 4), User, 3),
      leveled(OtherPage, day(3, 5), OtherUser, 3, First),
      leveled(OtherPage, day(3, 6), User, 3)
    )
    withClue("the level saved again raises nothing: ") {
      raised(read, March, User).proofread shouldBe Set(Page)
    }
  }

  it should "take the level before from the days before the period, without counting these" in {
    val read = index(scanned(March, works(Work)))(
      leveled(Page, day(1, 2), OtherUser, 3, First),
      leveled(OtherPage, day(1, 3), User, 1, First),
      leveled(PageId(103), day(1, 4), User, 3, First),
      leveled(Page, day(3, 3), User, 3),
      leveled(OtherPage, day(3, 4), User, 3),
      leveled(PageId(104), March.until, User, 3, First)
    )
    raised(read, March, User) shouldBe ProofreadRead(
      Set(OtherPage),
      Set.empty,
      0,
      Set.empty,
      Set.empty
    )
  }

  it should "take the level before from the file of an earlier year too" in {
    val read = temporary { folder =>
      val before = leveled(Page, Instant.parse("2024-05-01T00:00:00Z"), OtherUser, 3, First)
      val parts = Vector(
        HistoryLines.part(folder, 2024)(before),
        HistoryLines.part(folder, 2025)(leveled(Page, day(3, 3), User, 3))
      )
      picked(parts, Vector(scanned(March, works(Work))))
    }
    raised(read, March, User) shouldBe ProofreadRead(Set.empty, Set.empty, 0, Set.empty, Set.empty)
  }

  it should "tell the pages whose earlier edits show no level" in {
    val read = index(scanned(March, works(Work)))(
      scan(Page, day(1, 2), OtherUser, First),
      leveled(Page, day(3, 3), User, 3),
      leveled(OtherPage, day(3, 4), User, 4)
    )
    raised(read, March, User) shouldBe ProofreadRead(
      Set(Page),
      Set.empty,
      1,
      Set(OtherPage),
      Set.empty
    )
  }

  it should "tell a page that its first edit leaves validated with those of no level known" in {
    val read = index(scanned(March, works(Work)))(
      leveled(Page, day(3, 2), User, 4, First),
      leveled(OtherPage, day(3, 3), User, 4, First),
      leveled(OtherPage, day(3, 4), User, 1),
      leveled(OtherPage, day(3, 5), User, 4)
    )
    raised(read, March, User) shouldBe ProofreadRead(
      Set.empty,
      Set(OtherPage),
      0,
      Set(Page),
      Set.empty
    )
  }

  it should "be apart from those validated, which had another level before" in {
    val read = index(scanned(March, works(Work)))(
      leveled(Page, day(3, 2), User, 3, First),
      leveled(Page, day(3, 3), OtherUser, 4),
      leveled(Page, day(3, 4), User, 4),
      leveled(Page, day(3, 5), User, 3)
    )
    raised(read, March, User) shouldBe ProofreadRead(Set(Page), Set.empty, 0, Set.empty, Set.empty)
    raised(read, March, OtherUser) shouldBe ProofreadRead(
      Set.empty,
      Set(Page),
      0,
      Set.empty,
      Set.empty
    )
  }

  it should "hold a level whose author is hidden, and the highest of two marks" in {
    val two = "tags" -> "proofreadpage-quality1,proofreadpage-quality3"
    val read = index(scanned(March, works(Work)))(
      leveled(Page, day(3, 2), User, 3, First, "userId" -> "", "hidden" -> "user"),
      leveled(Page, day(3, 3), User, 3),
      scan(OtherPage, day(3, 4), User, First, two)
    )
    raised(read, March, User).proofread shouldBe Set(OtherPage)
  }

  it should "be those of the works asked, by the title up to its last slash" in {
    val read = index(scanned(March, works(Work, "Single.jpg", "A/B.djvu")))(
      leveled(Page, day(3, 2), User, 3, First),
      leveled(OtherPage, day(3, 3), User, 3, First, "title" -> "Other.djvu/1"),
      leveled(PageId(103), day(3, 4), User, 3, First, "title" -> "Single.jpg"),
      leveled(PageId(104), day(3, 5), User, 3, First, "title" -> "A/B.djvu/7"),
      leveled(PageId(105), day(3, 6), User, 3, First, "namespace" -> "0")
    )
    raised(read, March, User).proofread shouldBe Set(Page)
    read.proofread(works("Single.jpg", "A/B.djvu"), Set(User), March).proofread shouldBe
      Set(PageId(103), PageId(104))
    refusal(read.proofread(works("Other.djvu"), Set(User), March)) should include("a work")
    refusal(read.proofread(AllWorks, Set(User), March)) should include("a work")
    refusal(raised(read, May, User)) should include("a work")
  }

  it should "be of any work when all are wanted" in {
    val read = index(scanned(March, AllWorks))(
      leveled(Page, day(3, 2), User, 3, First),
      leveled(OtherPage, day(3, 3), User, 3, First, "title" -> "Other.djvu/1")
    )
    read.proofread(AllWorks, Set(User), March).proofread shouldBe Set(Page, OtherPage)
    raised(read, March, User).proofread shouldBe Set(Page)
  }

  "Who edited a work" should "be told of the accounts wanted, by any edit of its pages" in {
    val read = index(scanned(March, works(Work), User, OtherUser))(
      scan(Page, day(2, 2), OtherUser, First),
      scan(Page, day(3, 2), User),
      edit(OtherPage, day(3, 3), by(OtherUser))
    )
    read.editorsOf(works(Work), Set(User, OtherUser), March) shouldBe
      WorksEditors(Set(User), Set.empty)
    refusal(read.editorsOf(works(Work), Set(UserId(1003)), March)) should include("the account")
    refusal(read.editorsOf(works("Other.djvu"), Set(User), March)) should include("a work")
  }

  it should "tell apart whose only pages were deleted since, by the titles of these" in {
    val third = UserId(1003)
    val read = index(scanned(March, works(Work), User, OtherUser, third))(
      scan(Page, day(2, 2), third, Gone*),
      scan(Page, day(3, 2), User, Gone*),
      scan(Page, day(3, 3), OtherUser, Gone*),
      scan(PageId(103), day(3, 4), third, (Gone :+ "title" -> "Other.djvu/1")*),
      scan(PageId(104), day(3, 5), third, (Gone ++ Untitled)*),
      scan(OtherPage, day(3, 6), OtherUser)
    )
    read.editorsOf(works(Work), Set(User, OtherUser, third), March) shouldBe
      WorksEditors(Set(OtherUser), Set(User))
  }

  it should "know a deleted page by its title of then where the files have no other" in {
    val before = Untitled ++ Vector("titleThen" -> s"$Work/7", "namespaceThen" -> "250")
    val read = index(scanned(March, works(Work), User))(
      scan(Page, day(3, 2), User, (Gone ++ before)*)
    )
    read.editorsOf(works(Work), Set(User), March) shouldBe WorksEditors(Set.empty, Set(User))
  }

  it should "be told from files whose old deleted edits have no page id" in {
    val nameless = Gone ++ Untitled :+ "page" -> ""
    val read = index(scanned(March, works(Work), User, OtherUser))(
      scan(Page, day(1, 2), User, nameless*),
      scan(Page, day(3, 2), OtherUser, nameless*),
      scan(Page, day(3, 3), OtherUser, nameless*),
      scan(Page, day(3, 4), OtherUser, Gone*),
      leveled(Page, day(3, 5), User, 3, First)
    )
    raised(read, March, User).proofread shouldBe Set(Page)
    read.pagesEditedBy(Set(User, OtherUser), March) shouldBe
      Map(User -> EditedPages(1, 0), OtherUser -> EditedPages(0, 2))
  }

  it should "not have the levels of pages deleted since" in {
    val read = index(scanned(March, works(Work)))(
      leveled(Page, day(3, 2), User, 3, Gone*),
      leveled(OtherPage, day(3, 3), OtherUser, 3, Gone*),
      leveled(OtherPage, day(3, 4), User, 3, First)
    )
    raised(read, March, User) shouldBe ProofreadRead(
      Set(OtherPage),
      Set.empty,
      0,
      Set.empty,
      Set.empty
    )
  }

  "The pages left at problematic" should "be those that an account brought there" in {
    val third = PageId(103)
    val read = index(scanned(March, works(Work)))(
      leveled(third, day(1, 2), OtherUser, 2, First),
      leveled(PageId(104), day(1, 3), User, 2, First),
      leveled(Page, day(3, 2), User, 2, First),
      leveled(OtherPage, day(3, 3), OtherUser, 3, First),
      leveled(OtherPage, day(3, 4), User, 2),
      leveled(Page, day(3, 5), OtherUser, 2),
      scan(Page, day(3, 6), OtherUser),
      leveled(third, day(3, 7), User, 2),
      leveled(PageId(105), day(3, 8), User, 2, First, "title" -> "Other.djvu/1")
    )
    withClue("saved again at the same level by another, or there before the period: ") {
      raised(read, March, User).problematic shouldBe Set(Page, OtherPage)
      raised(read, March, OtherUser).problematic shouldBe Set.empty
    }
  }

  they should "be those still there at the period's end, whoever moved them" in {
    val hidden = Seq("userId" -> "", "hidden" -> "user")
    val read = index(scanned(March, works(Work)), scanned(Year, works(Work)))(
      leveled(Page, day(3, 2), User, 2, First),
      leveled(Page, day(3, 3), User, 3),
      leveled(OtherPage, day(3, 4), User, 2, First),
      leveled(OtherPage, day(3, 5), OtherUser, 3),
      leveled(PageId(103), day(3, 6), User, 2, First),
      leveled(PageId(103), day(3, 7), OtherUser, 3),
      leveled(PageId(103), day(3, 8), User, 2, hidden*),
      leveled(PageId(104), day(3, 9), User, 2, First),
      leveled(PageId(105), day(3, 10), User, 2, First),
      leveled(PageId(104), March.until, OtherUser, 3),
      leveled(PageId(105), day(5, 2), OtherUser, 1)
    )
    val march = raised(read, March, User)
    march.problematic shouldBe Set(PageId(103), PageId(104), PageId(105))
    march.proofread shouldBe Set(Page)
    raised(read, Year, User).problematic shouldBe Set(PageId(103))
    withClue("a time inside a wanted one: ") {
      raised(read, Period(day(3, 1), day(3, 5)), User).problematic shouldBe Set(OtherPage)
    }
  }

  they should "be told by the time that an earlier file's levels leave, and by later edits" in {
    val read = temporary { folder =>
      val before = leveled(Page, Instant.parse("2024-12-30T00:00:00Z"), User, 2, First)
      val winter = Period(Instant.parse("2024-12-01T00:00:00Z"), day(1, 1))
      val parts = Vector(
        HistoryLines.part(folder, 2024)(before),
        HistoryLines.part(folder, 2025)(leveled(Page, day(1, 3), User, 3))
      )
      picked(parts, Vector(scanned(winter, works(Work)), scanned(Year, works(Work)))) -> winter
    }
    read match
      case (index, winter) =>
        raised(index, winter, User).problematic shouldBe Set(Page)
        raised(index, Year, User).problematic shouldBe Set.empty
        raised(index, Year, User).proofread shouldBe Set(Page)
  }

  "The pages that an account edited" should "be those of its period, once, in any namespace" in {
    val read = index(accounts(March, User, OtherUser), accounts(MidMarch, User))(
      edit(Page, March.from.minusSeconds(1), by(OtherUser)),
      edit(Page, March.from, by(User)),
      edit(Page, day(3, 12), by(User)),
      edit(OtherPage, day(3, 25), by(User), "namespace" -> "3"),
      edit(PageId(103), day(3, 26), by(UserId(1003))),
      edit(PageId(104), day(3, 27), "userId" -> "", "hidden" -> "user"),
      edit(Page, March.until, by(OtherUser))
    )
    read.pagesEditedBy(Set(User, OtherUser), March) shouldBe
      Map(User -> EditedPages(2, 0), OtherUser -> EditedPages.Nothing)
    read.pagesEditedBy(Set(User), MidMarch) shouldBe Map(User -> EditedPages(1, 0))
    withClue("none of the edits themselves is kept: ")(read.size shouldBe 0)
  }

  it should "tell those deleted since apart, but where an edit of the account stands" in {
    val read = index(accounts(March, User, OtherUser), accounts(MidMarch, User))(
      edit(Page, day(3, 5), (by(User) +: Gone)*),
      edit(Page, day(3, 6), by(User)),
      edit(OtherPage, day(3, 7), (by(User) +: Gone)*),
      edit(OtherPage, day(3, 12), (by(User) +: Gone)*),
      edit(OtherPage, day(3, 13), (Gone :+ "userId" -> "" :+ "hidden" -> "user")*),
      edit(OtherPage, March.until, (by(OtherUser) +: Gone)*)
    )
    read.pagesEditedBy(Set(User, OtherUser), March) shouldBe
      Map(User -> EditedPages(1, 1), OtherUser -> EditedPages.Nothing)
    read.pagesEditedBy(Set(User), MidMarch) shouldBe Map(User -> EditedPages(0, 1))
  }

  it should "be all that is known of the edits deleted since" in {
    val read = index(pages(March, Page), tags(March, Tag))(
      withTag(Page, day(3, 5), Gone*),
      edit(Page, day(3, 6), Gone*)
    )
    times(read, Page, March) shouldBe empty
    read.begun(Set(Page), March) shouldBe empty
    taggedAt(read, March) shouldBe empty
  }

  it should "be refused for an account or a period that was not wanted" in {
    val read = index(accounts(March, User), accounts(May, OtherUser))(
      edit(Page, day(3, 12), by(User))
    )
    refusal(read.pagesEditedBy(Set(User, OtherUser), March)) should include("the account 1002")
    refusal(read.pagesEditedBy(Set(User), MidMarch)) should include("the account 1001")
  }

  "Who edited" should "be told of a period from its first instant to its end, in any namespace" in {
    val ids = (1 to 5).map(n => UserId(1010L + n))
    val read = index(Wanted.editorsIn(March))(
      edit(Page, March.from.minusSeconds(1), by(ids(0))),
      edit(Page, March.from, by(ids(1))),
      edit(OtherPage, day(3, 5), by(ids(2)), "namespace" -> "3"),
      edit(Page, day(3, 6), by(ids(2))),
      edit(Page, March.until.minusSeconds(1), by(ids(3))),
      edit(Page, March.until, by(ids(4)))
    )
    read.editorsIn(March) shouldBe Set(ids(1), ids(2), ids(3))
    withClue("none of the edits is kept: ")(read.size shouldBe 0)
  }

  it should "not have one whose only edit there was deleted since, or whose name is hidden" in {
    // Somebody named, so that the deleted edits are read too.
    val read = index(Wanted.editorsIn(March), accounts(March, User))(
      edit(Page, day(3, 5), (by(User) +: Gone)*),
      edit(Page, day(3, 6), "userId" -> "", "hidden" -> "user"),
      edit(Page, day(3, 7), by(OtherUser))
    )
    read.editorsIn(March) shouldBe Set(OtherUser)
  }

  it should "be told of each of two periods that overlap" in {
    val read = index(Wanted.editorsIn(March), Wanted.editorsIn(MidMarch), Wanted.editorsIn(May))(
      edit(Page, day(3, 5), by(User)),
      edit(Page, day(3, 12), by(OtherUser))
    )
    read.editorsIn(March) shouldBe Set(User, OtherUser)
    read.editorsIn(MidMarch) shouldBe Set(OtherUser)
    read.editorsIn(May) shouldBe empty
  }

  it should "be refused for a period that was not wanted, or not for this" in {
    val read = index(Wanted.editorsIn(March), accounts(May, User))(edit(Page, day(3, 12), by(User)))
    for period <- Vector(MidMarch, May) do
      read.tellsEditors(period) shouldBe false
      refusal(read.editorsIn(period)) should include("who edited was not wanted")
    read.tellsEditors(March) shouldBe true
  }

/** An index as the files give it. */
class EditIndexSpec extends EditIndexBehaviours:

  private[metrics] def picked(parts: Vector[HistoryPart], wanted: Vector[Wanted]): EditIndex =
    EditIndex.read(parts, wanted)

/** An index that was kept and read back: it answers and refuses all that the other does. */
class EditIndexKeptSpec extends EditIndexBehaviours:

  private[metrics] def picked(parts: Vector[HistoryPart], wanted: Vector[Wanted]): EditIndex =
    KeptEditsSpec.readBack(EditIndex.read(parts, wanted), wanted)
