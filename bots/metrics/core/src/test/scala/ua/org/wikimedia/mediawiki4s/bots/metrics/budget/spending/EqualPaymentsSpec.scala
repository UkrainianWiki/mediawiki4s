package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending

import java.time.LocalDate

import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement.{
  ExpenseRow,
  PaymentAccounts,
  PaymentWords,
  Told
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.{BudgetView, Money, PaymentTables}

/** A made-up payment that stands in several statements. */
class EqualPaymentsSpec extends AnyFlatSpec with Matchers with PaymentTables:

  import UnusedReason.*

  private val Ours1 = PaymentAccounts("XX00EXAMPLE1", "XX00SHOP1")
  private val OtherShop = Ours1.copy(other = "XX00SHOP2")

  /** A payment with all by which it is known in two statements. */
  private def full(at: Int, amount: String): ExpenseRow =
    row(at, amount).copy(document = "17", accounts = Ours1)

  private def of(amount: String, nth: Nth): NumberedPayment = paid(amount, nth, "17")

  private def onRent(nth: Nth): PaymentChoice = whole(of("400", nth), Some(Rent))

  /** What the rows say of their lines. */
  private def lined(table: TableOfExpenses): TableOfExpenses = table.copy(namesLines = true)

  private def unusedRows(of: PlacedExpenses): Int = reasons(of).map((_, rows) => rows).sum

  "A payment in two statements" should "be counted once, on the line that a person chose" in {
    val a = named("a.csv", full(2, "400"), row(3, "80"))
    val b = named("b.csv", row(5, "7"), full(6, "400.00").copy(document = "0017"))
    val open = placed()(a, b)
    reasons(open) shouldBe Vector((NoLine, 3))
    open.joined shouldBe Vector(Joined("a.csv", "b.csv", 1))
    open.repeated shouldBe empty
    val read = placed(onRent(Nth.Only))(a, b)
    sums(read) shouldBe Map(Rent -> Vector(one(2, "10")))
    read.choices shouldBe ChoicesTold.Nothing
    // It stays there with either statement alone.
    sums(placed(onRent(Nth.Only))(a)) shouldBe Map(Rent -> Vector(one(2, "10")))
    sums(placed(onRent(Nth.Only))(b)) shouldBe Map(Rent -> Vector(one(6, "10")))
  }

  it should "be a row of either in what is told of each" in {
    val a = named("a.csv", full(2, "400"), row(3, "80"))
    val b = named("b.csv", row(5, "7").on(Day.minusDays(3)), full(6, "400"))
    for tables <- Vector(Vector(a, b), Vector(b, a)) do
      withClue(tables.map(_.name)) {
        placed(onRent(Nth.Only))(tables*).ofTables shouldBe Map(
          "a.csv" -> RowsPlaced(1, 1, Some(Day), Some(Day)),
          "b.csv" -> RowsPlaced(1, 1, Some(Day.minusDays(3)), Some(Day))
        )
      }
    // A statement with nothing of its own still has its days.
    placed()(a, named("b.csv", full(6, "400"))).ofTables("b.csv") shouldBe
      RowsPlaced(0, 1, Some(Day), Some(Day))
  }

  it should "be as many payments as the statement with most of them has" in {
    val two = Vector(full(2, "400"), full(3, "400"))
    val three = Vector(full(7, "400"), full(8, "400"), full(9, "400"))
    for (first, second) <- Vector(two -> three, three -> two) do
      val read = placed()(named("a.csv", first*), named("b.csv", second*))
      unusedRows(read) shouldBe 3
      read.unused.map(_.paid.sums) shouldBe Vector(Map("XYZ" -> BigDecimal(1200)))
      read.joined shouldBe Vector(Joined("a.csv", "b.csv", 2))
      read.repeated.filter(told => told.table != told.other) shouldBe empty
      read.payments shouldBe Map(paid("400", document = "17").id -> Set(3))
    val chosen =
      placed(onRent(Nth(3, 3)))(named("a.csv", two*), named("b.csv", three*))
    sums(chosen) shouldBe Map(Rent -> Vector(one(9, "10")))
    // One alone is what it was, and two of one statement are two payments.
    unusedRows(placed()(named("a.csv", two*))) shouldBe 2
  }

  it should "be so in three that overlap" in {
    val a = named("a.csv", full(2, "400"), full(3, "80"))
    val b = named("b.csv", full(2, "80"), full(3, "7"))
    val c = named("c.csv", full(2, "7"), full(3, "80"), full(4, "400"), full(5, "9"))
    val read = placed(onRent(Nth.Only))(a, b, c)
    unusedRows(read) shouldBe 3
    sums(read) shouldBe Map(Rent -> Vector(one(2, "10")))
    read.joined shouldBe Vector(
      Joined("a.csv", "b.csv", 1),
      Joined("a.csv", "c.csv", 2),
      Joined("b.csv", "c.csv", 2)
    )
    read.repeated shouldBe empty
    // One that is replaced is not looked at.
    val without = placed(onRent(Nth.Only))(a, b, c.copy(replaces = Set("a.csv")))
    without.joined shouldBe Vector(Joined("b.csv", "c.csv", 2))
    unusedRows(without) shouldBe 3
  }

  it should "be told as one that may count twice, where nobody knows it" in {
    val bare = full(2, "400").copy(document = "")
    val (a, b) = (named("a.csv", bare, row(3, "80")), named("b.csv", bare.copy(at = 9)))
    val c = named("c.csv", bare)
    def twice(choices: PaymentChoice*)(tables: TableOfExpenses*) =
      placed(choices*)(tables*).maybeTwice
    val chosen = put("400", Rent)
    val main = FundAt("main", Some(2026))
    twice(chosen)(a, b) shouldBe Map(main -> 1)
    twice(chosen)(a, b, c) shouldBe Map(main -> 2)
    // By each fund that has a part of it.
    twice(divided("400", Some(Rent) -> "100", Some(Post) -> "100", Some(Food) -> "200"))(a, b)
      .shouldBe(Map(main -> 1, FundAt("camp", None) -> 1))
    // Not where it is on no line, stands in one table alone, or in both for certain.
    twice()(a, b) shouldBe empty
    twice(chosen)(a) shouldBe empty
    twice(chosen)(a, b.copy(replaces = Set("a.csv"))) shouldBe empty
    twice(onRent(Nth.Only))(named("a.csv", full(2, "400")), named("b.csv", full(3, "400")))
      .shouldBe(empty)
    twice(put("400", Rent, Nth(1, 2)), put("400", Rent, Nth(2, 2)))(
      named("a.csv", bare, bare.copy(at = 3))
    ) shouldBe empty
    def tables(all: TableOfExpenses*) =
      listed()(all*).map(of => (of.table, of.at, of.maybeIn))
    tables(a, b, c) shouldBe Vector(
      ("a.csv", 2, Vector("b.csv", "c.csv")),
      ("a.csv", 3, Vector.empty),
      ("b.csv", 9, Vector("a.csv", "c.csv")),
      ("c.csv", 2, Vector("a.csv", "b.csv"))
    )
    // One that is known to be in both is a row, and tells the third alone.
    tables(named("a.csv", full(2, "400")), named("b.csv", full(3, "400")), c) shouldBe
      Vector(("a.csv", 2, Vector("c.csv")), ("c.csv", 2, Vector("a.csv", "b.csv")))
  }

  it should "not be known where a part is missing or another, and be told as before" in {
    val a = named("a.csv", full(2, "400"))
    for other <- Vector(
        full(5, "400").copy(document = ""),
        full(5, "400").copy(document = "none"),
        full(5, "400").copy(accounts = Ours1.copy(own = "")),
        full(5, "400").copy(accounts = Ours1.copy(other = "")),
        full(5, "400").copy(accounts = PaymentAccounts.Nothing)
      )
    do
      val read = placed()(a, named("b.csv", other))
      unusedRows(read) shouldBe 2
      read.joined shouldBe empty
      read.repeated shouldBe Vector(Repeated("main", "a.csv", "b.csv", false, 1))
    for other <- Vector(
        full(5, "400").copy(document = "18"),
        full(5, "400").copy(accounts = OtherShop),
        full(5, "400").copy(accounts = Ours1.copy(own = "XX00EXAMPLE3")),
        full(5, "401"),
        full(5, "-400"),
        full(5, "400").copy(currency = Told.Is("ABC")),
        full(5, "400").on(Day.plusDays(1))
      )
    do
      val read = placed()(a, named("b.csv", other))
      unusedRows(read) shouldBe 2
      read.joined shouldBe empty
      read.repeated shouldBe empty
    // Without a document's number in both, nothing is known for certain either.
    val bare = full(2, "400").copy(document = "")
    placed()(named("a.csv", bare), named("b.csv", bare)).joined shouldBe empty
  }

  it should "not be joined with a refund by a 0 in the fund's currency" in {
    def zero(name: String, amount: String) = named(
      name,
      full(2, amount).copy(currency = Told.Unknown("?"), inFund = Told.Is(BigDecimal(0)))
    ).copy(currency = None)
    for tables <- Vector(zero("a.csv", "80"), zero("b.csv", "-80")).permutations do
      withClue(tables.map(_.name)) {
        val read = placed()(tables*)
        read.joined shouldBe empty
        read.unused.map(of => (of.paid.rows, of.received.rows)) shouldBe Vector((1, 1))
      }
  }

  it should "tell those that may be the same beside those that are" in {
    val a = named("a.csv", full(2, "400"), full(3, "400").copy(accounts = OtherShop))
    val b = named("b.csv", full(2, "400"), row(3, "400"))
    val read = placed()(a, b)
    read.joined shouldBe Vector(Joined("a.csv", "b.csv", 1))
    read.repeated.filter(told => told.table != told.other) shouldBe
      Vector(Repeated("main", "a.csv", "b.csv", false, 1))
    unusedRows(read) shouldBe 3
  }

  "Equal numbers of payments" should "be those of the statement that has all" in {
    // The same day, sum and number to two payees.
    val both = named("b.csv", full(2, "400").copy(accounts = OtherShop), full(3, "400"))
    val first = whole(of("400", Nth(1, 2)), Some(Rent))
    val alone = placed(first)(both)
    sums(alone) shouldBe Map(Rent -> Vector(one(3, "10")))
    val read = placed(first)(named("a.csv", full(9, "400")), both)
    sums(read) shouldBe Map(Rent -> Vector(one(9, "10")))
    read.choices shouldBe ChoicesTold.Nothing
  }

  "Two payments of other accounts" should "have a choice each, whatever the order of the tables" in {
    for (inA, inB) <- Vector(
        Ours1 -> OtherShop,
        OtherShop -> Ours1,
        Ours1 -> Ours1.copy(own = "XX00EXAMPLE2")
      )
    do
      val a = named("a.csv", full(2, "400").copy(accounts = inA))
      val b = named("b.csv", full(5, "400").copy(accounts = inB))
      val (nthOfA, nthOfB) = if inA == Ours1 then (Nth(1, 2), Nth(2, 2)) else (Nth(2, 2), Nth(1, 2))
      for tables <- Vector(Vector(a, b), Vector(b, a)) do
        withClue(tables.map(_.name)) {
          listed()(tables*).map(of => of.table -> of.paid.map(_.nth)).toMap shouldBe
            Map("a.csv" -> Some(nthOfA), "b.csv" -> Some(nthOfB))
          val one = placed(onRent(nthOfA))(tables*)
          sums(one) shouldBe Map(Rent -> Vector(this.one(2, "10")))
          reasons(one) shouldBe Vector((NoLine, 1))
          // What was said while there was one alone may be of either: a person is asked again.
          val before = placed(onRent(Nth.Only))(tables*)
          (before.spent.size, before.choices.otherNumber) shouldBe (0, 1)
        }
  }

  it should "be told apart from one that may be either" in {
    val a = named("a.csv", full(2, "400"))
    val b =
      named("b.csv", full(5, "400").copy(accounts = OtherShop), row(6, "400").copy(document = "17"))
    for tables <- Vector(Vector(a, b), Vector(b, a)) do
      val list = listed()(tables*)
      list.map(of => (of.table, of.at) -> of.paid.map(_.nth)).toMap shouldBe Map(
        ("a.csv", 2) -> Some(Nth(1, 2)),
        ("b.csv", 5) -> Some(Nth(2, 2)),
        ("b.csv", 6) -> Some(Nth(1, 2))
      )
      placed()(tables*).repeated.count(of => of.table != of.other) shouldBe 1
  }

  /** Whether what was spent of a fund, and of all of a currency, is at least that. */
  private def atLeast(tables: TableOfExpenses*): (Map[String, Boolean], Map[String, Boolean]) =
    val files = SpendingFiles(AtRate, Vector.empty, Vector.empty, Vector.empty, None)
    val spending = Spending.of(tables.toVector.map(ChosenTable(_, true, false)), Ours, files, Today)
    (
      BudgetView
        .of(Ours, Day.getYear, None, None, Some(spending))
        .map(of => of.fund.id -> of.isSpentAtLeast)
        .toMap,
      spending.categories(Day.getYear, Ours).map(of => of.currency -> of.isAtLeast).toMap
    )

  "A payment that its tables have in two funds" should "leave both at least" in {
    def counted(at: Int) = row(at, "40").copy(written = "1")
    def ofMain(row: ExpenseRow) = lined(
      named("a.csv", counted(8).on(LocalDate.of(2026, 1, 5)), row)
    )
    // Until the camp's last month, so that none of it is missing.
    def ofCamp(row: ExpenseRow) = lined(
      named(
        "b.csv",
        counted(9).on(LocalDate.of(2026, 3, 2)),
        row,
        counted(10).on(LocalDate.of(2026, 4, 2))
      )
    ).copy(fund = Some("camp"))
    val known = full(2, "400").copy(written = "1")
    val both = Map("main" -> true, "camp" -> true) -> Map("USD" -> true, "EUR" -> true)
    val neither = Map("main" -> false, "camp" -> false) -> Map("USD" -> false, "EUR" -> false)
    atLeast(ofMain(known), ofCamp(counted(3))) shouldBe neither
    for
      (inMain, inCamp) <- Vector("1" -> "1", "1" -> "way", "way" -> "1", "way" -> "way", "" -> "")
      a = ofMain(known.copy(written = inMain))
      b = ofCamp(known.copy(written = inCamp))
      tables <- Vector(Vector(a, b), Vector(b, a))
    do withClue((inMain, inCamp, tables.map(_.name)))(atLeast(tables*) shouldBe both)
    // Of the same fund it is that one's, and by one that names no line of the other's.
    val same = ofMain(known.copy(written = "way")).copy(name = "c.csv")
    atLeast(ofMain(known), same, ofCamp(counted(3))) shouldBe
      (Map("main" -> true, "camp" -> false) -> Map("USD" -> true, "EUR" -> false))
  }

  it should "be of any year where they have it in two" in {
    val ownYear = known2025
    val a = lined(named("a.csv", ownYear))
    val b = lined(named("b.csv", full(5, "400").copy(written = "way")))
    for tables <- Vector(Vector(a, b), Vector(b, a)) do
      placed()(tables*).uncounted.map(of => (of.fund, of.year)) shouldBe Set((Some("main"), None))
      val camp = b.copy(fund = Some("camp"))
      val others = tables.map(of => if of.name == "b.csv" then camp else of)
      placed()(others*).uncounted.map(of => (of.fund, of.year)) shouldBe Set((None, None))
  }

  private def known2025: ExpenseRow = full(2, "400").copy(written = "1", year = Told.Is(2025))

  "The sum of a payment in two tables" should "not depend on their order" in {
    def inFund(name: String, sum: String) =
      named(name, full(2, "400").copy(inFund = Told.Is(BigDecimal(sum))))
    val eleven = inFund("a.csv", "11")
    val rent = onRent(Nth.Only)
    def both(other: TableOfExpenses, choice: PaymentChoice) =
      Vector(Vector(eleven, other), Vector(other, eleven)).map(tables => placed(choice)(tables*))
    // Neither a sum of another currency, nor none, nor one that did not read is in its place.
    for
      other <- Vector(
        inFund("b.csv", "8").copy(fund = Some("camp")),
        inFund("b.csv", "0"),
        inFund("b.csv", "11.00"),
        named("b.csv", full(2, "400").copy(inFund = Told.Unknown("?")))
      )
      read <- both(other, rent)
    do withClue(other.fund)(sums(read) shouldBe Map(Rent -> Vector(one(2, "11"))))
    // Two that differ: nobody knows which it is.
    for read <- both(inFund("b.csv", "9"), rent) do
      read.spent shouldBe empty
      read.unused.map(of => (of.fund, of.year, of.reason)) shouldBe
        Vector((Some("main"), Some(2026), SumsDiffer))
      read.uncounted.map(_.fund) shouldBe Set(Some("main"))
  }

  it should "be the one with more digits where they are less than a cent apart" in {
    def counted(sums: String*): Vector[PlacedExpenses] =
      val tables = sums.toVector.zipWithIndex.map((sum, at) =>
        named(s"$at.csv", full(2, "400").copy(inFund = Told.Is(BigDecimal(sum))))
      )
      tables.permutations.map(all => placed(onRent(Nth.Only))(all*)).toVector
    for
      (sums, expected) <- Vector(
        Vector("11", "11.004") -> "11.004",
        Vector("11", "10.996") -> "10.996",
        // A zero at the end is no digit.
        Vector("11.0000", "10.996") -> "10.996",
        Vector("10.996", "11.004") -> "11.004",
        Vector("-10.996", "-11.004") -> "-10.996",
        Vector("11", "11.004", "11.0041") -> "11.0041"
      )
      read <- counted(sums*)
    do
      withClue(sums)(
        this.sums(read)(Rent).map((_, sum) => sum) shouldBe Vector(BigDecimal(expected))
      )
    for
      sums <- Vector(Vector("11", "11.01"), Vector("11", "11.006", "11.012"))
      read <- counted(sums*)
    do withClue(sums)(reasons(read) shouldBe Vector((SumsDiffer, 1)))
  }

  it should "lack a rate where either table lacks nothing but that" in {
    val inOther = full(2, "400").copy(currency = Told.Is("ABC"))
    val unread = named("a.csv", inOther.copy(inFund = Told.Unknown("?")))
    val bare = named("b.csv", inOther)
    val id = PaymentId.of(Day, Money(BigDecimal(400), "ABC"), "17")
    val chosen = whole(NumberedPayment(id, Nth.Only), Some(Rent))
    for tables <- Vector(Vector(unread, bare), Vector(bare, unread)) do
      withClue(tables.map(_.name)) {
        val read = placed(chosen)(tables*)
        reasons(read) shouldBe Vector((NoRate, 1))
        read.ratesLacking.map(of => (of.currency, of.rows)) shouldBe Vector(("ABC", 1))
      }
    reasons(placed(chosen)(unread)) shouldBe Vector((NoAmount, 1))
  }

  it should "be told where a rate counts it in the place of a 0, by whichever table" in {
    val zero = named("b.csv", full(2, "400").copy(inFund = Told.Is(BigDecimal(0))))
    val bare = named("a.csv", full(2, "400"))
    for tables <- Vector(Vector(bare, zero), Vector(zero, bare)) do
      val read = placed(onRent(Nth.Only))(tables*)
      (sums(read), read.zeroInFund) shouldBe
        (Map(Rent -> Vector(one(2, "10"))), Map("b.csv" -> 1))
    val known = named("a.csv", full(2, "400").copy(inFund = Told.Is(BigDecimal(11))))
    placed(onRent(Nth.Only))(zero, known).zeroInFund shouldBe empty
  }

  "The line of a payment in two tables" should "be the one that either names" in {
    val a = named("a.csv", full(2, "400"))
    val b = lined(named("b.csv", full(5, "400").copy(written = "2")))
    for tables <- Vector(Vector(a, b), Vector(b, a)) do
      val read = placed()(tables*)
      read.spent.keySet shouldBe Set(Post)
      read.spent(Post).map(_.amount) shouldBe Vector(BigDecimal(10))
      read.unused shouldBe empty
    // With the sum in the fund's currency that either has.
    val known = b.copy(rows = b.rows.map(_.copy(inFund = Told.Is(BigDecimal(11)))))
    placed()(lined(a), known).spent(Post).map(_.amount) shouldBe Vector(BigDecimal(11))
  }

  it should "be none where they name two, until a person chooses" in {
    val a = lined(named("a.csv", full(2, "400").copy(written = "1")))
    val b = lined(named("b.csv", full(5, "400").copy(written = "2")))
    val read = placed()(a, b)
    read.spent shouldBe empty
    read.unused.map(one => (one.fund, one.year, one.reason, one.paid.rows)) shouldBe
      Vector((Some("main"), Some(2026), LinesDiffer, 1))
    read.ways shouldBe empty
    sums(placed(whole(of("400", Nth.Only), Some(Fees)))(a, b)) shouldBe
      Map(Fees -> Vector(one(2, "10")))
    listed()(a, b).map(of => (of.written, of.others)) shouldBe
      Vector(("1", Vector(PaymentRow("b.csv", 5, "2"))))
    // Of two funds, nobody knows which.
    val camp = b.copy(fund = Some("camp"), rows = b.rows.map(_.copy(written = "1")))
    placed()(a, camp).unused.map(one => (one.fund, one.reason)) shouldBe
      Vector((None, LinesDiffer))
    // A line that is not known is asked about.
    val unknown = lined(named("b.csv", full(5, "400").copy(written = "way")))
    val asked = placed()(a, unknown)
    reasons(asked) shouldBe Vector((UnknownLine, 1))
    asked.ways.map(_.written) shouldBe Vector("way")
  }

  it should "lack first what a person can put right, whatever the order of the tables" in {
    val nowhere = lined(
      named("a.csv", full(2, "400").copy(written = "1", fund = Told.Is("Example nowhere")))
    )
    val unknown = lined(named("b.csv", full(5, "400").copy(written = "way")))
    for tables <- Vector(nowhere, unknown).permutations do
      withClue(tables.map(_.name)) {
        val read = placed()(tables*)
        reasons(read) shouldBe Vector((UnknownLine, 1))
        read.ways.map(_.written) shouldBe Vector("way")
      }
  }

  it should "be told the same in every order of the tables" in {
    val random = Random(20_261_228)
    def one[A](of: A*): A = of(random.nextInt(of.size))
    def anyRow(at: Int): ExpenseRow = full(at + 2, one("80", "80", "-80")).copy(
      document = one("17", "17", "17", ""),
      written = one("", "1", "2", "way"),
      fund = one(Told.NotChosen, Told.NotChosen, Told.Is("camp"), Told.Is("Example nowhere")),
      year = one(Told.NotChosen, Told.NotChosen, Told.Is(2025), Told.Unknown("?")),
      currency = one(Told.NotChosen, Told.NotChosen, Told.Is("ABC"), Told.Unknown("?")),
      inFund = one(Told.NotChosen, Told.NotChosen, Told.Unknown("?"), Told.Is(BigDecimal(0)))
    )
    def told(tables: Vector[TableOfExpenses]) =
      val read = placed()(tables*)
      (
        read.unused.toSet,
        read.repeated.map(of => of.copy(table = "", other = "") -> Set(of.table, of.other)).toSet,
        read.ways.map(way => (way.fund, way.year, way.written, way.rows)).toSet,
        read.joined.map(of => Set(of.table, of.other) -> of.payments).toSet,
        read.covered.toSet
      )
    for _ <- 1 to 300 do
      val tables = Vector("a.csv", "b.csv", "c.csv").map(name =>
        lined(named(name, Vector.tabulate(random.nextInt(4))(anyRow)*))
          .copy(currency = one(Some("XYZ"), None))
      )
      tables.permutations.map(told).toSet should have size 1
  }

  it should "join first the rows that name the same" in {
    val a = lined(
      named("a.csv", full(2, "400").copy(written = "1"), full(3, "400").copy(written = "2"))
    )
    val b = lined(
      named("b.csv", full(2, "400").copy(written = "2"), full(3, "400").copy(written = "1"))
    )
    val read = placed()(a, b)
    sums(read) shouldBe Map(Rent -> Vector(one(2, "10")), Post -> Vector(one(3, "10")))
    read.joined shouldBe Vector(Joined("a.csv", "b.csv", 2))
    // One that names none takes no place of one that names it.
    val silent = named("c.csv", full(2, "400"), full(3, "400"))
    sums(placed()(silent, a)).view.mapValues(_.size).toMap shouldBe Map(Rent -> 1, Post -> 1)
  }

  "Every payment" should "be counted as often as the statement with most of it has it" in {
    val random = Random(20_261_229)
    def one[A](of: A*): A = of(random.nextInt(of.size))
    def anyRow(at: Int): ExpenseRow = full(at + 2, one("400", "80", "-80")).copy(
      document = one("17", "17", "17", "18", ""),
      accounts = one(Ours1, Ours1, Ours1, OtherShop, PaymentAccounts.Nothing),
      written = one("", "1", "2", "way")
    )
    val seen = Vector.fill(300) {
      val tables = Vector("a.csv", "b.csv", "c.csv").map(name =>
        lined(named(name, Vector.tabulate(random.nextInt(8))(anyRow)*))
      )
      val expected = tables
        .flatMap(table =>
          table.rows
            .filter(row => row.document.nonEmpty && row.accounts.own.nonEmpty)
            .groupBy(row => (row.amount, row.document, row.accounts))
            .map((key, same) => key -> same.size)
        )
        .groupMapReduce((key, _) => key)((_, size) => size)(_.max(_))
        .map { case ((amount, _, _), most) => amount.fold(BigDecimal(0))(_ * most) }
        .sum
      val apart = tables
        .flatMap(_.rows)
        .filter(row => row.document.isEmpty || row.accounts.own.isEmpty)
        .flatMap(_.amount)
        .sum
      val read = placed()(tables*)
      val counted = read.spent.values.flatten.flatMap(_.own).map(_.amount).sum
      val open = read.unused
        .flatMap(of => of.paid.sums.values ++ of.received.sums.values.map(sum => -sum))
        .sum
      counted + open shouldBe expected + apart
      // Each has a number of its own among those of its table.
      val list = listed()(tables*)
      val numbers = for
        of <- list
        table <- of.table +: of.others.map(_.table)
        paid <- of.paid
      yield table -> paid
      numbers
        .groupBy(identity)
        .values
        .map(_.size)
        .toSet
        .filter(_ > 1) shouldBe empty
      reasons(read).map((reason, _) => reason)
    }
    seen.flatten.toSet shouldBe Set(NoLine, UnknownLine, LinesDiffer)
  }

  "The list of payments" should "have one in two statements once, with no account" in {
    val a = named("a.csv", full(2, "400").to("", "1234567"))
    val b = named("b.csv", full(5, "400").to("Example Shop"))
    val list = listed()(a, b)
    list.map(of => (of.table, of.at, of.others)) shouldBe
      Vector(("a.csv", 2, Vector(PaymentRow("b.csv", 5, ""))))
    list.map(_.words) shouldBe Vector(PaymentWords("Example Shop", "Example purpose", "1234567"))
    val read = placed()(a, b)
    for told <- Vector(list.toString, read.toString, a.toString, SamePayment.toString) do
      told should not include "XX00"
  }

  it should "tell of every day and year that one of its rows tells" in {
    val far = LocalDate.of(2026, 3, 20)
    val a = named("a.csv", full(2, "400").on(far))
    val b = named("b.csv", full(5, "400").on(far)).copy(fund = Some("camp"))
    placed()(a, b).covered.map(_.own) shouldBe
      Vector(Map(PaidIn("main", 2026) -> far), Map(PaidIn("camp", 2026) -> far))
  }
