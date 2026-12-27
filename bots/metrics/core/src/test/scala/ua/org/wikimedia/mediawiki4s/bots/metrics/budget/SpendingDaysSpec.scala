package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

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

  /** The table of the club's own, by the days of its rows. */
  private enum Own(val days: String*):
    case Absent extends Own()
    case Whole extends Own("2025-01-15", "2025-12-10")
    case Late extends Own("2025-06-02", "2025-12-10")
    case Early extends Own("2025-01-15", "2025-06-02")
    case After extends Own("2026-03-02")
    case Before extends Own("2024-11-05")

    /** A payment of January 2026 that its row tells to be of the budget year 2025. */
    case AfterOfYear extends Own("2026-01-20")

  /** The statement of the main fund's bank, by the days of its two payments, the second of which a
    * person put on the club's line where it is `ofClub`, and else on the main fund's as the first.
    */
  private enum Statement(val ofClub: Boolean, val days: String*):
    case Absent extends Statement(false)
    case WholeWith extends Statement(true, "2025-01-10", "2025-12-20")
    case WholeWithout extends Statement(false, "2025-01-10", "2025-12-20")
    case PartWith extends Statement(true, "2025-06-10", "2025-12-20")
    case PartWithout extends Statement(false, "2025-06-10", "2025-12-20")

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

  /** Nothing of the fund and year, though a table might have it; `all` where one of the fund's own
    * tells that the year is missing.
    */
  private def nothing(all: Boolean): Known =
    Known("", "", beginLate = false, atLeast = false, Some(NoRows), all)

  /** No table tells anything of the fund. */
  private val Silent = Known("", "", beginLate = false, atLeast = false, None, allAtLeast = false)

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

  /** What is told of the `club`, whose `lines` are in the budget, by these tables beside the main
    * fund's own.
    */
  private def told(club: Fund, lines: Vector[Line], choices: Vector[PaymentChoice])(
      tables: ChosenTable*
  ): Known =
    val budget = Budget(
      Vector(Main, club),
      line("main", Some(Year), "prizes", None) +: lines,
      Vector.empty
    )
    val files = SpendingFiles.Empty.copy(choices = choices)
    val spending = Spending.of(OfMain +: tables.toVector, budget, files, Today)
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
  private def known(club: Fund, lines: Vector[Line], own: Own, statement: Statement): Known =
    val room = LineAt(club.id, Option.when(club.byYear)(Year), key("room"))
    val ofClub = own.days.zipWithIndex.map { (day, at) =>
      val paid = row(at + 2, day, "room", at + 3)
      if own == Own.AfterOfYear then paid.copy(year = Told.Is(Year)) else paid
    }
    val paid = statement.days.zipWithIndex.map((day, at) => (day, at + 10))
    val ofBank = paid.zipWithIndex.map { case ((day, amount), at) => row(at + 2, day, "", amount) }
    val choices = paid.map((day, amount) =>
      put(day, amount, if statement.ofClub && day == statement.days.last then room else Prizes)
    )
    val tables =
      Option.when(ofClub.nonEmpty)(table("club.tsv", club.id, namesLines = true)(ofClub*)) ++
        Option.when(ofBank.nonEmpty)(table("bank.csv", "main", namesLines = false)(ofBank*))
    told(club, lines, choices.toVector)(tables.toVector*)

  /** Every case that gives another answer than the table has, with both. */
  private def differing(
      club: Fund,
      lines: Vector[Line],
      cases: Vector[(Own, Vector[Known])]
  ): Vector[(Own, Statement, Known, Known)] =
    cases.map((own, _) => own) shouldBe Own.values.toVector
    for
      (own, told) <- cases
      (statement, expected) <- Statement.values.toVector.zipAll(told, Statement.Absent, Silent)
      seen = known(club, lines, own, statement)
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
    // Beside each own table: no statement; one of the whole year with a payment of the club, and
    // without; one from June with a payment of the club, and without.
    val cases = Vector(
      Own.Absent -> Vector(
        Silent,
        whole("2025-01-10", "2025-12-20"),
        nothing(all = false),
        late("2025-06-10", "2025-12-20"),
        nothing(all = false)
      ),
      // Its own table of the year tells its days alone, whatever a statement has of it.
      Own.Whole -> always(whole("2025-01-15", "2025-12-10")),
      Own.Late -> always(late("2025-06-02", "2025-12-10")),
      Own.Early -> always(early("2025-01-15", "2025-06-02", all = true)),
      // One of another year tells that this year is missing, but not where a statement has it.
      Own.After -> Vector(
        nothing(all = true),
        whole("2025-01-10", "2025-12-20"),
        nothing(all = true),
        late("2025-06-10", "2025-12-20"),
        nothing(all = true)
      ),
      Own.Before -> Vector(
        nothing(all = true),
        whole("2025-01-10", "2025-12-20"),
        nothing(all = true),
        late("2025-06-10", "2025-12-20"),
        nothing(all = true)
      ),
      Own.AfterOfYear -> Vector(
        late("2026-01-20", "2026-01-20"),
        whole("2025-01-10", "2026-01-20"),
        late("2026-01-20", "2026-01-20"),
        late("2025-06-10", "2026-01-20"),
        late("2026-01-20", "2026-01-20")
      )
    )
    differing(club, lines, cases) shouldBe empty
  }

  "A fund that is there whole" should "be known so over all its time, and in each year of it" in {
    // Of 2025 and 2026, so that its last month is December 2026, and 2024 is outside it.
    val club =
      Fund("club", "Example club", "USD", LocalDate.of(2025, 1, 1), Main.last, byYear = false)
    val lines = Vector(line("club", None, "room", Some(20)))
    def of2026(day: String, all: Vector[Boolean]): Vector[Known] =
      all.map(of => late(day, day).copy(allAtLeast = of))
    // A payment before the fund's first day is one that is not counted.
    def outside(since: String, until: String, beginLate: Boolean, all: Boolean): Known =
      Known(since, until, beginLate, atLeast = true, Some(Unused), all)
    val cases = Vector(
      Own.Absent -> Vector(
        Silent,
        early("2025-01-10", "2025-12-20", all = false),
        nothing(all = false),
        late("2025-06-10", "2025-12-20"),
        nothing(all = false)
      ),
      Own.Whole -> always(early("2025-01-15", "2025-12-10", all = false)),
      Own.Late -> always(late("2025-06-02", "2025-12-10")),
      Own.Early -> always(early("2025-01-15", "2025-06-02", all = true)),
      // Its own table of 2026 is one of its time, so no statement tells of the fund; of the year
      // 2025 alone, in the sum of all funds, a statement that has a payment of the fund does.
      Own.After -> of2026("2026-03-02", Vector(true, false, true, true, true)),
      Own.Before -> Vector(
        outside("", "2024-11-05", beginLate = false, all = true),
        outside("2025-01-10", "2025-12-20", beginLate = false, all = false),
        outside("", "2024-11-05", beginLate = false, all = true),
        outside("2025-06-10", "2025-12-20", beginLate = true, all = true),
        outside("", "2024-11-05", beginLate = false, all = true)
      ),
      Own.AfterOfYear -> of2026("2026-01-20", Vector(true, false, true, true, true))
    )
    differing(club, lines, cases) shouldBe empty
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
    seen(onMain, onClub, next)(long, later) shouldBe whole("2025-01-10", "2026-01-20")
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
    seen()(ofAll(others*)) shouldBe nothing(all = false)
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
