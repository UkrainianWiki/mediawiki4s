package ua.org.wikimedia.mediawiki4s.bots.metrics.published.findings

import java.time.{Instant, LocalDate}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund.FundTable
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{
  LargeTable,
  Level,
  NotRead,
  Part,
  PublishedFigure,
  PublishedSum,
  Reason
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.*

class FindingsSpec extends AnyFlatSpec with Matchers:

  private val Tab = "2025 Results"
  private val Contests = "Example contests"
  private val Photos = "Example photos"
  private val Articles = "Example articles"
  private val Libraries = "Example libraries"
  private val Quizzes = "Example quizzes"
  private val Wikipedia = "pages_created:wikipedia"
  private val Improved = "pages_improved:wikipedia"

  private val People = "Example people"

  private val Ours = Affiliate(
    Vector(
      Programme("photos", Photos, "contests", BigDecimal(1), None),
      Programme("articles", Articles, "contests", BigDecimal(1), None),
      Programme("libraries", Libraries, "contests", BigDecimal(1), None),
      Programme("training", "Example training", "people", BigDecimal(1), None)
    ),
    Vector(
      Direction("contests", Contests, BigDecimal("0.9"), BigDecimal("0.5"), BigDecimal("0.9"), 10),
      Direction("people", People, BigDecimal("0.9"), BigDecimal("0.5"), BigDecimal("0.8"), 1)
    ),
    Vector.empty
  )

  private val NoPairs = Pairs(Map.empty, Map.empty)

  private def sum(rows: String*): Option[PublishedSum] =
    Some(PublishedSum(rows.toVector, Vector.empty, None, None))

  private def scaled(times: String, to: Int): Option[PublishedSum] =
    Some(PublishedSum(Vector("Preliminary total"), Vector.empty, Some(BigDecimal(times)), Some(to)))

  /** A figure of the results in the cell `at`. */
  private def cell(
      level: Level,
      name: String,
      metric: String,
      figure: Long,
      at: String,
      made: Option[PublishedSum]
  ): PublishedFigure =
    val direction = Option.when(level != Level.Year)(Contests)
    PublishedFigure(Part.Result, level, name, direction, metric, figure, s"$Tab!$at", None, made)

  private def row(name: String, metric: String, figure: Long, at: String): PublishedFigure =
    cell(Level.Programme, name, metric, figure, at, None)

  private def rowsTotal(
      metric: String,
      figure: Long,
      at: String,
      made: Option[PublishedSum]
  ): PublishedFigure = cell(Level.Rows, Contests, metric, figure, at, made)

  private def total(
      metric: String,
      figure: Long,
      at: String,
      made: Option[PublishedSum]
  ): PublishedFigure = cell(Level.Direction, Contests, metric, figure, at, made)

  private def ofYear(metric: String, figure: Long): PublishedFigure =
    PublishedFigure(Part.Result, Level.Year, "", None, metric, figure, "Table: row", None, None)

  /** Rows of 100, 200 and 300 pages. */
  private val Three = Vector(
    row(Photos, Wikipedia, 100, "G4"),
    row(Articles, Wikipedia, 200, "G5"),
    row(Libraries, Wikipedia, 300, "G6")
  )

  private def found(figures: PublishedFigure*): Vector[Finding] =
    Findings.of(2025, figures.toVector, Some(Vector.empty), NoPairs, Ours, None, Vector.empty)

  private def foundBut(told: String*)(figures: PublishedFigure*): Vector[Finding] =
    val notRead = told.map(NotRead(_, Reason.NotWhole)).toVector
    Findings.of(2025, figures.toVector, Some(notRead), NoPairs, Ours, None, Vector.empty)

  private def ofKind(all: Vector[Finding], kind: FindingKind): Vector[Finding] =
    all.filter(_.kind == kind)

  private def kinds(all: Vector[Finding]): Vector[FindingKind] = all.map(_.kind)

  "A total" should "be told to leave out a row that its formula does not take" in {
    val all = found(Three :+ rowsTotal(Wikipedia, 300, "G7", sum(Photos, Articles))*)
    kinds(all) shouldBe Vector(FindingKind.RowsLeftOut)
    val one = all.head
    (one.level, one.name, one.metric) shouldBe (Level.Rows, Some(Contests), Some(Wikipedia))
    (one.published, one.other) shouldBe (Some(300L), Some(600L))
    one.names shouldBe Vector(Libraries -> 300L)
    (one.place, one.isSmall, one.remarks) shouldBe (Some(s"$Tab!G7"), false, Vector.empty)
  }

  it should "name by the difference the only row that makes it, when the formula is not known" in {
    val all = found(Three :+ rowsTotal(Wikipedia, 500, "G7", None)*)
    all.map(of => (of.kind, of.names)) shouldBe
      Vector(FindingKind.RowsLeftOut -> Vector(Photos -> 100L))
    val unknownName = sum(Photos, Articles, "Example that was renamed")
    found(Three :+ rowsTotal(Wikipedia, 300, "G7", unknownName)*).map(_.names) shouldBe
      Vector(Vector(Libraries -> 300L))
  }

  it should "name the only pair of rows that makes the difference" in {
    val rows = Vector(
      row(Photos, Wikipedia, 100, "G4"),
      row(Articles, Wikipedia, 250, "G5"),
      row(Libraries, Wikipedia, 700, "G6")
    )
    found(rows :+ rowsTotal(Wikipedia, 700, "G7", None)*).map(_.names) shouldBe
      Vector(Vector(Photos -> 100L, Articles -> 250L))
  }

  it should "name no row where several could make the difference, or none does" in {
    val four = Three :+ row(Quizzes, Wikipedia, 300, "G7")
    val several = found(four :+ rowsTotal(Wikipedia, 600, "G8", None)*)
    several.map(of => (of.kind, of.names, of.other, of.remarks)) shouldBe
      Vector((FindingKind.SumDiffers, Vector.empty, Some(900L), Vector(Remark.Several)))
    // A row and a pair of rows, too.
    found(Three :+ rowsTotal(Wikipedia, 300, "G7", None)*).map(of =>
      (of.kind, of.names, of.remarks)
    ) shouldBe Vector((FindingKind.SumDiffers, Vector.empty, Vector(Remark.Several)))
    for wrong <- Vector(599L, 700L) do
      found(Three :+ rowsTotal(Wikipedia, wrong, "G7", None)*).map(of =>
        (of.kind, of.names, of.remarks)
      ) shouldBe Vector((FindingKind.SumDiffers, Vector.empty, Vector.empty))
  }

  it should "be told to take a row away, with the comments of both cells" in {
    val taken = PublishedSum(Vector(Photos, Articles, Libraries), Vector(Articles), None, None)
    val rows = Three.map(of =>
      of.copy(comment = Option.when(of.name == Articles)("Counted under Example photos"))
    )
    val made = rowsTotal(Wikipedia, 400, "G7", Some(taken)).copy(comment = Some("Photos minus"))
    val one = found(rows :+ made*) match
      case Vector(only) => only
      case others       => fail(others.toString)
    one.kind shouldBe FindingKind.RowsTakenAway
    (one.published, one.other, one.names) shouldBe
      (Some(400L), Some(600L), Vector(Articles -> 200L))
    one.comments shouldBe Vector("Photos minus", "Counted under Example photos")
  }

  it should "be told of what it leaves out and takes away apart" in {
    val taken = PublishedSum(Vector(Photos, Articles), Vector(Photos), None, None)
    val all = found(Three :+ rowsTotal(Wikipedia, 200, "G7", Some(taken))*)
    all.map(of => (of.kind, of.other, of.names)).toSet shouldBe Set(
      (FindingKind.RowsLeftOut, Some(600L), Vector(Libraries -> 300L)),
      (FindingKind.RowsTakenAway, Some(600L), Vector(Photos -> 100L))
    )
  }

  it should "tell which totals of the same line do take the row" in {
    val files = Three.map(of => of.copy(metric = "files", place = of.place.replace('G', 'K')))
    val all = found(
      Three ++ files :+ rowsTotal(Wikipedia, 300, "G7", sum(Photos, Articles)) :+
        rowsTotal("files", 600, "K7", sum(Photos, Articles, Libraries))*
    )
    all.map(_.remarks) shouldBe Vector(Vector(Remark.TakenFor(Vector("files"))))
  }

  it should "have no finding when it is what its rows make" in {
    found(Three :+ rowsTotal(Wikipedia, 600, "G7", None)*) shouldBe empty
    found(Three :+ rowsTotal(Wikipedia, 600, "G7", sum(Photos, Articles, Libraries))*) shouldBe
      empty
    // A row taken away or left out that has no figure adds nothing.
    val without = PublishedSum(Vector(Photos, Articles, Libraries), Vector(Quizzes), None, None)
    val other = row(Quizzes, "files", 5, "K8")
    found(Three :+ other :+ rowsTotal(Wikipedia, 600, "G9", Some(without))*) shouldBe empty
  }

  it should "have none where something of its rows or its column was not read" in {
    val figures = Three :+ rowsTotal(Wikipedia, 300, "G9", None)
    for told <- Vector("G7", "A7", "A9", "G4") do
      withClue(told)(foundBut(s"$Tab!$told")(figures*) shouldBe empty)
    // Another column, another tab and the tab itself are something else.
    for told <- Vector(s"$Tab!K7", "2025 Plan!G7", Tab, s"$Tab: headings") do
      withClue(told)(foundBut(told)(figures :+ row(Photos, "files", 0, "D4")*) should have size 1)
  }

  it should "not be said to leave out a row that its formula takes, beside one without figures" in {
    // The quizzes have only dashes, so no figure tells of their row.
    val rows = Three :+ row(Quizzes, Wikipedia, 30, "G8") :+ row(People, Wikipedia, 70, "G9")
    val takes = sum(Photos, Articles, Libraries, "Example dashes")
    found(rows :+ rowsTotal(Wikipedia, 600, "G10", takes)*).map(of =>
      (of.kind, of.names)
    ) shouldBe Vector(FindingKind.RowsLeftOut -> Vector(Quizzes -> 30L, People -> 70L))
    val away = PublishedSum(
      Vector(Photos, Articles, Libraries, "Example dashes"),
      Vector(Libraries),
      None,
      None
    )
    found(Three :+ rowsTotal(Wikipedia, 300, "G10", Some(away))*).map(of =>
      (of.kind, of.names)
    ) shouldBe Vector(FindingKind.RowsTakenAway -> Vector(Libraries -> 300L))
    // What the unknown row has is in the total, so nobody knows what makes the difference.
    found(Three :+ rowsTotal(Wikipedia, 500, "G10", takes)*).map(of =>
      (of.kind, of.names, of.remarks)
    ) shouldBe Vector((FindingKind.SumDiffers, Vector.empty, Vector.empty))
  }

  it should "have none where a person added a row that the sheet has not" in {
    val added = row(Quizzes, Wikipedia, 50, "G9").copy(place = "")
    val sheet = Three :+ rowsTotal(Wikipedia, 600, "G7", sum(Photos, Articles, Libraries))
    found(sheet :+ added*) shouldBe empty
    found(sheet :+ added.copy(direction = None)*) shouldBe empty
  }

  it should "be known by its formula to be another figure than the formula gives" in {
    found(Three :+ rowsTotal(Wikipedia, 500, "G7", sum(Photos, Articles, Libraries))*).map(of =>
      (of.kind, of.other, of.names)
    ) shouldBe Vector((FindingKind.SumDiffers, Some(600L), Vector.empty))
  }

  it should "not repeat for a sum of people what is found in its parts" in {
    def three(metric: String, column: String, figures: Long*) =
      Vector(Photos, Articles, Libraries).zip(figures).zipWithIndex.map { case ((name, n), at) =>
        row(name, metric, n, s"$column${(at + 4).toString}")
      }
    val rows = three("returning_editors", "B", 10, 20, 30) ++ three("new_editors", "C", 1, 2, 3) ++
      three("editors", "D", 11, 22, 33)
    val parts = Vector(
      rowsTotal("returning_editors", 30, "B7", sum(Photos, Articles)),
      rowsTotal("new_editors", 3, "C7", sum(Photos, Articles))
    )
    val same = found(rows ++ parts :+ rowsTotal("editors", 33, "D7", None)*)
    same.map(_.metric).toSet shouldBe Set(Some("returning_editors"), Some("new_editors"))
    // A difference of its own: only the new editors lack the row.
    val own = found(rows ++ parts :+ rowsTotal("editors", 55, "D7", None)*)
    ofKind(own, FindingKind.RowsLeftOut).flatMap(_.metric) should contain("editors")
  }

  "The total of a direction" should "be its rows by the coefficient, rounded half up" in {
    def ofPeople(figure: Long, made: Option[PublishedSum]) = found(
      row(Photos, "non_editors", 505, "E4"),
      rowsTotal("non_editors", 505, "E5", sum(Photos)),
      total("non_editors", figure, "E6", made)
    )
    // 454.5 are 450, and 505 by 0.5 are 252.5: 250.
    ofPeople(450, scaled("0.9", 10)) shouldBe empty
    ofPeople(460, scaled("0.9", 10)).map(of => (of.kind, of.other)) shouldBe
      Vector(FindingKind.SumDiffers -> Some(450L))
    // Without its formula nobody knows what it should be.
    ofPeople(460, None) shouldBe empty
    // Another cause than that of the sum before it, though neither has a name.
    found(
      row(Photos, "non_editors", 505, "E4"),
      rowsTotal("non_editors", 500, "E5", sum(Photos)),
      total("non_editors", 700, "E6", scaled("0.9", 10))
    ).map(of => (of.kind, of.level)) should contain theSameElementsAs Vector(
      FindingKind.SumDiffers -> Level.Rows,
      FindingKind.SumDiffers -> Level.Direction
    )
  }

  it should "be told of another coefficient than the affiliate's, or another rounding" in {
    def organisers(figure: Long, times: String, to: Int) = found(
      row(Photos, "organisers", 505, "T4"),
      rowsTotal("organisers", 505, "T5", sum(Photos)),
      total("organisers", figure, "T6", scaled(times, to))
    )
    organisers(250, "0.5", 10) shouldBe empty
    organisers(400, "0.8", 10).map(of => (of.kind, of.published, of.other, of.remarks)) shouldBe
      Vector(
        (
          FindingKind.Coefficient,
          Some(400L),
          Some(250L),
          Vector(Remark.Coefficients(BigDecimal("0.8"), BigDecimal("0.5")))
        )
      )
    organisers(253, "0.5", 1).map(of => (of.kind, of.other, of.remarks)) shouldBe
      Vector((FindingKind.Coefficient, Some(250L), Vector(Remark.Rounding(1, 10))))
    // Pages are taken as they are, so any coefficient is another.
    found(
      row(Photos, Wikipedia, 500, "G4"),
      rowsTotal(Wikipedia, 500, "G5", sum(Photos)),
      total(Wikipedia, 450, "G6", scaled("0.9", 1))
    ).map(of => (of.kind, of.other, of.remarks)) shouldBe Vector(
      (
        FindingKind.Coefficient,
        Some(500L),
        Vector(Remark.Coefficients(BigDecimal("0.9"), BigDecimal(1)))
      )
    )
    // One whose formula adds the rows itself.
    val direct = PublishedSum(Vector(Photos), Vector.empty, Some(BigDecimal("0.8")), Some(10))
    found(
      row(Photos, "organisers", 505, "T4"),
      total("organisers", 400, "T6", Some(direct))
    ).map(of => (of.kind, of.other)) shouldBe Vector(FindingKind.Coefficient -> Some(250L))
    val unpaired = Vector(
      row(Photos, "organisers", 505, "T4"),
      rowsTotal("organisers", 505, "T5", sum(Photos)),
      total("organisers", 400, "T6", scaled("0.8", 10))
    ).map(of =>
      val name = if of.level == Level.Programme then of.name else "direction 1"
      of.copy(name = name, direction = Some("direction 1"))
    )
    found(unpaired*) shouldBe empty
  }

  it should "not be told again of a row that the sum before it has lost" in {
    val left = sum(Photos, Articles)
    val all = found(
      Three :+ rowsTotal(Wikipedia, 300, "G7", left) :+ total(Wikipedia, 300, "G8", left)*
    )
    all.map(_.level) shouldBe Vector(Level.Rows)
  }

  "The year" should "be the sum of its directions" in {
    val other = total(Wikipedia, 50, "G20", None).copy(name = People, direction = Some(People))
    val both = Three :+ rowsTotal(Wikipedia, 600, "G7", None) :+
      total(Wikipedia, 600, "G8", None) :+ other
    def year(figure: Long, made: Option[PublishedSum]) =
      cell(Level.Year, "", Wikipedia, figure, "G2", made)
    found(both :+ year(650, None)*) shouldBe empty
    found(both :+ year(600, sum(Contests))*).map(of => (of.kind, of.level, of.names)) shouldBe
      Vector((FindingKind.RowsLeftOut, Level.Year, Vector(People -> 50L)))
    // A direction's total that is not there may be anything.
    val lacking = both.filterNot(of => of.level == Level.Direction && of.name == Contests)
    found(lacking :+ year(700, None)*) shouldBe empty
    foundBut(s"$Tab!A15")(both :+ year(700, None)*) shouldBe empty
  }

  "People" should "be made of their parts" in {
    def editors(all: Long, fresh: Long, returning: Long) = found(
      ofYear("editors", all),
      ofYear("new_editors", fresh),
      ofYear("returning_editors", returning)
    )
    val one = editors(5000, 5000, 5000)
    one.map(of => (of.kind, of.metric, of.published, of.other)) shouldBe
      Vector((FindingKind.PeopleParts, Some("editors"), Some(5000L), Some(10000L)))
    one.head.names shouldBe Vector("new_editors" -> 5000L, "returning_editors" -> 5000L)
    editors(5000, 4000, 1000) shouldBe empty
    // Each rounded to tens by itself.
    editors(5000, 4010, 1000) shouldBe empty
    found(ofYear("editors", 5000), ofYear("new_editors", 5000)) shouldBe empty
    found(ofYear("participants", 90), ofYear("editors", 50), ofYear("non_editors", 5)).map(
      _.kind
    ) shouldBe Vector(FindingKind.PeopleParts)
  }

  they should "have no part larger than the whole, also when another part is not there" in {
    found(ofYear("participants", 500), ofYear("editors", 700)).map(of =>
      (of.kind, of.metric, of.published, of.other, of.names)
    ) shouldBe Vector(
      (
        FindingKind.PeopleParts,
        Some("participants"),
        Some(500L),
        Some(700L),
        Vector("editors" -> 700L)
      )
    )
  }

  they should "be allowed what the rounding of their totals makes" in {
    def direction(name: String, at: Int, to: Option[Int])(figures: Long*) =
      Vector("new_editors", "returning_editors", "editors").zip(figures).map { (metric, n) =>
        val made = to.map(unit =>
          PublishedSum(
            Vector("Preliminary total"),
            Vector.empty,
            Some(BigDecimal("0.9")),
            Some(unit)
          )
        )
        total(metric, n, s"B${at.toString}", made).copy(name = name, direction = Some(name))
      }
    // 2.7, 2.7 and 5.4.
    found(direction(Contests, 8, Some(1))(3, 3, 5)*) shouldBe empty
    found(direction(Contests, 8, None)(3, 3, 5)*) shouldBe empty
    found(direction(Contests, 8, Some(1))(3, 3, 4)*).map(_.kind) shouldBe
      Vector(FindingKind.PeopleParts)
    // One direction in tens and one in units: the year has the rounding of both.
    val both =
      direction(Contests, 8, Some(10))(50, 50, 90) ++ direction(People, 20, Some(1))(3, 3, 5)
    def year(all: Long) = Vector(
      cell(Level.Year, "", "new_editors", 53, "C2", None),
      cell(Level.Year, "", "returning_editors", 53, "D2", None),
      cell(Level.Year, "", "editors", all, "E2", None)
    )
    ofKind(found(both ++ year(95)*), FindingKind.PeopleParts) shouldBe empty
    ofKind(found(both ++ year(94)*), FindingKind.PeopleParts) should have size 1
    // A page has none of this, so its directions may be rounded to tens.
    found(
      ofYear("new_editors", 53),
      ofYear("returning_editors", 53),
      ofYear("editors", 95)
    ) shouldBe empty
  }

  /** The people of one direction in the sheet, and of its year, in units. */
  private def inUnits(figures: (String, Long)*): Vector[PublishedFigure] =
    figures.toVector.zipWithIndex.flatMap { case ((metric, n), at) =>
      val column = ('B' + at).toChar.toString
      Vector(
        total(metric, n, s"${column}8", scaled("0.9", 1)),
        cell(Level.Year, "", metric, n, s"${column}2", sum("Total"))
      )
    }

  they should "be allowed that a page rounds the figures of its sheet once more" in {
    def page(all: Long) =
      Vector(ofYear("new_editors", 60), ofYear("returning_editors", 60), ofYear("editors", all))
    val sheet =
      inUnits("new_editors" -> 57, "returning_editors" -> 57, "editors" -> 114)
    ofKind(found(sheet ++ page(110)*), FindingKind.PeopleParts) shouldBe empty
    ofKind(found(sheet ++ page(90)*), FindingKind.PeopleParts) should have size 1
    // One that has a figure in units was not rounded.
    val units =
      Vector(ofYear("new_editors", 57), ofYear("returning_editors", 60), ofYear("editors", 110))
    ofKind(found(sheet ++ units*), FindingKind.PeopleParts) should have size 1
    // Nor was one that has the very figures of its sheet, which is told of both as one.
    val same = Vector("new_editors" -> 60L, "returning_editors" -> 60L, "editors" -> 110L)
    ofKind(found(inUnits(same*) ++ page(110)*), FindingKind.PeopleParts)
      .filter(_.level == Level.Year) should have size 1
  }

  they should "have no larger part where rounding keeps the order" in {
    def onPage(participants: Long, editors: Long) =
      kinds(found(ofYear("participants", participants), ofYear("editors", editors)))
    onPage(50, 70) shouldBe Vector(FindingKind.PeopleParts)
    onPage(60, 60) shouldBe empty
    // Two directions may each round one of them alone: 20 + 30 editors, 15 + 25 participants.
    onPage(40, 50) shouldBe empty
    onPage(50, 59) shouldBe empty
    onPage(50, 61) shouldBe Vector(FindingKind.PeopleParts)
    // Of one direction the order is kept.
    def ofOne(participants: Long, editors: Long) = kinds(
      Findings.of(
        2025,
        Vector(ofYear("participants", participants), ofYear("editors", editors)),
        Some(Vector.empty),
        NoPairs,
        Ours.copy(directions = Ours.directions.take(1)),
        None,
        Vector.empty
      )
    )
    ofOne(40, 50) shouldBe Vector(FindingKind.PeopleParts)
    ofOne(50, 54) shouldBe empty
    // The sheet tells how its direction was rounded, and a page may round that again.
    def ofSheet(to: Int, participants: Long, editors: Long) = kinds(
      found(
        total("participants", participants, "F8", scaled("0.9", to)),
        total("editors", editors, "D8", scaled("0.9", 1))
      )
    )
    ofSheet(1, 50, 51) shouldBe Vector(FindingKind.PeopleParts)
    ofSheet(10, 50, 54) shouldBe empty
    ofSheet(10, 50, 56) shouldBe Vector(FindingKind.PeopleParts)
  }

  they should "not be held against a row's figure whose formula the bot does not follow" in {
    val figures = Vector(
      row(Photos, "new_editors", 33, "B4"),
      row(Photos, "returning_editors", 66, "C4"),
      row(Photos, "editors", 100, "D4"),
      row(Articles, "new_editors", 1, "B5"),
      row(Articles, "returning_editors", 1, "C5"),
      row(Articles, "editors", 5, "D5")
    )
    def told(at: String*) = Findings
      .of(
        2025,
        figures :+ rowsTotal("new_editors", 34, "B6", None) :+
          rowsTotal("returning_editors", 67, "C6", None) :+ rowsTotal("editors", 105, "D6", None),
        Some(at.map(cell => NotRead(s"$Tab!$cell", Reason.OwnFormula)).toVector),
        NoPairs,
        Ours,
        None,
        Vector.empty
      )
      .map(of => (of.kind, of.name))
    val both = Vector(Photos, Articles).map(name => FindingKind.PeopleParts -> Some(name))
    told() should contain theSameElementsAs both
    // Of the whole or of a part; the sum of the rows is not blamed in its place.
    told("D4") shouldBe both.drop(1)
    told("B4") shouldBe both.drop(1)
    told("B4", "D5") shouldBe empty
    // The column is still added up.
    val lacking = Findings.of(
      2025,
      Three :+ rowsTotal(Wikipedia, 500, "G7", sum(Articles, Libraries)),
      Some(Vector(NotRead(s"$Tab!G4", Reason.OwnFormula))),
      NoPairs,
      Ours,
      None,
      Vector.empty
    )
    kinds(lacking) shouldBe Vector(FindingKind.RowsLeftOut)
  }

  "Figures of which it is not known what was not read" should "give nothing from cells" in {
    val rows = Three :+ rowsTotal(Wikipedia, 700, "G7", None)
    def unknown(figures: PublishedFigure*)(year: YearData) = Findings.of(
      2025,
      figures.toVector,
      None,
      NoPairs,
      Ours,
      Some(report(year)),
      Vector.empty
    )
    kinds(found(rows*)) shouldBe Vector(FindingKind.SumDiffers)
    unknown(rows*)(NoYear) shouldBe empty
    // What a person added to the sheet goes with it.
    def byHand(figure: PublishedFigure) = figure.copy(place = "")
    unknown(rows.updated(0, byHand(rows(0)))*)(NoYear) shouldBe empty
    unknown(rows.map(byHand)*)(NoYear).map(_.kind) should contain(FindingKind.SumDiffers)
    // The year's figures of the page are compared, but it may have more than was read.
    val year = NoYear.copy(content = Vector(known("files", 5), known(Wikipedia, 20)))
    val ofPage = ofYear("files", 7).copy(place = s"${FundTable.Projects.place}: Wikimedia Commons")
    unknown(ofPage)(year).map(of => of.kind -> of.metric) shouldBe
      Vector(FindingKind.Counted -> Some("files"))
    unknown(byHand(ofPage))(year).map(of => of.kind -> of.metric) should contain(
      FindingKind.OnlyCounted -> Some(Wikipedia)
    )
  }

  "The people of a line" should "not be added from two rows of one name whose directions are not known" in {
    val rows = Vector(
      row(Photos, "participants", 10, "F4"),
      row(Photos, "editors", 8, "D4"),
      row(Photos, "participants", 50, "F20"),
      row(Photos, "editors", 40, "D20")
    ).map(_.copy(direction = None))
    found(Vector(rows(0), rows(3))*) shouldBe empty
    found(rows*) shouldBe empty
    // Nor are they compared as one with the programme that a person paired the name with.
    val pairs = Pairs(Map(ProgrammeName(Photos, None) -> Vector("photos")), Map.empty)
    val year = NoYear.copy(programmes =
      Vector(ofProgramme("photos", known("participants", 10), known("editors", 8)))
    )
    compared(year, pairs)(rows*) shouldBe empty
  }

  "The page and the sheet" should "have one figure of a metric" in {
    def both(ofSheet: Long) =
      found(ofYear("files", 500), cell(Level.Year, "", "files", ofSheet, "K2", None))
    both(500) shouldBe empty
    both(400).map(of => (of.kind, of.published, of.other, of.place)) shouldBe
      Vector((FindingKind.PageAndSheet, Some(500L), Some(400L), Some(s"$Tab!K2")))
    // Results and targets are two things, and so is a metric that one of them lacks.
    val target = ofYear("files", 400).copy(part = Part.Target, place = "2025 Plan!K2")
    found(ofYear("files", 500), target, ofYear("organisers", 5)) shouldBe empty
  }

  private def known(metric: String, value: Long, marks: Mark*): FigureData =
    FigureData(metric, Some(value), marks.toVector)

  private def activity(programme: String): ActivityData = ActivityData(
    s"$programme-2025",
    "Example activity",
    programme,
    LocalDate.of(2025, 1, 1),
    LocalDate.of(2025, 1, 31),
    None,
    Vector.empty,
    Vector.empty,
    Map.empty,
    Vector.empty,
    Vector.empty
  )

  private def ofProgramme(id: String, figures: FigureData*): ProgrammeData =
    val name = Ours.programmes.find(_.id == id).fold(id)(_.name)
    ProgrammeData(id, name, Some("contests"), None, "1", figures.toVector, None)

  private def ofDirection(id: String, figures: FigureData*): DirectionData =
    DirectionData(id, id, Vector.empty, "0.9", "0.5", "0.9", "10", figures.toVector)

  private val NoYear = YearData(
    None,
    365,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector.empty
  )

  /** A report of `year` with an activity in each of its programmes. */
  private def report(year: YearData): ReportData = ReportData(
    ReportData.Format,
    2025,
    Instant.parse("2026-01-10T09:00:00Z"),
    None,
    false,
    false,
    Completeness.Complete,
    true,
    None,
    Map.empty,
    year.programmes.map(of => activity(of.id)),
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Some(year)
  )

  private def compared(year: YearData, pairs: Pairs)(
      figures: PublishedFigure*
  ): Vector[Finding] =
    Findings.of(
      2025,
      figures.toVector,
      Some(Vector.empty),
      pairs,
      Ours,
      Some(report(year)),
      Vector.empty
    )

  private def people(metric: String, method: FigureData): PeopleData =
    PeopleData(metric, known(metric, 9000), method, known(metric, 7000))

  "A published figure" should "be compared with the count by the affiliate's method" in {
    val year = NoYear.copy(
      people = Vector(people("editors", known("editors", 1000))),
      content = Vector(known("files", 500))
    )
    compared(year, NoPairs)(ofYear("editors", 1000), ofYear("files", 500)) shouldBe empty
    compared(year, NoPairs)(ofYear("editors", 7000), ofYear("files", 400)).map(of =>
      (of.kind, of.level, of.metric, of.published, of.other)
    ) shouldBe Vector(
      (FindingKind.Counted, Level.Year, Some("editors"), Some(7000L), Some(1000L)),
      (FindingKind.Counted, Level.Year, Some("files"), Some(400L), Some(500L))
    )
  }

  it should "satisfy a figure that is only a bound" in {
    def against(published: Long, mark: Mark) = compared(
      NoYear.copy(people = Vector(people("editors", known("editors", 1000, mark)))),
      NoPairs
    )(ofYear("editors", published))
    against(1100, Mark.AtLeast) shouldBe empty
    against(900, Mark.AtMost) shouldBe empty
    against(990, Mark.AtLeast).map(of => (of.kind, of.remarks)) shouldBe
      Vector(FindingKind.Counted -> Vector(Remark.Bounded(Mark.AtLeast)))
    against(1100, Mark.AtMost).map(_.remarks) shouldBe Vector(Vector(Remark.Bounded(Mark.AtMost)))
  }

  it should "not be compared with an incomplete one, which is told once" in {
    val year = NoYear.copy(content =
      Vector(
        known("files", 500, Mark.Incomplete, Mark.Waiting),
        FigureData("organisers", None, Vector(Mark.Waiting)),
        known("partnerships", 5, Mark.SoFar)
      )
    )
    val figures = Vector("files", "organisers", "partnerships").map(ofYear(_, 40))
    val told = compared(year, NoPairs)(figures*) match
      case Vector(one) => one
      case others      => fail(others.toString)
    (told.kind, told.level, told.metric, told.published, told.other, told.remarks) shouldBe
      (FindingKind.Counted, Level.Year, None, None, None, Vector(Remark.NotCompared(3)))
  }

  it should "be compared for a direction only by its people, organisers and partnerships" in {
    val year = NoYear.copy(directions =
      Vector(ofDirection("contests", known("editors", 100), known("organisers", 20)))
    )
    compared(year, NoPairs)(
      total("editors", 200, "D8", None),
      total("organisers", 20, "T8", None),
      total(Wikipedia, 700, "G8", None)
    ).map(of => (of.kind, of.level, of.name, of.metric)) shouldBe
      Vector((FindingKind.Counted, Level.Direction, Some(Contests), Some("editors")))
    // Two published ones of the same: nobody knows what they share.
    val two = Vector(total("editors", 200, "D8", None), total("editors", 10, "D20", None)).zip(
      Vector("One", "Two")
    )
    val named = two.map((of, name) => of.copy(name = name, direction = Some(name)))
    val ofOne = Pairs(Map.empty, Map("One" -> Some("contests"), "Two" -> Some("contests")))
    compared(year, ofOne)(named*) shouldBe empty
    val nobody = Pairs(Map.empty, Map(Contests -> None))
    compared(year, nobody)(total("editors", 200, "D8", None)) shouldBe empty
  }

  it should "be compared for two programmes by their pages, added, and not by their people" in {
    val year = NoYear.copy(programmes =
      Vector(
        ofProgramme("photos", known("files", 100), known("editors", 5)),
        ofProgramme("articles", known("files", 20), known("editors", 5))
      )
    )
    val name = "Example photos and articles"
    val pairs = Pairs(Map(ProgrammeName(name, None) -> Vector("photos", "articles")), Map.empty)
    compared(year, pairs)(
      row(name, "files", 120, "K4"),
      row(name, "editors", 700, "D4")
    ) shouldBe empty
    val less = compared(year, pairs)(row(name, "files", 100, "K4"))
    ofKind(less, FindingKind.Counted).map(of => (of.name, of.published, of.other)) shouldBe
      Vector((Some(name), Some(100L), Some(120L)))
    // And two published names of one programme.
    val two = Vector(row("One", "files", 60, "K4"), row("Two", "files", 40, "K5"))
    val ofOne = Pairs(
      Map(
        ProgrammeName("One", None) -> Vector("photos"),
        ProgrammeName("Two", None) -> Vector("photos")
      ),
      Map.empty
    )
    val onlyPhotos = year.copy(programmes = year.programmes.take(1))
    compared(onlyPhotos, ofOne)(two*).filter(_.metric.contains("files")) shouldBe empty
  }

  it should "be told to be of all that the programme has, where it is" in {
    val inAll = InAllData(
      known("editors", 130),
      None,
      Some(UnderOthersData(120, Vector(Libraries)))
    )
    val photos = ofProgramme("photos", known("editors", 10)).copy(inAll = Some(Vector(inAll)))
    val year = NoYear.copy(programmes = Vector(photos))
    def against(published: Long) =
      compared(year, NoPairs)(row(Photos, "editors", published, "D4")).map(_.remarks)
    against(130) shouldBe Vector(Vector(Remark.UnderOthers(120, Vector(Libraries))))
    against(140) shouldBe Vector(Vector.empty)
    against(10) shouldBe empty
  }

  it should "be compared without what counts under others, where the report leaves that out" in {
    val inAll =
      InAllData(known("files", 800), None, Some(UnderOthersData(700, Vector(Articles))))
    val year = NoYear.copy(
      programmes = Vector(
        ofProgramme("photos", known("files", 800)).copy(inAll = Some(Vector(inAll))),
        ofProgramme("articles", known("files", 900))
      ),
      content = Vector(known("files", 1000))
    )
    def against(published: Long) =
      compared(year, NoPairs)(row(Photos, "files", published, "K4"))
        .map(_.kind)
        .filter(_ == FindingKind.Counted)
    against(100) shouldBe empty
    against(800) shouldBe empty
    against(300) shouldBe Vector(FindingKind.Counted)
    // Nor does it explain why the year has less than was published.
    ofKind(compared(year, NoPairs)(ofYear("files", 1200)), FindingKind.Counted).map(
      _.remarks
    ) shouldBe Vector(Vector.empty)
  }

  it should "be held against all that the programme has, where all of it counts under others" in {
    val inAll =
      InAllData(known("editors", 30), None, Some(UnderOthersData(30, Vector(Articles))))
    def against(own: FigureData*)(published: Long) =
      val photos = ofProgramme("photos", own*).copy(inAll = Some(Vector(inAll)))
      compared(NoYear.copy(programmes = Vector(photos)), NoPairs)(
        row(Photos, "editors", published, "D4")
      ).map(of => (of.kind, of.other, of.remarks))
    for own <- Vector(Vector.empty, Vector(FigureData("editors", None, Vector.empty))) do
      against(own*)(30) shouldBe empty
      against(own*)(45) shouldBe Vector(
        (FindingKind.Counted, Some(30L), Vector(Remark.UnderOthers(30, Vector(Articles))))
      )
  }

  it should "be compared wherever it stands, each once" in {
    val year = NoYear.copy(programmes =
      Vector(ofProgramme("photos", known("files", 5)), ofProgramme("articles", known("files", 70)))
    )
    // A person added a row by hand, which has no place.
    val added = row(Articles, "files", 70, "K5").copy(place = "", direction = None)
    val photos = row(Photos, "files", 5, "K4")
    compared(year, NoPairs)(photos, added) shouldBe empty
    compared(year, NoPairs)(photos.copy(figure = 50), added).map(_.name) shouldBe
      Vector(Some(Photos))
    // One that the sheet has is not added to it.
    compared(year, NoPairs)(photos, row(Articles, "files", 70, "K5"), added) shouldBe empty
  }

  it should "not differ by what the rounding of the directions makes" in {
    val directions = Vector("contests", "people")
    val year = NoYear.copy(
      directions = directions.map(ofDirection(_, known("editors", 110))),
      people = Vector(people("editors", known("editors", 220)))
    )
    def totals(figure: Long) = Vector(Contests, People)
      .zip(Vector("D8", "D20"))
      .map((name, at) =>
        total("editors", figure, at, None).copy(name = name, direction = Some(name))
      )
    compared(year, NoPairs)(totals(114) :+ ofYear("editors", 228)*) shouldBe empty
    // 114.6 are 115 in units and 110 in tens.
    compared(year, NoPairs)(totals(115) :+ ofYear("editors", 230)*) shouldBe empty
    compared(year, NoPairs)(ofYear("editors", 230)) shouldBe empty
    // Directions that are the count's leave nothing to rounding.
    compared(year, NoPairs)(totals(110) :+ ofYear("editors", 230)*).map(_.level) shouldBe
      Vector(Level.Year)
    compared(year, NoPairs)(ofYear("editors", 240)).map(_.level) shouldBe Vector(Level.Year)
  }

  it should "say so where the count's own notes doubt the figure" in {
    val year = NoYear.copy(content = Vector(known("files", 500, Mark.SeeNotes)))
    compared(year, NoPairs)(ofYear("files", 400)).map(_.remarks) shouldBe
      Vector(Vector(Remark.SeeNotes))
  }

  it should "not be compared for two programmes of which one is not known" in {
    val name = "Example photos and articles"
    val pairs = Pairs(Map(ProgrammeName(name, None) -> Vector("photos", "articles")), Map.empty)
    val unknown = FigureData("files", None, Vector.empty)
    val year = NoYear.copy(programmes =
      Vector(ofProgramme("photos", known("files", 100)), ofProgramme("articles", unknown))
    )
    compared(year, pairs)(row(name, "files", 120, "K4")) shouldBe empty
  }

  it should "tell how much of the difference is of pages that the year has once" in {
    val year = NoYear.copy(
      programmes = Vector(
        ofProgramme("photos", known(Improved, 300)),
        ofProgramme("articles", known(Improved, 80))
      ),
      content = Vector(known(Improved, 350))
    )
    def against(published: Long) =
      ofKind(compared(year, NoPairs)(ofYear(Improved, published)), FindingKind.Counted)
    against(380).map(of => (of.names, of.remarks)) shouldBe Vector(
      Vector(Photos -> 300L, Articles -> 80L) -> Vector(Remark.OnceInYear(30))
    )
    against(360).map(_.remarks) shouldBe Vector(Vector(Remark.OnceInYear(10)))
    against(300).map(of => (of.names, of.remarks)) shouldBe Vector(Vector.empty -> Vector.empty)
  }

  it should "be told that what it takes away counts nowhere else, only where the count knows" in {
    val taken = PublishedSum(Vector(Photos, Articles), Vector(Articles), None, None)
    val figures = Vector(
      row(Photos, Wikipedia, 100, "G4"),
      row(Articles, Wikipedia, 58, "G5"),
      rowsTotal(Wikipedia, 100, "G6", Some(taken))
    )
    def against(own: Long, under: Option[UnderOthersData]) =
      val inAll = InAllData(known(Wikipedia, own), None, under)
      val articles =
        ofProgramme("articles", known(Wikipedia, 58)).copy(inAll = Some(Vector(inAll)))
      val photos = ofProgramme("photos", known(Wikipedia, 100))
      val all = compared(NoYear.copy(programmes = Vector(photos, articles)), NoPairs)(figures*)
      ofKind(all, FindingKind.RowsTakenAway).map(_.remarks)
    against(58, None) shouldBe Vector(Vector(Remark.NowhereElse))
    val under = UnderOthersData(58, Vector(Photos))
    against(58, Some(under)) shouldBe Vector(Vector(Remark.UnderOthers(58, Vector(Photos))))
    against(70, None) shouldBe Vector(Vector.empty)
    // As much counts under others as does not: either may be what was taken away.
    against(116, Some(under)) shouldBe Vector(Vector.empty)
  }

  it should "not say of all rows taken away what the count knows of one" in {
    val taken =
      PublishedSum(Vector(Photos, Articles, Libraries), Vector(Articles, Libraries), None, None)
    def against(libraries: Long) =
      def of(id: String, n: Long) = ofProgramme(id, known(Wikipedia, n))
        .copy(inAll = Some(Vector(InAllData(known(Wikipedia, n), None, None))))
      val year = NoYear.copy(programmes =
        Vector(ofProgramme("photos", known(Wikipedia, 100)), of("articles", 200)) :+
          of("libraries", libraries)
      )
      val all = compared(year, NoPairs)(Three :+ rowsTotal(Wikipedia, 100, "G7", Some(taken))*)
      ofKind(all, FindingKind.RowsTakenAway).map(_.remarks)
    against(300) shouldBe Vector(Vector(Remark.NowhereElse))
    against(310) shouldBe Vector(Vector.empty)
  }

  "What is on one side only" should "be told of programmes" in {
    val year = NoYear.copy(programmes =
      Vector(ofProgramme("photos", known("files", 5)), ofProgramme("articles", known("files", 7)))
    )
    val all = compared(year, NoPairs)(
      row(Photos, "files", 5, "K4"),
      row(Libraries, "files", 0, "K6"),
      row(Libraries, Wikipedia, 30, "G6")
    )
    all.map(of => (of.kind, of.name, of.metric)) should contain theSameElementsAs Vector(
      (FindingKind.OnlyPublished, Some(Libraries), None),
      (FindingKind.OnlyCounted, Some(Articles), None)
    )
  }

  it should "not be told of a programme that may be there" in {
    val year = NoYear.copy(programmes =
      Vector(ofProgramme("photos", known("files", 5)), ofProgramme("articles", known("files", 7)))
    )
    val figures = Vector(row(Photos, "files", 5, "K4"))
    // A name that nobody has paired yet, or a row that was not read, may be it.
    compared(year, NoPairs)(figures :+ row(Quizzes, "files", 5, "K5")*) shouldBe empty
    Findings.of(
      2025,
      figures :+ rowsTotal("files", 5, "K7", None),
      Some(Vector(NotRead(s"$Tab!A5", Reason.Nameless))),
      NoPairs,
      Ours,
      Some(report(year)),
      Vector.empty
    ) shouldBe empty
    // So may a row of which no cell could be read, but not a column that the bot does not count.
    def told(at: String, why: Reason) = Findings.of(
      2025,
      figures,
      Some(Vector(NotRead(s"$Tab!$at", why))),
      NoPairs,
      Ours,
      Some(report(year)),
      Vector.empty
    )
    told("K5", Reason.NotWhole) shouldBe empty
    told("T4", Reason.NotWhole) should have size 1
    told("Z1", Reason.ColumnNotCounted) should have size 1
    told("Z1", Reason.ColumnUnknown) shouldBe empty
    // An activity that counts in another year may be its own.
    val published = Vector(row(Libraries, "files", 9, "K6"))
    def of2025(elsewhere: ElsewhereData*) = Findings.of(
      2025,
      published,
      Some(Vector.empty),
      NoPairs,
      Ours,
      Some(report(NoYear).copy(elsewhere = elsewhere.toVector)),
      Vector.empty
    )
    of2025().map(_.kind) shouldBe Vector(FindingKind.OnlyPublished)
    of2025(ElsewhereData("libraries-2024", "Example of two years", 2024)) shouldBe empty
    // One of an activity that was not counted has something in the register.
    val waiting =
      NotCountedData("libraries-2025", "Example", None, None, None, Some("libraries"))
    val of = report(year.copy(programmes = year.programmes.take(1)))
      .copy(notCounted = Vector(waiting))
    Findings.of(
      2025,
      figures :+ row(Libraries, "files", 9, "K6"),
      Some(Vector.empty),
      NoPairs,
      Ours,
      Some(of),
      Vector.empty
    ) shouldBe empty
  }

  it should "not be told of a metric that an activity still to be counted may have" in {
    val figures = Vector(row(Photos, "files", 5, "K4"), row(Photos, "organisers", 40, "T4"))
    def of(marks: Mark*)(waiting: NotCountedData*) =
      val photos = ofProgramme("photos", known("files", 5, marks*))
      val all = report(NoYear.copy(programmes = Vector(photos))).copy(notCounted = waiting.toVector)
      Findings.of(2025, figures, Some(Vector.empty), NoPairs, Ours, Some(all), Vector.empty)
    of()().map(one => (one.kind, one.metric)) shouldBe
      Vector(FindingKind.OnlyPublished -> Some("organisers"))
    ofKind(of(Mark.SoFar)(), FindingKind.OnlyPublished) shouldBe empty
    for programme <- Vector(Some("photos"), None) do
      of()(NotCountedData("x", "Example", None, None, None, programme)) shouldBe empty
  }

  it should "be told with the activities that count in another year, which may have the metric" in {
    val year = NoYear.copy(programmes = Vector(ofProgramme("photos", known("files", 5))))
    val elsewhere = ElsewhereData("photos-2024", "Example of two years", 2024)
    Findings
      .of(
        2025,
        Vector(row(Photos, "files", 5, "K4"), row(Photos, "organisers", 40, "T4")),
        Some(Vector.empty),
        NoPairs,
        Ours,
        Some(report(year).copy(elsewhere = Vector(elsewhere))),
        Vector.empty
      )
      .map(_.remarks) shouldBe Vector(Vector(Remark.InOtherYears(Vector("Example of two years"))))
  }

  it should "be told of the year though a column is not one that the bot counts" in {
    val year = NoYear.copy(content = Vector(known("files", 5), known("organisers", 20)))
    def told(why: Reason) = Findings
      .of(
        2025,
        Vector(cell(Level.Year, "", "files", 5, "K2", None)),
        Some(Vector(NotRead(s"$Tab!Z1", why))),
        NoPairs,
        Ours,
        Some(report(year)),
        Vector.empty
      )
      .flatMap(_.metric)
    told(Reason.ColumnNotCounted) shouldBe Vector("organisers")
    // Its heading may be another wording of the metric's.
    told(Reason.ColumnUnknown) shouldBe empty
    told(Reason.SameMeaning) shouldBe empty
  }

  it should "not be told of a row whose sheet has a column that is not known" in {
    val year = NoYear.copy(programmes =
      Vector(ofProgramme("photos", known("files", 5), known("organisers", 20)))
    )
    def told(why: Reason) = Findings
      .of(
        2025,
        Vector(row(Photos, "files", 5, "K4"), row(Articles, "organisers", 0, "T5")),
        Some(Vector(NotRead(s"$Tab!Z1", why))),
        NoPairs,
        Ours,
        Some(report(year)),
        Vector.empty
      )
      .map(of => (of.kind, of.name, of.metric))
    told(Reason.ColumnNotCounted) shouldBe
      Vector((FindingKind.OnlyCounted, Some(Photos), Some("organisers")))
    told(Reason.ColumnUnknown) shouldBe empty
  }

  it should "not be told of new editors where the count could not tell who was new" in {
    def against(marks: Mark*) =
      val photos = ofProgramme("photos", known("returning_editors", 51, marks*))
      val year = NoYear.copy(programmes = Vector(photos))
      ofKind(
        compared(year, NoPairs)(row(Photos, "new_editors", 67, "C4")),
        FindingKind.OnlyPublished
      ).map(_.metric)
    against() shouldBe Vector(Some("new_editors"))
    against(Mark.AtMost) shouldBe empty
  }

  it should "not have what is none of the project's" in {
    val nobody = Pairs(Map(ProgrammeName(Quizzes, None) -> Vector.empty), Map.empty)
    val year = NoYear.copy(programmes = Vector(ofProgramme("photos", known("files", 5))))
    compared(year, nobody)(
      row(Photos, "files", 5, "K4"),
      row(Quizzes, "files", 50, "K5")
    ) shouldBe empty
  }

  it should "be told of metrics, of the year and of a programme" in {
    val year = NoYear.copy(
      programmes = Vector(ofProgramme("photos", known("files", 5), known("organisers", 40))),
      content = Vector(known("files", 5), known(Wikipedia, 70), known("organisers", 20))
    )
    val all = compared(year, NoPairs)(
      ofYear("files", 5),
      ofYear("organisers", 20),
      ofYear("pages_improved:wikidata", 30),
      row(Photos, "files", 5, "K4"),
      row(Photos, "pages_improved:wikidata", 30, "J4"),
      row(Libraries, "organisers", 0, "T5")
    )
    all.map(of => (of.kind, of.level, of.name, of.metric)) should contain theSameElementsAs
      Vector(
        (FindingKind.OnlyPublished, Level.Year, None, Some("pages_improved:wikidata")),
        (FindingKind.OnlyCounted, Level.Year, None, Some(Wikipedia)),
        (FindingKind.OnlyCounted, Level.Programme, Some(Photos), Some("organisers"))
      )
    // The page's table of projects was not read whole.
    val told = NotRead("Contributions to Wikimedia Projects: Example", Reason.RowUnknown)
    Findings
      .of(
        2025,
        Vector(ofYear("files", 5)),
        Some(Vector(told)),
        NoPairs,
        Ours,
        Some(report(year)),
        Vector.empty
      )
      .flatMap(_.metric) shouldBe Vector("organisers")
    // An activity that is still to be counted may have it.
    val open = NoYear.copy(marks = Vector(Mark.Incomplete))
    compared(open, NoPairs)(ofYear("files", 5)) shouldBe empty
  }

  private def aimed(figure: PublishedFigure): PublishedFigure = figure.copy(part = Part.Target)

  private def target(metric: TargetMetric, programme: Option[String], target: Long): Target =
    Target(2025, metric, programme, target, Basis.Method)

  private def against(targets: Target*)(figures: PublishedFigure*): Vector[Finding] =
    val all = figures.map(aimed).toVector
    Findings.of(2025, all, Some(Vector.empty), NoPairs, Ours, None, targets.toVector)

  private val OfPages = TargetMetric.Pages("wikipedia")
  private val OfFiles = TargetMetric.Counted(Metric.Files)

  "A published target" should "be the one of the targets' file" in {
    val pages = ofYear("pages:wikipedia", 1000)
    against(target(OfPages, None, 1000))(pages) shouldBe empty
    against(target(OfPages, None, 900))(pages).map(of =>
      (of.kind, of.part, of.published, of.other)
    ) shouldBe Vector((FindingKind.TargetDiffers, Part.Target, Some(1000L), Some(900L)))
    against(target(OfFiles, None, 900))(pages).map(of => (of.kind, of.published, of.other)) shouldBe
      Vector((FindingKind.TargetDiffers, Some(1000L), None))
    // Without a file of targets there is nothing to compare with, and 0 is no target.
    against()(pages) shouldBe empty
    against(target(OfFiles, None, 900))(ofYear("pages:wikipedia", 0)) shouldBe empty
  }

  it should "be compared as one number where one side has the pages created and improved apart" in {
    def created(n: Long) = target(TargetMetric.Counted(Metric.PagesCreated("wikipedia")), None, n)
    def improved(n: Long) = target(TargetMetric.Counted(Metric.PagesImproved("wikipedia")), None, n)
    against(created(600), improved(400))(ofYear("pages:wikipedia", 1000)) shouldBe empty
    // Created pages alone are not both, whatever their number.
    for n <- Vector(600L, 1000L) do
      against(created(n))(ofYear("pages:wikipedia", 1000)).map(of =>
        (of.other, of.remarks)
      ) shouldBe Vector(None -> Vector(Remark.TargetAlone(Wikipedia, n)))
    val apart = Vector(ofYear(Wikipedia, 600), ofYear(Improved, 400))
    against(target(OfPages, None, 1000))(apart*) shouldBe empty
    against(target(OfPages, None, 900))(apart*).map(of =>
      (of.metric, of.published, of.other)
    ) shouldBe
      Vector((Some("pages:wikipedia"), Some(1000L), Some(900L)))
    against(target(OfPages, None, 900))(apart.take(1)*) shouldBe empty
    // Where a year has both, both are compared.
    against(target(OfPages, None, 900), created(500))(
      ofYear("pages:wikipedia", 900),
      ofYear(Wikipedia, 600)
    ).map(_.metric) shouldBe Vector(Some(Wikipedia))
  }

  it should "be the one of its own year" in {
    val files = ofYear("files", 500)
    val other = target(OfFiles, None, 900).copy(year = 2026)
    against(target(OfFiles, None, 500), other)(files) shouldBe empty
    against(other)(files) shouldBe empty
  }

  it should "be compared for two published names of one programme by pages and files, added" in {
    val pairs = Pairs(
      Map(
        ProgrammeName("One", None) -> Vector("photos"),
        ProgrammeName("Two", None) -> Vector("photos")
      ),
      Map.empty
    )
    val figures = Vector(
      row("One", "files", 60, "K4"),
      row("Two", "files", 40, "K5"),
      row("One", "editors", 60, "D4"),
      row("Two", "editors", 40, "D5")
    ).map(aimed)
    def against(files: Long) =
      val ours = Vector(
        target(OfFiles, Some("photos"), files),
        target(TargetMetric.Counted(Metric.Editors), Some("photos"), 90)
      )
      Findings.of(2025, figures, Some(Vector.empty), pairs, Ours, None, ours)
    against(100) shouldBe empty
    against(120).map(of => (of.metric, of.published, of.other)) shouldBe
      Vector((Some("files"), Some(100L), Some(120L)))
  }

  it should "have the figures that its number was added up of" in {
    val pairs = Pairs(
      Map(
        ProgrammeName("One", None) -> Vector("photos"),
        ProgrammeName("Two", None) -> Vector("photos")
      ),
      Map.empty
    )
    val parts = Vector(row("Two", Wikipedia, 10, "H5"), row("Two", Improved, 5, "I5")).map(aimed)
    // That of the one name is not used, since the other's was not read.
    val figures = aimed(row("One", "pages:wikipedia", 100, "G4")) +: parts
    val told = Vector(NotRead(s"$Tab!G5", Reason.NoValue))
    val ours = Vector(target(OfPages, Some("photos"), 20))
    Findings
      .of(2025, figures, Some(told), pairs, Ours, None, ours)
      .map(of => (of.metric, of.published, of.other, of.figures)) shouldBe
      Vector((Some("pages:wikipedia"), Some(15L), Some(20L), parts))
  }

  it should "be told once for all programmes that have none in the file" in {
    val figures = Vector(
      row(Photos, "files", 50, "K4"),
      row(Photos, "organisers", 5, "T4"),
      row(Articles, "organisers", 10, "T5"),
      row(Quizzes, "organisers", 10, "T6")
    )
    val all = against(target(OfFiles, Some("photos"), 40))(figures*)
    all.map(of => (of.metric, of.name, of.published, of.other, of.names)).toSet shouldBe Set(
      (Some("files"), Some(Photos), Some(50L), Some(40L), Vector.empty),
      (Some("organisers"), None, Some(15L), None, Vector(Photos -> 5L, Articles -> 10L))
    )
  }

  it should "have totals that are what their rows make" in {
    val taken = PublishedSum(Vector(Photos, Articles), Vector(Photos), None, None)
    val rows = Three :+ rowsTotal(Wikipedia, 200, "G7", Some(taken))
    against()(rows*).map(of => (of.kind, of.other, of.names, of.remarks)) shouldBe Vector(
      (
        FindingKind.TargetSum,
        Some(600L),
        Vector(Libraries -> 300L, Photos -> 100L),
        Vector(Remark.TakesAway(Vector(Photos)))
      )
    )
    against()(Three :+ rowsTotal(Wikipedia, 600, "G7", None)*) shouldBe empty
  }

  "A coefficient" should "be told of pages created and improved in one target too" in {
    def plan(figure: Long, times: String) = against()(
      row(Photos, "pages:wikipedia", 500, "G4"),
      rowsTotal("pages:wikipedia", 500, "G5", sum(Photos)),
      total("pages:wikipedia", figure, "G6", scaled(times, 1))
    )
    plan(450, "0.9").map(of => (of.kind, of.other)) shouldBe
      Vector(FindingKind.Coefficient -> Some(500L))
    plan(500, "1") shouldBe empty
  }

  /** Two published names of one programme. */
  private val OneAndTwo = Pairs(
    Map(
      ProgrammeName("One", None) -> Vector("photos"),
      ProgrammeName("Two", None) -> Vector("photos")
    ),
    Map.empty
  )

  "Several published names" should "not be added where a cell of one was not read" in {
    val rows = Vector(row("One", "files", 60, "K4"), row("Two", "organisers", 5, "T5"))
    val year = NoYear.copy(programmes = Vector(ofProgramme("photos", known("files", 100))))
    def withCount(told: Option[String]) = Findings
      .of(
        2025,
        rows,
        Some(told.map(at => NotRead(s"$Tab!$at", Reason.NotWhole)).toVector),
        OneAndTwo,
        Ours,
        Some(report(year)),
        Vector.empty
      )
      .filter(_.kind == FindingKind.Counted)
    withCount(Some("K5")) shouldBe empty
    // Its column is not known where no figure stands in it.
    withCount(Some("L5")) shouldBe empty
    // An empty cell has nothing, and another row's is no part of them.
    withCount(None).map(_.published) shouldBe Vector(Some(60L))
    withCount(Some("T9")).map(_.published) shouldBe Vector(Some(60L))
    withCount(Some("T4")).map(_.published) shouldBe Vector(Some(60L))
    def withTarget(told: String*) = Findings
      .of(
        2025,
        rows.map(aimed),
        Some(told.map(at => NotRead(s"$Tab!$at", Reason.NotWhole)).toVector),
        OneAndTwo,
        Ours,
        None,
        Vector(target(OfFiles, Some("photos"), 100))
      )
      .filter(_.metric.contains("files"))
    withTarget("K5") shouldBe empty
    withTarget() should have size 1
  }

  "One of several names" should "not be compared where another may be a row of which nothing was read" in {
    val one = row("One", "files", 60, "K4")
    val beside = Vector(row(Articles, "organisers", 5, "T6"), row(Articles, "editors", 5, "D6"))
    val counted = NoYear.copy(programmes =
      Vector(ofProgramme("photos", known("files", 100), known("editors", 9)))
    )
    def of(pairs: Pairs, figures: PublishedFigure*)(told: (String, Reason)*) =
      val notRead = told.toVector.map((at, why) => NotRead(s"$Tab!$at", why))
      val rows = figures.toVector ++ beside
      val ours = Vector(target(OfFiles, Some("photos"), 100))
      val withCount =
        Findings.of(2025, rows, Some(notRead), pairs, Ours, Some(report(counted)), Vector.empty)
      val withTarget =
        Findings.of(2025, rows.map(aimed), Some(notRead), pairs, Ours, None, ours)
      (
        ofKind(withCount, FindingKind.Counted).flatMap(_.published),
        ofKind(withTarget, FindingKind.TargetDiffers)
          .filter(_.metric.contains("files"))
          .flatMap(_.published)
      )
    val both = (Vector(60L), Vector(60L))
    val none = (Vector.empty, Vector.empty)
    of(OneAndTwo, one)() shouldBe both
    of(OneAndTwo, one)("K5" -> Reason.NotWhole) shouldBe none
    of(OneAndTwo, one)("L5" -> Reason.NoValue) shouldBe none
    of(OneAndTwo, one)("A5" -> Reason.SeveralRows) shouldBe none
    // A cell of another metric, one of a row that has a figure, and a heading.
    of(OneAndTwo, one)("T5" -> Reason.NotWhole) shouldBe both
    of(OneAndTwo, one)("K6" -> Reason.NotWhole) shouldBe both
    of(OneAndTwo, one)("Z1" -> Reason.ColumnUnknown) shouldBe both
    // The row may have the programme's own name too, but none that is of another programme.
    val onlyOne = Pairs(Map(ProgrammeName("One", None) -> Vector("photos")), Map.empty)
    of(onlyOne, one)("K5" -> Reason.NotWhole) shouldBe none
    of(NoPairs, one.copy(name = Photos))("K5" -> Reason.NotWhole) shouldBe both
    // People of the one name are no more certain.
    of(OneAndTwo, row("One", "editors", 7, "D4"))("D5" -> Reason.NotWhole) shouldBe none
    // Nor is it that the one has no figure of what the count has.
    def onlyCounted(told: String*) = Findings
      .of(
        2025,
        row("One", "editors", 9, "D4") +: beside :+
          row(Articles, "files", 5, "K6").copy(direction = Some(People)),
        Some(told.toVector.map(at => NotRead(s"$Tab!$at", Reason.NotWhole))),
        OneAndTwo,
        Ours,
        Some(report(counted)),
        Vector.empty
      )
      .filter(of => of.kind == FindingKind.OnlyCounted && of.metric.contains("files"))
    onlyCounted() should have size 1
    onlyCounted("K9") shouldBe empty
  }

  "Several names of programmes" should "be compared only with those whose names have the metric" in {
    val pairs = Pairs(
      Map(
        ProgrammeName("One", None) -> Vector("photos", "articles"),
        ProgrammeName("Two", None) -> Vector("articles", "libraries")
      ),
      Map.empty
    )
    val year = NoYear.copy(programmes =
      Vector("photos" -> 60L, "articles" -> 40L, "libraries" -> 50L)
        .map((id, files) => ofProgramme(id, known("files", files)))
    )
    val one = row("One", "files", 100, "K4")
    ofKind(
      compared(year, pairs)(one, row("Two", "editors", 5, "D5")),
      FindingKind.Counted
    ) shouldBe empty
    ofKind(
      compared(year, pairs)(one, row("Two", "files", 90, "K5")),
      FindingKind.Counted
    ).map(of => (of.published, of.other)) shouldBe Vector((Some(190L), Some(150L)))
  }

  they should "be two rows though quotation marks alone tell them apart" in {
    val pairs = Pairs(Map(ProgrammeName(Photos, None) -> Vector("photos")), Map.empty)
    val year = NoYear.copy(programmes =
      Vector(ofProgramme("photos", known("editors", 10), known("files", 7)))
    )
    def two(files: Long) = compared(year, pairs)(
      row(Photos, "editors", 7, "D4"),
      row(s"\"$Photos\"", "editors", 8, "D5"),
      row(Photos, "files", 3, "K4"),
      row(s"\"$Photos\"", "files", files, "K5")
    )
    two(4) shouldBe empty
    two(9).map(of => (of.kind, of.metric)) shouldBe
      Vector(FindingKind.Counted -> Some("files"))
    // What a person added goes with the row, whatever marks the sheet has.
    val added = compared(year, pairs)(
      row(s"\"$Photos\"", "files", 7, "K4"),
      row(Photos, "editors", 8, "").copy(place = "")
    )
    added.map(of => (of.kind, of.published, of.other)) shouldBe
      Vector((FindingKind.Counted, Some(8L), Some(10L)))
  }

  "One name in two tabs" should "be two programmes where its directions are paired apart" in {
    val pairs = Pairs(
      Map(
        ProgrammeName("Workshop", Some(Contests)) -> Vector("photos"),
        ProgrammeName("Workshop", Some(People)) -> Vector("training")
      ),
      Map.empty
    )
    val year = NoYear.copy(programmes =
      Vector(ofProgramme("photos", known("files", 5)), ofProgramme("training", known("files", 70)))
    )
    val first = row("Workshop", "files", 5, "K4")
    val second = first.copy(direction = Some(People), figure = 70, place = "2025 Other!K4")
    compared(year, pairs)(first, second) shouldBe empty
    compared(year, pairs)(first, second.copy(figure = 90)).map(of => (of.kind, of.other)) shouldBe
      Vector(FindingKind.Counted -> Some(70L))
    // One programme in both is there once.
    val both = Pairs(Map(ProgrammeName("Workshop", None) -> Vector("photos")), Map.empty)
    val photos = year.copy(programmes = year.programmes.take(1))
    compared(photos, both)(first, second.copy(figure = 5)) shouldBe empty
  }

  "A programme that only the count has" should "be told without figures that may be less" in {
    def names(figures: FigureData*) =
      val year = NoYear.copy(programmes =
        Vector(ofProgramme("photos", known("files", 5)), ofProgramme("articles", figures*))
      )
      compared(year, NoPairs)(row(Photos, "files", 5, "K4")).map(_.names)
    val bound = known("returning_editors", 100, Mark.AtMost)
    names(bound, known("files", 7)) shouldBe Vector(Vector("files" -> 7L))
    names(known("editors", 9, Mark.Incomplete), known("files", 7)) shouldBe
      Vector(Vector("files" -> 7L))
    names(bound) shouldBe empty
    names(known("files", 7, Mark.AtLeast)) shouldBe Vector(Vector("files" -> 7L))
  }

  "The people of a direction" should "be told where their rows do not explain them" in {
    val metrics = Vector("new_editors" -> "B", "returning_editors" -> "C", "editors" -> "D")
    def levels(made: Option[PublishedSum], rows: Long*)(totals: Long*) =
      val sums = metrics.zip(rows).map { case ((metric, column), n) =>
        rowsTotal(metric, n, s"${column}7", None)
      }
      val own = metrics.zip(totals).map { case ((metric, column), n) =>
        total(metric, n, s"${column}8", made)
      }
      ofKind(found(sums ++ own*), FindingKind.PeopleParts).map(_.level)
    val half = scaled("0.5", 10)
    // Too few by 100 in the sum of the rows, and by 900 or by the other way in the total.
    levels(None, 500, 500, 900)(500, 500, 100) shouldBe Vector(Level.Direction, Level.Rows)
    levels(None, 500, 500, 900)(300, 300, 900) should contain(Level.Direction)
    levels(None, 500, 500, 900)(450, 450, 810) shouldBe Vector(Level.Rows)
    levels(half, 500, 500, 900)(250, 250, 450) shouldBe Vector(Level.Rows)
    levels(half, 500, 500, 900)(250, 250, 440) shouldBe Vector(Level.Rows)
    levels(half, 500, 500, 900)(250, 250, 400) should contain(Level.Direction)
  }

  "A finding of the count" should "be small below 10 % of the larger figure" in {
    def isSmall(published: Long, counted: Long) =
      val year = NoYear.copy(content = Vector(known("files", counted)))
      compared(year, NoPairs)(ofYear("files", published)).map(_.isSmall)
    isSmall(101, 109) shouldBe Vector(true)
    isSmall(109, 101) shouldBe Vector(true)
    isSmall(9001, 10000) shouldBe Vector(true)
    isSmall(1, 9) shouldBe Vector(false)
    isSmall(3, 4) shouldBe Vector(false)
    isSmall(90, 100) shouldBe Vector(false)
  }

  "A finding of a target" should "be small below 10 % too, but not when it has no other" in {
    def isSmall(published: Long, target: Target) =
      against(target)(ofYear("files", published)).map(_.isSmall)
    isSmall(101, target(OfFiles, None, 109)) shouldBe Vector(true)
    isSmall(1, target(OfFiles, None, 9)) shouldBe Vector(false)
    isSmall(5, target(OfPages, None, 9)) shouldBe Vector(false)
    val two = Vector(row(Photos, "files", 4, "K4"), row(Articles, "files", 5, "K5"))
    against(target(OfPages, None, 9))(two*).map(of => (of.names.size, of.isSmall)) shouldBe
      Vector((2, false))
  }

  "What only one side has" should "never be small" in {
    val year = NoYear.copy(content = Vector(known("files", 5)))
    compared(year, NoPairs)(ofYear("organisers", 3)).map(of => (of.kind, of.isSmall)) should
      contain theSameElementsAs
      Vector((FindingKind.OnlyPublished, false), (FindingKind.OnlyCounted, false))
    val programme = compared(NoYear, NoPairs)(row(Photos, "files", 5, "K4"))
    programme.map(of => (of.kind, of.published, of.isSmall)) shouldBe
      Vector((FindingKind.OnlyPublished, None, false))
  }

  it should "be small when it is 0" in {
    val none = Finding.of(
      FindingKind.OnlyPublished,
      ofYear("files", 0),
      None,
      Vector.empty,
      Vector.empty
    )
    none.isSmall shouldBe true
  }

  "A finding in the report itself" should "be small below 1 % of the larger figure" in {
    def isSmall(page: Long, sheet: Long) =
      found(ofYear("files", page), cell(Level.Year, "", "files", sheet, "K2", None)).map(_.isSmall)
    isSmall(10099, 10000) shouldBe Vector(true)
    isSmall(9901, 10000) shouldBe Vector(true)
    isSmall(9900, 10000) shouldBe Vector(false)
    isSmall(101, 109) shouldBe Vector(false)
    isSmall(1, 2) shouldBe Vector(false)
  }

  it should "be measured by the whole difference of a total that lacks rows in both ways" in {
    def lacking(left: Long, taken: Long) =
      val rows = Vector(
        row(Photos, Wikipedia, 100000, "G4"),
        row(Articles, Wikipedia, left, "G5"),
        row(Libraries, Wikipedia, taken, "G6")
      )
      val made = sum(Photos, Libraries).map(_.copy(without = Vector(Libraries)))
      found(rows :+ rowsTotal(Wikipedia, 100000, "G7", made)*)
        .map(of => (of.kind, of.isSmall))
    lacking(900, 5) shouldBe
      Vector((FindingKind.RowsLeftOut, true), (FindingKind.RowsTakenAway, true))
    lacking(5000, 5) shouldBe
      Vector((FindingKind.RowsLeftOut, false), (FindingKind.RowsTakenAway, false))
  }

  it should "have a key without its figures, of its own for each part and direction" in {
    val files = Vector(ofYear("files", 500), cell(Level.Year, "", "files", 400, "K2", None))
    val changed = files.map(of => of.copy(figure = of.figure + 7))
    val plan = files.map(aimed)
    found(files*).map(_.key) shouldBe found(changed*).map(_.key)
    found(files ++ plan*).map(_.key).distinct should have size 2
  }

  it should "have a key that no other name and direction make" in {
    def key(name: String, direction: String) =
      val of = row(name, "files", 5, "K4").copy(direction = Some(direction))
      Finding.of(FindingKind.Counted, of, Some(7), Vector.empty, Vector.empty).key
    key("a|b", "c") should not be key("a", "b|c")
    key("a\\", "b") should not be key("a", "\\b")
    key("\"a\"", "b") should not be key("a", "b")
    key("a", "b") shouldBe s"counted|result|programme|a|b|files|$Tab"
  }

  it should "be told of the page and of the sheet where their figures are not the same" in {
    def sheet(all: Long) = Vector(
      cell(Level.Year, "", "participants", all, "F2", None),
      cell(Level.Year, "", "editors", 700, "D2", None)
    )
    val page = Vector(ofYear("participants", 500), ofYear("editors", 700))
    val two = ofKind(found(page ++ sheet(400)*), FindingKind.PeopleParts)
    two.map(_.published) should contain theSameElementsAs Vector(Some(500L), Some(400L))
    two.map(_.key).distinct should have size 2
    ofKind(found(page ++ sheet(500)*), FindingKind.PeopleParts).map(_.place) shouldBe
      Vector(Some("Table: row"))
  }

  "The findings" should "begin with the report itself, then the count, then the targets" in {
    val year = NoYear.copy(content = Vector(known("files", 1000), known("organisers", 1003)))
    val plan = Vector(ofYear("files", 90), ofYear("organisers", 50)).map(aimed)
    val figures = Three :+ rowsTotal(Wikipedia, 595, "G7", None) :+
      ofYear("files", 100) :+ ofYear("organisers", 1000) :+
      cell(Level.Year, "", "files", 99, "K2", None)
    val all = Findings.of(
      2025,
      figures ++ plan,
      Some(Vector.empty),
      NoPairs,
      Ours,
      Some(report(year)),
      Vector(target(OfFiles, None, 100))
    )
    val told = all.filterNot(_.kind == FindingKind.OnlyPublished)
    told.map(of => (of.kind, of.metric, of.isSmall)) shouldBe Vector(
      (FindingKind.PageAndSheet, Some("files"), false),
      (FindingKind.SumDiffers, Some(Wikipedia), true),
      (FindingKind.Counted, Some("files"), false),
      (FindingKind.Counted, Some("organisers"), true),
      (FindingKind.TargetDiffers, Some("files"), false),
      (FindingKind.TargetDiffers, Some("organisers"), false)
    )
  }

  they should "begin with the largest share" in {
    val year = NoYear.copy(content =
      Vector(known("files", 1000), known(Wikipedia, 100), known("organisers", 1003))
    )
    compared(year, NoPairs)(
      ofYear("files", 900),
      ofYear(Wikipedia, 20),
      ofYear("organisers", 1000)
    ).map(_.metric) shouldBe Vector(Some(Wikipedia), Some("files"), Some("organisers"))
  }

  "A finding" should "tell what its names are, and the figures that it is of" in {
    val total = rowsTotal(Wikipedia, 300, "G7", sum(Photos, Articles))
    val rows = Three :+ total
    val left = found(rows*).filter(_.kind == FindingKind.RowsLeftOut)
    left.map(_.kind.namesAre) shouldBe Vector(NamesAre.Published)
    left.flatMap(_.figures) shouldBe Vector(total)
    // The page's and the sheet's figure of a year.
    val both = Vector(
      ofYear(Wikipedia, 500),
      cell(Level.Year, "", Wikipedia, 600, "G9", None),
      cell(Level.Year, "", "files", 600, "H9", None)
    )
    val differs = found(both*).filter(_.kind == FindingKind.PageAndSheet)
    differs.flatMap(_.figures) shouldBe both.take(2)
    FindingKind.PeopleParts.namesAre shouldBe NamesAre.Metrics
    FindingKind.Counted.namesAre shouldBe NamesAre.Ours
  }

  it should "be of the figures of every name that was added up" in {
    val rows = Vector(row(Photos, "files", 10, "F4"), row("Photo; walks", "files", 20, "F5"))
    val both = Pairs(
      Map(ProgrammeName("Photo; walks", None) -> Vector("photos")),
      Map.empty
    )
    val others = Vector(row(Articles, "files", 1, "F6"), row(Photos, Wikipedia, 3, "G4"))
    val year = NoYear.copy(programmes = Vector(ofProgramme("photos", known("files", 5))))
    ofKind(compared(year, both)(rows ++ others*), FindingKind.Counted)
      .filter(_.metric.contains("files"))
      .map(_.figures) shouldBe Vector(rows)
    // Pages created and improved, which the report has apart, are held against one target.
    val pages = Vector(row(Photos, Wikipedia, 10, "G4"), row(Photos, Improved, 5, "H4")).map(aimed)
    val aims = target(OfPages, Some("photos"), 20)
    against(aims)(pages ++ rows.map(aimed)*)
      .filter(_.other.contains(20))
      .map(_.figures) shouldBe Vector(pages)
  }

  "People on a page" should "not be held against each other when the directions are not known" in {
    val figures = Vector(ofYear("editors", 100), ofYear("new_editors", 900))
    def told(of: Affiliate) =
      Findings.of(2025, figures, Some(Vector.empty), NoPairs, of, None, Vector.empty).map(_.kind)
    told(Ours) shouldBe Vector(FindingKind.PeopleParts)
    told(Affiliate(Vector.empty, Vector.empty, Vector.empty)) shouldBe empty
  }

  "The findings of a large report" should "take as much more work as it has more figures" in {
    def work(rows: Int) =
      val figures = LargeTable.figures(rows)
      val affiliate = LargeTable.affiliate(rows)
      def all =
        Findings.of(2025, figures, Some(Vector.empty), NoPairs, affiliate, None, Vector.empty)
      LargeTable.allocated(all)
    // The first time has the classes loaded too.
    val _ = work(24)
    // 1,000 and 4,000 figures.
    work(99) should be < work(24) * 6
  }
