package ua.org.wikimedia.mediawiki4s.bots.metrics.report

import java.nio.file.Path
import java.time.temporal.ChronoUnit.SECONDS
import java.time.{Instant, LocalDate, ZoneId}

import ua.org.wikimedia.mediawiki4s.bots.Messages
import ua.org.wikimedia.mediawiki4s.bots.metrics.count.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.ReadSource
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{Failure, FailureKind}
import ua.org.wikimedia.mediawiki4s.dumps.history.HistoryVersion
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns, Record, Tsv}

/** What a run of `year` counted, the register's days in `zone` or, without one, in UTC: the
  * activities' counts in the register's order, the activities that failed or that a person skipped,
  * each with why, and those that had not begun. `leftOut` have days in the year and count whole in
  * another, which each has beside it. `notFinal` has, by id, the activities that had not ended when
  * they were counted or when an answer used for them was read, each with when the oldest was; one
  * whose objects are by a page that wlx wrote before its end is not final either ([[isNotFinal]]).
  * `unknownDecisions` is how many decisions are on no activity of the register, and
  * `uncountedDecisions` how many on one of it that was not counted. `rules` are the settings used,
  * as [[RuleBook.used]] gives them, and `oldestAnswer` is when the oldest answer of a wiki that was
  * used was read.
  *
  * `history` is the version of the edit history files when the run had some to read, also when no
  * activity that needs them could be counted. `ofFiles` are then the ids of the activities whose
  * edits were read from them, and `ofWikis` has, by id, the wikis whose edits an activity counted
  * was given by the wiki itself or the hashtag tool: all its wikis, or those without files.
  * `retention` has the cohorts, of this year's activities and of last year's, which are in none of
  * the figures. `prefixesLeft` is what is not known of the names in the input files, and `source`
  * where the wikis were read.
  */
final case class Counted(
    year: Int,
    zone: Option[ZoneId],
    counts: Vector[ActivityCount],
    failed: Vector[(Activity, Failure)],
    notBegun: Vector[Activity],
    leftOut: Vector[(Activity, Int)],
    notFinal: Map[String, Option[Instant]],
    unknownDecisions: Int,
    uncountedDecisions: Int,
    rules: Vector[(String, String, String, Boolean)],
    countedOn: Instant,
    oldestAnswer: Option[Instant],
    history: Option[HistoryVersion],
    ofFiles: Set[String],
    ofWikis: Map[String, Vector[String]],
    retention: Cohorts,
    prefixesLeft: PrefixesLeft,
    source: ReadSource
):

  /** Whether something was to be counted, or somebody followed, and could not be, so that a new
    * count may do it.
    */
  private[metrics] def hasFailures: Boolean = failed.nonEmpty || retention.failed.nonEmpty

  /** Whether a person skipped something of it, so that it is of a part of the year alone. */
  private[metrics] def isPartial: Boolean =
    (failed ++ retention.failed).exists((_, why) => why.kind == FailureKind.Skipped)

  /** Whether the rule `year` says something of the year's activities: one of them crosses the new
    * year, or is a part of one that does.
    */
  private[metrics] def isAcrossYears: Boolean =
    val chosen = counts.map(_.activity) ++ failed.map((activity, _) => activity) ++ notBegun
    leftOut.nonEmpty || chosen.exists(activity =>
      activity.crossesNewYear || activity.share.nonEmpty || !activity.touches(year)
    )

  /** Whether the activity's figures may still change, as it was not over when it was counted or
    * when something used for it was made.
    */
  private[metrics] def isNotFinal(count: ActivityCount): Boolean =
    count.isNotFinal(notFinal.contains(count.activity.id))

  /** Whether the pages that the editors of `count` proofread were looked for in the files. */
  private[metrics] def isProofreadFromFiles(count: ActivityCount): Boolean =
    count.activity.proofreadWikis.nonEmpty && !count.notProofread

  /** The version of the files when edits of this year's activities came from them, pages proofread
    * included. A run may have read them for last year's cohorts alone.
    */
  private[metrics] def historyOfYear: Option[HistoryVersion] =
    history.filter(_ =>
      counts.exists(count =>
        ofFiles(count.activity.id) || isProofreadFromFiles(count) || hasSomeProofread(count)
      )
    )

  /** Whether the year has pages of a Wikisource from `count`, though not all that were proofread
    * there are known.
    */
  private def hasSomeProofread(count: ActivityCount): Boolean =
    val on = count.activity.proofreadWikis.toSet
    (count.created ++ count.validated).exists(page => on(page.wiki))

  /** Whether the report is to tell the setting of the rule `id`: the rules `year` and `tagged` only
    * where they say something.
    */
  private[metrics] def tellsRule(id: String): Boolean =
    if id == RuleName.Year.id then isAcrossYears
    else id != RuleName.Tagged.id || counts.exists(_.activity.asksForSources)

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
    counts.filter(isNotFinal).map(_.activity),
    counts.filter(_.pictured.objects.isEmpty).map(_.activity),
    counts
      .filter(count => count.pictured.objects.nonEmpty && count.pictured.first.isEmpty)
      .map(_.activity),
    counts.filter(_.notProofread).map(_.activity),
    failedAs(FailureKind.Waiting),
    failedAs(FailureKind.Skipped)
  )

  private def failedAs(kind: FailureKind): Vector[Activity] =
    failed.collect { case (activity, why) if why.kind == kind => activity }

/** The report's texts. Only [[people]] names accounts. */
object Report:

  /** How the mark of an incomplete run begins. */
  private[metrics] val MarkStart = "# incomplete"

  private[metrics] def mark(failed: Vector[Activity]): String =
    if failed.isEmpty then ""
    else s"$MarkStart: not counted: ${failed.map(_.id).mkString(", ")}\n"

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

  /** Two rows for each cohort, its new editors and the others: how many they are, and how many of
    * them edited in each window. A small group has neither. It names no account.
    */
  def retention(cohorts: Cohorts): String =
    mark(cohorts.failed.map((activity, _) => activity)) + RetentionText.table(cohorts)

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
    * cell where a figure is not known. The days are those counted. The column `final` says whether
    * the activity was over when it was read, and `typed` which part was typed.
    */
  def activities(counted: Counted): String =
    val columns = Vector(
      Column.text[ActivityCount](ActivityColumn)(_.activity.id),
      Column.text[ActivityCount](NameColumn)(_.activity.name),
      Column.text[ActivityCount](ProgrammeColumn)(_.activity.programme),
      Column.text[ActivityCount](StartColumn)(_.activity.firstCounted.toString),
      Column.text[ActivityCount](EndColumn)(_.activity.lastCounted.toString),
      Column.optionalText[ActivityCount](WithinColumn)(_.activity.within),
      Column.text[ActivityCount](FinalColumn)(count =>
        if counted.isNotFinal(count) then InputFile.No else InputFile.Yes
      )
    ) ++ metrics(counted.counts).map(metric =>
      Column.optionalLong[ActivityCount](metric.id)(_.value(metric))
    ) :+
      Column.optionalText[ActivityCount](TypedColumn)(typedPart)
    counted.mark + Tsv.text(Columns(columns*), counted.counts)

  /** One row for each account of each activity, with what it counts as: the id of the metric. */
  def people(counted: Counted): String =
    val columns = Columns[Person](
      Column.text(ActivityColumn)(_.activity),
      Column.text(AccountColumn)(_.account),
      Column.text(CountsAsColumn)(_.as.id)
    )
    counted.mark + Tsv.text(columns, counted.counts.flatMap(peopleOf))

  /** Whom one activity counted, by their names. */
  private[metrics] def peopleOf(count: ActivityCount): Vector[Person] =
    (count.editors ++ count.signedUp).toVector.sorted.map { account =>
      val as =
        if count.newEditors(account) then Metric.NewEditors
        else if count.editors(account) then Metric.ReturningEditors
        else Metric.NonEditors
      Person(count.activity.id, account, as)
    }

  /** What an account of an activity may count as. */
  private[metrics] val PeopleCountAs: Vector[Metric] =
    Vector(Metric.NewEditors, Metric.ReturningEditors, Metric.NonEditors)

  /** The rows that [[people]] wrote to `file`; `None` when they cannot be read. */
  private[metrics] def readPeople(file: Path): Option[Vector[Person]] =
    val columns = Vector(ActivityColumn, AccountColumn, CountsAsColumn)
    InputFile
      .ofReport(file, columns, MarkStart)
      .map(_.map(person))
      .filter(_.forall(_.nonEmpty))
      .map(_.flatten)

  private def person(record: Record): Option[Person] =
    for
      activity <- InputFile.filled(record, ActivityColumn).toOption
      account <- InputFile.filled(record, AccountColumn).toOption
      as <- PeopleCountAs.find(_.id == InputFile.cell(record, CountsAsColumn))
    yield Person(activity, account, as)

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
      Option.when(counted.source == ReadSource.Replicas)(FromReplicas) ++
      Option.when(counted.unknownDecisions > 0)(
        "Decisions for an activity that the register does not have: " +
          counted.unknownDecisions.toString
      ) ++
      Option.when(counted.uncountedDecisions > 0)(
        "Decisions for an activity of the register that this run did not count (it failed, has " +
          s"not begun or is of another year): ${counted.uncountedDecisions.toString}"
      ) ++
      counted.prefixesLeft.lines ++
      keptEarlier.map(name =>
        "The earlier local/differences.tsv held decisions or notes that this run does not " +
          s"have as they were. It is kept as $name."
      )
    val leftOut = Option
      .when(counted.leftOut.nonEmpty)(
        "With days in this year and counted whole in another, by the rule year:" +:
          counted.leftOut.map { (activity, year) =>
            val whole = activity.within.fold("")(id => s", with $id, of which it is a part")
            s"- ${activity.id}: ${year.toString}$whole"
          }
      )
      .toVector
      .flatten
    val used = counted.rules.filter((_, rule, _, _) => counted.tellsRule(rule))
    val rules = "Rules used:" +: used.map { (scope, rule, value, builtIn) =>
      val of = if scope.isEmpty then "" else s" ($scope)"
      val changed = if builtIn then "" else ", not the built-in value"
      s"- $rule$of = $value$changed"
    }
    val notBegun = Option
      .when(counted.notBegun.nonEmpty)(
        s"Not begun yet, so not counted: ${counted.notBegun.map(notBegunName).mkString(", ")}"
      )
      .toVector
    val counts = counted.counts.map(count =>
      heading(count.activity) +: notesOf(counted, count).map(note => s"- $note")
    )
    val failed =
      counted.failed.map((activity, of) => Vector(heading(activity), s"- Not counted: ${of.why}"))
    val retention = RetentionText.notes(counted.retention)
    val blocks =
      Vector(when, leftOut, rules, notBegun, retention).filter(_.nonEmpty) ++ counts ++ failed
    counted.mark + blocks.map(_.map(_ + "\n").mkString).mkString("\n")

  /** What is told of an activity that was counted, a line each. It names no account. */
  private[metrics] def notesOf(counted: Counted, count: ActivityCount): Vector[String] =
    val open = counted.notFinal.get(count.activity.id).map(notFinal(count.activity, _))
    val written = count.pictured.beforeEnd.map(at =>
      s"Not final: it ends on ${count.activity.end.toString}, and the revision of its contest's " +
        s"page is of ${second(at)}."
    )
    val edits = editsFrom(counted, count.activity) ++ proofreadFrom(counted, count)
    acrossYears(counted, count) ++ open.orElse(written) ++ edits ++ said(count)

  /** An account of an activity, and the metric it counts as. */
  private[metrics] final case class Person(activity: String, account: String, as: Metric)

  private val FromReplicas =
    "Accounts, categories, templates, who uploaded files and the edits that are not in the " +
      "history files are read from the wikis' replicas, which have neither an account that a block " +
      "hides nor the edits on a page deleted since. The authors that file pages name, and the " +
      "edits of an article of which a text was hidden, are read from the wikis."

  private def second(at: Instant): String = at.truncatedTo(SECONDS).toString

  private def heading(activity: Activity): String = s"${activity.id}: ${activity.name}"

  private def notFinal(activity: Activity, oldest: Option[Instant]): String =
    val why = oldest.fold("after this count.")(at =>
      s"and the oldest answer used for it was read on ${second(at)}."
    )
    val end = if activity.lastCounted == activity.end then "it ends" else "the days counted end"
    s"Not final: $end on ${activity.lastCounted.toString}, $why"

  private def notBegunName(activity: Activity): String =
    val days = activity.share
      .filter(_ => activity.lacksDays)
      .fold("")(share => s" (its days of ${share.year.toString})")
    activity.id + days

  /** How an activity across the new year, or a part of one, is counted, and by what other rule it
    * would be otherwise.
    */
  private def acrossYears(counted: Counted, count: ActivityCount): Vector[String] =
    val activity = count.activity
    val ofEnd = "With end it counts whole in the year of its last day"
    val ofStart = "start it counts whole in the year of its first day"
    val byDays = "and with days in each year by its days there."
    def whole(day: String, rule: YearRule) =
      s"Across the new year: counted whole here, in the year of its $day day, by the rule year " +
        s"= ${rule.text}."
    def inPart =
      val otherwise =
        if activity.within.isEmpty then s" $ofEnd, and with start in that of its first." else ""
      val of = activity.within.fold("")(id => s" of $id")
      s"Across the new year: only its days from ${activity.firstCounted.toString} to " +
        s"${activity.lastCounted.toString} are counted here, by the rule year = " +
        s"${YearRule.Days.text}$of; the notes below mean these days. Who is new is told by its " +
        s"first day, ${activity.start.toString}. What each person did is judged in each year by " +
        "itself, so somebody who added 600 bytes to an article in each of two years passes " +
        s"added:1000 in neither.$otherwise"
    val how =
      if activity.lacksDays then Some(inPart)
      else if activity.share.nonEmpty then None
      else if !activity.crossesNewYear && activity.touches(counted.year) then None
      else
        val ofWhole = activity.within.map(id =>
          s"A part of $id: it is counted whole here, in the year of that activity."
        )
        ofWhole.orElse(
          Some(
            if activity.end.getYear == counted.year then
              s"${whole("last", YearRule.End)} With $ofStart, $byDays"
            else s"${whole("first", YearRule.Start)} $ofEnd, $byDays"
          )
        )
    val typed = Option.when(activity.lacksDays && count.typed.nonEmpty)(
      "Numbers typed in for it are taken as typed, not divided among its years."
    )
    Vector(how, typed).flatten

  /** Where the activity's edits come from; nothing when the run read no files. */
  private def editsFrom(counted: Counted, activity: Activity): Vector[String] =
    val files = counted.history
      .filter(_ => counted.ofFiles(activity.id))
      .map(version => s"Edits: from the edit history files of version ${version.text}.")
    val wikis = counted.ofWikis
      .get(activity.id)
      .map(of => s"Edits on ${of.mkString(", ")}: not read from the edit history files.")
    files.toVector ++ wikis

  /** Which files the pages proofread come from, and what is not among them. */
  private def proofreadFrom(counted: Counted, count: ActivityCount): Option[String] =
    counted.history
      .filter(_ => counted.isProofreadFromFiles(count))
      .map(version =>
        s"Pages proofread: from the edit history files of version ${version.text}, without " +
          "pages deleted since and hidden names."
      )

  private def said(count: ActivityCount): Vector[String] =
    val decisions = Vector(s"Decisions applied: ${count.decisionsApplied.toString}") ++
      Option.when(count.decisionsIdle > 0)(
        idle(count.decisionsIdle)
      )
    val newUnknown = Option.when(count.newUnknown > 0)(
      "Editors typed without new_editors, so it is not known how many of the activity's " +
        s"editors are new or returning: ${count.newUnknown.toString}"
    )
    val compared = count.comparisons.map { comparison =>
      val whom = if comparison.rule == RuleName.New then "new editors" else "editors"
      s"Compared, ${comparison.rule.id}: $whom ${comparison.byValue.toString} by " +
        s"${comparison.value}, ${comparison.byCompare.toString} by ${comparison.compare}"
    }
    decisions ++ newUnknown ++ compared ++ count.notes.map(
      words(_, count.activity)
    )

  /** That `decisions` were made and changed nothing. */
  private[metrics] def idle(decisions: Int): String =
    s"Decisions that changed nothing: ${decisions.toString}"

  /** What `note` means for the activity's figures. */
  private[metrics] def words(note: Note, activity: Activity): String = note match
    case Note.NothingFound(line) =>
      s"Line ${line.toString} of the register gave nothing: check its wiki and value."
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
    case Note.ArticlesOfOtherYears(n) =>
      "Listed articles that nobody created or improved on the days counted here, not counted (they " +
        s"may count in another year): ${n.toString}"
    case Note.FilesOfOtherYears(n) =>
      "Files dated in another year, not counted here (they may count in that year): " +
        n.toString
    case Note.DecisionsOfOtherDays(n) =>
      "Decisions to count somebody, not applied, as they have no edit on the days counted here " +
        s"and no work that counts here: ${n.toString}"
    case Note.UndatedFiles(n) =>
      s"Files without a date, counted as files but making nobody an editor: ${n.toString}"
    case Note.FilesOutsidePeriod(n) =>
      "Files uploaded outside the activity's days, counted as files but making nobody an " +
        s"editor (many may mean a wrong date in the register): ${n.toString}"
    case Note.NewnessUnknown(n) =>
      "Editors of whom it is not known whether they are new (no date of the unified account, no " +
        s"unified account or no wiki to look up), not counted as new: ${n.toString}"
    case Note.UnknownAccounts(n) =>
      "Accounts the activity's wikis do not know (a misspelt name, perhaps), none counted as " +
        s"new: ${n.toString}"
    case Note.NamedEditors(n) =>
      s"Editors named by the register, whatever is found of their work: ${n.toString}"
    case Note.NamedWithoutEdit(n) =>
      s"Named as editors and without an edit on the wiki ${activity.onDays}, " +
        s"${NamedEdits.AsFar}: ${n.toString}"
    case Note.NamedOnlyDeleted(n) =>
      s"Named as editors, whose only edits on the wiki ${activity.onDays} ${NamedEdits.Deleted}: " +
        n.toString
    case Note.NamedUnchecked(n, all) =>
      val whom = if all then "" else s" for some of them: ${n.toString}"
      s"Whether those named as editors edited was not checked$whom"
    case Note.NamedOutsideWorks(n) =>
      s"Named as editors and without an edit on a page of the works ${activity.onDays}, " +
        s"${NamedEdits.AsFarOnWorks}: ${n.toString}"
    case Note.NamedWorksDeleted(n) =>
      s"Named as editors, whose only edits on pages of the works ${activity.onDays} " +
        s"${NamedEdits.Deleted}: ${n.toString}"
    case Note.NotProofread =>
      "Pages proofread were not counted: only the edit history files tell of them, and they were " +
        "not read for this activity"
    case Note.NoProofreading(line, wiki) =>
      s"Line ${line.toString} of the register: $wiki has no proofreading (the extension " +
        "ProofreadPage is not installed there), so the pages proofread are not known"
    case Note.BeforeLevels =>
      "Pages proofread are not known: the activity began before 3 December 2021, and the edits " +
        "of Wikisource tell the levels of pages only since 2 December 2021"
    case Note.LevelUnknown(n) =>
      "Pages counted as proofread whose earlier edits tell no level, so that they may have been " +
        s"proofread before the activity: ${n.toString}"
    case Note.ValidatedUnknown(n) =>
      "Pages saved as validated with no level known before, by their first edit or after edits " +
        s"that tell none, not counted as validated: ${n.toString}"
    case Note.LeftProblematic(n) =>
      s"Pages that editors left at \"problematic\", not counted as proofread: ${n.toString}"
    case Note.RaisedBySignedUp(proofread, validated) =>
      "Pages raised only by people who signed up and are no editors by another row, not counted: " +
        s"${proofread.toString} proofread, ${validated.toString} validated"
    case Note.WorksBots(n, pages) =>
      s"Editors who are bots on the Wikisource: ${n.toString}. Pages that only they proofread or " +
        s"validated, not counted: ${pages.toString}"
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
    case Note.FirstUnknown(line, why) =>
      s"Line ${line.toString} of the register: which objects were pictured for the first time is " +
        s"not known: ${firstUnknown(why)}"
    case Note.ObjectsUnknown(line, why) =>
      s"Line ${line.toString} of the register: its objects are not known: ${why.text}"
    case Note.ObjectsNotYet(line, year) =>
      s"Line ${line.toString} of the register: the contest is not over and its page has no " +
        s"objects of ${year.toString} yet, so they are not known"
    case Note.ObjectsFrom(line, link, at) =>
      s"Line ${line.toString} of the register: its objects are read from $link, the page's " +
        s"revision of ${second(at)}"
    case Note.ObjectsOfOtherYear(line, year) =>
      s"Line ${line.toString} of the register: its objects count whole in ${year.toString}, the " +
        "year of the last day, and not here"
    case Note.Unsized(n) =>
      "Articles whose edits were not read from the edit history files, as those lack the size of a " +
        s"change: ${n.toString}"
    case Note.TaggedUndone(n) =>
      "Edits with a hashtag that were reverted or restore an earlier text, among the edits but " +
        s"making nobody an editor and no article: ${n.toString}"
    case Note.SourcesUnread(n) =>
      "Edits with a hashtag of which it is not known whether they added a source, as a text of the " +
        s"article is hidden or was deleted: ${n.toString}"
    case Note.SourcesOfNew(articles, sources) =>
      "Articles begun with a tagged edit, in neither figure of the sources added: " +
        s"${articles.toString}, with ${sources.toString} sources"
    case Note.SourcesCitedAgain(n) =>
      "Edits, among those that added a source, that only cite one the article had already: " +
        n.toString
    case Note.OnlyLinks(n) =>
      "Edits that added an external link and no source, not among those that added one: " +
        n.toString
    case Note.OnlyFootnotes(wikis) =>
      s"Sources are found only in footnotes on ${wikis.mkString(", ")}: what its articles call " +
        "their lists of literature and sources is not known to the bot"

  private def firstUnknown(why: ContestGap): String = why match
    case ContestGap.NoColumn(_) => s"${why.text}, which it has for its newest year only"
    case _                      => why.text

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
