package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.io.{IOException, Writer}
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.StandardOpenOption.{CREATE_NEW, WRITE}
import java.nio.file.{Files, Path}
import java.util.UUID

import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.cli.UsageError

/** A file to write, and what writes it. */
private[cli] final case class Output(file: Path, write: Writer => Unit)

private[cli] object Outputs:

  private val PartialPrefix = ".mediawiki4s-"
  private val PartialSuffix = ".part"

  /** The file that tells about the list in `out`. */
  def about(out: Path): Path = out.resolveSibling(s"${out.getFileName.toString}.about.txt")

  /** Refuses each of `files` whose folder is not there or cannot be written to, a folder in its
    * place, one that is another of them, and one that `inputs` holds, links followed.
    */
  def check(files: Vector[Path], inputs: Inputs): Unit =
    files.foreach { file =>
      val folder = file.toAbsolutePath.getParent
      if Files.isDirectory(file) then throw UsageError(s"a folder, not a file: ${file.toString}")
      if !Files.isDirectory(folder) then throw UsageError(s"no such folder: ${folder.toString}")
      if inputs.holds(real(file)) then
        throw UsageError(s"the tool reads from there, so it is not written: ${file.toString}")
      writable(folder)
    }
    files.zipWithIndex.foreach { (file, at) =>
      if files.take(at).exists(real(_) == real(file)) then
        throw UsageError(s"two outputs are one file: ${file.toString}")
    }

  /** Refuses a folder that cannot be written to. */
  def writable(folder: Path): Unit =
    if !Files.isWritable(folder) then
      throw UsageError(s"cannot write to the folder: ${folder.toString}")

  /** Where `file`, whose folder is there, really is, links followed. */
  def real(file: Path): Path =
    if Files.exists(file) then file.toRealPath()
    else
      val whole = file.toAbsolutePath
      whole.getParent.toRealPath().resolve(whole.getFileName)

  /** Writes `lists` and `about`, the file that tells of them, beside their places first, and only
    * then puts them there, `about` before the lists: a list that was there is replaced whole or not
    * at all, and never stands new beside an old or a missing `about`. When a list cannot be put in
    * its place, `about` is removed, for it tells of lists that are not there.
    */
  def write(about: Output, lists: Vector[Output]): Unit =
    val all = about +: lists
    val partial = all.map(output => output -> part(output.file))
    try
      partial.foreach { (output, file) =>
        Using.resource(Files.newBufferedWriter(file, CREATE_NEW, WRITE))(output.write)
      }
      partial.take(1).foreach(place)
      try partial.drop(1).foreach(place)
      catch
        case error: IOException =>
          Files.deleteIfExists(about.file): Unit
          throw error
    finally partial.foreach((_, file) => Files.deleteIfExists(file))

  private def place(output: Output, partial: Path): Unit =
    Files.move(partial, output.file, ATOMIC_MOVE, REPLACE_EXISTING): Unit

  private def part(file: Path): Path =
    file.toAbsolutePath
      .resolveSibling(s"$PartialPrefix${UUID.randomUUID.toString}$PartialSuffix")

/** What the tool reads, which it does not write over: everything in `folders`, and `files`. */
private[cli] final class Inputs private (folders: Vector[Path], files: Set[Path]):

  /** Whether `file`, a real path, is one of them or is inside one of the folders. */
  def holds(file: Path): Boolean = files(file) || folders.exists(file.startsWith(_))

private[cli] object Inputs:

  /** The inputs of a command.
    *
    * @param folders
    *   those that are the tool's own as a whole: the rulebook's and that of the kept files
    * @param dumps
    *   the folder of the runs' files, which may hold other files too
    * @param statements
    *   the statements' file, when one was named
    */
  def of(folders: Vector[Path], dumps: Option[Path], statements: Option[Path]): Inputs =
    val whole = folders.filter(Files.isDirectory(_))
    val tables = dumps.filter(Files.isDirectory(_)).toVector.flatMap(within(_, 1)).filter(isTable)
    val files = whole.flatMap(within(_, Int.MaxValue)) ++ tables ++ statements
    Inputs(
      whole.map(_.toRealPath()),
      files.filter(Files.exists(_)).map(_.toRealPath()).toSet
    )

  private def within(folder: Path, depth: Int): Vector[Path] =
    Using.resource(Files.walk(folder.toRealPath(), depth))(_.iterator.asScala.toVector)

  private def isTable(file: Path): Boolean =
    val name = file.getFileName.toString
    name.endsWith(".sql.gz") || name.endsWith("-dumpstatus.json")
