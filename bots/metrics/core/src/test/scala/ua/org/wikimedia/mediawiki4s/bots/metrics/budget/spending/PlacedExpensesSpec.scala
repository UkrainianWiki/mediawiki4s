package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending

import java.time.{LocalDate, YearMonth}

import scala.concurrent.duration.DurationInt
import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement.{
  ExpenseRow,
  ExpenseTable,
  LineCell,
  PaymentAccounts,
  PaymentWords,
  Told
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.LargeTable

/** Made-up expenses and the lines of a made-up budget. */
class PlacedExpensesSpec extends AnyFlatSpec with Matchers:

  import Told.*
  import UnusedReason.*

  private val Today = LocalDate.of(2026, 10, 1)
  private val Day = LocalDate.of(2026, 3, 31)

  private val Main = Fund(
    "main",
    "Example grant",
    "USD",
    LocalDate.of(2025, 1, 1),
    LocalDate.of(2026, 12, 31),
    true
  )
  private val Camp =
    Fund("camp", "Example camp", "EUR", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 4, 30), false)

  private def keyOf(text: String): LineKey = LineKey.read(text).getOrElse(fail(text))

  private def line(
      fund: String,
      year: Option[Int],
      key: String,
      number: String,
      name: String
  ): Line = Line(
    fund,
    year,
    keyOf(key),
    None,
    Some(number).filter(_.nonEmpty),
    name,
    None,
    None,
    None,
    LineOf.Nothing,
    None,
    None,
    Origins(SourceId("s1"), None, None, None)
  )

  private def of2026(key: String, number: String, name: String): Line =
    line("main", Some(2026), key, number, name)

  private val Ours = Budget(
    Vector(Main, Camp),
    Vector(
      of2026("contests", "1", "Contests"),
      of2026("prizes", "1.1", "Prizes for photos"),
      of2026("gifts", "1.10", "Gifts"),
      of2026("travel", "2.1", "Travel"),
      of2026("hotel", "2.1", "Hotel"),
      of2026("fees", "3.1", "Bank fees"),
      of2026("fees-2", "4.1", "Bank fees"),
      of2026("workshops", "", "10 workshops"),
      of2026("total", "", "Total"),
      line("main", Some(2025), "prizes", "1.2", "Prizes for photos"),
      line("camp", None, "food", "1.1", "Food")
    ),
    Vector.empty
  )

  private val OfYear = LocalRate("USD", "XYZ", RatePeriod.Year(2026), BigDecimal("12.5"))
  private val AtRate = Rates(Vector(OfYear))

  private def row(written: String, amount: String): ExpenseRow =
    ExpenseRow(
      2,
      Some(Day),
      Some(amount).filter(_.nonEmpty).map(BigDecimal(_)),
      NotChosen,
      NotChosen,
      NotChosen,
      written,
      LineCell.Text,
      NotChosen,
      "",
      PaymentAccounts.Nothing,
      PaymentWords.Nothing
    )

  private def table(rows: ExpenseRow*): TableOfExpenses =
    TableOfExpenses(
      "a.tsv",
      Some("main"),
      Some("USD"),
      Set.empty,
      isPlainText = false,
      namesLines = true,
      rows.toVector
    )

  private def placed(tables: TableOfExpenses*): PlacedExpenses = paired()(tables*)

  private def paired(pairs: LinePair*)(tables: TableOfExpenses*): PlacedExpenses =
    Expenses.placed(tables.toVector, Ours, pairs.toVector, Vector.empty, AtRate, Today)

  private val OfMain = PaidIn("main", 2026)

  private def at(key: String): LineAt = LineAt("main", Some(2026), keyOf(key))

  /** The amounts by the keys of their lines. */
  private def sums(of: PlacedExpenses): Map[LineAt, Vector[BigDecimal]] =
    of.spent.map((line, rows) => line -> rows.map(_.amount))

  private def amounts(of: String*): Vector[BigDecimal] = of.map(BigDecimal(_)).toVector

  private def reasons(of: PlacedExpenses): Vector[UnusedReason] = of.unused.map(_.reason)

  private def likelyOf(way: WrittenWay): Vector[String] =
    way.likely.getOrElse(fail("not looked for")).map(_.value)

  /** The line that each of these ways finds alone. */
  private def found(ways: String*): Vector[Option[String]] =
    ways.toVector.map(way => placed(table(row(way, "5"))).spent.keys.headOption.map(_.key.value))

  /** Why the row is not counted. */
  private def why(row: ExpenseRow): UnusedReason =
    val of = placed(table(row))
    of.spent shouldBe empty
    reasons(of) match
      case Vector(reason) => reason
      case other          => fail(other.mkString(", "))

  "An expense" should "be of the line that alone has its number" in {
    val spent = placed(table(row("1.1", "5"), row("1.1", "-2"), row("1.10", "7")))
    sums(spent) shouldBe Map(at("prizes") -> amounts("5", "-2"), at("gifts") -> amounts("7"))
    spent.unused shouldBe empty
    spent.ways shouldBe empty
    spent.spent(at("gifts")).map(one => (one.table, one.at, one.date)) shouldBe
      Vector(("a.tsv", 2, Day))
  }

  it should "be so by a name, by both, and by a line that has parts" in {
    found(
      "gifts",
      "1.10 Gifts",
      "1.10. Gifts",
      "1.10 - gifts",
      "1",
      "Contests",
      "10 Workshops",
      "2.1 Hotel"
    ) shouldBe Vector(
      Some("gifts"),
      Some("gifts"),
      Some("gifts"),
      Some("gifts"),
      Some("contests"),
      Some("contests"),
      Some("workshops"),
      Some("hotel")
    )
  }

  it should "be so whatever case, spaces, last dot and direction marks it is written with" in {
    found("PRIZES  for\u00a0photos.", "\u200eGifts\u200f ", "1.10.", "\u202a1.1\u202c") shouldBe
      Vector(Some("prizes"), Some("gifts"), Some("gifts"), Some("prizes"))
  }

  it should "be asked about where two lines fit, or none does" in {
    val ways = Vector("2.1", "Bank fees", "1.10 Travel", "1.1 Prize", "9.9 Gifts", "Total", "7")
    found(ways*) shouldBe ways.map(_ => None)
    val asked = placed(table(ways.map(row(_, "5"))*))
    asked.ways.map(_.written) shouldBe ways
    asked.unused shouldBe Vector(
      Unused(
        Some("main"),
        Some(2026),
        UnknownLine,
        Tally(ways.size, Map("USD" -> BigDecimal(35)), 0),
        Tally.Nothing
      )
    )
  }

  "A way to write a line" should "be told once, with its rows, sums, days and likely lines" in {
    val rows = table(
      row("2.1 Gifts", "5").copy(date = Some(Day.plusDays(2))),
      row("2.1  GIFTS.", "1250").copy(currency = Is("XYZ")),
      row("2.1 gifts", "-1").copy(date = Some(Day.minusDays(1))),
      row("2.1 gifts", ""),
      row("Prizes", "3"),
      row("Unheard", "3")
    )
    val ways = placed(rows).ways
    ways.map(_.written) shouldBe Vector("2.1 Gifts", "Prizes", "Unheard")
    ways.headOption.map(_.rows) shouldBe
      Some(Tally(4, Map("USD" -> BigDecimal(4), "XYZ" -> BigDecimal(1250)), 1))
    ways.headOption.map(way => (way.first, way.last)) shouldBe
      Some((Day.minusDays(1), Day.plusDays(2)))
    ways.map(likelyOf) shouldBe
      Vector(Vector("gifts", "travel", "hotel"), Vector("prizes"), Vector.empty)
  }

  "A pair" should "find the line before its number does, however the way is written" in {
    val pair = LinePair("main", Some(2026), "1.1 prizes", keyOf("gifts"))
    val other = pair.copy(written = "2.1", key = keyOf("hotel"))
    sums(paired(pair, other)(table(row("1.1  Prizes.", "5"), row("2.1", "6")))) shouldBe
      Map(at("gifts") -> amounts("5"), at("hotel") -> amounts("6"))
  }

  it should "not be used in another year or fund" in {
    val pair = LinePair("main", Some(2025), "Photo gifts", keyOf("prizes"))
    val read = paired(pair)(
      table(
        row("Photo gifts", "5"),
        row("Photo gifts", "6").copy(date = Some(Day.minusYears(1))),
        row("Photo gifts", "7").copy(fund = Is("camp"), currency = Is("EUR"))
      )
    )
    sums(read) shouldBe Map(LineAt("main", Some(2025), keyOf("prizes")) -> amounts("6"))
    read.ways.map(way => (way.fund, way.year)) shouldBe
      Vector(("main", Some(2026)), ("camp", None))
  }

  it should "be told when its line is gone, and place nothing" in {
    val pair = LinePair("main", Some(2026), "1.10", keyOf("no-more"))
    val without = pair.copy(written = "never")
    val read = paired(pair, without)(table(row("1.10", "5")))
    read.spent shouldBe empty
    reasons(read) shouldBe Vector(LineGone)
    read.gone shouldBe Vector(pair, without)
    read.ways.map(likelyOf) shouldBe Vector(Vector("gifts"))
  }

  "The year" should "be the budget year of the row, else that of its day" in {
    val before = row("Prizes for photos", "5").copy(date = Some(Day.minusYears(1)))
    val read = placed(table(before, before.copy(year = Is(2026)), before.copy(year = Empty)))
    sums(read) shouldBe Map(
      LineAt("main", Some(2025), keyOf("prizes")) -> amounts("5", "5"),
      at("prizes") -> amounts("5")
    )
    why(row("1.1", "5").copy(year = Unknown("next"))) shouldBe NoYear
    why(row("1.1", "5").copy(year = Is(2030))) shouldBe OutsideFund
  }

  it should "be none in a fund that has none" in {
    val food = row("Food", "5").copy(year = Unknown("x"))
    sums(placed(table(food).copy(fund = Some("camp"), currency = Some("EUR")))) shouldBe
      Map(LineAt("camp", None, keyOf("food")) -> amounts("5"))
  }

  "The fund" should "be the row's by its id or name, else the table's" in {
    val food = row("Food", "5").copy(currency = Is("EUR"))
    val ofCamp = LineAt("camp", None, keyOf("food"))
    sums(
      placed(table(food.copy(fund = Is("camp")), food.copy(fund = Is("EXAMPLE camp"))))
    ) shouldBe Map(ofCamp -> amounts("5", "5"))
    sums(placed(table(food.copy(fund = Empty)).copy(fund = Some("camp")))) shouldBe
      Map(ofCamp -> amounts("5"))
    why(food.copy(fund = Is("other"))) shouldBe NoFund
    why(food.copy(fund = Unknown("?"))) shouldBe NoFund
    reasons(placed(table(food).copy(fund = None))) shouldBe Vector(NoFund)
  }

  "A row that is not counted" should "be told by its reason, with its sum" in {
    val outside = LocalDate.of(2024, 12, 31)
    val read = placed(
      table(
        row("1.1", "5").copy(date = Some(outside)),
        row("1.1", "6").copy(date = Some(outside)),
        row("1.1", "7").copy(date = None),
        row("1.1", ""),
        row("", "8"),
        row(" - ", "9"),
        row("1.1", "10").copy(currency = Is("EUR"))
      )
    )
    def unused(year: Option[Int], reason: UnusedReason, paid: Tally) =
      Unused(Some("main"), year, reason, paid, Tally.Nothing)
    def usd(rows: Int, sum: Int) = Tally(rows, Map("USD" -> BigDecimal(sum)), 0)
    read.spent shouldBe empty
    read.ways shouldBe empty
    read.unused should contain theSameElementsAs Vector(
      unused(Some(2024), OutsideFund, usd(2, 11)),
      unused(None, NoDate, usd(1, 7)),
      unused(Some(2026), NoAmount, Tally(1, Map.empty, 1)),
      unused(Some(2026), NoLine, usd(2, 17)),
      unused(Some(2026), NoRate, Tally(1, Map("EUR" -> BigDecimal(10)), 0))
    )
  }

  it should "be told apart where it is of money received" in {
    val read = placed(table(row("", "8"), row("", "-9000"), row("", "-1"), row("1.1", "-2")))
    sums(read) shouldBe Map(at("prizes") -> amounts("-2"))
    read.unused shouldBe Vector(
      Unused(
        Some("main"),
        Some(2026),
        NoLine,
        Tally(1, Map("USD" -> BigDecimal(8)), 0),
        Tally(2, Map("USD" -> BigDecimal(9001)), 0)
      )
    )
  }

  "A sum" should "be the row's own, else by the rate" in {
    val local = row("1.1", "1250").copy(currency = Is("XYZ"))
    val read = placed(
      table(
        local.copy(inFund = Is(BigDecimal(90))),
        local.copy(inFund = Empty),
        row("1.1", "").copy(inFund = Is(BigDecimal(3))),
        row("1.1", "4").copy(inFund = Is(BigDecimal(0)))
      )
    )
    sums(read) shouldBe Map(at("prizes") -> amounts("90", "100", "3", "4"))
    read.spent(at("prizes")).map(_.own.map(own => (own.amount, own.currency))) shouldBe Vector(
      Some((BigDecimal(1250), "XYZ")),
      Some((BigDecimal(1250), "XYZ")),
      None,
      Some((BigDecimal(4), "USD"))
    )
    read.zeroInFund shouldBe Map("a.tsv" -> 1)
    why(local.copy(date = Some(Day.minusYears(1)), year = Is(2026))) shouldBe NoRate
    why(local.copy(inFund = Unknown("about 90"))) shouldBe NoAmount
  }

  "A currency" should "be the table's where the row tells none" in {
    def of(currency: Told[String]) =
      table(row("1.1", "25").copy(currency = currency)).copy(currency = Some("XYZ"))
    sums(placed(of(NotChosen), of(Empty).copy(name = "b.tsv"))) shouldBe
      Map(at("prizes") -> amounts("2", "2"))
    reasons(placed(of(NotChosen).copy(currency = None))) shouldBe Vector(NoCurrency)
  }

  it should "be the table's where a sign that tells none agrees with it" in {
    def counts(seen: String, own: String): Boolean =
      placed(
        table(row("Food", "5").copy(currency = Unknown(seen))).copy(
          fund = Some("camp"),
          currency = Some(own)
        )
      ).unused.map(_.reason) != Vector(NoCurrency)
    Vector("$", "¤", "$ ¤").map(counts(_, "USD")) shouldBe Vector(true, true, true)
    Vector("$", "¤").map(counts(_, "EUR")) shouldBe Vector(false, true)
    Vector("$", "¤").map(counts(_, "CAD")) shouldBe Vector(true, true)
    Vector("", "zł", "$ zł", "USD ₴").map(counts(_, "USD")) shouldBe Vector.fill(4)(false)
  }

  it should "leave its row out where something else is seen" in {
    val unclear = row("1.1", "5").copy(currency = Unknown("$ €"), inFund = Is(BigDecimal(5)))
    why(unclear) shouldBe NoCurrency
    def paid(row: ExpenseRow) = placed(table(row)).unused.map(_.paid)
    paid(unclear) shouldBe Vector(Tally(1, Map("USD" -> BigDecimal(5)), 0))
    paid(unclear.copy(inFund = NotChosen)) shouldBe Vector(Tally(1, Map.empty, 1))
  }

  "The last day" should "be of any row of the fund, but not after today" in {
    val read = placed(
      table(
        row("1.1", "5"),
        row("", "").copy(date = Some(Day.plusDays(3))),
        row("1.1", "5").copy(date = Some(Today.plusDays(1))),
        row("Food", "5").copy(fund = Is("camp"), date = Some(Day.minusDays(1)))
      )
    )
    read.covered shouldBe Vector(
      Covered(
        "a.tsv",
        Day.minusDays(1),
        Day.plusDays(3),
        Map(OfMain -> Day.plusDays(3), PaidIn("camp", 2026) -> Day.minusDays(1)),
        Map.empty
      )
    )
    reasons(read) should contain(InFuture)
    placed().covered shouldBe empty
    placed(table(row("1.1", "5").copy(date = Some(Today)))).covered.map(_.own) shouldBe
      Vector(Map(OfMain -> Today))
  }

  it should "be told by budget year, also of a row that tells another than its day" in {
    val before = Day.minusYears(1)
    val rows = Vector(
      row("1.1", "5"),
      row("1.2", "5").copy(date = Some(before)),
      row("1.2", "5").copy(year = Is(2025)),
      // Nobody knows of which year this one is.
      row("1.1", "5").copy(date = Some(Day.plusDays(1)), year = Unknown("soon"))
    )
    val read = placed(table(rows*))
    read.covered.map(_.own) shouldBe Vector(Map(OfMain -> Day, PaidIn("main", 2025) -> Day))
    read.years shouldBe Set(2025, 2026)
  }

  "Equal rows" should "be counted and told, by two tables and in one" in {
    val first = table(row("1.1", "5"), row("1.1", "5"), row("1.1", "6"), row("", "7"))
    val second = table(
      row("1.1 Prizes for photos", "5.00"),
      row("1.1", "6").copy(currency = Is("USD")),
      row("1.10", "6"),
      row("1.1", "6").copy(date = Some(Day.plusDays(1))),
      row("", "7")
    ).copy(name = "b.tsv")
    val read = placed(first, second)
    sums(read)(at("prizes")) shouldBe amounts("5", "5", "6", "5", "6", "6")
    read.repeated shouldBe
      Vector(
        Repeated("main", "a.tsv", "a.tsv", areCounted = true, 1),
        Repeated("main", "a.tsv", "b.tsv", areCounted = true, 2),
        Repeated("main", "a.tsv", "b.tsv", areCounted = false, 1)
      )
  }

  "A table" should "take the place of another only by a person's word" in {
    val old = table(row("1.1", "5"), row("1.10", "6"))
    val young = table(row("1.1", "5")).copy(name = "b.tsv", replaces = Set("a.tsv"))
    val read = placed(old, young)
    sums(read) shouldBe Map(at("prizes") -> amounts("5"))
    read.repeated shouldBe empty
    read.replaced shouldBe Vector("a.tsv")
    val last = young.copy(name = "c.tsv", replaces = Set("b.tsv"))
    placed(old, young, last).replaced shouldBe Vector("a.tsv", "b.tsv")
  }

  it should "not be lost where two are said to replace each other, or one itself" in {
    val one = table(row("1.1", "5")).copy(replaces = Set("a.tsv", "b.tsv"))
    val two = table(row("1.1", "6")).copy(name = "b.tsv", replaces = Set("a.tsv"))
    val read = placed(one, two)
    sums(read) shouldBe Map(at("prizes") -> amounts("5", "6"))
    read.replaced shouldBe empty
  }

  it should "tell how many of its rows are on lines, and the days that it reaches" in {
    val late = row("1.1", "5").copy(date = Some(Day.plusDays(9)))
    val received = row("nowhere", "-7")
    val slip = row("1.1", "5").copy(date = Some(Today.plusYears(1)))
    val read = placed(table(row("1.1", "5"), late, row("nowhere", "6"), received, slip))
    read.ofTables shouldBe
      Map("a.tsv" -> RowsPlaced(2, 2, Some(Day), Some(Day.plusDays(9))))
    placed(table(row("1.1", "5").copy(date = None))).ofTables shouldBe
      Map("a.tsv" -> RowsPlaced(0, 1, None, None))
    placed(
      table().copy(replaces = Set("b.tsv")),
      table(row("1.1", "5")).copy(name = "b.tsv")
    ).ofTables shouldBe Map("a.tsv" -> RowsPlaced(0, 0, None, None))
  }

  "A rate that lacks" should "be told by its currencies and month" in {
    val local = table(
      row("1.1", "5").copy(date = Some(Day.minusYears(1)), year = Is(2026)),
      row("1.1", "6").copy(date = Some(Day.minusYears(1)), year = Is(2026)),
      row("1.1", "7").copy(date = Some(Day.minusYears(1).minusMonths(1)), year = Is(2026)),
      row("1.1", "8"),
      row("nowhere", "8").copy(date = Some(Day.minusYears(1)), year = Is(2026))
    ).copy(currency = Some("XYZ"))
    placed(local).ratesLacking shouldBe Vector(
      RateLacking("main", Some(2026), "XYZ", YearMonth.of(2025, 2), 1),
      RateLacking("main", Some(2026), "XYZ", YearMonth.of(2025, 3), 2)
    )
  }

  "What is placed" should "be shown by no text of it" in {
    val tables = table(row("Secret", "1234"), row("1.1", "1234"))
    val pair = LinePair("main", Some(2026), "Secret way", keyOf("gone"))
    val read = paired(pair)(tables)
    val shown =
      Vector(tables, tables.rows, read, read.spent.values, read.unused, read.ways, read.gone)
        .map(_.toString)
        .mkString
    read.ways should have size 1
    shown should not include "Secret"
    shown should not include "1234"
  }

  /** With a line of this number too. */
  private def having(numbers: String*): Budget =
    Ours.copy(lines =
      Ours.lines ++ numbers.map(number =>
        of2026(s"more-${number.replace('.', '-')}", number, s"Costs $number")
      )
    )

  private def placedIn(budget: Budget, pairs: LinePair*)(rows: ExpenseRow*): PlacedExpenses =
    Expenses.placed(Vector(table(rows*)), budget, pairs.toVector, Vector.empty, AtRate, Today)

  private def numeric(number: String): ExpenseRow = row(number, "5").copy(as = LineCell.Number)

  private def dated(day: LocalDate): ExpenseRow =
    row(day.toString, "5").copy(as = LineCell.Day(day))

  "A number that a spreadsheet may have changed" should "be of no line where it may be of two" in {
    val read = placed(table(numeric("1.1"), numeric("1.1"), row("1.1", "7")))
    sums(read) shouldBe Map(at("prizes") -> amounts("7"))
    reasons(read) shouldBe Vector(LostZero)
    read.ways.map(way => (way.written, way.rows.rows, way.changed)) shouldBe
      Vector(("1.1", 2, Some(ChangedNumber.LostZero(Vector("1.1", "1.10")))))
    read.ways.map(likelyOf) shouldBe Vector(Vector("prizes", "gifts"))
    read.ways.flatMap(_.changed).map(_.text).mkString should include("make the column text")
    val far = placedIn(having("3.100"))(numeric("3.1"))
    reasons(far) shouldBe Vector(LostZero)
    val whole = placedIn(having("1.0"))(numeric("1"))
    reasons(whole) shouldBe Vector(LostZero)
  }

  it should "not be settled by a pair, which is of the text" in {
    val pair = LinePair("main", Some(2026), "1.1", keyOf("gifts"))
    val read = paired(pair)(table(numeric("1.1"), row("1.1", "7")))
    sums(read) shouldBe Map(at("gifts") -> amounts("7"))
    reasons(read) shouldBe Vector(LostZero)
  }

  it should "be of its line where that is the only one, and asked about where only a zero fits" in {
    sums(placed(table(numeric("3.1")))).keySet shouldBe Set(at("fees"))
    val asked = placedIn(having("5.20"))(numeric("5.2"))
    reasons(asked) shouldBe Vector(UnknownLine)
    asked.ways.map(likelyOf) shouldBe Vector(Vector("more-5-20"))
    val pair = LinePair("main", Some(2026), "5.2", keyOf("more-5-20"))
    placedIn(having("5.20"), pair)(numeric("5.2")).unused shouldBe empty
    // Two lines of one number are no lost zero.
    reasons(placed(table(numeric("2.1")))) shouldBe Vector(UnknownLine)
  }

  "A number in a plain text" should "be of the line that has it, and told where it may be another" in {
    val rows =
      Vector("1.1", "1.10", "1.1 Prizes for photos", "3.1", "1.1", "2.1", "Gifts").zipWithIndex
        .map((written, at) => row(written, "5").copy(at = at + 2))
    val plain = table(rows*).copy(isPlainText = true)
    val read = placed(plain)
    read.maybeLostZero shouldBe Map("a.tsv" -> Vector(2, 6))
    read.spent.get(at("prizes")).map(_.map(_.at)) shouldBe Some(Vector(2, 4, 6))
    placed(table(rows*)).maybeLostZero shouldBe empty
    // A person has told the line, and a row that is not counted is told by its reason.
    val pair = LinePair("main", Some(2026), "1.1", keyOf("gifts"))
    paired(pair)(plain).maybeLostZero shouldBe empty
    placed(table(row("1.1", "")).copy(isPlainText = true)).maybeLostZero shouldBe empty
    ExpenseTable.isPlainText("a.CSV") shouldBe true
    ExpenseTable.isPlainText("a.tsv") shouldBe true
    ExpenseTable.isPlainText("a.xlsx") shouldBe false
  }

  "A date in the place of a line" should "be asked about by what may have been typed" in {
    val budget = having("1.3", "1.3.2", "12.4")
    val read = placedIn(budget)(
      dated(LocalDate.of(2026, 3, 1)),
      dated(LocalDate.of(2002, 3, 1)),
      dated(LocalDate.of(2026, 4, 12)),
      dated(LocalDate.of(2026, 5, 9)),
      dated(LocalDate.of(1998, 5, 9))
    )
    read.spent shouldBe empty
    reasons(read) shouldBe Vector(UnknownLine)
    read.ways.map(_.written) shouldBe
      Vector("2026-03-01", "2002-03-01", "2026-04-12", "2026-05-09", "1998-05-09")
    read.ways.flatMap(_.changed) shouldBe Vector(
      Vector("1.3"),
      Vector("1.3.2", "1.3"),
      Vector("12.4"),
      Vector("9.5", "9.5.26"),
      Vector("9.5.98", "9.5")
    ).map(ChangedNumber.Date(_))
    read.ways.map(likelyOf) shouldBe Vector(
      Vector("more-1-3"),
      Vector("more-1-3-2", "more-1-3"),
      Vector("more-12-4"),
      Vector.empty,
      Vector.empty
    )
    val pair = LinePair("main", Some(2026), "2026-03-01", keyOf("more-1-3"))
    placedIn(budget, pair)(dated(LocalDate.of(2026, 3, 1))).spent.keySet shouldBe
      Set(at("more-1-3"))
  }

  it should "be of a month and a year too on the first day of a month" in {
    val read = placedIn(having("1.13"))(dated(LocalDate.of(2013, 1, 1)))
    read.ways.flatMap(_.changed) shouldBe Vector(ChangedNumber.Date(Vector("1.1", "1.13")))
    read.ways.map(likelyOf) shouldBe Vector(Vector("prizes", "more-1-13"))
    val second = placedIn(having("1.13"))(dated(LocalDate.of(2013, 1, 2)))
    second.ways.flatMap(likelyOf) should not contain "more-1-13"
  }

  "The likely lines" should "have the number that stands in what is written, not its digits" in {
    val written = Vector("№ 1.10", "(1.10)", "1,10", "line 1.10", "№ 10", "Costs for 10 workshops")
    placed(table(written.map(row(_, "5"))*)).ways.map(likelyOf) shouldBe Vector(
      Vector("gifts"),
      Vector("gifts"),
      Vector("gifts"),
      Vector("gifts"),
      Vector.empty,
      Vector("workshops")
    )
  }

  "Every row" should "be in one place, with its sum" in {
    val random = Random(20_261_227)
    def one[A](of: A*): A = of(random.nextInt(of.size))
    def anyRow(at: Int): ExpenseRow =
      val sum = Some(BigDecimal(random.nextInt(4000) - 1000) / 100)
      ExpenseRow(
        at,
        one(
          None,
          Some(LocalDate.of(2024, 11, 1).plusDays(random.nextInt(900))),
          Some(Day.plusDays(random.nextInt(20)))
        ),
        one(sum, sum, sum, None),
        one(NotChosen, Empty, Is("USD"), Is("XYZ"), Is("EUR"), Unknown("$"), Unknown("?")),
        one(NotChosen, Empty, Is(BigDecimal(random.nextInt(50))), Unknown("x")),
        one(NotChosen, NotChosen, Empty, Is("camp"), Is("other"), Unknown("")),
        one("", "-", "1.1", "1.10", "2.1", "Gifts", "1.10 Gifts", "Food", "way", "gone", "3.1"),
        one(LineCell.Text, LineCell.Text, LineCell.Number, LineCell.Day(Day)),
        one(NotChosen, NotChosen, Empty, Is(2025), Is(2030), Unknown("y")),
        "",
        PaymentAccounts.Nothing,
        PaymentWords.Nothing
      )
    def anyTable(name: String): TableOfExpenses =
      TableOfExpenses(
        name,
        one(Some("main"), Some("camp"), None),
        one(Some("USD"), Some("EUR"), None),
        one(Set.empty, Set.empty, Set("a"), Set("b")),
        one(true, false),
        namesLines = true,
        Vector.tabulate(random.nextInt(40))(anyRow)
      )
    val currencies = Map("main" -> "USD", "camp" -> "EUR")
    /* What the row has of money, told apart from the code that is tested. */
    def moneyOf(table: TableOfExpenses, row: ExpenseRow): Option[Money] =
      val currency = row.currency match
        case Is(code)          => Some(code)
        case NotChosen | Empty => table.currency
        case Unknown(seen)     => table.currency.filter(_ == "USD" && seen == "$")
      val fund = row.fund match
        case Is(id)            => Some(id)
        case NotChosen | Empty => table.fund
        case Unknown(_)        => None
      row.amount
        .zip(currency)
        .map(Money(_, _))
        .orElse(
          row.inFund.known
            // A 0 beside an amount is none.
            .filter(_.signum != 0 || row.amount.forall(_.signum == 0))
            .zip(fund.flatMap(currencies.get))
            .map(Money(_, _))
        )
    val pairs = Vector(
      LinePair("main", Some(2026), "way", keyOf("gifts")),
      LinePair("main", Some(2026), "gone", keyOf("no-more"))
    )
    val seen = Vector
      .fill(300) {
        val tables = Vector("a", "b", "c").take(1 + random.nextInt(3)).map(anyTable)
        val read = paired(pairs*)(tables*)
        val rows = tables.filterNot(table => read.replaced.contains(table.name)).flatMap(_.rows)
        val spent = read.spent.values.flatten.toVector
        val unused = read.unused.flatMap(of => Vector(of.paid, of.received))
        spent.map(of => (of.table, of.at)).distinct should have size spent.size
        spent.size + unused.map(_.rows).sum shouldBe rows.size
        val money = tables
          .filterNot(table => read.replaced.contains(table.name))
          .flatMap(table => table.rows.map(moneyOf(table, _)))
        val counted = read.spent.toVector.flatMap((line, all) =>
          all.map(of => of.own.getOrElse(Money(of.amount, currencies(line.fund))))
        )
        Vector("USD", "EUR", "XYZ").foreach { currency =>
          def of(sums: Tally): BigDecimal = sums.sums.getOrElse(currency, BigDecimal(0))
          def sum(all: Vector[Money]): BigDecimal =
            all.filter(_.currency == currency).map(_.amount).sum
          sum(counted) + read.unused.map(all => of(all.paid) - of(all.received)).sum shouldBe
            sum(money.flatten)
        }
        unused.map(_.unsummed).sum shouldBe money.count(_.isEmpty)
        val asked = read.unused.filter(of => Set(UnknownLine, LineGone, LostZero)(of.reason))
        read.ways.map(_.rows.rows).sum shouldBe
          asked.map(of => of.paid.rows + of.received.rows).sum
        reasons(read)
      }
      .flatten
      .toSet
    // That needs rows that are known to be one payment.
    seen shouldBe UnusedReason.values.toSet - LinesDiffer - SumsDiffer
  }

  /** How `rows`, which write a line in `ways` ways that no line has, are put on so many `lines`. */
  private def manyPlaced(rows: Int, lines: Int, ways: Int): () => PlacedExpenses =
    val budget = Ours.copy(lines =
      Vector.tabulate(lines)(at =>
        of2026(s"line-$at", s"${at / 20 + 1}.${at % 20 + 1}", s"Example costs of the event $at")
      )
    )
    val all =
      Vector.tabulate(rows)(at => row(s"Costs number ${at % ways} for examples", "12.1"))
    () => Expenses.placed(Vector(table(all*)), budget, Vector.empty, Vector.empty, AtRate, Today)

  "Ten thousand rows" should "find their lines among two hundred without trying each with each" in {
    def ways(of: Int): Vector[WrittenWay] = manyPlaced(10_000, 200, of)().ways
    ways(500).count(_.likely.isDefined) shouldBe 500
    // As when the wrong column is chosen for the line.
    val many = ways(9_999)
    many should have size 9_999
    many.count(_.likely.isDefined) shouldBe 500
    many.headOption.flatMap(_.likely) shouldBe defined

    Vector(500, 9_999).foreach { of =>
      // By what is allocated, which does not depend on how busy the machine is.
      def work(rows: Int, lines: Int): Long =
        val placed = manyPlaced(rows, lines, of)
        LargeTable.allocated(placed())
      val whole = work(10_000, 200)
      withClue(s"$of ways, a quarter of the rows: ")(whole should be < work(2_500, 200) * 5)
      withClue(s"$of ways, a quarter of the lines: ")(
        whole should be < work(10_000, 50) * 3 / 2
      )
      // What allocates nothing. It takes 0.7 s, and was seen to take twice that on a busy machine.
      val placed = manyPlaced(10_000, 200, of)
      Vector.fill(3)(LargeTable.worked(placed())).min should be < 5.seconds.toNanos
    }
  }
