package ua.org.wikimedia.mediawiki4s.bots.popular

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** A fake wiki's part of [[PageDirectory]] for specs that need no redirect list: none, and no title
  * leads to an article, and nothing changed since any instant.
  */
trait NoRedirectList extends PageDirectory:
  def redirectTargets(): RedirectTargets =
    RedirectTargets.builder(Instant.EPOCH, RedirectSource.Api).result()
  def resolve(titles: Vector[PageTitle]): Map[PageTitle, Resolution] =
    titles.map(_ -> Resolution(None, Vector.empty)).toMap
  def redirectChangesSince(since: Instant): RedirectChanges = RedirectChanges.None
