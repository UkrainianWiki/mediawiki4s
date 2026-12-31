package ua.org.wikimedia.mediawiki4s.bots.oversight.run

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.*
import ua.org.wikimedia.mediawiki4s.bots.oversight.find.{FindOptions, Finder, SiteFindings}
import ua.org.wikimedia.mediawiki4s.bots.oversight.plan.*
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.*
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.{Display, Matcher, Sensitive}
import ua.org.wikimedia.mediawiki4s.bots.oversight.write.{
  Applier,
  LockResult,
  SiteOutcome,
  Verification,
  Verifier
}
import ua.org.wikimedia.mediawiki4s.cli.{StopSignal, UsageError}
import ua.org.wikimedia.mediawiki4s.session.{UserInfo, UserRight}

/** One interactive run of the bot over the ports: read the strings, open the wikis, optionally stop
  * the account first, find, plan, show the plan masked, ask, apply (the global lock first, then
  * every wiki at once), verify, report. It asks and tells through an [[Operator]] and ends with a
  * [[RunResult]], told to the operator last and returned; it prints nothing itself and knows no
  * exit code.
  *
  * What it gives the operator: wiki ids, numeric ids, counts, part and reason names, outcome codes,
  * `SafeError` descriptions, and the clean edits' titles and previews masked by the sensitive
  * matcher (the name too, at every level but `NotSensitive`). An error reaches the operator only
  * through `SafeError.describe`, a [[UsageError]] by its fixed message. It never gives an
  * `ItemRef[?]`, a `Suppression[?]`, a `CleanEdit` or a request.
  */
object Run:

  /** `open` logs in to a wiki; `anonymous` reads it as anyone does; `central` reads and locks the
    * global account (needed with `--global` or `--lock`); `readersOf` and `writersOf` give one
    * reader and one writer per worker of an open wiki (the first reader is the one the
    * account-level reads use); `stop` is the operator's request to stop (Ctrl-C), read before each
    * unit of writes; `clock` gives the time the search starts.
    *
    * The writes are sent in write windows (`StopSignal.duringWrites`), which hold no prompt: the
    * stop-first stage's lock and blocks, the global lock sent at the confirmation, and the apply.
    * After a stop, nothing more is read, asked or written: a stop in the stop-first stage ends the
    * run before the search, every wiki `not searched` (`not searched; block log entry not hidden`
    * where the block was done and its own log entry not hidden); a stop at the confirmation's lock
    * leaves every wiki `not applied`; a stop in the apply skips the verification.
    */
  def apply(
      options: Options,
      operator: Operator,
      open: Site => OpenSite,
      anonymous: Site => SiteReader,
      central: Option[Central],
      readersOf: OpenSite => Vector[SiteReader],
      writersOf: OpenSite => Vector[SiteWriter],
      stop: StopSignal,
      clock: () => Instant
  ): RunResult =
    val run = RunSession(
      options,
      operator,
      open,
      anonymous,
      central,
      readersOf,
      writersOf,
      stop,
      clock
    )
    val result =
      try run.run()
      catch
        case e: UsageError => RunResult.Refused(UsageProblem.Usage(e.getMessage))
        case NonFatal(e)   => RunResult.Stopped(SafeError.describe(e))
    operator.finished(result)
    result

  /** The rights the operator's line shows per wiki. */
  private[oversight] val ShownRights: Vector[UserRight] = Vector(
    UserRight.Edit,
    UserRight.Block,
    UserRight.Suppressrevision,
    UserRight.Deletedtext,
    UserRight.Noratelimit,
    UserRight.Apihighlimits
  )

/** The steps of one [[Run]]. A step that ends the run early gives `Left` its result. */
private final class RunSession(
    options: Options,
    operator: Operator,
    open: Site => OpenSite,
    anonymous: Site => SiteReader,
    central: Option[Central],
    readersOf: OpenSite => Vector[SiteReader],
    writersOf: OpenSite => Vector[SiteWriter],
    stop: StopSignal,
    clock: () => Instant
):
  private val name = options.account
  private val texts = options.texts

  private def tell(event: RunEvent): Unit = operator.tell(event)

  private val stopTold = AtomicBoolean(false)

  /** Whether the operator asked the run to stop; the first time it has, [[RunEvent.RunStopped]] is
    * told.
    */
  private def halted(): Boolean =
    if stop.requested && stopTold.compareAndSet(false, true) then tell(RunEvent.RunStopped)
    stop.requested

  def run(): RunResult =
    if options.searchStrings then tell(RunEvent.SearchWarning)
    val outcome = for
      strings <- readStrings()
      sensitive = Sensitive(strings, name, options.level)
      _ <- Applier
        .checkTexts(texts, sensitive.metaMatcher)
        .left
        .map(field => RunResult.Refused(UsageProblem.TextMatches(field)))
      global <- globalAccount()
    yield work(sensitive, global)
    outcome.merge

  /** The strings: from the file, or from the operator, until an empty answer. */
  private def readStrings(): Either[RunResult, Vector[String]] =
    val read = options.stringsFile match
      case Some(path) =>
        // Only the read is the file's failure: an operator that fails to take the event fails
        // the run, as any other event does.
        val lines =
          try Right(Files.readAllLines(path, UTF_8).asScala.toVector)
          catch
            case NonFatal(e) =>
              Left(RunResult.Refused(UsageProblem.StringsFileUnreadable(SafeError.describe(e))))
        lines.foreach(_ => tell(RunEvent.StringsReadFromFile))
        lines
      case None => Right(operator.sensitiveStrings())
    read.flatMap { all =>
      val strings = all.filter(s => Matcher.normalised(s).nonEmpty)
      if strings.isEmpty then Left(RunResult.Refused(UsageProblem.NoStrings)) else Right(strings)
    }

  /** The global account and the operator's rights on the central wiki, with `--global` or `--lock`.
    */
  private def globalAccount(): Either[RunResult, Global] =
    if !options.global && !options.lock then Right(Global(None, Set.empty))
    else
      central match
        case None    => Left(RunResult.Refused(UsageProblem.Usage(NoCentral)))
        case Some(c) =>
          val account = c.account(name)
          val rights = c.rights
          if account.isEmpty then tell(RunEvent.NoGlobalAccount)
          Right(Global(account, rights))

  private val NoCentral = "--global and --lock need the central wiki"

  private def work(sensitive: Sensitive, global: Global): RunResult =
    val fromCentral =
      global.account.filter(_ => options.global).toVector.flatMap(a => a.attached ++ a.unattached)
    val sites = (fromCentral ++ options.sites).distinctBy(_.id)
    val unplaced = global.account
      .filter(_ => options.global)
      .toVector
      .flatMap(_.unplaced)
      .distinct
      .filterNot(id => sites.exists(_.id == id))
      .map(NotSearched(_, "no address on the central wiki"))
    if sites.isEmpty then RunResult.NoWiki
    else
      val opened = FanOut.run(sites, options.parallelism)(open)
      opened.collectFirst { case (_, Left(e: UsageError)) => e }.foreach(e => throw e)
      val ready = opened.collect { case (_, Right(o)) => o }
      val unopened = opened.collect { case (site, Left(e)) =>
        NotSearched(site.id, s"not opened, ${SafeError.describe(e)}")
      }
      ready.foreach(o => tell(RunEvent.LoggedIn(o.site.id, o.writers.size)))
      val stopped =
        if options.stopFirst then stopFirst(sensitive, global, ready) else StopFirst.None
      if halted() then stoppedFirst(stopped, sites.map(_.id) ++ unplaced.map(_.siteId))
      else
        val searched = search(sensitive, ready, stopped)
        val notSearched = unplaced ++ unopened ++ searched.failed
        val plan = planOf(sensitive, global, searched.inputs, global.rights)
        tell(RunEvent.PlanShown(planView(plan, sensitive, stopped, notSearched)))
        val toApply = confirm(plan, sensitive, global, searched, stopped)
        val applied = applyChosen(toApply, plan, sensitive, ready, searched, stopped)
        val checks = if halted() then Vector.empty else verify(applied, sensitive, global, searched)
        report(applied, checks, notSearched)

  /** The end of a run stopped in the stop-first stage: no plan, so no report and no plan saved; the
    * global lock when not done, and every wiki not searched (the global account's wikis without an
    * address too). A wiki whose block was done but whose block's own log entry was not hidden says
    * so: a rerun finds the account blocked and plans no block, so it would not hide the entry. The
    * lock's and each block's outcome were told as they came.
    */
  private def stoppedFirst(stopped: StopFirst, siteIds: Vector[String]): RunResult =
    val lock = stopped.lock
      .filter(_ != Outcome.Done)
      .map(o => Leftover(GlobalLock, Report.lockState(Some(o))))
    def entryLeft(siteId: String): Boolean =
      stopped.blocks.get(siteId).exists { sent =>
        sent.block == Outcome.Done && sent.entry.exists(_ != Outcome.Done)
      }
    val sites = siteIds.map { id =>
      Leftover(id, if entryLeft(id) then EntryNotHiddenState else NotSearchedState)
    }
    RunResult.Unfinished(lock.toVector ++ sites, planSaved = false)

  /** The stop alone (the global lock, the local blocks), planned from the accounts as they are now,
    * shown, and applied once the operator confirms.
    */
  private def stopFirst(sensitive: Sensitive, global: Global, ready: Vector[OpenSite]): StopFirst =
    val read = FanOut.each(ready, options.parallelism) { o =>
      val reader = readersOf(o).head
      AccountAndOperator(reader.account(name), reader.operator)
    }
    val inputs = ready.zip(read).flatMap {
      case (o, Right(found)) =>
        Some(SiteInput(emptyFindings(o.site, found.account), found.operator, 0))
      case (o, Left(e)) =>
        tell(RunEvent.CannotStopFirst(o.site.id, SafeError.describe(e)))
        None
    }
    val plan = planOf(sensitive, global, inputs, global.rights)
    val blocks = plan.sites.flatMap(_.stop)
    if plan.global.isEmpty && blocks.isEmpty then
      tell(RunEvent.NothingToStop)
      StopFirst.None
    else
      tell(RunEvent.StopFirstPlan(plan.global, blocks))
      if !operator.confirmStopFirst() then
        tell(RunEvent.NotStoppedFirst)
        StopFirst.None
      else
        val byId = ready.map(o => o.site.id -> o).toMap
        val blocking = plan.sites.filter(_.stop.isDefined)
        val (lock, done) = stop.duringWrites {
          val lock = plan.global.map(sendLock)
          val done = FanOut.each(blocking, options.parallelism) { sp =>
            val stopOnly = sp.copy(clean = Vector.empty, suppressions = Vector.empty)
            Applier.site(
              writersOf(byId(sp.site.id)),
              name,
              stopOnly,
              sensitive.textMatcher,
              texts,
              stop
            )
          }
          (lock, done)
        }
        val outcomes = blocking.zip(done).flatMap { (sp, result) =>
          val outcome =
            result.fold(e => Some(Outcome.Failed(SafeError.describe(e))), _.stop)
          val entry = result.toOption.flatMap(_.entry)
          for
            block <- sp.stop
            o <- outcome
          yield
            tell(RunEvent.StopFirstBlock(block, o, entry))
            sp.site.id -> BlockSent(o, entry)
        }
        StopFirst(
          lock,
          outcomes.toMap,
          inputs.map(i => i.findings.site.id -> i.findings.account).toMap
        )

  /** Sends the global lock and tells its outcome. */
  private def sendLock(lock: Stop.GlobalLock): Outcome =
    val outcome = Applier.global(central.get, name, lock, texts, stop)
    tell(RunEvent.GlobalLockSent(outcome))
    outcome

  /** The findings of every open wiki, each with the operator's rights there (told); the wikis whose
    * search failed, with the failure's safe description.
    */
  private def search(sensitive: Sensitive, ready: Vector[OpenSite], stopped: StopFirst): Searched =
    val startedAt = clock()
    val findOptions = FindOptions(options.since, options.searchStrings)
    val searched = FanOut.each(ready, options.parallelism) { o =>
      val readers = readersOf(o)
      val found = Finder.find(readers, sensitive, findOptions, startedAt)
      val reader = readers.head
      SiteInput(found, reader.operator, reader.oversighters)
    }
    val sites = ready.zip(searched).collect { case (o, Right(input)) =>
      // After a stop first, plan from the accounts as they were before it: the stop is the one
      // already shown, and whether the global hide covers a wiki depends on its earlier block.
      val account = stopped.accounts.getOrElse(o.site.id, input.findings.account)
      SearchedSite(o, input.copy(findings = input.findings.copy(account = account)))
    }
    val failed = ready.zip(searched).collect { case (o, Left(e)) =>
      NotSearched(o.site.id, SafeError.describe(e))
    }
    sites.foreach { s =>
      val rights = Run.ShownRights.map(r => RightShown(r.wire, s.input.operator.hasRight(r)))
      tell(RunEvent.RightsShown(s.open.site.id, rights))
    }
    Searched(sites, failed)

  private def planOf(
      sensitive: Sensitive,
      global: Global,
      inputs: Vector[SiteInput],
      centralRights: Set[String]
  ): Plan =
    Planner.plan(
      options.level,
      name,
      global.account,
      centralRights,
      inputs,
      sensitive.textMatcher,
      PlanOptions(stop = true, excluded = options.excluded)
    )

  /** The global lock still to send: planned and not done by a stop first. */
  private def pendingGlobal(plan: Plan, stopped: StopFirst): Option[Stop.GlobalLock] =
    plan.global.filter(_ => !stopped.lock.contains(Outcome.Done))

  /** Whether a wiki's plan still has something to send: a block not done by a stop first, a clean
    * edit or a suppression.
    */
  private def hasWork(sp: SitePlan, stopped: StopFirst): Boolean =
    sp.stop.exists(_ => !stopped.blockDone(sp.site.id)) ||
      sp.clean.nonEmpty || sp.suppressions.nonEmpty

  /** What the operator applies, asked and decided in this order:
    *
    *   - `apply?` ([[Operator.chooseApply]]): `No` applies nothing;
    *   - the global lock still to send: taken with `Yes`, asked about with `PerWiki`, and sent at
    *     once when taken, before anything is asked about a wiki;
    *   - when the lock was declined or is not done, every wiki is planned again without it (the
    *     author hidden item by item, the local blocks), which the operator is told; the plan shown
    *     relied on it;
    *   - the wikis with work: with `PerWiki` each is asked about, its new plan shown first when the
    *     wikis were planned again; with `Yes` each is taken, except one whose plan changed, which
    *     is shown and asked about. A wiki without work is taken too, so that it is verified.
    *
    * A wiki not taken is reported [[Report.NotApplied]], or, when its plan changed,
    * [[Report.DeclinedState]] or [[Report.LockNotDoneState]].
    */
  private def confirm(
      shown: Plan,
      sensitive: Sensitive,
      global: Global,
      searched: Searched,
      stopped: StopFirst
  ): Option[ToApply] =
    val pending = pendingGlobal(shown, stopped)
    val working = shown.sites.filter(hasWork(_, stopped))
    if pending.isEmpty && working.isEmpty then
      tell(RunEvent.NothingToApply)
      Some(ToApply(shown.sites.map(_.site.id).toSet, shown, stopped.lock, Declined.Nothing))
    else
      operator.chooseApply() match
        case ApplyChoice.No =>
          tell(RunEvent.NothingApplied)
          None
        case choice =>
          val perWiki = choice == ApplyChoice.PerWiki
          val taken = pending.isDefined && (!perWiki || operator.confirmGlobalLock())
          val lockOutcome = pending.filter(_ => taken).map(l => stop.duringWrites(sendLock(l)))
          if halted() then
            // Nothing more is asked or written: every wiki is left as it is.
            val left = shown.sites.map(_.site.id -> Report.NotApplied).toMap
            Some(ToApply(Set.empty, shown, lockOutcome.orElse(stopped.lock), Declined(None, left)))
          else
            confirmSites(shown, sensitive, global, searched, stopped, pending, perWiki, lockOutcome)

  /** The rest of [[confirm]] once the global lock is decided (and sent when taken). */
  private def confirmSites(
      shown: Plan,
      sensitive: Sensitive,
      global: Global,
      searched: Searched,
      stopped: StopFirst,
      pending: Option[Stop.GlobalLock],
      perWiki: Boolean,
      lockOutcome: Option[Outcome]
  ): Option[ToApply] =
    val taken = lockOutcome.isDefined
    val declined = pending.isDefined && !taken
    val notDone = lockOutcome.exists(_ != Outcome.Done)
    val replan = if declined then Some(ReplanReason.LockDeclined)
    else if notDone then Some(ReplanReason.LockNotDone)
    else None
    replan.foreach(reason => tell(RunEvent.Replanned(reason)))
    val plan = replan match
      case None                            => shown
      case Some(ReplanReason.LockDeclined) =>
        planOf(sensitive, global, searched.inputs, Set.empty)
      case Some(ReplanReason.LockNotDone) =>
        planOf(sensitive, global, searched.inputs, Set.empty).copy(global = shown.global)
    def changed(sp: SitePlan) = !shown.sites.contains(sp)
    val (idle, withWork) = plan.sites.partition(!hasWork(_, stopped))
    val accepted = withWork.filter { sp =>
      if perWiki || changed(sp) then
        if replan.isDefined then tell(RunEvent.SitePlanShown(siteView(sp, sensitive, stopped)))
        operator.confirmSite(sp.site.id)
      else true
    }
    val chosen = (idle ++ accepted).map(_.site.id).toSet
    val left = withWork.filterNot(accepted.contains).map { sp =>
      val state =
        if !changed(sp) then Report.NotApplied
        else if declined then Report.DeclinedState
        else Report.LockNotDoneState
      sp.site.id -> state
    }
    val lockState = lockOutcome.orElse(stopped.lock)
    val unapplied = Declined(pending.filter(_ => declined), left.toMap)
    Some(ToApply(chosen, plan, lockState, unapplied))

  /** Every chosen wiki at once (the global lock was sent when the operator took it); a block
    * already done by a stop first is not sent again and keeps its outcome, also on a wiki not
    * applied or not searched.
    */
  private def applyChosen(
      toApply: Option[ToApply],
      shown: Plan,
      sensitive: Sensitive,
      ready: Vector[OpenSite],
      searched: Searched,
      stopped: StopFirst
  ): Applied =
    val plan = toApply.fold(shown)(_.plan)
    val chosen = toApply.fold(Set.empty[String])(_.sites)
    val declined = toApply.fold(Declined.Nothing)(_.declined)
    val globalOutcome = toApply.fold(stopped.lock)(_.global)
    val byId = searched.sites.map(s => s.open.site.id -> s.open).toMap
    val chosenPlans = plan.sites.filter(sp => chosen(sp.site.id))
    val applied = stop.duringWrites {
      FanOut.each(chosenPlans, options.parallelism) { sp =>
        val done = stopped.blocks.get(sp.site.id).filter(_.block == Outcome.Done)
        val toApply = if done.isDefined then sp.copy(stop = None) else sp
        val out = Applier
          .site(writersOf(byId(sp.site.id)), name, toApply, sensitive.textMatcher, texts, stop)
        done.fold(out)(sent => out.copy(stop = Some(sent.block), entry = sent.entry))
      }
    }
    val appliedOutcomes = chosenPlans.zip(applied).flatMap {
      case (_, Right(out)) => Some(out)
      case (sp, Left(e))   =>
        tell(RunEvent.ApplyStopped(sp.site.id, SafeError.describe(e)))
        None
    }
    val withOutcome = appliedOutcomes.map(_.site.id).toSet
    val stopOnly = ready.collect {
      case o if stopped.blocks.contains(o.site.id) && !withOutcome(o.site.id) =>
        val sent = stopped.blocks.get(o.site.id)
        SiteOutcome(
          o.site,
          sent.map(_.block),
          Vector.empty,
          Vector.empty,
          Vector.empty,
          sent.flatMap(_.entry)
        )
    }
    Applied(plan, globalOutcome, appliedOutcomes ++ stopOnly, withOutcome, declined)

  /** Every applied wiki read again: the operator's reader, an anonymous one, and the planned lock
    * as it bears on the wiki (with the global account the planner used).
    */
  private def verify(
      applied: Applied,
      sensitive: Sensitive,
      global: Global,
      searched: Searched
  ): Vector[Verification] =
    val bySite = searched.sites.map(s => s.open.site.id -> s).toMap
    val toVerify = applied.plan.sites.filter(sp => applied.applied(sp.site.id))
    val verified = FanOut.each(toVerify, options.parallelism) { sp =>
      val site = bySite(sp.site.id)
      val lock = LockResult.on(sp.site, applied.plan.global, applied.global, global.account)
      Verifier.verify(
        readersOf(site.open).head,
        anonymous(sp.site),
        name,
        sp,
        site.input.findings,
        sensitive,
        lock
      )
    }
    toVerify.zip(verified).flatMap {
      case (_, Right(check)) => Some(check)
      case (sp, Left(e))     =>
        tell(RunEvent.NotVerified(sp.site.id, SafeError.describe(e)))
        None
    }

  /** The report and the saved plan told; the result. */
  private def report(
      applied: Applied,
      checks: Vector[Verification],
      notSearched: Vector[NotSearched]
  ): RunResult =
    val plan = applied.plan
    val outcomes = applied.outcomes
    val declined = applied.declined
    tell(
      RunEvent.Reported(RunReport(plan, applied.global, outcomes, checks, notSearched, declined))
    )
    val saved = options.planOut.forall { path =>
      // Only the write decides whether the plan was saved; the events come after it.
      val failure =
        try
          Files.writeString(
            path,
            Report.planFile(plan, notSearched.map(_.siteId), declined),
            UTF_8
          )
          None
        catch case NonFatal(e) => Some(SafeError.describe(e))
      failure.fold(tell(RunEvent.PlanSaved))(why => tell(RunEvent.PlanNotSaved(why)))
      failure.isEmpty
    }
    val states = plan.sites.map { sp =>
      val check = checks.find(_.site.id == sp.site.id)
      Leftover(
        sp.site.id,
        Report.state(sp, outcomes.find(_.site.id == sp.site.id), check, declined)
      )
    }
    // A planned lock that was declined, refused, failed or never sent leaves the global account
    // as it was: something is left, whatever the wikis' checks say.
    val lock = (declined.lock, plan.global, applied.global) match
      case (Some(_), _, _)                     => Vector(Leftover(GlobalLock, Declined.LockState))
      case (None, Some(_), Some(Outcome.Done)) => Vector.empty
      case (None, Some(_), outcome) => Vector(Leftover(GlobalLock, Report.lockState(outcome)))
      case (None, None, _)          => Vector.empty
    val left = lock ++ states.filter(_.state != Report.CleanState) ++
      notSearched.map(n => Leftover(n.siteId, NotSearchedState))
    if left.isEmpty && saved then RunResult.Clean else RunResult.Unfinished(left, saved)

  private val GlobalLock = "global lock"
  private val NotSearchedState = "not searched"
  private val EntryNotHiddenState = s"$NotSearchedState; block log entry not hidden"

  /** The plan as the operator reviews it. */
  private def planView(
      plan: Plan,
      sensitive: Sensitive,
      stopped: StopFirst,
      notSearched: Vector[NotSearched]
  ): PlanView =
    PlanView(
      plan.global,
      stopped.lock.contains(Outcome.Done),
      plan.sites.map(siteView(_, sensitive, stopped)),
      notSearched
    )

  /** A wiki's plan as the operator reviews it, each clean edit's title masked ([[Display]]). */
  private def siteView(sp: SitePlan, sensitive: Sensitive, stopped: StopFirst): SiteView =
    val clean = sp.clean.map { e =>
      val title = Display.whole(e.title.value, sensitive.textMatcher, options.level, name.value)
      CleanView(e.pageId, title, e.kind, e.preview)
    }
    SiteView(sp, stopped.blockDone(sp.site.id), clean)

  /** Findings with only the account, for planning the stop alone. */
  private def emptyFindings(site: Site, account: Option[LocalAccount]): SiteFindings =
    SiteFindings(
      site,
      account,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      windowStart = None,
      startedAt = clock()
    )

/** The global account (with `--global` or `--lock`) and the operator's rights on the central wiki.
  */
private final case class Global(account: Option[GlobalAccount], rights: Set[String]):
  override def toString: String = s"Global(${account.isDefined}, ${rights.size} rights)"

/** A wiki's local account and the operator there, as a stop first reads them. */
private final case class AccountAndOperator(
    account: Option[LocalAccount],
    operator: UserInfo
)

/** What a stop first did: the lock's outcome, each block's by wiki id, and the local accounts as
  * they were read before it.
  */
private final case class StopFirst(
    lock: Option[Outcome],
    blocks: Map[String, BlockSent],
    accounts: Map[String, Option[LocalAccount]]
):
  /** Whether the stop first blocked the account on the wiki `siteId`. */
  def blockDone(siteId: String): Boolean = blocks.get(siteId).exists(_.block == Outcome.Done)

/** A block the stop first sent: its outcome, and the outcome of hiding its log entry (`None` when
  * no hide was attempted), both kept for the final report.
  */
private final case class BlockSent(block: Outcome, entry: Option[Outcome])

private object StopFirst:
  val None: StopFirst = StopFirst(Option.empty, Map.empty, Map.empty)

/** An open wiki searched, with its input to the planner. */
private final case class SearchedSite(open: OpenSite, input: SiteInput)

/** The open wikis searched, and the wikis whose search failed with why. */
private final case class Searched(sites: Vector[SearchedSite], failed: Vector[NotSearched]):
  def inputs: Vector[SiteInput] = sites.map(_.input)

/** What the apply did: the plan applied, the global lock's outcome, each wiki's outcome (those
  * applied, and the blocks of a stop first on the others), and the ids of the wikis applied.
  */
private final case class Applied(
    plan: Plan,
    global: Option[Outcome],
    outcomes: Vector[SiteOutcome],
    applied: Set[String],
    declined: Declined
)

/** The plan to apply, the wikis to apply it on, the global lock's outcome (sent at the
  * confirmation, or by a stop first) and what the operator did not apply.
  */
private final case class ToApply(
    sites: Set[String],
    plan: Plan,
    global: Option[Outcome],
    declined: Declined
)
