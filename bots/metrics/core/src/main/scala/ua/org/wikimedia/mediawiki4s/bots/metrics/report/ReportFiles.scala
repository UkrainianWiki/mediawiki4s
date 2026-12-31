package ua.org.wikimedia.mediawiki4s.bots.metrics.report

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.{
  FileAlreadyExistsException,
  FileSystemException,
  Files,
  NoSuchFileException,
  Path
}
import java.util.UUID

import scala.collection.immutable.ArraySeq

/** The table of the report that a person writes in too, perhaps while the bot runs: its name, its
  * new text and what the file held when it was last looked at. A file found otherwise is kept under
  * a name that begins with `aside`; one that appears while the table is put in its place stays, and
  * the table takes a name that begins with `instead`.
  */
private[metrics] final case class SharedTable(
    name: String,
    text: String,
    seen: Option[ReportFiles.Content],
    aside: String,
    instead: String
)

/** The name a [[SharedTable]] was written under, and the one that a person's file is kept under. */
private[metrics] final case class TableWritten(name: String, kept: Option[String])

/** The report could not be written for `why`, and the present table, moved aside for the new one,
  * could not be put back: it is kept as `aside`.
  */
private[metrics] final case class NotPutBack(aside: String, why: IOException)
    extends IOException(why)

/** The report's last file could not be put in its place for `why`; the others were, `table` as it
  * says.
  */
private[metrics] final case class LastNotMoved(table: TableWritten, why: IOException)
    extends IOException(why)

/** Writes the report's files into its folder. */
private[metrics] object ReportFiles:

  /** A file's bytes; `None` when they cannot be read. */
  type Content = Option[ArraySeq[Byte]]

  private val PartSuffix = ".part"
  private val TableSuffix = ".tsv"
  private val FirstNumber = 2

  /** What `file` holds; `None` when there is no such file. */
  def content(file: Path): Option[Content] =
    Option.when(Files.exists(file))(
      try Some(ArraySeq.unsafeWrapArray(Files.readAllBytes(file)))
      catch case _: IOException => None
    )

  /** A name for a table, `stem` or `stem` with a number, that no file of the folder has. */
  def freeName(folder: Path, stem: String): String =
    val numbered = Iterator.from(FirstNumber).map(n => s"$stem-${n.toString}$TableSuffix")
    (Iterator.single(s"$stem$TableSuffix") ++ numbered)
      .dropWhile(name => Files.exists(folder.resolve(name)))
      .next()

  /** Writes each text under `folder` at its name (`local/people.tsv`), making the folders, then
    * `table`, and `last` after all of them, so that a new one means that the others are new; it has
    * no earlier time of change than `files` have, since its text is written after theirs. All are
    * written beside their places first, in files of this call's own, and then moved there one by
    * one, so a file is the old one or the new one, never a part. When one cannot be written beside,
    * or a folder is in a file's place, none is replaced; a move that fails leaves those moved
    * before it new and the others old. Each failure is an `IOException`, a [[LastNotMoved]] when
    * only `last` is old.
    */
  def write(
      folder: Path,
      files: Map[String, String],
      last: (String, String),
      table: SharedTable
  ): TableWritten =
    // Absolute, since a name in the folder "" has no parent.
    val out = folder.toAbsolutePath
    val (lastName, lastText) = last
    if (files.keySet + lastName + table.name).exists(name => Files.isDirectory(out.resolve(name)))
    then throw IOException("a folder is where a file of the report belongs")
    val parts = Vector.newBuilder[Path]
    def beside(name: String, text: String): Path =
      val target = out.resolve(name)
      Files.createDirectories(target.getParent): Unit
      val unique = s".${target.getFileName.toString}.${UUID.randomUUID.toString}$PartSuffix"
      // Not createTempFile, whose files only their owner may read.
      val part = Files.createFile(target.resolveSibling(unique))
      parts += part
      Files.writeString(part, text, UTF_8)
    try
      val moves = files.toVector.map((name, text) => (beside(name, text), out.resolve(name)))
      val newLast = beside(lastName, lastText)
      val newTable = beside(table.name, table.text)
      for (part, target) <- moves do Files.move(part, target, ATOMIC_MOVE, REPLACE_EXISTING): Unit
      val written = replace(out, newTable, table)
      try
        Files.move(newLast, out.resolve(lastName), ATOMIC_MOVE, REPLACE_EXISTING): Unit
        written
      catch case e: IOException => throw LastNotMoved(written, e)
    finally parts.result().foreach(Files.deleteIfExists(_): Unit)

  /** Puts the new table in its place. The present file is first moved aside, and only then compared
    * with what was seen of it, so that nothing saved in it at any time is lost.
    */
  private[metrics] def replace(out: Path, part: Path, table: SharedTable): TableWritten =
    val aside = moveAside(out, table)
    val name =
      try place(out, part, table)
      catch
        case e: IOException =>
          throw aside.fold(e)(putBack(out, _, table, e))
    // Read once: two reads could disagree, and a file deleted as unchanged be told as kept.
    val same = aside.filter(earlier =>
      table.seen.flatten.nonEmpty && content(out.resolve(earlier)) == table.seen
    )
    same.foreach(earlier => Files.delete(out.resolve(earlier)))
    TableWritten(name, aside.filterNot(same.contains))

  /** The name that the present file has now; `None` when there is none. */
  private def moveAside(out: Path, table: SharedTable): Option[String] =
    val name = freeName(out, table.aside)
    try
      Files.move(out.resolve(table.name), out.resolve(name)): Unit
      Some(name)
    catch case _: NoSuchFileException => None

  /** Puts the present file back after the failure `why`, and gives what to fail with: when it
    * cannot be put back, it stays under the name it has, which the failure then tells.
    */
  private[metrics] def putBack(
      out: Path,
      aside: String,
      table: SharedTable,
      why: IOException
  ): IOException =
    try
      Files.move(out.resolve(aside), out.resolve(table.name)): Unit
      why
    catch case _: IOException => NotPutBack(aside, why)

  /** Gives `part` the table's name or, when a file has taken it, the one to use instead. */
  private[metrics] def place(out: Path, part: Path, table: SharedTable): String =
    try
      create(part, out.resolve(table.name))
      table.name
    catch
      case _: FileAlreadyExistsException =>
        val name = freeName(out, table.instead)
        create(part, out.resolve(name))
        name

  /** Makes `target` of `part`, failing when there is one: a move would check that apart from
    * moving. Where the file system has no links, it is a copy.
    */
  private def create(part: Path, target: Path): Unit =
    try Files.createLink(target, part): Unit
    catch
      case taken: FileAlreadyExistsException                        => throw taken
      case _: (UnsupportedOperationException | FileSystemException) =>
        Files.copy(part, target): Unit
