package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.temporal.ChronoUnit.SECONDS
import java.time.{Instant, LocalDate, ZoneId}

import ua.org.wikimedia.mediawiki4s.bots.Messages
import ua.org.wikimedia.mediawiki4s.dumps.history.HistoryVersion
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns, Tsv}

/** What a run of `year` counted, the register's days in `zone` or, without one, in UTC: the
  * activities' counts in the register's order, the activities that failed, each with why, and those
  * that had not begun. `notFinal` has, by id, the activities that had not ended when they were
  * counted or when an answer used for them was read, each with when the oldest was.
  * `unknownDecisions` is how many decisions are on no activity of the register, and
  * `uncountedDecisions` how many on one of it that was not counted. `rules` are the settings used,
  * as [[RuleBook.used]] gives them, and `oldestAnswer` is when the oldest answer of a wiki that was
  * used was read.
  *
  * `history` is the version of the edit history files when the run had some to read, also when no
  * activity that needs them could be counted. `ofFiles` are then the ids of the activities whose
  * edits were read from them, and `ofWikis` has, by id, the wikis whose edits an activity counted
  * was given by the wiki itself or the hashtag tool: all its wikis, or those without files.
  */
final case class Counted(
    year: Int,
    zone: Option[ZoneId],
    counts: Vector[ActivityCount],
    failed: Vector[(Activity, String)],
    notBegun: Vector[Activity],
    notFinal: Map[String, Option[Instant]],
    unknownDecisions: Int,
    uncountedDecisions: Int,
    rules: Vector[(String, String, String, Boolean)],
    countedOn: Instant,
    oldestAnswer: Option[Instant],
    history: Option[HistoryVersion],
    ofFiles: Set[String],
    ofWikis: Map[String, Vector[String]]
):

  /** Whether every edit with a hashtag of `activity` was looked for in the files. */
  private[metrics] def findsTagsInFiles(activity: Activity): Boolean =
    ofFiles(activity.id) &&
      !activity.hashtagWikis.exists(ofWikis.getOrElse(activity.id, Vector.empty).contains)

  /** The line that each of the report's files begins with when an activity failed: a comment, which
    * the bot skips when it reads the file again.
    */
  def mark: String = Report.mark(incomplete.failed)

  /** The activities that the year's totals lack or may still change by. */
  def incomplete: Incomplete = Incomplete(
    failed.map((activity, _) => activity),
    notBegun,
    counts.map(_.activity).filter(activity => notFinal.contains(activity.id)),
    counts.map(_.activity).filter(_.isCountedInPart)
  )

/** The report's texts. Only [[people]] names accounts. */
object Report:

  private[metrics] def mark(failed: Vector[Activity]): String =
    if failed.isEmpty then ""
    else s"# incomplete: not counted: ${failed.map(_.id).mkString(", ")}\n"

  /** The year as wikitext, in the language of `labels`: its totals against the targets, its people
    * in three figures, the programmes, the activities, what other rules would give, the rules, the
    * number of decisions and the date. `today` tells whether the year is still going on.
    */
  def wiki(
      year: YearCount,
      counted: Counted,
      rules: RuleBook,
      labels: Messages,
      today: LocalDate
  ): String = WikiReport(year, counted, rules, labels, today).text

  /** The totals of the year and of its programmes as data. */
  def totals(year: YearCount): String =
    mark(year.incomplete.failed) + Tsv.text(Totals.columns(year), Totals.of(year))

  private val ActivityColumn = "activity"
  private val NameColumn = "name"
  private val ProgrammeColumn = "programme"
  private val StartColumn = "start"
  private val EndColumn = "end"
  private val WithinColumn = "within"
  private val FinalColumn = "final"
  private val TypedColumn = "typed"
  private val AccountColumn = "account"
  private val CountsAsColumn = "counts_as"

  /** The names of the columns that a file of the report always has, beside those of the metrics. */
  private[metrics] val ColumnNames: Set[String] = Set(
    ActivityColumn,
    NameColumn,
    ProgrammeColumn,
    StartColumn,
    EndColumn,
    WithinColumn,
    FinalColumn,
    TypedColumn,
    AccountColumn,
    CountsAsColumn
  ) ++ Decisions.ColumnNames

  /** One row for each activity counted: what was counted and what was typed, together, and an empty
    * cell where a figure is not known. The column `final` says whether the activity was over when
    * it was read, and `typed` which part was typed.
    */
  def activities(counted: Counted): String =
    val columns = Vector(
      Column.text[ActivityCount](ActivityColumn)(_.activity.id),
      Column.text[ActivityCount](NameColumn)(_.activity.name),
      Column.text[ActivityCount](ProgrammeColumn)(_.activity.programme),
      Column.text[ActivityCount](StartColumn)(_.activity.start.toString),
      Column.text[ActivityCount](EndColumn)(_.activity.end.toString),
      Column.optionalText[ActivityCount](WithinColumn)(_.activity.within),
      Column.text[ActivityCount](FinalColumn)(count =>
        if counted.notFinal.contains(count.activity.id) then InputFile.No else InputFile.Yes
      )
    ) ++ metrics(counted.counts).map(metric =>
      Column.optionalLong[ActivityCount](metric.id)(_.value(metric))
    ) :+
      Column.optionalText[ActivityCount](TypedColumn)(typedPart)
    counted.mark + Tsv.text(Columns(columns*), counted.counts)

  /** One row for each account of each activity, with what it counts as: the id of the metric. */
  def people(counted: Counted): String =
    val rows = counted.counts.flatMap { count =>
      (count.editors ++ count.signedUp).toVector.sorted.map { account =>
        val as =
          if count.newEditors(account) then Metric.NewEditors
          else if count.editors(account) then Metric.ReturningEditors
          else Metric.NonEditors
        Person(count.activity.id, account, as)
      }
    }
    val columns = Columns[Person](
      Column.text(ActivityColumn)(_.activity),
      Column.text(AccountColumn)(_.account),
      Column.text(CountsAsColumn)(_.as.id)
    )
    counted.mark + Tsv.text(columns, rows)

  /** What a person needs to read the figures by: when they were counted, by which rules, and what
    * was left out of each activity. It names no account.
    */
  def notes(counted: Counted, keptEarlier: Option[String]): String =
    val days =
      counted.zone.fold("UTC, as no time zone was given")(zone => s"the time zone ${zone.getId}")
    val when = Vector(
      s"Year ${counted.year.toString}. Days are in $days.",
      s"Counted on ${second(counted.countedOn)}."
    ) ++
      counted.oldestAnswer.map(at => s"The oldest answer used was read on ${second(at)}.") ++
      Option.when(counted.unknownDecisions > 0)(
        "Decisions for an activity that the register does not have: " +
          counted.unknownDecisions.toString
      ) ++
      Option.when(counted.uncountedDecisions > 0)(
        "Decisions for an activity of the register that this run did not count (it failed, has " +
          s"not begun or is of another year): ${counted.uncountedDecisions.toString}"
      ) ++
      keptEarlier.map(name =>
        "The earlier local/differences.tsv held decisions or notes that this run does not " +
          s"have as they were. It is kept as $name."
      )
    val rules = "Rules used:" +: counted.rules.map { (scope, rule, value, builtIn) =>
      val of = if scope.isEmpty then "" else s" ($scope)"
      val changed = if builtIn then "" else ", not the built-in value"
      s"- $rule$of = $value$changed"
    }
    val notBegun = Option
      .when(counted.notBegun.nonEmpty)(
        s"Not begun yet, so not counted: ${counted.notBegun.map(_.id).mkString(", ")}"
      )
      .toVector
    val counts = counted.counts.map(count =>
      val open = counted.notFinal.get(count.activity.id).map(notFinal(count.activity, _))
      heading(count.activity) +: (open.toVector ++ editsFrom(counted, count.activity) ++ said(
        count
      ))
    )
    val failed =
      counted.failed.map((activity, why) => Vector(heading(activity), s"- Not counted: $why"))
    val blocks = Vector(when, rules, notBegun).filter(_.nonEmpty) ++ counts ++ failed
    counted.mark + blocks.map(_.map(_ + "\n").mkString).mkString("\n")

  private final case class Person(activity: String, account: String, as: Metric)

  private def second(at: Instant): String = at.truncatedTo(SECONDS).toString

  private def heading(activity: Activity): String = s"${activity.id}: ${activity.name}"

  private def notFinal(activity: Activity, oldest: Option[Instant]): String =
    val why = oldest.fold("after this count.")(at =>
      s"and the oldest answer used for it was read on ${second(at)}."
    )
    s"- Not final: it ends on ${activity.end.toString}, $why"

  /** Where the activity's edits come from; nothing when the run read no files. */
  private def editsFrom(counted: Counted, activity: Activity): Vector[String] =
    val files = counted.history
      .filter(_ => counted.ofFiles(activity.id))
      .map(version => s"- Edits: from the edit history files of version ${version.text}.")
    val wikis = counted.ofWikis
      .get(activity.id)
      .map(of =>
        s"- Edits on ${of.mkString(", ")}: read from the wiki, not from the edit history files."
      )
    files.toVector ++ wikis

  private def said(count: ActivityCount): Vector[String] =
    val decisions = Vector(s"- Decisions applied: ${count.decisionsApplied.toString}") ++
      Option.when(count.decisionsIdle > 0)(
        s"- Decisions that changed nothing: ${count.decisionsIdle.toString}"
      )
    val newUnknown = Option.when(count.newUnknown > 0)(
      "- Editors typed without new_editors, so it is not known how many of the activity's " +
        s"editors are new or returning: ${count.newUnknown.toString}"
    )
    val compared = count.comparisons.map { comparison =>
      val whom = if comparison.rule == RuleName.New then "new editors" else "editors"
      s"- Compared, ${comparison.rule.id}: $whom ${comparison.byValue.toString} by " +
        s"${comparison.value}, ${comparison.byCompare.toString} by ${comparison.compare}"
    }
    decisions ++ newUnknown ++ compared ++ count.notes.map(note =>
      s"- ${words(note, count.activity)}"
    )

  /** What `note` means for the activity's figures. */
  private def words(note: Note, activity: Activity): String = note match
    case Note.NothingFound(line) =>
      val wlx = activity.sources.exists(source =>
        source.line == line && (source.reading match
          case Reading.Wlx(_, _) => true
          case _                 => false)
      )
      if wlx then s"Line ${line.toString} of the register: wlx rows are not counted yet."
      else s"Line ${line.toString} of the register gave nothing: check its wiki and value."
    case Note.Subcategories(line, n) =>
      s"Line ${line.toString} of the register: the pages of the category's subcategories " +
        s"are not counted. Subcategories: ${n.toString}"
    case Note.Bots(n)         => s"Bots, left out of the people: ${n.toString}"
    case Note.Unregistered(n) =>
      "IP addresses and temporary accounts, and works that only they would have been counted " +
        s"for, left out of the people: ${n.toString}"
    case Note.Hidden(n) =>
      s"Works by a name the wiki hides, which make nobody an editor: ${n.toString}"
    case Note.Redirects(n) => s"Redirects listed or tagged, not counted as pages: ${n.toString}"
    case Note.Missing(n)   =>
      val what =
        if activity.hasHashtag then "Articles listed, or pages with tagged edits, that do not exist"
        else "Listed articles that do not exist"
      s"$what, not counted: ${n.toString}"
    case Note.OtherPages(n) =>
      s"Listed pages that are no article, file or person, not counted: ${n.toString}"
    case Note.NoFile(n) =>
      s"Listed file pages without a file of their own, not counted: ${n.toString}"
    case Note.CreatedAfter(n) =>
      s"Listed articles begun after the activity, not counted: ${n.toString}"
    case Note.CreatedOutsidePeriod(n) =>
      "Articles listed as created but begun outside the activity's days, counted as created (many " +
        s"may mean a wrong date in the register): ${n.toString}"
    case Note.ImprovedUnedited(n) =>
      "Articles counted as improved without an edit in the activity's days, reverted edits and " +
        s"undos aside: ${n.toString}"
    case Note.UndatedFiles(n) =>
      s"Files without a date, counted as files but making nobody an editor: ${n.toString}"
    case Note.FilesOutsidePeriod(n) =>
      "Files uploaded outside the activity's days, counted as files but making nobody an " +
        s"editor (many may mean a wrong date in the register): ${n.toString}"
    case Note.NewnessUnknown(n) =>
      "Editors of whom it is not known whether they are new (no registration date, no unified " +
        s"account or no wiki to look up), not counted as new: ${n.toString}"
    case Note.UnknownAccounts(n) =>
      "Accounts the activity's wikis do not know (a misspelt name, perhaps), none counted as " +
        s"new: ${n.toString}"
    case Note.NamedEditors(n) =>
      s"Editors named by the register, whatever is found of their work: ${n.toString}"
    case Note.SignedUpOnly(n) =>
      "Accounts that signed up and made no article, file or tagged edit that counts: " +
        n.toString
    case Note.ToolLacks(line, n) =>
      s"Line ${line.toString} of the register: edits with the hashtag that the wiki has and the " +
        "hashtag tool lacks or has under an earlier name, at least (they count; somebody who made " +
        s"only edits that it lacks and did not sign up is not found): ${n.toString}"
    case Note.TaggersUnknown(line, n) =>
      s"Line ${line.toString} of the register: accounts that the hashtag tool names and the wiki " +
        "does not have (renamed since, perhaps; the tool's names are also of the day before and " +
        s"the day after), whose edits are not read: ${n.toString}"
    case Note.TaggedElsewhere(n) =>
      "Pages with tagged edits that are no articles any more, left out of the articles: " +
        n.toString
    case Note.Unsized(n) =>
      "Articles whose edits were read from the wiki, as the edit history files lack the size of a " +
        s"change: ${n.toString}"
    case Note.TaggedUndone(n) =>
      "Edits with a hashtag that were reverted or restore an earlier text, among the edits but " +
        s"making nobody an editor and no article: ${n.toString}"

  /** The metrics that have a column: the usual ones, and what an activity types or counts beside
    * them.
    */
  private def metrics(counts: Vector[ActivityCount]): Vector[Metric] =
    val usual = People.Metrics ++ Set(Metric.Organisers, Metric.Partnerships, Metric.Files)
    Metric.inOrder(usual ++ counts.flatMap(_.metrics))

  private def typedPart(count: ActivityCount): Option[String] =
    val parts = count.typed.toVector
      .map((metric, value) => s"${metric.id}=${value.toString}")
      .sorted
    Option.when(parts.nonEmpty)(parts.mkString("; "))
