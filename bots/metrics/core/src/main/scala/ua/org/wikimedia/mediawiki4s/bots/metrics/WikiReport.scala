package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.{Instant, LocalDate, ZoneId, ZoneOffset}

import ua.org.wikimedia.mediawiki4s.bots.Messages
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

  private val during = today.getYear == counted.year
  private val before = today.getYear < counted.year

  private val activities: Vector[Activity] =
    counted.counts.map(_.activity) ++ year.incomplete.failed ++ year.incomplete.notBegun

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
    val doubts = (None +: year.programmes.map(row => Some(row.programme.id)))
      .exists(id => year.doubtful(id.map(Set(_))).nonEmpty)
    val failed = Option.when(lacks.failed.nonEmpty)(
      labels(
        Label.IncompleteMeans,
        labels(Label.IncompleteMark),
        quoted(lacks.failed.map(_.name)),
        lacks.failed.size
      )
    )
    val lines = Vector(
      Some(labels(Label.Intro, counted.year)),
      day,
      Option.when(before)(labels(Label.YearNotBegun)),
      Some(meaning(Label.NotKnownMeans, Label.NotKnown)),
      failed,
      about(Label.PartlyMeans, Label.IncompleteMark, lacks.inPart),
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
      metric: Metric,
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
    val withTarget = aimed.filter(_.programme.isEmpty).map(_.metric).toSet
    val others = Metric
      .inOrder(OfEveryYear ++ year.contentMetrics(None))
      .filterNot(withTarget)
      .map(metric =>
        val reached = year.method.of(metric).orElse(year.content.get(metric))
        val bound = Bound.of(metric, year.newUnknown)
        val figure = Totals.figureOf(metric, Basis.Method)
        TotalRow(metric, None, None, figure, reached, year.exact.of(metric), bound)
      )
    val columns = Vector(
      Some(Column.text[TotalRow](labels(Label.FigureColumn))(row => name(row.metric))),
      Some(
        Column.text[TotalRow](labels(Label.ProgrammeColumn))(
          _.programme.fold(labels(Label.WholeAffiliate))(programmeName)
        )
      ),
      Option.when(aimed.nonEmpty)(
        Column.text[TotalRow](labels(Label.TargetColumn))(_.target.fold(NoFigure)(_.toString))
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
          if People.Metrics(row.metric) then number(row.exact, row.bound) else NoFigure
        )
      )
    ).flatten
    val ofRows = aimed.exists(row => row.programme.nonEmpty && row.figure == Figure.Method)
    val notes = Vector(
      Option.when(ofRows)(labels(Label.ProgrammeTargets)),
      Option.when(aimed.nonEmpty && during)(labels(Label.SharesDown)),
      Some(labels(Label.MethodRounds))
    )
    section(
      if aimed.isEmpty then Label.TotalsHeading else Label.TargetsHeading,
      table(aimed ++ others, columns)(row => remarks(row.programme.map(Set(_)), Set(row.metric))),
      notes.flatten
    )

  /** The part of the target reached, in whole percents, rounded down; rounded up for a figure that
    * is at most so much, so that the share is too.
    */
  private def share(row: TotalRow): String =
    row.target
      .filter(_ > 0)
      .fold(NoFigure)(target =>
        val up = if row.bound.contains(Bound.AtMost) then target - 1 else 0L
        val percent = row.reached.map(n => ((BigInt(n) * Percent + up) / target).toString + "%")
        bounded(percent, row.bound)
      )

  private def basis(row: TotalRow): String =
    val label = row.figure match
      case Figure.Count =>
        val origins = row.programme.fold(year.origins)(id =>
          year.programmes.find(_.programme.id == id).fold(Map.empty)(_.origins)
        )
        val of = origins.getOrElse(row.metric, Set.empty)
        if !of(Origin.Typed) then Label.ByCount
        else if of(Origin.Counted) then Label.ByCountTyped
        else Label.ByTyped
      case Figure.Exact | Figure.ExactAccounts => Label.ByExact
      case Figure.Method | Figure.Sum          => Label.ByMethod
    labels(label)

  // The people.

  private def people: String =
    def column(label: Label)(of: Metric => Option[Long]) =
      Column.text[Metric](labels(label))(metric =>
        number(of(metric), Bound.of(metric, year.newUnknown))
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
        if newShown then Label.NewUnknown else Label.NewNotKnown,
        year.newUnknown
      )
    )
    section(
      Label.PeopleHeading,
      table(OfPeople, columns)(metric => remarks(None, Set(metric))),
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
    val others = Metric.inOrder(
      typedOnly.toSet ++ rows.flatMap(row => year.contentMetrics(Some(row.programme.id)))
    )
    val columns = Vector(
      Column.text[ProgrammeRow](labels(Label.ProgrammeColumn))(_.programme.name),
      Column.text[ProgrammeRow](labels(Label.OverlapColumn))(row => plain(row.programme.overlap))
    ) ++ (OfPeople ++ others).map(metric =>
      Column.text[ProgrammeRow](name(metric))(row =>
        val value = row.figures.of(metric).orElse(row.content.get(metric))
        number(value, Bound.of(metric, row.newUnknown))
      )
    )
    val elsewhere = year.partsElsewhere.map(of =>
      labels(
        Label.PartElsewhere,
        quoted(of.part.name),
        quoted(of.whole.name),
        quoted(programmeName(of.whole.programme))
      )
    )
    val people = for
      row <- rows
      of <- row.peopleNotAdded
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
    val tooLow = Option.when(year.overlapTooLow.nonEmpty)(
      labels(Label.OverlapTooLow, quoted(year.overlapTooLow.map(_.name)))
    )
    section(
      Label.ProgrammesHeading,
      table(rows, columns)(row =>
        val id = row.programme.id
        val empty = Option.when(!counted.counts.exists(_.activity.programme == id))(
          labels(Label.NoActivity)
        )
        empty.toVector ++ remarks(Some(Set(id)), OfPeople.toSet ++ others)
      ),
      Vector(labels(Label.RowsMean), labels(Label.RowsDoNotAdd)) ++ tooLow ++ elsewhere ++ people
    )

  /** The organisers and the partnerships, those that some programme has. */
  private def typedOnly: Vector[Metric] =
    Vector(Metric.Organisers, Metric.Partnerships).filter(metric =>
      year.programmes.exists(_.figures.of(metric).nonEmpty)
    )

  /** The coefficients of each direction and what they give, so that a reader can work the method
    * out from the programmes.
    */
  private def directions: String =
    def own(row: DirectionRow) =
      year.programmes.map(_.programme).filter(_.direction == row.direction.id)
    val columns = Vector(
      Column.text[DirectionRow](labels(Label.DirectionColumn))(_.direction.name),
      Column.text[DirectionRow](labels(Label.ProgrammesColumn))(
        own(_).map(_.name).mkString(ListSeparator)
      ),
      Column.text[DirectionRow](labels(Label.PeopleByColumn))(row => plain(row.direction.people)),
      Column.text[DirectionRow](labels(Label.OrganisersByColumn))(row =>
        plain(row.direction.organisers)
      ),
      Column.text[DirectionRow](labels(Label.PartnershipsByColumn))(row =>
        plain(row.direction.partnerships)
      ),
      Column.text[DirectionRow](labels(Label.PartnershipsToColumn))(
        _.direction.partnershipsTo.toString
      )
    ) ++ (OfPeople ++ typedOnly).map(metric =>
      Column.text[DirectionRow](name(metric))(row =>
        number(row.figures.of(metric), Bound.of(metric, row.newUnknown))
      )
    )
    section(
      Label.DirectionsHeading,
      table(year.directions, columns)(row =>
        remarks(Some(own(row).map(_.id).toSet), OfPeople.toSet ++ typedOnly)
      ),
      Vector(labels(Label.DirectionsMean), labels(Label.DirectionsAdd))
    )

  private def plain(coefficient: BigDecimal): String =
    coefficient.bigDecimal.stripTrailingZeros.toPlainString

  // The activities.

  /** An activity, and its counts when it was counted. */
  private final case class Held(
      activity: Activity,
      count: Option[ActivityCount],
      mark: Vector[Label]
  )

  private def held: String =
    val rows = counted.counts.map(count =>
      val partly = Option.when(count.activity.isCountedInPart || count.notProofread)(
        Label.IncompleteMark
      )
      val open = Option.when(counted.notFinal.contains(count.activity.id))(Label.SoFar)
      Held(count.activity, Some(count), partly.toVector ++ open)
    ) ++ year.incomplete.failed.map(Held(_, None, Vector(Label.NotCounted))) ++
      year.incomplete.notBegun.map(Held(_, None, Vector(Label.NotBegun)))
    val found = counted.counts.flatMap(count =>
      (count.metrics + Metric.Files).filter(count.value(_).nonEmpty)
    )
    val metrics = Metric.inOrder(People.Metrics ++ found)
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
      table(rows, columns)(_.mark.map(labels(_))),
      empty.toVector ++ none ++ heldNotes(metrics)
    )

  /** Nothing for a figure that the activity's rows do not give. */
  private def figure(row: Held, metric: Metric): String =
    val value = row.count.flatMap(_.value(metric))
    if value.isEmpty && !ActivityCount.isAsked(row.activity, metric) then ""
    else number(value, None)

  private def typedPart(count: ActivityCount): String =
    Metric
      .inOrder(count.typed.keySet)
      .map(metric => s"${name(metric)}: ${count.typed(metric).toString}")
      .mkString(NumberSeparator)

  private def heldNotes(metrics: Vector[Metric]): Vector[String] =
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
    val notAdded = year.partsNotAdded.map(number =>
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
    val tooLow = year.typedTooLow.map(number =>
      labels(
        Label.TypedTooLow,
        written(number.metric),
        quoted(number.activity.name)
      )
    )
    val own = metrics.collect {
      case own @ (Metric.Other(_) | Metric.Edits | Metric.PagesValidated(_)) =>
        written(own)
    }
    val measures = Option.when(own.nonEmpty)(
      labels(Label.OwnMeasures, own.mkString(ListSeparator))
    )
    parts.toVector ++ added ++ notAdded ++ people ++ tooLow ++ measures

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
      if rule != RuleName.Year || counted.isAcrossYears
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
    val (inFiles, byTool) =
      activities.filter(_.hasHashtag).partition(counted.findsTagsInFiles)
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
        Option.when(byTool.nonEmpty)(labels(Label.ByHashtag, quoted(byTool.map(_.name)))) ++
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
    * or not all; nothing when the run read no files.
    */
  private def editsFrom: Vector[String] =
    val ofWikis =
      counted.counts.map(_.activity).filter(activity => counted.ofWikis.contains(activity.id))
    val (partly, wholly) = ofWikis.partition(activity => counted.ofFiles(activity.id))
    counted.history.toVector.map(version => labels(Label.FromHistory, version.text)) ++
      Option.when(wholly.nonEmpty)(labels(Label.OfWikis, quoted(wholly.map(_.name)))) ++
      Option.when(partly.nonEmpty)(labels(Label.PartlyOfWikis, quoted(partly.map(_.name))))

  // What the sections share.

  /** What is to be said beside the figures `metrics` of some programmes, or of the year without any
    * given.
    */
  private def remarks(of: Option[Set[String]], metrics: Set[Metric]): Vector[String] =
    Vector(
      Option.when(year.isIncomplete(of, metrics))(Label.IncompleteMark),
      Option.when(year.isOpen(of))(Label.SoFar),
      Option.when(year.doubtful(of).exists(metrics))(Label.SeeNotes)
    ).flatten.map(labels(_))

  private def number(value: Option[Long], bound: Option[Bound]): String =
    bounded(value.map(_.toString), bound)

  private def bounded(value: Option[String], bound: Option[Bound]): String =
    value.fold(labels(Label.NotKnown))(n =>
      bound match
        case Some(Bound.AtLeast) => labels(Label.AtLeast, n)
        case Some(Bound.AtMost)  => labels(Label.AtMost, n)
        case None                => n
    )

  private def name(metric: Metric): String = metric match
    case Metric.Participants            => labels(Label.Participants)
    case Metric.Editors                 => labels(Label.Editors)
    case Metric.NewEditors              => labels(Label.NewEditors)
    case Metric.ReturningEditors        => labels(Label.ReturningEditors)
    case Metric.NonEditors              => labels(Label.NonEditors)
    case Metric.Files                   => labels(Label.Files)
    case Metric.Objects                 => labels(Label.Objects)
    case Metric.ObjectsFirst            => labels(Label.ObjectsFirst)
    case Metric.Organisers              => labels(Label.Organisers)
    case Metric.Partnerships            => labels(Label.Partnerships)
    case Metric.Edits                   => labels(Label.HashtagEdits)
    case Metric.PagesCreated(project)   => labels(Label.PagesCreated, named(project))
    case Metric.PagesImproved(project)  => labels(Label.PagesImproved, named(project))
    case Metric.PagesValidated(project) => labels(Label.PagesValidated, named(project))
    case Metric.Other(id)               => id

  /** The name for a text outside a table, whose cells are made safe by the table. */
  private def written(metric: Metric): String = WikiTable.plain(name(metric))

  private def named(project: String): String =
    Label.values.find(_.key == s"$ProjectKey$project").fold(project)(labels(_))

  private def programmeName(id: String): String = programmeNames.getOrElse(id, id)

  /** Of whatever year. */
  private def activityName(id: String): String = year.names.getOrElse(id, id)

  private def quoted(name: String): String =
    labels(Label.Quoted, WikiTable.plain(name))

  private def quoted(names: Vector[String]): String = names.map(quoted).mkString(ListSeparator)

  private def section(heading: Label, body: String, notes: Vector[String]): String =
    s"== ${labels(heading)} ==$LineEnd$body${list(notes)}"

  private def list(lines: Vector[String]): String = lines.map(line => s"* $line$LineEnd").mkString

  /** The rows as a wikitable, with a column for the remarks when there are any. */
  private def table[R](rows: Vector[R], columns: Vector[Column[R]])(
      remarks: R => Vector[String]
  ): String =
    val noted = Option.when(rows.exists(remarks(_).nonEmpty))(
      Column.text[R](labels(Label.RemarksColumn))(remarks(_).mkString(ListSeparator))
    )
    WikiTable(Style).text(Columns((columns ++ noted)*), rows)

private object WikiReport:

  private val LineEnd = "\n"
  private val ListSeparator = ", "

  /** Between numbers with their names, which may hold a comma. */
  private val NumberSeparator = "; "

  /** Where a figure has no meaning: a target there is none of, or the exact count of pages. */
  private val NoFigure = "–"

  private val Percent = 100
  private val ProjectKey = "metrics-project-"

  /** Not sortable, as some cells hold words. */
  private val Style = WikiTable.Options("wikitable", None, Set.empty)

  private val OfPeople = Metric.inOrder(People.Metrics)

  /** What a year shows also when it is not known. */
  private val OfEveryYear: Set[Metric] =
    People.Metrics + Metric.Organisers + Metric.Partnerships

  private def day(at: Instant, zone: ZoneId): String = LocalDate.ofInstant(at, zone).toString
