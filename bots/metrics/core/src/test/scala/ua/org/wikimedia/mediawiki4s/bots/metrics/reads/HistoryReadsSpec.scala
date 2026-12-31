package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.io.IOException
import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Hashtag, Period}
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Call, Example, FakeReads, HistoryLines}
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title, TitleText}

class HistoryReadsSpec extends AnyFlatSpec with Matchers:

  import Example.*

  private val Tag = Hashtag.of("#ExampleWeek").get
  private val WithTag = "summary" -> "an example #ExampleWeek"
  private val Later = Inside.plusSeconds(60)

  private def line(page: Int, at: Instant, changes: (String, String)*): Array[Byte] =
    HistoryLines.edit(page.toLong, at, changes*)

  private def by(name: String, id: Long) = Seq("user" -> name, "userId" -> id.toString)

  private def begunAt(at: Instant) = "pageBegun" -> HistoryLines.time(at)

  /** The index of one file of 2025 with `lines`, for an activity that lists `pages` and has the
    * tag.
    */
  private def index(pages: Int*)(lines: Array[Byte]*): EditIndex = temporary { folder =>
    val wanted = Wanted(Dates, pages.map(PageId(_)).toSet, Set(Tag), Set.empty)
    EditIndex.read(Vector(HistoryLines.part(folder, 2025)(lines*)), Vector(wanted))
  }

  /** An index that wants nothing, so each question to it fails. */
  private val Unasked = EditIndex.read(Vector.empty, Vector.empty)

  private def reads(under: Wikis, index: EditIndex, covered: Instant = After): HistoryReads =
    HistoryReads(under, Map(Wikipedia -> index), covered)

  private val Old = facts(1, "Old", "Founder", Before)
  private val New = facts(2, "New", "Founder", Inside)

  private def existing(all: ArticleFacts*) =
    all.map(facts => (Wikipedia, facts.page.title) -> facts).toMap

  private def account(id: Long, name: String) =
    (Wikipedia, name) -> AccountFacts(UserId(id), name, Some(Before), bot = false)

  private def refs(facts: ArticleFacts*): Vector[PageFacts] = facts.map(_.page).toVector

  "The files" should "be used for a wiki with an index, up to the last second they cover" in {
    val from = reads(FakeReads(), Unasked)
    from.usedFor(Wikipedia, Dates) shouldBe true
    from.usedFor(Wikipedia, Dates.copy(until = After.plusSeconds(1))) shouldBe false
    from.usedFor(Quotes, Dates) shouldBe false
  }

  it should "be asked nothing of an activity that ends after them, nor of another wiki" in {
    def answers(wikis: Wikis, wiki: String) =
      val on = wikis(wiki)
      (
        on.begun(refs(Old, New), Dates),
        on.edits(refs(Old), Dates),
        on.allTagged(Tag, Dates)
      )
    def under = FakeReads(
      pages = existing(Old, New),
      history = Map((Wikipedia, Old.page.title) -> Vector(edit("OtherUser", 5)))
    )
    for (wiki, covered) <- Vector(Wikipedia -> After.minusSeconds(1), Quotes -> After) do
      val (asked, alone) = (under, under)
      answers(reads(asked, Unasked, covered), wiki) shouldBe
        answers(alone, wiki)
      asked.calls shouldBe alone.calls
      asked.calls should not be empty
  }

  "What the files do not know" should "be asked of the wiki as it is" in {
    val under = FakeReads(
      categories = Map((Wikipedia, "Example") -> CategoryRead(Vector.empty, 2)),
      pages = existing(Old),
      users = Map(account(7, "ExampleUser")),
      registrations = Map("ExampleUser" -> Before)
    )
    val from = reads(under, Unasked)
    val on = from(Wikipedia)
    on.category("Example").subcategories shouldBe 2
    on.template("Example") shouldBe empty
    on.linkedUsers("Example") shouldBe empty
    on.pages(Vector(Old.page.title)).found shouldBe refs(Old)
    on.creators(refs(Old)) shouldBe Map(PageId(1) -> Actor.Account("Founder"))
    on.files("Example", withAuthor = true) shouldBe empty
    on.accounts(Vector("ExampleUser")).keySet shouldBe Set("ExampleUser")
    on.accountsById(Vector(UserId(7))).keySet shouldBe Set(UserId(7))
    on.editedIn(Set("ExampleUser"), Dates) shouldBe empty
    on.namesAtOnce shouldBe 50
    on.tagged("ExampleUser", Tag, Dates) shouldBe empty
    from.registeredGlobally("ExampleUser") shouldBe Some(Before)
    from.editedAnywhereBefore("ExampleUser", First) shouldBe None
    from.hashtagTool(Wikipedia, Tag, Dates) shouldBe ToolRead(Map.empty)
    under.calls.size shouldBe 13
  }

  /** An index of who edited in the activity's days, whoever they are. */
  private def editors(lines: Array[Byte]*): EditIndex = temporary { folder =>
    EditIndex.read(
      Vector(HistoryLines.part(folder, 2025)(lines*)),
      Vector(Wanted.editorsIn(Dates))
    )
  }

  "Who edited" should "be told by the files, by the accounts' ids" in {
    val under = FakeReads(
      users = Map(account(7, "Renamed"), account(8, "OtherUser"), account(9, "Idle")),
      // What the wiki would say: that it is not asked shows by the answer.
      activity =
        Map((Wikipedia, "Idle") -> Vector(Inside), (Wikipedia, "Unknown") -> Vector(Inside))
    )
    val from = reads(
      under,
      editors(line(1, Inside, by("Earlier name", 7)*), line(2, Later, by("OtherUser", 8)*))
    )
    from.tellsEditors(Wikipedia, Dates) shouldBe true
    val people = Set("Renamed", "OtherUser", "Idle")
    from(Wikipedia).editedIn(people, Dates) shouldBe Set("Renamed", "OtherUser")
    from(Wikipedia).editedIn(people, Dates) shouldBe Set("Renamed", "OtherUser")
    under.calls shouldBe Vector(Call.Accounts(Wikipedia, people.toVector.sorted))
    withClue("one without a known id is asked of the wiki: ") {
      from(Wikipedia).editedIn(people + "Unknown", Dates) shouldBe
        Set("Renamed", "OtherUser", "Unknown")
      under.calls.drop(1) shouldBe Vector(
        Call.Accounts(Wikipedia, Vector("Unknown")),
        Call.EditedIn(Wikipedia, Vector("Unknown"), Dates)
      )
    }
  }

  it should "be asked of the wiki for a period not wanted, or not covered to its end" in {
    val live = Map((Wikipedia, "Renamed") -> Vector(Inside))
    def asked(period: Period, covered: Instant) =
      val under = FakeReads(users = Map(account(7, "Renamed")), activity = live)
      val from = reads(under, editors(), covered)
      from.tellsEditors(Wikipedia, period) shouldBe false
      from(Wikipedia).editedIn(Set("Renamed"), period) shouldBe Set("Renamed")
      under.calls shouldBe Vector(Call.EditedIn(Wikipedia, Vector("Renamed"), period))
    asked(Dates.copy(from = Dates.from.plusSeconds(1)), After)
    asked(Dates, After.minusSeconds(1))
  }

  "The edits of pages" should "come from the files, with the accounts' names of today" in {
    val under = FakeReads(
      pages = existing(Old, New),
      users = Map(account(7, "Renamed"), account(8, "OtherUser"))
    )
    val from = reads(
      under,
      index(1, 2)(
        line(1, Inside, by("Earlier name", 7) :+ "delta" -> "70"*),
        line(1, Later, by("Unknown", 9) ++ Seq("delta" -> "-5", "tags" -> "mw-reverted")*),
        line(2, Later, by("OtherUser", 8) ++ Seq("delta" -> "3", "tags" -> "mw-undo")*),
        line(2, Later, "user" -> "192.0.2.1", "userId" -> "", "anonymous" -> "true"),
        line(2, Later, "user" -> "~2025-1", "userId" -> "10", "temporary" -> "true"),
        line(2, Later, "hidden" -> "user"),
        line(2, Later, "user" -> "yy>Imported", "userId" -> "")
      )
    )
    val edits = from(Wikipedia).edits(refs(Old, New), Dates)
    edits(PageId(1)) shouldBe Vector(
      edit("Renamed", 70),
      edit("Unknown", -5, Later, reverted = true)
    )
    edits(PageId(2)).head shouldBe edit("OtherUser", 3, Later, restores = true)
    edits(PageId(2)).map(_.actor).tail shouldBe
      Vector(Actor.Ip, Actor.Temporary, Actor.Hidden, Actor.Account("yy>Imported"))
    // All the accounts at once, and only accounts.
    under.calls.map {
      case Call.AccountsById(_, ids) => ids.toSet
      case other                     => fail(s"asked $other")
    } shouldBe Vector(Set(7, 9, 8).map(id => UserId(id.toLong)))
    from.articlesAskedOfWiki shouldBe 0
  }

  it should "be asked of the wiki as a whole where one lacks its change in size" in {
    val under = FakeReads(
      pages = existing(Old, New),
      history = Map((Wikipedia, Old.page.title) -> Vector(edit("A", 1), edit("B", 2, Later)))
    )
    val from = reads(
      under,
      index(1, 2)(
        line(1, Inside, "delta" -> "100"),
        line(2, Inside, "delta" -> "4"),
        line(1, Later, "delta" -> "")
      )
    )
    val edits = from(Wikipedia).edits(refs(Old, New), Dates)
    edits(PageId(1)) shouldBe Vector(edit("A", 1), edit("B", 2, Later))
    edits(PageId(2)).map(_.delta) shouldBe Vector(4)
    under.calls.collect { case Call.Edits(_, pages, _) => pages } shouldBe Vector(
      Vector(PageId(1))
    )
    from.articlesAskedOfWiki shouldBe 1
  }

  it should "be asked of the wiki, in one call, for pages that the files have none of" in {
    val third = facts(3, "Third", "Founder", Before)
    val under = FakeReads(
      pages = existing(Old, New, third),
      history = Map((Wikipedia, third.page.title) -> Vector(edit("A", 1)))
    )
    val from = reads(under, index(1, 2, 3)(line(2, Inside)))
    val edits = from(Wikipedia).edits(refs(Old, New, third), Dates)
    edits(PageId(1)) shouldBe empty
    edits(PageId(3)) shouldBe Vector(edit("A", 1))
    under.calls.collect { case Call.Edits(_, pages, _) => pages } shouldBe
      Vector(Vector(PageId(1), PageId(3)))
    from.articlesAskedOfWiki shouldBe 0
  }

  "The beginnings of pages" should "come from the files, the others from the wiki at once" in {
    val third = facts(3, "Third", "Founder", Before)
    val fourth = facts(4, "Fourth", "Founder", First)
    val under =
      FakeReads(pages = existing(Old, New, third, fourth), users = Map(account(7, "Renamed")))
    val from = reads(
      under,
      index(1, 2, 3, 4)(
        line(1, Inside, begunAt(Before)),
        line(2, Inside, by("Earlier name", 7) ++ Seq(begunAt(Inside), "parent" -> "")*)
      )
    )
    from(Wikipedia).begun(refs(Old, New, third, fourth), Dates) shouldBe Map(
      PageId(1) -> Begun(Before, None),
      PageId(2) -> Begun(Inside, Some(Actor.Account("Renamed"))),
      PageId(3) -> Begun(Before, Some(Actor.Account("Founder"))),
      PageId(4) -> Begun(First, Some(Actor.Account("Founder")))
    )
    under.calls.collect { case Call.Begun(_, pages, _) => pages } shouldBe
      Vector(Vector(PageId(3), PageId(4)))
  }

  "Edits with a hashtag that the files do not cover" should "be those of the reads below" in {
    val known = Some(AllTagged(Vector.empty, Vector(GonePage(PageId(8), None))))
    val under = FakeReads(everyTagged = known)
    reads(under, Unasked, After.minusSeconds(1))(Wikipedia).allTagged(Tag, Dates) shouldBe known
    reads(under, Unasked, After)(Quotes).allTagged(Tag, Dates) shouldBe known
  }

  "Every edit with a hashtag" should "come with its page as it is today, looked up once" in {
    val draft = Old.copy(page = Old.page.copy(ns = Namespace.User, title = PageTitle("User:A/Old")))
    val under = FakeReads(pages = existing(draft, New), users = Map(account(7, "Renamed")))
    val from = reads(
      under,
      index()(
        line(1, Inside, by("Earlier name", 7) ++ Seq(WithTag, "title" -> "Old")*),
        line(5, Inside, WithTag, "title" -> "Gone_page", "namespace" -> "0"),
        line(2, Inside, "title" -> "New"),
        line(2, Later, "user" -> "192.0.2.1", "userId" -> "", "anonymous" -> "true", WithTag),
        line(6, Later, WithTag, "title" -> "", "namespace" -> ""),
        line(5, Later, WithTag),
        // Imported, with the other wiki's prefix and in the old way without; no page of theirs is told.
        line(7, Later, "user" -> "yy>Imported", "userId" -> "", WithTag),
        line(8, Later, "user" -> "Imported", "userId" -> "", "anonymous" -> "true", WithTag)
      )
    )
    val on = from(Wikipedia)
    val all = on.allTagged(Tag, Dates)
    all.map(_.edits) shouldBe Some(
      Vector(
        Actor.Account("Renamed") -> TaggedEdit(
          Some(PageId(1)),
          PageRef(Namespace.User, PageTitle("User:A/Old")),
          RevisionId(7002),
          Inside,
          reverted = false,
          restores = false
        ),
        Actor.Ip -> TaggedEdit(
          Some(PageId(2)),
          PageRef(Namespace.Main, PageTitle("New")),
          RevisionId(7002),
          Later,
          reverted = false,
          restores = false
        )
      )
    )
    all.map(_.gone) shouldBe Some(
      Vector(
        GonePage(PageId(5), Some(Title(Namespace.Main, TitleText("Gone page")))),
        GonePage(PageId(6), None)
      )
    )
    // Neither what was found nor what is gone is looked up again, by whatever part of the layer.
    from(Wikipedia).pagesById(Vector(2, 5, 1).map(PageId(_))) shouldBe
      PagesRead(refs(New, draft), 1)
    under.calls.collect { case Call.PagesById(_, ids) => ids } shouldBe
      Vector(Vector(1, 5, 2, 6).map(PageId(_)))
    from(Wikipedia).pagesById(Vector(1, 9).map(PageId(_))) shouldBe PagesRead(refs(draft), 1)
    under.calls.last shouldBe Call.PagesById(Wikipedia, Vector(PageId(9)))
  }

  "What was not wanted" should "be a fault, not an empty answer" in {
    val on = reads(FakeReads(pages = existing(Old, New)), index(1)(line(1, Inside)))(Wikipedia)
    an[IllegalArgumentException] should be thrownBy on.edits(refs(Old, New), Dates)
    an[IllegalArgumentException] should be thrownBy on.begun(refs(New), Dates)
    val other = Hashtag.of("#OtherWeek").get
    an[IllegalArgumentException] should be thrownBy on.allTagged(other, Dates)
  }

  "A wiki that cannot be read" should "fail the answer that needs its names or pages" in {
    val on = reads(
      FakeReads(broken = Some(Wikipedia)),
      index(1)(line(1, Inside, WithTag))
    )(Wikipedia)
    an[IOException] should be thrownBy on.edits(refs(Old), Dates)
    an[IOException] should be thrownBy on.allTagged(Tag, Dates)
  }

  "The pages that accounts edited" should "be known from the files alone" in {
    val under = FakeReads()
    val made = temporary { folder =>
      val wanted = Wanted(Dates, Set.empty, Set.empty, Set(UserId(7), UserId(8)))
      val lines = Vector(line(1, Inside, by("A", 7)*), line(2, Later, by("B", 7)*))
      EditIndex.read(Vector(HistoryLines.part(folder, 2025)(lines*)), Vector(wanted))
    }
    val asked = Set(UserId(7), UserId(8))
    reads(under, made)(Wikipedia).editedPages(asked, Dates) shouldBe
      Some(Map(UserId(7) -> EditedPages(2, 0), UserId(8) -> EditedPages.Nothing))
    reads(under, made)(Quotes).editedPages(asked, Dates) shouldBe None
    reads(under, made, After.minusSeconds(1))(Wikipedia).editedPages(asked, Dates) shouldBe None
    under.calls shouldBe empty
  }
