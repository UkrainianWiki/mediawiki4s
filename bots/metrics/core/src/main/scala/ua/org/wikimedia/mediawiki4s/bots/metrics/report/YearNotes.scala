package ua.org.wikimedia.mediawiki4s.bots.metrics.report

import ua.org.wikimedia.mediawiki4s.bots.Messages
import ua.org.wikimedia.mediawiki4s.bots.metrics.count.{PartNumber, PartPeople, YearCount}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Activity, Metric, Programme}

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
        if isLacking(of.part) then Label.PartElsewhereLacking else Label.PartElsewhere,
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
    val typed = for
      row <- year.programmes
      number <- row.inAll.partsNotAdded
      // What the year lacks too is told below the activities.
      if !isIn(year.partsNotAdded, number)
    yield labels(
      Label.PartNotInTarget,
      written(number.metric),
      quoted(number.part.name),
      number.n,
      quoted(row.programme.name),
      quoted(number.whole.name)
    )
    val low = year.programmes
      .filter(row => row.inAll.overlapTooLow || year.overlapTooLow.contains(row.programme))
    val tooLow = Option.when(low.nonEmpty)(
      labels(Label.OverlapTooLow, quoted(low.map(_.programme.name)))
    )
    tooLow.toVector ++ elsewhere ++ people ++ typed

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
    val notAdded = year.partsNotAdded.map(number =>
      year.programmes.find(_.programme.id == number.part.programme) match
        case Some(own) if !isIn(own.inAll.partsNotAdded, number) =>
          labels(
            Label.PartInTargetAlone,
            written(number.metric),
            quoted(number.part.name),
            number.n,
            quoted(number.whole.name),
            quoted(own.programme.name)
          )
        case _ =>
          labels(
            Label.PartNotAdded,
            written(number.metric),
            quoted(number.part.name),
            number.n
          )
    )
    val people = year.peopleNotAdded.map(of =>
      val metric = written(of.metric)
      val whole = quoted(of.whole.name)
      val parts = quoted(of.parts.map(_.name))
      val having = havingAll(of)
      if having.isEmpty then labels(Label.PeopleNotAdded, metric, of.n, whole, parts)
      else
        labels(
          Label.PeopleInTargets,
          metric,
          of.n,
          whole,
          parts,
          quoted(having.map(_.name)),
          having.size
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
      case own @ (Metric.Other(_) | Metric.Edits | Metric.EditsWithSources | Metric.SourcesAdded |
          Metric.PagesValidated(_)) =>
        written(own)
    }
    val measures = Option.when(own.nonEmpty)(
      labels(Label.OwnMeasures, own.mkString(ListSeparator))
    )
    parts.toVector ++ added ++ notAdded ++ people ++ contests ++ tooLow ++ measures

  /** The other programmes than that of the whole whose own figure has everybody counted for their
    * parts.
    */
  private def havingAll(of: PartPeople): Vector[Programme] =
    for
      row <- year.programmes
      programme = row.programme
      own = of.parts.filter(_.programme == programme.id).map(_.id).toSet
      if own.nonEmpty && programme.id != of.whole.programme
      lacking = row.inAll.peopleNotAdded.filter(_.metric == of.metric).flatMap(_.parts)
      if !lacking.exists(part => own(part.id))
    yield programme

  /** Whether the same number of the same part is told of there, by whatever whole. */
  private def isIn(numbers: Vector[PartNumber], number: PartNumber): Boolean =
    numbers.exists(of => of.part.id == number.part.id && of.metric == number.metric)

  /** Whether the figure of all that its programme has lacks any people or typed number of `part`.
    */
  private def isLacking(part: Activity): Boolean =
    year.programmes
      .filter(_.programme.id == part.programme)
      .map(_.inAll)
      .exists(all =>
        all.partsNotAdded.exists(_.part.id == part.id) ||
          all.peopleNotAdded.exists(_.parts.exists(_.id == part.id))
      )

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
