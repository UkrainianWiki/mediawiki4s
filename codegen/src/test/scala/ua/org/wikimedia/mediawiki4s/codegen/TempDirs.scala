package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.file.{Files, Path}

import scala.collection.mutable.ArrayBuffer
import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

/** Temporary directories of a spec, removed together; one that cannot be removed does not stop the
  * removal of the others.
  */
final class TempDirs:
  private val dirs = ArrayBuffer.empty[Path]

  def create(prefix: String): Path =
    val dir = Files.createTempDirectory(prefix)
    dirs += dir
    dir

  def deleteAll(): Unit =
    def delete(path: Path): Unit =
      if Files.isDirectory(path) && !Files.isSymbolicLink(path) then
        Using.resource(Files.list(path))(_.iterator().asScala.toList).foreach(p => Try(delete(p)))
      Files.delete(path)
    dirs.foreach(d => Try(delete(d)))
    dirs.clear()
