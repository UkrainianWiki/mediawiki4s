package ua.org.wikimedia.mediawiki4s.bots.metrics.input

import scala.compiletime.constValueTuple
import scala.deriving.Mirror

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class MetricSpec extends AnyFlatSpec with Matchers with EitherValues:

  private val ids = Vector(
    Metric.Participants -> "participants",
    Metric.Editors -> "editors",
    Metric.NewEditors -> "new_editors",
    Metric.ReturningEditors -> "returning_editors",
    Metric.NonEditors -> "non_editors",
    Metric.Files -> "files",
    Metric.Edits -> "edits",
    Metric.EditsWithSources -> "edits_with_sources",
    Metric.SourcesAdded -> "sources_added",
    Metric.Objects -> "objects",
    Metric.ObjectsFirst -> "objects_first",
    Metric.Organisers -> "organisers",
    Metric.Partnerships -> "partnerships",
    Metric.PagesCreated("wikipedia") -> "pages_created:wikipedia",
    Metric.PagesImproved("wikipedia") -> "pages_improved:wikipedia",
    Metric.PagesValidated("wikisource") -> "pages_validated:wikisource",
    Metric.Other("course_completed") -> "course_completed"
  )

  "A metric" should "be written as its id and read back from it" in {
    for (metric, id) <- ids do
      metric.id shouldBe id
      Metric.of(id) shouldBe Right(metric)
  }

  "The metrics of this spec" should "be all there are, each with its place in the order" in {
    val mirror = summon[Mirror.SumOf[Metric]]
    val cases = constValueTuple[mirror.MirroredElemLabels].toList.map(_.toString)
    val metrics = ids.map((metric, _) => metric)
    metrics.map(_.productPrefix) should contain theSameElementsAs cases
    Metric.inOrder(metrics.toSet) should contain theSameElementsAs metrics
  }

  "A target's metric" should "be any metric, or a project's pages created and improved together" in {
    for (metric, id) <- ids do
      val counted = TargetMetric.Counted(metric)
      (counted.id, counted.metrics) shouldBe (id, Set(metric))
      TargetMetric.of(id) shouldBe Right(counted)
    val pages = TargetMetric.Pages("wikipedia")
    pages.id shouldBe "pages:wikipedia"
    TargetMetric.of("pages:wikipedia") shouldBe Right(pages)
    pages.metrics shouldBe
      Set(Metric.PagesCreated("wikipedia"), Metric.PagesImproved("wikipedia"))
  }

  it should "need a project for the pages, and be no metric that a register can type" in {
    TargetMetric.of("pages").left.value should include("needs a project, as in pages:wikipedia")
    for id <- Vector("pages:", "pages:Wikipedia", "pages:a:b") do
      TargetMetric.of(id).left.value should include("not a metric's id")
    Metric.of("pages:wikipedia").left.value should include("takes no project")
  }

  "An id" should "need a project for pages" in {
    for id <- Vector("pages_created", "pages_improved", "pages_validated") do
      Metric.of(id).left.value should include("needs a project")
  }

  it should "take a project only for pages" in {
    for id <- Vector("files:wikipedia", "course_completed:wikipedia") do
      Metric.of(id).left.value should include("takes no project")
  }

  it should "be refused when it is not an id" in {
    for id <- Vector("Course completed", "1st", "", "pages_created:", "pages_created:Wikipedia") do
      Metric.of(id).left.value should include("not a metric's id")
  }

  it should "be typed in the register unless it is a sum or only a row counts it" in {
    val not = Set[Metric](
      Metric.Participants,
      Metric.ReturningEditors,
      Metric.Edits,
      Metric.EditsWithSources,
      Metric.SourcesAdded,
      Metric.PagesValidated("wikisource")
    )
    for (metric, _) <- ids do metric.mayBeTyped shouldBe !not.contains(metric)
  }
