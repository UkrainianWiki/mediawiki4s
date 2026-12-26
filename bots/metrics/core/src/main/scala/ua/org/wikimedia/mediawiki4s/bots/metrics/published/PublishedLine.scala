package ua.org.wikimedia.mediawiki4s.bots.metrics.published

/** One line of a published table by its names as compared. A programme's has its `direction`, and
  * where that is not known its `row` in the sheet, since one name may stand in two directions. Two
  * programmes may differ by quotation marks alone, as [[ProgrammeSheet]] tells its rows apart.
  */
private[published] final case class PublishedLine(
    level: Level,
    name: String,
    direction: Option[String],
    row: Option[Int]
)

private[published] object PublishedLine:

  def of(figure: PublishedFigure): PublishedLine =
    val isProgramme = figure.level == Level.Programme
    PublishedLine(
      figure.level,
      if isProgramme then PublishedText.name(figure.name) else KeptCell.key(figure.name),
      figure.direction.map(KeptCell.key).filter(_ => isProgramme),
      PublishedTable
        .cellOf(figure)
        .map(_.at.row)
        .filter(_ => isProgramme && figure.direction.isEmpty)
    )
