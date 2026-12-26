package ua.org.wikimedia.mediawiki4s.dumps

import java.io.InputStream
import java.nio.file.Path
import java.nio.file.attribute.FileTime

/** A file that was checked and what the system told of it, taken before the check. */
private[dumps] final case class CheckedFile(path: Path, state: CheckedFile.State)

/** Opens the very file that was checked, without a lock: another program may put another file in
  * its place between the check and the opening. A file is only ever replaced by renaming, so one
  * that is open keeps its content, and what stands in the place after the opening tells which one
  * it is.
  */
private[dumps] object CheckedFile:

  /** How often a file is checked again when it is replaced each time. */
  private val Attempts = 3

  /** What tells a file from another in its place: a file made again has another `key` (its device
    * and inode number), or another time where the file system has none.
    */
  final case class State(size: Long, modified: FileTime, key: Option[AnyRef])

  /** The state of the file at `path`, `None` when there is none. */
  def stateOf(path: Path): Option[State] =
    FolderFiles
      .attributes(path)
      .filter(_.isRegularFile)
      .map(of => State(of.size, of.lastModifiedTime, Option(of.fileKey)))

  /** The file that `check` gives, opened. When another one has its place by then, that is closed
    * and `check` runs again, which fails for a file that is not the announced one; one replaced
    * every time is [[DumpError.Mismatch]] of `name`. `checked` is told between the two.
    */
  def open(name: String, checked: () => Unit)(check: => CheckedFile): InputStream =
    def attempt(): Option[InputStream] =
      val file = check
      checked()
      stillThere(file)
    Iterator
      .continually(attempt())
      .take(Attempts)
      .flatten
      .nextOption()
      .getOrElse(throw DumpError.Mismatch(name))

  private def stillThere(file: CheckedFile): Option[InputStream] =
    val opened = FolderFiles.open(file.path)
    try
      val same = stateOf(file.path).contains(file.state)
      if !same then opened.close()
      Option.when(same)(opened)
    catch
      case e: Throwable =>
        opened.close()
        throw e
