package ua.org.wikimedia.mediawiki4s.bots.oversight

import scala.util.control.NonFatal
import sttp.monad.MonadError
import sttp.monad.syntax.*
import ua.org.wikimedia.mediawiki4s.bots.Parallel
import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.bots.Site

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

/** Carries out a reviewed plan. A write that fails is an `Outcome`, never an error in `F`. */
object Applier:

  def global[F[_]](central: Central[F], name: String, lock: Stop.GlobalLock, texts: Texts)(using
      m: MonadError[F]
  ): F[Outcome] =
    safely(central.lock(name, lock.hide, texts.lockReason))

  /** [[site]] on one writer, every step in turn. */
  def site[F[_]](
      writer: SiteWriter[F],
      name: String,
      plan: SitePlan,
      matcher: Matcher,
      texts: Texts
  )(using m: MonadError[F]): F[SiteOutcome] =
    site(Vector(writer), Parallel.sequential[F], name, plan, matcher, texts)

  /** Carries out one wiki's plan over `writers`, in the exposure order: the stop (on the first
    * writer; a block done with `hideEntry` then has its own log entry's target suppressed, the
    * entry found by `SiteWriter.blockEntry`), then the clean edits (the current text, which every
    * reader sees), then the summaries, the authors and the log entries, then the older revisions'
    * text. Each step ends on every writer before the next starts; `parallel` runs the writers'
    * shares of a step.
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
    * id's outcome is the first refusal or failure among its requests, else `Done`, so there is one
    * outcome per planned id, in plan order. A deleted revision refused as sharing its timestamp
    * with an unplanned one (`WikiSiteWriter.SameTimestamp`) is also handed off
    * (`HandOffReason.SameTimestamp`) with its planned parts.
    *
    * A clean edit that saved more than one revision (undos, then a redaction) names those of them
    * before its last whose text still carries a string; each gets its text suppressed in the text
    * step, merged with the planned suppressions of its page, and its outcome is in
    * `SiteOutcome.intermediate`. A clean edit that saved something and then stopped leaves its last
    * revision current: that revision is handed off (`CleanEditStopped`), and the planned text
    * suppression of the plan's base revision, no longer current, is kept.
    */
  def site[F[_]](
      writers: Vector[SiteWriter[F]],
      parallel: Parallel[F],
      name: String,
      plan: SitePlan,
      matcher: Matcher,
      texts: Texts
  )(using m: MonadError[F]): F[SiteOutcome] =
    require(writers.nonEmpty, "at least one writer")
    def work[A, B](items: Vector[A])(pageOf: A => Option[Long])(
        act: (SiteWriter[F], A) => F[B]
    ): F[Vector[B]] = Dealing.deal(writers, parallel, items)(pageOf)(act)
    val first = writers.head
    val send = (part: Vector[Suppression]) =>
      work(part)(pageOf)((writer, s) => suppressOne(writer, plan.site, s, texts.revdelReason))
    for
      stop <- plan.stop.fold(m.unit(Option.empty[Outcome])) { block =>
        safely(first.block(name, block.hideName, block.reblock, texts.blockReason)).map(Some(_))
      }
      entry <- stop match
        case Some(Outcome.Done) if plan.stop.exists(_.hideEntry) =>
          hideEntry(first, plan.site, name, texts.revdelReason).map(Some(_))
        case _ => m.unit(Option.empty[Outcome])
      cleaned <- work(plan.clean)(e => Some(e.pageId)) { (writer, edit) =>
        safelyClean(writer.clean(edit, texts.summary, matcher))
      }
      followUp = afterCleaning(plan, plan.clean.zip(cleaned).map(CleanDone(_, _)))
      all <- suppressAll(send, plan.idsPerRequest, followUp.suppressions ++ followUp.carrying)
    yield
      val (items, intermediate) = all.splitAt(followUp.suppressions.map(_.ids.size).sum)
      val parts = plan.suppressions
        .flatMap(s => s.ids.map(id => ItemKey(s.itemType, id) -> s.hide))
        .groupMapReduce((key, _) => key)((_, hide) => hide)(_ ++ _)
      val shared = items
        .filter(_.outcome == Outcome.Refused(WikiSiteWriter.SameTimestamp))
        .distinctBy(_.item.key)
        .map { i =>
          val hide = parts.getOrElse(i.item.key, Set.empty[Part])
          HandOff(plan.site, Some(i.item), hide, HandOffReason.SameTimestamp, None)
        }
      val clean = followUp.results.map(done => CleanOutcome(done.edit, done.result.outcome))
      SiteOutcome(plan.site, stop, clean, items, followUp.handOffs ++ shared, entry, intermediate)

  /** What the clean edits leave to the suppressions: the planned suppressions without the text of a
    * failed clean edit's base revision that it left current, a hand-off of each clean edit that
    * stopped with a revision of its own or the plan's current, and the text suppression of each
    * revision a clean edit saved on the way that still carries a string.
    */
  private def afterCleaning(
      plan: SitePlan,
      results: Vector[CleanDone]
  ): CleanFollowUp =
    val failed = results.filter(_.result.outcome != Outcome.Done)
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
          Some(ItemRef(plan.site, ItemType.Revision, current, Some(e.pageId), None)),
          Set(Part.Text),
          HandOffReason.CleanEditStopped,
          Some(Links.deletePage(e.pageId))
        )
    }
    val carrying = results.collect {
      case CleanDone(e, r) if r.carrying.nonEmpty =>
        Suppression(
          plan.site,
          ItemType.Revision,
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
  private def hideEntry[F[_]](writer: SiteWriter[F], site: Site, name: String, reason: String)(using
      m: MonadError[F]
  ): F[Outcome] =
    safely(m.suspend(writer.blockEntry(name)).flatMap {
      case None     => m.unit(Outcome.Refused(NoEntry): Outcome)
      case Some(id) =>
        val s = Suppression(site, ItemType.Logging, None, Vector(id), Set(Part.Target))
        suppressOne(writer, site, s, reason).map(
          _.headOption.fold(Outcome.Refused(WikiSiteWriter.NotInAnswer): Outcome)(_.outcome)
        )
    })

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

  private def safely[F[_]](action: => F[Outcome])(using m: MonadError[F]): F[Outcome] =
    m.handleError(m.suspend(action)) { case NonFatal(e) =>
      m.unit(Outcome.Failed(SafeError.describe(e)): Outcome)
    }

  /** [[safely]] for a clean edit: a failure names no revision saved (the verifier reads the
    * operator's revisions on the page again).
    */
  private def safelyClean[F[_]](action: => F[CleanResult])(using m: MonadError[F]): F[CleanResult] =
    m.handleError(m.suspend(action)) { case NonFatal(e) =>
      m.unit(CleanResult(Outcome.Failed(SafeError.describe(e))))
    }

  /** The page that decides a suppression's writer: a revision suppression's page id. */
  private def pageOf(s: Suppression): Option[Long] =
    s.pageId.filter(_ => s.itemType == ItemType.Revision)

  /** The suppressions in two steps, each through `send`: the summaries' step (log entries whole,
    * the other parts of the rest) and the text step, each step's halves merged by type, target,
    * page and parts, at most `limit` ids a request; then one outcome per id of each suppression, in
    * plan order.
    */
  private def suppressAll[F[_]](
      send: Vector[Suppression] => F[Vector[Vector[ItemOutcome]]],
      limit: Int,
      suppressions: Vector[Suppression]
  )(using m: MonadError[F]): F[Vector[ItemOutcome]] =
    val indexed = suppressions.zipWithIndex
    val meta = indexed.flatMap { (s, k) =>
      if s.itemType == ItemType.Logging then Some(Half(k, s))
      else Option.when((s.hide - Part.Text).nonEmpty)(Half(k, s.copy(hide = s.hide - Part.Text)))
    }
    val text = indexed.flatMap { (s, k) =>
      Option.when(s.itemType != ItemType.Logging && s.hide(Part.Text))(
        Half(k, s.copy(hide = Set(Part.Text)))
      )
    }

    /** The requests of a step, each with the planned suppressions (by index) of each of its ids. */
    def requests(part: Vector[Half]): Vector[Request] =
      part
        .groupBy(h =>
          (h.suppression.itemType, h.suppression.target, h.suppression.pageId, h.suppression.hide)
        )
        .toVector
        .sortBy((_, members) => members.map(_.index).min)
        .flatMap { (_, members) =>
          val owners = members
            .flatMap(h => h.suppression.ids.map(id => id -> h.index))
            .groupMap((id, _) => id)((_, index) => index)
            .map((id, indices) => id -> indices.distinct)
          owners.keys.toVector.sorted.grouped(limit).map { ids =>
            Request(
              members.head.suppression.copy(ids = ids),
              owners.view.filterKeys(ids.toSet).toMap
            )
          }
        }
    def run(part: Vector[Half]): F[Vector[Answer]] =
      val sent = requests(part)
      send(sent.map(_.suppression)).map { answers =>
        for
          (request, outcomes) <- sent.zip(answers)
          o <- outcomes
          index <- request.owners.getOrElse(o.item.id, Vector.empty)
        yield Answer(index, o)
      }
    for
      first <- run(meta)
      second <- run(text)
    yield
      val byIndex = (first ++ second).groupMap(_.index)(_.outcome)
      indexed.flatMap { (s, k) =>
        val byId = byIndex.getOrElse(k, Vector.empty).groupBy(_.item.id)
        s.ids.map { id =>
          byId
            .get(id)
            .fold(missing(s, id))(os => os.find(_.outcome != Outcome.Done).getOrElse(os.head))
        }
      }

  /** The outcome of a planned id that no answer named. */
  private def missing(s: Suppression, id: Long): ItemOutcome =
    ItemOutcome(
      ItemRef(s.site, s.itemType, id, None, s.target),
      Outcome.Refused(WikiSiteWriter.NotInAnswer)
    )

  private def suppressOne[F[_]](
      writer: SiteWriter[F],
      site: Site,
      s: Suppression,
      reason: String
  )(using m: MonadError[F]): F[Vector[ItemOutcome]] =
    m.handleError(m.suspend(writer.suppress(s, reason))) { case NonFatal(e) =>
      val failed = Outcome.Failed(SafeError.describe(e))
      m.unit(s.ids.map(id => ItemOutcome(ItemRef(site, s.itemType, id, None, s.target), failed)))
    }

  /** The suppressions without `Text` on the formerly current revisions of the failed clean edits
    * (those not [[Outdated]]); a suppression that also covers other revisions is split so they keep
    * it.
    */
  private def withoutText(
      suppressions: Vector[Suppression],
      failed: Vector[CleanEdit]
  ): Vector[Suppression] =
    val ids = failed.map(_.baseRevId).toSet
    suppressions.flatMap { s =>
      if s.itemType != ItemType.Revision || !s.hide(Part.Text) || !s.ids.exists(ids) then Vector(s)
      else
        val (stopped, kept) = s.ids.partition(ids)
        val rest = s.hide - Part.Text
        Option.when(kept.nonEmpty)(s.copy(ids = kept)).toVector ++
          Option.when(rest.nonEmpty)(s.copy(ids = stopped, hide = rest)).toVector
    }

  /** A clean edit with what it did. */
  private final case class CleanDone(edit: CleanEdit, result: CleanResult)

  /** The clean edits' results and what they leave to the suppressions ([[Applier]]). */
  private final case class CleanFollowUp(
      results: Vector[CleanDone],
      suppressions: Vector[Suppression],
      handOffs: Vector[HandOff],
      carrying: Vector[Suppression]
  )

  /** One step's half of the planned suppression at `index`. */
  private final case class Half(index: Int, suppression: Suppression)

  /** One `revisiondelete` of a step, with the planned suppressions (by index) of each of its ids.
    */
  private final case class Request(suppression: Suppression, owners: Map[Long, Vector[Int]])

  /** An id's outcome in a request, for the planned suppression at `index`. */
  private final case class Answer(index: Int, outcome: ItemOutcome)
