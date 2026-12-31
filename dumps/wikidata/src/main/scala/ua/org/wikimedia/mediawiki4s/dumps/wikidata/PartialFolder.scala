package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.nio.file.{Files, Path}
import java.util.UUID

import ua.org.wikimedia.mediawiki4s.dumps.FolderFiles

/** A new folder `.mediawiki4s-*` beside `target`, in which something is made that gets its place
  * when it is whole. [[close]] removes it with all that is still in it.
  */
private[wikidata] final class PartialFolder(target: Path) extends AutoCloseable:

  val path: Path =
    Files.createDirectories(target.getParent)
    // With the rights of any new folder: that of createTempDirectory is its owner's alone
    Files.createDirectory(target.resolveSibling(s".mediawiki4s-${UUID.randomUUID}"))

  def close(): Unit = PartialFolder.remove(path)

private object PartialFolder:

  private def remove(folder: Path): Unit =
    for path <- FolderFiles.entries(Files.list(folder)) do
      if Files.isDirectory(path) then remove(path) else Files.delete(path)
    Files.delete(folder)
