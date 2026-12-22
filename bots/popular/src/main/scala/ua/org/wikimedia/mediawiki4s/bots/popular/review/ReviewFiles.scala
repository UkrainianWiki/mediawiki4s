package ua.org.wikimedia.mediawiki4s.bots.popular.review

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

/** The review table on disk. */
object ReviewFiles:

  /** The decisions of the table in `file`, or why they cannot be read, naming the file. */
  def read(file: Path): Either[String, Vector[Decision]] =
    val lines =
      try Right(Files.readAllLines(file, UTF_8).asScala.toVector)
      catch case _: IOException => Left(s"${file.toString}: the review table cannot be read")
    lines.flatMap(ReviewTable.read(_, file.toString))
