package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.io.IOException
import java.nio.file.{Files, Path}
import java.time.format.DateTimeFormatter
import java.time.{Instant, LocalDate, ZoneId, ZoneOffset}

import scala.jdk.CollectionConverters.*
import scala.util.Using
import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.{FanOut, SafeError}
import ua.org.wikimedia.mediawiki4s.dumps.history.HistoryVersion
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** How a run ended. */
enum Outcome:
  /** Every activity was counted and the report written. */
  case Done

  /** An activity could not be counted, or the report could not be written. */
  case Incomplete

  /** Nothing was counted or written: the errors of the input files, each with its file's name. */
  case Refused(errors: Vector[ReadError])

  /** The edit history files cannot be had or read, so nothing was written: `why`, and what to do.
    */
  case NoHistory(why: String)

  /** A wiki's replica cannot be read, or is too far behind, so nothing was written: `why`, and what
    * to do.
    */
  case NoReplicas(why: String)

/** A run of the bot over `wikis`: reads the input files, counts each activity of the year and
  * writes the report. The edits come from the files of `history` where it has them. It tells what
  * happens through `tell`, from several threads at once, and no event of it names an account.
  */
final class Engine(
    wikis: Wikis,
    history: HistorySource,
    tell: RunEvent => Unit,
    now: () => Instant
):
  import Engine.*

  def run(options: Options): Outcome =
    val started = now()
    // Taken before the files are read, so that no later change of them goes unseen.
    val fingerprint = Fingerprint.of(options)
    inputs(options) match
      case Left(errors) => refused(errors)(RunEvent.Problem(_))
      case Right(typed) =>
        named(typed, options) match
          case Left(errors) => refused(errors)(RunEvent.DecisionsDiffer(_))
          case Right(read)  =>
            if read.prefixesLeft.names > 0 then tell(RunEvent.NamesAsWritten(read.prefixesLeft))
            // The report's own differences are written with the names as they were read.
            val own = options.out.resolve(DifferencesFile).toAbsolutePath.normalize
            val asWritten =
              if options.decisions.exists(_.toAbsolutePath.normalize == own) then
                Fingerprint.rewritten(fingerprint, typed.decisions, read.decisions)
              else fingerprint
            counted(options, read, started, asWritten)

  private def refused(errors: Vector[ReadError])(event: ReadError => RunEvent): Outcome =
    val byName = errors.map(error => error.copy(file = nameOf(Path.of(error.file))))
    byName.foreach(error => tell(event(error)))
    Outcome.Refused(byName)

  /** The inputs with the names of accounts read by what the register's wikis call their user pages.
    * They are asked only when a name has a prefix, and one that does not answer keeps nobody from
    * being counted. Or the decisions that then turn out to contradict one another.
    */
  private def named(inputs: Inputs, options: Options): Checked[Inputs] =
    if !inputs.names.exists(TypedNames.isPrefixed) then Right(inputs)
    else
      val asked = inputs.register.activities.flatMap(_.workWikis).distinct
      val reads = answersFor(options)
      val answers = asked.zip(FanOut.each(asked, None)(reads(_).userPages))
      val names = TypedNames.of(answers.flatMap((_, answer) => answer.getOrElse(Vector.empty)))
      val silent = answers.collect { case (wiki, Left(_)) => wiki }
      Decisions
        .named(inputs.decisions, names)
        .left
        .map(contradicting(options, _))
        .map { decisions =>
          val read = inputs.copy(
            activities = inputs.activities.map(names.activity),
            leftOut = inputs.leftOut.map((activity, year) => (names.activity(activity), year)),
            register = names.register(inputs.register),
            decisions = decisions,
            notPeople = inputs.notPeople.flatMap(names.name),
            typedNames = names
          )
          read.copy(prefixesLeft = PrefixesLeft(read.names.count(TypedNames.isPrefixed), silent))
        }

  private def counted(
      options: Options,
      inputs: Inputs,
      started: Instant,
      fingerprint: Map[String, String]
  ): Outcome =
    val (begun, later) = inputs.activities.partition(hasBegun(_, options, started))
    tell(RunEvent.Begun(begun.map(activity => activity.id -> activity.name)))
    val cohorts = Retention
      .cohorts(inputs.register, options.year)
      .filter(hasBegun(_, options, started))
    // Those that the year does not count, or not whole: they are counted for their cohort alone.
    val apart = cohorts.filterNot(begun.toSet)
    try
      val all = begun ++ apart
      // Before the files are downloaded: a closed tunnel is told at once. A repeated count may have
      // all its answers and need none.
      if !options.keep then
        val later = Retention.asked(cohorts, inputs.register, options.days, started)
        wikis.ready((all.flatMap(_.workWikis) ++ later).distinct)
      val needed = needs(all, options, started)(_.historyWikis)
      // Before anything is counted, so that a run that cannot have its files stops early.
      val plan = history.plan(
        options.history,
        needed,
        needs(all, options, started)(_.editWikis).keySet,
        needs(all, options, started)(_.proofreadWikis).keySet,
        Retention.windows(cohorts, options.days, started)
      )
      val (each, indexes) = countedOnes(all, apart.toSet, plan, options, inputs, started)
      val (results, ofCohorts) = each.splitAt(begun.size)
      val counts = all.zip(results ++ ofCohorts).toMap
      val files = plan.map(_.version -> indexes)
      val retention = followed(cohorts.map(counts), apart, files, options, inputs, started)
      val report = reported(options, inputs, plan, started, results, later, retention)
      written(options, report, inputs, fingerprint)
    catch
      case refused: HistoryRefused =>
        tell(RunEvent.NoHistory(refused.line))
        Outcome.NoHistory(refused.line)
      case refused: ReplicaRefused =>
        tell(RunEvent.NoReplicas(refused.line))
        Outcome.NoReplicas(refused.line)

  /** The periods whose edits the history files may have, by wiki: those of the activities that are
    * over, on the wikis that `of` gives of each, without Commons, whose files are too large.
    */
  private def needs(
      activities: Vector[Activity],
      options: Options,
      started: Instant
  )(of: Activity => Vector[String]): Map[String, Vector[Period]] =
    val each = for
      activity <- activities
      period = Period.of(activity, options.days)
      if period.isOverBy(started)
      wiki <- of(activity)
      if !PageKey.isCommons(wiki)
    yield wiki -> period
    each.distinct.groupMap((wiki, _) => wiki)((_, period) => period)

  /** Each activity's counts or why it has none, in the order of `activities`. The lists of those
    * that read files come first, then each file is read once for all of them, then all are counted.
    * Of those `apart` it is told that they are counted for their retention. The same pass finds who
    * edited in the plan's windows; what was picked of the files is given too.
    */
  private def countedOnes(
      activities: Vector[Activity],
      apart: Set[Activity],
      plan: Option[HistoryPlan],
      options: Options,
      inputs: Inputs,
      started: Instant
  ): (Vector[Either[Uncounted, Answered]], Map[String, EditIndex]) =
    def attempt[A](activity: Activity)(act: => A) = attempted(activity, apart(activity))(act)
    def answers() = answersFor(options)
    // Who is followed for a cohort alone needs no contest's page.
    def collector(of: Wikis, activity: Activity) =
      val contestsAt = Option.when(!apart(activity))(started)
      Collector(of, inputs.rules, inputs.decisions, inputs.notPeople, contestsAt, options.days)
    def count(activity: Activity, cached: CachedReads)(collected: => Collected) =
      val counts = Rules.count(collected, inputs.rules.of(activity), inputs.decisions)
      tell(
        if apart(activity) then RunEvent.CohortCounted(activity.id)
        else RunEvent.Counted(activity.id)
      )
      Answered(counts, cached.oldestRead)

    def listsOf(files: HistoryPlan)(activity: Activity) = attempt(activity) {
      val cached = answers()
      val gathered =
        collector(cached, activity)
          .gather(activity, files.covers(_, Period.of(activity, options.days)))
      tell(
        if apart(activity) then RunEvent.CohortListsRead(activity.id)
        else RunEvent.ListsRead(activity.id)
      )
      Listed(cached, gathered)
    }
    val lists = plan.fold(Map.empty)(files =>
      byActivity(activities.filter(usesFiles(files, _, options.days)))(listsOf(files))
    )
    val indexes = plan.fold(Map.empty) { files =>
      val editors = for
        (wiki, periods) <- files.windows.toVector
        period <- periods
      yield Map(wiki -> Wanted.editorsIn(period))
      val wanted = lists.values.flatMap(_.toOption).map(_.gathered.wanted).toVector
      history.read(files, wanted ++ editors, options.cache)
    }

    def one(activity: Activity): Either[Uncounted, Answered] =
      (plan, lists.get(activity)) match
        case (Some(files), Some(listed)) =>
          listed.flatMap(of =>
            attempt(activity)(count(activity, of.cached) {
              val reads = HistoryReads(of.cached, indexes, files.version.until)
              val collected = collector(reads, activity).collect(of.gathered)
              val unsized = Note.told(reads.articlesAskedOfWiki)(Note.Unsized(_))
              collected.copy(notes = collected.notes ++ unsized)
            })
          )
        case _ =>
          attempt(activity) {
            val cached = answers()
            count(activity, cached)(collector(cached, activity).collect(activity))
          }
    val results = byActivity(activities)(one)
    (activities.map(results), indexes)

  /** What `act` gives, or why it fails, which is told of the activity or, when `apart`, of its
    * cohort alone. A replica that cannot be read stops the run.
    */
  private def attempted[A](activity: Activity, apart: Boolean)(act: => A): Either[Uncounted, A] =
    try Right(act)
    catch
      case refused: ReplicaRefused => throw refused
      case NonFatal(e)             =>
        val failure = Failure.of(e)
        tell(
          if apart then RunEvent.CohortNotCounted(activity.id, failure.why)
          else RunEvent.NotCounted(activity.id, failure)
        )
        Left(Uncounted(activity, failure))

  /** The kept answers, one for each activity, so that it knows the oldest used for that activity
    * alone.
    */
  private def answersFor(options: Options): CachedReads =
    CachedReads(wikis, options.cache, now, options.keep)

  /** The cohorts of the activities in `counts`: who edited later is told by what was picked of the
    * edit history `files`, and by the wikis for the rest.
    */
  private def followed(
      counts: Vector[Either[Uncounted, Answered]],
      apart: Vector[Activity],
      files: Option[(HistoryVersion, Map[String, EditIndex])],
      options: Options,
      inputs: Inputs,
      started: Instant
  ): Followed =
    val (uncounted, answered) = counts.partitionMap(identity)
    val following = Following(
      inputs.register,
      inputs.rules,
      () => answersFor(options),
      files,
      options.days,
      started,
      tell
    )
    val (cohorts, oldest) = following.follow(
      answered.map(_.count),
      uncounted.map(of => of.activity -> of.why),
      apart.toSet,
      answered.filter(isOpen(_, options, started)).map(_.count.activity.id).toSet
    )
    Followed(
      cohorts,
      answered.map(_.count.activity.id).toSet,
      (answered.flatMap(_.oldest) ++ oldest).minOption
    )

  /** Whether the activity was not over at `started`, or when an answer used for it was read. */
  private def isOpen(one: Answered, options: Options, started: Instant): Boolean =
    val until = Period.of(one.count.activity, options.days).until
    until.isAfter(started) || one.oldest.exists(until.isAfter)

  /** What `act` gives for each of `activities`: at once for those that share no wiki. */
  private def byActivity[A](activities: Vector[Activity])(
      act: Activity => A
  ): Map[Activity, A] =
    FanOut
      .each(sharingWikis(activities), None)(_.map(activity => activity -> act(activity)))
      .flatMap(_.fold(error => throw error, identity))
      .toMap

  private def reported(
      options: Options,
      inputs: Inputs,
      plan: Option[HistoryPlan],
      started: Instant,
      results: Vector[Either[Uncounted, Answered]],
      later: Vector[Activity],
      retention: Followed
  ): Counted =
    val answered = results.flatMap(_.toOption)
    val notFinal = answered.filter(isOpen(_, options, started))
    val registered = inputs.register.activities.map(_.id).toSet
    val uncounted = registered -- answered.map(_.count.activity.id) -- retention.counted
    def decisionsOn(is: String => Boolean): Int =
      inputs.decisions.count(decision => decision.verdict.nonEmpty && is(decision.activity))
    val activities = answered.map(_.count.activity)
    val byFiles = for
      files <- plan.toVector
      activity <- activities
      period = Period.of(activity, options.days)
      if activity.editWikis.exists(files.covers(_, period))
    yield activity.id
    val ofWikis = for
      files <- plan.toVector
      activity <- activities
      period = Period.of(activity, options.days)
      wikis = activity.editWikis.filterNot(files.covers(_, period))
      if wikis.nonEmpty
    yield activity.id -> wikis
    Counted(
      options.year,
      options.zone,
      answered.map(_.count),
      results.flatMap(_.left.toOption).map(of => of.activity -> of.why),
      later,
      inputs.leftOut,
      notFinal.map(one => one.count.activity.id -> one.oldest).toMap,
      decisionsOn(!registered(_)),
      decisionsOn(uncounted),
      inputs.rules.used,
      started,
      (answered.flatMap(_.oldest) ++ retention.oldest).minOption,
      plan.map(_.version),
      byFiles.toSet,
      ofWikis.toMap,
      retention.cohorts,
      inputs.prefixesLeft,
      wikis.source
    )

  /** The text of the report as data, and the files of the year as a whole; none of these when the
    * run was given no programmes.
    */
  private def dataAndYear(
      options: Options,
      report: Counted,
      inputs: Inputs,
      fingerprint: Map[String, String]
  ): (String, Map[String, String]) =
    val today = LocalDate.ofInstant(report.countedOn, options.days)
    val year =
      inputs.affiliate.map(Year.count(report.counts, _, report.incomplete, inputs.register))
    val data =
      ReportData.of(
        report,
        year,
        options.labels,
        today,
        options.keep,
        options.history != HistoryChoice.Off,
        fingerprint
      )
    val ofYear = year.fold(Map.empty)(of =>
      Map(
        ReportFile -> Report.wiki(of, report, inputs.rules, options.labels, today),
        TotalsFile -> Report.totals(of)
      )
    )
    (data.text, ofYear)

  private def written(
      options: Options,
      report: Counted,
      inputs: Inputs,
      fingerprint: Map[String, String]
  ): Outcome =
    val out = options.out
    val differences = report.counts.flatMap(_.differences)
    val table = report.mark + Decisions.table(differences, inputs.decisions)
    try
      // Looked at again, as late as can be: a person may have written in it meanwhile.
      val earlier = earlierDifferences(out)
      val changed = earlier.nonEmpty && earlier != inputs.earlier
      val lost = !changed && earlier.nonEmpty &&
        !holdsOnly(out.resolve(DifferencesFile), inputs.decisions, inputs.typedNames)
      val before = s"$EarlierDifferences-${FileTime.format(report.countedOn)}"
      val kept = Option.when(lost) {
        val aside = ReportFiles.freeName(out, before)
        // Without REPLACE_EXISTING, so that no file is ever written over.
        Files.copy(out.resolve(DifferencesFile), out.resolve(aside)): Unit
        aside
      }
      val (data, ofYear) = dataAndYear(options, report, inputs, fingerprint)
      val files = Map(
        ActivitiesFile -> Report.activities(report),
        NotesFile -> Report.notes(report, kept),
        PeopleFile -> Report.people(report),
        RetentionFile -> Report.retention(report.retention)
      ) ++ ofYear
      val (name, seen) =
        if changed then (ReportFiles.freeName(out, NewDifferences), None)
        else (DifferencesFile, earlier)
      tell(RunEvent.Writing)
      val shared = SharedTable(name, table, seen, before, NewDifferences)
      val moved =
        try Right(ReportFiles.write(out, files, ReportData.FileName -> data, shared))
        catch case e: IOException => Left(unwritten(e, kept))
      moved match
        case Left(events) =>
          events.foreach(tell)
          Outcome.Incomplete
        case Right(written) =>
          ofTable(written).foreach(tell)
          kept.foreach(aside => tell(RunEvent.DecisionsKept(aside)))
          val old =
            OfTheYear.filter(name => !files.contains(name) && Files.exists(out.resolve(name)))
          if old.nonEmpty then tell(RunEvent.OfEarlierRun(old))
          tell(RunEvent.Written)
          if report.hasFailures then Outcome.Incomplete else Outcome.Done
    catch
      case e: IOException =>
        unwritten(e, None).foreach(tell)
        Outcome.Incomplete

object Engine:

  /** Not the register's usual name, so that both may be in one folder. */
  private val ActivitiesFile = "activity-figures.tsv"
  private val NotesFile = "notes.txt"
  private val RetentionFile = "retention.tsv"
  private val ReportFile = "report.wiki"
  private val TotalsFile = "totals.tsv"

  /** The files that only a run with the affiliate's files writes. */
  private[metrics] val OfTheYear: Vector[String] = Vector(ReportFile, TotalsFile)

  /** The files of a report that name no account. */
  private[metrics] val OpenFiles: Vector[String] =
    ReportData.FileName +: OfTheYear :++ Vector(ActivitiesFile, RetentionFile, NotesFile)
  private[metrics] val PeopleFile = "local/people.tsv"

  /** The problems that advise the command line's options, so that another front end can tell them
    * and give its own advice.
    */
  private[metrics] val WouldWriteOver: String =
    "the run would write its report over this file: choose another --out"
  private[metrics] val WouldLose: String =
    "the report's folder holds decisions or notes that this run was not given and would lose: " +
      "pass this file with --decisions, or choose another --out"
  private[metrics] val DifferencesFile = "local/differences.tsv"
  private val NewDifferences = "local/differences-new"
  private val EarlierDifferences = "local/differences-before"

  /** The name of a file kept aside: its time, and its number when it is not the time's first. */
  private val KeptAside = """differences-before-(\d{8}-\d{6})(?:-(\d+))?\.tsv""".r
  private val FileTime =
    DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC)

  /** What is told of a report that could not be written. `kept` is the copy of the earlier
    * differences, which is told only when they were replaced: else they are still in their place.
    */
  private[metrics] def unwritten(error: IOException, kept: Option[String]): Vector[RunEvent] =
    def because(why: IOException) = RunEvent.NotWritten(SafeError.describe(why))
    error match
      case NotPutBack(aside, why)   => Vector(because(why), RunEvent.NotPutBack(aside))
      case LastNotMoved(table, why) =>
        ofTable(table) ++ kept.map(RunEvent.DecisionsKept(_)) :+ because(why)
      case other => Vector(because(other))

  /** What is told of the differences written: another name than theirs, and a file kept aside. */
  private def ofTable(written: TableWritten): Vector[RunEvent] =
    Option
      .when(written.name != DifferencesFile)(RunEvent.DifferencesChanged(written.name))
      .toVector ++
      written.kept.map(RunEvent.SavedMeanwhile(_))

  /** What the files of a run hold: the activities are the year's, `leftOut` are those with days in
    * it that count in another, and `register` has all. `earlier` is the report folder's differences
    * as [[earlierDifferences]] found them, and `typedNames` is how the accounts' names were read.
    */
  private final case class Inputs(
      activities: Vector[Activity],
      leftOut: Vector[(Activity, Int)],
      register: Register,
      affiliate: Option[Affiliate],
      rules: RuleBook,
      decisions: Vector[Decision],
      notPeople: Set[String],
      earlier: Option[ReportFiles.Content],
      typedNames: TypedNames,
      prefixesLeft: PrefixesLeft
  ):

    /** Every account that a file names. */
    def names: Set[String] =
      val listed = register.activities.flatMap(_.sources).map(_.reading).collect {
        case Reading.Accounts(_, names, _) => names
      }
      notPeople ++ listed.flatten ++ decisions.map(_.account)

  /** An activity's counts, and when the oldest answer used for them was read. */
  private final case class Answered(count: ActivityCount, oldest: Option[Instant])

  /** An activity that could not be counted, and why. */
  private final case class Uncounted(activity: Activity, why: Failure)

  /** An activity's lists, and the kept answers they came from, which its counting uses on. */
  private final case class Listed(cached: CachedReads, gathered: Collector.Gathered)

  /** The cohorts, the ids of the activities counted for them, and when the oldest answer used was
    * read.
    */
  private final case class Followed(
      cohorts: Cohorts,
      counted: Set[String],
      oldest: Option[Instant]
  )

  /** Whether the files of `plan` have some of the activity's edits, or tell of editors it names or
    * of pages proofread.
    */
  private def usesFiles(plan: HistoryPlan, activity: Activity, zone: ZoneId): Boolean =
    activity.historyWikis.exists(plan.covers(_, Period.of(activity, zone)))

  private def hasBegun(activity: Activity, options: Options, started: Instant): Boolean =
    !Period.of(activity, options.days).from.isAfter(started)

  /** What the differences in the report's folder hold; `None` when there is no such file. */
  private def earlierDifferences(out: Path): Option[ReportFiles.Content] =
    ReportFiles.content(out.resolve(DifferencesFile))

  /** Every problem for which a run with `options` would refuse, in the run's order, each with the
    * whole path of its file; none when the run would count. One is not found: decisions that
    * contradict one another only by what a wiki calls its user pages
    * ([[RunEvent.DecisionsDiffer]]). It asks no wiki, tells nothing and writes nothing.
    */
  def check(options: Options): Vector[ReadError] =
    inputs(options).left.getOrElse(Vector.empty)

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
    * be read. The file's accounts are read by `names`, as those of `decisions` were.
    */
  private def holdsOnly(file: Path, decisions: Vector[Decision], names: TypedNames): Boolean =
    val known = decisions.toSet
    Decisions
      .read(file)
      .toOption
      .flatMap(Decisions.named(_, names).toOption)
      .exists(_.forall(known))

  /** The problems of the file of decisions, which name no account. */
  private def contradicting(
      options: Options,
      on: Vector[(String, RuleName)]
  ): Vector[ReadError] =
    for
      file <- options.decisions.toVector
      (activity, rule) <- on
    yield problem(
      file,
      s"two rows on $activity and ${rule.id} decide differently for one account, whose name is " +
        "written with and without a prefix"
    )

  private def nameOf(file: Path): String = Option(file.getFileName).fold("")(_.toString)

  private def problem(file: Path, message: String): ReadError =
    ReadError(file.toString, None, None, message)

  /** The activities of the run's year, or that there is none. Without the `rules` they are those
    * that count in it whole by any rule, and one across the new year may be missing.
    */
  private def ofYear(
      options: Options,
      register: Register,
      rules: Checked[RuleBook]
  ): Checked[OfYear] =
    val year = options.year.toString
    val of = register.of(options.year, rules.getOrElse(RuleBook.BuiltIn))
    def none(why: String) = Left(
      Vector(problem(options.register, s"no activity counts in $year$why"))
    )
    if of.activities.isEmpty && of.leftOut.isEmpty then none("")
    else if rules.isLeft then Right(OfYear(of.activities.filterNot(_.crossesNewYear), Vector.empty))
    else if of.activities.isEmpty then
      val others = of.leftOut.map((activity, in) => s"${activity.id} (${in.toString})")
      none(
        ": by the rule year those with days in it count in another year: " + others.mkString(", ")
      )
    else Right(of)

  /** Every input of a run, or every problem of every file. */
  private def inputs(options: Options): Checked[Inputs] =
    // Taken before the files are read, so that no later change of it goes unseen.
    val earlier = earlierDifferences(options.out)
    val register = Register.read(options.register)
    val all = register.fold(_ => Vector.empty, _.activities)
    val rules = options.rules.fold(Right(RuleBook.BuiltIn)) { file =>
      val parts = register.fold(_ => Map.empty, _.parts)
      val read = RuleBook.read(file, all.map(_.id).toSet, all.map(_.programme).toSet, parts)
      // Without the register's ids every scope would seem wrong.
      if register.isRight then read
      else read.left.map(_.filterNot(_.column.contains(RuleBook.ScopeColumn)))
    }
    val year = register.flatMap(read => ofYear(options, read, rules))
    val decisions = options.decisions.fold(Right(Vector.empty))(Decisions.read)
    val affiliate = options.affiliate.fold[Checked[Option[Affiliate]]](Right(None))(files =>
      Affiliate.read(files.programmes, files.directions, files.targets).map(Some(_))
    )
    val unknownProgrammes = for
      activities <- year.toOption.map(_.activities).toVector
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
      chosen <- year
      whole <- register
      of <- affiliate
      book <- rules
      decided <- decisions
      excluded <- notPeople
    yield Inputs(
      chosen.activities,
      chosen.leftOut,
      whole,
      of,
      book,
      decided,
      excluded,
      earlier,
      TypedNames.of(Vector.empty),
      PrefixesLeft.Nothing
    )
    if problems.isEmpty then read else Left(problems)

  private def names(file: Path): Checked[Set[String]] =
    InputFile
      .names(file, InputFile.TheFile, "the list of names that are not people cannot be read")
      .left
      .map(why => Vector(problem(file, why)))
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
    val replaced =
      Vector(ActivitiesFile, NotesFile, PeopleFile, RetentionFile, ReportData.FileName) ++
        options.affiliate.toVector.flatMap(_ => OfTheYear)
    val lost = others.filter(written(replaced :+ DifferencesFile)) ++
      options.decisions.filter(written(replaced))
    lost.distinct.map(problem(_, WouldWriteOver))

  private def isSame(one: Path, other: Path): Boolean =
    Files.exists(one) && Files.exists(other) && Files.isSameFile(one, other)

  /** The folder's differences or, when they are missing, the last file kept aside: a run that was
    * stopped after it moved them there left them so.
    */
  private[metrics] def lastDifferences(out: Path): Option[Path] =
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
        .filter(earlier =>
          options.decisions.isEmpty && !holdsOnly(
            earlier,
            Vector.empty,
            TypedNames.of(Vector.empty)
          )
        )
        .map(problem(_, WouldLose))
        .toVector
