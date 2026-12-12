package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.time.Instant
import sttp.monad.MonadError
import ua.org.wikimedia.mediawiki4s.bots.Site

/** The finder's pure rules: which parts of a revision, a deleted revision or a log entry carry a
  * string. Nothing here reads from a wiki.
  */
private[oversight] final class FinderItems(site: Site, sensitive: Sensitive, t0: Instant):
  val text: Matcher = sensitive.textMatcher
  val meta: Matcher = sensitive.metaMatcher

  /** Whether `user` is the account and its name is matched as an author. */
  def isAccount(user: Option[String]): Boolean =
    sensitive.level != NameLevel.NotSensitive && user.exists(sameName)

  private def sameName(user: String): Boolean = FinderItems.sameName(user, sensitive.name)

  /** `User:{name}` or `User talk:{name}` (namespaces 2 and 3), whatever the namespace's local name.
    */
  def isAccountPage(ns: Int, title: String): Boolean =
    (ns == 2 || ns == 3) && sameName(title.substring(title.indexOf(':') + 1))

  def revRef(r: Rev): ItemRef =
    ItemRef(site, ItemType.Revision, r.revId, Some(r.pageId), Some(r.title))

  def revision(r: Rev, carry: Carry, preAttack: Boolean): Option[Finding] =
    val parts = Set.empty[Part] ++
      Option.when(carry == Carry.Yes)(Part.Text) ++
      Option.when(r.comment.exists(meta.matches))(Part.Summary) ++
      Option.when(isAccount(r.user))(Part.Author)
    finding(revRef(r), parts, r.hidden, r.current, preAttack)

  /** The deleted revisions of one title, oldest first: findings and the unreadable ones. Like a
    * live page, they are read from the last revision before the window on (or the first), and that
    * base carrying a string marks every finding as pre-attack.
    */
  def archive(revs: Vector[ArchivedRev]): (Vector[Finding], Vector[ItemRef]) =
    val baseAt = revs.lastIndexWhere(_.timestamp.isBefore(t0)).max(0)
    val read = revs.drop(baseAt)
    val preAttack =
      read.headOption.exists(b => b.timestamp.isBefore(t0) && b.content.exists(text.matches))
    val findings = read.flatMap { r =>
      val parts = Set.empty[Part] ++
        Option.when(r.content.exists(text.matches))(Part.Text) ++
        Option.when(r.comment.exists(meta.matches))(Part.Summary) ++
        Option.when(isAccount(r.user))(Part.Author)
      finding(archiveRef(r), parts, r.hidden, current = false, preAttack)
    }
    val unreadable = read.filter(r => r.content.isEmpty && !FinderItems.done(Part.Text, r.hidden))
    (findings, unreadable.map(archiveRef))

  def log(l: Log): Option[Finding] =
    val parts = Set.empty[Part] ++
      Option.when(l.comment.exists(meta.matches))(Part.Summary) ++
      Option.when(l.title.exists(meta.matches) || l.params.exists(meta.matches))(Part.Target) ++
      Option.when(isAccount(l.user))(Part.Author)
    finding(ItemRef(site, ItemType.Logging, l.logId, None, None), parts, l.hidden, false, false)

  private def archiveRef(r: ArchivedRev): ItemRef =
    ItemRef(site, ItemType.Archive, r.revId, None, Some(r.title))

  private def finding(
      item: ItemRef,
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

  /** User names compare with underscores as spaces. */
  def sameName(a: String, b: String): Boolean = a.replace('_', ' ') == b.replace('_', ' ')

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

  /** `f` on each element, one after another. */
  def each[F[_], A, B](xs: Seq[A])(f: A => F[B])(using m: MonadError[F]): F[Vector[B]] =
    xs.foldLeft(m.unit(Vector.empty[B])) { (acc, x) =>
      m.flatMap(acc)(done => m.map(f(x))(done :+ _))
    }
