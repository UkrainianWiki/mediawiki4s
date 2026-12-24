package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.{Files, Path}

/** Writes the report's files into its folder. */
object ReportFiles:

  private val PartSuffix = ".part"

  /** Writes each text under `folder` at its name (`local/people.tsv`), making the folders. All are
    * written beside their places first, and then moved there one by one, so a file is the old one
    * or the new one, never a part. When one cannot be written beside, or a folder is in a file's
    * place, none is replaced; a move that fails leaves those moved before it new and the others
    * old. Each failure is an `IOException`.
    */
  def write(folder: Path, files: Map[String, String]): Unit =
    val planned = files.toVector.map { (name, text) =>
      val target = folder.resolve(name)
      (target, target.resolveSibling(s".${target.getFileName.toString}$PartSuffix"), text)
    }
    if planned.exists((target, _, _) => Files.isDirectory(target)) then
      throw IOException("a folder is where a file of the report belongs")
    try
      for (target, part, text) <- planned do
        Files.createDirectories(target.getParent): Unit
        Files.writeString(part, text, UTF_8): Unit
      for (target, part, _) <- planned do
        Files.move(part, target, ATOMIC_MOVE, REPLACE_EXISTING): Unit
    finally for (_, part, _) <- planned if Files.exists(part) do Files.delete(part)
