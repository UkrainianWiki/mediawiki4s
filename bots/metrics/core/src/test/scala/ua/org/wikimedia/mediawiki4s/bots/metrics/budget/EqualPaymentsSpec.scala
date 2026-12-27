package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.time.LocalDate

import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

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
    val second = whole(of("400", Nth(2, 2)), Some(Rent))
    val alone = placed(second)(both)
    sums(alone) shouldBe Map(Rent -> Vector(one(3, "10")))
    val read = placed(second)(named("a.csv", full(9, "400")), both)
    sums(read) shouldBe Map(Rent -> Vector(one(9, "10")))
    read.choices shouldBe ChoicesTold.Nothing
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
      list
        .flatMap(of =>
          (of.table +: of.others.map(_.table)).flatMap(table => of.paid.map(table -> _))
        )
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
    placed()(a, b).until shouldBe
      Map(FundAt("main", Some(2026)) -> far, FundAt("camp", None) -> far)
  }
