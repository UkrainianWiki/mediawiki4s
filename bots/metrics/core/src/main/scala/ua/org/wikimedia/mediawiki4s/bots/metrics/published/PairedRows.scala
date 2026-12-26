package ua.org.wikimedia.mediawiki4s.bots.metrics.published

/** Published names of programmes that are paired with one programme or more, `ids`, and their
  * figures: names that share a programme stand together, as do the programmes of one name.
  */
private[published] final case class PairedRows(ids: Set[String], figures: Vector[PublishedFigure]):

  private val rows: Vector[PublishedLine] = figures.map(PublishedLine.of).distinct

  /** The one programme that has one name. People are only compared then: one of them may be in
    * several.
    */
  val only: Option[String] = if rows.size == 1 && ids.size == 1 then ids.headOption else None

  def of(metric: String): Vector[PublishedFigure] = figures.filter(_.metric == metric)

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
    of.map(_.name).distinctBy(KeptCell.key).mkString(PairedRows.Between)

private[published] object PairedRows:

  private val Between = "; "

  /** The names that [[PairedRows.name]] has. A name with a semicolon of its own is cut there too.
    */
  def namesIn(name: String): Vector[String] = name.split(Between).toVector

  def all(programmes: Vector[PublishedFigure], pairing: Pairing): Vector[PairedRows] =
    val each = for
      figure <- programmes
      ids <- pairing.of(figure).collect { case PairedWith.Programmes(ids) => ids.toSet }
    yield PairedRows(ids, Vector(figure))
    each.foldLeft(Vector.empty[PairedRows]) { (before, one) =>
      val (same, others) = before.partition(_.ids.exists(one.ids))
      val all = same :+ one
      others :+ PairedRows(all.flatMap(_.ids).toSet, all.flatMap(_.figures))
    }
