package ua.org.wikimedia.mediawiki4s.bots.oversight.plan

import ua.org.wikimedia.mediawiki4s.bots.oversight.find.PageState
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.*
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.{Display, Matcher, NameLevel}
import ua.org.wikimedia.mediawiki4s.cli.Masking
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.session.UserRight
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.user.UserName

/** The planner's rules for one wiki. `lock` is the global lock when it covers this wiki.
  *
  *   - Stop, on a wiki that is not excluded and where the account exists: when a block already
  *     stops it there (infinite, sitewide), no block (ruling R14); otherwise, unless a covering
  *     `GlobalLock(hide = true)` hides the name, a `LocalBlock(hideName = false)` when the operator
  *     has `block`, with `reblock` when the account has a block that does not stop it (partial or
  *     finite; MediaWiki would answer `alreadyblocked` without it) and, with a sensitive name,
  *     `hideEntry` (the block's own log entry names the account), else a `NoRight("block")`
  *     hand-off (none when a lock already stops an account whose name is not sensitive). With a
  *     sensitive name, wherever the name is not hidden by the lock (already blocked, or blocked
  *     now), a `HideName` hand-off (`HideLimit` over the local edit limit), since no grant carries
  *     `hideuser`.
  *   - Clean edits: one per dirty page, when the wiki is not excluded and the operator has `edit`
  *     (`cleanKind`); without `edit` the current revision's `Text` becomes a `NoRight("edit")`
  *     hand-off.
  *   - Suppressions: with `suppressrevision`, the findings grouped by type, target, parts and (for
  *     revisions) page id, ids ascending, at most the operator's multi-value limit of ids a request
  *     (`UserInfo.multiValueLimit`: 50, or 500 with `apihighlimits`); a current revision keeps
  *     `Text` only when its page gets a clean edit. Without the right, each finding is a
  *     `NoRight("suppressrevision")` hand-off.
  *   - Hand-offs, in this order: the leading ones (the global `HideLimit`), the stop's, those of
  *     the findings in finding order (`PreAttack`, never suppressed; `Excluded` on an excluded
  *     wiki; the missing rights), the titles, the AbuseLog entries, the files the account uploaded
  *     (`FileUploaded`, the upload log entry with a link to the file's history by the entry's page
  *     id while that page exists; its old versions are not searched), the unreadable items.
  *
  * A revision is the account's when its user is `accountName` (ruling R13); `Part.Author`, which
  * the finder adds only to the account's items, is what the name hide removes.
  */
private[oversight] final class PlannerSite(
    level: NameLevel,
    accountName: UserName,
    lock: Option[Stop.GlobalLock],
    input: SiteInput,
    textMatcher: Matcher,
    options: PlanOptions
):
  private val found = input.findings
  private val site = found.site
  private val operator = input.operator
  private val sensitive = level != NameLevel.NotSensitive
  private val excluded = options.excluded(site.id)
  private val nameHidden = Planner.nameHidden(lock.exists(_.hide), found.account)
  private val canEdit = !excluded && operator.hasRight(UserRight.Edit)
  private val canSuppress = operator.hasRight(UserRight.Suppressrevision)
  private val idsPerRequest = operator.multiValueLimit

  def plan(leading: Vector[HandOff]): SitePlan =
    val (stop, stopHandOffs) = this.stop
    val clean = if canEdit then found.dirtyPages.map(cleanEdit) else Vector.empty
    val cleaned = clean.map(_.pageId).toSet
    val findings = found.findings.flatMap { f =>
      val parts = if nameHidden then f.parts - Part.Author else f.parts
      Option.when(parts.nonEmpty)(f.copy(parts = parts))
    }
    val actionable = findings.filter(f => !f.preAttack && !excluded)
    val hideable = actionable.flatMap(toHide(cleaned))
    val suppressions = if canSuppress then group(hideable) else Vector.empty
    val findingHandOffs = findings.flatMap { f =>
      if f.preAttack then Vector(handOff(f, f.parts, HandOffReason.PreAttack))
      else if excluded then Vector(handOff(f, f.parts, HandOffReason.Excluded))
      else
        val noEdit = Option.when(!canEdit && f.current && f.parts(Part.Text))(
          handOff(f, Set(Part.Text), HandOffReason.NoRight(UserRight.Edit))
        )
        val noSuppress = toHide(cleaned)(f)
          .filter(_ => !canSuppress)
          .map(h => handOff(h, h.parts, HandOffReason.NoRight(UserRight.Suppressrevision)))
        noEdit.toVector ++ noSuppress
    }
    val titles = found.titleHits.map { page =>
      val link = Links.deletePage(page.pageId)
      HandOff(site, None, Set.empty, HandOffReason.TitleCarriesString, Some(link))
    }
    val abuse = found.abuseLog.map { id =>
      HandOff(site, None, Set.empty, HandOffReason.AbuseLog, Some(Links.abuseLog(id)))
    }
    val files = found.uploads.map { u =>
      val entry = ItemRef(site, Kind.Logging, u.logId, u.pageId, None)
      val link = u.pageId.map(Links.history)
      HandOff(site, Some(entry), Set.empty, HandOffReason.FileUploaded, link)
    }
    val unreadable =
      found.unreadable.map(i =>
        HandOff(site, Some(i), Set(Part.Text), HandOffReason.Unreadable, None)
      )
    val handOffs =
      leading ++ stopHandOffs ++ findingHandOffs ++ titles ++ abuse ++ files ++ unreadable
    SitePlan(
      site,
      input.oversighters,
      stop,
      clean,
      suppressions,
      handOffs.distinct,
      found.nearMisses,
      idsPerRequest
    )

  private def stop: (Option[Stop.LocalBlock], Vector[HandOff]) =
    found.account match
      case Some(account) if options.stop && !excluded && !nameHidden =>
        val hide = Option.when(sensitive) {
          val reason =
            if account.editCount > Planner.HideLimit then HandOffReason.HideLimit
            else HandOffReason.HideName
          HandOff(site, None, Set(Part.Author), reason, None)
        }
        if account.stopped then (None, hide.toVector)
        else if operator.hasRight(UserRight.Block) then
          val block = new Stop.LocalBlock(
            site,
            hideName = false,
            reblock = account.blocked,
            hideEntry = sensitive
          )
          (Some(block), hide.toVector)
        else if lock.isEmpty || sensitive then
          val parts = if sensitive then Set(Part.Author) else Set.empty[Part]
          (None, Vector(HandOff(site, None, parts, HandOffReason.NoRight(UserRight.Block), None)))
        else (None, Vector.empty)
      case _ => (None, Vector.empty)

  /** The finding as it is suppressed: a current revision whose page gets no clean edit loses `Text`
    * (the current version cannot be hidden).
    */
  private def toHide(cleaned: Set[PageId])(f: Finding): Option[Finding] =
    val keepsText = !f.current || f.item.pageId.exists(cleaned)
    val parts = if keepsText then f.parts else f.parts - Part.Text
    Option.when(parts.nonEmpty)(f.copy(parts = parts))

  private def group(findings: Vector[Finding]): Vector[Suppression[?]] =
    findings
      .groupBy { f =>
        val page = f.item.pageId.filter(_ => f.item.kind == Kind.Revision)
        (f.item.kind, f.item.target, f.parts, page)
      }
      .toVector
      .flatMap { case ((kind, target, parts, page), fs) =>
        suppressions(kind, target, parts, page, fs)
      }
      .sortBy(s => (s.kind.ordinal, s.target.isDefined, s.target.fold("")(_.value), first(s)))

  /** The findings `fs`, all of `kind`, as its suppressions of at most `idsPerRequest` ids each. */
  private def suppressions[Id](
      kind: Kind[Id],
      target: Option[PageTitle],
      parts: Set[Part],
      page: Option[PageId],
      fs: Vector[Finding]
  ): Vector[Suppression[Id]] =
    val ids = fs.flatMap(f => Kind.refine(kind, f.item)).map(_.id).distinct.sortBy(kind.number)
    ids.grouped(idsPerRequest).map(Suppression(site, kind, target, _, parts, page)).toVector

  /** The number of a suppression's first id, which orders suppressions of one kind. */
  private def first[Id](s: Suppression[Id]): Long = s.kind.number(s.ids.head)

  /** The characters of a preview kept around each masked span. */
  private val PreviewContext = Masking.DefaultContext

  /** The clean edit of a dirty page; its preview is the current text with the strings and, unless
    * the name is not sensitive, the account's name masked ([[Display]]).
    */
  private def cleanEdit(page: PageState): CleanEdit =
    val text = page.currentText
    CleanEdit(
      site,
      page.page.pageId,
      page.page.title,
      page.current.revId,
      cleanKind(page),
      Display.masked(text, textMatcher, level, accountName.value, PreviewContext)
    )

  /** `Restore` when every revision since the last clean one is the account's, or a bot's that only
    * tagged the page (`PageState.taggedByBots`; the spec's "by bots that only tagged it"), the
    * account's coming first; `Undo` of the account's revisions, newest first, when its revision
    * brought the string back; else `Redact` (someone else restored the text, or quoted it: Review
    * Focus 3).
    */
  private def cleanKind(page: PageState): CleanKind =
    val since = page.sinceClean
    def mine(r: Rev) = r.user.flatMap(_.account).contains(accountName)
    def restorable(r: Rev) = mine(r) || page.taggedByBots(r.revId)
    page.lastClean match
      case Some(clean) if since.headOption.exists(mine) && since.forall(restorable) =>
        CleanKind.Restore(clean)
      case _ if since.headOption.exists(mine) =>
        CleanKind.Undo(since.filter(mine).map(_.revId).reverse)
      case _ => CleanKind.Redact

  private def handOff(f: Finding, parts: Set[Part], reason: HandOffReason): HandOff =
    HandOff(site, Some(f.item), parts, reason, None)
