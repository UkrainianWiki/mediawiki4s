package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget

import java.time.{LocalDate, Month}

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form.{BudgetForms, BudgetRead, ReadFund}
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.SpendingFiles
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.Sheet
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{FormProblem, PublishedText}

/** A workbook that was read and is not kept yet, against the budget of the `version`: `read` is the
  * fund of its `sheet` that was chosen, and `into` the project's fund that it is for, `None` for a
  * new one.
  */
private[ui] final case class BudgetReading(
    id: String,
    version: String,
    year: Int,
    of: SourceOf,
    sheet: String,
    read: ReadFund,
    into: Option[Fund],
    fills: Fills,
    readOn: LocalDate
):

  /** The budget with this reading in its `fund`, and what changes by that. A source that no line
    * names is not added, and a line that the `files` name stays.
    */
  def merged(budget: Budget, files: SpendingFiles, fund: Fund): (Budget, Merged) =
    val inYear = Option.when(fund.byYear)(year)
    val source = Source(newId(budget.sources), of, Some(sheet), readOn, Some(fills))
    val change = Merge.of(
      budget.lines,
      budget.sources,
      read,
      source,
      fund,
      inYear,
      fills,
      files.named(fund.id, inYear)
    )
    val isNamed = change.lines.exists(line =>
      line.from.name == source.id || Fills.values.exists(line.source(_).contains(source.id))
    )
    val funds = if budget.funds.contains(fund) then budget.funds else budget.funds :+ fund
    val sources = if isNamed then budget.sources :+ source else budget.sources
    Budget(funds, change.lines, sources) -> change

  /** The sort of its sums and its day, with a number where there is such a source already. */
  private def newId(sources: Vector[Source]): SourceId =
    val bare = s"${FillsView.of(fills)}-${readOn.toString}"
    SourceId(LineKey.free(bare, sources.map(_.id.value).toSet))

private[ui] object BudgetReading:

  /** The year or the years at the beginning of a sheet's title. */
  private val YearBefore = """^20\d\d(?:\s*[-–—/]\s*(?:20)?\d\d)?(?![\p{L}\p{N}])[\s:.,–—-]*""".r

  private val Digits = """\d+""".r

  /** The currency at its end, as in `(in USD)`, `(USD)` and `, USD`. */
  private val CurrencyAfter = """\s*(?:\((?:(?:in|у|в)\s+)?[A-Z]{3}\)|,\s*[A-Z]{3})\s*$""".r

  /** What a fund may be called by the `title` of its sheet, which often has the year and the
    * currency too. A title of nothing else stays as it is.
    */
  private def nameBy(title: String): String =
    val bare = YearBefore.replaceFirstIn(CurrencyAfter.replaceFirstIn(title, ""), "").trim
    if bare.isEmpty then title else bare

  /** The id of a new fund. */
  def fundId(name: String, taken: Vector[Fund]): String =
    LineKey.free(LineKey.of(name, Set.empty).value, taken.map(_.id).toSet)

  /** The budget of `sheets`, of the one named `sheet` where a person says one. */
  def read(
      sheets: Vector[Sheet],
      sheet: Option[String],
      year: Int
  ): Either[BudgetProblemView, BudgetRead] =
    def name(of: Sheet) = PublishedText.tab(of.name)
    val asked = sheets.filter(of => sheet.forall(_ == name(of)))
    if asked.isEmpty && sheet.isDefined then Left(BudgetProblemView.noSuchSheet(sheets.map(name)))
    else
      BudgetForms.read(asked, year).left.map {
        case FormProblem.Unknown(known)  => BudgetProblemView.unknownForm(known)
        case FormProblem.Several(names)  => BudgetProblemView.severalSheets(names)
        case FormProblem.TooLarge(names) => BudgetProblemView.tooLarge(names)
      }

  /** The funds of a sheet by the names that tell them apart. */
  final case class Funds(named: Vector[(String, ReadFund)]):

    /** The one `asked` for by its name. Else the one for the project's `fund`: of its name, or of
      * its name without the year and the currency; or the only one in its currency; and else the
      * first. Of several that are alike without the year it is the only one with this `year`, and
      * none when that does not tell them apart.
      */
    def choose(
        asked: Option[String],
        fund: Option[Fund],
        year: Int
    ): Either[BudgetProblemView, (String, ReadFund)] =
      def key(name: String) = PublishedText.name(name)
      val ofName = fund.flatMap(of => named.find((name, _) => key(name) == key(of.name)))
      val alike = fund.toVector.flatMap(of =>
        named.filter((_, read) => key(nameBy(read.name)) == key(of.name))
      )
      val ofCurrency = fund
        .map(of => named.filter((_, read) => read.currency.contains(of.currency)))
        .collect { case Vector(one) => one }
      val byItself = ofName.orElse(alike match
        case Vector()    => ofCurrency.orElse(named.headOption)
        case Vector(one) => Some(one)
        case several     => onlyOf(several, year))
      val found = asked.fold(byItself)(name => named.find((other, _) => other == name))
      found.toRight(BudgetProblemView.noSuchFund(names))

    /** The only one of `several` whose name has the `year`. */
    private def onlyOf(
        several: Vector[(String, ReadFund)],
        year: Int
    ): Option[(String, ReadFund)] =
      several.filter((_, read) => Digits.findAllIn(read.name).contains(year.toString)) match
        case Vector(one) => Some(one)
        case _           => None

    def names: Vector[String] = named.map((name, _) => name)

  object Funds:
    def of(read: BudgetRead): Funds =
      Funds(read.funds.foldLeft(Vector.empty[(String, ReadFund)]) { (before, fund) =>
        before :+ (LineKey.free(fund.name, before.map((name, _) => name).toSet) -> fund)
      })

  /** The fund that a workbook of the `year` is of, for a person to correct; its currency is empty
    * where the workbook does not tell it.
    */
  def proposed(read: ReadFund, year: Int, taken: Vector[Fund]): Fund =
    val name = nameBy(read.name)
    Fund(
      fundId(name, taken),
      name,
      read.currency.getOrElse(""),
      LocalDate.of(year, Month.JANUARY, 1),
      LocalDate.of(year, Month.DECEMBER, Month.DECEMBER.maxLength),
      byYear = true
    )

  /** The workbook's own totals of what it `fills`, as [[Merge]] puts them. */
  def totals(read: ReadFund, fills: Fills, leavesGranted: Boolean): Vector[ReadTotalView] =
    val byFills =
      if fills != Fills.Reported || read.hasOneColumn then Vector(fills -> read.budgeted)
      else
        Vector(
          Fills.Granted -> read.budgeted.filterNot(_ => leavesGranted),
          Fills.Reported -> read.spent
        )
    byFills.flatMap((of, sum) => sum.map(ReadTotalView(FillsView.of(of), _)))

  /** Why what was read cannot be kept in the project's `fund`. */
  def problem(read: ReadFund, fund: Fund, year: Int): Option[BudgetProblemView] =
    read.currency
      .filter(_ != fund.currency)
      .map(BudgetProblemView.otherCurrency(_, fund.currency))
      .orElse(Option.when(!fund.hasDayIn(year))(BudgetProblemView.otherYear(fund)))
