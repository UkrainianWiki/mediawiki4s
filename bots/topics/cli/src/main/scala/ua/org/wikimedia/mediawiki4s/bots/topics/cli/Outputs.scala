package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.io.{IOException, Writer}
import java.nio.file.StandardOpenOption.{CREATE_NEW, WRITE}
import java.nio.file.{Files, NoSuchFileException, NotDirectoryException, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.bots.topics.Replacement
import ua.org.wikimedia.mediawiki4s.bots.topics.book.Rulebook
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.dumps.SiteLayout

/** A file to write, and what writes it. */
private[cli] final case class Output(file: Path, write: Writer => Unit)

private[cli] object Outputs:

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

  /** Writes `list`, the file `about` it and the lists `more` beside their places first, and only
    * then puts them there, `about` before `list` and `more` last: a file that was there is replaced
    * whole or not at all, and `list` never stands new beside an old or a missing `about`. When
    * `list` cannot be put in its place, `about` is removed, for it tells of a list that is not
    * there; when one of `more` cannot, `list` and `about` stay.
    */
  def write(about: Output, list: Output, more: Vector[Output]): Unit =
    val ofAbout = Replacement.of(about.file)
    val ofList = Replacement.of(list.file)
    val others = more.map(output => output -> Replacement.of(output.file))
    val all = Vector(about -> ofAbout, list -> ofList) ++ others
    try
      all.foreach { (output, replacement) =>
        Using.resource(Files.newBufferedWriter(replacement.part, CREATE_NEW, WRITE))(output.write)
      }
      ofAbout.place()
      try ofList.place()
      catch
        case error: IOException =>
          Files.deleteIfExists(about.file): Unit
          throw error
      others.foreach((_, replacement) => replacement.place())
    finally all.foreach((_, replacement) => replacement.drop())

/** What the tool reads, which it does not write over: everything in `folders`, and `files`. */
private[cli] final class Inputs private (folders: Vector[Path], files: Set[Path]):

  /** Whether `file`, a real path, is one of them or is inside one of the folders. */
  def holds(file: Path): Boolean = files(file) || folders.exists(file.startsWith(_))

private[cli] object Inputs:

  /** The inputs of a command. Only the folders that the tool reads files of are looked into, each
    * for itself; one that cannot be listed fails as the `IOException` that names it.
    *
    * @param rules
    *   the rulebook's folder, the tool's own as a whole, its folders of rules and topics too
    * @param kept
    *   the folder of the kept files, the tool's own as a whole
    * @param dumps
    *   the folder of the wiki's runs, each a folder of its own, which may hold other files too
    * @param statements
    *   the statements' file, when one was named
    */
  def of(rules: Path, kept: Path, dumps: Option[Path], statements: Option[Path]): Inputs =
    // One of them may be a link to a folder that stands elsewhere, as a file of them may.
    val folders = Vector(rules, kept) ++ Rulebook.Folders.map(rules.resolve)
    val files =
      folders.flatMap(listed) ++ dumps.toVector
        .flatMap(listed)
        .flatMap(listed)
        .filter(isTable) ++ statements
    Inputs(
      folders.filter(Files.isDirectory(_)).map(_.toRealPath()),
      files.filter(Files.exists(_)).map(_.toRealPath()).toSet
    )

  /** What stands in `folder`, nothing when it is no folder. */
  private def listed(folder: Path): Vector[Path] =
    try Using.resource(Files.list(folder))(_.iterator.asScala.toVector)
    catch case _: (NoSuchFileException | NotDirectoryException) => Vector.empty

  private def isTable(file: Path): Boolean =
    val name = file.getFileName.toString
    name.endsWith(SiteLayout.TableSuffix) || name == SiteLayout.StatusName
