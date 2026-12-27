package ua.org.wikimedia.mediawiki4s.bots.metrics.published

/** The names that the bot gives to directions of a sheet without a heading of their own, by their
  * order: `direction 1`. Such a name says nothing by itself, so a pair of it holds for one year,
  * which its name in the file of pairs has (`direction 1 (2025)`), and as long as the same rows
  * stand under it.
  */
private[published] object ByOrder:

  private val Word = "direction"
  private val Named = s"$Word [0-9]+".r
  private val InYear = s"($Word [0-9]+) \\((20[0-9]{2})\\)".r

  /** The name of a direction with `before` others above it. */
  def name(before: Int): String = s"$Word ${(before + 1).toString}"

  /** Whether a heading, as compared, would be taken for a name that the bot gives. */
  def isLike(key: String): Boolean = Named.matches(key) || InYear.matches(key)

  /** `name` as it stands in the file of pairs when it is paired for `year`. */
  def written(name: String, year: Int): String =
    val key = KeptCell.key(name)
    if Named.matches(key) then s"$key (${year.toString})" else name

  /** The name of a direction in the file of pairs, as it holds in a year: `isOwn` for one that is
    * of that year alone.
    */
  final case class Held(name: String, isOwn: Boolean)

  /** `None` for a name of another year. */
  def held(written: String, year: Int): Option[Held] = KeptCell.key(written) match
    case InYear(name, of) => Option.when(of == year.toString)(Held(name, isOwn = true))
    case _                => Some(Held(written, isOwn = false))

  /** The names by order in `now`, as compared, under which other rows stand than `before`, or of
    * which that is not known. One without rows has not changed while all its figures are the same.
    */
  def moved(before: Vector[PublishedFigure], now: Vector[PublishedFigure]): Set[String] =
    val (old, own) = (rows(before), rows(now))
    now
      .flatMap(_.directionKey)
      .filter(Named.matches)
      .toSet
      .filterNot(name =>
        val parts = own.getOrElse(name, Map.empty)
        val earlier = old.getOrElse(name, Map.empty)
        def all(of: Vector[PublishedFigure]) =
          of.filter(_.directionKey.contains(name))
        def isSame = PublishedTable.changes(all(before), all(now)).isEmpty
        // A part that was not there before is held against what was.
        val hasSameRows = parts.nonEmpty && earlier.nonEmpty && parts.forall((part, names) =>
          earlier.get(part).fold(earlier.values.exists(_ == names))(_ == names)
        )
        hasSameRows || isSame
      )

  /** How many rows each direction has of a programme's name, in the results and in the targets: two
    * programmes may differ by quotation marks alone.
    */
  private def rows(of: Vector[PublishedFigure]): Map[String, Map[Part, Map[String, Int]]] =
    val named = for
      figure <- of
      if figure.level == Level.Programme
      direction <- figure.directionKey
    yield direction -> figure
    named
      .groupMap((direction, _) => direction)((_, figure) => figure)
      .view
      .mapValues { figures =>
        figures.groupBy(_.part).view.mapValues(counted).toMap
      }
      .toMap

  private def counted(of: Vector[PublishedFigure]): Map[String, Int] =
    of.distinctBy(_.line.name).groupMapReduce(_.key)(_ => 1)(_ + _)
