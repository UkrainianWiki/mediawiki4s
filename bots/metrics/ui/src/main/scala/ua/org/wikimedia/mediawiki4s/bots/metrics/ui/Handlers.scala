package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.file.Path
import java.time.Instant
import java.util.Locale

import scala.jdk.CollectionConverters.*

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.PaymentId
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.InputFile
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.{Labels, Report}
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{Engine, Options}
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget.{
  BudgetAnswer,
  BudgetFiles,
  BudgetRefusal,
  BudgetRequests,
  PaidSumsView
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.run.{HeldSave, PartView, Workspace}
import ua.org.wikimedia.mediawiki4s.bots.ui.{Method, Request, Response, Routes}
import ua.org.wikimedia.mediawiki4s.tables.ReadError
import upickle.default.Writer

import Api.given

/** The routes of the API, all under `api`; what none of them matches is asked of `assets`. A route
  * answers a method that it does not take with 405. A request that changes something must be
  * `application/json`, so that no form of another site can send it. Every answer of the API is JSON
  * but a report's file, which is plain text; a refusal is a [[Refusal]] that holds no path. Only
  * `GET api/names/{file}`, `GET api/reports/{year}/people/{activity}`,
  * `GET api/runs/current/people/{activity}` and the three requests of
  * `api/reports/{year}/decisions` (`GET`, `PUT` and `POST …/restore`) name accounts, and a refusal
  * of theirs names none; how many decisions wait is told without them by
  * `GET api/reports/{year}/undecided`. The requests of `api/reports/{year}/published`, of any year
  * of four digits, name programmes and never an account. The lines and sums of the budget are told
  * by the requests under `api/budget` alone.
  *
  * @param cannotCount
  *   why no count can be started, when none can
  * @param fromFolder
  *   whether the counts read the edit history files from a folder of dumps
  * @param now
  *   the time, for the current year
  * @param published
  *   the published reports
  * @param budget
  *   the budget
  */
final class Handlers(
    project: ProjectFolder,
    workspace: Workspace,
    cannotCount: Option[String],
    fromFolder: Boolean,
    now: () => Instant,
    assets: Assets,
    published: PublishedFiles,
    budget: BudgetFiles
) extends Routes:
  import Handlers.*

  def apply(request: Request): Response =
    val found = routes(request.path)
    if found.nonEmpty then
      found
        .find(_.method == request.method)
        .fold(notAllowed(found.map(_.method)))(_.answer(request))
    else
      assets.file(request.path) match
        case Some(file) if request.method == Method.Get => file
        case Some(_)                                    => notAllowed(Vector(Method.Get))
        case None => refused(NotFound, "there is nothing at this address")

  def allowed(path: Vector[String]): Vector[Method] =
    val found = routes(path).map(_.method)
    if found.nonEmpty then found else assets.file(path).map(_ => Method.Get).toVector

  /** `error` as the page shows it: the role of its file, its name as [[ProblemView]] has it, and
    * the page's words where the engine's are for the command line. `out` is the folder of the
    * year's report.
    */
  private[ui] def problem(error: ReadError, out: Path): ProblemView =
    val file = Path.of(error.file)
    val bare = Option(file.getFileName).fold("")(_.toString)
    val inReport = file.toAbsolutePath.startsWith(out)
    val inBudget = Option(file.getParent).contains(project.inRoot(BudgetFiles.Folder))
    def inFolder =
      if inReport then ProblemView.Report
      else if inBudget then ProblemView.Budget
      else ProblemView.Other
    val (role, name) = project
      .roleOf(file)
      .map(role => role.id -> bare)
      .orElse(
        Option.when(file == project.inRoot(bare) && PublishedFiles.isTable(bare))(
          ProblemView.Published -> bare
        )
      )
      .orElse(project.accountsName(file).map(ProblemView.Names -> _))
      .getOrElse(inFolder -> bare)
    val message = error.message match
      case Engine.WouldWriteOver => ProblemView.WouldWriteOver
      case Engine.WouldLose      => ProblemView.WouldLose
      case other                 => other
    // The project's folder needs no telling, and the report's own folder lies there.
    val folder = Option
      .when(role == ProblemView.Report)(out.getParent.relativize(file.toAbsolutePath).getParent)
      .flatMap(Option(_))
      .map(_.iterator.asScala.mkString("/"))
      .orElse(Option.when(role == ProblemView.Budget)(BudgetFiles.Folder))
    ProblemView(role, name, folder, error.line, error.column, message)

  private def route(path: Vector[String]): Option[Route] =
    path match
      case Vector("api", "project")             => Some(Route(Method.Get, _ => answered(Ok, view)))
      case Vector("api", "project", "settings") => Some(Route(Method.Put, save))
      case Vector("api", "documents", role)     => Some(Route(Method.Get, _ => document(role)))
      case Vector("api", "names", file)         => Some(Route(Method.Get, _ => names(file)))
      case Vector("api", "check")               => Some(Route(Method.Post, check))
      case Vector("api", "runs")                => Some(Route(Method.Post, start))
      case Vector("api", "runs", "current")     =>
        Some(Route(Method.Get, _ => answered(Ok, workspace.view)))
      case Vector("api", "runs", "current", "stop") => Some(Route(Method.Post, stop))
      case Vector("api", "runs", "current", "skip") =>
        Some(Route(Method.Post, ofActivity(workspace.skip)))
      case Vector("api", "runs", "current", "later") =>
        Some(Route(Method.Post, ofActivity(workspace.later)))
      case Vector("api", "runs", "current", "continue") =>
        Some(Route(Method.Post, ofActivity(workspace.resume)))
      case Vector("api", "runs", "current", "finish") => Some(Route(Method.Post, finish))
      case Vector("api", "runs", "current", "report") => Some(Route(Method.Get, _ => held))
      case Vector("api", "runs", "current", "live")   => Some(Route(Method.Get, _ => live))
      case Vector("api", "runs", "current", "people", activity) =>
        Some(Route(Method.Get, _ => peopleSoFar(activity)))
      case Vector("api", "runs", "current", "report", "save") =>
        Some(Route(Method.Post, saveHeld))
      case Vector("api", "reports", year) => Some(Route(Method.Get, _ => report(year)))
      case Vector("api", "reports", year, "files", name) =>
        Some(Route(Method.Get, _ => reportFile(year, name)))
      case Vector("api", "reports", year, "people", activity) =>
        Some(Route(Method.Get, _ => people(year, activity)))
      case Vector("api", "reports", year, "undecided") =>
        Some(Route(Method.Get, _ => undecided(year)))
      case _ => None

  /** The routes of an address, one for each method it takes. */
  private def routes(path: Vector[String]): Vector[Route] =
    path match
      case Vector("api", "reports", year, "decisions") =>
        Vector(Route(Method.Get, _ => decisions(year)), Route(Method.Put, decide(year)))
      case Vector("api", "reports", year, "decisions", "restore") =>
        Vector(Route(Method.Post, restore(year)))
      case Vector("api", "reports", InputFile.FourDigits(year), "published", rest*) =>
        publishedRoute(year.toInt, rest.toVector).toVector
      case Vector("api", "budget", rest*) => budgetRoute(rest.toVector).toVector
      case _                              => route(path).toVector

  /** The route of an address under that of what was published in a year. */
  private def publishedRoute(year: Int, path: Vector[String]): Option[Route] =
    /** A request by which something changes, answered with what there is then. */
    def saving[A](method: Method, read: Vector[Byte] => Option[A])(
        act: A => Either[PublishedRefusal, Unit]
    ): Option[Route] = Some(
      Route(
        method,
        changing(_)(read)(asked => act(asked).fold(notDone, _ => answered(Ok, publishedView(year))))
      )
    )
    path match
      case Vector()       => Some(Route(Method.Get, _ => answered(Ok, publishedView(year))))
      case Vector("read") =>
        Some(
          Route(
            Method.Post,
            changing(_)(Api.nothingAsked)(_ => published.read(year).fold(notDone, answered(Ok, _)))
          )
        )
      case Vector("keep") =>
        Some(
          Route(
            Method.Post,
            changing(_)(Api.readAsked)(read =>
              published
                .keep(year, read)
                .fold(notDone, dropped => answered(Ok, KeptView(dropped, publishedView(year))))
            )
          )
        )
      case Vector("names")      => saving(Method.Put, Api.pairRequest)(published.pair(year, _))
      case Vector("directions") =>
        saving(Method.Put, Api.directionPairRequest)(published.pairDirection(year, _))
      case Vector("explained") =>
        saving(Method.Put, Api.explainRequest)(published.explain(year, _))
      case Vector("workbook") => saving(Method.Put, Api.workbookAsked)(published.choose(year, _))
      case _                  => None

  /** The route of an address under that of the budget. */
  private def budgetRoute(path: Vector[String]): Option[Route] =
    /** A request by which the files change, answered with the budget in the year that `act` gives.
      * It waits for no count: while one runs it is refused.
      */
    def saving[A](method: Method, read: Vector[Byte] => Option[A])(
        act: A => Either[BudgetRefusal, Int]
    ): Option[Route] = Some(
      Route(
        method,
        changing(_)(read)(asked =>
          workspace
            .saving(act(asked).fold(notDone, year => answered(Ok, budgetView(year))))
            .getOrElse(refused(Conflict, Busy))
        )
      )
    )
    path match
      case Vector(InputFile.FourDigits(year)) =>
        Some(Route(Method.Get, _ => answered(Ok, budgetView(year.toInt))))
      case Vector("read") =>
        Some(
          Route(
            Method.Post,
            changing(_)(BudgetRequests.read)(budget.read(_).fold(notDone, answered(Ok, _)))
          )
        )
      case Vector("offered") =>
        Some(
          Route(
            Method.Post,
            changing(_)(BudgetRequests.yearAsked)(budget.offered(_).fold(notDone, answered(Ok, _)))
          )
        )
      case Vector("keep")             => saving(Method.Post, BudgetRequests.keep)(budget.keep)
      case Vector("lines", fund, key) =>
        saving(Method.Put, BudgetRequests.line)(asked =>
          budget.setLine(fund, key, asked).map(_ => asked.year)
        )
      case Vector("funds") =>
        saving(Method.Put, BudgetRequests.funds)(asked =>
          budget.setFunds(asked).map(_ => asked.year)
        )
      case Vector("explained") =>
        saving(Method.Put, BudgetRequests.explain)(asked =>
          budget.explain(asked).map(_ => asked.year)
        )
      case Vector("expenses", "headings") =>
        Some(
          Route(
            Method.Post,
            changing(_)(BudgetRequests.headings)(
              budget.headings(_).fold(notDone, answered(Ok, _))
            )
          )
        )
      case Vector("expenses") =>
        saving(Method.Put, BudgetRequests.tables)(asked =>
          budget.setTables(asked).map(_ => asked.year)
        )
      case Vector("expense-lines") =>
        saving(Method.Put, BudgetRequests.pairs)(asked =>
          budget.setPairs(asked).map(_ => asked.year)
        )
      case Vector("rates") =>
        saving(Method.Put, BudgetRequests.rates)(asked =>
          budget.setRates(asked).map(_ => asked.year)
        )
      case Vector("payments", InputFile.FourDigits(year)) =>
        Some(
          Route(
            Method.Get,
            _ => answered(Ok, budget.payments(year.toInt, problem(_, project.out(year.toInt))))
          )
        )
      case Vector("payments") =>
        saving(Method.Put, BudgetRequests.payments)(asked =>
          budget.setPayments(asked).map(_ => asked.year)
        )
      case Vector("categories") =>
        saving(Method.Put, BudgetRequests.categories)(asked =>
          budget.setCategories(asked).map(_ => asked.year)
        )
      case Vector("payments", "sums") =>
        Some(
          Route(
            Method.Post,
            changing(_)(BudgetRequests.paymentsToSum)(asked => answered(Ok, PaidSumsView.of(asked)))
          )
        )
      case Vector("moves") =>
        saving(Method.Post, BudgetRequests.move)(asked =>
          budget.addMove(asked).map(_ => asked.year)
        )
      case Vector("moves", "tried") =>
        Some(
          Route(
            Method.Post,
            changing(_)(BudgetRequests.move)(budget.tryMove(_).fold(notDone, answered(Ok, _)))
          )
        )
      case Vector("moves", "remove") =>
        saving(Method.Post, BudgetRequests.removal)(asked =>
          budget.removeMove(asked).map(_ => asked.year)
        )
      case _ => None

  private def budgetView(year: Int): BudgetAnswer =
    budget.view(year, problem(_, project.out(year)))

  private def publishedView(year: Int): PublishedView =
    published.view(year, problem(_, project.out(year)))

  private def view: ProjectView =
    ProjectView(
      project.name,
      project.settings,
      Labels.Languages,
      Role.values.toVector.map(role => FileView(role.id, role.file, project.has(role))),
      project.yearsOffered(now()),
      project.reports,
      cannotCount,
      project.settingsProblem,
      fromFolder
    )

  private def save(request: Request): Response =
    changing(request)(Api.settings) { settings =>
      workspace.saving(project.save(settings)) match
        case None            => refused(Conflict, Busy)
        case Some(Left(why)) => refused(Unprocessable, why)
        case Some(Right(())) => answered(Ok, view)
    }

  private def document(id: String): Response =
    val found = for
      role <- Role.values.find(_.id == id)
      table <- project.table(role)
    yield DocumentView(role.id, role.file, table.columns, table.rows)
    found.fold(refused(NotFound, "there is no such table, or it cannot be read"))(answered(Ok, _))

  private def names(file: String): Response =
    project.names(file) match
      case NamesFile.Found(text) => answered(Ok, NamesView(file, text))
      case NamesFile.Elsewhere   =>
        refused(Forbidden, "the file is not inside the project's folder, so it is not opened")
      case NamesFile.ByWholePath =>
        refused(
          Forbidden,
          "the register names the file by a whole path: name it by a path relative to the " +
            "project's folder"
        )
      case NamesFile.Missing =>
        refused(NotFound, "there is no such list of names, or it cannot be read")

  private def report(year: String): Response =
    yearOf(year).flatMap(project.yearReport).fold(refused(NotFound, NoReport)) { of =>
      answered(Ok, ReportView.of(of.data, of.changed, of.files, of.newer))
    }

  private def reportFile(year: String, name: String): Response =
    yearOf(year)
      .flatMap(project.reportFile(_, name))
      .fold(refused(NotFound, "the report has no such file to open"))(bytes =>
        Response.asset(TextType, bytes.toArray)
      )

  /** Whom the saved report has. */
  private def people(year: String, activity: String): Response =
    yearOf(year)
      .flatMap(project.people(_, activity))
      .fold(refused(NotFound, "there is no table of the report's people, or it cannot be read"))(
        named(activity, _)
      )

  /** Whom the count that runs has. */
  private def peopleSoFar(activity: String): Response =
    workspace
      .people(activity)
      .fold(refused(NotFound, "the count has no such activity yet"))(named(activity, _))

  private def named(activity: String, people: Vector[Report.Person]): Response =
    val views = people.map(person => PersonView(person.account, person.as.id))
    answered(Ok, PeopleView(activity, views))

  private def decisions(year: String): Response =
    folderOf(year).fold(refused(NotFound, NoReport))(of =>
      answered(Ok, decisionsView(of, project.decisions(of)))
    )

  /** The page asks for it with every year it shows, one without a report too. */
  private def undecided(year: String): Response =
    val table = folderOf(year).flatMap(project.decisions)
    answered(Ok, UndecidedView(table.flatMap(_.content.toOption).map(CardView.undecided)))

  private def decide(year: String)(request: Request): Response =
    changing(request)(Api.decisionRequest)(asked => saving(year)(project.decide(_, asked)))

  private def restore(year: String)(request: Request): Response =
    changing(request)(Api.nothingAsked)(_ => saving(year)(project.restore))

  /** The table that `act` leaves of the year's decisions, or why it did nothing. */
  private def saving(year: String)(act: Int => Either[NotSaved, DecisionsTable]): Response =
    // The view is made within it too, so that no count begins to write the table meanwhile.
    workspace
      .saving(
        folderOf(year).fold(refused(NotFound, NoReport))(of =>
          act(of).fold(notSaved, table => answered(Ok, decisionsView(of, Some(table))))
        )
      )
      .getOrElse(refused(Conflict, Busy))

  private def decisionsView(year: Int, table: Option[DecisionsTable]): DecisionsView =
    val file = table.flatMap(_.content.toOption)
    val cards = file.fold(Vector.empty)(CardView.of(_, project.about(year)))
    val problems = table.flatMap(_.content.left.toOption).getOrElse(Vector.empty)
    DecisionsView(
      table.fold("")(_.version),
      cards,
      file.fold(0)(CardView.undecided),
      project.decidedSince(year),
      file.exists(_.hasMore),
      project.compares(year),
      project.keptAside(year),
      problems.map(problem(_, project.out(year)))
    )

  /** The year that a part of an address names, when it has a folder for its report. */
  private def folderOf(part: String): Option[Int] =
    project.reportFolders.find(_.toString == part)

  /** The year that a part of an address names, when it has a report. */
  private def yearOf(part: String): Option[Int] = project.reports.find(_.toString == part)

  /** The problems of a year's files. Any year is taken: the engine says what is wrong with one. */
  private def check(request: Request): Response =
    changing(request)(Api.checkRequest) { asked =>
      // A check asks no wiki, so how a count would use answers and history files says nothing.
      project.options(asked.year, keep = false, history = true, None) match
        case Left(why)      => refused(Unprocessable, why)
        case Right(options) => answered(Ok, checked(options))
    }

  private def checked(options: Options): CheckView =
    val problems = Engine.check(options).map(problem(_, options.out))
    val notUsed =
      project.notUsed.map(of => NotUsedView(of.files.map(_.file), of.missing.map(_.file)))
    CheckView(problems, project.keptAside(options.year), notUsed, project.targetYears)

  private def start(request: Request): Response =
    changing(request)(Api.runRequest) { asked =>
      startable(asked) match
        case Left(why)      => refused(Unprocessable, why)
        case Right(options) =>
          if workspace.start(options) then answered(Accepted, workspace.view)
          else refused(Conflict, Busy)
    }

  /** What the count asked for is given, or why it cannot start. */
  private def startable(asked: RunRequest): Either[String, Options] =
    for
      _ <- cannotCount.toLeft(())
      _ <- Either.cond(
        project.yearsOffered(now()).contains(asked.year),
        (),
        s"the project has no year ${asked.year.toString} to count"
      )
      options <- project.options(asked.year, asked.keep, asked.history, asked.targetsOf)
    yield options

  /** A stop takes no body. */
  private def stop(request: Request): Response =
    changing(request)(_ => Some(())) { _ =>
      if workspace.stop() then answered(Ok, workspace.view)
      else refused(Conflict, "no count runs, or its report is being written")
    }

  /** Says something of the activity that the body names. Its id is no part of the address, as one
    * may be any text.
    */
  private def ofActivity(act: String => Boolean)(request: Request): Response =
    changing(request)(Api.activityAsked) { id =>
      if act(id) then answered(Ok, workspace.view)
      else refused(Conflict, "the activity is counted, or its lists are read, or no count runs")
    }

  private def finish(request: Request): Response =
    changing(request)(Api.nothingAsked) { _ =>
      if workspace.finish() then answered(Ok, workspace.view)
      else refused(Conflict, "no count runs, or it has nothing left to skip")
    }

  /** The report that waits to be saved, beside how much the year's has now. */
  private def held: Response =
    workspace.held.fold(refused(NotFound, NoneHeld)) { data =>
      val existing = yearOf(data.year.toString).flatMap(project.yearReport).flatMap(_.data)
      val changed = project.changedSince(data.year, data)
      val report = ReportView.inMemory(data, changed)
      answered(Ok, HeldReportView(report, existing.map(PartView.of)))
    }

  /** The report of what the count that runs has so far. */
  private def live: Response =
    workspace.live.fold(refused(NotFound, "there is no report of a count that runs"))(of =>
      answered(Ok, LiveReportView(of.number, ReportView.inMemory(of.data, Vector.empty)))
    )

  private def saveHeld(request: Request): Response =
    changing(request)(Api.nothingAsked) { _ =>
      workspace.saveHeld() match
        case HeldSave.Saved      => answered(Ok, workspace.view)
        case HeldSave.NoneHeld   => refused(NotFound, NoneHeld)
        case HeldSave.Busy       => refused(Conflict, Busy)
        case HeldSave.NotWritten =>
          refused(Unprocessable, "the report cannot be written, and is still held")
    }

  /** What `act` answers to the body that `read` takes of a changing request. */
  private def changing[A](request: Request)(read: Vector[Byte] => Option[A])(
      act: A => Response
  ): Response =
    if !isJson(request.contentType) then refused(UnsupportedType, s"the request must be $JsonType")
    else
      read(request.body).fold(refused(BadRequest, "the request's body is not what is asked"))(act)

object Handlers:

  private val Ok = 200
  private val Accepted = 202
  private val BadRequest = 400
  private val Forbidden = 403
  private val NotFound = 404
  private val MethodNotAllowed = 405
  private val Conflict = 409
  private val PreconditionFailed = 412
  private val UnsupportedType = 415
  private val Unprocessable = 422

  private val JsonType = "application/json"
  private val TextType = "text/plain; charset=utf-8"
  private val NoReport = "there is no report of this year"
  private val NoneHeld = "no report waits to be saved"
  private val Busy = "a count is running, or something is being saved"
  private val ServerEnds = "the page's server ends"

  /** So many payments are named at most where some are refused. */
  private val NamedPayments = 5

  /** A route of the API: the one method it takes, and its answer. */
  private final case class Route(method: Method, answer: Request => Response)

  private def answered[A: Writer](status: Int, view: A): Response =
    Response.json(status, Api.text(view))

  private def refused(status: Int, why: String): Response = answered(status, Refusal(why))

  private def notAllowed(methods: Vector[Method]): Response =
    val words = methods.map(_.wire)
    refused(MethodNotAllowed, s"this address takes only ${words.mkString(" and ")}")
      .copy(headers = Vector("Allow" -> words.mkString(", ")))

  /** Why nothing was saved. None of the texts holds a name or a reason. */
  private def notSaved(why: NotSaved): Response = why match
    case NotSaved.NoTable      => refused(NotFound, "the report has no table of differences")
    case NotSaved.OtherVersion =>
      refused(
        PreconditionFailed,
        "the table of differences was changed since it was opened, or is gone: nothing was saved"
      )
    case NotSaved.NoCard =>
      refused(NotFound, "the table has nothing on this account for this activity and rule")
    case NotSaved.Unread  => refused(Unprocessable, "the table of differences cannot be read")
    case NotSaved.OnNamed =>
      refused(
        Unprocessable,
        "there is no decision on an editor whom the register names: take the name off the list"
      )
    case NotSaved.WouldLose =>
      refused(
        Unprocessable,
        "nothing was saved, as the table holds something that would be lost if the page wrote it " +
          "again: an activity's id in it may start with #"
      )
    case NotSaved.IsThere  => refused(Conflict, "there is a table of differences already")
    case NotSaved.NoneKept => refused(NotFound, "no table of an earlier count was kept aside")
    case NotSaved.NotWritten(error) =>
      refused(Unprocessable, s"the table of differences cannot be written: $error")

  /** Why nothing of the published report was read or saved. */
  private def notDone(why: PublishedRefusal): Response = refused(statusOf(why), told(why))

  private def statusOf(why: PublishedRefusal): Int = why match
    case PublishedRefusal.Busy | PublishedRefusal.Ending => Conflict
    case PublishedRefusal.OtherVersion(_)                => PreconditionFailed
    case PublishedRefusal.NoReading | PublishedRefusal.NoName | PublishedRefusal.NoFinding |
        PublishedRefusal.NoWorkbook =>
      NotFound
    // `PairsGone` too, whatever came first: its text has the names to be paired again.
    case _ => Unprocessable

  private def told(why: PublishedRefusal): String = why match
    case PublishedRefusal.Busy            => "the published report is being read already"
    case PublishedRefusal.Ending          => ServerEnds
    case PublishedRefusal.CannotRead(why) =>
      s"the published report cannot be read: ${cannotRead(why)}"
    case PublishedRefusal.NoReading          => "no such reading waits to be kept"
    case PublishedRefusal.OtherVersion(file) =>
      s"$file was changed since it was read, or is gone: nothing was saved"
    case PublishedRefusal.Unread(file)    => unread(file)
    case PublishedRefusal.WouldLose(file) => wouldLose(file)
    case PublishedRefusal.NoName          => "the published report has no such name"
    case PublishedRefusal.NotOurs         => "the project has no such programme or direction"
    case PublishedRefusal.NoFinding       =>
      "nothing is found any more of this with these figures"
    case PublishedRefusal.NoWorkbook              => "the project's folder has no such .xlsx file"
    case PublishedRefusal.NotWritten(why)         => why
    case PublishedRefusal.PairsGone(first, names) =>
      val gone = names.directions ++ names.programmes.map(_.name)
      s"the reading was not kept (${told(first)}), but these pairs were taken from " +
        s"${PublishedFiles.NamesFile} before and could not be put back, so pair them again: " +
        gone.mkString(", ")

  /** Why nothing of the budget was read or saved. */
  private def notDone(why: BudgetRefusal): Response = refused(statusOf(why), told(why))

  private def statusOf(why: BudgetRefusal): Int = why match
    case BudgetRefusal.Busy | BudgetRefusal.Ending | BudgetRefusal.NoReading |
        BudgetRefusal.NoFund | BudgetRefusal.NoLine | BudgetRefusal.NoFinding |
        BudgetRefusal.NoMove | BudgetRefusal.NoPayment | BudgetRefusal.NoCategory |
        BudgetRefusal.CategoryInUse(_) =>
      Conflict
    case BudgetRefusal.OfPayments(of, _)                        => statusOf(of)
    case BudgetRefusal.OtherVersion | BudgetRefusal.OtherTables => PreconditionFailed
    case BudgetRefusal.NoWorkbook | BudgetRefusal.NoTable       => NotFound
    case _                                                      => Unprocessable

  /** Payments by day and sum alone, a few of them. */
  private def named(payments: Vector[PaymentId]): String =
    val first = payments
      .take(NamedPayments)
      .map(of => s"${of.day.toString}, ${of.amount.bigDecimal.toPlainString} ${of.currency}")
      .mkString("; ")
    val more = payments.size - NamedPayments
    if more > 0 then s"$first and $more more" else first

  private def told(why: BudgetRefusal): String = why match
    case BudgetRefusal.OfPayments(of, payments) => s"${named(payments)}: ${told(of)}"
    case BudgetRefusal.Busy                     => "a workbook is being read already"
    case BudgetRefusal.Ending                   => ServerEnds
    case BudgetRefusal.NoReading    => "no such reading waits to be kept: read the workbook again"
    case BudgetRefusal.NoFund       => "the budget has no such fund any more"
    case BudgetRefusal.NoLine       => "the budget has no such line any more in this year"
    case BudgetRefusal.NoFinding    => "nothing is found any more of this with these sums"
    case BudgetRefusal.OtherVersion =>
      "the budget's files were changed since they were read: nothing was saved"
    case BudgetRefusal.NoMove    => "the file has no such move any more at this place"
    case BudgetRefusal.NoPayment =>
      "a payment is in no table of expenses any more, or there are more or fewer like it: " +
        "nothing was saved"
    case BudgetRefusal.NoCategory              => "the project has no such category any more"
    case BudgetRefusal.CategoryInUse(payments) =>
      s"a category that is to go has payments ($payments), which was not said: nothing was saved"
    case BudgetRefusal.OtherTables =>
      "the tables of expenses were chosen otherwise since they were read: nothing was saved"
    case BudgetRefusal.NoTable =>
      "the project's folder has no such .tsv, .csv or .xlsx file that can be a table of expenses"
    case BudgetRefusal.Unread(file)   => unread(file)
    case BudgetRefusal.NotThere(file) =>
      s"$file is not there, and the budget's lines need it: put it back first"
    case BudgetRefusal.WouldLose(file) => wouldLose(file)
    case BudgetRefusal.NoWorkbook => "the project's folder has no such .xlsx file, or it is a link"
    case BudgetRefusal.Unfit(why) => why
    case BudgetRefusal.NotWritten(file, why, left) =>
      val rest = if left.isEmpty then "nothing was saved"
      else s"these files were written before and could not be put back: ${left.mkString(", ")}"
      s"$file cannot be written: $why; $rest"

  private def unread(file: String): String =
    s"$file cannot be read, so nothing was saved: correct it first"

  private def wouldLose(file: String): String =
    s"$file has columns of its own, which would be lost: nothing was saved"

  private def cannotRead(why: String): String = why match
    case PublishedView.NoAddress    => "the project's links have no address of it"
    case PublishedView.NotWikimedia => "its address is no page of a Wikimedia wiki"
    case _                          => PublishedView.NoContactText

  /** Whether the media type of a `Content-Type`, its parameters left out, is JSON's. */
  private def isJson(contentType: Option[String]): Boolean =
    contentType.exists(_.takeWhile(_ != ';').trim.toLowerCase(Locale.ROOT) == JsonType)
