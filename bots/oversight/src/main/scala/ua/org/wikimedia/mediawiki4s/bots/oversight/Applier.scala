package ua.org.wikimedia.mediawiki4s.bots.oversight

import sttp.monad.MonadError
import ua.org.wikimedia.mediawiki4s.bots.{Parallel, SafeError, Site}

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

/** What was done on one wiki. `handOffs` are those the applier added (a stopped clean edit). Its
  * text shows counts only.
  */
final case class SiteOutcome(
    site: Site,
    stop: Option[Outcome],
    clean: Vector[(CleanEdit, Outcome)],
    items: Vector[ItemOutcome],
    handOffs: Vector[HandOff]
):
  override def toString: String =
    s"SiteOutcome(${site.id}, stop ${stop.fold("none")(_.toString)}, ${clean.size} clean edits, " +
      s"${items.size} items, ${handOffs.size} hand-offs)"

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
    * writer), then the clean edits (the current text, which every reader sees), then the summaries,
    * the authors and the log entries, then the older revisions' text. Each step ends on every
    * writer before the next starts; `parallel` runs the writers' shares of a step.
    *
    * Within a step the work is split by page: the pages of the clean edits and of the revisions'
    * suppressions are dealt to the writers in turn, in plan order, so a page's clean edit and the
    * suppressions of its revisions go to one writer, in that order. Log entries, deleted revisions
    * and suppressions without a page are dealt in turn too, each by itself. A writer works its
    * share in plan order.
    *
    * A suppression that hides a revision's (or a deleted revision's) text and other parts is sent
    * in two: the other parts in the summaries' step, the text in the last one. Its outcome per id
    * is the first refusal or failure of the two, else `Done`, so there is one outcome per planned
    * id, in plan order.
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
    val work = Shares(writers, parallel, plan)
    val stopStep: F[Option[Outcome]] = plan.stop match
      case Some(block) =>
        m.map(
          safely(writers.head.block(name, block.hideName, block.reblock, texts.blockReason))
        )(o => Some(o))
      case None => m.unit(None)
    m.flatMap(stopStep) { stop =>
      val cleaning = work.step(plan.clean)(e => Some(e.title)) { (writer, edit) =>
        safely(writer.clean(edit, texts.summary, matcher))
      }
      m.flatMap(m.map(cleaning)(plan.clean.zip(_))) { clean =>
        val failed = clean.collect { case (e, o) if o != Outcome.Done => (e, o) }
        val suppressions = withoutText(
          plan.suppressions,
          failed.collect { case (e, o) if !Outdated(o) => e }
        )
        val stopped = failed.collect {
          case (e, o) if o != Outcome.Refused(WikiSiteWriter.NoChange) => e
        }
        val handOffs = stopped.map(e =>
          HandOff(
            plan.site,
            Some(ItemRef(plan.site, ItemType.Revision, e.baseRevId, Some(e.pageId), None)),
            Set(Part.Text),
            HandOffReason.CleanEditStopped,
            Some(s"index.php?curid=${e.pageId}&action=delete")
          )
        )
        m.map(suppressAll(work, plan.site, suppressions, texts.revdelReason)) { items =>
          SiteOutcome(plan.site, stop, clean, items, handOffs)
        }
      }
    }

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
    m.handleError(m.suspend(action)) { case e: Throwable =>
      m.unit(Outcome.Failed(SafeError.describe(e)): Outcome)
    }

  /** The suppressions in two steps, the summaries' step (log entries whole, the other parts of the
    * rest) and the text step, then one outcome per id of each suppression, in plan order.
    */
  private def suppressAll[F[_]](
      work: Shares[F],
      site: Site,
      suppressions: Vector[Suppression],
      reason: String
  )(using m: MonadError[F]): F[Vector[ItemOutcome]] =
    val indexed = suppressions.zipWithIndex
    val meta = indexed.flatMap { (s, k) =>
      if s.itemType == ItemType.Logging then Some(k -> s)
      else Option.when((s.hide - Part.Text).nonEmpty)(k -> s.copy(hide = s.hide - Part.Text))
    }
    val text = indexed.flatMap { (s, k) =>
      Option.when(s.itemType != ItemType.Logging && s.hide(Part.Text))(
        k -> s.copy(hide = Set(Part.Text))
      )
    }
    def page(s: Suppression) = s.target.filter(_ => s.itemType == ItemType.Revision)
    def run(part: Vector[(Int, Suppression)]): F[Vector[(Int, Vector[ItemOutcome])]] =
      m.map(work.step(part.map(_._2))(page)((writer, s) => suppressOne(writer, site, s, reason)))(
        part.map(_._1).zip(_)
      )
    m.flatMap(run(meta)) { first =>
      m.map(run(text)) { second =>
        val byIndex = (first ++ second).groupMap(_._1)(_._2)
        suppressions.indices.toVector.flatMap { k =>
          val all = byIndex.getOrElse(k, Vector.empty).flatten
          val byId = all.groupBy(_.item.id)
          all.map(_.item.id).distinct.map { id =>
            val outcomes = byId(id)
            outcomes.find(_.outcome != Outcome.Done).getOrElse(outcomes.head)
          }
        }
      }
    }

  private def suppressOne[F[_]](
      writer: SiteWriter[F],
      site: Site,
      s: Suppression,
      reason: String
  )(using m: MonadError[F]): F[Vector[ItemOutcome]] =
    m.handleError(m.suspend(writer.suppress(s, reason))) { case e: Throwable =>
      val failed = Outcome.Failed(SafeError.describe(e))
      m.unit(s.ids.map(id => ItemOutcome(ItemRef(site, s.itemType, id, None, s.target), failed)))
    }

  /** How one wiki's work is dealt to its writers: each page of the plan (by title: the clean edits'
    * pages, then the revisions' suppressions' targets) to the writers in turn.
    */
  private final class Shares[F[_]](
      writers: Vector[SiteWriter[F]],
      parallel: Parallel[F],
      plan: SitePlan
  )(using m: MonadError[F]):
    private val n = writers.size
    private val pages: Map[String, Int] =
      (plan.clean.map(_.title) ++ plan.suppressions.collect {
        case s if s.itemType == ItemType.Revision => s.target
      }.flatten).distinct.zipWithIndex.map((title, i) => title -> i % n).toMap

    /** `act` on every item, each on the writer of its page (`pageOf`), else dealt in turn; the
      * writers' shares run through `parallel`, each in order; the results in the order of `items`.
      */
    def step[A, B](items: Vector[A])(pageOf: A => Option[String])(
        act: (SiteWriter[F], A) => F[B]
    ): F[Vector[B]] =
      var dealt = 0
      val assigned = items.zipWithIndex.map { (a, i) =>
        val writer = pageOf(a).flatMap(pages.get).getOrElse {
          dealt += 1
          (dealt - 1) % n
        }
        (writer, a, i)
      }
      val jobs = assigned.groupBy(_._1).toVector.sortBy(_._1).map { (w, share) => () =>
        share.foldLeft(m.unit(Vector.empty[(Int, B)])) { case (acc, (_, a, i)) =>
          m.flatMap(acc)(done => m.map(act(writers(w), a))(b => done :+ (i -> b)))
        }
      }
      m.map(parallel.all(jobs))(_.flatten.sortBy(_._1).map(_._2))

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
