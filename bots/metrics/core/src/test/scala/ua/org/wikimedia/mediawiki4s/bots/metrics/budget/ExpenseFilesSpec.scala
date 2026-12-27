package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.nio.charset.Charset
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles

/** Whole made-up files, from their headings to the payments on the lines of a made-up budget. Each
  * column is chosen as it is proposed, so that a test names what a person has to say besides.
  */
class ExpenseFilesSpec extends AnyFlatSpec with Matchers with InputFiles:

  import ExpenseColumn as Role
  import UnusedReason.*

  private def line(key: String, number: String, name: String): Line = Line(
    "main",
    Some(2026),
    LineKey.read(key).getOrElse(fail(key)),
    None,
    Some(number),
    name,
    None,
    None,
    None,
    LineOf.Nothing,
    None,
    None,
    Origins(SourceId("s1"), None, None, None)
  )

  private val Ours = Budget(
    Vector(
      Fund(
        "main",
        "Example grant",
        "USD",
        LocalDate.of(2026, 1, 1),
        LocalDate.of(2026, 12, 31),
        true
      )
    ),
    Vector(
      line("rent", "1.1", "Office rent"),
      line("prizes", "1.2", "Prizes, and postage"),
      line("fees", "2.1", "Bank fees"),
      line("fees-2", "3.1", "Bank fees")
    ),
    Vector.empty
  )

  private val AtRate =
    Rates(Vector(LocalRate("USD", "UAH", RatePeriod.Year(2026), BigDecimal(40))))

  private def headings(file: Path): ExpenseHeadings =
    ExpenseTable.headings(file, None, None, None).fold(why => fail(why.text), identity)

  private def proposed(file: Path): Map[ExpenseColumn, String] =
    headings(file).columns.flatMap(of => of.proposal.map(_ -> of.name)).toMap

  /** The columns as they are proposed, and nothing else said. */
  private def asProposed(file: Path): Columns =
    val of = proposed(file)
    def needed(role: ExpenseColumn): String = of.getOrElse(role, fail(role.toString))
    Columns(
      None,
      None,
      needed(Role.Date),
      needed(Role.Amount),
      of.get(Role.Line),
      of.get(Role.Currency),
      of.get(Role.InFund),
      of.get(Role.Fund),
      of.get(Role.Year),
      None,
      None,
      None,
      None,
      PaymentColumns(
        of.get(Role.Payee),
        of.get(Role.Purpose),
        of.get(Role.TaxNumber),
        of.get(Role.Document),
        of.get(Role.OwnAccount),
        of.get(Role.OtherAccount)
      )
    )

  private def read(file: Path, columns: Columns): ExpensesRead =
    ExpenseTable.source(file, None, columns).read().fold(why => fail(why.text), identity)

  private def placed(rows: ExpensesRead): PlacedExpenses = Expenses.placed(
    Vector(
      TableOfExpenses(
        "a.csv",
        Some("main"),
        Some("UAH"),
        Set.empty,
        isPlainText = true,
        namesLines = true,
        rows.rows
      )
    ),
    Ours,
    Vector.empty,
    Vector.empty,
    AtRate,
    LocalDate.of(2026, 10, 1)
  )

  private def spent(of: PlacedExpenses): Map[String, Vector[(Int, BigDecimal)]] =
    of.spent.map((line, rows) => line.key.value -> rows.map(row => (row.at, row.amount)))

  private def unused(of: PlacedExpenses): Map[UnusedReason, Int] =
    of.unused.groupMapReduce(_.reason)(one => one.paid.rows + one.received.rows)(_ + _)

  "An accounting program's export" should "be read as proposed, by the names of the lines" in {
    val text = Vector(
      "Date,Project,Category,Grant,GrantItem,Amount,Account,Description",
      "2026-03-31,Example project,Services,Example grant,Office rent,4000,Example cash,Rent for March",
      "2026-04-01,Example project,Goods,Example grant,\"Prizes, and postage\",100.50,1234567,\"To ExampleUser, by post\"",
      "2026-04-02,,Services,Example grant,Bank fees,12.5,1234567,",
      "2026-04-03,,Goods,Example grant,,80,1234567,No item",
      "2026-04-04,,Goods,Example grant,Office rent,,1234567,No amount",
      "2026-04-05,,Goods,Example_2025,Office rent,40,1234567,Of a grant by its page",
      "2026-04-06,,Goods,,Office rent,120,1234567,Of no grant"
    ).mkString("\uFEFF", "\r\n", "\r\n")
    val file = Files.write(folder().resolve("export.csv"), text.getBytes(UTF_8))
    headings(file).separator shouldBe Some(Separator.Comma)
    headings(file).columns.map(of => (of.name, of.proposal, of.examples.size)) shouldBe Vector(
      ("Date", Some(Role.Date), 3),
      ("Project", None, 0),
      ("Category", None, 0),
      ("Grant", Some(Role.Fund), 2),
      ("GrantItem", Some(Role.Line), 3),
      ("Amount", Some(Role.Amount), 3),
      ("Account", Some(Role.OwnAccount), 0),
      ("Description", None, 0)
    )
    headings(file).columns.flatMap(_.asked) shouldBe empty
    val rows = read(file, asProposed(file))
    rows.notes shouldBe empty
    rows.totals shouldBe empty
    val byGrant = placed(rows)
    spent(byGrant) shouldBe Map(
      "rent" -> Vector((2, BigDecimal(100)), (8, BigDecimal(3))),
      "prizes" -> Vector((3, BigDecimal("2.5125")))
    )
    unused(byGrant) shouldBe Map(UnknownLine -> 1, NoLine -> 1, NoAmount -> 1, NoFund -> 1)
    byGrant.ways.map(way => (way.written, way.likely.map(_.map(_.value)))) shouldBe
      Vector(("Bank fees", Some(Vector("fees", "fees-2"))))
    // Without the column all rows are of the one fund that a person gives the table.
    val several = Vector(ExpenseNote.SeveralFunds("Grant", 3))
    headings(file).notes shouldBe several
    val left = read(file, asProposed(file).copy(fund = None))
    left.notes shouldBe several
    val ofOne = placed(left)
    spent(ofOne).get("rent").map(_.map((at, _) => at)) shouldBe Some(Vector(2, 7, 8))
    unused(ofOne) shouldBe Map(UnknownLine -> 1, NoLine -> 1, NoAmount -> 1)
  }

  "A bank's statement" should "be read with a column added by hand, and what was paid apart" in {
    val text = Vector(
      "Виписка за рахунком;;;;;;",
      "Рахунок;000000;;Валюта;UAH;;",
      "Період;01.03.2026 - 31.03.2026;;;;;",
      "Вхідний залишок;;;5 000,00;;;",
      ";;;;;;",
      "Дата операції;Контрагент;Призначення платежу;Дебет;Кредит;Залишок;Стаття бюджету",
      "02.03.2026;ExampleUser;Example, rent;4 000,00;;1 000,00;1.1",
      "03.03.2026;ExampleUser;\"Example; prizes\";200,50;0,00;799,50;Prizes, and postage",
      "04.03.2026;ExampleUser;Example;;9 000,00;9 799,50;",
      "05.03.2026;ExampleUser;Example;0,00;400,00;10 199,50;1.1 Office rent",
      "06.03.2026;ExampleUser;Example;12,00;;10 187,50;",
      "Обороти;;;4 212,50;9 400,00;;",
      "Вихідний залишок;;;;;10 187,50;"
    ).mkString("", "\r\n", "\r\n")
    val file =
      Files.write(folder().resolve("statement.csv"), text.getBytes(Charset.forName("windows-1251")))
    val offered = headings(file)
    (offered.head, offered.separator) shouldBe (Some(HeadRow.At(6)), Some(Separator.Semicolon))
    offered.columns.map(_.proposal) shouldBe Vector(
      Some(Role.Date),
      Some(Role.Payee),
      Some(Role.Purpose),
      Some(Role.Amount),
      Some(Role.Received),
      None,
      Some(Role.Line)
    )
    offered.columns.flatMap(_.asked) shouldBe empty
    val payments = Payments.OwnColumn(proposed(file).get(Role.Received))
    val rows = read(file, asProposed(file).copy(payments = Some(payments)))
    rows.rows.map(row => (row.at, row.amount)) shouldBe Vector(
      (7, Some(BigDecimal(4000))),
      (8, Some(BigDecimal("200.5"))),
      (9, Some(BigDecimal(-9000))),
      (10, Some(BigDecimal(-400))),
      (11, Some(BigDecimal(12)))
    )
    rows.notes shouldBe
      Vector(ExpenseNote.Windows1251, ExpenseNote.Aside(Vector(1, 2, 3, 4, 12, 13)))
    val of = placed(rows)
    spent(of) shouldBe Map(
      "rent" -> Vector((7, BigDecimal(100)), (10, BigDecimal(-10))),
      "prizes" -> Vector((8, BigDecimal("5.0125")))
    )
    of.unused.map(one => (one.reason, one.paid.sums, one.received.sums)) shouldBe
      Vector((NoLine, Map("UAH" -> BigDecimal(12)), Map("UAH" -> BigDecimal(9000))))
  }

  /** The headings of a bank's two exports, a Latin letter in some of them as the bank writes it. */
  private val Short = Vector(
    "ЄДРПОУ",
    "МФО",
    "Рахунок",
    "Валюта",
    "Дата операцiї",
    "Код операцiї",
    "МФО банка",
    "Назва банка",
    "Рахунок кореспондента",
    "ЄДРПОУ кореспондента",
    "Кореспондент",
    "Номер документа",
    "Дата документа",
    "Дебет",
    "Кредит",
    "Призначення платежу",
    "Гривневе покриття"
  )
  private val Long = Short ++ Vector(
    "СПП1_Код виду сплати",
    "СПП1_Сума податку",
    "СПП1_Додаткова інформація запису",
    "СПП1_Номер рахунку",
    "СПП1_Інформація про податкове повідомлення (рішення)",
    "СПП1_Тип",
    "СПП2_Код виду сплати",
    "СПП2_Сума податку",
    "СПП2_Додаткова інформація запису",
    "СПП2_Номер рахунку",
    "СПП2_Інформація про податкове повідомлення (рішення)",
    "СПП2_Тип",
    "СПП3_Код виду сплати",
    "СПП3_Сума податку",
    "СПП3_Додаткова інформація запису",
    "СПП3_Номер рахунку",
    "СПП3_Інформація про податкове повідомлення (рішення)",
    "СПП3_Тип",
    "Найменування_ФВ",
    "Країна_ФВ",
    "Область_ФВ",
    "Район_ФВ",
    "Місто_ФВ",
    "Назва вулиці_ФВ",
    "Номер будинку_ФВ",
    "Номер приміщення_ФВ",
    "Індекс_ФВ",
    "ЄДРПОУ_ФВ",
    "Дата народження_ФВ",
    "Країна народження_ФВ",
    "Місце народження_ФВ",
    "Найменування_ФО",
    "Країна_ФО",
    "Область_ФО",
    "Район_ФО",
    "Місто_ФО",
    "Назва вулиці_ФО",
    "Номер будинку_ФО",
    "Номер приміщення_ФО",
    "Індекс_ФО",
    "ЄДРПОУ_ФО",
    "Дата народження_ФО",
    "Країна народження_ФО",
    "Місце народження_ФО"
  )
  private val ByHand = "Стаття бюджету"

  /** What a payment has in the columns that nobody has to see, each like a date or an amount. */
  private val Secret = Vector("01.02.1980", "1234.5", "1980-02-01", "1234567", "2001")

  private def statement(headings: Vector[String], rows: Map[String, String]*): Path =
    def lineOf(cells: Vector[String]): String =
      cells.map(cell => s"\"$cell\"").mkString("", ";", ";")
    val below = rows.map(row =>
      lineOf(headings.zipWithIndex.map((name, at) => row.getOrElse(name, Secret(at % Secret.size))))
    )
    val text = (lineOf(headings) +: below).mkString("", "\r\n", "\r\n")
    Files.write(folder().resolve("statement.csv"), text.getBytes(Charset.forName("windows-1251")))

  private def payment(
      day: String,
      paid: String,
      received: String,
      line: String
  ): Map[String, String] =
    Map(
      "Дата операцiї" -> day,
      "Валюта" -> "UAH",
      "Дебет" -> paid,
      "Кредит" -> received,
      ByHand -> line
    )

  private def ofBank(line: Option[String]): Map[ExpenseColumn, String] = Map(
    Role.Date -> "Дата операцiї",
    Role.Currency -> "Валюта",
    Role.Amount -> "Дебет",
    Role.Received -> "Кредит",
    Role.Payee -> "Кореспондент",
    Role.Purpose -> "Призначення платежу",
    Role.TaxNumber -> "ЄДРПОУ кореспондента",
    Role.Document -> "Номер документа",
    Role.OwnAccount -> "Рахунок",
    Role.OtherAccount -> "Рахунок кореспондента"
  ) ++ line.map(Role.Line -> _)

  "A bank's export" should "have its columns proposed" in {
    for headed <- Vector(Short, Long) do
      val file = statement(
        headed :+ ByHand,
        payment("31.03.2026", "4000.00", "", "1.1"),
        payment("01.04.2026", "", "80.00", "1.1")
      )
      proposed(file) shouldBe ofBank(Some(ByHand))
      proposed(statement(headed, payment("31.03.2026", "4000.00", "", ""))) shouldBe ofBank(None)
  }

  it should "show nothing of people, accounts, documents and taxes, a day of birth least of all" in {
    val InLocal = "Гривневе покриття"
    for headed <- Vector(Short, Long) do
      val file = statement(
        headed :+ ByHand,
        payment("31.03.2026", "4000.00", "", "1.1") + (InLocal -> "4000.00"),
        payment("01.04.2026", "", "80.00", "1.1") + (InLocal -> "80.00")
      )
      val shown = headings(file).columns.filter(of => of.examples.nonEmpty || of.asked.nonEmpty)
      shown.map(_.name).toSet shouldBe
        (ofBank(Some(ByHand)) -- Vector(
          Role.Payee,
          Role.Purpose,
          Role.TaxNumber,
          Role.Document,
          Role.OwnAccount,
          Role.OtherAccount
          // Nothing but short numbers stand in that of the local money.
        )).values.toSet + InLocal
      headings(file).columns.flatMap(_.asked) shouldBe empty
      Secret.foreach(headings(file).toString should not include _)
  }

  it should "give its payments, however its days and sums are written" in {
    val forms = Vector(
      Vector(
        payment("31.03.2026", "4000.00", "", "1.1"),
        payment("01.04.2026", "", "80.00", "1.1"),
        payment("02.04.2026", "12.50", "", "")
      ),
      Vector(
        payment("2026-03-31", "4 000,00", "0,00", "1.1"),
        payment("2026-04-01", "0,00", "80,00", "1.1"),
        payment("2026-04-02", "12,50", "0,00", "")
      )
    )
    for
      headed <- Vector(Short, Long)
      rows <- forms
    do
      val file = statement(headed :+ ByHand, rows*)
      val chosen = asProposed(file).copy(payments = Some(Payments.OwnColumn(Some("Кредит"))))
      val found = read(file, chosen)
      found.notes shouldBe Vector(ExpenseNote.Windows1251)
      found.rows.map(_.currency).distinct shouldBe Vector(Told.Is("UAH"))
      val of = placed(found)
      spent(of) shouldBe Map("rent" -> Vector((2, BigDecimal(100)), (3, BigDecimal(-2))))
      of.unused.map(one => (one.reason, one.paid.sums)) shouldBe
        Vector((NoLine, Map("UAH" -> BigDecimal("12.5"))))
  }

  it should "give the payments that name no line, and their words only where they are asked for" in {
    for headed <- Vector(Short, Long) do
      val file = statement(
        headed,
        payment("31.03.2026", "4000.00", "", "") ++ Map(
          "Кореспондент" -> "Example Shop",
          "Призначення платежу" -> "Example,  balance of March",
          "ЄДРПОУ кореспондента" -> "7654321",
          "Номер документа" -> "0012"
        ),
        payment("01.04.2026", "", "80.00", "") + ("Номер документа" -> "")
      )
      val chosen = asProposed(file).copy(payments = Some(Payments.OwnColumn(Some("Кредит"))))
      chosen.line shouldBe None
      val found = read(file, chosen)
      found.notes shouldBe Vector(ExpenseNote.Windows1251)
      found.rows.map(row => (row.at, row.amount, row.written, row.document)) shouldBe Vector(
        (2, Some(BigDecimal(4000)), "", "0012"),
        (3, Some(BigDecimal(-80)), "", "")
      )
      found.rows.headOption.map(_.words) shouldBe
        Some(PaymentWords("Example Shop", "Example, balance of March", "7654321"))
      val without = read(file, chosen.withoutPeople)
      without.rows.map(_.words) shouldBe Vector.fill(2)(PaymentWords.Nothing)
      without.rows.map(_.document) shouldBe Vector("0012", "")
      placed(without).unused.map(one => (one.reason, one.paid.rows, one.received.rows)) shouldBe
        Vector((NoLine, 1, 1))
      Vector(found.toString, without.toString).foreach(_ should not include "Example")
  }

  it should "not be read while a column of its payees is gone, and say which" in {
    val file = statement(Short.filter(_ != "Кореспондент"), payment("31.03.2026", "5", "", ""))
    val columns = asProposed(file)
    val gone = columns.copy(described = columns.described.copy(payee = Some("Кореспондент")))
    ExpenseTable.source(file, None, gone).rows().left.map(_.text) shouldBe
      Left("statement.csv: it has no column \"Кореспондент\"")
    ExpenseTable.source(file, None, gone.withoutPeople).rows().map(_.size) shouldBe Right(1)
  }

  it should "be told as having no payments yet where it has its headings alone" in {
    for headed <- Vector(Short, Long) do
      val file = statement(headed :+ ByHand)
      proposed(file) shouldBe ofBank(Some(ByHand))
      val chosen = asProposed(file).copy(payments = Some(Payments.OwnColumn(Some("Кредит"))))
      read(file, chosen) shouldBe ExpensesRead(
        Vector.empty,
        Vector.empty,
        Vector(ExpenseNote.Windows1251, ExpenseNote.NoPayments)
      )
  }

  private def table(lines: String*): Path =
    Files.write(
      folder().resolve("table.csv"),
      lines.map(_.replace("|", ";")).mkString("", "\n", "\n").getBytes(UTF_8)
    )

  /** What the rows count by the proposals alone, nothing where no column is proposed for it. */
  private def amountsAsProposed(file: Path): Vector[Option[BigDecimal]] =
    val of = proposed(file)
    of.get(Role.Amount).toVector.flatMap { _ =>
      val received = of.get(Role.Received).map(name => Payments.OwnColumn(Some(name)))
      read(file, asProposed(file).copy(payments = received)).rows.map(_.amount)
    }

  "The accounts of a payment" should "never be counted as its sum" in {
    val accounts = Vector(
      table(
        "Дата|Дебет|Кредит|Оборот|Стаття",
        "31.03.2026|3711|311|5,50|1.1",
        "31.03.2026|92|311|6|1.1"
      ),
      table(
        "Дата|Дебет|Кредит|Сума|Стаття",
        "31.03.2026|3711|311|5 грн прибл|1.1",
        "31.03.2026|92|311|6 грн прибл|1.1"
      ),
      table(
        "Дата|Дебет|Кредит|Оборот|Стаття",
        "31.03.2026|3711|311/1|5,50|1.1",
        "31.03.2026|92|311/2|6|1.1"
      ),
      table("Date|Debit|Credit|Turned over|Line", "2026-03-31|3711|311|5.50|1.1")
    )
    for file <- accounts do
      amountsAsProposed(file) shouldBe empty
      proposed(file).keySet shouldBe Set(Role.Date, Role.Line)
    val sums = table(
      "Дата|Дебет|Кредит|Сума|Стаття",
      "31.03.2026|371/1|311|5,50|1.1",
      "31.03.2026|92/1|311|6|1.1"
    )
    amountsAsProposed(sums) shouldBe Vector(Some(BigDecimal("5.5")), Some(BigDecimal(6)))
  }

  "A debit" should "be what was paid where the table has no credit, or none yet" in {
    val alone = table("Дата|Дебет|Стаття", "31.03.2026|5,50|1.1")
    amountsAsProposed(alone) shouldBe Vector(Some(BigDecimal("5.5")))
    val noneYet = table("Дата|Дебет|Кредит|Стаття", "31.03.2026|5,50||1.1")
    amountsAsProposed(noneYet) shouldBe Vector(Some(BigDecimal("5.5")))
  }

  "A short statement" should "keep what was received beside its balances, turnovers and totals" in {
    val lines = Vector(
      "Дата|Дебет|Кредит|Стаття",
      "Вхідний залишок|100|100|",
      "31.03.2026|5,50||1.1",
      "31.03.2026||2|1.1",
      "Обороти за 31.03.2026|5,50|2|",
      "01.04.2026|7||1.1",
      "Обороти за 01.04.2026|7|0,00|",
      "Обороти за період|12,50|2|",
      "Разом|12,50|2|",
      "Вихідний залишок|110,50|100|"
    )
    val of = proposed(table(lines*))
    of.get(Role.Amount) shouldBe Some("Дебет")
    of.get(Role.Received) shouldBe Some("Кредит")
    // So few of its rows have a day that a person has to choose their column.
    val chosen = asProposed(table("Дата|Дебет|Стаття", "31.03.2026|5,50|1.1"))
      .copy(payments = Some(Payments.OwnColumn(of.get(Role.Received))))
    read(table(lines*), chosen).rows.map(_.amount) shouldBe
      Vector("5.5", "-2", "7").map(sum => Some(BigDecimal(sum)))
  }
