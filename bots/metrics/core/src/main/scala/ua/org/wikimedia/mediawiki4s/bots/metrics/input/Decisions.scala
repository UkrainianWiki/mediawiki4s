package ua.org.wikimedia.mediawiki4s.bots.metrics.input

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.bots.metrics.report.Report
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns, ReadError, Record, Tsv}

/** What a person says of one account, whatever the rule says: it counts, or it is left out. */
enum Verdict(val word: String):
  case Count extends Verdict("count")
  case LeaveOut extends Verdict("leave-out")

object Verdict:

  def of(word: String): Option[Verdict] = values.find(_.word == word)

/** An account on which a rule's value and a value compared with it disagree. `value` and `compare`
  * are the two settings, `byValue` and `byCompare` whether each counts the account.
  *
  * For [[RuleName.Named]] they are the word by which the register names editors and what the edits
  * were searched for, or that the account is a bot on the wiki of the works: it counts all the
  * same.
  */
final case class Difference(
    activity: String,
    rule: RuleName,
    account: String,
    value: String,
    compare: String,
    byValue: Boolean,
    byCompare: Boolean,
    detail: String
)

/** What a person wrote on one account for one rule of one activity: a verdict, a reason, or both.
  * Only a decision with a verdict changes a count. One with a reason alone is a note, kept from run
  * to run.
  */
final case class Decision(
    activity: String,
    rule: RuleName,
    account: String,
    verdict: Option[Verdict],
    reason: String
)

/** The whole of a differences file, to be shown and written again. `mark` is its leading line that
  * says the run was incomplete, with its end, or empty. `hasMore` says that the file holds what
  * [[text]] would not: other comments, columns of a person's own, a row whose difference is not a
  * whole one, or a row a person began, with text in `activity`, `rule` or `account` and neither a
  * difference nor a decision or reason (an account to be decided later, a note in the first cell, a
  * comment that does not start the line or that a spreadsheet saved in quotes).
  */
final case class DifferencesFile(
    mark: String,
    differences: Vector[Difference],
    decisions: Vector[Decision],
    hasMore: Boolean
):

  /** The file's text as a run writes it, after the mark. */
  def text: String = mark + Decisions.table(differences, decisions)

  /** The file with `decision` in the place of the one of its activity, rule and account, or after
    * the others when there is none; with neither a verdict nor a reason it takes that one away. The
    * reason is held as it will be read again, on one line. The account is as [[AccountName.normal]]
    * writes it. It judges nothing: the caller keeps out a verdict on the rule `named`, which a run
    * would refuse.
    */
  def decided(decision: Decision): DifferencesFile =
    val of = Decisions.key(decision)
    val held = decision.copy(reason = Decisions.onOneLine(decision.reason))
    val says = held.verdict.isDefined || !held.reason.isBlank
    val at = decisions.indexWhere(Decisions.key(_) == of)
    val changed =
      if !says then decisions.filterNot(Decisions.key(_) == of)
      else if at < 0 then decisions :+ held
      else decisions.updated(at, held)
    copy(decisions = changed)

/** The TSV file of differences, in which a person writes decisions. It is read again by the next
  * run, so what a person wrote is kept from run to run.
  */
object Decisions:

  import InputFile.{No, Yes, cell, problem}

  private val ActivityColumn = "activity"
  private val RuleColumn = "rule"
  private val AccountColumn = "account"
  private val ValueColumn = "value"
  private val CompareColumn = "compare"
  private val ByValueColumn = "by_value"
  private val ByCompareColumn = "by_compare"
  private val DetailColumn = "detail"
  private val DecisionColumn = "decision"
  private val ReasonColumn = "reason"

  private val Required = Vector(ActivityColumn, RuleColumn, AccountColumn, DecisionColumn)

  /** The columns that say which account, activity and rule a row is on. */
  private val KeyColumns = Vector(ActivityColumn, RuleColumn, AccountColumn)

  /** The columns that only a difference fills. */
  private val DifferenceColumns =
    Vector(ValueColumn, CompareColumn, ByValueColumn, ByCompareColumn, DetailColumn)

  private val ReasonSeparator = "; "

  /** What a cell cannot hold: [[Tsv]] writes a space for each. */
  private val Breaks = "[\t\r\n]".r

  /** The rules that a row may be on. */
  private[metrics] val Rules: Vector[RuleName] =
    Vector(
      RuleName.PhotoPerson,
      RuleName.New,
      RuleName.Improved,
      RuleName.Tagged,
      RuleName.Named
    )

  /** A line of the file: a difference with its decision, or a decision with no difference now. */
  private final case class Line(
      activity: String,
      rule: RuleName,
      account: String,
      difference: Option[Difference],
      decision: Option[Decision]
  )

  private val Written = Columns[Line](
    Column.text(ActivityColumn)(_.activity),
    Column.text(RuleColumn)(_.rule.id),
    Column.text(AccountColumn)(_.account),
    Column.optionalText(ValueColumn)(_.difference.map(_.value)),
    Column.optionalText(CompareColumn)(_.difference.map(_.compare)),
    Column.optionalText(ByValueColumn)(_.difference.map(found => yesOrNo(found.byValue))),
    Column.optionalText(ByCompareColumn)(_.difference.map(found => yesOrNo(found.byCompare))),
    Column.optionalText(DetailColumn)(_.difference.map(_.detail)),
    Column.optionalText(DecisionColumn)(_.decision.flatMap(_.verdict).map(_.word)),
    Column.optionalText(ReasonColumn)(_.decision.map(_.reason))
  )

  /** The names of the file's columns. */
  private[metrics] def ColumnNames: Vector[String] = Written.headers

  /** The decisions of `file`, one for each account, activity and rule, in the order of their first
    * rows; a row with neither a `decision` nor a `reason` gives none. Or why the file cannot be
    * read.
    */
  def read(file: Path): Checked[Vector[Decision]] = contents(file).map(_.decisions)

  /** `decisions` with the accounts' names as `names` reads them, one for each account, activity and
    * rule as [[read]] gives them; or the activity and rule of each account that has two verdicts.
    */
  private[metrics] def named(
      decisions: Vector[Decision],
      names: TypedNames
  ): Either[Vector[(String, RuleName)], Vector[Decision]] =
    val read = decisions.map(decision =>
      decision.copy(account = names.name(decision.account).getOrElse(decision.account))
    )
    val same = read.groupBy(key)
    val keys = read.map(key).distinct
    val differing = keys.filter(of => same(of).flatMap(_.verdict).distinct.sizeIs > 1)
    if differing.isEmpty then Right(keys.map(of => one(same(of))))
    else Left(differing.map((activity, rule, _) => (activity, rule)).distinct)

  /** The whole of `file`: its decisions as [[read]] gives them, and a difference for each row that
    * holds a whole one. It refuses the files that [[read]] refuses, and no others.
    */
  def contents(file: Path): Checked[DifferencesFile] =
    InputFile
      .content(file, Required, ColumnNames, "the decisions cannot be read")
      .flatMap(contents)

  /** As the other [[contents]], of the `bytes` that `file` held when they were read. */
  private[metrics] def contents(file: Path, bytes: Array[Byte]): Checked[DifferencesFile] =
    InputFile.content(file, bytes, Required, ColumnNames).flatMap(contents)

  private def contents(content: InputFile.Content): Checked[DifferencesFile] =
    decisions(content.records).map { decisions =>
      val told = content.records.filter(row => DifferenceColumns.exists(cell(row, _).nonEmpty))
      val found = told.map(difference)
      val mark = content.lines.headOption.filter(_.startsWith(Report.MarkStart))
      val others = content.lines.drop(mark.size).exists(InputFile.isComment)
      DifferencesFile(
        mark.fold("")(_ + "\n"),
        found.flatten,
        decisions,
        others || found.contains(None) || content.records.exists(isBegun) ||
          hasOwnColumns(content)
      )
    }

  private def decisions(records: Vector[Record]): Checked[Vector[Decision]] =
    val rows = records
      .filter(row => cell(row, DecisionColumn).nonEmpty || cell(row, ReasonColumn).nonEmpty)
      .map(record => record -> decision(record))
    val decided = rows.flatMap((record, read) => read.toOption.map(record -> _))
    val same = decided.groupBy((_, decision) => key(decision))
    val problems =
      rows.flatMap((_, read) => read.left.getOrElse(Vector.empty)) ++
        same.values.flatMap(contradictions)
    if problems.isEmpty then
      val keys = decided.map((_, decision) => key(decision)).distinct
      Right(keys.map(of => one(same(of).map((_, decision) => decision))))
    else Left(problems.sortBy(_.line))

  /** Whether a person began the row: it says which account, activity or rule it is on, or holds a
    * note there, and has neither a difference nor a decision or reason, so [[table]] would drop it.
    */
  private def isBegun(record: Record): Boolean =
    def holds(columns: Vector[String]) = columns.exists(cell(record, _).nonEmpty)
    holds(KeyColumns) && !holds(DifferenceColumns :+ DecisionColumn :+ ReasonColumn)

  /** Whether the header names a column the bot does not write, or a row holds a cell beyond it. */
  private def hasOwnColumns(content: InputFile.Content): Boolean =
    val width = content.header.size
    !content.header.forall(ColumnNames.contains) || content.lines
      .filterNot(InputFile.isComment)
      .exists(InputFile.split(_).drop(width).exists(!_.isBlank))

  /** The difference of a row; `None` when the row does not hold a whole one. */
  private def difference(record: Record): Option[Difference] =
    def filled(column: String) = InputFile.filled(record, column).toOption
    def is(column: String) = cell(record, column) match
      case Yes => Some(true)
      case No  => Some(false)
      case _   => None
    for
      activity <- filled(ActivityColumn)
      rule <- ruleOf(record)
      account <- accountOf(record)
      value <- filled(ValueColumn)
      compare <- filled(CompareColumn)
      byValue <- is(ByValueColumn)
      byCompare <- is(ByCompareColumn)
    yield Difference(
      activity,
      rule,
      account,
      value,
      compare,
      byValue,
      byCompare,
      cell(record, DetailColumn)
    )

  /** The file's text: a row for each difference, with the decision on it, then a row for each
    * decision that no difference matches now.
    */
  def table(differences: Vector[Difference], decisions: Vector[Decision]): String =
    val decided = decisions.map(decision => key(decision) -> decision).toMap
    val found = differences.map(difference =>
      Line(
        difference.activity,
        difference.rule,
        difference.account,
        Some(difference),
        decided.get(key(difference))
      )
    )
    val differing = differences.map(key).toSet
    val kept = decisions
      .filterNot(decision => differing(key(decision)))
      .map(decision =>
        Line(decision.activity, decision.rule, decision.account, None, Some(decision))
      )
    Tsv.text(Written, found ++ kept)

  /** What tells the decisions and differences on one account for one rule of one activity. */
  private[metrics] def key(decision: Decision): (String, RuleName, String) =
    (decision.activity, decision.rule, decision.account)

  private[metrics] def key(difference: Difference): (String, RuleName, String) =
    (difference.activity, difference.rule, difference.account)

  /** `reason` as a cell gives it back. */
  private[metrics] def onOneLine(reason: String): String =
    Breaks.replaceAllIn(reason, " ").trim

  private def yesOrNo(is: Boolean): String = if is then Yes else No

  /** The rule of a row, when it is one a person can decide on. */
  private def ruleOf(record: Record): Option[RuleName] =
    RuleName.of(cell(record, RuleColumn)).filter(Rules.contains)

  private def accountOf(record: Record): Option[String] =
    AccountName.normal(cell(record, AccountColumn))

  /** The messages quote no cell: they stay free of names and reasons. */
  private def decision(record: Record): Checked[Decision] =
    val activity = Some(cell(record, ActivityColumn))
      .filter(_.nonEmpty)
      .toRight(problem(record, ActivityColumn, "a decision without an activity"))
    val rule = ruleOf(record).toRight(
      problem(record, RuleColumn, "a decision is on photo-person, new, improved or tagged")
    )
    val account =
      accountOf(record).toRight(problem(record, AccountColumn, "a decision without an account"))
    val word = cell(record, DecisionColumn)
    val verdict =
      if rule.contains(RuleName.Named) && word.nonEmpty then
        Left(problem(record, DecisionColumn, "take the name off the list instead"))
      else
        Either.cond(
          word.isEmpty || Verdict.of(word).isDefined,
          Verdict.of(word),
          problem(record, DecisionColumn, "decision is count, leave-out or empty")
        )
    (activity, rule, account, verdict) match
      case (Right(of), Right(on), Right(who), Right(says)) =>
        Right(Decision(of, on, who, says, cell(record, ReasonColumn)))
      case _ => Left(Vector(activity, rule, account, verdict).flatMap(_.left.toOption))

  /** The rows of one account, activity and rule whose verdict is not that of the first row with
    * one.
    */
  private def contradictions(rows: Vector[(Record, Decision)]): Vector[ReadError] =
    val verdicts =
      rows.flatMap((record, decision) => decision.verdict.map(verdict => record -> verdict))
    for
      (first, decided) <- verdicts.take(1)
      (record, verdict) <- verdicts.drop(1)
      if verdict != decided
    yield problem(
      record,
      DecisionColumn,
      s"line ${first.line.toString} decides otherwise for this account, activity and rule"
    )

  /** One decision of the rows that do not differ: their verdict, if any has one, and each reason
    * given.
    */
  private def one(same: Vector[Decision]): Decision =
    val reasons = same.map(_.reason).filter(_.nonEmpty).distinct
    val verdict = same.flatMap(_.verdict).headOption
    same.head.copy(verdict = verdict, reason = reasons.mkString(ReasonSeparator))
