package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement.ExpenseRow
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.Labels

/** What made-up payments were for. */
class CategorySpec extends AnyFlatSpec with Matchers with PaymentTables:

  import UnusedReason.*

  private def called(name: String): Category = Category(CategoryKey.of(name, Set.empty), name)

  private val Prizes = called("Prizes")
  private val Mail = called("Mail")

  private def inCategory(choice: PaymentChoice, of: Category): PaymentChoice =
    choice.copy(parts = choice.parts.map(_.copy(category = Some(of.key))))

  /** The category alone, the line as its table has it. */
  private def only(of: NumberedPayment, category: Category): PaymentChoice =
    PaymentChoice(of, Vector(PaymentPart(PutOn.AsWritten, Some(category.key), of.id.amount)))

  private def categoriesOf(of: PlacedExpenses): Map[LineAt, Vector[Option[CategoryKey]]] =
    of.spent.map((line, rows) => line -> rows.map(_.category))

  private def spending(
      choices: PaymentChoice*
  )(tables: TableOfExpenses*): Spending = Spending.of(
    tables.toVector.map(ChosenTable(_, isRead = true, hasFunds = false)),
    Ours,
    SpendingFiles(AtRate, Vector.empty, Vector.empty, choices.toVector, None),
    Today
  )

  private def sum(category: Option[Category], amount: String): CategorySum =
    CategorySum(category.map(_.key), BigDecimal(amount))

  "The list" should "be offered in the page's language, under the same keys" in {
    val lists = Labels.Languages.map(of => Labels.of(of).fold(fail(_), Category.offered))
    lists.map(_.map(_.key.value)).distinct shouldBe Vector(
      Vector(
        "prizes",
        "souvenirs",
        "travel",
        "accommodation",
        "food",
        "printing",
        "postage",
        "services",
        "bank-fees"
      )
    )
    lists.map(_.map(_.name)).distinct should have size 2
    lists.foreach(Category.haveOneName(_) shouldBe false)
  }

  "The file of categories" should "be read back, and tell what cannot be, quoting none" in {
    val all = Vector(Prizes, Mail.copy(name = "Example mail"))
    Category.write(all) shouldBe "key\tname\nprizes\tPrizes\nmail\tExample mail\n"
    Category.read(Category.write(all).getBytes(UTF_8)) shouldBe Right(all)
    Category.read(Category.write(Vector.empty).getBytes(UTF_8)) shouldBe Right(Vector.empty)
    def problems(rows: String*) =
      Category.read((("key\tname") +: rows).mkString("\n").getBytes(UTF_8)) match
        case Right(_)  => Vector.empty
        case Left(why) =>
          why.map(_.text).mkString should not include "Secret"
          why.map(of => (of.line, of.column))
    problems("Secret key\tx", "\ty", "a\t") shouldBe
      Vector((Some(2L), Some("key")), (Some(3L), Some("key")), (Some(4L), Some("name")))
    problems("a\tSecret", "a\tother", "b\tSECRET") shouldBe
      Vector((Some(3L), Some("key")), (Some(4L), Some("name")))
  }

  "A category" should "be of a payment that a person put on a line, or of its table's line" in {
    val read = placed(
      inCategory(put("400", Rent), Prizes),
      only(paid("80"), Mail),
      only(paid("7"), Mail)
    )(table(row(2, "400"), row(3, "80").copy(written = "2"), row(4, "7"), row(5, "40")))
    sums(read) shouldBe Map(Rent -> Vector(one(2, "10")), Post -> Vector(one(3, "2")))
    categoriesOf(read) shouldBe
      Map(Rent -> Vector(Some(Prizes.key)), Post -> Vector(Some(Mail.key)))
    // One alone puts a payment on no line.
    reasons(read) shouldBe Vector((NoLine, 2))
    read.choices shouldBe ChoicesTold.Nothing
  }

  it should "leave an unknown way to be asked about, and lines to be suggested" in {
    val read = placed(only(paid("400"), Mail))(table(row(2, "400").copy(written = "way")))
    read.ways.map(_.written) shouldBe Vector("way")
    val list = listed(whole(paid("80"), Some(Rent)), only(paid("400"), Mail))(
      table(row(2, "400").to("Shop"), row(3, "80").to("Shop"))
    )
    list.map(_.suggested) shouldBe Vector(Vector(Rent), Vector.empty)
    list.flatMap(_.parts.map(_.category)) shouldBe Vector(Some(Mail.key), None)
  }

  it should "be of each part of a divided payment" in {
    val choice = PaymentChoice(
      paid("400"),
      Vector(
        PaymentPart(PutOn.Line(Rent), Some(Prizes.key), BigDecimal(100)),
        PaymentPart(PutOn.Line(Rent), Some(Mail.key), BigDecimal(40)),
        PaymentPart(PutOn.AsWritten, None, BigDecimal(60)),
        PaymentPart(PutOn.NoGrant, Some(Mail.key), BigDecimal(200))
      )
    )
    val read = placed(choice)(table(row(2, "400").copy(written = "2")))
    sums(read) shouldBe
      Map(Rent -> Vector(one(2, "2.5"), one(2, "1")), Post -> Vector(one(2, "1.5")))
    categoriesOf(read) shouldBe
      Map(Rent -> Vector(Some(Prizes.key), Some(Mail.key)), Post -> Vector(None))
    read.ofNoGrant.map(_.paid.sums) shouldBe Vector(Map("XYZ" -> BigDecimal(200)))
    PaymentChoice.read(PaymentChoice.write(Vector(choice)).getBytes(UTF_8), Ours) shouldBe
      Right(Vector(choice))
  }

  "The choices' file" should "tell a category alone from a payment of no grant" in {
    val choices = Vector(only(paid("400"), Mail), whole(paid("80"), None))
    val text = PaymentChoice.write(choices)
    text should include("2026-03-31\t400\tXYZ\t\t\t\t\t\t\tmail\t\n")
    text should include("2026-03-31\t80\tXYZ\t\t\t\t\t\tyes\t\t\n")
    PaymentChoice.read(text.getBytes(UTF_8), Ours) shouldBe Right(choices)
    def problems(row: String) =
      val all = PaymentChoice.Header.mkString("\t") + "\n" + row.replace("|", "\t") + "\n"
      PaymentChoice.read(all.getBytes(UTF_8), Ours) match
        case Right(_)  => Vector.empty
        case Left(why) =>
          why.map(_.text).mkString should not include "Secret"
          why.flatMap(_.column)
    problems("2026-03-31|400|XYZ||||||||") shouldBe Vector("part")
    problems("2026-03-31|400|XYZ|||main|2026|rent|yes||") shouldBe Vector("no_grant")
    problems("2026-03-31|400|XYZ||||||Secret||") shouldBe Vector("no_grant")
    problems("2026-03-31|400|XYZ|||||||Secret text|") shouldBe Vector("category")
  }

  "A choice" should "be refused with a category that the list lacks, or with nothing" in {
    def problem(choice: PaymentChoice) =
      PaymentChoice.problem(choice, Ours, Vector(Mail), Vector.empty)
    problem(only(paid("400"), Mail)) shouldBe None
    problem(inCategory(put("400", Rent), Prizes)) shouldBe Some(ChoiceProblem.NoCategory)
    val nothing = PaymentPart(PutOn.AsWritten, None, BigDecimal(400))
    problem(PaymentChoice(paid("400"), Vector(nothing))) shouldBe Some(ChoiceProblem.Nothing)
  }

  "Suggested categories" should "be those of the latest payments to the same payee" in {
    val days = (1 to 5).map(LocalDate.of(2026, 3, _))
    def of(at: Int) =
      NumberedPayment(PaymentId.of(days(at - 1), Money(BigDecimal(at), "XYZ"), ""), Nth.Only)
    val rows = table((1 to 5).map(at => row(at, at.toString).on(days(at - 1)).to("Shop"))*)
    val gone = called("Gone")
    val choices = Vector(
      only(of(1), gone),
      inCategory(whole(of(2), None), Prizes),
      only(of(3), Mail),
      whole(of(4), Some(Rent))
    )
    val list = listedWith(Prizes, Mail)(choices*)(rows)
    list.map(_.suggestedCategories) shouldBe Vector(
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector(Mail.key, Prizes.key),
      Vector(Mail.key, Prizes.key)
    )
    // One of no grant needs none, and what is suggested counts nothing.
    listedWith(Mail)(only(of(3), Mail), whole(of(4), None))(rows)
      .map(_.suggestedCategories.size) shouldBe Vector(1, 1, 0, 0, 1)
    placed(only(of(3), Mail))(rows).spent shouldBe empty
  }

  "The totals" should "add up to what was spent, with those that have no category" in {
    val read = spending(
      inCategory(put("400", Rent), Prizes),
      inCategory(put("80", Post), Mail),
      put("40", Rent),
      inCategory(put("-20", Post), Mail)
    )(table(row(2, "400"), row(3, "80"), row(4, "40"), row(5, "-20")))
    val seen = BudgetView.of(Ours, 2026, None, None, Some(read)).filter(_.fund == Main)
    seen.map(_.categories) shouldBe
      Vector(Vector(sum(Some(Mail), "1.5"), sum(Some(Prizes), "10"), sum(None, "1")))
    seen.flatMap(_.total.spent) shouldBe Vector(BigDecimal("12.5"))
    seen.flatMap(_.lines.map(line => line.line.key.value -> line.categories)).toMap shouldBe Map(
      "rent" -> Vector(sum(Some(Prizes), "10"), sum(None, "1")),
      "post" -> Vector(sum(Some(Mail), "1.5")),
      "fees" -> Vector.empty
    )
  }

  it should "be apart for each currency, never two together" in {
    val read = spending(
      inCategory(put("400", Rent), Prizes),
      inCategory(put("100", Food), Prizes),
      put("40", LineAt("main", Some(2025), keyOf("rent")))
    )(table(row(2, "400"), row(3, "100"), row(4, "40")))
    read.categories(2026, Ours).map(of => (of.currency, of.funds, of.sums)) shouldBe Vector(
      ("USD", Vector("main"), Vector(sum(Some(Prizes), "10"))),
      ("EUR", Vector("camp"), Vector(sum(Some(Prizes), "2")))
    )
    read.categories(2025, Ours).map(of => (of.currency, of.sums)) shouldBe
      Vector(("USD", Vector(sum(None, "1"))))
    read.categories(2024, Ours) shouldBe empty
  }

  it should "be at least that where the sums that they are made of are" in {
    def isAtLeast(rows: ExpenseRow*) =
      spending(inCategory(put("400", Rent), Prizes))(table(rows*))
        .categories(2026, Ours)
        .map(of => of.currency -> of.isAtLeast)
    val start = row(9, "-1").on(LocalDate.of(2026, 1, 5))
    isAtLeast(row(2, "400"), start) shouldBe Vector("USD" -> false)
    // Begun late, and with a payment on no line.
    isAtLeast(row(2, "400")) shouldBe Vector("USD" -> true)
    isAtLeast(row(2, "400"), start, row(3, "80")) shouldBe Vector("USD" -> true)
  }
