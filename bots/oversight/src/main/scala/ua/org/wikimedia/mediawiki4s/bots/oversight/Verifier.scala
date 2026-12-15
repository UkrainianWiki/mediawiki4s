package ua.org.wikimedia.mediawiki4s.bots.oversight

import sttp.monad.MonadError
import sttp.monad.syntax.*
import ua.org.wikimedia.mediawiki4s.bots.Effects
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.title.UserName

/** The planned global lock as it bears on one wiki: `covers`, the global account is attached there;
  * `hide`, the lock was planned with the name hidden; `done`, its outcome was `Done`.
  */
final case class LockResult(covers: Boolean, hide: Boolean, done: Boolean)

object LockResult:

  /** The planned `lock` on `site`, given its outcome and the global account; `None` when no lock
    * was planned.
    */
  def on(
      site: Site,
      lock: Option[Stop.GlobalLock],
      outcome: Option[Outcome],
      account: Option[GlobalAccount]
  ): Option[LockResult] =
    lock.map { l =>
      LockResult(Planner.covers(account, site), l.hide, outcome.contains(Outcome.Done))
    }

/** What one wiki shows after the apply. `notHidden`: planned items with a part not hidden and
  * suppressed; `stillVisible`: what an anonymous reader still sees matched; `newActivity`: rows
  * since the search started by the account or matched; `stopExpected`: a local block was planned or
  * a planned global lock covers the wiki. Its text shows the wiki's id and counts only.
  */
final case class Verification(
    site: Site,
    notHidden: Vector[ItemRef],
    stillVisible: Vector[ItemRef],
    newActivity: Int,
    accountStopped: Boolean,
    stopExpected: Boolean
):
  /** Whether the wiki needs another run: something planned is not hidden or the account acted. */
  def rerun: Boolean = newActivity > 0 || notHidden.nonEmpty

  /** Whether the account was to be stopped here and is not. */
  def unstopped: Boolean = stopExpected && !accountStopped

  override def toString: String =
    s"Verification(${site.id}, ${notHidden.size} not hidden, ${stillVisible.size} still visible, " +
      s"$newActivity new rows, account stopped $accountStopped, stop expected $stopExpected)"

/** Reads one wiki again after the apply.
  *
  *   - `notHidden`: every id of the plan's suppressions whose parts the operator reader does not
  *     see as hidden and suppressed (`revisions` for revisions; `deletedOf` for deleted revisions,
  *     the namespace taken from the operator's window rows and the account's deleted contributions;
  *     for log entries `logsBy(name)`, `logsAbout` of the account's user pages, then `logsAbout` of
  *     the titles of the window's log rows still missing). An item the reader does not return
  *     counts as not hidden (the safe side): a planned log id that none of these reads returns
  *     stays not hidden, and the wiki keeps asking for a rerun. Where the plan relied on a global
  *     name hide (`lock` covers the wiki, hides the name, and the local account was not blocked
  *     when the search read it), the findings' `Author` parts count too, whether or not the lock
  *     was done: a block that someone else placed between the search and the hide makes
  *     CentralAuth's local suppression fail on that wiki, so the authors are read, never assumed
  *     hidden, and a rerun plans what is left item by item.
  *   - `stillVisible`: the anonymous reader's window rows since `findings.windowStart` (none
  *     without one) whose title, summary, user or log parameters `metaMatcher` matches, the
  *     operator's own rows included; the current revision of each page of a planned clean edit
  *     whose text `textMatcher` still matches (or cannot be read); and, on those pages, each
  *     earlier revision of the operator's since `findings.startedAt` (one a clean edit saved on the
  *     way, such as an undo's) whose text is not hidden and suppressed and still matches (or cannot
  *     be read).
  *   - `newActivity`: rows of either reader since `findings.startedAt` by the account or matched as
  *     above, and the operator reader's `contributions(name)` and `logsBy(name)` since then (after
  *     a global hide the account's rows may leave the recent changes), each revision or log entry
  *     counted once; the operator's own rows (the bot's clean edits, its block) are left out.
  *   - `accountStopped`: the operator reader's `account(name)` is stopped (an infinite, sitewide
  *     block), or a covering lock was done; `stopExpected`: the plan has a local block, or `lock`
  *     covers the wiki.
  */
object Verifier:

  def verify[F[_]](
      operator: SiteReader[F],
      anonymous: SiteReader[F],
      name: String,
      plan: SitePlan,
      findings: SiteFindings,
      sensitive: Sensitive,
      lock: Option[LockResult]
  )(using m: MonadError[F]): F[Verification] =
    val meta = sensitive.metaMatcher
    val since = findings.windowStart.fold(findings.startedAt)(w =>
      if w.isBefore(findings.startedAt) then w else findings.startedAt
    )
    def matched(c: Change): Boolean =
      meta.matches(c.title) || c.comment.exists(meta.matches) || c.user.exists(meta.matches) ||
        c.logParams.exists(meta.matches)
    val items = planned(plan, findings, lock)
    val archiveTitles =
      items.map(_.ref).filter(_.itemType == ItemType.Archive).flatMap(_.target).toSet
    val logIds = items.map(_.ref).filter(_.itemType == ItemType.Logging).map(_.id).toSet
    def recent(at: java.time.Instant) = !at.isBefore(findings.startedAt)
    def mine(c: Change) = c.user.exists(UserName.same(_, name))

    /** One answer of a reader's window folded into what the verification needs of it. */
    def keep(me: String, anon: Boolean)(acc: Seen, batch: Vector[Change]): F[Seen] =
      def own(c: Change) = c.user.exists(UserName.same(_, me))
      val visible =
        if !anon then Vector.empty
        else
          findings.windowStart.fold(Vector.empty[ItemRef])(w =>
            batch.filter(c => !c.timestamp.isBefore(w) && matched(c)).flatMap(rowRef(plan.site))
          )
      val acts = batch
        .filter(c => recent(c.timestamp) && !own(c) && (mine(c) || matched(c)))
        .map(c =>
          Activity(c.revId, c.logId, Option.when(c.revId.isEmpty && c.logId.isEmpty)(c.timestamp))
        )
      val titles = if anon then Vector.empty else batch.filter(c => archiveTitles(c.title))
      val logRows =
        if anon then Vector.empty
        else
          batch.flatMap { c =>
            c.logId.filter(id => c.title.nonEmpty && logIds(id)).map(LogRow(_, c.title))
          }
      m.unit(
        Seen(
          acc.ns ++ titles.map(c => c.title -> c.ns),
          acc.logRows ++ logRows,
          acc.visible ++ visible,
          (acc.acts ++ acts).distinct
        )
      )
    for
      me <- operator.operator
      op <- operator.window(since, Seen.Empty)(keep(me.name, anon = false))
      anon <- anonymous.window(since, Seen.Empty)(keep(me.name, anon = true))
      states <- hiddenStates(operator, name, items, op.ns, op.logRows)
      pages <- cleanedPages(operator, me.name, plan, findings, sensitive.textMatcher)
      account <- operator.account(name)
      contribs <- operator.contributions(name)
      logs <- operator.logsBy(name)
    yield
      val notHidden = items.collect {
        case PlannedItem(ref, parts)
            if !states.get(ref.key).exists(h => parts.forall(FinderItems.done(_, h))) =>
          ref
      }
      val visible = (anon.visible ++ pages).distinct
      val acts =
        contribs.filter(r => recent(r.timestamp)).map(r => Activity(Some(r.revId), None, None)) ++
          logs.filter(l => recent(l.timestamp)).map(l => Activity(None, Some(l.logId), None))
      val activity = (op.acts ++ anon.acts ++ acts).distinct.size
      val stopped = account.exists(_.stopped) || lock.exists(l => l.covers && l.done)
      val expected = plan.stop.isDefined || lock.exists(_.covers)
      Verification(plan.site, notHidden, visible, activity, stopped, expected)

  /** The planned items with the parts each must have hidden, in plan order. */
  private def planned(
      plan: SitePlan,
      findings: SiteFindings,
      lock: Option[LockResult]
  ): Vector[PlannedItem] =
    val known = findings.findings.map(f => f.item.key -> f.item).toMap
    val suppressed = plan.suppressions.flatMap { s =>
      s.ids.map { id =>
        val ref =
          known.getOrElse(
            ItemKey(s.itemType, id),
            ItemRef(plan.site, s.itemType, id, None, s.target)
          )
        PlannedItem(ref, s.hide)
      }
    }
    val relied = Planner.nameHidden(lock.exists(l => l.covers && l.hide), findings.account)
    val authors =
      if relied then
        findings.findings
          .filter(_.parts(Part.Author))
          .map(f => PlannedItem(f.item, Set(Part.Author)))
      else Vector.empty
    val all = suppressed ++ authors
    val parts = all.groupMapReduce(_.ref.key)(_.parts)(_ ++ _)
    all.map(_.ref).distinctBy(_.key).map(ref => PlannedItem(ref, parts(ref.key)))

  /** The hidden state of every planned item that the operator reader returns; `ns`: the namespace
    * of the planned deleted revisions' titles as the operator's window rows give it; `logRows`: the
    * titles of the window rows of planned log entries.
    */
  private def hiddenStates[F[_]](
      reader: SiteReader[F],
      name: String,
      items: Vector[PlannedItem],
      ns: Map[String, Int],
      logRows: Vector[LogRow]
  )(using m: MonadError[F]): F[Map[ItemKey, Hidden]] =
    def of(t: ItemType) = items.map(_.ref).filter(_.itemType == t)
    val revs = of(ItemType.Revision)
    val archives = of(ItemType.Archive)
    val logIds = of(ItemType.Logging).map(_.id).toSet
    val revStates =
      if revs.isEmpty then m.unit(Map.empty[ItemKey, Hidden])
      else
        reader
          .revisions(revs.map(_.id))
          .map(_.map(r => ItemKey(ItemType.Revision, r.revId) -> r.hidden).toMap)
    for
      r <- revStates
      a <- archiveStates(reader, name, archives, ns)
      l <- logStates(reader, name, logIds, logRows)
    yield r ++ a ++ l

  private def archiveStates[F[_]](
      reader: SiteReader[F],
      name: String,
      archives: Vector[ItemRef],
      rowNs: Map[String, Int]
  )(using m: MonadError[F]): F[Map[ItemKey, Hidden]] =
    val titles = archives.flatMap(_.target).distinct
    if titles.isEmpty then m.unit(Map.empty)
    else
      reader.deletedContributions(name).flatMap { own =>
        val ns = rowNs ++ own.map(r => r.title -> r.ns)
        val pages = titles.flatMap(t => ns.get(t).map(_ -> t))
        Effects.each(pages)((n, t) => reader.deletedOf(n, t)).map { read =>
          (own ++ read.flatten).map(r => ItemKey(ItemType.Archive, r.revId) -> r.hidden).toMap
        }
      }

  private def logStates[F[_]](
      reader: SiteReader[F],
      name: String,
      ids: Set[Long],
      rows: Vector[LogRow]
  )(using m: MonadError[F]): F[Map[ItemKey, Hidden]] =
    def states(logs: Vector[Log]) =
      logs.map(l => ItemKey(ItemType.Logging, l.logId) -> l.hidden).toMap
    if ids.isEmpty then m.unit(Map.empty)
    else
      for
        by <- reader.logsBy(name)
        about <- Effects.each(AccountPages(name).titles)(page => reader.logsAbout(page.title))
        found = states(by ++ about.flatten)
        missing = ids.filterNot(id => found.contains(ItemKey(ItemType.Logging, id)))
        titles = rows.collect { case LogRow(id, title) if missing(id) => title }.distinct
        more <- Effects.each(titles)(reader.logsAbout)
      yield found ++ states(more.flatten)

  /** On each page of a planned clean edit: its current revision when its text still matches, and
    * the operator's (`me`) earlier revisions since the search started whose text is not hidden and
    * suppressed and still matches; a text that cannot be read counts as matching.
    */
  private def cleanedPages[F[_]](
      reader: SiteReader[F],
      me: String,
      plan: SitePlan,
      findings: SiteFindings,
      text: Matcher
  )(using m: MonadError[F]): F[Vector[ItemRef]] =
    val pages = plan.clean.distinctBy(_.pageId)
    def ref(r: Rev) =
      ItemRef(plan.site, ItemType.Revision, r.revId, Some(r.pageId), Some(r.title))
    Effects
      .each(pages) { edit =>
        reader.history(edit.pageId, findings.startedAt).flatMap { revs =>
          revs.lastOption match
            case None      => m.unit(Vector.empty[ItemRef])
            case Some(cur) =>
              val earlier = revs.init.filter(r =>
                !r.timestamp.isBefore(findings.startedAt) &&
                  r.user.exists(UserName.same(_, me)) &&
                  !FinderItems.done(Part.Text, r.hidden)
              )
              val toRead = earlier :+ cur
              reader.content(toRead.map(_.revId)).map { texts =>
                toRead.filter(r => texts.get(r.revId).flatten.forall(text.matches)).map(ref)
              }
        }
      }
      .map(_.flatten)

  /** The item a window row is about: its revision, else its log entry. */
  private def rowRef(site: Site)(c: Change): Option[ItemRef] =
    c.revId
      .map(id => ItemRef(site, ItemType.Revision, id, c.pageId, Some(c.title)))
      .orElse(c.logId.map(id => ItemRef(site, ItemType.Logging, id, None, None)))

/** What the verifier keeps of one reader's window: the namespaces of the planned deleted revisions'
  * titles, the titles of the rows of planned log entries, the matched rows an anonymous reader sees
  * since the window start, and the rows of activity since the search started (by the account or
  * matched, not the operator's), each once.
  */
private final case class Seen(
    ns: Map[String, Int],
    logRows: Vector[LogRow],
    visible: Vector[ItemRef],
    acts: Vector[Activity]
)

/** The planned item `ref` and the parts it must have hidden. */
private final case class PlannedItem(ref: ItemRef, parts: Set[Part])

/** The window row of the log entry `logId`, with its title. */
private final case class LogRow(logId: Long, title: String)

/** One act seen since the search started: a revision, a log entry, or (a row with neither) the time
  * of the row.
  */
private final case class Activity(
    revId: Option[Long],
    logId: Option[Long],
    at: Option[java.time.Instant]
)

private object Seen:
  val Empty: Seen = Seen(Map.empty, Vector.empty, Vector.empty, Vector.empty)
