package ua.org.wikimedia.mediawiki4s.pageviews

/** Why page views could not be read. The messages name files, addresses, statuses and wikis only.
  * The address of a question about one page ([[PageviewsApi.article]]) has the title it asks for.
  */
sealed abstract class PageviewsError(message: String) extends RuntimeException(message)

object PageviewsError:

  /** The server refused the request, or kept failing. */
  final case class Http(status: Int, address: String)
      extends PageviewsError(s"HTTP $status from $address")

  /** The file is not published (yet), or is not in the folder of dumps. At the site `path` is the
    * file's path under the dumps' folder. For a folder of dumps it is the full path of the first
    * thing missing: the root, its folder of page views, or the file.
    */
  final case class NoFile(path: String)
      extends PageviewsError(s"no such dump file or folder: $path")

  /** The file was replaced while it was read. */
  final case class Replaced(path: String)
      extends PageviewsError(s"$path was replaced while it was read; run again")

  /** The file does not read as a sorted bzip2 dump. */
  final case class Damaged(what: String) extends PageviewsError(s"damaged dump: $what")

  /** The file has no row of the wiki. */
  final case class NoWiki(wiki: String, path: String)
      extends PageviewsError(s"no rows of $wiki in $path")
