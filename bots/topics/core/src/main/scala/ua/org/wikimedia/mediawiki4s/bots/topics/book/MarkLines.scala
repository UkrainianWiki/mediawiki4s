package ua.org.wikimedia.mediawiki4s.bots.topics.book

import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** The lines of `marks.tsv`, and the `link` lines of a topic's file. */
private[book] object MarkLines:

  private val LinkUsage = "link, follow or stop, parent, child, reason"

  def mark(wiki: WikiFile, line: Line): Either[ReadError, Mark] =
    line.word match
      case "lock"   => lock(wiki, line)
      case "link"   => link(wiki, line)
      case "share"  => share(wiki, line)
      case "nested" => nested(wiki, line)
      case "avoid"  => avoid(line)
      case other    => Left(line.error(s"unknown word $other"))

  def link(wiki: WikiFile, line: Line): Either[ReadError, Mark.Link] =
    line.cells match
      case Vector(_, way, from, to, why) =>
        for
          direction <- line.direction(way)
          parent <- line.category(wiki, from)
          child <- line.category(wiki, to)
          _ <- Either.cond(
            parent != child,
            (),
            line.error(s"a link from ${Mark.spaced(parent)} to itself")
          )
          reason <- line.reason(why)
        yield new Mark.Link(direction, parent, child, reason)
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
          _ <- Either.cond(a != b, (), line.error(s"${Mark.spaced(a)} is shared with itself"))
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
            line.error(s"${Mark.spaced(inner)} is nested in itself")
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
    * same categories (a share in either order), and a pair both shared and nested.
    */
  def clashes(marks: Vector[(Line, Mark)]): Vector[ReadError] =
    val repeated = Repeated(marks.flatMap((line, mark) => same(mark).map(key => (line, key)))) {
      (line, what, first) => line.error(s"a second $what, the first at line ${first.toString}")
    }
    val shares = marks.reverse.collect { case (line, share: Mark.Share) =>
      Set(share.a, share.b) -> line.number
    }.toMap
    val both = marks.collect { case (line, nested: Mark.Nested) => (line, nested) }.flatMap {
      (line, nested) =>
        shares.get(Set(nested.inner, nested.outer)).map { at =>
          val pair = s"${Mark.spaced(nested.inner)} and ${Mark.spaced(nested.outer)}"
          line.error(s"$pair are shared at line ${at.toString} and cannot be nested too")
        }
    }
    repeated ++ both

  /** What a mark may stand only once for, and how a message names it. */
  private def same(mark: Mark): Option[Same] =
    mark match
      case Mark.Lock(category, _) =>
        Some(Same(Vector("lock", category), s"lock of ${Mark.spaced(category)}"))
      case Mark.Link(_, parent, child, _) =>
        val what = s"link from ${Mark.spaced(parent)} to ${Mark.spaced(child)}"
        Some(Same(Vector("link", parent, child), what))
      case Mark.Share(a, b, _, _) =>
        val pair = Vector(a, b).sorted
        val what = s"share of ${pair.map(Mark.spaced).mkString(" and ")}"
        Some(Same("share" +: pair, what))
      case Mark.Nested(inner, outer, _) =>
        val what = s"nested of ${Mark.spaced(inner)} in ${Mark.spaced(outer)}"
        Some(Same(Vector("nested", inner, outer), what))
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
