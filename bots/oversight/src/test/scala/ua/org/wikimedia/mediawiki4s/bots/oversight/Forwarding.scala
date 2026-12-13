package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.time.Instant
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.bots.Site

/** A reader that passes every read to `inner`; a test overrides the reads it changes. */
class Forwarding(inner: SiteReader[Identity]) extends SiteReader[Identity]:
  def site: Site = inner.site
  def operator = inner.operator
  def oversighters = inner.oversighters
  def account(name: String) = inner.account(name)
  def contributions(name: String) = inner.contributions(name)
  def deletedContributions(name: String) = inner.deletedContributions(name)
  def deletedOf(ns: Int, title: String) = inner.deletedOf(ns, title)
  def logsBy(name: String) = inner.logsBy(name)
  def logsAbout(title: String) = inner.logsAbout(title)
  def window[S](since: Instant, zero: S)(step: (S, Vector[Change]) => Identity[S]): S =
    inner.window(since, zero)(step)
  def history(pageId: Long, since: Instant) = inner.history(pageId, since)
  def revisions(revIds: Seq[Long]) = inner.revisions(revIds)
  def content(revIds: Seq[Long]) = inner.content(revIds)
  def diff(from: Long, to: Long) = inner.diff(from, to)
  def backlinks(title: String) = inner.backlinks(title)
  def subpages(ns: Int, prefix: String) = inner.subpages(ns, prefix)
  def search(query: String) = inner.search(query)
  def abuseLog(name: String) = inner.abuseLog(name)
  def bots(names: Seq[String]) = inner.bots(names)
  def existing(pageIds: Seq[Long]) = inner.existing(pageIds)
  def pages(titles: Seq[String]) = inner.pages(titles)

object Forwarding:

  /** Every row of the window since `since`, its batches joined. */
  def rows(reader: SiteReader[Identity], since: Instant): Vector[Change] =
    reader.window(since, Vector.empty[Change])((acc, batch) => acc ++ batch)
