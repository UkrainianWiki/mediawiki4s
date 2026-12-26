package ua.org.wikimedia.mediawiki4s.bots.popular.review

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.pageviews.Views

class ReviewSpec extends AnyFlatSpec with Matchers:

  private val titles = Vector("One", "Two", "Three", "Four", "Five", "Six")

  /** Six articles, ids 1 to 6, 600 views down to 100, half of them mobile but the last's. */
  private val counted = titles.zipWithIndex.map { (title, index) =>
    val half = 50L * (titles.size - index)
    val views = if index == titles.size - 1 then Views(2 * half, 0) else Views(half, half)
    Ranked(Article(PageId(index + 1L), PageTitle(title)), views, None)
  }

  private def ids(rows: Vector[Ranked]) = rows.map(_.article.pageId)

  private def leaveOut(pageId: Option[PageId], title: String, why: String) =
    Decision(pageId, PageTitle(title), None, Verdict.Out(Some(why)))

  "apply" should "leave out what the table says, by page id first" in {
    val reviewed =
      Review(counted, Vector(leaveOut(Some(PageId(2)), "Old Two", "technical")), Selection.Top(3))
    ids(reviewed.list) shouldBe Vector(1, 3, 4)
    reviewed.leftOut shouldBe Vector(LeftOut(PageTitle("Two"), 500, Reason.Excluded("technical")))
  }

  it should "match by title a row without page id" in {
    ids(Review(counted, Vector(leaveOut(None, "Three", "x")), Selection.Top(3)).list) shouldBe
      Vector(1, 2, 4)
  }

  it should "not match by title a row whose page id is another" in {
    ids(
      Review(counted, Vector(leaveOut(Some(PageId(99)), "Three", "x")), Selection.Top(3)).list
    ) shouldBe
      Vector(1, 2, 3)
  }

  it should "find a row without page id that its article's own row outranks" in {
    val shadowed =
      Vector(leaveOut(Some(PageId(2)), "Two", "kept"), leaveOut(None, "Two", "technical"))
    Review(counted, shadowed, Selection.Top(3)).conflicts shouldBe Vector("Two")
    val renamed =
      Vector(leaveOut(Some(PageId(3)), "Old Three", "kept"), leaveOut(None, "Three", "x"))
    Review(counted, renamed, Selection.Top(3)).conflicts shouldBe Vector("Three")
    Review(counted, Vector(leaveOut(None, "Seven", "x")), Selection.Top(3)).conflicts shouldBe
      empty
  }

  it should "say how short the list is" in {
    val decisions =
      Vector(leaveOut(Some(PageId(2)), "Two", "x"), leaveOut(Some(PageId(3)), "Three", "x"))
    Review(counted, decisions, Selection.Top(5)).shortBy shouldBe 1
    val full = Review(counted, Vector.empty, Selection.Top(3))
    full.shortBy shouldBe 0
    full.spareUnused shouldBe 3
  }

  it should "keep the rows the count lacks" in {
    val gone = leaveOut(Some(PageId(99)), "Gone Page", "technical")
    val reviewed = Review(counted, Vector(gone), Selection.Top(3))
    reviewed.kept shouldBe Vector(gone)
    ids(reviewed.list) shouldBe Vector(1, 2, 3)
  }

  it should "take a card name" in {
    Review(
      counted,
      Vector(Decision(Some(PageId(1)), PageTitle("One"), Some("Uno"), Verdict.Open)),
      Selection.Top(3)
    ).cardNames shouldBe
      Map(PageId(1) -> "Uno")
  }

  it should "note every article of the threshold it leaves out, the last one too" in {
    val reviewed =
      Review(
        counted.take(4),
        Vector(leaveOut(Some(PageId(4)), "Four", "x")),
        Selection.AtLeast(300)
      )
    ids(reviewed.list) shouldBe Vector(1, 2, 3)
    reviewed.leftOut shouldBe Vector(LeftOut(PageTitle("Four"), 300, Reason.Excluded("x")))
  }

  it should "list every article of the threshold" in {
    val reviewed =
      Review(counted.take(4), Vector(leaveOut(Some(PageId(2)), "Two", "x")), Selection.AtLeast(300))
    ids(reviewed.list) shouldBe Vector(1, 3, 4)
    reviewed.shortBy shouldBe 0
  }

  "table" should "write the count's rows with their decisions, then the rows it lacks" in {
    val decisions = Vector(
      Decision(Some(PageId(2)), PageTitle("Old Two"), None, Verdict.Out(Some("technical"))),
      Decision(Some(PageId(1)), PageTitle("One"), Some("Uno"), Verdict.Open),
      leaveOut(Some(PageId(99)), "Gone Page", "technical")
    )
    val table =
      Review.table(
        counted,
        decisions,
        Map(PageId(1) -> "Перший", PageId(2) -> "Другий"),
        MobileFlag.Default
      )
    table.map(_.place) shouldBe (1 to 6).map(Some(_)).toVector :+ None
    table.head shouldBe
      TableRow(
        Some(1),
        Some(PageId(1)),
        PageTitle("One"),
        Some(600),
        None,
        Some(50),
        false,
        Some("Перший"),
        Some("Uno"),
        Verdict.Open
      )
    table(1).title shouldBe PageTitle("Two")
    table(1).leaveOut shouldBe Verdict.Out(Some("technical"))
    table(5).flagged shouldBe true
    table(5).mobile shouldBe Some(0)
    table.last shouldBe
      TableRow(
        None,
        Some(PageId(99)),
        PageTitle("Gone Page"),
        None,
        None,
        None,
        false,
        None,
        None,
        Verdict.Out(Some("technical"))
      )
  }

  "prefilled" should "leave out the flagged articles nobody decided on, and no other" in {
    def six(verdict: Verdict) = Decision(Some(PageId(6)), PageTitle("Six"), Some("Sixth"), verdict)
    def filled(decisions: Decision*) =
      Review.prefilled(counted, decisions.toVector, MobileFlag.Default)
    filled() shouldBe Vector(Decision(Some(PageId(6)), PageTitle("Six"), None, Verdict.Flagged))
    filled(six(Verdict.Open)) shouldBe Vector(six(Verdict.Flagged))
    val byTitle = six(Verdict.Open).copy(pageId = None)
    filled(byTitle) shouldBe Vector(byTitle.copy(leaveOut = Verdict.Flagged))
    Vector(Verdict.Keep, Verdict.Out(None), Verdict.Out(Some("x"))).foreach { verdict =>
      filled(six(verdict)) shouldBe Vector(six(verdict))
    }
  }

  it should "forget what earlier limits left out" in {
    val before = Decision(Some(PageId(1)), PageTitle("One"), None, Verdict.Flagged)
    val gone = Decision(Some(PageId(99)), PageTitle("Gone Page"), None, Verdict.Flagged)
    Review.prefilled(counted, Vector(before, gone), MobileFlag(0, 100)) shouldBe
      Vector(before.copy(leaveOut = Verdict.Open), gone.copy(leaveOut = Verdict.Open))
  }

  "an article left out" should "have the reason given, or say that there is none" in {
    def excluded(verdict: Verdict) =
      val decisions = Vector(Decision(Some(PageId(1)), PageTitle("One"), None, verdict))
      Review(counted, decisions, Selection.Top(3)).leftOut.map(_.reason)
    excluded(Verdict.Out(None)) shouldBe Vector(Reason.Excluded("no reason given"))
    excluded(Verdict.Flagged) shouldBe Vector(Reason.Excluded("perhaps not readers"))
    excluded(Verdict.Keep) shouldBe Vector.empty
  }

  "notes" should "say what the review did" in {
    val decisions = Vector(
      leaveOut(Some(PageId(2)), "Two", "technical"),
      Decision(Some(PageId(1)), PageTitle("One"), Some("Uno"), Verdict.Open),
      leaveOut(Some(PageId(99)), "Gone Page", "technical")
    )
    Review.notes(Review(counted, decisions, Selection.Top(3)), Selection.Top(3)) shouldBe Vector(
      "card name: One -> Uno",
      "rows of the review not in this count: 1",
      "list: 3 of 3 articles (1 left out, 2 spare unused)"
    )
    Review.notes(
      Review(counted.take(4), Vector.empty, Selection.AtLeast(300)),
      Selection.AtLeast(300)
    ) shouldBe
      Vector("list: 4 articles of at least 300 views (0 left out)")
  }
