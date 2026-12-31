package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.{FilterInputStream, InputStream}
import java.nio.file.{NoSuchFileException, Path}
import java.time.LocalDate
import java.time.format.DateTimeFormatter.BASIC_ISO_DATE

import scala.annotation.tailrec
import scala.util.{Try, Using}

import ua.org.wikimedia.mediawiki4s.dumps.*

/** What a [[ItemDump.fold]] gave.
  *
  * @param entities
  *   how many items and properties were read
  * @param isWhole
  *   whether the dump was read to its end; else the file is cut short, such as one that is still
  *   being downloaded, and what is whole of it was read
  */
final case class DumpRead[+A](value: A, entities: Long, isWhole: Boolean)

/** Wikidata's dump in JSON at `file`: every item and property, each in a line, in no order of their
  * numbers (https://www.wikidata.org/wiki/Wikidata:Database_download). It is packed with bzip2 or
  * zstd or not at all, as its first bytes tell. It has no merged entities, and those of other kinds
  * are passed over.
  *
  * The file is only read, and no checksum of it is compared. One that is not there is
  * [[DumpError.NoFile]] when it is read; one that is corrupt before its end, or no such dump,
  * [[DumpError.Damaged]] with its name.
  *
  * @param date
  *   the day of which the dump is
  */
final class ItemDump(val file: Path, val date: LocalDate):

  import ItemDump.*

  /** The dump of the day in the name of `file`, `wikidata-20261221-all.json.bz2`; a name without
    * one is an `IllegalArgumentException`.
    */
  def this(file: Path) = this(file, ItemDump.dateOf(file))

  /** Folds every entity on `threads` threads, which unpack the file and read its lines, beside the
    * caller's. The entities of each part of the file are folded from a `zero` of its own with
    * `add`, and `join` puts the results together in the file's order. For a result that does not
    * depend on the cuts, joining a `zero` must change nothing.
    *
    * `zero` and `add` run on several threads at once, so they must not touch what they share; what
    * `zero` makes is one part's alone and may be changed by `add`. `join` runs on the caller's
    * thread, and may change and give back its first argument.
    *
    * The first failure in the file's order is the one thrown. When it fails or is interrupted,
    * `add` is first interrupted and waited for. Fewer threads than one are an
    * `IllegalArgumentException`.
    */
  def fold[A](threads: Int)(zero: => A)(add: (A, ItemLine) => A, join: (A, A) => A): DumpRead[A] =
    read(threads, _ => ())(zero)(add, join)

  /** The same, telling `seen` how many more bytes of the file were read, on the caller's thread. */
  private[wikidata] def read[A](threads: Int, seen: Int => Unit)(zero: => A)(
      add: (A, ItemLine) => A,
      join: (A, A) => A
  ): DumpRead[A] =
    Using.resource(ReadThreads(threads, ThreadName)): workers =>
      val parts = TextParts.ofFile(Seen(open(), seen), name, workers, ZstdText.packings)
      Using.resource(LinePieces(parts, name)): pieces =>
        val folded = WorkInOrder(
          pieces.map(piece => () => linesOf(piece)(zero)(add)),
          workers,
          HeldPerThread.toLong * threads
        )

        @tailrec
        def go(before: Option[Part[A]]): Option[Part[A]] =
          folded.next() match
            case None                                => before
            case Some(_) if before.exists(_.isAtEnd) => throw damaged(AfterEnd)
            case Some(part) => go(Some(before.fold(part)(_.and(part, join))))

        val all = go(None)
        DumpRead(
          all.fold(zero)(_.value),
          all.fold(0L)(_.entities),
          all.exists(_.isAtEnd) && !pieces.endsEarly
        )

  /** Fails as a read of the file would when it is not there or may not be read. */
  private[wikidata] def requireFile(): Unit = open().close()

  /** How failures call the file. */
  private val name: String = file.getFileName.toString

  private def open(): InputStream =
    try Interruptible(FolderFiles.open(file))
    catch case _: NoSuchFileException => throw DumpError.NoFile(file.toString)

  private[wikidata] def damaged(what: String): DumpError = TextParts.damaged(name, what)

  /** The entities of a piece added to `zero`. */
  private def linesOf[A](piece: Array[Byte])(zero: A)(add: (A, ItemLine) => A): Part[A] =
    @tailrec
    def go(from: Int, before: Part[A]): Part[A] =
      if from >= piece.length then before
      else
        if Thread.interrupted() then throw InterruptedException()
        if before.isAtEnd then throw damaged(AfterEnd)
        val end = lineEnd(piece, from)
        val after = ItemLine.of(piece, from, end) match
          case Some(line) => before.copy(add(before.value, line), before.entities + 1)
          case None       =>
            if piece.slice(from, end).sameElements(LinePieces.Closing) then
              before.copy(isAtEnd = true)
            else if ItemLine.isOther(piece, from, end) then before
            else throw damaged(NoEntity)
        go(end + 1, after)
    go(0, Part(zero, 0, isAtEnd = false))

object ItemDump:

  /** The dump of the day `date` where it lies under the folder `root` in the layout of the dumps'
    * site, `wikidatawiki/entities/20261221/wikidata-20261221-all.json.bz2`.
    */
  def in(root: Path, date: LocalDate): ItemDump =
    ItemDump(SiteLayout.in(root, SiteLayout.entities(date)), date)

  /** What came of a part of the file; `isAtEnd` when the dump's last line was in it. */
  private final case class Part[A](value: A, entities: Long, isAtEnd: Boolean):
    def and(next: Part[A], join: (A, A) => A): Part[A] =
      Part(join(value, next.value), entities + next.entities, next.isAtEnd)

  private val ThreadName = "dump-items-"

  /** How many pieces, or what came of them, are held for each thread. */
  private val HeldPerThread = 2

  private val NoEntity = "a line that is no entity"
  private val AfterEnd = "something after the end of the dump"

  /** The end of the line at `from`, by a loop that boxes no byte: it passes over the whole dump. */
  @tailrec
  private def lineEnd(text: Array[Byte], from: Int): Int =
    if from == text.length || text(from) == LinePieces.LineEnd then from
    else lineEnd(text, from + 1)

  private val Day = "[0-9]{8}".r

  private def dateOf(file: Path): LocalDate =
    Day
      .findFirstIn(file.getFileName.toString)
      .flatMap(day => Try(LocalDate.parse(day, BASIC_ISO_DATE)).toOption)
      .getOrElse(throw IllegalArgumentException(s"no day in the name of the dump $file"))

  /** `file`, which tells `seen` how much is read of it. */
  private final class Seen(file: InputStream, seen: Int => Unit) extends FilterInputStream(file):
    override def read(): Int =
      val byte = super.read()
      if byte >= 0 then seen(1)
      byte
    override def read(bytes: Array[Byte], from: Int, length: Int): Int =
      val count = super.read(bytes, from, length)
      if count > 0 then seen(count)
      count
