package ua.org.wikimedia.mediawiki4s.wikitext.tools

import java.util.Locale

import scala.util.hashing.MurmurHash3

import ua.org.wikimedia.mediawiki4s.dumps.pages.{PageFile, PageHead, PageText}
import ua.org.wikimedia.mediawiki4s.wikitext.{Fault, FaultKind, Span, Wikitext}

/** A kind of faults, with the markup that is meant as its `detail`. */
final case class FaultName(kind: String, detail: String)

/** How many `pages` have such a fault, and how many `faults` these are. */
final case class FaultCount(pages: Long, faults: Long):
  def +(other: FaultCount): FaultCount =
    FaultCount(pages + other.pages, faults + other.faults)

/** A fault that was drawn to be read by a person, with the text of its page. */
final case class DrawnFault(
    name: FaultName,
    page: Long,
    title: String,
    span: Span,
    related: Vector[Span],
    source: String,
    draw: Int
):

  /** The fault with what stands around it. It has the text of a page, so it never goes into the
    * repository.
    */
  def toJson: ujson.Obj =
    val from = math.max(0, span.start - DrawnFault.Around)
    val until = math.min(source.length, span.end + DrawnFault.Around)
    ujson.Obj(
      "kind" -> name.kind,
      "detail" -> name.detail,
      "id" -> page.toDouble,
      "title" -> title,
      "at" -> span.start,
      "before" -> source.substring(from, span.start),
      "fault" -> span.in(source),
      "after" -> source.substring(span.end, until),
      "related" -> related.map(one => ujson.Arr(one.start, one.in(source)))
    )

object DrawnFault:

  /** So many characters before and after a fault mostly tell what was meant. */
  private val Around = 400

/** What a count found.
  *
  * @param pages
  *   how many pages were read
  * @param broken
  *   how many of them have a fault
  * @param counts
  *   each kind that is there, in order
  * @param kinds
  *   the same by the kinds alone: a page may have a kind with several details
  * @param sample
  *   the faults that were drawn of each kind
  */
final case class FaultsFound(
    pages: Long,
    broken: Long,
    counts: Vector[(FaultName, FaultCount)],
    kinds: Vector[(String, FaultCount)],
    sample: Vector[DrawnFault]
):

  /** As a TSV file, under a comment with the numbers; a line without a detail has the whole kind.
    */
  def lines(wiki: String): Vector[String] =
    val whole = kinds.map((kind, count) => FaultName(kind, "") -> count)
    val rows = (whole ++ counts.filter((name, _) => name.detail.nonEmpty)).sortBy((name, _) =>
      (name.kind, name.detail)
    )
    Vector(
      s"# wiki=$wiki pages=${pages.toString} broken=${broken.toString}",
      "kind\tdetail\tpages\tfaults"
    ) ++ rows.map: (name, count) =>
      Vector(name.kind, name.detail, count.pages.toString, count.faults.toString).mkString("\t")

/** Counts what is broken in the articles of a wiki (`Document.faults`), over files of its dumps, on
  * `threads` threads, and draws up to `drawn` faults of each kind by `seed`, the same for the same
  * pages. Of the articles it takes those whose ids `every` divides.
  */
final class CountFaults(wiki: CountedWiki, threads: Int, every: Int, drawn: Int, seed: Int):

  import CountFaults.*

  def of(files: Vector[PageFile]): FaultsFound =
    val none = Part(0, 0, Map.empty, Map.empty, Map.empty)
    val read = files
      .map(_.pages(isTaken).fold(threads)(none)(add, join))
      .foldLeft(none)(join)
    FaultsFound(
      read.pages,
      read.broken,
      read.counts.toVector.sortBy((name, _) => (name.kind, name.detail)),
      read.kinds.toVector.sortBy((kind, _) => kind),
      read.sample.toVector.sortBy((kind, _) => kind).flatMap((_, faults) => faults)
    )

  private def isTaken(head: PageHead): Boolean =
    head.redirect.isEmpty && wiki.counted(head.namespace) && head.id.value % every == 0

  private def add(part: Part, page: PageText): Part =
    val faults = Wikitext.parse(page.text, wiki.syntax).faults
    if faults.isEmpty then part.copy(pages = part.pages + 1)
    else
      val found = faults.map: fault =>
        DrawnFault(
          nameOf(fault, page.text),
          page.id.value,
          page.title.value,
          fault.span,
          fault.related,
          page.text,
          MurmurHash3.productHash((page.id.value, fault.span.start, fault.kind.ordinal), seed)
        )
      join(
        part,
        Part(1, 1, countsBy(found)(_.name), countsBy(found)(_.name.kind), best(found))
      )

  private def countsBy[A](found: Vector[DrawnFault])(key: DrawnFault => A): Map[A, FaultCount] =
    found.groupMapReduce(key)(_ => 1L)(_ + _).view.mapValues(FaultCount(1, _)).toMap

  private def join(one: Part, other: Part): Part = Part(
    one.pages + other.pages,
    one.broken + other.broken,
    joined(one.counts, other.counts)(_ + _),
    joined(one.kinds, other.kinds)(_ + _),
    joined(one.sample, other.sample)((these, those) => best(these ++ those).values.flatten.toVector)
  )

  private def joined[A, B](one: Map[A, B], other: Map[A, B])(add: (B, B) => B): Map[A, B] =
    other.foldLeft(one):
      case (done, (key, value)) =>
        done.updated(key, done.get(key).fold(value)(add(_, value)))

  /** Of each kind those with the lowest numbers, which the seed gives: a fair draw that does not
    * depend on how the pages are parted.
    */
  private def best(found: Vector[DrawnFault]): Map[String, Vector[DrawnFault]] =
    found
      .groupBy(_.name.kind)
      .view
      .mapValues(_.sortBy(one => (one.draw, one.page, one.span.start)).take(drawn))
      .toMap

object CountFaults:

  private final case class Part(
      pages: Long,
      broken: Long,
      counts: Map[FaultName, FaultCount],
      kinds: Map[String, FaultCount],
      sample: Map[String, Vector[DrawnFault]]
  )

  /** How a fault of `source` is called in the count: only the markup, and no word of the page. The
    * ends are four kinds here, since each has mistakes of its own.
    */
  private def nameOf(fault: Fault, source: String): FaultName = fault.kind match
    case FaultKind.UnclosedTag(name)           => FaultName("UnclosedTag", s"<$name>")
    case FaultKind.DoubledParameter(_, isSame) =>
      FaultName("DoubledParameter", if isSame then "same value" else "other value")
    case FaultKind.StrayEnd => nameOfEnd(fault.span.in(source))
    case kind               => FaultName(kind.toString, "")

  private def nameOfEnd(written: String): FaultName =
    if written.startsWith("</") then
      FaultName("StrayEnd of a tag", written.toLowerCase(Locale.ROOT).filterNot(_.isWhitespace))
    else if written.startsWith("-") then FaultName(s"StrayEnd $written", "")
    else FaultName(s"StrayEnd ${written.take("}}".length)}", "")
