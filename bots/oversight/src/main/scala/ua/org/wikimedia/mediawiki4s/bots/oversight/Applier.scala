package ua.org.wikimedia.mediawiki4s.bots.oversight

import sttp.monad.MonadError
import ua.org.wikimedia.mediawiki4s.bots.{SafeError, Site}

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

  def site[F[_]](
      writer: SiteWriter[F],
      name: String,
      plan: SitePlan,
      matcher: Matcher,
      texts: Texts
  )(using m: MonadError[F]): F[SiteOutcome] =
    val stopStep: F[Option[Outcome]] = plan.stop match
      case Some(block) =>
        m.map(safely(writer.block(name, block.hideName, block.reblock, texts.blockReason)))(o =>
          Some(o)
        )
      case None => m.unit(None)
    m.flatMap(stopStep) { stop =>
      m.flatMap(cleanAll(writer, plan.clean, matcher, texts)) { clean =>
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
        m.map(suppressAll(writer, plan.site, suppressions, texts.revdelReason)) { items =>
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

  private def cleanAll[F[_]](
      writer: SiteWriter[F],
      edits: Vector[CleanEdit],
      matcher: Matcher,
      texts: Texts
  )(using m: MonadError[F]): F[Vector[(CleanEdit, Outcome)]] =
    edits.foldLeft(m.unit(Vector.empty[(CleanEdit, Outcome)])) { (acc, edit) =>
      m.flatMap(acc) { done =>
        m.map(safely(writer.clean(edit, texts.summary, matcher)))(o => done :+ (edit -> o))
      }
    }

  private def suppressAll[F[_]](
      writer: SiteWriter[F],
      site: Site,
      suppressions: Vector[Suppression],
      reason: String
  )(using m: MonadError[F]): F[Vector[ItemOutcome]] =
    suppressions.foldLeft(m.unit(Vector.empty[ItemOutcome])) { (acc, s) =>
      m.flatMap(acc) { done =>
        val one = m.handleError(m.suspend(writer.suppress(s, reason))) { case e: Throwable =>
          val failed = Outcome.Failed(SafeError.describe(e))
          m.unit(
            s.ids.map(id => ItemOutcome(ItemRef(site, s.itemType, id, None, s.target), failed))
          )
        }
        m.map(one)(done ++ _)
      }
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
