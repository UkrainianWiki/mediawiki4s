package ua.org.wikimedia.mediawiki4s.bots.oversight.find

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.*
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.{Matcher, NameLevel, Sensitive}
import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.UserTarget

/** The finder's pure rules: which parts of a revision, a deleted revision or a log entry carry a
  * string. Nothing here reads from a wiki.
  */
private[oversight] final class FinderItems(site: Site, sensitive: Sensitive):
  val text: Matcher = sensitive.textMatcher
  val meta: Matcher = sensitive.metaMatcher

  /** Whether `user` is the account and its name is matched as an author. */
  def isAccount(user: Option[UserTarget.Actor]): Boolean =
    sensitive.level != NameLevel.NotSensitive && sameName(user)

  private def sameName(user: Option[UserTarget.Actor]): Boolean =
    user.flatMap(_.account).contains(sensitive.name)

  private val accountPages = AccountPages(sensitive.name)

  /** `User:{name}` or `User talk:{name}`, whatever the namespace's local name. */
  def isAccountPage(ns: Namespace, title: PageTitle): Boolean = accountPages.contains(ns, title)

  def revRef(r: Rev): ItemRef[RevisionId] =
    ItemRef(site, Kind.Revision, r.revId, Some(r.pageId), Some(r.title))

  def revision(r: Rev, carry: Carry, preAttack: Boolean): Option[Finding] =
    val parts = Set.empty[Part] ++
      Option.when(carry == Carry.Yes)(Part.Text) ++
      Option.when(r.comment.exists(meta.matches))(Part.Summary) ++
      Option.when(isAccount(r.user))(Part.Author)
    finding(revRef(r), parts, r.hidden, r.current, preAttack)

  /** Whether a page carried a string before the attack: the revision just before its threshold (the
    * account's first revision on the page, live or deleted, else `t0`), live or deleted, carries.
    * `live` and `archived` are oldest first; `accountRevs` are the account's revision ids.
    */
  def preAttack(
      live: Vector[Rev],
      carry: Rev => Carry,
      archived: Vector[ArchivedRev],
      accountRevs: Set[RevisionId],
      t0: Instant
  ): Boolean =
    def mine(id: RevisionId, user: Option[UserTarget.Actor]) = accountRevs(id) || sameName(user)
    val firsts = live.collect { case r if mine(r.revId, r.user) => RevKey(r.timestamp, r.revId) } ++
      archived.collect { case r if mine(r.revId, r.user) => RevKey(r.timestamp, r.revId) }
    val threshold = firsts.minOption.getOrElse(RevKey(t0, RevisionId(Long.MinValue)))
    def before(key: RevKey) = Ordering[RevKey].lt(key, threshold)
    val lastLive = live
      .filter(r => before(RevKey(r.timestamp, r.revId)))
      .lastOption
      .map(r => RevCarry(RevKey(r.timestamp, r.revId), carry(r) == Carry.Yes))
    val lastArchived = archived
      .filter(r => before(RevKey(r.timestamp, r.revId)))
      .lastOption
      .map(r => RevCarry(RevKey(r.timestamp, r.revId), r.content.exists(text.matches)))
    (lastLive ++ lastArchived).maxByOption(_.key).exists(_.carries)

  /** Deleted revisions, oldest first: findings and the unreadable ones. */
  def archive(
      read: Vector[ArchivedRev],
      preAttack: Boolean
  ): (Vector[Finding], Vector[ItemRef[?]]) =
    val findings = read.flatMap { r =>
      val parts = Set.empty[Part] ++
        Option.when(r.content.exists(text.matches))(Part.Text) ++
        Option.when(r.comment.exists(meta.matches))(Part.Summary) ++
        Option.when(isAccount(r.user))(Part.Author)
      finding(archiveRef(r), parts, r.hidden, current = false, preAttack)
    }
    val unreadable = read.filter(r => r.content.isEmpty && !FinderItems.done(Part.Text, r.hidden))
    (findings, unreadable.map(archiveRef))

  /** Whether a log entry's comment or target carries a string, hidden or not. */
  def logCarries(l: Log): Boolean = l.comment.exists(meta.matches) || targetCarries(l)

  private def targetCarries(l: Log): Boolean =
    l.title.exists(title => meta.matches(title.value)) || l.params.exists(meta.matches)

  def log(l: Log): Option[Finding] =
    val parts = Set.empty[Part] ++
      Option.when(l.comment.exists(meta.matches))(Part.Summary) ++
      Option.when(targetCarries(l))(Part.Target) ++
      Option.when(isAccount(l.user))(Part.Author)
    finding(ItemRef(site, Kind.Logging, l.logId, None, None), parts, l.hidden, false, false)

  private def archiveRef(r: ArchivedRev): ItemRef[RevisionId] =
    ItemRef(site, Kind.Archive, r.revId, None, Some(r.title))

  private def finding(
      item: ItemRef[?],
      parts: Set[Part],
      hidden: Hidden,
      current: Boolean,
      preAttack: Boolean
  ): Option[Finding] =
    val open = parts.filterNot(FinderItems.done(_, hidden))
    Option.when(open.nonEmpty)(Finding(item, open, current, preAttack))

private[oversight] object FinderItems:

  /** A part already hidden and suppressed needs nothing more; one hidden only from the public is
    * suppressed again. A log entry's target is its `text`.
    */
  def done(part: Part, h: Hidden): Boolean =
    h.suppressed && (part match
      case Part.Text | Part.Target => h.text
      case Part.Summary            => h.comment
      case Part.Author             => h.user)

  /** Whether a change only adds tags: every line it removes is empty, and every line it adds,
    * trimmed, is empty, one template transclusion (`{{…}}` and nothing else on the line, nested
    * templates allowed) or one category link (`[[Category:…]]`, the canonical name). A changed,
    * removed or replaced tag or category removes a line, so it is more than tagging, and so is a
    * category under the wiki's local name: the safe side, since a restore would discard the change
    * and an undo of the account's revisions keeps it.
    */
  def onlyAddsTags(d: Diff): Boolean =
    d.removed.forall(_.trim.isEmpty) &&
      d.added.map(_.trim).forall(l => l.isEmpty || isTemplate(l) || Category.matches(l))

  private val Category = """\[\[\s*[Cc]ategory\s*:[^\[\]]*\]\]""".r

  /** `{{` … `}}` whose braces close only at the end of the line. */
  private def isTemplate(line: String): Boolean =
    line.startsWith("{{") && line.endsWith("}}") && {
      val depths =
        line.scanLeft(0)((d, c) => if c == '{' then d + 1 else if c == '}' then d - 1 else d)
      depths.tail.init.forall(_ > 0) && depths.last == 0
    }

  /** One finding per item, its parts merged. */
  def merged(findings: Vector[Finding]): Vector[Finding] =
    val byItem = findings.groupMapReduce(_.item)(identity) { (a, b) =>
      a.copy(
        parts = a.parts ++ b.parts,
        current = a.current || b.current,
        preAttack = a.preAttack || b.preAttack
      )
    }
    findings.map(_.item).distinct.map(byItem)

/** A revision's place in a page's history, live or deleted: by time, then by id. */
private final case class RevKey(timestamp: Instant, revId: RevisionId)

private object RevKey:
  given Ordering[RevKey] = Ordering.by(k => (k.timestamp, k.revId))

/** Whether the revision at `key` carries a string. */
private final case class RevCarry(key: RevKey, carries: Boolean)
