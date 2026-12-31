package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.{FileAlreadyExistsException, FileSystemException, Files, Path}
import java.util.UUID

import ua.org.wikimedia.mediawiki4s.dumps.FolderFiles

/** A new folder `.mediawiki4s-*` beside `target`, in which something is made that gets its place
  * when it is whole. [[close]] removes it with all that is still in it; links are not followed.
  */
private[wikidata] final class PartialFolder(target: Path) extends AutoCloseable:

  val path: Path =
    Files.createDirectories(target.getParent)
    // With the rights of any new folder: that of createTempDirectory is its owner's alone
    Files.createDirectory(target.resolveSibling(s".mediawiki4s-${UUID.randomUUID}"))

  def close(): Unit = PartialFolder.remove(path)

private[wikidata] object PartialFolder:

  /** Gives `file` the name `target` too, on the same disk, unless something has it by then: that is
    * a `FileAlreadyExistsException`. Where files cannot have two names it is moved, and what comes
    * there in the moment between the look and the move is lost.
    */
  def place(file: Path, target: Path): Unit =
    try Files.createLink(target, file): Unit
    catch
      case there: FileAlreadyExistsException                        => throw there
      case _: (UnsupportedOperationException | FileSystemException) =>
        if Files.exists(target, NOFOLLOW_LINKS) then
          throw FileAlreadyExistsException(target.toString)
        Files.move(file, target, ATOMIC_MOVE): Unit

  private def remove(folder: Path): Unit =
    for path <- FolderFiles.entries(Files.list(folder)) do
      if Files.isDirectory(path, NOFOLLOW_LINKS) then remove(path) else Files.delete(path)
    Files.delete(folder)
