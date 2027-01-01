package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.io.{IOException, Writer}
import java.nio.charset.CharacterCodingException
import java.nio.file.StandardCopyOption.COPY_ATTRIBUTES
import java.nio.file.StandardOpenOption.{CREATE_NEW, WRITE}
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.{AccessDeniedException, Files, Path}

import scala.util.Using
import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.bots.topics.book.Rulebook
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.Replacement
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.dumps.{DumpFolder, FolderFiles, SiteLayout}
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** A file to write, and what writes it. */
private[cli] final case class Output(file: Path, write: Writer => Unit)

/** The new text of a file.
  *
  * @param was
  *   the text it was made of, `None` when there was no file: another one is not written over
  * @param text
  *   `None` to remove the file
  */
private[cli] final case class Change(file: Path, was: Option[String], text: Option[String])

/** Files could not be changed, or not be put back.
  *
  * @param what
  *   what failed, without what became of the files
  */
private[cli] final class Undone(message: String, val what: String, cause: Throwable)
    extends RuntimeException(message, cause)

private[cli] object Undone:

  /** What `run`, which works on `file` before anything is changed for good, gives. */
  def unless[A](file: Path)(run: => A): A =
    try run
    catch
      case error: IOException =>
        val what = s"${file.toString} could not be written (${SafeError.describe(error)})"
        throw Undone(s"nothing is written: $what, and the files are as they were", what, error)

/** The rulebook does not take a change, `why` and by the errors it would have; the files are as
  * they were.
  */
private[cli] final case class NotWritten(why: String, errors: Vector[ReadError])
    extends RuntimeException(s"nothing is written: $why")

private[cli] object Outputs:

  /** Makes all of `changes`, in their order, and then `check`; when one of them or the check fails,
    * those made are taken back, and all files are as they were. Each file is replaced whole or not
    * at all, and keeps its permissions; one that is read-only, or that is not any more what the
    * change was made of, fails. A file that is a link stays one: what it leads to is changed. One
    * that cannot be taken back, or that somebody changed after it was written, is told with what
    * failed first, and with the place where its old text is kept. A part that cannot be removed in
    * the end changes neither.
    */
  def together(changes: Vector[Change])(check: => Unit): Unit =
    val steps = changes.map(change => Undone.unless(change.file)(Step(change)))
    try
      steps.foreach(step => step.tried(step.prepare()))
      steps.indices.foreach { at =>
        orBack(steps.take(at))(steps(at).tried(steps(at).place()))
      }
      orBack(steps)(check)
    finally steps.foreach(_.drop())

  /** Runs `run`, and takes `done` back when it fails. */
  private def orBack(done: Vector[Step])(run: => Unit): Unit =
    try run
    catch
      case NonFatal(error) =>
        val left = done.reverse.flatMap(_.back())
        if left.nonEmpty then
          val what = failed(error)
          val message = s"not all could be put back after this: $what; ${left.mkString("; ")}"
          throw Undone(message, what, error)
        throw error

  private def failed(error: Throwable): String = error match
    case undone: Undone      => undone.what
    case refused: NotWritten => refused.why
    case other               => SafeError.describe(other)

  /** The text of `file`, `None` when there is none. */
  def textOf(file: Path): Option[String] =
    Option.when(Files.exists(file))(Files.readString(file))

  /** One of several changes, with what is needed to take it back beside its file. */
  private final class Step(change: Change):
    private val folder = change.file.toAbsolutePath.getParent
    private val made = !Files.exists(folder)
    Files.createDirectories(folder): Unit
    private val file = real(change.file)
    private val part = Replacement.of(file)
    private val old = Replacement.of(file)
    private val held = Files.exists(file)

    // Whether the old text is still needed when all is over.
    private var stuck = false // scalafix:ok DisableSyntax.var

    def prepare(): Unit =
      if held then
        if !Files.isWritable(file) then
          val what = s"${change.file.toString} is read-only"
          throw Undone(s"nothing is written: $what", what, AccessDeniedException(file.toString))
        Files.copy(file, old.part, COPY_ATTRIBUTES): Unit
      change.text.foreach { text =>
        Files.writeString(part.part, text, CREATE_NEW, WRITE)
        if held then permit(part.part)
      }

    /** Gives `to` the permissions of the file, where the file system knows them. */
    private def permit(to: Path): Unit =
      Option(Files.getFileAttributeView(file, classOf[PosixFileAttributeView])).foreach { view =>
        Files.setPosixFilePermissions(to, view.readAttributes().permissions())
      }

    def place(): Unit =
      if textOf(file) != change.was then
        val why = s"${change.file.toString} was changed meanwhile; try again"
        throw NotWritten(why, Vector.empty)
      if change.text.isDefined then part.place() else Files.deleteIfExists(file): Unit

    /** Whether the file is what [[place]] made of it; a text that is not UTF-8 is another one. */
    private def asPlaced: Boolean =
      try textOf(file) == change.text
      catch case _: CharacterCodingException => false

    /** Takes the change back, or says what could not be. */
    def back(): Option[String] =
      try
        if !asPlaced then
          stuck = true
          val was =
            if held then s"its old text is in ${old.part.toString}" else "was not there before"
          Some(s"${change.file.toString} was changed meanwhile and is left so, and $was")
        else
          if held then old.place() else Files.deleteIfExists(file): Unit
          None
      catch
        case _: IOException =>
          stuck = true
          val now =
            if !held then "it stays, and was not there before"
            else
              val is = if change.text.isDefined then "still has the change" else "stays removed"
              s"it $is, and its old text is in ${old.part.toString}"
          Some(s"${change.file.toString} could not be put back: $now")

    /** Removes what is not needed any more, as far as it can be: what stays is read by nobody, and
      * must not hide how the changes ended.
      */
    def drop(): Unit =
      cleaned(part.drop())
      if !stuck then cleaned(old.drop())
      // A folder made for a file that is not there after all.
      if made then cleaned(Files.deleteIfExists(folder): Unit)

    private def cleaned(run: => Unit): Unit =
      try run
      catch case _: IOException => ()

    def tried(run: => Unit): Unit = Undone.unless(change.file)(run)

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
    *   the folder of the wiki's runs, each a folder of its own, which may hold other files too;
    *   what is no run's folder is not looked into
    * @param statements
    *   the statements' file, when one was named
    */
  def of(rules: Path, kept: Path, dumps: Option[Path], statements: Option[Path]): Inputs =
    // One of them may be a link to a folder that stands elsewhere, as a file of them may.
    val folders = Vector(rules, kept) ++ Rulebook.Folders.map(rules.resolve)
    val runs = DumpFolder.runFolders(dumps.toVector.flatMap(listed)).values.toVector
    val files = folders.flatMap(listed) ++ runs.flatMap(listed).filter(isTable) ++ statements
    Inputs(
      folders.filter(Files.isDirectory(_)).map(_.toRealPath()),
      files.filter(Files.exists(_)).map(_.toRealPath()).toSet
    )

  /** What stands in `folder`, nothing when it is no folder. */
  private def listed(folder: Path): Vector[Path] =
    FolderFiles.listed(folder).getOrElse(Vector.empty)

  private def isTable(file: Path): Boolean =
    val name = file.getFileName.toString
    name.endsWith(SiteLayout.TableSuffix) || name == SiteLayout.StatusName
