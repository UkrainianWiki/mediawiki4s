package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class StepCounterSpec extends AnyFlatSpec with Matchers:

  import ActivityStep.*
  import Example.{Commons, Wikipedia}
  import StepState.*

  private val Start = Instant.parse("2025-06-01T12:00:00Z")

  /** A counter of `activity` and what it told, at a time that a spec sets. */
  private final class Fixture(activity: Activity):
    private val time = AtomicReference(Start)
    private val heard = AtomicReference(Vector.empty[Vector[StepAt]])
    val steps: StepCounter =
      StepCounter(activity, () => time.get, all => heard.updateAndGet(_ :+ all): Unit)

    def told: Vector[Vector[StepAt]] = heard.get
    def last: Vector[StepAt] = told.last
    def after(seconds: Long): Unit = time.updateAndGet(_.plusSeconds(seconds)): Unit

  private val Photos = Example.activity(Commons -> Reading.Category("Example", Listed.Auto))
  private val Articles = Example.activity(Wikipedia -> Reading.Category("Example", Listed.Auto))

  private def stepsOf(activity: Activity): Vector[ActivityStep] =
    val fixture = Fixture(activity)
    fixture.steps.doing(Lists, None)(())
    fixture.told.head.map(_.step)

  "The steps of an activity" should "be those that its sources need, in their order" in {
    stepsOf(Photos) shouldBe Vector(Lists, Files, Accounts)
    stepsOf(Articles) shouldBe Vector(Lists, Beginnings, Edits, Accounts)
    val tag = Reading.Hashtag(Hashtag.of("#ExampleWeek").get)
    stepsOf(Example.activity(Wikipedia -> tag)) shouldBe
      Vector(Lists, Beginnings, Edits, Tagged, Accounts)
  }

  it should "have one more when it turns out to be needed" in {
    val fixture = Fixture(Articles)
    fixture.steps.doing(Files, Some(2))(())
    fixture.last.map(_.step) shouldBe Vector(Lists, Files, Beginnings, Edits, Accounts)
  }

  "A step" should "be told when it begins, and how far it is once a second at most" in {
    val fixture = Fixture(Photos)
    fixture.steps.doing(Files, Some(1000)) {
      fixture.last(1) shouldBe StepAt(Files, 0, Some(1000), Doing)
      fixture.steps.more(Files, 50)
      fixture.steps.more(Files, 50)
      fixture.told should have size 1
      fixture.after(1)
      fixture.steps.more(Files, 50)
      fixture.last(1) shouldBe StepAt(Files, 150, Some(1000), Doing)
      fixture.steps.more(Files, 50)
      fixture.told should have size 2
    }
    fixture.steps.doing(Accounts, None) {
      fixture.told should have size 3
      fixture.last shouldBe Vector(
        StepAt(Lists, 0, None, Waiting),
        StepAt(Files, 1000, Some(1000), Done),
        StepAt(Accounts, 0, None, Doing)
      )
    }
  }

  it should "add what it does a second time to the first" in {
    val fixture = Fixture(Photos)
    fixture.steps.doing(Files, Some(100))(())
    fixture.steps.doing(Files, Some(50)) {
      fixture.last(1) shouldBe StepAt(Files, 100, Some(150), Doing)
      fixture.after(1)
      fixture.steps.reached(Files, 20)
      fixture.last(1) shouldBe StepAt(Files, 120, Some(150), Doing)
      fixture.after(1)
      fixture.steps.reached(Files, 10)
      fixture.last(1).done shouldBe 120
    }
  }

  it should "take a total that is known only later, and never tell more done than there is" in {
    val fixture = Fixture(Photos)
    fixture.steps.doing(Lists, None) {
      fixture.after(1)
      fixture.steps.about(Lists, 30)
      fixture.last.head shouldBe StepAt(Lists, 0, Some(30), Doing)
      fixture.after(1)
      fixture.steps.more(Lists, 40)
      fixture.last.head shouldBe StepAt(Lists, 40, Some(40), Doing)
    }
  }

  it should "count nothing told of another step than the one that is done" in {
    val fixture = Fixture(Photos)
    fixture.steps.doing(Files, Some(10)) {
      fixture.after(1)
      fixture.steps.more(Accounts, 5)
      fixture.told should have size 1
    }
    fixture.steps.more(Files, 5)
    fixture.told should have size 1
  }

  it should "count the answers kept from before as done at once" in {
    val fixture = Fixture(Articles)
    fixture.steps.doing(Edits, Some(100)) {
      fixture.after(1)
      fixture.steps.kept("edits", 60)
      fixture.last(2) shouldBe StepAt(Edits, 60, Some(100), Doing)
      fixture.after(1)
      fixture.steps.kept("editedIn", 5)
      fixture.last(2).done shouldBe 60
    }
  }

  it should "stay unfinished when its read fails" in {
    val fixture = Fixture(Photos)
    a[RuntimeException] should be thrownBy
      fixture.steps.doing(Lists, None)(throw RuntimeException("made up"))
    fixture.last.head.state shouldBe Doing
  }
