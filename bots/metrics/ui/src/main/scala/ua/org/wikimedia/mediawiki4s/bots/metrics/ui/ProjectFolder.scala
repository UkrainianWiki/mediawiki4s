package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.io.{IOException, UncheckedIOException}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.attribute.FileTime
import java.nio.file.{CopyOption, FileAlreadyExistsException, Files, InvalidPathException, Path}
import java.time.{Instant, LocalDate, ZoneId, ZoneOffset}
import java.util.concurrent.locks.ReentrantLock
import java.util.{Locale, UUID}

import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal
import scala.util.{Try, Using}

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement.ExpenseTable
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.HistoryChoice
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.{Labels, Report, ReportData}
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{
  AffiliateFiles,
  Engine,
  Fingerprint,
  Options,
  TargetsFile
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget.{ExpenseSettings, ExpenseTableAsked}
import ua.org.wikimedia.mediawiki4s.bots.{Messages, SafeError}
import ua.org.wikimedia.mediawiki4s.cache.KeptFile
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** What a file of the project is for, by which the page names it, and the file's name. */
enum Role(val id: String, val file: String):
  case Register extends Role("register", "activities.tsv")
  case Programmes extends Role("programmes", "programmes.tsv")
  case Directions extends Role("directions", "directions.tsv")
  case Targets extends Role("targets", "targets.tsv")
  case Rules extends Role("rules", "rules.tsv")
  case NotPeople extends Role("not-people", "not-people.txt")

/** The page's settings of a project: the time zone of the register's days, the language of the
  * report, and the addresses that the page links to.
  */
final case class Settings(zone: String, language: String, links: Links)

object Settings:

  /** Those of a project without a file of settings. */
  val Default: Settings = Settings("UTC", Messages.English, Links.Empty)

/** A list of names that the page asks for by its name. */
enum NamesFile:
  case Found(text: String)

  /** The register names it, but not inside the project's folder, so the page does not open it. */
  case Elsewhere

  /** The register names it by a whole path, though inside the project's folder: the page opens a
    * file only by a path relative to that folder.
    */
  case ByWholePath

  /** The register does not name it, or it is not there or cannot be read. */
  case Missing

/** The files of a project that a count does not use until those of `missing` are there too. */
final case class NotUsed(files: Vector[Role], missing: Vector[Role])

/** What a project's folder has of a year's report. `data` is `None` when its `report.json` is not
  * there or cannot be read; [[ReportView]] tells of the others.
  */
final case class YearReport(
    data: Option[ReportData],
    changed: Vector[String],
    files: Vector[String],
    newer: Vector[String]
)

/** By which a file is known to be as it was. */
private[ui] final case class FileStamp(size: Long, changed: Instant)

/** A file of the project's folder as it was read once. */
private[ui] enum HeldFile:
  case Missing

  /** It is a link or no file, or cannot be read. */
  case NotOpened
  case Read(bytes: Array[Byte])

  /** What [[ProjectFolder.replaceHeld]] is given: a SHA-256, or empty without a file; `None` for
    * one that is not opened.
    */
  def version: Option[String] = this match
    case Missing     => Some("")
    case NotOpened   => None
    case Read(bytes) => Some(KeptFile.digest(bytes))

  def text: Option[String] = this match
    case Read(bytes) => Some(String(bytes, UTF_8))
    case _           => None

/** The files of a project that lie in its folder itself, each by its name, or in one of its own
  * folders, as `budget/lines.tsv`, which is made when it is not there.
  */
private[ui] trait HeldFiles:

  /** What the file is now. A link is not opened, nor a file whose folder is one. */
  private[ui] def held(name: String): HeldFile

  /** Gives the file the content `bytes` when it is still of the `version`, empty for none, which is
    * looked at last of all.
    */
  private[ui] def replaceHeld(
      name: String,
      version: String,
      bytes: Array[Byte]
  ): Either[NotSaved, Unit]

  /** Takes the file away when it is still of the `version`. */
  private[ui] def removeHeld(name: String, version: String): Either[NotSaved, Unit]

/** The folder of a project: the one place that knows where its files are. A count keeps the wikis'
  * answers in `cache`.
  */
final class ProjectFolder(folder: Path, cache: Path) extends HeldFiles:
  import ProjectFolder.*

  /** Every path given out is of this form, so that those of the engine's problems compare. */
  private val root = folder.toAbsolutePath
  private val settingsFile = root.resolve(SettingsFile)

  /** Held while `project.json` is read to be written again, which may be beside a count. */
  private val settingsLock = ReentrantLock()

  /** The folder's name; empty for the root of the file system. */
  def name: String = Option(root.normalize.getFileName).fold("")(_.toString)

  /** The folder's path as it was typed. */
  def typed: String = folder.toString

  /** Whether the folder itself is there. */
  def isFolder: Boolean = Files.isDirectory(root)

  /** The settings as `project.json` has them, also when they cannot be used; the default ones
    * without that file, and to show something when it holds none: [[options]] then refuses.
    */
  def settings: Settings = kept.fold(_ => Settings.Default, _.settings)

  /** Why `project.json` holds no settings, when it does not. */
  def settingsProblem: Option[String] = kept.left.toOption

  /** Keeps `settings`, beside what else the file holds, or says why not. A file that is there and
    * holds no settings stays as it is.
    */
  def save(settings: Settings): Either[String, Unit] = changingSettings {
    for
      _ <- usable(settings)
      _ <- settings.links.problem.toLeft(())
      earlier <- kept
      _ <- written(settings, earlier.json)
    yield ()
  }

  private def changingSettings[A](change: => A): A =
    settingsLock.lock()
    try change
    finally settingsLock.unlock()

  /** The workbook that a person chose for the published report of `year`, also when it is gone;
    * `None` for what somebody wrote there that is not the name of a file in the folder.
    */
  private[ui] def workbook(year: Int): Option[String] =
    for
      held <- kept.toOption
      files <- held.json.objOpt.flatMap(_.get(WorkbooksKey))
      file <- files.objOpt.flatMap(_.get(year.toString))
      name <- file.strOpt
      if name.toLowerCase(Locale.ROOT).endsWith(Xlsx) && !name.exists(Separators.contains(_))
    yield name

  /** Keeps the choice of a workbook, or takes it back, beside what else the file of settings holds;
    * or says why not.
    */
  private[ui] def chooseWorkbook(year: Int, file: Option[String]): Either[String, Unit] =
    changingSettings {
      kept.flatMap { held =>
        val files = held.json.objOpt.flatMap(_.get(WorkbooksKey)).flatMap(_.objOpt)
        val others = files.fold(Vector.empty)(_.toVector).filter((of, _) => of != year.toString)
        val chosen = others ++ file.map(name => year.toString -> ujson.Str(name))
        if chosen.isEmpty then held.json.obj.remove(WorkbooksKey): Unit
        else held.json(WorkbooksKey) = ujson.Obj.from(chosen)
        written(held.settings, held.json)
      }
    }

  /** The names of the workbooks of the folder, in their order: files that lie in it, links
    * followed, but not those that a program keeps beside an open one.
    */
  private[ui] def workbooks: Vector[String] =
    entries
      .filter(name => name.toLowerCase(Locale.ROOT).endsWith(Xlsx) && !name.startsWith(OpenMark))
      .filter(name => Files.isRegularFile(root.resolve(name)) && isInside(root.resolve(name)))
      .sorted

  /** The first `most` bytes of one of the [[workbooks]]. */
  private[ui] def workbookBytes(name: String, most: Int): Option[Array[Byte]] =
    try
      Option.when(workbooks.contains(name))(
        Using.resource(Files.newInputStream(root.resolve(name)))(_.readNBytes(most))
      )
    catch case _: IOException => None

  /** The names of the files of the folder that can be a table of expenses, in their order: as the
    * [[workbooks]], and none that the project has for something else, a list of accounts least of
    * all, whatever link leads to it. `None` while the register does not read, since it may name any
    * of them.
    */
  private[ui] def tables: Option[Vector[String]] = tablesThat(ExpenseTable.isOffered)

  /** Those that would be tables if they were saved in a form that is read. */
  private[ui] def tablesToSaveAgain: Vector[String] =
    tablesThat(ExpenseTable.isToSaveAgain).getOrElse(Vector.empty)

  private def tablesThat(isOne: Path => Boolean): Option[Vector[String]] = register.toOption.map {
    _ =>
      val accounts = ofRegister(register => Some(Register.accountFiles(register)))
      val others = (Role.values.map(pathOf) ++ accounts.getOrElse(Vector.empty)).map(placeOf).toSet
      entries
        .filterNot(name => PublishedFiles.isTable(name) || others(placeOf(root.resolve(name))))
        .filter(name => isOne(root.resolve(name)))
        .filter(name => Files.isRegularFile(root.resolve(name)) && isInside(root.resolve(name)))
        .sorted
  }

  /** Whether one of these `tables` of the folder may be there twice. */
  private[ui] def isTwice(tables: Vector[ExpenseTableAsked]): Boolean =
    ExpenseTableAsked.isTwice(tables)(file => placeOf(root.resolve(file)))

  /** Where a file really lies, links followed; of one that is not there its path without `..`. */
  private def placeOf(file: Path): Path =
    try file.toRealPath()
    catch case _: IOException => file.toAbsolutePath.normalize

  /** The stamp of a file of the folder, links followed; `None` when it cannot be looked at. */
  private[ui] def stamp(name: String): Option[FileStamp] =
    val file = root.resolve(name)
    try Some(FileStamp(Files.size(file), Files.getLastModifiedTime(file).toInstant))
    catch case _: IOException => None

  /** The tables of expenses that a person chose, as `project.json` has them. */
  private[ui] def expenses: ExpenseSettings = kept match
    case Left(why)   => ExpenseSettings("", Left(why))
    case Right(held) => expensesIn(held)

  private def expensesIn(held: Kept): ExpenseSettings =
    held.json.objOpt.flatMap(_.get(ExpensesKey)) match
      case None       => ExpenseSettings("", Right(Vector.empty))
      case Some(json) =>
        val tables = tablesOf(json)
        ExpenseSettings(KeptFile.digest(ujson.write(withoutPayments(json, tables))), tables)

  private def tablesOf(json: ujson.Value): Either[String, Vector[ExpenseTableAsked]] =
    try
      val read = ExpenseTableAsked.kept(json)
      val isUsable = read.forall(_.columns.columns.isDefined) && !isTwice(read)
      Either.cond(isUsable, read, NoExpenses)
    catch case NonFatal(_) => Left(NoExpenses)

  /** What the settings have of the `tables`, without the columns that a payment named. */
  private def withoutPayments(
      json: ujson.Value,
      tables: Either[String, Vector[ExpenseTableAsked]]
  ): ujson.Value =
    tables.toOption.filter(_.exists(_.columns.isAgain)).fold(json)(upickle.default.writeJs(_))

  /** Puts these `tables` in place of those chosen, when these are still of the `version`, beside
    * what else the file of settings holds; or says why not.
    */
  private[ui] def chooseExpenses(
      version: String,
      tables: Vector[ExpenseTableAsked]
  ): Either[NotSaved, Unit] =
    changingSettings {
      for
        held <- kept.left.map(NotSaved.NotWritten(_))
        _ <- Either.cond(expensesIn(held).version == version, (), NotSaved.OtherVersion)
        _ =
          if tables.isEmpty then held.json.obj.remove(ExpensesKey): Unit
          else held.json(ExpensesKey) = upickle.default.writeJs(tables)
        _ <- written(held.settings, held.json).left.map(NotSaved.NotWritten(_))
      yield ()
    }

  /** The place of a file that lies in the folder itself. */
  private[ui] def inRoot(name: String): Path = root.resolve(name)

  /** The years for which there is a table of what was published, ascending. */
  private[ui] def publishedYears: Vector[Int] =
    entries.collect { case PublishedName(year) => year.toInt }.sorted

  /** The [[workbooks]] that are no links. */
  private[ui] def ownWorkbooks: Vector[String] =
    workbooks.filterNot(name => Files.isSymbolicLink(root.resolve(name)))

  private[ui] def held(name: String): HeldFile =
    if !hasOwnFolder(name) then HeldFile.NotOpened
    else if !isThere(inRoot(name)) then HeldFile.Missing
    else
      Some(inRoot(name))
        .filterNot(Files.isSymbolicLink(_))
        .flatMap(bytes)
        .fold(HeldFile.NotOpened)(HeldFile.Read(_))

  private[ui] def replaceHeld(
      name: String,
      version: String,
      bytes: Array[Byte]
  ): Either[NotSaved, Unit] =
    def isStill = held(name).version.contains(version)
    for
      _ <- Either.cond(isStill, (), NotSaved.OtherVersion)
      _ <- saved(folderOf(name).filterNot(isThere).foreach(Files.createDirectory(_)))
      isReplaced <- saved(replaceIf(inRoot(name), bytes)(isStill))
      _ <- Either.cond(isReplaced, (), NotSaved.OtherVersion)
    yield ()

  /** The folder of the project's folder that `name` puts a file in, `None` for the latter itself.
    */
  private def folderOf(name: String): Option[Path] =
    Option(Path.of(name).getParent).map(root.resolve)

  /** Whether that folder is one of the project's own, or is still to be made. */
  private def hasOwnFolder(name: String): Boolean =
    folderOf(name).forall(of => !isThere(of) || Files.isDirectory(of, NOFOLLOW_LINKS))

  private[ui] def removeHeld(name: String, version: String): Either[NotSaved, Unit] =
    for
      _ <- Either.cond(held(name).version.contains(version), (), NotSaved.OtherVersion)
      _ <- saved(Files.deleteIfExists(inRoot(name)): Unit)
    yield ()

  /** The programmes and the directions, which must both be there, without the targets. */
  private[ui] def affiliate: Checked[Affiliate] =
    Affiliate.read(pathOf(Role.Programmes), pathOf(Role.Directions), None)

  /** The activities, none without the register. */
  private[ui] def register: Checked[Register] =
    val file = pathOf(Role.Register)
    if !has(Role.Register) then Right(Register(Vector.empty))
    else
      ofRegister(of => Some(Register.read(of)))
        .getOrElse(Left(Vector(ReadError(file.toString, None, None, "the register is no file"))))

  /** The day of `now` in the project's zone. */
  private[ui] def today(now: Instant): LocalDate =
    LocalDate.ofInstant(now, usable(settings).fold(_ => ZoneOffset.UTC, _.zone))

  /** The targets of a year, none without their file. */
  private[ui] def targets(year: Int): Checked[Vector[Target]] =
    if has(Role.Targets) then Affiliate.targetsFor(pathOf(Role.Targets), year)
    else Right(Vector.empty)

  /** Whether the file is there, also one that cannot be read, which a check then tells. */
  def has(role: Role): Boolean = isThere(pathOf(role))

  /** The files that are there and that a count does not use, since the report of the year needs
    * both the programmes and the directions; `None` when it uses every one.
    */
  def notUsed: Option[NotUsed] =
    val missing = ForTheYear.filterNot(has)
    val files = (ForTheYear :+ Role.Targets).filter(has)
    Option.when(missing.nonEmpty && files.nonEmpty)(NotUsed(files, missing))

  /** The years that a count can be compared with the targets of, ascending: those of `targets.tsv`,
    * whatever else is wrong with it, and none when a count does not use the file.
    */
  def targetYears: Vector[Int] =
    if !ForTheYear.forall(has) then Vector.empty
    else
      Some(pathOf(Role.Targets))
        .filter(Files.isRegularFile(_))
        .fold(Vector.empty)(Affiliate.targetYears)

  /** The table of a file; `None` for one that is not there or cannot be read, and for the names
    * that are not people, which are no table.
    */
  def table(role: Role): Option[TableFile] = role match
    case Role.NotPeople => None
    case _              => text(pathOf(role)).map(TableFile.read)

  /** The list of names `file`: the names that are not people, or one of the register's files of
    * accounts, by the name it has there, the spaces round it taken off as they are off the
    * register's cell. One that lies outside the folder, links followed, is not opened, nor is one
    * named by a whole path.
    */
  def names(file: String): NamesFile =
    val name = file.trim
    asked(name).fold(NamesFile.Missing) { path =>
      if !isInside(path) then NamesFile.Elsewhere
      else if Path.of(name).isAbsolute then NamesFile.ByWholePath
      else text(path).fold(NamesFile.Missing)(NamesFile.Found(_))
    }

  /** The years in which the register's activities count, ascending: by the built-in rule when the
    * rules cannot be read, and none when the register cannot.
    */
  def years: Vector[Int] =
    ofRegister(Register.read(_).toOption).fold(Vector.empty) { register =>
      register.years(rules(register).getOrElse(RuleBook.BuiltIn))
    }

  /** Whether a value is compared in `year`: by a row of the rules, or for an activity that asks for
    * the sources of its edits with a hashtag; also when the rules cannot be read, which a check
    * tells.
    */
  def compares(year: Int): Boolean =
    val register = ofRegister(Register.read(_).toOption).getOrElse(Register(Vector.empty))
    rules(register).fold(_ => true, book => book.comparesFor(register.of(year, book).activities))

  /** The rules, for the activities of `register`; the built-in ones without their file. */
  private def rules(register: Register): Checked[RuleBook] =
    if !has(Role.Rules) then Right(RuleBook.BuiltIn)
    else
      RuleBook.read(
        pathOf(Role.Rules),
        register.activities.map(_.id).toSet,
        register.activities.map(_.programme).toSet,
        register.parts
      )

  /** The years the page offers, ascending: [[years]], but when the register is there and cannot be
    * read, those with a report and the current one in the project's zone, so that its mistakes can
    * be shown.
    */
  def yearsOffered(now: Instant): Vector[Int] =
    if has(Role.Register) && ofRegister(Register.read(_).toOption).isEmpty then
      (reports :+ today(now).getYear).distinct.sorted
    else years

  /** The years that have a report, whole or not, ascending. */
  def reports: Vector[Int] =
    reportFolders.filter(year => Engine.OpenFiles.exists(ownFile(year, _).nonEmpty))

  /** The years that have a folder for their report, whatever is in it, ascending; a link is none.
    */
  def reportFolders: Vector[Int] =
    entries
      .collect { case ReportName(year) => year.toInt }
      .filter(year => Files.isDirectory(out(year), NOFOLLOW_LINKS))
      .sorted

  /** The names of what lies in the folder itself. */
  private def entries: Vector[String] =
    try Using.resource(Files.list(root))(_.iterator.asScala.map(_.getFileName.toString).toVector)
    // The second is what a list of a folder that fails in its middle throws.
    catch case _: (IOException | UncheckedIOException) => Vector.empty

  /** A file of the year's report, by its name; `None` for one that is not there or is a link, and
    * for any other file, such as those that name accounts.
    */
  def report(year: Int, file: String): Option[Vector[Byte]] =
    Engine.OpenFiles
      .find(_ == file)
      .flatMap(ownFile(year, _))
      .flatMap(bytes)
      .map(_.toVector)

  /** The report of `year` as it is now; `None` for a year that [[reports]] lacks. */
  def yearReport(year: Int): Option[YearReport] =
    Option.when(reports.contains(year)) {
      val data = dataOf(year)
      val files = filesOf(year, data)
      YearReport(
        data,
        data.fold(Vector.empty)(of => changedSince(year, of)),
        files,
        data.fold(Vector.empty)(_ => newerOf(year, files))
      )
    }

  /** One of the `files` of [[yearReport]], by its name; `None` for any other name. */
  def reportFile(year: Int, name: String): Option[Vector[Byte]] =
    Some(name).filter(filesOf(year, dataOf(year)).contains).flatMap(report(year, _))

  /** Whom the activity `id` of the year's report counted; `None` when the table of its people is
    * not there or cannot be read.
    */
  def people(year: Int, id: String): Option[Vector[Report.Person]] =
    ownFile(year, Engine.PeopleFile).flatMap(Report.readPeople).map(_.filter(_.activity == id))

  /** The table of the year's differences, read once; `None` without one. */
  def decisions(year: Int): Option[DecisionsTable] =
    val file = differencesOf(year)
    Option.when(isThere(file))(
      ownFile(year, Engine.DifferencesFile)
        .flatMap(bytes)
        .fold(DecisionsTable.notOpened(file))(DecisionsTable.of(file, _))
    )

  /** Writes what is asked into the table of the year's differences and gives it as it is then, or
    * says why not; the file is then as it was. Nothing else may save meanwhile.
    */
  def decide(year: Int, asked: DecisionRequest): Either[NotSaved, DecisionsTable] =
    val file = differencesOf(year)
    val none = if asked.version.isEmpty then NotSaved.NoTable else NotSaved.OtherVersion
    for
      table <- decisions(year).toRight(none)
      text <- table.decided(asked)
      _ <- replaceDecisions(year, table.version, text)
    yield DecisionsTable.of(file, text.getBytes(UTF_8))

  /** Gives the table of the year's differences the content `text` when it is still the `version`,
    * which is looked at last of all, with the new content written beside it already.
    */
  private[ui] def replaceDecisions(
      year: Int,
      version: String,
      text: String
  ): Either[NotSaved, Unit] =
    def isSame = ownFile(year, Engine.DifferencesFile)
      .flatMap(bytes)
      .exists(KeptFile.digest(_) == version)
    saved(replaceIf(differencesOf(year), text.getBytes(UTF_8))(isSame))
      .flatMap(Either.cond(_, (), NotSaved.OtherVersion))

  /** Whether there is no table of the year's differences but one kept aside, which [[restore]] puts
    * back.
    */
  def keptAside(year: Int): Boolean = lastAside(year).nonEmpty

  /** Puts a copy of the last table kept aside in the place of the year's differences, where there
    * must be none, not even a link, and gives it; or says why not.
    */
  def restore(year: Int): Either[NotSaved, DecisionsTable] =
    val file = differencesOf(year)
    for
      _ <- Either.cond(!isThere(file), (), NotSaved.IsThere)
      aside <- lastAside(year).toRight(NotSaved.NoneKept)
      // A plain move, which refuses to replace: an atomic one would, over a table saved meanwhile.
      _ <- saved(place(file)(Files.copy(aside, _): Unit))
      table <- decisions(year).toRight(NotSaved.NoTable)
    yield table

  private def differencesOf(year: Int): Path = out(year).resolve(Engine.DifferencesFile)

  /** The last table that a count kept aside, when none is in its place and it is no link. */
  private def lastAside(year: Int): Option[Path] =
    val last =
      if isThere(differencesOf(year)) then None
      else
        try Engine.lastDifferences(out(year))
        catch case _: (IOException | UncheckedIOException) => None
    last.flatMap(file => ownFile(year, out(year).relativize(file).toString))

  /** Whether the decisions are not those that the year's report was counted with, also when the
    * register is not there or is no table.
    */
  def decidedSince(year: Int): Boolean =
    dataOf(year).exists(inputsSince(year, _).contains(Fingerprint.DecisionsKey))

  /** What the activity of an id is called, its programme and on which wikis a person who decides by
    * a rule looks at an account: by the register, else by the year's report, which has the wikis of
    * its accounts for every rule, else nothing is known of it. Only the register has the lists of
    * its editors.
    */
  def about(year: Int): (String, RuleName) => AboutActivity =
    val registered = ofRegister(Register.read(_).toOption)
      .fold(Vector.empty)(_.activities)
      .map(activity => activity.id -> activity)
      .toMap
    val reported = dataOf(year).fold(Map.empty)(namesIn)
    (id, rule) =>
      registered
        .get(id)
        .map(activity =>
          AboutActivity(
            Some(activity.name),
            activity.programme,
            activity.wikisOn(rule),
            if rule == RuleName.Named then activity.editorLists else Vector.empty
          )
        )
        .orElse(reported.get(id))
        .getOrElse(AboutActivity(None, "", Vector.empty, Vector.empty))

  /** What a count of `year` is given: every file that is there, the year's own decisions among
    * them. With `targetsOf` it is compared with the targets of that year, not with its own. Or why
    * there can be none: the settings are wrong, that year has no targets, or the report's folder is
    * a link, so that the report would be written where the page does not open it.
    */
  def options(
      year: Int,
      keep: Boolean,
      history: Boolean,
      targetsOf: Option[Int]
  ): Either[String, Options] =
    for
      earlier <- kept
      usable <- usable(earlier.settings)
      _ <- Either.cond(
        !Files.isSymbolicLink(out(year)),
        (),
        s"${nameOf(year)} is a link, so a count would write its report where the page does not " +
          "open it: put a folder in its place"
      )
      _ <- targetsOf
        .filterNot(targetYears.contains)
        .map(of => s"${Role.Targets.file} has no targets for ${of.toString} that a count can use")
        .toLeft(())
    yield optionsWith(year, usable, keep, history, targetsOf)

  private def optionsWith(
      year: Int,
      usable: Usable,
      keep: Boolean,
      history: Boolean,
      targetsOf: Option[Int]
  ): Options =
    Options(
      year,
      pathOf(Role.Register),
      ifThere(pathOf(Role.Rules)),
      ifThere(differencesOf(year)),
      ifThere(pathOf(Role.NotPeople)),
      Some(usable.zone),
      out(year),
      cache,
      keep,
      Option.when(ForTheYear.forall(has))(
        AffiliateFiles(
          pathOf(Role.Programmes),
          pathOf(Role.Directions),
          ifThere(pathOf(Role.Targets)).map(TargetsFile(_, targetsOf))
        )
      ),
      usable.labels,
      if history then HistoryChoice.Newest else HistoryChoice.Off,
      replicas = true
    )

  /** The role of the file of one of the engine's problems; `None` for another file. */
  def roleOf(file: Path): Option[Role] =
    val path = file.toAbsolutePath
    Role.values.find(pathOf(_) == path)

  /** The name under which [[names]] is asked for `file`, when it is one of the register's files of
    * accounts: the one a row gives it, or, when every such name is a whole path, which is never
    * opened, the file's name alone.
    */
  def accountsName(file: Path): Option[String] =
    val path = file.toAbsolutePath
    val cells = ofRegister(register => Some(Register.namedAccountFiles(register)))
      .getOrElse(Vector.empty)
      .collect { case (name, `path`) => name }
    cells
      .find(!Path.of(_).isAbsolute)
      .orElse(cells.headOption.map(_ => Option(path.getFileName).fold("")(_.toString)))

  /** What the year's report has; `None` when its `report.json` is not there or cannot be read. */
  private[ui] def reportData(year: Int): Option[ReportData] = dataOf(year)

  /** The data of the year's report; `None` also for one of another year, as in a folder that was
    * copied or renamed.
    */
  private def dataOf(year: Int): Option[ReportData] =
    report(year, ReportData.FileName)
      .flatMap(bytes => ReportData.read(String(bytes.toArray, UTF_8)))
      .filter(_.year == year)

  /** The files of the report that a person may open, those that are there. Beside a report without
    * the year as a whole, the files of the year are left from an earlier count.
    */
  private def filesOf(year: Int, data: Option[ReportData]): Vector[String] =
    val ofEarlier = if data.exists(_.whole.isEmpty) then Engine.OfTheYear else Vector.empty
    Engine.OpenFiles
      .filterNot(name => name == ReportData.FileName || ofEarlier.contains(name))
      .filter(ownFile(year, _).nonEmpty)

  /** Those of `files`, and the table of people, that were changed after `report.json`, which a
    * count writes last. The differences are left out, since a person writes in them.
    */
  private def newerOf(year: Int, files: Vector[String]): Vector[String] =
    def changedAt(name: String) = ownFile(year, name).flatMap(timeOf)
    changedAt(ReportData.FileName).fold(Vector.empty) { counted =>
      (files :+ Engine.PeopleFile)
        .filter(changedAt(_).exists(_.compareTo(counted) > 0))
        .map(Path.of(_).getFileName.toString)
    }

  /** The keys of what is not as when the year's `report` was counted. For a register that is no
    * table it is the register alone, as the files of accounts are not known then.
    */
  private[ui] def changedSince(year: Int, report: ReportData): Vector[String] =
    if ofRegister(file => Option.when(Register.isTable(file))(file)).isEmpty then
      Vector(Fingerprint.RegisterKey)
    else inputsSince(year, report)

  /** The keys of what a count of the year, compared with the targets of the same year as its
    * `report`, would be given otherwise now. When the settings cannot be used, both of them are
    * told.
    */
  private def inputsSince(year: Int, report: ReportData): Vector[String] =
    // How a count would use answers and history files is not in the fingerprint.
    def since(settings: Usable) =
      val chosen = Fingerprint.targetsOf(report.from)
      val now = optionsWith(year, settings, keep = false, history = true, chosen)
      Fingerprint.changedSince(report, now)
    kept
      .flatMap(of => usable(of.settings))
      .fold(_ => (since(Usable.Default) ++ Fingerprint.SettingsKeys).distinct.sorted, since)

  private def pathOf(role: Role): Path = root.resolve(role.file)

  /** The folder of the year's report. */
  private[ui] def out(year: Int): Path = root.resolve(nameOf(year))

  /** The file of the year's report, when it lies in its own place: a link, its folder's too, could
    * give another file under its name.
    */
  private def ownFile(year: Int, file: String): Option[Path] =
    try
      val place = root.toRealPath().resolve(nameOf(year)).resolve(file)
      Some(out(year).resolve(file).toRealPath()).filter(_ == place).filter(Files.isRegularFile(_))
    catch case _: IOException => None

  /** The file of names called `file`, wherever it lies; `None` when nothing names it. */
  private def asked(file: String): Option[Path] =
    val named = pathOf(Role.NotPeople) +:
      ofRegister(register => Some(Register.accountFiles(register))).getOrElse(Vector.empty)
    val path =
      try Some(root.resolve(file))
      catch case _: InvalidPathException => None
    path.filter(named.contains)

  /** What `read` gives of the register, which is opened only when it is a file: a pipe would wait.
    */
  private def ofRegister[A](read: Path => Option[A]): Option[A] =
    Some(pathOf(Role.Register)).filter(Files.isRegularFile(_)).flatMap(read)

  /** Whether `file`, or the place where it would be, is in the folder once links are followed. */
  private def isInside(file: Path): Boolean =
    try
      Iterator
        .iterate(Option(file))(_.flatMap(path => Option(path.getParent)))
        .takeWhile(_.isDefined)
        .flatten
        .find(Files.exists(_))
        .exists(_.toRealPath().startsWith(root.toRealPath()))
    catch case _: IOException => false

  /** What `project.json` holds, the default settings without it, or that it holds none. */
  private def kept: Either[String, Kept] =
    if !isThere(settingsFile) then Right(Kept(Settings.Default, ujson.Obj()))
    else
      try
        val json = ujson.read(Files.readString(settingsFile, UTF_8))
        val settings = Settings(json(ZoneKey).str, json(LanguageKey).str, Links.in(json))
        Right(Kept(settings, json))
      catch
        case NonFatal(_) =>
          Left(s"$SettingsFile does not hold the page's settings: correct it or delete it")

  /** Writes `settings` over those of `json`, the file's content as it was just read, whose other
    * keys stay.
    */
  private def written(settings: Settings, json: ujson.Value): Either[String, Unit] =
    json(ZoneKey) = settings.zone
    json(LanguageKey) = settings.language
    for of <- json.obj.get(ExpensesKey) do json(ExpensesKey) = withoutPayments(of, tablesOf(of))
    Links.put(settings.links, json)
    try Right(replace(settingsFile, ujson.write(json, Indent) + "\n"))
    catch case e: IOException => Left(s"$SettingsFile cannot be written: ${SafeError.describe(e)}")

object ProjectFolder:

  /** The files without either of which there is no report of the year. */
  private val ForTheYear = Vector(Role.Programmes, Role.Directions)

  private val SettingsFile = "project.json"
  private val ZoneKey = "zone"
  private val LanguageKey = "language"
  private val WorkbooksKey = "workbooks"
  private val ExpensesKey = "expenses"
  private val NoExpenses =
    s"$SettingsFile does not hold the tables of expenses as the page writes them: choose them again"

  private val Xlsx = ".xlsx"

  /** What parts the names of a path, on any system. */
  private val Separators = "/\\"

  /** The table of what was published in a year. */
  private[ui] val PublishedName = "published-([1-9][0-9]{3})\\.tsv".r

  /** The name of that table, and of the file beside it that tells of its reading. */
  private[ui] def publishedName(year: Int): String = s"published-${year.toString}.tsv"
  private[ui] def readingName(year: Int): String = s"published-${year.toString}.json"

  /** With what the name of a file begins that a program keeps while a workbook is open. */
  private val OpenMark = "~$"
  private val Indent = 2

  private val ReportPrefix = "report-"
  private val ReportName = s"$ReportPrefix(\\d{4})".r

  /** The name of the folder of the year's report. */
  private def nameOf(year: Int): String = s"$ReportPrefix${year.toString}"

  /** What `project.json` holds: the settings, and all of it. */
  private final case class Kept(settings: Settings, json: ujson.Value)

  /** What a count uses of the settings. */
  private final case class Usable(zone: ZoneId, labels: Messages)

  private object Usable:

    /** Of [[Settings.Default]]. */
    val Default: Usable = Usable(ZoneOffset.UTC, Labels.English)

  private def usable(settings: Settings): Either[String, Usable] =
    for
      zone <- Try(ZoneId.of(settings.zone)).toOption
        .toRight("the time zone is not one: it is a name, as Europe/Paris or +02:00")
      labels <- Labels.of(settings.language)
    yield Usable(zone, labels)

  /** Also a link that leads nowhere, so that no count silently goes without the file. */
  private def isThere(file: Path): Boolean = Files.exists(file, NOFOLLOW_LINKS)

  private def ifThere(file: Path): Option[Path] = Option.when(isThere(file))(file)

  /** When the file was last changed. */
  private def timeOf(file: Path): Option[FileTime] =
    try Some(Files.getLastModifiedTime(file))
    catch case _: IOException => None

  private def bytes(file: Path): Option[Array[Byte]] =
    try Option.when(Files.isRegularFile(file))(Files.readAllBytes(file))
    catch case _: IOException => None

  private def text(file: Path): Option[String] =
    try Option.when(Files.isRegularFile(file))(Files.readString(file, UTF_8))
    catch case _: IOException => None

  /** The activities that a report names, by their ids. */
  private def namesIn(data: ReportData): Map[String, AboutActivity] =
    val others = (data.notCounted ++ data.notFollowed).map(of => of.id -> of.name) ++
      data.elsewhere.map(of => of.id -> of.name)
    others
      .map((id, name) => id -> AboutActivity(Some(name), "", Vector.empty, Vector.empty))
      .toMap ++
      data.activities.map(of =>
        of.id -> AboutActivity(Some(of.name), of.programme, of.wikis, Vector.empty)
      )

  /** What `write` failed with, by the name of the error alone. */
  private def saved[A](write: => A): Either[NotSaved, A] =
    try Right(write)
    catch
      case _: FileAlreadyExistsException => Left(NotSaved.IsThere)
      case e: IOException                => Left(NotSaved.NotWritten(SafeError.describe(e)))

  /** Gives `file` the content `text` whole or, when that fails, not at all. */
  private[ui] def replace(file: Path, text: String): Unit =
    replaceIf(file, text.getBytes(UTF_8))(true): Unit

  /** As [[replace]], but only if `still` holds just before; gives whether it did. */
  private def replaceIf(file: Path, bytes: Array[Byte])(still: => Boolean): Boolean =
    placeIf(file, ATOMIC_MOVE, REPLACE_EXISTING)(Files.write(_, bytes): Unit)(still)

  /** Makes `file` of what `write` writes into a file beside it, which is then moved there. */
  private def place(file: Path, how: CopyOption*)(write: Path => Unit): Unit =
    placeIf(file, how*)(write)(true): Unit

  /** As [[place]], but only if `still` holds just before the move; gives whether it did. The file
    * beside it is written either way, and is gone afterwards.
    */
  private def placeIf(file: Path, how: CopyOption*)(write: Path => Unit)(
      still: => Boolean
  ): Boolean =
    // Not createTempFile, whose files only their owner may read.
    val part =
      file.resolveSibling(s".${file.getFileName.toString}.${UUID.randomUUID.toString}.part")
    try
      write(part)
      val holds = still
      if holds then Files.move(part, file, how*): Unit
      holds
    finally Files.deleteIfExists(part): Unit
