package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.io.BufferedReader
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.PrintStream
import java.nio.charset.StandardCharsets

import scala.jdk.CollectionConverters.*

/** Where the tool reads and writes: stdout holds only rows (and help), stderr everything else. Only
  * this port and `Main` print.
  */
trait Io:

  /** A line on stdout. */
  def out(line: String): Unit

  /** A line on stderr. */
  def err(line: String): Unit

  /** The lines of stdin. */
  def stdin: Iterator[String]

  /** Whether the process runs in a terminal. */
  def terminal: Boolean

  /** The width the text is laid out to. */
  def width: Int

object Io:

  /** The width when `COLUMNS` does not give one. */
  val DefaultWidth: Int = 100

  private val ColumnsVariable = "COLUMNS"

  /** The process's streams, in UTF-8 whatever the locale, the width from `COLUMNS`. */
  def system(env: Map[String, String]): Io =
    val outStream = PrintStream(FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8)
    val errStream = PrintStream(FileOutputStream(FileDescriptor.err), true, StandardCharsets.UTF_8)
    val console = Option(System.console())
    val columns = width(env)
    new Io:
      def out(line: String): Unit = outStream.println(line) // scalafix:ok DisableSyntax.println
      def err(line: String): Unit = errStream.println(line) // scalafix:ok DisableSyntax.println
      lazy val stdin: Iterator[String] =
        BufferedReader(InputStreamReader(System.in, StandardCharsets.UTF_8))
          .lines()
          .iterator()
          .asScala
      def terminal: Boolean = console.isDefined
      def width: Int = columns

  /** The width `COLUMNS` gives, a positive whole number, else [[DefaultWidth]]. */
  def width(env: Map[String, String]): Int =
    env.get(ColumnsVariable).flatMap(_.strip.toIntOption).filter(_ > 0).getOrElse(DefaultWidth)
