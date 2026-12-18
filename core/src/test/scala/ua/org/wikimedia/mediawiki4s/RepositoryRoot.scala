package ua.org.wikimedia.mediawiki4s

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

object RepositoryRoot:

  private val BuildFile = "build.sbt"

  /** The nearest ancestor of the working folder (itself included) that holds `build.sbt`. */
  def find(): Path =
    val start = Paths.get(sys.props("user.dir")).toAbsolutePath
    Iterator
      .iterate(Option(start))(_.flatMap(dir => Option(dir.getParent)))
      .takeWhile(_.isDefined)
      .flatten
      .find(dir => Files.exists(dir.resolve(BuildFile)))
      .getOrElse(throw IllegalStateException(s"no folder with $BuildFile above $start"))
