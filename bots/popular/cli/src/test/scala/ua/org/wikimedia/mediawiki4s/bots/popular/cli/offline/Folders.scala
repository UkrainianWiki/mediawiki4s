package ua.org.wikimedia.mediawiki4s.bots.popular.cli.offline

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

/** Folders of a check's own. */
object Folders:

  /** Gives `use` a new folder and removes it with all it holds afterwards. */
  def temporary[A](use: Path => A): A =
    val folder = Files.createTempDirectory("popular-offline")
    try use(folder)
    finally walk(folder).reverse.foreach(Files.deleteIfExists)

  /** What `folder` holds at any depth, itself first, each folder before what is in it. */
  def walk(folder: Path): Vector[Path] =
    Using.resource(Files.walk(folder))(_.iterator.asScala.toVector)

  /** The files under `folder` by their path in it, with `/` on every system. */
  def files(folder: Path): Map[String, Array[Byte]] =
    walk(folder)
      .filter(Files.isRegularFile(_))
      .map(file =>
        folder.relativize(file).iterator.asScala.mkString("/") -> Files.readAllBytes(file)
      )
      .toMap
