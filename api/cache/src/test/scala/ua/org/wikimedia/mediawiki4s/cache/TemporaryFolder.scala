package ua.org.wikimedia.mediawiki4s.cache

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

/** A folder that is there only while it is used. */
object TemporaryFolder:
  def use[A](test: Path => A): A =
    val folder = Files.createTempDirectory("mediawiki4s-cache")
    try test(folder)
    finally
      files(folder).foreach(Files.delete)
      Files.delete(folder)

  def files(folder: Path): Vector[Path] =
    Using.resource(Files.list(folder))(_.iterator.asScala.toVector)
