package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending

import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement.{
  ExpenseRow,
  LineCell,
  PaymentAccounts,
  PaymentWords,
  Told
}

/** From which day to which the spending of a made-up fund is known: every case of its own table
  * beside a bank's statement of another fund, each with the answer that these three give, in this
  * order.
  *
  *   1. Months that are missing are told, at either end, of the fund and in the sum of all funds.
  *   1. A table of another fund tells of this one only by evidence: a person put a payment of it on
  *      a line of this fund and year, and the fund has no table of its own for that time.
  *   1. A year that is whole by such a table is not told as incomplete for a table of the fund's
  *      own that is of another year.
  */
class SpendingDaysSpec extends AnyFlatSpec with Matchers:

  import SpentNotCompared.*

  private val Year = 2025
  private val Today = LocalDate.of(2027, 2, 1)

  /** The tables of the club's own, each by the days of its rows; `/2024` after a day is the budget
    * year that the row tells.
    */
  private enum Own(val tables: Vector[String]*):
    case Absent extends Own()
    case Whole extends Own(Vector("2025-01-15", "2025-12-10"))
    case Late extends Own(Vector("2025-06-02", "2025-12-10"))
    case Early extends Own(Vector("2025-01-15", "2025-06-02"))
    case After extends Own(Vector("2026-03-02"))
    case Before extends Own(Vector("2024-11-05"))

    /** A payment of January 2026 that its row tells to be of the budget year 2025. */
    case AfterOfYear extends Own(Vector("2026-01-20/2025"))

    /** Two tables: the first half of the year, and the next year's with such a payment. */
    case EarlyAndAfterOfYear
        extends Own(Vector("2025-01-15", "2025-06-02"), Vector("2026-01-20/2025"))

    /** Last year's table, which runs into January with payments of last year's budget alone. */
    case OfLastYear extends Own(Vector("2024-11-05", "2025-01-20/2024"))

    /** That one, and one from June. */
    case OfLastYearAndLate
        extends Own(Vector("2024-11-05", "2025-01-20/2024"), Vector("2025-06-02", "2025-12-10"))

  /** The statement of the main fund's bank, by the days of its two payments, the second of which a
    * person put on the club's line where it is `ofClub`, and else on the main fund's as the first.
    */
  private enum Statement(val ofClub: Boolean, val days: String*):
    case Absent extends Statement(false)
    case WholeWith extends Statement(true, "2025-01-10", "2025-12-20")
    case WholeWithout extends Statement(false, "2025-01-10", "2025-12-20")
    case PartWith extends Statement(true, "2025-06-10", "2025-12-20")
    case PartWithout extends Statement(false, "2025-06-10", "2025-12-20")
    case EarlyWith extends Statement(true, "2025-01-10", "2025-03-20")
    case EarlyWithout extends Statement(false, "2025-01-10", "2025-03-20")

  /** What is told of the club in 2025, and of all funds: a day is empty where none is known. */
  private final case class Known(
      since: String,
      until: String,
      beginLate: Boolean,
      atLeast: Boolean,
      notCompared: Option[SpentNotCompared],
      allAtLeast: Boolean
  )

  /** Known from the first month on, and compared. */
  private def whole(since: String, until: String): Known =
    Known(since, until, beginLate = false, atLeast = false, None, allAtLeast = false)

  /** The first months are missing. */
  private def late(since: String, until: String): Known =
    Known(since, until, beginLate = true, atLeast = true, Some(NotFromTheStart), allAtLeast = true)

  /** The last months are missing, also of the year where `all` says so. */
  private def early(since: String, until: String, all: Boolean): Known =
    Known(since, until, beginLate = false, atLeast = false, Some(NotToTheEnd), all)

  /** Nothing of the fund and year, though a table might have it; `all` unless the tables that tell
    * of the fund have the whole year without a payment of it.
    */
  private def nothing(all: Boolean): Known =
    Known("", "", beginLate = false, atLeast = false, Some(NoRows), all)

  /** No table tells anything of the fund, which has a line in the year: the sum lacks it. */
  private val Missing = Known("", "", beginLate = false, atLeast = false, None, allAtLeast = true)

  /** The same beside every statement. */
  private def always(known: Known): Vector[Known] = Statement.values.toVector.map(_ => known)

  private def key(of: String): LineKey = LineKey.read(of).getOrElse(fail(s"no key: $of"))

  private def line(fund: String, year: Option[Int], name: String, reported: Option[Int]): Line =
    Line(
      fund = fund,
      year = year,
      key = key(name),
      under = None,
      number = None,
      name = name,
      requested = None,
      granted = Some(BigDecimal(500)),
      reported = reported.map(BigDecimal(_)),
      of = LineOf.Nothing,
      activity = None,
      note = None,
      from = Origins(SourceId("typed"), None, None, None)
    )

  private def row(at: Int, day: String, written: String, amount: Int): ExpenseRow = ExpenseRow(
    at,
    Some(LocalDate.parse(day)),
    Some(BigDecimal(amount)),
    Told.NotChosen,
    Told.NotChosen,
    Told.NotChosen,
    written,
    LineCell.Text,
    Told.NotChosen,
    "",
    PaymentAccounts.Nothing,
    PaymentWords.Nothing
  )

  private def table(name: String, fund: String, namesLines: Boolean)(
      rows: ExpenseRow*
  ): ChosenTable =
    ChosenTable(
      TableOfExpenses(
        name,
        Some(fund),
        Some("USD"),
        Set.empty,
        isPlainText = false,
        namesLines,
        rows.toVector
      ),
      isRead = true,
      hasFunds = false
    )

  private def put(day: String, amount: Int, on: LineAt): PaymentChoice =
    val sum = BigDecimal(amount)
    PaymentChoice(
      NumberedPayment(PaymentId.of(LocalDate.parse(day), Money(sum, "USD"), ""), Nth.Only),
      Vector(PaymentPart(PutOn.Line(on), None, sum))
    )

  private val Main =
    Fund("main", "Example main", "USD", LocalDate.of(2024, 1, 1), LocalDate.of(2026, 12, 31), true)

  private val Prizes = LineAt("main", Some(Year), key("prizes"))

  /** The main fund's own table, which covers the year whole whatever the statement does. */
  private val OfMain = table("main.tsv", "main", namesLines = true)(
    row(2, "2025-01-05", "prizes", 1),
    row(3, "2025-12-05", "prizes", 2)
  )

  private def budgetOf(club: Fund, lines: Vector[Line]): Budget =
    Budget(Vector(Main, club), line("main", Some(Year), "prizes", None) +: lines, Vector.empty)

  /** What these tables tell beside the main fund's own. */
  private def spent(budget: Budget, choices: Vector[PaymentChoice], today: LocalDate = Today)(
      tables: ChosenTable*
  ): Spending =
    val files = SpendingFiles.Empty.copy(choices = choices)
    Spending.of(OfMain +: tables.toVector, budget, files, today)

  /** What is told of the `club`, whose `lines` are in the budget, by these tables. */
  private def told(
      club: Fund,
      lines: Vector[Line],
      choices: Vector[PaymentChoice],
      today: LocalDate = Today
  )(tables: ChosenTable*): Known =
    val budget = budgetOf(club, lines)
    val spending = spent(budget, choices, today)(tables*)
    val view = BudgetView
      .of(budget, Year, None, Some(Vector.empty), Some(spending))
      .find(_.fund == club)
      .getOrElse(fail("no fund"))
    Known(
      view.since.fold("")(_.toString),
      view.until.fold("")(_.toString),
      view.beginLate,
      view.isSpentAtLeast,
      view.spentNotCompared,
      spending.all(Year, budget).exists(_.isAtLeast)
    )

  /** The same of one case of the table: the payments of the club are on its line `room`. */
  private def known(
      club: Fund,
      lines: Vector[Line],
      own: Own,
      statement: Statement,
      today: LocalDate
  ): Known =
    val room = LineAt(club.id, Option.when(club.byYear)(Year), key("room"))
    val ofClub = own.tables.zipWithIndex.map { (days, table) =>
      days.zipWithIndex.map { (day, at) =>
        val paid = row(at + 2, day.takeWhile(_ != '/'), "room", 3 + 2 * table + at)
        day.split('/').drop(1).headOption.fold(paid)(year => paid.copy(year = Told.Is(year.toInt)))
      }
    }
    val paid = statement.days.zipWithIndex.map((day, at) => (day, at + 10))
    val ofBank = paid.zipWithIndex.map { case ((day, amount), at) => row(at + 2, day, "", amount) }
    val choices = paid.map((day, amount) =>
      put(day, amount, if statement.ofClub && day == statement.days.last then room else Prizes)
    )
    val tables = ofClub.zipWithIndex.map((rows, at) =>
      table(s"club-$at.tsv", club.id, namesLines = true)(rows*)
    ) ++ Option.when(ofBank.nonEmpty)(table("bank.csv", "main", namesLines = false)(ofBank*))
    told(club, lines, choices.toVector, today)(tables.toVector*)

  /** Every case that gives another answer than the table has, with both. */
  private def differing(
      club: Fund,
      lines: Vector[Line],
      cases: Vector[(Own, Vector[Known])],
      today: LocalDate = Today
  ): Vector[(Own, Statement, Known, Known)] =
    for
      (own, told) <- cases
      (statement, expected) <- Statement.values.toVector.zipAll(told, Statement.Absent, Missing)
      seen = known(club, lines, own, statement, today)
      if told.sizeIs != Statement.values.length || seen != expected
    yield (own, statement, expected, seen)

  /** A club that is looked at by year, with its lines. */
  private val ByYear =
    Fund("club", "Example club", "USD", LocalDate.of(2024, 1, 1), Main.last, byYear = true)

  private val OfYears = Vector(
    line("club", Some(2024), "room", None),
    line("club", Some(Year), "room", Some(20)),
    line("club", Some(2026), "room", None)
  )

  private val Room = LineAt("club", Some(Year), key("room"))

  "A fund that is looked at by year" should "be known by its own table, else by evidence" in {
    val (club, lines) = (ByYear, OfYears)
    // By a statement that has a payment of the club: of the whole year, from June, until March.
    val byWhole = whole("2025-01-10", "2025-12-20")
    val byPart = late("2025-06-10", "2025-12-20")
    val byEarly = early("2025-01-10", "2025-03-20", all = true)
    // Beside each own table: no statement; then each of those three statements with a payment of
    // the club, and without one.
    def beside(without: Known): Vector[Known] =
      Vector(without, byWhole, without, byPart, without, byEarly, without)
    val cases = Vector(
      Own.Absent -> (Missing +: beside(nothing(all = true)).drop(1)),
      // Its own table with payments of the year tells its days alone, whatever a statement has.
      Own.Whole -> always(whole("2025-01-15", "2025-12-10")),
      Own.Late -> always(late("2025-06-02", "2025-12-10")),
      Own.Early -> always(early("2025-01-15", "2025-06-02", all = true)),
      // One without a payment of the year tells that the year is missing, and nothing where a
      // statement has a payment of it.
      Own.After -> beside(nothing(all = true)),
      Own.Before -> beside(nothing(all = true)),
      Own.OfLastYear -> beside(nothing(all = true)),
      // A payment of the year in the next year's table tells that all before is missing, and
      // neither the beginning nor the last day where a table of the year has a payment.
      Own.AfterOfYear -> beside(late("2026-01-20", "2026-01-20")),
      Own.EarlyAndAfterOfYear -> always(early("2025-01-15", "2025-06-02", all = true)),
      Own.OfLastYearAndLate -> always(late("2025-06-02", "2025-12-10"))
    )
    cases.map((own, _) => own).toSet shouldBe Own.values.toSet
    differing(club, lines, cases) shouldBe empty
  }

  /** A day of the year that is shown, before its last. */
  private val InYear = LocalDate.of(Year, 12, 28)

  it should "be told as missing while the year runs too, until a table has a payment of it" in {
    // Until its end nothing is compared, and no month is missing at the end.
    def running(since: String, until: String, beginLate: Boolean = false): Known =
      Known(since, until, beginLate, atLeast = beginLate, Some(YearNotOver), beginLate)
    val byWhole = running("2025-01-10", "2025-12-20")
    val byPart = running("2025-06-10", "2025-12-20", beginLate = true)
    val byEarly = running("2025-01-10", "2025-03-20")
    val none = running("", "").copy(allAtLeast = true)
    val byStatement = Vector(none, byWhole, none, byPart, none, byEarly, none)
    // A payment of the year whose day is still to come is not counted.
    def withFuture(known: Known) = known.copy(atLeast = true, allAtLeast = true)
    val cases = Vector(
      Own.Absent -> (Missing +: byStatement.drop(1)),
      Own.Whole -> always(running("2025-01-15", "2025-12-10")),
      Own.Late -> always(running("2025-06-02", "2025-12-10", beginLate = true)),
      Own.Early -> always(running("2025-01-15", "2025-06-02")),
      Own.After -> byStatement,
      Own.Before -> byStatement,
      Own.OfLastYear -> byStatement,
      Own.AfterOfYear -> byStatement.map(withFuture),
      Own.EarlyAndAfterOfYear -> always(withFuture(running("2025-01-15", "2025-06-02"))),
      Own.OfLastYearAndLate -> always(running("2025-06-02", "2025-12-10", beginLate = true))
    )
    cases.map((own, _) => own).toSet shouldBe Own.values.toSet
    differing(ByYear, OfYears, cases, InYear) shouldBe empty
  }

  /** The next year, in January and beside a table of the main fund that has all of it so far. */
  private def ofNextYear(choices: PaymentChoice*)(tables: ChosenTable*): Option[AllSpent] =
    val budget = budgetOf(ByYear, OfYears :+ line("main", Some(Year + 1), "prizes", None))
    val main = table("main-2.tsv", "main", namesLines = true)(row(2, "2026-01-05", "prizes", 1))
    spent(budget, choices.toVector, LocalDate.of(2026, 1, 31))(main +: tables*)
      .all(Year + 1, budget)

  private def isMissed(of: Option[AllSpent]): Option[(Vector[String], Boolean)] =
    of.map(all => (all.missing, all.isAtLeast))

  private val JanuaryDay = "2026-01-12"

  it should "not be known by a payment in two tables that one of them tells to be of last year" in {
    val paid = row(2, JanuaryDay, "", 7)
      .copy(document = "17", accounts = PaymentAccounts("XX00EXAMPLE1", "XX00SHOP1"))
    val books = table("books.csv", "club", namesLines = true)(
      paid.copy(written = "room", year = Told.Is(Year))
    )
    val bank = table("bank.csv", "club", namesLines = false)(paid)
    for tables <- Vector(books, bank).permutations.toVector :+ Vector(books) do
      withClue(tables.map(_.table.name)) {
        isMissed(ofNextYear()(tables*)) shouldBe Some((Vector("club"), true))
      }
    // One of the year itself tells of it.
    val own = table("bank.csv", "club", namesLines = false)(paid, row(3, "2026-01-13", "", 9))
    val room = LineAt("club", Some(Year + 1), key("room"))
    isMissed(ofNextYear(put("2026-01-13", 9, room))(books, own)) shouldBe
      Some((Vector.empty, false))
  }

  it should "not be known by one on no line of which two tables tell two years, paid or received" in {
    for
      amount <- Vector(-7, 7)
      // On no line, and on one of each year.
      written <- Vector("", "room")
    do
      val paid = row(2, JanuaryDay, written, amount)
        .copy(document = "17", accounts = PaymentAccounts("XX00EXAMPLE1", "XX00SHOP1"))
      val books = table("books.csv", "club", namesLines = true)(paid.copy(year = Told.Is(Year)))
      val bank = table("bank.csv", "club", namesLines = true)(paid)
      for tables <- Vector(books, bank).permutations do
        withClue((amount, written, tables.map(_.table.name))) {
          isMissed(ofNextYear()(tables*)) shouldBe Some((Vector("club"), true))
        }
      // Where the statement alone has it, it is of the year of its day.
      isMissed(ofNextYear()(bank)).map((missing, _) => missing) shouldBe Some(Vector.empty)
  }

  it should "not be known by a payment that a person put on a line of last year" in {
    val bank = table("bank.csv", "club", namesLines = false)(row(2, JanuaryDay, "", 7))
    isMissed(ofNextYear(put(JanuaryDay, 7, Room))(bank)) shouldBe Some((Vector("club"), true))
    val ofYear = LineAt("club", Some(Year + 1), key("room"))
    isMissed(ofNextYear(put(JanuaryDay, 7, ofYear))(bank)) shouldBe Some((Vector.empty, false))
  }

  /** A club of 2025 and 2026 that is there whole: its last month is December 2026, and 2024 is
    * outside it.
    */
  private val Whole2 =
    Fund("club", "Example club", "USD", LocalDate.of(2025, 1, 1), Main.last, byYear = false)

  private val OfWhole = Vector(line("club", None, "room", Some(20)))

  "A fund that is there whole" should "be known so over all its time, and in each year of it" in {
    def of2026(day: String): Vector[Known] =
      Vector(true, false, true, true, true, true, true).map(of =>
        late(day, day).copy(allAtLeast = of)
      )
    // A payment before the fund's first day is one that is not counted.
    def outside(since: String, until: String, beginLate: Boolean, all: Boolean): Known =
      Known(since, until, beginLate, atLeast = true, Some(Unused), all)
    val before = outside("", "2024-11-05", beginLate = false, all = true)
    val cases = Vector(
      Own.Absent -> Vector(
        Missing,
        early("2025-01-10", "2025-12-20", all = false),
        nothing(all = true),
        late("2025-06-10", "2025-12-20"),
        nothing(all = true),
        early("2025-01-10", "2025-03-20", all = true),
        nothing(all = true)
      ),
      Own.Whole -> always(early("2025-01-15", "2025-12-10", all = false)),
      Own.Late -> always(late("2025-06-02", "2025-12-10")),
      Own.Early -> always(early("2025-01-15", "2025-06-02", all = true)),
      // Its own table of 2026 is one of its time, so no statement tells of the fund; of the year
      // 2025 alone, in the sum of all funds, a statement that has a payment of the fund does.
      Own.After -> of2026("2026-03-02"),
      Own.Before -> Vector(
        before,
        outside("2025-01-10", "2025-12-20", beginLate = false, all = false),
        before,
        outside("2025-06-10", "2025-12-20", beginLate = true, all = true),
        before,
        outside("2025-01-10", "2025-03-20", beginLate = false, all = true),
        before
      ),
      Own.AfterOfYear -> of2026("2026-01-20"),
      // The table of 2026 tells nothing of 2025, whose second half is missing in the sum.
      Own.EarlyAndAfterOfYear -> always(early("2025-01-15", "2026-01-20", all = true))
    )
    // The two with rows of last year's budget are of a fund by year alone.
    cases.map((own, _) => own).toSet shouldBe
      Own.values.toSet - Own.OfLastYear - Own.OfLastYearAndLate
    differing(Whole2, OfWhole, cases) shouldBe empty
  }

  "Evidence" should "be a payment of the fund and year, in each table that has it" in {
    def seen(choices: PaymentChoice*)(tables: ChosenTable*) =
      told(ByYear, OfYears, choices.toVector)(tables*)
    def bank(name: String)(rows: ExpenseRow*) = table(name, "main", namesLines = false)(rows*)
    val january = row(2, "2025-01-10", "", 10)
    val december = row(3, "2025-12-20", "", 11)
    val onMain = put("2025-01-10", 10, Prizes)
    val onClub = put("2025-12-20", 11, Room)
    // One of another budget year tells nothing of this one, though its table has all the days.
    val of2026 = row(4, "2026-02-10", "", 12)
    val later =
      table("club.tsv", "club", namesLines = true)(
        row(2, "2026-01-20", "room", 3)
          .copy(year = Told.Is(Year))
      )
    val long = bank("bank.csv")(january, december, of2026)
    val next = put("2026-02-10", 12, Room.copy(year = Some(2026)))
    seen(onMain, put("2025-12-20", 11, Prizes), next)(long, later) shouldBe
      late("2026-01-20", "2026-01-20")
    seen(onMain, onClub, next)(long, later) shouldBe whole("2025-01-10", "2025-12-20")
    // A payment that two statements have is evidence of both, whichever comes first.
    val both = PaymentAccounts("XX00EXAMPLE1", "XX00SHOP1")
    val joined = december.copy(document = "17", accounts = both)
    val inBoth = PaymentChoice(
      NumberedPayment(
        PaymentId.of(LocalDate.parse("2025-12-20"), Money(BigDecimal(11), "USD"), "17"),
        Nth.Only
      ),
      Vector(PaymentPart(PutOn.Line(Room), None, BigDecimal(11)))
    )
    val year = bank("a.csv")(january, joined)
    val half = bank("b.csv")(row(2, "2025-06-10", "", 13), joined)
    val inJune = put("2025-06-10", 13, Prizes)
    seen(onMain, inBoth, inJune)(half) shouldBe late("2025-06-10", "2025-12-20")
    for tables <- Vector(Vector(year, half), Vector(half, year)) do
      seen(onMain, inBoth, inJune)(tables*) shouldBe whole("2025-01-10", "2025-12-20")
    // A table of another fund that names lines is evidence as a statement is.
    val lined = table("lines.tsv", "main", namesLines = true)(
      row(2, "2025-01-08", "prizes", 14),
      row(3, "2025-12-18", "", 15)
    )
    seen(put("2025-12-18", 15, Room))(lined) shouldBe whole("2025-01-08", "2025-12-18")
  }

  "A table of the fund's own" should "be one that has a row of it, and of the year to count" in {
    def seen(choices: PaymentChoice*)(tables: ChosenTable*) =
      told(ByYear, OfYears, choices.toVector)(tables*)
    val statement = table("bank.csv", "main", namesLines = false)(
      row(2, "2025-01-10", "", 10),
      row(3, "2025-12-20", "", 11)
    )
    val choices = Vector(put("2025-01-10", 10, Prizes), put("2025-12-20", 11, Room))
    // One of all funds, by a column, with no row of the club tells nothing of it.
    def ofFund(at: Int, day: String, fund: String, written: String) =
      row(at, day, written, at + 20).copy(fund = Told.Is(fund))
    def ofAll(rows: ExpenseRow*) =
      table("all.tsv", "main", namesLines = true)(rows*).copy(hasFunds = true)
    val others = Vector(
      ofFund(2, "2025-03-03", "main", "prizes"),
      ofFund(3, "2025-12-03", "main", "prizes")
    )
    seen(choices*)(statement, ofAll(others*)) shouldBe whole("2025-01-10", "2025-12-20")
    seen()(ofAll(others*)) shouldBe nothing(all = true)
    // With one, it tells its days, of whatever fund its first and last rows are: the club's last
    // payment is of June, and no month of the year is missing in the sum of all funds.
    val withClub = ofAll((others :+ ofFund(4, "2025-06-03", "club", "room"))*)
    seen(choices*)(statement, withClub) shouldBe late("2025-03-03", "2025-06-03")
    seen()(ofAll((ofFund(5, "2025-01-07", "main", "prizes") +: withClub.table.rows)*)) shouldBe
      early("2025-01-07", "2025-06-03", all = false)
    // A payment of this budget year that was made in the year before, in a table of that year,
    // does not hide what a statement has of the year.
    val before = table("club.tsv", "club", namesLines = true)(
      row(2, "2024-11-05", "room", 3),
      row(3, "2024-12-12", "room", 4).copy(year = Told.Is(Year))
    )
    seen(choices*)(statement, before) shouldBe whole("2025-01-10", "2025-12-20")
    seen()(before) shouldBe early("", "2024-12-12", all = true)
    // Nor do payments of the year before that were made in this one: the table has days of this
    // year, but no payment of it.
    val late2024 = table("club.tsv", "club", namesLines = true)(
      row(2, "2025-01-20", "room", 3).copy(year = Told.Is(2024)),
      row(3, "2025-02-11", "room", 4).copy(year = Told.Is(2024))
    )
    seen(choices*)(statement, late2024) shouldBe whole("2025-01-10", "2025-12-20")
    seen()(late2024) shouldBe nothing(all = true)
    // A table of a later year does not make up for the months that one of this year lacks.
    val half = table("club.tsv", "club", namesLines = true)(
      row(2, "2025-01-15", "room", 3),
      row(3, "2025-06-02", "room", 4)
    )
    val next = table("club-2026.tsv", "club", namesLines = true)(row(2, "2026-03-02", "room", 5))
    seen()(half, next) shouldBe early("2025-01-15", "2025-06-02", all = true)
  }

  "Tables that tell their funds by a column" should "be one accounting of all its funds" in {
    def seen(tables: ChosenTable*) = told(ByYear, OfYears, Vector.empty)(tables*)
    def ofFund(at: Int, day: String, fund: String, written: String) =
      row(at, day, written, at + 20).copy(fund = Told.Is(fund))
    def exported(name: String)(rows: ExpenseRow*) =
      table(name, "main", namesLines = true)(rows*).copy(hasFunds = true)
    def ofClub(at: Int, day: String) = ofFund(at, day, "club", "room")
    val first = Vector(
      ofFund(2, "2025-01-07", "main", "prizes"),
      ofFund(3, "2025-06-07", "main", "prizes")
    )
    val second = Vector(
      ofFund(4, "2025-07-07", "main", "prizes"),
      ofFund(5, "2025-12-07", "main", "prizes")
    )
    val (half, other) = (exported("h1.tsv")(first*), exported("h2.tsv")(second*))
    // The club's one payment is in the second half of the year, or in the first: the other half
    // says that nothing of it was spent in its days.
    seen(half, exported("h2.tsv")((second :+ ofClub(6, "2025-12-03"))*)) shouldBe
      whole("2025-01-07", "2025-12-03")
    val withClub = exported("h1.tsv")((first :+ ofClub(6, "2025-03-03"))*)
    seen(withClub, other) shouldBe early("2025-01-07", "2025-03-03", all = false)
    // Without the second half its months are missing, also where the next year's export has a
    // payment of this year.
    seen(withClub) shouldBe early("2025-01-07", "2025-03-03", all = true)
    val paidLate = exported("y2026.tsv")(ofClub(7, "2026-01-20").copy(year = Told.Is(Year)))
    seen(half, paidLate) shouldBe early("2025-01-07", "2026-01-20", all = true)
    // The whole year without a row of the club, of which the next year's export has one: nothing
    // was spent. Without a row of it in any export, they tell nothing of the club.
    seen(half, other, exported("y2026.tsv")(ofClub(7, "2026-03-02"))) shouldBe nothing(all = false)
    seen(half, other) shouldBe nothing(all = true)
  }

  it should "be no accounting where they name no lines, as a bank's statement" in {
    def ofFund(at: Int, day: String, fund: String, written: String) =
      row(at, day, written, at + 20).copy(fund = Told.Is(fund))
    val statement = table("bank.csv", "main", namesLines = false)(
      ofFund(2, "2025-01-10", "main", ""),
      ofFund(3, "2025-12-20", "main", "")
    ).copy(hasFunds = true)
    val exported = table("all.tsv", "main", namesLines = true)(
      ofFund(4, "2025-07-07", "club", "room"),
      ofFund(5, "2025-12-07", "main", "prizes")
    ).copy(hasFunds = true)
    for tables <- Vector(Vector(statement, exported), Vector(exported, statement)) do
      told(ByYear, OfYears, Vector.empty)(tables*) shouldBe
        late("2025-07-07", "2025-07-07").copy(atLeast = true)
  }

  "A statement" should "tell of a year of a fund that is there whole by a payment of that year" in {
    val long = table("bank.csv", "main", namesLines = false)(
      row(2, "2025-01-10", "", 10),
      row(3, "2026-02-10", "", 11)
    )
    val own = table("club.tsv", "club", namesLines = true)(row(2, "2026-03-02", "room", 3))
    val room = LineAt("club", None, key("room"))
    def seen(first: LineAt, second: LineAt) =
      told(Whole2, OfWhole, Vector(put("2025-01-10", 10, first), put("2026-02-10", 11, second)))(
        long,
        own
      )
    // The fund itself goes by its own table; the sum of 2025 by the statement, with a payment of
    // 2025 alone.
    seen(Prizes, room) shouldBe late("2026-03-02", "2026-03-02")
    seen(room, Prizes) shouldBe late("2026-03-02", "2026-03-02").copy(allAtLeast = false)
  }

  "A fund of which no table tells" should "be named beside the sums that lack it" in {
    def missing(club: Fund, lines: Vector[Line], choices: PaymentChoice*)(tables: ChosenTable*) =
      val budget = budgetOf(club, lines)
      val spending = spent(budget, choices.toVector)(tables*)
      (
        spending.all(Year, budget).map(all => (all.missing, all.isAtLeast)),
        spending.categories(Year, budget).map(of => of.currency -> of.isAtLeast)
      )
    val named = (Some((Vector("club"), true)), Vector("USD" -> true))
    val none = (Some((Vector.empty, false)), Vector("USD" -> false))
    val statement = table("bank.csv", "main", namesLines = false)(row(2, "2025-12-20", "", 11))
    for (club, lines) <- Vector(ByYear -> OfYears, Whole2 -> OfWhole) do
      missing(club, lines)() shouldBe named
      // Neither a statement without a payment of it tells, nor a choice whose payment is gone.
      missing(club, lines, put("2025-12-20", 11, Prizes))(statement) shouldBe named
      missing(club, lines, put("2025-12-21", 12, Room))() shouldBe named
      val whole = table("club.tsv", club.id, namesLines = true)(
        row(2, "2025-01-15", "room", 3),
        row(3, "2025-12-10", "room", 4)
      )
      missing(club, lines)(whole) shouldBe none
    // Not one without a line of the year, or with a line that has only what was reported.
    missing(ByYear, OfYears.filterNot(_.year.contains(Year)))() shouldBe none
    val reported = OfYears.map(_.copy(granted = None))
    missing(ByYear, reported)() shouldBe none
    missing(ByYear, reported.map(_.copy(requested = Some(BigDecimal(9)))))() shouldBe named
  }

  it should "be so where its tables are of other years alone, also while the year runs" in {
    def missing(today: LocalDate)(tables: ChosenTable*) =
      val budget = budgetOf(ByYear, OfYears)
      val spending = spent(budget, Vector.empty, today)(tables*)
      (
        spending.all(Year, budget).map(all => (all.missing, all.isAtLeast)),
        spending.categories(Year, budget).map(_.isAtLeast)
      )
    val named = (Some((Vector("club"), true)), Vector(true))
    val before = table("y2024.tsv", "club", namesLines = true)(
      row(2, "2024-11-05", "room", 3),
      row(3, "2025-01-20", "room", 4).copy(year = Told.Is(2024))
    )
    val after = table("y2026.tsv", "club", namesLines = true)(
      row(2, "2025-12-15", "room", 5).copy(year = Told.Is(2026)),
      row(3, "2026-03-02", "room", 6)
    )
    for today <- Vector(InYear, Today) do
      withClue(today) {
        missing(today)(before) shouldBe named
        // Together they look like the whole year, and have no payment of it.
        missing(today)(before, after) shouldBe named
      }
  }
