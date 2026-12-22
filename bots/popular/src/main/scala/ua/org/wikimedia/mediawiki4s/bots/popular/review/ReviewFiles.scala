package ua.org.wikimedia.mediawiki4s.bots.popular.review

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, StandardCopyOption}

import scala.jdk.CollectionConverters.*

/** The review table on disk. */
object ReviewFiles:

  /** The decisions of the table in `file`, or why they cannot be read, naming the file. */
  def read(file: Path): Either[String, Vector[Decision]] =
    val lines =
      try Right(Files.readAllLines(file, UTF_8).asScala.toVector)
      catch case _: IOException => Left(s"${file.toString}: the review table cannot be read")
    lines.flatMap(ReviewTable.read(_, file.toString))

  /** Writes the table from its parts beside `file` and moves it in, so a write that fails leaves
    * the table as it was: the person's own decisions may be in it.
    */
  def write(file: Path, parts: Iterator[String]): Unit =
    val folder = file.toAbsolutePath.getParent
    val part = Files.createTempFile(folder, file.getFileName.toString, ".part")
    try
      val out = Files.newBufferedWriter(part, UTF_8)
      try parts.foreach(out.write)
      finally out.close()
      Files.move(
        part,
        file,
        StandardCopyOption.REPLACE_EXISTING,
        StandardCopyOption.ATOMIC_MOVE
      ): Unit
    finally Files.deleteIfExists(part): Unit
