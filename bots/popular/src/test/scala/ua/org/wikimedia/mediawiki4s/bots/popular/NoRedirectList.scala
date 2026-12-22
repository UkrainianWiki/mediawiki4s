package ua.org.wikimedia.mediawiki4s.bots.popular

import java.time.Instant

/** A fake wiki's part of [[PageDirectory]] for specs that need no redirect list: none, and no title
  * leads to an article.
  */
trait NoRedirectList extends PageDirectory:
  def redirectTargets(): RedirectTargets = RedirectTargets.builder(Instant.EPOCH).result()
  def articlesAt(titles: Vector[String]): Map[String, Option[Article]] =
    titles.map(_ -> None).toMap
