package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement.{
  ExpenseRow,
  LineCell,
  PaymentAccounts,
  PaymentWords,
  Told
}

/** A made-up budget, payments of a bank's statements, and where a person put them. */
trait PaymentTables:

  protected val Today = LocalDate.of(2026, 10, 1)
  protected val Day = LocalDate.of(2026, 3, 31)

  protected val Main = Fund(
    "main",
    "Example grant",
    "USD",
    LocalDate.of(2025, 1, 1),
    LocalDate.of(2026, 12, 31),
    true
  )
  protected val Camp =
    Fund("camp", "Example camp", "EUR", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 4, 30), false)

  protected def line(fund: String, year: Option[Int], key: String, number: String): Line = Line(
    fund,
    year,
    keyOf(key),
    None,
    Some(number),
    s"Example $key",
    None,
    None,
    None,
    LineOf.Nothing,
    None,
    None,
    Origins(SourceId("s1"), None, None, None)
  )

  protected def keyOf(text: String): LineKey =
    LineKey.read(text).getOrElse(throw IllegalArgumentException(text))

  protected val Ours = Budget(
    Vector(Main, Camp),
    Vector(
      line("main", Some(2026), "rent", "1"),
      line("main", Some(2026), "post", "2"),
      line("main", Some(2026), "fees", "3"),
      line("main", Some(2025), "rent", "1"),
      line("camp", None, "food", "1")
    ),
    Vector.empty
  )

  protected val Rent = LineAt("main", Some(2026), keyOf("rent"))
  protected val Post = LineAt("main", Some(2026), keyOf("post"))
  protected val Fees = LineAt("main", Some(2026), keyOf("fees"))
  protected val Food = LineAt("camp", None, keyOf("food"))
  protected val Gone = LineAt("main", Some(2026), keyOf("no-more"))

  protected val AtRate = Rates(
    Vector(
      LocalRate("USD", "XYZ", RatePeriod.Year(2026), BigDecimal(40)),
      LocalRate("EUR", "XYZ", RatePeriod.Year(2026), BigDecimal(50))
    )
  )

  protected def row(at: Int, amount: String): ExpenseRow = ExpenseRow(
    at,
    Some(Day),
    Some(BigDecimal(amount)),
    Told.NotChosen,
    Told.NotChosen,
    Told.NotChosen,
    "",
    LineCell.Text,
    Told.NotChosen,
    "",
    PaymentAccounts.Nothing,
    PaymentWords.Nothing
  )

  extension (row: ExpenseRow)
    protected def to(payee: String, tax: String = ""): ExpenseRow =
      row.copy(words = PaymentWords(payee, "Example purpose", tax))
    protected def on(day: LocalDate): ExpenseRow = row.copy(date = Some(day))

  protected def named(name: String, rows: ExpenseRow*): TableOfExpenses =
    TableOfExpenses(
      name,
      Some("main"),
      Some("XYZ"),
      Set.empty,
      isPlainText = true,
      namesLines = false,
      rows.toVector
    )

  protected def table(rows: ExpenseRow*): TableOfExpenses = named("a.csv", rows*)

  protected def paid(amount: String, nth: Nth = Nth.Only, document: String = ""): NumberedPayment =
    NumberedPayment(PaymentId.of(Day, Money(BigDecimal(amount), "XYZ"), document), nth)

  /** A part on a line, or of no grant. */
  protected def part(line: Option[LineAt], amount: BigDecimal): PaymentPart =
    PaymentPart(line.fold(PutOn.NoGrant)(PutOn.Line(_)), None, amount)

  /** The whole of a payment on one line, or of no grant. */
  protected def whole(of: NumberedPayment, line: Option[LineAt]): PaymentChoice =
    PaymentChoice(of, Vector(part(line, of.id.amount)))

  protected def put(amount: String, line: LineAt, nth: Nth = Nth.Only): PaymentChoice =
    whole(paid(amount, nth), Some(line))

  protected def divided(amount: String, parts: (Option[LineAt], String)*): PaymentChoice =
    PaymentChoice(
      paid(amount),
      parts.toVector.map((line, sum) => part(line, BigDecimal(sum)))
    )

  protected def placed(choices: PaymentChoice*)(tables: TableOfExpenses*): PlacedExpenses =
    Expenses.placed(tables.toVector, Ours, Vector.empty, choices.toVector, AtRate, Today)

  protected def listed(choices: PaymentChoice*)(tables: TableOfExpenses*): Vector[Payment] =
    listedWith()(choices*)(tables*)

  /** Those of a project with these categories. */
  protected def listedWith(categories: Category*)(choices: PaymentChoice*)(
      tables: TableOfExpenses*
  ): Vector[Payment] =
    val files =
      SpendingFiles(AtRate, Vector.empty, Vector.empty, choices.toVector, Some(categories.toVector))
    Expenses.payments(tables.toVector, Ours, files, Today)

  protected def sums(of: PlacedExpenses): Map[LineAt, Vector[(Int, BigDecimal)]] =
    of.spent.map((line, rows) => line -> rows.map(row => (row.at, row.amount)))

  protected def reasons(of: PlacedExpenses): Vector[(UnusedReason, Int)] =
    of.unused.map(one => (one.reason, one.paid.rows + one.received.rows))

  protected def one(at: Int, sum: String): (Int, BigDecimal) = (at, BigDecimal(sum))
