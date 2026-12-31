package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.Example
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Activity, Hashtag, Listed, Metric, Reading}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.CategorySize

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
      StepCounter(
        activity,
        CategorySizes.Unknown,
        () => time.get,
        all => heard.updateAndGet(_ :+ all): Unit
      )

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
    val name = Hashtag.of("#ExampleWeek").get
    val tag = Reading.Hashtag(name)
    stepsOf(Example.activity(Wikipedia -> tag)) shouldBe
      Vector(Lists, Beginnings, Edits, Tagged, Accounts)
    stepsOf(Example.activity(Wikipedia -> Reading.Hashtag(name, sources = true))) shouldBe
      Vector(Lists, Beginnings, Edits, Tagged, Accounts, Sources)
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
      fixture.last(2) shouldBe StepAt(Edits, 60, Some(100), Doing, None, 60)
      fixture.after(1)
      fixture.steps.kept("editedIn", 5)
      fixture.last(2).done shouldBe 60
    }
  }

  it should "count the changes to sources kept from before as done at once" in {
    val tag = Reading.Hashtag(Hashtag.of("#ExampleWeek").get, sources = true)
    val fixture = Fixture(Example.activity(Wikipedia -> tag))
    fixture.steps.doing(Sources, Some(600)) {
      fixture.after(1)
      fixture.steps.kept("sourceChanges", 550)
      fixture.last.last shouldBe StepAt(Sources, 550, Some(600), Doing, None, 550)
      fixture.after(1)
      fixture.steps.more(Sources, 50)
      fixture.last.last shouldBe StepAt(Sources, 600, Some(600), Doing, None, 550)
    }
  }

  it should "count what a kept answer of a wiki told as kept too" in {
    val fixture = Fixture(Photos)
    fixture.steps.doing(Files, Some(100)) {
      fixture.after(1)
      fixture.steps.saved(Files, 50)
      fixture.after(1)
      fixture.steps.more(Files, 10)
      fixture.last(1) shouldBe StepAt(Files, 60, Some(100), Doing, None, 50)
    }
  }

  /** Two categories of photos, one after the other. */
  private val Countries = Example.activity(
    Commons -> Reading.Category("Example one", Listed.Auto),
    Commons -> Reading.Category("Example two", Listed.Auto)
  )

  "A step of several rows" should "be done after the last of them, and tell the row until then" in {
    val fixture = Fixture(Countries)
    import fixture.steps
    def files = fixture.last(1)
    steps.doing(Lists, None) {
      fixture.last.head shouldBe StepAt(Lists, 0, None, Doing, Some(RowsAt(1, 2, 0)), 0)
      fixture.after(1)
      steps.about(Lists, 10)
      steps.more(Lists, 5)
      fixture.after(1)
      steps.more(Lists, 0)
      fixture.last.head shouldBe StepAt(Lists, 5, None, Doing, Some(RowsAt(1, 2, 0.25)), 0)
    }
    steps.doing(Files, Some(100)) {
      fixture.last.head shouldBe StepAt(Lists, 10, None, Waiting, Some(RowsAt(1, 2, 0.5)), 0)
      files shouldBe StepAt(Files, 0, None, Doing, Some(RowsAt(1, 2, 0)), 0)
    }
    steps.doing(Lists, None) {
      files shouldBe StepAt(Files, 100, None, Waiting, Some(RowsAt(1, 2, 0.5)), 0)
      fixture.after(1)
      steps.about(Lists, 30)
      withClue("the size of the last row is known: ")(
        fixture.last.head shouldBe StepAt(Lists, 10, Some(40), Doing)
      )
    }
    steps.doing(Files, Some(300))(files shouldBe StepAt(Files, 100, Some(400), Doing))
    steps.doing(Accounts, None)(files shouldBe StepAt(Files, 400, Some(400), Done))
  }

  it should "count a row without anything to do" in {
    val fixture = Fixture(Countries)
    fixture.steps.doing(Files, Some(100))(())
    fixture.steps.skipped(Files)
    fixture.steps.doing(Accounts, None)(())
    fixture.last(1) shouldBe StepAt(Files, 100, Some(100), Done)
  }

  it should "tell the whole from the first when the size of each is known before" in {
    val fixture = Fixture(Articles)
    fixture.steps.expecting(Beginnings, Vector(Some(3), Some(5)))
    fixture.steps.expecting(Edits, Vector(None, None))
    fixture.steps.doing(Beginnings, Some(3))(
      fixture.last(1) shouldBe StepAt(Beginnings, 0, Some(8), Doing)
    )
    fixture.steps.doing(Edits, Some(2)) {
      fixture.last(1) shouldBe StepAt(Beginnings, 3, Some(8), Waiting)
      fixture.last(2) shouldBe StepAt(Edits, 0, None, Doing, Some(RowsAt(1, 2, 0)), 0)
    }
    fixture.steps.doing(Beginnings, Some(5))(())
    fixture.steps.skipped(Edits)
    fixture.steps.doing(Accounts, None)(())
    fixture.last.slice(1, 3).map(_.state) shouldBe Vector(Done, Done)
  }

  it should "not be done while more of it may come" in {
    val fixture = Fixture(Articles)
    fixture.steps.leaveOpen(Beginnings)
    fixture.steps.doing(Beginnings, Some(3))(())
    fixture.steps.doing(Accounts, None)(
      fixture.last(1) shouldBe StepAt(Beginnings, 3, Some(3), Waiting)
    )
  }

  it should "stay unfinished when its read fails" in {
    val fixture = Fixture(Photos)
    a[RuntimeException] should be thrownBy
      fixture.steps.doing(Lists, None)(throw RuntimeException("made up"))
    fixture.last.head.state shouldBe Doing
  }

  it should "tell from the first what the categories are known to have" in {
    val sizes = CategorySizes(
      Map(
        (Commons, "Example one") -> CategorySize(12, 10),
        (Commons, "Example two") -> CategorySize(30, 30)
      )
    )
    def files(of: CategorySizes) =
      val told = AtomicReference(Vector.empty[StepAt])
      val steps = StepCounter(Countries, of, () => Start, told.set(_))
      steps.doing(Lists, None)(told.get.take(2))
    files(sizes) shouldBe Vector(
      StepAt(Lists, 0, Some(42), Doing),
      StepAt(Files, 0, Some(40), Waiting)
    )
    withClue("not while one of them is not known: ")(
      files(CategorySizes(sizes.known.take(1))).map(_.of) shouldBe Vector(None, None)
    )
  }

  "What the lists of an activity have" should "be told by its categories and the names typed" in {
    val sizes = CategorySizes(
      Map(
        (Commons, "Photos") -> CategorySize(82000, 82000),
        (Wikipedia, "People") -> CategorySize(40, 0)
      )
    )
    def of(rows: (String, Reading)*) = sizes.of(Example.activity(rows*))
    val photos = Commons -> Reading.Category("Photos", Listed.Auto)
    val gone = Commons -> Reading.Category("Gone", Listed.Auto)
    val names = Reading.Accounts(Path.of("names.txt"), Vector("ExampleUser", "OtherUser"))
    val tag = Wikipedia -> Reading.Hashtag(Hashtag.of("#ExampleWeek").get)
    of(photos) shouldBe Some(82000)
    of(photos, Wikipedia -> Reading.PeopleCategory("People"), Wikipedia -> names) shouldBe
      Some(82042)
    of(Commons -> Reading.Typed(Metric.Organisers, 5)) shouldBe Some(0)
    withClue("a part is not the whole: ")(of(photos, gone, tag) shouldBe None)
    of(gone) shouldBe None
    of(tag) shouldBe None
    of(Wikipedia -> Reading.Template("Example", Listed.Auto)) shouldBe None
  }

  it should "be only the least that they can have while a row's is not known" in {
    val sizes = CategorySizes(Map((Commons, "Photos") -> CategorySize(82000, 82000)))
    def atLeast(rows: (String, Reading)*) = sizes.atLeast(Example.activity(rows*))
    val photos = Commons -> Reading.Category("Photos", Listed.Auto)
    val gone = Commons -> Reading.Category("Gone", Listed.Auto)
    val tag = Wikipedia -> Reading.Hashtag(Hashtag.of("#ExampleWeek").get)
    atLeast(photos, gone, tag) shouldBe Some(82000)
    atLeast(photos, tag) shouldBe Some(82000)
    withClue("the whole is no least: ")(atLeast(photos) shouldBe None)
    withClue("nothing is known of it: ") {
      atLeast(gone) shouldBe None
      atLeast(tag, Commons -> Reading.Typed(Metric.Organisers, 5)) shouldBe None
    }
  }
