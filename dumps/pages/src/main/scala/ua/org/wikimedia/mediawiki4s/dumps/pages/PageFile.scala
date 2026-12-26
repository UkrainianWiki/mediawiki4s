package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.io.InputStream
import java.nio.file.{Files, NoSuchFileException, Path}
import java.util.concurrent.{CompletableFuture, ExecutionException, Future}

import scala.annotation.tailrec
import scala.collection.mutable
import scala.util.Using
import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, Http}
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

  private val name = path.getFileName.toString

  private val all = FilePages(name, () => open(), _ => true)

  /** What stands at the top of the file; the rest is not read. */
  def head: FileHead = all.head

  def foreach(use: PageText => Unit): Long = all.foreach(use)

  def fold[A](threads: Int)(zero: => A)(add: (A, PageText) => A, join: (A, A) => A): A =
    all.fold(threads)(zero)(add, join)

  def pages(wanted: PageHead => Boolean): Pages = all.pages(wanted)

  private def open(): InputStream =
    try Files.newInputStream(path)
    catch case _: NoSuchFileException => throw DumpError.NoFile(path.toString)

/** The pages that are `wanted` of the file that `open` gives, which failures call `name`. */
private[pages] final class FilePages(
    name: String,
    open: () => InputStream,
    wanted: PageHead => Boolean
) extends Pages:

  import FilePages.*

  def head: FileHead = reading(1)((pieces, _) => PageXml.head(pieces.next(), name))

  def foreach(use: PageText => Unit): Long =
    reading(math.min(Runtime.getRuntime.availableProcessors, MostUnpacking)) { (pieces, _) =>
      pieces.next(): Unit

      @tailrec
      def go(count: Long, last: Option[PageId]): Long =
        val piece =
          try pieces.next()
          catch case damage: DumpError.Damaged => throw after(last, damage)
        if !pieces.hasNext then count
        else
          val part = folded(piece)(count) { (before, page) =>
            use(page)
            before + 1
          }
          go(whole(part, last), part.last.orElse(last))
      go(0L, None)
    }

  def fold[A](threads: Int)(zero: => A)(add: (A, PageText) => A, join: (A, A) => A): A =
    reading(threads) { (pieces, workers) =>
      pieces.next(): Unit
      val parts = Parts(pieces, workers, piece => folded(piece)(zero)(add))

      @tailrec
      def go(before: Option[A], last: Option[PageId]): Option[A] =
        parts.next() match
          case None       => before
          case Some(part) =>
            val value = whole(part, last)
            go(Some(before.fold(value)(join(_, value))), part.last.orElse(last))
      go(None, None).getOrElse(zero)
    }

  def pages(more: PageHead => Boolean): Pages =
    FilePages(name, open, head => wanted(head) && more(head))

  /** Runs `read` with the file's pieces and the threads that unpack them, which it may give work of
    * its own. They have ended, and the file is closed, before this does.
    */
  private def reading[A](threads: Int)(read: (PagePieces, PageThreads) => A): A =
    Using.resource(PageThreads(threads)) { workers =>
      Using.resource(PagePieces(open(), name, workers))(read(_, workers))
    }

  /** The wanted pages of `piece` added to `zero`. A failure of the piece is part of the result, and
    * one of the caller's functions is thrown.
    */
  private def folded[A](piece: Array[Byte])(zero: A)(add: (A, PageText) => A): Part[A] =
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

  /** The value of `part`, or its damage, `last` being the last whole page before it. */
  private def whole[A](part: Part[A], last: Option[PageId]): A =
    part.value.fold(damage => throw after(part.last.orElse(last), damage), identity)

  private def after(last: Option[PageId], damage: DumpError.Damaged): DumpError =
    last.fold(damage) { page =>
      DumpError.Damaged(s"${damage.what} (the last whole page is ${page.value})")
    }

  /** What comes of each piece with pages, in their order, `read` on the threads as soon as fewer
    * than [[HeldPerThread]] for each of them are held.
    */
  private final class Parts[A](
      pieces: PagePieces,
      workers: PageThreads,
      read: Array[Byte] => Part[A]
  ):
    private val held = mutable.Queue.empty[Future[Part[A]]]
    private val most = HeldPerThread.toLong * workers.count

    // scalafix:off DisableSyntax.var
    private var allBegun = false
    // scalafix:on DisableSyntax.var

    /** It looks for an interrupt each time, also when all is read and nothing is waited for. */
    def next(): Option[Part[A]] =
      readAhead()
      if Thread.interrupted() then throw InterruptedException()
      Option.when(held.nonEmpty) {
        try held.dequeue().get
        catch case e: ExecutionException => throw e.getCause
      }

    /** Takes pieces until enough are held, or the next result is there to be joined. */
    @tailrec
    private def readAhead(): Unit =
      if !allBegun && held.size < most && !held.headOption.exists(_.isDone) then
        begin()
        readAhead()

    /** Gives the next piece to the threads. A failure to take it stands in its place, so that those
      * of the pieces before it come first; an interrupt does not wait for them.
      */
    private def begin(): Unit =
      try
        val piece = pieces.next()
        if pieces.hasNext then held += workers.submit(() => read(piece))
        else allBegun = true
      catch
        case damage: DumpError.Damaged =>
          allBegun = true
          held += CompletableFuture.completedFuture(Part(Left(damage), None))
        case NonFatal(e) if !Http.interrupted(e) =>
          allBegun = true
          held += CompletableFuture.failedFuture(e)

  /** How many pieces, or what came of them, are held for each thread. */
  private val HeldPerThread = 2
