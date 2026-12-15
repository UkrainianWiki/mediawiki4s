package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.session.UserInfo

/** The texts of one wiki's search that hold a near miss ([[Matcher.nearMisses]]), each once, shared
  * by the readers of the wiki's workers. A text is known by where it was read (a revision's text, a
  * diff, a deleted revision's text, a summary, a title, a log entry, an author), so a text read
  * twice counts once; the same copy read as a diff and as a revision's text counts twice. Holds the
  * keys in memory only and shows only its count.
  */
private[oversight] final class NearMisses:
  private val keys = ConcurrentHashMap.newKeySet[String]()

  def count: Int = keys.size

  def note(key: String, matcher: Matcher, texts: Iterable[String]): Unit =
    if texts.exists(t => matcher.nearMisses(t) > 0) then
      val _ = keys.add(key)

  override def toString: String = s"NearMisses($count)"

/** `inner`, noting in `seen` the near misses of every text it returns: page text against `text`,
  * and summaries, titles, log targets and parameters and authors against `meta`. The answers pass
  * unchanged.
  */
private[oversight] final class NearMissReader(
    inner: SiteReader[Identity],
    text: Matcher,
    meta: Matcher,
    seen: NearMisses
) extends SiteReader[Identity]:

  private def rev(r: Rev): Unit =
    seen.note(s"rev:${r.revId}", meta, r.comment.toVector ++ r.user :+ r.title)

  private def archived(r: ArchivedRev): Unit =
    seen.note(s"archive:${r.revId}", text, r.content)
    seen.note(s"archive-meta:${r.revId}", meta, r.comment.toVector ++ r.user :+ r.title)

  private def log(l: Log): Unit =
    seen.note(s"log:${l.logId}", meta, l.comment.toVector ++ l.title ++ l.user ++ l.params)

  private def change(c: Change): Unit =
    val key = c.revId.map(id => s"rev:$id") orElse c.logId.map(id => s"log:$id") getOrElse
      s"row:${c.timestamp.toString}:${c.title}"
    seen.note(key, meta, c.comment.toVector ++ c.user ++ c.logParams :+ c.title)

  private def pages(ps: Vector[PageRef]): Unit =
    ps.foreach(p => seen.note(s"page:${p.pageId}", meta, Vector(p.title)))

  /** `a`, once `f` has noted it. */
  private def tap[A](a: A)(f: A => Unit): A =
    f(a)
    a

  def site: Site = inner.site
  def operator: UserInfo = inner.operator
  def oversighters: Int = inner.oversighters
  def account(name: String): Option[LocalAccount] = inner.account(name)
  def contributions(name: String): Vector[Rev] = tap(inner.contributions(name))(_.foreach(rev))
  def deletedContributions(name: String): Vector[ArchivedRev] =
    tap(inner.deletedContributions(name))(_.foreach(archived))
  def deletedOf(ns: Int, title: String): Vector[ArchivedRev] =
    tap(inner.deletedOf(ns, title))(_.foreach(archived))
  def logsBy(name: String): Vector[Log] = tap(inner.logsBy(name))(_.foreach(log))
  def logsAbout(title: String): Vector[Log] = tap(inner.logsAbout(title))(_.foreach(log))
  def window[S](since: Instant, zero: S)(step: (S, Vector[Change]) => S): S =
    inner.window(since, zero) { (s, batch) =>
      batch.foreach(change)
      step(s, batch)
    }
  def history(pageId: Long, since: Instant): Vector[Rev] =
    tap(inner.history(pageId, since))(_.foreach(rev))
  def revisions(revIds: Seq[Long]): Vector[Rev] = tap(inner.revisions(revIds))(_.foreach(rev))
  def content(revIds: Seq[Long]): Map[Long, Option[String]] =
    tap(inner.content(revIds))(_.foreach((id, t) => seen.note(s"text:$id", text, t)))
  def diff(from: Long, to: Long): Option[Diff] =
    tap(inner.diff(from, to))(_.foreach { d =>
      seen.note(s"diff:$from:$to", text, Vector(d.removed.mkString("\n"), d.added.mkString("\n")))
    })
  def backlinks(title: String): Vector[PageRef] = tap(inner.backlinks(title))(pages)
  def subpages(ns: Int, prefix: String): Vector[PageRef] = tap(inner.subpages(ns, prefix))(pages)
  def search(query: String): Vector[PageRef] = tap(inner.search(query))(pages)
  def abuseLog(name: String): Vector[Long] = inner.abuseLog(name)
  def bots(names: Seq[String]): Set[String] = inner.bots(names)
  def existing(pageIds: Seq[Long]): Set[Long] = inner.existing(pageIds)
  def pages(titles: Seq[String]): Vector[PageRef] = tap(inner.pages(titles))(pages)
