package ua.org.wikimedia.mediawiki4s.bots.oversight.plan

import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.bots.oversight.find.SiteFindings
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.*
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.{Matcher, NameLevel}
import ua.org.wikimedia.mediawiki4s.session.{UserInfo, UserRight}
import ua.org.wikimedia.mediawiki4s.user.UserName
import ua.org.wikimedia.mediawiki4s.wikimedia.model.CentralAuthRights

/** What stops the account: a global lock (with or without the hide) or a block on one wiki. */
enum Stop:
  case GlobalLock(hide: Boolean)

  /** `reblock`: the account has a block that does not stop it, which this one replaces;
    * `hideEntry`: the block's own log entry, whose target is the account's name, is suppressed
    * after it (the name is sensitive).
    */
  case LocalBlock(site: Site, hideName: Boolean, reblock: Boolean, hideEntry: Boolean = false)

/** Why an item, or the account, is left to a person. */
enum HandOffReason:
  case NoRight(right: UserRight)
  case TitleCarriesString
  case AbuseLog
  case FileUploaded
  case PreAttack
  case Unreadable
  case HideLimit
  case HideName
  case Excluded
  case CleanEditStopped // set by the applier
  case SameTimestamp // set by the applier: a deleted revision shares its second with another

/** Something left to a person on `site`. `parts` are the parts to hide; they are empty when the
  * hand-off is about a whole page, a whole AbuseLog entry, an uploaded file or a block. `link` is
  * made of ids only: `index.php?curid={pageId}&action=delete`,
  * `index.php?curid={pageId}&action=history` or `Special:AbuseLog/{id}`. Its text shows ids, part
  * names and the reason, never a title.
  */
final case class HandOff(
    site: Site,
    item: Option[ItemRef[?]],
    parts: Set[Part],
    reason: HandOffReason,
    link: Option[String]
):
  override def toString: String =
    val what = item.fold("no item")(i => s"${i.kind.toString} ${i.number}")
    s"HandOff(${site.id}, $what, ${Planner.partNames(parts)}, ${reason.toString}, ${link.getOrElse("no link")})"

/** What the bot does on one wiki, in this order: stop, clean edits, suppressions. Its text shows
  * the wiki's id and counts only.
  */
final case class SitePlan(
    site: Site,
    oversighters: Int,
    stop: Option[Stop.LocalBlock],
    clean: Vector[CleanEdit],
    suppressions: Vector[Suppression[?]],
    handOffs: Vector[HandOff],
    /** The findings' [[SiteFindings.nearMisses]]: nothing is planned for them. */
    nearMisses: Int = 0,
    /** The most ids one `revisiondelete` sends: the operator's multi-value limit on the wiki. */
    idsPerRequest: Int = UserInfo.MultiValueLimit
):
  override def toString: String =
    val block = stop.fold("none")(s =>
      s"block (hide name ${s.hideName}${if s.reblock then ", replacing a block" else ""})"
    )
    s"SitePlan(${site.id}, $oversighters oversighters, stop $block, ${clean.size} clean edits, " +
      s"${suppressions.size} suppressions, ${handOffs.size} hand-offs, $nearMisses near misses)"

final case class Plan(global: Option[Stop.GlobalLock], sites: Vector[SitePlan]):
  override def toString: String =
    s"Plan(global ${global.fold("none")(_.toString)}, ${sites.mkString(", ")})"

/** `stop`: plan the lock or the blocks; `excluded`: ids of wikis left to their own oversighters. */
final case class PlanOptions(stop: Boolean = true, excluded: Set[String] = Set.empty)

/** One wiki's findings, what the operator may do there and how many oversighters it has. */
final case class SiteInput(findings: SiteFindings, operator: UserInfo, oversighters: Int)

/** Turns the findings into a plan. Pure: it reads nothing and decides everything from its input.
  *
  *   - Global: with `centralauth-lock` and a global account, a `GlobalLock`, hidden when the name
  *     is sensitive, the operator has `centralauth-suppress` and the account has at most
  *     `HideLimit` edits; a hide wanted but forbidden by the count gives a `HideLimit` hand-off on
  *     the first wiki that is not excluded, or on the first wiki when every one is excluded (so it
  *     is never dropped). With no wiki at all there is no `SitePlan` to carry it, and the plan
  *     shows the limit only as `GlobalLock(false)`.
  *   - A revision is the account's when its user is `accountName` (underscores as spaces), at every
  *     name level and whatever the findings say (ruling R13).
  *   - A lock covers the wikis where the global account is attached (by site id). The name is
  *     hidden on a wiki only under a covering `GlobalLock(hide = true)` where the local account was
  *     not already blocked (CentralAuth skips such a wiki) and the global account was not already
  *     hidden (hiding it again changes nothing, and its earlier local suppression may not have
  *     landed); there `Part.Author` leaves every finding, elsewhere the author is suppressed item
  *     by item.
  *   - Everything per wiki: `PlannerSite`.
  *
  * Without `options.stop` nothing is stopped and no name is hidden, so the author stays in the
  * suppressions.
  */
object Planner:

  /** The most edits an account may have for its name to be hidden (global or local): MediaWiki's
    * default `$wgHideUserContribLimit`. It is site configuration, which the API does not report, so
    * the bot assumes the default.
    */
  val HideLimit: Long = 1000

  def plan(
      level: NameLevel,
      accountName: UserName,
      account: Option[GlobalAccount],
      centralRights: Set[String],
      sites: Vector[SiteInput],
      textMatcher: Matcher,
      options: PlanOptions
  ): Plan =
    val sensitive = level != NameLevel.NotSensitive
    val locked = account.filter(_ => options.stop && centralRights(CentralAuthRights.Lock.wire))
    val wantsHide = sensitive && centralRights(CentralAuthRights.Suppress.wire)
    val global = locked.map(a => new Stop.GlobalLock(wantsHide && a.editCount <= HideLimit))
    val overLimit = wantsHide && locked.exists(_.editCount > HideLimit)
    val limitIndex = sites.indexWhere(s => !options.excluded(s.findings.site.id)).max(0)
    val plans = sites.zipWithIndex.map { (input, i) =>
      val site = input.findings.site
      val leading = Vector(HandOff(site, None, Set(Part.Author), HandOffReason.HideLimit, None))
        .filter(_ => overLimit && i == limitIndex)
      // An account already hidden is not hidden again by the lock: its local suppression may
      // not have landed, so nothing relies on it.
      val lock = global
        .filter(_ => covers(account, site))
        .map(l => if account.exists(_.hidden) then new Stop.GlobalLock(false) else l)
      PlannerSite(level, accountName, lock, input, textMatcher, options).plan(leading)
    }
    Plan(global, plans)

  /** Whether a global lock covers `site`: the global account is attached there (by site id). */
  private[oversight] def covers(account: Option[GlobalAccount], site: Site): Boolean =
    account.exists(_.attached.exists(_.id == site.id))

  /** Whether a covering lock hides the name on a wiki: it hides the name and the local account was
    * not already blocked there. CentralAuth's local suppression places a block of its own and
    * ignores the failure to place it beside any block in force, partial or finite too, so such a
    * wiki keeps the name visible.
    */
  private[oversight] def nameHidden(coveringHide: Boolean, local: Option[LocalAccount]): Boolean =
    coveringHide && !local.exists(_.blocked)

  private[oversight] def partNames(parts: Set[Part]): String =
    parts.toVector.sortBy(_.ordinal).mkString("{", ", ", "}")
