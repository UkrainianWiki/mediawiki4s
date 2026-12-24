package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.io.Writer
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.StandardOpenOption.{CREATE_NEW, WRITE}
import java.nio.file.{Files, Path}
import java.util.UUID

import scala.util.Using

import ua.org.wikimedia.mediawiki4s.cli.UsageError

/** A file to write, and what writes it. */
private[cli] final case class Output(file: Path, write: Writer => Unit)

private[cli] object Outputs:

  private val PartialPrefix = ".mediawiki4s-"
  private val PartialSuffix = ".part"

  /** The file that tells about the list in `out`. */
  def about(out: Path): Path = out.resolveSibling(s"${out.getFileName.toString}.about.txt")

  /** Refuses a file whose folder is not there, and a folder. */
  def check(file: Path): Unit =
    val folder = file.toAbsolutePath.getParent
    if Files.isDirectory(file) then throw UsageError(s"a folder, not a file: ${file.toString}")
    if !Files.isDirectory(folder) then throw UsageError(s"no such folder: ${folder.toString}")

  /** Writes every one of `outputs` beside its file first and only then puts them in place, so that
    * a file that was there is replaced whole or not at all.
    */
  def write(outputs: Vector[Output]): Unit =
    val partial = outputs.map(output => output -> part(output.file))
    try
      partial.foreach { (output, file) =>
        Using.resource(Files.newBufferedWriter(file, CREATE_NEW, WRITE))(output.write)
      }
      partial.foreach((output, file) =>
        Files.move(file, output.file, ATOMIC_MOVE, REPLACE_EXISTING)
      )
    finally partial.foreach((_, file) => Files.deleteIfExists(file))

  private def part(file: Path): Path =
    file.toAbsolutePath
      .resolveSibling(s"$PartialPrefix${UUID.randomUUID.toString}$PartialSuffix")
