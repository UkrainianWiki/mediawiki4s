package ua.org.wikimedia.mediawiki4s.bots.oversight.run

import ua.org.wikimedia.mediawiki4s.bots.oversight.plan.*
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.{
  CleanKind,
  CleanOutcome,
  ItemRef,
  Outcome,
  Part
}
import ua.org.wikimedia.mediawiki4s.bots.oversight.write.{SiteOutcome, Verification}

/** What the operator did not apply: the planned global lock declined (its outcome `None`, the
  * global account untouched), and the wikis left unapplied, each with its state:
  * [[Report.NotApplied]] (answered `no`), [[Report.DeclinedState]] (planned again without the
  * declined lock and not accepted then) or [[Report.LockNotDoneState]] (planned again because the
  * lock was not done and not accepted then).
  */
final case class Declined(lock: Option[Stop.GlobalLock], sites: Map[String, String]):
  override def toString: String = s"Declined(lock ${lock.isDefined}, ${sites.size} wikis)"

object Declined:
  val Nothing: Declined = Declined(None, Map.empty)

  /** The state of a planned global lock the operator declined. */
  val LockState: String = "declined"

/** The three texts the operator sees: the run report, the hand-off list and the saved plan. They
  * show wiki ids, item types with numeric ids, part names, reason names, outcome codes and the link
  * forms of a hand-off (`index.php?curid={pageId}&action=delete`,
  * `index.php?curid={pageId}&action=history`, `Special:AbuseLog/{id}`); never a title, a text, a
  * summary, a preview or an account name.
  */
object Report:

  /** [[render]] of a run that searched every wiki. */
  def render(
      plan: Plan,
      global: Option[Outcome],
      outcomes: Vector[SiteOutcome],
      checks: Vector[Verification]
  ): String = render(plan, global, outcomes, checks, Vector.empty, Declined.Nothing)

  /** The run report: the global lock, then per wiki its state ([[state]]), what was done and what
    * failed with the wiki's code, then a line `wiki {id}: not searched: {why}` for each wiki of
    * `notSearched` (a wiki the central wiki could not place, or one the bot could not open or
    * search; `why` is the bot's own text or a `SafeError` description), followed, when `outcomes`
    * holds the wiki's block made before the search, by its outcome. A `declined` lock is
    * `global lock: declined (not applied)`, and a wiki of `declined.sites` without a verification
    * has the state given there.
    */
  def render(
      plan: Plan,
      global: Option[Outcome],
      outcomes: Vector[SiteOutcome],
      checks: Vector[Verification],
      notSearched: Vector[NotSearched],
      declined: Declined
  ): String =
    val head = plan.global match
      case None if declined.lock.isDefined => "global lock: declined (not applied)"
      case None                            => "global lock: none"
      case Some(lock)                      =>
        val done = global.fold("not applied")(outcome)
        s"global lock (hide name ${yesNo(lock.hide)}): $done"
    val sites = plan.sites.flatMap { sp =>
      val out = outcomes.find(_.site.id == sp.site.id)
      val check = checks.find(_.site.id == sp.site.id)
      val handOffs = sp.handOffs ++ out.fold(Vector.empty[HandOff])(_.handOffs)
      val state = this.state(sp, out, check, declined)
      val cleanLine = out.fold(s"clean edits: ${sp.clean.size} planned, not applied") { o =>
        val failed = o.clean.collect {
          case CleanOutcome(e, r) if r != Outcome.Done => s"page ${e.pageId.value}: ${outcome(r)}"
        }
        val between = o.intermediate.collect {
          case i if i.outcome != Outcome.Done => s"${item(i.item)}: ${outcome(i.outcome)}"
        }
        val saved = Option.when(o.intermediate.nonEmpty)(
          s"; revisions saved on the way that carry a string: ${o.intermediate.size}, " +
            s"${o.intermediate.count(_.outcome == Outcome.Done)} hidden"
        )
        s"clean edits: ${sp.clean.size} planned, ${o.clean.count(_.outcome == Outcome.Done)} done" +
          failed.map("; " + _).mkString + saved.getOrElse("") + between.map("; " + _).mkString
      }
      val planned = sp.suppressions.map(_.ids.size).sum
      val itemLine = out.fold(s"suppressed items: $planned planned, not applied") { o =>
        val failed = o.items.collect {
          case i if i.outcome != Outcome.Done => s"${item(i.item)}: ${outcome(i.outcome)}"
        }
        s"suppressed items: $planned planned, ${o.items.count(_.outcome == Outcome.Done)} done" +
          failed.map("; " + _).mkString
      }
      val stop = sp.stop.fold("stop: none") { b =>
        s"stop: block (hide name ${yesNo(b.hideName)}" +
          s"${if b.reblock then ", replacing a block" else ""}): " +
          out.flatMap(_.stop).fold("not applied")(outcome) +
          out.flatMap(_.entry).fold("")(e => s"; its log entry hidden: ${outcome(e)}")
      }
      val reasons = handOffs
        .groupMapReduce(h => reason(h.reason))(_ => 1)(_ + _)
        .toVector
        .sorted
        .map((r, n) => s"$r $n")
      val verified = check.toVector.flatMap { c =>
        Vector(
          s"not hidden: ${c.notHidden.size}" + list(c.notHidden),
          s"still visible: ${c.stillVisible.size}" + list(c.stillVisible),
          s"new activity since the search: ${c.newActivity}",
          s"account stopped: ${yesNo(c.accountStopped)}"
        )
      }
      Vector(s"wiki ${sp.site.id}: $state") ++ (Vector(
        s"oversighters: ${sp.oversighters}",
        stop,
        cleanLine,
        itemLine,
        s"hand-offs: ${handOffs.size}" +
          (if reasons.isEmpty then "" else reasons.mkString(" (", ", ", ")"))
      ) ++ nearMisses(sp) ++ verified).map("  " + _)
    }
    val unsearched = notSearched.flatMap { case NotSearched(id, why) =>
      Vector(s"wiki $id: not searched: $why") ++
        outcomes
          .find(_.site.id == id)
          .flatMap(_.stop)
          .map(o => s"  stop before the search: ${outcome(o)}")
    }
    (head +: (sites ++ unsearched)).mkString("", "\n", "\n")

  /** The line of a wiki whose search saw near misses, none when it saw none. */
  private[oversight] def nearMisses(sp: SitePlan): Vector[String] =
    Vector(sp.nearMisses).filter(_ > 0).map { n =>
      s"near misses: $n (a string or the name glued to letters or digits: read by hand)"
    }

  /** The state of a wiki verified clean. */
  val CleanState: String = "clean"

  /** The state of a wiki the operator answered `no` about. */
  val NotApplied: String = "not applied"

  /** The state of a wiki left unapplied because the operator declined the global lock. */
  val DeclinedState: String = "not applied (lock declined)"

  /** The state of a wiki planned again because the global lock was not done, and not accepted. */
  val LockNotDoneState: String = "not applied (lock not done)"

  /** The leftover state of a planned global lock that was not done: its outcome as the report
    * writes one (`refused {code}`, `failed {why}`), or never sent (the operator applied nothing).
    */
  def lockState(outcome: Option[Outcome]): String = outcome.fold(LockNotSentState)(Report.outcome)

  val LockNotSentState: String = "not sent"

  /** [[state]], or the state `declined` gives a wiki that was not applied and so not verified. */
  def state(
      plan: SitePlan,
      outcome: Option[SiteOutcome],
      check: Option[Verification],
      declined: Declined
  ): String =
    declined.sites
      .get(plan.site.id)
      .filter(_ => check.isEmpty)
      .getOrElse(state(plan, outcome, check))

  /** A wiki's state after the run: `rerun` (something planned is not hidden or the account acted
    * during the run), `check` (something matched is still visible, the account was to be stopped
    * here, by a local block or a covering global lock, and is not, or the search saw near misses,
    * [[SitePlan.nearMisses]]), `handed off` (hand-offs remain, the plan's or the apply's), `clean`,
    * or `not verified` (no verification); [[NotApplied]] first for a wiki with a write not sent
    * because the run was stopped.
    */
  def state(plan: SitePlan, outcome: Option[SiteOutcome], check: Option[Verification]): String =
    val handOffs = plan.handOffs ++ outcome.fold(Vector.empty[HandOff])(_.handOffs)
    if outcome.exists(_.notSent) then NotApplied
    else
      check match
        case None                               => "not verified"
        case Some(c) if c.rerun                 => "rerun"
        case Some(c) if c.stillVisible.nonEmpty => "check"
        case Some(c) if c.unstopped             => "check"
        case Some(_) if plan.nearMisses > 0     => "check"
        case Some(_) if handOffs.nonEmpty       => "handed off"
        case Some(_)                            => CleanState

  /** One line per hand-off, the plan's first, then those of the apply: wiki, item, parts to hide,
    * reason and link.
    */
  def handOffs(plan: Plan, outcomes: Vector[SiteOutcome]): String =
    val all = plan.sites.flatMap { sp =>
      sp.handOffs ++ outcomes.filter(_.site.id == sp.site.id).flatMap(_.handOffs)
    }
    if all.isEmpty then "no hand-offs\n"
    else
      all
        .map { h =>
          val what = h.item.fold("-")(item)
          s"wiki ${h.site.id}: $what; hide ${parts(h.parts, ", ")}; reason ${reason(h.reason)}; " +
            s"link ${h.link.getOrElse("-")}"
        }
        .mkString("", "\n", "\n")

  /** The plan as lines, one action a line, ids and part names only (no title, no preview), for the
    * operator to keep. Fields are separated by one space; `key=value` values hold no space; a list
    * is comma-separated, `-` when empty or absent; `yes`/`no` for booleans. The lines, in order:
    *
    * {{{
    * oversight-plan 1
    * global lock hide={yes|no} [declined=yes]          (only with a global lock)
    * then, per wiki, its line followed by its actions:
    * site {wiki} oversighters={n}
    * block {wiki} hide-name={yes|no} [reblock=yes] [hide-entry=yes]
    * clean {wiki} page={pageId} base={revId} kind={restore:{revId} | undo:{revId,...} | redact}
    * suppress {wiki} type={Revision|Archive|Logging} [page={pageId}] ids={id,...} hide={part,...}
    * handoff {wiki} reason={reason} item={type:id | -} hide={part,... | -} link={link | -}
    * then one line per wiki not searched:
    * unsearched {wiki}
    * }}}
    *
    * Parts are `Text`, `Summary`, `Author`, `Target`, in that order. Reasons are the
    * `HandOffReason` names, `NoRight:{right}` for a missing right and `HideLimit:1000` for the edit
    * limit of a name hide. An archive suppression's target title is left out, so a deleted
    * revision's line names its id alone. `page` is the page of a revision suppression, where the
    * plan has it (all its ids belong to that page). A lock the operator declined is kept with
    * `declined=yes`; the plan of the wikis is then the one made without it.
    */
  def planFile(plan: Plan, notSearched: Vector[String], declined: Declined): String =
    val head = Vector("oversight-plan 1") ++
      plan.global.map(g => s"global lock hide=${yesNo(g.hide)}") ++
      declined.lock
        .filter(_ => plan.global.isEmpty)
        .map(g => s"global lock hide=${yesNo(g.hide)} declined=yes")
    val sites = plan.sites.flatMap { sp =>
      val id = sp.site.id
      Vector(s"site $id oversighters=${sp.oversighters}") ++
        sp.stop.map(b =>
          s"block $id hide-name=${yesNo(b.hideName)}" + (if b.reblock then " reblock=yes" else "") +
            (if b.hideEntry then " hide-entry=yes" else "")
        ) ++
        sp.clean.map { e =>
          val kind = e.kind match
            case CleanKind.Restore(rev) => s"restore:${rev.value}"
            case CleanKind.Undo(revs)   => s"undo:${revs.map(_.value).mkString(",")}"
            case CleanKind.Redact       => "redact"
          s"clean $id page=${e.pageId.value} base=${e.baseRevId.value} kind=$kind"
        } ++
        sp.suppressions.map { s =>
          val page = s.pageId.fold("")(p => s" page=${p.value}")
          s"suppress $id type=${s.kind.toString}$page ids=${s.items.map(_.number).mkString(",")} " +
            s"hide=${parts(s.hide, ",")}"
        } ++
        sp.handOffs.map { h =>
          val what = h.item.fold("-")(i => s"${i.kind.toString}:${i.number}")
          s"handoff $id reason=${reason(h.reason)} item=$what hide=${parts(h.parts, ",")} " +
            s"link=${h.link.getOrElse("-")}"
        }
    }
    (head ++ sites ++ notSearched.map(id => s"unsearched $id")).mkString("", "\n", "\n")

  /** [[planFile]] of a plan that searched every wiki. */
  def planFile(plan: Plan): String = planFile(plan, Vector.empty, Declined.Nothing)

  private[oversight] def outcome(o: Outcome): String = o match
    case Outcome.Done              => "done"
    case Outcome.Refused(code)     => s"refused $code"
    case Outcome.Failed(described) => s"failed $described"
    case Outcome.NotSent           => LockNotSentState

  private def item(ref: ItemRef[?]): String = s"${ref.kind.toString} ${ref.number}"

  private def list(refs: Vector[ItemRef[?]]): String =
    if refs.isEmpty then "" else refs.map(item).mkString(" (", ", ", ")")

  private def parts(ps: Set[Part], sep: String): String =
    if ps.isEmpty then "-" else ps.toVector.sortBy(_.ordinal).mkString(sep)

  private[oversight] def reason(r: HandOffReason): String = r match
    case HandOffReason.NoRight(right) => s"NoRight:${right.wire}"
    case HandOffReason.HideLimit      => s"HideLimit:${Planner.HideLimit}"
    case other                        => other.toString

  private[oversight] def yesNo(b: Boolean): String = if b then "yes" else "no"
