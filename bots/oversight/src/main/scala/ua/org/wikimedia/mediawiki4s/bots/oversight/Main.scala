package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal
import sttp.client4.{Backend, DefaultSyncBackend}
import sttp.monad.{IdentityMonad, MonadError}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.{UserAgent, Wiki, WikiConfig}
import ua.org.wikimedia.mediawiki4s.bots.*
import ua.org.wikimedia.mediawiki4s.session.Credentials

/** One interactive run of the bot over the ports: read the strings, open the wikis, optionally stop
  * the account first, find, plan, show the plan masked, ask, apply (the global lock first, then
  * every wiki at once), verify, report.
  *
  * What it prints is the bot's own text: wiki ids, numeric ids, counts, part and reason names,
  * outcome codes, and the clean edits' titles and previews masked by the sensitive matcher (the
  * name too, at every level but `NotSensitive`). An error is printed only through
  * `SafeError.describe`, a [[UsageError]] by its fixed message. It never prints an `ItemRef`, a
  * `Suppression`, a `CleanEdit` or a request.
  *
  * Exit codes: 0 when every wiki was searched and verified clean, 1 when something is left (a wiki
  * to rerun, to check, handed off, not applied, not verified or not searched, or a run stopped by
  * an error), 2 on a usage error (an override text that the matcher matches, no strings, a
  * Wikimedia host without an operator contact).
  */
object Run:

  /** `open` logs in to a wiki; `anonymous` reads it as anyone does; `central` reads and locks the
    * global account (needed with `--global`); `readersOf` and `writersOf` give one reader and one
    * writer per worker of an open wiki (the first reader is the one the account-level reads use);
    * `parallel` runs the workers' shares; `clock` gives the time the search starts.
    */
  def apply(
      options: Options,
      terminal: Terminal,
      open: Site => OpenSite,
      anonymous: Site => SiteReader[Identity],
      central: Option[Central[Identity]],
      readersOf: OpenSite => Vector[SiteReader[Identity]],
      writersOf: OpenSite => Vector[SiteWriter[Identity]],
      parallel: Parallel[Identity],
      clock: () => Instant
  ): Int =
    val run = RunSession(
      options,
      terminal,
      open,
      anonymous,
      central,
      readersOf,
      writersOf,
      parallel,
      clock
    )
    try run.run()
    catch
      case e: UsageError =>
        terminal.println(e.getMessage)
        2
      case NonFatal(e) =>
        terminal.println(s"stopped: ${SafeError.describe(e)}")
        1

/** The steps of one [[Run]]. Each step that ends the run early gives `Left(exit code)`, having
  * printed why.
  */
private final class RunSession(
    options: Options,
    terminal: Terminal,
    open: Site => OpenSite,
    anonymous: Site => SiteReader[Identity],
    central: Option[Central[Identity]],
    readersOf: OpenSite => Vector[SiteReader[Identity]],
    writersOf: OpenSite => Vector[SiteWriter[Identity]],
    parallel: Parallel[Identity],
    clock: () => Instant
):
  private given MonadError[Identity] = IdentityMonad
  private val name = options.account
  private val texts = options.texts

  /** The rights the operator's line shows per wiki. */
  private val ShownRights =
    Vector("edit", "block", "suppressrevision", "deletedtext", "noratelimit", "apihighlimits")

  private def say(line: String): Unit = terminal.println(line)

  private def ask(prompt: String): String =
    terminal.readLine(prompt).trim.toLowerCase(java.util.Locale.ROOT)

  def run(): Int =
    val outcome = for
      strings <- readStrings()
      sensitive = Sensitive(strings, name, options.level)
      _ <- Applier
        .checkTexts(texts, sensitive.metaMatcher)
        .left
        .map { field =>
          say(s"the $field matches a sensitive string: give another text")
          2
        }
      global <- globalAccount()
    yield work(sensitive, global)
    outcome.merge

  /** The strings: from the file, or typed with the echo off, one a prompt, until an empty answer.
    */
  private def readStrings(): Either[Int, Vector[String]] =
    val read = options.stringsFile match
      case Some(path) =>
        try
          val lines = Files.readAllLines(path, UTF_8).asScala.toVector
          say("the strings were read from the file; the bot does not delete it")
          Right(lines)
        catch
          case NonFatal(e) =>
            say(s"cannot read the strings file: ${SafeError.describe(e)}")
            Left(2)
      case None =>
        def go(acc: Vector[String]): Vector[String] =
          val typed = terminal.readHidden(s"sensitive string ${acc.size + 1} (empty to end): ")
          if typed.isEmpty then acc else go(acc :+ typed)
        Right(go(Vector.empty))
    read.flatMap { all =>
      val strings = all.filter(s => Matcher.normalised(s).nonEmpty)
      if strings.isEmpty then
        say("no sensitive strings given")
        Left(2)
      else Right(strings)
    }

  /** The global account and the operator's rights on the central wiki, with `--global`. */
  private def globalAccount(): Either[Int, Global] =
    if !options.global then Right(Global(None, Set.empty))
    else
      central match
        case None    => throw UsageError("--global needs the central wiki")
        case Some(c) =>
          val account = c.account(name)
          val rights = c.rights
          if account.isEmpty then say("no global account of that name on the central wiki")
          Right(Global(account, rights))

  private def work(sensitive: Sensitive, global: Global): Int =
    val fromCentral = global.account.toVector.flatMap(a => a.attached ++ a.unattached)
    val sites = (fromCentral ++ options.sites).distinctBy(_.id)
    val unplaced =
      global.account.toVector.flatMap(_.unplaced).distinct.filterNot(id => sites.exists(_.id == id))
    unplaced.foreach(id => say(s"wiki $id: not searched (the central wiki gives no address)"))
    if sites.isEmpty then
      say("no wiki to work on")
      1
    else
      val opened = FanOut.run(sites, options.parallelism)(open)
      opened.collectFirst { case (_, Left(e: UsageError)) => e } match
        case Some(e) => throw e
        case None    =>
          val ready = opened.collect { case (_, Right(o)) => o }
          val unopened = opened.collect { case (site, Left(e)) =>
            say(s"wiki ${site.id}: not opened: ${SafeError.describe(e)}")
            site.id
          }
          ready.foreach(o => say(s"wiki ${o.site.id}: logged in, ${o.writers.size} writer(s)"))
          val stopped =
            if options.stopFirst then stopFirst(sensitive, global, ready) else StopFirst.None
          searchAndClean(sensitive, global, ready, stopped, unplaced ++ unopened)

  /** The stop alone (the global lock, the local blocks), planned from the accounts as they are now,
    * shown, and applied once the operator answers `yes`.
    */
  private def stopFirst(sensitive: Sensitive, global: Global, ready: Vector[OpenSite]): StopFirst =
    val read = FanOut.each(ready, options.parallelism) { o =>
      val reader = readersOf(o).head
      (reader.account(name), reader.operator)
    }
    val inputs = ready.zip(read).flatMap {
      case (o, Right((account, operator))) =>
        Some(SiteInput(emptyFindings(o.site, account), operator, 0))
      case (o, Left(e)) =>
        say(s"wiki ${o.site.id}: cannot be stopped first: ${SafeError.describe(e)}")
        None
    }
    val plan = Planner.plan(
      options.level,
      name,
      global.account,
      global.rights,
      inputs,
      sensitive.textMatcher,
      PlanOptions(stop = true, excluded = options.excluded)
    )
    val blocks = plan.sites.filter(_.stop.isDefined)
    if plan.global.isEmpty && blocks.isEmpty then
      say("stop first: nothing to stop")
      StopFirst.None
    else
      say("stop first:")
      plan.global.foreach(g => say(s"  global lock (hide name ${Report.yesNo(g.hide)})"))
      blocks.foreach(sp => say(s"  wiki ${sp.site.id}: ${blockText(sp.stop.get)}"))
      if ask("stop first? (yes / no) ") != "yes" then
        say("not stopped first")
        StopFirst.None
      else
        val lock = plan.global.map { g =>
          val outcome = Applier.global(central.get, name, g, texts)
          say(s"global lock: ${Report.outcome(outcome)}")
          outcome
        }
        val byId = ready.map(o => o.site.id -> o).toMap
        val done = FanOut.each(blocks, options.parallelism) { sp =>
          val stopOnly = sp.copy(clean = Vector.empty, suppressions = Vector.empty)
          Applier
            .site(
              writersOf(byId(sp.site.id)),
              parallel,
              name,
              stopOnly,
              sensitive.textMatcher,
              texts
            )
            .stop
        }
        val outcomes = blocks.zip(done).flatMap { (sp, result) =>
          val outcome = result.fold(e => Some(Outcome.Failed(SafeError.describe(e))), identity)
          outcome.foreach(o =>
            say(s"wiki ${sp.site.id}: ${blockText(sp.stop.get)}: ${Report.outcome(o)}")
          )
          outcome.map(sp.site.id -> _)
        }
        StopFirst(
          lock,
          outcomes.toMap,
          inputs.map(i => i.findings.site.id -> i.findings.account).toMap
        )

  private def searchAndClean(
      sensitive: Sensitive,
      global: Global,
      ready: Vector[OpenSite],
      stopped: StopFirst,
      unsearchedSoFar: Vector[String]
  ): Int =
    val startedAt = clock()
    val findOptions = FindOptions(options.since, options.searchStrings)
    val searched = FanOut.each(ready, options.parallelism) { o =>
      val readers = readersOf(o)
      val found = Finder.find(readers, parallel, sensitive, findOptions, startedAt)
      val reader = readers.head
      SiteInput(found, reader.operator, reader.oversighters)
    }
    val inputs = ready.zip(searched).collect { case (o, Right(input)) =>
      // After a stop first, plan from the accounts as they were before it: the stop is the one
      // already shown, and whether the global hide covers a wiki depends on its earlier block.
      val account = stopped.accounts.getOrElse(o.site.id, input.findings.account)
      o -> input.copy(findings = input.findings.copy(account = account))
    }
    val failed = ready.zip(searched).collect { case (o, Left(e)) =>
      say(s"wiki ${o.site.id}: not searched: ${SafeError.describe(e)}")
      o.site.id
    }
    inputs.foreach { (o, input) =>
      val rights = ShownRights.map(r => s"$r ${Report.yesNo(input.operator.hasRight(r))}")
      say(s"wiki ${o.site.id}: rights: ${rights.mkString(", ")}")
    }
    val notSearched = unsearchedSoFar ++ failed
    val plan = Planner.plan(
      options.level,
      name,
      global.account,
      global.rights,
      inputs.map(_._2),
      sensitive.textMatcher,
      PlanOptions(stop = true, excluded = options.excluded)
    )
    show(plan, sensitive, stopped, notSearched)
    val opened = inputs.map((o, i) => o.site.id -> (o, i.findings)).toMap
    val pendingGlobal = plan.global.filter(_ => !stopped.lock.contains(Outcome.Done))
    def pendingStop(sp: SitePlan) =
      sp.stop.filter(_ => !stopped.blocks.get(sp.site.id).contains(Outcome.Done))
    def hasWork(sp: SitePlan) =
      pendingStop(sp).isDefined || sp.clean.nonEmpty || sp.suppressions.nonEmpty
    val working = plan.sites.filter(hasWork)
    val choice: Option[Choice] =
      if pendingGlobal.isEmpty && working.isEmpty then
        say("nothing to apply")
        Some(Choice(lock = false, sites = plan.sites.map(_.site.id).toSet))
      else
        ask("apply? (yes / no / per wiki) ") match
          case "yes"      => Some(Choice(pendingGlobal.isDefined, plan.sites.map(_.site.id).toSet))
          case "per wiki" =>
            val lock = pendingGlobal.isDefined && ask("apply the global lock? (yes / no) ") == "yes"
            val chosen = working.filter(sp => ask(s"apply on ${sp.site.id}? (yes / no) ") == "yes")
            val idle = plan.sites.filterNot(hasWork)
            Some(Choice(lock, (chosen ++ idle).map(_.site.id).toSet))
          case _ =>
            say("nothing applied")
            None
    val globalOutcome = choice match
      case Some(c) if c.lock =>
        val outcome = Applier.global(central.get, name, pendingGlobal.get, texts)
        say(s"global lock: ${Report.outcome(outcome)}")
        Some(outcome)
      case _ => stopped.lock
    val chosenPlans = plan.sites.filter(sp => choice.exists(_.sites(sp.site.id)))
    val applied = FanOut.each(chosenPlans, options.parallelism) { sp =>
      val (o, _) = opened(sp.site.id)
      val done = stopped.blocks.get(sp.site.id).filter(_ == Outcome.Done)
      val toApply = if done.isDefined then sp.copy(stop = None) else sp
      val out = Applier.site(writersOf(o), parallel, name, toApply, sensitive.textMatcher, texts)
      if done.isDefined then out.copy(stop = done) else out
    }
    val appliedOutcomes = chosenPlans.zip(applied).flatMap {
      case (_, Right(out)) => Some(out)
      case (sp, Left(e))   =>
        say(s"wiki ${sp.site.id}: apply stopped: ${SafeError.describe(e)}")
        None
    }
    // A wiki stopped first but not applied keeps the outcome of its block.
    val stopOnly = plan.sites.collect {
      case sp if !chosenPlans.contains(sp) && stopped.blocks.contains(sp.site.id) =>
        SiteOutcome(
          sp.site,
          stopped.blocks.get(sp.site.id),
          Vector.empty,
          Vector.empty,
          Vector.empty
        )
    }
    val outcomes = appliedOutcomes ++ stopOnly
    val toVerify = appliedOutcomes.map(_.site.id).toSet
    val verifyPlans = plan.sites.filter(sp => toVerify(sp.site.id))
    val verified = FanOut.each(verifyPlans, options.parallelism) { sp =>
      val (o, findings) = opened(sp.site.id)
      val lock = LockResult.on(sp.site, plan.global, globalOutcome, global.account)
      Verifier.verify(
        readersOf(o).head,
        anonymous(sp.site),
        name,
        sp,
        findings,
        sensitive,
        lock
      )
    }
    val checks = verifyPlans.zip(verified).flatMap {
      case (_, Right(check)) => Some(check)
      case (sp, Left(e))     =>
        say(s"wiki ${sp.site.id}: not verified: ${SafeError.describe(e)}")
        None
    }
    Report.render(plan, globalOutcome, outcomes, checks, notSearched).linesIterator.foreach(say)
    Report.handOffs(plan, outcomes).linesIterator.foreach(say)
    val saved = options.planOut.forall { path =>
      try
        Files.writeString(path, Report.planFile(plan, notSearched), UTF_8)
        say("plan saved")
        true
      catch
        case NonFatal(e) =>
          say(s"cannot save the plan: ${SafeError.describe(e)}")
          false
    }
    val states = plan.sites.map { sp =>
      sp.site.id -> Report.state(
        sp,
        outcomes.find(_.site.id == sp.site.id),
        checks.find(_.site.id == sp.site.id)
      )
    }
    val left = states.filter(_._2 != "clean") ++ notSearched.map(_ -> "not searched")
    if left.isEmpty && saved then
      say("every wiki verified clean")
      0
    else
      if left.nonEmpty then
        val grouped = left.groupMap(_._2)(_._1).toVector.sortBy(_._1)
        say(
          "something is left: " +
            grouped.map((state, ids) => s"$state ${ids.mkString(", ")}").mkString("; ")
        )
      1

  /** The plan as the operator reviews it: per wiki its stop, counts, hand-off reasons and each
    * clean edit's page with its title and preview masked.
    */
  private def show(
      plan: Plan,
      sensitive: Sensitive,
      stopped: StopFirst,
      notSearched: Vector[String]
  ): Unit =
    val meta = sensitive.metaMatcher
    def masked(text: String) =
      Masking.mask(text, meta.spans(text), text.length).replace("\r\n", "\n").replace("\n", " ⏎ ")
    say("plan:")
    say(plan.global.fold("global lock: none") { g =>
      val done = if stopped.lock.contains(Outcome.Done) then ", done before the search" else ""
      s"global lock (hide name ${Report.yesNo(g.hide)})$done"
    })
    plan.sites.foreach { sp =>
      val stop = sp.stop.fold("none") { b =>
        val done =
          if stopped.blocks.get(sp.site.id).contains(Outcome.Done) then ", done before the search"
          else ""
        blockText(b) + done
      }
      val items = sp.suppressions.map(_.ids.size).sum
      val reasons = sp.handOffs
        .groupMapReduce(h => Report.reason(h.reason))(_ => 1)(_ + _)
        .toVector
        .sorted
        .map((r, n) => s"$r $n")
      say(
        s"wiki ${sp.site.id}: oversighters ${sp.oversighters}; stop: $stop; " +
          s"clean edits ${sp.clean.size}; suppressions ${sp.suppressions.size} requests, " +
          s"$items items; hand-offs ${sp.handOffs.size}" +
          (if reasons.isEmpty then "" else reasons.mkString(" (", ", ", ")"))
      )
      sp.clean.foreach { e =>
        val kind = e.kind match
          case CleanKind.Restore(_) => "restore"
          case CleanKind.Undo(revs) => s"undo ${revs.size}"
          case CleanKind.Redact     => "redact"
        say(s"  clean page ${e.pageId} (${masked(e.title)}, $kind): ${masked(e.preview)}")
      }
    }
    notSearched.foreach(id => say(s"wiki $id: not searched"))

  private def blockText(b: Stop.LocalBlock): String =
    s"block (hide name ${Report.yesNo(b.hideName)}${
        if b.reblock then ", replacing a block" else ""
      })"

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

/** The global account (with `--global`) and the operator's rights on the central wiki. */
private final case class Global(account: Option[GlobalAccount], rights: Set[String]):
  override def toString: String = s"Global(${account.isDefined}, ${rights.size} rights)"

/** What a stop first did: the lock's outcome, each block's by wiki id, and the local accounts as
  * they were read before it.
  */
private final case class StopFirst(
    lock: Option[Outcome],
    blocks: Map[String, Outcome],
    accounts: Map[String, Option[LocalAccount]]
)

private object StopFirst:
  val None: StopFirst = StopFirst(Option.empty, Map.empty, Map.empty)

/** What the operator chose to apply: the global lock, and the wikis by id. */
private final case class Choice(lock: Boolean, sites: Set[String])

/** The bot's entry point: the options, the credentials from the environment, the console, one
  * logged-in `Wiki` per site (several where the operator has `noratelimit`), an anonymous one per
  * site, and the central wiki with `--global`; every session it opened is logged out at the end.
  */
object Main:

  def main(args: Array[String]): Unit = sys.exit(run(args.toVector))

  private def run(args: Vector[String]): Int =
    Options.parse(args) match
      case Left(message) =>
        System.err.println(message)
        System.err.println(Options.Usage)
        2
      case Right(options) =>
        Credentials.fromEnv match
          case None =>
            System.err.println(
              "set MEDIAWIKI4S_BOT_USER and MEDIAWIKI4S_BOT_PASSWORD, MEDIAWIKI4S_OAUTH2_TOKEN, " +
                "or MEDIAWIKI4S_ACCOUNT_USER and MEDIAWIKI4S_ACCOUNT_PASSWORD"
            )
            2
          case Some(credentials) =>
            val terminal =
              try Some(Terminal.system)
              catch case _: UsageError => None
            terminal match
              case None if options.stringsFile.isDefined =>
                System.err.println(
                  "no console: the strings come from the file, but the confirmations need a console"
                )
                2
              case None =>
                System.err.println("no console: the strings are typed with the echo off")
                2
              case Some(t) =>
                try withTerminal(options, credentials, t)
                catch
                  case e: UsageError =>
                    t.println(e.getMessage)
                    2

  private def withTerminal(options: Options, credentials: Credentials, terminal: Terminal): Int =
    val userAgent = UserAgent.fromEnv
    val backend = DefaultSyncBackend()
    def config(site: Site) = BotConfig.forSite(site, userAgent, terminal.println)
    val opened = ConcurrentLinkedQueue[OpenSite]()
    val central = Option.when(options.global)(
      LoggingInCentral(credentials, config(options.central), backend)
    )
    try
      Run(
        options,
        terminal,
        site =>
          val o = Sites.open(site, credentials, config(site), backend, options.writers)
          opened.add(o)
          o
        ,
        site => WikiSiteReader(site, Sites.anonymous(site, config(site), backend)),
        central,
        o =>
          o.writers.indices.toVector.map(i =>
            WikiSiteReader(o.site, if i == 0 then o.wiki else o.writers(i))
          ),
        o => o.writers.map(WikiSiteWriter(o.site, _)),
        Parallel.threads,
        () => Instant.now()
      )
    finally
      opened.asScala.foreach(o => (o.wiki +: o.writers).distinct.foreach(logOut))
      central.foreach(_.logOut())
      try backend.close()
      catch case NonFatal(_) => ()

  private def logOut(wiki: Wiki[Identity]): Unit =
    try wiki.session.logout
    catch case NonFatal(_) => ()

  /** The central wiki, logged in at its first use. */
  private final class LoggingInCentral(
      credentials: Credentials,
      config: WikiConfig,
      backend: Backend[Identity]
  ) extends Central[Identity]:
    private var session: Option[Wiki[Identity]] = None
    private var port: Option[WikiCentral[Identity]] = None

    private def central: WikiCentral[Identity] = port.getOrElse {
      val wiki = Wiki(config, backend)
      wiki.session.login(credentials)
      session = Some(wiki)
      val opened = WikiCentral(wiki)
      port = Some(opened)
      opened
    }

    def account(name: String): Option[GlobalAccount] = central.account(name)
    def rights: Set[String] = central.rights
    def lock(name: String, hide: Boolean, reason: String): Outcome =
      central.lock(name, hide, reason)
    def logOut(): Unit = session.foreach(Main.logOut)
