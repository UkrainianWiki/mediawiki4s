package ua.org.wikimedia.mediawiki4s.bots.metrics.published

/** Published names of programmes that are paired with one programme or more, `ids`, and their
  * figures: names that share a programme stand together, as do the programmes of one name. `byRow`
  * has the programmes of each name, and `isUnread` tells whether the row of a figure may have one
  * of a metric that was not read.
  */
private[published] final case class PairedRows(
    byRow: Map[PublishedLine, Set[String]],
    figures: Vector[PublishedFigure],
    isUnread: (PublishedFigure, String) => Boolean
):

  val ids: Set[String] = byRow.values.flatten.toSet

  private val rows: Vector[PublishedLine] = figures.map(PublishedLine.of).distinct

  /** The one programme that has one name. People are only compared then: one of them may be in
    * several.
    */
  val only: Option[String] = if rows.size == 1 && ids.size == 1 then ids.headOption else None

  def of(metric: String): Vector[PublishedFigure] = figures.filter(_.metric == metric)

  /** Whether the figures of a metric are all that the programmes have of it: no other name of them
    * has one that was not read, and each programme has a name with one.
    */
  def isWhole(metric: String): Boolean =
    val having = of(metric).map(PublishedLine.of).toSet
    having.flatMap(byRow) == ids &&
    !figures.exists(of => !having(PublishedLine.of(of)) && isUnread(of, metric))

  /** The figures of a metric as one, under all the names that have it. */
  def together(metric: String): Option[PublishedFigure] =
    val own = of(metric)
    own.headOption.map(first =>
      first.copy(
        name = names(own),
        figure = own.map(_.figure).sum,
        comment = Option(own.flatMap(_.comment).distinct).filter(_.nonEmpty).map(_.mkString("\n"))
      )
    )

  def name: String = names(figures)

  private def names(of: Vector[PublishedFigure]): String =
    of.map(_.name).distinctBy(KeptCell.key).mkString("; ")

private[published] object PairedRows:

  def all(
      programmes: Vector[PublishedFigure],
      pairing: Pairing,
      isUnread: (PublishedFigure, String) => Boolean
  ): Vector[PairedRows] =
    val each = for
      figure <- programmes
      ids <- pairing.of(figure).collect { case PairedWith.Programmes(ids) => ids.toSet }
    yield PairedRows(Map(PublishedLine.of(figure) -> ids), Vector(figure), isUnread)
    each.foldLeft(Vector.empty[PairedRows]) { (before, one) =>
      val (same, others) = before.partition(_.ids.exists(one.ids))
      val all = same :+ one
      others :+ PairedRows(all.flatMap(_.byRow).toMap, all.flatMap(_.figures), isUnread)
    }
