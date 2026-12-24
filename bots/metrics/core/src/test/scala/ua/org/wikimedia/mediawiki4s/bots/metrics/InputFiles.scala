package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

/** The files a spec writes for a reader to read. */
trait InputFiles:

  def folder(): Path = Files.createTempDirectory("metrics")

  def write(file: Path, lines: Seq[String]): Path =
    Files.writeString(file, lines.map(_ + "\n").mkString, UTF_8)
