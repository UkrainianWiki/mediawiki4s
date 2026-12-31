package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import java.io.IOException
import java.nio.file.{Files, Path}
import java.time.format.DateTimeFormatter
import java.time.{Duration, Instant, LocalDate, ZoneId, ZoneOffset}
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicReference

import scala.jdk.CollectionConverters.*
import scala.util.Using
import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.metrics.count.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.*
import ua.org.wikimedia.mediawiki4s.bots.{FanOut, SafeError}
import ua.org.wikimedia.mediawiki4s.dumps.Http
import ua.org.wikimedia.mediawiki4s.dumps.history.HistoryVersion
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** How a run ended. */
enum Outcome:
  /** Every activity was counted and the report written. */
  case Done

  /** An activity could not be counted or was skipped, or the report could not be written. */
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

  /** A person skipped activities, and the year has a report already, so nothing was written: the
    * `report` can still be.
    */
  case Held(report: HeldReport)

  /** A person skipped activities and none was counted, so there is nothing to write. */
  case NothingCounted

/** A run of the bot over `wikis`: reads the input files, counts each activity of the year and
  * writes the report. The edits come from the files of `history` where it has them. It tells what
  * happens through `tell`, from several threads at once, and no event of it names an account. For
  * the sizes of the categories, which only show how far it is, it waits `patience` at most; without
  * any it does not ask for them, for whoever does not show it.
  */
final class Engine(
    wikis: Wikis,
    history: HistorySource,
    tell: RunEvent => Unit,
    now: () => Instant,
    patience: Option[Duration],
    control: Option[RunControl]
):
  import Engine.*

  /** One in which nobody skips anything. */
  def this(
      wikis: Wikis,
      history: HistorySource,
      tell: RunEvent => Unit,
      now: () => Instant,
      patience: Duration
  ) = this(wikis, history, tell, now, Some(patience), None)

  /** One that waits for the sizes as long as [[Engine.SizesPatience]]. */
  def this(wikis: Wikis, history: HistorySource, tell: RunEvent => Unit, now: () => Instant) =
    this(wikis, history, tell, now, Engine.SizesPatience)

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
            counted(options, read, started, From(fingerprint, asWritten))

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
      val reads = CachedReads(wikis, options.cache, now, options.keep)
      if asked.nonEmpty then tell(RunEvent.AskingUserPages)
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
      from: From
  ): Outcome =
    val (begun, later) = inputs.activities.partition(hasBegun(_, options, started))
    val cohorts = Retention
      .cohorts(inputs.register, options.year)
      .filter(hasBegun(_, options, started))
    // Those that the year does not count, or not whole: they are counted for their cohort alone.
    val apart = cohorts.filterNot(begun.toSet)
    val all = begun ++ apart
    // Before they are told, so that a person who is shown one can skip it.
    control.foreach(_.begin(all.map(unitOf(_, apart.toSet)), tell))
    tell(
      RunEvent.Begun(
        begun.map(activity => BegunActivity(activity.id, activity.name, activity.programme)),
        inputs.affiliate.fold(Vector.empty)(_.places)
      )
    )
    // Known once the activities that are typed alone are counted.
    val planned = AtomicReference(Option.empty[HistoryPlan])
    val soFar = SoFar { found =>
      def data(skipped: Set[String]) =
        val results = begun.map(activity =>
          found.getOrElse(activity, Left(Uncounted(activity, notYet(activity, skipped))))
        )
        val report =
          reported(options, inputs, planned.get, started, results, later, Followed.Nobody)
        val (data, _) = dataOf(options, report, inputs, from.asRead)
        data
      val counts = found.values.flatMap(_.toOption).map(_.count).toVector
      control.foreach(_.tellSoFar(CountSoFar(found.size, data, counts)))
    }
    soFar.begin()
    val sizes = AnswerSizes()
    val counting = RunCount(options, inputs, started, apart.toSet, cohorts, soFar, sizes)
    def stages(first: Option[RunStage]): Unit =
      val later = Option.when(cohorts.nonEmpty)(RunStage.Later)
      tell(
        RunEvent.Stages((first ++ Vector(RunStage.Counting) ++ later).toVector :+ RunStage.Writing)
      )
    try
      // They ask no wiki and no file, so nothing is waited for.
      val typed = counting.typed(all.filter(isTyped))
      // Before the files are downloaded: a closed tunnel is told at once. A repeated count may have
      // all its answers and need none.
      if !options.keep then
        val later = Retention.asked(cohorts, inputs.register, options.days, started)
        wikis.ready((all.flatMap(_.workWikis) ++ later).distinct)
      val needed = needs(all, options, started)(_.historyWikis)
      // Before anything is read, so that a run that cannot have its files stops early.
      val plan = history.plan(
        options.history,
        needed,
        needs(all, options, started)(_.editWikis).keySet,
        needs(all, options, started)(_.proofreadWikis).keySet,
        Retention.windows(cohorts, options.days, started),
        lacking =>
          val download = Option.when(lacking)(RunStage.Download)
          stages(download)
          download.foreach(begin)
      )
      if plan.isEmpty then stages(None)
      planned.set(plan)
      val (read, indexes) = counting.inGroups(all, typed, plan)
      val counts = typed ++ read
      val results = begun.map(counts)
      val files = plan.map(_.version -> indexes)
      if cohorts.nonEmpty then begin(RunStage.Later)
      val retention =
        followed(cohorts.map(counts), apart, files, options, inputs, started, sizes)
      tell(RunEvent.AnswersUsed(sizes.saved, sizes.asked))
      val report = reported(options, inputs, plan, started, results, later, retention)
      ended(options, report, inputs, from)
    catch
      case refused: HistoryRefused =>
        tell(RunEvent.NoHistory(refused.line))
        Outcome.NoHistory(refused.line)
      case refused: ReplicaRefused =>
        tell(RunEvent.NoReplicas(refused.line))
        Outcome.NoReplicas(refused.line)

  /** Why the activity is not counted while the run goes on. */
  private def notYet(activity: Activity, skipped: Set[String]): Failure =
    if skipped(activity.id) then Failure.Skipped else Failure.Waiting

  /** Writes the report, unless a person skipped some of its activities: then a report that the year
    * has already is left for the person to replace, and one of nothing is not made.
    */
  private def ended(
      options: Options,
      report: Counted,
      inputs: Inputs,
      from: From
  ): Outcome =
    if report.isPartial && report.counts.isEmpty then Outcome.NothingCounted
    else if report.isPartial && hasReport(options.out) then
      val (data, _) = dataAndYear(options, report, inputs, from.asRead)
      Outcome.Held(HeldReport(data, written(options, report, inputs, from.asWritten, _)))
    else written(options, report, inputs, from.asWritten, tell)

  /** What `activity` is in the run, where those `apart` are counted for their cohort alone. */
  private def unitOf(activity: Activity, apart: Set[Activity]): RunUnit =
    RunUnit(activity.id, apart(activity))

  /** Tells an event of the unit, unless a person has skipped it or put it off. */
  private def tellOf(unit: RunUnit)(event: RunEvent): Unit =
    control.fold(tell(event))(_.told(unit, event))

  /** Tells that a stage begins that does not go by activities. */
  private def begin(stage: RunStage): Unit = tell(RunEvent.StageBegun(stage, Vector.empty))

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

  /** The counting of the activities of one run, which began at `started`: those `apart` are counted
    * for their cohort alone, and are told so, while each of the year is added to `soFar` as it is
    * counted. `cohorts` are those whose editors are followed.
    */
  private final class RunCount(
      options: Options,
      inputs: Inputs,
      started: Instant,
      apart: Set[Activity],
      cohorts: Vector[Activity],
      soFar: SoFar,
      sizes: AnswerSizes
  ):
    // Fair, so that the groups have their passes in the order in which they come to them.
    private val onePass = Semaphore(1, true)

    /** Those that may have editors to follow. */
    private val followed = cohorts.filterNot(isTyped).map(unit)

    /** The counts of the `activities` that are typed alone, but for one that a person put off. */
    def typed(activities: Vector[Activity]): Counts =
      oneByOne(activities, Vector.empty, waits = false)(whole(_, () => CategorySizes.Unknown))

    /** The counts of `all` the activities but those `counted`, or why one has none, and what was
      * picked of the files of `plan`, by the wiki. The groups that share no wiki go on at once. The
      * first of them to fail, as one whose files cannot be read does, ends the others.
      */
    def inGroups(
        all: Vector[Activity],
        counted: Counts,
        plan: Option[HistoryPlan]
    ): (Counts, Map[String, EditIndex]) =
      val groups = sharingWikis(all)
      val inTurn = groups.map(_.map(unit))
      val categories = categorySizes(all, options)
      try
        tell(RunEvent.InTurn(inTurn))
        categories.begin(patience.getOrElse(Duration.ZERO))
        plan.foreach(files => tell(RunEvent.Passes(groups.flatMap(passOf(files, _)))))
        tell(RunEvent.StageBegun(RunStage.Counting, inTurn))
        val each = ox.par(
          groups
            .map(_.filterNot(counted.contains))
            .map(group => () => ofGroup(group, plan, () => categories.known))
        )
        val (counts, indexes) = each.toVector.unzip
        (counts.flatten.toMap, indexes.flatten.toMap)
      finally categories.close()

    /** The counts of the activities of one group, and what was picked of the files of its wikis:
      * first the lists of those that need the files are read, then these, and then each is counted.
      * The files ask nothing of a wiki, so those that need none are counted meanwhile, as far as
      * they were not put off.
      */
    private def ofGroup(
        group: Vector[Activity],
        plan: Option[HistoryPlan],
        categories: () => CategorySizes
    ): (Counts, Map[String, EditIndex]) =
      plan.flatMap(files => passOf(files, group).map(files -> _)) match
        case None =>
          (oneByOne(group, Vector.empty, waits = true)(whole(_, categories)), Map.empty)
        case Some((files, pass)) =>
          val (byFiles, byWikis) = group.partition(usesFiles(files, _, options.days))
          // Those that need no files are counted already while only lists are left that were put off.
          val first = oneByOne(byFiles, byWikis, waits = true)(activity =>
            if byFiles.contains(activity) then listsOf(files, activity, categories).map(Left(_))
            else whole(activity, categories).map(Right(_))
          )
          val lists: Map[Activity, Either[Uncounted, Listed]] = first.collect {
            case (activity, Right(Left(listed)))                     => activity -> Right(listed)
            case (activity, Left(why)) if byFiles.contains(activity) => activity -> Left(why)
          }
          val early: Counts = first.collect {
            case (activity, Right(Right(counted)))                   => activity -> Right(counted)
            case (activity, Left(why)) if byWikis.contains(activity) => activity -> Left(why)
          }
          val (indexes, beside) = ox.par(
            picked(files, pass, lists.values.flatMap(_.toOption).toVector),
            oneByOne(byWikis.filterNot(early.contains), Vector.empty, waits = false)(
              whole(_, categories)
            )
          )
          val meanwhile = early ++ beside
          val left = group.filterNot(meanwhile.contains)
          val rest = oneByOne(left, Vector.empty, waits = true)(activity =>
            lists
              .get(activity)
              .fold(whole(activity, categories))(_.flatMap(byIndexes(files, indexes, _)))
          )
          (meanwhile ++ rest, indexes)

    /** The pass that the `group` needs over the `files`; `None` when none of it is read from them.
      */
    private def passOf(files: HistoryPlan, group: Vector[Activity]): Option[HistoryPass] =
      val byFiles = group.filter(usesFiles(files, _, options.days))
      Option.when(byFiles.nonEmpty) {
        val wikis = group.flatMap(_.historyWikis).distinct.filter(files.parts.contains).sorted
        HistoryPass(wikis, byFiles.map(unit), history.bytes(files, wikis))
      }

    /** What the files of the wikis of `pass` have for the activities `listed` and, for every cohort
      * of the run, in the windows of `files`: all of it is asked at once, so that each wiki's files
      * are read once in a run. It waits for the passes of the groups that came before.
      */
    private def picked(
        files: HistoryPlan,
        pass: HistoryPass,
        listed: Vector[Listed]
    ): Map[String, EditIndex] =
      val editors = for
        wiki <- pass.wikis
        period <- files.windows.getOrElse(wiki, Vector.empty)
      yield Map(wiki -> Wanted.editorsIn(period))
      val wanted = listed.map(_.gathered.wanted) ++ editors
      if history.areKept(files, pass.wikis, wanted, options.cache) then
        tell(RunEvent.PassKept(pass.wikis))
      onePass.acquire()
      try
        // Nobody is left to count by them or to follow.
        val indexes: Map[String, EditIndex] =
          if control.exists(_.hasNothingLeft(pass.units ++ followed)) then Map.empty
          else
            tell(RunEvent.PassBegun(pass.wikis))
            history.read(
              files,
              wanted,
              options.cache,
              (done, of) => tell(RunEvent.PassMeasured(pass.wikis, done, of))
            )
        // Told before the next pass can begin.
        tell(RunEvent.PassEnded(pass.wikis))
        indexes
      finally onePass.release()

    private def unit(activity: Activity): RunUnit = unitOf(activity, apart)

    private def isOfYear(activity: Activity): Boolean = !apart(activity)

    /** What `act` gives for the activity, whose turn it is, or why it fails. */
    private def attempt[A](activity: Activity)(act: => A): Either[Uncounted, A] =
      attempted(activity, unit(activity)) {
        tellOf(unit(activity))(RunEvent.ActivityBegun(unit(activity)))
        act
      }

    /** The `result` of the activity, which is over with it. */
    private def ended(
        activity: Activity,
        result: Either[Uncounted, Answered]
    ): Either[Uncounted, Answered] =
      if isOfYear(activity) then soFar.add(activity, result)
      result

    private def stepsOf(activity: Activity, categories: CategorySizes): StepCounter =
      StepCounter(
        activity,
        categories,
        now,
        steps => tellOf(unit(activity))(RunEvent.ActivitySteps(unit(activity), steps))
      )

    private def answers(steps: StepCounter): CachedReads =
      CachedReads(wikis.tellingTo(steps), options.cache, now, options.keep, steps.kept, sizes)

    private def collector(of: Wikis, activity: Activity, steps: StepCounter): Collector =
      Collector(
        of,
        inputs.rules,
        inputs.decisions,
        inputs.notPeople,
        // Who is followed for a cohort alone needs no contest's page.
        Option.when(isOfYear(activity))(started),
        options.days,
        steps
      )

    private def count(activity: Activity, cached: CachedReads)(collected: Collected): Answered =
      val counts = Rules.count(collected, inputs.rules.of(activity), inputs.decisions)
      val answered = Answered(counts, cached.oldestRead)
      tellOf(unit(activity))(
        if isOfYear(activity) then
          val notFinal = counts.isNotFinal(isOpen(answered, options, started))
          val marks = Marks.ofActivity(counts, notFinal)
          RunEvent.Counted(activity.id, FigureData.of(counts), marks)
        else RunEvent.CohortCounted(activity.id)
      )
      answered

    /** The lists of an activity that is then counted from the `files`. */
    private def listsOf(
        files: HistoryPlan,
        activity: Activity,
        categories: () => CategorySizes
    ): Either[Uncounted, Listed] =
      val lists = attempt(activity) {
        val steps = stepsOf(activity, categories())
        val cached = answers(steps)
        val gathered =
          collector(cached, activity, steps)
            .gather(activity, files.covers(_, Period.of(activity, options.days)))
        tellOf(unit(activity))(
          if isOfYear(activity) then RunEvent.ListsRead(activity.id, gathered.listed)
          else RunEvent.CohortListsRead(activity.id)
        )
        Listed(cached, gathered, steps)
      }
      lists.left.foreach(why => ended(activity, Left(why)))
      lists

    /** The counts of the activity whose lists are `listed`, from what was picked of the `files`. */
    private def byIndexes(
        files: HistoryPlan,
        indexes: Map[String, EditIndex],
        listed: Listed
    ): Either[Uncounted, Answered] =
      val activity = listed.gathered.activity
      val counted = attempt(activity) {
        val reads = HistoryReads(listed.cached, indexes, files.version.until)
        val collected = collector(reads, activity, listed.steps).collect(listed.gathered)
        val unsized = Note.told(reads.articlesAskedOfWiki)(Note.Unsized(_))
        count(activity, listed.cached)(collected.copy(notes = collected.notes ++ unsized))
      }
      ended(activity, counted)

    /** The counts of the activity, whose lists are read here too, from the wikis alone. */
    private def whole(
        activity: Activity,
        categories: () => CategorySizes
    ): Either[Uncounted, Answered] =
      val counted = attempt(activity) {
        val steps = stepsOf(activity, categories())
        val cached = answers(steps)
        count(activity, cached)(collector(cached, activity, steps).collect(activity))
      }
      ended(activity, counted)

    /** What `act` gives for each of the `activities`, one after another, in their order unless a
      * person has changed it. While all that are left were put off it `waits` for the person, or
      * else it gives the others.
      */
    private def oneByOne[A](
        activities: Vector[Activity],
        beside: Vector[Activity],
        waits: Boolean
    )(
        act: Activity => Either[Uncounted, A]
    ): Map[Activity, Either[Uncounted, A]] = control match
      case None           => activities.map(activity => activity -> act(activity)).toMap
      case Some(ofPerson) =>
        val byUnit = (activities ++ beside).map(activity => unit(activity) -> activity).toMap
        ofPerson
          .inTurn(activities.map(unit), beside.map(unit), waits)(one => act(byUnit(one)))
          .map { (one, found) =>
            val activity = byUnit(one)
            activity -> found.getOrElse(Left(Uncounted(activity, Failure.Skipped)))
          }

  /** Asks how large the categories of `activities` are, one question for each wiki, each on a
    * thread of its own; what is known of them is told as [[sizesTold]] tells it. They only show how
    * far the run is, so nothing fails or waits long for them: a wiki that does not answer tells
    * none. Without `patience` none is asked.
    */
  private def categorySizes(activities: Vector[Activity], options: Options): SizeQuestions =
    val byWiki = patience.toVector
      .flatMap(_ => activities)
      .flatMap(_.sources)
      .flatMap(CategorySizes.categoryOf)
      .distinct
      .groupMap((wiki, _) => wiki)((_, title) => title)
    // Its own, so that no activity seems older by them.
    val cached = CachedReads(wikis, options.cache, now, options.keep)
    SizeQuestions.asking(byWiki, sizesTold(activities, _))(cached(_).categorySizes(_))

  /** Tells how much the lists of `activities` have by the `categories` known. First it tells the
    * activities of which only some rows are known: the size told of these is then the least that
    * they can have.
    */
  private def sizesTold(activities: Vector[Activity], categories: CategorySizes): Unit =
    val whole = activities.flatMap(of => categories.of(of).map(of.id -> _))
    val least = activities.flatMap(of => categories.atLeast(of).map(of.id -> _))
    tell(RunEvent.SizesInPart(least.map((id, _) => id).toSet))
    tell(RunEvent.SizesKnown((whole ++ least).toMap))

  /** What `act` gives, or why it fails, which is told of the `unit` that the activity is in the
    * run. An interrupt is no failure of it, whatever a reader made of that.
    */
  private def attempted[A](activity: Activity, unit: RunUnit)(act: => A): Either[Uncounted, A] =
    try Right(act)
    catch
      case refused: ReplicaRefused            => throw refused
      case NonFatal(e) if Http.interrupted(e) => throw InterruptedException()
      case NonFatal(e)                        =>
        val failure = Failure.of(e)
        tellOf(unit)(
          if unit.ofCohort then RunEvent.CohortNotCounted(activity.id, failure.why)
          else RunEvent.NotCounted(activity.id, failure)
        )
        Left(Uncounted(activity, failure))

  /** The kept answers, one for each activity, so that it knows the oldest used for that activity
    * alone.
    */
  private def answersFor(options: Options, sizes: AnswerSizes): CachedReads =
    CachedReads(wikis, options.cache, now, options.keep, (_, _) => (), sizes)

  /** The cohorts of the activities in `counts`: who edited later is told by what was picked of the
    * edit history `files`, and by the wikis for the rest.
    */
  private def followed(
      counts: Vector[Either[Uncounted, Answered]],
      apart: Vector[Activity],
      files: Option[(HistoryVersion, Map[String, EditIndex])],
      options: Options,
      inputs: Inputs,
      started: Instant,
      sizes: AnswerSizes
  ): Followed =
    val (uncounted, answered) = counts.partitionMap(identity)
    val following = Following(
      inputs.register,
      inputs.rules,
      () => answersFor(options, sizes),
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

  /** The report as data, and the files of the year as a whole; none of these when the run was given
    * no programmes.
    */
  private def dataAndYear(
      options: Options,
      report: Counted,
      inputs: Inputs,
      fingerprint: Map[String, String]
  ): (ReportData, Map[String, String]) =
    val (data, year) = dataOf(options, report, inputs, fingerprint)
    val ofYear = year.fold(Map.empty)(of =>
      Map(
        ReportFile ->
          Report.wiki(of, report, inputs.rules, options.labels, dayOf(report, options)),
        TotalsFile -> Report.totals(of)
      )
    )
    (data, ofYear)

  /** The day on which the report was counted. */
  private def dayOf(report: Counted, options: Options): LocalDate =
    LocalDate.ofInstant(report.countedOn, options.days)

  /** The report as data, and the year it is of when the run was given programmes. */
  private def dataOf(
      options: Options,
      report: Counted,
      inputs: Inputs,
      fingerprint: Map[String, String]
  ): (ReportData, Option[YearCount]) =
    val year =
      inputs.affiliate.map(Year.count(report.counts, _, report.incomplete, inputs.register))
    val data =
      ReportData.of(
        report,
        year,
        options.labels,
        dayOf(report, options),
        options.keep,
        options.history != HistoryChoice.Off,
        fingerprint
      )
    (data, year)

  private def written(
      options: Options,
      report: Counted,
      inputs: Inputs,
      fingerprint: Map[String, String],
      tell: RunEvent => Unit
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
        try Right(ReportFiles.write(out, files, ReportData.FileName -> data.text, shared))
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

  /** How long a run waits for the sizes of the categories before it goes on without those that have
    * not come: a wiki that answers does so sooner.
    */
  val SizesPatience: Duration = Duration.ofSeconds(3)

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

  /** What a run counts from, as [[Fingerprint]] has it: `asRead` as the files were when it began,
    * and `asWritten` as they are once it has written its report, whose differences may be the file
    * of its decisions. A report that is not written goes by the first.
    */
  private final case class From(asRead: Map[String, String], asWritten: Map[String, String])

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

  /** What came of activities. */
  private type Counts = Map[Activity, Either[Uncounted, Answered]]

  /** An activity's counts, and when the oldest answer used for them was read. */
  private final case class Answered(count: ActivityCount, oldest: Option[Instant])

  /** An activity that could not be counted, and why. */
  private final case class Uncounted(activity: Activity, why: Failure)

  /** An activity's lists, and the kept answers they came from, which its counting uses on. */
  private final case class Listed(
      cached: CachedReads,
      gathered: Collector.Gathered,
      steps: StepCounter
  )

  /** The cohorts, the ids of the activities counted for them, and when the oldest answer used was
    * read.
    */
  private final case class Followed(
      cohorts: Cohorts,
      counted: Set[String],
      oldest: Option[Instant]
  )

  private object Followed:

    /** Nobody was looked for. */
    val Nobody: Followed = Followed(Cohorts.Nobody, Set.empty, None)

  /** What is counted of the year while the run goes on; `tell` is given all of it each time that
    * there is more.
    */
  private final class SoFar(tell: Map[Activity, Either[Uncounted, Answered]] => Unit):
    private val found =
      AtomicReference(Map.empty[Activity, Either[Uncounted, Answered]])

    /** Tells that nothing is counted. */
    def begin(): Unit = tell(found.get)

    /** Adds what the count of `activity` gave, unless it is there. */
    def add(activity: Activity, result: Either[Uncounted, Answered]): Unit =
      if !found.get.contains(activity) then tell(found.updateAndGet(_.updated(activity, result)))

  /** Whether the files of `plan` have some of the activity's edits, or tell of editors it names or
    * of pages proofread.
    */
  private def usesFiles(plan: HistoryPlan, activity: Activity, zone: ZoneId): Boolean =
    activity.historyWikis.exists(plan.covers(_, Period.of(activity, zone)))

  /** Whether counting the activity asks no wiki and no file, as all of it is entered by hand. */
  private def isTyped(activity: Activity): Boolean =
    activity.sources.forall(source =>
      source.reading match
        case Reading.Typed(_, _) => true
        case _                   => false
    )

  private def hasBegun(activity: Activity, options: Options, started: Instant): Boolean =
    !Period.of(activity, options.days).from.isAfter(started)

  /** Whether the folder `out` has any file of a report. */
  private def hasReport(out: Path): Boolean =
    (OpenFiles ++ Vector(PeopleFile, DifferencesFile)).exists(name =>
      Files.exists(out.resolve(name))
    )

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
      for
        read <- Affiliate.read(files.programmes, files.directions, files.targets.map(_.file))
        compared <- files.targets.fold(Right(read))(read.comparedWith(options.year, _))
      yield Some(compared)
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
      .flatMap(files => Vector(files.programmes, files.directions) ++ files.targets.map(_.file))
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
