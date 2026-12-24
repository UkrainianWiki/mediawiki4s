package ua.org.wikimedia.mediawiki4s.bots.metrics

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.PageId

class YearSpec extends AnyFlatSpec with Matchers:

  import Example.{Commons, Quotes, Wikipedia}

  private val One = "ExampleUser"
  private val Other = "OtherUser"
  private val Third = "ThirdUser"

  private val Articles = Metric.PagesCreated("wikipedia")
  private val Improved = Metric.PagesImproved("wikipedia")

  private def direction(
      people: BigDecimal,
      organisers: BigDecimal,
      partnerships: BigDecimal,
      to: Int,
      id: String = "content"
  ): Direction = Direction(id, id, people, organisers, partnerships, to)

  private def programme(
      id: String,
      overlap: BigDecimal = 1,
      direction: String = "content"
  ): Programme = Programme(id, id, direction, overlap)

  private val Content = direction(0.9, 0.5, 0.5, 10)
  private val Contests = programme("contests")
  private val Usual = Affiliate(Vector(Contests), Vector(Content), Vector.empty)

  private def target(
      metric: Metric,
      programme: Option[String] = None,
      basis: Basis = Basis.Method
  ): Target = Target(metric, programme, 100, basis)

  private def named(id: String, programme: String = "contests", within: String = ""): Activity =
    Example
      .activity()
      .copy(id = id, programme = programme, within = Some(within).filter(_.nonEmpty))

  private def count(
      activity: Activity,
      editors: Set[String] = Set.empty,
      newEditors: Set[String] = Set.empty,
      signedUp: Set[String] = Set.empty,
      created: Set[PageKey] = Set.empty,
      improved: Set[PageKey] = Set.empty,
      files: Set[FileKey] = Set.empty,
      typed: Map[Metric, Long] = Map.empty
  ): ActivityCount = ActivityCount(
    activity,
    editors,
    newEditors,
    signedUp,
    created,
    improved,
    files,
    typed,
    Vector.empty,
    Vector.empty,
    0,
    0,
    Vector.empty
  )

  private def accounts(n: Int): Set[String] = (1 to n).map(at => s"ExampleUser$at").toSet

  private def page(id: Int, wiki: String = Wikipedia): PageKey = PageKey(wiki, PageId(id))

  private def year(affiliate: Affiliate, counts: ActivityCount*): YearCount =
    Year.count(counts.toVector, affiliate, Incomplete.Nothing)

  "The affiliate's method" should "multiply each direction, round it and add the directions" in {
    val subtotals = Vector(
      direction(people = 0.9, organisers = 0.5, partnerships = 0.9, to = 10) ->
        Figures(People(1004, 306, 52), 33, 48),
      direction(0.8, 0.5, 0.8, 1) -> Figures(People(110, 0, 404), 30, 4)
    )
    val method = Year.method(subtotals)
    // Returning: 903.6 -> 900 and 88 -> 90. New: 275.4 -> 280 and 0. Non-editors: 46.8 -> 50 and
    // 323.2 -> 320. Organisers: 16.5 -> 20 and 15 -> 20. Partnerships: 43.2 -> 40 and 3.2 -> 3.
    method shouldBe Figures(People(990, 280, 370), 40, 43)
    method.people.participants shouldBe 1640
  }

  it should "round a half up, on exact decimals" in {
    // 50 × 0.5 = 25 -> 30, where to the even ten it would be 20; 100 × 0.145 = 14.5 -> 15, where
    // binary fractions give 14.499999999999998.
    Year.method(Vector(direction(0.5, 0.5, 0.145, 1) -> Figures(People(50, 0, 0), 0, 100))) shouldBe
      Figures(People(30, 0, 0), 0, 15)
  }

  "A programme" should "have its editors multiplied by the overlap, its returning those less the new" in {
    val affiliate = Usual.copy(programmes = Vector(programme("contests", overlap = 0.5)))
    val counted = year(
      affiliate,
      count(named("a"), accounts(120), accounts(4), Set("ExampleSigner")),
      count(named("b"), accounts(80), accounts(6), typed = Map(Metric.Organisers -> 3))
    )
    // 120 + 80 = 200 editors, × 0.5 = 100, less 4 + 6 = 10 new.
    val row = counted.programmes.head
    row.figures shouldBe Figures(People(90, 10, 1), 3, 0)
    counted.sum shouldBe Figures(People(190, 10, 1), 3, 0)
    // The direction: 81 -> 80, 9 -> 10, 0.9 -> 0, 1.5 -> 0.
    counted.method shouldBe Figures(People(80, 10, 0), 0, 0)
  }

  it should "round its editors to a whole number, a half up" in {
    val affiliate = Usual.copy(programmes = Vector(programme("contests", overlap = 0.5)))
    // 9 × 0.5 = 4.5 -> 5.
    year(affiliate, count(named("a"), accounts(9))).programmes.head.figures.people shouldBe
      People(5, 0, 0)
  }

  it should "keep the method's sum where more are new than the overlap leaves" in {
    val affiliate = Usual.copy(programmes = Vector(programme("contests", overlap = 0.5)))
    // 10 × 0.5 = 5 editors, of whom 8 new: 5 - 8 = -3 returning, and the editors stay 5.
    val people =
      year(affiliate, count(named("a"), accounts(10), accounts(8))).programmes.head.figures.people
    people shouldBe People(-3, 8, 0)
    people.editors shouldBe 5
  }

  it should "have a row without activities too" in {
    val affiliate = Usual.copy(programmes = Vector(Contests, programme("courses")))
    val rows = year(affiliate, count(named("a"), Set(One))).programmes
    rows.map(_.programme.id) shouldBe Vector("contests", "courses")
    rows.last shouldBe ProgrammeRow(affiliate.programmes.last, Figures.Zero, Map.empty, 0)
  }

  "The programmes of a direction" should "be added before they are multiplied" in {
    val affiliate = Affiliate(
      Vector(programme("contests"), programme("courses"), programme("talks", direction = "other")),
      Vector(Content, direction(1, 1, 1, 1, id = "other")),
      Vector.empty
    )
    val counted = year(
      affiliate,
      count(named("a"), accounts(4)),
      count(named("b", "courses"), accounts(4)),
      count(named("c", "talks"), accounts(6))
    )
    // (4 + 4) × 0.9 = 7.2 -> 10, where each alone, 3.6 -> 0, would give 0; and 6 -> 10.
    counted.method.people shouldBe People(20, 0, 0)
  }

  "A person in two activities" should "be one in the exact count and two in the sum" in {
    val counted =
      year(Usual, count(named("a"), Set(One, Other)), count(named("b"), Set(One)))
    counted.exact shouldBe Exact(2, 0, 0, People.Zero)
    counted.sum.people shouldBe People(3, 0, 0)
  }

  it should "be new when new in one of them" in {
    val counted =
      year(Usual, count(named("a"), Set(One), Set(One)), count(named("b"), Set(One, Other)))
    counted.exact shouldBe Exact(2, 1, 0, People.Zero)
    counted.sum.people shouldBe People(2, 1, 0)
  }

  it should "be no non-editor when signed up in one and an editor of the other" in {
    val counted = year(
      Usual,
      count(named("a"), signedUp = Set(One, Other)),
      count(named("b"), Set(One), signedUp = Set(One, Other))
    )
    counted.exact shouldBe Exact(1, 0, 1, People.Zero)
    // One and Other of the first, Other of the second.
    counted.sum.people shouldBe People(1, 0, 3)
  }

  "Typed people" should "be in the sum, and beside the exact count" in {
    val typed =
      Map[Metric, Long](Metric.Editors -> 7, Metric.NewEditors -> 2, Metric.NonEditors -> 30)
    val counted = year(Usual, count(named("a"), Set(One), Set(One), Set(Other), typed = typed))
    counted.sum.people shouldBe People(5, 3, 31)
    counted.exact shouldBe Exact(1, 1, 1, People(5, 2, 30))
    counted.exact.withTyped shouldBe People(5, 3, 31)
    counted.newUnknown shouldBe 0
  }

  it should "stay in the returning, and be told, where the new of them were not typed" in {
    val counted = year(
      Usual,
      count(named("a"), Set(One, Other), Set(One), typed = Map(Metric.Editors -> 7)),
      count(named("b"), typed = Map(Metric.Editors -> 4, Metric.NewEditors -> 1))
    )
    // Returning: Other, the 7 and 4 - 1; new: One and 1.
    counted.sum.people shouldBe People(11, 2, 0)
    counted.exact shouldBe Exact(2, 1, 0, People(10, 1, 0))
    counted.newUnknown shouldBe 7
    counted.programmes.head.newUnknown shouldBe 7
  }

  "The content" should "have each page and file once, and what was typed" in {
    val photo = FileKey(Commons, "File:A.jpg")
    val counted = year(
      Usual,
      count(
        named("a"),
        created = Set(page(1), page(1, Quotes)),
        improved = Set(page(3)),
        files = Set(photo)
      ),
      count(
        named("b"),
        improved = Set(page(1), page(2), page(3)),
        files = Set(photo, FileKey(Wikipedia, "File:A.jpg")),
        typed = Map(Articles -> 10, Metric.Objects -> 4, Metric.Other("volunteer_hours") -> 9)
      )
    )
    // Page 1 of Wikipedia was created in one and improved in the other: created only.
    val expected = Map[Metric, Long](
      Articles -> 11,
      Metric.PagesCreated("wikiquote") -> 1,
      Improved -> 2,
      Metric.Files -> 2,
      Metric.Objects -> 4
    )
    counted.content shouldBe expected
    counted.programmes.head.content shouldBe expected
  }

  it should "be a programme's own in its row" in {
    val affiliate = Usual.copy(programmes = Vector(Contests, programme("courses")))
    val counted = year(
      affiliate,
      count(named("a"), created = Set(page(1))),
      count(named("b", "courses"), improved = Set(page(1)))
    )
    counted.programmes.map(_.content) shouldBe Vector(Map(Articles -> 1L), Map(Improved -> 1L))
    counted.content shouldBe Map(Articles -> 1L)
  }

  private val Whole = count(named("whole"), Set(One), created = Set(page(1)))
  private val Part = count(
    named("part", within = "whole"),
    Set(One, Other),
    Set(Other),
    Set(Third),
    created = Set(page(2)),
    typed = Map(
      Metric.Editors -> 5,
      Metric.NonEditors -> 6,
      Metric.Organisers -> 40,
      Metric.Partnerships -> 40,
      Articles -> 50
    )
  )

  "An activity within another" should "add its accounts and pages alone, and no number to a sum" in {
    val counted = year(Usual, Whole, Part)
    counted.sum shouldBe Figures(People(1, 0, 0), 0, 0)
    counted.programmes.head.figures shouldBe counted.sum
    counted.method shouldBe Figures.Zero
    counted.exact shouldBe Exact(2, 1, 1, People.Zero)
    counted.content shouldBe Map(Articles -> 2L)
    counted.newUnknown shouldBe 0
    counted.partsAdded shouldBe empty
  }

  it should "be added to the sums, and told, when the other was not counted" in {
    val failed = Incomplete.Nothing.copy(failed = Vector(Whole.activity))
    val elsewhere = Year.count(Vector(Part), Usual, Incomplete.Nothing)
    for counted <- Vector(Year.count(Vector(Part), Usual, failed), elsewhere) do
      // Editors: 2 and the 5 typed, of whom Other is new; non-editors: Third and the 6 typed.
      counted.sum shouldBe Figures(People(6, 1, 7), 40, 40)
      counted.exact.typed shouldBe People(5, 0, 6)
      counted.content shouldBe Map(Articles -> 51L)
      counted.newUnknown shouldBe 5
      counted.partsAdded.map(_.id) shouldBe Vector("part")
  }

  it should "stay out when what it is within is itself part of a counted one" in {
    val middle = named("middle", within = "whole")
    val inner = count(named("inner", within = "middle"), Set(One, Other))
    val gaps = Vector(
      Incomplete.Nothing.copy(failed = Vector(middle)),
      Incomplete.Nothing.copy(notBegun = Vector(middle))
    )
    for gap <- gaps do
      val counted = Year.count(Vector(Whole, inner), Usual, gap)
      counted.sum.people shouldBe People(1, 0, 0)
      counted.exact.editors shouldBe 2
      counted.partsAdded shouldBe empty
  }

  "A target" should "be compared with the programme's row, before the direction's coefficients" in {
    val metrics = Vector(Metric.Editors, Metric.Organisers, Articles)
    val targets = metrics.map(target(_, Some("contests"))) ++ metrics.map(target(_))
    val affiliate = Affiliate(
      Vector(programme("contests", overlap = 0.5), programme("courses")),
      Vector(Content),
      targets
    )
    val counted = year(
      affiliate,
      count(
        named("a"),
        accounts(60),
        created = Set(page(1), page(2)),
        typed = Map(Metric.Organisers -> 50)
      ),
      count(named("b"), accounts(40)),
      count(named("c", "courses"), Set(One), created = Set(page(2), page(3)))
    )
    // The programme: (60 + 40) × 0.5 = 50 editors, 60 accounts, 50 organisers, 2 pages.
    // The affiliate: (50 + 1) × 0.9 = 45.9 -> 50 editors, 61 accounts, 50 × 0.5 = 25 -> 30, 3 pages.
    counted.targets shouldBe targets
      .zip(
        Vector[(Long, Option[Long])](
          (50, Some(60)),
          (50, None),
          (2, None),
          (50, Some(61)),
          (30, None),
          (3, None)
        )
      )
      .map { case (of, (reached, exact)) => TargetRow(of, reached, exact) }
  }

  it should "be compared with the distinct accounts and the typed people when it is exact" in {
    val people = Vector(
      Metric.Participants -> 13L,
      Metric.Editors -> 6L,
      Metric.NewEditors -> 2L,
      Metric.ReturningEditors -> 4L,
      Metric.NonEditors -> 7L
    )
    val targets = people.map((metric, _) => metric).map(target(_, Some("contests"), Basis.Exact))
    val affiliate = Usual.copy(
      programmes = Vector(Contests, programme("courses")),
      targets = targets :+ target(Metric.Organisers, basis = Basis.Exact)
    )
    val typed = Map[Metric, Long](
      Metric.Editors -> 4,
      Metric.NewEditors -> 1,
      Metric.NonEditors -> 6,
      Metric.Organisers -> 20
    )
    val counted = year(
      affiliate,
      count(named("a"), Set(One, Other), Set(One), typed = typed),
      count(named("b"), Set(One), signedUp = Set(Other, Third)),
      count(named("c", "courses"), Set(Third, "FourthUser"))
    )
    // Editors: One and Other, and 4; non-editors: Third, an editor of another programme only, and 6.
    counted.targets.init.map(row => row.reached -> row.exact) shouldBe
      people.map((_, n) => n -> Some(n))
    // The basis matters only for people: 20 × 0.5 = 10 by the method.
    counted.targets.last shouldBe TargetRow(affiliate.targets.last, 10, None)
  }

  "An activity of no programme of the affiliate" should "be told, in every total but the method's" in {
    val lost = named("lost", "misspelt")
    val counted = year(Usual, count(named("a"), accounts(10)), count(lost, Set(One)))
    counted.unplaced shouldBe Vector(lost)
    counted.sum.people shouldBe People(11, 0, 0)
    counted.exact.editors shouldBe 11
    // 10 × 0.9 = 9 -> 10.
    counted.method.people shouldBe People(10, 0, 0)
  }

  it should "be told so too when the programme's direction is not one" in {
    val affiliate = Usual.copy(programmes = Vector(programme("contests", direction = "misspelt")))
    val counted = year(affiliate, count(named("a"), accounts(10)))
    counted.unplaced.map(_.id) shouldBe Vector("a")
    counted.programmes.head.figures.people shouldBe People(10, 0, 0)
    counted.method shouldBe Figures.Zero
  }

  "What the year lacks" should "be kept by activity, each kind apart, for a programme too" in {
    val incomplete = Incomplete(
      failed = Vector(named("failed"), named("other", "courses")),
      notBegun = Vector(named("later")),
      notFinal = Vector(named("a"))
    )
    val counted = Year.count(Vector(count(named("a"), Set(One))), Usual, incomplete)
    counted.incomplete shouldBe incomplete
    counted.sum.people shouldBe People(1, 0, 0)
    counted.incomplete.of("contests") shouldBe
      incomplete.copy(failed = Vector(named("failed")))
    counted.incomplete.of("courses") shouldBe
      Incomplete.Nothing.copy(failed = Vector(named("other", "courses")))
  }
