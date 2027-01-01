package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.io.InputStream
import java.nio.file.{Files, NoSuchFileException, Path}

import scala.annotation.tailrec
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.dumps.*
import ua.org.wikimedia.mediawiki4s.id.PageId

/** The pages in the file at `path`: XML as MediaWiki exports it, with one revision for each page,
  * packed with bzip2 or not, whatever its name (its first bytes tell). Wikimedia's content files
  * (`mediawiki_content_current`) and `pages-articles` dumps are such files.
  *
  * A file with older revisions too, or one of stubs, which has no texts, is `DumpError.Damaged`,
  * which says what the file seems to be, and so is one with over 64 MB of XML before the end of a
  * page, which is taken for one of these. One that is not there is `DumpError.NoFile`, when it is
  * read and not before. A failure to read it stays the `IOException` it is. No checksum is
  * compared: a file that was damaged in a way that still reads is not noticed.
  */
final class PageFile(path: Path) extends Pages:

  private val all =
    FilePages(Vector(OpenedFile(path.getFileName.toString, () => open())), _ => true)

  /** What stands at the top of the file; the rest is not read. */
  def head: FileHead = all.head

  def foreach(use: PageText => Unit): Long = all.foreach(use)

  def fold[A](threads: Int)(zero: => A)(add: (A, PageText) => A, join: (A, A) => A): A =
    all.fold(threads)(zero)(add, join)

  def pages(wanted: PageHead => Boolean): Pages = all.pages(wanted)

  private def open(): InputStream =
    try Files.newInputStream(path)
    catch case _: NoSuchFileException => throw DumpError.NoFile(path.toString)

/** A file of pages, read from its start each time. */
private[pages] trait PagesSource:

  /** How failures call it. */
  def name: String

  /** What `use` makes of the whole file, which it reads to its end unless it fails; `workers` are
    * the threads of the read.
    */
  def read[A](workers: ReadThreads)(use: InputStream => A): A

  /** What `use` makes of the start of the file. */
  def top[A](workers: ReadThreads)(use: InputStream => A): A = read(workers)(use)

/** A file that `open` opens, closed when it was read. */
private[pages] final class OpenedFile(val name: String, open: () => InputStream)
    extends PagesSource:

  def read[A](workers: ReadThreads)(use: InputStream => A): A =
    Using.resource(Interruptible(open()))(use)

/** The pages that are `wanted` of `files`, in their order; no more than one is open at a time. */
private[pages] final class FilePages(files: Vector[PagesSource], wanted: PageHead => Boolean)
    extends Pages:

  import FilePages.*

  /** What stands at the top of the first file. */
  def head: FileHead =
    val first = files.head
    Using.resource(ReadThreads(1, Pages.ThreadName)) { workers =>
      first.top(workers) { in =>
        Using.resource(PagePieces(in, first.name, workers)) { pieces =>
          PageXml.head(pieces.next(), first.name)
        }
      }
    }

  def foreach(use: PageText => Unit): Long =
    reading(math.min(Runtime.getRuntime.availableProcessors, MostUnpacking))(0L) {
      (before, name, pieces, _) =>
        @tailrec
        def go(count: Long, last: Option[PageId]): Long =
          val piece =
            try pieces.next()
            catch case damage: DumpError.Damaged => throw after(last, damage)
          if !pieces.hasNext then count
          else
            val part = folded(piece, name)(count) { (before, page) =>
              use(page)
              before + 1
            }
            go(whole(part, last), part.last.orElse(last))
        go(before, None)
    }

  def fold[A](threads: Int)(zero: => A)(add: (A, PageText) => A, join: (A, A) => A): A =
    val joined = reading(threads)(Option.empty[A]) { (before, name, pieces, workers) =>
      val work = piecesWithPages(pieces).map {
        case Right(piece) => () => folded(piece, name)(zero)(add)
        case Left(damage) => () => Part(Left(damage), None)
      }
      val parts = WorkInOrder(work, workers, HeldPerThread.toLong * workers.count)

      @tailrec
      def go(before: Option[A], last: Option[PageId]): Option[A] =
        parts.next() match
          case None       => before
          case Some(part) =>
            val value = whole(part, last)
            go(Some(before.fold(value)(join(_, value))), part.last.orElse(last))
      go(before, None)
    }
    joined.getOrElse(zero)

  def pages(more: PageHead => Boolean): Pages =
    FilePages(files, head => wanted(head) && more(head))

  /** Goes from `start` through the files: `read` is given what came of those before, the file's
    * name, its pieces after the first, and the threads that unpack them, which it may give work of
    * its own. They are the same for all files, and have ended before this does.
    */
  private def reading[A](threads: Int)(start: A)(
      read: (A, String, PagePieces, ReadThreads) => A
  ): A =
    Using.resource(ReadThreads(threads, Pages.ThreadName)) { workers =>
      files.foldLeft(start) { (before, file) =>
        file.read(workers) { in =>
          Using.resource(PagePieces(in, file.name, workers)) { pieces =>
            pieces.next(): Unit
            read(before, file.name, pieces, workers)
          }
        }
      }
    }

  /** The wanted pages of `piece` added to `zero`. A failure of the piece is part of the result, and
    * one of the caller's functions is thrown.
    */
  private def folded[A](piece: Array[Byte], name: String)(zero: A)(
      add: (A, PageText) => A
  ): Part[A] =
    // The filter runs inside the reader, whose failures must be told from its own.
    // scalafix:off DisableSyntax.var
    var ofFilter = Option.empty[Throwable]
    // scalafix:on DisableSyntax.var
    val pages = PageXml.pages(
      piece,
      name,
      head =>
        try wanted(head)
        catch
          case e: Throwable =>
            ofFilter = Some(e)
            throw e
    )
    def next(): Either[DumpError.Damaged, Option[PageText]] =
      try Right(pages.nextOption())
      catch case damage: DumpError.Damaged if ofFilter.isEmpty => Left(damage)

    @tailrec
    def go(before: A): Part[A] =
      if Thread.interrupted() then throw InterruptedException()
      next() match
        case Left(damage)      => Part(Left(damage), pages.lastWhole)
        case Right(None)       => Part(Right(before), pages.lastWhole)
        case Right(Some(page)) => go(add(before, page))
    go(zero)

private object FilePages:

  /** The most threads that unpack for `foreach`, whose caller reads the pages: more would wait. */
  private val MostUnpacking = 4

  /** What came of a piece, and the last page that was whole in it, wanted or not. */
  private final case class Part[A](value: Either[DumpError.Damaged, A], last: Option[PageId])

  /** The value of `part`, or its damage, `last` being the last whole page of the file before it. */
  private def whole[A](part: Part[A], last: Option[PageId]): A =
    part.value.fold(damage => throw after(part.last.orElse(last), damage), identity)

  private def after(last: Option[PageId], damage: DumpError.Damaged): DumpError =
    last.fold(damage) { page =>
      DumpError.Damaged(s"${damage.what} (the last whole page is ${page.value})")
    }

  /** The pieces that are left but the last, which has no pages. Damage that ends them is given
    * again and again, as [[PagePieces]] does.
    */
  private def piecesWithPages(
      pieces: PagePieces
  ): Iterator[Either[DumpError.Damaged, Array[Byte]]] =
    def next(): Either[DumpError.Damaged, Array[Byte]] =
      try Right(pieces.next())
      catch case damage: DumpError.Damaged => Left(damage)
    Iterator.continually(next()).takeWhile(_ => pieces.hasNext)

  /** How many pieces, or what came of them, are held for each thread. */
  private val HeldPerThread = 2
