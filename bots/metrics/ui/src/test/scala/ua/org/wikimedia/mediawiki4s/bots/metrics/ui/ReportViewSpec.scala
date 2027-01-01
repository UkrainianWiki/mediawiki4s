package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.run.PartView

class ReportViewSpec extends AnyFlatSpec with Matchers:

  private val Whole = LiveSample.Report.copy(notCounted = Vector.empty, notFollowed = Vector.empty)
  private val All = Whole.activities.size

  private def skipped(id: String): NotCountedData =
    NotCountedData(id, id, Some(Failure.Skipped.why), Some(FailureKind.Skipped))

  private val Lost = NotCountedData("lost", "Lost", Some("IOException"), Some(FailureKind.Other))
  private val NotBegun = NotCountedData("autumn", "Autumn", None, None)

  private def lacks(data: ReportData): LacksView =
    ReportView.inMemory(data, Vector.empty).lacks.get

  "The view of a report" should "tell whether it lacks what was left out or what failed" in {
    lacks(Whole) shouldBe LacksView(PartView(All, All), false, false, false)
    withClue("nobody left out what had not begun: ")(
      lacks(Whole.copy(notCounted = Vector(NotBegun))) shouldBe lacks(Whole)
    )
    lacks(Whole.copy(notCounted = Vector(skipped("contest"), NotBegun))) shouldBe
      LacksView(PartView(All, All + 1), true, false, false)
    lacks(Whole.copy(notCounted = Vector(Lost))) shouldBe
      LacksView(PartView(All, All + 1), false, true, false)
  }

  it should "tell that only who stayed was left out, of an activity that is counted" in {
    lacks(Whole.copy(notFollowed = Vector(skipped("photos")))) shouldBe
      LacksView(PartView(All, All), true, false, true)
    withClue("one that is not counted has nobody to follow: ") {
      val both = Whole.copy(
        notCounted = Vector(skipped("contest")),
        notFollowed = Vector(skipped("contest"))
      )
      lacks(both) shouldBe LacksView(PartView(All, All + 1), true, false, false)
    }
    lacks(Whole.copy(notFollowed = Vector(Lost))) shouldBe
      LacksView(PartView(All, All), false, true, false)
  }

  it should "tell which figures by the method are estimates: those that a coefficient changes" in {
    def estimated(overlap: String) =
      val year = Whole.whole.get
      val programme = year.programmes.head.copy(overlap = overlap)
      val data = Whole.copy(whole = Some(year.copy(programmes = Vector(programme))))
      ReportView.inMemory(data, Vector.empty).estimated(programme.id)
    val changed = Vector("editors", "participants", "returning_editors")
    estimated("0.8") shouldBe changed
    estimated("1") shouldBe empty
    estimated("1.0") shouldBe empty
    withClue("a file that somebody changed: ")(estimated("a lot") shouldBe changed)
  }

  it should "have neither of a report that cannot be read" in {
    val view = ReportView.of(None, Vector.empty, Vector.empty, Vector.empty)
    (view.state, view.lacks, view.estimated) shouldBe (ReportView.Old, None, Map.empty)
  }
