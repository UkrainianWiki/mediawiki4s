package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.io.{ByteArrayInputStream, IOException}
import java.util.Locale
import java.util.zip.ZipInputStream

import scala.annotation.tailrec
import scala.collection.mutable
import scala.util.control.NoStackTrace

/** Ends the reading of a workbook; it never leaves [[Workbook.read]]. */
private[published] final class Refusal(val error: WorkbookError)
    extends RuntimeException(error.text)
    with NoStackTrace

/** How much of something a workbook may still have. */
private[published] final class Allowance(limit: Long):

  // The state of one reading.
  private var left = limit // scalafix:ok DisableSyntax.var

  def take(n: Long): Unit =
    left -= n
    if left < 0 then throw Refusal(WorkbookError.TooBig)

/** A link of one part to another: `kind` the last word of its type, `from` the folder of the part
  * that has it.
  */
private[published] final case class PartLink(
    id: String,
    kind: String,
    target: String,
    isOutside: Boolean,
    from: Vector[String]
):

  /** The name of the part that it leads to, always one of this file. */
  def part: String =
    if isOutside then throw Refusal(WorkbookError.Damaged)
    target
      .split('/')
      .foldLeft(if target.startsWith("/") then Vector.empty else from) {
        case (folder, "" | ".")               => folder
        case (folder, "..") if folder.isEmpty => throw Refusal(WorkbookError.Damaged)
        case (folder, "..")                   => folder.dropRight(1)
        case (folder, name)                   => folder :+ name
      }
      .mkString("/")

/** The unpacked parts of a workbook, by their names in small letters. Each is given once, so that
  * no file can have one part read again and again.
  */
private[published] final class WorkbookParts private (parts: mutable.Map[String, Array[Byte]]):

  /** For whatever is kept: cells, texts, comments and links, of all sheets together. */
  val things: Allowance = Allowance(WorkbookParts.MostThings)

  /** For the letters of the formulas that are made from shared ones. */
  val movedLetters: Allowance = Allowance(WorkbookParts.MostMovedLetters)

  def take(name: String): Array[Byte] =
    find(name).getOrElse(throw Refusal(WorkbookError.Damaged))

  /** The links that the part has, `""` for the file as a whole; none where nothing lists any. */
  def links(part: String): Vector[PartLink] =
    val path = part.split('/').toVector
    val from = path.dropRight(1)
    find((from ++ Vector("_rels", s"${path.lastOption.getOrElse("")}.rels")).mkString("/"))
      .fold(Vector.empty)(PartXml.read(_, "Relationships")(links(_, from)))

  private def links(xml: PartXml, from: Vector[String]): Vector[PartLink] =
    xml.children(Vector.empty[PartLink]) { (before, _) =>
      things.take(1)
      val link = PartLink(
        id = xml.required("Id"),
        kind = xml.required("Type").split('/').lastOption.getOrElse(""),
        target = xml.required("Target"),
        isOutside = xml.attribute("TargetMode").contains("External"),
        from = from
      )
      xml.skip()
      before :+ link
    }

  private def find(name: String): Option[Array[Byte]] = parts.remove(WorkbookParts.key(name))

private[published] object WorkbookParts:

  private val Megabyte = 1024 * 1024

  /** What one part, and all together, may unpack to. */
  private val MaxPart = 50 * Megabyte
  private val MaxParts = 100 * Megabyte

  private val MostEntries = 10_000L
  private val MostThings = 500_000L
  private val MostMovedLetters = 20_000_000L

  private def key(name: String): String = name.toLowerCase(Locale.ROOT)

  /** Unpacks a file that must be a zip archive; no more than the bounds is ever unpacked. */
  def unpack(bytes: Array[Byte]): WorkbookParts =
    val zip = ZipInputStream(ByteArrayInputStream(bytes))
    val parts = mutable.HashMap.empty[String, Array[Byte]]
    val entries = Allowance(MostEntries)

    @tailrec
    def next(left: Int): Unit =
      Option(zip.getNextEntry) match
        case None        => ()
        case Some(entry) =>
          entries.take(1)
          val most = left.min(MaxPart)
          val content = zip.readNBytes(most + 1)
          if content.length > most then throw Refusal(WorkbookError.TooBig)
          if !entry.isDirectory && parts.put(key(entry.getName), content).isDefined then
            throw Refusal(WorkbookError.Damaged)
          next(left - content.length)

    // A name that is not UTF-8 is an IllegalArgumentException.
    try next(MaxParts)
    catch case _: (IOException | IllegalArgumentException) => throw Refusal(WorkbookError.Damaged)
    if parts.isEmpty then throw Refusal(WorkbookError.NotWorkbook)
    WorkbookParts(parts)
