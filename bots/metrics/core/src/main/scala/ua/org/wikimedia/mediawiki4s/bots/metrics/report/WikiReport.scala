package ua.org.wikimedia.mediawiki4s.bots.metrics.report

import java.io.StringWriter
import java.time.{Instant, LocalDate, ZoneId, ZoneOffset}

import ua.org.wikimedia.mediawiki4s.bots.Messages
import ua.org.wikimedia.mediawiki4s.bots.metrics.count.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.ReadSource
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.Failure
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns, WikiTable}

/** Writes `report.wiki`, for readers who know nothing of the bot: a figure that is not known, that
  * lacks an activity, may still change or is only a bound says so where it stands, and the words
  * for each such mark are there when it is used. No account is named.
  */
private[metrics] final class WikiReport(
    year: YearCount,
    counted: Counted,
    rules: RuleBook,
    labels: Messages,
    today: LocalDate
):
  import WikiReport.*

  private val during = Shown.dayOf(counted.year, today).nonEmpty
  private val before = today.getYear < counted.year

  private val activities: Vector[Activity] =
    counted.counts.map(_.activity) ++ year.incomplete.failed ++ year.incomplete.notBegun

  private val told = YearNotes(year, counted, labels, WikiTable.plain(_))

  private val activityNames = activities.map(activity => activity.id -> activity.name).toMap

  private val programmeNames =
    year.programmes.map(row => row.programme.id -> row.programme.name).toMap

  def text: String =
    val parts = Vector(
      intro,
      totals,
      people,
      programmes,
      directions,
      held,
      retention,
      compared,
      settings,
      end
    )
    parts.filter(_.nonEmpty).mkString(LineEnd)

  // What the marks mean, and what the totals lack.

  private def intro: String =
    val lacks = year.incomplete
    val day = Option.when(during)(
      labels(
        Label.During,
        today.getDayOfYear,
        today.lengthOfYear
      )
    )
    val typed = counted.counts.exists(_.typed.exists {
      case (Metric.Other(_), _) => false
      case (_, n)               => n > 0
    })
    def isDoubtfulTarget(id: String) = year.targets
      .map(_.target)
      .exists(of => of.programme.contains(id) && of.metric.metrics.exists(year.doubtfulInAll(id)))
    val doubts = (None +: year.programmes.map(row => Some(row.programme.id)))
      .exists(id => year.doubtful(id.map(Set(_))).nonEmpty || id.exists(isDoubtfulTarget))
    val bySkip = counted.failed.collect { case (activity, Failure.Skipped) => activity }
    val (skipped, failed) = lacks.failed.partition(bySkip.contains)
    def notCounted(label: Label, of: Vector[Activity]) = Option.when(of.nonEmpty)(
      labels(label, labels(Label.IncompleteMark), quoted(of.map(_.name)), of.size)
    )
    val lines = Vector(
      Some(labels(Label.Intro, counted.year)),
      day,
      Option.when(before)(labels(Label.YearNotBegun)),
      Some(meaning(Label.NotKnownMeans, Label.NotKnown)),
      notCounted(Label.IncompleteMeans, failed),
      notCounted(Label.SkippedMeans, skipped),
      about(Label.ObjectsUnknownMeans, Label.IncompleteMark, lacks.objectsUnknown),
      about(Label.FirstUnknownMeans, Label.IncompleteMark, lacks.firstUnknown),
      about(Label.NotProofreadMeans, Label.IncompleteMark, lacks.notProofread),
      about(Label.NotFinalMeans, Label.SoFar, lacks.notFinal),
      about(Label.NotBegunMeans, Label.SoFar, lacks.notBegun),
      Option.when(doubts)(meaning(Label.SeeNotesMeans, Label.SeeNotes)),
      Option.when(typed)(labels(Label.TypedMeans))
    )
    list(lines.flatten)

  private def meaning(label: Label, mark: Label): String = labels(label, labels(mark))

  private def about(label: Label, mark: Label, of: Vector[Activity]): Option[String] =
    Option.when(of.nonEmpty)(
      labels(label, labels(mark), quoted(of.map(_.name)))
    )

  // The totals.

  /** A target and what was reached of it, or a figure of the year that has no target. */
  private final case class TotalRow(
      metric: TargetMetric,
      programme: Option[String],
      target: Option[Long],
      figure: Figure,
      reached: Option[Long],
      exact: Option[Long],
      bound: Option[Bound]
  )

  private def totals: String =
    val aimed = year.targets.map(row =>
      TotalRow(
        row.target.metric,
        row.target.programme,
        Some(row.target.target),
        Totals.figureOf(row.target),
        row.reached,
        row.exact,
        row.bound
      )
    )
    // A run has the targets of one year.
    val another = year.targets.headOption.map(_.target.year).filter(_ != counted.year)
    val withTarget = aimed.filter(_.programme.isEmpty).map(_.metric).toSet
    val others = (Shown.OfPeople ++ Shown.ofYear(year))
      .filterNot(metric => withTarget(TargetMetric.Counted(metric)))
      .map(metric =>
        val reached = Shown.value(year, metric)
        val bound = year.bounds.of(None, metric, year.newUnknown)
        val figure = Totals.figureOf(metric, Basis.Method)
        val exact = year.exact.of(metric)
        TotalRow(TargetMetric.Counted(metric), None, None, figure, reached, exact, bound)
      )
    val columns = Vector(
      Some(
        Column.text[TotalRow](labels(Label.FigureColumn))(row => MetricText.of(row.metric, labels))
      ),
      Some(
        Column.text[TotalRow](labels(Label.ProgrammeColumn))(
          _.programme.fold(labels(Label.WholeAffiliate))(programmeName)
        )
      ),
      Option.when(aimed.nonEmpty)(
        Column.text[TotalRow](
          another.fold(labels(Label.TargetColumn))(labels(Label.TargetOfColumn, _))
        )(_.target.fold(NoFigure)(_.toString))
      ),
      Some(
        Column.text[TotalRow](
          labels(if aimed.isEmpty then Label.TotalColumn else Label.ReachedColumn)
        )(row => number(row.reached, row.bound))
      ),
      Option.when(aimed.nonEmpty && during)(
        Column.text[TotalRow](labels(Label.ShareColumn))(share)
      ),
      Some(Column.text[TotalRow](labels(Label.BasisColumn))(basis)),
      Some(
        Column.text[TotalRow](labels(exactColumn))(row =>
          if row.metric.metrics.exists(People.Metrics) then number(row.exact, row.bound)
          else NoFigure
        )
      )
    ).flatten
    val ofProgrammes = aimed.exists(_.programme.nonEmpty)
    val notes = Vector(
      Option.when(aimed.isEmpty)(labels(Label.NoTargets, counted.year)),
      another.map(labels(Label.TargetsOfAnother, _, counted.year)),
      Option.when(ofProgrammes)(labels(Label.ProgrammeTargets)),
      Option.when(aimed.nonEmpty && during)(labels(Label.SharesDown)),
      Some(labels(Label.MethodRounds))
    )
    sectionOf(
      if aimed.isEmpty then labels(Label.TotalsHeading)
      else another.fold(labels(Label.TargetsHeading))(labels(Label.TargetsOfHeading, _)),
      table(aimed ++ others, columns)(row =>
        row.programme.fold(remarks(None, row.metric.metrics))(id =>
          words(Marks.inAll(year, id, row.metric.metrics, None)).map(labels(_))
        )
      ),
      notes.flatten
    )

  private def share(row: TotalRow): String =
    row.target
      .filter(_ > 0)
      .fold(NoFigure)(target =>
        val percent = Shown.percent(target, row.reached, row.bound)
        bounded(percent.map(n => s"${n.toString}%"), row.bound)
      )

  private def basis(row: TotalRow): String =
    val label = row.figure match
      case Figure.Count =>
        val origins = row.programme.fold(year.origins)(id =>
          year.programmes.find(_.programme.id == id).fold(Map.empty)(_.inAll.origins)
        )
        val of = row.metric.metrics.flatMap(origins.getOrElse(_, Set.empty))
        if !of(Origin.Typed) then Label.ByCount
        else if of(Origin.Counted) then Label.ByCountTyped
        else Label.ByTyped
      case Figure.Exact | Figure.ExactAccounts       => Label.ByExact
      case Figure.Method | Figure.Sum | Figure.InAll => Label.ByMethod
    labels(label)

  // The people.

  private def people: String =
    def column(label: Label)(of: Metric => Option[Long]) =
      Column.text[Metric](labels(label))(metric =>
        number(of(metric), year.bounds.of(None, metric, year.newUnknown))
      )
    val columns = Vector(
      Column.text[Metric](labels(Label.FigureColumn))(name),
      column(Label.SumColumn)(year.sum.of),
      column(Label.MethodColumn)(year.method.of),
      column(exactColumn)(year.exact.of)
    )
    val means = Vector(
      Label.WhoParticipates,
      Label.WhoReturns,
      Label.SumMeans,
      Label.MethodMeans,
      Label.ExactMeans
    ).map(labels(_))
    val newShown =
      Vector(year.sum.of, year.method.of, year.exact.of).exists(_(Metric.NewEditors).nonEmpty)
    val newUnknown = Option.when(year.newUnknown > 0)(
      labels(
        // The other two say of the numbers that they are bounds.
        if counted.incomplete.isOfPart then Label.NewSoFar
        else if newShown then Label.NewUnknown
        else Label.NewNotKnown,
        year.newUnknown
      )
    )
    section(
      Label.PeopleHeading,
      table(Shown.OfPeople, columns)(metric => remarks(None, Set(metric))),
      means ++ typedInExact ++ newUnknown
    )

  /** The people of the exact count who are no accounts, by their metrics. */
  private def typedPeople: Vector[(Metric, Long)] =
    for
      metric <- Vector(Metric.Editors, Metric.NewEditors, Metric.NonEditors)
      all <- year.exact.of(metric)
      typed = all - year.exact.accounts(metric).getOrElse(0)
      if typed > 0
    yield (metric, typed)

  private def exactColumn: Label =
    if typedPeople.isEmpty then Label.ExactColumn else Label.ExactTypedColumn

  private def typedInExact: Option[String] =
    val numbers = typedPeople.map((metric, n) => s"${name(metric)}: ${n.toString}")
    val marks = remarks(None, Set.empty)
    val beside = if marks.isEmpty then "" else marks.mkString(" (", ListSeparator, ")")
    Option.when(numbers.nonEmpty)(
      labels(Label.ExactTyped, numbers.mkString(NumberSeparator) + beside)
    )

  // The programmes.

  private def programmes: String =
    val rows = year.programmes
    val metrics = Shown.ofProgrammes(year)
    val columns = Vector(
      Column.text[ProgrammeRow](labels(Label.ProgrammeColumn))(_.programme.name),
      Column.text[ProgrammeRow](labels(Label.OverlapColumn))(row =>
        Shown.coefficient(row.programme.overlap)
      )
    ) ++ metrics.map(metric =>
      Column.text[ProgrammeRow](name(metric))(row =>
        val bound = year.bounds.of(Some(Set(row.programme.id)), metric, row.newUnknown)
        number(Shown.value(row, metric), bound)
      )
    )
    section(
      Label.ProgrammesHeading,
      table(rows, columns)(row =>
        val id = row.programme.id
        val empty = Option.when(!counted.counts.exists(_.activity.programme == id))(
          labels(Label.NoActivity)
        )
        empty.toVector ++ remarks(Some(Set(id)), metrics.toSet)
      ),
      Vector(labels(Label.RowsMean), labels(Label.RowsDoNotAdd)) ++ told.ofProgrammes
    )

  /** The coefficients of each direction and what they give, so that a reader can work the method
    * out from the programmes.
    */
  private def directions: String =
    val metrics = Shown.ofDirections(year)
    def own(row: DirectionRow) = Shown.programmesOf(year, row)
    val columns = Vector(
      Column.text[DirectionRow](labels(Label.DirectionColumn))(_.direction.name),
      Column.text[DirectionRow](labels(Label.ProgrammesColumn))(
        own(_).map(_.name).mkString(ListSeparator)
      ),
      Column.text[DirectionRow](labels(Label.PeopleByColumn))(row =>
        Shown.coefficient(row.direction.people)
      ),
      Column.text[DirectionRow](labels(Label.OrganisersByColumn))(row =>
        Shown.coefficient(row.direction.organisers)
      ),
      Column.text[DirectionRow](labels(Label.PartnershipsByColumn))(row =>
        Shown.coefficient(row.direction.partnerships)
      ),
      Column.text[DirectionRow](labels(Label.PartnershipsToColumn))(
        _.direction.partnershipsTo.toString
      )
    ) ++ metrics.map(metric =>
      Column.text[DirectionRow](name(metric))(row =>
        val bound = year.bounds.of(Some(own(row).map(_.id).toSet), metric, row.newUnknown)
        number(row.figures.of(metric), bound)
      )
    )
    section(
      Label.DirectionsHeading,
      table(year.directions, columns)(row =>
        remarks(Some(own(row).map(_.id).toSet), metrics.toSet)
      ),
      Vector(labels(Label.DirectionsMean), labels(Label.DirectionsAdd))
    )

  // The activities.

  /** An activity, and its counts when it was counted. */
  private final case class Held(
      activity: Activity,
      count: Option[ActivityCount],
      mark: Vector[Label]
  )

  private def held: String =
    val rows = counted.counts.map(count =>
      Held(count.activity, Some(count), words(Marks.ofActivity(counted, count)))
    ) ++ year.incomplete.failed.map(Held(_, None, Vector(Label.NotCounted))) ++
      year.incomplete.notBegun.map(Held(_, None, Vector(Label.NotBegun)))
    val metrics = Shown.inActivities(counted.counts)
    val columns = Vector(
      Some(Column.text[Held](labels(Label.ActivityColumn))(_.activity.name)),
      Some(
        Column.text[Held](labels(Label.ProgrammeColumn))(row =>
          programmeName(row.activity.programme)
        )
      ),
      Some(
        Column.text[Held](labels(Label.DaysColumn))(row =>
          s"${row.activity.firstCounted.toString} – ${row.activity.lastCounted.toString}"
        )
      ),
      Option.when(rows.exists(_.activity.within.nonEmpty))(
        Column.optionalText[Held](labels(Label.WithinColumn))(_.activity.within.map(activityName))
      )
    ).flatten ++ metrics.map(metric => Column.text[Held](name(metric))(figure(_, metric))) ++ Option
      .when(counted.counts.exists(_.typed.nonEmpty))(
        Column.optionalText[Held](labels(Label.TypedColumn))(_.count.map(typedPart))
      )
    val empty = Option.when(rows.exists(row => metrics.exists(figure(row, _).isEmpty)))(
      labels(Label.EmptyCell)
    )
    val none = Option.when(rows.exists(_.count.isEmpty))(labels(Label.NoFigures))
    section(
      Label.ActivitiesHeading,
      grouped(rows, noted(rows, columns)(_.mark.map(labels(_)))),
      empty.toVector ++ none ++ told.ofActivities
    )

  /** The activities as a wikitable under the directions and the parts of the affiliate's report. A
    * heading tells how many activities it has and no sum, since a part's programmes may share
    * people.
    */
  private def grouped(rows: Vector[Held], columns: Columns[Held]): String =
    val directions = year.directions.map(_.direction)
    val parts = ReportPart.of(year.programmes.map(_.programme), directions)
    val out = StringWriter()
    val table = WikiTable(Style).sink(columns, out, () => ())
    def heading(style: String, name: String): Unit =
      val cell = s"! colspan=\"${columns.headers.size.toString}\"$style | "
      out.write(s"|-$LineEnd$cell${name.replace("!", "&#33;")}$LineEnd")
    def write(name: String, of: Vector[Held]): Unit =
      if of.nonEmpty then
        heading(LeftAligned, labels(Label.ActivitiesGroup, WikiTable.plain(name), of.size))
        of.foreach(table.emit)
    def of(programmes: Vector[String]) =
      rows.filter(row => programmes.contains(row.activity.programme))
    for direction <- directions do
      val own = parts.filter(_.direction == direction)
      if of(own.flatMap(_.programmes)).nonEmpty then heading("", WikiTable.plain(direction.name))
      own.foreach(part => write(part.name, of(part.programmes)))
    val known = parts.flatMap(_.programmes).toSet
    write(labels(Label.NoProgramme), rows.filterNot(row => known(row.activity.programme)))
    table.finish()
    out.toString

  /** Nothing for a figure that the activity's rows do not give. */
  private def figure(row: Held, metric: Metric): String =
    val value = row.count.flatMap(_.value(metric))
    if Shown.applies(row.activity, metric, value) then number(value, None)
    else ""

  private def typedPart(count: ActivityCount): String =
    Metric
      .inOrder(count.typed.keySet)
      .map(metric => s"${name(metric)}: ${count.typed(metric).toString}")
      .mkString(NumberSeparator)

  // The retention.

  /** Nothing when there is no cohort. */
  private def retention: String =
    val cohorts = counted.retention
    val text = RetentionText(cohorts, labels, today)
    if cohorts.followed.isEmpty && cohorts.failed.isEmpty then ""
    else
      section(
        Label.RetentionHeading,
        if text.rows.isEmpty then "" else table(text.rows, text.columns)(text.remarks),
        text.notes(of => quoted(of.map(_.name)))
      )

  // The rules.

  private def compared: String =
    val rows = counted.counts.flatMap(count => count.comparisons.map(count.activity.name -> _))
    def by(rule: RuleName, value: String, n: Int) =
      s"${n.toString}: ${RuleText.of(rule, value, labels).getOrElse(value)}"
    val columns = Vector(
      Column.text[(String, Comparison)](labels(Label.ActivityColumn))((name, _) => name),
      Column.text[(String, Comparison)](labels(Label.RuleColumn))((_, of) =>
        RuleText.of(of.rule, labels).getOrElse(of.rule.id)
      ),
      Column.text[(String, Comparison)](labels(Label.ComparedColumn))((_, of) =>
        name(if of.rule == RuleName.New then Metric.NewEditors else Metric.Editors)
      ),
      Column.text[(String, Comparison)](labels(Label.ByRuleColumn))((_, of) =>
        by(of.rule, of.value, of.byValue)
      ),
      Column.text[(String, Comparison)](labels(Label.ByOtherColumn))((_, of) =>
        by(of.rule, of.compare, of.byCompare)
      )
    )
    if rows.isEmpty then ""
    else
      section(
        Label.ComparedHeading,
        table(rows, columns)(_ => Vector.empty),
        Vector(labels(Label.ComparedMeans))
      )

  private final case class SettingRow(of: String, rule: String, means: String, builtIn: Boolean)

  /** The settings of this year's activities. */
  private def settings: String =
    val leftOut = counted.leftOut.map((activity, _) => activity.id -> activity.name).toMap
    val scopes = programmeNames ++ activityNames +
      (RuleBook.Everything -> labels(Label.Everything))
    val rows = for
      (scope, id, value, builtIn) <- rules.used
      rule <- RuleName.of(id)
      if counted.tellsRule(id)
      what <- RuleText.of(rule, labels)
      // Of an activity left out no other rule was used.
      of <- scopes.get(scope).orElse(leftOut.get(scope).filter(_ => rule == RuleName.Year))
    yield SettingRow(of, what, RuleText.of(rule, value, labels).getOrElse(value), builtIn)
    val columns = Vector(
      Column.text[SettingRow](labels(Label.ScopeColumn))(_.of),
      Column.text[SettingRow](labels(Label.RuleColumn))(_.rule),
      Column.text[SettingRow](labels(Label.SettingColumn))(_.means)
    )
    val activities = counted.counts.map(_.activity)
    val (inFiles, others) =
      activities.filter(_.hasHashtag).partition(counted.findsTagsInFiles)
    val otherHashtags = counted.source match
      case ReadSource.Api      => Label.ByHashtag
      case ReadSource.Replicas => Label.ByHashtagInReplicas
    val sources = activities.filter(_.asksForSources)
    val withSource = sources.filter(rules.of(_).tagged.value == TaggedRule.Source)
    val named = activities.filter(_.hasNamedEditors)
    val divided = activities.filter(_.lacksDays)
    val proofread =
      counted.counts.filterNot(_.notProofread).map(_.activity).filter(_.proofreadWikis.nonEmpty)
    section(
      Label.RulesHeading,
      table(rows, columns)(row => Option.when(!row.builtIn)(labels(Label.Changed)).toVector),
      Vector(labels(Label.NotPeople)) ++
        Option.when(inFiles.nonEmpty)(
          labels(Label.ByHashtagInFiles, quoted(inFiles.map(_.name)))
        ) ++
        Option.when(others.nonEmpty)(labels(otherHashtags, quoted(others.map(_.name)))) ++
        Option.when(sources.nonEmpty)(
          labels(Label.SourcesMean, quoted(sources.map(_.name)))
        ) ++
        Option.when(withSource.nonEmpty)(
          labels(Label.OnlyWithSource, quoted(withSource.map(_.name)))
        ) ++
        Option.when(named.nonEmpty)(labels(Label.ByName, quoted(named.map(_.name)))) ++
        Option.when(proofread.nonEmpty)(
          labels(Label.ByProofreading, quoted(proofread.map(_.name)))
        ) ++
        Option.when(divided.nonEmpty)(labels(Label.OnlyTheirDays, quoted(divided.map(_.name))))
    )

  private def end: String =
    val zone = counted.zone.getOrElse(ZoneOffset.UTC)
    val ofOtherDays =
      counted.counts.flatMap(_.notes).collect { case Note.DecisionsOfOtherDays(n) => n }.sum
    val lines = Vector(
      Some(
        labels(
          Label.DecisionsApplied,
          counted.counts.map(_.decisionsApplied).sum,
          counted.counts.map(_.decisionsIdle).sum
        )
      ),
      Option.when(ofOtherDays > 0)(labels(Label.DecisionsOfOtherDays, ofOtherDays)),
      Some(
        labels(
          Label.CountedOn,
          day(counted.countedOn, zone),
          counted.zone.fold("UTC")(_.getId)
        )
      ),
      counted.oldestAnswer.map(at => labels(Label.OldestAnswer, day(at, zone)))
    )
    section(
      Label.DecisionsHeading,
      "",
      lines.flatten ++ editsFrom :+ labels(Label.Changing)
    )

  /** The version of the edit history files, and the activities whose edits do not come from them,
    * or not all; nothing when no activity's edits come from them.
    */
  private def editsFrom: Vector[String] =
    val ofWikis =
      counted.counts.map(_.activity).filter(activity => counted.ofWikis.contains(activity.id))
    val (partly, wholly) = ofWikis.partition(activity => counted.ofFiles(activity.id))
    counted.historyOfYear.toVector.flatMap(version =>
      Vector(labels(Label.FromHistory, version.text)) ++
        Option.when(wholly.nonEmpty)(labels(Label.OfWikis, quoted(wholly.map(_.name)))) ++
        Option.when(partly.nonEmpty)(labels(Label.PartlyOfWikis, quoted(partly.map(_.name))))
    )

  // What the sections share.

  /** What is to be said beside the figures `metrics` of some programmes, or of the year without any
    * given.
    */
  private def remarks(of: Option[Set[String]], metrics: Set[Metric]): Vector[String] =
    words(Marks.of(year, of, metrics, None)).map(labels(_))

  /** The words for the marks that stand among the remarks: a bound stands with its number. */
  private def words(marks: Vector[Mark]): Vector[Label] = marks.collect {
    case Mark.Incomplete => Label.IncompleteMark
    case Mark.SoFar      => Label.SoFar
    case Mark.SeeNotes   => Label.SeeNotes
  }

  private def number(value: Option[Long], bound: Option[Bound]): String =
    bounded(value.map(_.toString), bound)

  private def bounded(value: Option[String], bound: Option[Bound]): String =
    value.fold(labels(Label.NotKnown))(n =>
      bound match
        case Some(Bound.AtLeast) => labels(Label.AtLeast, n)
        case Some(Bound.AtMost)  => labels(Label.AtMost, n)
        case None                => n
    )

  private def name(metric: Metric): String = MetricText.of(metric, labels)

  private def programmeName(id: String): String = programmeNames.getOrElse(id, id)

  /** Of whatever year. */
  private def activityName(id: String): String = year.names.getOrElse(id, id)

  private def quoted(name: String): String =
    labels(Label.Quoted, WikiTable.plain(name))

  private def quoted(names: Vector[String]): String = names.map(quoted).mkString(ListSeparator)

  private def section(heading: Label, body: String, notes: Vector[String]): String =
    sectionOf(labels(heading), body, notes)

  private def sectionOf(heading: String, body: String, notes: Vector[String]): String =
    s"== $heading ==$LineEnd$body${list(notes)}"

  private def list(lines: Vector[String]): String = lines.map(line => s"* $line$LineEnd").mkString

  /** The rows as a wikitable, with a column for the remarks when there are any. */
  private def table[R](rows: Vector[R], columns: Vector[Column[R]])(
      remarks: R => Vector[String]
  ): String = WikiTable(Style).text(noted(rows, columns)(remarks), rows)

  /** The columns, and one for the remarks when there are any. */
  private def noted[R](rows: Vector[R], columns: Vector[Column[R]])(
      remarks: R => Vector[String]
  ): Columns[R] =
    val last = Option.when(rows.exists(remarks(_).nonEmpty))(
      Column.text[R](labels(Label.RemarksColumn))(remarks(_).mkString(ListSeparator))
    )
    Columns((columns ++ last)*)

private object WikiReport:

  private val LineEnd = "\n"
  private val ListSeparator = ", "

  /** Between numbers with their names, which may hold a comma. */
  private val NumberSeparator = "; "

  /** Where a figure has no meaning: a target there is none of, or the exact count of pages. */
  private val NoFigure = "–"

  /** Of a heading within a table, so that it differs from the one above it. */
  private val LeftAligned = " style=\"text-align: left\""

  /** Not sortable, as some cells hold words. */
  private val Style = WikiTable.Options("wikitable", None, Set.empty)

  private def day(at: Instant, zone: ZoneId): String = LocalDate.ofInstant(at, zone).toString
