package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.time.LocalDate

/** One run of a wiki's content files, from [[PageDumps]], read as one: its files in the order of
  * page ids, one after another, on the same threads. A file is asked for when its turn comes, and
  * then, by the source, downloaded whole before its first page, read as it streams, or read where
  * it lies. No more than one is open at a time.
  *
  * Besides what [[Pages]] says, a read may fail with `DumpError.NoFile` when a file is no longer
  * there, `DumpError.Http` when the site refuses it, and `DumpError.Mismatch` when it is not the
  * one listed. Of a file that streams, that is told only after all its pages were given, and a
  * connection that breaks off is `DumpError.Damaged`, as a file cut short is, with the failure
  * named; the site may cut one whose pages are taken too slowly.
  *
  * While a run streams, the functions given to `foreach`, `fold` and `pages` may ask neither it nor
  * its [[PageDumps]] for anything, which is an `IllegalStateException`: take what they need, such
  * as [[head]] for its `titleCodec`, before the read.
  *
  * @param wiki
  *   as it was asked for, `{language}.{project}`
  * @param date
  *   the day the run is named by
  * @param files
  *   the run's files, with their sizes
  */
final class PageRun private[pages] (
    val wiki: String,
    val date: LocalDate,
    val files: Vector[ContentFile],
    sources: Vector[PagesSource]
) extends Pages:

  private val all = FilePages(sources, _ => true)

  /** What stands at the top of the first file. Where files are kept, that file is downloaded whole;
    * of one that streams only the start is read, by a request of its own each time.
    */
  def head: FileHead = all.head

  def foreach(use: PageText => Unit): Long = all.foreach(use)

  def fold[A](threads: Int)(zero: => A)(add: (A, PageText) => A, join: (A, A) => A): A =
    all.fold(threads)(zero)(add, join)

  def pages(wanted: PageHead => Boolean): Pages = all.pages(wanted)
