package ua.org.wikimedia.mediawiki4s.bots.oversight

import ua.org.wikimedia.mediawiki4s.bots.oversight.site.{Change, SiteReader}
import java.time.Instant
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.UserName

/** A reader that passes every read to `inner`; a test overrides the reads it changes. */
class Forwarding(inner: SiteReader) extends SiteReader:
  def site: Site = inner.site
  def operator = inner.operator
  def oversighters = inner.oversighters
  def account(name: UserName) = inner.account(name)
  def contributions(name: UserName) = inner.contributions(name)
  def deletedContributions(name: UserName) = inner.deletedContributions(name)
  def deletedOf(ns: Namespace, title: PageTitle) = inner.deletedOf(ns, title)
  def logsBy(name: UserName) = inner.logsBy(name)
  def logsAbout(title: PageTitle) = inner.logsAbout(title)
  def window[S](since: Instant, zero: S)(step: (S, Vector[Change]) => S): S =
    inner.window(since, zero)(step)
  def history(pageId: PageId, since: Instant) = inner.history(pageId, since)
  def revisions(revIds: Seq[RevisionId]) = inner.revisions(revIds)
  def content(revIds: Seq[RevisionId]) = inner.content(revIds)
  def diff(from: RevisionId, to: RevisionId) = inner.diff(from, to)
  def backlinks(title: PageTitle) = inner.backlinks(title)
  def subpages(ns: Namespace, prefix: PageTitle) = inner.subpages(ns, prefix)
  def search(query: String) = inner.search(query)
  def abuseLog(name: UserName) = inner.abuseLog(name)
  def bots(names: Seq[UserName]) = inner.bots(names)
  def existing(pageIds: Seq[PageId]) = inner.existing(pageIds)
  def pages(titles: Seq[PageTitle]) = inner.pages(titles)

object Forwarding:

  /** Every row of the window since `since`, its batches joined. */
  def rows(reader: SiteReader, since: Instant): Vector[Change] =
    reader.window(since, Vector.empty[Change])((acc, batch) => acc ++ batch)
