package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

import ua.org.wikimedia.mediawiki4s.bots.Messages
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement.{ExpenseProblem, ExpenseTable}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Affiliate, Checked, InputFile, Register}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund.PublishedMoney
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.Sheet
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.*
import ua.org.wikimedia.mediawiki4s.cache.KeptFile
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** Asks for pages and spreadsheets, for as long as `use` takes. An interrupt of its thread ends it.
  */
trait AskPublished:
  def apply[A](use: PublishedSource => A): A

/** Why something of the budget was not done. No case holds a path, a line's name or a sum, but for
  * the payments of [[OfPayments]].
  */
enum BudgetRefusal:

  /** A workbook is being read. */
  case Busy

  /** The server ends. */
  case Ending

  /** No reading of that id waits to be kept. */
  case NoReading

  /** The budget has no such fund. */
  case NoFund

  /** The fund has no such line in the year. */
  case NoLine

  /** There is no such finding with these sums. */
  case NoFinding

  /** There is another move at this place, or none. */
  case NoMove

  /** Other tables of expenses were chosen since they were read. */
  case OtherTables

  /** The project's folder has no such file that can be a table of expenses. */
  case NoTable

  /** A file of the budget was changed since it was read. */
  case OtherVersion

  /** The `file` does not read, or is not opened. */
  case Unread(file: String)

  /** No table that was chosen has such a payment now, or it has another number of equal ones. */
  case NoPayment

  /** The project's list has no such category. */
  case NoCategory

  /** So it is, for `why`, with these `payments`, which are told by day and sum. */
  case OfPayments(why: BudgetRefusal, payments: Vector[PaymentId])

  /** A category that is to go has so many `payments`, which was not said. */
  case CategoryInUse(payments: Int)

  /** The project has no `file`, which the budget's lines need. */
  case NotThere(file: String)

  /** The `file` has columns of a person's own. */
  case WouldLose(file: String)

  /** The project's folder has no such workbook. */
  case NoWorkbook

  /** What was asked for cannot be, for `why`. */
  case Unfit(why: String)

  /** The `file` could not be written, for `why`, and those that are `left` were written before it
    * and could not be put back.
    */
  case NotWritten(file: String, why: String, left: Vector[String])

/** The budget of a project: workbooks are read, shown to a person and put into its files, which lie
  * in `budget`: the eight of [[BudgetFile]] and `explained.tsv`. The tables of expenses that a
  * person chose lie in the project's folder and are only read. A count reads none of them. Nothing
  * of a line or a sum is told anywhere but in the answers of this class, and of the tables no row
  * but by [[payments]].
  *
  * @param cannotAsk
  *   why no wiki can be asked, when none can; a spreadsheet can all the same
  * @param now
  *   the time, by which a source has its day
  * @param held
  *   the files of the project's folder, which are read and written through it
  */
final class BudgetFiles private[ui] (
    project: ProjectFolder,
    ask: AskPublished,
    cannotAsk: Option[String],
    now: () => Instant,
    held: HeldFiles
):
  def this(
      project: ProjectFolder,
      ask: AskPublished,
      cannotAsk: Option[String],
      now: () => Instant
  ) = this(project, ask, cannotAsk, now, project)

  import BudgetFiles.*
  import BudgetRefusal.*

  private val one = OneReading[BudgetRefusal](Busy, Ending)
  import one.{changing, locked, reading}
  export one.end

  /** The last reading that can be kept. Another takes its place only once it can be kept too. */
  private val waiting = AtomicReference(Option.empty[BudgetReading])

  /** The rates of the workbooks that were kept, by their year. */
  private val found = AtomicReference(Vector.empty[(Int, ProposedRateView)])

  /** What the payments of the last save had before it: an undo may put it back, though a line or a
    * category of it is gone.
    */
  private val replaced = AtomicReference(Vector.empty[PaymentChoice])

  private val reads = ExpenseReads(project)

  /** The budget in `year`, `problem` telling a file's problem to the page. It writes nothing. */
  def view(year: Int, problem: ReadError => ProblemView): BudgetAnswer =
    locked(viewOf(state(), year, problem))

  /** Reads a workbook and tells what it would change. It is kept in memory until the next one that
    * can be kept.
    */
  def read(asked: BudgetReadRequest): Either[BudgetRefusal, BudgetPreviewAnswer] =
    for
      // Nothing is asked for that could not be kept.
      _ <- locked(fundOf(asked.fund))
      source <- sourceOf(asked.from)
      sheets <- reading(sheetsOf(asked.from))
      preview <- changing(previewOf(asked, source, sheets))
    yield preview

  /** The spreadsheets that the project's pages of the grant and of the year's report link to. */
  def offered(year: Int): Either[BudgetRefusal, BudgetOfferedAnswer] =
    val links = project.settings.links
    val pages = (links.grant.map(LinkedFrom.Grant -> _) ++
      links.reports.get(year).map(LinkedFrom.Report -> _)).toVector
      .map((from, address) => PageAddress.of(address).map(from -> _).toRight(from))
    for
      _ <- Either.cond(pages.nonEmpty, (), Unfit(NoLinks))
      _ <- cannotAsk.map(_ => Unfit(PublishedView.NoContactText)).toLeft(())
      offered <- reading(ask(OfferedSheets.of(_, pages.flatMap(_.toOption))))
    yield
      val elsewhere = pages.flatMap(_.left.toOption).map(of => NotRead(of.id, Reason.OtherHost))
      BudgetOfferedAnswer(
        offered.sheets.map(sheet =>
          OfferedSheetView(
            sheet.address.url,
            sheet.title,
            sheet.names,
            sheet.from.map(_.id),
            sheet.tabs.getOrElse(Vector.empty),
            sheet.tabs.left.toOption.map(BudgetProblemView.of)
          )
        ),
        (elsewhere ++ offered.notRead).map(NotReadView.of)
      )

  /** Puts the reading of an id, which waits, into the files, and gives its year. */
  def keep(asked: BudgetKeepRequest): Either[BudgetRefusal, Int] = changing {
    for
      reading <- waiting.get().filter(_.id == asked.read).toRight(NoReading)
      state = this.state()
      whole <- state.writable(reading.version)
      budget = whole.budget
      fund <- (reading.into, asked.fund) match
        case (Some(fund), None)  => Right(fund)
        case (None, Some(typed)) => newFund(reading, typed, budget.funds)
        case (Some(_), Some(_))  => Left(Unfit("the workbook is for a fund that is there"))
        case (None, None)        => Left(Unfit("the workbook is for a new fund: say which"))
      _ <- reading.merged(budget, whole.files, fund) match
        case (changed, _) => save(state, whole, whole.copy(budget = changed))
    yield
      waiting.set(None)
      ProposedRateView
        .of(reading, whole.files.rates)
        .foreach(rate => found.updateAndGet(_ :+ (reading.year -> rate)))
      reading.year
  }

  /** Says what the line `key` of a `fund` pays for, its activity and its note. */
  def setLine(
      fund: String,
      key: String,
      asked: BudgetLineRequest
  ): Either[BudgetRefusal, Unit] = changing {
    val state = this.state()
    for
      whole <- state.writable(asked.version)
      budget = whole.budget
      own <- budget.funds.find(_.id == fund).toRight(NoFund)
      year = Option.when(own.byYear)(asked.year)
      at = budget.lines.indexWhere(line =>
        line.fund == fund && line.year == year && line.key.value == key
      )
      isTotal = key == LineKey.Total.value
      _ <- Either.cond(at >= 0, (), if isTotal then Unfit(NoTotal) else NoLine)
      line = budget.lines(at)
      isBare = asked.of == LineOf.Nothing && asked.activity.isEmpty
      _ <- Either.cond(isBare || !line.isTotal, (), Unfit(OfTotal))
      _ <- state.ours(asked)
      note = asked.note.map(KeptCell.line).filter(_.nonEmpty)
      changed = line.copy(of = asked.of, activity = asked.activity, note = note)
      now = budget.copy(lines = budget.lines.updated(at, changed))
      _ <- save(state, whole, whole.copy(budget = now))
    yield ()
  }

  /** Puts other funds in place of the project's. */
  def setFunds(asked: BudgetFundsRequest): Either[BudgetRefusal, Unit] = changing {
    val state = this.state()
    for
      whole <- state.writable(asked.version)
      budget = whole.budget
      ids = asked.funds.flatMap((id, _) => id)
      _ <- Either.cond(ids.forall(budget.funds.map(_.id).contains), (), NoFund)
      _ <- Either.cond(ids.distinct == ids, (), Unfit("a fund is given twice"))
      read <- firstOf(asked.funds.map((_, fund) => checked(fund)))
      // The ids of funds that go are not given to others in the same step.
      funds = asked.funds.map((id, _) => id).zip(read).foldLeft(Vector.empty[Fund]) {
        case (before, (id, fund)) =>
          before :+ fund
            .copy(id = id.getOrElse(BudgetReading.fundId(fund.name, budget.funds ++ before)))
      }
      _ <- fits(whole, funds)
      _ <- save(state, whole, whole.copy(budget = budget.copy(funds = funds)))
    yield ()
  }

  /** The columns of a file that may be a table of expenses. */
  def headings(asked: ExpenseHeadingsRequest): Either[BudgetRefusal, ExpenseHeadingsAnswer] =
    for
      files <- project.tables.toRight(Unread(Role.Register.file))
      _ <- Either.cond(files.contains(asked.file), (), NoTable)
    yield ExpenseHeadingsAnswer.of(
      ExpenseTable.headings(project.inRoot(asked.file), asked.sheet, asked.head, asked.separator)
    )

  /** Puts other tables of expenses in place of those chosen. One that is gone may stay among them,
    * but not come in anew, and one whose headings are other ones now as well: only what is chosen
    * anew is held against the file.
    */
  def setTables(asked: ExpenseTablesRequest): Either[BudgetRefusal, Unit] = changing {
    val before = project.expenses
    val offered = project.tables.getOrElse(Vector.empty)
    val known = offered ++ before.tables.getOrElse(Vector.empty).map(_.file)
    val names = asked.tables.map(_.name)
    for
      _ <- Either.cond(asked.version == before.version, (), OtherTables)
      whole <- state().readable
      _ <- Either.cond(asked.tables.forall(of => known.contains(of.file)), (), NoTable)
      _ <- Either.cond(!project.isTwice(asked.tables), (), Unfit(Twice))
      // One whose columns are to be chosen again stays so beside others.
      saved = before.tables.getOrElse(Vector.empty)
      again = saved.map(_.again).toSet
      _ <- asked.tables
        .filterNot(again)
        .flatMap(table =>
          unfit(table, names, whole.budget.funds)
            .orElse(ofColumns(table, offered.contains(table.file), saved.exists(table.isSame)))
        )
        .headOption
        .toLeft(())
      _ <- project.chooseExpenses(asked.version, asked.tables).left.map {
        case NotSaved.NotWritten(why) => Unfit(why)
        case _                        => OtherTables
      }
    yield ()
  }

  /** Why a table cannot have its columns: the row of its headings is a payment, or, unless it
    * `isSaved` so, the file has no column of a name, which may then be anything, also whom somebody
    * paid. A file that is not offered is not opened.
    */
  private def ofColumns(
      asked: ExpenseTableAsked,
      isOffered: Boolean,
      isSaved: Boolean
  ): Option[BudgetRefusal] =
    if !isOffered then Option.when(!isSaved)(NoTable)
    else
      asked.columns.columns
        .flatMap(ExpenseTable.lacks(project.inRoot(asked.file), asked.sheet, _))
        .collect {
          case why: ExpenseProblem.PaymentRow => Unfit(why.text)
          case _: ExpenseProblem.NoHeading | _: ExpenseProblem.HeadingTwice if !isSaved =>
            // The name is not repeated.
            Unfit(
              s"columns of ${asked.name}: the file has no column of a name that is given, or " +
                "several: choose the columns again"
            )
          case why if !isSaved => Unfit(why.text)
        }

  /** Why a table cannot be chosen so, of all that have the `names`. */
  private def unfit(
      asked: ExpenseTableAsked,
      names: Vector[String],
      funds: Vector[Fund]
  ): Option[BudgetRefusal] =
    val columns = asked.columns
    if asked.sheet.isDefined && ExpenseTable.isPlainText(asked.file) then
      Some(Unfit("sheet: only a workbook has sheets"))
    else if !asked.fund.forall(funds.map(_.id).contains) then Some(NoFund)
    else if asked.fund.isEmpty && columns.fund.isEmpty then
      Some(Unfit("fund: say of which fund the table is, or which column tells it"))
    else if !asked.currency.forall(Fund.Currency.matches) then
      Some(Unfit("currency: a currency is a code of three capital letters, as in USD"))
    else if (Vector(columns.date, columns.amount) ++ columns.line).exists(_.isBlank) then
      Some(
        Unfit(
          "columns: a table needs the columns of the date and the amount, and a line has a name"
        )
      )
    else if columns.columns.exists(_.showsPeople) then
      Some(
        Unfit(
          s"columns of ${asked.name}: the payee, the purpose, the tax number and the accounts " +
            "tell of people, so that the column of one of them cannot be another one too: " +
            "choose another column, or give it another heading in the file"
        )
      )
    else if !asked.replaces.forall(of => of != asked.name && names.contains(of)) then
      Some(Unfit("replaces: a table takes the place of another one that is chosen"))
    else
      Option.when(columns.columns.exists(_.areOfPayment))(
        Unfit(ExpenseProblem.ColumnsAgain(asked.file).text)
      )

  /** Pairs what the accounting writes with lines, or takes that back: all of it or nothing. */
  def setPairs(asked: LinePairsRequest): Either[BudgetRefusal, Unit] = changing {
    val state = this.state()
    for
      whole <- state.writable(asked.version)
      own <- whole.budget.funds.find(_.id == asked.fund).toRight(NoFund)
      year = Option.when(own.byYear)(asked.year)
      keys = whole.keysOf(own.id, year)
      _ <- Either.cond(asked.pairs.flatMap((_, key) => key).forall(keys.contains), (), NoLine)
      pairs = asked.pairs.foldLeft(whole.files.pairs) { case (before, (typed, key)) =>
        val written = KeptCell.line(typed)
        key.flatMap(keys.get) match
          case Some(line) => LinePair.having(before, LinePair(own.id, year, written, line))
          case None       => LinePair.without(before, own.id, year, written)
      }
      _ <- save(state, whole, whole.having(whole.files.copy(pairs = pairs)))
    yield ()
  }

  /** The single payments of a `year` with whom they were paid to, which no other answer has. The
    * tables are read anew for it.
    */
  def payments(year: Int, problem: ReadError => ProblemView): PaymentsAnswer = locked {
    val state = this.state()
    val described = state.whole.fold(
      _ => Vector.empty,
      _ => reads.described(state.expenses.tables.getOrElse(Vector.empty))
    )
    val tables = described.map((gave, _) => gave.chosen.table)
    val whole = state.whole.toOption
    val all = whole.fold(Vector.empty)(of =>
      Expenses.payments(tables, of.budget, of.files, project.today(now()))
    )
    val used = all.flatMap(_.choice).map(_.payment).toSet
    PaymentsAnswer(
      year,
      state.choicesVersion,
      state.canSave,
      state.problems.map(of => problem(inFolder(of))),
      described.map((gave, why) =>
        PaymentTableView(gave.asked.name, why.map(ExpenseProblemView.of))
      ),
      all
        .filter(of => whole.exists(all => of.isIn(year, all.budget)))
        .sortBy(_.day.fold(Long.MaxValue)(-_.toEpochDay))
        .map(PaymentView.of),
      whole
        .fold(Vector.empty)(_.files.choices)
        .filter(choice => !used(choice.payment) && isOf(choice, year))
        .map(UnusedChoiceView.of)
    )
  }

  /** Whether the day of a `choice` is in the `year`, or one of its lines. */
  private def isOf(choice: PaymentChoice, year: Int): Boolean =
    choice.payment.id.day.getYear == year ||
      choice.parts.flatMap(_.line).exists(_.year.contains(year))

  /** Puts payments on lines, or takes that back: all of it or nothing. One for which a person
    * chooses has to be in a table; a choice whose payment is gone can only be taken back.
    */
  def setPayments(asked: PaymentsRequest): Either[BudgetRefusal, Unit] = changing {
    val state = this.state()
    val named = asked.payments.map((payment, _) => payment)
    for
      _ <- Either.cond(asked.version == state.choicesVersion, (), OtherVersion)
      whole <- state.changeable
      _ <- Either.cond(named.distinct == named, (), Unfit("a payment is given twice"))
      offered = asked.offered.fold(Vector.empty)(CategoriesView.offeredIn)
      categories = whole.files.categories.getOrElse(offered)
      before = whole.files.choices
      had = (before ++ replaced.get()).groupBy(_.payment)
      chosen <- choicesOf(
        asked.payments
          .filter((_, parts) => parts.nonEmpty)
          .map((payment, parts) =>
            payment -> whole
              .choiceOf(payment, parts, categories, had.getOrElse(payment, Vector.empty))
          )
      )
      spent = spendingOf(state)
      there = placedOf(spent, whole).payments
      isThere = (of: NumberedPayment) => there.get(of.id).exists(_(of.nth.of))
      nowhere = chosen.map(_.payment).filterNot(isThere)
      _ <- Either.cond(nowhere.isEmpty, (), OfPayments(NoPayment, nowhere.map(_.id)))
      shown = Expenses
        .payments(
          spent.tables.map(_.chosen.table),
          whole.budget,
          whole.files,
          project.today(now())
        )
        .filter(_.isIn(asked.year, whole.budget))
        .flatMap(_.paid)
        .toSet
      _ <- Either.cond(
        chosen.map(_.payment).forall(of => shown(of) || had.contains(of)),
        (),
        Unfit("year: a payment is not one of those that this year has")
      )
      // Nobody needs what was said of two equal payments once it is said of the three there are,
      // but a table that did not read may have the two.
      areAllRead = spent.tables.forall(_.gave.isRight)
      ids = if areAllRead then chosen.map(_.payment.id).toSet else Set.empty
      old = before.map(_.payment).filter(of => ids(of.id) && !isThere(of))
      takenBack = named.toSet -- chosen.map(_.payment) ++ old
      choices = PaymentChoice.having(before, chosen, takenBack)
      listed =
        if categories.nonEmpty && chosen.exists(_.categories.nonEmpty) then Some(categories)
        else whole.files.categories
      files = whole.files.copy(choices = choices, categories = listed)
      _ <- save(state, whole, whole.having(files))
    yield replaced.set(before.filter(one => named.contains(one.payment)))
  }

  /** All of them, or why the first is refused with every payment of which that is so. */
  private def choicesOf(
      all: Vector[(NumberedPayment, Either[BudgetRefusal, PaymentChoice])]
  ): Either[BudgetRefusal, Vector[PaymentChoice]] =
    val chosen = all.map((_, choice) => choice)
    firstOf(chosen).left.map { why =>
      OfPayments(why, all.collect { case (payment, Left(`why`)) => payment.id })
    }

  /** Puts other categories in place of the project's. A payment keeps the key of one that goes, and
    * is told with it.
    */
  def setCategories(asked: CategoriesRequest): Either[BudgetRefusal, Unit] = changing {
    val state = this.state()
    val stay = asked.categories.flatMap((key, _) => key)
    for
      _ <- Either.cond(asked.version == state.categoriesVersion, (), OtherVersion)
      whole <- state.changeable
      used = whole.files.paymentsByCategory
      listed = whole.files.categories.map(_.map(_.key))
      known = listed.getOrElse(CategoriesView.offeredIn(Messages.English).map(_.key)).toSet ++
        used.keySet
      _ <- Either.cond(stay.forall(known), (), NoCategory)
      _ <- Either.cond(stay.distinct == stay, (), Unfit("a category is given twice"))
      going = listed.getOrElse(Vector.empty).filterNot(stay.contains)
      _ <- going
        .flatMap(key => used.get(key).filterNot(of => asked.removed.contains(key -> of)))
        .headOption
        .map(CategoryInUse(_))
        .toLeft(())
      taken = used.keySet ++ stay ++ going
      categories = asked.categories.foldLeft(Vector.empty[Category]) {
        case (before, (key, typed)) =>
          val name = KeptCell.line(typed)
          before :+ Category(
            key.getOrElse(CategoryKey.of(name, taken ++ before.map(_.key))),
            name
          )
      }
      _ <- Either.cond(categories.forall(_.name.nonEmpty), (), Unfit("a category needs a name"))
      _ <- Either.cond(
        !Category.haveOneName(categories),
        (),
        Unfit("two categories have one name")
      )
      files = whole.files.copy(categories = Some(categories))
      _ <- save(state, whole, whole.having(files))
    yield ()
  }

  /** Where the rows of the tables are; without a table that reads, what is known of the choices. */
  private def placedOf(spent: Spent, whole: Whole): PlacedExpenses =
    spent.spending.fold(
      Expenses.placed(
        Vector.empty,
        whole.budget,
        whole.files.pairs,
        whole.files.choices,
        whole.files.rates,
        project.today(now())
      )
    )(_.placed)

  /** Puts other rates in place of the project's. */
  def setRates(asked: RatesRequest): Either[BudgetRefusal, Unit] = changing {
    val state = this.state()
    for
      whole <- state.writable(asked.version)
      rates <- Rates.typed(asked.rates).left.map(problems => Unfit(ofRates(problems)))
      _ <- save(state, whole, whole.having(whole.files.copy(rates = rates)))
    yield ()
  }

  private def ofRates(problems: Vector[ReadError]): String =
    problems.headOption.fold("the rates cannot be read") { of =>
      val place = of.line.fold("")(at => s" ${at.toString}")
      s"rate$place: ${of.message}"
    }

  /** Moves money between two lines. One that leaves a line less than nothing is made all the same:
    * [[BudgetCheck.OverBudget]] tells it.
    */
  def addMove(asked: MoveRequest): Either[BudgetRefusal, Unit] = changing {
    val state = this.state()
    for
      whole <- state.writable(asked.version)
      move <- whole.moveOf(asked.move, asked.year)
      _ <- unfit(move, whole.budget).toLeft(())
      files = whole.files
      _ <- save(state, whole, whole.having(files.copy(moves = files.moves :+ move)))
    yield ()
  }

  /** What both lines would have after a move, of which nothing is kept; it needs no reason yet. */
  def tryMove(asked: MoveRequest): Either[BudgetRefusal, MoveTriedView] = locked {
    val state = this.state()
    for
      whole <- state.readable
      _ <- Either.cond(asked.version == state.version, (), OtherVersion)
      move <- whole.moveOf(asked.move, asked.year)
      _ <- unfit(move, whole.budget).filterNot(_ == Unfit(MoveProblem.NoReason.text)).toLeft(())
      moves = Some(whole.files.moves :+ move)
      spending = spendingOf(state).spending
      after <- BudgetView
        .of(whole.budget, asked.year, None, moves, spending)
        .find(view => view.fund.id == move.fund && view.year == move.year)
        .toRight(NoLine)
      from <- after.line(move.from).toRight(NoLine)
      to <- after.line(move.to).toRight(NoLine)
    yield MoveTriedView(LineAfterView.of(from, after), LineAfterView.of(to, after))
  }

  private def unfit(move: Move, budget: Budget): Option[BudgetRefusal] =
    Move
      .problem(move, budget, project.today(now()))
      .map(why => if why == MoveProblem.NoLine then NoLine else Unfit(why.text))

  /** Takes a move back, when it is still at its place as the page had it. */
  def removeMove(asked: MoveRemoval): Either[BudgetRefusal, Unit] = changing {
    val state = this.state()
    for
      whole <- state.writable(asked.version)
      move <- whole.moveOf(asked.move, asked.year)
      files = whole.files
      _ <- Either.cond(files.moves.lift(asked.at).contains(move), (), NoMove)
      _ <- save(state, whole, whole.having(files.copy(moves = files.moves.patch(asked.at, Nil, 1))))
    yield ()
  }

  /** Explains findings, or takes that back: all of them, or none when one is not found. */
  def explain(asked: BudgetExplainRequest): Either[BudgetRefusal, Unit] = changing {
    val state = this.state()
    val findings = state.budget
      .fold(_ => Vector.empty, budget => viewsOf(state, budget, asked.year, spendingOf(state)))
      .flatMap(_.checks)
    def found(of: BudgetFindingRef) = findings.find(finding =>
      finding.key == of.key && finding.sum == of.sum && finding.other == of.other
    )
    for
      _ <- Either.cond(asked.version == versionOf(state.explained), (), OtherVersion)
      said <- state.said.left.map(_ => Unread(BudgetExplained.FileName))
      _ <- Either.cond(
        !hasMore(state.explained, BudgetExplained.Header),
        (),
        WouldLose(BudgetExplained.FileName)
      )
      all = asked.findings.map(found)
      _ <- Either.cond(all.forall(_.isDefined), (), NoFinding)
      now = all.flatten
        .map(BudgetExplained.of(_, asked.reason))
        .foldLeft(said)(
          BudgetExplained.having
        )
      text = BudgetExplained.write(now)
      _ <- Either.cond(
        BudgetExplained.read(text.getBytes(UTF_8)).exists(_.size == now.size),
        (),
        Unfit("the reason has characters that the file does not keep")
      )
      _ <- written(Vector(HeldWrite(ExplainedFile, state.explained, text)))
    yield ()
  }

  /** The fund of an id, `None` for a new one, in a budget that can be changed. */
  private def fundOf(id: Option[String]): Either[BudgetRefusal, Option[Fund]] =
    state().changeable.flatMap(whole =>
      id.fold(Right(None))(of => whole.budget.funds.find(_.id == of).map(Some(_)).toRight(NoFund))
    )

  private def sourceOf(from: BudgetFrom): Either[BudgetRefusal, SourceOf] = from match
    case BudgetFrom.File(name) =>
      for
        _ <- Either.cond(project.ownWorkbooks.contains(name), (), NoWorkbook)
        of = SourceOf.File(name)
        _ <- Either.cond(Budget.keeps(of), (), Unfit(NameNotKept))
      yield of
    case BudgetFrom.Address(url) =>
      SheetAddress.of(url).map(of => SourceOf.Address(of.url)).toRight(Unfit(NoSpreadsheet))

  private def sheetsOf(from: BudgetFrom): Either[BudgetProblemView, Vector[Sheet]] = from match
    case BudgetFrom.File(name) =>
      WorkbookFile
        .sheets(project, name)
        .left
        .map(of => BudgetProblemView(of.reason, of.values, of.text))
    case BudgetFrom.Address(url) =>
      SheetAddress
        .of(url)
        .toRight(FetchProblem.OtherHost)
        .flatMap(address => ask(_.sheet(address)))
        .left
        .map(of => BudgetProblemView.of(of.reason))

  /** What the `sheets` would change, which then wait to be kept unless there is a problem. */
  private def previewOf(
      asked: BudgetReadRequest,
      source: SourceOf,
      sheets: Either[BudgetProblemView, Vector[Sheet]]
  ): Either[BudgetRefusal, BudgetPreviewAnswer] =
    val state = this.state()
    for
      whole <- state.readable
      fund <- fundOf(asked.fund)
    yield
      val budget = whole.budget
      val had = for
        all <- sheets
        read <- BudgetReading.read(all, asked.sheet, asked.year)
        funds = BudgetReading.Funds.of(read)
        chosen <- funds.choose(asked.fundInSheet, fund, asked.year)
      yield (read, funds.names, chosen)
      had match
        case Left(problem)                        => BudgetPreviewAnswer.bare(Some(problem))
        case Right((read, names, (name, chosen))) =>
          val reading = BudgetReading(
            UUID.randomUUID.toString,
            state.version,
            asked.year,
            source,
            read.sheet,
            chosen,
            fund,
            asked.fills,
            project.today(now())
          )
          val into = fund.getOrElse(BudgetReading.proposed(chosen, asked.year, budget.funds))
          val problem = fund.flatMap(BudgetReading.problem(chosen, _, asked.year))
          val bare = BudgetPreviewAnswer
            .bare(problem)
            .copy(
              form = Some(read.form.text),
              sheet = Some(read.sheet),
              newFund = fund.isEmpty,
              fund = Some(BudgetFundView.of(into).copy(id = fund.map(_.id))),
              fundInSheet = Some(name),
              otherFunds = names.filterNot(_ == name),
              currency = chosen.currency,
              local = chosen.local,
              rate = chosen.rate,
              revenues = chosen.revenues.size,
              notRead = read.notRead.map(NotReadView.of),
              notes = read.notes
            )
          if problem.isDefined then bare
          else
            waiting.set(Some(reading))
            reading.merged(budget, whole.files, into) match
              case (after, merged) =>
                withChanges(bare, merged).copy(
                  read = Some(reading.id),
                  staying = staying(merged.gone, after, whole.files),
                  proposedRate = ProposedRateView.of(reading, whole.files.rates),
                  totals = BudgetReading.totals(chosen, asked.fills, merged.leavesGranted)
                )

  private def withChanges(preview: BudgetPreviewAnswer, merged: Merged): BudgetPreviewAnswer =
    def view(line: Line) = PreviewLineView.of(line)
    preview.copy(
      added = merged.added.map(view),
      changed = merged.changed.map((before, line) => ChangedLineView(view(before), view(line))),
      gone = merged.gone.map(view),
      reworded = merged.reworded.map((line, name) => RewordedLineView(view(line), name)),
      sourcesOnly = merged.sourcesOnly,
      leavesGranted = merged.leavesGranted,
      grantedDiffers = merged.grantedDiffers.map((line, sum) => GrantedDiffersView(view(line), sum))
    )

  /** Those of the lines `gone` that the budget `after` the reading has all the same. */
  private def staying(
      gone: Vector[Line],
      after: Budget,
      files: SpendingFiles
  ): Vector[StayingLineView] =
    def at(line: Line) = LineAt(line.fund, line.year, line.key)
    val kept = after.lines.map(at).toSet
    gone
      .filter(line => kept(at(line)))
      .map(line =>
        StayingLineView(
          line.key.value,
          files
            .movesOf(line.fund, line.year)
            .count(move => move.from == line.key || move.to == line.key),
          files.pairsOf(line.fund, line.year).count(_.key == line.key),
          files.chosenOf(line.fund, line.year).count(_ == line.key)
        )
      )

  /** The new fund of a `reading` as a person gives it. */
  private def newFund(
      reading: BudgetReading,
      asked: FundAsked,
      others: Vector[Fund]
  ): Either[BudgetRefusal, Fund] =
    for
      fund <- checked(asked)
      _ <- BudgetReading
        .problem(reading.read, fund, reading.year)
        .map(of => Unfit(of.text))
        .toLeft(())
    yield fund.copy(id = BudgetReading.fundId(fund.name, others))

  /** A fund without an id, when it can be one. */
  private def checked(asked: FundAsked): Either[BudgetRefusal, Fund] =
    val name = KeptCell.line(asked.name)
    for
      _ <- Either.cond(name.nonEmpty, (), Unfit("a fund needs a name"))
      _ <- Either.cond(
        Fund.Currency.matches(asked.currency),
        (),
        Unfit("a currency is a code of three capital letters, as in USD")
      )
      _ <- Either.cond(
        !asked.last.isBefore(asked.first),
        (),
        Unfit("the fund's last day is before its first")
      )
    yield Fund("", name, asked.currency, asked.first, asked.last, asked.byYear)

  /** Whether the lines, moves, pairs and choices can stand as they are when `now` are the funds. */
  private def fits(whole: Whole, now: Vector[Fund]): Either[BudgetRefusal, Unit] =
    val files = whole.files
    val problems = for
      old <- whole.budget.funds
      own = whole.budget.lines.filter(_.fund == old.id)
      moves = files.moves.filter(_.fund == old.id)
      pairs = files.pairs.filter(_.fund == old.id)
      chosen = files.choices.flatMap(_.parts.flatMap(_.line)).filter(_.fund == old.id)
      years = own.flatMap(_.year) ++ moves.flatMap(_.year) ++ pairs.flatMap(_.year) ++
        chosen.flatMap(_.year)
      if own.nonEmpty || moves.nonEmpty || pairs.nonEmpty || chosen.nonEmpty
      why <- now.find(_.id == old.id) match
        case None => Some("a fund that has lines cannot be taken away")
        case Some(of) if of.byYear != old.byYear =>
          Some("a fund that has lines stays by year, or not by year, as it is")
        case Some(of) if of.currency != old.currency && (own.exists(hasSum) || moves.nonEmpty) =>
          Some("the currency of a fund that has sums cannot be another")
        case Some(of) if !years.forall(of.hasDayIn) =>
          Some("the fund has lines of a year in which it would have no day")
        case _ => None
    yield Unfit(why)
    problems.headOption.toLeft(())

  private def hasSum(line: Line): Boolean = Fills.values.exists(line.sum(_).isDefined)

  /** Writes the files in which `now` is another than `before`, all of them or none. What does not
    * read back as it was meant is not written. A file comes after those that it names.
    */
  private def save(state: State, before: Whole, now: Whole): Either[BudgetRefusal, Unit] =
    def changed[A](file: BudgetFile, of: Whole => A)(write: A => String) =
      Option.when(of(now) != of(before))(file -> write(of(now)))
    val texts = Vector(
      changed(BudgetFile.Sources, _.budget.sources)(Budget.writeSources),
      changed(BudgetFile.Funds, _.budget.funds)(Budget.writeFunds),
      changed(BudgetFile.LocalRates, _.files.rates)(Rates.write),
      changed(BudgetFile.Lines, _.budget.lines)(Budget.write),
      changed(BudgetFile.LinePairs, _.files.pairs)(LinePair.write),
      changed(BudgetFile.Moves, _.files.moves)(Move.write),
      changed(BudgetFile.Categories, _.files.categories)(of =>
        Category.write(of.getOrElse(Vector.empty))
      ),
      changed(BudgetFile.Payments, _.files.choices)(PaymentChoice.write)
    ).flatten
    val written = texts.toMap
    val again = state.readWhole(file =>
      written.get(file).fold(state.content(file))(text => Right(Some(text.getBytes(UTF_8))))
    )
    for
      read <- again.left.map(problems => Unfit(notReadBack(problems)))
      _ <- Either.cond(read == now, (), Unfit("the files would not read back as they were written"))
      _ <- this.written(
        texts.map((file, text) => HeldWrite(nameOf(file.fileName), state.files(file), text))
      )
    yield ()

  private def notReadBack(problems: Vector[ReadError]): String =
    val first = problems.headOption.map { of =>
      val line = of.line.fold("")(at => s", line ${at.toString}")
      s": ${of.file}$line: ${of.message}"
    }
    s"the files would not read back${first.getOrElse("")}"

  private def written(writes: Vector[HeldWrite]): Either[BudgetRefusal, Unit] =
    HeldWrite.all(held, writes).left.map { failed =>
      val left = failed.left.map(one => bareName(one.file)).toVector
      failed.why match
        case NotSaved.NotWritten(why) => NotWritten(bareName(failed.file), why, left)
        case _ if left.isEmpty        => OtherVersion
        case _ => NotWritten(bareName(failed.file), "it was changed meanwhile", left)
    }

  /** The budget's files as they are now, each read once. */
  private def state(): State =
    val missing = Vector(Role.Programmes, Role.Directions).filterNot(project.has)
    State(
      BudgetFile.values.map(file => file -> held.held(nameOf(file.fileName))).toMap,
      held.held(ExplainedFile),
      if missing.isEmpty then project.affiliate else Right(Affiliate.Nothing),
      missing.map(role => project.inRoot(role.file)),
      project.register,
      project.expenses,
      year => held.held(ProjectFolder.readingName(year))
    )

  /** What is known of the money spent, `None` where no table was chosen or a file does not read,
    * with what each table gave.
    */
  private def spendingOf(state: State): Spent =
    val gave = reads.read(state.expenses.tables.getOrElse(Vector.empty))
    Spent(
      gave,
      state.whole.toOption
        .filter(_ => gave.nonEmpty)
        .map(of => Spending.of(gave.map(_.chosen), of.budget, of.files, project.today(now())))
    )

  private def viewsOf(state: State, budget: Budget, year: Int, spent: Spent): Vector[FundView] =
    BudgetView.of(
      budget,
      year,
      state.money(year),
      state.whole.toOption.map(_.files.moves),
      spent.spending
    )

  private def viewOf(
      state: State,
      year: Int,
      problem: ReadError => ProblemView
  ): BudgetAnswer =
    val budget = state.budget.getOrElse(Budget.Empty)
    val said = state.said.getOrElse(Vector.empty)
    val money = state.money(year)
    val whole = state.whole.getOrElse(Whole(budget, SpendingFiles.Empty))
    val files = whole.files
    val spent = spendingOf(state)
    val offered = project.tables
    val views = viewsOf(state, budget, year, spent)
    val placed = spent.spending.map(_.placed)
    val unused = placed.fold(Vector.empty)(_.unused.filter(_.isToldIn(year, budget)))
    val shown = views.map(view => view.fund.id -> view.year).toMap
    def isShown(fund: String, of: Option[Int]) = shown.get(fund).contains(of)
    BudgetAnswer(
      year,
      state.version,
      state.canSave,
      budget.funds.map(BudgetFundView.of),
      views.map { view =>
        val maybeTwice = placed.flatMap(_.maybeTwice.get(FundAt(view.fund.id, view.year)))
        FundInYearView.of(budget, view, files.moves, said, maybeTwice.getOrElse(0))
      },
      budget.sources.map(BudgetSourceView.of),
      versionOf(state.explained),
      money.map(PageMoneyView.of),
      OursView.of(state.affiliate.getOrElse(Affiliate.Nothing)),
      OurActivity.of(state.register),
      project.ownWorkbooks,
      state.problems.map(of => problem(inFolder(of))),
      ExpenseTablesView(
        state.expenses.version,
        offered.getOrElse(Vector.empty),
        Option.when(offered.isEmpty)(ExpenseTablesView.RegisterNotRead),
        project.tablesToSaveAgain,
        spent.tables.map(
          ExpenseTableView.of(_, placed, Replacing.of(spent.tables.map(_.chosen.table)))
        ),
        state.expenses.tables.left.toOption
      ),
      unused.map(UnusedView.of),
      UncountedView.of(unused),
      placed.fold(Vector.empty)(
        _.ways
          .filter(way => isShown(way.fund, way.year))
          .sortBy(way => -way.rows.most)
          .map(WrittenWayView.of)
      ),
      placed.fold(Vector.empty)(
        _.repeated.filter(of => shown.contains(of.fund)).map(RepeatedView.of)
      ),
      spent.spending.flatMap(_.all(year, budget)).map(AllSpentView.of),
      files.rates.all.map(RateView.of),
      spent.spending.fold(Vector.empty)(RateNeededView.of(_, year, budget)),
      found.get().collect { case (`year`, rate) if !hasRate(files.rates, rate) => rate }.distinct,
      files.pairs
        .filter(pair => isShown(pair.fund, pair.year))
        .map(pair =>
          LinePairView(
            pair.fund,
            pair.year,
            pair.written,
            pair.key.value,
            !Whole(budget, files).keysOf(pair.fund, pair.year).contains(pair.key.value)
          )
        ),
      PaymentSumsView.of(state.choicesVersion, year, placedOf(spent, whole)),
      placed.fold(Vector.empty)(_.joined.map(JoinedView.of)),
      CategoriesView.of(state.categoriesVersion, files),
      spent.spending.fold(Vector.empty)(_.categories(year, budget).map(CategoryTotalsView.of))
    )

  /** Whether the rates have one of the currencies and the period of `proposed`. */
  private def hasRate(rates: Rates, proposed: ProposedRateView): Boolean =
    val of = proposed.rate
    rates.all.exists(had =>
      had.period.written == of.period &&
        Set(had.currency, had.local) == Set(of.currency, of.local)
    )

  /** A problem of the budget's files with the place where its file lies. */
  private def inFolder(problem: ReadError): ReadError =
    if isOfBudget(problem.file) then
      ReadError(
        project.inRoot(nameOf(problem.file)).toString,
        problem.line,
        problem.column,
        problem.message
      )
    else problem

private[ui] object BudgetFiles:

  /** The folder of the budget in the project's. */
  val Folder: String = "budget"

  private val ExplainedFile = nameOf(BudgetExplained.FileName)

  private val NoLinks =
    "the project's links have no address of the grant request, nor of this year's report"
  private val NameNotKept =
    "the file's name begins or ends with a space, or has a tab or another character that the " +
      "budget's files do not keep: rename it"
  private val OfTotal = "the total takes a note alone: say what the lines pay for"
  private val Twice =
    "a table is given twice, or a workbook without its sheet beside another table of it"
  private val NoTotal =
    "the spreadsheet gave no total of its own, so that of the lines takes no note"
  private val NoSpreadsheet =
    "the address is not that of a Google spreadsheet; save the workbook in the project's folder"

  private def nameOf(file: String): String = s"$Folder/$file"
  private def bareName(file: String): String = file.stripPrefix(s"$Folder/")

  private def isOfBudget(file: String): Boolean =
    file == BudgetExplained.FileName || BudgetFile.values.exists(_.fileName == file)

  /** The version of a file that is not [[HeldFile.NotOpened]]; empty for that one too. */
  private def versionOf(file: HeldFile): String = file.version.getOrElse("")

  private def hasMore(file: HeldFile, known: Vector[String]): Boolean = file match
    case HeldFile.Read(bytes) => InputFile.hasMore(bytes, known)
    case _                    => false

  /** All of them, or the first that is refused. */
  private def firstOf[A](
      all: Vector[Either[BudgetRefusal, A]]
  ): Either[BudgetRefusal, Vector[A]] =
    all.collectFirst { case Left(why) => why }.toLeft(all.flatMap(_.toOption))

  /** What the eight files of a budget hold. */
  private final case class Whole(budget: Budget, files: SpendingFiles):

    def having(files: SpendingFiles): Whole = copy(files = files)

    /** The lines of a fund and year by their keys, without the total. */
    def keysOf(fund: String, year: Option[Int]): Map[String, LineKey] =
      budget.lines
        .filter(line => line.fund == fund && line.year == year && !line.isTotal)
        .map(line => line.key.value -> line.key)
        .toMap

    /** What a person chose for a `payment`, or why it cannot be. What it `had` may stay. */
    def choiceOf(
        payment: NumberedPayment,
        parts: Vector[PaymentPartAsked],
        categories: Vector[Category],
        had: Vector[PaymentChoice]
    ): Either[BudgetRefusal, PaymentChoice] =
      for
        chosen <- firstOf(
          parts.map(part =>
            putOn(part, had.flatMap(_.lines))
              .map(PaymentPart(_, part.category, part.part.getOrElse(payment.id.amount)))
          )
        )
        choice = PaymentChoice(payment, chosen)
        _ <- PaymentChoice.problem(choice, budget, categories, had).map(refusalOf).toLeft(())
      yield choice

    private def refusalOf(why: ChoiceProblem): BudgetRefusal = why match
      case ChoiceProblem.NoLine     => BudgetRefusal.NoLine
      case ChoiceProblem.NoCategory => BudgetRefusal.NoCategory
      case ChoiceProblem.NotWhole | ChoiceProblem.TooFine | ChoiceProblem.Nothing =>
        BudgetRefusal.Unfit(why.text)

    private def putOn(
        asked: PaymentPartAsked,
        had: Vector[LineAt]
    ): Either[BudgetRefusal, PutOn] =
      asked.line match
        case Some(line)                => lineOf(line, had).map(PutOn.Line(_))
        case None if asked.isOfNoGrant => Right(PutOn.NoGrant)
        case None                      => Right(PutOn.AsWritten)

    private def lineOf(asked: LineAsked, had: Vector[LineAt]): Either[BudgetRefusal, LineAt] =
      keysOf(asked.fund, asked.year)
        .get(asked.key)
        .map(LineAt(asked.fund, asked.year, _))
        .orElse(
          had.find(line =>
            line.fund == asked.fund && line.year == asked.year && line.key.value == asked.key
          )
        )
        .toRight(BudgetRefusal.NoLine)

    /** The move that a person gives, in the budget of the `year` that is shown. */
    def moveOf(asked: MoveAsked, year: Int): Either[BudgetRefusal, Move] =
      for
        fund <- budget.funds.find(_.id == asked.fund).toRight(BudgetRefusal.NoFund)
        own = Option.when(fund.byYear)(year)
        keys = keysOf(fund.id, own)
        from <- keys.get(asked.from).toRight(BudgetRefusal.NoLine)
        to <- keys.get(asked.to).toRight(BudgetRefusal.NoLine)
        amount <- Move
          .amount(asked.amount, Some(fund.currency))
          .left
          .map(why => BudgetRefusal.Unfit(why.text))
      yield Move(asked.date, fund.id, own, from, to, amount, KeptCell.line(asked.reason))

  /** What each of the chosen tables gave, and what is known of the money by them. */
  private final case class Spent(tables: Vector[TableGave], spending: Option[Spending])

  /** The files of the budget, those of the project that its lines name, and the tables chosen. */
  private final case class State(
      files: Map[BudgetFile, HeldFile],
      explained: HeldFile,
      affiliate: Checked[Affiliate],
      missing: Vector[Path],
      register: Checked[Register],
      expenses: ExpenseSettings,
      reading: Int => HeldFile
  ):

    /** One version for the eight files, empty when none is there. */
    val version: String =
      val all = BudgetFile.values.toVector.map(files)
      if all.forall(_ == HeldFile.Missing) then ""
      else KeptFile.digest(all.map(_.version.getOrElse(Closed)).mkString("\n"))

    /** That of the choices for payments alone. */
    def choicesVersion: String = versionOf(files(BudgetFile.Payments))

    def categoriesVersion: String = versionOf(files(BudgetFile.Categories))

    /** Whether nothing of the files hinders a save. */
    def canSave: Boolean = whole.isRight && withMore.isEmpty

    def content(file: BudgetFile): Checked[Option[Array[Byte]]] = files(file) match
      case HeldFile.Missing     => Right(None)
      case HeldFile.NotOpened   => Left(file.notRead)
      case HeldFile.Read(bytes) => Right(Some(bytes))

    /** The budget of the bytes that `held` gives, when what its lines may name is known. */
    def read(held: BudgetFile => Checked[Option[Array[Byte]]]): Checked[Budget] =
      (affiliate, register) match
        case (Right(ours), Right(activities)) => Budget.of(held, ours, activities)
        case _                                =>
          Left(Vector(affiliate, register).flatMap(_.left.getOrElse(Vector.empty)))

    lazy val budget: Checked[Budget] = read(content).left.map(withMissing)

    /** The budget with the files beside its lines, which are looked at only once it reads. */
    lazy val whole: Checked[Whole] = budget.flatMap(withFiles(_, content))

    /** The same of the bytes that `held` gives. */
    def readWhole(held: BudgetFile => Checked[Option[Array[Byte]]]): Checked[Whole] =
      read(held).flatMap(withFiles(_, held))

    private def withFiles(
        budget: Budget,
        held: BudgetFile => Checked[Option[Array[Byte]]]
    ): Checked[Whole] = SpendingFiles.of(held, budget).map(Whole(budget, _))

    /** The `problems`, where a line that is paired cannot be looked at for want of a file with that
      * file in the place of those of such lines.
      */
    private def withMissing(problems: Vector[ReadError]): Vector[ReadError] =
      val (pairs, others) = problems.partition(Budget.isOfPair)
      if missing.isEmpty || pairs.isEmpty then problems
      else
        missing.map(file =>
          ReadError(
            file.toString,
            None,
            None,
            s"${file.getFileName.toString} is not there, and ${BudgetFile.Lines.fileName} needs " +
              "it: it has lines that pay for programmes or a direction"
          )
        ) ++ others

    lazy val said: Checked[Vector[BudgetExplained]] = explained match
      case HeldFile.Missing     => Right(Vector.empty)
      case HeldFile.Read(bytes) => BudgetExplained.read(bytes)
      case HeldFile.NotOpened   =>
        val name = BudgetExplained.FileName
        Left(Vector(ReadError(name, None, None, s"$name cannot be read")))

    def problems: Vector[ReadError] =
      Vector(whole, said).flatMap(_.left.getOrElse(Vector.empty))

    /** The first file with columns of a person's own. */
    def withMore: Option[BudgetFile] =
      BudgetFile.values.find(file => hasMore(files(file), file.columns))

    def readable: Either[BudgetRefusal, Whole] = whole.left.map { problems =>
      val first = problems.headOption.map(of => Path.of(of.file))
      val file = first.flatMap(of => Option(of.getFileName)).fold(Folder)(_.toString)
      if first.exists(missing.contains) then BudgetRefusal.NotThere(file)
      else BudgetRefusal.Unread(file)
    }

    /** The budget, when nothing of its files would be lost by a save. */
    def changeable: Either[BudgetRefusal, Whole] =
      for
        whole <- readable
        _ <- withMore.map(of => BudgetRefusal.WouldLose(of.fileName)).toLeft(())
      yield whole

    /** The same, when the save is asked for against the version `asked`. */
    def writable(asked: String): Either[BudgetRefusal, Whole] =
      Either.cond(asked == version, (), BudgetRefusal.OtherVersion).flatMap(_ => changeable)

    /** Whether the project has what a line is said to be of. */
    def ours(asked: BudgetLineRequest): Either[BudgetRefusal, Unit] =
      val known = affiliate.getOrElse(Affiliate.Nothing)
      val isOurs = asked.of match
        case LineOf.Programmes(ids) => ids.forall(known.programmes.map(_.id).contains)
        case LineOf.Direction(id)   => known.directions.exists(_.id == id)
        case LineOf.Nothing         => true
      val activities = register.fold(_ => Vector.empty, _.activities.map(_.id))
      for
        _ <- missing.headOption
          .filterNot(_ => asked.of == LineOf.Nothing)
          .map(file =>
            BudgetRefusal.Unfit(
              s"the project has no ${file.getFileName.toString}, by which a line is paired"
            )
          )
          .toLeft(())
        _ <- Either.cond(
          isOurs,
          (),
          BudgetRefusal.Unfit("the project has no such programme or direction")
        )
        _ <- Either.cond(
          asked.activity.forall(activities.contains),
          (),
          BudgetRefusal.Unfit("the register has no such activity")
        )
      yield ()

    /** What the page of the published report of `year` told when it was read. */
    def money(year: Int): Option[PublishedMoney] =
      reading(year).text.flatMap(ReadingFile.read).filter(_.year == year).flatMap(_.money)

  /** In place of the version of a file that is not opened. */
  private val Closed = "closed"
