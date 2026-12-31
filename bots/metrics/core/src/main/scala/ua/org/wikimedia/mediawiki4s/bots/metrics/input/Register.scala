package ua.org.wikimedia.mediawiki4s.bots.metrics.input

import java.nio.file.{InvalidPathException, Path}
import java.time.format.DateTimeParseException
import java.time.{Instant, LocalDate, ZoneId}
import java.util.Locale

import ua.org.wikimedia.mediawiki4s.bots.metrics.count.PageKey
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.Hashtag as SummaryTag
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.Report
import ua.org.wikimedia.mediawiki4s.tables.{ReadError, Record}

/** How the pages of a category or a template count: as the organisers say, or by the first
  * revision.
  */
enum Listed:
  case Created, Improved, Auto

/** What the people whom a row names are: they signed up, or they are editors, whatever is found of
  * their work.
  */
enum PeopleAs:
  case SignedUp, Editors

/** What one row of the register reads. */
enum Reading:
  case Category(title: String, listed: Listed)
  case Template(title: String, listed: Listed)

  /** A category of user pages, which name the accounts. */
  case PeopleCategory(title: String, as: PeopleAs = PeopleAs.SignedUp)

  /** A page whose links to user and talk pages name the accounts. */
  case PeoplePage(title: String, as: PeopleAs = PeopleAs.SignedUp)

  /** The edits whose summary has the tag; with `sources` also which of them added a source to an
    * article, and how many.
    */
  case Hashtag(tag: SummaryTag, sources: Boolean = false)

  /** The accounts named in `file`. */
  case Accounts(file: Path, names: Vector[String], as: PeopleAs = PeopleAs.SignedUp)

  /** A count entered by hand. */
  case Typed(metric: Metric, value: Long)

  /** The scanned pages of a Wikisource that the activity's editors proofread: those of the works
    * that the page `works` links to, or of any work without one.
    */
  case Proofread(works: Option[String])

  /** The page of a contest's statistics that wlx writes; its year is that of the activity's last
    * day.
    */
  case Wlx(page: String)

object Reading:

  /** Whether the people whom the row names are editors. */
  private[metrics] def namesEditors(reading: Reading): Boolean = reading match
    case Reading.PeopleCategory(_, as) => as == PeopleAs.Editors
    case Reading.PeoplePage(_, as)     => as == PeopleAs.Editors
    case Reading.Accounts(_, _, as)    => as == PeopleAs.Editors
    case _                             => false

  private[metrics] def isWlx(reading: Reading): Boolean = reading match
    case Reading.Wlx(_) => true
    case _              => false

  private[metrics] def isProofread(reading: Reading): Boolean = reading match
    case Reading.Proofread(_) => true
    case _                    => false

/** A list that names an activity's editors: `source` is the register's word for its kind and `name`
  * that of the category or the page on `wiki`, or of a file, without its folder and with no wiki.
  */
final case class EditorList(source: String, name: String, wiki: String)

/** One row's source: its line, its wiki (empty for a source that reads none) and what it reads. */
final case class Source(line: Long, wiki: String, reading: Reading)

/** What `year` counts of an activity that is divided among years, together with its whole and all
  * the parts of it, whose days are from `first` to `last`: they have to agree in which year a work
  * counts, or it would be in the totals of two.
  */
final case class YearShare(year: Int, first: LocalDate, last: LocalDate):

  private[metrics] def newYear: LocalDate = LocalDate.ofYearDay(year, 1)
  private[metrics] def nextYear: LocalDate = LocalDate.ofYearDay(year + 1, 1)

  /** The time whose works count in the year. The first of the years has also what is from before
    * all the days, and the last what is from after them, so that each work counts once.
    */
  private[metrics] def ofWorks(zone: ZoneId): Period =
    def at(day: LocalDate) = day.atStartOfDay(zone).toInstant
    Period(
      if first.isBefore(newYear) then at(newYear) else Instant.MIN,
      if last.isBefore(nextYear) then Instant.MAX else at(nextYear)
    )

/** One activity of the register, from all its rows. It is held from `start` to `end`, both
  * included. An activity `within` another is shown, but not added to the sums again. When it is
  * divided among the years that it touches, `share` is what one of them counts.
  */
final case class Activity(
    id: String,
    name: String,
    programme: String,
    start: LocalDate,
    end: LocalDate,
    cohort: Boolean,
    within: Option[String],
    sources: Vector[Source],
    share: Option[YearShare] = None
):

  /** The first of its days that are counted. */
  private[metrics] def firstCounted: LocalDate =
    share.map(_.newYear).filter(_.isAfter(start)).getOrElse(start)

  /** The last of its days that are counted. */
  private[metrics] def lastCounted: LocalDate =
    share.map(_.nextYear.minusDays(1)).filter(_.isBefore(end)).getOrElse(end)

  /** Whether another year counts some of its days. */
  private[metrics] def lacksDays: Boolean = firstCounted != start || lastCounted != end

  /** When what is counted of it happened, as a note on somebody's edits says it. */
  private[metrics] def onDays: String =
    if lacksDays then "on the days counted" else "in the activity's days"

  private[metrics] def crossesNewYear: Boolean = start.getYear != end.getYear

  /** Whether it has a day in `year`. */
  private[metrics] def touches(year: Int): Boolean = start.getYear <= year && year <= end.getYear

  /** The wikis whose accounts tell who is new: those of its pages, files, hashtags and editors
    * named, or those of its sign-ups when it has none of these. Never one of a `proofread` row
    * alone, so that who is new does not depend on whether the pages can be counted.
    */
  def wikis: Vector[String] =
    val ofEditors = sources.filter(source =>
      source.reading match
        case Reading.Category(_, _) | Reading.Template(_, _) | Reading.Hashtag(_, _) => true
        case reading => Reading.namesEditors(reading)
    )
    // A file of editors may have no wiki.
    Some(wikisOf(ofEditors)).filter(_.nonEmpty).getOrElse(peopleWikis)

  /** The wikis of the rows that give people. */
  private[metrics] def peopleWikis: Vector[String] =
    wikisOf(rowsOfWork.filterNot(source => Reading.isProofread(source.reading)))

  /** The wikis of the rows but of `wlx`, whose page has numbers and nobody's work. */
  private[metrics] def workWikis: Vector[String] = wikisOf(rowsOfWork)

  private def rowsOfWork: Vector[Source] =
    sources.filterNot(source => Reading.isWlx(source.reading))

  /** The wikis whose scanned pages count for the activity when its editors proofread them. */
  private[metrics] def proofreadWikis: Vector[String] =
    wikisOf(sources.filter(source => Reading.isProofread(source.reading)))

  private def wikisOf(of: Vector[Source]): Vector[String] =
    of.map(_.wiki).filter(_.nonEmpty).distinct

  /** Whether the objects of its contests count here: they have no day, so of an activity divided
    * among years they count whole in the year of its last day.
    */
  private[metrics] def countsObjects: Boolean = share.forall(_.year == end.getYear)

  private[metrics] def hasNamedEditors: Boolean =
    sources.exists(source => Reading.namesEditors(source.reading))

  private[metrics] def hasHashtag: Boolean = hashtagWikis.nonEmpty

  /** The wikis whose edits are searched for a hashtag. */
  private[metrics] def hashtagWikis: Vector[String] =
    wikisOf(
      sources.filter(source =>
        source.reading match
          case Reading.Hashtag(_, _) => true
          case _                     => false
      )
    )

  /** The lists that name its editors, in the order of its rows. */
  private[metrics] def editorLists: Vector[EditorList] =
    sources.filter(source => Reading.namesEditors(source.reading)).collect {
      case Source(_, wiki, Reading.PeopleCategory(title, _)) =>
        EditorList(Register.PeopleCategorySource, title, wiki)
      case Source(_, wiki, Reading.PeoplePage(title, _)) =>
        EditorList(Register.PeoplePageSource, title, wiki)
      case Source(_, _, Reading.Accounts(file, _, _)) =>
        EditorList(Register.AccountsSource, file.getFileName.toString, "")
    }

  /** The wikis of the rows that ask which edits with their hashtag added a source. */
  private[metrics] def sourcesWikis: Vector[String] =
    wikisOf(
      sources.filter(source =>
        source.reading match
          case Reading.Hashtag(_, sources) => sources
          case _                           => false
      )
    )

  private[metrics] def asksForSources: Boolean = sourcesWikis.nonEmpty

  /** The wikis of the rows that name editors. */
  private[metrics] def namingWikis: Vector[String] =
    wikisOf(sources.filter(source => Reading.namesEditors(source.reading)))

  /** The wikis whose edit history files the counting has a use for: the [[editWikis]], those where
    * it looks whether the editors named made an edit, and the [[proofreadWikis]].
    */
  private[metrics] def historyWikis: Vector[String] =
    (editWikis ++ namingWikis ++ proofreadWikis).distinct

  /** The wikis whose edits the counting asks about: those of its articles and hashtags. A category
    * of Commons has files, whose edits nobody asks for.
    */
  private[metrics] def editWikis: Vector[String] =
    (articleWikis ++ hashtagWikis).distinct

  /** The wikis of the rows that list articles. */
  private def articleWikis: Vector[String] =
    wikisOf(
      sources.filter(source =>
        source.reading match
          case Reading.Category(_, _) | Reading.Template(_, _) => !PageKey.isCommons(source.wiki)
          case _                                               => false
      )
    )

  /** The wikis of the rows that may list files: Commons, or without it those of the categories. */
  private def fileWikis: Vector[String] =
    val all = wikisOf(
      sources.filter(source =>
        source.reading match
          case Reading.Category(_, _) => true
          case _                      => false
      )
    )
    Some(all.filter(PageKey.isCommons)).filter(_.nonEmpty).getOrElse(all)

  /** The wikis on which a person who decides on an account by `rule` looks at what it did: where
    * its files or articles are, where it tells who is new, or where the editors named were looked
    * for.
    */
  private[metrics] def wikisOn(rule: RuleName): Vector[String] = rule match
    case RuleName.PhotoPerson                => fileWikis
    case RuleName.New                        => wikis
    case RuleName.Improved                   => articleWikis
    case RuleName.Tagged                     => hashtagWikis
    case RuleName.Named                      => (namingWikis ++ proofreadWikis).distinct
    case RuleName.SmallGroup | RuleName.Year => Vector.empty

/** The instants of an activity's days: `until` is not in it. */
final case class Period(from: Instant, until: Instant):

  def contains(at: Instant): Boolean = !at.isBefore(from) && at.isBefore(until)

  /** Whether the period was over at `at`: nothing of it is later. By this rule the edit history
    * files cover a period, `at` being the end of what their version covers.
    */
  def isOverBy(at: Instant): Boolean = !until.isAfter(at)

  /** Whether every instant of `other` is in this period. */
  def holds(other: Period): Boolean = !other.from.isBefore(from) && !other.until.isAfter(until)

object Period:

  /** The activity's days that are counted, as they begin and end in `zone`. Whatever asks when an
    * activity is counted, over or in the edit history files asks this.
    */
  def of(activity: Activity, zone: ZoneId): Period =
    between(activity.firstCounted, activity.lastCounted, zone)

  /** All the activity's days, also those that another year counts. */
  private[metrics] def whole(activity: Activity, zone: ZoneId): Period =
    between(activity.start, activity.end, zone)

  private def between(first: LocalDate, last: LocalDate, zone: ZoneId): Period =
    Period(first.atStartOfDay(zone).toInstant, last.plusDays(1).atStartOfDay(zone).toInstant)

  /** When the day `days` before the activity's first one begins in `zone`: the real first day, in
    * whatever year the activity is counted.
    */
  def daysBefore(activity: Activity, days: Int, zone: ZoneId): Instant =
    activity.start.minusDays(days).atStartOfDay(zone).toInstant

/** The days of an activity that are counted, `period`, the `whole` of them and, for an activity
  * divided among years, the time `ofWorks` whose works count here.
  */
private[metrics] final case class CountedDays(
    period: Period,
    whole: Period,
    ofWorks: Option[Period]
):

  def isDivided: Boolean = ofWorks.nonEmpty

  /** Whether a work dated `at` counts in another year, if in any. */
  def isOfOtherYear(at: Instant): Boolean = ofWorks.exists(!_.contains(at))

private[metrics] object CountedDays:
  def of(activity: Activity, zone: ZoneId): CountedDays =
    CountedDays(
      Period.of(activity, zone),
      Period.whole(activity, zone),
      activity.share.map(_.ofWorks(zone))
    )

/** The activities of the register that count in a year, and those `leftOut`: they have days in it
  * and count whole in another year, which each has beside it.
  */
final case class OfYear(activities: Vector[Activity], leftOut: Vector[(Activity, Int)])

/** The register of activities, in the order of the file. */
final case class Register(activities: Vector[Activity]):

  private val byId = activities.map(activity => activity.id -> activity).toMap

  /** The outermost activity that `activity` is a part of, itself when it is a part of none. */
  private def outermost(activity: Activity): Activity =
    activity.within.flatMap(byId.get).fold(activity)(outermost)

  /** The parts, by id, each with the outermost activity that it is within. */
  private[metrics] def parts: Map[String, String] =
    activities.filter(_.within.nonEmpty).map(part => part.id -> outermost(part).id).toMap

  /** The activities that count in `year` by the rule `year` of `rules`. A part goes by the rule of
    * its outermost whole: it counts in the year of that one, or by its own days in the year when
    * that one is divided.
    */
  def of(year: Int, rules: RuleBook): OfYear =
    val families = activities.groupBy(outermost(_).id)
    def placed(activity: Activity): Option[Either[Int, Activity]] =
      val whole = outermost(activity)
      def wholeIn(day: LocalDate) =
        if day.getYear == year then Some(Right(activity))
        else Option.when(activity.touches(year))(Left(day.getYear))
      rules.of(whole).year match
        case YearRule.End   => wholeIn(whole.end)
        case YearRule.Start => wholeIn(whole.start)
        case YearRule.Days  =>
          Option.when(activity.touches(year))(Right(shared(activity, families(whole.id), year)))
    val chosen = activities.flatMap(activity => placed(activity).map(activity -> _))
    OfYear(
      chosen.collect { case (_, Right(counted)) => counted },
      chosen.collect { case (activity, Left(other)) => activity -> other }
    )

  /** Every year in which [[of]] counts an activity by `rules`, ascending. */
  def years(rules: RuleBook): Vector[Int] =
    val dated = activities.flatMap(activity => Vector(activity.start, activity.end)).map(_.getYear)
    dated.minOption.fold(Vector.empty) { first =>
      (first to dated.max).toVector.filter(of(_, rules).activities.nonEmpty)
    }

  /** `activity` with what `year` counts of it, when its `family` has days of several years. */
  private def shared(activity: Activity, family: Vector[Activity], year: Int): Activity =
    val first = family.map(_.start).min
    val last = family.map(_.end).max
    if first.getYear == last.getYear then activity
    else activity.copy(share = Some(YearShare(year, first, last)))

/** The register as a TSV file that staff edit: one row per source, the columns found by their
  * header. An activity with several sources has several rows with one id.
  */
object Register:

  import InputFile.{No, Yes, cell, filled, names, problem}

  private val ActivityColumn = "activity"
  private val NameColumn = "name"
  private val ProgrammeColumn = "programme"
  private val StartColumn = "start"
  private val EndColumn = "end"
  private val WikiColumn = "wiki"
  private val SourceColumn = "source"
  private val ValueColumn = "value"
  private val CountsColumn = "counts"
  private val CohortColumn = "cohort"
  private val WithinColumn = "within"

  private val CategorySource = "category"
  private val TemplateSource = "template"
  private[metrics] val PeopleCategorySource: String = "people-category"
  private[metrics] val PeoplePageSource: String = "people-page"
  private val HashtagSource = "hashtag"
  private[metrics] val AccountsSource: String = "accounts"
  private val TypedSource = "typed"
  private val WlxSource = "wlx"
  private val ProofreadSource = "proofread"

  /** The value of a `proofread` row for the pages of any work. */
  private val AnyWork = "*"

  private val OfAWiki =
    Vector(
      CategorySource,
      TemplateSource,
      PeopleCategorySource,
      PeoplePageSource,
      HashtagSource,
      ProofreadSource,
      WlxSource
    )
  private val Sources = OfAWiki ++ Vector(AccountsSource, TypedSource)

  private val Unread = "the register cannot be read"

  private val AutoCounts = "auto"
  private val CreatedCounts = "created"
  private val ImprovedCounts = "improved"
  private val SourcesCounts = "sources"
  private val EditorsCounts = Metric.Editors.id

  /** What pages proofread count as. */
  private val Proofread = Metric.PagesCreated(PageKey.Wikisource)

  private val Required = Vector(
    ActivityColumn,
    NameColumn,
    ProgrammeColumn,
    StartColumn,
    EndColumn,
    SourceColumn,
    ValueColumn
  )

  private val Optional = Vector(WikiColumn, CountsColumn, CohortColumn, WithinColumn)

  /** What a later row of an activity may say again, each with what an empty cell of the first row
    * means; `None` for a column the first row must fill.
    */
  private val Shared: Vector[(String, Option[String])] = Vector(
    NameColumn -> None,
    ProgrammeColumn -> None,
    StartColumn -> None,
    EndColumn -> None,
    CohortColumn -> Some(No),
    WithinColumn -> Some("")
  )

  /** The register of `file`, or why it cannot be read. The files a row names are beside it. The
    * messages quote no cell, since a name may be typed in any column by mistake.
    */
  def read(file: Path): Checked[Register] = records(file).flatMap(register(file, _))

  /** The files of accounts that the register of `file` names, which are not opened; none for a file
    * without a register's columns. A value that cannot be a file's name is left out.
    */
  private[metrics] def accountFiles(file: Path): Vector[Path] =
    namedAccountFiles(file).map((_, path) => path).distinct

  /** As [[accountFiles]], each with the name that its row gives it, the cell without the spaces
    * round it.
    */
  private[metrics] def namedAccountFiles(file: Path): Vector[(String, Path)] =
    records(file)
      .getOrElse(Vector.empty)
      .filter(cell(_, SourceColumn) == AccountsSource)
      .filter(cell(_, ValueColumn).nonEmpty)
      .flatMap { record =>
        val name = cell(record, ValueColumn)
        beside(file, record, name).toOption.map(name -> _)
      }
      .distinct

  /** Whether the file can be read as a table with the register's columns, whatever is wrong with
    * its rows: only then are the files of accounts known.
    */
  private[metrics] def isTable(file: Path): Boolean =
    InputFile.content(file, Required, Optional, Unread).exists(_.header.nonEmpty)

  private def records(file: Path): Checked[Vector[Record]] =
    InputFile.records(file, Required, Optional, Unread)

  private def register(file: Path, records: Vector[Record]): Checked[Register] =
    val (unnamed, named) = records.partition(cell(_, ActivityColumn).isEmpty)
    val sources = records.map(record => record.line -> source(file, record)).toMap
    val rows = named.groupBy(cell(_, ActivityColumn))
    val ids = named.map(cell(_, ActivityColumn)).distinct
    val activities =
      ids.map(id => activity(rows(id), rows(id).flatMap(row => sources(row.line).toOption)))
    val problems = Vector(
      unnamed.map(problem(_, ActivityColumn, "a row without an activity")),
      ids.filter(InputFile.isComment).map(id => commentedOut(rows(id).head)),
      sources.values.flatMap(_.left.toOption).flatten,
      records.flatMap(badCohort),
      ids.flatMap(id => disagreements(rows(id))),
      ids.flatMap(id => badNewEditors(rows(id))),
      ids.flatMap(id => badProofread(rows(id))),
      ids.flatMap(id => badObjects(rows(id))),
      activities.flatMap(_.left.toOption).flatten,
      badParts(ids.map(rows(_).head))
    ).flatten
    if problems.isEmpty then Right(Register(activities.flatMap(_.toOption)))
    else Left(problems.sortBy(_.line))

  /** The problem of an id for which every row of the activity in the report's tables, which begin
    * with it, would be a comment: the decisions on its accounts would be lost.
    */
  private def commentedOut(first: Record): ReadError =
    problem(
      first,
      ActivityColumn,
      "an activity's id cannot start with #: its rows in the report's tables would be comments"
    )

  /** The activity of its rows, described by the first of them. */
  private def activity(rows: Vector[Record], sources: Vector[Source]): Checked[Activity] =
    val first = rows.head
    val name = filled(first, NameColumn)
    val programme = Affiliate.programmeId(first, ProgrammeColumn)
    val start = date(first, StartColumn)
    val end = date(first, EndColumn).flatMap(last =>
      start.toOption
        .filter(last.isBefore)
        .map(begin =>
          problem(first, EndColumn, s"end ${last.toString} is before start ${begin.toString}")
        )
        .toLeft(last)
    )
    (name, programme, start, end) match
      case (Right(shown), Right(of), Right(from), Right(to)) =>
        val cohort = cell(first, CohortColumn) == Yes
        val within = Some(cell(first, WithinColumn)).filter(_.nonEmpty)
        val id = cell(first, ActivityColumn)
        Right(Activity(id, shown, of, from, to, cohort, within, sources))
      case _ => Left(Vector(name, programme, start, end).flatMap(_.left.toOption))

  private def date(record: Record, column: String): Either[ReadError, LocalDate] =
    filled(record, column).flatMap(text =>
      try Right(LocalDate.parse(text))
      catch
        case _: DateTimeParseException =>
          Left(problem(record, column, s"$column is not a date, as in 2025-01-31"))
    )

  private def badCohort(record: Record): Option[ReadError] =
    Option.unless(Set("", Yes, No).contains(cell(record, CohortColumn)))(
      problem(record, CohortColumn, s"cohort is $Yes, $No or empty")
    )

  /** Where a later row of an activity says other than the first. */
  private def disagreements(rows: Vector[Record]): Vector[ReadError] =
    val first = rows.head
    for
      row <- rows.tail
      (column, unsaid) <- Shared
      here = cell(row, column)
      there <- Some(cell(first, column)).filter(_.nonEmpty).orElse(unsaid)
      if here.nonEmpty && here != there
    yield problem(
      row,
      column,
      s"$column differs from line ${first.line.toString}, the first of the activity"
    )

  /** New editors are some of the editors, so an activity types them only together, and no more of
    * the first than of the second. A count that is no number is told by its own row alone.
    */
  private def badNewEditors(rows: Vector[Record]): Vector[ReadError] =
    def typing(metric: Metric) =
      rows.filter(row =>
        cell(row, SourceColumn) == TypedSource && cell(row, CountsColumn) == metric.id
      )
    def total(of: Vector[Record]): Option[Long] =
      val counts = of.map(cell(_, ValueColumn).toLongOption.filter(_ >= 0))
      Option.when(counts.forall(_.nonEmpty))(counts.flatten.sum)
    val (editors, newEditors) = (typing(Metric.Editors), typing(Metric.NewEditors))
    if editors.isEmpty then
      newEditors.map(
        problem(_, CountsColumn, "new_editors needs the editors typed for the activity too")
      )
    else
      val tooMany = for
        all <- total(editors)
        fresh <- total(newEditors)
        last <- newEditors.lastOption
        if fresh > all
      yield problem(
        last,
        ValueColumn,
        s"${fresh.toString} new_editors are more than the ${all.toString} editors typed"
      )
      tooMany.toVector

  /** Pages proofread are those of the activity's editors, whom other rows have to give, and they
    * count as the pages created on a Wikisource, which are then not typed too.
    */
  private def badProofread(rows: Vector[Record]): Vector[ReadError] =
    val (proofread, others) = rows.partition(cell(_, SourceColumn) == ProofreadSource)
    if proofread.isEmpty then Vector.empty
    else
      val alone = Option.unless(others.exists(givesEditors))(
        problem(
          proofread.head,
          SourceColumn,
          s"$ProofreadSource needs another row of the activity that names or finds its editors"
        )
      )
      val twice = others
        .filter(row =>
          cell(row, SourceColumn) == TypedSource && cell(row, CountsColumn) == Proofread.id
        )
        .map(
          problem(
            _,
            CountsColumn,
            s"${Proofread.id} is counted by the $ProofreadSource row of the activity: do not type " +
              "it too"
          )
        )
      alone.toVector ++ twice

  /** The objects of a contest are read from its page, so they are not typed too. */
  private def badObjects(rows: Vector[Record]): Vector[ReadError] =
    val counted = Set(Metric.Objects, Metric.ObjectsFirst).map(_.id)
    if !rows.exists(cell(_, SourceColumn) == WlxSource) then Vector.empty
    else
      rows
        .filter(row => cell(row, SourceColumn) == TypedSource && counted(cell(row, CountsColumn)))
        .map(row =>
          problem(
            row,
            CountsColumn,
            s"${cell(row, CountsColumn)} is counted by the $WlxSource row of the activity: do " +
              "not type it too"
          )
        )

  /** Whether the row names or finds editors. A template on Commons gives nothing, and a `wlx` row
    * gives objects alone.
    */
  private def givesEditors(row: Record): Boolean = cell(row, SourceColumn) match
    case CategorySource | HashtagSource => true
    case TemplateSource => !PageKey.isCommons(cell(row, WikiColumn).toLowerCase(Locale.ROOT))
    case PeopleCategorySource | PeoplePageSource | AccountsSource =>
      cell(row, CountsColumn) == EditorsCounts
    case _ => false

  /** The first rows whose `within` names no activity, or leads back to their own. */
  private def badParts(firsts: Vector[Record]): Vector[ReadError] =
    val ids = firsts.map(cell(_, ActivityColumn)).toSet
    val within = firsts
      .map(first => cell(first, ActivityColumn) -> cell(first, WithinColumn))
      .filter((_, whole) => whole.nonEmpty)
      .toMap
    def leadsTo(target: String, from: String, seen: Set[String]): Boolean =
      from == target ||
        !seen(from) && within.get(from).exists(leadsTo(target, _, seen + from))
    def bad(first: Record): Option[String] =
      val id = cell(first, ActivityColumn)
      within.get(id) match
        case Some(whole) if !ids(whole) => Some("within is not the id of an activity")
        case Some(whole) if leadsTo(id, whole, Set.empty) => Some("the activity is within itself")
        case _                                            => None
    firsts.flatMap(first => bad(first).map(problem(first, WithinColumn, _)))

  private def source(file: Path, record: Record): Checked[Source] =
    val word = cell(record, SourceColumn)
    val wiki = cell(record, WikiColumn).toLowerCase(Locale.ROOT)
    // A file of accounts has a wiki only for its editors, who are looked up there.
    val mayHaveWiki = word == AccountsSource && cell(record, CountsColumn) == EditorsCounts
    val at =
      if !OfAWiki.contains(word) then Right(if mayHaveWiki then wiki else "")
      else Some(wiki).filter(_.nonEmpty).toRight(problem(record, WikiColumn, s"$word needs a wiki"))
    val read = one(filled(record, SourceColumn)).flatMap(_ => reading(file, record, word))
    both(one(at), read).map((on, what) => Source(record.line, on, what))

  private def one[A](read: Either[ReadError, A]): Checked[A] = read.left.map(Vector(_))

  /** Both values, or the problems of each. */
  private def both[A, B](first: Checked[A], second: Checked[B]): Checked[(A, B)] =
    (first, second) match
      case (Right(a), Right(b)) => Right((a, b))
      case _ => Left(Vector(first, second).flatMap(_.left.getOrElse(Vector.empty)))

  private def reading(file: Path, record: Record, word: String): Checked[Reading] =
    def title = filled(record, ValueColumn)
    def pages(of: (String, Listed) => Reading) =
      both(one(title), one(listed(record))).map((name, as) => of(name, as))
    def people(of: Either[ReadError, PeopleAs => Reading]) =
      both(one(of), one(peopleAs(record))).map((read, as) => read(as))
    word match
      case CategorySource       => pages(Reading.Category(_, _))
      case TemplateSource       => pages(Reading.Template(_, _))
      case PeopleCategorySource => people(title.map(name => Reading.PeopleCategory(name, _)))
      case PeoplePageSource     => people(title.map(name => Reading.PeoplePage(name, _)))
      case HashtagSource        => hashtag(record)
      case AccountsSource       => people(title.flatMap(accounts(file, record, _)))
      case TypedSource          => typed(record)
      case WlxSource            => one(title.map(Reading.Wlx(_)))
      case ProofreadSource      => proofread(record)
      case _                    =>
        one(Left(problem(record, SourceColumn, s"source is one of ${Sources.mkString(", ")}")))

  private def listed(record: Record): Either[ReadError, Listed] =
    cell(record, CountsColumn) match
      case "" | AutoCounts => Right(Listed.Auto)
      case CreatedCounts   => Right(Listed.Created)
      case ImprovedCounts  => Right(Listed.Improved)
      case _               =>
        val words = s"$CreatedCounts, $ImprovedCounts, $AutoCounts"
        Left(problem(record, CountsColumn, s"counts is $words or empty here"))

  private def peopleAs(record: Record): Either[ReadError, PeopleAs] =
    cell(record, CountsColumn) match
      case ""            => Right(PeopleAs.SignedUp)
      case EditorsCounts => Right(PeopleAs.Editors)
      case _             =>
        Left(problem(record, CountsColumn, s"counts is $EditorsCounts or empty for people"))

  private def hashtag(record: Record): Checked[Reading] =
    val tag = filled(record, ValueColumn).flatMap(value =>
      Hashtag
        .of(value)
        .toRight(problem(record, ValueColumn, "value is not a hashtag, as in #ExampleWeek2026"))
    )
    val sources = cell(record, CountsColumn) match
      case "" | AutoCounts => Right(false)
      case SourcesCounts   =>
        val wiki = cell(record, WikiColumn).toLowerCase(Locale.ROOT)
        Either.cond(
          !PageKey.isCommons(wiki),
          true,
          problem(record, CountsColumn, "Commons has no articles to add sources to")
        )
      case _ =>
        Left(
          problem(
            record,
            CountsColumn,
            s"counts is $AutoCounts, $SourcesCounts or empty for a hashtag"
          )
        )
    both(one(tag), one(sources)).map(Reading.Hashtag(_, _))

  private def proofread(record: Record): Checked[Reading] =
    val wiki = cell(record, WikiColumn).toLowerCase(Locale.ROOT)
    val works = filled(record, ValueColumn).map(value => Some(value).filterNot(_ == AnyWork))
    val counts = Either.cond(
      cell(record, CountsColumn).isEmpty,
      (),
      problem(record, CountsColumn, s"counts is empty for $ProofreadSource")
    )
    // A row without a wiki is told by its own problem.
    val on = Either.cond(
      wiki.isEmpty || PageKey.projectOf(wiki) == PageKey.Wikisource,
      (),
      problem(
        record,
        WikiColumn,
        s"$ProofreadSource needs a Wikisource, as in en.${PageKey.Wikisource}"
      )
    )
    both(one(on), both(one(works), one(counts))).map { case (_, (of, _)) =>
      Reading.Proofread(of)
    }

  /** What is told of `id`, which names no metric for the reason `why`. It is quoted only when it is
    * a name of the bot's.
    */
  private def noMetric(id: String, why: String): String =
    if id == Metric.PagesValidatedName then
      s"$id is a metric of the bot's own, counted for $ProofreadSource: give a measure of your " +
        "own another name"
    else if Metric.lacksProject(id) then why
    else "counts is not a metric's id, as in files or pages_created:wikipedia"

  private def typed(record: Record): Checked[Reading] =
    def counts(message: String) = problem(record, CountsColumn, message)
    val id = cell(record, CountsColumn)
    val metric = Metric
      .of(id)
      .left
      .map(why => counts(noMetric(id, why)))
      .flatMap {
        case Metric.Edits =>
          Left(
            counts("edits are only counted, for a hashtag: name a measure of your own otherwise")
          )
        case Metric.EditsWithSources | Metric.SourcesAdded =>
          Left(
            counts(
              s"$id is only counted, for a hashtag with counts $SourcesCounts: name a measure of " +
                "your own otherwise"
            )
          )
        case Metric.PagesValidated(_) =>
          Left(
            counts(
              s"pages validated are only counted, for $ProofreadSource: name a measure of your " +
                "own otherwise"
            )
          )
        case of => Either.cond(of.mayBeTyped, of, counts(s"${of.id} is a sum: it is not typed"))
      }
      .flatMap {
        case Metric.Other(name) if Report.ColumnNames(name) =>
          Left(counts("counts is the name of a column of the report: name the measure otherwise"))
        case of => Right(of)
      }
    val value = cell(record, ValueColumn).toLongOption
      .filter(_ >= 0)
      .toRight(problem(record, ValueColumn, "value is not a whole number"))
    both(one(metric), one(value)).map((of, count) => Reading.Typed(of, count))

  private def accounts(
      file: Path,
      record: Record,
      name: String
  ): Either[ReadError, PeopleAs => Reading] =
    beside(file, record, name).flatMap(path =>
      names(path, "the accounts file", "the accounts file cannot be read").left
        .map(problem(record, ValueColumn, _))
        .map(listed => Reading.Accounts(path, listed, _))
    )

  /** The file or folder that a row's value names, beside the register. */
  private def beside(file: Path, record: Record, name: String): Either[ReadError, Path] =
    try Right(file.resolveSibling(name))
    catch
      case _: InvalidPathException =>
        Left(problem(record, ValueColumn, "value is not a file's name"))
