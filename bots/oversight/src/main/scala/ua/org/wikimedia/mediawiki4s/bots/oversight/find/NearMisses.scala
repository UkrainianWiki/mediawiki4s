package ua.org.wikimedia.mediawiki4s.bots.oversight.find

import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

import scala.util.chaining.*

import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.*
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.Matcher
import ua.org.wikimedia.mediawiki4s.id.{AbuseLogId, PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.session.UserInfo
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.UserName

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
    if texts.exists(t => matcher.nearMisses(t) > 0) then keys.add(key): Unit

  override def toString: String = s"NearMisses($count)"

/** `inner`, noting in `seen` the near misses of every text it returns: page text against `text`,
  * and summaries, titles, log targets and parameters and authors against `meta`. The answers pass
  * unchanged.
  */
private[oversight] final class NearMissReader(
    inner: SiteReader,
    text: Matcher,
    meta: Matcher,
    seen: NearMisses
) extends SiteReader:

  private def rev(r: Rev): Unit =
    seen.note(
      s"rev:${r.revId.value}",
      meta,
      r.comment.toVector ++ r.user.map(_.wire) :+ r.title.value
    )

  private def archived(r: ArchivedRev): Unit =
    seen.note(s"archive:${r.revId.value}", text, r.content)
    seen.note(
      s"archive-meta:${r.revId.value}",
      meta,
      r.comment.toVector ++ r.user.map(_.wire) :+ r.title.value
    )

  private def log(l: Log): Unit =
    seen.note(
      s"log:${l.logId.value}",
      meta,
      l.comment.toVector ++ l.title.map(_.value) ++ l.user.map(_.wire) ++ l.params
    )

  private def change(c: Change): Unit =
    val key =
      c.revId.map(id => s"rev:${id.value}") orElse c.logId.map(id => s"log:${id.value}") getOrElse
        s"row:${c.timestamp.toString}:${c.title}"
    seen.note(key, meta, c.comment.toVector ++ c.user.map(_.wire) ++ c.logParams :+ c.title.value)

  private def pages(ps: Vector[PageRef]): Unit =
    ps.foreach(p => seen.note(s"page:${p.pageId.value}", meta, Vector(p.title.value)))

  def site: Site = inner.site
  def operator: UserInfo = inner.operator
  def oversighters: Int = inner.oversighters
  def account(name: UserName): Option[LocalAccount] = inner.account(name)
  def contributions(name: UserName): Vector[Rev] = inner.contributions(name).tap(_.foreach(rev))
  def deletedContributions(name: UserName): Vector[ArchivedRev] =
    inner.deletedContributions(name).tap(_.foreach(archived))
  def deletedOf(ns: Namespace, title: PageTitle): Vector[ArchivedRev] =
    inner.deletedOf(ns, title).tap(_.foreach(archived))
  def logsBy(name: UserName): Vector[Log] = inner.logsBy(name).tap(_.foreach(log))
  def logsAbout(title: PageTitle): Vector[Log] = inner.logsAbout(title).tap(_.foreach(log))
  def window[S](since: Instant, zero: S)(step: (S, Vector[Change]) => S): S =
    inner.window(since, zero) { (s, batch) =>
      batch.foreach(change)
      step(s, batch)
    }
  def history(pageId: PageId, since: Instant): Vector[Rev] =
    inner.history(pageId, since).tap(_.foreach(rev))
  def revisions(revIds: Seq[RevisionId]): Vector[Rev] = inner.revisions(revIds).tap(_.foreach(rev))
  def content(revIds: Seq[RevisionId]): Map[RevisionId, Option[String]] =
    inner.content(revIds).tap(_.foreach((id, t) => seen.note(s"text:${id.value}", text, t)))
  def diff(from: RevisionId, to: RevisionId): Option[Diff] =
    inner
      .diff(from, to)
      .tap(_.foreach { d =>
        seen.note(
          s"diff:${from.value}:${to.value}",
          text,
          Vector(d.removed.mkString("\n"), d.added.mkString("\n"))
        )
      })
  def backlinks(title: PageTitle): Vector[PageRef] = inner.backlinks(title).tap(pages)
  def subpages(ns: Namespace, prefix: PageTitle): Vector[PageRef] =
    inner.subpages(ns, prefix).tap(pages)
  def search(query: String): Vector[PageRef] = inner.search(query).tap(pages)
  def abuseLog(name: UserName): Vector[AbuseLogId] = inner.abuseLog(name)
  def bots(names: Seq[UserName]): Set[UserName] = inner.bots(names)
  def existing(pageIds: Seq[PageId]): Set[PageId] = inner.existing(pageIds)
  def pages(titles: Seq[PageTitle]): Vector[PageRef] = inner.pages(titles).tap(pages)
