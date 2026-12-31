package ua.org.wikimedia.mediawiki4s.bots.oversight.write

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.oversight.plan.{HandOff, HandOffReason, SitePlan, Stop}
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.*
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.Matcher
import ua.org.wikimedia.mediawiki4s.bots.{SafeError, Site}
import ua.org.wikimedia.mediawiki4s.cli.StopSignal
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.user.UserName

/** The fixed texts the bot sends; each may be overridden by an option. */
final case class Texts(
    summary: String,
    revdelReason: String,
    lockReason: String,
    blockReason: String
):
  override def toString: String = "Texts(...)"

object Texts:
  val Default: Texts = Texts("Removing personal data", "Personal data", "Cross-wiki abuse", "Abuse")

/** What was done on one wiki. `handOffs` are those the applier added (a stopped clean edit, a
  * deleted revision sharing its timestamp); `entry` is the outcome of suppressing the block's own
  * log entry (a block with `hideEntry`); `intermediate`, of suppressing the text of each revision a
  * clean edit saved before its last that still carries a string ([[CleanResult.carrying]]). Its
  * text shows counts only.
  */
final case class SiteOutcome(
    site: Site,
    stop: Option[Outcome],
    clean: Vector[CleanOutcome],
    items: Vector[ItemOutcome],
    handOffs: Vector[HandOff],
    entry: Option[Outcome] = None,
    intermediate: Vector[ItemOutcome] = Vector.empty
):
  override def toString: String =
    s"SiteOutcome(${site.id}, stop ${stop.fold("none")(_.toString)}, ${clean.size} clean edits, " +
      s"${items.size} items, ${intermediate.size} intermediate, ${handOffs.size} hand-offs)"

  /** Whether a write of the plan was not sent because the run was stopped. */
  def notSent: Boolean =
    stop.contains(Outcome.NotSent) || clean.exists(_.outcome == Outcome.NotSent) ||
      items.exists(_.outcome == Outcome.NotSent)

/** Carries out a reviewed plan. A write that fails is an `Outcome`, never a thrown error.
  *
  * A stop ([[StopSignal]]) is read before each unit of writes starts: a unit not started is
  * `Outcome.NotSent`, and a unit started runs to its end together with the follow-ups that cover
  * what the bot itself just did (a block's own log entry, a clean edit's every save and the text of
  * the revisions it saved that still carry a string).
  */
object Applier:

  def global(
      central: Central,
      name: UserName,
      lock: Stop.GlobalLock,
      texts: Texts
  ): Outcome =
    global(central, name, lock, texts, StopSignal())

  /** The global lock, `NotSent` when the stop was requested before it starts. */
  def global(
      central: Central,
      name: UserName,
      lock: Stop.GlobalLock,
      texts: Texts,
      stop: StopSignal
  ): Outcome =
    if stop.requested then Outcome.NotSent
    else safely(central.lock(name, lock.hide, texts.lockReason))

  /** [[site]] on one writer, every step in turn. */
  def site(
      writer: SiteWriter,
      name: UserName,
      plan: SitePlan,
      matcher: Matcher,
      texts: Texts
  ): SiteOutcome =
    site(Vector(writer), name, plan, matcher, texts, StopSignal())

  /** [[site]] that is never stopped. */
  def site(
      writers: Vector[SiteWriter],
      name: UserName,
      plan: SitePlan,
      matcher: Matcher,
      texts: Texts
  ): SiteOutcome =
    site(writers, name, plan, matcher, texts, StopSignal())

  /** Carries out one wiki's plan over `writers`, in the exposure order: the stop (on the first
    * writer; a block done with `hideEntry` then has its own log entry's target suppressed, the
    * entry found by `SiteWriter.blockEntry`), then the clean edits (the current text, which every
    * reader sees), then the summaries, the authors and the log entries, then the older revisions'
    * text. Each step ends on every writer before the next starts; the writers' shares of a step run
    * all at once.
    *
    * Within a step the work is split by page ([[Dealing]]): a clean edit and a revision suppression
    * go to the writer of their page id, the one the finder read the page with, so a page's clean
    * edit and the suppressions of its revisions run on one writer, in that order. Log entries,
    * deleted revisions and suppressions without a page are dealt in turn. A writer works its share
    * in plan order.
    *
    * A suppression that hides a revision's (or a deleted revision's) text and other parts is sent
    * in two: the other parts in the summaries' step, the text in the last one. Within a step, the
    * halves with the same type, target, page and parts are sent as one request (ids ascending, at
    * most the plan's `idsPerRequest` a request, the operator's multi-value limit). Each planned
    * id's outcome is a refusal for a shared timestamp if one of its requests had it (the id is
    * handed off), else `NotSent` when a request of it was not sent (a stop: the rerun sends the
    * whole id again), else the first refusal or failure among its requests, else `Done`, so there
    * is one outcome per planned id, in plan order. A deleted revision refused as sharing its
    * timestamp with an unplanned one (`WikiSiteWriter.SameTimestamp`) is also handed off
    * (`HandOffReason.SameTimestamp`) with its planned parts.
    *
    * A clean edit that saved more than one revision (undos, then a redaction) names those of them
    * before its last whose text still carries a string; each gets its text suppressed in the text
    * step, merged with the planned suppressions of its page, and its outcome is in
    * `SiteOutcome.intermediate`. A clean edit that saved something and then stopped leaves its last
    * revision current: that revision is handed off (`CleanEditStopped`), and the planned text
    * suppression of the plan's base revision, no longer current, is kept.
    *
    * `stop` is read before the block, each clean edit and each `revisiondelete`. After a stop a
    * request is cut to the ids of revisions the clean edits saved that still carry a string, the
    * others `NotSent`; a clean edit not sent is neither a hand-off nor a failure, and its base
    * revision's planned text suppression stays planned (and `NotSent`).
    */
  def site(
      writers: Vector[SiteWriter],
      name: UserName,
      plan: SitePlan,
      matcher: Matcher,
      texts: Texts,
      stop: StopSignal
  ): SiteOutcome =
    require(writers.nonEmpty, "at least one writer")
    def work[A, B](items: Vector[A])(pageOf: A => Option[PageId])(
        act: (SiteWriter, A) => B
    ): Vector[B] = Dealing.deal(writers, items)(pageOf)(act)
    val first = writers.head
    val blocked = plan.stop.map { block =>
      if stop.requested then Outcome.NotSent
      else safely(first.block(name, block.hideName, block.reblock, texts.blockReason))
    }
    // A sent block's own entry is hidden whatever the flag says now.
    val entry = blocked match
      case Some(Outcome.Done) if plan.stop.exists(_.hideEntry) =>
        Some(hideEntry(first, plan.site, name, texts.revdelReason))
      case _ => None
    val cleaned = work(plan.clean)(e => Some(e.pageId)) { (writer, edit) =>
      if stop.requested then CleanResult(Outcome.NotSent)
      else safelyClean(writer.clean(edit, texts.summary, matcher))
    }
    val followUp = afterCleaning(plan, plan.clean.zip(cleaned).map(CleanDone(_, _)))
    val carryingIds = followUp.carrying.flatMap(_.ids).toSet
    val send = (part: Vector[Suppression[?]]) =>
      work(part)(pageOf) { (writer, s) =>
        if !stop.requested then suppressOne(writer, s, texts.revdelReason)
        else stopped(writer, plan.site, s, carryingIds, texts.revdelReason)
      }
    val all = suppressAll(send, plan.idsPerRequest, followUp.suppressions ++ followUp.carrying)
    val (items, intermediate) = all.splitAt(followUp.suppressions.map(_.ids.size).sum)
    val parts = plan.suppressions
      .flatMap(s => s.ids.map(id => ItemKey(s.kind, id) -> s.hide))
      .groupMapReduce((key, _) => key)((_, hide) => hide)(_ ++ _)
    val shared = items
      .filter(_.outcome == SharedTimestamp)
      .distinctBy(_.item.key)
      .map { i =>
        val hide = parts.getOrElse(i.item.key, Set.empty[Part])
        HandOff(plan.site, Some(i.item), hide, HandOffReason.SameTimestamp, None)
      }
    val clean = followUp.results.map(done => CleanOutcome(done.edit, done.result.outcome))
    SiteOutcome(plan.site, blocked, clean, items, followUp.handOffs ++ shared, entry, intermediate)

  /** A suppression once the operator asked the run to stop: only the revisions that the clean edits
    * saved still carrying a string are sent, since they are public history the bot made; every
    * other id is `NotSent`.
    */
  private def stopped[Id](
      writer: SiteWriter,
      site: Site,
      s: Suppression[Id],
      carrying: Set[RevisionId],
      reason: String
  ): Vector[ItemOutcome] =
    val carried: Id => Boolean = s.kind match
      case Kind.Revision => carrying
      case _             => _ => false
    val (kept, cut) = s.ids.partition(carried)
    val notSent =
      cut.map(id => ItemOutcome(ItemRef(site, s.kind, id, None, s.target), Outcome.NotSent))
    val sent =
      if kept.isEmpty then Vector.empty
      else suppressOne(writer, s.copy(ids = kept), reason)
    sent ++ notSent

  /** What the clean edits leave to the suppressions: the planned suppressions without the text of a
    * failed clean edit's base revision that it left current, a hand-off of each clean edit that
    * stopped with a revision of its own or the plan's current, and the text suppression of each
    * revision a clean edit saved on the way that still carries a string.
    */
  private def afterCleaning(
      plan: SitePlan,
      results: Vector[CleanDone]
  ): CleanFollowUp =
    // A clean edit not sent (a stop) left everything as planned: neither failed nor done.
    val failed =
      results.filter(r => r.result.outcome != Outcome.Done && r.result.outcome != Outcome.NotSent)
    // A failed clean edit that saved nothing leaves the plan's base revision current.
    val suppressions = withoutText(
      plan.suppressions,
      failed.collect { case CleanDone(e, r) if !Outdated(r.outcome) && r.saved.isEmpty => e }
    )
    val handOffs = failed.collect {
      case CleanDone(e, r) if r.outcome != Outcome.Refused(WikiSiteWriter.NoChange) =>
        val current = r.saved.lastOption.getOrElse(e.baseRevId)
        HandOff(
          plan.site,
          Some(ItemRef(plan.site, Kind.Revision, current, Some(e.pageId), None)),
          Set(Part.Text),
          HandOffReason.CleanEditStopped,
          Some(Links.deletePage(e.pageId))
        )
    }
    val carrying = results.collect {
      case CleanDone(e, r) if r.carrying.nonEmpty =>
        Suppression(
          plan.site,
          Kind.Revision,
          Some(e.title),
          r.carrying.distinct.sorted,
          Set(Part.Text),
          Some(e.pageId)
        )
    }
    CleanFollowUp(results, suppressions, handOffs, carrying)

  /** The block's own log entry found (`SiteWriter.blockEntry`) and its target (the account's name)
    * suppressed; `Refused("noentry")` when no entry is found.
    */
  private def hideEntry(
      writer: SiteWriter,
      site: Site,
      name: UserName,
      reason: String
  ): Outcome =
    safely(writer.blockEntry(name) match
      case None     => Outcome.Refused(NoEntry)
      case Some(id) =>
        val s = Suppression(site, Kind.Logging, None, Vector(id), Set(Part.Target))
        suppressOne(writer, s, reason).headOption
          .fold(Outcome.Refused(WikiSiteWriter.NotInAnswer): Outcome)(_.outcome))

  /** A deleted revision refused as sharing its timestamp with one not planned: handed off. */
  private val SharedTimestamp: Outcome = Outcome.Refused(WikiSiteWriter.SameTimestamp)

  /** No block log entry of the operator's was found for the account. */
  private val NoEntry = "noentry"

  /** Left names the first text that the matcher matches (`summary`, `revdelReason`, `lockReason` or
    * `blockReason`), never the text.
    */
  def checkTexts(texts: Texts, matcher: Matcher): Either[String, Texts] =
    val fields = Vector(
      "summary" -> texts.summary,
      "revdelReason" -> texts.revdelReason,
      "lockReason" -> texts.lockReason,
      "blockReason" -> texts.blockReason
    )
    fields.collectFirst { case (n, t) if matcher.matches(t) => n }.toLeft(texts)

  /** A clean edit refused because the plan's revision is no longer current: the page was edited
    * (`nochange`, nothing left to clean) or moved (`moved`, a new revision). Its text can still be
    * suppressed; only a move leaves the current text to a person.
    */
  private val Outdated: Set[Outcome] =
    Set(Outcome.Refused(WikiSiteWriter.NoChange), Outcome.Refused(WikiSiteWriter.Moved))

  private def safely(action: => Outcome): Outcome =
    try action
    catch case NonFatal(e) => Outcome.Failed(SafeError.describe(e))

  /** [[safely]] for a clean edit: a failure names no revision saved (the verifier reads the
    * operator's revisions on the page again).
    */
  private def safelyClean(action: => CleanResult): CleanResult =
    try action
    catch case NonFatal(e) => CleanResult(Outcome.Failed(SafeError.describe(e)))

  /** The page that decides a suppression's writer: a revision suppression's page id. */
  private def pageOf(s: Suppression[?]): Option[PageId] =
    s.pageId.filter(_ => s.kind == Kind.Revision)

  /** The suppressions in two steps, each through `send`: the summaries' step (log entries whole,
    * the other parts of the rest) and the text step, each step's halves merged by type, target,
    * page and parts, at most `limit` ids a request; then one outcome per id of each suppression, in
    * plan order: a refusal for a shared timestamp if there is one (the id is handed off whole, and
    * a rerun would meet the same refusal), else `NotSent` if any of its requests was not sent, else
    * the first that is not `Done`.
    */
  private def suppressAll(
      send: Vector[Suppression[?]] => Vector[Vector[ItemOutcome]],
      limit: Int,
      suppressions: Vector[Suppression[?]]
  ): Vector[ItemOutcome] =
    val indexed = suppressions.zipWithIndex
    val meta = indexed.flatMap { (s, k) =>
      if s.kind == Kind.Logging then Some(Half(k, s))
      else Option.when((s.hide - Part.Text).nonEmpty)(Half(k, s.copy(hide = s.hide - Part.Text)))
    }
    val text = indexed.flatMap { (s, k) =>
      Option.when(s.kind != Kind.Logging && s.hide(Part.Text))(
        Half(k, s.copy(hide = Set(Part.Text)))
      )
    }

    /** The requests of a step, each with the planned suppressions (by index) of each of its ids. */
    def requests(part: Vector[Half]): Vector[Request] =
      part
        .groupBy(h =>
          (h.suppression.kind, h.suppression.target, h.suppression.pageId, h.suppression.hide)
        )
        .toVector
        .sortBy((_, members) => members.map(_.index).min)
        .flatMap((_, members) => requestsOf(members.head.suppression, members, limit))
    def run(part: Vector[Half]): Vector[Answer] =
      val sent = requests(part)
      val answers = send(sent.map(_.suppression))
      for
        (request, outcomes) <- sent.zip(answers)
        o <- outcomes
        index <- request.owners.getOrElse(o.item.key, Vector.empty)
      yield Answer(index, o)
    val first = run(meta)
    val second = run(text)
    val byIndex = (first ++ second).groupMap(_.index)(_.outcome)
    indexed.flatMap((s, k) => outcomesOf(s, byIndex.getOrElse(k, Vector.empty)))

  /** The requests of one group of halves, all of the kind of `first`: each id once, in order, at
    * most `limit` a request, with the planned suppressions (by index) it belongs to.
    */
  private def requestsOf[Id](
      first: Suppression[Id],
      members: Vector[Half],
      limit: Int
  ): Vector[Request] =
    val owners = members
      .flatMap(h => h.suppression.items.flatMap(Kind.refine(first.kind, _)).map(_.id -> h.index))
      .groupMap((id, _) => id)((_, index) => index)
      .map((id, indices) => id -> indices.distinct)
    owners.keys.toVector
      .sortBy(first.kind.number)
      .grouped(limit)
      .map { ids =>
        Request(first.copy(ids = ids), ids.map(id => ItemKey(first.kind, id) -> owners(id)).toMap)
      }
      .toVector

  /** One outcome per id of `s`: a shared timestamp's refusal if any of `answered` has it, else
    * `NotSent` if any has it, else the first that is not `Done`; `Refused("notinanswer")` for an id
    * no answer named.
    */
  private def outcomesOf[Id](
      s: Suppression[Id],
      answered: Vector[ItemOutcome]
  ): Vector[ItemOutcome] =
    val byKey = answered.groupBy(_.item.key)
    s.items.map { item =>
      byKey
        .get(item.key)
        .fold(ItemOutcome(item, Outcome.Refused(WikiSiteWriter.NotInAnswer)))(os =>
          os.find(_.outcome == SharedTimestamp)
            .orElse(os.find(_.outcome == Outcome.NotSent))
            .orElse(os.find(_.outcome != Outcome.Done))
            .getOrElse(os.head)
        )
    }

  private def suppressOne(
      writer: SiteWriter,
      s: Suppression[?],
      reason: String
  ): Vector[ItemOutcome] =
    try writer.suppress(s, reason)
    catch
      case NonFatal(e) =>
        val failed = Outcome.Failed(SafeError.describe(e))
        s.items.map(ItemOutcome(_, failed))

  /** The suppressions without `Text` on the formerly current revisions of the failed clean edits
    * (those not [[Outdated]]); a suppression that also covers other revisions is split so they keep
    * it.
    */
  private def withoutText(
      suppressions: Vector[Suppression[?]],
      failed: Vector[CleanEdit]
  ): Vector[Suppression[?]] =
    val ids = failed.map(_.baseRevId).toSet
    suppressions.flatMap(s => withoutTextOf(s, ids))

  /** [[withoutText]] of one suppression: a revision suppression hiding the text of any of `ids` is
    * split, those ids keeping only the other parts; any other suppression stays as it is.
    */
  private def withoutTextOf[Id](s: Suppression[Id], ids: Set[RevisionId]): Vector[Suppression[?]] =
    s.kind match
      case Kind.Revision if s.hide(Part.Text) && s.ids.exists(ids) =>
        val (stopped, kept) = s.ids.partition(ids)
        val rest = s.hide - Part.Text
        Option.when(kept.nonEmpty)(s.copy(ids = kept)).toVector ++
          Option.when(rest.nonEmpty)(s.copy(ids = stopped, hide = rest)).toVector
      case _ => Vector(s)

  /** A clean edit with what it did. */
  private final case class CleanDone(edit: CleanEdit, result: CleanResult)

  /** The clean edits' results and what they leave to the suppressions ([[Applier]]). */
  private final case class CleanFollowUp(
      results: Vector[CleanDone],
      suppressions: Vector[Suppression[?]],
      handOffs: Vector[HandOff],
      carrying: Vector[Suppression[RevisionId]]
  )

  /** One step's half of the planned suppression at `index`. */
  private final case class Half(index: Int, suppression: Suppression[?])

  /** One `revisiondelete` of a step, with the planned suppressions (by index) of each of its ids.
    */
  private final case class Request(
      suppression: Suppression[?],
      owners: Map[ItemKey[?], Vector[Int]]
  )

  /** An id's outcome in a request, for the planned suppression at `index`. */
  private final case class Answer(index: Int, outcome: ItemOutcome)
