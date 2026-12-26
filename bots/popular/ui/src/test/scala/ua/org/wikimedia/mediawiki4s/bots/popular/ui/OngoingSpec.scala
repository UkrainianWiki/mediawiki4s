package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.popular.{Phase, Progress}

class OngoingSpec extends AnyFlatSpec with Matchers:

  private val start = Instant.parse("2026-12-21T10:00:00Z")
  private def at(seconds: Long): Instant = start.plusSeconds(seconds)
  private def targets(done: Long, total: Long = 100): Progress =
    Progress(Phase.Targets, done, Some(total))
  private def views(done: Long): Progress = Progress(Phase.Views, done, Some(12))

  /** A count begun at [[start]] that was told `steps`, each at its second. */
  private def told(steps: (Long, Progress)*): Ongoing =
    steps.foldLeft(Ongoing(start)) { case (count, (second, progress)) =>
      count.advanced(progress, at(second))
    }

  "elapsed" should "be the time since the count began, as a person says it" in {
    Ongoing(start).elapsed(at(0)) shouldBe "0 s"
    Ongoing(start).elapsed(at(45)) shouldBe "45 s"
    Ongoing(start).elapsed(at(192)) shouldBe "3 min 12 s"
    Ongoing(start).elapsed(at(3900)) shouldBe "1 h 5 min"
  }

  "left" should "follow from the pace of the step so far" in {
    // A quarter in a minute: three more, less the time since the last answer.
    told(10L -> targets(0), 70L -> targets(25)).left(at(70)) shouldBe Some("about 3 min")
    told(10L -> targets(0), 70L -> targets(25)).left(at(130)) shouldBe Some("about 2 min")
    told(10L -> targets(0), 31L -> targets(25)).left(at(31)) shouldBe Some("about 1 min")
    told(10L -> targets(0), 70L -> targets(80)).left(at(70)) shouldBe Some("less than a minute")
  }

  it should "not be told before there is a pace, or without knowing how much there is" in {
    Ongoing(start).left(at(60)) shouldBe None
    told(10L -> targets(0)).left(at(60)) shouldBe None
    told(10L -> targets(0), 12L -> targets(5)).left(at(12)) shouldBe None
    told(10L -> targets(0), 70L -> targets(100)).left(at(70)) shouldBe None
    told(0L -> Progress(Phase.Articles, 0, None), 60L -> Progress(Phase.Articles, 500, None))
      .left(at(60)) shouldBe None
  }

  it should "not take months kept from an earlier count for the pace" in {
    // Ten months at once from the disk, then one in a minute: the last takes a minute too.
    val kept = (0L to 10L).map(done => 0L -> views(done))
    told((kept :+ (60L -> views(11)))*).left(at(60)) shouldBe Some("about 1 min")
  }

  "advanced" should "never go back to an earlier step, or back within one" in {
    val later = told(1L -> targets(5), 2L -> views(3))
    later.reached.map(_.progress) shouldBe Some(targets(5))
    told(1L -> targets(5), 2L -> targets(4)).reached.map(_.progress) shouldBe Some(targets(5))
    // Another round of the same step has a total of its own.
    told(1L -> targets(100), 2L -> targets(0, 7)).reached.map(_.progress) shouldBe
      Some(targets(0, 7))
  }
