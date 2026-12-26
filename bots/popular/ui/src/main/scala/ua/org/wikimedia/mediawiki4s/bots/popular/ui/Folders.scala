package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.io.{IOException, UncheckedIOException}
import java.nio.file.{Files, InvalidPathException, Path}
import java.util.Locale

import scala.jdk.CollectionConverters.*
import scala.util.Using

/** A folder of this computer as the Write step shows it: the folders to go to from it, the one it
  * is in first, and why those inside are not known.
  */
private[ui] final case class Listing(
    at: Path,
    parent: Option[Path],
    inside: Vector[Path],
    why: Option[String]
)

/** The folders of this computer, for choosing one on the page: a browser gives no page the path of
  * a folder a person picks in the system's own dialog.
  */
private[ui] object Folders:

  /** The folder the bot was started in. */
  def started: Path = Path.of("").toAbsolutePath

  /** The path `typed` names from the folder the bot was started in; `None` for a blank and for what
    * is no path.
    */
  def path(typed: String): Option[Path] =
    try Option.when(!typed.isBlank)(Path.of(typed).toAbsolutePath.normalize)
    catch case _: InvalidPathException => None

  /** The folder `typed` names, or the nearest one around it that is there. */
  def near(typed: String): Listing =
    val around = path(typed).toVector.flatMap(Vector.unfold(_) { at =>
      Option(at).map(found => found -> found.getParent)
    })
    listing(around.find(Files.isDirectory(_)).getOrElse(started))

  private def listing(at: Path): Listing =
    val parent = Option(at.getParent)
    val drives =
      if parent.isEmpty then at.getFileSystem.getRootDirectories.asScala.toVector.filterNot(_ == at)
      else Vector.empty
    try
      val found = Using.resource(Files.list(at))(_.iterator.asScala.filter(shown).toVector)
      Listing(at, parent, found.sortBy(name(_).toLowerCase(Locale.ROOT)) ++ drives, None)
    catch
      case _: IOException | _: UncheckedIOException =>
        Listing(at, parent, drives, Some("the folders inside cannot be shown"))

  private def shown(path: Path): Boolean = !name(path).startsWith(".") && Files.isDirectory(path)

  /** The last part of a path, or the whole of a drive's. */
  def name(path: Path): String = Option(path.getFileName).getOrElse(path).toString
