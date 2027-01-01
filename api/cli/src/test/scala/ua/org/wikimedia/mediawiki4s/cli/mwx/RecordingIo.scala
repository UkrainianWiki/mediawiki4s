package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*

/** The streams of a run, recorded, for the specs of `cli` and of `examples`: stdin from `input`,
  * `terminal`, `width` and `stdinTerminal` as given. Safe to write from several threads.
  */
private[mediawiki4s] final class RecordingIo(
    input: Vector[String],
    val terminal: Boolean,
    val width: Int,
    override val stdinTerminal: Boolean = false
) extends Io:
  private val outLines = ConcurrentLinkedQueue[String]()
  private val errLines = ConcurrentLinkedQueue[String]()
  def out(line: String): Unit = outLines.add(line): Unit
  def err(line: String): Unit = errLines.add(line): Unit
  def stdin: Iterator[String] = input.iterator

  /** The lines of stdout. */
  def outText: Vector[String] = outLines.asScala.toVector

  /** The lines of stderr. */
  def errText: Vector[String] = errLines.asScala.toVector

  /** The lines of stderr but the library's notices. */
  def errors: Vector[String] = errText.filterNot(_.startsWith(Notices.Prefix))

  /** The library's notices on stderr. */
  def notices: Vector[String] = errText.filter(_.startsWith(Notices.Prefix))

private[mediawiki4s] object RecordingIo:

  /** No stdin, not a terminal, the default width. */
  def apply(): RecordingIo = RecordingIo(Vector.empty)

  /** Stdin from `input`, not a terminal, the default width. */
  def apply(input: Vector[String]): RecordingIo = new RecordingIo(input, false, Io.DefaultWidth)

  /** No stdin, `terminal` and `width` as given. */
  def apply(terminal: Boolean, width: Int): RecordingIo =
    new RecordingIo(Vector.empty, terminal, width)
