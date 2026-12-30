package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.nio.file.Files
import java.nio.file.Path

import scala.jdk.CollectionConverters.*
import scala.util.Using

/** Removes the temporary folders the specs make. */
object TempFolders:

  /** Deletes `folder` and everything in it, the deepest first. */
  def delete(folder: Path): Unit =
    if Files.exists(folder) then
      Using.resource(Files.walk(folder)) { paths =>
        paths.iterator.asScala.toVector.reverse.foreach(Files.delete)
      }
