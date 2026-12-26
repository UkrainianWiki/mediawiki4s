package ua.org.wikimedia.mediawiki4s.bots.metrics

import ua.org.wikimedia.mediawiki4s.bots.Messages

/** What the report tells of the year's parts, typed numbers and coefficients: what is in a total,
  * what is not, and which number is to be checked. Each text is a line of its own in the language
  * of `labels`; `name` writes a name in it safely for where the line goes. No account is named.
  */
private[metrics] final class YearNotes(
    year: YearCount,
    counted: Counted,
    labels: Messages,
    name: String => String
):
  import YearNotes.ListSeparator

  /** Those on the rows of the programmes. */
  def ofProgrammes: Vector[String] =
    val elsewhere = year.partsElsewhere.map(of =>
      labels(
        Label.PartElsewhere,
        quoted(of.part.name),
        quoted(of.whole.name),
        quoted(programmeName(of.whole.programme))
      )
    )
    val people = for
      row <- year.programmes
      of <- (row.peopleNotAdded ++ row.inAll.peopleNotAdded).distinct
      // What the year lacks too is told below the activities.
      if !year.peopleNotAdded.contains(of)
    yield labels(
      Label.PeopleNotInRow,
      written(of.metric),
      quoted(row.programme.name),
      of.n,
      quoted(of.whole.name),
      quoted(of.parts.map(_.name))
    )
    val low = year.programmes
      .filter(row => row.inAll.overlapTooLow || year.overlapTooLow.contains(row.programme))
    val tooLow = Option.when(low.nonEmpty)(
      labels(Label.OverlapTooLow, quoted(low.map(_.programme.name)))
    )
    tooLow.toVector ++ elsewhere ++ people

  /** Those on the activities and their share in the totals. */
  def ofActivities: Vector[String] =
    val parts =
      Option.when(activities.filter(_.within.nonEmpty).exists(!year.partsAdded.contains(_)))(
        labels(Label.PartsMean)
      )
    val added = year.partsAdded.map(part =>
      labels(
        Label.PartAdded,
        quoted(part.name),
        quoted(part.within.fold("")(activityName))
      )
    )
    val inAll = year.programmes.map(_.inAll)
    // Those of a programme alone are within an activity that is itself a part of another's.
    val notAdded = (year.partsNotAdded ++ inAll.flatMap(_.partsNotAdded))
      .distinctBy(number => (number.part.id, number.metric))
      .map(number =>
        labels(
          Label.PartNotAdded,
          written(number.metric),
          quoted(number.part.name),
          number.n
        )
      )
    val people = year.peopleNotAdded.map(of =>
      labels(
        Label.PeopleNotAdded,
        written(of.metric),
        of.n,
        quoted(of.whole.name),
        quoted(of.parts.map(_.name))
      )
    )
    val contests = (year.contestsNotAdded ++ inAll.flatMap(_.contestsNotAdded)).distinct.map(of =>
      labels(
        Label.ContestsNotAdded,
        written(of.metric),
        quoted(of.part.name),
        of.n,
        quoted(of.whole.name)
      )
    )
    val tooLow = (year.typedTooLow ++ inAll.flatMap(_.typedTooLow)).distinct.map(number =>
      labels(
        Label.TypedTooLow,
        written(number.metric),
        quoted(number.activity.name)
      )
    )
    val own = Shown.inActivities(counted.counts).collect {
      case own @ (Metric.Other(_) | Metric.Edits | Metric.PagesValidated(_)) =>
        written(own)
    }
    val measures = Option.when(own.nonEmpty)(
      labels(Label.OwnMeasures, own.mkString(ListSeparator))
    )
    parts.toVector ++ added ++ notAdded ++ people ++ contests ++ tooLow ++ measures

  /** The activities of the year, those not counted too. */
  private def activities: Vector[Activity] =
    counted.counts.map(_.activity) ++ year.incomplete.failed ++ year.incomplete.notBegun

  /** A metric's name in a line of text. */
  private def written(metric: Metric): String = name(MetricText.of(metric, labels))

  private def programmeName(id: String): String =
    year.programmes.map(_.programme).find(_.id == id).fold(id)(_.name)

  /** Of whatever year. */
  private def activityName(id: String): String = year.names.getOrElse(id, id)

  private def quoted(text: String): String = labels(Label.Quoted, name(text))

  private def quoted(names: Vector[String]): String = names.map(quoted).mkString(ListSeparator)

private[metrics] object YearNotes:

  private val ListSeparator = ", "

  /** All of them, those on the programmes first. */
  def of(
      year: YearCount,
      counted: Counted,
      labels: Messages,
      name: String => String
  ): Vector[String] =
    val notes = YearNotes(year, counted, labels, name)
    notes.ofProgrammes ++ notes.ofActivities
