package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.Messages
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns, Tsv}

/** What the section on retention of `report.wiki` holds: its rows, columns, remarks and notes, as
  * they are on `today`. A group that is too small to be shown has no number at all.
  */
private[metrics] final class RetentionText(cohorts: Cohorts, labels: Messages, today: LocalDate):
  import RetentionText.*

  val rows: Vector[Row] = rowsOf(cohorts)

  def columns: Vector[Column[Row]] =
    Vector(
      Column.text[Row](labels(Label.ActivityColumn))(_.activity.name),
      Column.text[Row](labels(Label.DaysColumn))(row =>
        s"${row.activity.start.toString} – ${row.activity.end.toString}"
      ),
      Column.text[Row](labels(Label.GroupColumn))(row =>
        labels(if row.of == Metric.NewEditors then Label.NewEditors else Label.ReturningEditors)
      ),
      Column.text[Row](labels(Label.PeopleColumn))(row =>
        if row.isSmall then labels(Label.FewerThan, row.cohort.smallGroup)
        else row.group.people.toString
      )
    ) ++ Retention.Months.map(months =>
      Column.text[Row](labels(Label.AfterMonthsColumn, months))(
        _.kept(months).fold(NoFigure) {
          case Kept.NotYet => labels(Label.NotYet)
          case Kept.Of(n)  => n.toString
        }
      )
    )

  def remarks(row: Row): Vector[String] =
    Vector(
      Option.when(row.activity.isCountedInPart)(Label.IncompleteMark),
      Option.when(cohorts.open(row.activity.id))(Label.SoFar)
    ).flatten.map(labels(_))

  /** The words for what the rows have, and what they lack; `quoted` writes activities by name. */
  def notes(quoted: Vector[Activity] => String): Vector[String] =
    val waits = rows.exists(row => Retention.Months.exists(row.kept(_).contains(Kept.NotYet)))
    def neither(label: Label)(people: Cohort => Long) = cohorts.followed
      .filter(people(_) > 0)
      .map(cohort => labels(label, quoted(Vector(cohort.activity)), people(cohort)))
    def marked(label: Label, mark: Label)(is: Activity => Boolean) =
      val of = cohorts.followed.map(_.activity).filter(is)
      Option.when(of.nonEmpty)(labels(label, labels(mark), quoted(of)))
    val failed = cohorts.failed.map((activity, _) => activity)
    Vector(
      Option.when(rows.nonEmpty)(labels(Label.KeptMeans, today.toString)),
      Option.when(waits)(labels(Label.NotYetMeans, labels(Label.NotYet))),
      Option.when(rows.exists(_.isSmall))(labels(Label.SmallGroupMeans)),
      marked(Label.PartlyFollowed, Label.IncompleteMark)(_.isCountedInPart),
      marked(Label.CohortNotFinal, Label.SoFar)(of => cohorts.open(of.id))
    ).flatten ++ neither(Label.InNeitherGroup)(_.newnessUnknown.toLong) ++
      neither(Label.TypedInNeither)(_.typed) ++
      Option.when(failed.nonEmpty)(labels(Label.NotFollowed, quoted(failed)))

private[metrics] object RetentionText:

  private val NoFigure = "–"
  private val NotYet = "not yet"

  /** One group of a cohort: its new editors, or the returning ones. */
  final case class Row(cohort: Cohort, of: Metric, group: CohortGroup):
    export cohort.activity

    def isSmall: Boolean = Retention.isSmall(group.people, cohort.smallGroup)

    /** Who edited in the window that begins `months` after; `None` in a small group. */
    def kept(months: Int): Option[Kept] =
      group.windows.collectFirst { case (`months`, kept) if !isSmall => kept }

  private def rowsOf(cohorts: Cohorts): Vector[Row] =
    cohorts.followed.flatMap(cohort =>
      Vector(
        Row(cohort, Metric.NewEditors, cohort.newEditors),
        Row(cohort, Metric.ReturningEditors, cohort.returning)
      )
    )

  /** The rows as data, the windows of a small group empty. */
  def table(cohorts: Cohorts): String =
    val columns = Vector(
      Column.text[Row]("activity")(_.activity.id),
      Column.text[Row]("name")(_.activity.name),
      Column.text[Row]("start")(_.activity.start.toString),
      Column.text[Row]("end")(_.activity.end.toString),
      Column.text[Row]("final")(row =>
        if cohorts.open(row.activity.id) then InputFile.No else InputFile.Yes
      ),
      Column.text[Row]("group")(_.of.id),
      Column.text[Row]("people")(row =>
        if row.isSmall then s"fewer than ${row.cohort.smallGroup.toString}"
        else row.group.people.toString
      )
    ) ++ Retention.Months.map(months =>
      val unit = if months == 1 then "month" else "months"
      Column.optionalText[Row](s"after_${months.toString}_$unit")(_.kept(months).map {
        case Kept.NotYet => NotYet
        case Kept.Of(n)  => n.toString
      })
    )
    Tsv.text(Columns(columns*), rowsOf(cohorts))

  /** The lines of `notes.txt`: who is in no group, which activities have no cohort, and what was
    * left out of the editors of those that were counted for their cohort alone.
    */
  def notes(cohorts: Cohorts): Vector[String] =
    val lines = cohorts.followed.flatMap(notesOf) ++ cohorts.nobody.map { count =>
      val why =
        if count.typed.getOrElse(Metric.Editors, 0L) > 0 then
          "its editors are only typed as a number"
        else if count.activity.isCountedInPart then
          "its editors are those of a wlx row, which is not counted yet"
        else "it has no editors"
      s"- ${count.activity.id}: nobody to follow: $why"
    } ++ cohorts.failed.map((activity, why) => s"- ${activity.id}: not counted: $why") ++
      cohorts.apart.flatMap(count =>
        count.notes
          .filter(isOfEditors)
          .map(note => s"- ${count.activity.id}: ${Report.words(note, count.activity)}") ++
          Option.when(count.decisionsIdle > 0)(
            s"- ${count.activity.id}: ${Report.idle(count.decisionsIdle)}"
          )
      )
    if lines.isEmpty then Vector.empty else "Retention of the editors:" +: lines

  private def notesOf(cohort: Cohort): Vector[String] =
    def neither(people: Long, why: String) = Option.when(people > 0)(
      s"- ${cohort.activity.id}: editors in neither group, as $why: ${people.toString}"
    )
    val unknown = neither(
      cohort.newnessUnknown.toLong,
      "it is not known whether they are new"
    )
    val typed = neither(cohort.typed, "they were typed as a number")
    val partly = Option.when(cohort.activity.isCountedInPart)(
      s"- ${cohort.activity.id}: it has a wlx row, which is not counted yet, so its editors by that " +
        "row are not followed"
    )
    val files = for
      from <- cohort.ofFiles.toVector
      (wiki, months) <- from.windows
      after = if months == Vector(1) then "1 month" else s"${months.mkString(", ")} months"
    yield s"- ${cohort.activity.id}: who edited on $wiki after $after: from " +
      s"the edit history files of version ${from.version.text}"
    Vector(unknown, typed, partly).flatten ++ files

  /** Whether `note` tells of people, or of works that make nobody an editor, and so of who is or is
    * not followed; not of pages and files alone.
    */
  private def isOfEditors(note: Note): Boolean = note match
    case Note.NothingFound(_) | Note.Subcategories(_, _) | Note.Bots(_) | Note.Unregistered(_) |
        Note.Hidden(_) | Note.DecisionsOfOtherDays(_) | Note.UndatedFiles(_) |
        Note.FilesOutsidePeriod(_) | Note.NewnessUnknown(_) | Note.UnknownAccounts(_) |
        Note.NamedEditors(_) | Note.NamedWithoutEdit(_) | Note.NamedOnlyDeleted(_) |
        Note.NamedUnchecked(_, _) | Note.NamedOutsideWorks(_) | Note.NamedWorksDeleted(_) |
        Note.WorksBots(_, _) | Note.SignedUpOnly(_) | Note.ToolLacks(_, _) |
        Note.TaggersUnknown(_, _) | Note.TaggedUndone(_) =>
      true
    case Note.Redirects(_) | Note.Missing(_) | Note.OtherPages(_) | Note.NoFile(_) |
        Note.CreatedAfter(_) | Note.CreatedOutsidePeriod(_) | Note.ImprovedUnedited(_) |
        Note.ArticlesOfOtherYears(_) | Note.FilesOfOtherYears(_) | Note.NotProofread |
        Note.LevelUnknown(_) | Note.ValidatedUnknown(_) | Note.LeftProblematic(_) |
        Note.RaisedBySignedUp(_, _) | Note.TaggedElsewhere(_) | Note.Unsized(_) =>
      false
