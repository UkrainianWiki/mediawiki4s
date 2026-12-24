package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.nio.charset.StandardCharsets.UTF_8

import scala.util.Using
import scala.util.matching.Regex

/** A text of `report.wiki`, by its key in the files of labels. */
enum Label(val key: String):
  case NotKnown extends Label("mark.not-known")
  case AtLeast extends Label("mark.at-least")
  case AtMost extends Label("mark.at-most")
  case IncompleteMark extends Label("mark.incomplete")
  case SoFar extends Label("mark.so-far")
  case SeeNotes extends Label("mark.see-notes")
  case NotCounted extends Label("mark.not-counted")
  case NotBegun extends Label("mark.not-begun")
  case NoActivity extends Label("mark.no-activity")
  case Quoted extends Label("quoted")
  case Intro extends Label("intro.year")
  case During extends Label("intro.during")
  case YearNotBegun extends Label("intro.year-not-begun")
  case NotKnownMeans extends Label("intro.not-known")
  case IncompleteMeans extends Label("intro.incomplete")
  case PartlyMeans extends Label("intro.partly")
  case UnplacedMeans extends Label("intro.unplaced")
  case NotFinalMeans extends Label("intro.not-final")
  case NotBegunMeans extends Label("intro.not-begun")
  case SeeNotesMeans extends Label("intro.see-notes")
  case TypedMeans extends Label("intro.typed")
  case TargetsHeading extends Label("heading.targets")
  case TotalsHeading extends Label("heading.totals")
  case PeopleHeading extends Label("heading.people")
  case ProgrammesHeading extends Label("heading.programmes")
  case DirectionsHeading extends Label("heading.directions")
  case ActivitiesHeading extends Label("heading.activities")
  case ComparedHeading extends Label("heading.compared")
  case RulesHeading extends Label("heading.rules")
  case DecisionsHeading extends Label("heading.decisions")
  case FigureColumn extends Label("column.figure")
  case ProgrammeColumn extends Label("column.programme")
  case TargetColumn extends Label("column.target")
  case ReachedColumn extends Label("column.reached")
  case TotalColumn extends Label("column.total")
  case ShareColumn extends Label("column.share")
  case BasisColumn extends Label("column.basis")
  case SumColumn extends Label("column.sum")
  case MethodColumn extends Label("column.method")
  case ExactColumn extends Label("column.exact")
  case ExactTypedColumn extends Label("column.exact-typed")
  case OverlapColumn extends Label("column.overlap")
  case DirectionColumn extends Label("column.direction")
  case ProgrammesColumn extends Label("column.programmes")
  case PeopleByColumn extends Label("column.people-by")
  case OrganisersByColumn extends Label("column.organisers-by")
  case PartnershipsByColumn extends Label("column.partnerships-by")
  case PartnershipsToColumn extends Label("column.partnerships-to")
  case ActivityColumn extends Label("column.activity")
  case DaysColumn extends Label("column.days")
  case WithinColumn extends Label("column.within")
  case TypedColumn extends Label("column.typed")
  case ComparedColumn extends Label("column.compared")
  case ByRuleColumn extends Label("column.by-rule")
  case ByOtherColumn extends Label("column.by-other")
  case ScopeColumn extends Label("column.scope")
  case RuleColumn extends Label("column.rule")
  case SettingColumn extends Label("column.setting")
  case RemarksColumn extends Label("column.remarks")
  case Participants extends Label("metric.participants")
  case Editors extends Label("metric.editors")
  case NewEditors extends Label("metric.new-editors")
  case ReturningEditors extends Label("metric.returning-editors")
  case NonEditors extends Label("metric.non-editors")
  case Organisers extends Label("metric.organisers")
  case Partnerships extends Label("metric.partnerships")
  case Files extends Label("metric.files")
  case Objects extends Label("metric.objects")
  case ObjectsFirst extends Label("metric.objects-first")
  case HashtagEdits extends Label("metric.edits")
  case PagesCreated extends Label("metric.pages-created")
  case PagesImproved extends Label("metric.pages-improved")
  case Wikipedia extends Label("project.wikipedia")
  case Wikiquote extends Label("project.wikiquote")
  case Wikivoyage extends Label("project.wikivoyage")
  case WholeAffiliate extends Label("totals.whole")
  case ByMethod extends Label("totals.by-method")
  case ByExact extends Label("totals.by-exact")
  case ByCount extends Label("totals.by-count")
  case ByCountTyped extends Label("totals.by-count-typed")
  case ByTyped extends Label("totals.by-typed")
  case ProgrammeTargets extends Label("totals.programme-targets")
  case SharesDown extends Label("totals.shares")
  case MethodRounds extends Label("totals.rounded")
  case WhoParticipates extends Label("people.participants")
  case WhoReturns extends Label("people.returning")
  case SumMeans extends Label("people.sum")
  case MethodMeans extends Label("people.method")
  case ExactMeans extends Label("people.exact")
  case ExactTyped extends Label("people.exact-typed")
  case NewUnknown extends Label("people.new-unknown")
  case NewNotKnown extends Label("people.new-not-known")
  case RowsMean extends Label("programmes.rows")
  case RowsDoNotAdd extends Label("programmes.not-added")
  case OverlapTooLow extends Label("programmes.overlap-too-low")
  case PartElsewhere extends Label("programmes.part-elsewhere")
  case DirectionsMean extends Label("directions.rows")
  case DirectionsAdd extends Label("directions.add")
  case PartsMean extends Label("activities.parts")
  case EmptyCell extends Label("activities.empty")
  case NoFigures extends Label("activities.no-figures")
  case PartAdded extends Label("activities.part-added")
  case PartNotAdded extends Label("activities.part-not-added")
  case TypedTooLow extends Label("activities.typed-too-low")
  case OwnMeasures extends Label("activities.own")
  case ComparedMeans extends Label("compared.accounts")
  case NotPeople extends Label("rules.not-people")
  case Everything extends Label("rules.everything")
  case Changed extends Label("rules.changed")
  case PhotoPerson extends Label("rule.photo-person")
  case NewRuleName extends Label("rule.new")
  case ImprovedRuleName extends Label("rule.improved")
  case Uploader extends Label("value.uploader")
  case Author extends Label("value.author")
  case NewOnWiki extends Label("value.wiki")
  case NewOnWikiDays extends Label("value.wiki-days")
  case NewGlobally extends Label("value.global")
  case NewGloballyDays extends Label("value.global-days")
  case NoEdits extends Label("value.no-edits")
  case NoEditsDays extends Label("value.no-edits-days")
  case Added extends Label("value.added")
  case Net extends Label("value.net")
  case Edits extends Label("value.edits")
  case DecisionsApplied extends Label("decisions.applied")
  case CountedOn extends Label("date.counted")
  case OldestAnswer extends Label("date.oldest")
  case Changing extends Label("date.changing")

/** The texts of `report.wiki` in one language. */
final case class Labels private (language: String, texts: Map[Label, String]):

  /** The text, each `{name}` in it replaced by the value given for that name. */
  def apply(label: Label, values: (String, String)*): String =
    val of = values.toMap
    Labels.Placeholder.replaceAllIn(
      texts(label),
      found => Regex.quoteReplacement(of.getOrElse(found.group(1), found.matched))
    )

object Labels:

  /** The languages that have a file, `labels/{language}.tsv` in the bot's resources. */
  val Languages: Vector[String] = Vector("en", "uk")

  private val Placeholder = "\\{([a-z]+)\\}".r
  private val Comment = "#"

  /** A line holds a key and a text. */
  private val KeyAndText = 2

  val English: Labels = Labels("en", known(read("en")))

  /** The labels of a language, English for a text that its file lacks; or, for a language without a
    * file, which there are.
    */
  def of(language: String): Either[String, Labels] =
    Either.cond(
      Languages.contains(language),
      Labels(language, English.texts ++ known(read(language))),
      s"there are no labels in that language, only in: ${Languages.mkString(", ")}"
    )

  private def known(texts: Map[String, String]): Map[Label, String] =
    Label.values.toVector.flatMap(label => texts.get(label.key).map(label -> _)).toMap

  /** The file's texts by their keys: a key, a tab and the text on a line. */
  private[metrics] def read(language: String): Map[String, String] =
    val lines = Using.resource(classOf[Labels].getResourceAsStream(s"labels/$language.tsv"))(in =>
      String(in.readAllBytes, UTF_8).linesIterator.toVector
    )
    lines
      .filterNot(line => line.isBlank || line.startsWith(Comment))
      .map(_.split("\t", KeyAndText))
      .collect { case Array(key, text) => key -> text }
      .toMap
