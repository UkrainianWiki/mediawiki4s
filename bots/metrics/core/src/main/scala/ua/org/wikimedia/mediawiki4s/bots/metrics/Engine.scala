package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.io.IOException
import java.nio.file.{Files, Path}
import java.time.format.DateTimeFormatter
import java.time.{Instant, LocalDate, ZoneOffset}

import scala.jdk.CollectionConverters.*
import scala.util.Using
import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.{FanOut, SafeError}
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** How a run ended. */
enum Outcome:
  /** Every activity was counted and the report written. */
  case Done

  /** An activity could not be counted, or the report could not be written. */
  case Incomplete

  /** Nothing was asked or written: the errors, each with its file's name. */
  case Refused(errors: Vector[ReadError])

/** A run of the bot over `wikis`: reads the input files, counts each activity of the year and
  * writes the report. It tells what happens through `tell`, from several threads at once, and no
  * line of it names an account.
  */
final class Engine(wikis: Wikis, tell: String => Unit, now: () => Instant):
  import Engine.*

  def run(options: Options): Outcome =
    inputs(options) match
      case Left(errors) =>
        val named = errors.map(error => error.copy(file = nameOf(Path.of(error.file))))
        named.foreach(error => tell(error.text))
        Outcome.Refused(named)
      case Right(read) => counted(options, read)

  private def counted(options: Options, inputs: Inputs): Outcome =
    val started = now()
    val (begun, later) = inputs.activities.partition(activity =>
      !Period.of(activity, options.days).from.isAfter(started)
    )

    def one(activity: Activity): Either[(Activity, String), Answered] =
      try
        // Its own, so that it knows the oldest answer used for this activity alone.
        val cached = CachedReads(wikis, options.cache, now, options.keep)
        val collector =
          Collector(cached, inputs.rules, inputs.decisions, inputs.notPeople, options.days)
        val rules = inputs.rules.of(activity)
        val count = Rules.count(collector.collect(activity), rules, inputs.decisions)
        tell(s"${activity.id}: counted")
        Right(Answered(count, cached.oldestRead))
      catch
        case NonFatal(e) =>
          val why = SafeError.describe(e)
          tell(s"${activity.id}: not counted: $why")
          Left((activity, why))

    val results = FanOut
      .each(sharingWikis(begun), None)(_.map(activity => activity.id -> one(activity)))
      .flatMap(_.fold(error => throw error, identity))
      .toMap
    val ordered = begun.map(activity => results(activity.id))
    val answered = ordered.flatMap(_.toOption)
    val notFinal = answered.filter(one =>
      val until = Period.of(one.count.activity, options.days).until
      until.isAfter(started) || one.oldest.exists(until.isAfter)
    )
    val registered = inputs.register.activities.map(_.id).toSet
    val uncounted = registered -- answered.map(_.count.activity.id)
    def decisionsOn(is: String => Boolean): Int =
      inputs.decisions.count(decision => decision.verdict.nonEmpty && is(decision.activity))
    val report = Counted(
      options.year,
      options.zone,
      answered.map(_.count),
      ordered.flatMap(_.left.toOption),
      later,
      notFinal.map(one => one.count.activity.id -> one.oldest).toMap,
      decisionsOn(!registered(_)),
      decisionsOn(uncounted),
      inputs.rules.used,
      started,
      answered.flatMap(_.oldest).minOption
    )
    written(options, report, inputs)

  /** The files of the year as a whole; none when the run was given no programmes. */
  private def yearly(options: Options, report: Counted, inputs: Inputs): Map[String, String] =
    inputs.affiliate.fold(Map.empty) { affiliate =>
      val year = Year.count(report.counts, affiliate, report.incomplete, inputs.register)
      val today = LocalDate.ofInstant(report.countedOn, options.days)
      Map(
        ReportFile -> Report.wiki(year, report, inputs.rules, options.labels, today),
        TotalsFile -> Report.totals(year)
      )
    }

  private def written(options: Options, report: Counted, inputs: Inputs): Outcome =
    val out = options.out
    val differences = report.counts.flatMap(_.differences)
    val table = report.mark + Decisions.table(differences, inputs.decisions)
    try
      // Looked at again, as late as can be: a person may have written in it meanwhile.
      val earlier = earlierDifferences(out)
      val changed = earlier.nonEmpty && earlier != inputs.earlier
      val lost = !changed && earlier.nonEmpty &&
        !holdsOnly(out.resolve(DifferencesFile), inputs.decisions)
      val before = s"$EarlierDifferences-${FileTime.format(report.countedOn)}"
      val kept = Option.when(lost) {
        val aside = ReportFiles.freeName(out, before)
        // Without REPLACE_EXISTING, so that no file is ever written over.
        Files.copy(out.resolve(DifferencesFile), out.resolve(aside)): Unit
        aside
      }
      val files = Map(
        ActivitiesFile -> Report.activities(report),
        NotesFile -> Report.notes(report, kept),
        PeopleFile -> Report.people(report)
      ) ++ yearly(options, report, inputs)
      val (name, seen) =
        if changed then (ReportFiles.freeName(out, NewDifferences), None)
        else (DifferencesFile, earlier)
      tell(Writing)
      val written =
        ReportFiles.write(out, files, SharedTable(name, table, seen, before, NewDifferences))
      if written.name != DifferencesFile then
        tell(
          s"$DifferencesFile changed during the run: it is kept as it is, " +
            s"and the new table is ${written.name}"
        )
      written.kept.foreach(aside =>
        tell(
          s"$DifferencesFile was saved while the report was being written: what was saved is " +
            s"kept as $aside"
        )
      )
      kept.foreach(aside =>
        tell(
          s"$DifferencesFile held decisions or notes that this run does not have as they " +
            s"were: it is kept as $aside"
        )
      )
      val old = OfTheYear.filter(name => !files.contains(name) && Files.exists(out.resolve(name)))
      if old.nonEmpty then
        tell(s"${old.mkString(", ")}: of an earlier run, as this one was given no programmes")
      tell("the report is written")
      if report.failed.isEmpty then Outcome.Done else Outcome.Incomplete
    catch
      case e: IOException =>
        unwritten(e).foreach(tell)
        Outcome.Incomplete

object Engine:

  /** Not the register's usual name, so that both may be in one folder. */
  private val ActivitiesFile = "activity-figures.tsv"
  private val NotesFile = "notes.txt"
  private val ReportFile = "report.wiki"
  private val TotalsFile = "totals.tsv"

  /** The files that only a run with the affiliate's files writes. */
  private val OfTheYear = Vector(ReportFile, TotalsFile)
  private val PeopleFile = "local/people.tsv"
  private val DifferencesFile = "local/differences.tsv"
  private val NewDifferences = "local/differences-new"
  private val EarlierDifferences = "local/differences-before"

  /** The name of a file kept aside: its time, and its number when it is not the time's first. */
  private val KeptAside = """differences-before-(\d{8}-\d{6})(?:-(\d+))?\.tsv""".r
  private val FileTime =
    DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC)

  /** Told once the report is put together, before its files are replaced. */
  private[metrics] val Writing = "writing the report"

  /** What is told of a report that could not be written. */
  private[metrics] def unwritten(error: IOException): Vector[String] =
    def because(why: IOException) = s"the report cannot be written: ${SafeError.describe(why)}"
    error match
      case NotPutBack(aside, why) =>
        Vector(
          because(why),
          s"$DifferencesFile could not be put back: it is kept as $aside"
        )
      case other => Vector(because(other))

  /** What the files of a run hold: the activities are the year's, and `register` has all. `earlier`
    * is the report folder's differences as [[earlierDifferences]] found them.
    */
  private final case class Inputs(
      activities: Vector[Activity],
      register: Register,
      affiliate: Option[Affiliate],
      rules: RuleBook,
      decisions: Vector[Decision],
      notPeople: Set[String],
      earlier: Option[ReportFiles.Content]
  )

  /** An activity's counts, and when the oldest answer used for them was read. */
  private final case class Answered(count: ActivityCount, oldest: Option[Instant])

  /** What the differences in the report's folder hold; `None` when there is no such file. */
  private def earlierDifferences(out: Path): Option[ReportFiles.Content] =
    ReportFiles.content(out.resolve(DifferencesFile))

  /** The activities in groups that share no wiki with one another, directly or through a third, so
    * that the groups may be counted at once and each wiki is still asked by one activity at a time.
    * Each group keeps the activities' order.
    */
  private[metrics] def sharingWikis(activities: Vector[Activity]): Vector[Vector[Activity]] =
    val none = Vector.empty[(Set[String], Vector[Int])]
    val groups = activities.zipWithIndex.foldLeft(none) { case (groups, (activity, at)) =>
      val wikis = activity.sources.map(_.wiki).filter(_.nonEmpty).toSet
      val (shared, apart) = groups.partition((of, _) => of.exists(wikis))
      apart :+ (
        shared.flatMap((of, _) => of).toSet ++ wikis,
        shared.flatMap((_, members) => members) :+ at
      )
    }
    groups.map((_, members) => members.sorted.map(activities))

  /** Whether every decision and note of `file` is among `decisions`; not so for a file that cannot
    * be read.
    */
  private def holdsOnly(file: Path, decisions: Vector[Decision]): Boolean =
    val known = decisions.toSet
    Decisions.read(file).exists(_.forall(known))

  private def nameOf(file: Path): String = Option(file.getFileName).fold("")(_.toString)

  private def problem(file: Path, message: String): ReadError =
    ReadError(file.toString, None, None, message)

  /** Every input of a run, or every problem of every file. */
  private def inputs(options: Options): Checked[Inputs] =
    // Taken before the files are read, so that no later change of it goes unseen.
    val earlier = earlierDifferences(options.out)
    val register = Register.read(options.register)
    val all = register.fold(_ => Vector.empty, _.activities)
    val year = register.flatMap { read =>
      val of = read.of(options.year)
      Either.cond(
        of.nonEmpty,
        of,
        Vector(problem(options.register, s"no activity starts in ${options.year.toString}"))
      )
    }
    val rules = options.rules.fold(Right(RuleBook.BuiltIn)) { file =>
      val read = RuleBook.read(file, all.map(_.id).toSet, all.map(_.programme).toSet)
      // Without the register's ids every scope would seem wrong.
      if register.isRight then read
      else read.left.map(_.filterNot(_.column.contains(RuleBook.ScopeColumn)))
    }
    val decisions = options.decisions.fold(Right(Vector.empty))(Decisions.read)
    val affiliate = options.affiliate.fold[Checked[Option[Affiliate]]](Right(None))(files =>
      Affiliate.read(files.programmes, files.directions, files.targets).map(Some(_))
    )
    val unknownProgrammes = for
      activities <- year.toOption.toVector
      files <- options.affiliate.toVector
      known <- Affiliate.programmeIds(files.programmes).toVector
      problem <- Affiliate.unknownProgrammes(known, options.register, activities)
    yield problem
    val notPeople = options.notPeople.fold(Right(Set.empty[String]))(names)
    val accounts = all.flatMap(_.sources).map(_.reading).collect {
      case Reading.Accounts(file, _, _) => file
    }
    val problems = Vector(
      year.left.getOrElse(Vector.empty),
      unknownProgrammes,
      affiliate.left.getOrElse(Vector.empty),
      rules.left.getOrElse(Vector.empty),
      decisions.left.getOrElse(Vector.empty),
      notPeople.left.getOrElse(Vector.empty),
      outProblems(options),
      overwritten(options, accounts)
    ).flatten
    val read = for
      activities <- year
      whole <- register
      of <- affiliate
      book <- rules
      decided <- decisions
      excluded <- notPeople
    yield Inputs(activities, whole, of, book, decided, excluded, earlier)
    if problems.isEmpty then read else Left(problems)

  private def names(file: Path): Checked[Set[String]] =
    InputFile
      .names(file)
      .toRight(Vector(problem(file, "the list of names that are not people cannot be read")))
      .map(_.toSet)

  /** The input files that the report would be written over, by whatever path or link they are
    * given; `accounts` are those that the register names. The report's own differences may be given
    * as the decisions, since they are kept in what is written.
    */
  private def overwritten(options: Options, accounts: Vector[Path]): Vector[ReadError] =
    def written(names: Vector[String])(input: Path): Boolean =
      names.map(options.out.resolve(_)).exists(isSame(input, _))
    val affiliate = options.affiliate.toVector
      .flatMap(files => Vector(files.programmes, files.directions) ++ files.targets)
    val others =
      options.register +: (options.rules.toVector ++ options.notPeople ++ affiliate ++ accounts)
    val replaced = Vector(ActivitiesFile, NotesFile, PeopleFile) ++
      options.affiliate.toVector.flatMap(_ => OfTheYear)
    val lost = others.filter(written(replaced :+ DifferencesFile)) ++
      options.decisions.filter(written(replaced))
    lost.distinct.map(
      problem(_, "the run would write its report over this file: choose another --out")
    )

  private def isSame(one: Path, other: Path): Boolean =
    Files.exists(one) && Files.exists(other) && Files.isSameFile(one, other)

  /** The folder's differences or, when they are missing, the last file kept aside: a run that was
    * stopped after it moved them there left them so.
    */
  private def lastDifferences(out: Path): Option[Path] =
    val differences = out.resolve(DifferencesFile)
    val folder = differences.getParent
    if Files.exists(differences) then Some(differences)
    else if !Files.isDirectory(folder) then None
    else
      val files = Using.resource(Files.list(folder))(_.iterator.asScala.toVector)
      val aside =
        files.map(file => nameOf(file) -> file).collect { case (KeptAside(time, number), file) =>
          (time, Option(number).fold(BigInt(1))(BigInt(_))) -> file
        }
      aside.maxByOption((order, _) => order).map((_, file) => file)

  /** Why the report could not or must not be written: the place is no folder, or, when no file of
    * decisions is given, its last differences hold a decision or a note, so it would be lost.
    */
  private def outProblems(options: Options): Vector[ReadError] =
    if Files.exists(options.out) && !Files.isDirectory(options.out) then
      Vector(problem(options.out, "the report's folder is a file"))
    else
      lastDifferences(options.out)
        .filter(earlier => options.decisions.isEmpty && !holdsOnly(earlier, Vector.empty))
        .map(
          problem(
            _,
            "the report's folder holds decisions or notes that this run was not given and " +
              "would lose: pass this file with --decisions, or choose another --out"
          )
        )
        .toVector
