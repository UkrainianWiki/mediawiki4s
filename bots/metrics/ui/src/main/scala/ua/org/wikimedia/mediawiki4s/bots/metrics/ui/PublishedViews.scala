package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.Affiliate
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.findings.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.WorkbookError
import upickle.default.ReadWriter
import upickle.implicits.flatten

import Api.given

/** A document that the figures were read from: `kind` is a constant of
  * [[PublishedSourceView$ PublishedSourceView]], and `address` where a browser shows it, `None` for
  * a tab of a workbook of the project's folder. Only a page has a revision and the time at which it
  * was saved.
  */
final case class PublishedSourceView(
    kind: String,
    name: String,
    address: Option[String],
    form: String,
    revision: Option[Long],
    savedAt: Option[Instant]
) derives ReadWriter

object PublishedSourceView:
  val Page: String = "page"
  val Tab: String = "tab"

  val Kinds: Vector[String] = Vector(Page, Tab)

  private[ui] def of(source: SourceRead): PublishedSourceView = source match
    case SourceRead.Page(address, revision, savedAt, form) =>
      PublishedSourceView(
        Page,
        address.title.value,
        Some(address.url),
        form,
        Some(revision.value),
        Some(savedAt)
      )
    case SourceRead.Tab(name, address, form) =>
      PublishedSourceView(Tab, name, address.map(_.url), form, None, None)

/** What is known of the reading that the figures are from; `workbook` is the file that was read in
  * place of the sheets.
  */
final case class PublishedReadingView(
    readAt: Instant,
    workbook: Option[String],
    sources: Vector[PublishedSourceView]
) derives ReadWriter

/** Something that was not read, or is to be known of what was: `reason` is the id of a [[Reason]],
  * `values` those of its text, and `text` that in English.
  */
final case class NotReadView(place: String, reason: String, values: Vector[String], text: String)
    derives ReadWriter

object NotReadView:
  private[ui] def of(one: NotRead): NotReadView =
    NotReadView(one.place, one.reason.id, one.values, one.why)

/** What a published total is made of; `times` is its coefficient. */
final case class PublishedSumView(
    rows: Vector[String],
    without: Vector[String],
    times: Option[Double],
    roundedTo: Option[Int]
) derives ReadWriter

/** A published figure, by the `id` that every reading of the report gives it. `ours` are the ids of
  * the project's programmes that it is of, or that of the direction: `None` for a name that is not
  * paired and for a figure of the year, and empty for none of the project's.
  */
final case class PublishedFigureView(
    id: String,
    part: String,
    level: String,
    name: String,
    direction: Option[String],
    metric: String,
    figure: Long,
    place: String,
    comment: Option[String],
    sum: Option[PublishedSumView],
    ours: Option[Vector[String]]
) derives ReadWriter

object PublishedFigureView:
  private[ui] def of(figure: PublishedFigure, pairing: Pairing): PublishedFigureView =
    PublishedFigureView(
      PublishedTable.id(figure),
      PublishedTable.word(figure.part),
      PublishedTable.word(figure.level),
      figure.name,
      figure.direction,
      figure.metric,
      figure.figure,
      figure.place,
      figure.comment,
      figure.sum.map(sum =>
        PublishedSumView(sum.rows, sum.without, sum.times.map(_.toDouble), sum.roundedTo)
      ),
      pairing.of(figure).map {
        case PairedWith.Programmes(ids) => ids
        case PairedWith.Direction(id)   => Vector(id)
        case PairedWith.NoneOfOurs      => Vector.empty
      }
    )

/** One of the names that explain a finding, with its figure. */
final case class NamedFigure(name: String, figure: Long) derives ReadWriter

/** What is to be said of a finding: a [[Remark]] by its `kind`, a constant of
  * [[RemarkView$ RemarkView]]. The other fields are those that the kind has: `names` are rows of
  * the report for `takes-away`, metrics for `taken-for`, the project's programmes for
  * `under-others` and activities for `in-other-years`.
  */
final case class RemarkView(
    kind: String,
    names: Vector[String],
    n: Option[Long],
    published: Option[Double],
    ours: Option[Double],
    metric: Option[String],
    mark: Option[String]
) derives ReadWriter

object RemarkView:
  private val Several = "several"
  private val TakesAway = "takes-away"
  private val TakenFor = "taken-for"
  private val NowhereElse = "nowhere-else"
  private val Coefficients = "coefficients"
  private val Rounding = "rounding"
  private val UnderOthers = "under-others"
  private val OnceInYear = "once-in-year"
  private val Bounded = "bounded"
  private val SeeNotes = "see-notes"
  private val InOtherYears = "in-other-years"
  private val TargetAlone = "target-alone"
  private val NotCompared = "not-compared"

  val Kinds: Vector[String] = Vector(
    Several,
    TakesAway,
    TakenFor,
    NowhereElse,
    Coefficients,
    Rounding,
    UnderOthers,
    OnceInYear,
    Bounded,
    SeeNotes,
    InOtherYears,
    TargetAlone,
    NotCompared
  )

  private def bare(kind: String): RemarkView =
    RemarkView(kind, Vector.empty, None, None, None, None, None)

  private def scales(kind: String, published: BigDecimal, ours: BigDecimal): RemarkView =
    bare(kind).copy(published = Some(published.toDouble), ours = Some(ours.toDouble))

  private[ui] def of(remark: Remark): RemarkView = remark match
    case Remark.Several                       => bare(Several)
    case Remark.TakesAway(names)              => bare(TakesAway).copy(names = names)
    case Remark.TakenFor(metrics)             => bare(TakenFor).copy(names = metrics)
    case Remark.NowhereElse                   => bare(NowhereElse)
    case Remark.Coefficients(published, ours) => scales(Coefficients, published, ours)
    case Remark.Rounding(published, ours)     => scales(Rounding, published, ours)
    case Remark.UnderOthers(n, programmes)    =>
      bare(UnderOthers).copy(n = Some(n), names = programmes)
    case Remark.OnceInYear(n)               => bare(OnceInYear).copy(n = Some(n))
    case Remark.Bounded(mark)               => bare(Bounded).copy(mark = Some(mark.id))
    case Remark.SeeNotes                    => bare(SeeNotes)
    case Remark.InOtherYears(activities)    => bare(InOtherYears).copy(names = activities)
    case Remark.TargetAlone(metric, target) =>
      bare(TargetAlone).copy(metric = Some(metric), n = Some(target))
    case Remark.NotCompared(figures) => bare(NotCompared).copy(n = Some(figures.toLong))

/** Something that a person should look at. `kind` is the id of a [[FindingKind]]; `counted` is what
  * `published` is compared with, whatever that is for the kind; `namesAre` tells whose the `names`
  * are ([[NamesAre]]); and `figures` are the ids of the published figures that it is of, none for
  * what only the count has. An explanation gives back `key`, `published` and `counted`.
  */
final case class PublishedFindingView(
    key: String,
    kind: String,
    part: String,
    level: String,
    name: Option[String],
    direction: Option[String],
    metric: Option[String],
    published: Option[Long],
    counted: Option[Long],
    namesAre: String,
    names: Vector[NamedFigure],
    place: Option[String],
    comments: Vector[String],
    small: Boolean,
    remarks: Vector[RemarkView],
    figures: Vector[String]
) derives ReadWriter

object PublishedFindingView:
  private[ui] def of(finding: Finding): PublishedFindingView =
    PublishedFindingView(
      finding.key,
      finding.kind.id,
      PublishedTable.word(finding.part),
      PublishedTable.word(finding.level),
      finding.name,
      finding.direction,
      finding.metric,
      finding.published,
      finding.other,
      finding.kind.namesAre.id,
      finding.names.map((name, figure) => NamedFigure(name, figure)),
      finding.place,
      finding.comments,
      finding.isSmall,
      finding.remarks.map(RemarkView.of),
      finding.figures.map(PublishedTable.id).distinct
    )

/** A finding that a person explained. */
final case class ExplainedView(finding: PublishedFindingView, reason: String) derives ReadWriter

/** The published name of a programme, in the published `direction` or, without one, in any. */
final case class PublishedNameView(name: String, direction: Option[String]) derives ReadWriter

/** Published names of programmes and of directions. */
final case class PublishedNameLists(
    programmes: Vector[PublishedNameView],
    directions: Vector[String]
) derives ReadWriter

object PublishedNameLists:
  private[ui] val Empty: PublishedNameLists = PublishedNameLists(Vector.empty, Vector.empty)

  private[ui] def of(names: PublishedNames): PublishedNameLists = PublishedNameLists(
    names.programmes.map(of => PublishedNameView(of.name, of.direction)),
    names.directions
  )

/** Names whose pairs were dropped, or are to be. `otherYears` are those for whose published report
  * one of the pairs held too, as one does that a person typed for any year.
  */
final case class DroppedView(
    programmes: Vector[PublishedNameView],
    directions: Vector[String],
    otherYears: Vector[Int]
) derives ReadWriter

object DroppedView:
  private[ui] val Empty: DroppedView = DroppedView(Vector.empty, Vector.empty, Vector.empty)

  private[ui] def of(names: PublishedNames, otherYears: Vector[Int]): DroppedView =
    val lists = PublishedNameLists.of(names)
    DroppedView(lists.programmes, lists.directions, otherYears)

/** A name that a person paired with the project's `programmes`, by their ids; with none of them
  * when it is none of the project's. `otherYears` are those in whose published report the pair
  * holds too, and which lose it when it is taken back.
  */
final case class PairView(
    name: String,
    direction: Option[String],
    programmes: Vector[String],
    otherYears: Vector[Int]
) derives ReadWriter

/** The same for the name of a direction, which has one id at most. */
final case class DirectionPairView(
    name: String,
    directions: Vector[String],
    otherYears: Vector[Int]
) derives ReadWriter

final case class PairsView(programmes: Vector[PairView], directions: Vector[DirectionPairView])
    derives ReadWriter

object PairsView:

  /** The `all` pairs as they hold in `year`; `otherYears` tells those that lose what the pairs lack
    * that it is given.
    */
  private[ui] def of(all: Pairs, year: Int, otherYears: Pairs => Vector[Int]): PairsView =
    val pairs = all.of(year)
    PairsView(
      pairs.names.programmes.map(of =>
        PairView(
          of.name,
          of.direction,
          pairs.programmes(of),
          otherYears(all.paired(year, of, None))
        )
      ),
      pairs.names.directions.map(name =>
        DirectionPairView(
          name,
          pairs.directions(name).toVector,
          otherYears(all.paired(year, name, None))
        )
      )
    )

/** A programme or a direction of the project's: a programme with its `direction`'s id. */
final case class OurProgramme(id: String, name: String, direction: String) derives ReadWriter
final case class OurDirection(id: String, name: String) derives ReadWriter
final case class OursView(programmes: Vector[OurProgramme], directions: Vector[OurDirection])
    derives ReadWriter

object OursView:
  private[ui] def of(affiliate: Affiliate): OursView = OursView(
    affiliate.programmes.map(of => OurProgramme(of.id, of.name, of.direction)),
    affiliate.directions.map(of => OurDirection(of.id, of.name))
  )

/** The names of the report: those `unpaired`, those that a person `paired`, and of these the ones
  * `gone`, whose programme or direction the project has no more. `version` is that of the file,
  * which a save gives back, and `canSave` tells whether there can be one: not in a file that does
  * not read, or that has columns of a person's own.
  */
final case class PublishedNamesView(
    version: String,
    canSave: Boolean,
    unpaired: PublishedNameLists,
    paired: PairsView,
    gone: PublishedNameLists,
    ours: OursView
) derives ReadWriter

/** What the project has of a year's published report. Nothing of it names an account.
  *
  * @param address
  *   that of the report, as the project's links have it
  * @param cannotRead
  *   why the report cannot be read, a constant of [[PublishedView$ PublishedView]]
  * @param workbook
  *   the file that is read in place of the report's sheets, also when it is gone
  * @param workbooks
  *   those that can be chosen
  * @param reading
  *   what is known of the reading; `None` when nothing was read or that cannot be told
  * @param edited
  *   whether the table of the figures is not as the bot wrote it
  * @param notRead
  *   `None` when it is not known, as for a table that was edited since; then nothing is found of
  *   what a sheet has, but for an edited table what was found in it as it was read, and still is
  * @param figures
  *   each once; the findings name them by their ids
  * @param figuresVersion
  *   the version of their table, which a pair gives back
  * @param compared
  *   whether the year's report has figures with which these are compared
  * @param explained
  *   the findings that a person explained, which `findings` lacks
  * @param explainedVersion
  *   the version of the file of the explanations, which a save gives back
  * @param problems
  *   those of the files; one that does not read counts as empty
  */
final case class PublishedView(
    year: Int,
    address: Option[String],
    cannotRead: Option[String],
    workbook: Option[String],
    workbooks: Vector[String],
    reading: Option[PublishedReadingView],
    edited: Boolean,
    notRead: Option[Vector[NotReadView]],
    figures: Vector[PublishedFigureView],
    figuresVersion: String,
    compared: Boolean,
    findings: Vector[PublishedFindingView],
    explained: Vector[ExplainedView],
    explainedVersion: String,
    names: PublishedNamesView,
    problems: Vector[ProblemView]
) derives ReadWriter

object PublishedView:

  /** The project's links have no report of the year. */
  val NoAddress: String = "no-address"

  /** The address is no page of a Wikimedia wiki. */
  val NotWikimedia: String = "not-wikimedia"

  /** The User-Agent is set without an operator contact, and no wiki is asked so. */
  val NoContact: String = "no-contact"

  /** That in words, for a refusal. */
  private[ui] val NoContactText: String =
    "MEDIAWIKI4S_USER_AGENT is set without an operator contact: set it with one, or remove it, " +
      "and start the bot again"

  val CannotRead: Vector[String] = Vector(NoAddress, NotWikimedia, NoContact)

/** What the project has once a reading is kept that waited, with the names whose pairs were
  * `dropped` by that.
  */
final case class KeptView(dropped: DroppedView, @flatten view: PublishedView) derives ReadWriter

/** A figure that a reading changed: `before` is `None` for a new one, `now` for one that is gone.
  */
final case class FigureChangeView(
    id: String,
    part: String,
    level: String,
    name: String,
    direction: Option[String],
    metric: String,
    before: Option[Long],
    now: Option[Long]
) derives ReadWriter

object FigureChangeView:
  private[ui] def of(change: FigureChange): Option[FigureChangeView] =
    change.now
      .orElse(change.before)
      .map(figure =>
        FigureChangeView(
          change.id,
          PublishedTable.word(figure.part),
          PublishedTable.word(figure.level),
          figure.name,
          figure.direction,
          figure.metric,
          change.before.map(_.figure),
          change.now.map(_.figure)
        )
      )

/** Why a reading gave nothing: `of` is the document, a constant of
  * [[ReadProblemView$ ReadProblemView]], and `reason` the id of a [[Reason]] or one of its other
  * constants, with the `values` that it has and the `text` in English.
  */
final case class ReadProblemView(of: String, reason: String, values: Vector[String], text: String)
    derives ReadWriter

object ReadProblemView:
  val Page: String = "page"
  val Workbook: String = "workbook"

  val Documents: Vector[String] = Vector(Page, Workbook)

  /** The title of the page, the value, names another year. */
  private val OtherYear = "other-year"

  /** The page is of none of the forms that the bot knows, the values. */
  private val UnknownForm = "unknown-form"

  /** The page is of several forms, the values. */
  private val SeveralForms = "several-forms"

  /** The reasons beside those of a [[Reason]]. */
  val Reasons: Vector[String] = Vector(OtherYear, UnknownForm, SeveralForms)

  private[ui] def ofReason(document: String, reason: Reason): ReadProblemView =
    ReadProblemView(document, reason.id, Vector.empty, reason.text)

  private[ui] def of(problem: ReadProblem): ReadProblemView = problem match
    case ReadProblem.Fetch(of)        => ofReason(Page, of.reason)
    case ReadProblem.OtherYear(title) =>
      ReadProblemView(
        Page,
        OtherYear,
        Vector(title.value),
        "the page's title does not name this year alone"
      )
    case ReadProblem.Form(FormProblem.Unknown(known)) =>
      ReadProblemView(Page, UnknownForm, known, "the page is of no form that the bot knows")
    case ReadProblem.Form(FormProblem.Several(names)) =>
      ReadProblemView(Page, SeveralForms, names, "the page is of several forms")
    case ReadProblem.Form(FormProblem.TooLarge(names)) =>
      ofReason(Page, Reason.LargeSheet).copy(values = names)

  private[ui] def of(problem: WorkbookError): ReadProblemView = ofReason(
    Workbook,
    problem match
      case WorkbookError.TooBig                              => Reason.TooBig
      case WorkbookError.NotWorkbook | WorkbookError.Damaged => Reason.NotWorkbook
  )

/** What a reading came to: `state` is a constant of [[ReadAnswer$ ReadAnswer]]. One that `asks`
  * tells why, and is kept when a person gives back its id, `read`. `changes` are those against the
  * table that was there, `None` without one that reads, and `others` counts the figures that stand
  * elsewhere or have another comment or formula. `dropped` are the names whose pair does not hold
  * for the new figures. A reading that `failed` has a `problem`, and changed nothing.
  */
final case class ReadAnswer(
    state: String,
    read: Option[String],
    asks: Vector[String],
    changes: Option[Vector[FigureChangeView]],
    others: Int,
    dropped: DroppedView,
    problem: Option[ReadProblemView]
) derives ReadWriter

object ReadAnswer:
  val Saved: String = "saved"
  val Asks: String = "asks"
  val Failed: String = "failed"

  val States: Vector[String] = Vector(Saved, Asks, Failed)

  /** The table that is there was changed by a person, or is not known to be the bot's. */
  val Edited: String = "edited"

  /** The results, or the targets, by programme that are there are missing now. */
  val Fewer: String = "fewer"

  /** Pairs are to be dropped, and the file of the names cannot be written: it is to be corrected
    * first.
    */
  val Names: String = "names"

  val AsksFor: Vector[String] = Vector(Edited, Fewer, Names)

  private[ui] def failed(problem: ReadProblemView): ReadAnswer =
    ReadAnswer(
      Failed,
      None,
      Vector.empty,
      None,
      0,
      DroppedView.Empty,
      Some(problem)
    )

/** Asks to pair the name of a programme, in the published `direction` or in any, with `programmes`
  * of the project's by their ids: with none of them when there are none, and `None` takes back what
  * was said. `version` is that of the names' file and `figures` that of the figures' table, as the
  * view had them.
  */
final case class PairRequest(
    version: String,
    figures: String,
    name: ProgrammeName,
    programmes: Option[Vector[String]]
)

/** The same of the name of a direction, with one id at most. */
final case class DirectionPairRequest(
    version: String,
    figures: String,
    name: String,
    direction: Option[Option[String]]
)

/** A finding as the page names it: by its key and its two figures. */
final case class FindingRef(key: String, published: Option[Long], counted: Option[Long])

/** Asks to explain `findings`, all with one reason; an empty reason takes that back. */
final case class ExplainRequest(version: String, findings: Vector[FindingRef], reason: String)
