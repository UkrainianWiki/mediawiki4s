package ua.org.wikimedia.mediawiki4s.dumps

/** Why a database dump could not be read. The messages name files, statuses and tables only. */
sealed abstract class DumpError(message: String) extends RuntimeException(message)

object DumpError:

  /** The server refused the request, or kept failing. */
  final case class Http(status: Int, address: String)
      extends DumpError(s"HTTP $status from $address")

  /** The file is not published (yet). */
  final case class NoFile(path: String) extends DumpError(s"no such dump file: $path")

  /** The file does not read as the table's dump. */
  final case class Damaged(what: String) extends DumpError(s"damaged dump: $what")
