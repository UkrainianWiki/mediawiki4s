package ua.org.wikimedia.mediawiki4s.bots.topics.book

import ua.org.wikimedia.mediawiki4s.bots.topics.Titles
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** The lines of `marks.tsv`, and the `link` lines of a topic's file. */
private[book] object MarkLines:

  private val LinkUsage = "link, follow, stop or discuss, parent, child, reason"

  def mark(wiki: WikiFile, line: Line): Either[ReadError, Mark] =
    line.word match
      case Word.Lock   => lock(wiki, line)
      case Word.Link   => link(wiki, line)
      case Word.Share  => share(wiki, line)
      case Word.Nested => nested(wiki, line)
      case Word.Avoid  => avoid(line)
      case other       => Left(line.error(s"unknown word $other"))

  /** The mark of `text`, which is one line and of no file: its error has no line's number. */
  def alone(wiki: WikiFile, text: String): Either[ReadError, Mark] =
    def error(message: String): ReadError =
      BookFiles.error(BookReader.MarksName, None, message)
    // The file's CRs are dropped too.
    Line.all(BookReader.MarksName, text.replace("\r", "")) match
      case Vector()     => Left(error("the line says nothing"))
      case Vector(line) => mark(wiki, line).left.map(found => error(found.message))
      case _            => Left(error("more than one line"))

  def link(wiki: WikiFile, line: Line): Either[ReadError, Mark.OfLink] =
    line.cells match
      case Vector(_, way, from, to, why) =>
        val asks = way == Word.Discuss
        for
          direction <- if asks then Right(None) else line.direction(way).map(Some(_))
          parent <- line.category(wiki, from)
          child <- line.category(wiki, to)
          _ <- Either.cond(
            parent != child,
            (),
            line.error(s"a link from ${Titles.spaced(parent)} to itself")
          )
          reason <- if asks then line.question(why) else line.reason(why)
        yield direction match
          case Some(says) => new Mark.Link(says, parent, child, reason)
          case None       => new Mark.Discuss(parent, child, reason)
      case _ => Left(line.wrongCells(LinkUsage))

  private def lock(wiki: WikiFile, line: Line): Either[ReadError, Mark] =
    line.cells match
      case Vector(_, locked, why) =>
        for
          category <- line.category(wiki, locked)
          reason <- line.reason(why)
        yield Mark.Lock(category, reason)
      case _ => Left(line.wrongCells("lock, category, reason"))

  private def share(wiki: WikiFile, line: Line): Either[ReadError, Mark] =
    line.cells match
      case Vector(_, first, second, most, why) =>
        for
          a <- line.category(wiki, first)
          b <- line.category(wiki, second)
          _ <- Either.cond(a != b, (), line.error(s"${Titles.spaced(a)} is shared with itself"))
          ceiling <- line.percent(most)
          reason <- line.reason(why)
        yield Mark.Share(a, b, ceiling, reason)
      case _ => Left(line.wrongCells("share, category, category, percentage, reason"))

  private def nested(wiki: WikiFile, line: Line): Either[ReadError, Mark] =
    line.cells match
      case Vector(_, lies, holds, why) =>
        for
          inner <- line.category(wiki, lies)
          outer <- line.category(wiki, holds)
          _ <- Either.cond(
            inner != outer,
            (),
            line.error(s"${Titles.spaced(inner)} is nested in itself")
          )
          reason <- line.reason(why)
        yield Mark.Nested(inner, outer, reason)
      case _ => Left(line.wrongCells("nested, inner category, outer category, reason"))

  private def avoid(line: Line): Either[ReadError, Mark] =
    line.cells match
      case Vector(_, avoided, why) =>
        for
          property <- line.property(avoided)
          reason <- line.reason(why)
        yield Mark.Avoid(property.text, reason)
      case _ => Left(line.wrongCells("avoid, property, reason"))

  /** The errors of marks that cannot stand together: a second lock, link, share or nested of the
    * same categories (a share in either order), a pair both shared and nested, and two nested in
    * each other.
    */
  def clashes(marks: Vector[(Line, Mark)]): Vector[ReadError] =
    val repeated = Repeated(marks.flatMap((line, mark) => once(mark).map(key => (line, key)))) {
      (line, what, first) => line.error(s"a second $what, the first at line ${first.toString}")
    }
    val shares = marks.reverse.collect { case (line, share: Mark.Share) =>
      Set(share.a, share.b) -> line.number
    }.toMap
    val both = marks.collect { case (line, nested: Mark.Nested) => (line, nested) }.flatMap {
      (line, nested) =>
        shares.get(Set(nested.inner, nested.outer)).map { at =>
          val pair = s"${Titles.spaced(nested.inner)} and ${Titles.spaced(nested.outer)}"
          line.error(s"$pair are shared at line ${at.toString} and cannot be nested too")
        }
    }
    repeated ++ both ++ eachOther(marks)

  /** The errors of a nested line that an earlier one turns round. */
  private def eachOther(marks: Vector[(Line, Mark)]): Vector[ReadError] =
    val nested = marks.collect { case (line, mark: Mark.Nested) => (line, mark) }
    val first = nested.reverse.map((line, mark) => (mark.inner, mark.outer) -> line.number).toMap
    nested.flatMap { (line, mark) =>
      first.get((mark.outer, mark.inner)).filter(_ < line.number).map { at =>
        val inner = Titles.spaced(mark.inner)
        val outer = Titles.spaced(mark.outer)
        line.error(s"$inner cannot be nested in $outer, which line ${at.toString} nests in it")
      }
    }

  /** What a link has one line for, whatever that says of it. */
  def same(link: Mark.OfLink): Same =
    val (parent, child) = link match
      case Mark.Link(_, parent, child, _) => (parent, child)
      case Mark.Discuss(parent, child, _) => (parent, child)
    val what = s"link from ${Titles.spaced(parent)} to ${Titles.spaced(child)}"
    Same(Vector(Word.Link, parent, child), what)

  /** What a mark may stand only once for, and how a message names it. */
  private def once(mark: Mark): Option[Same] =
    mark match
      case Mark.Lock(category, _) =>
        Some(Same(Vector(Word.Lock, category), s"lock of ${Titles.spaced(category)}"))
      case link: (Mark.Link | Mark.Discuss) => Some(same(link))
      case Mark.Share(a, b, _, _)           =>
        val pair = Vector(a, b).sorted
        val what = s"share of ${pair.map(Titles.spaced).mkString(" and ")}"
        Some(Same(Word.Share +: pair, what))
      case Mark.Nested(inner, outer, _) =>
        val what = s"nested of ${Titles.spaced(inner)} in ${Titles.spaced(outer)}"
        Some(Same(Vector(Word.Nested, inner, outer), what))
      case Mark.Avoid(_, _) => None

/** What may stand only once: its key, and its name in a message. */
private[book] final case class Same(key: Vector[String], what: String)

private[book] object Repeated:

  /** `error` of every entry whose key an earlier one has, with the earlier one's line. */
  def apply(entries: Vector[(Line, Same)])(
      error: (Line, String, Long) => ReadError
  ): Vector[ReadError] =
    val first = entries.reverse.map((line, same) => same.key -> line.number).toMap
    entries.collect {
      case (line, same) if first(same.key) != line.number =>
        error(line, same.what, first(same.key))
    }
