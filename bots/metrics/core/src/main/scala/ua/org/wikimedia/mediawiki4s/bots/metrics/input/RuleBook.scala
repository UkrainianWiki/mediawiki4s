package ua.org.wikimedia.mediawiki4s.bots.metrics.input

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.tables.{ReadError, Record}

/** A rule of who counts, named by its [[id]]. The rules file sets all but [[Named]], and a person
  * may decide on those that say whom to count.
  */
enum RuleName(val id: String):
  case PhotoPerson extends RuleName("photo-person")
  case New extends RuleName("new")
  case Improved extends RuleName("improved")

  /** Whom an edit with a hashtag makes an editor, where the register asks for its sources. */
  case Tagged extends RuleName("tagged")
  case SmallGroup extends RuleName("small-group")

  /** Which year an activity across the new year counts in. */
  case Year extends RuleName("year")

  /** That whoever the register names as an editor is one: nothing sets it, and only the register
    * changes whom it counts.
    */
  case Named extends RuleName("named")

object RuleName:

  def of(id: String): Option[RuleName] = values.find(_.id == id)

/** A value of the form `{word}:{number}`. */
private val Numbered = "([a-z-]+):([0-9]+)".r

/** Whose a file of a photo contest is: of the account that uploaded its first version, or of the
  * account that the author field of its page links to (the uploader where it links to none).
  */
enum PhotoPerson(val text: String):
  case Uploader extends PhotoPerson("uploader")
  case Author extends PhotoPerson("author")

object PhotoPerson:

  private[metrics] val Forms = "uploader or author"

  /** The value written as [[PhotoPerson.text]] writes it. */
  def of(text: String): Option[PhotoPerson] = values.find(_.text == text)

/** Who is a new editor of an activity, by `days` before its first day. */
enum NewRule:
  /** Registered on the activity's wiki on or after that day. */
  case Wiki(days: Int)

  /** The unified account registered on or after that day. */
  case Global(days: Int)

  /** No edit on any wiki before that day. */
  case NoEditsBefore(days: Int)

  /** The value as the rules file writes it. */
  def text: String = this match
    case Wiki(days)          => s"${NewRule.WikiWord}:${days.toString}"
    case Global(days)        => s"${NewRule.GlobalWord}:${days.toString}"
    case NoEditsBefore(days) => s"${NewRule.NoEditsWord}:${days.toString}"

object NewRule:

  private val WikiWord = "wiki"
  private val GlobalWord = "global"
  private val NoEditsWord = "no-edits-before"

  private[metrics] val Forms = "wiki:{days}, global:{days} or no-edits-before:{days}"

  /** The value written as [[NewRule.text]] writes it. */
  def of(text: String): Option[NewRule] = text match
    case Numbered(word, number) =>
      number.toIntOption.flatMap(days =>
        word match
          case WikiWord    => Some(Wiki(days))
          case GlobalWord  => Some(Global(days))
          case NoEditsWord => Some(NoEditsBefore(days))
          case _           => None
      )
    case _ => None

/** What it takes to have improved an article. Edits that were reverted, and edits that restore an
  * earlier text, never count.
  */
enum ImprovedRule:
  /** The positive size changes of the person's edits add up to at least `bytes`. */
  case Added(bytes: Long)

  /** All the size changes of the person's edits add up to at least `bytes`. */
  case Net(bytes: Long)

  /** At least `n` edits. */
  case Edits(n: Int)

  /** The value as the rules file writes it. */
  def text: String = this match
    case Added(bytes) => s"${ImprovedRule.AddedWord}:${bytes.toString}"
    case Net(bytes)   => s"${ImprovedRule.NetWord}:${bytes.toString}"
    case Edits(n)     => s"${ImprovedRule.EditsWord}:${n.toString}"

object ImprovedRule:

  private val AddedWord = "added"
  private val NetWord = "net"
  private val EditsWord = "edits"

  private[metrics] val Forms = "added:{bytes}, net:{bytes} or edits:{n}, with n at least 1"

  /** The value written as [[ImprovedRule.text]] writes it. */
  def of(text: String): Option[ImprovedRule] = text match
    case Numbered(AddedWord, bytes) => bytes.toLongOption.map(Added(_))
    case Numbered(NetWord, bytes)   => bytes.toLongOption.map(Net(_))
    case Numbered(EditsWord, n)     => n.toIntOption.filter(_ >= 1).map(Edits(_))
    case _                          => None

/** Which edits with a hashtag make their account an editor, where a row of the register asks which
  * of them added a source; elsewhere each does. Edits that were reverted, and edits that restore an
  * earlier text, never do.
  */
enum TaggedRule(val text: String):
  /** Each, however small. */
  case Tag extends TaggedRule("tag")

  /** One that added a source to an article, or began an article with one, and one of which nobody
    * could tell.
    */
  case Source extends TaggedRule("source")

object TaggedRule:

  private[metrics] val Forms = "tag or source"

  /** The value written as [[TaggedRule.text]] writes it. */
  def of(text: String): Option[TaggedRule] = values.find(_.text == text)

/** Which year an activity across the new year counts in. One within a year counts in that year by
  * each of them.
  */
enum YearRule(val text: String):
  /** Whole, in the year of its last day. */
  case End extends YearRule("end")

  /** Whole, in the year of its first day. */
  case Start extends YearRule("start")

  /** In each year that it touches, by its days in that year alone. */
  case Days extends YearRule("days")

object YearRule:

  private[metrics] val Forms = "end, start or days"

  /** The value written as [[YearRule.text]] writes it. */
  def of(text: String): Option[YearRule] = values.find(_.text == text)

/** A rule's value, the other values to count beside it, and whether the value is the built-in one.
  */
final case class Setting[A](value: A, compare: Vector[A], builtIn: Boolean):

  /** The value, then those to count beside it. */
  def all: Vector[A] = value +: compare

/** The rules of one activity. `smallGroup` is the least number of people a retention group must
  * have for its windows to be shown.
  */
final case class RuleSet(
    photoPerson: Setting[PhotoPerson],
    newEditor: Setting[NewRule],
    improved: Setting[ImprovedRule],
    tagged: Setting[TaggedRule],
    smallGroup: Int,
    year: YearRule
)

object RuleSet:

  /** The bytes of the built-in `improved` rule. Of 1, 50, 100, 200, 500 and 1000 it gave the
    * numbers of people nearest to those that two article campaigns of 2025 published; both asked
    * for at least so much.
    */
  val CalibratedBytes: Long = 1000L

  private val BuiltInSmallGroup = 10

  /** The rules where the rules file says nothing. */
  val BuiltIn: RuleSet = RuleSet(
    Setting(PhotoPerson.Uploader, Vector.empty, builtIn = true),
    Setting(NewRule.Wiki(0), Vector.empty, builtIn = true),
    Setting(ImprovedRule.Added(CalibratedBytes), Vector.empty, builtIn = true),
    Setting(TaggedRule.Tag, Vector(TaggedRule.Source), builtIn = true),
    BuiltInSmallGroup,
    YearRule.End
  )

/** One rule set for one scope: its value as written, and what it changes in a [[RuleSet]]. */
private final case class Row(
    scope: String,
    rule: RuleName,
    value: String,
    builtIn: Boolean,
    set: RuleSet => RuleSet
)

/** The rules of every activity: the built-in ones, and the rows of a rules file. A row's scope is
  * empty for everything, or a programme's or an activity's id.
  */
final class RuleBook private (rows: Vector[Row]):

  /** The activity's rules. For each rule the narrowest row wins: the activity's, else its
    * programme's, else the one for everything. A row gives the value and what to compare with it,
    * so a narrower row without `compare` compares nothing.
    */
  def of(activity: Activity): RuleSet =
    Vector(RuleBook.Everything, activity.programme, activity.id)
      .flatMap(scope => rows.filter(_.scope == scope))
      .foldLeft(RuleSet.BuiltIn)((rules, row) => row.set(rules))

  /** Whether a row has a value to compare, for whatever scope. */
  private[metrics] def compares: Boolean = rows.exists { row =>
    val rules = row.set(RuleBook.ComparingNothing)
    Vector(rules.photoPerson, rules.newEditor, rules.improved, rules.tagged)
      .exists(_.compare.nonEmpty)
  }

  /** Whether a value is compared for one of `activities`: by a row, or that of the edits with a
    * hashtag, which is compared without one where the activity asks for their sources.
    */
  private[metrics] def comparesFor(activities: Vector[Activity]): Boolean =
    compares || activities.exists(of => of.asksForSources && this.of(of).tagged.compare.nonEmpty)

  /** Every setting in use, as scope, rule, value and whether the value is the built-in one: each
    * rule for everything, then the rows of a scope in the file's order.
    */
  def used: Vector[(String, String, String, Boolean)] =
    val everything = RuleName.values.toVector.flatMap(rule =>
      rows
        .find(row => row.scope == RuleBook.Everything && row.rule == rule)
        .orElse(RuleBook.builtInRow(rule))
    )
    val scoped = rows.filter(_.scope != RuleBook.Everything)
    (everything ++ scoped).map(row => (row.scope, row.rule.id, row.value, row.builtIn))

/** The rules file, a TSV that staff edit: one row per setting, the columns found by their header.
  */
object RuleBook:

  import InputFile.{cell, problem}

  private val RuleColumn = "rule"
  private[metrics] val ScopeColumn = "scope"
  private val ValueColumn = "value"
  private val CompareColumn = "compare"

  private val Required = Vector(RuleColumn, ValueColumn)
  private val Optional = Vector(ScopeColumn, CompareColumn)

  /** The built-in rules without what they compare by themselves, so that a row's own shows. */
  private val ComparingNothing: RuleSet =
    RuleSet.BuiltIn.copy(tagged = RuleSet.BuiltIn.tagged.copy(compare = Vector.empty))

  /** The scope of a row for all activities. */
  private[metrics] val Everything = ""
  private val CompareSeparator = ','

  /** The rules without a rules file. */
  val BuiltIn: RuleBook = RuleBook(Vector.empty)

  /** The rules of `file`, or why it cannot be read. A scope must be one of `activities` or
    * `programmes`, and not both. Those of the activities that are `parts` of others, each with the
    * outermost of these, have no rule `year` of their own.
    */
  def read(
      file: Path,
      activities: Set[String],
      programmes: Set[String],
      parts: Map[String, String]
  ): Checked[RuleBook] =
    InputFile.records(file, Required, Optional, "the rules cannot be read").flatMap { records =>
      val rows = records.map(row)
      val problems = Vector(
        records.flatMap(badScope(_, activities, programmes)),
        records.flatMap(yearOfPart(_, parts)),
        rows.flatMap(_.left.getOrElse(Vector.empty)),
        setAgain(records)
      ).flatten
      if problems.isEmpty then Right(RuleBook(rows.flatMap(_.toOption)))
      else Left(problems.sortBy(_.line))
    }

  /** The built-in value of `rule`; `None` for one that the rules file does not set. */
  private def builtInRow(rule: RuleName): Option[Row] =
    val rules = RuleSet.BuiltIn
    val value = rule match
      case RuleName.PhotoPerson => Some(rules.photoPerson.value.text)
      case RuleName.New         => Some(rules.newEditor.value.text)
      case RuleName.Improved    => Some(rules.improved.value.text)
      case RuleName.Tagged      => Some(rules.tagged.value.text)
      case RuleName.SmallGroup  => Some(rules.smallGroup.toString)
      case RuleName.Year        => Some(rules.year.text)
      case RuleName.Named       => None
    value.map(Row(Everything, rule, _, builtIn = true, identity))

  private def row(record: Record): Checked[Row] =
    RuleName.of(cell(record, RuleColumn)) match
      case Some(RuleName.PhotoPerson) =>
        compared(record, RuleName.PhotoPerson, PhotoPerson.Forms, PhotoPerson.of, _.text)(
          RuleSet.BuiltIn.photoPerson.value,
          (rules, setting) => rules.copy(photoPerson = setting)
        )
      case Some(RuleName.New) =>
        compared(record, RuleName.New, NewRule.Forms, NewRule.of, _.text)(
          RuleSet.BuiltIn.newEditor.value,
          (rules, setting) => rules.copy(newEditor = setting)
        )
      case Some(RuleName.Improved) =>
        compared(record, RuleName.Improved, ImprovedRule.Forms, ImprovedRule.of, _.text)(
          RuleSet.BuiltIn.improved.value,
          (rules, setting) => rules.copy(improved = setting)
        )
      case Some(RuleName.Tagged) =>
        compared(record, RuleName.Tagged, TaggedRule.Forms, TaggedRule.of, _.text)(
          RuleSet.BuiltIn.tagged.value,
          (rules, setting) => rules.copy(tagged = setting)
        )
      case Some(RuleName.SmallGroup)   => smallGroup(record)
      case Some(RuleName.Year)         => year(record)
      case Some(RuleName.Named) | None =>
        val known = RuleName.values.filter(builtInRow(_).nonEmpty).map(_.id).mkString(", ")
        Left(Vector(problem(record, RuleColumn, s"rule is one of $known")))

  /** The row of a rule that has values to compare. */
  private def compared[A](
      record: Record,
      rule: RuleName,
      forms: String,
      of: String => Option[A],
      text: A => String
  )(builtIn: A, put: (RuleSet, Setting[A]) => RuleSet): Checked[Row] =
    val value = of(cell(record, ValueColumn))
      .toRight(problem(record, ValueColumn, s"${rule.id} is $forms"))
    val others = cell(record, CompareColumn)
      .split(CompareSeparator)
      .toVector
      .map(_.trim)
      .filter(_.nonEmpty)
      .map(of)
    val compare = Either
      .cond(
        others.forall(_.isDefined),
        others.flatten,
        s"each value to compare with ${rule.id} is $forms"
      )
      .filterOrElse(
        beside => beside.distinct == beside && !value.exists(beside.contains),
        "compare repeats a value, or names the row's own"
      )
      .left
      .map(problem(record, CompareColumn, _))
    (value, compare) match
      case (Right(chosen), Right(beside)) =>
        val unchanged = chosen == builtIn
        val setting = Setting(chosen, beside, unchanged)
        val scope = cell(record, ScopeColumn)
        Right(Row(scope, rule, text(chosen), unchanged, put(_, setting)))
      case _ => Left(Vector(value, compare).flatMap(_.left.toOption))

  private def smallGroup(record: Record): Checked[Row] =
    val id = RuleName.SmallGroup.id
    val value = cell(record, ValueColumn).toIntOption
      .filter(_ >= 1)
      .toRight(problem(record, ValueColumn, s"$id is a whole number, at least 1"))
    val compare = Option.when(cell(record, CompareColumn).nonEmpty)(
      problem(record, CompareColumn, s"$id takes no compare: it would show what is hidden")
    )
    (value, compare) match
      case (Right(least), None) =>
        val unchanged = least == RuleSet.BuiltIn.smallGroup
        val scope = cell(record, ScopeColumn)
        val set: RuleSet => RuleSet = _.copy(smallGroup = least)
        Right(Row(scope, RuleName.SmallGroup, least.toString, unchanged, set))
      case _ => Left(Vector(value.left.toOption, compare).flatten)

  private def year(record: Record): Checked[Row] =
    val id = RuleName.Year.id
    val value = YearRule
      .of(cell(record, ValueColumn))
      .toRight(problem(record, ValueColumn, s"$id is ${YearRule.Forms}"))
    val compare = Option.when(cell(record, CompareColumn).nonEmpty)(
      problem(
        record,
        CompareColumn,
        s"$id takes no compare: run the bot again with the other value and compare the two reports"
      )
    )
    (value, compare) match
      case (Right(chosen), None) =>
        val unchanged = chosen == RuleSet.BuiltIn.year
        val set: RuleSet => RuleSet = _.copy(year = chosen)
        Right(Row(cell(record, ScopeColumn), RuleName.Year, chosen.text, unchanged, set))
      case _ => Left(Vector(value.left.toOption, compare).flatten)

  private def badScope(
      record: Record,
      activities: Set[String],
      programmes: Set[String]
  ): Option[ReadError] =
    val scope = cell(record, ScopeColumn)
    val message =
      if scope == Everything then None
      else if activities(scope) && programmes(scope) then
        Some("the scope is both an activity's id and a programme's")
      else if activities(scope) || programmes(scope) then None
      else Some("the scope is no activity's or programme's id")
    message.map(problem(record, ScopeColumn, _))

  private def yearOfPart(record: Record, parts: Map[String, String]): Option[ReadError] =
    val scope = cell(record, ScopeColumn)
    parts
      .get(scope)
      .filter(_ => cell(record, RuleColumn) == RuleName.Year.id)
      .map(whole =>
        problem(
          record,
          ScopeColumn,
          s"$scope is a part of $whole: it counts in the year of the whole"
        )
      )

  /** The rows that set a rule again for a scope that has it. */
  private def setAgain(records: Vector[Record]): Vector[ReadError] =
    val bySetting = records.groupBy(row => (cell(row, RuleColumn), cell(row, ScopeColumn)))
    for
      same <- bySetting.values.toVector
      later <- same.tail
      rule <- RuleName.of(cell(later, RuleColumn))
    yield problem(
      later,
      RuleColumn,
      s"${rule.id} is set for this scope on line ${same.head.line.toString} too"
    )
