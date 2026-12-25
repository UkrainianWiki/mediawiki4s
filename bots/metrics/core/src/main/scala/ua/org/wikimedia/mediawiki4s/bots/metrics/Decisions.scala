package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.nio.file.Path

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

  private val ReasonSeparator = "; "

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
  def read(file: Path): Checked[Vector[Decision]] =
    val read = InputFile.records(file, Required, ColumnNames, "the decisions cannot be read")
    read.flatMap { records =>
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
    }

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

  private def key(decision: Decision): (String, RuleName, String) =
    (decision.activity, decision.rule, decision.account)

  private def key(difference: Difference): (String, RuleName, String) =
    (difference.activity, difference.rule, difference.account)

  private def yesOrNo(is: Boolean): String = if is then Yes else No

  /** The messages quote no cell: they stay free of names and reasons. */
  private def decision(record: Record): Checked[Decision] =
    val activity = Some(cell(record, ActivityColumn))
      .filter(_.nonEmpty)
      .toRight(problem(record, ActivityColumn, "a decision without an activity"))
    val rule = RuleName
      .of(cell(record, RuleColumn))
      .filterNot(Set(RuleName.SmallGroup, RuleName.Year))
      .toRight(problem(record, RuleColumn, "a decision is on photo-person, new or improved"))
    val account = AccountName
      .normal(cell(record, AccountColumn))
      .toRight(problem(record, AccountColumn, "a decision without an account"))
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
