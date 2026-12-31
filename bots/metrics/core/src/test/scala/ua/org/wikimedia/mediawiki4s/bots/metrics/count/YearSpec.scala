package ua.org.wikimedia.mediawiki4s.bots.metrics.count

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.Example
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}

class YearSpec extends AnyFlatSpec with Matchers:

  import Example.{Commons, Quotes, Wikipedia}

  private val One = "ExampleUser"
  private val Other = "OtherUser"
  private val Third = "ThirdUser"

  private val Articles = Metric.PagesCreated("wikipedia")
  private val Improved = Metric.PagesImproved("wikipedia")

  private val OfPeople = Vector(
    Metric.Participants,
    Metric.Editors,
    Metric.NewEditors,
    Metric.ReturningEditors,
    Metric.NonEditors
  )

  /** Figures whose people are all known; `numbers` looks at the numbers alone. */
  private def figures(
      people: People,
      organisers: Option[Long],
      partnerships: Option[Long]
  ): Figures = Figures(people, organisers, partnerships, OfPeople.toSet)

  private def distinct(editors: Int, newEditors: Int, nonEditors: Int, typed: People): Exact =
    Exact(editors, newEditors, nonEditors, typed, Set.empty, Set.empty)

  extension (of: Figures) private def numbers: Figures = of.copy(known = OfPeople.toSet)

  extension (of: Exact) private def numbers: Exact = of.copy(known = Set.empty, counted = Set.empty)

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
  ): Programme = Programme(id, id, direction, overlap, None)

  private val Content = direction(0.9, 0.5, 0.5, 10)
  private val Contests = programme("contests")
  private val Usual = Affiliate(Vector(Contests), Vector(Content), Vector.empty)

  private def target(
      metric: Metric,
      programme: Option[String] = None,
      basis: Basis = Basis.Method
  ): Target = Target(2025, TargetMetric.Counted(metric), programme, 100, basis)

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
    Set.empty,
    false,
    files,
    Pictured.Nothing,
    0,
    None,
    typed,
    Vector.empty,
    Vector.empty,
    0,
    0,
    Vector.empty,
    Set.empty
  )

  private def accounts(n: Int): Set[String] = (1 to n).map(at => s"ExampleUser$at").toSet

  private def photos(n: Int): Set[FileKey] =
    (1 to n).map(at => FileKey(Commons, s"File:$at.jpg")).toSet

  private def page(id: Int, wiki: String = Wikipedia): PageKey = PageKey(wiki, PageId(id))

  private def year(affiliate: Affiliate, counts: ActivityCount*): YearCount =
    yearOf(affiliate, Incomplete.Nothing, counts*)

  /** The year of a register that has the activities counted, those `incomplete` names and those of
    * another year.
    */
  private def yearOf(
      affiliate: Affiliate,
      incomplete: Incomplete,
      counts: ActivityCount*
  ): YearCount = yearBeside(Vector.empty, affiliate, incomplete, counts*)

  private def yearBeside(
      others: Vector[Activity],
      affiliate: Affiliate,
      incomplete: Incomplete,
      counts: ActivityCount*
  ): YearCount =
    val register =
      Register(
        counts.toVector.map(_.activity) ++ incomplete.failed ++ incomplete.notBegun ++ others
      )
    Year.count(counts.toVector, affiliate, incomplete, register)

  "The affiliate's method" should "multiply each direction, round it and add the directions" in {
    val subtotals = Vector(
      direction(people = 0.9, organisers = 0.5, partnerships = 0.9, to = 10) ->
        figures(People(1004, 306, 52), Some(33), Some(48)),
      direction(0.8, 0.5, 0.8, 1) -> figures(People(110, 0, 404), Some(30), Some(4))
    )
    val method = Year.method(subtotals)
    // Returning: 903.6 -> 900 and 88 -> 90. New: 275.4 -> 280 and 0. Non-editors: 46.8 -> 50 and
    // 323.2 -> 320. Organisers: 16.5 -> 20 and 15 -> 20. Partnerships: 43.2 -> 40 and 3.2 -> 3.
    method shouldBe figures(People(990, 280, 370), Some(40), Some(43))
    method.people.participants shouldBe 1640
  }

  it should "round a half up, on exact decimals" in {
    // 50 × 0.5 = 25 -> 30, where to the even ten it would be 20; 100 × 0.145 = 14.5 -> 15, where
    // binary fractions give 14.499999999999998.
    Year.method(
      Vector(direction(0.5, 0.5, 0.145, 1) -> figures(People(50, 0, 0), None, Some(100)))
    ) shouldBe
      figures(People(30, 0, 0), None, Some(15))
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
    row.figures.numbers shouldBe figures(People(90, 10, 1), Some(3), None)
    counted.sum.numbers shouldBe figures(People(190, 10, 1), Some(3), None)
    // The direction: 81 -> 80, 9 -> 10, 0.9 -> 0, 1.5 -> 0.
    counted.method.numbers shouldBe figures(People(80, 10, 0), Some(0), None)
  }

  it should "round its editors to a whole number, a half up" in {
    val affiliate = Usual.copy(programmes = Vector(programme("contests", overlap = 0.5)))
    // 9 × 0.5 = 4.5 -> 5.
    year(affiliate, count(named("a"), accounts(9))).programmes.head.figures.people shouldBe
      People(5, 0, 0)
  }

  it should "have no returning, and be named, where more are new than the overlap leaves" in {
    val low = programme("contests", overlap = 0.5)
    val even = programme("courses", overlap = 0.5)
    val counted = year(
      Usual.copy(programmes = Vector(low, even)),
      count(named("a"), accounts(10), accounts(8)),
      count(named("b", "courses"), accounts(10), accounts(5))
    )
    // Both: 10 × 0.5 = 5 editors. 8 of them new would leave -3: none returns, so 8 editors.
    // 5 new leave 0, and the coefficient holds.
    counted.programmes.map(_.figures.people) shouldBe Vector(People(0, 8, 0), People(0, 5, 0))
    counted.overlapTooLow shouldBe Vector(low)
    // 0; (8 + 5) × 0.9 = 11.7 -> 10.
    counted.method.people shouldBe People(0, 10, 0)
  }

  it should "have a row without activities too" in {
    val affiliate = Usual.copy(programmes = Vector(Contests, programme("courses")))
    val rows = year(affiliate, count(named("a"), Set(One))).programmes
    rows.map(_.programme.id) shouldBe Vector("contests", "courses")
    rows.last shouldBe ProgrammeRow(
      affiliate.programmes.last,
      Figures.Nothing,
      Map.empty,
      Map.empty,
      0,
      Vector.empty,
      InAll.Nothing
    )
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
    counted.exact.numbers shouldBe distinct(2, 0, 0, People.Zero)
    counted.sum.people shouldBe People(3, 0, 0)
  }

  it should "be new when new in one of them" in {
    val counted =
      year(Usual, count(named("a"), Set(One), Set(One)), count(named("b"), Set(One, Other)))
    counted.exact.numbers shouldBe distinct(2, 1, 0, People.Zero)
    counted.sum.people shouldBe People(2, 1, 0)
  }

  it should "be no non-editor when signed up in one and an editor of the other" in {
    val counted = year(
      Usual,
      count(named("a"), signedUp = Set(One, Other)),
      count(named("b"), Set(One), signedUp = Set(One, Other))
    )
    counted.exact.numbers shouldBe distinct(1, 0, 1, People.Zero)
    // One and Other of the first, Other of the second.
    counted.sum.people shouldBe People(1, 0, 3)
  }

  "Typed people" should "be in the sum, and beside the exact count" in {
    val typed =
      Map[Metric, Long](Metric.Editors -> 7, Metric.NewEditors -> 2, Metric.NonEditors -> 30)
    val counted = year(Usual, count(named("a"), Set(One), Set(One), Set(Other), typed = typed))
    counted.sum.people shouldBe People(5, 3, 31)
    counted.exact.numbers shouldBe distinct(1, 1, 1, People(5, 2, 30))
    OfPeople.map(counted.exact.of(_)) shouldBe Vector(39, 8, 3, 5, 31).map(n => Some(n.toLong))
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
    counted.exact.numbers shouldBe distinct(2, 1, 0, People(10, 1, 0))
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
    counted.sum.numbers shouldBe figures(People(1, 0, 0), None, None)
    counted.programmes.head.figures shouldBe counted.sum
    // 1 × 0.9 = 0.9 -> 0.
    counted.method.numbers shouldBe figures(People.Zero, None, None)
    counted.exact.numbers shouldBe distinct(2, 1, 1, People.Zero)
    counted.content shouldBe Map(Articles -> 2L)
    counted.newUnknown shouldBe 0
    counted.partsAdded shouldBe empty
    // Other, who is new, and Third are not the whole's; nor can its 1 editor and page hold the 5
    // and the 50 typed, and it has nobody who signed up, no organisers and no partnerships.
    counted.peopleNotAdded.map(of => of.metric -> of.n) shouldBe
      Vector(Metric.Editors -> 1, Metric.NewEditors -> 1, Metric.NonEditors -> 1)
    counted.partsNotAdded.map(of => of.metric -> of.n) should contain theSameElementsAs
      Part.typed.toVector
    counted.doubtful(None) should contain theSameElementsAs
      OfPeople ++ Vector(Metric.Organisers, Metric.Partnerships, Articles)
  }

  it should "be added to the sums, and told, when the other was not counted" in {
    val failed = Incomplete.Nothing.copy(failed = Vector(Whole.activity))
    val elsewhere = year(Usual, Part)
    for counted <- Vector(yearOf(Usual, failed, Part), elsewhere) do
      // Editors: 2 and the 5 typed, of whom Other is new; non-editors: Third and the 6 typed.
      counted.sum.numbers shouldBe figures(People(6, 1, 7), Some(40), Some(40))
      counted.exact.typed shouldBe People(5, 0, 6)
      counted.content shouldBe Map(Articles -> 51L)
      counted.newUnknown shouldBe 5
      counted.partsAdded.map(_.id) shouldBe Vector("part")
  }

  it should "be told when its people are in the figures of another programme" in {
    val affiliate = Usual.copy(programmes = Vector(Contests, programme("courses")))
    val top = named("top", "courses")
    val middle = named("middle", within = "top")
    val inner = named("inner", within = "middle")
    val own = named("own", "courses", within = "top")
    val counted = year(affiliate, Vector(top, middle, inner, own).map(count(_, Set(One)))*)
    counted.partsElsewhere shouldBe Vector(
      PartElsewhere(middle, top, Set.empty),
      PartElsewhere(inner, top, Set.empty)
    )
    // The top was not counted, so the middle one brings its own people, and those of the inner.
    year(affiliate, count(middle), count(inner)).partsElsewhere shouldBe empty
  }

  it should "make what is typed for it doubtful in its own programme, which lacks it" in {
    val affiliate = Usual.copy(programmes = Vector(Contests, programme("courses")))
    val whole = count(named("whole"), files = photos(5))
    def part(metric: Metric) =
      count(named("part", "courses", within = "whole"), typed = Map(metric -> 5))
    def doubtful(counted: YearCount, of: String) = counted.doubtful(Some(Set(of)))
    // The whole counts files, so the part's are told of nowhere but by the programme.
    val files = year(affiliate, whole, part(Metric.Files))
    doubtful(files, "courses") should contain(Metric.Files)
    doubtful(files, "contests") shouldBe empty
    files.doubtful(None) shouldBe empty
    // It has no organisers, so both programmes and the year lack these.
    val organisers = year(affiliate, whole, part(Metric.Organisers))
    for of <- Vector("courses", "contests") do
      doubtful(organisers, of) should contain(Metric.Organisers)
    organisers.doubtful(None) shouldBe Set(Metric.Organisers)
    // Together the two programmes lack nothing of a part.
    files.doubtful(Some(Set("courses", "contests"))) shouldBe empty
  }

  it should "stay out when what it is within is itself part of a counted one" in {
    val middle = named("middle", within = "whole")
    val inner = count(named("inner", within = "middle"), Set(One, Other))
    val gaps = Vector(
      Incomplete.Nothing.copy(failed = Vector(middle)),
      Incomplete.Nothing.copy(notBegun = Vector(middle))
    )
    for gap <- gaps do
      val counted = yearOf(Usual, gap, Whole, inner)
      counted.sum.people shouldBe People(1, 0, 0)
      counted.exact.editors shouldBe 2
      counted.partsAdded shouldBe empty
  }

  it should "stay out through one of another year, by the register" in {
    val middle = named("middle", within = "top")
    val top = count(named("top"), accounts(10))
    val inner = count(named("inner", within = "middle"), Set(One, Other, Third, "FourthUser"))
    val counted = yearBeside(Vector(middle), Usual, Incomplete.Nothing, top, inner)
    // The 4 are in the 10 already: not 14.
    counted.sum.people shouldBe People(10, 0, 0)
    counted.partsAdded shouldBe empty
  }

  /** A whole of typed numbers alone, and the national part of it, which was counted. */
  private def typedWhole(typed: (Metric, Long)*): ActivityCount =
    count(named("whole"), typed = typed.toMap)

  private val National = count(
    named("national", within = "whole"),
    Set(One, Other),
    Set(Other),
    Set(Third),
    created = (1 to 6).map(page(_)).toSet,
    improved = Set(page(7)),
    files = Set(FileKey(Commons, "File:A.jpg"))
  )

  it should "be in what the other types, metric by metric, and not joined again" in {
    val counted = year(Usual, typedWhole(Articles -> 1528), National)
    // The 6 created are in the 1,528; the page improved and the file are in no typed number.
    val content = Map[Metric, Long](Articles -> 1528, Improved -> 1, Metric.Files -> 1)
    counted.content shouldBe content
    counted.programmes.head.content shouldBe content
    counted.exact.numbers shouldBe distinct(2, 1, 1, People.Zero)

    val files = year(Usual, typedWhole(Metric.Files -> 40, Improved -> 3), National)
    files.content shouldBe Map(Articles -> 6L, Improved -> 3L, Metric.Files -> 40L)
  }

  it should "be in the people the other types, each metric by itself" in {
    val editors = Metric.Editors -> 330L
    val all = typedWhole(editors, Metric.NewEditors -> 30, Metric.NonEditors -> 20)
    val counted = year(Usual, all, National)
    counted.exact.numbers shouldBe distinct(0, 0, 0, People(300, 30, 20))
    counted.exact.of(Metric.Participants) shouldBe Some(350)

    // The new are not typed: Other is known to be one of the 330, and Third signed up beside them.
    val some = year(Usual, typedWhole(editors), National).exact
    some.numbers shouldBe distinct(0, 1, 1, People(330, 0, 0))
    OfPeople.map(some.of(_)) shouldBe Vector(331, 330, 1, 329, 1).map(n => Some(n.toLong))

    // Only who signed up is typed: the editors are joined.
    year(Usual, typedWhole(Metric.NonEditors -> 20), National).exact.numbers shouldBe
      distinct(2, 1, 0, People(0, 0, 20))
  }

  it should "leave in what a third activity has too" in {
    val third = count(
      named("third"),
      Set(One),
      signedUp = Set(Other),
      created = Set(page(1)),
      improved = Set(page(2), page(8))
    )
    val whole = typedWhole(Articles -> 1528, Metric.Editors -> 330, Metric.NewEditors -> 30)
    val counted = year(Usual, whole, National, third)
    // Page 1 by the third; page 2 was created in the part, so it is in the 1,528 and not improved;
    // pages 7 and 8 were improved.
    counted.content shouldBe Map(Articles -> 1529L, Improved -> 2L, Metric.Files -> 1L)
    // One by the third; Other edited in the part, so is no non-editor; Third signed up there.
    counted.exact.numbers shouldBe distinct(1, 0, 1, People(300, 30, 0))
  }

  it should "leave a person new who edited in a third activity, not new there" in {
    val whole = typedWhole(Metric.Editors -> 330, Metric.NewEditors -> 30)
    val counted = year(Usual, whole, National, count(named("third"), Set(Other)))
    // Other is an editor by the third, and new by the part, though the part's own are in the 330.
    counted.exact.numbers shouldBe distinct(1, 1, 1, People(300, 30, 0))
  }

  it should "contradict too small a typed number, which is told, and give no negative" in {
    val part = count(named("part", within = "whole"), accounts(5), accounts(5), files = photos(4))
    val targets = Vector(target(Metric.ReturningEditors, None, Basis.Exact))
    val whole = typedWhole(Metric.Editors -> 3, Metric.Files -> 4)
    val counted = year(Usual.copy(targets = targets), whole, part)
    // 3 editors less the 5 new of the part would be -2 returning; 4 files are 4.
    counted.exact.of(Metric.ReturningEditors) shouldBe None
    counted.exact.of(Metric.Editors) shouldBe Some(3)
    counted.targets.map(row => row.reached -> row.exact) shouldBe Vector(None -> None)
    counted.typedTooLow shouldBe Vector(TypedNumber(whole.activity, Metric.Editors))
  }

  it should "not contradict a number typed beside the other's own count" in {
    val part = count(named("part", within = "whole"), accounts(5))
    def whole(typed: Long) =
      count(named("whole"), accounts(3), typed = Map(Metric.Editors -> typed))
    // Of the part's 5, 3 are the whole's own; the other 2 are among the typed.
    year(Usual, whole(2), part).typedTooLow shouldBe empty
    year(Usual, whole(1), part).typedTooLow.map(_.metric) shouldBe Vector(Metric.Editors)
  }

  it should "have the numbers it types told where the other has none of their kind" in {
    val typed = Map[Metric, Long](
      Metric.Organisers -> 40,
      Metric.Partnerships -> 0,
      Metric.Files -> 7,
      Metric.Other("volunteer_hours") -> 9
    )
    val part = count(named("part", within = "whole"), typed = typed)
    val whole = count(named("whole"), files = photos(7))
    val counted = year(Usual, whole, part)
    // The whole counts as many files, and a typed 0 adds nothing.
    counted.sum.organisers shouldBe None
    counted.partsNotAdded shouldBe Vector(
      PartNumber(part.activity, whole.activity, Metric.Organisers, 40)
    )
    year(
      Usual,
      typedWhole(Metric.Organisers -> 50, Metric.Files -> 9),
      part
    ).partsNotAdded shouldBe empty
    year(Usual, part).partsNotAdded shouldBe empty
  }

  it should "have a number it types told where the other has fewer, counted and typed" in {
    def told(whole: ActivityCount, typed: (Metric, Long)) =
      val part = count(named("part", within = "whole"), typed = Map(typed))
      year(Usual, whole, part).partsNotAdded.map(of => of.metric -> of.n)
    val whole = count(
      named("whole"),
      accounts(3),
      signedUp = Set("ExampleSigner"),
      created = Set(page(1)),
      improved = Set(page(2)),
      typed = Map(Metric.Editors -> 2)
    )
    // 3 and 2 editors, any of the 2 perhaps new; whoever only signed up for the part may be any of
    // the 6, and a page improved in it may be one created in the whole.
    for (metric, held) <- Vector(
        Metric.Editors -> 5L,
        Metric.NewEditors -> 2L,
        Metric.NonEditors -> 6L,
        Articles -> 1L,
        Improved -> 2L
      )
    do
      told(whole, metric -> held) shouldBe empty
      told(whole, metric -> (held + 1)) shouldBe Vector(metric -> (held + 1))
  }

  it should "be in what the other types also as a part of a part, counted or not" in {
    val inner = National.copy(activity = named("inner", within = "middle"))
    val middle = named("middle", within = "whole")
    val whole = typedWhole(Articles -> 1528)
    // The middle one's own typed pages are in no total, so they hold nothing.
    val counted = count(middle, typed = Map(Articles -> 100, Metric.Files -> 100))
    year(Usual, whole, counted, inner).content shouldBe
      Map(Articles -> 1528L, Improved -> 1L, Metric.Files -> 1L)
    val failed = Incomplete.Nothing.copy(failed = Vector(middle))
    yearOf(Usual, failed, whole, inner).content(Articles) shouldBe 1528
  }

  it should "be joined in the row of a programme that does not have the other's numbers" in {
    val affiliate = Usual.copy(programmes = Vector(Contests, programme("courses")))
    val part = National.copy(activity = named("national", "courses", "whole"))
    val counted = year(affiliate, typedWhole(Articles -> 1528), part)
    counted.programmes.map(_.content(Articles)) shouldBe Vector(1528L, 6L)
    counted.content(Articles) shouldBe 1528
  }

  "The people of a part whom its whole lacks" should "be told, as many as they are" in {
    val month = count(named("month"), signedUp = Set("ExampleSigner"))
    val week = count(named("week", within = "month"), accounts(3))
    val counted = year(Usual, month, week)
    counted.sum.of(Metric.Participants) shouldBe Some(1)
    counted.method.of(Metric.Participants) shouldBe Some(0)
    counted.exact.of(Metric.Participants) shouldBe Some(4)
    counted.peopleNotAdded shouldBe
      Vector(PartPeople(month.activity, Vector(week.activity), Metric.Editors, 3))
    counted.doubtful(None) shouldBe
      Set(Metric.Editors, Metric.Participants, Metric.ReturningEditors)
    counted.incomplete shouldBe Incomplete.Nothing
  }

  it should "be told where the whole has only pages typed, and no people" in {
    val counted = year(Usual, typedWhole(Articles -> 1528), National)
    counted.sum.of(Metric.Editors) shouldBe None
    counted.exact.of(Metric.Editors) shouldBe Some(2)
    counted.peopleNotAdded.map(of => of.metric -> of.n) shouldBe
      Vector(Metric.Editors -> 2, Metric.NewEditors -> 1, Metric.NonEditors -> 1)
  }

  it should "not be told of a metric that the whole types, nor when it has them all" in {
    val people = Vector(Metric.Editors -> 330L, Metric.NewEditors -> 30L, Metric.NonEditors -> 20L)
    year(Usual, typedWhole(people*), National).peopleNotAdded shouldBe empty
    year(Usual, typedWhole(people.take(2)*), National).peopleNotAdded.map(_.metric) shouldBe
      Vector(Metric.NonEditors)
    val whole = count(named("whole"), Set(One, Other, Third), Set(Other))
    // Third signed up for the part and edited in the whole.
    year(Usual, whole, National).peopleNotAdded shouldBe empty
    year(Usual, National).peopleNotAdded shouldBe empty
  }

  it should "be each one person over several parts, and no signer who edited in one" in {
    val middle = count(named("middle", within = "whole"), Set(One, Other))
    val inner = count(named("inner", within = "middle"), Set(Other), signedUp = Set(One, Third))
    val none = count(named("none", within = "whole"), Set(One))
    val whole = count(named("whole"), Set(One))
    year(Usual, whole, middle, inner, none).peopleNotAdded shouldBe Vector(
      PartPeople(whole.activity, Vector(middle.activity, inner.activity), Metric.Editors, 1),
      PartPeople(whole.activity, Vector(inner.activity), Metric.NonEditors, 1)
    )
  }

  it should "be no signer who edited in another activity of the year" in {
    val whole = count(named("whole"), Set(One))
    val part = count(named("part", within = "whole"), signedUp = Set(Other, Third))
    val beside = count(named("beside"), Set(Other))
    val counted = year(Usual, whole, part, beside)
    counted.exact.of(Metric.NonEditors) shouldBe Some(1)
    counted.peopleNotAdded shouldBe
      Vector(PartPeople(whole.activity, Vector(part.activity), Metric.NonEditors, 1))
    year(
      Usual,
      whole,
      part,
      count(named("beside"), Set(Other, Third))
    ).peopleNotAdded shouldBe empty
  }

  it should "make the figures of both programmes doubtful, and of no third" in {
    val affiliate =
      Usual.copy(programmes = Vector(Contests, programme("courses"), programme("talks")))
    val part = count(named("part", "courses", within = "whole"), Set(One, Other))
    val counted =
      year(affiliate, count(named("whole"), Set(One)), part, count(named("c", "talks"), Set(One)))
    for id <- Vector("contests", "courses") do
      counted.doubtful(Some(Set(id))) should contain(Metric.Editors)
    counted.doubtful(Some(Set("talks"))) shouldBe empty
  }

  it should "keep the mark of a programme that lacks a signer who edited in another" in {
    val affiliate = Usual.copy(programmes = Vector(Contests, programme("courses")))
    val whole = count(named("whole"), Set(One))
    val part = count(named("part", within = "whole"), signedUp = Set(Other))
    val beside = count(named("beside", "courses"), Set(Other))
    val counted = year(affiliate, whole, part, beside)
    counted.exact.of(Metric.NonEditors) shouldBe Some(0)
    counted.peopleNotAdded shouldBe empty
    counted.doubtful(None) shouldBe empty
    counted.doubtful(Some(Set("contests"))) shouldBe Set(Metric.NonEditors, Metric.Participants)
    counted.doubtful(Some(Set("courses"))) shouldBe empty
    counted.programmes.flatMap(_.peopleNotAdded) shouldBe
      Vector(PartPeople(whole.activity, Vector(part.activity), Metric.NonEditors, 1))
  }

  "A number of the content" should "be known by what is in it, counted or typed" in {
    val both = Set(Origin.Counted, Origin.Typed)
    def origins(counts: ActivityCount*) = year(Usual, counts*).origins.get(Metric.Files)
    val part = count(named("part", within = "whole"), files = photos(2))
    val typedPart = count(named("part", within = "whole"), typed = Map(Metric.Files -> 5))
    val typed = count(named("whole"), typed = Map(Metric.Files -> 9))
    val counted = count(named("whole"), files = photos(4))
    origins(typed, part) shouldBe Some(Set(Origin.Typed))
    origins(counted, typedPart) shouldBe Some(Set(Origin.Counted))
    origins(typed, count(named("other"), files = photos(1))) shouldBe Some(both)
    origins(count(named("other"))) shouldBe None
  }

  "The directions" should "be the method's figures before they are added" in {
    val affiliate = Affiliate(
      Vector(Contests, programme("courses"), programme("talks", direction = "learning")),
      Vector(Content, direction(1, 1, 1, 10, "learning")),
      Vector.empty
    )
    val counted = year(
      affiliate,
      count(named("a"), accounts(40)),
      count(named("b", "courses"), typed = Map(Metric.Editors -> 30)),
      count(named("c", "talks"), typed = Map(Metric.Editors -> 14))
    )
    // (40 + 30) × 0.9 = 63 -> 60, and 14 -> 10.
    counted.directions.map(_.figures.people) shouldBe Vector(People(60, 0, 0), People(10, 0, 0))
    counted.directions.map(_.newUnknown) shouldBe Vector(30, 14)
    counted.method.people shouldBe People(70, 0, 0)
  }

  /** Accounts by their numbers. */
  private def people(numbers: Int*): Set[String] = numbers.map(at => s"ExampleUser$at").toSet

  /** A contest of many countries, the part of one country in a programme of another direction, and
    * a talk of that programme: 124 of the part's 138 editors are the contest's too.
    */
  private val World = count(
    named("world", "international"),
    accounts(200),
    accounts(50),
    files = photos(10),
    typed = Map(Metric.Organisers -> 12)
  )
  private val Country = count(
    named("country", "national", within = "world"),
    people((1 to 124) ++ (1001 to 1014)*),
    files = photos(8),
    typed = Map(Metric.Organisers -> 5)
  )
  private val Talk = count(named("talk", "national"), people(1101 to 1110*))
  private val OfCountry = programme("national", direction = "learning")
  private val TwoDirections = Affiliate(
    Vector(programme("international", overlap = 0.8), OfCountry),
    Vector(Content, direction(1, 1, 1, 10, "learning")),
    Vector.empty
  )

  "The year and its directions" should "have a part of another programme's activity once" in {
    val counted = year(TwoDirections, World, Country, Talk)
    // 200 + 10; the part's 14 whom the contest lacks are in the exact count alone.
    counted.sum.numbers shouldBe figures(People(160, 50, 0), Some(12), None)
    counted.exact.numbers shouldBe distinct(224, 50, 0, People.Zero)
    // 200 × 0.8 = 160, less 50 new; 110 × 0.9 = 99 -> 100, 45 -> 50, 12 × 0.5 = 6 -> 10.
    counted.directions.map(_.figures.numbers) shouldBe Vector(
      figures(People(100, 50, 0), Some(10), None),
      figures(People(10, 0, 0), None, None)
    )
    counted.method.numbers shouldBe figures(People(110, 50, 0), Some(10), None)
    counted.content shouldBe Map(Metric.Files -> 10L)
    // What the directions are made of.
    counted.programmes.map(_.figures.numbers) shouldBe Vector(
      figures(People(110, 50, 0), Some(12), None),
      figures(People(10, 0, 0), None, None)
    )
    counted.programmes.map(_.content) shouldBe
      Vector(Map(Metric.Files -> 10L), Map(Metric.Files -> 8L))
  }

  "A target" should "be compared with what its programme has, before the direction's coefficients" in {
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
        Vector[(Option[Long], Option[Long])](
          (Some(50), Some(60)),
          (Some(50), None),
          (Some(2), None),
          (Some(50), Some(61)),
          (Some(30), None),
          (Some(3), None)
        )
      )
      .map { case (of, (reached, exact)) => TargetRow(of, reached, exact, None, None) }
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
      people.map((_, n) => Some(n) -> Some(n))
    // The basis matters only for people: 20 × 0.5 = 10 by the method.
    counted.targets.last shouldBe TargetRow(affiliate.targets.last, Some(10), None, None, None)
  }

  private def pagesTarget(project: String, programme: Option[String]): Target =
    Target(2025, TargetMetric.Pages(project), programme, 1000, Basis.Method)

  it should "be compared with the pages created and improved together, each page once" in {
    val affiliate = Affiliate(
      Vector(Contests, programme("courses")),
      Vector(Content),
      Vector(
        pagesTarget("wikipedia", None),
        pagesTarget("wikipedia", Some("courses")),
        pagesTarget("wikiquote", None)
      )
    )
    val counted = year(
      affiliate,
      count(named("a"), created = (1 to 600).map(page(_)).toSet),
      count(
        named("b", "courses"),
        improved = (501 to 1100).map(page(_)).toSet,
        typed = Map(Metric.PagesImproved("wikipedia") -> 7)
      )
    )
    // 600 created, 500 of the others improved and 7 typed; nobody looked for the last project.
    counted.targets.map(_.reached) shouldBe Vector(Some(1107), Some(607), None)
    counted.targets.map(_.exact) shouldBe Vector(None, None, None)
    val onlyImproved = count(named("a"), improved = Set(page(1)))
    year(affiliate, onlyImproved).targets.head.reached shouldBe Some(1)
  }

  /** What was reached of targets of the national programme for `metrics`. */
  private def reachedIn(of: Affiliate, basis: Basis, counts: ActivityCount*)(
      metrics: Metric*
  ): Vector[Option[Long]] =
    val targets = metrics.toVector.map(target(_, Some("national"), basis))
    year(of.copy(targets = targets), counts*).targets.map(_.reached)

  it should "be compared with all who took part, those counted in another programme too" in {
    // The contest alone: 138 editors, whom the programme's row leaves out.
    reachedIn(TwoDirections, Basis.Method, World, Country)(Metric.Participants) shouldBe
      Vector(Some(138))
    val metrics = Vector(Metric.Participants, Metric.Organisers, Metric.Files)
    reachedIn(TwoDirections, Basis.Method, World, Country, Talk)(metrics*) shouldBe
      Vector(Some(148), Some(5), Some(8))
    reachedIn(TwoDirections, Basis.Exact, World, Country, Talk)(Metric.Editors) shouldBe
      Vector(Some(148))
    // By the programme's own coefficient: 148 × 0.5 = 74.
    val half = TwoDirections.copy(programmes =
      Vector(TwoDirections.programmes.head, OfCountry.copy(overlap = 0.5))
    )
    reachedIn(half, Basis.Method, World, Country, Talk)(Metric.Editors) shouldBe Vector(Some(74))
  }

  it should "have what is typed for a part of another programme's activity, by each basis" in {
    val typed = Country.copy(typed =
      Map(Metric.Editors -> 6, Metric.NewEditors -> 2, Metric.Files -> 4, Metric.Partnerships -> 3)
    )
    reachedIn(TwoDirections, Basis.Method, World, typed)(
      Metric.Editors,
      Metric.NewEditors,
      Metric.Files,
      Metric.Partnerships
    ) shouldBe Vector(Some(144), Some(2), Some(12), Some(3))
    reachedIn(TwoDirections, Basis.Exact, World, typed)(Metric.Editors) shouldBe Vector(Some(144))
  }

  it should "leave out a part of an activity of its own programme, as its row does" in {
    val region = count(named("region", "national", within = "country"), people(1 to 9*))
    // Within the country's, itself within the world's; and within the talk alone.
    reachedIn(TwoDirections, Basis.Method, World, Country, region)(Metric.Editors) shouldBe
      Vector(Some(138))
    val ofTalk = region.copy(activity = named("region", "national", within = "talk"))
    reachedIn(TwoDirections, Basis.Method, Talk, ofTalk)(Metric.Editors) shouldBe Vector(Some(10))
    // Through one of another programme it is still within its own.
    val through = Vector(
      count(named("top", "national"), accounts(20)),
      count(named("middle", "international", within = "top"), accounts(9)),
      count(named("inner", "national", within = "middle"), accounts(5))
    )
    reachedIn(TwoDirections, Basis.Method, through*)(Metric.Editors) shouldBe Vector(Some(20))
  }

  /** Everything of the national programme, whatever it is within. */
  private def ofNational(affiliate: Affiliate, counts: ActivityCount*): InAll =
    year(affiliate, counts*).programmes.last.inAll

  "All that a programme has" should "tell how many of it count under other programmes" in {
    val international = TwoDirections.programmes.head
    val inAll = ofNational(TwoDirections, World, Country, Talk)
    inAll.of(Metric.Participants) shouldBe Some(148)
    // Not the 14 whom the world's contest lacks, nor the 10 of the talk.
    inAll.underOthers shouldBe Map(
      Metric.Participants -> UnderOthers(124, Vector(international)),
      Metric.Editors -> UnderOthers(124, Vector(international)),
      Metric.ReturningEditors -> UnderOthers(124, Vector(international)),
      Metric.Organisers -> UnderOthers(5, Vector(international)),
      Metric.Files -> UnderOthers(8, Vector(international))
    )
    inAll.exactUnderOthers.get(Metric.Editors) shouldBe
      Some(UnderOthers(124, Vector(international)))
    ofNational(TwoDirections, Talk).underOthers shouldBe empty
  }

  it should "tell them by the programme's coefficient, so that the rest is its own" in {
    val half = TwoDirections.copy(programmes =
      Vector(TwoDirections.programmes.head, OfCountry.copy(overlap = 0.8))
    )
    val inAll = ofNational(half, World, Country)
    // 138 × 0.8 = 110.4 and 14 × 0.8 = 11.2.
    inAll.of(Metric.Editors) shouldBe Some(110)
    inAll.underOthers(Metric.Editors).n shouldBe 99
    inAll.exactUnderOthers(Metric.Editors).n shouldBe 124
  }

  it should "take whom the other types for its own, and leave a number without room there" in {
    val typed = count(
      named("world", "international"),
      typed = Map(Metric.Editors -> 500, Metric.Files -> 3)
    )
    val part = Country.copy(typed = Map(Metric.Organisers -> 5, Metric.Partnerships -> 1))
    val inAll = ofNational(TwoDirections, typed, part)
    inAll.underOthers(Metric.Editors).n shouldBe 138
    // It types 3 files alone, and none of the other 5 is in any total.
    inAll.underOthers(Metric.Files).n shouldBe 3
    // The other has no organisers, so these are in no total of the year.
    inAll.of(Metric.Organisers) shouldBe Some(5)
    inAll.underOthers.get(Metric.Organisers) shouldBe None
  }

  it should "tell of no more than the other types, when its part has more" in {
    val typed = count(named("world", "international"), typed = Map(Metric.Editors -> 100))
    val inAll = ofNational(TwoDirections, typed, Country)
    inAll.of(Metric.Editors) shouldBe Some(138)
    for metric <- Vector(Metric.Participants, Metric.Editors, Metric.ReturningEditors) do
      withClue(s"${metric.id}: ") {
        inAll.underOthers(metric).n shouldBe 100
        inAll.exactUnderOthers(metric).n shouldBe 100
      }
    // Whom it found itself have room beside its number: 124 of them, and 10 of the other 14.
    val both = World.copy(typed = Map(Metric.Editors -> 10))
    ofNational(TwoDirections, both, Country).underOthers(Metric.Editors).n shouldBe 134
    // By the programme's coefficient: (138 - 38) × 0.5.
    val half = TwoDirections.copy(programmes =
      Vector(TwoDirections.programmes.head, OfCountry.copy(overlap = 0.5))
    )
    ofNational(half, typed, Country).underOthers(Metric.Editors).n shouldBe 50
  }

  it should "take no coefficient of who only signed up, of whom the other types fewer" in {
    val half = TwoDirections.copy(programmes =
      Vector(TwoDirections.programmes.head, OfCountry.copy(overlap = 0.5))
    )
    val world = count(named("world", "international"), typed = Map(Metric.NonEditors -> 10))
    val part = count(
      named("country", "national", within = "world"),
      people(1 to 20*),
      signedUp = people(101 to 130*)
    )
    val inAll = ofNational(half, world, part)
    // 20 × 0.5 editors and all 30 others.
    inAll.of(Metric.Participants) shouldBe Some(40)
    // The others count there as the 10 that it types.
    inAll.underOthers(Metric.NonEditors).n shouldBe 10
    inAll.underOthers(Metric.Participants).n shouldBe 10
    // Of the editors too it types fewer: 5 of the 20, so 0.5 of 5 beside the 10.
    val both = world.copy(typed = Map(Metric.Editors -> 5, Metric.NonEditors -> 10))
    ofNational(half, both, part).underOthers(Metric.Participants).n shouldBe 12
  }

  it should "not take a page that stays the programme's own from those that count elsewhere" in {
    val world = count(named("world", "international"), created = Set(page(1)))
      .copy(typed = Map(Articles -> 0))
    val country = count(
      named("country", "national", within = "world"),
      created = Set(page(1), page(2))
    )
    def under(own: ActivityCount) =
      ofNational(TwoDirections, world, country, own).pagesUnderOthers.view.mapValues(_.n).toMap
    // The second page counts as improved here, whatever the other types.
    under(count(named("talk", "national"), improved = Set(page(2)))) shouldBe Map("wikipedia" -> 1)
    // Without that it counts nowhere, for which the other has no room.
    under(count(named("talk", "national"))) shouldBe Map("wikipedia" -> 1)
    val again = count(named("talk", "national"), created = Set(page(2)))
    ofNational(TwoDirections, world, country, again).underOthers(Articles).n shouldBe 1
  }

  it should "tell what counts elsewhere where the rest counts as something else" in {
    val world = count(
      named("world", "international"),
      people(1 to 10*),
      created = Set(page(1)),
      improved = Set(page(2))
    )
    val country =
      count(
        named("country", "national", within = "world"),
        people(1 to 3*),
        signedUp = people(4 to 5*),
        created = Set(page(1)),
        improved = Set(page(2))
      )
    // Its own: two who edited there signed up here, and the page created there was improved here.
    val talk =
      count(named("talk", "national"), signedUp = people(1 to 2*), improved = Set(page(1)))
    val inAll = ofNational(TwoDirections, world, country, talk)
    inAll.of(Improved) shouldBe Some(1)
    inAll.underOthers(Improved).n shouldBe 1
    // Of the two pages together the first is its own too, so only the second counts elsewhere.
    inAll.pagesUnderOthers.view.mapValues(_.n).toMap shouldBe Map("wikipedia" -> 1)
    inAll.exact.of(Metric.NonEditors) shouldBe Some(2)
    inAll.exactUnderOthers(Metric.NonEditors).n shouldBe 2
  }

  it should "tell of returning editors elsewhere though the coefficient cuts the new there" in {
    val half = TwoDirections.copy(programmes =
      Vector(TwoDirections.programmes.head, OfCountry.copy(overlap = 0.5))
    )
    // Of the 40 of the world's contest 30 are new; the talk has 50 more, none of them new.
    val part =
      count(named("country", "national", within = "world"), people(1 to 40*), people(1 to 30*))
    val talk = count(named("talk", "national"), people(1001 to 1050*))
    val inAll = ofNational(half, World, part, talk)
    // 90 × 0.5 - 30 = 15, and without the part 50 × 0.5 = 25.
    inAll.of(Metric.ReturningEditors) shouldBe Some(15)
    // 10 of the 60 who are not new: a sixth of 15, 2.5.
    inAll.underOthers(Metric.ReturningEditors).n shouldBe 3
  }

  it should "name each of the other programmes, for what counts there" in {
    val affiliate = TwoDirections.copy(programmes =
      Vector(TwoDirections.programmes.head, programme("photos"), OfCountry)
    )
    val album = count(named("album", "photos"), files = photos(3))
    val pictures = count(named("pictures", "national", within = "album"), files = photos(2))
    val under = ofNational(affiliate, World, Country, album, pictures).underOthers
    under(Metric.Editors).programmes.map(_.id) shouldBe Vector("international")
    under(Metric.Files).programmes.map(_.id) shouldBe Vector("international", "photos")
  }

  it should "have a part whole through three programmes, and name the outermost" in {
    val affiliate = TwoDirections.copy(programmes =
      Vector(TwoDirections.programmes.head, programme("photos"), OfCountry)
    )
    val middle = count(named("middle", "photos", within = "world"), people(1 to 20*))
    val inner = count(
      named("inner", "national", within = "middle"),
      people((11 to 30) ++ (1001 to 1003)*),
      typed = Map(Metric.Organisers -> 2)
    )
    val counted = year(affiliate, World, middle, inner)
    val photos = counted.programmes(1).inAll
    val national = counted.programmes.last.inAll
    national.of(Metric.Editors) shouldBe Some(23)
    // Of the world's contest, which has 11 to 30, and not of the middle one.
    national.underOthers(Metric.Editors) shouldBe
      UnderOthers(20, Vector(affiliate.programmes.head))
    national.of(Metric.Organisers) shouldBe Some(2)
    photos.of(Metric.Editors) shouldBe Some(20)
    photos.of(Metric.Organisers) shouldBe None
    counted.partsNotAdded shouldBe empty
  }

  it should "count nothing elsewhere when the other programme's activity was not counted" in {
    val failed = Incomplete.Nothing.copy(failed = Vector(World.activity))
    val counted = yearOf(TwoDirections, failed, Country)
    val national = counted.programmes.last
    national.inAll.of(Metric.Editors) shouldBe Some(138)
    national.inAll.of(Metric.Organisers) shouldBe Some(5)
    national.inAll.underOthers shouldBe empty
    national.inAll.exactUnderOthers shouldBe empty
    counted.sum.people.editors shouldBe 138
  }

  it should "tell which numbers of its parts it lacks, whether or not the year has them" in {
    val region =
      count(named("region", "national", within = "country"), typed = Map(Metric.Organisers -> 3))
    val bare = Country.copy(typed = Map.empty)
    val counted = year(TwoDirections, World, bare, region)
    counted.partsNotAdded shouldBe empty
    counted.programmes.last.inAll.partsNotAdded shouldBe
      Vector(PartNumber(region.activity, bare.activity, Metric.Organisers, 3))
    counted.doubtfulInAll("national") shouldBe Set(Metric.Organisers)
  }

  it should "be doubtful for its own reasons alone, each of them told" in {
    val counted = year(TwoDirections, World, Country, Talk)
    counted.doubtful(Some(Set("national"))) should contain(Metric.Editors)
    counted.doubtfulInAll("national") shouldBe empty
    // Its own whole lacks two editors of the region, whom the world's contest has.
    val region = count(named("region", "national", within = "country"), people(150, 151))
    val lacking = year(TwoDirections, World, Country, region)
    lacking.doubtfulInAll("national") shouldBe
      Set(Metric.Editors, Metric.Participants, Metric.ReturningEditors)
    lacking.programmes.last.inAll.peopleNotAdded shouldBe
      Vector(PartPeople(Country.activity, Vector(region.activity), Metric.Editors, 2))
    // The whole is the other programme's, so the number of the part is missing there alone.
    val organisers = count(named("bare", "international"), files = photos(1))
    val part =
      count(named("part", "national", within = "bare"), typed = Map(Metric.Organisers -> 2))
    val without = year(TwoDirections, organisers, part)
    without.doubtfulInAll("international") should contain(Metric.Organisers)
    without.doubtfulInAll("national") shouldBe empty
    // 10 × 0.5 = 5 editors, of whom 8 are new.
    val low = TwoDirections.copy(programmes =
      Vector(TwoDirections.programmes.head, OfCountry.copy(overlap = 0.5))
    )
    val tooLow = year(low, World, Country.copy(editors = accounts(10), newEditors = accounts(8)))
    tooLow.overlapTooLow shouldBe empty
    tooLow.programmes.last.inAll.overlapTooLow shouldBe true
    tooLow.doubtfulInAll("national") should contain(Metric.Editors)
  }

  private def reading(id: String, readings: (String, Reading)*): Activity =
    named(id).copy(sources = Example.activity(readings*).sources)

  private def reached(count: ActivityCount, metrics: Metric*): Vector[Option[Long]] =
    val targets = metrics.toVector.map(target(_, Some("contests")))
    year(Usual.copy(targets = targets), count).targets.map(_.reached)

  "What nothing counted or typed" should "be not known, for a target and for a total" in {
    val metrics = OfPeople ++
      Vector(Metric.Organisers, Metric.Partnerships, Articles, Metric.Files, Metric.Objects)
    val nothing = count(named("a"), typed = Map(Metric.Other("volunteer_hours") -> 9))
    reached(nothing, metrics*).flatten shouldBe empty
    val counted = year(
      Usual.copy(targets = metrics.map(target(_)) ++ metrics.map(target(_, None, Basis.Exact))),
      nothing
    )
    counted.targets.flatMap(row => row.reached ++ row.exact) shouldBe empty
    counted.method shouldBe Figures.Nothing
    counted.content shouldBe empty
  }

  it should "be not known in each figure of the people" in {
    val counted = year(Usual, count(named("a"), typed = Map(Metric.Organisers -> 3)))
    val all = Vector(counted.sum, counted.method, counted.programmes.head.figures)
    for figures <- all; metric <- OfPeople do figures.of(metric) shouldBe None
    for metric <- OfPeople do
      counted.exact.of(metric) shouldBe None
      counted.exact.accounts(metric) shouldBe None
    counted.sum.of(Metric.Organisers) shouldBe Some(3)
  }

  it should "be not known in the row of a part's programme, whose pages are" in {
    val affiliate = Usual.copy(programmes = Vector(Contests, programme("courses")))
    val part = National.copy(activity = named("national", "courses", "whole"))
    val rows = year(affiliate, count(named("whole"), accounts(9)), part).programmes
    OfPeople.flatMap(rows.last.figures.of(_)) shouldBe empty
    rows.last.content(Articles) shouldBe 6
    rows.head.figures.of(Metric.Editors) shouldBe Some(9)
  }

  it should "be not known by the method alone, for people whom it lacks" in {
    val counted = year(Usual, count(named("lost", "misspelt"), Set(One)))
    counted.sum.of(Metric.Editors) shouldBe Some(1)
    counted.method.of(Metric.Editors) shouldBe None
  }

  it should "be not known for the accounts alone where people were only typed" in {
    val counted = year(Usual, count(named("a"), typed = Map(Metric.Editors -> 5)))
    counted.sum.of(Metric.Editors) shouldBe Some(5)
    counted.sum.of(Metric.NewEditors) shouldBe None
    counted.exact.of(Metric.Editors) shouldBe Some(5)
    counted.exact.of(Metric.NewEditors) shouldBe None
    counted.exact.accounts(Metric.Editors) shouldBe None

    val beside = year(Usual, typedWhole(Metric.Editors -> 330), National).exact
    // The part's 2 editors are in the 330, its new one and the one who signed up are known.
    beside.accounts(Metric.Editors) shouldBe None
    beside.accounts(Metric.NewEditors) shouldBe Some(1)
    beside.accounts(Metric.NonEditors) shouldBe Some(1)
  }

  "Targets" should "be bounds for the new and the returning where some were typed without the new" in {
    val affiliate = Usual.copy(targets = OfPeople.map(target(_)))
    def bounds(typed: (Metric, Long)*) =
      year(affiliate, count(named("a"), Set(One), Set(One), typed = typed.toMap)).targets
        .map(_.bound)
    bounds(Metric.Editors -> 5) shouldBe
      Vector(None, None, Some(Bound.AtLeast), Some(Bound.AtMost), None)
    bounds(Metric.Editors -> 5, Metric.NewEditors -> 0).flatten shouldBe empty
  }

  it should "be a 0 where it was typed" in {
    val metrics = Vector(Metric.Organisers, Metric.Partnerships, Articles, Metric.NonEditors)
    val zeros = count(named("a"), typed = metrics.map(_ -> 0L).toMap)
    reached(zeros, metrics*) shouldBe metrics.map(_ => Some(0L))
    val counted = year(Usual, zeros)
    counted.method shouldBe
      Figures(People.Zero, Some(0), Some(0), Set(Metric.Participants, Metric.NonEditors))
    counted.content shouldBe Map(Articles -> 0L)
  }

  it should "be a 0 where a count found nothing" in {
    val pages = count(reading("a", Wikipedia -> Reading.Category("Example", Listed.Auto)))
    year(Usual, pages).content shouldBe Map(Articles -> 0L, Improved -> 0L)
    reached(pages, OfPeople*) shouldBe Vector(Some(0L), Some(0L), Some(0L), Some(0L), None)

    val created = count(reading("a", Wikipedia -> Reading.Template("Example", Listed.Created)))
    year(Usual, created).content shouldBe Map(Articles -> 0L)
    val improved = count(reading("a", Wikipedia -> Reading.Template("Example", Listed.Improved)))
    year(Usual, improved).content shouldBe Map(Improved -> 0L)

    val gallery = count(reading("a", Commons -> Reading.Template("Example", Listed.Auto)))
    year(Usual, gallery).content shouldBe empty

    val pictures = count(reading("a", Commons -> Reading.Category("Example", Listed.Auto)))
    year(Usual, pictures).content shouldBe Map(Metric.Files -> 0L)

    val signUp = count(reading("a", Wikipedia -> Reading.PeoplePage("Example")))
    reached(signUp, OfPeople*) shouldBe Vector(Some(0L), None, None, None, Some(0L))
  }

  it should "be so for the new of editors typed without them" in {
    val typed = count(named("a"), typed = Map(Metric.Editors -> 5))
    reached(typed, Metric.Editors, Metric.NewEditors) shouldBe Vector(Some(5L), None)
  }

  "The edits with a hashtag" should "be in no figure of the year" in {
    val tag = Reading.Hashtag(Hashtag.of("#ExampleWeek").get)
    val week = named("week").copy(sources = Vector(Source(2, "xx.wikipedia", tag)))
    val of = count(week, Set(One)).copy(taggedEdits = 7)
    of.value(Metric.Edits) shouldBe Some(7)
    val counted = year(Usual, of)
    counted.content.keySet shouldBe
      Set(Metric.PagesCreated("wikipedia"), Metric.PagesImproved("wikipedia"))
    counted.sum.people shouldBe People(1, 0, 0)
  }

  "Pages proofread" should "be content once, their validation never, and unknown when unread" in {
    val created = Metric.PagesCreated("wikisource")
    val Scans = "xx.wikisource"
    val scans = Vector(Source(2, Scans, Reading.Proofread(None)))
    val a = count(named("a").copy(sources = scans), Set(One), created = Set(page(1, Scans)))
      .copy(validated = Set(page(3, Scans)))
    val b = count(
      named("b").copy(sources = scans),
      Set(One),
      created = Set(page(1, Scans), page(2, Scans))
    )
    val counted = year(Usual, a, b)
    counted.content shouldBe Map(created -> 2)
    counted.isIncomplete(None, Set(created)) shouldBe false
    val unread = Incomplete.Nothing.copy(notProofread = Vector(b.activity))
    val lacking = yearOf(Usual, unread, a, b.copy(created = Set.empty, notProofread = true))
    lacking.isIncomplete(None, Set(created)) shouldBe true
    lacking.isIncomplete(None, Set(Metric.PagesCreated("wikipedia"))) shouldBe false
  }

  /** The numbers of a contest on `page`, by its `revision`. */
  private def pictured(
      objects: Long,
      first: Long,
      page: Long = 1,
      revision: Long = 7,
      of: Int = 2026
  ): Pictured =
    val contest = ContestKey(Commons, PageId(page), of)
    def number(n: Long) = Some(Set(ContestNumber(contest, RevisionId(revision), n)))
    Pictured(number(objects), number(first), None)

  "The objects of a contest" should "count once for its page, and be added over pages" in {
    val aim = Usual.copy(
      programmes = Vector(Contests, programme("courses")),
      targets = Vector(target(Metric.Objects), target(Metric.ObjectsFirst, Some("courses")))
    )
    val a = count(named("a")).copy(pictured = pictured(61, 11))
    val same = count(named("b", "courses")).copy(pictured = pictured(61, 11))
    val part = count(named("part", within = "a")).copy(pictured = pictured(61, 11))
    val other = count(named("c")).copy(pictured = pictured(5, 2, page = 2))
    val of = year(aim, a, same, part, other)
    def numbers(content: Map[Metric, Long]) =
      Vector(Metric.Objects, Metric.ObjectsFirst).map(content.get)
    numbers(of.content) shouldBe Vector(Some(66), Some(13))
    of.programmes.map(row => numbers(row.content)) shouldBe
      Vector(Vector(Some(66), Some(13)), Vector(Some(61), Some(11)))
    of.targets.map(_.reached) shouldBe Vector(Some(66), Some(11))
  }

  /** The objects and the first ones of the year, then those of each programme. */
  private def objectsOf(of: YearCount): Vector[Vector[Option[Long]]] =
    (of.content +: of.programmes.map(_.content))
      .map(content => Vector(Metric.Objects, Metric.ObjectsFirst).map(content.get))

  private val WithCourses = Usual.copy(programmes = Vector(Contests, programme("courses")))

  private def notAdded(of: YearCount): Vector[(String, String, Metric)] =
    of.contestsNotAdded.map(one => (one.part.id, one.whole.id, one.metric))

  it should "not be added to those of its whole, from another page or another year" in {
    val whole = count(named("whole")).copy(pictured = pictured(61, 11))
    for own <- Vector(pictured(5, 2, page = 2), pictured(5, 2, of = 2025)) do
      val part = count(named("part", within = "whole")).copy(pictured = own)
      val inner = count(named("inner", within = "part")).copy(pictured = pictured(3, 1, page = 3))
      val of = year(WithCourses, inner, part, whole)
      objectsOf(of).take(2) shouldBe Vector.fill(2)(Vector(Some(61), Some(11)))
      notAdded(of) shouldBe Vector(
        ("inner", "whole", Metric.Objects),
        ("inner", "whole", Metric.ObjectsFirst),
        ("part", "whole", Metric.Objects),
        ("part", "whole", Metric.ObjectsFirst)
      )
      of.doubtful(None) shouldBe Set(Metric.Objects, Metric.ObjectsFirst)
  }

  it should "be in the row of a part's own programme, which lacks the whole" in {
    val whole = count(named("whole")).copy(pictured = pictured(61, 11))
    val part =
      count(named("part", "courses", within = "whole")).copy(pictured = pictured(5, 2, page = 2))
    val of = year(WithCourses, whole, part)
    objectsOf(of) shouldBe Vector(
      Vector(Some(61), Some(11)),
      Vector(Some(61), Some(11)),
      Vector(Some(5), Some(2))
    )
    of.doubtful(Some(Set("contests"))) shouldBe Set(Metric.Objects, Metric.ObjectsFirst)
    of.doubtful(Some(Set("courses"))) should contain noneOf (Metric.Objects, Metric.ObjectsFirst)
  }

  it should "be added for the parts where the whole has none, each metric by itself" in {
    val one = count(named("one", within = "whole")).copy(pictured = pictured(5, 2, page = 2))
    val two = count(named("two", within = "whole")).copy(pictured = pictured(3, 1, page = 3))
    val bare = year(Usual, count(named("whole")), one, two)
    objectsOf(bare).head shouldBe Vector(Some(8), Some(3))
    notAdded(bare) shouldBe empty
    // The first ones of the whole are not known, so the year lacks them.
    val older = count(named("whole")).copy(pictured = pictured(61, 11).copy(first = None))
    val lacks = Incomplete.Nothing.copy(firstUnknown = Vector(older.activity))
    val of = yearOf(Usual, lacks, older, one, two)
    of.content(Metric.Objects) shouldBe 61
    notAdded(of).map((_, _, metric) => metric).distinct shouldBe Vector(Metric.Objects)
    of.isIncomplete(None, Set(Metric.Objects)) shouldBe false
    of.isIncomplete(None, Set(Metric.ObjectsFirst)) shouldBe true
  }

  it should "not be told where a part has the number of its whole, or none" in {
    val whole = count(named("whole")).copy(pictured = pictured(61, 11))
    val same = count(named("same", within = "whole")).copy(pictured = pictured(61, 11))
    val none = count(named("none", within = "whole")).copy(pictured = pictured(0, 0, page = 2))
    val of = year(Usual, whole, same, none)
    objectsOf(of).head shouldBe Vector(Some(61), Some(11))
    notAdded(of) shouldBe empty
    of.doubtful(None) shouldBe empty
  }

  it should "be those of the newest revision where two were read" in {
    val older = count(named("a")).copy(pictured = pictured(61, 11))
    val newer = count(named("b")).copy(pictured = pictured(60, 10, revision = 8))
    year(Usual, older, newer).content(Metric.Objects) shouldBe 60
    year(Usual, newer, older).content(Metric.Objects) shouldBe 60
  }

  it should "be held by the number typed for a whole, which may be too low for them" in {
    def whole(n: Long) = count(named("whole"), typed = Map(Metric.Objects -> n))
    val part = count(named("part", within = "whole")).copy(pictured = pictured(61, 11))
    val held = year(Usual, whole(70), part)
    held.content(Metric.Objects) shouldBe 70
    held.typedTooLow shouldBe empty
    year(Usual, whole(60), part).typedTooLow.map(_.metric) shouldBe Vector(Metric.Objects)
    // What is within the part is not added to it.
    val inner = count(named("inner", within = "part")).copy(pictured = pictured(20, 2, page = 2))
    year(Usual, whole(70), part, inner).typedTooLow shouldBe empty
  }

  "Objects not known" should "leave the year incomplete in both numbers of objects" in {
    val lacks = Incomplete.Nothing.copy(objectsUnknown = Vector(named("a")))
    val of = yearOf(Usual, lacks, count(named("b"), Set(One)))
    for metric <- Vector(Metric.Objects, Metric.ObjectsFirst) do
      of.isIncomplete(None, Set(metric)) shouldBe true
      of.contentMetrics(None) should contain(metric)
      of.contentMetrics(Some("contests")) should contain(metric)
    of.isIncomplete(None, Set(Metric.Editors)) shouldBe false
  }

  "What the year lacks" should "be kept by activity, each kind apart, for a programme too" in {
    val incomplete = Incomplete(
      failed = Vector(named("failed"), named("other", "courses")),
      notBegun = Vector(named("later")),
      notFinal = Vector(named("a")),
      objectsUnknown = Vector(named("objects")),
      firstUnknown = Vector(named("photos", "courses")),
      notProofread = Vector(named("scans")),
      waiting = Vector(named("failed")),
      skipped = Vector(named("other", "courses"))
    )
    val counted = yearOf(Usual, incomplete, count(named("a"), Set(One)))
    counted.incomplete shouldBe incomplete
    counted.sum.people shouldBe People(1, 0, 0)
    counted.incomplete.of("contests") shouldBe
      incomplete.copy(
        failed = Vector(named("failed")),
        firstUnknown = Vector.empty,
        skipped = Vector.empty
      )
    counted.incomplete.of("courses") shouldBe
      Incomplete.Nothing.copy(
        failed = Vector(named("other", "courses")),
        firstUnknown = Vector(named("photos", "courses")),
        skipped = Vector(named("other", "courses"))
      )
  }
