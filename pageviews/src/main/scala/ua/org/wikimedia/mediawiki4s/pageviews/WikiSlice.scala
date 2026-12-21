package ua.org.wikimedia.mediawiki4s.pageviews

import java.nio.charset.StandardCharsets.UTF_8

import scala.annotation.tailrec

import ox.channels.ChannelClosedException
import ox.flow.Flow

/** The rows of one wiki in a dump file, reading only the part of the file that holds them.
  *
  * The rows are sorted by the wiki's name, so a bisection of about 20 small reads finds where the
  * wiki starts, and a read forward ends at the first row of the next wiki. `readers` ranges are
  * read at once.
  */
final class WikiSlice(source: RangeSource, wiki: String, readers: Int):
  import WikiSlice.*

  /** Gives every line of the wiki to `use`, in the file's order, on the calling thread. */
  def foreach(use: String => Unit): Unit =
    try readForward(use)
    catch case e: ChannelClosedException.Error => throw reasonOf(e)

  private def readForward(use: String => Unit): Unit =
    val start = locate(0, source.size)
    val prefix = wiki + " "
    Flow
      .fromIterator(Iterator.iterate(start)(_ + ChunkBytes).takeWhile(_ < source.size))
      .mapPar(readers)(source.read(_, ChunkBytes))
      .mapStatefulConcat(Bzip2.Cutter.start)(
        (cutter, chunk) => cutter.next(chunk),
        cutter =>
          if cutter.insideBlock then
            throw PageviewsError.Damaged(s"${source.path} ends inside a block")
          else None
      )
      .mapPar(Decoders)(_.data)
      // The rows before the first line break belong to a block that was not read, except at the
      // start of the file.
      .mapStatefulConcat(Lines(Array.emptyByteArray, whole = start == 0))(
        (lines, data) => lines.next(data),
        lines => Option.when(lines.rest.nonEmpty)(Vector(String(lines.rest, UTF_8)))
      )
      .takeWhile(_.headOption.forall(line => wikiOf(line) <= wiki))
      .runForeach(_.foreach(line => if line.startsWith(prefix) then use(line)))

  /** The start of a stretch of at most [[ProbeBytes]] in which the wiki begins: at `low` the rows
    * are of an earlier wiki (or it is the file's start), at `high` of this wiki or a later one.
    */
  @tailrec
  private def locate(low: Long, high: Long): Long =
    if high - low <= ProbeBytes then low
    else
      val middle = low + (high - low) / Halves
      if wikiAt(middle, ProbeBytes).exists(_ < wiki) then locate(middle, high)
      else locate(low, middle)

  /** The wiki of the first whole row of the first whole block after `at`; `None` when the file ends
    * before one.
    */
  @tailrec
  private def wikiAt(at: Long, length: Int): Option[String] =
    val bytes = source.read(at, length)
    val (_, blocks) = Bzip2.Cutter.start.next(bytes)
    blocks.headOption match
      case Some(block) =>
        val (_, lines) = Lines(Array.emptyByteArray, whole = false).next(block.data)
        lines.flatMap(_.headOption).map(wikiOf)
      case None if at + length >= source.size => None
      case None if length >= LongestProbe     =>
        throw PageviewsError.Damaged(s"no block in $length bytes of ${source.path}")
      case None => wikiAt(at, length * Halves)

object WikiSlice:
  /** A bisection cuts a stretch in two; a probe that finds no block doubles. */
  private val Halves = 2
  private val ChunkBytes = 2 * 1024 * 1024
  private val ProbeBytes = 512 * 1024

  /** A block holds at most 900 kB, which compression can only make slightly longer. */
  private val LongestProbe = 4 * 1024 * 1024
  private val Decoders = math.max(1, Runtime.getRuntime.availableProcessors / 2)
  private val LineBreak = '\n'.toByte

  /** What failed in a parallel stage: ox hands it on wrapped, once for each stage after it. */
  @tailrec
  private def reasonOf(error: Throwable): Throwable = error match
    case ChannelClosedException.Error(reason) => reasonOf(reason)
    case other                                => other

  private def wikiOf(line: String): String = line.takeWhile(_ != ' ')

  /** The lines of consecutive blocks. `rest` is the start of a line that the next block ends;
    * `whole` tells whether it is there from its first byte.
    */
  private final case class Lines(rest: Array[Byte], whole: Boolean):

    def next(data: Array[Byte]): (Lines, Option[Vector[String]]) =
      data.lastIndexOf(LineBreak) match
        case -1   => (copy(rest = if whole then rest ++ data else rest), None)
        case last =>
          val text = if whole then rest ++ data.take(last) else data.take(last)
          val lines = String(text, UTF_8).split('\n').toVector
          val complete = if whole then lines else lines.drop(1)
          (Lines(data.drop(last + 1), whole = true), Option.when(complete.nonEmpty)(complete))
