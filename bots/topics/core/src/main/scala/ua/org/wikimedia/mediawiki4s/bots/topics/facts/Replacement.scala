package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.{Files, Path}
import java.util.UUID

/** The new contents of `file`, written to `part` beside it first and then put in its place, so that
  * a file that was there is replaced whole or not at all.
  */
private[topics] final class Replacement private (file: Path, val part: Path):

  /** Puts the part in the file's place. */
  def place(): Unit = Files.move(part, file, ATOMIC_MOVE, REPLACE_EXISTING): Unit

  /** Removes the part, when it is still there. */
  def drop(): Unit = Files.deleteIfExists(part): Unit

private[topics] object Replacement:

  private val PartialPrefix = ".mediawiki4s-"
  private val PartialSuffix = ".part"

  /** The replacement of `file`, of which nothing is written yet. */
  def of(file: Path): Replacement =
    val name = s"$PartialPrefix${UUID.randomUUID.toString}$PartialSuffix"
    Replacement(file, file.toAbsolutePath.resolveSibling(name))

  /** Replaces `file` with what `write` writes to the path it is given, and gives what that gives:
    * whatever it says of the part holds for the file, until somebody replaces that again.
    */
  def whole[A](file: Path)(write: Path => A): A =
    val replacement = of(file)
    try
      val written = write(replacement.part)
      replacement.place()
      written
    finally replacement.drop()
