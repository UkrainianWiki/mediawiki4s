package ua.org.wikimedia.mediawiki4s.bots.metrics.report

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Direction, Programme}

/** A part of a direction in the affiliate's report, called `name`: a section with its `programmes`,
  * by their ids, or a programme that has none, alone.
  */
private[metrics] final case class ReportPart(
    direction: Direction,
    name: String,
    programmes: Vector[String]
)

private[metrics] object ReportPart:

  /** The parts in the order of the directions: in each its sections, by their first programmes, and
    * then the programmes without a section.
    */
  def of(programmes: Vector[Programme], directions: Vector[Direction]): Vector[ReportPart] =
    directions.flatMap { direction =>
      val own = programmes.filter(_.direction == direction.id)
      val sections = own
        .flatMap(_.section)
        .distinct
        .map(section =>
          ReportPart(direction, section, own.filter(_.section.contains(section)).map(_.id))
        )
      sections ++ own
        .filter(_.section.isEmpty)
        .map(programme => ReportPart(direction, programme.name, Vector(programme.id)))
    }
