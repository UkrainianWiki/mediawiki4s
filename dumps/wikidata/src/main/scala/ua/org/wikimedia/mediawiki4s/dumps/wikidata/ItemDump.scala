package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.{FilterInputStream, InputStream}
import java.nio.file.{NoSuchFileException, Path}
import java.time.LocalDate
import java.time.format.DateTimeFormatter.BASIC_ISO_DATE

import scala.annotation.tailrec
import scala.util.control.NonFatal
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
          pieces.map(piece => () => linesOf(piece, 0, piece.length)(zero)(add)),
          workers,
          HeldPerThread.toLong * threads
        )

        @tailrec
        def go(before: Option[Part[A]]): Option[Part[A]] =
          val lines = before.fold(0L)(_.lines)
          located(lines)(folded.next()) match
            case None                                => before
            case Some(_) if before.exists(_.isAtEnd) => throw damagedAt(AfterEnd, lines + 1)
            case Some(part) => go(Some(before.fold(part)(_.and(part, join))))

        val all = go(None)
        DumpRead(
          all.fold(zero)(_.value),
          all.fold(0L)(_.entities),
          all.exists(_.isAtEnd) && !pieces.endsEarly
        )

  /** The text of the dump in blocks of `blockSize` bytes, each packed on `threads` threads and
    * given to `add` in the file's order, with what is in it, on the caller's thread, which also
    * gives `told` now and then, and at the end, how many bytes of the file were read. Names are
    * hashed by `hash`. It gives whether the closing bracket of the dump was read, which the packed
    * file tells too: a file that is cut behind it lacks nothing. It fails as [[fold]].
    */
  private[wikidata] def pack(threads: Int, blockSize: Int, hash: String => Long)(
      add: BlockEntities => Unit,
      told: Long => Unit
  ): Boolean =
    reading(threads, told): (in, workers) =>
      val parts = TextParts.ofFile(in, name, workers, ZstdText.packings)
      Using.resource(LineBlocks(parts, blockSize, name)): blocks =>
        val work = blocks.zipWithIndex.map: (text, number) =>
          () => found(text, number == 0, hash)(BlockFrame.packed(text))
        inOrder(work, workers)(add)

  /** The same of a file that has such blocks already, which stay as they are: each must be a frame
    * that tells its length, with whole lines. A file of others is [[DumpError.Damaged]], and so is
    * one that is cut short.
    */
  private[wikidata] def blocks(threads: Int, hash: String => Long)(
      add: BlockEntities => Unit,
      told: Long => Unit
  ): Boolean =
    reading(threads, told): (in, workers) =>
      Using.resource(DumpFrames(in, name)): frames =>
        if !frames.hasNext then throw damaged(LinePieces.NoDump)
        val work = frames.zipWithIndex.map: (frame, number) =>
          val isLast = !frames.hasNext
          () =>
            val text = BlockFrame
              .unpacked(frame)
              .getOrElse(throw damaged(s"the block $number does not unpack"))
            if !isLast && !text.lastOption.contains(LinePieces.LineEnd) then
              throw damaged(DumpFrames.NotBlocks)
            // One that was cut may end in its opening
            val begins = text.startsWith(LinePieces.Opening) ||
              (isLast && LinePieces.Opening.startsWith(text))
            if number == 0 && !begins then throw damaged(LinePieces.NoDump)
            found(text, number == 0, hash)(frame)
        inOrder(work, workers)(add)

  /** What `read` gives of the file and of `threads` threads for it, while `told` is given now and
    * then, and at the end, how many bytes of the file were read.
    */
  private def reading[A](threads: Int, told: Long => Unit)(
      read: (InputStream, ReadThreads) => A
  ): A =
    val progress = BytesRead(told)
    val result = Using.resource(ReadThreads(threads, ThreadName)): workers =>
      read(Seen(open(), progress.seen), workers)
    progress.tell()
    result

  /** Gives `add` the blocks that the threads make, in their order, and tells whether the end of the
    * dump was in the last one.
    */
  private def inOrder(work: Iterator[() => BlockEntities], workers: ReadThreads)(
      add: BlockEntities => Unit
  ): Boolean =
    val made = WorkInOrder(work, workers, HeldPerThread.toLong * workers.count)

    @tailrec
    def go(lines: Long, isAtEnd: Boolean): Boolean =
      located(lines)(made.next()) match
        case None               => isAtEnd
        case Some(_) if isAtEnd => throw damagedAt(AfterEnd, lines + 1)
        case Some(block)        =>
          add(block)
          go(lines + block.lines, block.isLast)
    go(0, isAtEnd = false)

  /** What `next` gives; a [[DamagedLine]] is told with its place behind `before` lines. */
  private def located[A](before: Long)(next: => A): A =
    try next
    catch case line: DamagedLine => throw damagedAt(line.what, before + line.line)

  /** The failure of a line, of which those after the opening bracket are counted: that is a line of
    * its own.
    */
  private def damagedAt(what: String, line: Long): DumpError = damaged(s"$what, line ${line + 1}")

  /** What is in the block `text`, whose frame is `packed`. */
  private def found(text: Array[Byte], isFirst: Boolean, hash: String => Long)(
      packed: => Array[Byte]
  ): BlockEntities =
    val found = BlockEntities.Found(hash)
    val from = if isFirst then LinePieces.Opening.length.min(text.length) else 0
    // Only the last block may have a line without its end, which is the closing bracket or was cut
    val until = (text.lastIndexOf(LinePieces.LineEnd) + 1).max(from)
    val lines = linesOf(text, from, until)(found): (all, line) =>
      try all.add(line)
      catch case NonFatal(_) => throw DamagedLine(NoJson)
      all
    val closes = text.drop(until).sameElements(LinePieces.Closing)
    if closes && lines.isAtEnd then throw DamagedLine(AfterEnd, lines.lines + 1)
    val count = lines.lines + (if closes then 1 else 0)
    found.ended(text, packed, count, closes || lines.isAtEnd)

  /** Fails as a read of the file would when it is not there or may not be read. */
  private[wikidata] def requireFile(): Unit = open().close()

  /** How failures call the file. */
  private val name: String = file.getFileName.toString

  private def open(): InputStream =
    try Interruptible(FolderFiles.open(file))
    catch case _: NoSuchFileException => throw DumpError.NoFile(file.toString)

  private def damaged(what: String): DumpError = TextParts.damaged(name, what)

  /** The entities of the lines of `piece` between `start` and `until` added to `zero`. A line that
    * is wrong is a [[DamagedLine]] with its number among them, also when `add` tells it.
    */
  private def linesOf[A](piece: Array[Byte], start: Int, until: Int)(zero: A)(
      add: (A, ItemLine) => A
  ): Part[A] =
    @tailrec
    def go(from: Int, before: Part[A]): Part[A] =
      if from >= until then before
      else
        if Thread.interrupted() then throw InterruptedException()
        val number = before.lines + 1
        if before.isAtEnd then throw DamagedLine(AfterEnd, number)
        val end = Lines.endOf(piece, from, until)
        val after = ItemLine.of(piece, from, end) match
          case Some(line) =>
            val value =
              try add(before.value, line)
              catch case wrong: DamagedLine => throw DamagedLine(wrong.what, number)
            Part(value, before.entities + 1, number, isAtEnd = false)
          case None =>
            if piece.slice(from, end).sameElements(LinePieces.Closing) then
              before.copy(lines = number, isAtEnd = true)
            else if ItemLine.isOther(piece, from, end) then before.copy(lines = number)
            else throw DamagedLine(NoEntity, number)
        go(end + 1, after)
    go(start, Part(zero, 0, 0, isAtEnd = false))

object ItemDump:

  /** The dump of the day `date` where it lies under the folder `root` in the layout of the dumps'
    * site, `wikidatawiki/entities/20261221/wikidata-20261221-all.json.bz2`.
    */
  def in(root: Path, date: LocalDate): ItemDump =
    ItemDump(SiteLayout.in(root, SiteLayout.entities(date)), date)

  /** What came of a part of the file that has so many lines; `isAtEnd` when the dump's last one was
    * in it.
    */
  private final case class Part[A](value: A, entities: Long, lines: Long, isAtEnd: Boolean):
    def and(next: Part[A], join: (A, A) => A): Part[A] =
      Part(join(value, next.value), entities + next.entities, lines + next.lines, next.isAtEnd)

  private val ThreadName = "dump-items-"

  /** How many pieces, or what came of them, are held for each thread. */
  private val HeldPerThread = 2

  private[wikidata] val NoJson = "an entity that is not in JSON"
  private val NoEntity = "a line that is no entity"
  private val AfterEnd = "something after the end of the dump"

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

/** Counts the bytes of a file that are read, and gives them to `told` now and then. One thread uses
  * it.
  */
private[wikidata] final class BytesRead(told: Long => Unit):

  import BytesRead.Step

  // scalafix:off DisableSyntax.var
  private var bytes = 0L
  private var next = Step
  // scalafix:on DisableSyntax.var

  def seen(more: Int): Unit =
    bytes += more
    if bytes >= next then
      next = bytes + Step
      tell()

  def tell(): Unit = told(bytes)

private object BytesRead:

  /** How many bytes are read before it is told again. */
  private val Step = 1L << 28
