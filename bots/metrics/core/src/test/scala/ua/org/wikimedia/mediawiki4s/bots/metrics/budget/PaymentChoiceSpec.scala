package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate

import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Made-up payments of a bank's statement, and where a person put them. */
class PaymentChoiceSpec extends AnyFlatSpec with Matchers:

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

  private def line(fund: String, year: Option[Int], key: String, number: String): Line = Line(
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

  private def keyOf(text: String): LineKey = LineKey.read(text).getOrElse(fail(text))

  private val Ours = Budget(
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

  private val Rent = LineAt("main", Some(2026), keyOf("rent"))
  private val Post = LineAt("main", Some(2026), keyOf("post"))
  private val Fees = LineAt("main", Some(2026), keyOf("fees"))
  private val Food = LineAt("camp", None, keyOf("food"))
  private val Gone = LineAt("main", Some(2026), keyOf("no-more"))

  private val AtRate = Rates(
    Vector(
      LocalRate("USD", "XYZ", RatePeriod.Year(2026), BigDecimal(40)),
      LocalRate("EUR", "XYZ", RatePeriod.Year(2026), BigDecimal(50))
    )
  )

  private def row(at: Int, amount: String): ExpenseRow = ExpenseRow(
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
    PaymentWords.Nothing
  )

  extension (row: ExpenseRow)
    private def to(payee: String, tax: String = ""): ExpenseRow =
      row.copy(words = PaymentWords(payee, "Example purpose", tax))
    private def on(day: LocalDate): ExpenseRow = row.copy(date = Some(day))

  private def named(name: String, rows: ExpenseRow*): TableOfExpenses =
    TableOfExpenses(
      name,
      Some("main"),
      Some("XYZ"),
      Set.empty,
      isPlainText = true,
      namesLines = false,
      rows.toVector
    )

  private def table(rows: ExpenseRow*): TableOfExpenses = named("a.csv", rows*)

  private def paid(amount: String, nth: Nth = Nth.Only, document: String = ""): NumberedPayment =
    NumberedPayment(PaymentId.of(Day, Money(BigDecimal(amount), "XYZ"), document), nth)

  /** The whole of a payment on one line, or of no grant. */
  private def whole(of: NumberedPayment, line: Option[LineAt]): PaymentChoice =
    PaymentChoice(of, Vector(PaymentPart(line, of.id.amount)))

  private def put(amount: String, line: LineAt, nth: Nth = Nth.Only): PaymentChoice =
    whole(paid(amount, nth), Some(line))

  private def divided(amount: String, parts: (Option[LineAt], String)*): PaymentChoice =
    PaymentChoice(
      paid(amount),
      parts.toVector.map((line, part) => PaymentPart(line, BigDecimal(part)))
    )

  private def placed(choices: PaymentChoice*)(tables: TableOfExpenses*): PlacedExpenses =
    Expenses.placed(tables.toVector, Ours, Vector.empty, choices.toVector, AtRate, Today)

  private def listed(choices: PaymentChoice*)(tables: TableOfExpenses*): Vector[Payment] =
    val files = SpendingFiles(AtRate, Vector.empty, Vector.empty, choices.toVector)
    Expenses.payments(tables.toVector, Ours, files, Today)

  private def sums(of: PlacedExpenses): Map[LineAt, Vector[(Int, BigDecimal)]] =
    of.spent.map((line, rows) => line -> rows.map(row => (row.at, row.amount)))

  private def reasons(of: PlacedExpenses): Vector[(UnusedReason, Int)] =
    of.unused.map(one => (one.reason, one.paid.rows + one.received.rows))

  private def one(at: Int, sum: String): (Int, BigDecimal) = (at, BigDecimal(sum))

  "A payment without a line" should "be of the line on which a person put it, and else of none" in {
    val read = placed(put("400", Rent))(table(row(2, "400"), row(3, "80")))
    sums(read) shouldBe Map(Rent -> Vector(one(2, "10")))
    read.spent(Rent).map(_.own) shouldBe Vector(Some(Money(BigDecimal(400), "XYZ")))
    reasons(read) shouldBe Vector((NoLine, 1))
    read.ways shouldBe empty
    read.choices shouldBe ChoicesTold.Nothing
  }

  it should "go by the choice before what is written, with its fund and its budget year" in {
    val rows = Vector(row(2, "400").copy(written = "2"), row(3, "100"), row(4, "40"))
    val before = LineAt("main", Some(2025), keyOf("rent"))
    val read = placed(put("400", Rent), put("100", Food), put("40", before))(table(rows*))
    sums(read) shouldBe Map(
      Rent -> Vector(one(2, "10")),
      Food -> Vector(one(3, "2")),
      before -> Vector(one(4, "1"))
    )
    read.unused shouldBe empty
    read.until shouldBe Map(
      FundAt("main", Some(2026)) -> Day,
      FundAt("main", Some(2025)) -> Day,
      FundAt("camp", None) -> Day
    )
    // A statement of the whole organisation has no fund of its own.
    sums(placed(put("400", Rent))(table(row(2, "400")).copy(fund = None))) shouldBe
      Map(Rent -> Vector(one(2, "10")))
  }

  it should "use the sum in the fund's currency only in a fund of that currency" in {
    val known = row(2, "400").copy(inFund = Told.Is(BigDecimal(11)))
    sums(placed(put("400", Rent))(table(known))) shouldBe Map(Rent -> Vector(one(2, "11")))
    sums(placed(put("400", Food))(table(known))) shouldBe Map(Food -> Vector(one(2, "8")))
    val unread = known.copy(inFund = Told.Unknown("x"))
    reasons(placed(put("400", Rent))(table(unread))) shouldBe Vector((NoAmount, 1))
    sums(placed(put("400", Food))(table(unread))) shouldBe Map(Food -> Vector(one(2, "8")))
  }

  it should "be told where it lacks a rate, a day of the fund or its line" in {
    val early = LocalDate.of(2026, 2, 1)
    val far = PaymentId.of(early, Money(BigDecimal(5), "XYZ"), "")
    val foreign = PaymentId.of(Day, Money(BigDecimal(7), "ABC"), "")
    val read = placed(
      whole(NumberedPayment(far, Nth.Only), Some(Food)),
      whole(NumberedPayment(foreign, Nth.Only), Some(Rent)),
      put("400", Gone)
    )(
      table(row(2, "5").on(early), row(3, "7").copy(currency = Told.Is("ABC")), row(4, "400"))
    )
    read.spent shouldBe empty
    read.unused.map(of => (of.fund, of.year, of.reason)) shouldBe Vector(
      (Some("camp"), None, OutsideFund),
      (Some("main"), Some(2026), NoRate),
      (Some("main"), Some(2026), LineGone)
    )
    read.withoutRate shouldBe Map(2026 -> Vector(Money(BigDecimal(7), "ABC")))
    // Nothing is written that a pair could settle.
    read.ways shouldBe empty
    read.choices shouldBe ChoicesTold(0, 0, 1)
  }

  "A payment not from a grant" should "be in no sum, and not among those that lack a line" in {
    val read = placed(whole(paid("400"), None), whole(paid("-80"), None), put("40", Rent))(
      table(row(2, "400"), row(3, "-80"), row(4, "40"))
    )
    sums(read) shouldBe Map(Rent -> Vector(one(4, "1")))
    read.unused shouldBe empty
    read.uncounted shouldBe empty
    read.ofNoGrant shouldBe Vector(
      OfNoGrant(
        2026,
        Tally(1, Map("XYZ" -> BigDecimal(400)), 0),
        Tally(1, Map("XYZ" -> BigDecimal(80)), 0)
      )
    )
    // The table is still known until its day.
    placed(whole(paid("400"), None))(table(row(2, "400"))).until shouldBe
      Map(FundAt("main", Some(2026)) -> Day)
  }

  "A choice" should "stay with its payment in newer and overlapping statements" in {
    val choices = Vector(put("400", Rent), whole(paid("80", document = "17"), Some(Post)))
    val later = row(9, "5").on(Day.plusDays(9))
    val numbered = row(3, "80").copy(document = "17")
    val old = named("old.csv", row(2, "400"), numbered)
    // A newer export has other row numbers, and zeros before the number.
    val newer =
      named("new.csv", later, row(7, "80.00").copy(document = "0017"), row(8, "400.0"))
    sums(placed(choices*)(old)) shouldBe
      Map(Rent -> Vector(one(2, "10")), Post -> Vector(one(3, "2")))
    val read = placed(choices*)(newer)
    sums(read) shouldBe Map(Rent -> Vector(one(8, "10")), Post -> Vector(one(7, "2")))
    reasons(read) shouldBe Vector((NoLine, 1))
    val both = placed(choices*)(old, newer)
    sums(both)(Rent) shouldBe Vector(one(2, "10"), one(8, "10"))
    both.repeated shouldBe Vector(Repeated("main", "old.csv", "new.csv", true, 2))
    val inPlace = placed(choices*)(old, newer.copy(replaces = Set("old.csv")))
    sums(inPlace) shouldBe sums(read)
  }

  it should "count nowhere, and be told, once its payment has another amount or document" in {
    val choice = whole(paid("400", document = "17"), Some(Rent))
    for other <- Vector(
        row(2, "401").copy(document = "17"),
        row(2, "400").copy(document = "18"),
        row(2, "400"),
        row(2, "-400").copy(document = "17"),
        row(2, "400").copy(document = "17").on(Day.plusDays(1)),
        row(2, "400").copy(document = "17", currency = Told.Is("USD"))
      )
    do
      val read = placed(choice)(table(other))
      read.spent shouldBe empty
      reasons(read) shouldBe Vector((NoLine, 1))
      read.choices shouldBe ChoicesTold(1, 0, 0)
  }

  "Equal payments" should "be told apart by their order, and asked about again with a third" in {
    val choices = Vector(put("400", Rent, Nth(1, 2)), put("400", Post, Nth(2, 2)))
    val two = Vector(row(2, "400"), row(5, "400"))
    val read = placed(choices*)(table(two*))
    sums(read) shouldBe Map(Rent -> Vector(one(2, "10")), Post -> Vector(one(5, "10")))
    read.payments shouldBe Map(paid("400").id -> Set(2))
    val three = placed(choices*)(table(two :+ row(6, "400")*))
    three.spent shouldBe empty
    reasons(three) shouldBe Vector((NoLine, 3))
    three.choices shouldBe ChoicesTold(0, 2, 0)
    val alone = placed(choices*)(table(row(2, "400")))
    alone.spent shouldBe empty
    alone.choices shouldBe ChoicesTold(0, 2, 0)
    // A choice for one alone does not hold for two.
    reasons(placed(put("400", Rent))(table(two*))) shouldBe Vector((NoLine, 2))
  }

  it should "be counted apart in each table" in {
    val choices = Vector(put("400", Rent), put("400", Post, Nth(1, 2)), put("400", Post, Nth(2, 2)))
    val read =
      placed(choices*)(named("a.csv", row(2, "400")), named("b.csv", row(2, "400"), row(3, "400")))
    sums(read) shouldBe
      Map(Rent -> Vector(one(2, "10")), Post -> Vector(one(2, "10"), one(3, "10")))
    read.payments shouldBe Map(paid("400").id -> Set(1, 2))
    read.choices shouldBe ChoicesTold.Nothing
  }

  "A divided payment" should "have each part on its line, in that fund's currency" in {
    val choice =
      divided("400", Some(Rent) -> "100", Some(Food) -> "250", None -> "50")
    val read = placed(choice)(table(row(2, "400")))
    sums(read) shouldBe Map(Rent -> Vector(one(2, "2.5")), Food -> Vector(one(2, "5")))
    read.spent(Food).map(_.own) shouldBe Vector(Some(Money(BigDecimal(250), "XYZ")))
    read.ofNoGrant.map(_.paid.sums) shouldBe Vector(Map("XYZ" -> BigDecimal(50)))
    val known = row(2, "400").copy(inFund = Told.Is(BigDecimal(12)))
    sums(placed(divided("400", Some(Rent) -> "100", Some(Post) -> "300"))(table(known))) shouldBe
      Map(Rent -> Vector(one(2, "3")), Post -> Vector(one(2, "9")))
    // A refund is divided as a payment is.
    sums(
      placed(divided("-400", Some(Rent) -> "-100", Some(Post) -> "-300"))(
        table(row(2, "-400"))
      )
    ) shouldBe Map(Rent -> Vector(one(2, "-2.5")), Post -> Vector(one(2, "-7.5")))
  }

  it should "be told as standing twice by what is counted of it" in {
    def twice(choice: PaymentChoice, more: ExpenseRow => ExpenseRow = identity) =
      placed(choice)(named("a.csv", more(row(2, "400"))), named("b.csv", more(row(2, "400"))))
    def told(areCounted: Boolean) = Vector(Repeated("main", "a.csv", "b.csv", areCounted, 1))
    val onTwo = divided("400", Some(Rent) -> "300", Some(Post) -> "100")
    val inPart = divided("400", Some(Rent) -> "300", None -> "100")
    sums(twice(inPart)) shouldBe Map(Rent -> Vector(one(2, "7.5"), one(2, "7.5")))
    for choice <- Vector(onTwo, inPart, divided("400", None -> "100", Some(Rent) -> "300")) do
      twice(choice).repeated shouldBe told(true)
    twice(divided("400", Some(Gone) -> "300", Some(Rent) -> "100")).repeated shouldBe told(true)
    twice(put("400", Gone)).repeated shouldBe told(false)
    // Of no grant it is twice in that sum, and was told before somebody chose too.
    val apart = twice(whole(paid("400"), None))
    apart.ofNoGrant.map(_.paid.rows) shouldBe Vector(2)
    apart.repeated shouldBe told(false)
    placed()(named("a.csv", row(2, "400")), named("b.csv", row(2, "400"))).repeated shouldBe
      told(false)
    // A 0 in the fund's currency is told by the same rows.
    val zero = (row: ExpenseRow) => row.copy(inFund = Told.Is(BigDecimal(0)))
    twice(inPart, zero).zeroInFund shouldBe Map("a.csv" -> 1, "b.csv" -> 1)
    twice(whole(paid("400"), None), zero).zeroInFund shouldBe empty
  }

  it should "be refused where its parts do not make it" in {
    def problem(choice: PaymentChoice) = PaymentChoice.problem(choice, Ours)
    problem(divided("400", Some(Rent) -> "100", None -> "300")) shouldBe None
    problem(put("0", Rent)) shouldBe None
    for parts <- Vector(
        Vector("100", "299.99"),
        Vector("500", "-100"),
        Vector("400", "0"),
        Vector("399"),
        Vector.empty
      )
    do
      withClue(parts) {
        problem(divided("400", parts.map(Some(Rent) -> _)*)) shouldBe Some(ChoiceProblem.NotWhole)
      }
    problem(put("400", Gone)) shouldBe Some(ChoiceProblem.NoLine)
    problem(put("400", Rent.copy(key = LineKey.Total))) shouldBe Some(ChoiceProblem.NoLine)
    ChoiceProblem.values.map(_.text).mkString should not include "400"
  }

  "The choices' file" should "be read back as it was written" in {
    val choices = Vector(
      put("400", Rent),
      whole(paid("-80.5", Nth(2, 3), "\"A\" 12"), Some(Food)),
      whole(paid("7"), None),
      divided("400.25", Some(Rent) -> "100", None -> "300.25")
    )
    val text = PaymentChoice.write(choices)
    text.linesIterator.next() shouldBe
      "day\tamount\tcurrency\tdocument\tnth\tfund\tyear\tkey\tpart"
    text should include("2026-03-31\t400\tXYZ\t\t\tmain\t2026\trent\t\n")
    text should include("\t2 of 3\tcamp\t\tfood\t\n")
    PaymentChoice.read(text.getBytes(UTF_8), Ours) shouldBe Right(choices)
    PaymentChoice.read(PaymentChoice.write(Vector.empty).getBytes(UTF_8), Ours) shouldBe
      Right(Vector.empty)
    // A line that is gone is no problem of the file.
    val gone = Vector(put("400", Gone))
    PaymentChoice.read(PaymentChoice.write(gone).getBytes(UTF_8), Ours) shouldBe Right(gone)
  }

  it should "tell every row that cannot be, and quote none" in {
    def problems(rows: String*): Vector[(Option[Long], Option[String])] =
      val text = (PaymentChoice.Header.mkString("\t") +: rows.map(_.replace("|", "\t")))
        .mkString("", "\n", "\n")
      PaymentChoice.read(text.getBytes(UTF_8), Ours) match
        case Right(_)  => Vector.empty
        case Left(all) =>
          all.map(_.text).mkString should not include "Secret"
          all.map(of => (of.line, of.column))
    val good = "2026-03-31|400|XYZ|1||main|2026|rent|"
    problems(good) shouldBe empty
    problems(
      good,
      "31.03.2026|400|XYZ|2||main|2026|rent|",
      "2026-03-31|1,234|XYZ|3||main|2026|rent|",
      "2026-03-31|400|Secret|4||main|2026|rent|",
      "2026-03-31|400|XYZ|5|3 of 2|main|2026|rent|",
      "2026-03-31|400|XYZ|6||Secret|2026|rent|",
      "2026-03-31|400|XYZ|7||main||rent|",
      "2026-03-31|400|XYZ|8||main|2026||",
      "2026-03-31|400|XYZ|9||||rent|",
      "2026-03-31|400|XYZ|10||main|2026|total|",
      "2026-03-31|400|XYZ|11||main|2026|rent|Secret"
    ) shouldBe Vector(
      (Some(3L), Some("day")),
      (Some(4L), Some("amount")),
      (Some(5L), Some("currency")),
      (Some(6L), Some("nth")),
      (Some(7L), Some("fund")),
      (Some(8L), Some("year")),
      (Some(9L), Some("key")),
      (Some(10L), Some("fund")),
      (Some(11L), Some("key")),
      (Some(12L), Some("part"))
    )
    val part = "2026-03-31|400|XYZ|1||main|2026|post|"
    problems(good, part) shouldBe Vector((Some(3L), Some("part")))
    problems(good + "100", part) shouldBe Vector((Some(3L), Some("part")))
    problems(good + "100", part + "200") shouldBe Vector((Some(3L), Some("part")))
    problems(good + "500", part + "-100") shouldBe Vector((Some(3L), Some("part")))
    problems(good + "100", part + "300") shouldBe empty
  }

  "Choices" should "take the place of those of the same payments, or be taken back" in {
    val had = Vector(put("400", Rent), put("80", Rent), put("5", Post))
    PaymentChoice.having(
      had,
      Vector(put("80", Fees), put("6", Rent), put("400", Post, Nth(1, 2))),
      Set(paid("5"))
    ) shouldBe Vector(
      put("400", Rent),
      put("80", Fees),
      put("6", Rent),
      put("400", Post, Nth(1, 2))
    )
  }

  "A suggestion" should "be the line of the latest payment to the same payee" in {
    val march = (1 to 5).map(LocalDate.of(2026, 3, _))
    def on(at: Int, line: Option[LineAt]): PaymentChoice =
      val id = PaymentId.of(march(at - 1), Money(BigDecimal(at), "XYZ"), "")
      whole(NumberedPayment(id, Nth.Only), line)
    def rows(payees: (String, String)*): TableOfExpenses =
      table(
        payees.zipWithIndex.map { case ((payee, tax), at) =>
          row(at + 1, (at + 1).toString).on(march(at)).to(payee, tax)
        }*
      )
    def suggested(choices: PaymentChoice*)(table: TableOfExpenses): Vector[Vector[LineAt]] =
      listed(choices*)(table).map(_.suggested)
    val shop = ("Example Shop", "")
    val same = rows(shop, ("EXAMPLE  shop", ""), ("Other", ""), ("", ""))
    suggested(on(1, Some(Rent)))(same) shouldBe
      Vector(Vector.empty, Vector(Rent), Vector.empty, Vector.empty)
    // Two lines among the last three, the latest first, and none of one before them.
    suggested(on(1, Some(Fees)), on(2, Some(Rent)), on(3, Some(Post)), on(4, Some(Rent)))(
      rows(shop, shop, shop, shop, shop)
    ).lastOption shouldBe Some(Vector(Rent, Post))
    // Payments are looked at, and not the rows of overlapping statements.
    val three = rows(shop, shop, shop, shop)
    listed(on(1, Some(Rent)), on(2, Some(Post)), on(3, Some(Post)))(
      three,
      three.copy(name = "b.csv", rows = three.rows.slice(2, 3))
    ).filter(_.at == 4).map(_.suggested) shouldBe Vector(Vector(Post, Rent))
    // The number is of one payee, whatever the name; many have the number of nobody.
    suggested(on(1, Some(Rent)))(rows(("A", "1234567"), ("B", "1234567"), ("A", ""))) shouldBe
      Vector(Vector.empty, Vector(Rent), Vector.empty)
    suggested(on(1, Some(Rent)))(rows(("A", "0000000000"), ("B", "0000000000"))) shouldBe
      Vector(Vector.empty, Vector.empty)
    // Not of what was divided, or of no grant.
    suggested(on(1, None))(rows(shop, shop)).flatten shouldBe empty
    val parts =
      Vector(PaymentPart(Some(Rent), BigDecimal("0.5")), PaymentPart(None, BigDecimal("0.5")))
    suggested(on(1, None).copy(parts = parts))(rows(shop, shop)).flatten shouldBe empty
    // It counts nothing.
    placed(on(1, Some(Rent)))(same).spent.values.flatten should have size 1
  }

  it should "be of the payment's own budget year, or not be there" in {
    val before = Day.minusYears(1)
    val id = NumberedPayment(PaymentId.of(before, Money(BigDecimal(400), "XYZ"), ""), Nth.Only)
    def of(line: LineAt) =
      listed(whole(id, Some(line)))(
        table(row(2, "400").on(before).to("Shop"), row(3, "80").to("Shop"))
      ).lastOption.map(_.suggested)
    of(LineAt("main", Some(2025), keyOf("rent"))) shouldBe Some(Vector(Rent))
    of(Gone.copy(year = Some(2025))) shouldBe Some(Vector.empty)
  }

  "The list of payments" should "have every row with its words, its place and its choice" in {
    val undated = row(5, "9").copy(date = None).to("Nobody")
    val choice = divided("400", Some(Rent) -> "100", None -> "300")
    val list = listed(choice, put("7", Gone))(
      table(row(2, "400").to("Shop"), row(3, "7"), row(4, "80").copy(written = "2"), undated)
    )
    list.map(of => (of.at, of.paid, of.parts.map(_.place))) shouldBe Vector(
      (2, Some(paid("400")), Vector(PaymentPlace.On(Rent), PaymentPlace.OfNoGrant)),
      (3, Some(paid("7")), Vector(PaymentPlace.NotCounted(LineGone))),
      (4, Some(paid("80")), Vector(PaymentPlace.On(Post))),
      (5, None, Vector(PaymentPlace.NotCounted(NoDate)))
    )
    list.map(_.choice) shouldBe Vector(Some(choice), Some(put("7", Gone)), None, None)
    list.headOption.map(_.words) shouldBe Some(PaymentWords("Shop", "Example purpose", ""))
    list.map(_.isIn(2026, Ours)) shouldBe Vector(true, true, true, true)
    list.map(_.isIn(2025, Ours)) shouldBe Vector(false, false, false, true)
    list.toString should not include "Shop"
    list.map(_.words).toString should not include "Shop"
  }

  it should "be of each year whose numbers tell the payment, and of its own" in {
    val before = LocalDate.of(2025, 12, 30)
    def years(row: ExpenseRow, line: Option[LineAt] = None, fund: Option[String] = Some("main")) =
      val id = PaymentId.of(before, Money(BigDecimal(400), "XYZ"), "")
      val choices = line.map(of => whole(NumberedPayment(id, Nth.Only), Some(of))).toVector
      listed(choices*)(table(row.on(before)).copy(fund = fund))
        .flatMap(of => Vector(2025, 2026).filter(of.isIn(_, Ours)))
    val open = row(2, "400")
    years(open) shouldBe Vector(2025)
    years(open.copy(year = Told.Is(2026))) shouldBe Vector(2025, 2026)
    years(open, Some(Rent)) shouldBe Vector(2025, 2026)
    years(open, Some(Gone)) shouldBe Vector(2025, 2026)
    // Whose fund or year nobody knows is told in every year, and of a fund without years in each.
    years(open.copy(year = Told.Unknown("x"))) shouldBe Vector(2025, 2026)
    years(open, None, None) shouldBe Vector(2025, 2026)
    years(open, None, Some("camp")) shouldBe Vector(2025, 2026)
  }

  "Every payment" should "be in one place with its sum, whatever a person chose" in {
    val random = Random(20_261_228)
    def one[A](of: A*): A = of(random.nextInt(of.size))
    val lines = Vector(Some(Rent), Some(Post), Some(Food), Some(Gone), None)
    for _ <- 1 to 200 do
      val rows = Vector.tabulate(random.nextInt(30))(at =>
        row(at + 2, one("400", "-80", "7", "9")).copy(
          written = one("", "", "2", "way"),
          document = one("", "1"),
          currency = one(Told.NotChosen, Told.Is("ABC"))
        )
      )
      val all = listed()(table(rows*)).flatMap(_.paid)
      val choices = all.filter(_ => random.nextBoolean()).map { of =>
        val part = PaymentPart(one(lines*), of.id.amount / 4)
        one(
          whole(of, one(lines*)),
          PaymentChoice(of, Vector(part, PaymentPart(one(lines*), of.id.amount * 3 / 4)))
        )
      }
      choices.flatMap(PaymentChoice.problem(_, Ours)).toSet should not contain
        ChoiceProblem.NotWhole
      val read = placed(choices*)(table(rows*))
      def sumOf(money: Vector[Money]) =
        money.filter(_.amount.signum != 0).groupMapReduce(_.currency)(_.amount)(_ + _)
      val apart = (read.unused.map(of => of.paid -> of.received) ++
        read.ofNoGrant.map(of => of.paid -> of.received)).flatMap((paid, received) =>
        paid.sums.map((code, sum) => Money(sum, code)).toVector ++
          received.sums.map((code, sum) => Money(-sum, code))
      )
      sumOf(read.spent.values.flatten.flatMap(_.own).toVector ++ apart) shouldBe
        sumOf(all.map(of => Money(of.id.amount, of.id.currency)))
      read.choices.copy(gone = 0) shouldBe ChoicesTold.Nothing
  }

  "Many payments" should "be placed at once" in {
    val rows = Vector.tabulate(1500)(at =>
      row(at + 2, (at % 700 + 1).toString).copy(document = at.toString).to(s"Shop ${at % 90}")
    )
    val choices = rows.map(of =>
      whole(paid(of.amount.fold("")(_.toString), document = of.document), Some(Rent))
    )
    placed(choices*)(table(rows*)).spent(Rent) should have size 1500
    val text = PaymentChoice.write(PaymentChoice.having(Vector.empty, choices, Set.empty))
    PaymentChoice.read(text.getBytes(UTF_8), Ours) shouldBe Right(choices)
    val half = listed(choices.take(750)*)(table(rows*))
    half.count(_.suggested == Vector(Rent)) shouldBe 750
  }
