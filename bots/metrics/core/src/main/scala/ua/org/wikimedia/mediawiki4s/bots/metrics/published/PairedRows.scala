package ua.org.wikimedia.mediawiki4s.bots.metrics.published

/** Published names of programmes that are paired with one programme or more, `ids`, and their
  * figures: names that share a programme stand together, as do the programmes of one name. `byRow`
  * has the programmes of each name, `parts` are the documents, and `unseen` are the programmes that
  * have a name without any figure there.
  */
private[published] final case class PairedRows(
    byRow: Map[PublishedLine, Set[String]],
    figures: Vector[PublishedFigure],
    parts: Vector[PublishedPart],
    unseen: Set[String]
):

  val ids: Set[String] = byRow.values.flatten.toSet

  private val rows: Vector[PublishedLine] = figures.map(PublishedLine.of).distinct

  /** The one programme that has one name. People are only compared then: one of them may be in
    * several.
    */
  val only: Option[String] = if rows.size == 1 && ids.size == 1 then ids.headOption else None

  def of(metric: String): Vector[PublishedFigure] = figures.filter(_.metric == metric)

  /** Whether the figures of a metric are all that the programmes have of it: each has a name with
    * one, and no other name of them may have one.
    */
  def isWhole(metric: String): Boolean =
    of(metric).map(PublishedLine.of).toSet.flatMap(byRow) == ids && !mayLack(metric)

  /** Whether a name of the programmes may have a figure of the metric that was not read: one with
    * other figures, or one without any where the document has a row that may be its.
    */
  def mayLack(metric: String): Boolean =
    val having = of(metric).map(PublishedLine.of).toSet
    val others = figures.filterNot(of => having(PublishedLine.of(of)))
    others.exists(of => parts.exists(_.isUnread(of, metric))) ||
    unseen.exists(ids) && parts.exists(_.hasUnreadRow(metric))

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

  def all(
      programmes: Vector[PublishedFigure],
      pairing: Pairing,
      parts: Vector[PublishedPart]
  ): Vector[PairedRows] =
    val unseen = pairing.unseen(programmes)
    val each = for
      figure <- programmes
      ids <- pairing.of(figure).collect { case PairedWith.Programmes(ids) => ids.toSet }
    yield PairedRows(Map(PublishedLine.of(figure) -> ids), Vector(figure), parts, unseen)
    each.foldLeft(Vector.empty[PairedRows]) { (before, one) =>
      val (same, others) = before.partition(_.ids.exists(one.ids))
      val all = same :+ one
      others :+ PairedRows(all.flatMap(_.byRow).toMap, all.flatMap(_.figures), parts, unseen)
    }
