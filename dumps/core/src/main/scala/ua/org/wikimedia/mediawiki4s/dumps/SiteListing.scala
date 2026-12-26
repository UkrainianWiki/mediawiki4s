package ua.org.wikimedia.mediawiki4s.dumps

import scala.util.matching.Regex

/** Reads a listing of a folder of the dumps' site, which has a line with a link for each entry, a
  * file's ending with its size. A listing in another form reads as one without entries, or without
  * sizes.
  */
private[mediawiki4s] object SiteListing:

  /** A file, its size when the listing gives one. */
  final case class Listed(name: String, size: Option[Long])

  /** The names of the folders, in the listing's order. */
  def folders(text: String): Vector[String] =
    FolderLink.findAllMatchIn(text).map(_.group(1)).toVector

  /** The files, in the listing's order. */
  def files(text: String): Vector[Listed] =
    FileLink
      .findAllMatchIn(text)
      .map { case Regex.Groups(name, size) => Listed(name, Option(size).flatMap(_.toLongOption)) }
      .toVector

  private val FolderLink = """href="([^"/]+)/"""".r

  private val FileLink = """(?m)href="([^"/]+)"(?:.*[ \t]([0-9]+)[ \t]*$)?""".r
