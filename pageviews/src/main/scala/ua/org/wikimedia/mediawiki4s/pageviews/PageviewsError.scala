package ua.org.wikimedia.mediawiki4s.pageviews

/** Why page views could not be read. The messages name files, statuses and wikis only. */
sealed abstract class PageviewsError(message: String) extends RuntimeException(message)

object PageviewsError:

  /** The server refused the request, or kept failing. */
  final case class Http(status: Int, address: String)
      extends PageviewsError(s"HTTP $status from $address")

  /** The file is not published (yet). */
  final case class NoFile(path: String) extends PageviewsError(s"no such dump file: $path")

  /** The file was replaced while it was read. */
  final case class Replaced(path: String)
      extends PageviewsError(s"$path was replaced while it was read; run again")

  /** The file does not read as a sorted bzip2 dump. */
  final case class Damaged(what: String) extends PageviewsError(s"damaged dump: $what")

  /** The file has no row of the wiki. */
  final case class NoWiki(wiki: String, path: String)
      extends PageviewsError(s"no rows of $wiki in $path")
