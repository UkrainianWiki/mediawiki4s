package ua.org.wikimedia.mediawiki4s.pageviews

import java.nio.charset.StandardCharsets.UTF_8

import scala.annotation.tailrec

import ox.flow.Flow
import ua.org.wikimedia.mediawiki4s.dumps.Bzip2

/** The rows of one wiki in a dump file, reading only the part of the file that holds them.
  *
  * The rows are sorted by the wiki's name, so a bisection of about 20 small reads finds where the
  * wiki starts, and a read forward ends at the first row of the next wiki. `readers` ranges are
  * read at once; the blocks are decoded, cut into lines and handed to the work several at once.
  */
private[pageviews] final class WikiSlice(source: RangeSource, wiki: String, readers: Int):
  import WikiSlice.*

  private val prefix = wiki + " "

  /** Gives every line of the wiki to `use`, in the file's order, on the calling thread. */
  def foreach(use: String => Unit): Unit = foreachPart(identity)(_.foreach(use))

  /** Runs `work` on the wiki's lines of each block, several blocks at once, and on each line that
    * two blocks share, and gives its results to `use` in the file's order on the calling thread.
    */
  def foreachPart[A](work: Vector[String] => A)(use: A => Unit): Unit =
    Parallel.unwrapped(readForward(work, use))

  private def readForward[A](work: Vector[String] => A, use: A => Unit): Unit =
    val start = locate(0, source.size)
    Flow
      .fromIterator(Iterator.iterate(start)(_ + ChunkBytes).takeWhile(_ < source.size))
      .mapPar(readers)(source.read(_, ChunkBytes))
      .mapStatefulConcat(Bzip2.Cutter.start)(
        (cutter, chunk) => cutter.next(chunk),
        cutter =>
          if cutter.insideBlock then
            throw PageviewsError.Damaged(s"${source.path} ends inside a block")
          else cutter.end
      )
      .mapPar(Decoders)(block => piece(unpacked(block), work))
      // The bytes before the first line break belong to a block that was not read, except at the
      // start of the file.
      .mapStatefulConcat(Stitch(Array.emptyByteArray, whole = start == 0))(
        (stitch, piece) => stitch.next(piece, work),
        stitch => stitch.last(work)
      )
      .takeWhile(_ != Out.End)
      .runForeach {
        case Out.Item(result) => use(result)
        case Out.End          => ()
      }

  private def unpacked(block: Bzip2.Block): Array[Byte] =
    block.data.getOrElse(throw PageviewsError.Damaged(s"a block of ${source.path} does not decode"))

  /** A decoded block cut at its first and last line breaks; the lines between are its own. */
  private def piece[A](data: Array[Byte], work: Vector[String] => A): Piece[A] =
    val first = data.indexOf(LineBreak)
    val last = data.lastIndexOf(LineBreak)
    if first < 0 then Piece(data, None, Array.emptyByteArray, broken = false)
    else
      val lines =
        if last == first then Vector.empty
        else String(data, first + 1, last - first - 1, UTF_8).split('\n').toVector
      val body = lines.headOption.map { head =>
        val own = lines.filter(_.startsWith(prefix))
        Body(wikiOf(head), Option.when(own.nonEmpty)(work(own)), wikiOf(lines.last) > wiki)
      }
      Piece(data.take(first), body, data.drop(last + 1), broken = true)

  /** Joins the line that ends a block to the start of the next one. `whole` tells whether `rest` is
    * there from the line's first byte.
    */
  private final case class Stitch(rest: Array[Byte], whole: Boolean):

    def next[A](piece: Piece[A], work: Vector[String] => A): (Stitch, Vector[Out[A]]) =
      if !piece.broken then (copy(rest = if whole then rest ++ piece.head else rest), Vector.empty)
      else
        val shared = if whole then line(rest ++ piece.head, work).toVector else Vector.empty
        val own = piece.body.fold(Vector.empty[Out[A]]) { body =>
          if body.firstWiki > wiki then Vector(Out.End)
          else body.result.map(Out.Item(_)).toVector ++ Option.when(body.past)(Out.End)
        }
        (Stitch(piece.tail, whole = true), shared ++ own)

    def last[A](work: Vector[String] => A): Option[Out[A]] =
      if whole && rest.nonEmpty then line(rest, work) else None

    private def line[A](bytes: Array[Byte], work: Vector[String] => A): Option[Out[A]] =
      val text = String(bytes, UTF_8)
      if wikiOf(text) > wiki then Some(Out.End)
      else Option.when(text.startsWith(prefix))(Out.Item(work(Vector(text))))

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
    val (cutter, blocks) = Bzip2.Cutter.start.next(bytes)
    // The file's last block is given only once the file is known to end there.
    blocks.headOption.orElse(cutter.end.filter(_ => at + length >= source.size)) match
      case Some(block) =>
        val data = unpacked(block)
        val first = data.indexOf(LineBreak)
        val second = if first < 0 then first else data.indexOf(LineBreak, first + 1)
        Option.when(second > first)(wikiOf(String(data, first + 1, second - first - 1, UTF_8)))
      case None if at + length >= source.size => None
      case None if length >= LongestProbe     =>
        throw PageviewsError.Damaged(s"no block in $length bytes of ${source.path}")
      case None => wikiAt(at, length * Halves)

private[pageviews] object WikiSlice:
  /** A bisection cuts a stretch in two; a probe that finds no block doubles. */
  private val Halves = 2
  private val ChunkBytes = 2 * 1024 * 1024
  private val ProbeBytes = 512 * 1024

  /** A block holds about 900 kB of text, more when it repeats itself. Packed it is at most slightly
    * longer than 900 kB.
    */
  private val LongestProbe = 4 * 1024 * 1024
  private val Decoders = math.max(1, Runtime.getRuntime.availableProcessors / 2)
  private val LineBreak = '\n'.toByte

  private def wikiOf(line: String): String = line.takeWhile(_ != ' ')

  /** A decoded block: the end of a line it shares with the block before, the lines it holds whole,
    * and the start of a line it shares with the block after. `broken` is false for a block without
    * a line break, all of which is `head`.
    */
  private final case class Piece[A](
      head: Array[Byte],
      body: Option[Body[A]],
      tail: Array[Byte],
      broken: Boolean
  )

  /** The work's result on a block's lines of the wiki, the wiki of its first line, and whether its
    * last line is of a later wiki.
    */
  private final case class Body[A](firstWiki: String, result: Option[A], past: Boolean)

  private enum Out[+A]:
    case Item(result: A)
    case End
