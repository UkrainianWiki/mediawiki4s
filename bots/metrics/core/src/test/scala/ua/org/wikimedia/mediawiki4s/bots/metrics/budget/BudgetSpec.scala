package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.LocalDate

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.{LinePair, PaymentChoice}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{
  Activity,
  Affiliate,
  Checked,
  Direction,
  Programme,
  Register
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles

/** The files of a made-up budget. */
class BudgetSpec extends AnyFlatSpec with Matchers with EitherValues with InputFiles:

  private val One = BigDecimal(1)
  private val Day = LocalDate.of(2026, 3, 1)

  private val Ours = Affiliate(
    Vector("photos", "articles").map(id => Programme(id, s"Example $id", "contests", One, None)),
    Vector(Direction("contests", "Example contests", One, One, One, 10)),
    Vector.empty
  )

  private val Activities = Register(
    Vector(
      Activity("week", "Example week", "photos", Day, Day, cohort = false, None, Vector.empty)
    )
  )

  private val Main =
    Fund("main", "Example grant", "USD", LocalDate.of(2025, 1, 1), LocalDate.of(2026, 12, 31), true)
  private val Small =
    Fund("small", "\"Example\" camp", "EUR", Day, LocalDate.of(2026, 5, 1), false)

  private val Public =
    Source(
      SourceId("s1"),
      SourceOf.Address("https://example.org/budget?a=1#b"),
      Some("Budget 2026"),
      Day,
      Some(Fills.Granted)
    )
  private val Mine =
    Source(SourceId("s2"), SourceOf.File("application.xlsx"), None, Day, Some(Fills.Requested))
  private val Typed = Source(SourceId("s3"), SourceOf.Typed, None, Day, None)

  private def key(text: String): LineKey = LineKey.read(text).getOrElse(fail(text))

  private def line(fund: String, year: Option[Int], of: String, name: String): Line = Line(
    fund = fund,
    year = year,
    key = key(of),
    under = None,
    number = None,
    name = name,
    requested = None,
    granted = None,
    reported = None,
    of = LineOf.Nothing,
    activity = None,
    note = None,
    from = Origins(Public.id, None, None, None)
  )

  private val Contests = line("main", Some(2026), "contests", "Example contests")
    .copy(number = Some("1"), of = LineOf.Direction("contests"))
  private val Prizes = line("main", Some(2026), "prizes", "\"Example\" prizes").copy(
    under = Some(Contests.key),
    number = Some("1.10"),
    requested = Some(BigDecimal("1234.50")),
    granted = Some(BigDecimal(0)),
    reported = Some(BigDecimal("-333.3333333333")),
    of = LineOf.Programmes(Vector("photos", "articles")),
    activity = Some("week"),
    note = Some("# Nobody; is \"paid\""),
    from = Origins(Public.id, Some(Mine.id), Some(Public.id), Some(Typed.id))
  )
  private val Whole = Budget(
    Vector(Main, Small),
    Vector(
      Contests,
      Prizes,
      line("main", Some(2026), "total", "Total"),
      line("main", Some(2025), "prizes", "Example prizes"),
      line("small", None, "конкурс-2", "Конкурс")
    ),
    Vector(Public, Mine, Typed)
  )

  private def kept(funds: String, lines: String, sources: String): Path =
    val in = folder()
    Vector("funds.tsv" -> funds, "lines.tsv" -> lines, "sources.tsv" -> sources).foreach(
      (name, text) => Files.writeString(in.resolve(name), text, UTF_8)
    )
    in

  private def read(in: Path): Checked[Budget] =
    def held(file: BudgetFile): Checked[Option[Array[Byte]]] =
      val at = in.resolve(file.fileName)
      if Files.isDirectory(at) then Left(file.notRead)
      else Right(Option.when(Files.exists(at))(Files.readAllBytes(at)))
    Budget.of(held, Ours, Activities)

  /** With these rows in `lines.tsv`, each of its cells by column. */
  private def readLines(rows: Map[String, String]*): Checked[Budget] =
    val header = Budget.write(Vector.empty).linesIterator.toVector.flatMap(_.split('\t'))
    val text = (header +: rows.toVector.map(row => header.map(row.getOrElse(_, ""))))
      .map(_.mkString("\t") + "\n")
      .mkString
    read(kept(Budget.writeFunds(Whole.funds), text, Budget.writeSources(Whole.sources)))

  private def row(of: String, cells: (String, String)*): Map[String, String] =
    Map("fund" -> "main", "year" -> "2026", "key" -> of, "name" -> of, "name_from" -> "s1") ++ cells

  private def problems(of: Checked[Budget]): Vector[(String, Long, String)] =
    of.left.value.map(why => (why.file, why.line.getOrElse(0L), why.column.getOrElse("")))

  "A budget" should "be written and read back the same" in {
    val in = kept(
      Budget.writeFunds(Whole.funds),
      Budget.write(Whole.lines),
      Budget.writeSources(Whole.sources)
    )
    read(in).value shouldBe Whole
    Budget.write(read(in).value.lines) shouldBe Budget.write(Whole.lines)
  }

  it should "be empty without its files, and not lack those that its lines need" in {
    read(folder()).value shouldBe Budget.Empty
    read(folder().resolve("budget")).value shouldBe Budget.Empty
    val alone = folder()
    Files.writeString(alone.resolve("lines.tsv"), Budget.write(Whole.lines), UTF_8)
    problems(read(alone)) shouldBe Vector(("funds.tsv", 0L, ""), ("sources.tsv", 0L, ""))
  }

  it should "read the same of its files' bytes, and tell one that could not be opened" in {
    val texts = Map(
      BudgetFile.Funds -> Budget.writeFunds(Whole.funds),
      BudgetFile.Lines -> Budget.write(Whole.lines),
      BudgetFile.Sources -> Budget.writeSources(Whole.sources),
      BudgetFile.LocalRates -> Rates.write(Rates.Empty),
      BudgetFile.LinePairs -> LinePair.write(Vector.empty),
      BudgetFile.Moves -> Move.write(Vector.empty),
      BudgetFile.Payments -> PaymentChoice.write(Vector.empty),
      BudgetFile.Categories -> Category.write(Vector.empty)
    )
    Budget.of(of => Right(Some(texts(of).getBytes(UTF_8))), Ours, Activities).value shouldBe Whole
    Budget.of(_ => Right(None), Ours, Activities).value shouldBe Budget.Empty
    val closed = Budget.of(
      of => Either.cond(of != BudgetFile.Funds, Some(texts(of).getBytes(UTF_8)), of.notRead),
      Ours,
      Activities
    )
    problems(closed) shouldBe Vector(("funds.tsv", 0L, ""))
    for of <- BudgetFile.values do
      of.columns shouldBe texts(of).linesIterator.next().split('\t').toVector
  }

  it should "have a tree for each fund and year, its total apart" in {
    Whole.tree("main", Some(2026)) shouldBe
      Vector(LineNode(Contests, Vector(LineNode(Prizes, Vector.empty))))
    Whole.total("main", Some(2026)).map(_.name) shouldBe Some("Total")
    Whole.tree("small", None).map(_.line.name) shouldBe Vector("Конкурс")
    Whole.total("small", None) shouldBe None
    Whole.tree("small", Some(2026)) shouldBe empty
  }

  "A sum made of parts" should "be published when all its parts are" in {
    Whole.isPublished(Vector(Public.id, Public.id)) shouldBe true
    Whole.isPublished(Vector(Public.id, Mine.id)) shouldBe false
    Whole.isPublished(Vector(Typed.id)) shouldBe false
    Whole.isPublished(Vector(SourceId("gone"))) shouldBe false
    Whole.isPublished(Vector.empty) shouldBe false
  }

  "A line that does not fit" should "be told with its row, all of them at once" in {
    val told = readLines(
      row("a", "under" -> "nowhere"),
      row("b", "under" -> "c"),
      row("c", "under" -> "b"),
      row("d", "under" -> "c"),
      row("a"),
      row("e", "programme" -> "photos; lost"),
      row("f", "programme" -> "direction:lost"),
      row("g", "activity" -> "lost"),
      row("h", "granted" -> "1,234", "granted_from" -> "s1"),
      row("i", "granted" -> "5"),
      row("j", "granted" -> "5", "granted_from" -> "lost"),
      row("total", "under" -> "d"),
      row("k", "under" -> "total"),
      row("l!"),
      row("m", "name" -> "", "fund" -> "lost")
    )
    problems(told).map((_, line, column) => line -> column) shouldBe Vector(
      2L -> "under",
      3L -> "under",
      4L -> "under",
      6L -> "key",
      7L -> "programme",
      8L -> "programme",
      9L -> "activity",
      10L -> "granted",
      11L -> "granted_from",
      12L -> "granted_from",
      13L -> "under",
      14L -> "under",
      15L -> "key",
      16L -> "fund",
      16L -> "name"
    )
    told.left.value.map(_.file).distinct shouldBe Vector("lines.tsv")
    told.left.value.map(_.message).mkString should not include "lost"
  }

  it should "have the year that its fund has" in {
    problems(
      readLines(
        row("a", "year" -> ""),
        row("a", "year" -> "26"),
        row("a", "year" -> "2024"),
        row("a", "fund" -> "small"),
        row("a", "year" -> "2025"),
        row("a", "year" -> "2026"),
        row("a", "fund" -> "small", "year" -> "")
      )
    ).map((_, line, column) => line -> column) shouldBe
      Vector(2L -> "year", 3L -> "year", 4L -> "year", 5L -> "year")
  }

  "A sum" should "be read with a comma before its decimals" in {
    val read = readLines(
      row("a", "granted" -> "12,5", "granted_from" -> "s1"),
      row("b", "granted" -> "1 234,50", "granted_from" -> "s1")
    ).value
    read.lines.map(_.granted) shouldBe Vector(Some(BigDecimal("12.5")), Some(BigDecimal("1234.5")))
  }

  it should "be refused with the sign of another currency than its fund's" in {
    def sum(text: String, more: (String, String)*) =
      row("a", Vector("granted" -> text, "granted_from" -> "s1") ++ more*)
    def small(text: String) = sum(text, "fund" -> "small", "year" -> "")
    Vector(sum("$5"), sum("5 USD"), small("5 €"), small("EUR 5")).foreach(row =>
      readLines(row).value.lines.map(_.granted) shouldBe Vector(Some(BigDecimal(5)))
    )
    Vector(sum("€5"), sum("5 ₴"), sum("5 EUR"), small("$5"), small("£5")).foreach(row =>
      problems(readLines(row)) shouldBe Vector(("lines.tsv", 2L, "granted"))
    )
  }

  "A row with too many cells" should "be one problem, and none of the rows that name it" in {
    def wide(text: String, of: String): String =
      text.linesIterator
        .map(line => if line.startsWith(of) then s"$line\tmore" else line)
        .mkString("", "\n", "\n")
    val (funds, sources) = (Budget.writeFunds(Whole.funds), Budget.writeSources(Whole.sources))
    val lines = Budget.write(Whole.lines)
    problems(read(kept(wide(funds, "main"), lines, sources))) shouldBe
      Vector(("funds.tsv", 2L, ""))
    problems(read(kept(funds, lines, wide(sources, "s1")))) shouldBe
      Vector(("sources.tsv", 2L, ""))
    problems(read(kept(funds, wide(lines, "main\t2026\tcontests"), sources))) shouldBe
      Vector(("lines.tsv", 2L, ""))
  }

  "Funds and sources" should "be told of with their rows beside the lines" in {
    val funds = "id\tname\tcurrency\tfirst_day\tlast_day\tby_year\n" +
      "main\t\tdollars\t2026-01-01\t2025-01-01\tmaybe\n" +
      "main\tExample\tUSD\tsoon\t2026-01-01\t\n"
    val sources = "id\tkind\twhere\tsheet\tread_on\tfills\n" +
      "s1\taddress\tbudget.xlsx\t\t2026-01-01\tgranted\n" +
      "s2\tfile\t\t\t\treported\n" +
      "s3\ttyped\tsomewhere\t\t2026-01-01\t\n" +
      "s4\tmail\t\t\t2026-01-01\t\n" +
      "s5\ttyped\t\t\t2026-01-01\tgranted\n" +
      "s6\tfile\ta.xlsx\t\t2026-01-01\t\n" +
      "s7\tfile\ta.xlsx\t\t2026-01-01\tspent\n"
    val broken = Budget.write(Vector(Contests.copy(of = LineOf.Direction("lost"))))
    problems(read(kept(funds, broken, sources))) shouldBe Vector(
      ("funds.tsv", 2L, "name"),
      ("funds.tsv", 2L, "currency"),
      ("funds.tsv", 2L, "last_day"),
      ("funds.tsv", 2L, "by_year"),
      ("funds.tsv", 3L, "first_day"),
      ("funds.tsv", 3L, "id"),
      ("lines.tsv", 2L, "programme"),
      ("sources.tsv", 2L, "where"),
      ("sources.tsv", 3L, "where"),
      ("sources.tsv", 3L, "read_on"),
      ("sources.tsv", 4L, "where"),
      ("sources.tsv", 5L, "kind"),
      ("sources.tsv", 6L, "fills"),
      ("sources.tsv", 7L, "fills"),
      ("sources.tsv", 8L, "fills")
    )
  }

  "A file with a misspelt column or that cannot be read" should "be told, and never thrown" in {
    val misspelt = kept("id\tnames\n", Budget.write(Vector.empty), "")
    problems(read(misspelt)).map((file, _, _) => file).distinct shouldBe
      Vector("funds.tsv")
    val folders = folder()
    Files.createDirectory(folders.resolve("lines.tsv"))
    problems(read(folders)) shouldBe Vector(("lines.tsv", 0L, ""))
  }

  "A key" should "be made of the name's letters and digits, and be told apart by a number" in {
    LineKey.of("  Prizes & postage (2)", Set.empty).value shouldBe "prizes-postage-2"
    LineKey.of("Призи: «Тиждень»", Set.empty).value shouldBe "призи-тиждень"
    LineKey.of("Prizes", Set(key("prizes"), key("prizes-2"))).value shouldBe "prizes-3"
    LineKey.of("Total", Set.empty).value shouldBe "total-2"
    LineKey.of("***", Set.empty).value shouldBe "line"
    val long = LineKey.of("Example " * 20, Set.empty).value
    long.length should be <= 40
    LineKey.read(long).map(_.value) shouldBe Some(long)
    LineKey.read("a--b") shouldBe None
  }
