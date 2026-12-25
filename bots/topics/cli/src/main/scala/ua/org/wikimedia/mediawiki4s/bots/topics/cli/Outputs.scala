package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.io.{IOException, Writer}
import java.nio.file.StandardOpenOption.{CREATE_NEW, WRITE}
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using
import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.bots.topics.Replacement
import ua.org.wikimedia.mediawiki4s.bots.topics.book.Rulebook
import ua.org.wikimedia.mediawiki4s.cli.UsageError

/** A file to write, and what writes it. */
private[cli] final case class Output(file: Path, write: Writer => Unit)

/** The new text of a file, `None` to remove it. */
private[cli] final case class Change(file: Path, text: Option[String])

/** Several files could not all be changed. */
private[cli] final class Undone(message: String, cause: Throwable)
    extends RuntimeException(message, cause)

private[cli] object Outputs:

  /** Makes all of `changes`, in their order, and then `check`; when one of them or the check fails,
    * those made are taken back, and all files are as they were. Each file is replaced whole or not
    * at all. A file that is a link stays one: what it leads to is changed. One that cannot be taken
    * back is told, with the place where its old text is kept.
    */
  def together(changes: Vector[Change])(check: => Unit): Unit =
    val steps = changes.map(Step(_))
    try
      steps.foreach(step => step.tried(step.prepare()))
      steps.indices.foreach { at =>
        try steps(at).tried(steps(at).place())
        catch
          case error: Undone =>
            back(steps.take(at), error)
            throw error
      }
      try check
      catch
        case NonFatal(error) =>
          back(steps, error)
          throw error
    finally steps.foreach(_.drop())

  private def back(steps: Vector[Step], error: Throwable): Unit =
    val left = steps.reverse.flatMap(_.back())
    if left.nonEmpty then throw Undone(left.mkString("; "), error)

  /** One of several changes, with what is needed to take it back beside its file. */
  private final class Step(change: Change):
    Files.createDirectories(change.file.toAbsolutePath.getParent): Unit
    private val file = real(change.file)
    private val part = Replacement.of(file)
    private val old = Replacement.of(file)
    private val held = Files.exists(file)

    // Whether the old text is still needed when all is over.
    private var stuck = false // scalafix:ok DisableSyntax.var

    def prepare(): Unit =
      if held then Files.copy(file, old.part): Unit
      change.text.foreach(Files.writeString(part.part, _, CREATE_NEW, WRITE))

    def place(): Unit =
      if change.text.isDefined then part.place() else Files.deleteIfExists(file): Unit

    /** Takes the change back, or says what could not be. */
    def back(): Option[String] =
      try
        if held then old.place() else Files.deleteIfExists(file): Unit
        None
      catch
        case _: IOException =>
          stuck = true
          val kept = if held then s"its old text is in ${old.part.toString}" else "it is new"
          Some(s"${change.file.toString} could not be put back: $kept")

    def drop(): Unit =
      part.drop()
      if !stuck then old.drop()

    def tried(run: => Unit): Unit =
      try run
      catch
        case error: IOException =>
          val why = s"${change.file.toString} could not be written (${SafeError.describe(error)})"
          throw Undone(s"$why: the files are as they were", error)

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
    *   the folder of the runs' files, which may hold other files too
    * @param statements
    *   the statements' file, when one was named
    */
  def of(rules: Path, kept: Path, dumps: Option[Path], statements: Option[Path]): Inputs =
    // One of them may be a link to a folder that stands elsewhere, as a file of them may.
    val folders = Vector(rules, kept) ++ Rulebook.Folders.map(rules.resolve)
    val files =
      folders.flatMap(listed) ++ dumps.toVector.flatMap(listed).filter(isTable) ++ statements
    Inputs(
      folders.filter(Files.isDirectory(_)).map(_.toRealPath()),
      files.filter(Files.exists(_)).map(_.toRealPath()).toSet
    )

  /** What stands in `folder`, nothing when it is no folder. */
  private def listed(folder: Path): Vector[Path] =
    if Files.isDirectory(folder) then
      Using.resource(Files.list(folder))(_.iterator.asScala.toVector)
    else Vector.empty

  private def isTable(file: Path): Boolean =
    val name = file.getFileName.toString
    name.endsWith(".sql.gz") || name.endsWith("-dumpstatus.json")
