package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Affiliate, Checked, InputFile, Register}
import ua.org.wikimedia.mediawiki4s.cache.KeptFile
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** Asks for pages and spreadsheets, for as long as `use` takes. An interrupt of its thread ends it.
  */
trait AskPublished:
  def apply[A](use: PublishedSource => A): A

/** Why something of the budget was not done. No case holds a path, a line's name or a sum. */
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

  /** A file of the budget was changed since it was read. */
  case OtherVersion

  /** The `file` does not read, or is not opened. */
  case Unread(file: String)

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
  * in `budget`: the three of [[BudgetFile]] and `explained.tsv`. A count reads none of them.
  * Nothing of a line or a sum is told anywhere but in the answers of this class.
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
      budget <- state.writable(reading.version)
      fund <- (reading.into, asked.fund) match
        case (Some(fund), None)  => Right(fund)
        case (None, Some(typed)) => newFund(reading, typed, budget.funds)
        case (Some(_), Some(_))  => Left(Unfit("the workbook is for a fund that is there"))
        case (None, None)        => Left(Unfit("the workbook is for a new fund: say which"))
      _ <- reading.merged(budget, fund) match
        case (changed, _) => save(state, budget, changed)
    yield
      waiting.set(None)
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
      budget <- state.writable(asked.version)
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
      _ <- save(state, budget, budget.copy(lines = budget.lines.updated(at, changed)))
    yield ()
  }

  /** Puts other funds in place of the project's. */
  def setFunds(asked: BudgetFundsRequest): Either[BudgetRefusal, Unit] = changing {
    val state = this.state()
    for
      budget <- state.writable(asked.version)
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
      _ <- fits(budget.lines, budget.funds, funds)
      _ <- save(state, budget, budget.copy(funds = funds))
    yield ()
  }

  /** Explains findings, or takes that back: all of them, or none when one is not found. */
  def explain(asked: BudgetExplainRequest): Either[BudgetRefusal, Unit] = changing {
    val state = this.state()
    val findings = state.budget
      .fold(_ => Vector.empty, BudgetView.of(_, asked.year, state.money(asked.year)))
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
    state().changeable.flatMap(budget =>
      id.fold(Right(None))(of => budget.funds.find(_.id == of).map(Some(_)).toRight(NoFund))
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
      budget <- state.readable
      fund <- fundOf(asked.fund)
    yield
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
            reading.merged(budget, into) match
              case (_, merged) =>
                withChanges(bare, merged).copy(
                  read = Some(reading.id),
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

  /** Whether the `lines` can stand as they are when `now` are the funds. */
  private def fits(
      lines: Vector[Line],
      before: Vector[Fund],
      now: Vector[Fund]
  ): Either[BudgetRefusal, Unit] =
    val problems = for
      old <- before
      own = lines.filter(_.fund == old.id)
      if own.nonEmpty
      why <- now.find(_.id == old.id) match
        case None => Some("a fund that has lines cannot be taken away")
        case Some(of) if of.byYear != old.byYear =>
          Some("a fund that has lines stays by year, or not by year, as it is")
        case Some(of) if of.currency != old.currency && own.exists(hasSum) =>
          Some("the currency of a fund that has sums cannot be another")
        case Some(of) if !own.flatMap(_.year).forall(of.hasDayIn) =>
          Some("the fund has lines of a year in which it would have no day")
        case _ => None
    yield Unfit(why)
    problems.headOption.toLeft(())

  private def hasSum(line: Line): Boolean = Fills.values.exists(line.sum(_).isDefined)

  /** Writes the files in which `now` is another than `before`, all of them or none. What does not
    * read back as it was meant is not written. The lines are last, as they name the others.
    */
  private def save(state: State, before: Budget, now: Budget): Either[BudgetRefusal, Unit] =
    val texts = Vector(
      Option.when(now.sources != before.sources)(
        BudgetFile.Sources -> Budget.writeSources(now.sources)
      ),
      Option.when(now.funds != before.funds)(BudgetFile.Funds -> Budget.writeFunds(now.funds)),
      Option.when(now.lines != before.lines)(BudgetFile.Lines -> Budget.write(now.lines))
    ).flatten
    val written = texts.toMap
    val again = state.read(file =>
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
      year => held.held(ProjectFolder.readingName(year))
    )

  private def viewOf(
      state: State,
      year: Int,
      problem: ReadError => ProblemView
  ): BudgetAnswer =
    val budget = state.budget.getOrElse(Budget.Empty)
    val said = state.said.getOrElse(Vector.empty)
    val money = state.money(year)
    BudgetAnswer(
      year,
      state.version,
      state.budget.isRight && state.withMore.isEmpty,
      budget.funds.map(BudgetFundView.of),
      BudgetView.of(budget, year, money).map(FundInYearView.of(budget, _, said)),
      budget.sources.map(BudgetSourceView.of),
      versionOf(state.explained),
      money.map(PageMoneyView.of),
      OursView.of(state.affiliate.getOrElse(Affiliate.Nothing)),
      OurActivity.of(state.register),
      project.ownWorkbooks,
      state.problems.map(of => problem(inFolder(of)))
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

  /** The files of the budget, and those of the project that its lines name. */
  private final case class State(
      files: Map[BudgetFile, HeldFile],
      explained: HeldFile,
      affiliate: Checked[Affiliate],
      missing: Vector[Path],
      register: Checked[Register],
      reading: Int => HeldFile
  ):

    /** One version for the three files, empty when none is there. */
    val version: String =
      val all = BudgetFile.values.toVector.map(files)
      if all.forall(_ == HeldFile.Missing) then ""
      else KeptFile.digest(all.map(_.version.getOrElse(Closed)).mkString("\n"))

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
      Vector(budget, said).flatMap(_.left.getOrElse(Vector.empty))

    /** The first file with columns of a person's own. */
    def withMore: Option[BudgetFile] =
      BudgetFile.values.find(file => hasMore(files(file), file.columns))

    def readable: Either[BudgetRefusal, Budget] = budget.left.map { problems =>
      val first = problems.headOption.map(of => Path.of(of.file))
      val file = first.flatMap(of => Option(of.getFileName)).fold(Folder)(_.toString)
      if first.exists(missing.contains) then BudgetRefusal.NotThere(file)
      else BudgetRefusal.Unread(file)
    }

    /** The budget, when nothing of its files would be lost by a save. */
    def changeable: Either[BudgetRefusal, Budget] =
      for
        budget <- readable
        _ <- withMore.map(of => BudgetRefusal.WouldLose(of.fileName)).toLeft(())
      yield budget

    /** The same, when the save is asked for against the version `asked`. */
    def writable(asked: String): Either[BudgetRefusal, Budget] =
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
